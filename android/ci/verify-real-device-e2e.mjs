#!/usr/bin/env node
// verify-real-device-e2e.mjs — 真机全链路防回归验收门禁（覆盖升级 / 持久化 / 端口稳定 / 资产 / 深链 / SELinux link）
// Usage:
//   node android/ci/verify-real-device-e2e.mjs --serial <serial> --apk <path-to-apk> [--no-install] [--api-key-file <path>]
import fs from 'node:fs'
import path from 'node:path'
import { execFileSync, spawnSync } from 'node:child_process'
import { randomBytes } from 'node:crypto'

const PKG = 'com.dsh.shell'
const ADB = process.env.ADB_PATH || path.join(process.env.LOCALAPPDATA || '', 'Android', 'Sdk', 'platform-tools', 'adb.exe')

function parseArgs(argv) {
  const o = { serial: '', apk: '', install: true, apiKeyFile: '' }
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i]
    if (a === '--serial') o.serial = argv[++i] || ''
    else if (a === '--apk') o.apk = argv[++i] || ''
    else if (a === '--no-install') o.install = false
    else if (a === '--api-key-file') o.apiKeyFile = argv[++i] || ''
  }
  return o
}

const opts = parseArgs(process.argv.slice(2))
if (!opts.serial) {
  console.error('Usage: node android/ci/verify-real-device-e2e.mjs --serial <serial> --apk <apk> [--no-install] [--api-key-file <file>]')
  process.exit(2)
}

const checks = []
function record(id, ok, detail = '') {
  checks.push({ id, ok: Boolean(ok), detail: String(detail) })
  const tag = ok ? '[PASS]' : '[FAIL]'
  console.log(`${tag} ${id}${detail ? ' :: ' + detail : ''}`)
}

function adb(args, { allowFail = false, timeout = 60000 } = {}) {
  const r = spawnSync(ADB, ['-s', opts.serial, ...args], { encoding: 'utf8', timeout, maxBuffer: 20 * 1024 * 1024 })
  if (!allowFail && r.status !== 0) {
    throw new Error(`adb ${args.join(' ')} failed (${r.status}): ${(r.stderr || r.stdout || '').trim()}`)
  }
  return { code: r.status ?? -1, stdout: (r.stdout || '').trim(), stderr: (r.stderr || '').trim() }
}

function sh(cmd, o = {}) {
  return adb(['shell', cmd], o)
}

function runAs(cmd, o = {}) {
  return sh(`run-as ${PKG} ${cmd}`, o)
}

function sleep(ms) {
  return new Promise((r) => setTimeout(r, ms))
}

function getApkEngineSha16(apkPath) {
  if (!apkPath || !fs.existsSync(apkPath)) return null
  const ps = `
Add-Type -AssemblyName System.IO.Compression.FileSystem
$z = [System.IO.Compression.ZipFile]::OpenRead($env:DSHA_E2E_APK)
try {
  $e = $z.GetEntry('assets/engine/engine.zip')
  if (-not $e) { exit 1 }
  $s = $e.Open()
  $sha = [System.Security.Cryptography.SHA256]::Create()
  try {
    $h = ([System.BitConverter]::ToString($sha.ComputeHash($s))).Replace('-', '').ToLower()
    Write-Output $h.Substring(0, 16)
  } finally { $sha.Dispose(); $s.Dispose() }
} finally { $z.Dispose() }
`
  return execFileSync('powershell', ['-NoProfile', '-Command', ps], {
    env: { ...process.env, DSHA_E2E_APK: path.resolve(apkPath) },
    encoding: 'utf8',
  }).trim()
}

function getTopActivity() {
  const r = sh('dumpsys activity activities', { allowFail: true })
  const m = r.stdout.match(/mResumedActivity:.*?\s([A-Za-z0-9_.]+\/[A-Za-z0-9_.]+)/) ||
    r.stdout.match(/topResumedActivity=.*?\s([A-Za-z0-9_.]+\/[A-Za-z0-9_.]+)/) ||
    r.stdout.match(/ResumedActivity:.*?\s([A-Za-z0-9_.]+\/[A-Za-z0-9_.]+)/)
  return m ? m[1] : '(unknown)'
}

