#!/usr/bin/env node
// Attach to a live WebView target, navigate to matrix-probe.html, wait for
// globalThis.__DSH_MATRIX_RESULT__, and save the raw result plus all CDP events.
//
// Usage:
//   node matrix-cdp.mjs <httpBase> <wsPath> <outPrefix> <url> [timeoutMs]
import fs from 'node:fs'

const [httpBase, wsPath, outPrefix, url, timeoutArg] = process.argv.slice(2)
if (!httpBase || !wsPath || !outPrefix || !url) {
  console.error('usage: node matrix-cdp.mjs <httpBase> <wsPath> <outPrefix> <url> [timeoutMs]')
  process.exit(2)
}
const timeoutMs = Number(timeoutArg ?? 20000)
const eventsPath = `${outPrefix}-cdp-events.jsonl`
const eventsFh = fs.openSync(eventsPath, 'w')
const pending = new Map()
let nextId = 1
const ws = new WebSocket(`${httpBase.replace(/^http/, 'ws')}${wsPath}`)
const opened = new Promise((resolve, reject) => {
  ws.addEventListener('open', resolve, { once: true })
  ws.addEventListener('error', (e) => reject(new Error(`websocket error: ${e.message ?? 'unknown'}`)), { once: true })
})
ws.addEventListener('message', (ev) => {
  const msg = JSON.parse(typeof ev.data === 'string' ? ev.data : Buffer.from(ev.data).toString('utf8'))
  if (msg.id !== undefined) {
    const p = pending.get(msg.id)
    if (p) {
      pending.delete(msg.id)
      if (msg.error) p.reject(new Error(JSON.stringify(msg.error)))
      else p.resolve(msg.result)
    }
    return
  }
  fs.writeSync(eventsFh, JSON.stringify({ t: new Date().toISOString(), ...msg }) + '\n')
})
function send(method, params = {}) {
  const id = nextId++
  return new Promise((resolve, reject) => {
    pending.set(id, { resolve, reject })
    ws.send(JSON.stringify({ id, method, params }))
  })
}
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
let exitCode = 0
try {
  await opened
  await send('Runtime.enable')
  await send('Log.enable')
  await send('Network.enable')
  await send('Page.enable')
  await sleep(250)
  const nav = await send('Page.navigate', { url })
  if (nav.errorText) throw new Error(`navigate failed: ${nav.errorText}`)
  const deadline = Date.now() + timeoutMs
  let result = null
  let lastStatus = null
  while (Date.now() < deadline) {
    await sleep(200)
    const evaluated = await send('Runtime.evaluate', {
      expression: `JSON.stringify({ result: globalThis.__DSH_MATRIX_RESULT__ ?? null, error: globalThis.__DSH_MATRIX_ERROR__ ?? null, href: location.href, readyState: document.readyState })`,
      returnByValue: true,
    })
    const state = evaluated.result?.value ? JSON.parse(evaluated.result.value) : null
    if (!state) continue
    lastStatus = { href: state.href, readyState: state.readyState, hasResult: !!state.result, error: state.error }
    if (state.error) throw new Error(`in-page probe error: ${state.error}`)
    if (state.result) { result = state.result; break }
  }
  if (!result) throw new Error(`probe result timeout after ${timeoutMs} ms; last=${JSON.stringify(lastStatus)}`)
  fs.writeFileSync(`${outPrefix}-matrix.json`, JSON.stringify(result, null, 2) + '\n')
  const meta = {
    capturedAt: new Date().toISOString(),
    url,
    cdpEventsPath: eventsPath,
    resultPath: `${outPrefix}-matrix.json`,
    finalLastStatus: lastStatus,
    summary: result.summary,
    renderApplied: Object.fromEntries(Object.entries(result.render).filter(([, v]) => v && typeof v === 'object' && 'applied' in v).map(([k, v]) => [k, v.applied])),
    legacyTwoArgumentMisuse: result.legacyTwoArgumentMisuse,
  }
  fs.writeFileSync(`${outPrefix}-capture-meta.json`, JSON.stringify(meta, null, 2) + '\n')
  console.log(JSON.stringify(meta, null, 2))
} catch (error) {
  console.error(`matrix-cdp: ${error && error.stack || error}`)
  exitCode = 1
} finally {
  try { ws.close() } catch {}
  fs.closeSync(eventsFh)
}
process.exit(exitCode)
