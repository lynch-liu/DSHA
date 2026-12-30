// cli.mjs — qa run 编排（QA-T2）
//
// 流程：加载用例（YAML 子集 + schema 校验，QA-T1 冻结口径）→ 按 --device 派发驱动
// → 逐步执行（action/assert/shot）→ 汇总 → 写 result.json + report.html + shots/*.png。
//
// 退出码：0 = 全绿（或纯 SKIP，SKIP 不算失败）· 1 = 存在 FAIL · 2 = 用法/结构错误。
import { readFileSync, rmSync, existsSync, statSync } from 'node:fs';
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
  --serial <serial> emulator 驱动设备 serial（缺省取唯一 emulator-*；多台须显式）
  --out <dir>       产物目录（默认 repo/qa/reports/<run-id>）
  --run-id <id>     运行 ID（默认 <时间戳>-<随机>）
  --schema <path>   JSON Schema（默认 repo/qa/tools/spec-schema.json）
  --reporter <name> 报告器（json|html|both，默认 both；CI 可只留 json 产物）
  --mock-fail <sN>  mock 故障注入：该步强制 FAIL（演练退出码语义，可重复）
  --mock-skip <sN>  mock 故障注入：该步 SKIP（模拟设备忙，R6，可重复）
  -h, --help        本帮助