function dumpUiText() {
  sh('uiautomator dump /data/local/tmp/dsha-e2e-ui.xml', { allowFail: true, timeout: 15000 })
  const xml = sh('cat /data/local/tmp/dsha-e2e-ui.xml', { allowFail: true }).stdout
  const texts = []
  for (const m of xml.matchAll(/(?:text|content-desc)="([^"]+)"/g)) {
    if (m[1]) texts.push(m[1])
  }
  return texts
}

async function waitForEngineListen(timeoutMs = 150000) {
  const start = Date.now()
  while (Date.now() - start < timeoutMs) {
    const lc = adb(['logcat', '-d', '-s', 'ShellActivity:I', 'EngineService:I', 'EngineInstaller:I'], { allowFail: true }).stdout
    const lines = lc.split(/\r?\n/)
    let listeningUrl = null
    for (const line of lines) {
      const m = line.match(/engine listening:\s*(https?:\/\/\S+)/)
      if (m) listeningUrl = m[1]
    }
    if (listeningUrl) {
      const pid = sh(`pidof ${PKG}`, { allowFail: true }).stdout.split(/\s+/)[0] || ''
      return { listeningUrl, pid, logcat: lc }
    }
    await sleep(2000)
  }
  const lc = adb(['logcat', '-d', '-t', '120'], { allowFail: true }).stdout
  throw new Error(`Timed out waiting for engine listening (${timeoutMs}ms). Tail:\n${lc.slice(-2000)}`)
}

async function cdpEval(pid, expr, { timeoutMs = 20000, awaitPromise = true } = {}) {
  const localPort = 19222 + (Math.floor(Math.random() * 1000))
  adb(['forward', `tcp:${localPort}`, `localabstract:webview_devtools_remote_${pid}`])
  try {
    let targets = []
    for (let i = 0; i < 15; i++) {
      try {
        const res = await fetch(`http://127.0.0.1:${localPort}/json`)
        targets = await res.json()
        if (targets.some((t) => t.type === 'page' && t.url && t.url.includes('127.0.0.1'))) break
      } catch (_) {}
      await sleep(1000)
    }
    const page = targets.find((t) => t.type === 'page' && t.url && t.url.includes('127.0.0.1')) || targets.find((t) => t.type === 'page')
    if (!page || !page.webSocketDebuggerUrl) {
      throw new Error(`No CDP page target found: ${JSON.stringify(targets.map((t) => ({ type: t.type, url: t.url })))}`)
    }
    const wsUrl = page.webSocketDebuggerUrl.replace(/ws:\/\/[^/]+/, `ws://127.0.0.1:${localPort}`)
    return await new Promise((resolve, reject) => {
      const timer = setTimeout(() => { try { ws.close() } catch (_) {} reject(new Error('CDP eval timeout')) }, timeoutMs)
      const ws = new WebSocket(wsUrl)
      ws.addEventListener('open', () => {
        ws.send(JSON.stringify({
          id: 1,
          method: 'Runtime.evaluate',
          params: { expression: expr, returnByValue: true, awaitPromise },
        }))
      })
      ws.addEventListener('message', (ev) => {
        const msg = JSON.parse(String(ev.data))
        if (msg.id === 1) {
          clearTimeout(timer)
          ws.close()
          if (msg.result?.exceptionDetails) {
            reject(new Error(`CDP exception: ${JSON.stringify(msg.result.exceptionDetails)}`))
          } else {
            resolve({ pageUrl: page.url, value: msg.result?.result?.value })
          }
        }
      })
      ws.addEventListener('error', (err) => {
        clearTimeout(timer)
        reject(new Error(`CDP WS error: ${err.message || err}`))
      })
    })
  } finally {
    adb(['forward', '--remove', `tcp:${localPort}`], { allowFail: true })
  }
}

async function launchAppAndWait() {
  sh('input keyevent KEYCODE_WAKEUP', { allowFail: true })
  sh('wm dismiss-keyguard', { allowFail: true })
  sh('cmd statusbar collapse', { allowFail: true })
  adb(['logcat', '-c'], { allowFail: true })
  sh(`am start -n ${PKG}/.MainActivity`)
  return await waitForEngineListen(180000)
}

