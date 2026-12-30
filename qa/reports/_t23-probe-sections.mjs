// t23：设置页 sections 口径探针（CDP innerText + heading 结构）
import { execFileSync } from 'node:child_process'
import net from 'node:net'
import { randomUUID } from 'node:crypto'

const serial = 'emulator-5554'
const adb = (args) => execFileSync('adb', ['-s', serial, ...args], { encoding: 'utf8', timeout: 60000 })
const pkg = 'com.dsh.shell'

adb(['shell', 'am', 'start', '-a', 'android.intent.action.VIEW', '-d', 'dshdroid://settings', '-p', pkg])
await new Promise((r) => setTimeout(r, 6000))
const pid = (adb(['shell', 'pidof', pkg]).out || '').split(/\s+/)[0]
adb(['forward', '--remove', 'tcp:9223']).catch?.(() => {})
const sock = (adb(['shell', 'cat', '/proc/net/unix']).match(/webview_devtools_remote_(\d+)/)?.[1] || '').toString()
adb(['forward', 'tcp:9223', `localabstract:webview_devtools_remote_${sock}`])
const pages = JSON.parse(execFileSync('curl', ['-s', 'http://127.0.0.1:9223/json'], { encoding: 'utf8', timeout: 10000 }))
const page = pages.filter((p) => p.type === 'page' && /^https?:/.test(p.url || ''))[0]
console.log('page url:', page?.url)

const wsUrl = new URL(page.webSocketDebuggerUrl)
const ws = net.connect(Number(wsUrl.port), wsUrl.hostname, () => {
  ws.write(`GET ${wsUrl.pathname}${wsUrl.search} HTTP/1.1\r\nHost: ${wsUrl.host}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: ${Buffer.from(randomUUID()).toString('base64')}\r\nSec-WebSocket-Version: 13\r\n\r\n`)
})
let buf = ''
let id = 0
const pending = new Map()
ws.on('data', (chunk) => {
  buf += chunk.toString('utf8')
  const idx = buf.indexOf('\r\n\r\n')
  if (idx === -1) return
  buf = buf.slice(idx + 4)
  // 解析帧（服务端不掩码）
  let off = 0
  while (off + 2 <= Buffer.from(buf, 'utf8').length) {
    const b1 = buf.charCodeAt(off + 1)
    const len = b1 & 0x7f
    let hl = 2, pl = len
    if (len === 126) { pl = Buffer.from(buf.slice(off + 2, off + 4), 'utf8').readUInt16BE(0); hl = 4 }
    const payload = buf.slice(off + hl, off + hl + pl)
    off = off + hl + pl
    try {
      const msg = JSON.parse(payload)
      if (msg.id !== undefined && pending.has(msg.id)) { pending.get(msg.id)(msg.result); pending.delete(msg.id) }
    } catch { /* ignore */ }
  }
  buf = ''
})
ws.on('error', (e) => console.log('ws error', e.message))
function send(method, params) {
  return new Promise((res) => { id += 1; pending.set(id, res); ws.write(JSON.stringify({ id, method, params })) })
}
await new Promise((r) => setTimeout(r, 1500))
const inner = await send('Runtime.evaluate', { expression: 'document.body.innerText', returnByValue: true })
console.log('=== innerText ===')
console.log(inner.result?.value)
const heads = await send('Runtime.evaluate', { expression: 'JSON.stringify(Array.from(document.querySelectorAll("h1,h2,h3,h4,[role=heading]")).map(e=>e.textContent.trim()))', returnByValue: true })
console.log('=== headings ===')
console.log(heads.result?.value)
