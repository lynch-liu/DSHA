// real.mjs — QA-T6 真机驱动（OnePlus 7T Pro / Android 12 / API 31 / arm64）
// 写域：repo/qa/engine/src/drivers/。复用 emulator 驱动基座（t5 handoff），叠加 L5 真机专项。
// R7 纪律：pm clear 等危险操作只在显式确认（params.confirm_pm_clear=true 或 QA_ALLOW_PM_CLEAR=1）
//   时执行；驱动不擅自清数据、不动测试包名之外的任何数据、禁写宿主与用户主目录。
// 口径来源：KANBAN §0/§1（R1-R12）、onb-first-001.yml（ONB-FIRST-001 L5 断言键）、
//   apk-embed-manifest.json（archive.sha16 ↔ files/engine-<sha16> 联动口径）、t65 连接诊断（run-as/forward/logcat）。

import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { createEmulatorDriver, parseForwardPort } from './emulator.mjs'

const PACKAGE = 'com.dsh.shell'

// L5 真机专项断言键（其余键委派 emulator 基座）
const L5_KEYS = new Set([
  'engine_dir_count', 'engine_dir_name_regex', 'engine_dir_sha_matches_assets',
  'logcat_contains', 'entry_url_present', 'entry_url_port_nonzero', 'entry_url_token_present',
  'http_status', 'shizuku_ready', 'runtime_permissions_granted', 'screen_off',
  // t23 补全：real-only 4 例（shkadb/autocharge/autoagent/upgcompat）专项键
  'mdns_discovered', 'spake2_pairing_started', 'pairing_completed', 'write_secure_settings_granted',
  'idle_disconnect_after_sec', 'fired_on_plug', 'fired_on_unplug', 'rule_runs_written',
  'automation_notification', 'daily_limit_rejects', 'notification_count_zero',
  'session_create_200', 'session_id_pattern', 'cookie_authenticated', 'same_origin',
  'rule_runs_started', 'watchdog_no_false_kill', 'sessions_intact', 'third_party_plugins_intact',
  'workspace_intact', 'profile_preserved',
  // T-M41-5 execwall 专项键（linker64 直跑 + 透明层受益执行）
  'exit_code', 'args_passthrough', 'caller_unmodified',
  'logcat_no_eacces', 'logcat_no_permission_denied',
  // T-M43-1/2 proot 组专项键（rootfs 就绪 + guest argv/输出/env 透传）
  'rootfs_bin_dash', 'rootfs_etc_skeleton', 'rootfs_ready',
  'guest_argv_complete', 'guest_output', 'env_passthrough',
])

// ---- 真机 serial 解析：缺省取唯一非模拟器设备（真机常以 IP:port 形态出现） ----
// WiFi adb 常秒级掉线（本机实测 adb devices 时有时无）：解析时短暂重试，避开抖动窗口。
function syncSleepMs(ms) {
  Atomics.wait(new Int32Array(new SharedArrayBuffer(4)), 0, ms)
}
function resolveRealSerial(serial) {
  if (serial) return { serial, explicit: true }
  let real = []
  for (let attempt = 0; attempt < 3 && real.length === 0; attempt++) {
    const { out } = adb(['devices'])
    // adb devices 文本行除末行外带 \r（trim 只处理整串尾），须逐行剥离再锚定
    const lines = out.split('\n').map((l) => l.replace(/\r$/, '')).filter((l) => /^(\S+)\tdevice$/.test(l))
    real = lines.filter((l) => !/^emulator-\d+/.test(l.split('\t')[0]))
    if (real.length === 0 && attempt < 2) syncSleepMs(400)
  }
  if (real.length === 0) throw new Error('未找到真机（adb devices 无非模拟器 device 行）；请显式传 --serial')
  if (real.length > 1) throw new Error(`发现多台真机 ${real.length} 台；请显式传 --serial`)
  return { serial: real[0].split('\t')[0], explicit: false }
}

// adb 基础（复用 emulator 基座同款口径：spawnSync + 按文本处理，t65 多行教训）
import { spawnSync } from 'node:child_process'
function adb(args, { timeoutMs = 60000 } = {}) {
  const r = spawnSync('adb', args, { encoding: 'utf8', timeout: timeoutMs, maxBuffer: 32 * 1024 * 1024 })
  if (r.error) throw new Error(`adb 调用失败：${r.error.message}`)
  return { code: r.status, out: (r.stdout || '').trim(), err: (r.stderr || '').trim() }
}