async function main() {
  console.log(`=== DSHA Real-Device E2E Gate (serial=${opts.serial}) ===`)
  const expectedSha16 = opts.apk ? getApkEngineSha16(opts.apk) : null
  if (opts.apk) {
    console.log(`APK: ${opts.apk} (expected engine sha16=${expectedSha16})`)
  }

  // Capture pre-install engine-current to verify in-place upgrade transition
  const preCurrent = runAs('cat files/engine-current', { allowFail: true }).stdout || '(none)'
  console.log(`Pre-install engine-current: ${preCurrent}`)

  // 1) In-place APK install (NO pm clear!)
  if (opts.install && opts.apk) {
    sh(`am force-stop ${PKG}`, { allowFail: true })
    const r = adb(['install', '-r', '-t', path.resolve(opts.apk)], { timeout: 180000 })
    record('INSTALL-IN-PLACE', r.stdout.includes('Success'), `in-place install (no pm clear): ${r.stdout}`)
  }

  // 2) Cold start after in-place upgrade (may unpack ~88k files if baseline changed → up to 180s)
  sh(`am force-stop ${PKG}`, { allowFail: true })
  await sleep(1500)
  const boot1 = await launchAppAndWait()
  const port1 = Number(new URL(boot1.listeningUrl).port)
  record('ENGINE-BOOT-1', port1 > 0 && Boolean(boot1.pid), `pid=${boot1.pid} url=${boot1.listeningUrl.replace(/token=[^&]+/, 'token=***')}`)

  // Wait briefly for WebView initial load + plugins activation
  await sleep(6000)

  // 3) BUG-UPGRADE-1: Verify engine-current matches new APK assetSha16
  const postCurrent = runAs('cat files/engine-current', { allowFail: true }).stdout
  const baselineFile = runAs('cat files/engine-baseline-sha16', { allowFail: true }).stdout
  if (expectedSha16) {
    record(
      'UPGRADE-BASELINE-REPLACED',
      postCurrent === expectedSha16 && baselineFile === expectedSha16,
      `pre=${preCurrent} -> current=${postCurrent} baseline=${baselineFile} expected=${expectedSha16}`,
    )
  }

  // 4) t85 + t43 + t84: Verify engine-stdout.log has zero @dsh-android incompatibility and zero link EACCES
  // Inspect only the CURRENT boot segment (after the last "ARGV [" line) so historical pre-upgrade boots don't pollute.
  const rawStdoutLog = runAs('tail -n 300 files/dsh-home/engine-stdout.log', { allowFail: true }).stdout
  const lastArgvIdx = rawStdoutLog.lastIndexOf('ARGV [')
  const stdoutLog = lastArgvIdx >= 0 ? rawStdoutLog.slice(lastArgvIdx) : rawStdoutLog
  const hasPluginIncompat = /disabling profile plugin.*@dsh-android|@dsh-android\/[^\s]+.*incompatible/i.test(stdoutLog)
  const hasDeviceTools = /\[android-device\] device tools:\s*\d+\s*registered/.test(stdoutLog)
  const hasLinkEacces = /EACCES:.*link\s+'/i.test(stdoutLog)
  record('T85-PLUGINS-COMPAT', !hasPluginIncompat && hasDeviceTools, `incompat=${hasPluginIncompat} deviceTools=${hasDeviceTools}`)
  record('T84-NO-LINK-EACCES', !hasLinkEacces, hasLinkEacces ? 'FOUND EACCES link error in engine-stdout.log!' : '0 link EACCES errors')
  const prootSize = Number(runAs('stat -c %s files/dsh-home/bin/proot_dynamic', { allowFail: true }).stdout)
  record('PROOT-BINARY-SYNCED', prootSize === 299048, `proot_dynamic size=${prootSize} (expect 299048)`)

  // 5) BUG-PERSIST-2: Stable loopback port persisted & active
  const persistedPort = Number(runAs('cat files/engine-loopback-port', { allowFail: true }).stdout)
  record(
    'PERSIST-STABLE-PORT-1',
    persistedPort >= 20000 && persistedPort <= 32000 && port1 === persistedPort,
    `listening=${port1} persisted=${persistedPort}`,
  )

  // 6) WebView CDP checks: non-zero height, CSP img-src https:, claude-style .br asset 200, localStorage probe
  const probeToken = 'dsha-probe-' + randomBytes(6).toString('hex')
  // Find an actual claude-style asset on device (dsh-claude-style stores them under lib/assets/*.webp.br)
  const claudeAssetRel = runAs(
    "sh -c 'cd files/dsh-home/profiles/dsh-mobile/node_modules/dsh-claude-style && (ls lib/assets/*.webp.br lib/assets/*.png.br assets/*.webp.br lib/assets/*.webp lib/assets/*.png 2>/dev/null | head -n 1)'",
    { allowFail: true },
  ).stdout
  const assetUrlPath = claudeAssetRel
    ? `/dsh-claude-style/${claudeAssetRel.replace(/^lib\//, '').replace(/\.br$/, '')}`
    : ''

  const cdp1 = await cdpEval(
    boot1.pid,
    `(async () => {
      localStorage.setItem('dsha_e2e_persist_probe', ${JSON.stringify(probeToken)});
      const meta = document.querySelector('meta[http-equiv="Content-Security-Policy"]')?.getAttribute('content') || '';
      let assetStatus = -1, assetBytes = 0;
      const assetPath = ${JSON.stringify(assetUrlPath)};
      if (assetPath) {
        const resp = await fetch(assetPath);
        assetStatus = resp.status;
        assetBytes = (await resp.arrayBuffer()).byteLength;
      }
      return {
        origin: location.origin,
        height: document.documentElement.clientHeight,
        textLen: (document.body?.innerText || '').trim().length,
        cspHasHttpsImg: /img-src[^;]*https:/.test(meta),
        probeReadback: localStorage.getItem('dsha_e2e_persist_probe'),
        assetPath,
        assetStatus,
        assetBytes,
      };
    })()`,
  )
  record('WEBVIEW-RENDERED', cdp1.value.height > 0 && cdp1.value.textLen > 0, `h=${cdp1.value.height} textLen=${cdp1.value.textLen} origin=${cdp1.value.origin}`)
  record('T83-CSP-HTTPS-IMG', cdp1.value.cspHasHttpsImg === true, `cspHasHttpsImg=${cdp1.value.cspHasHttpsImg}`)
  if (assetUrlPath) {
    record(
      'T4-T7-CLAUDE-ASSET-200',
      cdp1.value.assetStatus === 200 && cdp1.value.assetBytes > 0,
      `${cdp1.value.assetPath} -> HTTP ${cdp1.value.assetStatus} (${cdp1.value.assetBytes} B, raw=${claudeAssetRel})`,
    )
  } else {
    record('T4-T7-CLAUDE-ASSET-200', false, 'dsh-claude-style assets not found on device')
  }

  // 7) On-device SELinux fs.promises.link fallback probe via real libbili_node.so + android-env.cjs
  const nativeLibDir = sh(`pm path ${PKG}`).stdout.replace(/^package:/, '').replace(/\/base\.apk$/, '/lib/arm64')
  const linkProbeJs = [
    "require(process.env.DSH_HOME + '/../engine/bin/android-env.cjs');",
    "const fs = require('node:fs'), p = require('node:path');",
    '(async () => {',
    "  const a = p.join(process.env.DSH_HOME, 'tmp', 'link-probe.src');",
    "  const b = p.join(process.env.DSH_HOME, 'tmp', 'link-probe.dst');",
    '  fs.rmSync(a, { force: true }); fs.rmSync(b, { force: true });',
    "  fs.writeFileSync(a, 'selinux-ok');",
    '  await fs.promises.link(a, b);',
    '  let eexist = false;',
    "  try { await fs.promises.link(a, b); } catch (e) { eexist = e.code === 'EEXIST'; }",
    "  const got = fs.readFileSync(b, 'utf8');",
    '  fs.rmSync(a, { force: true }); fs.rmSync(b, { force: true });',
    '  console.log(JSON.stringify({ got, eexist }));',
    '})();',
  ].join('\n')
  const linkProbeB64 = Buffer.from(linkProbeJs, 'utf8').toString('base64')
  const linkProbeOut = runAs(
    `sh -c 'echo "${linkProbeB64}" | base64 -d > files/dsh-home/tmp/link-probe.cjs && LD_LIBRARY_PATH=${nativeLibDir} DSH_HOME=/data/user/0/${PKG}/files/dsh-home ${nativeLibDir}/libbili_node.so files/dsh-home/tmp/link-probe.cjs; rc=$?; rm -f files/dsh-home/tmp/link-probe.cjs; exit $rc'`,
    { allowFail: true },
  )
  const linkProbeOk = linkProbeOut.code === 0 && linkProbeOut.stdout.includes('"got":"selinux-ok"') && linkProbeOut.stdout.includes('"eexist":true')
  record('ANDROID-SELINUX-LINK-SHIM', linkProbeOk, linkProbeOut.stdout || linkProbeOut.stderr)

  // 7b) M4.3 On-device transparent proot spawn('dash') via real libbili_node.so + android-env.cjs
  //     Verifies android-env.cjs automatically injects LD_LIBRARY_PATH for libtalloc.so + FORCE_INTERP + exit code passthrough.
  const prootProbeJs = [
    "require(process.env.DSH_HOME + '/../engine/bin/android-env.cjs');",
    "const cp = require('node:child_process');",
    "const r = cp.spawnSync('dash', ['-c', 'echo PROOT_TRANSPARENT_OK; exit 42'], { encoding: 'utf8' });",
    "console.log(JSON.stringify({ status: r.status, stdout: (r.stdout || '').trim(), stderr: (r.stderr || '').slice(0, 200) }));",
  ].join('\n')
  const prootProbeB64 = Buffer.from(prootProbeJs, 'utf8').toString('base64')
  const prootProbeOut = runAs(
    `sh -c 'echo "${prootProbeB64}" | base64 -d > files/dsh-home/tmp/proot-probe.cjs && LD_LIBRARY_PATH=${nativeLibDir} DSH_HOME=/data/user/0/${PKG}/files/dsh-home ${nativeLibDir}/libbili_node.so files/dsh-home/tmp/proot-probe.cjs; rc=$?; rm -f files/dsh-home/tmp/proot-probe.cjs; exit $rc'`,
    { allowFail: true },
  )
  const prootProbeOk =
    prootProbeOut.code === 0 &&
    prootProbeOut.stdout.includes('"status":42') &&
    prootProbeOut.stdout.includes('PROOT_TRANSPARENT_OK')
  record('PROOT-TRANSPARENT-SPAWN-DASH', prootProbeOk, prootProbeOut.stdout || prootProbeOut.stderr)

  // 8) BUG-PERSIST-1 + BUG-PERSIST-2: Write user dark mode + deepseek theme to cordis.patch.yml, force-stop & restart!
  const patchRel = 'files/dsh-home/profiles/dsh-mobile/cordis.patch.yml'
  // Read raw bytes via base64 so Windows adb shell PTY CRLF translation never corrupts YAML into \r\r\n!
  const origPatchB64Raw = runAs(`base64 ${patchRel}`).stdout.replace(/\s+/g, '')
  const origPatchBuf = Buffer.from(origPatchB64Raw, 'base64')
  const origPatch = origPatchBuf.toString('utf8').replace(/\r\n/g, '\n').replace(/\r/g, '')
  const strippedPatch = origPatch
    .replace(/\n?- id: ui-theme[\s\S]*?(?=\n- |\n*$)/g, '')
    .replace(/\n?- id: ui-skin-claude-style[\s\S]*?(?=\n- |\n*$)/g, '')
    .trimEnd()
  const probePatch = strippedPatch + `\n- id: ui-theme\n  name: '@deepseek-ai/dsh-client-ui-theme'\n  config:\n    preference: dark\n- id: ui-skin-claude-style\n  name: dsh-claude-style\n  config:\n    brand: deepseek\n    sodium: on\n`
  // Safely write probePatch & restore origPatch via base64 (lossless, pure LF)
  const b64Probe = Buffer.from(probePatch, 'utf8').toString('base64')
  const b64Orig = origPatchBuf.toString('base64')
  runAs(`sh -c 'echo "${b64Probe}" | base64 -d > ${patchRel}'`)

  try {
    // Background the Activity briefly so WebView flushes in-memory localStorage to LevelDB
    // (matches real user swiping home before killing from Recents, instead of instant SIGKILL mid-write).
    sh('input keyevent KEYCODE_HOME', { allowFail: true })
    await sleep(3000)
    sh(`am force-stop ${PKG}`)
    await sleep(2000)
    const boot2 = await launchAppAndWait()
    const port2 = Number(new URL(boot2.listeningUrl).port)
    await sleep(5000)

    record('PERSIST-PORT-ACROSS-RESTART', port2 === port1 && port2 === persistedPort, `before=${port1} after=${port2} file=${persistedPort}`)

    const afterPatch = runAs(`cat ${patchRel}`).stdout
    const patchSurvived =
      afterPatch.includes('preference: dark') &&
      afterPatch.includes('brand: deepseek') &&
      afterPatch.includes('@dsh-android/plugin-device')
    record('PERSIST-CORDIS-PATCH-ACROSS-RESTART', patchSurvived, `dark=${afterPatch.includes('preference: dark')} deepseek=${afterPatch.includes('brand: deepseek')}`)

    const cdp2 = await cdpEval(
      boot2.pid,
      `(() => {
        const v = localStorage.getItem('dsha_e2e_persist_probe');
        localStorage.removeItem('dsha_e2e_persist_probe');
        return {
          origin: location.origin,
          probe: v,
          themeClass: document.documentElement.className,
          dsThemeSource: document.documentElement.dataset?.dsThemeSource || '',
          claudeStyle: document.documentElement.dataset?.dshClaudeStyle || '',
          claudePalette: document.documentElement.dataset?.dshClaudePalette || '',
        };
      })()`,
    )
    record(
      'PERSIST-LOCALSTORAGE-ACROSS-RESTART',
      cdp2.value.probe === probeToken,
      `origin=${cdp2.value.origin} got=${cdp2.value.probe} expect=${probeToken} theme=${cdp2.value.dsThemeSource}/${cdp2.value.themeClass}`,
    )
    record(
      'PERSIST-DARK-THEME-APPLIED-IN-DOM',
      cdp2.value.dsThemeSource === 'dark' || /\bdark\b/.test(cdp2.value.themeClass),
      `dsThemeSource=${cdp2.value.dsThemeSource} class=${cdp2.value.themeClass} claudePalette=${cdp2.value.claudePalette} claudeStyle=${cdp2.value.claudeStyle}`,
    )

    // Check IndexedDB orphan cleanup (should only have active origin, no stale random ports)
    const idbDirs = runAs('ls app_webview/Default/IndexedDB', { allowFail: true }).stdout
      .split(/\s+/)
      .filter((n) => n.startsWith('http_127.0.0.1_'))
    const staleIdb = idbDirs.filter((n) => !n.includes(`_${port2}.`) && !n.includes('_8787.'))
    record('PERSIST-NO-STALE-IDB-ORIGINS', staleIdb.length === 0, `dirs=${JSON.stringify(idbDirs)}`)
  } finally {
    // Restore original cordis.patch.yml cleanly
    runAs(`sh -c 'echo "${b64Orig}" | base64 -d > ${patchRel}'`, { allowFail: true })
  }

  // 9) D-QA-17 Native Deep Links routing
  sh('cmd statusbar collapse', { allowFail: true })
  const deepLinkTests = [
    { id: 'DEEPLINK-PERMISSIONS', uri: 'dshdroid://permissions', expectAct: 'PermissionActivity' },
    { id: 'DEEPLINK-SETTINGS', uri: 'dshdroid://settings', expectAct: 'SettingsActivity' },
    { id: 'DEEPLINK-AUTOMATION', uri: 'dshdroid://automation', expectAct: 'AutomationActivity' },
    { id: 'DEEPLINK-ENGINE', uri: 'dshdroid://engine', expectAct: 'MainActivity', expectText: /引擎|Engine/i },
    { id: 'DEEPLINK-DIAGNOSTICS', uri: 'dshdroid://diagnostics', expectAct: 'MainActivity', expectText: /ReliabilityDoctor|诊断|自检|Doctor/i },
    { id: 'DEEPLINK-OPEN', uri: 'dshdroid://open', expectAct: 'MainActivity' },
  ]
  for (const t of deepLinkTests) {
    sh(`am start -a android.intent.action.VIEW -d "${t.uri}"`)
    await sleep(2500)
    const top = getTopActivity()
    let ok = top.includes(t.expectAct)
    let extra = `top=${top}`
    if (ok && t.expectText) {
      const texts = dumpUiText()
      const hit = texts.some((s) => t.expectText.test(s))
      ok = hit
      extra += ` textHit=${hit} sample=${JSON.stringify(texts.slice(0, 6))}`
    }
    record(t.id, ok, extra)
  }

  const fails = checks.filter((c) => !c.ok)
  console.log(`\n=== SUMMARY: ${checks.length - fails.length}/${checks.length} PASS, ${fails.length} FAIL ===`)
  if (fails.length > 0) process.exit(1)
}

main().catch((err) => {
  console.error('[FATAL]', err.stack || err.message)
  process.exit(1)
})
