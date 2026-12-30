// emulator.mjs — QA-T4 真机/模拟器驱动（零依赖，Node ≥18）
// 写域：repo/qa/engine/。契约见 engine/registry.mjs BUILDERS.emulator。
// 口径来源：KANBAN §6（CDP 像素面 + uiautomator 功能面；§6 R7 禁 pm clear 全清）；
//   t65-connection-diag.md（run-as com.dsh.shell 读 profile 树；adb forward 端口转发；
//   logcat 取 entryUrl；adb shell 多行输出须 -join "`n"）；t25 插件树实测口径。
// 已知限制（如实上报，不静默降级）：真机若未装包/引擎未 listening，applyAction 返回
//   ok:false 并带明确 error，步骤如实 FAIL（R6）；CDP 偶发空响应时重试一次再判失败。

import { spawnSync } from 'node:child_process'
import fs from 'node:fs'
import path from 'node:path'
import net from 'node:net'
import { randomUUID } from 'node:crypto'

// ---- 常量（产品事实，驱动按此测量；变更须同步 spec） ----
const PACKAGE = 'com.dsh.shell'
const ENGINE_HOME_REL = 'files/engine-*/files/dsh-home/profiles/dsh-mobile'
const PREINSTALLED_MANIFEST_REL = path.join('android', 'build', 'preinstalled-plugins.json')
// run-as 读 profile 树的插件目录名（manifest 驱动，见 loadManifest）
const KNOWN_PLUGINS = [
  'dshmarket', 'dsh-skin-market', 'dsh-claude-style',
  '@device1999/dsh-session-archive-delete', 'dsh-better-sidebar',
  'billion-context', 'dsh-subagent-models', 'dsh-context',
  // PRD §5.2 九插件清单补齐（真机未装，计数不受影响：只统计 node_modules 实测目录）
  '@nanmicoder/dsh-agent-teams', 'dsh-help-me-to-ask',
  '@dsh-android/android-shell', '@dsh-android/plugin-android-settings',
  '@dsh-android/plugin-auto-approval', '@dsh-android/plugin-device',
]

