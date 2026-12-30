// r12-audit.mjs — R12 真机优先审计（MAINTENANCE.md §3 R12：L5 真机用例不得长期以模拟器结果顶替）
//
// 纯静态核对（不跑设备、不跑引擎，D-QA-7 兼容）：
//   ① 矩阵 prd-traceability.json specs[] 中 device=["real"] 的真机专属用例（L5 为主）
//      逐条核对：a) 矩阵 last_run（null=从未跑过；非 real 设备=顶替嫌疑）
//      b) reports/**/result.json 中该用例的运行记录——任何以 emulator/mock/host-engine
//         设备跑出的记录 = 模拟器顶替（R12 违规，如实列出）
//   ② 附带核对 spec 文件 device 字段与矩阵 device 字段一致性（口径漂移早发现）
//
// 产物：reports/mutation/r12-audit-<run-id>.json + .md
// 退出码：0 = 无顶替 · 1 = 存在顶替/口径漂移 · 2 = 用法/结构错误。
import { readFileSync, writeFileSync, readdirSync, statSync, existsSync, mkdirSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { parseYaml } from '../engine/src/yaml.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const MATRIX = resolve(here, '..', 'matrix', 'prd-traceability.json');
const SPECS_ROOT = resolve(here, '..', 'specs');
const REPORTS_ROOT = resolve(here, '..', 'reports');
const AUDIT_ROOT = resolve(here, '..', 'reports', 'mutation');

function parseArgs(argv) {
  const opts = { runId: null };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === '--run-id') opts.runId = argv[++i];
    else if (a === '--help' || a === '-h') { printUsage(); return null; }
    else throw new Error(`未知参数：${a}`);
  }
  return opts;
}

function printUsage() {
  console.log(`r12-audit — R12 真机优先审计（静态核对矩阵 device 字段与报告 last_run）

用法：node tools/r12-audit.mjs [--run-id <id>]

退出码：0 = 无顶替 · 1 = 存在顶替/口径漂移 · 2 = 用法/结构错误`);
}

function walk(dir, out = [], onlyName = 'result.json') {
  for (const name of readdirSync(dir)) {
    const p = join(dir, name);
    if (statSync(p).isDirectory()) walk(p, out, onlyName);
    else if (name === onlyName) out.push(p);
  }
  return out;
}

// reports/**/result.json → { caseId: [{device, run_id, verdict}] }
function collectReports() {
  const byCase = {};
  if (!existsSync(REPORTS_ROOT)) return byCase;
  for (const rp of walk(REPORTS_ROOT)) {
    try {
      const r = JSON.parse(readFileSync(rp, 'utf8'));
      for (const c of r.cases ?? []) {
        (byCase[c.id] ??= []).push({
          device: r.device, run_id: r.run_id, verdict: r.verdict,
          path: rp.replace(/\\/g, '/'),
        });
      }
    } catch { /* 损坏报告跳过（如实） */ }
  }
  return byCase;
}

function specDeviceField(specPath) {
  try {
    const doc = parseYaml(readFileSync(specPath, 'utf8'));
    return doc.device ?? null;
  } catch {
    return null;
  }
}

