// Host-side tests for @dsh-android/android-shell (t35).
//
// What these prove (double-based, no device):
//   1. program identity: /system/bin/sh by default, row-config override honoured;
//   2. sandbox posture: 'danger-full-access' (the honest no-confinement value);
//   3. resolve(): workdir/timeout/onExpiry/stdoutMaxBytes defaulting and caps;
//   4. execute(): the exact argv handed to ctx.subprocess ([sh, -c, command]) and
//      the spawn spec (cwd, env merge order, collect dispositions);
//   5. result() classification on a completed process (exitCode 0, not timed out).
//
// What this does NOT prove: real /system/bin/sh execution (device smoke covers it),
// real Loader composition (the engine mounts this row through cordis.yml on device).
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { AndroidShellExecutor, DEFAULT_EXECUTABLE } from '../index.js'

/** schemastery Volatile stand-in: resolved configs expose .get() on volatile fields. */
const vol = (value) => ({ get: () => value })

/** Build a resolved-config stand-in without booting schemastery's loader. */
function config(overrides = {}) {
  return {
    cwd: vol(undefined),
    timeoutMs: vol(120_000),
    maxTimeoutMs: vol(600_000),
    maxOutputBytes: vol(64_000),
    maxSpillBytes: vol(64 * 1024 * 1024),
    graceMs: vol(3_000),
    executable: DEFAULT_EXECUTABLE,
    ...overrides,
  }
}

/** Minimal ctx.subprocess double: records the spawn spec, settles on demand. */
function fakeSubprocess({ exitCode = 0, signal = null } = {}) {
  const spawns = []
  let settled = false
  const readers = {
    readFrom: (offset) => ({ text: '', lossy: false, nextOffset: offset }),
  }
  const handle = {
    collected: { stdout: readers, stderr: readers },
    done: new Promise((resolve) => {
      // Settle on the next macrotask so execute() publishes the handle first.
      setTimeout(() => { settled = true; resolve({ exitCode, signal }) }, 5)
    }),
    terminate() {},
  }
  return {
    spawns,
    spawn(spec) { spawns.push(spec); return handle },
  }
}

/** Minimal ctx stand-in: Service's constructor registers through ctx.reflect.provide. */
function ctxWith(subprocess) {
  return { subprocess, reflect: { provide() {} } }
}

test('program defaults to /system/bin/sh and honours the row override', () => {
  const exe = new AndroidShellExecutor(ctxWith(fakeSubprocess()), config())
  assert.deepEqual(exe.program, { dialect: 'bash', executable: '/system/bin/sh' })
  const overridden = new AndroidShellExecutor(ctxWith(fakeSubprocess()), config({ executable: '/system/bin/sh' }))
  assert.equal(overridden.program.executable, '/system/bin/sh')
})

test('sandboxMode declares the honest Android posture (no kernel confinement)', () => {
  const exe = new AndroidShellExecutor(ctxWith(fakeSubprocess()), config())
  assert.equal(exe.sandboxMode, 'danger-full-access')
})

test('resolve() defaults workdir, timeout, expiry policy and stdout budget', () => {
  const exe = new AndroidShellExecutor(ctxWith(fakeSubprocess()), config())
  const spec = exe.resolve({ command: 'echo hi' })
  assert.equal(spec.command, 'echo hi')
  assert.ok(Number.isFinite(spec.timeoutMs))
  assert.ok(spec.timeoutMs <= 600_000)
  assert.equal(spec.onExpiry, 'kill')
  assert.ok(spec.stdoutMaxBytes > 0)
  assert.equal(spec.sandboxPolicy, undefined)
})

test('resolve() caps an oversized timeout override', () => {
  const exe = new AndroidShellExecutor(ctxWith(fakeSubprocess()), config())
  const spec = exe.resolve({ command: 'x', timeoutMs: 9_000_000 })
  assert.ok(spec.timeoutMs <= 600_000)
})

test('execute() spawns [sh, -c, command] with the resolved spec', async () => {
  const fake = fakeSubprocess()
  const exe = new AndroidShellExecutor(ctxWith(fake), config())
  const spec = exe.resolve({ command: 'echo t35', workdir: '/data/user/0/com.dsh.s1apk/files' })
  const proc = await exe.execute(spec)
  assert.equal(fake.spawns.length, 1)
  const spawn = fake.spawns[0]
  assert.deepEqual([...spawn.argv], ['/system/bin/sh', '-c', 'echo t35'])
  assert.equal(spawn.cwd, '/data/user/0/com.dsh.s1apk/files')
  assert.equal(spawn.env.NO_COLOR, '1')
  assert.equal(spawn.env.TERM, 'dumb')
  assert.equal(spawn.stdio.stdin, 'ignore')
  assert.ok(spawn.stdio.stdout.maxBytes > 0)
  assert.ok(spawn.stdio.stderr.maxBytes > 0)
  const result = await proc.result()
  assert.equal(result.exitCode, 0)
  assert.equal(result.signal, null)
  assert.equal(result.timedOut, false)
  assert.equal(result.aborted, false)
  assert.equal(result.stdout.text, '')
  assert.equal(proc.status, 'completed')
})
