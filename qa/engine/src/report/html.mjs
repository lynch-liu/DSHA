// html.mjs — report.html 报告器（QA-T2）：步骤回放（用例 × 步骤 × 断言）
//
// 自包含（内联 CSS，零外部依赖）；截图用相对路径 shots/...（与 report.html 同目录，
// file:// 直接打开可见）。R3：截图仅作人审取证，页面明示「非判定」。
function esc(s) {
  return String(s ?? '')
    .replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;').replaceAll("'", '&#39;');
}

const STATUS_LABEL = { passed: 'PASS', failed: 'FAIL', skipped: 'SKIP', incomplete: 'INCOMPLETE' };

function stepCard(step, index) {
  const badge = `<span class="badge ${step.status}">${STATUS_LABEL[step.status] ?? step.status}</span>`;
  const head = `<div class="step-head">
    <span class="step-no">${index + 1}</span>
    <code class="step-id">${esc(step.id)}</code>
    <span class="step-type t-${esc(step.type)}">${esc(step.type)}</span>
    <span class="step-name">${esc(step.name)}</span>
    ${badge}
    <span class="step-meta">${step.duration_ms}ms · 超时 ${step.timeout_s}s</span>
  </div>`;

  let body = '';
  if (step.status === 'skipped') {
    body = `<div class="detail skip">⏭ ${esc(step.skip_reason ?? 'SKIP')}</div>`;
  }
  if (step.type === 'action' && step.applied) {
    body += `<div class="kv"><span class="k">已施加参数</span><pre>${esc(JSON.stringify(step.applied, null, 2))}</pre></div>`;
    if (step.error) body += `<div class="detail fail">✗ ${esc(step.error)}</div>`;
  }
  if (step.type === 'assert' && step.assertions?.length) {
    const rows = step.assertions.map((a) => `<tr class="${a.ok ? '' : 'bad'}">
      <td><code>${esc(a.key)}</code></td>
      <td>${esc(typeof a.expect === 'object' ? JSON.stringify(a.expect) : a.expect)}</td>
      <td>${esc(a.actual === undefined ? '(无)' : typeof a.actual === 'object' ? JSON.stringify(a.actual) : a.actual)}</td>
      <td class="${a.ok ? 'ok-cell' : 'bad-cell'}">${a.ok ? '✓' : '✗'} ${esc(a.detail)}</td>
    </tr>`).join('');
    body += `<table class="asserts"><thead><tr><th>断言键</th><th>期望</th><th>实际</th><th>判定</th></tr></thead><tbody>${rows}</tbody></table>`;
  }
  if (step.shot) {
    body += `<div class="shot">
      <img src="${esc(step.shot.path)}" alt="步骤 ${esc(step.id)} 截图（mock 占位）">
      <div class="shot-note">📷 ${esc(step.shot.path)} · ${step.shot.bytes} 字节 · 截图是人审取证，<b>不是判定依据</b>（R3）</div>
      ${step.shot_ok === false ? '<div class="detail fail">⚠ 截图链断裂：文件缺失/空/非 PNG（R11：报告判 incomplete）</div>' : ''}
    </div>`;
  }
  return `<div class="step ${step.status}">${head}<div class="step-body">${body}</div></div>`;
}

function caseBlock(c, index) {
  const stepsHtml = c.steps.map((s, i) => stepCard(s, i)).join('');
  const failed = c.steps.filter((s) => s.status === 'failed').length;
  const passed = c.steps.filter((s) => s.status === 'passed').length;
  const skipped = c.steps.filter((s) => s.status === 'skipped').length;
  return `<section class="case">
    <header class="case-head">
      <h2>${index + 1}. ${esc(c.title)}</h2>
      <div class="case-meta">
        <code>${esc(c.id)}</code> · layer <code>${esc(c.layer)}</code> · surface <code>${esc(c.surface)}</code>
        · FR ${esc((c.fr ?? []).join(', '))} · 设备 <code>${esc((c.device ?? []).join('+') || '任意')}</code>
        · 状态 <code>${esc(c.status)}</code>${c.quarantined ? ' · <span class="badge failed">隔离中（R8）</span>' : ''}
        · 截图链 <b class="${c.complete === false ? 'bad-cell' : 'ok-cell'}">${c.complete === false ? `断裂 ${c.shots_missing} 步（R11：报告 incomplete）` : '完整'}</b>
      </div>
      <div class="case-stats">${c.steps.length} 步 · <span class="ok-cell">PASS ${passed}</span> · <span class="bad-cell">FAIL ${failed}</span> · SKIP ${skipped}</div>
    </header>
    <div class="steps">${stepsHtml}</div>
  </section>`;
}

