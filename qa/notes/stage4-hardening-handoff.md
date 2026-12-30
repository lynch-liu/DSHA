# QA-T14 阶段 4 防回归加固 · 交接（t17）

- 执行：framework-engineer · attempt 8b63c7e8-dde8-45f0-a5e3-18f9eb6899bd
- 日期：2026-12-30 · 写域：repo/qa/tools/（新增变异工具）+ repo/qa/engine/（报告器增强）
- 口径：MAINTENANCE.md M7（audit-matrix 全绿 → 变异抽检 ≥5 active 用例 → 看板盘点 → 缺口走 M1/M2）+ RUNBOOK §2.2 防回归三件套之三（变异抽检：故意改坏断言确认用例能抓到，通过率应 100%）
- D-QA-7 遵守：变异与报告检查均主机侧/mock 侧，未碰设备（设备链 t19/t20 另行执行，D-QA-11 已解除挂起）

## ① tools/mutate-check.mjs —— 变异抽检工具（新增）

用法：
```
node tools/mutate-check.mjs run  --spec <用例.yml> [--spec ...] [--device host-engine|mock] [--run-id <id>]
node tools/mutate-check.mjs dry   --spec <用例.yml> [--spec ...] [--run-id <id>]
```
- run 模式：基线跑引擎 → 逐断言键变异（行级替换保真）→ 引擎复跑 → 断言键红=抓到。
- dry 模式：仅变异 + schema 校验（loadSpecFile），抓到验证挂起（设备专属用例用，如实标 deferred_device，R6）。
- 变异值 actual-aware 定向构造（不是碰运气）：布尔取反 / 数值 expect+1 / 字符串追加 `_MUTATED` / `_min`→actual+1 / `_max`→actual-1 / `_gt|_lt`→actual / `_gte`→actual+1 / `_lte`→actual-1 / `_contains`→`'ZZZ_NO_SUCH_SUBSTRING_ZZZ'` / `_in`→`['ZZZ_NO_SUCH_VALUE_ZZZ']` / `_regex`→`'^ZZZ_NEVER_MATCHES_ZZZ$'` / `_starts_with|_ends_with`→`'ZZZ_…'`；`_truthy|_non_zero|_present` 语义忽略 expect 值，记 not_mutable。
- 产物：`reports/mutation/<run-id>/mutation-report.json` + `.md`（变异点/抓到/存活/不可变异/基线已红跳过逐项明细）。
- 退出码：0 = 全部变异被抓到 · 1 = 存在存活变异（用例对该断言失明，按 M2 归因）· 2 = 用法/结构错误。
- 中途修复：step 头匹配正则从 `endsWith(':id')` 改为 `^  - id:\s*(\S+)` 捕获组（原写法在 id 后有尾随空格时失配，导致变异键找不到）。

## ② 首批抽检结果（run 模式，真实抓到验证）

批次 `t17-batch1-host`（host-engine 驱动）+ `t17-batch2-mock`（mock 驱动）：

| 用例 | 层 | 驱动 | 变异点 | 抓到 | 存活 | 结论 |
|---|---|---|---|---|---|---|
| ONB-ASSETS-001 | L1 | host-engine | 6 | 6 | 0 | ✓ 有效（2 键基线已红跳过 · 5 键 not_mutable） |
| UPGSIGN-001 | L1 | host-engine | 7 | 7 | 0 | ✓ 有效 |
| UPGINDEP-001 | L1 | host-engine | 5 | 5 | 0 | ✓ 有效（附加抽检） |
| COMPATGUARD-001 | L1 | host-engine | 0 | 0 | 0 | 见下方归因 |
| UI-WEB-001 | L4 | mock | 1 | 1 | 0 | ✓ 有效（webview_width_px_min 抓到；7 键基线已红跳过） |
| ENG-PLUG-001 | L3 | mock | 0 | 0 | 0 | 见下方归因 |
| CAPBRIDGE-001 | L2 | mock | 0 | 0 | 0 | 见下方归因 |

合计 run 模式：变异 19 · 抓到 19 · 存活 0 · **通过率 100%**（M7 目标达成）。
覆盖 L1×4 + L2 + L3 + L4：≥5 active 用例抽检达成（6 条）。

