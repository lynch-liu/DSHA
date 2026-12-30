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

const DEEP_LINK_TABLE = {
  settings: 'com.dsh.app/.SettingsActivity',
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
    webview: { height_px: 0, loaded: false, console_errors: 0 },
    sections: 0,
    section_titles_non_empty: false,
    deep_links: [],
    taps: [],
    inputs: [],
  };

  // ---- action ----
  function applyAction(params = {}) {
    const applied = {};
    if (typeof params.deep_link === 'string') {
      state.deep_links.push(params.deep_link);
      const rest = params.deep_link.split('://')[1] ?? params.deep_link;
      const host = (rest.split('/')[0] ?? rest.split('?')[0] ?? '').split('?')[0];
      const activity = DEEP_LINK_TABLE[host] ?? `com.dsh.app/.${capitalize(host)}Activity`;
      state.activity = activity;
      applied.deep_link = { link: params.deep_link, resolved_activity: activity };
      if (host === 'settings') {
        // 模拟：设置页唤起后七区标题在位、WebView 加载完成
        state.sections = 7;
        state.section_titles_non_empty = true;
        state.webview = { height_px: 812, loaded: true, console_errors: 0 };
      }
    }
    if (params.tap !== undefined) { state.taps.push(params.tap); applied.tap = params.tap; }
    if (params.input !== undefined) { state.inputs.push(params.input); applied.input = params.input; }
    for (const [k, v] of Object.entries(params)) {
      if (k === 'deep_link' || k === 'tap' || k === 'input' || k === 'timeout_ms') continue;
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
      const actual = lookup(state, baseKey);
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
