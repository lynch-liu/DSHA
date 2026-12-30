// mutate-check.mjs — 变异抽检工具（M7 / RUNBOOK §2.2 防回归三件套之三）
//
// 口径：MAINTENANCE.md M7 ②「变异抽检 ≥5 用例（故意改坏验证用例能抓到）」：
//   对指定 spec 的 assert 步 expect 值做受控变异（翻转布尔/越界数值/改字符串），
//   跑执行引擎验证用例能抓到变异（变异后红 = 用例有效；变异后仍绿 = 用例对该断言失明）。
//
// 变异值按基线实测 actual 定向构造（actual-aware）：变异后的期望必须使该断言在
//   「引擎求值正确」的前提下必然失败——不是随手改个值碰运气。
//   · 布尔相等 → 取反
//   · 数值相等 → actual+1（基线绿 ⇒ expect==actual）
//   · 字符串相等 → expect 追加 '_MUTATED'
//   · <key>_min → actual+1（越过下限）· _max → actual-1
//   · _gt/_lt → actual · _gte → actual+1 · _lte → actual-1
//   · _contains → 'ZZZ_NO_SUCH_SUBSTRING_ZZZ' · _in → ['ZZZ_NO_SUCH_VALUE_ZZZ']
//   · _regex → '^ZZZ_NEVER_MATCHES_ZZZ$' · _starts_with/_ends_with → 'ZZZ_…'
//   · _truthy/_non_zero/_present → 断言语义忽略 expect 值，无法变异（记 not_mutable）
//
// 模式：
//   run  （默认）：基线跑引擎 → 变异 → 引擎复跑 → 断言键红=抓到。主机侧/mock 侧驱动（D-QA-7）。
//   dry  ：仅变异 + schema 校验（loadSpecFile），「抓到」验证挂起——设备专属用例在
//          D-QA-7 挂起期内只能做到这一步，如实标注 deferred_device（R6）。
//
// 产物：reports/mutation/<run-id>/mutation-report.json + mutation-report.md
// 退出码：0 = 全部抽检变异被抓到（通过率 100%）· 1 = 存在存活变异（用例无效）· 2 = 用法/结构错误。
import { readFileSync, writeFileSync, mkdirSync, existsSync, rmSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { spawnSync } from 'node:child_process';
import { parseYaml } from '../engine/src/yaml.mjs';
import { loadSpecFile } from '../engine/src/spec.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const ENGINE_CLI = resolve(here, '..', 'engine', 'src', 'cli.mjs');
const DEFAULT_SCHEMA = resolve(here, 'spec-schema.json');
const DEFAULT_OUT_ROOT = resolve(here, '..', 'reports', 'mutation');

// ---------- 变异值构造（actual-aware） ----------

function mutateValue(key, expectVal, actual) {
  const baseKey = key.replace(/_(min|max|gt|lt|gte|lte|contains|in|regex|starts_with|ends_with|truthy|non_zero|present)$/, '');
  if (key.endsWith('_truthy') || key.endsWith('_non_zero') || key.endsWith('_present')) {
    return { ok: false, reason: 'not_mutable', mutated: null };
  }
  if (key.endsWith('_min')) return { ok: true, mutated: actual + 1 };
  if (key.endsWith('_max')) return { ok: true, mutated: actual - 1 };
  if (key.endsWith('_gt') || key.endsWith('_lt')) return { ok: true, mutated: actual };
  if (key.endsWith('_gte')) return { ok: true, mutated: actual + 1 };
  if (key.endsWith('_lte')) return { ok: true, mutated: actual - 1 };
  if (key.endsWith('_contains')) return { ok: true, mutated: 'ZZZ_NO_SUCH_SUBSTRING_ZZZ' };
  if (key.endsWith('_in')) return { ok: true, mutated: ['ZZZ_NO_SUCH_VALUE_ZZZ'] };
  if (key.endsWith('_regex')) return { ok: true, mutated: '^ZZZ_NEVER_MATCHES_ZZZ$' };
  if (key.endsWith('_starts_with')) return { ok: true, mutated: 'ZZZ_MUTATED_PREFIX' };
  if (key.endsWith('_ends_with')) return { ok: true, mutated: 'ZZZ_MUTATED_SUFFIX' };
  if (typeof expectVal === 'boolean') return { ok: true, mutated: !expectVal };
  if (typeof expectVal === 'number') return { ok: true, mutated: expectVal + 1 };
  if (typeof expectVal === 'string') return { ok: true, mutated: `${expectVal}_MUTATED` };
  if (expectVal === null) return { ok: true, mutated: true };
  return { ok: false, reason: `unsupportedExpectType:${typeof expectVal}`, mutated: null };
}

function yamlScalar(v) {
  if (typeof v === 'boolean') return v ? 'true' : 'false';
  if (typeof v === 'number') return String(v);
  return JSON.stringify(String(v)); // 双引号 + 转义（正则反斜杠安全）
}

// ---------- 变异 spec 落盘（行级替换，保真其余内容） ----------

function mutateSpecText(text, stepId, key, mutatedVal) {
  const lines = text.split(/\r?\n/);
  let inStep = false;
  let replaced = false;
  for (let i = 0; i < lines.length; i++) {
    const l = lines[i];
    const stepMatch = l.match(/^  - id:\s*(\S+)\s*$/);
    if (stepMatch) { inStep = stepMatch[1] === stepId; continue }
    if (inStep && !replaced && /^\s+([A-Za-z0-9_]+):\s*\S/.test(l)) {
      const m = l.match(/^(\s+)([A-Za-z0-9_]+):(.*)$/);
      if (m[2] === key) {
        lines[i] = `${m[1]}${key}: ${yamlScalar(mutatedVal)}`;
        replaced = true;
        break;
      }
    }
  }
  if (!replaced) throw new Error(`变异失败：步骤 ${stepId} 内未找到断言键 ${key}`);
  return lines.join('\n');
}

// ---------- 引擎子进程（run 模式） ----------

function runEngine(specPath, device, outDir, runId) {
  const res = spawnSync(process.execPath, [ENGINE_CLI, 'run', '--spec', specPath, '--device', device,
    '--out', outDir, '--reporter', 'json', '--run-id', runId],
    { encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 });
  const resultPath = join(outDir, 'result.json');
  if (res.status !== 0 && res.status !== 1 && res.status !== 2) {
    throw new Error(`引擎子进程异常（exit ${res.status}）：${res.stderr?.slice(0, 400)}`);
  }
  if (!existsSync(resultPath)) throw new Error('引擎未产出 result.json');
  return { exitCode: res.status, result: JSON.parse(readFileSync(resultPath, 'utf8')) };
}

// result.json → { stepId: { key: assertionOk } }
function assertionMap(result) {
  const map = {};
  for (const c of result.cases) {
    for (const s of c.steps) {
      if (s.type !== 'assert') continue;
      map[s.id] = map[s.id] || {};
      for (const a of s.assertions ?? []) map[s.id][a.key] = a;
    }
  }
  return map;
}

// ---------- 主流程 ----------

function parseArgs(argv) {
  const opts = { command: null, specs: [], device: 'host-engine', out: null, runId: null, dry: false, schema: DEFAULT_SCHEMA };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === 'run' || a === 'r') opts.command = 'run';
    else if (a === 'dry' || a === 'd') opts.command = 'dry';
    else if (a === '--spec') opts.specs.push(argv[++i]);
    else if (a === '--device') opts.device = argv[++i];
    else if (a === '--out') opts.out = argv[++i];
    else if (a === '--run-id') opts.runId = argv[++i];
    else if (a === '--schema') opts.schema = argv[++i];
    else if (a === '--help' || a === '-h') { printUsage(); return null; }
    else throw new Error(`未知参数：${a}（--help 查看用法）`);
  }
  if (!opts.command) throw new Error('缺少子命令（run|dry）');
  if (opts.specs.length === 0) throw new Error('至少需要一个 --spec <用例.yml>');
  return opts;
}