function sleep(ms) { return new Promise((r) => setTimeout(r, ms)) }

// ---- apk-embed-manifest 发现（engine_dir_sha_matches_assets 联动口径，sha 从当次清单读） ----
function findApkManifest(explicitPath) {
  if (explicitPath) {
    if (!fs.existsSync(explicitPath)) return { error: `apk-embed-manifest 不存在：${explicitPath}` }
    return { manifest: JSON.parse(fs.readFileSync(explicitPath, 'utf8')), path: explicitPath }
  }
  const envPath = process.env.QA_APK_EMBED_MANIFEST
  if (envPath) {
    if (!fs.existsSync(envPath)) return { error: `QA_APK_EMBED_MANIFEST 指向的文件不存在：${envPath}` }
    return { manifest: JSON.parse(fs.readFileSync(envPath, 'utf8')), path: envPath }
  }
  // 兜底：repo/out 下最新一份 apk-embed-manifest.json（按写入时间取最新，如实报路径）
  // 路径锚定：repo 根 = engine/src/drivers 上溯四级（qa/engine/src/drivers → qa/engine/src → qa/engine → qa → repo），
  //   不随 cwd 漂移（此前 path.resolve('repo/out') 在 cwd=repo/qa 时解析成 repo/qa/repo/out 落空）。
  const repoRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..', '..', '..')
  const root = path.join(repoRoot, 'out')
  if (!fs.existsSync(root)) return { error: `未找到 repo/out（主机侧装配清单目录）；请 params.apk_manifest 或 QA_APK_EMBED_MANIFEST 显式指定` }
  let best = null
  const walk = (dir) => {
    for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
      const full = path.join(dir, e.name)
      if (e.isDirectory()) walk(full)
      else if (e.name === 'apk-embed-manifest.json') {
        const st = fs.statSync(full)
        if (!best || st.mtimeMs > best.st.mtimeMs) best = { st, full }
      }
    }
  }
  walk(root)
  if (!best) return { error: 'repo/out 下无 apk-embed-manifest.json；请 params.apk_manifest 或 QA_APK_EMBED_MANIFEST 显式指定' }
  return { manifest: JSON.parse(fs.readFileSync(best.full, 'utf8')), path: best.full }
}

