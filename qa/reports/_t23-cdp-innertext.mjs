// t23：CDP 页面正文抓取（判断当前 WebView 是哪个页面）
import { execFileSync } from 'node:child_process'
import net from 'node:net'
import { randomUUID } from 'node:crypto'
const serial = 'emulator-5554'
const adb = (args) => execFileSync('adb', ['-s', serial, ...args], { encoding: 'utf8', timeout: 30000 })
const pages = JSON.parse(execFileSync('curl.exe', ['-s', 'http://127.0.0.1:9222/json'], { encoding: 'utf8', timeout: 15000 }))
const page = (Array.isArray(pages) ? pages : []).filter((p) => p.type === 'page' && /^https?:\/\//.test(p.url || ''))[0]
if (!page) { console.log('NO REAL PAGE'); process.exit(0) }
console.log('page url:', page.url.slice(0, 120))
const url = new URL(page.webSocketDebuggerUrl)
await new Promise((resolve, reject) => {
  const ws = net.connect(Number(url.port), url.hostname, () => {
    const key = Buffer.from(randomUUID()).toString('base64')
    ws.write(`GET ${url.pathname}${url.search} HTTP/1.1\r\nHost: ${url.host}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: ${key}\r\nSec-WebSocket-Version: 13\r\n\r\n`)
  })
  let upgraded = false, buf = ''
  const send = (obj) => {
    const payload = Buffer.from(JSON.stringify(obj))
    const mask = Buffer.from([0, 0, 0, 0])
    let header
    if (payload.length < 126) { header = Buffer.from([0x81, 0x80 | payload.length]) }
    else if (payload.length < 65536) { header = Buffer.alloc(4); header[0] = 0x81; header[1] = 0x80 | 126; header.writeUInt16BE(payload.length, 2) }
    else { header = Buffer.alloc(10); header[0] = 0x81; header[1] = 0x80 | 127; header.writeBigUInt64BE(BigInt(payload.length), 2) }
    const masked = Buffer.alloc(payload.length)
    for (let i = 0; i < payload.length; i++) masked[i] = payload[i] ^ mask[i % 4]
    ws.write(Buffer.concat([header, mask, masked]))
  }
  ws.on('data', (chunk) => {
    buf += chunk.toString('utf8')
    if (!upgraded) { const i = buf.indexOf('\r\n\r\n'); if (i === -1) return; upgraded = true; buf = buf.slice(i + 4) }
    // 解析一帧
    if (buf.length < 2) return
    const len = buf[1] & 0x7f
    let off = 2, pl = len
    if (len === 126) { if (buf.length < 4) return; pl = buf.readUInt16BE(2); off = 4 }
    if (buf.length < off + pl) return
    const payload = buf.slice(off, off + pl).toString('utf8')
    buf = buf.slice(off + pl)
    try {
      const msg = JSON.parse(payload)
      if (msg.id === 1) {
        console.log('title:', JSON.stringify(msg.result?.result?.value))
        console.log('innerText head:', JSON.stringify(String(msg.result?.result?.value).slice(0, 0)))
      }
      if (msg.id === 2) {
        console.log('innerText(' + String(msg.result?.result?.value).split('\n').length + ' lines):')
        console.log(String(msg.result?.result?.value).split('\n').slice(0, 40).join('\n'))
        resolve()
      }
    } catch { /* ping */ }
  })
  ws.on('error', reject)
  send({ id: 1, method: 'Runtime.evaluate', params: { expression: 'document.title', returnByValue: true } })
  setTimeout(() => { send({ id: 2, method: 'Runtime.evaluate', params: { expression: 'document.body.innerText', returnByValue: true } }) }, 700)
})
