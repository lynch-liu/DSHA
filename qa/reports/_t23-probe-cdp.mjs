// t23 探针：深链导航后原生 dump 文本 vs CDP innerText 对照（诊断关键词断言假红根因）
import { execFileSync } from 'node:child_process'
import net from 'node:net'
import { randomUUID } from 'node:crypto'

const SERIAL = 'emulator-5554'
const PACKAGE = 'com.dsh.shell'
const adb = (args) => {
  try { return { out: execFileSync('adb', ['-s', SERIAL, ...args], { encoding: 'utf8', timeout: 60000 }) } }
  catch (e) { return { out: String(e.stdout || e.stderr || '') } }
}

// CDP attach
const pid = adb(['shell', 'pidof', PACKAGE]).out.split(/\s+/)[0]
adb(['forward', 'tcp:9222', `localabstract:webview_devtools_remote_${pid}`])
const pages = JSON.parse(execFileSync('curl.exe', ['-s', 'http://127.0.0.1:9222/json'], { encoding: 'utf8', timeout: 15000 }))
const page = (Array.isArray(pages) ? pages : []).filter((p) => p.type === 'page')[0]
if (!page) { console.log('无 page'); process.exit(1) }
console.log('page ws:', page.webSocketDebuggerUrl)
const wsUrl = new URL(page.webSocketDebuggerUrl)
const ws = net.connect(Number(wsUrl.port), wsUrl.hostname, () => {
  const key = Buffer.from(randomUUID()).toString('base64')
  ws.write(`GET ${wsUrl.pathname}${wsUrl.search} HTTP/1.1\r\nHost: ${wsUrl.host}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: ${key}\r\nSec-WebSocket-Version: 13\r\n\r\n`)
})
let buf = ''
ws.on('data', (c) => {
  buf += c.toString('utf8')
  const idx = buf.indexOf('\r\n\r\n')
  if (idx >= 0) {
    buf = buf.slice(idx + 4)
    drain()
  }
})
const pending = new Map()
let nextId = 1
const events = []
function drain() {
  let off = 0
  while (off + 2 <= Buffer.byteLength(buf)) {
    const b0 = buf.charCodeAt(off), b1 = buf.charCodeAt(off + 1)
    const len = b1 & 0x7f
    let hl = 2, pl = len
    if (len === 126) { pl = buf.charCodeAt(off + 2) * 256 + buf.charCodeAt(off + 3); hl = 4 }
    const masked = (b0 & 0x80) !== 0
    let p = off + hl
    if (masked) p += 4
    const payload = buf.slice(p, p + pl)
    off = p + pl
    const text = payload.toString('utf8')
    let msg
    try { msg = JSON.parse(text) } catch { continue }
    if (msg.id !== undefined && pending.has(msg.id)) { pending.get(msg.id)(msg.result); pending.delete(msg.id); continue }
    events.push(msg)
  }
  buf = buf.slice(off)
}
function send(method, params = {}) {
  return new Promise((resolve) => {
    const id = nextId++
    pending.set(id, resolve)
    const payload = JSON.stringify({ id, method, params })
    const mask = Buffer.from(String(Date.now() + id))
    const masked = Buffer.from(payload, 'utf8').map((b, i) => b ^ mask[i % 4])
    const len = masked.length
    let header
    if (len < 126) header = Buffer.from([0x81, len])
    else { header = Buffer.alloc(4); header[0] = 0x81; header[1] = 126; header.writeUInt16BE(len, 2) }
    ws.write(Buffer.concat([header, mask, masked]))
  })
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))

async function main() {
  await send('Runtime.enable')
  // 导航
  const nav = adb(['shell', 'am', 'start', '-a', 'android.intent.action.VIEW', '-d', 'dshdroid://engine', '-p', PACKAGE])
  console.log('am start:', nav.out.trim().split('\n').slice(-1)[0])
  await sleep(8000)
  // 原生 dump 文本（重试一次，uiautomator 偶发被占用）
  let xml = ''
  for (let i = 0; i < 2 && !xml; i++) {
    adb(['shell', 'uiautomator', 'dump', '/sdcard/window.xml'])
    xml = adb(['shell', 'cat', '/sdcard/window.xml']).out
    if (!xml.includes('<hierarchy')) { xml = ''; await sleep(1500) }
  }
  const texts = [...xml.matchAll(/text="([^"]*)"/g)].map((m) => m[1]).filter(Boolean)
  console.log('原生 dump 文本前 20:', texts.slice(0, 20).join(' | '))
  // CDP innerText
  try {
    const r = await send('Runtime.evaluate', { expression: 'document.body ? document.body.innerText.slice(0, 600) : ""', returnByValue: true, awaitPromise: false })
    console.log('CDP innerText:', JSON.stringify(r?.result?.value || '(空)').slice(0, 600))
    const url = await send('Runtime.evaluate', { expression: 'location.href', returnByValue: true, awaitPromise: false })
    console.log('CDP url:', url?.result?.value)
  } catch (e) { console.log('CDP eval 失败:', e.message || e) }
  // activity
  const act = adb(['shell', 'dumpsys', 'activity', 'activities']).out.match(/topResumedActivity=([^\s]+)/)
  console.log('activity:', act ? act[1] : '(未取到)')
  ws.end()
}
main()
