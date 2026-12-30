# DSHA 测试体系建设看板（QA-KANBAN）

> 更新时间：2026-12-30 21:40 · 维护人：lead · **测试体系建设唯一事实源**（开发看板 `docs/KANBAN.md` 管功能开发；本板管测试体系建设）
> v1：**CI 测试体系建设开工**（用户 2026-12-30 批准六阶段计划 + 管理看板 + 维护指南要求）。阶段 0 地基任务卡已拆分（QA-T1 schema / QA-T2 引擎 / QA-T3 矩阵骨架），写域互斥。
> 设备：d25353bb（**真机** OnePlus 7T Pro / Android 12 / API 31 / arm64）· 模拟器 `emulator-5556`（API35 / x86_64）· CI runner = 本机 self-hosted（方案 B 活树，阶段 5 注册）
> 体系文档：用例 `repo/qa/specs/`（声明式 YAML）· 矩阵 `repo/qa/matrix/prd-traceability.json`（唯一事实源）· 维护指南 `repo/qa/MAINTENANCE.md`（已落仓，D-QA-5）· 报告归档 `repo/qa/reports/`

## §0 阅读协议（所有代理开工第一动作，缺一不可）

1. 读本板全文：§1 规章 + §2 自己的任务卡（写域/依赖/验收）+ §3 进度 + §4 决策日志。
2. 读 PRD `repo/docs/PRD-DSH-WebUI-Android-v2.md` 相关 FR 组（只读相关节，不通读全仓）。
3. 禁止凭聊天记忆行动；交接一律走 `repo/qa/notes/` 文件。
4. 开工时在 §2 自己任务卡「备注」列写开工记录（时间 + 计划）；结束时更新状态行。

## §1 规章制度（R 编号，代理不得自行修改；变更走 §5）

- **R1 用例是数据**：用例只写 `qa/specs/*.yml`（声明式），新增用例零代码；判定一律走执行引擎，禁止在用例文件里内嵌脚本逻辑。
- **R2 无修复不合并**：bug 修复类 PR 必附回归用例并链接原证据（t-id/截图）；CI 校验该 PR 的 diff 含 `qa/specs/` 变更。
- **R3 截图是证据不是判定**：判定永远走机器可检断言（DOM 状态/API 响应/getprop/logcat 模式）；截图供人审，不作为 PASS 依据。
- **R4 上下文经济**：一个工作包一个新子代理；**无关工作不复用旧代理**；完成即关闭换新。
- **R5 交接走文件**：`repo/qa/notes/`；子代理 prompt 自包含（引文件路径，不引会话历史）。
- **R6 诚实报告**：SKIP/blocked/quarantined 如实标注；设备忙 = SKIP 不是 FAIL；绝不粉饰。
- **R7 真机纪律**：`pm clear`/危险操作前队长向用户确认；只动测试包名与设备私有路径；禁写宿主 `C:\Users\ishan\.dsh` 与用户主目录。
- **R8 flaky 隔离**：连续 3 次失败且人工确认非产品 bug → quarantine（spec 标 `quarantined: true`，报告如实显示「隔离中」）；不静默删除，修复 SLA 登记本板。
- **R9 矩阵唯一事实源**：FR↔用例映射只在 `qa/matrix/prd-traceability.json`；映射变更必须登记 §4 决策日志。
- **R10 写域互斥**：任务卡列写域；子代理只写自己域内文件；跨域需求报队长串行处理（沿用 m01167 纪律：成员不得自行 build/装机/git 提交，副作用统一队长）。
- **R11 决策记录**：队长决策（含用户拍板）入 §4，带日期与依据。
- **R12 维护走指南**：体系演进（新功能/新测试项目/PRD 更新/bug 修复/flaky/升级/体系自身变更）一律按 `qa/MAINTENANCE.md` 场景路由表（M1–M7）执行；指南未覆盖的场景，先补指南再动工。

## §2 工作看板（列：待分配 → 进行中 → 待验收 → 已签收）

