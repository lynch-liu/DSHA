// json.mjs — result.json 报告器（QA-T2）
//
// 结构：run 元信息 + cases[]（用例 × steps[]：action/assert/shot 的执行与断言明细）。
// 断言明细含 key/expect/actual/ok/detail（R3：判定走机器可检断言）。
import { writeJson } from '../util.mjs';

export function buildResult({ runId, generatedAt, device, exitCode, verdict, cases, durationMs, engineVersion }) {
  const steps = cases.flatMap((c) => c.steps);
  const stepsPassed = steps.filter((s) => s.status === 'passed').length;
  const stepsFailed = steps.filter((s) => s.status === 'failed').length;
  const stepsSkipped = steps.filter((s) => s.status === 'skipped').length;
  return {
    schema_version: 1,
    run_id: runId,
    generated_at: generatedAt,
    engine: { name: 'qa-engine', version: engineVersion, node: process.version },
    device,
    exit_code: exitCode,
    verdict,
    cases: cases.map((c) => ({
      spec_path: c.specPath,
      id: c.id,
      title: c.title,
      layer: c.layer,
      surface: c.surface,
      fr: c.fr,
      device: c.device,
      status: c.status,
      quarantined: c.quarantined ?? false,
      complete: c.complete ?? true, // R11：截图链完整性（shot 步全部落盘且为 PNG）
      shots_missing: c.shots_missing ?? 0,
      steps: c.steps,
    })),
    summary: {
      cases_total: cases.length,
      cases_passed: cases.filter((c) => c.steps.every((s) => s.status !== 'failed')).length,
      cases_failed: cases.filter((c) => c.steps.some((s) => s.status === 'failed')).length,
      steps_total: steps.length,
      steps_passed: stepsPassed,
      steps_failed: stepsFailed,
      steps_skipped: stepsSkipped,
      shots_total: steps.filter((s) => s.shot).length,
      shots_missing: steps.filter((s) => s.type === 'shot' && s.shot_ok !== true).length, // R11 截图链断裂步数
      cases_incomplete: cases.filter((c) => c.complete === false).length, // R11 截图链断裂用例数
      duration_ms: durationMs,
    },
  };
}

export function writeResult(result, outDir) {
  writeJson(`${outDir}/result.json`, result);
  return `${outDir}/result.json`;
}