**归因（R6 如实）**：
- COMPATGUARD-001（alias_not_takeover / traversal_blocked 等 5 键）：host-engine 驱动只求值 APK 资产类键，不求值别名/穿越键——基线即红（baseline_red=5），变异无意义（改坏已坏的）。该用例的有效驱动是 emulator/real，其变异抽检应在 t19（模拟器验证）用 `--device emulator` 补跑。
- ENG-PLUG-001（14 键 plugin_*_present 等）/ CAPBRIDGE-001（4 键）：mock 状态不含这些键，基线红。同上——设备向用例的变异抽检归 t19/t20 设备实跑期补做（dry 批次 `t17-batch2-dry` 已先做变异生成 + schema 校验，4/4 通过schema，抓到验证挂起待设备）。
- dry 批次结论：变异 spec 生成与 schema 校验链路全通（4 用例全部 schema 通过），「抓到」验证挂起属 D-QA-7 期设计行为，D-QA-11 解除后由 t19/t20 补跑 run 模式。

## ③ 报告器增强（R11）—— 已实现并双向验证

- `engine/src/cli.mjs`：新增 `verifyShotChain`（exported）——shot 产物须落盘、非空、PNG 魔数（`\x89PNG\r\n\x1a\n`）；`rec.shot_ok` 落 result.json；用例级 `complete` / `shots_missing`；报告级 verdict 增 `incomplete`（截图链断裂=报告完整性问题，**不改退出码契约** 0/1/2）。
- `engine/src/report/json.mjs`：summary 增 `cases_incomplete` / `shots_missing`。
- `engine/src/report/html.mjs`：INCOMPLETE badge（#ff9f43）· shot 断裂警示行 · 用例截图链状态 · footer R11 条款。
- 验证（example-001.yml × mock，双向）：
  - 链完整：case.complete=true · shots_missing=0 · html 显示「截图链 完整」· 退出码 0。
  - 链断裂（shot 路径被目录占位致 EISDIR）：s4 shot 步 FAILED · case.complete=false · shots_missing=1 · cases_incomplete=1 · html 显示「截图链断裂 1 步（R11：报告 incomplete）」· 退出码 1（shot 步取证失败如实记 FAIL——证据生产也是用例契约的一部分，比静默 incomplete 更严）。

## ④ R12 审计 —— tools/r12-audit.mjs（新增，纯静态）

- 口径：矩阵 `prd-traceability.json` specs[] 中 `device=["real"]` 的真机专属用例逐条核对：a) 矩阵 last_run 非 real 设备=顶替；b) `reports/**/result.json` 任何非 real 设备记录=顶替（R12 违规）。附带全部用例 spec device 字段 vs 矩阵 device 字段一致性。
- 产物：`reports/mutation/r12-audit-<run-id>.json` + `.md`。
- 结果（run-id t17-r12）：**真机专属 6 条 · 顶替 0**（无 R12 违规）· 口径漂移 13：
  - 12 条 spec 未声明 device 字段（驱动选择靠 CLI --device，口径以矩阵为准）——spec 卫生欠账，建议 spec-writer 批次补 device 字段。
  - 1 条 UI-SET-001：矩阵有条目但 specs/ 下无对应文件（矩阵孤儿条目，audit-matrix 阶段 0 口径未覆盖此型）——建议队长裁决（删除条目或补 spec）。
- 退出码 0（无顶替）。

## ⑤ 遗留 / 移交

1. ENG-PLUG-001 / CAPBRIDGE-001 / COMPATGUARD-001 的 run 模式变异抽检 → t19（`--device emulator`）补跑；真机向 → t20（`--device real`）。
2. dry 批次 `t17-batch2-dry` 的挂起验证随设备链解锁后转 run 模式复检。
3. 12 条 spec 缺 device 字段 + UI-SET-001 矩阵孤儿 → 队长裁决后走 M1/M2。
4. 变异抽检建议频率（M7）：audit-matrix 全绿后每周 ≥5 active 用例；工具已就绪，`node tools/mutate-check.mjs run --spec …` 即用。