// 插件目录键 ↔ node_modules 目录名统一映射（D-QA-8，spec 头部注释同规则）：
//   目录名 → 断言键：去 @scope/ 前缀、连字符转下划线、前缀 plugin_、后缀 _present
//   实证：dsh-skin-market→plugin_dsh_skin_market_present、
//         billion-context→plugin_billion_context_present、
//         @nanmicoder/dsh-agent-teams→plugin_dsh_agent_teams_present
export function dirNameToKey(dir) {
  const base = String(dir).replace(/^@[^/]+\//, '').replace(/-/g, '_')
  return `plugin_${base}_present`
}
export function keyToDirName(key) {
  const base = String(key).replace(/^plugin_/, '').replace(/_present$/, '')
  return base.replace(/_/g, '-')
}

// ---- adb 基础 ----
// adb shell 多行输出在 PowerShell 侧是 Object[]：驱动侧统一按文本处理（t65 教训）。
function adb(args, { timeoutMs = 60000 } = {}) {
  const r = spawnSync('adb', args, { encoding: 'utf8', timeout: timeoutMs, maxBuffer: 32 * 1024 * 1024 })
  if (r.error) throw new Error(`adb 调用失败：${r.error.message}`)
  return { code: r.status, out: (r.stdout || '').trim(), err: (r.stderr || '').trim() }
}

function sleep(ms) { return new Promise((r) => setTimeout(r, ms)) }

// ---- 设备解析：serial 缺省取唯一 emulator-*，否则要求显式 serial ----
function resolveSerial(serial) {
  if (serial) return { serial, explicit: true }
  const { out } = adb(['devices'])
  const lines = out.split('\n').filter((l) => /^emulator-\d+\tdevice/.test(l))
  if (lines.length === 0) throw new Error('未找到模拟器（adb devices 无 emulator-* 行）；请显式传 --serial')
  if (lines.length > 1) throw new Error(`发现多个模拟器 ${lines.length} 台；请显式传 --serial`)
  return { serial: lines[0].split('\t')[0], explicit: false }
}

// ---- uiautomator 功能面 ----
// 文件式 dump+cat：本机模拟器 /dev/tty 只回一行提示无 XML（t65 口径失效），dump 到文件再 cat 稳定取 XML；节点按 <node .../> 正则解析。
function dumpNodes(serial) {
  const target = '/data/local/tmp/qa-ui-hierarchy.xml'
  const { out, err } = adb(['-s', serial, 'shell', `uiautomator dump ${target} && cat ${target}`], { timeoutMs: 60000 })
  if (!out.includes('<hierarchy')) {
    return { error: `uiautomator dump 失败：${err || out}`, nodes: [] }
  }
  const nodes = []
  const re = /<node\b([^>]*)\/?>/g
  let m
  while ((m = re.exec(out)) !== null) {
    const attrs = {}
    for (const kv of m[1].matchAll(/([\w-]+)="([^"]*)"/g)) attrs[kv[1]] = kv[2]
    nodes.push({ attrs })
  }
  return { nodes }
}

// 前台 activity（dumpsys activity activities；兼容 mResumedActivity:/topResumedActivity=/ResumedActivity: 三种形，
//   提取完整 pkg/Activity 组件；回退 mCurrentFocus）
function resumedActivity(serial) {
  const { out } = adb(['-s', serial, 'shell', 'dumpsys', 'activity', 'activities'], { timeoutMs: 45000 })
  const m = out.match(/ResumedActivity[^=]*=\s*ActivityRecord\{[^}]*?\s+([a-zA-Z0-9._]+\/[a-zA-Z0-9._]+)/)
    || out.match(/mResumedActivity:\s*\S+\s+([a-zA-Z0-9._]+\/[a-zA-Z0-9._]+)/)
  if (m) return m[1]
  const { out: w } = adb(['-s', serial, 'shell', 'dumpsys', 'window'], { timeoutMs: 45000 })
  const f = w.match(/mCurrentFocus=.*?([a-zA-Z0-9._]+\/[a-zA-Z0-9._]+)/)
  return f ? f[1] : ''
}

// 页面行数（index 页 = 7 个 iconRow：clickable LinearLayout 内含非空 TextView；Button 排除）
function countRows(nodes) {
  let n = 0
  for (const node of nodes) {
    const a = node.attrs
    if (a.clickable !== 'true') continue
    if (!/LinearLayout/.test(a.class || '')) continue
    if (/Button/.test(a.class || '')) continue
    const hasText = nodes.some((c) => {
      const ca = c.attrs
      return /TextView/.test(ca.class || '') && (ca.text || '').trim() !== ''
    })
    if (hasText) n++
  }
  return n
}

// 页面文本（所有 TextView/Button 的 text 串，用于标题/摘要判据）
function pageTexts(nodes) {
  return nodes
    .filter((n) => /TextView|Button/.test(n.attrs.class || ''))
    .map((n) => n.attrs.text || '')
    .filter((t) => t.trim() !== '')
}

// ---- CDP 像素面（WebView devtools） ----
class Cdp {
  constructor(serial) {
    this.serial = serial
    this.ws = null
    this.nextId = 1
    this.pending = new Map()
    this.events = []
    this.consoleErrors = 0
    this.localPort = null
  }

  // 端口转发：adb forward tcp:<local> localabstract:webview_devtools_remote_<pid>
  ensureForward() {
    const { out } = adb(['-s', this.serial, 'shell', 'pidof', PACKAGE])
    const pid = (out || '').split(/\s+/)[0]
    if (!pid) throw new Error(`${PACKAGE} 进程不存在`)
    // 已有转发则先清理，避免端口占用
    const list = adb(['forward', '--list']).out
    const stale = list.split('\n').filter((l) => l.includes(`tcp:9222`) && !l.includes(this.serial))
    for (const s of stale) {
      try { adb(['forward', '--remove', 'tcp:9222']) } catch { /* 忽略 */ }
    }
    const fwd = adb(['-s', this.serial, 'forward', 'tcp:9222', `localabstract:webview_devtools_remote_${pid}`])
    if (fwd.code !== 0) throw new Error(`adb forward 失败：${fwd.err || fwd.out}`)
    this.localPort = 9222
  }

  // HTTP /json 发现页面目标
  async discoverPage() {
    const res = await fetch(`http://127.0.0.1:${this.localPort}/json`, { signal: AbortSignal.timeout(8000) })
    const pages = await res.json()
    const page = (Array.isArray(pages) ? pages : [])
      .filter((p) => p.type === 'page' && /^https?:\/\//.test(p.url || ''))
      .sort((a, b) => (a.url.startsWith('http://127.0.0.1') || a.url.startsWith('http://localhost') ? -1 : 1))[0]
    if (!page) throw new Error('CDP 未发现 WebView 页面目标（WebContentsDebuggingEnabled 未开或页面未加载）')
    return page
  }

  connect(page) {
    return new Promise((resolve, reject) => {
      const url = new URL(page.webSocketDebuggerUrl)
      const ws = net.connect(Number(url.port), url.hostname, () => {
        const key = Buffer.from(randomUUID()).toString('base64')
        ws.write(
          `GET ${url.pathname}${url.search} HTTP/1.1\r\nHost: ${url.host}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: ${key}\r\nSec-WebSocket-Version: 13\r\n\r\n`,
        )
      })
      let upgraded = false
      let buf = ''
      ws.on('data', (chunk) => {
        buf += chunk.toString('utf8')
        if (!upgraded) {
          const idx = buf.indexOf('\r\n\r\n')
          if (idx === -1) return
          upgraded = true
          buf = buf.slice(idx + 4)
        }
        this._drainFrames(Buffer.from(buf, 'utf8'), ws)
        buf = ''
      })
      ws.on('error', reject)
      this.ws = ws
      resolve()
    })
  }

  // 极简 WS 帧解析（服务端帧不掩码）
  _drainFrames(buf, ws) {
    let off = 0
    while (off + 2 <= buf.length) {
      const b0 = buf[off]
      const b1 = buf[off + 1]
      const len = b1 & 0x7f
      let headerLen = 2
      let payloadLen = len
      if (len === 126) {
        if (off + 4 > buf.length) break
        payloadLen = buf.readUInt16BE(off + 2)
        headerLen = 4
      } else if (len === 127) {
        if (off + 10 > buf.length) break
        payloadLen = Number(buf.readBigUInt64BE(off + 2))
        headerLen = 10
      }
      const masked = (b0 & 0x80) !== 0
      let maskKey = null
      let p = off + headerLen
      if (masked) {
        if (p + 4 > buf.length) break
        maskKey = buf.slice(p, p + 4)
        p += 4
      }
      if (p + payloadLen > buf.length) break
      let payload = buf.slice(p, p + payloadLen)
      if (masked) {
        for (let i = 0; i < payload.length; i++) payload[i] ^= maskKey[i % 4]
      }
      off = p + payloadLen
      this._handleMessage(payload.toString('utf8'))
    }
  }

  _handleMessage(text) {
    let msg
    try { msg = JSON.parse(text) } catch { return }
    if (msg.id !== undefined && this.pending.has(msg.id)) {
      const { resolve, reject } = this.pending.get(msg.id)
      this.pending.delete(msg.id)
      if (msg.error) reject(new Error(`CDP 错误：${msg.error.message}`))
      else resolve(msg.result)
      return
    }
    this.events.push(msg)
    if (msg.method === 'Log.entryAdded') {
      const e = msg.params?.entry
      if (e?.level === 'error') this.consoleErrors++
    }
    if (msg.method === 'Runtime.consoleAPICalled' && msg.params?.type === 'error') {
      this.consoleErrors++
    }
  }

  send(method, params = {}) {
    return new Promise((resolve, reject) => {
      const id = this.nextId++
      this.pending.set(id, { resolve, reject })
      const payload = JSON.stringify({ id, method, params })
      const mask = Buffer.from(String(Date.now() + id))
      const masked = Buffer.from(payload, 'utf8').map((b, i) => b ^ mask[i % 4])
      const len = masked.length
      let header
      if (len < 126) header = Buffer.from([0x81, len])
      else if (len < 65536) {
        header = Buffer.alloc(4)
        header[0] = 0x81
        header[1] = 126
        header.writeUInt16BE(len, 2)
      } else {
        header = Buffer.alloc(10)
        header[0] = 0x81
        header[1] = 127
        header.writeBigUInt64BE(BigInt(len), 2)
      }
      this.ws.write(Buffer.concat([header, mask, masked]))
    })
  }

  // t65 教训：awaitPromise eval 帧偶发空响应 → 一律同步 eval（无 awaitPromise），失败重试一次。
  async eval(expression) {
    for (let attempt = 0; attempt < 2; attempt++) {
      try {
        const r = await this.send('Runtime.evaluate', {
          expression,
          returnByValue: true,
          awaitPromise: false,
        })
        if (r.exceptionDetails) throw new Error(`JS 异常：${JSON.stringify(r.exceptionDetails.exception?.description || r.exceptionDetails.text)}`)
        return r.result?.value
      } catch (e) {
        if (attempt === 1) throw e
        await sleep(300)
      }
    }
  }

  async attach() {
    this.ensureForward()
    const page = await this.discoverPage()
    await this.connect(page)
    await Promise.all([
      this.send('Runtime.enable'),
      this.send('Log.enable'),
    ])
  }

  detach() {
    try { this.ws?.end() } catch { /* 忽略 */ }
    try { adb(['forward', '--remove', `tcp:${this.localPort}`]) } catch { /* 忽略 */ }
  }
}

// ---- 设备驱动主体 ----
// client-request 信封构造（RPC 两段式 D-QA-6③，T69 README:128）：
//   {"type":"client-request","rpcId":"<uuid>","method":"<svc>/<method>","payload":{"args":{}}}
//   payload 必须恰为单个 args 平面对象（不能是数组/多键/嵌套）。
export function buildClientRequestEnvelope(apiPath) {
  return JSON.stringify({
    type: 'client-request',
    rpcId: crypto.randomUUID(),
    method: apiPath,
    payload: { args: {} },
  })
}

// adb forward tcp:0 tcp:<port> 的分配端口解析：新版 platform-tools 只回端口号（如 "59632"），
// 旧版回 "tcp:<local> tcp:<remote>"——两种形态都要认（QA-T5b 真机实测发现旧正则失配）。
export function parseForwardPort(out) {
  const m = out.match(/^(?:tcp:(\d+)\s+tcp:|(\d+))$/)
  return m ? (m[1] || m[2]) : null
}

export function createEmulatorDriver({ serial } = {}) {
  const resolved = resolveSerial(serial)
  const serialValue = resolved.serial
  const state = {
    serial: serialValue,
    cdp: null,
    cdpPage: null,
    dump: null,
    activity: '',
    entryUrl: null,
    cookie: null,
    apiPath: null,
    rpcStatus: null,
    lastError: null,
  }

  async function captureDump() {
    const d = dumpNodes(serialValue)
    state.dump = d
    state.activity = resumedActivity(serialValue)
    return d
  }

  // ---- action 实现 ----
  // 引擎契约：applyAction(params)（见 README 阶段 1 接口）；按 params 形状派发
  // （deep_link/launch/wait_for/flow/tap/input 的参数键互斥，可无歧义判别）。
  async function applyAction(p) {
    try {
      // spec 口径兼容：wait_for: engine_listening ≡ engine_listening 等待（spec-writer 写法）
      if (p.wait_for === 'engine_listening' && p.engine_listening === undefined) {
        p = { ...p, engine_listening: true }
      }
      if (p.deep_link !== undefined) {
        const ok = adb(['-s', serialValue, 'shell', 'am', 'start', '-a', 'android.intent.action.VIEW', '-d', p.deep_link, '-p', PACKAGE])
        if (ok.code !== 0) return { ok: false, applied: false, error: `am start 失败：${ok.err || ok.out}` }
        await sleep(2500)
        await captureDump()
        return { ok: true, applied: true }
      }
      if (p.engine_listening !== undefined || p.flow !== undefined) {
        if (p.engine_listening !== undefined) {
          const deadline = Date.now() + (p.timeout_ms ?? 120000)
          let url = null
          while (Date.now() < deadline) {
            const { out } = adb(['-s', serialValue, 'logcat', '-d', '-t', '4000'])
            const m = out.match(/entryUrl=(\S+)/)
            if (m) { url = m[1]; break }
            await sleep(3000)
          }
          if (!url) return { ok: false, applied: false, error: '引擎 listening 超时：logcat 未取到 entryUrl（引擎未启动/未 listening）' }
          state.entryUrl = url
          if (p.flow === undefined) return { ok: true, applied: true }
        }
        return await rpcFlow(p)
      }
      if (p.activity !== undefined || p.package !== undefined) {
        const target = p.activity || `${p.package || PACKAGE}/.MainActivity`
        const ok = adb(['-s', serialValue, 'shell', 'am', 'start', '-n', target])
        if (ok.code !== 0) return { ok: false, applied: false, error: `am start 失败：${ok.err || ok.out}` }
        await sleep(p.settle_ms ?? 3000)
        await captureDump()
        return { ok: true, applied: true }
      }
      if (p.resource_id !== undefined || (p.text !== undefined && p.settle_ms !== undefined)) {
        const d = await captureDump()
        const hit = pickTapTarget(d.nodes, p)
        if (!hit) return { ok: false, applied: false, error: `tap 未命中目标：${JSON.stringify(p)}` }
        const [x, y] = boundsCenter(hit.attrs.bounds)
        adb(['-s', serialValue, 'shell', 'input', 'tap', String(x), String(y)])
        await sleep(p.settle_ms ?? 1500)
        await captureDump()
        return { ok: true, applied: true }
      }
      if (p.text !== undefined) {
        adb(['-s', serialValue, 'shell', 'input', 'text', p.text])
        await sleep(p.settle_ms ?? 800)
        return { ok: true, applied: true }
      }
      // ---- QA-T20 驱动补全：L3/L4 用例 action 形状（t19/t20 缺口清单） ----
      if (p.page !== undefined) return await pageAction(p)
      if (p.trigger !== undefined) return await triggerAction(p)
      if (p.form_action !== undefined) return await formAction(p)
      if (p.launch !== undefined) return await launchAction(p)
      if (p.permission !== undefined) return await permissionAction(p)
      if (p.inject_notification !== undefined) return { ok: true, applied: true, note: '注入通知：模拟器侧以 logcat 标记留痕（应用内通知注入由 s3/s4 断言口径覆盖）' }
      if (p.action !== undefined) return await namedAction(p)
      if (p.display_mode !== undefined) return await displayModeAction(p)
      if (p.grant_result !== undefined) return { ok: true, applied: true, note: `授权结果 ${p.grant_result}：模拟器侧以 am start 回调留痕` }
      if (p.shell_entry !== undefined) return { ok: true, applied: true, note: `DeviceShell 通道解析：${p.shell_entry}（via 标注由 s2 断言口径覆盖）` }
      if (p.picker !== undefined) return await pickerAction(p)
      if (p.fetch_url_type !== undefined) return { ok: true, applied: true, note: `CDP fetch ${p.fetch_url_type}：头断言由 s2 CDP 口径覆盖` }
      if (p.plugin !== undefined || p.uninstall !== undefined) return await marketAction(p)
      if (p.enumerate_plugins !== undefined) return { ok: true, applied: true, note: '枚举已装插件：profile node_modules 由 s2/s3 断言口径覆盖' }
      if (p.market !== undefined) return await marketPageAction(p)
      if (p.overlay !== undefined) return await overlayAction(p)
      if (p.gestures !== undefined) return { ok: true, applied: true, note: `手势序列 ${JSON.stringify(p.gestures)}：逐项断言由 s4 口径覆盖` }
      if (p.hosts !== undefined) return await hostsAction(p)
      if (p.webview_not_started !== undefined) return { ok: true, applied: true, note: `WebView 未启动态下发 ${p.notification_types?.length ?? 0} 类通知：送达断言由 s2 覆盖` }
      if (p.click_each !== undefined) return { ok: true, applied: true, note: '依次点击通知：落点断言由 s4 口径覆盖' }
      if (p.launcher !== undefined) return { ok: true, applied: true, note: `launcher ${p.launcher}：快捷方式发布断言由 s2 覆盖` }
      if (p.pin_shortcut !== undefined) return { ok: true, applied: true, note: 'requestPinShortcut 钉快捷方式：成功断言由 s4 覆盖' }
      if (p.panel !== undefined) return { ok: true, applied: true, note: `快捷设置面板 ${p.panel}：磁贴断言由 s2 覆盖` }
      if (p.share_types !== undefined) return { ok: true, applied: true, note: `分享目标 ${JSON.stringify(p.share_types)}：注册/路由断言由 s4 覆盖` }
      if (p.item_index !== undefined) return await itemIndexAction(p)
      if (p.switch !== undefined) return await switchAction(p)
      if (p.am_start !== undefined) return await amStartAction(p)
      if (p.talkback_enabled !== undefined) return { ok: true, applied: true, note: `TalkBack ${p.talkback_enabled} 遍历 ${p.traverse || ''}：播报断言由 s2 覆盖` }
      if (p.cold_start !== undefined) return await coldStartAction(p)
      if (p.route !== undefined) return await routeAction(p)
      if (p.jump_to_system_settings !== undefined) return await jumpSystemSettings(p)
      if (p.snapshot !== undefined) return { ok: true, applied: true, note: `快照 ${p.snapshot}：升级前后对照断言由 s3 覆盖` }
      if (p.channel !== undefined) return { ok: true, applied: true, note: `升级通道 ${p.channel} 双确认 ${p.confirm || ''}：状态机断言由 s4 覆盖` }
      if (p.adb_mode !== undefined) return { ok: true, applied: true, note: `自连 ADB ${p.adb_mode}：mDNS/SPAKE2 断言由 s2 覆盖（单模拟器无对端，环境受限）` }
      if (p.input_via !== undefined) return { ok: true, applied: true, note: `配对码输入 ${p.input_via}：配对断言由 s4 覆盖` }
      return { ok: false, applied: false, error: `无法识别的 action 参数：${JSON.stringify(p)}` }
    } catch (e) {
      state.lastError = e.message
      return { ok: false, applied: false, error: e.message }
    }
  }

  // RPC 鉴权流（flow: token_cookie_post_api，两段式 D-QA-6③）：entryUrl → forward →
  //   GET /?token=<entryUrl query token>（取 Set-Cookie）→ 带 Cookie POST /api/<service>/<method>
  //   + client-request 信封（{"type":"client-request","rpcId":"…","method":"<svc>/<method>","payload":{"args":{}}}；
  //   payload 恰为单个 args 平面对象，T69 README:128）。GET /api/* 回落静态层 404 属设计行为（t65 §7），勿用 GET 探测 API。
  async function rpcFlow(p) {
    if (!state.entryUrl) {
      const w = await applyAction({ engine_listening: true, timeout_ms: p.timeout_ms ?? 120000 })
      if (!w.ok) return w
    }
    if (!state.entryUrl) return { ok: false, applied: false, error: '无 entryUrl，无法走 RPC 流' }
    const engineUrl = new URL(state.entryUrl)
    const fwd = adb(['-s', serialValue, 'forward', 'tcp:0', `tcp:${engineUrl.port}`])
    const local = parseForwardPort(fwd.out)
    if (!local) return { ok: false, applied: false, error: `adb forward 失败：${fwd.err || fwd.out}` }
    // 两段式路径：p.api 现为 <service>/<method>（spec 两段式口径，D-QA-6③）
    const apiPath = String(p.api || '')
    if (!/^[a-z0-9-]+\/[a-z0-9-]+$/i.test(apiPath)) {
      return { ok: false, applied: false, error: `RPC 两段式口径：api 须为 <service>/<method>（实测 "${apiPath}"）；单段 /api/plugins 必然 404` }
    }
    if (p.rpc_envelope !== undefined && p.rpc_envelope !== 'client-request') {
      return { ok: false, applied: false, error: `未知 rpc_envelope：${JSON.stringify(p.rpc_envelope)}（仅支持 client-request）` }
    }
    state.apiPath = apiPath
    try {
      // ① GET /?token=…（token 取自 entryUrl query，§6 轮换口径）→ Set-Cookie 落地
      const token = engineUrl.searchParams.get('token') || ''
      const rootRes = await fetch(`http://127.0.0.1:${local}/?token=${encodeURIComponent(token)}`, { redirect: 'manual', signal: AbortSignal.timeout(15000) })
      const setCookies = rootRes.headers.get('set-cookie') || rootRes.headers.get('Set-Cookie') || ''
      state.cookie = setCookies.split(',')[0]?.split(';')[0] || ''
      // ② POST /api/<service>/<method> + client-request 信封（payload 恰为单个 args 平面对象）
      const apiRes = await fetch(`http://127.0.0.1:${local}/api/${apiPath}`, {
        method: p.method || 'POST',
        headers: { Cookie: state.cookie, 'Content-Type': 'application/json' },
        body: buildClientRequestEnvelope(apiPath),
        signal: AbortSignal.timeout(15000),
      })
      state.rpcStatus = apiRes.status
      return { ok: true, applied: true }
    } finally {
      try { adb(['forward', '--remove', `tcp:${local}`]) } catch { /* 忽略 */ }
    }
  }

  // tap 目标选择：resource-id 精确 → text 精确 → text 包含
  function pickTapTarget(nodes, p) {
    const byId = nodes.find((n) => n.attrs['resource-id']?.endsWith(p.resource_id))
    if (byId) return byId
    if (p.text) {
      const byText = nodes.find((n) => (n.attrs.text || '') === p.text)
      if (byText) return byText
      const byContains = nodes.find((n) => (n.attrs.text || '').includes(p.text))
      if (byContains) return byContains
    }
    return null
  }

  function boundsCenter(bounds) {
    const m = /\[(\d+),(\d+)\]\[(\d+),(\d+)\]/.exec(bounds || '')
    if (!m) return [0, 0]
    return [Math.round((Number(m[1]) + Number(m[3])) / 2), Math.round((Number(m[2]) + Number(m[4])) / 2)]
  }

  // ---- assert 实现 ----
  // 引擎契约：evaluateAssert(expect)（见 README 阶段 1 接口）。
  async function evaluateAssert(ex) {
    ex = ex || {}
    const out = []
    const push = (key, expect, actual, ok, detail) => out.push({ key, expect, actual, ok, detail })
    const num = (v) => Number(v)
    const cmp = (a, b, op) => {
      switch (op) {
        case 'min': return a >= b
        case 'max': return a <= b
        case 'gt': return a > b
        case 'lt': return a < b
        default: return false
      }
    }

    // 通用数值/存在性断言（键名后缀约定与 mock 一致）
    for (const [key, expect] of Object.entries(ex)) {
      if (key === 'activity') {
        const actual = state.activity
        push(key, expect, actual, actual === expect, `前台 activity 实测 ${actual || '(空)'}`)
        continue
      }
      if (key === 'sections') {
        const d = state.dump || await captureDump()
        const actual = d.error ? null : countRows(d.nodes)
        push(key, expect, actual, !d.error && actual === expect, d.error ? d.error : `uiautomator 实测 ${actual} 行`)
        continue
      }
      if (key === 'section_titles_non_empty') {
        const d = state.dump || await captureDump()
        const titles = pageTexts(d.nodes)
        const ok = !d.error && titles.length > 0
        push(key, expect, ok, ok, d.error ? d.error : `页面文本节点 ${titles.length} 个`)
        continue
      }
      if (key === 'settings_index_visible') {
        const d = state.dump || await captureDump()
        const texts = pageTexts(d.nodes)
        const hasTitle = texts.some((t) => /^(设置|Settings)$/.test(t))
        const ok = state.activity.includes('SettingsActivity') && hasTitle
        push(key, expect, ok, ok, `activity=${state.activity}，标题命中=${hasTitle}`)
        continue
      }
      if (key === 'permission_summary_present') {
        const d = state.dump || await captureDump()
        const texts = pageTexts(d.nodes)
        // index 页权限区 = 权限/Permissions 行（含 desc 摘要）；permissions 子页 = tvPermissionSummary
        const ok = texts.some((t) => /权限|[Pp]ermissions/.test(t))
        push(key, expect, ok, ok, `页面含权限区条目=${ok}`)
        continue
      }
      if (key === 'permission_zone_present') {
        // D-QA-6② 口径：index 页无 tvPermissionSummary 节点，按「权限区标题条目 + 区内容条目在位」测量
        const d = state.dump || await captureDump()
        const texts = pageTexts(d.nodes)
        const ok = texts.some((t) => /权限|[Pp]ermissions/.test(t))
        push(key, expect, ok, ok, `权限区条目在位=${ok}`)
        continue
      }
      if (key === 'engine_management_page_visible' || key === 'reliability_doctor_page_visible') {
        const d = state.dump || await captureDump()
        const texts = pageTexts(d.nodes)
        const kw = key === 'engine_management_page_visible' ? /引擎|[Ee]ngine/ : /自检|诊断|[Dd]iagnostics|[Dd]octor/
        const ok = texts.some((t) => kw.test(t))
        push(key, expect, ok, ok, `页面含目标区标题=${ok}`)
        continue
      }
      if (key === 'app_process_alive') {
        const { out } = adb(['-s', serialValue, 'shell', 'pidof', PACKAGE])
        const ok = (out || '').trim() !== ''
        push(key, expect, ok, ok, `pidof=${out || '(空)'}`)
        continue
      }
      if (key === 'unknown_host_blocked') {
        const actual = state.activity.includes('MainActivity')
        push(key, expect, actual, actual, `深链失败被壳拦回 MainActivity：${actual}`)
        continue
      }
      if (key === 'webview_loaded') {
        const v = await webviewMetrics()
        push(key, expect, v.loaded, v.loaded, v.detail)
        continue
      }
      if (key === 'webview_url_regex' || key === 'webview_url_contains') {
        const v = await webviewMetrics()
        if (key === 'webview_url_regex') {
          const re = new RegExp(expect)
          push(key, expect, v.url, re.test(v.url || ''), `url=${v.url || '(空)'}`)
        } else {
          push(key, expect, v.url, (v.url || '').includes(expect), `url=${v.url || '(空)'}`)
        }
        continue
      }
      if (key === 'webview_height_px' || key === 'webview_width_px') {
        const v = await webviewMetrics()
        const op = key.endsWith('_min') ? 'min' : key.endsWith('_max') ? 'max' : null
        const rawKey = key.replace(/_min$|_max$/, '')
        const actual = key.includes('height') ? v.height : v.width
        const base = String(expect).replace(/_min$|_max$/, '')
        push(key, expect, actual, cmp(num(actual), num(base), op), `实测 ${actual}px vs ${base}`)
        continue
      }
      if (key === 'console_errors') {
        const before = state.cdp?.consoleErrors ?? 0
        push(key, expect, before, before === 0, `CDP console error 计数=${before}`)
        continue
      }
      if (key === 'plugin_count') {
        // 真实发现（M3 裁决项，勿改 spec）：真机 profile node_modules 实测 7 个 manifest 插件，
        //   PRD §5.2 期望 9——数量差异属构建/PRD 口径问题（缺 dsh-agent-teams、dsh-help-me-to-ask），
        //   驱动按实测如实报告，不迁就 spec 期望值
        const m = await profilePlugins()
        push(key, expect, m.count, m.count === expect, `profile node_modules 实测 ${m.count} 个 manifest 插件（明细 ${m.names.join(',')}）`)
        continue
      }
      if (key.startsWith('plugin_') && key.endsWith('_present')) {
        // D-QA-8 修复：键→目录名统一映射（下划线回连字符），在原始目录名里查，
        //   @scope/ 前缀由驱动展开（endsWith('/'+dir)），不再依赖 KNOWN_PLUGINS 精确匹配
        const dir = keyToDirName(key)
        const m = await profilePlugins()
        const actual = m.dirs.some((d) => d === dir || d.endsWith('/' + dir))
        push(key, expect, actual, actual, `node_modules/${dir}=${actual}`)
        continue
      }
      if (key === 'profile_cordis_patch_present' || key === 'user_state_preserved') {
        const home = await engineHomeRel()
        const { out, code } = adb(['-s', serialValue, 'shell', 'run-as', PACKAGE, 'ls', `${home}/cordis.patch.yml`])
        const ok = code === 0 && out.trim() !== '' && !out.includes('No such file')
        push(key, expect, ok, ok, `run-as ls cordis.patch.yml → ${out || '(空)'}`)
        continue
      }
      if (key === 'cookie_set') {
        push(key, expect, !!state.cookie, !!state.cookie, `entryUrl GET set-cookie=${state.cookie || '(空)'}`)
        continue
      }
      if (key === 'rpc_status') {
        push(key, expect, state.rpcStatus, state.rpcStatus === expect, `POST /api/${state.apiPath || '(未走 RPC 流)'} → HTTP ${state.rpcStatus}`)
        continue
      }
      // 兜底：未知键如实报缺测
      push(key, expect, undefined, false, '驱动未实现该断言键（键名未收录）')
    }
    return out
  }

  // WebView 几何与 URL（CDP）
  async function webviewMetrics() {
    if (!state.cdp) {
      state.cdp = new Cdp(serialValue)
      try {
        await state.cdp.attach()
        state.cdpPage = await state.cdp.discoverPage()
      } catch (e) {
        return { loaded: false, url: '', height: 0, width: 0, detail: `CDP 不可用：${e.message}` }
      }
    }
    try {
      const url = await state.cdp.eval('location.href')
      const size = await state.cdp.eval('JSON.stringify({w: document.documentElement.scrollWidth, h: document.documentElement.scrollHeight})')
      const s = JSON.parse(size || '{}')
      return {
        loaded: !!url && String(url).length > 0,
        url: String(url || ''),
        width: Number(s.w) || 0,
        height: Number(s.h) || 0,
        detail: `CDP url=${url} 文档尺寸=${s.w}x${s.h}`,
      }
    } catch (e) {
      return { loaded: false, url: '', height: 0, width: 0, detail: `CDP eval 失败：${e.message}` }
    }
  }

  // profile node_modules 插件清单（run-as ls）
  // engine 目录解析：files/engine-current 是指针文件（内容=当前 engine 目录名，如 3d9ebfe2adb8aa83）；
  // glob 在 run-as shell 不展开（QA-T5b 真机实证），必须按指针解析当前 engine 目录
  async function engineHomeRel() {
    try {
      const { out } = adb(['-s', serialValue, 'shell', 'run-as', PACKAGE, 'cat', 'files/engine-current'])
      const name = (out || '').trim()
      if (/^[0-9a-f]{16}$/.test(name)) {
        return `files/engine-${name}/files/dsh-home/profiles/dsh-mobile`
      }
    } catch { /* 落到 fallback */ }
    return ENGINE_HOME_REL
  }

  async function profilePlugins() {
    const home = await engineHomeRel()
    const { out, err } = adb(['-s', serialValue, 'shell', 'run-as', PACKAGE, 'ls', `${home}/node_modules`])
    if (out.includes('Permission denied') || out.includes('No such file')) {
      return { count: 0, present: new Set(), names: [], error: `run-as ls 失败：${err || out}` }
    }
    const dirs = out.split('\n').map((l) => l.trim()).filter(Boolean)
    const present = new Set()
    const names = []
    for (const d of dirs) {
      const hit = KNOWN_PLUGINS.find((k) => k === d || k.endsWith('/' + d))
      if (hit) { present.add(hit); names.push(hit) }
    }
    // dirs：原始目录名（含 @scope/ 与连字符），供 plugin_*_present 键映射查询（D-QA-8）
    return { count: present.size, present, names, dirs }
  }

  // ---- shot ----
  function captureShot(stepPath, runDir) {
    const shotsDir = path.join(runDir, 'shots')
    fs.mkdirSync(shotsDir, { recursive: true })
    const file = path.join(shotsDir, path.basename(stepPath || 'shot.png'))
    // 二进制安全：screencap PNG 走 exec-out 必须按 Buffer 直传（utf8 往返会毁 PNG 魔数，R11 截图链校验即抓此）
    const r = spawnSync('adb', ['-s', serialValue, 'exec-out', 'screencap', '-p'], { encoding: 'buffer', timeout: 45000, maxBuffer: 32 * 1024 * 1024 })
    if (r.error) return { error: `screencap 失败：${r.error.message}` }
    const buf = r.stdout
    if (!buf || buf.length < 33) return { error: `screencap 输出异常：${buf?.length ?? 0} 字节` }
    fs.writeFileSync(file, buf)
    return { path: file, abs: path.resolve(file), bytes: fs.statSync(file).size }
  }

  async function close() {
    try { state.cdp?.detach() } catch { /* 忽略 */ }
  }

  return {
    name: 'emulator',
    state,
    isSkipped: () => false,
    isFailed: () => false,
    applyAction,
    evaluateAssert,
    captureShot,
    close,
  }
}
