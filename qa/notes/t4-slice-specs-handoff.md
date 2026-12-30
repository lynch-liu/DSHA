# QA-T4 交接：闭环切片 spec 编写（5 FR 真实用例，替换 example 占位）

- 完成时间：2026-12-30 21:56 · 写域：`repo/qa/specs/onb/`、`ui/`、`entry/`、`eng/`
- 上游：QA-T1（schema 冻结）+ QA-T3（矩阵骨架，5 个首批 FR 条目）
- 下游：QA-T5（emulator 驱动联调）· QA-T6（真机驱动联调）· 队长（矩阵登记，R9）

## ① id ↔ FR 映射清单（供队长登记矩阵；本任务不写矩阵 JSON）

| 用例 id | 文件 | FR | layer / surface | 设备 | 步数 | 替代关系 |
|---|---|---|---|---|---|---|
| ONB-FIRST-001 | `specs/onb/onb-first-001.yml` | FR-ONB-1 | L5 / device | real | 5 | 新增 |
| UI-WEB-001 | `specs/ui/ui-web-001.yml` | FR-UI-1 | L4 / webview | emulator+real | 6 | 新增 |
| UI-SET-001 | `specs/ui/ui-settings-001.yml` | FR-UI-3 | L4 / native | emulator+real | 4 | **替换 example 占位** EX-SET-001 |
| ENTRY-NATIVE-001 | `specs/entry/entry-native-001.yml` | FR-ENTRY-1 | L3 / native | emulator+real | 9 | 新增（FR-ENTRY-1 拆 native/web 两条） |
| ENTRY-WEB-001 | `specs/entry/entry-web-001.yml` | FR-ENTRY-1 | L3 / webview | emulator+real | 7 | 新增（同上） |
| ENG-PLUG-001 | `specs/eng/eng-plugins-001.yml` | FR-ENG-2 | L3 / device | emulator+real | 6 | 新增 |

矩阵登记建议（R9，队长执行）：
- `specs` 表新增上述 6 条（字段照矩阵现有条目：fr/title/layer/surface/device/status/last_run/evidence，status=active，last_run/evidence=null）。
- `frs` 表更新 cases：FR-ONB-1→[ONB-FIRST-001]；FR-UI-1→[UI-WEB-001]；FR-UI-3→[UI-SET-001]；FR-ENTRY-1→[ENTRY-NATIVE-001, ENTRY-WEB-001]；FR-ENG-2→[ENG-PLUG-001]。登记后 audit-matrix 应转绿（orphan_fr=0）。
- **EX-SET-001 处置（推荐）**：矩阵 `specs.EX-SET-001` 条目删除、`frs.FR-UI-3.cases` 只留 UI-SET-001（example 文件保留在 `specs/example/` 作 schema 冒烟样例，`audit-matrix --spec` 随时可验；审计只读矩阵 JSON，文件不在矩阵即不报 orphan_case）。备选：FR-UI-3.cases 同时保留两条（零审计摩擦，但 example 与真实用例并存易混淆）。
- **FR-ONB-2**：KANBAN §2 阶段 1 范围含 FR-ONB-2，但矩阵骨架未收该 FR 条目（阶段 0 只收 5 条）。是否补矩阵条目 + 用例由队长定（补则按 R9 登记 §4）。

## ② 验证记录（commandsRun）

1. `node repo/qa/tools/audit-matrix.mjs --spec repo/qa/specs/onb/onb-first-001.yml --spec repo/qa/specs/ui/ui-web-001.yml --spec repo/qa/specs/ui/ui-settings-001.yml --spec repo/qa/specs/entry/entry-native-001.yml --spec repo/qa/specs/entry/entry-web-001.yml --spec repo/qa/specs/eng/eng-plugins-001.yml` → **6/6 `[schema 通过]`**（id/layer/surface/步数见 ① 表），退出码 1 全部来自矩阵审计段（orphan_fr=4 = 用例尚未登记矩阵的预期态，登记后转绿），非 schema 失败。
2. 同命令不带 `--spec` 的矩阵审计段结论：orphan_fr=4（FR-ONB-1/FR-UI-1/FR-ENTRY-1/FR-ENG-2，登记前预期）/ orphan_case=0 / broken_ref=0。

## ③ 口径与证据依据（供 QA-T5/T6 驱动实现）

- **包名证据**：应用包 = `com.dsh.shell`（PRD L11/L41、RUNBOOK-engine-release.md `$Pkg`、t65 `run-as com.dsh.shell`）。⚠️ QA-T1 示例用例 `example-001.yml` 的 `com.dsh.app/.SettingsActivity` 与真机包名不符（example 为 schema 样例，未上真机）；本批用例一律用 `com.dsh.shell/.SettingsActivity`、`com.dsh.shell/.PermissionActivity`、`com.dsh.shell/.MainActivity`。example 文件不在本任务写域，未改动，仅在此标记供队长知悉。
- **§6 像素面**：webview 面用例断言 `webview_height_px_min: 100`（非零高度）+ console 0 错误；原生面（UI-SET-001）无 WebView，像素面=截屏非黑（shot 步取证，注释已标「非判定」）。每条用例末步均为 shot。
- **§6 RPC 鉴权**：ENG-PLUG-001 s4/s5 走 `GET /?token=`（token 取自当次 entryUrl）→ Set-Cookie → 带 Cookie `POST /api` → 200；ONB-FIRST-001 s4 按 RUNBOOK 口径断言未鉴权探活 401（listening 证据）。
- **§6 端口/token 轮换**：所有端口/token 断言均从**当次** logcat entryUrl 取（ONB s3、ENG s1/s4），用例不硬编码端口。
- **深链协议映射**：PRD FR-ENTRY-1 口径「web/session/<id>」「web/settings」对应壳协议 `dshdroid://session/<id>`（DeepLink.kt:69 → WebView `?dsh=session/<id>`）与 `dshdroid://page/settings`（DeepLink.kt:70，page/<name> 开页面）；未知 host（`dshdroid://bogus/x`）解析失败按无深链处理、不外泄（DeepLink.kt:74、MainActivity.kt:608-611）。settings → SettingsActivity（MainActivity.kt:220）；permissions → PermissionActivity（PRD FR-PERM-4）。
- **插件目录**：node_modules 目录名含 scope（`@nanmicoder/dsh-agent-teams`、`@device1999/dsh-session-archive-delete`），用例用扁平键 `plugin_dsh_agent_teams_present` 等，由驱动展开 scope 前缀（文件头注释已注映射）。profile 路径口径：`files/engine-*/files/dsh-home/profiles/dsh-mobile/`（t65:105）。
- **首启（R7）**：ONB-FIRST-001 含 `pm_clear_then_launch`，真机首启方案需队长先向用户确认（R7）；layer=L5/device=[real]，emulator 变体如需另补（L3）。
- **范围说明**：FR-UI-3「逐项可操作」的逐区 tap 操作化（taps into 七区子页）未入本切片用例（深链可达+标题在位+可见性已覆盖），按阶段 3 per-FR 铺开补；本批用例断言全部结构化可机器检（R3），无字符串 expect。

## ④ 遗留 / 风险

- engine/diagnostics 深链的落Activity 未在代码里直接读到（SettingsActivity.kt:38 注释：经 MainActivity extra 跨页跳转），用例按「MainActivity 前台 + 对应页面可见」断言；若驱动实测落点不同，如实 FAIL 并按 R6 报差异（可能为真实发现，非用例错误）。
- mock 驱动只建模 settings 深链（QA-T2 冻结口径），本批真实用例在 mock 下断言会红——属预期，真实执行走 QA-T5 emulator / QA-T6 real 驱动。