| 任务 | 负责人 | 写域（互斥） | 依赖 | 验收标准 | 状态 | 备注 |
|---|---|---|---|---|---|---|
| QA-T1 spec schema + 审计工具骨架 | test-architect | `repo/qa/tools/`（`spec-schema.json`、`audit-matrix.mjs`）+ `repo/qa/specs/example/`（示例用例） | 无 | ① JSON Schema 覆盖 layer(L0–L5)/surface(webview/native/engine/bridge/device)/steps(action·assert·shot) 枚举与必填校验；② `audit-matrix.mjs` 读矩阵 JSON 报三类问题（孤儿 FR/孤儿用例/失效引用），对当前骨架输出明确结论；③ 示例用例 `example-001.yml` 通过 schema 校验 | **已签收**（队长核验：schema 枚举/必填/additionalProperties 齐全，审计 exit=1 如实报 4 孤儿 FR=骨架预期，example-001 与矩阵双向引用一致） | 21:43 开工（读板+PRD FR 组+骨架核对）；21:45 完成：schema/audit/示例用例落盘，矩阵审计结论 orphan_fr=4（阶段 0 预期）/orphan_case=0/broken_ref=0，示例用例 schema 通过；交接 notes/t1-spec-schema-handoff.md |
| QA-T2 ✅ 执行引擎 + 报告器 | framework-engineer | `repo/qa/engine/`（Node CLI `qa run` + mock 驱动 + JSON/HTML 报告器） | QA-T1（schema 冻结） | ① `qa run --spec <示例用例> --device mock` 端到端跑通；② 产出 `result.json`（用例×步骤×断言）+ `report.html`（步骤回放）+ `shots/*.png`（mock 驱动占位截图）；③ 退出码：全绿 0 / 有 FAIL 1 / 纯 SKIP 不算失败 | **已签收**（队长实跑四条路径：全绿 exit=0（4/4 步、5/5 断言）· `--mock-fail s3` exit=1 · 纯 SKIP exit=0 · 未知设备 exit=2；产物 result.json/report.html/PNG 签名核验在库。注：`--mock-skip` 需重复传参 `--mock-skip s1 --mock-skip s2 …`，README 已载） | 21:45 开工（读板+PRD FR-UI-3+QA-T1 交接冻结口径）；21:50 完成：engine/ 落盘（CLI+mock 驱动+JSON/HTML 报告器+零依赖 PNG 编码器），示例用例端到端全绿 exit 0（产物 reports/20261230-214953-fj1be4/），FAIL exit 1 / 纯 SKIP exit 0 / 结构错误 exit 2 均验证，PNG 320×480 完整性校验通过；交接 notes/t2-engine-handoff.md |
| QA-T3 ✅ 追溯矩阵骨架（队长自持） | lead | `repo/qa/matrix/prd-traceability.json` | QA-T1（字段对齐） | 矩阵含 specs/frs 两表 + 首批 FR 条目（FR-ONB-1、FR-UI-1、FR-UI-3、FR-ENTRY-1、FR-ENG-2），audit-matrix 通过 | **已签收**（队长自核：骨架与 schema 字段对齐；audit-matrix 如实报 orphan_fr=4——此 4 条即阶段 1 闭环切片用例，阶段 1 补完后审计转绿；零孤儿终判据见成功判据 1） |

并行规则：写域互斥；设备验证串行（同一模拟器单写者）；schema 冻结前 T2 不动 spec 解析层。

**阶段 1 · 闭环切片**（用户批准范围优先：FR-ONB-1/2、FR-UI-1、FR-UI-3、FR-ENTRY-1、FR-ENG-2）

| 任务 | 负责人 | 写域（互斥） | 依赖 | 验收标准 | 状态 |
|---|---|---|---|---|---|
| QA-T4 ✅ 闭环切片 spec 编写 | spec-writer | `repo/qa/specs/onb/`、`ui/`、`entry/`、`eng/`（5 FR 真实用例，替换 example 占位） | QA-T1（schema 冻结） | ① 5 个 FR 各 ≥1 条用例，id 对齐矩阵待补条目；② 用例走 schema 校验（audit-matrix --spec）；③ 断言全部结构化可机器检（R3），沿用 §6 口径（像素面/RPC 鉴权/端口轮换） | **已签收**（队长实跑 6/6 schema 通过；onb-first-001 抽查达标：结构化断言+端口 token 从当次 entryUrl 取+R7 标注；交接笔记含 id↔FR 映射与包名证据 com.dsh.shell） |
| QA-T5 emulator 驱动（L3/L4） | framework-engineer | `repo/qa/engine/src/drivers/emulator.mjs` + registry 注册 | QA-T2（引擎骨架）、QA-T4（spec 就位后联调） | ① adb 连接 emulator-5556（API35）；② L3 仪器用例（权限目录/深链解析）跑通；③ L4 WebView CDP 驱动：深链→设置页→截图非黑+WebView 非零高度（§6 像素面）；④ 产物落 reports/ | 待分配 |
| QA-T6 真机驱动（L5） | framework-engineer | `repo/qa/engine/src/drivers/real.mjs` + registry 注册 | QA-T5（复用 emulator 驱动基座） | ① OnePlus 7T Pro adb 连接；② 真机跑闭环切片用例集；③ 首启方案（pm clear 范围）**队长先向用户确认**（R7）；④ 产物落 reports/，矩阵 last_run 更新 | 待分配（真机首启需用户确认 R7） |
| QA-T4b ✅ FR-ONB-2 资产用例补写 | spec-writer | `repo/qa/specs/onb/onb-assets-001.yml`（新增文件） | QA-T4（同组延续） | ① FR-ONB-2（内嵌 Node 运行时 + dsh 引擎，壳更新自带新出厂包）≥1 条用例：APK 内嵌 engine.zip + libnode.so 双 ABI 资产在位（L1/engine 主机侧解包校验）；② audit-matrix --spec 通过；③ 交接笔记列 id↔FR 映射供队长登记矩阵 | **已签收**（队长核验：ONB-ASSETS-001 schema 通过；D-QA-4 矩阵一次性登记执行完毕，audit-matrix exit=0 零孤儿零失效） |

