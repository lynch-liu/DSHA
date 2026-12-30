// t23：复现 navigate 序列并即时抓页面（设置页面诊断）
import { execFileSync } from 'node:child_process'
import net from 'node:net'
import { randomUUID } from 'node:crypto'
const serial = 'emulator-5554'
const adb = (args) => execFileSync('adb', ['-s', serial, ...args], { encoding: 'utf8', timeout: 30000 })
const pkg = 'com.dsh.shell'
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
// 1) 拉起应用
adb(['shell', 'am', 'start', '-n', `${pkg}/.MainActivity`])
await sleep(2500)
// 2) guest 解锁（若有）
const dump1 = adb(['shell', 'uiautomator', 'dump', '/dev/tty'])
const guestBtn = [...dump1.matchAll(/resource-id="([^"]*)"[^>]*text="([^"]*)"/g)].find((m) => /guest|访客/i.test(m[1] + m[2]))
if (guestBtn) { console.log('guest 按钮存在 →', guestBtn[2]); adb(['shell', 'input', 'tap', '540', '1200']) ; await sleep(1500) }
// 3) 深链进设置（引擎同款 intent flags）
adb(['shell', 'am', 'start', '-a', 'android.intent.action.VIEW', '-d', 'dshdroid://settings', '-p', pkg])
await sleep(4000)
// 4) 即时抓页面
const pages = JSON.parse(execFileSync('curl.exe', ['-s', 'http://127.0.0.1:9222/json'], { encoding: 'utf8', timeout: 15000 }))
console.log('pages:', (Array.isArray(pages) ? pages : []).map((p) => `${p.type}:${String(p.url).slice(0, 60)}`).join(' ; ') || '(empty)')
const page = (Array.isArray(pages) ? pages : []).filter((p) => p.type === 'page')[0]
console.log('activity:', (adb(['shell', 'dumpsys', 'activity', 'activities']).match(/ResumedActivity[^\n]*/)?.[0] || '?').slice(0, 110))
if (!page) process.exit(0)
const url = new URL(page.webSocketDebuggerUrl || 'ws://127.0.0.1:9222/')
console.log('ws url:', String(page.webSocketDebuggerUrl).slice(0, 80))
await new Promise((resolve) => {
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
    else { header = Buffer.alloc(4); header[0] = 0x81; header[1] = 0x80 | 126; header.writeUInt16BE(payload.length, 2) }
    const masked = Buffer.alloc(payload.length)
    for (let i = 0; i < payload.length; i++) masked[i] = payload[i] ^ mask[i % 4]
    ws.write(Buffer.concat([header, mask, masked]))
  }
  ws.on('data', (chunk) => {
    buf += chunk.toString('utf8')
    if (!upgraded) { const i = buf.indexOf('\r\n\r\n'); if (i === -1) return; upgraded = true; buf = buf.slice(i + 4) }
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
        console.log('page url:', page.url.slice(0, 100))
        console.log('title:', JSON.stringify(msg.result?.result?.value))
        console.log('innerText lines:', String(msg.result?.result?.value || '').length)
      }
      if (msg.id === 2) {
        const lines = String(msg.result?.result?.value || '').split('\n')
        console.log('innerText(' + lines.length + '):')
        console.log(lines.slice(0, 45).join('\n'))
        resolve()
      }
    } catch { /* ignore */ }
  })
  send({ id: 1, method: 'Runtime.evaluate', params: { expression: 'document.title + "\n" + document.body.innerText', returnByValue: true } })
  setTimeout(() => resolve(), 5000)
})
