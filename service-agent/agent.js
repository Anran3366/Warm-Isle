import http from 'node:http'
import fs from 'node:fs'
import path from 'node:path'
import crypto from 'node:crypto'
import { execFileSync } from 'node:child_process'

const TOKEN = process.env.AGENT_TOKEN || ''
const PORT = Number(process.env.AGENT_PORT || 3600)
const BIND = process.env.AGENT_BIND || '172.17.0.1'
const PUBLIC_HOST = process.env.AGENT_PUBLIC_HOST || '172.17.0.1'
const DATA_DIR = process.env.AGENT_DATA_DIR || '/opt/nuanyu-services'
const SOCKET = process.env.DOCKER_SOCKET || '/var/run/docker.sock'
const IMAGE_ALLOW = (process.env.AGENT_IMAGE_ALLOW || '')
  .split(',').map((s) => s.trim()).filter(Boolean)
const MAX_MEMORY = 4 * 1024 * 1024 * 1024
const MAX_CPUS = 2
const SCAN_IMAGE = process.env.AGENT_SCAN_IMAGE || 'aquasec/trivy:latest'
const SCAN_REQUIRED = String(process.env.AGENT_SCAN_REQUIRED || 'false') === 'true'
const SCAN_CACHE_DIR = path.join(DATA_DIR, '.trivy-cache')
const TRIVY_DB = process.env.AGENT_TRIVY_DB_REPOSITORY || 'ghcr.nju.edu.cn/aquasecurity/trivy-db:2'
const TRIVY_JAVA_DB = process.env.AGENT_TRIVY_JAVA_DB_REPOSITORY || 'ghcr.nju.edu.cn/aquasecurity/trivy-java-db:1'
const scanCache = new Map()
const STORE_PUBLIC = 'https://store.example.com'
const STORE_INTERNAL = process.env.AGENT_STORE_INTERNAL || 'http://172.17.0.1:3500'
const ASSET_ALLOW = (process.env.AGENT_ASSET_ALLOW || `${STORE_PUBLIC}/,${STORE_INTERNAL}/`)
  .split(',').map((s) => s.trim()).filter(Boolean)
const MAX_ASSET_BYTES = 4 * 1024 * 1024 * 1024

if (!TOKEN || TOKEN.length < 24) {
  console.error('[agent] AGENT_TOKEN 未设置或过短，拒绝启动')
  process.exit(1)
}
if (!IMAGE_ALLOW.length) {
  console.error('[agent] AGENT_IMAGE_ALLOW 为空，拒绝启动（fail closed）')
  process.exit(1)
}
fs.mkdirSync(DATA_DIR, { recursive: true })
fs.mkdirSync(SCAN_CACHE_DIR, { recursive: true })

function docker(method, p, body) {
  return new Promise((resolve, reject) => {
    const data = body === undefined ? null : Buffer.from(JSON.stringify(body))
    const req = http.request({
      socketPath: SOCKET,
      path: p,
      method,
      headers: {
        'Content-Type': 'application/json',
        ...(data ? { 'Content-Length': data.length } : {}),
      },
    }, (res) => {
      const chunks = []
      res.on('data', (d) => chunks.push(d))
      res.on('end', () => {
        const raw = Buffer.concat(chunks).toString('utf8')
        let parsed
        try { parsed = raw ? JSON.parse(raw) : {} } catch { parsed = { raw } }
        if (res.statusCode >= 200 && res.statusCode < 300) resolve(parsed)
        else reject(new Error(parsed.message || `docker ${res.statusCode}: ${raw.slice(0, 300)}`))
      })
    })
    req.on('error', reject)
    if (data) req.write(data)
    req.end()
  })
}

function dockerRaw(method, p) {
  return new Promise((resolve, reject) => {
    const req = http.request({ socketPath: SOCKET, path: p, method }, (res) => {
      const chunks = []
      res.on('data', (d) => chunks.push(d))
      res.on('end', () => {
        const raw = Buffer.concat(chunks)
        if (res.statusCode >= 200 && res.statusCode < 300) resolve(raw)
        else reject(new Error(`docker ${res.statusCode}: ${raw.toString('utf8').slice(0, 300)}`))
      })
    })
    req.on('error', reject)
    req.end()
  })
}

