// t23：CDP unlock guest mode
import { execFileSync } from 'node:child_process'
import net from 'node:net'
const adb = (args) => { try { return execFileSync('adb', args, { encoding: 'utf8' }) } catch (e) { return (e.stdout || '') + (e.stderr || '') } }
const S = 'emulator-5554'
const pid = adb(['-s', S, 'shell', 'pidof', 'com.dsh.shell']).trim()
console.log('pid:', pid)
execFileSync('adb', ['-s', S, 'forward', '--remove', 'tcp:9223'])
execFileSync('adb', ['-s', S, 'forward', 'tcp:9223', `localabstract:webview_devtools_remote_${pid}`])
const pages = JSON.parse(execFileSync('curl -s http://127.0.0.1:9223/json', { encoding: 'utf8', shell: 'cmd' }))
const page = pages.find((p) => p.type === 'page')
console.log('url:', page?.url)
// minimal websocket client
const url = new URL(page.webSocketDebuggerUrl)
const ws = net.connect(Number(url.port), url.hostname)
await new Promise((r, j) => { ws.on('connect', r); ws.on('error', j) })
ws.write(`GET ${url.pathname}${url.search} HTTP/1.1\r\nHost: ${url.host}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\n\r\n`)
await new Promise((r) => setTimeout(r, 600))
const key = net.connect(0) // noop
// read handshake response then frames
const buf = []
ws.on('data', (d) => buf.push(d))
await new Promise((r) => setTimeout(r, 800))
let id = 0
const send = (method, params) => new Promise((res) => {
  const mid = ++id
  const payload = JSON.stringify({ id: mid, method, params })
  const mask = Buffer.from('maskkey1234567890')
  const data = Buffer.from(payload)
  const masked = Buffer.alloc(data.length)
  for (let i = 0; i < data.length; i++) masked[i] = data[i] ^ mask[i % 4]
  const header = Buffer.alloc(6 + (data.length > 65535 ? 8 : data.length > 125 ? 2 : 0))
  let off = 0
  header[off++] = 0x81
  const len = data.length
  if (len > 65535) { header[off++] = 127; header.writeUInt32BE(0, off); header.writeUInt32BE(len, off + 4); off += 8 }
  else if (len > 125) { header[off++] = 126; header.writeUInt16BE(len, off); off += 2 }
  else header[off++] = len
  header.writeUInt16BE(0, off) // mask bit set below
  // rebuild with mask bit
  const h2 = Buffer.alloc(off + 4)
  h2[0] = 0x81 | 0x80
  h2.writeUInt8(len > 65535 ? 127 : len > 125 ? 126 : len, 1)
  let o = 2
  if (len > 65535) { h2.writeUInt32BE(0, o); h2.writeUInt32BE(len, o + 4); o += 8 }
  else if (len > 125) { h2.writeUInt16BE(len, o); o += 2 }
  mask.copy(h2, o)
  ws.write(Buffer.concat([h2, masked]))
  const onData = (d) => {
    // find JSON response with id
    const s = Buffer.concat(buf).toString()
    const m = s.match(new RegExp(`"id":${mid},"result":(.*?)(?:"id":|"method":|}$)s`))
    if (m) { ws.off('data', onData); res(m[1]) }
  }
  ws.on('data', onData)
})
const evalRes = await send('Runtime.evaluate', { expression: 'JSON.stringify({url: location.href, btn: Array.from(document.querySelectorAll("button,a,[role=button]")).map(b=>({t:b.innerText.slice(0,40),tag:b.tagName})).slice(0,10)})', returnByValue: true })
console.log('eval:', evalRes.slice(0, 600))
ws.end()
