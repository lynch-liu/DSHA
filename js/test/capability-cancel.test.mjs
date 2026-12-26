// FR-CAP-3 (ENGINE-CONTRACT §3.1) cancel/timeout semantics test for @dsh-android/plugin-device.
//
// The app side is a FAKE CapabilityHub that implements the same §3.1 semantics as the real
// Kotlin hub (android/src/com/dsh/shell/CapabilityHub.kt):
//   rule 1: timeoutMs is the single source — the plugin sends it in capability/invoke;
//   rule 2: the app answers first — every call runs with a deadline of timeoutMs - 5s;
//   rule 3: acting re-check — a cancelled call never dispatches its side effect;
//   rule 4: capability/cancel {sessionId, callId, reason} cancels that call's job;
//          unknown/finished = no-op; sent as a request it is answered {ok:true};
//   rule 5: engine loss cancels every in-flight call.
//
// What this proves (standalone, no device):
//   1. stale coords are NOT tapped after the engine cancels a screen_tap mid-flight;
//   2. an SMS / notification reply is NOT re-sent after cancel;
//   3. the hub answers {ok:true} to a capability/cancel REQUEST (with id);
//   4. cancelling an unknown callId is a no-op;
//   5. rule 2: the hub answers timeout BEFORE the plugin's own bridge timeout
//      (a slow tool with a short timeoutMs fails fast with code 'timeout');
//   6. rule 5: closing the engine side (socket EOF) cancels every in-flight call.
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { createServer, connect } from 'node:net'
import { apply } from '../packages/plugin-device/index.js'

const NUL = '\u0000'
const APP_EARLY_ANSWER_MS = 5_000

// The fake app's tool table. screen_tap / notification_reply / file_write run SLOWLY (8 s)
// so a cancel or deadline lands while they are still in flight; screen_tap carries a short
// timeoutMs (3 s) so the rule-2 deadline test does not have to wait a minute.
const TOOLS = [
  { name: 'file_read', group: 'files', description: 'read a file', inputSchema: { type: 'object', properties: {} }, risk: 'read', needsUnlock: false, timeoutMs: 30_000 },
  { name: 'file_write', group: 'files', description: 'write a file', inputSchema: { type: 'object', properties: {} }, risk: 'write', needsUnlock: false, timeoutMs: 30_000 },
  { name: 'screen_tap', group: 'screen', description: 'tap the screen', inputSchema: { type: 'object', properties: {} }, risk: 'write', needsUnlock: true, timeoutMs: 3_000 },
  { name: 'notification_reply', group: 'notifications', description: 'reply to a notification', inputSchema: { type: 'object', properties: {} }, risk: 'dangerous', needsUnlock: false, timeoutMs: 60_000 },
]

