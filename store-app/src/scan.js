import net from 'node:net'

const HOST = process.env.CLAMAV_HOST || '127.0.0.1'
const PORT = Number(process.env.CLAMAV_PORT || 3310)
const REQUIRED = String(process.env.CLAMAV_REQUIRED || 'true') === 'true'
const TIMEOUT_MS = Number(process.env.CLAMAV_TIMEOUT_MS || 45000)

/**
 * 用 clamd 的 zINSTREAM 协议扫描内存里的 zip，不落临时文件。
 * 返回 { ok, skipped, found, raw, error }；FOUND 时 ok=false/found=true。
 */
export function scanBuffer(buffer) {
  if (!PORT) return Promise.resolve({ ok: true, skipped: true })
  return new Promise((resolve) => {
    const chunks = []
    const socket = net.createConnection({ host: HOST, port: PORT })
    let settled = false
    const done = (result) => {
      if (settled) return
      settled = true
      socket.destroy()
      resolve(result)
    }

    socket.setTimeout(TIMEOUT_MS)
    socket.on('connect', () => {
      socket.write('zINSTREAM\0')
      const CHUNK = 64 * 1024
      for (let i = 0; i < buffer.length; i += CHUNK) {
        const part = buffer.subarray(i, i + CHUNK)
        const len = Buffer.alloc(4)
        len.writeUInt32BE(part.length, 0)
        socket.write(len)
        socket.write(part)
      }
      socket.write(Buffer.from([0, 0, 0, 0]))
    })
    socket.on('data', (d) => chunks.push(d))
    socket.on('end', () => {
      const raw = Buffer.concat(chunks).toString('utf8').replace(/\0/g, '').trim()
      const found = /FOUND/i.test(raw)
      done({ ok: !found, found, raw })
    })
    socket.on('timeout', () => done({ ok: false, error: 'clamd timeout' }))
    socket.on('error', (e) => {
      if (REQUIRED) done({ ok: false, error: e.message })
      else done({ ok: true, skipped: true, error: e.message })
    })
  })
}

export const clamavRequired = REQUIRED
