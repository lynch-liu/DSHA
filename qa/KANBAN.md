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
| QA-T5 ✅ emulator 驱动（L3/L4） | framework-engineer | `repo/qa/engine/src/drivers/emulator.mjs` + registry 注册 | QA-T2（引擎骨架）、QA-T4（spec 就位后联调） | ① adb 连接 emulator-5556（API35）；② L3 仪器用例（权限目录/深链解析）跑通；③ L4 WebView CDP 驱动：深链→设置页→截图非黑+WebView 非零高度（§6 像素面）；④ 产物落 reports/ | **已签收**（队长核验：驱动落盘+mock 回归 exit 0；冒烟报告 reports/t4-emu-smoke/ 如实 FAIL——模拟器未装 com.dsh.shell，am start 失败上抛 exit 1，s4 截图真实产出 160KB，R6 如实上报达标；CLI 新增 --serial） |
| QA-T4c 口径修订（队长裁决 D-QA-6） | spec-writer | `repo/qa/specs/ui/ui-settings-001.yml`、`repo/qa/specs/eng/eng-plugins-001.yml`（仅这两文件） | QA-T5（驱动口径已明） | ① ui-settings-001：`permission_summary_present` 更名为 `permission_zone_present`（index 页无 tvPermissionSummary，驱动按权限区条目在位测量，口径入注释）；② eng-plugins-001 s4：`api: plugins` 改两段式 `api: pluginInventory/list`（t65 §7/T69 §9.3/S-1 真实流量证据：POST /api/pluginInventory/list + client-request 信封）；③ 全量扫一遍 specs/ 的 api/rpc 参数统一两段式口径；④ plugin_count: 9 **保持不动**（PRD §5.2 口径，装机 FAIL=真实发现，走 M2/M3 报用户裁决）；⑤ audit-matrix --spec 通过 | 待分配 |
| QA-T5b RPC 两段式修复（驱动侧） | framework-engineer | `repo/qa/engine/src/drivers/emulator.mjs`（RPC 流部分） | QA-T4c（spec 两段式口径定稿） | ① RPC 流改两段式：POST /api/<service>/<method> + `{"type":"client-request","rpcId":"...","method":"<svc>/<method>","payload":{"args":{}}}` 信封（GET /api/* 回落静态层 404 是设计行为，t65 §7）；② 复跑 ui-settings-001 --device emulator --serial <serial> 验证（adb 多设备时必须显式 --serial，冒烟曾报 more than one device）；③ mock 回归 exit 0 | **已完成**：RPC 流两段式落地（POST /api/<svc>/<method> + client-request 信封，payload 恰为单个 args 平面；GET /api/* 不再探测）；parseForwardPort 兼容新版 platform-tools 纯端口回显；applyAction 兼容 `wait_for: engine_listening`；profile 路径改按 `files/engine-current` 指针解析（glob 在 run-as shell 不展开，旧口径曾测出假 0）。验证：信封单测 6/6、mock 回归 exit 0（t5b-mock-regress-final）、emulator 复跑 exit 1（com.dsh.shell 未装，如实 FAIL 属预期）、真机 RPC 信封流 PASS（GET /?token=→cookie→POST 两段式 200）、eng-plugins-001 真机 e2e s4/s5 RPC 通道 PASS（s2 FAIL=真实口径差异：目录名连字符 vs spec 下划线 + 实测 7≠9，spec 侧待修）。交接 notes/t5b-rpc-two-segment-handoff.md | **已签收（队长）**：只读真机探针属编写期验证（D-QA-7 澄清）；s2 FAIL 归因=D-QA-8 驱动映射 bug→QA-T5c，plugin_count 7≠9 属真实发现（M3 裁决项） |
| QA-T5c 插件键映射修复（驱动侧，D-QA-8） | framework-engineer | `repo/qa/engine/src/drivers/emulator.mjs`（插件树部分） | QA-T5b（s2 实测细节） | ① 统一映射规则：node_modules 目录名→断言键（去 @scope/ 前缀、连字符转下划线、前缀 plugin_、后缀 _present）；② plugin_count 按 manifest 插件数如实报告（实测 7 vs PRD 9=M3 裁决项，勿改 spec）；③ mock 回归 exit 0；④ 真机只读复跑 s2 确认 9 键逐一有 actual | **已完成**：dirNameToKey/keyToDirName（exported）统一映射落地；plugin_*_present 改在原始目录名 dirs 里查（scope 前缀 endsWith 展开），actual 恒布尔；KNOWN_PLUGINS 补齐 PRD 九插件缺项；plugin_count 注释标注 M3。验证：映射单测 5 组正反向 PASS、mock 回归 exit 0（t5c-mock-regress）、真机只读复跑 s2 10/10 有 actual（6 true + 3 false 如实报，含缺 dsh-session-archive-delete；plugin_count actual=7；s1 超时=引擎未 listening 环境态，与改动无关）。交接 notes/t5c-plugin-key-mapping-handoff.md |
| QA-T10 ✅ CI 工作流落地（PR 门禁 + 设备作业门控） | framework-engineer | `repo/.github/workflows/ci.yml`（新增）+ `repo/qa/engine/src/cli.mjs`（--reporter 最小扩展） | QA-T2/T1/T8、MAINTENANCE M5 | ① PR 触发门禁：audit-matrix 全量（孤儿/失效/断链+schema）+ mock 回归 + host-engine L1（只读，D-QA-7 兼容）；② 设备作业单独 job 默认 skip（workflow_dispatch + QA_DEVICE_JOBS=true 放行）；③ 工作流语法本地验证；④ 交接 notes/ | **已完成**：ci.yml 落盘（gate/emulator/real 三 job；runner 标签 self-hosted/windows/adb 约定入注释）；--reporter json\|html\|both 扩展（默认 both 兼容，非法值 exit 2）。验证：PyYAML 解析 OK（jobs/triggers 结构断言）、gate ① audit-matrix 全量 exit 0（0 孤儿+8/8 schema）、gate ② mock exit 0、gate ③ host-engine 如实 exit 1（s3/s5=D-QA-10 已知构建态，注释标注）；设备作业命令未执行（D-QA-7 挂起）。交接 notes/ci-workflow-handoff.md | **已签收（队长核验：映射函数落盘 emulator.mjs:35-39 + 交接笔记证据链完整）**：真机只读复跑 s2 9 键逐一有 actual（修复前 8 键 undefined→false），6 true+3 false 如实报；plugin_count=7 含 dsh-context；s1 超时=引擎未 listening 环境态。**真实发现细化**：真机缺 dsh-agent-teams、dsh-session-archive-delete、dsh-help-me-to-ask（比 D-QA-8 初判多缺 session-archive-delete）→ M3 裁决项并入 D-QA-9 |
| QA-T8 ✅ L1/engine 主机侧驱动 | framework-engineer | `repo/qa/engine/src/drivers/host-engine.mjs`（新增）+ registry 注册 | QA-T4b（spec 已写） | ① 实现 ONB-ASSETS-001 s1 action：`apk_source: build_apk_artifact` 解析（repo/android/build/ 下最新 shell*.apk 按 mtime，或 params.apk_path 覆盖）+ `list_entries: true`（ZIP 中央目录解析，零依赖）；② s2–s5 资产断言：engine.zip 在位+流式 sha256（STORED 条目直读）、libnode.so 双 ABI 在位+ELF e_machine（0x12 偏移 0xB7=aarch64/0x3E=x86-64）、libc++_shared.so、apk sha↔engine.zip sha 联动；③ 实跑 ONB-ASSETS-001（主机侧，不碰设备）全绿——注意 D-QA-7：解析 APK 只读不装；④ mock 回归 exit 0 | **已签收（队长核验 result.json；实跑如实 FAIL 2 步=构建侧真实发现 D-QA-10）**：host-engine.mjs 落盘（零依赖 ZIP 中央目录/流式 sha256/ELF 校验）+ cli.mjs 补直跑守卫（此前静默 exit 0）+ REPO_ROOT import.meta.url 锚定 + ELF 头 chunk 修复。实跑 reports/t8-host-e2e-final/：s1/s2/s4/s6 PASS（apk sha 35c5c924…，engine.zip 358154001 B sha c83b414f…）；s3 FAIL=x86_64/libnode.so e_machine=0xb7（AArch64 二进制装 x86_64 槽位，构建产物缺陷）；s5 FAIL=清单 apk-embed-22ada28d0f500f2b（repo/out/t27，12-23）≠ 当前 shell.apk（22:16 构建）后 apk-embed-manifest 未再生效（构建管线缺口）；mock 回归 exit 0。交接 notes/t8-host-engine-driver-handoff.md |
| QA-T6 ✅ 真机驱动（L5） | framework-engineer | `repo/qa/engine/src/drivers/real.mjs` + registry 注册 | QA-T5（复用 emulator 驱动基座） | ① OnePlus 7T Pro adb 连接；② 真机跑闭环切片用例集；③ 首启方案（pm clear 范围）**队长先向用户确认**（R7）；④ 产物落 reports/，矩阵 last_run 更新 | **已签收（验收②挂起）**：队长核验——real.mjs 落盘+R7 硬门控（pm clear 需 confirm_pm_clear=true 或 QA_ALLOW_PM_CLEAR=1，否则如实 FAIL 不动数据，已实测）；验收① PASSED：五步全执行产物齐（reports/t6-real-autoserial-final/，250KB 截图）；修 adb devices \r 锚点 bug + WiFi adb 重试。**验收②（pm clear 冷首启闭环）按 D-QA-7 用户指令挂起**，待用户通知恢复后以 params.confirm_pm_clear=true 重跑 |
| QA-T4b ✅ FR-ONB-2 资产用例补写 | spec-writer | `repo/qa/specs/onb/onb-assets-001.yml`（新增文件） | QA-T4（同组延续） | ① FR-ONB-2（内嵌 Node 运行时 + dsh 引擎，壳更新自带新出厂包）≥1 条用例：APK 内嵌 engine.zip + libnode.so 双 ABI 资产在位（L1/engine 主机侧解包校验）；② audit-matrix --spec 通过；③ 交接笔记列 id↔FR 映射供队长登记矩阵 | **已签收**（队长核验：ONB-ASSETS-001 schema 通过；D-QA-4 矩阵一次性登记执行完毕，audit-matrix exit=0 零孤儿零失效） |

## §3 进度记录（按阶段）

- **阶段 0 · 地基**（~2 天）：✅ **完成收口**（21:52）。QA-T1 ✅ schema+审计工具（队长核验签收）；QA-T2 ✅ 执行引擎+报告器（队长实跑四条退出码路径+产物核验签收）；QA-T3 ✅ 矩阵骨架（队长自核）。引擎 CLI `qa run` 可用，退出码契约 0/1/2 冻结。
- 阶段 1 · 闭环切片（~3 天）：🔄 spec ✅（T4/T4b/T4c）· 驱动 ✅（T5 emulator / T6 real，验收②挂起 D-QA-7）· QA-T5b ✅ RPC 两段式（真机信封流 PASS）· QA-T5c ✅ 插件键映射修复（真机只读复跑 s2：9 键逐一有 actual，6 true+3 false 如实报）· QA-T8 ✅ L1 主机侧驱动（构建侧真实发现 D-QA-10） · **设备验证整体挂起待用户放行（只读诊断除外）**
- 阶段 2 · PRD 完整度审计（~2 天）：✅ **完成收口**——QA-T7 报告落盘 `repo/qa/notes/prd-audit/`（prd-audit-report.md + fr-matrix.md）：66 FR 条目 = 实证完全覆盖 52 / 部分·代码级 8 / 实证偏差 3 / 缺失 3（PRD 自标 ❌ 无隐瞒）/ 登记项 4；偏差 D-1..D-5 与反向缺口 G-1..G-6 已列，**M3 裁决项报用户**（D-QA-9）
- 阶段 3 · 按 FR 组铺开：🔄 批次 1+2+3 完成——QA-T9 ✅（stage3-plan.md 11 组计划 + 首批 6 用例）；QA-T11 ✅ 批次 2（21 用例）；QA-T12 ✅ 批次 3（11 用例：auto 8 + compat 3，G-5 报 M3/G-6 随 D-2 裁决）；QA-T10 ✅（CI 工作流：gate 三门禁实测；设备作业默认 skip 待用户放行）。**队长改进**：gate ① 动态发现 qa/specs/**。**体系现状：64 条用例（specs/ 64 文件）/ 44+ FR 映射**，audit-matrix exit=0 零孤儿。遗留=self-hosted runner 注册（阶段 5，blocked 待用户）+ 批次 4 ✅ 已落盘；**M3 裁决 D-1..D-5 待用户**（醒后裁决清单）；QA-T13 ✅（UPGSIGN-001：fixtures 补齐 badsha/badsig/good/minshell + host-engine 门禁镜像实跑 exit 0——badsha→sha256_mismatch、badsig→signature_invalid、good 对照放行；附 UPGINDEP-001 exit 0）
- 阶段 4 · 防回归加固（~2 天）：🔄 QA-T14 ✅ 完成收口（framework-engineer：变异抽检工具 mutate-check.mjs + R12 审计工具 r12-audit.mjs + 报告器 R11 增强——run 模式变异 19 点全抓到通过率 100%，覆盖 L1×4/L2/L3/L4 共 6 条用例；R12 审计真机专属 6 条顶替 0、口径漂移 13 报队长；交接 notes/stage4-hardening-handoff.md）；**QA-T16 ✅ 模拟器全面验证（t19 收口）**：装机✅ 冷启动✅ 冒烟 UI-SET-001 exit 0；分层实跑 L1/L2 主机侧 10/15 绿（L3/L4 误按 emulator 跑的首批已纠正重跑），L3/L4 模拟器 1/42 绿（仅 UI-SET-001）——41 例红归因：驱动 action 参数缺口 ~40 种 + assert 键缺口 ~150 键（明细 reports/t19-emulator-L3L4/_gap.json）+ spec 侧 4 类问题（deep_link page 参数 App 不支持——DeepLink.kt 只按 host 解析；ENG-OTA/PTY/RUNTIME/UI-LANG 缺 s1 解包步；UI-WEB-001 activity 名缺包名；SHK-CARD-001 未就绪态模拟器不可复现）+ D-QA-10 构建侧 1 例。交接 notes/t16-emulator-verify-handoff.md；**QA-T17 ✅ 真机全面验证（t20 收口）**：pm clear 冷首启闭环（规范跑 reports/t20-onb-first-v4/：s2/s3/s4 PASS 引擎链路真机证据；**真实发现 R1**：冷启 listening 实测 85-200s 波动击穿 spec s1 timeout_ms=180s 预算——s1 步骤超时如实 FAIL（R6），引擎随后照常拉起，建议 timeout_ms→300 或引擎优化；**R2 构建侧扩展 D-QA-10②**：真机 files/engine-811013fbaa84ad08 无对应装配清单，repo/out 6 份清单均不匹配）；real-only 4 例（SHKADB/AUTOCHARGE/AUTOAGENT/UPGCOMPAT）红全部归因驱动 action 参数缺口（同 t19 类，如实留痕不硬磕）；SHK-CARD-001 真机 Shizuku 就绪（实测文案 "Shizuku is ready"，未就绪卡片正确缺席；未就绪分支待用户环境可停 Shizuku 时补验）；真机增量绿证据 UI-SET-001 真机 4/4 PASS exit 0（首跑因锁屏红，滑动解锁后全绿）。驱动侧修 3 处（real.mjs：清单路径锚定/sha16 目录口径/自适应冷启等待），mock 回归 exit 0。交接 notes/t17-realdevice-verify-handoff.md；**驱动补全（~190 项）+ spec 修订（4 类）任务待建卡**
- 阶段 5 · CI 集成 + MAINTENANCE.md（~2 天）：🔄 QA-T18 ✅（CI 工作流已落地 ci.yml；mock 全量词面评审完成——A mock 可跑 1 / B 部分 12 / C emulator 14 / D real 6 / E host-engine 7 / F JVM·桥 4，W-1..W-5 词面差异，gate ② 口径=现状正确+词面修补后可绿集；**CI runner 注册 blocked**：github.com 网络不可达 + 无 PAT——用户醒后按 notes/t18-ci-runner-and-mock-gap-handoff.md 六步清单执行）。**MAINTENANCE.md ✅ v1.0 交付（队长，23:32）**：`qa/docs/MAINTENANCE.md`——体系速览+铁律+新功能六步流+四分支决策树+spec 规范+驱动词面核对法+报告三件套+CI 门禁+防回归+12 条实测踩坑清单+维护节奏与角色分工；联动约定：规范看 MAINTENANCE、进度看 KANBAN、决策看 D-QA。

## §4 决策日志

- **D-QA-1**（2026-12-30，用户批准）：六阶段计划获批；范围=闭环切片优先、真机 OnePlus 7T Pro、LLM 全 mock、GitHub Actions self-hosted runner 挂本机真机（USB adb，无线 adb 备选）。
- **D-QA-2**（2026-12-30，用户要求）：建专用管理看板 `repo/qa/KANBAN.md`，所有代理开工必读；规章 R1–R12。
- **D-QA-3**（2026-12-30，用户要求）：测试体系维护迭代标准工作指南 `repo/qa/MAINTENANCE.md`（M1–M7 场景路由 + 用例生命周期 + 职责矩阵 + 评审节奏 + 版本管理），阶段 5 落仓并经一次真实 M1 场景演练验证。
- **D-QA-4**（2026-12-30，队长）：QA-T4 签收口径——① 矩阵登记待 QA-T4b（FR-ONB-2 资产用例）完成后一次性登记，登记后 audit-matrix 转绿（orphan_fr=0）；② EX-SET-001 矩阵条目删除（真实用例 UI-SET-001 替代），example 文件保留作 schema 冒烟样例；已知瑕疵：example-001.yml 的 `com.dsh.app` 包名与真机 `com.dsh.shell` 不符（schema 样例不落设备，不阻塞，标记备查）；③ engine/diagnostics 深链落点按「MainActivity 前台+页面可见」断言，实测不同按 R6 如实 FAIL（可能为真实发现）。
- **D-QA-5**（2026-12-30，队长）：MAINTENANCE.md 提前落仓（用户维护指南要求，不等阶段 5）——M1–M7 场景路由 + 用例生命周期 + 防回归门禁 + 职责矩阵 + 评审节奏 + 版本管理；阶段 1 验收时用一次真实 M1 场景演练验证指南可用性。
- **M3 裁决简报**：`notes/m3-ruling-brief.md`（v2，23:47）——D-1..D-5（PRD 偏差）+ D-QA-10①②（构建侧）+ R1（冷启超时）+ SHK-CARD 补验 + CI runner 注册，用户醒后一次性裁决。
- **M3 补充**（t20 收口，23:46 升级为真实发现）：**R1（产品侧）**：真机冷启 listening 实测 85-200s 波动，击穿 onb-first-001 s1 timeout_ms=180s 预算（引擎随后照常拉起，ShellActivity 5×45s=225s 重试窗口说明慢冷启在设计预期内）→ spec timeout_ms→300（QA-T21⑤）。**R2（构建侧，扩展 D-QA-10②）**：真机 engine-811013fbaa84ad08 在 repo/out 全部 6 份装配清单无匹配（t27=22ada28d…）——装机 APK 内嵌引擎无对应清单，构建管线缺口真机侧二次证实。**SHK-CARD-001 未就绪分支**：真机 Shizuku 实测就绪（API 13），未就绪分支需停 Shizuku server（用户环境态变更超写域），补验条件已记录。R1/R2 与 D-1..D-5 一并醒后裁决。
- **D-QA-13**（2026-12-30 23:50，队长，R9 矩阵域同步）：t22 报 compatguard-001 spec-矩阵有意分歧——矩阵 device [host-engine] → **["emulator","real"]**（spec 词面为 WebView 请求面，host-engine 不可跑，t19 基线红实证），title 去「零设备」。r12-audit 漂移 15→1→**0**（t22 复跑确认）。另：spec-schema.json device enum 补 host-engine/mock（CI gate① 依赖，test-architect 已扩展）。
- **D-QA-12**（2026-12-30，队长口径）：CI runner 注册 blocked（github.com 网络不可达+无 token，用户醒后执行 notes/t18-ci-runner-and-mock-gap-handoff.md 六步清单）；mock 词面差异 W-1..W-5 待修补（随驱动/spec 修订批处理）。
- **D-QA-11**（2026-12-30 23:05，用户指令，**解除 D-QA-7**）：用户睡眠约 7 小时、M4 开发暂停——授权设备验证全面恢复 + 满负荷排程。**t20 收口实证（23:46）**：pm clear 冷首启闭环（QA_ALLOW_PM_CLEAR=1 门控留痕）、UI-SET-001 真机 4/4 PASS、R1/R2 真实发现。后续 t23/t24/t22 满负荷推进。
- **D-QA-7**（2026-12-30，用户指令，**已被 D-QA-11 解除**）：~~pm clear 方案同意，但真机/模拟器实际验证整体延后~~——历史记录保留：曾因用户 M4 收尾开发挂起设备验证，只读诊断除外。
- **D-QA-8**（2026-12-30，队长裁决，源自 QA-T5b s2 FAIL 归因）：驱动插件目录键映射 bug——spec 注释已写明映射规则（去 @scope 前缀 + 连字符转下划线），驱动漏非 scope 名连字符转换，实测 7/9（漏 dsh-skin-market、billion-context）→ QA-T5c 修复（dirNameToKey/keyToDirName 统一映射，exported 可复用）。**真实发现（QA-T5c 真机只读复跑细化）**：真机 profile node_modules 实测 7 目录，spec 9 具名键命中 6——缺 dsh-agent-teams、dsh-session-archive-delete、dsh-help-me-to-ask，多出 dsh-context（不在 PRD 清单），与构建清单 8+4 一致、与 PRD §5.2 的 9 脱节——M3 裁决项并入 D-QA-9 报用户；真机 engine 目录 sha16=3d9ebfe2adb8aa83 ≠ t27 清单 22ada28d0f500f2b，历史安装态非冷启动构建。
- **D-QA-10**（2026-12-30，QA-T8 实跑真实发现，队长登记；**构建侧裁决项待用户**）：① **x86_64/libnode.so 装 AArch64 二进制**——实测 e_machine=0xb7（sha 43c228f9… 与 arm64 槽位字节相同），x86_64 槽位为 arm64 副本，构建产物缺陷（影响模拟器 x86_64 运行路径）；② **apk-embed-manifest 未再生效**——当前 shell.apk（22:16 构建，sha 35c5c924…）内 engine.zip sha16=c83b414f…，但清单仍指向 repo/out/t27（2026-12-23）apk-embed-22ada28d0f500f2b，构建管线装配清单未随新 APK 再生效。修构建后重跑 `qa run --spec specs/onb/onb-assets-001.yml --device host-engine` 可闭环。
- **D-QA-9**（2026-12-30，QA-T7 PRD 审计结论，队长登记；**M3 裁决项待用户**）：① **D-1 插件清单脱节证实 D-QA-6**——构建清单 generatedAt 2026-12-30T14:04:20Z = 8 插件+4 内置（缺 @nanmicoder/dsh-agent-teams、dsh-help-me-to-ask，多出 dsh-context，dshmarket 1.89.1→1.89.3，树 17,827 文件/138,979,343 B vs PRD 17,149/138,026,061）→ 用户裁决：更新 PRD §5.2 或修构建；② **D-2 PRD 描述陈旧**——FR-UI-3 实现为六组（t71 重做：LAN 移入 Shizuku 页 SettingsActivity.kt:541、自启移入权限页 :236、新增手机能力区 :33-34）→ 建议回写 PRD（成本低）；③ **D-3 FR-ENTRY-1 高估**——DeepLink.kt:68-74 仅 5 host（session/page/settings/share/open），permissions/engine/diagnostics/web 未实现、engine 走 Activity extra → 回写 PRD 或补实现；④ **D-4 FR-UI-5**——三语键数实测 383×3（PRD 写 311）→ 回写 PRD；⑤ **D-5 与 D-1 同源**。反向缺口 G-1..G-6（App 经验记忆 AppNotesStore+/app-notes、allow-version 豁免开关、LAN 回环中继、引擎更新检查节奏改版 EngineUpdateScheduler、Geofence 触发、手机能力五组开关区+磁贴状态刷新）→ 下版补登记 PRD。**QA-T12 补充（G-5 细化）**：FR-AUTO-1 需求文本四类触发器含「区域」，但表枚举只列 3 类——PRD 内部矛盾，用例按需求文本写 geofence expect，报 M3 下版统一；G-6 手机能力五组开关区+磁贴刷新 PRD 无登记，未写用例（勿自创），随 D-2 裁决处理。审计全程纯文档调研（D-QA-7），矩阵 JSON 未动（队长域）。
- **D-QA-6**（2026-12-30，队长裁决，源自 QA-T5 待裁决三项）：① **plugin_count 口径**：今日构建清单 `android/build/preinstalled-plugins.json` = 8 预装（dshmarket/dsh-skin-market/dsh-claude-style/@device1999/dsh-session-archive-delete/dsh-better-sidebar/billion-context/dsh-subagent-models/dsh-context）+ 4 内置，**与 PRD §5.2 的 9 插件清单脱节**（缺 dsh-agent-teams、dsh-help-me-to-ask，多出 dsh-context）→ spec 保持 PRD 口径不迁就构建物，装机 FAIL 即真实发现，报用户走 M3 裁决（更新 PRD 或修构建）；② permission_summary_present → permission_zone_present（可测量口径）；③ RPC 端点两段式 `<service>/<method>` + client-request 信封（t65 §7 推翻结论 + S-1 真实 WebView 流量 + TriggerHub.kt:466 实证），单段 POST /api/plugins 必然 404。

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