async function scanImage(image) {
  if (!imageAllowed(image)) throw new Error('镜像不在白名单')
  if (scanCache.has(image)) return scanCache.get(image)
  try {
    await docker('GET', `/images/${encodeURIComponent(SCAN_IMAGE)}/json`)
  } catch {
    await dockerRaw('POST', `/images/create?fromImage=${encodeURIComponent('aquasec/trivy')}&tag=latest`)
  }
  const name = `nuanyu-scan-${Date.now()}`
  const created = await docker('POST', `/containers/create?name=${encodeURIComponent(name)}`, {
    Image: SCAN_IMAGE,
    Tty: true,
    Cmd: ['image', '--quiet', '--severity', 'HIGH,CRITICAL', '--exit-code', '1',
          '--no-progress', image],
    Env: [`TRIVY_DB_REPOSITORY=${TRIVY_DB}`, `TRIVY_JAVA_DB_REPOSITORY=${TRIVY_JAVA_DB}`],
    Labels: { 'nuanyu.managed': 'true', 'nuanyu.scan': 'true' },
    HostConfig: {
      Binds: [
        '/var/run/docker.sock:/var/run/docker.sock:ro',
        `${SCAN_CACHE_DIR}:/root/.cache/trivy`,
      ],
      Memory: 1024 * 1024 * 1024,
      NanoCpus: Math.round(1.5e9),
      PidsLimit: 512,
      CapDrop: ['ALL'],
      SecurityOpt: ['no-new-privileges'],
      NetworkMode: 'bridge',
    },
  })
  try {
    await docker('POST', `/containers/${created.Id}/start`)
    const wait = await docker('POST', `/containers/${created.Id}/wait`, {})
    const logs = (await dockerRaw('GET',
      `/containers/${created.Id}/logs?stdout=1&stderr=1&tail=200`)).toString('utf8')
    const exitCode = Number(wait.StatusCode ?? -1)
    const result = { ok: exitCode === 0, exitCode, image, logs: logs.slice(-20000) }
    scanCache.set(image, result)
    return result
  } finally {
    await docker('DELETE', `/containers/${encodeURIComponent(name)}?force=1`).catch(() => {})
  }
}

function sha256File(file) {
  return new Promise((resolve, reject) => {
    const h = crypto.createHash('sha256')
    const s = fs.createReadStream(file)
    s.on('data', (d) => h.update(d))
    s.on('error', reject)
    s.on('end', () => resolve(h.digest('hex')))
  })
}