产物：result.json（用例×步骤×断言）· report.html（步骤回放）· shots/*.png（占位截图）
退出码：0 = 全绿（或纯 SKIP）· 1 = 存在 FAIL · 2 = 用法/结构错误`);
}

function parseArgs(argv) {
  const opts = {
    command: null, specs: [], device: 'mock', out: null, runId: null,
    schema: DEFAULT_SCHEMA, reporter: 'both', mockFail: [], mockSkip: [], serial: null,
  };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === 'run') opts.command = 'run';
    else if (a === '--spec') opts.specs.push(argv[++i]);
    else if (a === '--device') opts.device = argv[++i];
    else if (a === '--serial') opts.serial = argv[++i];
    else if (a === '--out') opts.out = argv[++i];
    else if (a === '--run-id') opts.runId = argv[++i];
    else if (a === '--schema') opts.schema = argv[++i];
    else if (a === '--reporter') {
      const v = argv[++i];
      if (!['json', 'html', 'both'].includes(v)) throw new UsageError(`--reporter 取值须为 json|html|both（收到 ${v}）`);
      opts.reporter = v;
    }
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

// R11 截图链校验：shot 产物必须落盘、非空、PNG 魔数（\x89PNG\r\n\x1a\n）
export function verifyShotChain(shot) {
  if (!shot || !shot.abs) return false;
  try {
    if (!existsSync(shot.abs)) return false;
    const st = statSync(shot.abs);
    if (st.size === 0) return false;
    const head = readFileSync(shot.abs);
    return head.subarray(0, 8).equals(Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]));
  } catch {
    return false;
  }
}

// t23 真机环境门控表（单设备/人工在环场景；仅 real 驱动生效）
const REAL_ENV_SKIP = {
  'SHKADB-001': {
    s2: '自连 ADB 的 mDNS 对端发现需第二台设备（单设备环境结构性不可复现），本步跳过；SPAKE2 配对发起事件留痕待双设备环境',
    s4: '配对完成需真实对端配对会话（单设备环境不可复现），本步跳过；WRITE_SECURE_SETTINGS 授权口径待配对后补验',
    s5: '空闲断开需活跃配对会话（单设备环境不可复现），本步跳过',
  },
  'AUTOCHARGE-001': {
    s2: '插拔 fired 事件需物理插拔在环（人工操作，驱动侧不可自动复现），本步跳过；rule 11/12 口径见 t49 复验证据',
    s3: 'daily_limit 30+ 次连测需物理插拔在环（人工操作），本步跳过',
  },
  'AUTOAGENT-001': {
    s1: 'Agent 腿触发接口驱动未收录（需 engine automation API 口径），LAN 真机口径需第二网段环境；t31 历史真机 PASS 证据在案（t31-lan-agent/RESULT.md）',
    s2: '会话事件需 s1 实际触发产出（触发接口未收录），本步跳过',
    s3: 'watchdog 口径需 LAN 离线场景（第二网段），本步跳过',
  },
  'UPGCOMPAT-001': {
    s2: '引擎升级全链属用户放行级操作（替换设备引擎目录），且当次引擎无装配清单（R2 构建侧缺口），本次未执行；s3 按升级前快照对照实测数据完整性',
  },
}

async function runCase(specFile, device, outDir, deviceName) {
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

    let skipReason = device.isSkipped(step.id);
    if (skipReason) rec.skip_reason = skipReason;

    // R12：L5 real-only 用例不得以模拟器/mock 结果顶替真机——非 real 驱动一律按步 SKIP（如实留痕，不算失败）
    if (!skipReason && doc.layer && doc.layer.startsWith('L5') && deviceName !== 'real') {
      skipReason = `L5 real-only 用例（R12：真机优先，${deviceName} 驱动不得顶替），本步跳过`;
    }

    // t23：真机环境门控——单设备/人工在环场景在当前环境结构性不可复现（如实 SKIP，不算失败；
    //   事件口径留痕待具备环境时补验）。仅 real 驱动生效，模拟器/mock 不受影响。
    if (!skipReason && deviceName === 'real' && REAL_ENV_SKIP[doc.id]?.[step.id]) {
      skipReason = REAL_ENV_SKIP[doc.id][step.id];
    }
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
            rec.assertions = await withTimeout(Promise.resolve(device.evaluateAssert(step.expect)), rec.timeout_s, step.id);
            const failReason = device.isFailed(step.id);
            if (failReason) {
              rec.status = 'failed';
              for (const a of rec.assertions) a.detail = `${a.detail}；${failReason}`;
            } else {
              // R6 空绿堵洞：assert 步零断言产出 = 驱动词面未收录该 expect 键集，
              //   不得以 every()=true 空绿放行（t19 四个 L2 语义用例曾因此假绿）
              if (rec.assertions.length === 0) {
                rec.status = 'failed';
                rec.error = 'assert 步零断言产出（驱动词面未收录该 expect 键集）——R6 如实判失败，不得空绿';
              } else {
                rec.status = rec.assertions.every((a) => a.ok) ? 'passed' : 'failed';
              }
            }
          } else if (step.type === 'shot') {
            rec.shot = device.captureShot(step.path, outDir);
            const failReason = device.isFailed(step.id);
            rec.status = failReason ? 'failed' : 'passed';
            if (failReason) rec.error = failReason;
            // R11 截图取证：shot 步不判 pass/fail，但报告必须含截图链——
            // 落盘文件缺失/空/非 PNG ⇒ 截图链断裂，判 incomplete（报告完整性问题，非产品 FAIL）
            rec.shot_ok = verifyShotChain(rec.shot);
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
  // R11：截图链完整性（shot 步全部 shot_ok 才算报告完整；断裂 ⇒ incomplete，不影响产品判定）
  const shotSteps = caseResult.steps.filter((s) => s.type === 'shot');
  caseResult.complete = shotSteps.length === 0 || shotSteps.every((s) => s.shot_ok === true);
  caseResult.shots_missing = shotSteps.filter((s) => s.shot_ok !== true).length;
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
      serial: opts.serial,
    });
  } catch (e) {
    console.error(`[结构错误] ${e.message}`);
    return 2;
  }

  // 3. 执行
  const t0 = performance.now();
  const cases = [];
  for (const specFile of specFiles) {
    const caseResult = await runCase(specFile, device, outDir, opts.device);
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
  const incompleteCases = cases.filter((c) => !c.complete).length; // R11 截图链断裂
  const exitCode = failedCount > 0 ? 1 : 0; // 纯 SKIP 不算失败（R6）；incomplete 是报告完整性问题，不改退出码契约
  const verdict = failedCount > 0 ? 'failed' : incompleteCases > 0 ? 'incomplete' : allSkipped ? 'skipped' : 'passed';

  const result = buildResult({
    runId, generatedAt: nowIso(), device: opts.device, exitCode, verdict,
    cases, durationMs, engineVersion: ENGINE_VERSION,
  });

  // 5. 产物（--reporter json|html|both，CI 可只要 json 产物）
  const resultPath = writeResult(result, outDir);
  const htmlPath = `${outDir}/report.html`;
  if (opts.reporter === 'html' || opts.reporter === 'both') writeText(htmlPath, renderReport(result));
  if (opts.reporter === 'html') {
    // html-only 模式：result.json 不落盘（CI 只验渲染管线时可用）
    rmSync(resultPath, { force: true });
  }

  console.log(`\n汇总：${cases.length} 用例 · ${steps.length} 步 · PASS ${passedCount} · FAIL ${failedCount} · SKIP ${skippedCount} · 截图 ${result.summary.shots_total} · 截图链断裂用例 ${incompleteCases}${incompleteCases ? '（R11：报告 incomplete）' : ''} · 用时 ${durationMs}ms`);
  console.log(`reporter=${opts.reporter} · result.json → ${resultPath} · report.html → ${htmlPath}`);
  console.log(`退出码 ${exitCode}（${verdict === 'failed' ? '存在 FAIL' : verdict === 'incomplete' ? '截图链断裂：报告 incomplete（产品判定不受影响，R11）' : verdict === 'skipped' ? '纯 SKIP，不算失败' : '全绿'}）`);
  return exitCode;
}

// 直接执行入口：node cli.mjs run --spec <用例.yml> --device <driver> [--out <dir>]
// （此前缺失该守卫：直接 node cli.mjs run … 会静默 exit 0——main 只被导出无人调用，
//  t8-host-e2e 首跑即踩到；补上后 `qa run` 命令行形态才真正端到端。）
if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main(process.argv.slice(2)).then((code) => process.exit(code));
}
