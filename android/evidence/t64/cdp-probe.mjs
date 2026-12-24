import { once } from 'node:events'
import fs from 'node:fs'
const wsUrl = process.argv[2]
const jsExpr = fs.readFileSync(process.argv[3], 'utf8')
const ws = new WebSocket(wsUrl)
await once(ws, 'open')
let nextId = 1
const pending = new Map()
ws.addEventListener('message', (ev) => {
  const msg = JSON.parse(typeof ev.data === 'string' ? ev.data : Buffer.from(ev.data).toString('utf8'))
  if (msg.id !== undefined) {
    const p = pending.get(msg.id)
    if (p) { pending.delete(msg.id); msg.error ? p.reject(new Error(JSON.stringify(msg.error))) : p.resolve(msg.result) }
  }
})
function send(method, params = {}) {
  const id = nextId++
  return new Promise((resolve, reject) => { pending.set(id, { resolve, reject }); ws.send(JSON.stringify({ id, method, params })) })
}
await send('Runtime.enable')
const result = await send('Runtime.evaluate', { expression: jsExpr, returnByValue: true, awaitPromise: true })
console.log(JSON.stringify(result.result?.value ?? result, null, 2))
ws.close()
process.exit(0)