async function ensureAssets(dataDir, assets) {
  for (const a of assets || []) {
    const name = String(a.name || '')
    if (!/^[A-Za-z0-9._/-]{1,200}$/.test(name) || name.includes('..') || name.startsWith('/')) {
      throw new Error(`资产路径不合法: ${name}`)
    }
    const sha = String(a.sha256 || '').toLowerCase()
    if (!/^[a-f0-9]{64}$/.test(sha)) throw new Error(`资产 sha256 不合法: ${name}`)
    const size = Number(a.size || 0)
    const dest = path.join(dataDir, name)
    fs.mkdirSync(path.dirname(dest), { recursive: true })
    if (fs.existsSync(dest) && fs.statSync(dest).size === size && (await sha256File(dest)) === sha) {
      continue
    }
    let url = String(a.url || '')
    if (STORE_INTERNAL && url.startsWith(`${STORE_PUBLIC}/`)) {
      url = STORE_INTERNAL + url.slice(STORE_PUBLIC.length)
    }
    if (!ASSET_ALLOW.some((prefix) => url.startsWith(prefix))) {
      throw new Error(`资产 URL 不在允许前缀: ${a.url}`)
    }
    const tmp = `${dest}.tmp`
    let offset = fs.existsSync(tmp) ? fs.statSync(tmp).size : 0
    if (offset > size) {
      fs.unlinkSync(tmp)
      offset = 0
    }
    let h = crypto.createHash('sha256')
    if (offset > 0) {
      for await (const c of fs.createReadStream(tmp)) h.update(c)
    }
    const headers = offset > 0 ? { Range: `bytes=${offset}-` } : {}
    const res = await fetch(url, { headers, signal: AbortSignal.timeout(600_000) })
    if (res.status === 416 && offset === size) {
      const got = h.digest('hex')
      if (got === sha) {
        fs.renameSync(tmp, dest)
        fs.chmodSync(dest, 0o644)
        continue
      }
      fs.unlinkSync(tmp)
      throw new Error(`资产校验失败 ${name}`)
    }
    if (!res.ok) throw new Error(`资产下载失败 ${res.status}: ${name}`)
    if (offset > 0 && res.status !== 206) {
      offset = 0
      h = crypto.createHash('sha256')
    }
    const ws = fs.createWriteStream(tmp, { flags: offset > 0 ? 'a' : 'w' })
    let n = offset
    try {
      for await (const chunk of res.body) {
        n += chunk.length
        if (n > MAX_ASSET_BYTES) throw new Error('资产超过 4GB')
        h.update(chunk)
        if (!ws.write(chunk)) await new Promise((r) => ws.once('drain', r))
      }
      ws.end()
      await new Promise((resolve, reject) => {
        ws.on('finish', resolve)
        ws.on('error', reject)
      })
      const got = h.digest('hex')
      if (n !== size || got !== sha) {
        try { fs.unlinkSync(tmp) } catch {}
        throw new Error(`资产校验失败 ${name}: size=${n}/${size} sha=${got}`)
      }
      fs.renameSync(tmp, dest)
      fs.chmodSync(dest, 0o644)
      console.log(`[agent] asset ready ${name} (${n} bytes, resumed=${offset > 0})`)
    } catch (e) {
      try { ws.destroy() } catch {}
      throw e
    }
  }
}

const safeId = (id) => /^[a-z0-9][a-z0-9._-]{2,48}$/.test(id)

function dirBytes(dir) {
  let total = 0
  try {
    for (const name of fs.readdirSync(dir)) {
      const p = path.join(dir, name)
      const st = fs.lstatSync(p)
      if (st.isDirectory()) total += dirBytes(p)
      else if (st.isFile()) total += st.size
    }
  } catch {}
  return total
}

function configHash({ image, env, memoryMB, cpus, containerPort, healthPath }) {
  const normalized = Object.entries(env || {}).sort(([a], [b]) => a.localeCompare(b))
  return crypto.createHash('sha256').update(JSON.stringify({
    image, env: normalized, memoryMB, cpus, containerPort, healthPath,
  })).digest('hex').slice(0, 24)
}

function decodeDockerLogs(raw) {
  if (!Buffer.isBuffer(raw)) return String(raw || '')
  const out = []
  let off = 0
  while (off + 8 <= raw.length) {
    const size = raw.readUInt32BE(off + 4)
    if (off + 8 + size > raw.length) break
    out.push(raw.subarray(off + 8, off + 8 + size))
    off += 8 + size
  }
  return (out.length ? Buffer.concat(out) : raw).toString('utf8')
}
const containerName = (id) => `nuanyu-svc-${id}`

function imageAllowed(image) {
  return IMAGE_ALLOW.some((prefix) => image.startsWith(prefix))
}

function endpointFor(port) {
  return `http://${PUBLIC_HOST}:${port}`
}

async function inspect(id) {
  try {
    return await docker('GET', `/containers/${encodeURIComponent(containerName(id))}/json`)
  } catch {
    return null
  }
}

async function waitHealth(port, healthPath, timeoutMs = 60_000) {
  const deadline = Date.now() + timeoutMs
  let last = ''
  while (Date.now() < deadline) {
    try {
      const r = await fetch(`http://${PUBLIC_HOST}:${port}${healthPath}`, { signal: AbortSignal.timeout(3000) })
      if (r.ok) return true
      last = `HTTP ${r.status}`
    } catch (e) {
      last = e.message
    }
    await new Promise((r) => setTimeout(r, 1500))
  }
  throw new Error(`health check failed: ${last}`)
}