function printUsage() {
  console.log(`mutate-check — 变异抽检（M7：故意改坏断言，确认用例能抓到）

用法：
  node tools/mutate-check.mjs run  --spec <用例.yml> [--spec ...] [选项]
  node tools/mutate-check.mjs dry   --spec <用例.yml> [--spec ...] [选项]

选项：
  --spec <path>    用例 YAML（可重复）
  --device <name>  变异基线所用驱动（默认 host-engine；mock 亦可）
  --out <dir>      报告落点（默认 repo/qa/reports/mutation/<run-id>）
  --run-id <id>    抽检批次 ID
  --schema <path>  JSON Schema（默认 repo/qa/tools/spec-schema.json）

模式：run = 基线+变异+复跑全链路（主机侧驱动，D-QA-7）；dry = 仅变异+schema 校验，
      抓到验证挂起（设备专属用例在 D-QA-7 挂起期如实标注 deferred_device，R6）。

退出码：0 = 全部变异被抓到 · 1 = 存在存活变异 · 2 = 用法/结构错误`);
}

async function main(argv) {
  const opts = parseArgs(argv);
  if (opts === null) return 0;
  const runId = opts.runId ?? `mut-${new Date().toISOString().replace(/[-:T]/g, '').slice(0, 14)}`;
  const outDir = resolve(opts.out ?? join(DEFAULT_OUT_ROOT, runId));
  mkdirSync(outDir, { recursive: true });

  const report = {
    schema_version: 1,
    tool: 'mutate-check',
    run_id: runId,
    generated_at: new Date().toISOString(),
    mode: opts.command,
    device: opts.device,
    cases: [],
  };

  let anySurvived = false;
  for (const specPath of opts.specs) {
    const abs = resolve(specPath);
    const text = readFileSync(abs, 'utf8');
    const doc = parseYaml(text);
    const caseRec = {
      spec: abs, id: doc.id, layer: doc.layer, surface: doc.surface,
      device: opts.device, mode: opts.command,
      baseline: null, mutations: [],
      sampled: 0, caught: 0, survived: 0, not_mutable: 0, baseline_red: 0, deferred: 0,
    };

    // 1. 基线
    let baseline = null;
    if (opts.command === 'run') {
      const baseDir = join(outDir, 'baseline');
      const r = runEngine(abs, opts.device, baseDir, `${runId}-baseline-${doc.id}`);
      baseline = { exit_code: r.exitCode, verdict: r.result.verdict, assertions: assertionMap(r.result) };
      caseRec.baseline = { exit_code: baseline.exit_code, verdict: baseline.verdict };
    }

    // 2. 逐断言键变异
    const assertSteps = (doc.steps ?? []).filter((s) => s.type === 'assert');
    for (const step of assertSteps) {
      const expect = step.expect ?? {};
      const baselineAsserts = baseline ? (baseline.assertions[step.id] ?? {}) : {};
      for (const [key, expectVal] of Object.entries(expect)) {
        const base = baselineAsserts[key];
        if (opts.command === 'run' && baseline) {
          if (!base) { caseRec.baseline_red++; continue }         // 基线未产出该断言（步骤失败等）
          if (base.ok !== true) { caseRec.baseline_red++; continue } // 基线已红：变异无意义（改坏已坏的）
        }
        const m = mutateValue(key, expectVal, base?.actual);
        if (!m.ok) { caseRec.not_mutable++; continue }

        const mutatedText = mutateSpecText(text, step.id, key, m.mutated);
        const mutatedPath = join(outDir, `mutated-${doc.id}-${step.id}-${key}.yml`);
        writeFileSync(mutatedPath, mutatedText);

        if (opts.command === 'dry') {
          try {
            loadSpecFile(mutatedPath, opts.schema);
            caseRec.deferred++;
          } catch (e) {
            caseRec.deferred++;
            caseRec.mutations.push({ step: step.id, key, mutated: m.mutated, verdict: 'schema_invalid', detail: e.message });
          }
          continue;
        }

        let caught = false;
        let detail = '';
        try {
          const r = runEngine(mutatedPath, opts.device, join(outDir, 'runs'), `${runId}-${doc.id}-${step.id}-${key}`);
          const after = assertionMap(r.result)[step.id]?.[key];
          caught = after ? after.ok === false : false;
          detail = after ? `变异后 actual=${JSON.stringify(after.actual)} ok=${after.ok}` : '变异后该断言未产出（步骤级失败）';
          if (caught && r.result.verdict === 'passed') caught = false; // 用例整体仍绿 = 没抓到
          if (!caught && r.result.verdict !== 'passed') caught = true;  // 步骤级红也算抓到（若断言键未单独红）
        } catch (e) {
          detail = `引擎复跑异常：${e.message}`;
        }
        caseRec.sampled++;
        if (caught) caseRec.caught++; else { caseRec.survived++; anySurvived = true }
        caseRec.mutations.push({
          step: step.id, key, original: expectVal, mutated: m.mutated,
          baseline_actual: base?.actual, caught, verdict: caught ? 'caught' : 'survived', detail,
        });
      }
    }
    report.cases.push(caseRec);
    const tag = caseRec.survived ? '✗ 有存活变异' : caseRec.sampled === 0 ? (caseRec.deferred ? '· dry 挂起' : '· 无可用变异点') : '✓ 全抓到';
    console.log(`  ${tag} ${doc.id}（${doc.layer}，变异 ${caseRec.sampled} · 抓到 ${caseRec.caught} · 存活 ${caseRec.survived}）`);
  }

  writeFileSync(join(outDir, 'mutation-report.json'), JSON.stringify(report, null, 2));
  const totalSampled = report.cases.reduce((n, c) => n + c.sampled, 0);
  const totalCaught = report.cases.reduce((n, c) => n + c.caught, 0);
  const rate = totalSampled ? ((totalCaught / totalSampled) * 100).toFixed(1) : 'n/a';
  const md = [
    `# 变异抽检报告 · ${runId}`,
    '',
    `- 模式：${opts.command}（D-QA-7：${opts.command === 'dry' ? '设备专属用例抓到验证挂起，如实标注' : '主机侧/mock 侧，不碰设备'}）`,
    `- 驱动：${opts.device} · 生成于 ${report.generated_at}`,
    `- 抽检用例：${report.cases.length} · 变异点：${totalSampled} · 抓到：${totalCaught} · 通过率：${rate}%`,
    '',
    '## 逐用例',
    '',
    ...report.cases.flatMap((c) => [
      `### ${c.id}（${c.layer}/${c.surface}，驱动 ${c.device}）`,
      `- 基线：${c.baseline ? `exit ${c.baseline.exit_code} · ${c.baseline.verdict}` : 'dry 模式不跑基线'}`,
      `- 变异 ${c.sampled} · 抓到 ${c.caught} · 存活 ${c.survived} · 不可变异 ${c.not_mutable} · 基线已红跳过 ${c.baseline_red}${c.deferred ? ` · dry 挂起 ${c.deferred}` : ''}`,
      ...c.mutations.map((m) => `  - ${m.verdict === 'caught' ? '✓' : '✗'} ${m.step} ${m.key}：${JSON.stringify(m.original)} → ${JSON.stringify(m.mutated)}${m.detail ? `（${m.detail}）` : ''}`),
      '',
    ]),
    '## 判定',
    totalSampled > 0 && totalCaught === totalSampled
      ? '全部变异被抓到：抽检用例在变异语义下有效（M7 通过率 100%）。'
      : `存在存活变异（${totalSampled - totalCaught} 个）：对应断言对用例失明，须按 M2 归因（用例错 or 断言无效）并修复后复检。`,
    '',
  ].join('\n');
  writeFileSync(join(outDir, 'mutation-report.md'), md);
  console.log(`报告 → ${join(outDir, 'mutation-report.md')}`);
  return anySurvived ? 1 : 0;
}

main(process.argv.slice(2)).then((code) => process.exit(code)).catch((e) => {
  console.error(`[结构错误] ${e.message}`);
  process.exit(2);
});
