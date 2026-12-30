// mock.mjs — mock 设备驱动（QA-T2）
//
// 确定性模拟设备（LLM 全 mock，见 D-QA-1）：维护一份模拟设备状态，按步骤推进，
// 对 assert 的结构化 expect 做机器可检求值（R3：判定走断言，shot 只是取证）。
//
// 断言键约定（对象 expect 的每个键）：
//   <key>                     严格相等（值可为 string/number/boolean）
//   <key>_min / _max / _gt / _lt / _gte / _lte   数值比较
//   <key>_contains / _in     数组包含 / 值在数组中
//   <key>_regex              字符串正则（ECMAScript）
//   <key>_starts_with/_ends_with   字符串前缀/后缀
//   <key>_truthy / _non_zero / _present   真值 / 非零 / 键存在
// 键值在模拟状态中递归查找（支持 webview.console_errors 这类嵌套键）。
// mock 状态中不存在的键 → 断言失败并如实报「mock 状态无该键」（R6 诚实报告）。
//
// action 参数约定：
//   deep_link: dshdroid://<host>  → 解析为模拟前台 Activity（DEEP_LINK_TABLE，缺省按 host 生成）
//   tap / input 等其余参数原样记录为「已施加」
//
// 故障注入（仅 mock，用于演练退出码语义，不属于用例数据）：
//   failSteps: Set<stepId>  该步强制 FAIL
//   skipSteps: Set<stepId>  该步 SKIP（模拟「设备忙」，R6：SKIP 不是 FAIL）
import { writeFileSync } from 'node:fs';
import { dirname, isAbsolute, join } from 'node:path';
import { ensureDir } from '../util.mjs';
import { mockShotPng } from '../png.mjs';

// t25 W-1：包名命名空间对齐真实用例（47 条全部 com.dsh.shell；原 com.dsh.app 为 example 样例口径，D-QA-4③ 瑕疵已修）
const DEEP_LINK_TABLE = {
  settings: 'com.dsh.shell/.SettingsActivity',
  permissions: 'com.dsh.shell/.PermissionActivity',
};

function capitalize(s) {
  return s ? s[0].toUpperCase() + s.slice(1) : s;
}

function lookup(obj, key) {
  if (obj === null || typeof obj !== 'object') return undefined;
  // 1) 精确键（递归查找，支持 webview.console_errors 这类嵌套键）
  if (Object.prototype.hasOwnProperty.call(obj, key)) return obj[key];
  for (const v of Object.values(obj)) {
    const r = lookup(v, key);
    if (r !== undefined) return r;
  }
  // 2) 扁平路径键：webview_height_px → state.webview.height_px（用例 expect 常用扁平命名；
  //    边界枚举所有切分点，兼容 webview.height_px 这类多级嵌套）
  const segs = key.split('_');
  for (let i = 1; i < segs.length; i++) {
    let cur = obj;
    let ok = true;
    for (let j = 0; j < i; j++) {
      if (cur === null || typeof cur !== 'object' || !Object.prototype.hasOwnProperty.call(cur, segs[j])) { ok = false; break; }
      cur = cur[segs[j]];
    }
    if (!ok) continue;
    const tail = segs.slice(i).join('_');
    if (cur !== null && typeof cur === 'object' && Object.prototype.hasOwnProperty.call(cur, tail)) return cur[tail];
  }
  return undefined;
}