function dockerLoad(file) {
  return new Promise((resolve, reject) => {
    const st = fs.statSync(file)
    const req = http.request({
      socketPath: SOCKET,
      path: '/images/load?quiet=1',
      method: 'POST',
      headers: { 'Content-Type': 'application/x-tar', 'Content-Length': st.size },
    }, (res) => {
      const chunks = []
      res.on('data', (d) => chunks.push(d))
      res.on('end', () => {
        const raw = Buffer.concat(chunks).toString('utf8')
        if (res.statusCode >= 200 && res.statusCode < 300) resolve(raw)
        else reject(new Error(`docker load ${res.statusCode}: ${raw.slice(0, 300)}`))
      })
    })
    req.on('error', reject)
    fs.createReadStream(file).on('error', reject).pipe(req)
  })
}

function walkFiles(dir, base = dir) {
  const out = []
  for (const name of fs.readdirSync(dir)) {
    const p = path.join(dir, name)
    const st = fs.statSync(p)
    if (st.isDirectory()) out.push(...walkFiles(p, base))
    else out.push(path.relative(base, p))
  }
  return out
}

async function installBundle(bundle) {
  if (!bundle || !bundle.url || !bundle.sha256) return
  const name = `.bundle/${bundle.sha256}.zip`
  await ensureAssets(DATA_DIR, [{
    name, url: bundle.url, sha256: bundle.sha256, size: bundle.size,
  }])
  const zip = path.join(DATA_DIR, name)
  const dir = path.join(DATA_DIR, '.bundle', `x-${bundle.sha256}`)
  try {
    fs.rmSync(dir, { recursive: true, force: true })
    fs.mkdirSync(dir, { recursive: true })
    execFileSync('unzip', ['-q', zip, '-d', dir], { timeout: 600_000, stdio: 'ignore' })
    const checksPath = path.join(dir, 'checksums.json')
    if (fs.existsSync(checksPath)) {
      const checks = JSON.parse(fs.readFileSync(checksPath, 'utf8'))
      for (const [rel, want] of Object.entries(checks)) {
        const f = path.join(dir, rel)
        if (!fs.existsSync(f)) throw new Error(`release 缺文件 ${rel}`)
        const got = await sha256File(f)
        if (got !== String(want).toLowerCase()) throw new Error(`release 文件校验失败 ${rel}`)
      }
    }
    const models = path.join(dir, 'models')
    if (fs.existsSync(models)) {
      const dest = path.join(DATA_DIR, 'models')
      fs.mkdirSync(dest, { recursive: true })
      fs.cpSync(models, dest, { recursive: true, force: true })
    }
    const imageTar = walkFiles(dir).find((f) => f === 'image.tar' || f.endsWith('/image.tar'))
    if (!imageTar) throw new Error('release 缺少 image.tar')
    await dockerLoad(path.join(dir, imageTar))
  } finally {
    try { fs.rmSync(dir, { recursive: true, force: true }) } catch {}
    try { fs.unlinkSync(zip) } catch {}
  }
}

async function ensureImage(image, imageAsset, bundle) {
  if (bundle && bundle.url && bundle.sha256) {
    await installBundle(bundle)
    try {
      await docker('GET', `/images/${encodeURIComponent(image)}/json`)
      return
    } catch {
      throw new Error(`release 已加载但仍找不到镜像 ${image}`)
    }
  }
  try {
    await docker('GET', `/images/${encodeURIComponent(image)}/json`)
    return
  } catch {}
  if (imageAsset && imageAsset.url && imageAsset.sha256) {
    const name = `.images/${imageAsset.sha256}.tar`
    await ensureAssets(DATA_DIR, [{
      name, url: imageAsset.url, sha256: imageAsset.sha256, size: imageAsset.size,
    }])
    const tar = path.join(DATA_DIR, name)
    try {
      await dockerLoad(tar)
    } finally {
      try { fs.unlinkSync(tar) } catch {}
    }
    try {
      await docker('GET', `/images/${encodeURIComponent(image)}/json`)
      return
    } catch {
      throw new Error(`镜像 tar 已加载但仍找不到 ${image}`)
    }
  }
  const at = image.indexOf('@')
  if (at >= 0) {
    await dockerRaw('POST', `/images/create?fromImage=${encodeURIComponent(image.slice(0, at))}&tag=${encodeURIComponent(image.slice(at + 1))}`)
    return
  }
  const slash = image.lastIndexOf('/')
  const colon = image.lastIndexOf(':')
  const repo = colon > slash ? image.slice(0, colon) : image
  const tag = colon > slash ? image.slice(colon + 1) : 'latest'
  await dockerRaw('POST', `/images/create?fromImage=${encodeURIComponent(repo)}&tag=${encodeURIComponent(tag)}`)
}

