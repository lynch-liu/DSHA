# DSH CI 测试体系 · 维护迭代标准工作指南

> 版本：v1.0（2026-12-30，队长起草，随体系演进修订）
> 适用：本仓库 `repo/qa/` 测试体系（PRD 驱动分层测试 + 截图证据 + 防回归门禁 + 管理看板）
> 读者：维护本体系的任何人（队长 / test-architect / framework-engineer / spec-writer / 未来的新成员 / AI agent）

---

## 1. 体系速览

```
docs/PRD-*.md  ──拆解──▶  FR-xxx（功能需求条目）
                            │  登记 matrix/prd-traceability.json
                            ▼
                     qa/specs/<组>/<id>.yml   （用例 spec，schema 见 tools/spec-schema.json）
                            │  引擎 qa/engine/ 按 layer(L0-L5) × surface × device 分派驱动
                            ▼
        drivers: mock（词面对照）· host-engine（主机侧）· emulator（adb+CDP）· real（真机 L5）
                            │
                            ▼
        reports/<run>/ 三件套：result.json + report.html + shots/*.png（证据链）
                            │
                            ▼
        CI（.github/workflows/qa.yml）：gate① spec 完整性 · gate② mock 全量 · gate③ 追溯矩阵
        设备作业（emulator/real）默认 skip，runner 注册后按 vars 开启
```

**铁律（违反即返工）**
- R6 如实 FAIL：断言不过就 FAIL，绝不为绿改断言迁就实现。
- R9 矩阵唯一权威：spec 与矩阵不一致以矩阵为准，spec 侧改。
- R10 设备触碰留痕：pm clear / 装机 / UI 流执行前在 KANBAN 记录（confirm 参数留痕）。
- R12 真机优先：真机结论 > 模拟器结论 > 主机结论。
- 只提交 `qa/` 路径；仓库其余目录（android/、engine/、docs/PRD 等）属应用代码域，QA 只登记不代改。

---

## 2. 新功能上线：标准六步（PRD 更新 → 测试跟进）

1. **PRD 拆解**：新功能进 `docs/PRD-*.md`，拆出 `FR-<组>-<n>` 条目（编号连续、不复用已删号）。
2. **矩阵登记**：`matrix/prd-traceability.json` 的 `frs` 加条目（title/cases/status），跑 `audit-matrix.mjs` 确认无 orphan_fr。
3. **spec 编写**（spec-writer）：按 §3 规范写 spec，落 `qa/specs/<组>/`，`audit-matrix.mjs --spec <file>` 必须 exit 0。
4. **驱动核对**（framework-engineer）：spec 里每个 action 参数形状 / assert 键，核对驱动是否已实现（词面核对法见 §5）；缺则补驱动或修 spec，二选一要留痕。
5. **首跑**：按 layer 选设备——L1 host-engine（零设备）→ L3 emulator → L5 real。产物落 `reports/`，FAIL 归因三分支（spec 错 / 驱动缺 / 应用真缺陷）。
6. **CI 接入**：mock 可跑的进 gate②；设备类进 workflow 设备作业段；矩阵 last_run 更新。

**验收**：新 FR 有 spec、spec 有实跑证据、矩阵三向一致、CI 门禁覆盖。

---

## 3. spec 编写规范（schema + 实测教训）

- schema：`qa/tools/spec-schema.json`（layer L0-L5 / surface 五值 / steps action·assert·shot 枚举 + 按类型必填字段）；写前先读 schema，写后 `--spec` 校验。
- id 命名：`<组缩写>-<序号>`，全库唯一；fr 数组引用矩阵中的 FR号。
- **layer/device 选择**（按词面来源定，兼容矩阵漂移先修矩阵）：
  - 主机 CLI 输出 → L1 `device: [host-engine]`；
  - WebView DOM/CDP → L3 `device: [emulator, real]`；
  - 原生 UI / Shizuku / 通知 / 电池策略 → L4 `device: [emulator, real]`；
  - 真机专有条目（Shizuku 未就绪态、真机电池档位、真 ADB 通道）→ L5 `device: [real]`。
