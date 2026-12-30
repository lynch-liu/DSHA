# R12-AUDIT 退出码修复交接（QA-T19 收尾 · test-architect）

日期：2026-12-30 · 作者：test-architect · 任务：t22 队长追加两项（① 复跑确认漂移 0；② 修 r12-audit 退出码缺陷）

## 1. 退出码修复（队长点名缺陷，已修已验）

`repo/qa/tools/r12-audit.mjs` 尾部（现 174-179 行）：

```js
// main() 已返回正确退出码（findings/drift → 1，无 → 0）；此前返回值被丢弃、进程恒 exit 0，
// 「exit 0」验收项空转（QA-T19 发现，队长确认）。此处兑现返回值。
Promise.resolve(main(process.argv.slice(2))).then((code) => process.exit(code)).catch((e) => {
  console.error(`[结构错误] ${e.message}`);
  process.exit(2);
});
```

main() 本身 `return findings.length || drift.length ? 1 : 0`（171 行），此前被顶层调用丢弃。

**验证（两场景实测）：**

| 场景 | 结果 | 退出码 |
|---|---|---|
| 注入漂移（upgsign device 临时改 `["emulator"]` ≠ 矩阵 `["host-engine"]`） | `✗ R12 审计：… 漂移 1`，stderr 列出 `⚠ UPGSIGN-001：spec device=["emulator"] ≠ 矩阵 ["host-engine"]` | **1 ✓** |
| 全绿（还原后复跑） | `✓ R12 审计：真机专属 7 条 · 顶替 0 · 漂移 0` | **0 ✓** |

## 2. 队长要求 ① 的复跑结论

- `node qa/tools/r12-audit.mjs`（注：该工具接口已被 t23 批改为固定相对路径，不再收 `--workspace`）：**真机专属 7 · 顶替 0 · 漂移 0，exit 0** ✓
- `node qa/tools/audit-matrix.mjs`：**exit 0**，孤儿 FR 0 / 孤儿用例 0 / 失效引用 0 ✓
- t22 交付的 15 条 device 字段抽查（23:53）：UPGROLL/UPGCACHE/UPGINDEP/UPGJOURNAL/ONB-ASSETS=[emulator,real]；UPGSIGN/CAPBRIDGE/CAPTOOLS/AUTOTRIG/AUTOSTEPS/UI-LANG/ENG-RUNTIME/ENG-OTA/ENG-PTY=[host-engine]；COMPATGUARD=[emulator,real]（与队长矩阵同步一致）——**15/15 在位，口径与矩阵一致** ✓

## 3. 过程记录：一次 spec 覆盖事件（如实留痕，R6）

- 23:50 队长 commit `c9af50f`（"sign off QA-T19 matrix consistency fix, R9 sync COMPATGUARD-001 device"）基于**早于 t22 device 补全的 specs 快照**，把我落在 9 条 spec 的 `device: [host-engine]` 覆盖成了 `[emulator, real]`（commit 中 upgsign-001.yml 可证）。复跑随即暴露漂移 9（spec emulator/real ≠ 矩阵 host-engine）。
- 23:51-23:52 我准备外科式还原时，发现 **t23 的并发 spec 整改批（spec-writer）正在实时改写同一批文件**，且已自行把 9 条恢复为 `[host-engine]`（与矩阵口径一致）——我的 apply_patch 因此全部失配（文件在我读后、写前被并发改写）。**未做人工还原，避免与 t23 写域对抗**；23:52 复跑漂移归 0。
- 结论：漂移 0 的最终状态由 t23 批共同达成；t22 的 device 交付物（15 条）经 23:53 抽查全部在位。**建议队长在合并 t23 批时注意 specs/ 的并发写域冲突（t22 与 t23 批同窗改写同一批文件）。**

## 4. 移交他方的观察（非本任务域，仅提示）

- 9 条 spec（autotrig/autosteps/capbridge/captools/eng-ota/eng-pty/eng-runtime/ui-lang/upgsign）当前**未过 schema 校验**（65 条中 56 过、9 挂）：t23 整改批给 steps 引入了冻结 schema 之外的词表（`suite`、`trigger_types`、`condition_eval`、`cooldown_enforced`、`daily_limit_enforced` 等），且 `autotrig-001.yml` 出现编码损伤（注释行与 `id:` 行粘连，疑似非 UTF-8 写出）。schema 扩词与重编码是 spec-writer/队长的裁决项——**在这 9 条修好前它们不可执行**（引擎按 schema 拒绝加载）。
- `qa/tools/spec-schema.mjs`（t1 时代的独立校验入口）已被移除，校验入口收敛到 `qa/engine/src/cli.mjs --spec` 与 `audit-matrix.mjs --spec`；device 枚举已含 `host-engine`（spec-schema.json:34）。