async function startService(body) {
  const { pluginId, image, containerPort, healthPath = '/health', env = {}, memoryMB = 1024, cpus = 1 } = body || {}
  if (!safeId(pluginId)) throw new Error('pluginId 不合法')
  if (!image || !imageAllowed(image)) throw new Error('镜像不在白名单')
  if (!Number.isInteger(containerPort) || containerPort < 1 || containerPort > 65535) {
    throw new Error('containerPort 不合法')
  }
  if (!String(healthPath).startsWith('/')) throw new Error('healthPath 不合法')
  const memBytes = Math.min(Math.max(Number(memoryMB) || 1024, 128), MAX_MEMORY / 1024 / 1024) * 1024 * 1024
  const nanoCpus = Math.round(Math.min(Math.max(Number(cpus) || 1, 0.1), MAX_CPUS) * 1e9)
  const dataDir = path.join(DATA_DIR, pluginId)
  fs.mkdirSync(dataDir, { recursive: true })
  const envList = Object.entries(env)
    .filter(([k, v]) => /^[A-Z_][A-Z0-9_]{0,63}$/.test(k) && typeof v === 'string')
    .slice(0, 24)
    .map(([k, v]) => `${k}=${v}`)
  const cfgHash = configHash({ image, env, memoryMB, cpus, containerPort, healthPath, bundle: body.bundle?.sha256 || '' })

  await ensureImage(image, body.imageAsset, body.bundle)
  await ensureAssets(dataDir, body.assets || [])
  if (SCAN_REQUIRED) {
    const scan = await scanImage(image)
    if (!scan.ok) throw new Error(`镜像扫描未通过（exit ${scan.exitCode}）`)
  }
  let info = await inspect(pluginId)
  if (info) {
    const sameImage = info.Config?.Image === image
    const sameConfig = info.Config?.Labels?.['nuanyu.config'] === cfgHash
    if (!sameImage || !sameConfig) {
      await docker('DELETE', `/containers/${encodeURIComponent(containerName(pluginId))}?force=1`)
      info = null
    }
  }
  if (!info) {
    const created = await docker('POST', `/containers/create?name=${encodeURIComponent(containerName(pluginId))}`, {
      Image: image,
      Env: envList,
      ExposedPorts: { [`${containerPort}/tcp`]: {} },
      Labels: { 'nuanyu.managed': 'true', 'nuanyu.service': pluginId, 'nuanyu.config': cfgHash },
      HostConfig: {
        Binds: [`${dataDir}:/data`],
        PortBindings: { [`${containerPort}/tcp`]: [{ HostIp: PUBLIC_HOST, HostPort: '' }] },
        Memory: memBytes,
        NanoCpus: nanoCpus,
        PidsLimit: 256,
        CapDrop: ['ALL'],
        SecurityOpt: ['no-new-privileges'],
        RestartPolicy: { Name: 'unless-stopped' },
        NetworkMode: 'bridge',
      },
    })
    info = await docker('GET', `/containers/${created.Id}/json`)
  }
  if (!info.State?.Running) {
    await docker('POST', `/containers/${encodeURIComponent(containerName(pluginId))}/start`)
    info = await docker('GET', `/containers/${encodeURIComponent(containerName(pluginId))}/json`)
  }
  const binding = info.NetworkSettings?.Ports?.[`${containerPort}/tcp`]?.[0]
  const hostPort = Number(binding?.HostPort)
  if (!hostPort) throw new Error('Docker 未分配宿主端口')
  await waitHealth(hostPort, healthPath)
  return {
    ok: true,
    pluginId,
    containerId: info.Id,
    hostPort,
    endpoint: endpointFor(hostPort),
    status: info.State?.Status || 'running',
    dataBytes: dirBytes(dataDir),
  }
}