- **deep_link 教训**：应用 DeepLink.kt 只按 host 解析，`?page=` 参数**不被支持**（冷启热发均落顶层设置页）——spec 按 host 锚定 expect，勿写 page 参数步。
- **包名教训**：应用包名以 `android/AndroidManifest.xml` 的 `package` 为准（当前 `com.dsh.shell`，曾漂移为 com.dsh.app）；activity 名引用必须带包名。
- 截图：关键步骤带 `shot`，截图是证据链的硬要求（HTML 报告内嵌 PNG）。
- 时间窗：引擎启动类断言给足超时（冷首启 180s+），避免时序假 FAIL。

---

## 4. 发现新测试项目：四分支决策树

| 发现场景 | 分支 | 动作 |
|---|---|---|
| 新功能/新行为，无 FR | ① 新 FR | PRD 补条目 → §2 六步 |
| 现有 FR 的新面（新入口/新错误码/新权限） | ② 扩 spec | 现有 spec 加 steps 或新 spec 挂同 FR，矩阵 cases 追加 |
| 构建/交付侧问题（ELF 混装、manifest 缺件、插件数不符） | ③ 构建侧登记 | 记 KANBAN M3/M4 + D-QA 决策，报队长→用户；QA 不代改构建 |
| 环境不可复现（模拟器无 Shizuku 真实未就绪态等） | ④ real-only 标注 | spec device 收窄为 [real]，注释原因，不删用例 |

每分支结束都必须：矩阵三向一致 + audit-matrix exit=0。

---

## 5. 驱动维护（词面核对法）