## §3 进度记录（按阶段）

- **阶段 0 · 地基**（~2 天）：✅ **完成收口**（21:52）。QA-T1 ✅ schema+审计工具（队长核验签收）；QA-T2 ✅ 执行引擎+报告器（队长实跑四条退出码路径+产物核验签收）；QA-T3 ✅ 矩阵骨架（队长自核）。引擎 CLI `qa run` 可用，退出码契约 0/1/2 冻结。
- 阶段 1 · 闭环切片（~3 天）：🔄 开工（QA-T4 ✅ / QA-T4b ✅ / QA-T5 emulator 驱动进行中 framework-engineer / QA-T6 真机驱动排队，真机首启 pm clear 待用户确认 R7）
- 阶段 2 · PRD 完整度审计（~2 天）：未开始
- 阶段 3 · 按 FR 组铺开（spec-writers×6 并行）：未开始
- 阶段 4 · 防回归加固（~2 天）：未开始
- 阶段 5 · CI 集成 + MAINTENANCE.md（~2 天）：未开始

## §4 决策日志

- **D-QA-1**（2026-12-30，用户批准）：六阶段计划获批；范围=闭环切片优先、真机 OnePlus 7T Pro、LLM 全 mock、GitHub Actions self-hosted runner 挂本机真机（USB adb，无线 adb 备选）。
- **D-QA-2**（2026-12-30，用户要求）：建专用管理看板 `repo/qa/KANBAN.md`，所有代理开工必读；规章 R1–R12。
- **D-QA-3**（2026-12-30，用户要求）：测试体系维护迭代标准工作指南 `repo/qa/MAINTENANCE.md`（M1–M7 场景路由 + 用例生命周期 + 职责矩阵 + 评审节奏 + 版本管理），阶段 5 落仓并经一次真实 M1 场景演练验证。
- **D-QA-4**（2026-12-30，队长）：QA-T4 签收口径——① 矩阵登记待 QA-T4b（FR-ONB-2 资产用例）完成后一次性登记，登记后 audit-matrix 转绿（orphan_fr=0）；② EX-SET-001 矩阵条目删除（真实用例 UI-SET-001 替代），example 文件保留作 schema 冒烟样例；已知瑕疵：example-001.yml 的 `com.dsh.app` 包名与真机 `com.dsh.shell` 不符（schema 样例不落设备，不阻塞，标记备查）；③ engine/diagnostics 深链落点按「MainActivity 前台+页面可见」断言，实测不同按 R6 如实 FAIL（可能为真实发现）。
- **D-QA-5**（2026-12-30，队长）：MAINTENANCE.md 提前落仓（用户维护指南要求，不等阶段 5）——M1–M7 场景路由 + 用例生命周期 + 防回归门禁 + 职责矩阵 + 评审节奏 + 版本管理；阶段 1 验收时用一次真实 M1 场景演练验证指南可用性。

## §5 变更流程

- 代理只改自己任务卡的状态与备注行；结构性移动（分配/验收/签收）由队长统一执行。
- 规章 R 变更：队长提议 → 用户确认 → 升版本号。
- 阶段验收：队长按验收标准核验 → 通过则移「已签收」并更新 §3 → git 提交（队长统一）。

## §6 沿用口径（从 `docs/KANBAN.md` 继承，测试必须遵守）

- **像素面验收**：任何「UI 可用/真机 PASS」判定必须含**截屏非黑** + WebView **非零高度**；console 0 错误与 RPC ok:true 只证明后端。
- **RPC 鉴权**：`GET /?token=` → set-cookie → 带 Cookie `POST /api/<method>`；`/api` 是 POST-only，GET 404 属设计行为，不得作为挂载缺失证据。
- **端口/token 轮换**：设备引擎每次启动 `--port 0` 随机端口；复测必须从当次 logcat entryUrl 取端口与 token。
- **tap 坐标**：预览图与设备分辨率有缩放差，须先扫像素取 bbox 再 tap；uiautomator 默认只见壳层节点。
- **16KB 页边界**：arm64 真机 16KB 加载未测，不得读作已了结。
