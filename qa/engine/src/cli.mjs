// cli.mjs — qa run 编排（QA-T2）
//
// 流程：加载用例（YAML 子集 + schema 校验，QA-T1 冻结口径）→ 按 --device 派发驱动
// → 逐步执行（action/assert/shot）→ 汇总 → 写 result.json + report.html + shots/*.png。
//
// 退出码：0 = 全绿（或纯 SKIP，SKIP 不算失败）· 1 = 存在 FAIL · 2 = 用法/结构错误。
import { readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { UsageError, SpecError, loadSpecFile, stepTimeout } from './spec.mjs';
import { createDevice, AVAILABLE_DEVICES } from './drivers/registry.mjs';
import { buildResult, writeResult } from './report/json.mjs';
import { renderReport } from './report/html.mjs';
import { writeText } from './util.mjs';
import { nowIso, newRunId, elapsedMs } from './util.mjs';

const ENGINE_VERSION = JSON.parse(
  readFileSync(new URL('../package.json', import.meta.url), 'utf8'),
).version;

const here = dirname(fileURLToPath(import.meta.url));
const DEFAULT_SCHEMA = resolve(here, '..', '..', 'tools', 'spec-schema.json');
const DEFAULT_OUT_ROOT = resolve(here, '..', '..', 'reports');

function printUsage() {
  console.log(`qa — DSHA 测试体系执行引擎（QA-T2，零依赖）

用法：
  qa run --spec <用例.yml> [--spec <用例2.yml> ...] [选项]

选项：
  --spec <path>     用例 YAML（可重复；按 spec-schema.json 校验）
  --device <name>   设备/驱动（默认 mock；已实现：${AVAILABLE_DEVICES.join(', ')}）
  --out <dir>       产物目录（默认 repo/qa/reports/<run-id>）
  --run-id <id>     运行 ID（默认 <时间戳>-<随机>）
  --schema <path>   JSON Schema（默认 repo/qa/tools/spec-schema.json）
  --mock-fail <sN>  mock 故障注入：该步强制 FAIL（演练退出码语义，可重复）
  --mock-skip <sN>  mock 故障注入：该步 SKIP（模拟设备忙，R6，可重复）
  -h, --help        本帮助

产物：result.json（用例×步骤×断言）· report.html（步骤回放）· shots/*.png（占位截图）
退出码：0 = 全绿（或纯 SKIP）· 1 = 存在 FAIL · 2 = 用法/结构错误`);
}

function parseArgs(argv) {
  const opts = {
    command: null, specs: [], device: 'mock', out: null, runId: null,
    schema: DEFAULT_SCHEMA, mockFail: [], mockSkip: [],
  };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === 'run') opts.command = 'run';
    else if (a === '--spec') opts.specs.push(argv[++i]);
    else if (a === '--device') opts.device = argv[++i];
    else if (a === '--out') opts.out = argv[++i];
    else if (a === '--run-id') opts.runId = argv[++i];
    else if (a === '--schema') opts.schema = argv[++i];
    else if (a === '--mock-fail') opts.mockFail.push(argv[++i]);
    else if (a === '--mock-skip') opts.mockSkip.push(argv[++i]);
    else if (a === '--help' || a === '-h') { printUsage(); return null; }
    else throw new UsageError(`未知参数：${a}（--help 查看用法）`);
  }
  if (opts.command !== 'run') throw new UsageError('缺少子命令（当前仅支持 run；--help 查看用法）');
  if (opts.specs.length === 0) throw new UsageError('至少需要一个 --spec <用例.yml>');
  return opts;
}

function withTimeout(promise, seconds, label) {
  let timer;
  const timeout = new Promise((_, reject) => {
    timer = setTimeout(() => reject(new Error(`步骤超时（${seconds}s）`)), seconds * 1000);
  });
  return Promise.race([promise, timeout]).finally(() => clearTimeout(timer));
}