- **词面核对**：对每个 spec 的 action/assert 键，跑 `node engine/probe-nodes.mjs`（dump 探针）或直接 `node cli.mjs run <spec> --device <d>`，看 `result.json` 里 `applied: false` / actual=null 的项——那就是驱动缺口清单（t19 实测一次挖出 ~190 项：action 参数形状 ~40 种 + assert 键 ~150 个）。
- **action 参数形状**：驱动 `applyAction(params)` 按参数形状派发；新形状（trigger/form_action/shell_entry/display_mode/pickers/gestures/overlay 等）逐个实现并在交接笔记留清单。
- **assert 键**：驱动 `evaluateAssert` 收录键名；新键先核词面真实存在（probe-nodes dump），再实现。
- **RPC 口径**：两段式——GET `/?token=`→Set-Cookie→带 Cookie POST `/api/<svc>/<method>`，信封 `{"type":"client-request","rpcId":...,"method":"<svc>/<method>","payload":{"args":{}}}`；GET /api/* 回落静态层 404 是设计行为。
- **插件目录键映射**：node_modules 目录名→断言键：去 @scope/ 前缀 + 连字符转下划线 + `plugin_` 前缀 + `_present` 后缀（dsh-skin-market→plugin_dsh_skin_market_present）。
- 驱动改动后必跑 mock 回归（example-001）exit 0 再交接。

---

## 6. 报告与证据

- 三件套：`result.json`（断言 actual/expect/ok 明细）+ `report.html`（内嵌截图）+ `shots/*.png`；txt sidecar 用于纯文本断言。
- run 目录：`reports/<批次>/<case-id>/`，批次名按任务（t19-emulator-L3L4 等），`_runlog.txt` 记命令与退出码。
- FAIL 报告必须带归因三分支结论（spec 错/驱动缺/应用真缺陷），真缺陷登记报队长。

---

## 7. CI 与门禁

- gate① spec 完整性：动态发现 `qa/specs/**` + schema 校验（目录分组后按文件名匹配，勿用整路径）。
- gate② mock 全量词面：当前仅 example-001 可跑；词面修补（mock-gap-report.md W-1..W-5：包名、权限面、设备键来源）完成后 B 类用例纳入绿集。
- gate③ 追溯矩阵：orphan_fr / orphan_case / broken_ref 零容忍。
- 设备作业：`workflow_dispatch` + vars（QA_DEVICE_JOBS / QA_EMULATOR_SERIAL / QA_REAL_SERIAL）门控；runner 已注册（github.com/lynch-liu/DSHA，`C:\actions-runner`，标签 self-hosted/windows/x64/adb；2026-12-31 t30 在线验收）。**仓库变量创建坑**：`PUT .../actions/variables/{name}` 是更新端点（变量不存在回 404），**创建必须 POST 集合端点** `POST .../actions/variables`（body name+value → 201）；runner 服务安装新版无 svc.cmd，分离进程 `run.cmd` 运行即可（重启失活，需持久化时 `RunnerService.exe install`）。
- 日常本地跑：`node qa/engine/src/cli.mjs run <spec> --device <mock|host-engine|emulator|real> --serial <serial>`。

---

## 8. 防回归

- **变异抽检**：`qa/tools/mutate-check.mjs`——改坏断言/spec 看门禁是否报警（报警=门禁有效）。
- **R11/R12 审计**：`audit-matrix.mjs` 全量跑（矩阵三向）+ `r12-audit.mjs`（spec↔矩阵漂移）；CI gate③ 与本地双跑。
- **quarantine 流程**：用例暂不可用（环境/构建阻塞）→ 矩阵 status=quarantined + 原因注释，CI 不计红；恢复后改回 active 并补跑。
- **回归节奏**：每次应用发版（shell.apk/engine.zip 更新）→ 全量 L1/L2 + 冒烟 L3（UI-SET-001）→ 真机抽 L5；PR 合并前 gate 全绿。

---

## 9. 实测踩坑清单（本体系血泪史，维护时先查这里）

| 坑 | 事实 | 规避 |
|---|---|---|
| RPC 单段端点 | GET /api/* 回落静态层 404；真接口是两段式 POST | §5 RPC 口径 |
| deep_link page 参数 | App 不支持，冷启热发均落顶层设置页 | §3 |
| 包名漂移 | com.dsh.app ≠ com.dsh.shell，全批红 | 以 AndroidManifest 为准 |
| 插件键连字符 | 目录名连字符 vs spec 下划线，7/9 假红 | §5 映射规则 |
| x86_64 ELF 混装 | x86_64 槽位装 AArch64 二进制（构建侧 D-QA-10） | 构建侧登记，别在 QA 侧"修" |
| apk-embed-manifest 缺件 | 当前 APK 无清单文件，构建管线缺口 | 同上 |
| 插件数 7≠9 | 构建清单 8+4 vs PRD 9（preinstalled-plugins.json） | M3 裁决项 |
| pm clear 节奏 | 用户开发中执行会毁其环境 | D-QA-7/11：先问再清 |
| adb 多设备 | more than one device 报错 | --serial 显式指定 |
| run-as glob | shell 不展开 glob，glob 口径测出假 0 | 按 engine-current 指针解析 |
| 断言时序 | 引擎冷启 >240s 会假 FAIL | §3 时间窗 |
| 模拟器无 Shizuku 真实未就绪态 | adb 通道恒就绪 | real-only 标注 |

---

## 10. 维护节奏与角色

- **每次 PR**：gate①②③ 全绿；spec 变更同步矩阵。
- **每周**：audit-matrix + r12-audit 全量；reports 归档核查（三件套齐全）。
- **每月**：mutate-check 变异抽检；mock 词面修补进度复盘；KANBAN 阶段状态刷新。
- **每版本（发版）**：全量回归（§8 节奏）+ 真机 L5 抽测 + 维护指南本文件复盘修订。
- **角色**：队长（裁决/签收/提交 git）· test-architect（schema/审计/CI 评审）· framework-engineer（引擎/驱动/CI 工作流）· spec-writer（spec/矩阵登记）；交接笔记 `qa/notes/` 是知识主载体，新任务开工先读相关交接笔记。

---

## 11. 与 KANBAN 的联动

本指南是**静态规范**；动态进度（阶段状态/决策记录/任务卡/验收标准）以 `qa/KANBAN.md` 为准。两者冲突时：规范看本文件，进度看 KANBAN，决策看 D-QA 记录。