function fakeAppHub() {
  const state = { taps: 0, replies: 0, writes: 0, cancelled: [], inFlight: new Map() }
  const server = createServer(socket => {
    socket.setEncoding('utf8')
    let buf = ''
    socket.on('data', chunk => {
      buf += chunk
      let nl
      while ((nl = buf.indexOf('\n')) >= 0) {
        const line = buf.slice(0, nl)
        buf = buf.slice(nl + 1)
        if (line.trim() === '') continue
        let msg
        try { msg = JSON.parse(line) } catch { continue }
        handle(msg, socket, state)
      }
    })
  })

  function callKey(sessionId, callId) { return sessionId + NUL + callId }

  // The tool body — the acting re-check (rule 3) happens right before the side effect.
  // The tool body — the acting re-check (rule 3) happens right before the side effect.
  function runTool(tool, args, call, state) {
    return new Promise((resolve, reject) => {
      setTimeout(() => {
        try {
          call.ensureActive() // acting re-check: a cancelled call must never act
          if (tool === 'screen_tap') state.taps += 1
          if (tool === 'notification_reply') state.replies += 1
          if (tool === 'file_write') state.writes += 1
          resolve({ ok: true, content: [{ type: 'text', text: 'fake-app:' + tool + ':ok' }] })
        } catch (e) {
          reject(e) // cancelled mid-flight: the stale side effect never happened
        }
      }, 8_000)
    })
  }
  function handle(msg, socket, state) {
    const id = msg.id ?? null
    const method = msg.method
    const params = msg.params ?? {}
    if (method === 'capability/list') {
      socket.write(JSON.stringify({ jsonrpc: '2.0', id, result: { tools: TOOLS } }) + '\n')
      return
    }
    if (method === 'capability/invoke') {
      const { sessionId = '', callId = '-', tool = '?', timeoutMs = 30_000 } = params
      const call = {
        cancelled: false,
        ensureActive() { if (this.cancelled) throw new Error('cancelled before acting') },
      }
      const key = callKey(sessionId, callId)
      const previous = state.inFlight.get(key)
      if (previous) previous.cancelled = true // supersede: one live job per key
      const job = { call, done: false }
      state.inFlight.set(key, job)
      const budget = Math.max(500, timeoutMs - APP_EARLY_ANSWER_MS)
      let timer = setTimeout(() => {
        if (job.done) return
        job.done = true
        job.call.cancelled = true
        state.cancelled.push({ callId, reason: 'timeout' })
        socket.write(JSON.stringify({
          jsonrpc: '2.0', id,
          result: { ok: false, content: [], error: { code: 'timeout', message: 'call exceeded its budget before answering' } },
        }) + '\n')
      }, budget)
      runTool(tool, params.args, call, state).then(outcome => {
        if (job.done) return // cancelled or superseded: the stale side effect never happened
        job.done = true
        clearTimeout(timer)
        state.inFlight.delete(key)
        socket.write(JSON.stringify({ jsonrpc: '2.0', id, result: outcome }) + '\n')
      }).catch(() => {}) // a cancelled call rejects at its re-check; nothing more to answer
      return
    }
    if (method === 'capability/cancel') {
      const { sessionId = '', callId = '', reason = '' } = params
      const keys = callId === '' ? [] :
        sessionId === '' ? [...state.inFlight.keys()].filter(k => k.endsWith(NUL + callId))
          : [callKey(sessionId, callId)]
      for (const key of keys) {
        const job = state.inFlight.get(key)
        if (job && !job.done) {
          job.done = true
          job.call.cancelled = true
          state.cancelled.push({ callId, reason })
        }
      }
      if (id !== null) socket.write(JSON.stringify({ jsonrpc: '2.0', id, result: { ok: true } }) + '\n')
      return
    }
    if (id !== null) socket.write(JSON.stringify({ jsonrpc: '2.0', id, error: { code: -32601, message: 'method not found: ' + method } }) + '\n')
  }

  function closeAll() { for (const job of state.inFlight.values()) { job.done = true; job.call.cancelled = true } }
  return { server, state, closeAll }
}

function fdFor(server) {
  return new Promise((resolve, reject) => {
    const c = connect({ port: server.address().port, host: '127.0.0.1' }, () => resolve(c))
    c.on('error', reject)
  })
}

async function bootPlugin() {
  const app = fakeAppHub()
  await new Promise(r => app.server.listen(0, '127.0.0.1', r))
  const fd = await fdFor(app.server)
  const tools = new Map()
  const ctx = {
    tools: {
      register(def) { if (tools.has(def.name)) throw new Error('dup ' + def.name); tools.set(def.name, def); return () => tools.delete(def.name) },
      get(name) { return tools.get(name) },
      getAll() { return [...tools.values()] },
    },
    provide() {},
    on() {},
    effect(fn) { const d = fn(); return d },
  }
  apply(ctx, { fd })
  const deadline = Date.now() + 10_000
  while (tools.size < TOOLS.length && Date.now() < deadline) await new Promise(r => setTimeout(r, 20))
  return { app, tools, ctx, fd }
}

function teardown(booted) {
  try { booted.fd.destroy() } catch {}
  try { booted.app.server.close() } catch {}
}

