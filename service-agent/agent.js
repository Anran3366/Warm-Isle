import http from 'node:http'
import fs from 'node:fs'
import path from 'node:path'
import crypto from 'node:crypto'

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

if (!TOKEN || TOKEN.length < 24) {
  console.error('[agent] AGENT_TOKEN 未设置或过短，拒绝启动')
  process.exit(1)
}
if (!IMAGE_ALLOW.length) {
  console.error('[agent] AGENT_IMAGE_ALLOW 为空，拒绝启动（fail closed）')
  process.exit(1)
}
fs.mkdirSync(DATA_DIR, { recursive: true })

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

const safeId = (id) => /^[a-z0-9][a-z0-9._-]{2,48}$/.test(id)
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

  let info = await inspect(pluginId)
  if (info) {
    if (info.Config?.Image !== image) {
      await docker('DELETE', `/containers/${encodeURIComponent(containerName(pluginId))}?force=1`)
      info = null
    }
  }
  if (!info) {
    const envList = Object.entries(env)
      .filter(([k, v]) => /^[A-Z_][A-Z0-9_]{0,63}$/.test(k) && typeof v === 'string')
      .slice(0, 24)
      .map(([k, v]) => `${k}=${v}`)
    const created = await docker('POST', `/containers/create?name=${encodeURIComponent(containerName(pluginId))}`, {
      Image: image,
      Env: envList,
      ExposedPorts: { [`${containerPort}/tcp`]: {} },
      Labels: { 'nuanyu.managed': 'true', 'nuanyu.service': pluginId },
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

    if (req.method === 'POST' && url.pathname === '/v1/services') {
      const body = await readBody(req)
      return send(res, 200, await startService(body))
    }
    const m = url.pathname.match(/^\/v1\/services\/([a-z0-9][a-z0-9._-]{2,48})(?:\/(stop|start|logs))?$/)
    if (!m) return send(res, 404, { ok: false, error: 'not found' })
    const [, id, action] = m
    const info = await inspect(id)
    if (!info) return send(res, 404, { ok: false, error: 'service not found' })
    if (req.method === 'GET' && !action) {
      const ports = info.NetworkSettings?.Ports || {}
      const first = Object.values(ports).flat().find((p) => p?.HostPort)
      return send(res, 200, {
        ok: true, pluginId: id, status: info.State?.Status,
        endpoint: first ? endpointFor(Number(first.HostPort)) : null,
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
    if (req.method === 'GET' && action === 'logs') {
      const raw = await docker('GET', `/containers/${encodeURIComponent(containerName(id))}/logs?stdout=1&stderr=1&tail=200`)
      return send(res, 200, { ok: true, logs: String(raw.raw || '').slice(-20000) })
    }
    if (req.method === 'DELETE' && !action) {
      await docker('DELETE', `/containers/${encodeURIComponent(containerName(id))}?force=1`)
      return send(res, 200, { ok: true, removed: true })
    }
    return send(res, 405, { ok: false, error: 'method not allowed' })
  } catch (e) {
    send(res, 500, { ok: false, error: e.message })
  }
})

server.listen(PORT, BIND, () => {
  console.log(`[agent] listening on ${BIND}:${PORT}, data=${DATA_DIR}, allow=${IMAGE_ALLOW.join(',')}`)
})