async function runCase(specFile, device, outDir) {
  const doc = specFile.doc;
  const caseResult = {
    specPath: specFile.path, id: doc.id, title: doc.title, layer: doc.layer,
    surface: doc.surface, fr: doc.fr ?? [], device: doc.device ?? [],
    status: doc.status ?? 'active', quarantined: doc.quarantined ?? false,
    steps: [],
  };

  for (const step of doc.steps ?? []) {
    const t0 = performance.now();
    const rec = {
      id: step.id, type: step.type, name: step.name,
      status: 'skipped', duration_ms: 0, timeout_s: stepTimeout(doc, step),
      assertions: [], applied: null, error: null, skip_reason: null, shot: null,
    };

    const skipReason = device.isSkipped(step.id);
    if (skipReason) rec.skip_reason = skipReason;

    if (!skipReason) {
      if (caseResult.quarantined) {
        rec.skip_reason = '用例隔离中（R8：flaky 隔离，不静默删除），本次不执行';
      } else {
        try {
          if (step.type === 'action') {
            const res = await withTimeout(Promise.resolve(device.applyAction(step.params ?? {})), rec.timeout_s, step.id);
            rec.applied = res.applied ?? null;
            const failReason = device.isFailed(step.id);
            if (failReason) { rec.status = 'failed'; rec.error = failReason; }
            else if (res.ok === false) { rec.status = 'failed'; rec.error = res.error ?? 'action 失败（驱动未说明原因）'; }
            else rec.status = 'passed';
          } else if (step.type === 'assert') {
            rec.expect = step.expect;
            rec.assertions = device.evaluateAssert(step.expect);
            const failReason = device.isFailed(step.id);
            if (failReason) {
              rec.status = 'failed';
              for (const a of rec.assertions) a.detail = `${a.detail}；${failReason}`;
            } else {
              rec.status = rec.assertions.every((a) => a.ok) ? 'passed' : 'failed';
            }
          } else if (step.type === 'shot') {
            rec.shot = device.captureShot(step.path, outDir);
            const failReason = device.isFailed(step.id);
            rec.status = failReason ? 'failed' : 'passed';
            if (failReason) rec.error = failReason;
          } else {
            rec.status = 'failed';
            rec.error = `未知步骤类型 ${step.type}（schema 枚举应为 action/assert/shot）`;
          }
        } catch (e) {
          rec.status = 'failed';
          rec.error = e.message;
        }
      }
    }
    rec.duration_ms = elapsedMs(t0);
    caseResult.steps.push(rec);
  }
  return caseResult;
}

export async function main(argv) {
  let opts;
  try {
    opts = parseArgs(argv);
  } catch (e) {
    if (e instanceof UsageError) { console.error(`[用法错误] ${e.message}`); printUsage(); return 2; }
    throw e;
  }
  if (opts === null) return 0;

  const runId = opts.runId ?? newRunId();
  const outDir = resolve(opts.out ?? join(DEFAULT_OUT_ROOT, runId));

  // 1. 加载用例（schema 校验失败 = 结构错误，退出码 2）
  let specFiles;
  try {
    specFiles = opts.specs.map((p) => loadSpecFile(resolve(p), opts.schema));
  } catch (e) {
    if (e instanceof SpecError) {
      console.error(`[用例 schema 失败] ${e.path}（R1：用例是数据，引擎拒绝执行非法用例）`);
      for (const err of e.errors) console.error(`  - ${err}`);
      return 2;
    }
    console.error(`[结构错误] ${e.message}`);
    return 2;
  }

  // 2. 派发驱动
  let device;
  try {
    device = createDevice(opts.device, {
      failSteps: new Set(opts.mockFail),
      skipSteps: new Set(opts.mockSkip),
    });
  } catch (e) {
    console.error(`[结构错误] ${e.message}`);
    return 2;
  }

  // 3. 执行
  const t0 = performance.now();
  const cases = [];
  for (const specFile of specFiles) {
    const caseResult = await runCase(specFile, device, outDir);
    cases.push(caseResult);
    console.log(`\n用例 ${caseResult.id} · ${caseResult.title}`);
    for (const s of caseResult.steps) {
      const mark = s.status === 'passed' ? '✓' : s.status === 'failed' ? '✗' : '–';
      const extra = s.type === 'assert' && s.status !== 'skipped'
        ? `（${s.assertions.filter((a) => a.ok).length}/${s.assertions.length} 断言通过）`
        : '';
      console.log(`  ${mark} [${s.status.toUpperCase()}] ${s.id} ${s.type} ${s.name} · ${s.duration_ms}ms${extra}`);
      if (s.status === 'failed' && s.error) console.error(`      ✗ ${s.error}`);
      if (s.status === 'skipped' && s.skip_reason) console.log(`      – ${s.skip_reason}`);
    }
  }
  const durationMs = elapsedMs(t0);

  // 4. 汇总与退出码
  const steps = cases.flatMap((c) => c.steps);
  const failedCount = steps.filter((s) => s.status === 'failed').length;
  const skippedCount = steps.filter((s) => s.status === 'skipped').length;
  const passedCount = steps.length - failedCount - skippedCount;
  const allSkipped = steps.length > 0 && failedCount === 0 && passedCount === 0;
  const exitCode = failedCount > 0 ? 1 : 0; // 纯 SKIP 不算失败（R6）
  const verdict = failedCount > 0 ? 'failed' : allSkipped ? 'skipped' : 'passed';

  const result = buildResult({
    runId, generatedAt: nowIso(), device: opts.device, exitCode, verdict,
    cases, durationMs, engineVersion: ENGINE_VERSION,
  });

  // 5. 产物
  const resultPath = writeResult(result, outDir);
  const htmlPath = `${outDir}/report.html`;
  writeText(htmlPath, renderReport(result));

  console.log(`\n汇总：${cases.length} 用例 · ${steps.length} 步 · PASS ${passedCount} · FAIL ${failedCount} · SKIP ${skippedCount} · 截图 ${result.summary.shots_total} · 用时 ${durationMs}ms`);
  console.log(`result.json → ${resultPath}`);
  console.log(`report.html → ${htmlPath}`);
  console.log(`退出码 ${exitCode}（${verdict === 'failed' ? '存在 FAIL' : verdict === 'skipped' ? '纯 SKIP，不算失败' : '全绿'}）`);
  return exitCode;
}
