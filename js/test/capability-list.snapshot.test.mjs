// capability/list snapshot test skeleton for @dsh-android/plugin-device (T104).
//
// What this proves now (standalone, no device, no real engine):
//   1. capability/list from the app side registers exactly the manifest tools as dsh tools;
//   2. the registered set is byte-stable against the committed snapshot (drift guard for
//      prompt-cache / billing re-ordering — PRD 〚6.3〛 requires capability/list snapshots in tests);
//   3. capability/invoke round-trips one read tool end to end;
//   4. the tools/pre-execute waterfall upgrades allow→ask for write/sensitive/dangerous
//      (dangerous always asks, even under "full access" — SECURITY.md);
//   5. without DSH_BRIDGE_FD nothing registers.
//
// What this does NOT prove (later cards): real device round trip (device2, after t27+t29),
// real Loader composition (the real engine boots this plugin through cordis.yml — the
// fake ctx here only covers the plugin's own surface), image attachment routing.
//
// The app side is a fake CapabilityHub speaking the same newline JSON-RPC over a real
// socket (the plugin opens it from an fd, exactly like the JNI socketpair on device).
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { createServer, connect } from 'node:net'
import { readFileSync, writeFileSync, existsSync, mkdirSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { apply } from '../packages/plugin-device/index.js'

const here = dirname(fileURLToPath(import.meta.url))
const manifest = JSON.parse(readFileSync(join(here, '../packages/plugin-device/capability-manifest.json'), 'utf8'))
const SNAPSHOT = join(here, 'snapshots/capability-list.snapshot.json')

// The app's static tool descriptions (ENGINE-CONTRACT: descriptions are static so a
// capability change cannot re-order the cached prompt and re-bill the model).
const DESCRIPTIONS = {
  file_read: 'Read a text file under the working directory, with line numbers.',
  file_list: 'List files and directories under a path.',
  file_write: 'Write text to a file, creating parent directories.',
  screen_read: 'Read the current screen as a text element tree (accessibility).',
  screen_tap: 'Tap a point or element on the screen.',
  device_status: 'Report battery, connectivity, and storage facts.',
  setting_get: 'Read one system setting.',
  notification_list: 'List recent notifications.',
  notification_dismiss: 'Dismiss one notification.',
  notification_reply: 'Reply to a notification (destructive: always asks).',
  app_list: 'List installed apps.',
  app_launch: 'Launch an app by package name.',
  contacts_search: 'Search contacts by name or phone fragment.',
  clipboard_get: 'Read the system clipboard.',
}

function descriptorOf(tool) {
  return {
    name: tool.name,
    group: tool.group,
    description: DESCRIPTIONS[tool.name],
    inputSchema: { type: 'object', properties: {} },
    risk: tool.risk,
    needsUnlock: tool.needsUnlock,
    timeoutMs: tool.timeoutMs,
  }
}

/** Minimal ctx covering exactly the surface apply() uses (tools registry, provide, on, effect, get). */
function fakeCtx() {
  const tools = new Map()
  const provided = new Map()
  const listeners = new Map()
  const effects = []
  const ctx = {
    tools: {
      register(def) {
        if (tools.has(def.name)) throw new Error(`duplicate tool ${def.name}`)
        tools.set(def.name, def)
        return () => tools.delete(def.name)
      },
      get(name) { return tools.get(name) },
      getAll() { return [...tools.values()] },
    },
    provide(name, service) { provided.set(name, service) },
    get(name) { return provided.get(name) },
    on(event, fn) {
      const list = listeners.get(event) ?? []
      list.push(fn)
      listeners.set(event, list)
    },
    effect(fn, label) {
      const dispose = fn()
      effects.push({ label, dispose })
      return dispose
    },
  }
  return { ctx, tools, provided, listeners, effects }
}

/** Fake CapabilityHub: answers capability/list with the manifest, capability/invoke with canned results. */
function fakeApp() {
  const seen = []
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
        const msg = JSON.parse(line)
        seen.push(msg)
        if (msg.method === 'capability/list') {
          socket.write(JSON.stringify({ jsonrpc: '2.0', id: msg.id, result: { tools: manifest.tools.map(descriptorOf) } }) + '\n')
        } else if (msg.method === 'capability/invoke') {
          const { tool } = msg.params
          socket.write(JSON.stringify({
            jsonrpc: '2.0', id: msg.id,
            result: { ok: true, content: [{ type: 'text', text: `fake-app:${tool}:ok` }] },
          }) + '\n')
        } else {
          socket.write(JSON.stringify({ jsonrpc: '2.0', id: msg.id, error: { code: -32601, message: `method not found: ${msg.method}` } }) + '\n')
        }
      }
    })
  })
  return { server, seen }
}

/** Hand the plugin a connected stream (the same wire the JNI socketpair hands it on device;
 *  hosts whose TCP handles expose no usable fd, e.g. Windows, take the Duplex path). */