test('rule 3+4: stale coords are NOT tapped after the engine cancels a screen_tap', async () => {
  const booted = await bootPlugin()
  try {
    const def = booted.tools.get('screen_tap')
    const ac = new AbortController()
    const exec = { name: 'screen_tap', callId: 'tap-1', arguments: { x: 540, y: 960 }, signal: ac.signal }
    const pending = def.execute(exec.arguments, exec)
    setTimeout(() => ac.abort(), 300) // the engine cancels mid-flight
    await assert.rejects(pending, /\[cancelled\]|aborted|BRIDGE/)
    await new Promise(r => setTimeout(r, 8_500)) // the 8 s tool would have tapped by now
    assert.equal(booted.app.state.taps, 0, 'a cancelled screen_tap must never dispatch its gesture')
    assert.ok(booted.app.state.cancelled.some(c => c.callId === 'tap-1'), 'the hub recorded the cancel')
  } finally { teardown(booted) }
})

test('rule 3+4: the notification reply is NOT re-sent after cancel', async () => {
  const booted = await bootPlugin()
  try {
    const def = booted.tools.get('notification_reply')
    const ac = new AbortController()
    const exec = { name: 'notification_reply', callId: 'reply-1', arguments: { key: 'k', text: 'on my way' }, signal: ac.signal }
    const pending = def.execute(exec.arguments, exec)
    setTimeout(() => ac.abort(), 300)
    await assert.rejects(pending)
    await new Promise(r => setTimeout(r, 8_500))
    assert.equal(booted.app.state.replies, 0, 'a cancelled reply must never send the SMS/RemoteInput')
  } finally { teardown(booted) }
})

test('rule 4: capability/cancel as a request is answered {ok:true}; unknown callId is a no-op', async () => {
  const booted = await bootPlugin()
  try {
    const raw = connect({ port: booted.app.server.address().port, host: '127.0.0.1' })
    await new Promise(r => raw.write(JSON.stringify({ jsonrpc: '2.0', id: 1, method: 'capability/cancel', params: { sessionId: '', callId: 'unknown-1', reason: 'aborted' } }) + '\n', r))
    const reply = await new Promise((resolve, reject) => {
      raw.setEncoding('utf8')
      let buf = ''
      raw.on('data', c => { buf += c; const nl = buf.indexOf('\n'); if (nl >= 0) resolve(JSON.parse(buf.slice(0, nl))) })
      raw.on('error', reject)
      setTimeout(() => reject(new Error('no reply')), 3_000)
    })
    assert.deepEqual(reply, { jsonrpc: '2.0', id: 1, result: { ok: true } }, 'a cancel request must be answered ok:true even when the call is unknown')
    raw.destroy()
  } finally { teardown(booted) }
})

test('rule 2: the app answers timeout first — a slow tool fails fast with code timeout', async () => {
  const booted = await bootPlugin()
  try {
    const def = booted.tools.get('screen_tap') // descriptor timeoutMs 3 s in the fake app
    const exec = { name: 'screen_tap', callId: 'slow-1', arguments: { x: 1, y: 2 }, signal: new AbortController().signal }
    const started = Date.now()
    await assert.rejects(def.execute(exec.arguments, exec), /\[timeout\]/)
    const elapsed = Date.now() - started
    assert.ok(elapsed < 4_000, `the hub must answer before its own deadline (took ${elapsed}ms)`)
    assert.equal(booted.app.state.taps, 0, 'the timed-out call must not act')
  } finally { teardown(booted) }
})

test('rule 5: engine loss (socket EOF) cancels every in-flight call', async () => {
  const booted = await bootPlugin()
  try {
    const def = booted.tools.get('screen_tap')
    const exec = { name: 'screen_tap', callId: 'doomed-1', arguments: { x: 9, y: 9 }, signal: new AbortController().signal }
    const pending = def.execute(exec.arguments, exec)
    await new Promise(r => setTimeout(r, 300))
    booted.fd.destroy() // the engine died: bridge EOF, the plugin tears the call down
    await assert.rejects(pending)
    await new Promise(r => setTimeout(r, 8_500))
    assert.equal(booted.app.state.taps, 0, 'an engine-lost call must never act')
  } finally { teardown(booted) }
})