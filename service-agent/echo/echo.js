const http = require('http')
const server = http.createServer((req, res) => {
  let body = ''
  req.on('data', (d) => { body += d })
  req.on('end', () => {
    res.setHeader('Content-Type', 'application/json')
    if (req.url === '/health') return res.end(JSON.stringify({ ok: true }))
    if (req.url === '/v1/invoke') {
      let params = {}
      try { params = JSON.parse(body || '{}').params || {} } catch {}
      return res.end(JSON.stringify({ ok: true, caption: 'echo:' + JSON.stringify(params) }))
    }
    res.statusCode = 404
    res.end(JSON.stringify({ ok: false, error: 'not found' }))
  })
})
server.listen(34001, '0.0.0.0')
