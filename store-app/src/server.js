import express from 'express'
import multer from 'multer'
import unzipper from 'unzipper'
import crypto from 'node:crypto'
import fs from 'node:fs'
import path from 'node:path'
import semver from 'semver'
import {
  db,
  now,
  audit,
  packagePath,
  readmePath,
  PKG_DIR,
  DATA_DIR,
} from './db.js'
import { healthCheck } from './verify.js'
import {
  storageEnabled, ensureBuckets, objectKey, putQuarantine,
  copyToApproved, getApprovedStream, storageStats, removeQuarantine,
  putAssetFile, getAssetStream, statAsset, removeObject,
} from './storage.js'
import { scanBuffer } from './scan.js'
import { rebuildIndex, getIndex, filterForClient } from './indexer.js'
import { PUBLIC_KEY_B64, KEY_ID, sendSigned, rotationChain } from './keys.js'
import { verifyTotp } from './totp.js'

const PORT = Number(process.env.PORT || 3500)
const HOST = process.env.STORE_HOST || '127.0.0.1'
const PUBLIC_BASE = (process.env.STORE_PUBLIC_BASE || `http://${HOST}:${PORT}`).replace(/\/$/, '')
const ADMIN_TOKEN = process.env.STORE_ADMIN_TOKEN || ''
const IP_SECRET = process.env.STORE_IP_SECRET || 'change-me'
const TOTP_SECRET = (process.env.STORE_TOTP_SECRET || '').trim()

if (!ADMIN_TOKEN || ADMIN_TOKEN.length < 16) {
  console.warn('[store] STORE_ADMIN_TOKEN 未设置或过短，管理接口将全部拒绝（请设置 16 位以上随机串）')
}
if (!TOTP_SECRET) {
  console.warn('[store] STORE_TOTP_SECRET 未设置，审核后台仅密码登录（建议运行 scripts/totp-setup.mjs 开启 2FA）')
}

const app = express()
app.disable('x-powered-by')
app.use(express.json({ limit: '1mb' }))
app.use((req, res, next) => {
  res.setHeader('X-Content-Type-Options', 'nosniff')
  res.setHeader('Referrer-Policy', 'strict-origin-when-cross-origin')
  next()
})


const CRC_TABLE = (() => {
  const t = new Uint32Array(256)
  for (let n = 0; n < 256; n++) {
    let c = n
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1
    t[n] = c >>> 0
  }
  return t
})()

function crc32(buf) {
  let c = 0xffffffff
  for (const b of buf) c = CRC_TABLE[(c ^ b) & 0xff] ^ (c >>> 8)
  return (c ^ 0xffffffff) >>> 0
}

function zipStore(files) {
  const locals = []
  const centrals = []
  let offset = 0
  for (const f of files) {
    const name = Buffer.from(f.name, 'utf8')
    const data = f.data
    const crc = crc32(data)
    const lh = Buffer.alloc(30)
    lh.writeUInt32LE(0x04034b50, 0)
    lh.writeUInt16LE(20, 4)
    lh.writeUInt16LE(0x0800, 6)
    lh.writeUInt16LE(0, 8)
    lh.writeUInt32LE(crc, 14)
    lh.writeUInt32LE(data.length, 18)
    lh.writeUInt32LE(data.length, 22)
    lh.writeUInt16LE(name.length, 26)
    lh.writeUInt16LE(0, 28)
    locals.push(lh, name, data)
    const ch = Buffer.alloc(46)
    ch.writeUInt32LE(0x02014b50, 0)
    ch.writeUInt16LE(20, 4)
    ch.writeUInt16LE(20, 6)
    ch.writeUInt16LE(0x0800, 8)
    ch.writeUInt16LE(0, 10)
    ch.writeUInt32LE(crc, 16)
    ch.writeUInt32LE(data.length, 20)
    ch.writeUInt32LE(data.length, 24)
    ch.writeUInt16LE(name.length, 28)
    ch.writeUInt16LE(0, 30)
    ch.writeUInt16LE(0, 32)
    ch.writeUInt16LE(0, 34)
    ch.writeUInt16LE(0, 36)
    ch.writeUInt32LE(0, 38)
    ch.writeUInt32LE(offset, 42)
    centrals.push(ch, name)
    offset += 30 + name.length + data.length
  }
  const cd = Buffer.concat(centrals)
  const eo = Buffer.alloc(22)
  eo.writeUInt32LE(0x06054b50, 0)
  eo.writeUInt16LE(0, 4)
  eo.writeUInt16LE(0, 6)
  eo.writeUInt16LE(files.length, 8)
  eo.writeUInt16LE(files.length, 10)
  eo.writeUInt32LE(cd.length, 12)
  eo.writeUInt32LE(offset, 16)
  eo.writeUInt16LE(0, 20)
  return Buffer.concat([...locals, cd, eo])
}

function hashFile(file) {
  return new Promise((resolve, reject) => {
    const h = crypto.createHash('sha256')
    const s = fs.createReadStream(file)
    s.on('data', (d) => h.update(d))
    s.on('error', reject)
    s.on('end', () => resolve(h.digest('hex')))
  })
}

const upload = multer({
  storage: multer.memoryStorage(),
  limits: { fileSize: 50 * 1024 * 1024, files: 1 },
})

const releaseUpload = multer({
  storage: multer.diskStorage({
    destination: (_req, _file, cb) => cb(null, path.join(DATA_DIR, 'tmp')),
    filename: (_req, _file, cb) =>
      cb(null, `release-${Date.now()}-${crypto.randomBytes(6).toString('hex')}`),
  }),
  limits: { fileSize: 4 * 1024 * 1024 * 1024, files: 1 },
})

const assetUpload = multer({
  storage: multer.diskStorage({
    destination: (_req, _file, cb) => cb(null, path.join(DATA_DIR, 'tmp')),
    filename: (_req, _file, cb) =>
      cb(null, `asset-${Date.now()}-${crypto.randomBytes(6).toString('hex')}`),
  }),
  limits: { fileSize: 2 * 1024 * 1024 * 1024, files: 1 },
})

const chunkUpload = multer({
  storage: multer.diskStorage({
    destination: (_req, _file, cb) => cb(null, path.join(DATA_DIR, 'tmp')),
    filename: (_req, _file, cb) =>
      cb(null, `chunk-${Date.now()}-${crypto.randomBytes(6).toString('hex')}`),
  }),
  limits: { fileSize: 64 * 1024 * 1024, files: 1 },
})

const UPLOAD_DIR = path.join(DATA_DIR, 'uploads')
fs.mkdirSync(UPLOAD_DIR, { recursive: true })
try {
  const cutoff = Date.now() - 24 * 3600_000
  for (const name of fs.readdirSync(UPLOAD_DIR)) {
    const dir = path.join(UPLOAD_DIR, name)
    if (fs.statSync(dir).mtimeMs < cutoff) fs.rmSync(dir, { recursive: true, force: true })
  }
} catch (e) {
  console.warn('[store] 清理过期上传会话失败:', e.message)
}