function main(argv) {
  const opts = parseArgs(argv);
  if (opts === null) return 0;
  const runId = opts.runId ?? `r12-${new Date().toISOString().replace(/[-:T]/g, '').slice(0, 14)}`;
  const matrix = JSON.parse(readFileSync(MATRIX, 'utf8'));
  const byCase = collectReports();

  const findings = [];
  const realOnly = Object.entries(matrix.specs).filter(([, s]) => {
    const devs = s.device ?? [];
    return devs.length === 1 && devs[0] === 'real';
  });

  const audited = realOnly.map(([id, s]) => {
    const rec = { id, layer: s.layer, fr: s.fr, device: s.device, last_run: s.last_run, runs: byCase[id] ?? [] };
    // ① 矩阵 last_run：非 real 设备跑出的记录 = 顶替
    if (rec.last_run && typeof rec.last_run === 'object' && rec.last_run.device && rec.last_run.device !== 'real') {
      findings.push({ id, severity: 'blocker', kind: 'substitution', detail: `矩阵 last_run 记录设备=${rec.last_run.device}（真机专属用例以模拟器顶替）` });
    }
    // ② 报告记录：任何非 real 设备跑出的 result.json = 顶替
    for (const run of rec.runs) {
      if (run.device !== 'real') {
        findings.push({ id, severity: 'blocker', kind: 'substitution', detail: `报告 ${run.run_id} 以 ${run.device} 设备跑出真机专属用例（${run.path}）` });
      }
    }
    // ③ 从未跑过：不算顶替，但真机验证欠账（如实标注）
    if (rec.runs.length === 0 && rec.last_run == null) {
      rec.note = '从未执行（无顶替，但真机验证欠账——R12 关注项）';
    }
    return rec;
  });

  // 附带：spec device 字段 vs 矩阵 device 字段一致性（全部用例）
  const drift = [];
  const specFiles = [];
  const walkSpecs = (dir) => {
    for (const name of readdirSync(dir)) {
      const p = join(dir, name);
      if (statSync(p).isDirectory()) walkSpecs(p);
      else if (name.endsWith('.yml') || name.endsWith('.yaml')) specFiles.push(p);
    }
  };
  walkSpecs(SPECS_ROOT);
  for (const [id, s] of Object.entries(matrix.specs)) {
    // 在 specs/ 下按 id 匹配（按文件名匹配，目录分组不影响——UI-SET-001 ↔ ui/ui-settings-001.yml 的缩写形可容）
    const segs = (s) => s.replace(/[^a-z0-9]+/gi, ' ').toLowerCase().split(' ').filter(Boolean);
    const idSegs = segs(id);
    const found = specFiles.filter((p) => {
      const base = p.replace(/\\/g, '/').split('/').pop().replace(/\.(yml|yaml)$/, '');
      const fSegs = segs(base);
      if (fSegs.length < idSegs.length) return false;
      return idSegs.every((s, i) => fSegs[i] === s || fSegs[i].startsWith(s));
    });
    if (found.length === 0) { drift.push({ id, kind: 'spec_missing', detail: '矩阵有条目但 specs/ 下未找到对应文件' }); continue }
    const specDev = specDeviceField(found[0]);
    const matrixDev = JSON.stringify(s.device ?? []);
    if (specDev == null) {
      drift.push({ id, kind: 'device_drift', detail: `spec 未声明 device 字段（矩阵：${matrixDev}）——驱动选择靠 CLI --device，口径以矩阵为准（建议 spec 补 device 字段）` });
    } else if (JSON.stringify(specDev) !== matrixDev) {
      drift.push({ id, kind: 'device_drift', detail: `spec device=${JSON.stringify(specDev)} ≠ 矩阵 ${matrixDev}` });
    }
  }

  const report = {
    schema_version: 1, tool: 'r12-audit', run_id: runId, generated_at: new Date().toISOString(),
    real_only_cases: audited.length,
    findings: findings.length, substitution: findings.filter((f) => f.kind === 'substitution').length,
    drift: drift.length,
    audited, substitution_findings: findings, device_drift: drift,
  };

  const outDir = join(AUDIT_ROOT, runId);
  mkdirSync(outDir, { recursive: true });
  writeFileSync(join(outDir, 'r12-audit.json'), JSON.stringify(report, null, 2));

  const md = [
    `# R12 真机优先审计 · ${runId}`,
    '',
    `- 真机专属用例（device=["real"]）：${audited.length} 条`,
    `- 顶替违规：${report.substitution} · 口径漂移：${drift.length} · 生成于 ${report.generated_at}`,
    '',
    '## 真机专属用例清单',
    '',
    ...audited.map((a) => `- ${a.id}（${a.layer}，${(a.fr ?? []).join(',')}）：${a.runs.length ? a.runs.map((r) => `${r.device}/${r.verdict}`).join('，') : a.note ?? '从未执行'}`),
    findings.length ? ['', '## 顶替违规（R12）', '', ...findings.map((f) => `- ✗ ${f.id}：${f.detail}`)] : ['', '## 顶替违规（R12）', '', '无——真机专属用例未被模拟器结果顶替。'],
    drift.length ? ['', '## 口径漂移（spec device 字段 vs 矩阵）', '', ...drift.map((d) => `- ⚠ ${d.id}：${d.detail}`)] : ['', '## 口径漂移', '', '无。'],
    '',
  ].join('\n');
  writeFileSync(join(outDir, 'r12-audit.md'), md);

  console.log(`${findings.length || drift.length ? '✗' : '✓'} R12 审计：真机专属 ${audited.length} 条 · 顶替 ${report.substitution} · 漂移 ${drift.length}`);
  for (const f of findings) console.error(`  ✗ ${f.id}：${f.detail}`);
  for (const d of drift) console.error(`  ⚠ ${d.id}：${d.detail}`);
  return findings.length || drift.length ? 1 : 0;
}

// main() 已返回正确退出码（findings/drift → 1，无 → 0）；此前返回值被丢弃、进程恒 exit 0，
// 「exit 0」验收项空转（QA-T19 发现，队长确认）。此处兑现返回值。
Promise.resolve(main(process.argv.slice(2))).then((code) => process.exit(code)).catch((e) => {
  console.error(`[结构错误] ${e.message}`);
  process.exit(2);
});