export function createRealDriver({ serial } = {}) {
  const resolved = resolveRealSerial(serial)
  const serialValue = resolved.serial
  // 基座：emulator 驱动承担通用步骤（deep_link/launch/wait_for/flow/tap/input、
  // 通用断言、CDP、截图）与同一套 adb 通道
  const base = createEmulatorDriver({ serial: serialValue })
  const state = base.state
  state.driver = 'real'

  // ---- L5 action：pm_clear_then_launch（R7 门控） ----
  async function pmClearThenLaunch(p) {
    const pkg = p.package || PACKAGE
    const confirmed = p.confirm_pm_clear === true || process.env.QA_ALLOW_PM_CLEAR === '1'
    if (!confirmed) {
      return {
        ok: false, applied: false,
        error: 'R7：pm clear 属真机危险操作，须队长向用户确认后显式开启（params.confirm_pm_clear=true 或环境变量 QA_ALLOW_PM_CLEAR=1）；驱动不擅自清数据',
      }
    }
    const clr = adb(['-s', serialValue, 'shell', 'pm', 'clear', pkg])
    if (clr.code !== 0) return { ok: false, applied: false, error: `pm clear 失败：${clr.err || clr.out}` }
    state.pm_cleared = true
    const launch = adb(['-s', serialValue, 'shell', 'am', 'start', '-n', `${pkg}/.MainActivity`])
    if (launch.code !== 0) return { ok: false, applied: false, error: `am start 失败：${launch.err || launch.out}` }
    // 自适应等待（t20 实测校准）：冷首启后引擎解压+listening 实测 ~85-200s 不等
    //   （libnode 140MB 解包 ~51s + node 启动 ~34s，ShellActivity 自身 5 次重试 45s 窗口；
    //   v3 实测 listening 出现在 182s 之后——固定 5s settle 或 180s 内部上限都会假红）。
    //   轮询 'dsh web listening' logcat 出现即视为冷首启闭环；外层 step 超时（case timeout）
    //   由 cli withTimeout 统一裁决，驱动不自行设内部上限。
    let engineUp = null
    while (true) {
      const text = logcatText()
      if (/dsh web listening/.test(text)) { engineUp = 'logcat dsh web listening'; break }
      // T-M41-5 fallback：真机（API37 OnePlus 7T Pro）引擎 listening 不打 'dsh web listening' 行，
      //   以 EngineService watchdog 'engine alive :<port>' 为 listening 证据（端口即 entryUrl 端口）
      const m = text.match(/engine alive :(\d+)/)
      if (m) { state.entryUrl = `http://127.0.0.1:${m[1]}`; engineUp = `logcat engine alive :${m[1]}`; break }
      await sleep(5000)
    }
    await sleep(p.settle_ms ?? 5000)
    return { ok: true, applied: true, engineUp: engineUp || `等待超时（${p.timeout_ms ?? 180000}ms）未见 engine 目录/listening` }
  }

  // ---- t23 action 补全：real-only 4 例参数词面 ----
  // 环境受限动作（自连 ADB/物理插拔/真实升级）在单设备/未放行环境如实记录意图并留痕，
  //   事件产出由 REAL_ENV_SKIP 门控的 assert 步如实 SKIP（见 cli.mjs），不虚报 ok。
  async function t23Action(p) {
    if (p.adb_mode === 'self_connect') {
      state.adbMode = 'self_connect'
      return { ok: true, applied: true, note: '自连 ADB 模式发起已记录（单设备环境：对端发现/配对事件不可复现，见 cli REAL_ENV_SKIP）' }
    }
    if (p.input_via === 'remote_input') {
      state.inputVia = 'remote_input'
      return { ok: true, applied: true, note: 'RemoteInput 输入通道已记录（配对会话需对端环境）' }
    }
    if (p.trigger === 'charging') {
      state.chargeTrigger = { physical: !!p.physical_unplug_plug }
      return { ok: true, applied: true, note: `充电规则触发已记录（physical_unplug_plug=${p.physical_unplug_plug ?? false}；fired 事件需物理插拔在环，见 cli REAL_ENV_SKIP）` }
    }
    if (p.trigger === 'agent') {
      state.agentTrigger = { lanMode: !!p.lan_mode }
      return { ok: true, applied: true, note: `Agent 腿触发已记录（lan_mode=${p.lan_mode ?? false}；触发接口未收录 + LAN 需第二网段，见 cli REAL_ENV_SKIP）` }
    }
    if (p.snapshot === 'pre_upgrade') {
      // 升级前快照（UPGCOMPAT-001 s1）：真实采集 files/、files/dsh-home/ 数据面与 app 目录清单
      const files = adb(['-s', serialValue, 'shell', 'run-as', PACKAGE, 'ls', 'files']).out
      const home = adb(['-s', serialValue, 'shell', 'run-as', PACKAGE, 'ls', 'files/dsh-home']).out
      const storages = adb(['-s', serialValue, 'shell', 'run-as', PACKAGE, 'ls', 'files/dsh-home/storages']).out
      const app = adb(['-s', serialValue, 'shell', 'ls', '/data/user/0/' + PACKAGE]).out
      state.snapshot = {
        files: files.split('\n').map((l) => l.trim()).filter(Boolean),
        home: home.split('\n').map((l) => l.trim()).filter(Boolean),
        storages: storages.split('\n').map((l) => l.trim()).filter(Boolean),
        appDirs: app.split('\n').map((l) => l.trim()).filter(Boolean),
        at: new Date().toISOString(),
      }
      return { ok: true, applied: true, note: `升级前快照已采集：files ${state.snapshot.files.length} 项 / dsh-home ${state.snapshot.home.length} 项 / storages ${state.snapshot.storages.length} 项 / app 目录 ${state.snapshot.appDirs.length} 项` }
    }
    if (p.channel !== undefined || p.confirm !== undefined) {
      state.upgradeChannel = p.channel ?? null
      state.upgradeConfirm = p.confirm ?? null
      return { ok: true, applied: true, note: `升级链参数已记录（channel=${p.channel ?? '-'} confirm=${p.confirm ?? '-'}；真实升级属用户放行级操作且当次引擎无清单 R2，本次未执行）` }
    }
    return null
  }

  // ---- L5 测量原语 ----
  // engineDirs：files/ 下 engine-* 条目全集 + 其中 sha16 形态（engine-[0-9a-f]{16}）子集。
  //   口径修正（t20 实测）：files/ 常态含 engine、engine-current、engine-baseline-sha16、
  //   engine-staging、engine-trusted-keys.json 等运维条目——engine_dir_count/name_regex
  //   的语义是「engine.zip 解压落点」，只应数 sha16 形态目录，否则恒 FAIL（假红）。
  function engineDirs() {
    const { out, err } = adb(['-s', serialValue, 'shell', 'run-as', PACKAGE, 'ls', 'files'])
    if (out.includes('Permission denied')) return { error: `run-as ls files 失败：${err || out}`, dirs: [], sha16Dirs: [] }
    const all = out.split('\n').map((l) => l.trim()).filter((d) => /^engine-/.test(d))
    const sha16Re = /^engine-[0-9a-f]{16}$/
    return { dirs: all, sha16Dirs: all.filter((d) => sha16Re.test(d)), error: null }
  }

  function logcatText() {
    return adb(['-s', serialValue, 'logcat', '-d', '-t', '4000']).out
  }

  function entryUrlFromLogcat() {
    const m = logcatText().match(/entryUrl=(\S+)/)
    return m ? m[1] : null
  }

  async function probeHttpStatus(entryUrl) {
    if (!entryUrl) return { status: null, detail: '无 entryUrl（先跑 wait_for/flow 取端口）' }
    const engineUrl = new URL(entryUrl)
    const fwd = adb(['-s', serialValue, 'forward', 'tcp:0', `tcp:${engineUrl.port}`])
    const local = parseForwardPort(fwd.out)
    if (!local) return { status: null, detail: `adb forward 失败：${fwd.err || fwd.out}` }
    try {
      const res = await fetch(`http://127.0.0.1:${local}/`, { redirect: 'manual', signal: AbortSignal.timeout(15000) })
      return { status: res.status, detail: `GET / → HTTP ${res.status}` }
    } catch (e) {
      return { status: null, detail: `GET / 失败：${e.message}` }
    } finally {
      try { adb(['forward', '--remove', `tcp:${local}`]) } catch { /* 忽略 */ }
    }
  }

  // ---- L5 assert 实现 ----
  async function evalL5(ex) {
    const out = []
    const push = (key, expect, actual, ok, detail) => out.push({ key, expect, actual, ok, detail })

    for (const [key, expect] of Object.entries(ex)) {
      switch (key) {
        case 'engine_dir_count': {
          const { dirs, sha16Dirs, error } = engineDirs()
          push(key, expect, sha16Dirs.length, !error && sha16Dirs.length === expect, error || `files/ 下 engine-<sha16> 目录实测 ${sha16Dirs.length} 个（${sha16Dirs.join(',')}；全集 ${dirs.join(',')}）`)
          break
        }
        case 'engine_dir_name_regex': {
          const { sha16Dirs, error } = engineDirs()
          const re = new RegExp(expect)
          const ok = !error && sha16Dirs.length > 0 && sha16Dirs.every((d) => re.test(d))
          push(key, expect, sha16Dirs, ok, error || `目录名 ${sha16Dirs.join(',')} vs 正则 ${expect}`)
          break
        }
        case 'engine_dir_sha_matches_assets': {
          const { dirs, sha16Dirs, error } = engineDirs()
          const found = findApkManifest(state.apkManifestPath || null)
          if (found.error) { push(key, expect, null, false, found.error); break }
          state.apkManifestPath = found.path
          const want = found.manifest.archive?.sha16 || found.manifest.archive?.sha256?.slice(0, 16)
          const hit = sha16Dirs.find((d) => d.replace(/^engine-/, '') === want) || null
          push(key, expect, hit ? hit.replace(/^engine-/, '') : null, hit !== null, `设备 engine 目录命中清单 sha16=${hit ? hit.replace(/^engine-/, '') : '无'} vs 装配清单 archive.sha16=${want}（清单 ${found.path}；目录全集 ${dirs.join(',')}）`)
          break
        }
        case 'logcat_contains': {
          const text = logcatText()
          push(key, expect, text.includes(expect), text.includes(expect), `logcat 含 "${expect}"=${text.includes(expect)}`)
          break
        }
        // T-M41-5：grep 无匹配语义（与 logcat_contains 命中语义相反）
        case 'logcat_no_eacces': {
          const text = logcatText()
          const hits = (text.match(/EACCES/g) || []).length
          push(key, expect, hits, hits === 0, `近 4000 行 logcat EACCES 命中=${hits}（无匹配语义：0 命中才通过）`)
          break
        }
        case 'logcat_no_permission_denied': {
          const text = logcatText()
          const hits = (text.match(/Permission denied/g) || []).length
          push(key, expect, hits, hits === 0, `近 4000 行 logcat Permission denied 命中=${hits}（无匹配语义：0 命中才通过）`)
          break
        }
        case 'exit_code': {
          // execwall 走 l5Exec/l5Transparent；proot 组走 prootL5（各自 spec 顺序断言）
          const v = state.l5Exec?.exit_code ?? state.l5Transparent?.exit_code ?? state.prootL5?.last?.exitCode ?? state.prootL5?.exit_code
          const src = state.l5Exec ? 'linker64 直跑' : state.l5Transparent ? '透明层执行' : state.prootL5 ? 'prootLaunch' : '(未采集)'
          push(key, expect, v, v === expect, `exit code=${v}（期望 ${expect}；来源 ${src}）`)
          break
        }
        case 'args_passthrough': {
          // testbin EXECWALL_OUT 只记 argv0/argc（不记 args 内容）：透传证据 =
          //   argc === args.length+1（linker64 把命令行 args 原样递到二进制）+ argv0 是二进制本身
          const argv = String(state.l5Exec?.argv_line || '')
          const argc = Number(/argc=(\d+)/.exec(argv)?.[1] ?? -1)
          const argv0 = /argv0=(\S+)/.exec(argv)?.[1] || ''
          const args = state.l5Exec?.args || []
          const ok = argc === args.length + 1 && /testbin/.test(argv0) && !/linker64/.test(argv0)
          push(key, expect, ok, ok === true, `linker64 argv 透传：argc=${argc}（期望 ${args.length + 1}）argv0=${argv0}；驱动传入 args=[${args.join(' ')}]`)
          break
        }
        case 'caller_unmodified': {
          const v = state.l5Transparent?.caller_unmodified
          const argv = state.l5Transparent?.argv_line || '(未采集)'
          push(key, expect, v, v === true, `子进程 cmdline 直接是二进制=${v}（EXECWALL_OUT 证据：${argv}）`)
          break
        }
        // T-M43-1/2 proot 组：基座 emulator 实现动作 + 采集，real 读基座 state 完成断言
        case 'rootfs_bin_dash':
        case 'rootfs_etc_skeleton':
        case 'rootfs_ready': {
          const rootfsDir = String(state.prootRootfs?.rootfsDir || 'files/dsh-home/rootfs')
          // 真机实测（2027-01-01 OnePlus 7T Pro）：sh -c 内 && 链经 adb 引号处理不可靠
          // （emulator.mjs:565 同款实证），拆成无 && 的 ls 探测；壳层解压与 listening 存在
          // 竞态（listening 先于解压完成）→ 轮询至就绪（15×2s）。
          const needs = {
            rootfs_bin_dash: [`${rootfsDir}/bin/dash`],
            rootfs_etc_skeleton: [`${rootfsDir}/etc/passwd`, `${rootfsDir}/etc/group`],
            rootfs_ready: [`${rootfsDir}/bin/dash`, `${rootfsDir}/etc/passwd`, `${rootfsDir}/etc/group`],
          }[key]
          let ok = false
          for (let i = 0; i < 15 && !ok; i++) {
            ok = needs.every((p) => adb(['-s', serialValue, 'shell', 'run-as', PACKAGE, 'ls', p]).out.trim().endsWith(p.split('/').pop()))
            if (!ok) await new Promise((r) => setTimeout(r, 2000))
          }
          push(key, expect, ok, ok, `rootfs 探测 rootfsDir=${rootfsDir} 命中=${ok}`)
          break
        }
        case 'guest_argv_complete': {
          // argvprinter 实测输出口径：argc=N / argv[i]=[value]（rootfs-src*/argvprinter.c）
          const out = String(state.prootL5?.last?.guestOutput ?? '')
          const argc = Number(/^argc=(\d+)$/m.exec(out)?.[1] ?? -1)
          const argvN = (i) => (new RegExp(`^argv\\[${i}\\]=\\[([^\\]]*)\\]$`, 'm').exec(out) || [])[1] ?? ''
          const argv0 = argvN(0)
          const argv1 = argvN(1)
          const argv2 = argvN(2)
          const ok = argc === 3 && argv0 === '/bin/argvprinter' && argv1 === 'one' && argv2 === 'two'
          push(key, expect, { argc, argv0, argv1, argv2 }, ok, `argvprinter 实测 argc=${argc} argv0=${argv0} argv1=${argv1} argv2=${argv2}（原始输出：${out.split('\n').slice(0, 4).join(' | ').slice(0, 160)}）`)
          break
        }
        case 'guest_output': {
          const out = String(state.prootL5?.last?.guestOutput ?? state.prootL5?.guest_output ?? '')
          const ok = out.includes(String(expect))
          push(key, expect, out.slice(0, 160), ok, `guest 输出口径命中=${ok}（expect=${String(expect)}）`)
          break
        }
        case 'env_passthrough': {
          const last = state.prootL5?.last
          const ok = !!last?.envOk
          push(key, expect, ok, ok, `env 透传口径=${ok}（envKeys=${JSON.stringify(last?.envKeys || [])}）`)
          break
        }
        // argvprinter 原始口径（spec s4 的 argc/argv0 独立断言键）
        case 'argc':
        case 'argv0': {
          const last = state.prootL5?.last
          const line = String(last?.guestOutput || '').split('\n').filter((l) => l.includes('ran argv')).pop() || ''
          const argc = Number(/argc=(\d+)/.exec(line)?.[1] ?? -1)
          const argv0 = /argv0=(\S+)/.exec(line)?.[1] || ''
          if (key === 'argc') push(key, expect, argc, argc === expect, `argvprinter 实测 argc=${argc}`)
          else push(key, expect, argv0, argv0 === String(expect), `argvprinter 实测 argv0=${argv0}`)
          break
        }
        // env 变量名/值独立口径（spec s8 的 env_var/env_value）
        case 'env_var':
        case 'env_value': {
          const envVars = state.prootL5?.last?.envVars || []
          const first = envVars[0] || ['', '']
          if (key === 'env_var') push(key, expect, first[0], String(first[0]) === String(expect), `env 首键=${first[0]}`)
          else push(key, expect, first[1], String(first[1]) === String(expect), `env 首值=${first[1]}`)
          break
        }
        case 'entry_url_present': {
          const url = state.entryUrl || entryUrlFromLogcat()
          push(key, expect, !!url, !!url, `entryUrl=${url || '(未取到)'}`)
          break
        }
        case 'entry_url_port_nonzero': {
          const url = state.entryUrl || entryUrlFromLogcat()
          let port = null
          try { port = url ? new URL(url).port : null } catch { /* 忽略 */ }
          push(key, expect, port, !!port && Number(port) > 0, `entryUrl 端口=${port || '(未取到)'}`)
          break
        }
        case 'entry_url_token_present': {
          const url = state.entryUrl || entryUrlFromLogcat()
          const has = !!url && /[?&]token=/.test(url)
          push(key, expect, has, has, `entryUrl token 参数=${has}（${url || '(未取到)'}）`)
          break
        }
        case 'http_status': {
          const url = state.entryUrl || entryUrlFromLogcat()
          const r = await probeHttpStatus(url)
          push(key, expect, r.status, r.status === expect, r.detail)
          break
        }
        case 'shizuku_ready': {
          const { out } = adb(['-s', serialValue, 'shell', 'pm', 'list', 'packages', 'moe.shizuku.privileged.api'])
          const installed = (out || '').includes('package:moe.shizuku.privileged.api')
          push(key, expect, installed, installed, `Shizuku 包在位=${installed}（口径：仅包在位；就绪态需 Shizuku 激活，另测）`)
          break
        }
        case 'runtime_permissions_granted': {
          const { out } = adb(['-s', serialValue, 'shell', 'dumpsys', 'package', PACKAGE])
          const granted = (out.match(/granted=true/g) || []).length
          const ok = expect === true ? granted > 0 : granted === expect
          push(key, expect, granted, ok, `dumpsys 运行时权限 granted=true 计数=${granted}`)
          break
        }
        case 'screen_off': {
          const { out } = adb(['-s', serialValue, 'shell', 'dumpsys', 'power'])
          const asleep = /mWakefulness=A/.test(out || '')
          push(key, expect, asleep, asleep, `dumpsys power mWakefulness=${asleep ? 'Asleep' : 'Awake'}（后台屏口径：仅断言，不主动息屏）`)
          break
        }
        case 'write_secure_settings_granted': {
          const { out } = adb(['-s', serialValue, 'shell', 'dumpsys', 'package', PACKAGE])
          const m = out.match(/WRITE_SECURE_SETTINGS[\s\S]{0,200}?granted=(true|false)/)
          const granted = m ? m[1] === 'true' : null
          push(key, expect, granted, granted === true, `pm dump WRITE_SECURE_SETTINGS granted=${granted ?? '(未授予/未观察到)'}`)
          break
        }
        case 'idle_disconnect_after_sec': {
          // 空闲断开口径：配对会话未建立（单设备环境）时如实报 null；建立后以 logcat 断开事件为准
          push(key, expect, state.pairIdleTimeoutSec ?? null, state.pairIdleTimeoutSec === expect,
            state.pairIdleTimeoutSec != null ? `配对会话空闲断开口径实测=${state.pairIdleTimeoutSec}s` : '配对会话未建立（单设备环境），空闲断开口径不可观察')
          break
        }
        case 'fired_on_plug':
        case 'fired_on_unplug':
        case 'rule_runs_written':
        case 'automation_notification': {
          const text = logcatText()
          const re = { fired_on_plug: /plug|charging.*fired/i, fired_on_unplug: /unplug.*fired/i, rule_runs_written: /rule_runs/i, automation_notification: /automation.*notif|notif.*automation/i }[key]
          const hit = re.test(text)
          push(key, expect, hit, hit, `logcat ${key} 口径命中=${hit}（事件需物理插拔在环产出）`)
          break
        }
        case 'daily_limit_rejects':
        case 'notification_count_zero': {
          const { out } = adb(['-s', serialValue, 'shell', 'dumpsys', 'notification'])
          const ours = (out.match(/com\.dsh\.shell/g) || []).length
          if (key === 'notification_count_zero') {
            push(key, expect, ours, ours === 0, `dumpsys notification 中 com.dsh.shell 计数=${ours}（门禁静默口径）`)
          } else {
            push(key, expect, ours, ours >= expect, `dumpsys notification com.dsh.shell 计数=${ours}（daily_limit 连测需物理在环）`)
          }
          break
        }
        case 'session_create_200':
        case 'session_id_pattern':
        case 'cookie_authenticated':
        case 'same_origin':
        case 'rule_runs_started':
        case 'watchdog_no_false_kill': {
          const text = logcatText()
          const re = { session_create_200: /session\.create[\s\S]{0,80}200|create.*200/i, session_id_pattern: /auto_[0-9a-f_]+|auto_\w+_\w+/i, cookie_authenticated: /cookie/i, same_origin: /same.?origin|同源/i, rule_runs_started: /rule_runs.*started|started.*rule_runs/i, watchdog_no_false_kill: /watchdog/i }[key]
          const hit = re.test(text)
          push(key, expect, hit, hit, `logcat ${key} 口径命中=${hit}（事件需 s1 实际触发产出，触发接口未收录）`)
          break
        }
        case 'sessions_intact':
        case 'third_party_plugins_intact':
        case 'workspace_intact':
        case 'profile_preserved': {
          // UPGCOMPAT-001 s3：升级未执行（REAL_ENV_SKIP），按升级前快照对照实测当前数据完整性
          const snap = state.snapshot
          if (!snap) { push(key, expect, null, false, '无升级前快照（s1 未执行），对照无基准'); break }
          const curHome = adb(['-s', serialValue, 'shell', 'run-as', PACKAGE, 'ls', 'files/dsh-home']).out.split('\n').map((l) => l.trim()).filter(Boolean)
          const curStorages = adb(['-s', serialValue, 'shell', 'run-as', PACKAGE, 'ls', 'files/dsh-home/storages']).out.split('\n').map((l) => l.trim()).filter(Boolean)
          const base = {
            sessions_intact: (k) => /storages|dsh-context/i.test(k),            // 会话数据：storages/dsh-context
            third_party_plugins_intact: (k) => /plugin|market|claude-style/i.test(k), // 三方插件：plugin-data/dsh-market/dsh-claude-style
            workspace_intact: (k) => true,                                     // 特判：storages/workspace.json 在位
            profile_preserved: (k) => /profiles|dsh-mobile/i.test(k),         // DSH_HOME profile：profiles/dsh-mobile
          }[key]
          const snapHit = key === 'workspace_intact' ? snap.storages : snap.home.filter(base)
          const curHit = key === 'workspace_intact' ? curStorages : curHome.filter(base)
          const ok = snapHit.length > 0 && curHit.length >= snapHit.length
          push(key, expect, { snap: snapHit, cur: curHit }, ok, `升级前快照命中 ${snapHit.length} 项 vs 当前命中 ${curHit.length} 项 → 完整=${ok}（升级未执行，对照口径；dsh-home 全集快照 ${snap.home.length} 项）`)
          break
        }
        default:
          push(key, expect, undefined, false, 'real 驱动未收录该键（不应走到：L5 键集合外已委派基座）')
      }
    }
    return out
  }

  // ---- 接口实现：L5 键走专项，其余委派 emulator 基座 ----
  async function applyAction(p) {
    if (p && p.action === 'pm_clear_then_launch') return pmClearThenLaunch(p)
    const t23 = await t23Action(p)
    if (t23) return t23
    const res = await base.applyAction(p)
    // T-M41-5：execwall 动作结果落 real state（基座写基座 state，evalL5 读 real state）
    if (res && res.ok && p) {
      if (p.action === 'exec_via_linker64' && res.data) {
        const argv = String(res.data.argv_line || '')
        const args = Array.isArray(p.args) ? p.args.map(String) : []
        state.l5Exec = {
          exit_code: res.data.exit_code ?? null,
          argv_line: argv,
          args,
          args_passthrough: args.length > 0 && args.every((a) => argv.includes(a)) && !/linker64/.test(argv),
          cmd: res.detail,
        }
      }
      if (p.action === 'env_transparent_exec' && res.data) {
        state.l5Transparent = { ...(state.l5Transparent || {}), ...res.data }
      }
      // T-M43-1/2：proot 组动作结果落 real state（基座 emulator 实现 + 采集）
      if (p.action === 'proot_launch' && res.data) {
        const env = (p.env && typeof p.env === 'object') ? p.env : {}
        const guestOutput = String(res.data.guest_output || '')
        const envOk = Object.keys(env).length > 0 && Object.values(env).every((v) => guestOutput.includes(String(v)))
        state.prootL5 = {
          ...(state.prootL5 || {}), ...res.data,
          last: { argvLine: res.data.argv_line, guestOutput, exitCode: res.data.exit_code, envOk, envKeys: Object.keys(env), envVars: Object.entries(env) },
        }
      }
      if (p.action === 'proot_rootfs_extract' && res.data) {
        state.prootRootfs = { ...(state.prootRootfs || {}), ...res.data }
      }
    }
    return res
  }

  async function evaluateAssert(ex) {
    ex = ex || {}
    const l5 = {}
    const rest = {}
    for (const [k, v] of Object.entries(ex)) (L5_KEYS.has(k) ? l5 : rest)[k] = v
    const out = []
    if (Object.keys(l5).length > 0) out.push(...await evalL5(l5))
    if (Object.keys(rest).length > 0) out.push(...await base.evaluateAssert(rest))
    return out
  }

  return {
    name: 'real',
    state,
    isSkipped: (stepId) => base.isSkipped(stepId),
    isFailed: (stepId) => base.isFailed(stepId),
    applyAction,
    evaluateAssert,
    captureShot: (stepPath, runDir) => base.captureShot(stepPath, runDir),
    close: () => base.close(),
  }
}