function uploadSession(id) {
  if (!/^[a-f0-9]{24}$/.test(String(id || ''))) return null
  const dir = path.join(UPLOAD_DIR, String(id))
  return fs.existsSync(dir) ? dir : null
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

const fail = (res, status, errors) => res.status(status).json({ ok: false, errors })
const err = (field, code, message) => ({ field, code, message })

/* ---------------------------------------------------------------- 鉴权 */

const SESSION_TTL = 12 * 3600_000
const LOCK_AFTER = 5
const LOCK_MS = 15 * 60_000
const adminSessions = new Map() // token -> expiresAt(ms)
const loginFails = new Map() // ip -> { fails, lockedUntil }

function clientIp(req) {
  const raw = req.get('X-Real-IP') || req.ip || ''
  return String(raw).replace(/^::ffff:/, '')
}

function newSession() {
  const token = crypto.randomBytes(32).toString('hex')
  adminSessions.set(token, Date.now() + SESSION_TTL)
  return token
}

function requireAdmin(req, res, next) {
  // 优先：登录会话（密码 + TOTP 换来）
  const bearer = (req.get('Authorization') || '').replace(/^Bearer\s+/i, '')
  if (bearer) {
    const exp = adminSessions.get(bearer)
    if (exp && exp > Date.now()) return next()
    if (exp) adminSessions.delete(bearer)
  }
  // 兜底：运维 token（走 SSH 隧道的脚本场景），每次使用都记审计
  const token = req.get('X-Admin-Token') || ''
  if (ADMIN_TOKEN && token.length === ADMIN_TOKEN.length &&
      crypto.timingSafeEqual(Buffer.from(token), Buffer.from(ADMIN_TOKEN))) {
    audit('admin', 'token-auth', req.path, { ip: clientIp(req) })
    return next()
  }
  return fail(res, 401, [err('auth', 'UNAUTHORIZED', '请先登录审核后台')])
}

/* ------------------------------------------------------------ 公开 API */

app.get('/healthz', (_req, res) => res.json({ ok: true, at: now() }))

app.get('/api/v1/index.json', (req, res) => {
  const idx = getIndex()
  const data = filterForClient(idx.body, {
    hostVersion: req.query.hostVersion,
    apiVersion: req.query.apiVersion,
  })
  // ETag 必须基于“过滤后的 body”，不能复用未过滤索引的 ETag：
  // 客户端升级 hostVersion 后带旧 ETag 会拿 304，继续看不到新兼容插件。
  const filteredBody = JSON.stringify(data)
  const etag = `"${crypto.createHash('sha256').update(filteredBody).digest('hex').slice(0, 32)}"`
  if (req.get('If-None-Match') === etag) return res.status(304).end()
  sendSigned(res, data, { ETag: etag, 'Cache-Control': 'public, max-age=300' })
})

// 宿主验签用公钥（公钥本身公开，防投毒靠的是私钥不出服务器）
app.get('/api/v1/pubkey', (_req, res) => {
  res.json({ algo: 'ed25519', keyId: KEY_ID, publicKey: PUBLIC_KEY_B64 })
})

// 轮换链：宿主用已信任的旧公钥逐条验签，自动采纳新公钥；不需要发版
app.get('/api/v1/keys/rotation', (_req, res) => {
  res.json({ schemaVersion: 1, currentKeyId: KEY_ID, chain: rotationChain() })
})

app.get('/api/v1/plugins/:id', (req, res) => {
  const p = db.prepare('SELECT * FROM plugins WHERE id=?').get(req.params.id)
  if (!p || p.status === 'blocked') return fail(res, 404, [err('id', 'NOT_FOUND', '插件不存在')])
  const versions = db
    .prepare(
      "SELECT version, runtime, api_version, min_host, sha256, size, manifest, readme, changelog, status, submitted_at, reviewed_at FROM versions WHERE plugin_id=? AND status IN ('approved','yanked') ORDER BY submitted_at DESC",
    )
    .all(p.id)
    .map((v) => ({
      version: v.version,
      runtime: v.runtime,
      apiVersion: v.api_version,
      minHostVersion: v.min_host,
      sha256: v.sha256,
      size: v.size,
      status: v.status,
      submittedAt: v.submitted_at,
      reviewedAt: v.reviewed_at,
      manifest: safeJson(v.manifest),
      readme: v.readme,
      changelog: v.changelog,
    }))
  res.json({
    id: p.id,
    name: p.name,
    summary: p.summary,
    status: p.status,
    downloads: p.downloads,
    versions: versions.filter((v) => v.status === 'approved'),
  })
})

app.get('/api/v1/plugins/:id/versions/:version', (req, res) => {
  const v = db
    .prepare("SELECT * FROM versions WHERE plugin_id=? AND version=? AND status='approved'")
    .get(req.params.id, req.params.version)
  if (!v) return fail(res, 404, [err('version', 'NOT_FOUND', '版本不存在或未上架')])
  res.json({
    pluginId: v.plugin_id,
    version: v.version,
    sha256: v.sha256,
    size: v.size,
    manifest: safeJson(v.manifest),
  })
})

const downloadBuckets = new Map()

function rateLimited(ip) {
  const minute = Math.floor(Date.now() / 60000)
  const key = `${ip}:${minute}`
  const n = (downloadBuckets.get(key) || 0) + 1
  downloadBuckets.set(key, n)
  if (downloadBuckets.size > 5000) {
    for (const k of downloadBuckets.keys()) {
      if (!k.endsWith(`:${minute}`)) downloadBuckets.delete(k)
    }
  }
  return n > 30
}

app.get('/api/v1/download/:id/:version', async (req, res) => {
  const { id, version } = req.params
  const ip = req.ip || req.socket.remoteAddress || '0.0.0.0'
  if (rateLimited(ip)) return fail(res, 429, [err('ip', 'RATE_LIMITED', '下载过于频繁')])

  const v = db
    .prepare("SELECT * FROM versions WHERE plugin_id=? AND version=? AND status='approved'")
    .get(id, version)
  if (!v) return fail(res, 404, [err('version', 'NOT_FOUND', '版本不存在或未上架')])
  const revoked = db
    .prepare('SELECT 1 FROM revocations WHERE plugin_id=? AND (version IS NULL OR version=?)')
    .get(id, version)
  if (revoked) return fail(res, 410, [err('version', 'REVOKED', '该版本已吊销')])

  const headers = {
    'Content-Type': 'application/zip',
    'Content-Disposition': `attachment; filename="${id}-${version}.zip"`,
    'X-Checksum-Sha256': v.sha256,
  }
  if (v.bucket === 'approved' && v.object_key && storageEnabled) {
    try {
      const stream = await getApprovedStream(v.object_key)
      console.log('[store] download from minio', v.object_key)
      res.setHeader('Content-Type', headers['Content-Type'])
      res.setHeader('Content-Disposition', headers['Content-Disposition'])
      res.setHeader('X-Checksum-Sha256', headers['X-Checksum-Sha256'])
      stream.on('error', () => {
        if (!res.headersSent) fail(res, 500, [err('file', 'STORAGE_READ_FAILED', '包体读取失败')])
        else res.destroy()
      })
      stream.pipe(res)
      return
    } catch (e) {
      console.warn('[store] MinIO 下载失败，尝试本地包:', e.message)
    }
  }

  const file = packagePath(id, version)
  if (!fs.existsSync(file)) return fail(res, 500, [err('file', 'MISSING_PACKAGE', '包体丢失')])

  // 下载量按 (plugin, version, ip_hash, day) 去重，不存原始 IP（文档 §6.8）
  const day = new Date().toISOString().slice(0, 10)
  const ipHash = crypto.createHmac('sha256', IP_SECRET).update(ip).digest('hex').slice(0, 32)
  const info = db
    .prepare(
      'INSERT OR IGNORE INTO downloads(plugin_id, version, ip_hash, day) VALUES (?,?,?,?)',
    )
    .run(id, version, ipHash, day)
  if (info.changes > 0) {
    db.prepare('UPDATE plugins SET downloads = downloads + 1 WHERE id=?').run(id)
  }

  res.setHeader('Content-Type', headers['Content-Type'])
  res.setHeader('Content-Disposition', headers['Content-Disposition'])
  res.setHeader('X-Checksum-Sha256', headers['X-Checksum-Sha256'])
  fs.createReadStream(file).pipe(res)
})

app.get('/api/v1/intents.json', (_req, res) => {
  const rows = db.prepare('SELECT * FROM intents ORDER BY id').all()
  res.json({
    schemaVersion: 1,
    generatedAt: now(),
    intents: rows.map((r) => ({
      id: r.id,
      description: r.description,
      exclusive: !!r.exclusive,
      reserved: !!r.reserved,
    })),
  })
})

app.get('/api/v1/revocations.json', (_req, res) => {
  const rows = db.prepare('SELECT * FROM revocations ORDER BY created_at DESC').all()
  // §6.8：吊销名单带签名；签名上线后宿主命中即停止触发（不卸载）
  sendSigned(res, {
    schemaVersion: 1,
    generatedAt: now(),
    revocations: rows.map((r) => ({
      pluginId: r.plugin_id,
      version: r.version,
      reason: r.reason,
      createdAt: r.created_at,
    })),
  })
})

/* ------------------------------------------------ 上架（任何部署实例都可投递，所有者审核） */

const OWNER_ID = 'owner'

/**
 * 上传包 → 体检 → 落盘 → 建/更新插件 → 写一条 pending 版本。
 * 只有管理员能调用；审核通过后才会进索引。
 */

function manifestAssetUrls(m) {
  const svc = m && m.service ? m.service : {}
  const out = []
  if (Array.isArray(svc.assets)) {
    for (const [i, a] of svc.assets.entries()) {
      if (a && a.url) out.push({ url: a.url, size: a.size, sha256: a.sha256,
        field: `manifest.service.assets[${i}]`, label: a.name || `asset-${i}` })
    }
  }
  if (svc.imageAsset && svc.imageAsset.url) {
    out.push({ url: svc.imageAsset.url, size: svc.imageAsset.size, sha256: svc.imageAsset.sha256,
      field: 'manifest.service.imageAsset', label: 'image' })
  }
  if (svc.bundle && svc.bundle.url) {
    out.push({ url: svc.bundle.url, size: svc.bundle.size, sha256: svc.bundle.sha256,
      field: 'manifest.service.bundle', label: 'release' })
  }
  return out
}

function assetIdFromUrl(url) {
  const m = String(url || '').match(/\/api\/v1\/assets\/(\d+)(?:\?|$)/)
  return m ? Number(m[1]) : null
}

function checkManifestAssets(m) {
  const errors = []
  for (const ref of manifestAssetUrls(m)) {
    const id = assetIdFromUrl(ref.url)
    if (id == null) continue
    const a = db.prepare('SELECT id,size,sha256 FROM assets WHERE id=?').get(id)
    if (!a) {
      errors.push(err(ref.field, 'ASSET_MISSING',
        `${ref.label} 引用的资产 #${id} 不存在；先把资产上传完再发布`))
      continue
    }
    if (ref.size && Number(ref.size) !== Number(a.size)) {
      errors.push(err(ref.field, 'ASSET_SIZE_MISMATCH',
        `${ref.label} 期望 ${ref.size}B，商店里是 ${a.size}B`))
    }
    if (ref.sha256 && String(ref.sha256).toLowerCase() !== String(a.sha256).toLowerCase()) {
      errors.push(err(ref.field, 'ASSET_SHA_MISMATCH', `${ref.label} sha256 与商店记录不一致`))
    }
  }
  return errors
}

function assetReferences(id) {
  const refs = []
  for (const row of db.prepare('SELECT plugin_id,version,status,manifest FROM versions').all()) {
    try {
      const m = JSON.parse(row.manifest)
      if (manifestAssetUrls(m).some((x) => assetIdFromUrl(x.url) === Number(id))) {
        refs.push({ pluginId: row.plugin_id, version: row.version, status: row.status })
      }
    } catch {}
  }
  return refs
}

async function ingestPackage(buffer, actor, publisher, ownerId = OWNER_ID, namespace = null) {
  let health
  try {
    health = await healthCheck(buffer)
  } catch (e) {
    return { status: 400, body: { ok: false, errors: [err('file', 'INSPECT_FAILED', '体检失败: ' + e.message)] } }
  }
  if (!health.ok) return { status: 422, body: { ok: false, errors: health.issues } }

  let scan
  try {
    scan = await scanBuffer(buffer)
  } catch (e) {
    scan = { ok: false, error: e.message }
  }
  if (!scan.ok) {
    const found = !!scan.found
    return {
      status: found ? 422 : 503,
      body: {
        ok: false,
        errors: [err('file', found ? 'MALWARE' : 'SCAN_UNAVAILABLE',
          found ? '扫描到恶意内容，已拒绝' : '病毒扫描服务不可用，请稍后再试')],
      },
    }
  }

  const m = health.pkg.manifest
  if (namespace && !String(m.id).startsWith(namespace + '.')) {
    return { status: 422, body: { ok: false, errors: [err('manifest.id', 'NAMESPACE', `插件 id 必须以 ${namespace}. 开头`)] } }
  }
  const assetIssues = checkManifestAssets(m)
  if (assetIssues.length) {
    return { status: 422, body: { ok: false, errors: assetIssues } }
  }
  const existing = db
    .prepare('SELECT * FROM versions WHERE plugin_id=? AND version=?')
    .get(m.id, m.version)
  if (existing && (existing.status === 'approved' || existing.status === 'yanked')) {
    return {
      status: 409,
      body: { ok: false, errors: [err('manifest.version', 'VERSION_FROZEN', '该版本已上架，必须升版本号再提交')] },
    }
  }
  if (existing) db.prepare('DELETE FROM versions WHERE id=?').run(existing.id)

  const key = objectKey(m.id, m.version)
  let bucket = null
  if (storageEnabled) {
    try {
      await putQuarantine(key, buffer)
      bucket = 'quarantine'
    } catch (e) {
      console.error('[store] MinIO 上传失败:', e.message)
      return {
        status: 503,
        body: { ok: false, errors: [err('file', 'STORAGE_UNAVAILABLE', '对象存储暂不可用，请稍后再试')] },
      }
    }
  } else {
    const dir = path.join(PKG_DIR, m.id)
    fs.mkdirSync(dir, { recursive: true })
    fs.writeFileSync(packagePath(m.id, m.version), buffer)
  }
  fs.mkdirSync(path.join(PKG_DIR, m.id), { recursive: true })
  if (health.pkg.readme) {
    fs.writeFileSync(readmePath(m.id, m.version), health.pkg.readme, 'utf8')
  }

  const ts = now()
  const owner = db.prepare('SELECT owner_id FROM plugins WHERE id=?').get(m.id)
  if (!owner) {
    db.prepare(
      'INSERT INTO plugins(id, owner_id, name, summary, status, latest, downloads, created_at, updated_at) VALUES (?,?,?,?,?,?,0,?,?)',
    ).run(m.id, ownerId, m.name, m.description, 'pending', null, ts, ts)
  } else {
    if (owner.owner_id !== ownerId) {
      return { status: 409, body: { ok: false, errors: [err('manifest.id', 'OWNER_MISMATCH', '这个插件属于其他作者')] } }
    }
    db.prepare('UPDATE plugins SET name=?, summary=?, updated_at=? WHERE id=?').run(
      m.name, m.description, ts, m.id,
    )
  }

  const info = db
    .prepare(
      'INSERT INTO versions(plugin_id, version, runtime, api_version, min_host, sha256, size, manifest, readme, status, submitted_at, publisher, changelog, bucket, object_key) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)',
    )
    .run(
      m.id, m.version, m.runtime, m.apiVersion, m.compat.minHostVersion,
      health.pkg.sha256, health.pkg.size, JSON.stringify(m), health.pkg.readme, 'pending', ts,
      publisher || null, health.pkg.changelog || null,
      bucket, storageEnabled ? key : null,
    )

  audit(actor, 'upload', m.id, { version: m.version, sha256: health.pkg.sha256, publisher: publisher || null })
  return {
    status: 200,
    body: {
      ok: true,
      submissionId: Number(info.lastInsertRowid),
      pluginId: m.id,
      version: m.version,
      sha256: health.pkg.sha256,
      status: 'pending',
    },
  }
}

// 任何部署了本项目的实例都可以投递；不需要注册。发布只进待审队列，
// 上架与否由所有者在自己的后台决定（§6.4）。
const publishHits = new Map() // ip -> [timestamps]
const PUBLISH_PER_HOUR = 5
const PUBLISH_PER_DAY = 20
const PENDING_CAP = 100


/* ------------------------------------------------------------ 作者 API */

app.post('/api/v1/author/apply', async (req, res) => {
  const ip = clientIp(req)
  const nowMs = Date.now()
  const hits = (applyHits.get(ip) || []).filter((t) => nowMs - t < 24 * 3600_000)
  if (hits.length >= APPLICATION_LIMIT) return fail(res, 429, [err('apply', 'LIMITED', '今天申请次数太多了')])
  const name = String(req.body?.name || '').trim().slice(0, 60)
  const account = String(req.body?.account || '').trim().slice(0, 100)
  const contact = String(req.body?.contact || '').trim().slice(0, 120)
  const reason = String(req.body?.reason || '').trim().slice(0, 500)
  if (!name || !account) return fail(res, 400, [err('name', 'MISSING', '名称和账号必填')])
  hits.push(nowMs); applyHits.set(ip, hits)
  const ts = now()
  const info = db.prepare(
    'INSERT INTO author_applications(name,account,contact,reason,status,created_at) VALUES(?,?,?,?,?,?)',
  ).run(name, account, contact || null, reason || null, 'pending', ts)
  const id = Number(info.lastInsertRowid)
  audit('author', 'apply', String(id), { name, account })
  res.json({ ok: true, applicationId: id, status: 'pending', message: '申请已提交，等商店所有者审核后会给你邀请码' })
})

app.post('/api/v1/author/register', (req, res) => {
  const code = String(req.body?.inviteCode || '').trim()
  const namespace = String(req.body?.namespace || '').trim()
  const name = String(req.body?.name || '').trim().slice(0, 60)
  const email = String(req.body?.email || '').trim().slice(0, 120)
  if (!code || !namespace || !name) return fail(res, 400, [err('invite', 'MISSING', '邀请码/命名空间/署名必填')])
  if (!/^[a-z0-9][a-z0-9_-]{2,24}$/.test(namespace)) {
    return fail(res, 400, [err('namespace', 'BAD', '命名空间只能是 3–25 位小写字母数字下划线')])
  }
  const app = db.prepare(
    "SELECT * FROM author_applications WHERE invite_code=? AND status='approved' AND used_at IS NULL",
  ).get(code)
  if (!app) return fail(res, 403, [err('invite', 'INVALID', '邀请码无效或已使用')])
  if (db.prepare('SELECT 1 FROM authors WHERE namespace=?').get(namespace)) {
    return fail(res, 409, [err('namespace', 'TAKEN', '这个命名空间已经被使用')])
  }
  const token = crypto.randomBytes(32).toString('hex')
  const id = 'a_' + crypto.randomBytes(8).toString('hex')
  db.prepare('INSERT INTO authors(id,namespace,name,email,token_hash,status,created_at) VALUES(?,?,?,?,?,?,?)')
    .run(id, namespace, name, email || null, sha256hex(token), 'active', now())
  db.prepare('UPDATE author_applications SET used_at=?,used_by=? WHERE id=?').run(now(), id, app.id)
  audit('author', 'register', id, { namespace })
  res.json({ ok: true, authorToken: token, author: { id, namespace, name } })
})

app.get('/api/v1/author/me', requireAuthor, (req, res) => {
  const a = req.author
  const plugins = db.prepare(
    'SELECT id,name,summary,status,latest,downloads,updated_at FROM plugins WHERE owner_id=? ORDER BY updated_at DESC',
  ).all(a.id)
  for (const p of plugins) {
    p.versions = db.prepare(
      'SELECT version,status,review_note,submitted_at FROM versions WHERE plugin_id=? ORDER BY submitted_at DESC',
    ).all(p.id)
  }
  res.json({ ok: true, author: publicAuthor(a), plugins })
})

app.post('/api/v1/author/upload', requireAuthor, upload.single('file'), async (req, res) => {
  if (!req.file) return fail(res, 400, [err('file', 'MISSING_FILE', '缺少 zip 文件')])
  const a = req.author
  const r = await ingestPackage(req.file.buffer, 'author', a.name, a.id, a.namespace)
  res.status(r.status).json(r.body)
})

app.post('/api/v1/author/plugins/:id/visibility', requireAuthor, (req, res) => {
  const id = String(req.params.id || '')
  const listed = req.body && req.body.listed === true
  const p = db.prepare('SELECT * FROM plugins WHERE id=?').get(id)
  if (!p) return fail(res, 404, [err('plugin', 'NOT_FOUND', '插件不存在')])
  if (p.owner_id !== req.author.id) return fail(res, 403, [err('plugin', 'FORBIDDEN', '只能操作自己的插件')])
  if (listed) {
    const n = db.prepare("SELECT COUNT(*) AS n FROM versions WHERE plugin_id=? AND status='approved'").get(id)
    if (!n || !n.n) return fail(res, 409, [err('plugin', 'NO_APPROVED', '没有已上架版本，不能重新上架')])
  }
  db.prepare('UPDATE plugins SET status=?, updated_at=? WHERE id=?').run(listed ? 'approved' : 'unlisted', now(), id)
  rebuildIndex()
  audit('author', listed ? 'list' : 'unlist', id, { author: req.author.id })
  res.json({ ok: true, listed })
})

app.post('/api/v1/author/token/rotate', requireAuthor, (req, res) => {
  const token = crypto.randomBytes(32).toString('hex')
  db.prepare('UPDATE authors SET token_hash=? WHERE id=?').run(sha256hex(token), req.author.id)
  res.json({ ok: true, authorToken: token })
})

/* ------------------------------------------------------------ 作者申请（所有者） */

app.get('/api/v1/admin/author-applications', requireAdmin, (_req, res) => {
  const rows = db.prepare(
    'SELECT id,name,account,contact,reason,status,invite_code,review_note,created_at,reviewed_at,used_at FROM author_applications ORDER BY id DESC LIMIT 200',
  ).all()
  res.json({ ok: true, applications: rows })
})

app.post('/api/v1/admin/author-applications/:id/review', requireAdmin, (req, res) => {
  const id = Number(req.params.id)
  const action = String(req.body?.action || '')
  const note = String(req.body?.note || '').slice(0, 500)
  const app = db.prepare('SELECT * FROM author_applications WHERE id=?').get(id)
  if (!app) return fail(res, 404, [err('application', 'NOT_FOUND', '申请不存在')])
  if (action === 'approve') {
    const code = 'INV-' + crypto.randomBytes(5).toString('hex').toUpperCase()
    db.prepare("UPDATE author_applications SET status='approved',invite_code=?,review_note=?,reviewed_at=? WHERE id=?")
      .run(code, note || null, now(), id)
    audit('admin', 'author-approve', String(id), {})
    res.json({ ok: true, status: 'approved', inviteCode: code })
  } else if (action === 'reject') {
    db.prepare("UPDATE author_applications SET status='rejected',review_note=?,reviewed_at=? WHERE id=?")
      .run(note || null, now(), id)
    audit('admin', 'author-reject', String(id), {})
    res.json({ ok: true, status: 'rejected' })
  } else {
    fail(res, 400, [err('action', 'BAD', 'action 必须是 approve 或 reject')])
  }
})

app.post('/api/v1/author/releases/:pluginId', requireAuthor, releaseUpload.single('file'), async (req, res) => {
  const pluginId = String(req.params.pluginId || '').trim()
  if (!req.file) return fail(res, 400, [err('file', 'MISSING', '没有收到 bundle 文件')])
  if (!/^[a-z0-9][a-z0-9._-]{1,63}$/i.test(pluginId)) {
    fs.unlink(req.file.path, () => {})
    return fail(res, 400, [err('pluginId', 'BAD_ID', 'pluginId 不合法')])
  }
  const author = req.author
  if (!pluginId.startsWith(author.namespace + '.')) {
    fs.unlink(req.file.path, () => {})
    return fail(res, 403, [err('pluginId', 'NAMESPACE', `只能发布 ${author.namespace}.* 下的插件`)])
  }
  try {
    const zip = await unzipper.Open.file(req.file.path)
    const manifestEntry = zip.files.find((f) => f.path === 'manifest.json' && f.type === 'File')
    if (!manifestEntry) return fail(res, 422, [err('manifest.json', 'MISSING', 'bundle 根目录缺少 manifest.json')])
    const manifest = JSON.parse((await manifestEntry.buffer()).toString('utf8'))
    if (String(manifest.id) !== pluginId) {
      return fail(res, 422, [err('manifest.id', 'ID_MISMATCH', `manifest.id=${manifest.id} 与路径 ${pluginId} 不一致`)])
    }
    if (!manifest.service || typeof manifest.service !== 'object') {
      return fail(res, 422, [err('manifest.service', 'NOT_SERVICE', '这个 bundle 不是 service 插件')])
    }
    const names = new Set(zip.files.map((f) => f.path))
    if (!names.has('checksums.json')) {
      return fail(res, 422, [err('checksums.json', 'MISSING', 'bundle 必须包含 checksums.json')])
    }
    if (![...names].some((n) => n === 'image.tar' || n.endsWith('/image.tar') || n.endsWith('.tar'))) {
      return fail(res, 422, [err('image.tar', 'MISSING', 'bundle 必须包含 image.tar')])
    }
    const size = fs.statSync(req.file.path).size
    const sha = await hashFile(req.file.path)
    const name = `releases/${manifest.version}/bundle.zip`
    const key = `${pluginId}/${name}`
    await putAssetFile(key, req.file.path, { 'X-Sha256': sha })
    const ts = now()
    const info = db.prepare(
      'INSERT INTO assets(plugin_id, name, size, sha256, bucket, object_key, created_at) VALUES (?,?,?,?,?,?,?)',
    ).run(pluginId, name, size, sha, 'nuanyu-assets', key, ts)
    const assetId = Number(info.lastInsertRowid)
    const url = `${PUBLIC_BASE}/api/v1/assets/${assetId}`
    manifest.service.bundle = { url, sha256: sha, size }
    delete manifest.service.assets
    delete manifest.service.imageAsset
    const files = [{ name: 'manifest.json', data: Buffer.from(JSON.stringify(manifest, null, 2)) }]
    for (const name2 of ['README.md', 'CHANGELOG.md', 'NOTICE.md']) {
      const e = zip.files.find((f) => f.path === name2 && f.type === 'File')
      if (e) files.push({ name: name2, data: await e.buffer() })
    }
    const pkg = zipStore(files)
    const r = await ingestPackage(pkg, 'bundle', author.name, author.id, author.namespace)
    if (r.status >= 300) {
      return res.status(r.status).json({ ...r.body, bundle: { url, sha256: sha, size } })
    }
    return res.status(r.status).json({
      ...r.body,
      bundle: { url, sha256: sha, size },
      assetId,
      message: 'bundle 已解析，插件版本已进入待审队列',
    })
  } catch (e) {
    console.error('[store] bundle 解析失败:', e)
    return fail(res, 422, [err('file', 'BUNDLE_BAD', 'bundle 解析失败: ' + e.message)])
  } finally {
    fs.unlink(req.file.path, () => {})
  }
})


app.get('/api/v1/admin/plugins', requireAdmin, (_req, res) => {
  const rows = db.prepare("SELECT id,name,summary,status,latest,downloads,updated_at FROM plugins ORDER BY updated_at DESC").all()
  res.json({ ok: true, plugins: rows })
})

app.post('/api/v1/admin/plugins/:id/visibility', requireAdmin, (req, res) => {
  const id = String(req.params.id || '')
  const listed = req.body && req.body.listed === true
  const p = db.prepare('SELECT * FROM plugins WHERE id=?').get(id)
  if (!p) return fail(res, 404, [err('plugin', 'NOT_FOUND', '插件不存在')])
  if (listed) {
    const n = db.prepare("SELECT COUNT(*) AS n FROM versions WHERE plugin_id=? AND status='approved'").get(id)
    if (!n || !n.n) return fail(res, 409, [err('plugin', 'NO_APPROVED', '没有已上架版本，不能重新上架')])
  }
  db.prepare('UPDATE plugins SET status=?, updated_at=? WHERE id=?').run(listed ? 'approved' : 'unlisted', now(), id)
  rebuildIndex()
  audit('admin', listed ? 'list' : 'unlist', id, {})
  res.json({ ok: true, listed })
})

app.post('/api/v1/publish/upload', upload.single('file'), async (req, res) => {
  if (!req.file) return fail(res, 400, [err('file', 'MISSING_FILE', '缺少 zip 文件')])
  const ip = clientIp(req)
  const nowMs = Date.now()
  const hits = (publishHits.get(ip) || []).filter((t) => nowMs - t < 24 * 3600_000)
  if (hits.filter((t) => nowMs - t < 3600_000).length >= PUBLISH_PER_HOUR ||
      hits.length >= PUBLISH_PER_DAY) {
    return fail(res, 429, [err('publish', 'PUBLISH_LIMITED', '发布太频繁，稍后再试')])
  }
  const pending = db.prepare("SELECT COUNT(*) AS n FROM versions WHERE status='pending'").get().n
  if (pending >= PENDING_CAP) {
    return fail(res, 429, [err('publish', 'QUEUE_FULL', '待审队列已满，请联系商店所有者')])
  }
  hits.push(nowMs)
  publishHits.set(ip, hits)
  const publisher = String(req.get('X-Publisher') || '').slice(0, 60)
  const r = await ingestPackage(req.file.buffer, 'publish', publisher)
  res.status(r.status).json(r.body)
})


function sha256hex(s) {
  return crypto.createHash('sha256').update(String(s)).digest('hex')
}

function requireAuthor(req, res, next) {
  const token = String(req.get('X-Author-Token') || '')
  if (!token) return fail(res, 401, [err('auth', 'AUTHOR_REQUIRED', '请先登录作者中心')])
  const a = db.prepare("SELECT * FROM authors WHERE token_hash=? AND status='active'").get(sha256hex(token))
  if (!a) return fail(res, 401, [err('auth', 'AUTHOR_INVALID', '作者 token 无效')])
  req.author = a
  next()
}

function publicAuthor(a) {
  return a ? { id: a.id, namespace: a.namespace, name: a.name, email: a.email || null } : null
}

const applyHits = new Map()
const APPLICATION_LIMIT = 3

/* ------------------------------------------------------------ 管理 API */

// 登录：密码（STORE_ADMIN_TOKEN）+ TOTP（STORE_TOTP_SECRET，未配置则只验密码）
// 同一 IP 连续失败 5 次锁 15 分钟（§6.9）
app.post('/api/v1/admin/login', (req, res) => {
  const ip = clientIp(req)
  const st = loginFails.get(ip)
  if (st?.lockedUntil && st.lockedUntil > Date.now()) {
    return fail(res, 429, [err('auth', 'LOCKED', `失败次数过多，${Math.ceil((st.lockedUntil - Date.now()) / 60000)} 分钟后再试`)])
  }
  const password = String(req.body?.password || '')
  const code = String(req.body?.code || '')
  const passOk = ADMIN_TOKEN && password.length === ADMIN_TOKEN.length &&
    crypto.timingSafeEqual(Buffer.from(password), Buffer.from(ADMIN_TOKEN))
  const totpOk = !TOTP_SECRET || verifyTotp(TOTP_SECRET, code)
  if (!passOk || !totpOk) {
    const cur = loginFails.get(ip) || { fails: 0, lockedUntil: 0 }
    cur.fails += 1
    if (cur.fails >= LOCK_AFTER) {
      cur.lockedUntil = Date.now() + LOCK_MS
      cur.fails = 0
      audit('admin', 'login-locked', ip, null)
    }
    loginFails.set(ip, cur)
    audit('admin', 'login-failed', ip, { passOk, totpOk })
    return fail(res, 401, [err('auth', 'BAD_CREDENTIALS', '密码或验证码不正确')])
  }
  loginFails.delete(ip)
  const token = newSession()
  audit('admin', 'login', ip, { totp: !!TOTP_SECRET })
  res.json({ ok: true, sessionToken: token, expiresIn: SESSION_TTL / 1000, totpRequired: !!TOTP_SECRET })
})

app.post('/api/v1/admin/logout', (req, res) => {
  const bearer = (req.get('Authorization') || '').replace(/^Bearer\s+/i, '')
  if (bearer) adminSessions.delete(bearer)
  res.json({ ok: true })
})

let storageCache = { at: 0, body: null }

app.get('/api/v1/admin/storage', requireAdmin, async (_req, res) => {
  if (!storageEnabled) {
    return res.json({ ok: false, storageEnabled: false })
  }
  if (storageCache.body && Date.now() - storageCache.at < 30_000) {
    return res.json(storageCache.body)
  }
  try {
    const body = await storageStats()
    storageCache = { at: Date.now(), body }
    res.json(body)
  } catch (e) {
    console.error('[store] MinIO 统计失败:', e.message)
    fail(res, 503, [err('storage', 'STATS_FAILED', '对象存储统计失败: ' + e.message)])
  }
})

app.post('/api/v1/admin/assets/:pluginId/multipart/init', requireAdmin, (req, res) => {
  const pluginId = String(req.params.pluginId || '')
  const name = String(req.body?.name || '')
  const size = Number(req.body?.size || 0)
  const sha256 = String(req.body?.sha256 || '').toLowerCase()
  if (!/^[a-z0-9][a-z0-9._-]{2,48}$/.test(pluginId)) {
    return fail(res, 400, [err('pluginId', 'BAD_PLUGIN_ID', 'pluginId 不合法')])
  }
  if (!/^[A-Za-z0-9._/-]{1,200}$/.test(name) || name.includes('..') || name.startsWith('/')) {
    return fail(res, 400, [err('name', 'BAD_ASSET_NAME', 'name 必须是不含 .. 的相对路径')])
  }
  if (!Number.isInteger(size) || size <= 0 || size > 4 * 1024 * 1024 * 1024) {
    return fail(res, 400, [err('size', 'BAD_ASSET_SIZE', 'size 需在 1–4GB')])
  }
  if (sha256 && !/^[a-f0-9]{64}$/.test(sha256)) {
    return fail(res, 400, [err('sha256', 'BAD_ASSET_SHA', 'sha256 必须是 64 位十六进制')])
  }
  const uploadId = crypto.randomBytes(12).toString('hex')
  const dir = path.join(UPLOAD_DIR, uploadId)
  fs.mkdirSync(dir, { recursive: true })
  fs.writeFileSync(path.join(dir, 'meta.json'), JSON.stringify({ pluginId, name, size, sha256, at: now() }))
  res.json({ ok: true, uploadId, chunkSize: 64 * 1024 * 1024 })
})

app.put('/api/v1/admin/assets/:pluginId/multipart/part', requireAdmin, chunkUpload.single('chunk'),
  (req, res) => {
    const pluginId = String(req.params.pluginId || '')
    const uploadId = String(req.query.uploadId || '')
    const partNumber = Number(req.query.partNumber || 0)
    const dir = uploadSession(uploadId)
    if (!dir) {
      if (req.file) fs.unlink(req.file.path, () => {})
      return fail(res, 404, [err('uploadId', 'SESSION_NOT_FOUND', '上传会话不存在或已过期')])
    }
    const meta = JSON.parse(fs.readFileSync(path.join(dir, 'meta.json'), 'utf8'))
    if (meta.pluginId !== pluginId) {
      if (req.file) fs.unlink(req.file.path, () => {})
      return fail(res, 403, [err('pluginId', 'PLUGIN_MISMATCH', '上传会话不属于该插件')])
    }
    if (!Number.isInteger(partNumber) || partNumber < 1 || partNumber > 10000) {
      if (req.file) fs.unlink(req.file.path, () => {})
      return fail(res, 400, [err('partNumber', 'BAD_PART', 'partNumber 需在 1–10000')])
    }
    if (!req.file) return fail(res, 400, [err('chunk', 'MISSING_CHUNK', '缺少分片文件')])
    const dest = path.join(dir, `${partNumber}.part`)
    try {
      fs.copyFileSync(req.file.path, dest)
      fs.unlink(req.file.path, () => {})
      res.json({ ok: true, partNumber, size: req.file.size })
    } catch (e) {
      fs.unlink(req.file.path, () => {})
      fail(res, 503, [err('chunk', 'PART_SAVE_FAILED', '分片保存失败: ' + e.message)])
    }
  })

app.put('/api/v1/admin/assets/:pluginId/multipart/rawpart', requireAdmin,
  express.raw({ type: 'application/octet-stream', limit: '64mb' }), (req, res) => {
    const pluginId = String(req.params.pluginId || '')
    const uploadId = String(req.query.uploadId || '')
    const partNumber = Number(req.query.partNumber || 0)
    const dir = uploadSession(uploadId)
    if (!dir) return fail(res, 404, [err('uploadId', 'SESSION_NOT_FOUND', '上传会话不存在或已过期')])
    const meta = JSON.parse(fs.readFileSync(path.join(dir, 'meta.json'), 'utf8'))
    if (meta.pluginId !== pluginId) return fail(res, 403, [err('pluginId', 'PLUGIN_MISMATCH', '上传会话不属于该插件')])
    if (!Number.isInteger(partNumber) || partNumber < 1 || partNumber > 10000) {
      return fail(res, 400, [err('partNumber', 'BAD_PART', 'partNumber 需在 1–10000')])
    }
    const body = Buffer.isBuffer(req.body) ? req.body : Buffer.alloc(0)
    if (!body.length) return fail(res, 400, [err('chunk', 'MISSING_CHUNK', '缺少分片数据')])
    fs.writeFileSync(path.join(dir, `${partNumber}.part`), body)
    res.json({ ok: true, partNumber, size: body.length })
  })

app.get('/api/v1/admin/assets/:pluginId/multipart/status', requireAdmin, (req, res) => {
  const uploadId = String(req.query.uploadId || '')
  const dir = uploadSession(uploadId)
  if (!dir) return fail(res, 404, [err('uploadId', 'SESSION_NOT_FOUND', '上传会话不存在或已过期')])
  const meta = JSON.parse(fs.readFileSync(path.join(dir, 'meta.json'), 'utf8'))
  const parts = fs.readdirSync(dir)
    .filter((f) => /^\d+\.part$/.test(f))
    .map((f) => ({ partNumber: Number(f.split('.')[0]), size: fs.statSync(path.join(dir, f)).size }))
    .sort((a, b) => a.partNumber - b.partNumber)
  res.json({ ok: true, uploadId, ...meta, parts })
})

app.post('/api/v1/admin/assets/:pluginId/multipart/complete', requireAdmin, async (req, res) => {
  const uploadId = String(req.body?.uploadId || '')
  const dir = uploadSession(uploadId)
  if (!dir) return fail(res, 404, [err('uploadId', 'SESSION_NOT_FOUND', '上传会话不存在或已过期')])
  const meta = JSON.parse(fs.readFileSync(path.join(dir, 'meta.json'), 'utf8'))
  const partFiles = fs.readdirSync(dir).filter((f) => /^\d+\.part$/.test(f))
  const numbers = partFiles.map((f) => Number(f.split('.')[0])).sort((a, b) => a - b)
  const max = numbers.length ? numbers[numbers.length - 1] : 0
  if (!max || numbers.length !== max || numbers[0] !== 1) {
    return fail(res, 409, [err('parts', 'PARTS_INCOMPLETE', `分片不连续：收到 ${numbers.join(',') || '无'}`)])
  }
  const merged = path.join(dir, 'merged.bin')
  const out = fs.createWriteStream(merged)
  try {
    for (const n of numbers) {
      const buf = fs.readFileSync(path.join(dir, `${n}.part`))
      out.write(buf)
    }
    out.end()
    await new Promise((resolve, reject) => {
      out.on('finish', resolve)
      out.on('error', reject)
    })
    const size = fs.statSync(merged).size
    if (size !== meta.size) throw new Error(`大小不一致 ${size}/${meta.size}`)
    const sha = await sha256File(merged)
    if (meta.sha256 && sha !== meta.sha256) throw new Error(`sha256 不一致 ${sha}`)
    const key = `${meta.pluginId}/${meta.name}`
    await putAssetFile(key, merged, { 'X-Sha256': sha })
    const info = db.prepare(
      'INSERT INTO assets(plugin_id, name, size, sha256, bucket, object_key, created_at) VALUES (?,?,?,?,?,?,?)',
    ).run(meta.pluginId, meta.name, size, sha, 'nuanyu-assets', key, now())
    const id = Number(info.lastInsertRowid)
    fs.rmSync(dir, { recursive: true, force: true })
    res.json({
      ok: true, id, pluginId: meta.pluginId, name: meta.name, size, sha256: sha,
      url: `${PUBLIC_BASE}/api/v1/assets/${id}`,
    })
  } catch (e) {
    fs.rmSync(dir, { recursive: true, force: true })
    console.error('[store] 分片合并失败:', e.message)
    fail(res, 422, [err('parts', 'MERGE_FAILED', '分片合并失败: ' + e.message)])
  }
})

app.delete('/api/v1/admin/assets/:pluginId/multipart', requireAdmin, (req, res) => {
  const uploadId = String(req.query.uploadId || '')
  const dir = uploadSession(uploadId)
  if (dir) fs.rmSync(dir, { recursive: true, force: true })
  res.json({ ok: true })
})

app.post('/api/v1/admin/assets/:pluginId', requireAdmin, assetUpload.single('file'), async (req, res) => {
  const pluginId = String(req.params.pluginId || '')
  const name = String(req.query.name || req.body?.name || '')
  if (!/^[a-z0-9][a-z0-9._-]{2,48}$/.test(pluginId)) {
    if (req.file) fs.unlink(req.file.path, () => {})
    return fail(res, 400, [err('pluginId', 'BAD_PLUGIN_ID', 'pluginId 不合法')])
  }
  if (!/^[A-Za-z0-9._/-]{1,200}$/.test(name) || name.includes('..') || name.startsWith('/')) {
    if (req.file) fs.unlink(req.file.path, () => {})
    return fail(res, 400, [err('name', 'BAD_ASSET_NAME', 'name 必须是不含 .. 的相对路径')])
  }
  if (!req.file) return fail(res, 400, [err('file', 'MISSING_FILE', '缺少资产文件')])
  const tmp = req.file.path
  try {
    const sha = await sha256File(tmp)
    const key = `${pluginId}/${name}`
    await putAssetFile(key, tmp, { 'X-Sha256': sha })
    const info = db.prepare(
      'INSERT INTO assets(plugin_id, name, size, sha256, bucket, object_key, created_at) VALUES (?,?,?,?,?,?,?)',
    ).run(pluginId, name, req.file.size, sha, 'nuanyu-assets', key, now())
    const id = Number(info.lastInsertRowid)
    res.json({
      ok: true, id, pluginId, name, size: req.file.size, sha256: sha,
      url: `${PUBLIC_BASE}/api/v1/assets/${id}`,
    })
  } catch (e) {
    console.error('[store] 资产上传失败:', e.message)
    fail(res, 503, [err('file', 'ASSET_UPLOAD_FAILED', '资产上传失败: ' + e.message)])
  } finally {
    fs.unlink(tmp, () => {})
  }
})

app.get('/api/v1/admin/assets', requireAdmin, (req, res) => {
  const pluginId = String(req.query.pluginId || '')
  const rows = pluginId
    ? db.prepare('SELECT id, plugin_id, name, size, sha256, created_at FROM assets WHERE plugin_id=? ORDER BY id DESC').all(pluginId)
    : db.prepare('SELECT id, plugin_id, name, size, sha256, created_at FROM assets ORDER BY id DESC LIMIT 200').all()
  res.json({
    ok: true,
    items: rows.map((r) => ({
      id: r.id, pluginId: r.plugin_id, name: r.name, size: r.size,
      sha256: r.sha256, createdAt: r.created_at,
      url: `${PUBLIC_BASE}/api/v1/assets/${r.id}`,
    })),
  })
})

app.delete('/api/v1/admin/assets/:id', requireAdmin, async (req, res) => {
  const id = Number(req.params.id)
  const a = db.prepare('SELECT * FROM assets WHERE id=?').get(id)
  if (!a) return fail(res, 404, [err('asset', 'NOT_FOUND', '资产不存在')])
  const refs = assetReferences(id)
  if (refs.length) {
    const used = refs.map((r) => `${r.pluginId}@${r.version}`).join('、')
    return fail(res, 409, [err('asset', 'ASSET_IN_USE',
      `资产 #${id} 仍被 ${used} 引用，不能删除；先下架/换版本再处理`)])
  }
  try {
    await removeObject(a.object_key)
    db.prepare('DELETE FROM assets WHERE id=?').run(id)
    res.json({ ok: true })
  } catch (e) {
    fail(res, 503, [err('asset', 'DELETE_FAILED', '删除资产失败: ' + e.message)])
  }
})

app.get('/api/v1/assets/:id', async (req, res) => {
  const id = Number(req.params.id)
  const a = db.prepare('SELECT * FROM assets WHERE id=?').get(id)
  if (!a) return fail(res, 404, [err('asset', 'NOT_FOUND', '资产不存在')])
  try {
    const stat = await statAsset(a.object_key)
    res.setHeader('Content-Type', 'application/octet-stream')
    res.setHeader('Accept-Ranges', 'bytes')
    res.setHeader('Content-Disposition', `attachment; filename="${a.name.split('/').pop()}"`)
    res.setHeader('X-Checksum-Sha256', a.sha256)
    const range = String(req.headers.range || '')
    const m = /^bytes=(\d+)-(\d*)$/.exec(range)
    let opts = {}
    if (m) {
      const start = Number(m[1])
      const end = m[2] ? Math.min(Number(m[2]), stat.size - 1) : stat.size - 1
      if (start > end || start >= stat.size) {
        res.status(416).setHeader('Content-Range', `bytes */${stat.size}`)
        return res.end()
      }
      opts = { Start: start, End: end }
      res.status(206)
      res.setHeader('Content-Range', `bytes ${start}-${end}/${stat.size}`)
      res.setHeader('Content-Length', String(end - start + 1))
    } else {
      res.setHeader('Content-Length', String(stat.size))
    }
    const stream = await getAssetStream(a.object_key, opts)
    stream.on('error', () => res.destroy())
    stream.pipe(res)
  } catch (e) {
    fail(res, 503, [err('asset', 'READ_FAILED', '资产读取失败: ' + e.message)])
  }
})


app.post('/api/v1/admin/releases/:pluginId', requireAdmin, releaseUpload.single('file'), async (req, res) => {
  const pluginId = String(req.params.pluginId || '').trim()
  if (!req.file) return fail(res, 400, [err('file', 'MISSING', '没有收到 bundle 文件')])
  if (!/^[a-z0-9][a-z0-9._-]{1,63}$/i.test(pluginId)) {
    fs.unlink(req.file.path, () => {})
    return fail(res, 400, [err('pluginId', 'BAD_ID', 'pluginId 不合法')])
  }
  try {
    const zip = await unzipper.Open.file(req.file.path)
    const manifestEntry = zip.files.find((f) => f.path === 'manifest.json' && f.type === 'File')
    if (!manifestEntry) return fail(res, 422, [err('manifest.json', 'MISSING', 'bundle 根目录缺少 manifest.json')])
    const manifest = JSON.parse((await manifestEntry.buffer()).toString('utf8'))
    if (String(manifest.id) !== pluginId) {
      return fail(res, 422, [err('manifest.id', 'ID_MISMATCH', `manifest.id=${manifest.id} 与路径 ${pluginId} 不一致`)])
    }
    if (!manifest.service || typeof manifest.service !== 'object') {
      return fail(res, 422, [err('manifest.service', 'NOT_SERVICE', '这个 bundle 不是 service 插件')])
    }
    const names = new Set(zip.files.map((f) => f.path))
    if (!names.has('checksums.json')) {
      return fail(res, 422, [err('checksums.json', 'MISSING', 'bundle 必须包含 checksums.json')])
    }
    if (![...names].some((n) => n === 'image.tar' || n.endsWith('/image.tar') || n.endsWith('.tar'))) {
      return fail(res, 422, [err('image.tar', 'MISSING', 'bundle 必须包含 image.tar')])
    }
    const size = fs.statSync(req.file.path).size
    const sha = await hashFile(req.file.path)
    const name = `releases/${manifest.version}/bundle.zip`
    const key = `${pluginId}/${name}`
    await putAssetFile(key, req.file.path, { 'X-Sha256': sha })
    const ts = now()
    const info = db.prepare(
      'INSERT INTO assets(plugin_id, name, size, sha256, bucket, object_key, created_at) VALUES (?,?,?,?,?,?,?)',
    ).run(pluginId, name, size, sha, 'nuanyu-assets', key, ts)
    const assetId = Number(info.lastInsertRowid)
    const url = `${PUBLIC_BASE}/api/v1/assets/${assetId}`
    manifest.service.bundle = { url, sha256: sha, size }
    delete manifest.service.assets
    delete manifest.service.imageAsset
    const files = [{ name: 'manifest.json', data: Buffer.from(JSON.stringify(manifest, null, 2)) }]
    for (const name2 of ['README.md', 'CHANGELOG.md', 'NOTICE.md']) {
      const e = zip.files.find((f) => f.path === name2 && f.type === 'File')
      if (e) files.push({ name: name2, data: await e.buffer() })
    }
    const pkg = zipStore(files)
    const r = await ingestPackage(pkg, 'bundle', 'admin')
    if (r.status >= 300) {
      return res.status(r.status).json({ ...r.body, bundle: { url, sha256: sha, size } })
    }
    return res.status(r.status).json({
      ...r.body,
      bundle: { url, sha256: sha, size },
      assetId,
      message: 'bundle 已解析，插件版本已进入待审队列',
    })
  } catch (e) {
    console.error('[store] bundle 解析失败:', e)
    return fail(res, 422, [err('file', 'BUNDLE_BAD', 'bundle 解析失败: ' + e.message)])
  } finally {
    fs.unlink(req.file.path, () => {})
  }
})


app.get('/api/v1/admin/plugins', requireAdmin, (_req, res) => {
  const rows = db.prepare("SELECT id,name,summary,status,latest,downloads,updated_at FROM plugins ORDER BY updated_at DESC").all()
  res.json({ ok: true, plugins: rows })
})

app.post('/api/v1/admin/plugins/:id/visibility', requireAdmin, (req, res) => {
  const id = String(req.params.id || '')
  const listed = req.body && req.body.listed === true
  const p = db.prepare('SELECT * FROM plugins WHERE id=?').get(id)
  if (!p) return fail(res, 404, [err('plugin', 'NOT_FOUND', '插件不存在')])
  if (listed) {
    const n = db.prepare("SELECT COUNT(*) AS n FROM versions WHERE plugin_id=? AND status='approved'").get(id)
    if (!n || !n.n) return fail(res, 409, [err('plugin', 'NO_APPROVED', '没有已上架版本，不能重新上架')])
  }
  db.prepare('UPDATE plugins SET status=?, updated_at=? WHERE id=?').run(listed ? 'approved' : 'unlisted', now(), id)
  rebuildIndex()
  audit('admin', listed ? 'list' : 'unlist', id, {})
  res.json({ ok: true, listed })
})

app.get('/api/v1/admin/pending', requireAdmin, (_req, res) => {
  const rows = db
    .prepare(
      "SELECT v.*, p.name, p.summary, a.namespace, a.name AS author_name, a.email FROM versions v JOIN plugins p ON p.id=v.plugin_id JOIN authors a ON a.id=p.owner_id WHERE v.status='pending' ORDER BY v.submitted_at ASC",
    )
    .all()
  res.json({
    ok: true,
    items: rows.map((r) => ({
      submissionId: r.id,
      pluginId: r.plugin_id,
      name: r.name,
      summary: r.summary,
      version: r.version,
      runtime: r.runtime,
      apiVersion: r.api_version,
      minHostVersion: r.min_host,
      sha256: r.sha256,
      size: r.size,
      submittedAt: r.submitted_at,
      author: { namespace: r.namespace, name: r.author_name, email: r.email },
      publisher: r.publisher || null,
      manifest: safeJson(r.manifest),
      readme: r.readme,
      downloadUrl: `${PUBLIC_BASE}/api/v1/download/${r.plugin_id}/${r.version}`,
    })),
  })
})

app.post('/api/v1/admin/review/:submissionId', requireAdmin, async (req, res) => {
  const id = Number(req.params.submissionId)
  const action = req.body?.action
  const note = String(req.body?.note || '')
  if (!['approve', 'reject'].includes(action)) {
    return fail(res, 400, [err('action', 'BAD_ACTION', 'action 只能是 approve / reject')])
  }
  const v = db.prepare('SELECT * FROM versions WHERE id=?').get(id)
  if (!v) return fail(res, 404, [err('submissionId', 'NOT_FOUND', '提交不存在')])
  if (v.status !== 'pending') {
    return fail(res, 409, [err('submissionId', 'NOT_PENDING', '该提交已处理')])
  }

  let nextBucket = v.bucket
  if (action === 'approve' && v.bucket === 'quarantine' && v.object_key && storageEnabled) {
    try {
      await copyToApproved(v.object_key)
      await removeQuarantine(v.object_key)
      nextBucket = 'approved'
    } catch (e) {
      console.error('[store] 审核通过时复制 MinIO 对象失败:', e.message)
      return fail(res, 503, [err('file', 'STORAGE_UNAVAILABLE', '对象存储暂不可用，暂时不能上架')])
    }
  }
  const ts = now()
  if (action === 'approve') {
    db.prepare("UPDATE versions SET status='approved', review_note=?, reviewed_at=?, bucket=? WHERE id=?").run(
      note || null,
      ts,
      nextBucket,
      id,
    )
    const approved = db
      .prepare("SELECT version FROM versions WHERE plugin_id=? AND status='approved'")
      .all(v.plugin_id)
      .map((r) => r.version)
      .filter((x) => semver.valid(x))
      .sort(semver.rcompare)
    db.prepare("UPDATE plugins SET status='approved', latest=?, updated_at=? WHERE id=?").run(
      approved[0] || null,
      ts,
      v.plugin_id,
    )
    rebuildIndex()
  } else {
    db.prepare("UPDATE versions SET status='rejected', review_note=?, reviewed_at=? WHERE id=?").run(
      note || null,
      ts,
      id,
    )
    const left = db
      .prepare("SELECT COUNT(*) AS n FROM versions WHERE plugin_id=? AND status IN ('approved','pending')")
      .get(v.plugin_id).n
    if (left === 0) {
      db.prepare("UPDATE plugins SET status='rejected', updated_at=? WHERE id=?").run(ts, v.plugin_id)
    }
  }

  audit('admin', 'review:' + action, v.plugin_id, { version: v.version, note })
  res.json({ ok: true })
})

app.post('/api/v1/admin/yank/:pluginId', requireAdmin, (req, res) => {
  const p = db.prepare('SELECT * FROM plugins WHERE id=?').get(req.params.pluginId)
  if (!p) return fail(res, 404, [err('pluginId', 'NOT_FOUND', '插件不存在')])
  const version = req.body?.version || null
  if (version) {
    db.prepare("UPDATE versions SET status='yanked' WHERE plugin_id=? AND version=?").run(p.id, version)
  } else {
    db.prepare("UPDATE versions SET status='yanked' WHERE plugin_id=?").run(p.id)
    db.prepare("UPDATE plugins SET status='yanked' WHERE id=?").run(p.id)
  }
  rebuildIndex()
  audit('admin', 'yank', p.id, { version })
  res.json({ ok: true })
})

app.post('/api/v1/admin/revoke', requireAdmin, (req, res) => {
  const pluginId = String(req.body?.pluginId || '')
  const version = req.body?.version || null
  const reason = String(req.body?.reason || '').trim()
  if (!pluginId || !reason) {
    return fail(res, 400, [err('pluginId', 'MISSING', 'pluginId 与 reason 必填')])
  }
  db.prepare('INSERT INTO revocations(plugin_id, version, reason, created_at) VALUES (?,?,?,?)').run(
    pluginId,
    version,
    reason,
    now(),
  )
  rebuildIndex()
  audit('admin', 'revoke', pluginId, { version, reason })
  res.json({ ok: true })
})

app.post('/api/v1/admin/unrevoke', requireAdmin, (req, res) => {
  const pluginId = String(req.body?.pluginId || '')
  const version = req.body?.version || null
  if (!pluginId) {
    return fail(res, 400, [err('pluginId', 'MISSING', 'pluginId 必填')])
  }
  const info = version
    ? db.prepare('DELETE FROM revocations WHERE plugin_id=? AND version=?').run(pluginId, version)
    : db.prepare('DELETE FROM revocations WHERE plugin_id=?').run(pluginId)
  rebuildIndex()
  audit('admin', 'unrevoke', pluginId, { version, removed: info.changes })
  res.json({ ok: true, removed: info.changes })
})

app.get('/api/v1/admin/revocations', requireAdmin, (_req, res) => {
  res.json({
    ok: true,
    items: db.prepare('SELECT * FROM revocations ORDER BY created_at DESC').all(),
  })
})

app.get('/api/v1/admin/stats', requireAdmin, (_req, res) => {
  const one = (sql) => db.prepare(sql).get().n
  res.json({
    ok: true,
    plugins: one("SELECT COUNT(*) AS n FROM plugins WHERE status='approved'"),
    pending: one("SELECT COUNT(*) AS n FROM versions WHERE status='pending'"),
    rejected: one("SELECT COUNT(*) AS n FROM versions WHERE status='rejected'"),
    authors: one('SELECT COUNT(*) AS n FROM authors'),
    downloads: one('SELECT COUNT(*) AS n FROM downloads'),
    revocations: one('SELECT COUNT(*) AS n FROM revocations'),
  })
})

app.get('/api/v1/admin/audit', requireAdmin, (req, res) => {
  const limit = Math.min(Number(req.query.limit || 100), 500)
  res.json({
    ok: true,
    items: db.prepare('SELECT * FROM audit_log ORDER BY id DESC LIMIT ?').all(limit),
  })
})

/* --------------------------------------------------------------- 静态页 */

app.use('/author', express.static(path.join(import.meta.dirname, '..', 'author')))
app.use('/owner', express.static(path.join(import.meta.dirname, '..', 'owner')))
app.use('/admin', express.static(path.join(import.meta.dirname, '..', 'admin')))
app.use('/', express.static(path.join(import.meta.dirname, '..', 'public')))

app.use((e, _req, res, _next) => {
  if (e?.code === 'LIMIT_FILE_SIZE') {
    return fail(res, 413, [err('file', 'TOO_LARGE', '包体超过 50MB')])
  }
  console.error('[store]', e)
  fail(res, 500, [err('server', 'INTERNAL', e.message || '服务端错误')])
})

function safeJson(s) {
  try {
    return JSON.parse(s)
  } catch {
    return null
  }
}

async function migrateLocalPackages() {
  if (!storageEnabled) return
  const rows = db.prepare('SELECT * FROM versions WHERE object_key IS NULL').all()
  let moved = 0
  for (const v of rows) {
    const file = packagePath(v.plugin_id, v.version)
    if (!fs.existsSync(file)) continue
    try {
      const buffer = fs.readFileSync(file)
      const key = objectKey(v.plugin_id, v.version)
      await putQuarantine(key, buffer)
      if (v.status === 'approved' || v.status === 'yanked') {
        await copyToApproved(key)
      }
      db.prepare('UPDATE versions SET bucket=?, object_key=? WHERE id=?').run(
        v.status === 'approved' || v.status === 'yanked' ? 'approved' : 'quarantine',
        key,
        v.id,
      )
      moved += 1
    } catch (e) {
      console.warn('[store] 迁移本地包失败', v.plugin_id, v.version, e.message)
    }
  }
  if (moved) console.log(`[store] migrated ${moved} local packages to MinIO`)
}

rebuildIndex()
app.listen(PORT, HOST, () => {
  console.log(`[store] listening on http://${HOST}:${PORT}  data=${DATA_DIR}  public=${PUBLIC_BASE}`)
  ensureBuckets()
    .then(migrateLocalPackages)
    .catch((e) => console.warn('[store] MinIO 初始化失败:', e.message))
})