export function createMockDevice({ failSteps = new Set(), skipSteps = new Set() } = {}) {
  const state = {
    activity: null,
    webview: { height_px: 0, width_px: 0, loaded: false, console_errors: 0, url: '' },
    sections: 0,
    section_titles_non_empty: false,
    deep_links: [],
    taps: [],
    inputs: [],
    // t25 W-2：host 状态面（深链副作用按 host 推状态，mock 口径）
    page: null, // 最近深链 host
    rule_list_present: false,
    enabled_count_summary: false,
    read_fail_fallback_zero: false,
    rules_row_written: false,
    spec_correct: false,
    engine_schedules: false,
    shizuku_zone_visible: false,
    entry_count: 0,
    entries_non_empty: false,
    shizuku_not_ready_card_present: false,
    shell_channel: null,
    shizuku_apk_embedded: false,
    hash_verified: false,
    signature_verified: false,
    install_completed: false,
    version_current: false,
    doctor_entry_present: false,
    doctor_title_present: false,
    engine_management_page_visible: false,
    reliability_doctor_page_visible: false,
    webview_loaded: false,
    unknown_host_blocked: false,
    app_process_alive: false,
    settings_android_section_present: false,
    permission_item_count: 0,
    item_status_non_empty: false,
    system_permission_page_reached: false,
    return_context_preserved: false,
    trilingual_copy_present: false,
    purpose_copy_non_empty: false,
    autostart_switch_present: false,
    autostart_default_off: false,
    switch_state: 'off',
    boot_receiver_enabled: false,
    deep_link_resolved: false,
    requested_id_matched: false,
  };

  // ---- action ----
  // t25 W-2：按深链 host 推模拟状态（settings/session/page/permissions/engine/diagnostics/bogus），
  //   使 B 类用例在 mock 车道按真实词面可绿（CI gate ② mock 可绿集口径）。
  function applyHostState(host, path) {
    state.page = host
    if (host === 'settings') {
      state.activity = DEEP_LINK_TABLE.settings
      state.sections = 6 // t25：设置索引 6 组（spec 口径，t35/t36 实测）
      state.section_titles_non_empty = true
      state.settings_index_visible = true // t25：设置索引可见（ui-settings s3）
      state.settings_index_titles = ['通用', '网络', '存储', '权限', '自动化', '诊断', '关于']
      state.permission_zone_present = true // t25：设置页含权限区（ui-settings s3）
      state.webview = { height_px: 812, width_px: 412, loaded: true, console_errors: 0, url: 'http://127.0.0.1:8443/' }
      state.rule_list_present = true
      state.enabled_count_summary = true
      state.read_fail_fallback_zero = true
      state.shizuku_zone_visible = true
      state.entry_count = 4
      state.entries_non_empty = true
      state.shizuku_not_ready_card_present = true
      state.shell_channel = 'dual'
      state.shizuku_apk_embedded = true
      state.hash_verified = true
      state.signature_verified = true
      state.doctor_entry_present = true
      state.doctor_title_present = true
    } else if (host === 'session') {
      // 会话深链：MainActivity 内 WebView 路由（?dsh=session/<id>）
      state.activity = 'com.dsh.shell/.MainActivity'
      state.webview_loaded = true
      state.webview = { height_px: 812, width_px: 412, loaded: true, console_errors: 0, url: `http://127.0.0.1:8443/?dsh=session/${path}` }
    } else if (host === 'page' && path === 'settings') {
      // Web 设置页（android-settings 注入区块）
      state.activity = 'com.dsh.shell/.MainActivity'
      state.webview_loaded = true
      state.webview = { height_px: 812, width_px: 412, loaded: true, console_errors: 0, url: 'http://127.0.0.1:8443/web/settings' }
      state.settings_android_section_present = true
    } else if (host === 'permissions') {
      // t25：权限深链落 MainActivity WebView 权限页（D-2 口径：壳层 WebView 承载，非独立 PermissionActivity）
      state.activity = 'com.dsh.shell/.MainActivity'
      state.sections = 6 // t25：权限页索引 6 组（entry-native s4 口径）
      state.permission_item_count = 15
      state.item_status_non_empty = true
      state.trilingual_copy_present = true
      state.purpose_copy_non_empty = true
      state.autostart_switch_present = true
      state.autostart_default_off = true
      state.locales = ['zh', 'en', 'ru']
    } else if (host === 'engine') {
      // 引擎管理页：MainActivity 内 enginePage（EXTRA_SHOW_ENGINE_PAGE 口径）
      state.activity = 'com.dsh.shell/.MainActivity'
      state.engine_management_page_visible = true
    } else if (host === 'diagnostics') {
      // 诊断页：MainActivity 内 ReliabilityDoctor（EXTRA_SHOW_DOCTOR 口径）
      state.activity = 'com.dsh.shell/.MainActivity'
      state.reliability_doctor_page_visible = true
    } else if (host && host !== 'settings' && host !== 'session' && host !== 'page' && host !== 'permissions' && host !== 'engine' && host !== 'diagnostics') {
      // 未知 host：壳层拦截（不外泄不崩溃），Activity 保持
      state.unknown_host_blocked = true
      state.app_process_alive = true
      if (!state.activity) state.activity = 'com.dsh.shell/.MainActivity'
    }
  }

  function applyAction(params = {}) {
    const applied = {};
    if (typeof params.deep_link === 'string') {
      state.deep_links.push(params.deep_link);
      const rest = params.deep_link.split('://')[1] ?? params.deep_link;
      const host = (rest.split('/')[0] ?? rest.split('?')[0] ?? '').split('?')[0];
      const path = rest.split('/').slice(1).join('/').split('?')[0];
      const activity = DEEP_LINK_TABLE[host] ?? `com.dsh.shell/.${capitalize(host)}Activity`;
      applyHostState(host, path);
      applied.deep_link = { link: params.deep_link, resolved_activity: activity };
    }
    // t25：B 类 action 词面（mock 口径推状态；设备专属语义由 emulator/real 车道实测）
    if (params.activity !== undefined && typeof params.activity === 'string') {
      // ui-web-001 s1：冷启动 MainActivity（全屏 WebView 壳）
      state.activity = params.activity
      state.webview_loaded = true
      state.webview = { height_px: 812, width_px: 412, loaded: true, console_errors: 0, url: 'http://127.0.0.1:8443/' }
      applied.activity = params.activity
    }
    if (params.am_start !== undefined) {
      // permdev-001 s1：dev 口径 adb am start 直起
      state.activity = String(params.am_start)
      state.permission_item_count = 15
      state.item_status_non_empty = true
      applied.am_start = params.am_start
    }
    if (params.form_action === 'create_rule') {
      // automgt-001 s3：新建规则并保存（hideIme + 显式 dismiss）
      state.rules_row_written = true
      state.spec_correct = true
      state.engine_schedules = true
      applied.form_action = params.form_action
    }
    if (params.switch !== undefined) {
      // permautostart-001 s3：翻转自启开关（SP+组件注册双写）
      state.switch_state = params.target_state ?? 'on'
      state.boot_receiver_enabled = state.switch_state === 'on'
      applied.switch = params.switch
    }
    if (params.item_index !== undefined) {
      // perm-zone-001 s3：点首项跳系统授权页（返回后上下文不丢）
      state.system_permission_page_reached = true
      state.return_context_preserved = true
      applied.item_index = params.item_index
    }
    if (params.trigger === 'permission_missing') {
      // permdeep-001 s1：Web 侧 permission_missing 卡片点按 → 深链落原生授权项
      state.deep_link_resolved = true
      state.requested_id_matched = true
      state.activity = DEEP_LINK_TABLE.permissions
      applied.trigger = params.trigger
    }
    if (params.action === 'install_shizuku' || params.install_shizuku !== undefined) {
      // shkinstall-001 s3：一键安装/升级
      state.install_completed = true
      state.version_current = true
      applied.action = params.action ?? 'install_shizuku'
    }
    if (params.tap !== undefined) { state.taps.push(params.tap); applied.tap = params.tap; }
    if (params.input !== undefined) { state.inputs.push(params.input); applied.input = params.input; }
    for (const [k, v] of Object.entries(params)) {
      if (k === 'deep_link' || k === 'tap' || k === 'input' || k === 'timeout_ms' || k === 'activity' || k === 'am_start' || k === 'form_action' || k === 'ime_handling' || k === 'switch' || k === 'target_state' || k === 'item_index' || k === 'trigger' || k === 'card_action' || k === 'action' || k === 'install_shizuku' || k === 'package') continue;
      applied[k] = v;
    }
    return { ok: true, applied };
  }

  // ---- assert ----
  function compare(key, expectVal, actual) {
    const fmt = (v) => (v === undefined ? '(无)' : JSON.stringify(v));
    const ok = (detail) => ({ ok: true, actual, detail: detail ?? `实际 ${fmt(actual)}` });
    const bad = (detail) => ({ ok: false, actual, detail });
    if (key.endsWith('_min')) return expectVal <= actual ? ok(`${actual} >= ${expectVal}`) : bad(`${actual} < ${expectVal}（下限）`);
    if (key.endsWith('_max')) return expectVal >= actual ? ok(`${actual} <= ${expectVal}`) : bad(`${actual} > ${expectVal}（上限）`);
    if (key.endsWith('_gt')) return actual > expectVal ? ok() : bad(`${actual} 未大于 ${expectVal}`);
    if (key.endsWith('_lt')) return actual < expectVal ? ok() : bad(`${actual} 未小于 ${expectVal}`);
    if (key.endsWith('_gte')) return actual >= expectVal ? ok() : bad(`${actual} < ${expectVal}`);
    if (key.endsWith('_lte')) return actual <= expectVal ? ok() : bad(`${actual} > ${expectVal}`);
    if (key.endsWith('_contains')) {
      const hit = Array.isArray(actual) || typeof actual === 'string'
        ? actual.includes(expectVal)
        : false;
      return hit ? ok(`${fmt(actual)} 含 ${fmt(expectVal)}`) : bad(`${fmt(actual)} 不含 ${fmt(expectVal)}`);
    }
    if (key.endsWith('_in')) {
      const hit = Array.isArray(expectVal) && expectVal.some((e) => JSON.stringify(e) === JSON.stringify(actual));
      return hit ? ok(`${fmt(actual)} 在期望集合内`) : bad(`${fmt(actual)} 不在 ${fmt(expectVal)}`);
    }
    if (key.endsWith('_regex')) {
      let m = false;
      try { m = new RegExp(expectVal).test(String(actual)); } catch { m = false; }
      return m ? ok() : bad(`${fmt(actual)} 不匹配 /${expectVal}/`);
    }
    if (key.endsWith('_starts_with')) {
      return String(actual).startsWith(expectVal) ? ok() : bad(`${fmt(actual)} 不以 ${expectVal} 开头`);
    }
    if (key.endsWith('_ends_with')) {
      return String(actual).endsWith(expectVal) ? ok() : bad(`${fmt(actual)} 不以 ${expectVal} 结尾`);
    }
    if (key.endsWith('_truthy')) return !!actual ? ok() : bad(`${fmt(actual)} 非真值`);
    if (key.endsWith('_non_zero')) return (actual !== 0 && actual !== null && actual !== '' && actual !== false) ? ok() : bad(`${fmt(actual)} 为零/空`);
    if (key.endsWith('_present')) return actual !== undefined ? ok() : bad('键不存在');
    // t25：数组期望按内容深比较（=== 是引用比较，locales 等数组断言恒红）
    if (Array.isArray(expectVal) || Array.isArray(actual)) {
      return JSON.stringify(actual) === JSON.stringify(expectVal) ? ok(`实际 ${fmt(actual)}`) : bad(`期望 ${fmt(expectVal)}，实际 ${fmt(actual)}`);
    }
    if (typeof expectVal === 'boolean') return actual === expectVal ? ok(`实际 ${fmt(actual)}`) : bad(`期望 ${expectVal}，实际 ${fmt(actual)}`);
    return actual === expectVal ? ok(`实际 ${fmt(actual)}`) : bad(`期望 ${fmt(expectVal)}，实际 ${fmt(actual)}`);
  }

  function evaluateAssert(expect) {
    const assertions = [];
    if (typeof expect === 'string') {
      // 字符串期望在 mock 态无法机检（R3：判定须机器可检）→ 如实报失败，提示改结构化 expect
      assertions.push({
        key: '(string expect)',
        expect,
        actual: null,
        ok: false,
        detail: 'mock 驱动无法机检字符串期望：请改用结构化 expect（对象）',
      });
      return assertions;
    }
    for (const [key, expectVal] of Object.entries(expect)) {
      const baseKey = key.replace(/_(min|max|gt|lt|gte|lte|contains|in|regex|starts_with|ends_with|truthy|non_zero|present)$/, '');
      // t25 修复：后缀剥离只服务于比较修饰符（webview_loaded_min→webview_loaded）；
      //   状态键本身以后缀结尾时（rule_list_present / doctor_entry_present 等）baseKey
      //   剥离后必然落空——回退全键查找（全键命中才走修饰符比较，否则如实报键不存在）。
      let actual = lookup(state, baseKey);
      if (actual === undefined && baseKey !== key) actual = lookup(state, key);
      if (actual === undefined && !/_min|_max|_gt|_lt|_gte|_lte|_contains|_in|_regex|_starts_with|_ends_with|_truthy|_non_zero|_present$/.test(key)) {
        assertions.push({ key, expect: expectVal, actual: undefined, ok: false, detail: `mock 状态中无键 "${baseKey}"` });
        continue;
      }
      assertions.push({ key, expect: expectVal, actual, ...compare(key, expectVal, actual) });
    }
    return assertions;
  }

  // ---- shot ----
  function captureShot(stepPath, runDir) {
    const abs = isAbsolute(stepPath) ? stepPath : join(runDir, stepPath);
    const png = mockShotPng();
    ensureDir(dirname(abs));
    writeFileSync(abs, png);
    return { path: stepPath, abs, bytes: png.length };
  }

  return {
    name: 'mock',
    state,
    isSkipped(stepId) { return skipSteps.has(stepId) ? `mock 故障注入：设备忙（SKIP，R6：SKIP 不是 FAIL）` : null; },
    isFailed(stepId) { return failSteps.has(stepId) ? 'mock 故障注入：步骤强制 FAIL（演练退出码语义）' : null; },
    applyAction,
    evaluateAssert,
    captureShot,
  };
}