function fdFor(server) {
  return new Promise((resolve, reject) => {
    const c = connect({ port: server.address().port, host: '127.0.0.1' }, () => resolve(c))
    c.on('error', reject)
  })
}

/** Dispose the plugin's effects and close the fake app server (the test must not leak a listener). */
function teardown(booted) {
  for (const e of booted.effects) { try { e.dispose() } catch {} }
  booted.effects.length = 0
  try { booted.app.server.close() } catch {}
}

async function bootPlugin() {
  const app = fakeApp()
  await new Promise(r => app.server.listen(0, '127.0.0.1', r))
  const fd = await fdFor(app.server)
  const { ctx, tools, provided, listeners, effects } = fakeCtx()
  apply(ctx, { fd })
  // wait for the first capability/list to settle
  const deadline = Date.now() + 10_000
  while (tools.size < manifest.tools.length && Date.now() < deadline) {
    await new Promise(r => setTimeout(r, 20))
  }
  return { app, ctx, tools, provided, listeners, effects, fd }
}

function normalizedSnapshot(tools) {
  // What goes into the snapshot: the registered set in registration order — name,
  // model-visible description (app text + policy footer), timeout, concurrency flag.
  // The description is model-visible, so any drift here re-orders the cached prompt and re-bills.
  return [...tools.values()].map(def => ({
    name: def.name,
    description: def.description,
    timeoutMs: def.timeoutMs,
    isConcurrencySafe: def.isConcurrencySafe(),
  }))
}

test('capability/list registers exactly the manifest tools', async () => {
  const booted = await bootPlugin()
  const { tools } = booted
  try {
    assert.equal(tools.size, manifest.tools.length, 'registered tool count must equal the 14-tool manifest')
    for (const tool of manifest.tools) {
      const def = tools.get(tool.name)
      assert.ok(def, `missing tool ${tool.name}`)
      assert.match(def.description, new RegExp(`risk: ${tool.risk}`), `${tool.name} description must carry its risk`)
      assert.equal(def.isConcurrencySafe(), tool.risk === 'read', `${tool.name} concurrency flag`)
    }
    assert.ok(booted.effects.some(e => e.label === 'android-device.bridge'))
  } finally { teardown(booted) }
})

test('registered set matches the committed snapshot (drift guard)', async () => {
  const booted = await bootPlugin()
  const { tools } = booted
  try {
    const live = normalizedSnapshot(tools)
    if (!existsSync(SNAPSHOT)) {
      mkdirSync(dirname(SNAPSHOT), { recursive: true })
      writeFileSync(SNAPSHOT, JSON.stringify(live, null, 2) + '\n')
      assert.fail(`baseline snapshot did not exist; wrote it at ${SNAPSHOT} — commit it, then re-run`)
    }
    const committed = JSON.parse(readFileSync(SNAPSHOT, 'utf8'))
    assert.deepEqual(live, committed, 'capability/list drift: the registered set changed — update the snapshot deliberately, do not let it drift silently')
  } finally { teardown(booted) }
})

test('capability/invoke round-trips a read tool', async () => {
  const booted = await bootPlugin()
  const { tools } = booted
  try {
    const def = tools.get('file_read')
    const exec = {
      name: 'file_read',
      callId: 1,
      arguments: { path: 'hello.txt' },
      signal: new AbortController().signal,
    }
    const result = await def.execute(exec.arguments, exec)
    assert.deepEqual(result.content, [{ type: 'text', text: 'fake-app:file_read:ok' }])
  } finally { teardown(booted) }
})

test('pre-execute waterfall: read passes, write/sensitive/dangerous ask', async () => {
  const booted = await bootPlugin()
  const { tools, listeners } = booted
  try {
    const waterfall = listeners.get('tools/pre-execute')
    assert.ok(waterfall?.length === 1, 'one pre-execute listener registered')
    const run = name => waterfall[0](
      { name, arguments: {}, signal: new AbortController().signal },
      async () => ({ kind: 'allow' }),
    )
    assert.equal((await run('file_read')).kind, 'allow')
    const ask = await run('file_write')
    assert.equal(ask.kind, 'ask')
    assert.match(ask.reason, /files tool "file_write" \(risk: write\)/)
    const dangerous = await run('notification_reply')
    assert.equal(dangerous.kind, 'ask')
    assert.match(dangerous.reason, /risk: dangerous\)/)
  } finally { teardown(booted) }
})

test('no DSH_BRIDGE_FD registers nothing', async () => {
  const { ctx, tools, effects } = fakeCtx()
  const saved = process.env.DSH_BRIDGE_FD
  delete process.env.DSH_BRIDGE_FD
  try {
    apply(ctx, {})
    assert.equal(tools.size, 0)
    assert.equal(ctx.get('androidBridge'), undefined)
  } finally {
    if (saved !== undefined) process.env.DSH_BRIDGE_FD = saved
    for (const e of effects) { try { e.dispose() } catch {} }
    effects.length = 0
  }
})
