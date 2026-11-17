import http from 'node:http'
import fs from 'node:fs'
import path from 'node:path'

const PORT = Number(process.env.MOCK_PORT || 18765)
const MODE_FILE = path.join('data', 'tmp', 'mock-face-mode.txt')
const ANCHOR = path.join('data', 'tmp', 'face-anchor')
const FILES = {
  detect: path.join(ANCHOR, 'yunet.onnx'),
  embed: path.join(ANCHOR, 'buffalo_sc.zip')
}

function mode() {
  try {
    return fs.readFileSync(MODE_FILE, 'utf8').trim() || 'html'
  } catch {
    return 'html'
  }
}

const server = http.createServer((req, res) => {
  const kind = req.url && req.url.includes('embed') ? 'embed' : 'detect'
  const current = mode()

  if (current === 'partial' && kind === 'embed') {
    res.writeHead(500, { 'Content-Type': 'application/json' })
    res.end('{"error":"injected"}')
    return
  }
  if (current === 'html') {
    res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' })
    res.end('<html>' + 'x'.repeat(2000) + '</html>')
    return
  }
  if (current === 'short') {
    const body = Buffer.alloc(300, 0x41)
    res.writeHead(200, { 'Content-Type': 'application/octet-stream', 'Content-Length': body.length })
    res.end(body)
    return
  }
  if (current === 'bad') {
    const body = Buffer.alloc(4096, 0x42)
    res.writeHead(200, { 'Content-Type': 'application/octet-stream', 'Content-Length': body.length })
    res.end(body)
    return
  }
  if (current === 'slow') {
    res.writeHead(200, { 'Content-Type': 'application/octet-stream' })
    const timer = setInterval(() => res.write(Buffer.alloc(64 * 1024, 0x43)), 200)
    req.on('close', () => clearInterval(timer))
    return
  }
  if (current === 'hang') {
    res.writeHead(200, { 'Content-Type': 'application/octet-stream' })
    return
  }
  if (current === 'ok' || current === 'partial') {
    const file = FILES[kind]
    if (!fs.existsSync(file)) {
      res.writeHead(500)
      res.end()
      return
    }
    const body = fs.readFileSync(file)
    res.writeHead(200, { 'Content-Type': 'application/octet-stream', 'Content-Length': body.length })
    res.end(body)
    return
  }
  res.writeHead(500)
  res.end()
})

server.listen(PORT, '127.0.0.1', () => console.log(`mock-face-source on 127.0.0.1:${PORT}`))