async function readBody(req) {
  const chunks = []
  let size = 0
  for await (const chunk of req) {
    size += chunk.length
    if (size > 256 * 1024) throw new Error('body too large')
    chunks.push(chunk)
  }
  if (!size) return {}
  return JSON.parse(Buffer.concat(chunks).toString('utf8'))
}

function send(res, code, body) {
  const data = Buffer.from(JSON.stringify(body))
  res.writeHead(code, { 'Content-Type': 'application/json', 'Content-Length': data.length })
  res.end(data)
}

const server = http.createServer(async (req, res) => {
  try {
    const url = new URL(req.url, 'http://agent')
    if (url.pathname === '/healthz') return send(res, 200, { ok: true })
    const given = req.headers['x-agent-token'] || ''
    const a = Buffer.from(String(given))
    const b = Buffer.from(TOKEN)
    if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) {
      return send(res, 401, { ok: false, error: 'unauthorized' })
    }

    if (req.method === 'POST' && url.pathname === '/v1/images/scan') {
      const body = await readBody(req)
      return send(res, 200, await scanImage(body.image))
    }
    if (req.method === 'POST' && url.pathname === '/v1/services') {
      const body = await readBody(req)
      return send(res, 200, await startService(body))
    }
    const m = url.pathname.match(/^\/v1\/services\/([a-z0-9][a-z0-9._-]{2,48})(?:\/(stop|start|restart|logs))?$/)
    if (!m) return send(res, 404, { ok: false, error: 'not found' })
    const [, id, action] = m
    if (req.method === 'DELETE' && !action) {
      const info = await inspect(id)
      if (info) await docker('DELETE', `/containers/${encodeURIComponent(containerName(id))}?force=1`)
      let purged = false
      if (url.searchParams.get('purge') === '1') {
        fs.rmSync(path.join(DATA_DIR, id), { recursive: true, force: true })
        purged = true
      }
      return send(res, 200, { ok: true, removed: !!info, purged })
    }
    const info = await inspect(id)
    if (!info) return send(res, 404, { ok: false, error: 'service not found' })
    if (req.method === 'GET' && !action) {
      const ports = info.NetworkSettings?.Ports || {}
      const first = Object.values(ports).flat().find((p) => p?.HostPort)
      return send(res, 200, {
        ok: true, pluginId: id, status: info.State?.Status,
        image: info.Config?.Image,
        endpoint: first ? endpointFor(Number(first.HostPort)) : null,
        dataBytes: dirBytes(path.join(DATA_DIR, id)),
      })
    }
    if (req.method === 'POST' && action === 'stop') {
      await docker('POST', `/containers/${encodeURIComponent(containerName(id))}/stop?t=5`)
      return send(res, 200, { ok: true, status: 'stopped' })
    }
    if (req.method === 'POST' && action === 'start') {
      await docker('POST', `/containers/${encodeURIComponent(containerName(id))}/start`)
      return send(res, 200, { ok: true, status: 'running' })
    }
    if (req.method === 'POST' && action === 'restart') {
      await docker('POST', `/containers/${encodeURIComponent(containerName(id))}/restart?t=5`)
      const info2 = await inspect(id)
      const ports = info2?.NetworkSettings?.Ports || {}
      const first = Object.values(ports).flat().find((p) => p?.HostPort)
      return send(res, 200, {
        ok: true, status: info2?.State?.Status || 'running', restarting: true,
        endpoint: first ? endpointFor(Number(first.HostPort)) : null,
      })
    }
    if (req.method === 'GET' && action === 'logs') {
      const raw = await dockerRaw('GET', `/containers/${encodeURIComponent(containerName(id))}/logs?stdout=1&stderr=1&tail=200`)
      return send(res, 200, { ok: true, logs: decodeDockerLogs(raw).slice(-20000) })
    }
    return send(res, 405, { ok: false, error: 'method not allowed' })
  } catch (e) {
    send(res, 500, { ok: false, error: e.message })
  }
})

server.listen(PORT, BIND, () => {
  console.log(`[agent] listening on ${BIND}:${PORT}, data=${DATA_DIR}, allow=${IMAGE_ALLOW.join(',')}`)
})