export function renderReport(result) {
  const s = result.summary;
  const verdictBadge = `<span class="badge ${result.verdict === 'failed' ? 'failed' : result.verdict === 'skipped' ? 'skipped' : result.verdict === 'incomplete' ? 'incomplete' : 'passed'}">${result.verdict.toUpperCase()}</span>`;
  return `<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<title>DSHA QA 报告 · ${esc(result.run_id)}</title>
<style>
  :root { --bg:#0f1420; --panel:#171e2e; --line:#2a3550; --fg:#e7ecf5; --muted:#93a0b8; --ok:#3ddc84; --bad:#ff6b6b; --skip:#f5c451; }
  * { box-sizing:border-box; }
  body { margin:0; background:var(--bg); color:var(--fg); font:14px/1.6 "Segoe UI", "Microsoft YaHei", system-ui, sans-serif; }
  .wrap { max-width:980px; margin:0 auto; padding:24px 20px 60px; }
  header.report { background:var(--panel); border:1px solid var(--line); border-radius:10px; padding:18px 20px; }
  h1 { margin:0 0 6px; font-size:20px; }
  .meta { color:var(--muted); font-size:13px; }
  .badges { margin:10px 0 0; display:flex; gap:8px; flex-wrap:wrap; }
  .badge { padding:2px 10px; border-radius:999px; font-size:12px; font-weight:600; border:1px solid var(--line); }
  .badge.passed { color:var(--ok); border-color:var(--ok); }
  .badge.failed { color:var(--bad); border-color:var(--bad); }
  .badge.skipped { color:var(--skip); border-color:var(--skip); }
  .badge.incomplete { color:#ff9f43; border-color:#ff9f43; }
  .stats { display:flex; gap:18px; flex-wrap:wrap; margin:14px 0 0; color:var(--muted); font-size:13px; }
  .stats b { color:var(--fg); }
  .case { margin-top:22px; }
  .case-head { border-bottom:1px solid var(--line); padding-bottom:8px; margin-bottom:12px; }
  .case-head h2 { margin:0; font-size:16px; }
  .case-meta { color:var(--muted); font-size:12.5px; margin-top:4px; }
  .case-meta code { background:#0b101b; border:1px solid var(--line); border-radius:4px; padding:1px 6px; }
  .case-stats { margin-top:6px; font-size:13px; }
  .step { background:var(--panel); border:1px solid var(--line); border-left:3px solid var(--line); border-radius:8px; padding:10px 14px; margin-bottom:10px; }
  .step.passed { border-left-color:var(--ok); }
  .step.failed { border-left-color:var(--bad); }
  .step.skipped { border-left-color:var(--skip); }
  .step-head { display:flex; align-items:center; gap:10px; flex-wrap:wrap; }
  .step-no { color:var(--muted); min-width:18px; }
  .step-id { background:#0b101b; border:1px solid var(--line); border-radius:4px; padding:1px 6px; color:#9fc3ff; }
  .step-type { font-size:11px; padding:1px 8px; border-radius:4px; border:1px solid var(--line); color:var(--muted); text-transform:uppercase; }
  .step-name { flex:1; min-width:200px; }
  .step-meta { color:var(--muted); font-size:12px; }
  .step-body { margin-top:8px; }
  pre { background:#0b101b; border:1px solid var(--line); border-radius:6px; padding:10px; overflow:auto; font-size:12.5px; }
  table.asserts { width:100%; border-collapse:collapse; font-size:12.5px; margin-top:6px; }
  table.asserts th, table.asserts td { border:1px solid var(--line); padding:6px 8px; text-align:left; vertical-align:top; }
  table.asserts th { background:#0b101b; color:var(--muted); font-weight:600; }
  table.asserts code { color:#9fc3ff; }
  .ok-cell { color:var(--ok); }
  .bad-cell { color:var(--bad); }
  tr.bad { background:rgba(255,107,107,.07); }
  .detail { border-radius:6px; padding:8px 10px; font-size:13px; }
  .detail.skip { background:rgba(245,196,81,.09); color:var(--skip); }
  .detail.fail { background:rgba(255,107,107,.09); color:var(--bad); margin-top:6px; }
  .shot { margin-top:8px; }
  .shot img { max-width:320px; border:1px solid var(--line); border-radius:6px; display:block; }
  .shot-note { color:var(--muted); font-size:12px; margin-top:6px; }
  footer { margin-top:28px; color:var(--muted); font-size:12px; border-top:1px solid var(--line); padding-top:12px; }
</style>
</head>
<body>
<div class="wrap">
  <header class="report">
    <h1>DSHA QA 运行报告 <span class="meta">· ${esc(result.run_id)}</span></h1>
    <div class="meta">设备 <b>${esc(result.device)}</b> · 引擎 qa-engine ${esc(result.engine.version)} · Node ${esc(result.engine.node)} · 生成于 ${esc(result.generated_at)}</div>
    <div class="badges">${verdictBadge}<span class="badge">退出码 ${result.exit_code}</span></div>
    <div class="stats">
      <span>用例 <b>${s.cases_total}</b>（PASS ${s.cases_passed} / FAIL ${s.cases_failed}）</span>
      <span>步骤 <b>${s.steps_total}</b></span>
      <span class="ok-cell">PASS <b>${s.steps_passed}</b></span>
      <span class="bad-cell">FAIL <b>${s.steps_failed}</b></span>
      <span class="badge skipped" style="color:var(--skip)">SKIP <b>${s.steps_skipped}</b>（不算失败，R6）</span>
      <span>截图 <b>${s.shots_total}</b>${s.shots_missing ? ` · <span class="bad-cell">截图链断裂 ${s.shots_missing} 步</span>` : ''}</span>
      <span>用时 <b>${s.duration_ms}ms</b></span>
    </div>
  </header>

  ${result.cases.map(caseBlock).join('\n')}

  <footer>
    判定口径：R3 —— 判定一律走机器可检断言（DOM 状态/API 响应/…），截图供人审，不作为 PASS 依据；
    R6 —— SKIP/blocked 如实标注，设备忙 = SKIP 不是 FAIL；R8 —— quarantined 用例显示「隔离中」，不静默删除；
    R11 —— shot 步不判 pass/fail，但报告必须含截图链：截图文件缺失/空/非 PNG ⇒ 报告判 incomplete（产品判定不受影响）。
    退出码：0 = 全绿（或纯 SKIP；incomplete 不改退出码契约）· 1 = 存在 FAIL · 2 = 用法/结构错误。
  </footer>
</div>
</body>
</html>
`;
}
