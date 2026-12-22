# M1 就绪度简报（Alpha Readiness）

> **评估**：docs3 · 团队 dsh-mobile-m2 · 任务 t4 · 2026-12-23（Asia/Shanghai，第二波收口中）
> **评估基线**：本文件定稿时 `repo` HEAD = `78dc4da`；需求基线 = `knowledge-base/plan.html` §5 M1 与 `docs/PRD-DSH-WebUI-Android.md` v0.9。
> **口径声明**：只把仓库内可复核的证据、或证据文件里已落下原始输出的测值写成「已实测」；计划/PRD 里的数字一律是**目标或估算**，不当作实测。本文件是就绪度评估与决策请求，**不是决策记录，不替用户/负责人拍板，不填任何未实测数值**。
> **快照说明**：t1（EMU-1 收口，native1）与 t3（T102-PREP，ledger3）在本文件定稿时仍在进行、结果尚未落仓；t2（T001-X64）按依赖阻塞。后文凡涉及这三卡，均指 `78dc4da` 时点的仓库与任务状态；落仓后以对应证据与 commit 为准。

---

## 0. 一页结论

- **M1 目标（plan §5）**：最小可用内核，对应 PRD **G1 / G2 / G3 / G6 → alpha**；§5 M1 出口原文为「**14 条工具真机跑通；`capability/list` 快照测试通过**」，§11 里程碑摘要为「**alpha 内部包，10 条主流程通过**」。
- **已具备的只是 M0 底座 + 一台构建机上的主机侧产物**：
  - M0 六卡 **T001 / S-1a / T002 / PATCH-1 / T302 前置 / T114**，外加 **S-3-PREP**（纯静态推导，零实测）——逐项见 §2。
  - 第二波已落仓的 **T101-PREP**（`c343ef9`）：bundle/profile 草案 + 主机侧 `--dump-config` 35/35 校验——只证明主机上 profile 组合语义正确，**PREP ≠ T101，非安卓实测**。
- **总体判定：🔴 M1 未就绪，尚不能进入出口验收。**
  1. **唯一硬缺口 R4：没有 ≥1 台 arm64 安卓真机**（§5）。「真机跑通」、G1 的 30 秒首启对话、G3 的逐项截图与国产 ROM 体检都拿不到证据。
  2. **M1 主体实现尚未开工**：`repo/android/` 只有占位 `README.md`，仓库内没有 Kotlin 壳、WebView 壳、能力桥、权限页实现，也**没有任何 APK 产物**；T101 真机验收、T102 正式出包、T103–T113、T115 均未完成。这是工作量/投入缺口，不是外部阻塞。
  3. **两项决策未定**：D-3 ⏳ 待拍板（卡 T102 最终包形态、T103/T110 首启流程与 S-6 变体）；D-4 待 S-1 Chromium 数据（卡 minSdk 定稿与兼容矩阵）。D-5/D-6/D-7 不在 M1 关键路径，见 §6。
- **模拟器路线不关闭 R4**：截至本快照，EMU-1 仍只有「条件性结论」，冷启动 `sys.boot_completed`／耗时／adb 可见性／GPU 渲染**均未实测**；t1 正在重建运行环境并做非沙箱冷启动实测，**未落仓前不判 Go**。即便 t1 Go，x86_64 模拟器也只能承担 S-1-EMU（前端静态冒烟/主链路/窄屏，喂 D-4）与 S-2-EMU（需 t2 T001-X64 第二 ABI，属模拟器口径）；arm64 运行期、国产 ROM 保活、多档位体积内存仍必须 arm64 真机。
- **现在要用户/负责人看的是 §6 决策请求表**：D-3 近期需方向（正式记录按 plan 时点），D-4 等 S-1 实测出来立即定；本文不代拍板，也不给 P0/P1 排期改动下结论。

---

## 1. 评估基线

| 维度 | 内容 |
|---|---|
| 进度基线 | plan.html §5「M1 · 最小可用内核（对应 PRD G1/G2/G3/G6 → alpha）」任务表（T101–T115、依赖、估时）与 §11 里程碑摘要 |
| 验收基线 | PRD §2.1 产品目标 G1/G2/G3/G6 及判据；§6.3 设备能力工具表；§6.5 权限页 FR-PERM-*；§6.7 设置 FR-SET-*；FR-CAP-1..6；FR-ONB-1/2 |
| 仓库快照 | `repo@78dc4da`（M0 产物 + 第二波 T101-PREP `c343ef9` + vendored 源补录 `78dc4da`） |
| 可复核入口 | `repo/spike/evidence/`（T001、S-1a、T101-prep、EMU-1、S-3-prep 等）；`repo/js/ledger/reports/`；`repo/engine/README.md`、`repo/engine/dist-payload-plan.md`；`repo/docs/SECURITY.md`、`ARCHITECTURE.md`；`repo/spike/README.md`（状态速览） |
| 非证据 | plan/PRD 的估时、阈值、目标值；看板文字；未落仓的口头进展。它们可用于「目标是这么写的」，不能写成「已达成」 |

---

## 2. M0 已完成六卡 + S-3-PREP（已具备什么、边界在哪）

### 2.1 M0 六卡

| 卡片 | 已交付、可复核的事实 | 边界（未证明什么） | 证据 |
|---|---|---|---|
| **T001** libnode 自建产物线（`31df64c`） | 路线 A 交叉编译跑通未切 B。`engine/prebuilts/arm64-v8a/libnode.so` 实测在位：**138,701,472 字节**，sha256 `0cde2414d82e53822e93db7ed3f48f81797a4ae80d2039479294a786dd30519c`（本次独立复算一致）；ELF64 AArch64，NDK r30 clang 21.0.0，API 26，Node v24.22.3。92 个公有头 + `SHA256SUMS.json`。hello-addon.so（7,056 字节）交叉编译通过，4 个 N-API 导入符号全部命中 libnode.so 导出表（`missing=0`）。`engine/build-libnode.sh` 一条命令零人工步骤可复现 | **构建机侧**编译/链接/导出表对齐；**设备 dlopen 与运行期全部未测**，归 S-1/S-2 设备侧用例。产物在 `engine/prebuilts/`（gitignore，未入库）——路径与哈希以构建机磁盘和 evidence 为准 | `engine/README.md`、`spike/evidence/T001/README.md`、看板 T001 行 |
| **S-1a** 前端 dist 构建 | 上游前端构建成功：原始 **20 个文件、4,027,494 B**（S-1a 实测）；6 个引用资源全部在 dist 内解析；记录在 `spike/evidence/S-1a/build.md`、`dist-manifest.txt` | 只是「前端能构建出来」。发布载荷筛选后的参考值（14 文件 857,748 B，参考 `dist-sha8=287aa4e5`，见 `engine/dist-payload-plan.md` §5）**以 CI 构建为准、不是 engine.zip/APK 实测**。WebView/Chromium 能否加载运行未测（S-1 未执行） | `spike/evidence/S-1a/build.md`、`spike/evidence/S-1a/dist-manifest.txt` |
| **T002** 0.3 迁移台账 | 83 条指南全判定（needs-work 37 / not-applicable 34 / adopted 11 / blocked 1）；4 条补丁（04/05/13/19）重锚判定落地；台账 PASS（stable 引擎包发布前置） | 台账/离线判定结论，不是安卓运行期验证 | `js/ledger/dsh-ledger.config.json`、`js/ledger/reports/2026-12-22-post-patch1-*`；commit `f9d85b7` |
| **PATCH-1** 补丁池 | 上游实际抓取 HEAD `f826020` 的 23 个补丁原文入 `js/patches/`：16 启用、7 原文退役（5 弃用 + 04/05 标 disposed）。真实离线 0.3.0-rc.4 补丁门**退出码 0：16 applies / 0 drift / 0 broken / 0 known / 7 retired**，11 个改写产物与重锚移植树哈希全等 | 补丁可在构建主机离线应用；被补丁产物在设备 bionic 上运行未测 | `js/patches/README.md`、`js/ledger/reports/2026-12-22-post-patch1-verification.md`、`…artifact-hashes.json`；commit `c382548` |
| **T302 前置** dist 进引擎包方案 | 定稿 v1.0：D1 把真实包 `@deepseek-ai/dsh-web-frontend`（最小 `package.json` + 发布载荷 `dist/`）注入引擎 `node_modules/`，零补丁、无 env、无参数，探针补「GET / 200 + 哈希资源 200」；D2 整树 `ATOMIC_MOVE`（fsync、`.installed` 最后写、`current` 原子替换、F1–F12 回滚矩阵）；D3 新建 `release-engine.yml`，独立 `build-dsh-web-dist` job。**R2 resolved** | **只是设计定稿**。截至 `78dc4da`，`release-engine.yml` 尚未入仓、`build-engine.sh` 尚未落仓（t3 草案在办，未落仓不记完成）；没有生成过 `engine.zip`/manifest，更无 APK。方案对 D-3 的 A/B 都成立，不替 D-3 选边 | `engine/dist-payload-plan.md`（v1.0） |
| **T114** 文档三件套（`6df3cb2`） | `docs/SECURITY.md`（回环威胁模型/安全边界/红队验收）、`docs/ARCHITECTURE.md`（两进程+一条桥、`:main`/`:engine` 职责、热更新边界 AD-7）、`NOTICE` + Upstream-Commit 尾注约定 | 文档交付；不是安全测试或实现验收，不能当作 G2/G3 的实现证据 | `docs/SECURITY.md`、`docs/ARCHITECTURE.md`、`NOTICE` |

### 2.2 S-3-PREP（静态推导，零实测）

| 项 | 内容 |
|---|---|
| 已交付 | 宿主行禁用清单静态推导（`spike/evidence/S-3-prep/README.md`，逐条 `文件:行`）+ 覆盖层草案 `mobile-overlay.cordis.patch.yml`；提交 `f4c80f8`、`441dbd6`。三个超出 plan 点名的发现：① `base:271` bash-sandbox 平台门只排 win32 → 安卓默认启用必挂（fail-closed `SANDBOX_UNAVAILABLE`）；② `presets/standard:25` tool-bash 同门反转，须在 preset 层剔除；③ `base:43`、`base:85` 遥测同类出端行。**产物已在仓，本次任务不动** |
| 边界 | **全程静态推导、零实测值**；正式落位由 T101-PREP 的 bundle 补丁层承接（两处差异见 T101-prep README §1），S-3 手册三条真机通过标准仍未测 |

### 2.3 第二波已落仓：T101-PREP（不属 M0 六卡，但是 M1 T101 的前置）

| 项 | 内容 |
|---|---|
| 已交付 | commit `c343ef9`。`files/bundles/dsh-mobile/`（`package.json` + `cordis.patch.yml`，142 行、35 个目标行）、`files/dsh-home/profiles/dsh-mobile/`（`package.json` / `cordis.yml` / 空 `cordis.patch.yml` 占位 / `pnpm-workspace.yaml`）；证据 `spike/evidence/T101-prep/`（`dump-config.out`、`verify-dump.out`、可重放 `verify-dump.mjs` / `run-dump.ps1`） |
| 已实测 | **仅主机侧**：Windows + Node v24.22.3 对 0.3.0-rc.4 跑 `dsh --dump-config`，本次复核 `verify-dump.out` 共 **35 行 OK**（终态行值正确，如 `web-runtime.openBrowser: false` 整段重述、各类禁用行 `disabled: true`） |
| 未证明 | 任何安卓 bionic 运行时装载/工作；真机起引擎、WebUI 可达、被禁插件语义化报错**全部未开始**；manifest 字段约定是提案、待 T102 采纳。**PREP ≠ T101 完成**（T101 出口「无 GPU/低内存机型可启动」需真机） |

---

## 3. M1 出口逐条就绪度

### 3.0 总览

| 出口项（来源） | 本快照状态 | 一句话缺口 |
|---|---|---|
| plan §5 T104：**14 条工具真机跑通；`capability/list` 快照测试通过** | 🔴 未具备 | 能力桥/plugin-device 零实现、无快照测试；「14 条」清单口径未在 plan/PRD 枚举；无真机 |
| **G1** 单 APK 首启 30s 内对话、无需 root/Termux/电脑（PRD §2.1） | 🔴 未具备 | 无 APK、无 Kotlin 壳/引擎服务/WebView 壳/引导；全部运行期未实测；D-3 影响首启流程；无真机 |
| **G2** 设备能力与 DSH-Android 对齐（PRD §2.1、§6.3） | 🔴 未具备 | T104/T106 未开工；Shizuku/自连 ADB/后台屏按 plan 属 M2，与 M1「对应 G2」的门禁口径需确认；无真机 |
| **G3** 权限页与 DSH-Android 一致（PRD §2.1、§6.5 FR-PERM-*） | 🔴 未具备 | T109 未开工；Shizuku 卡/ADB 卡/保活引导/白名单含 M2 任务，完整 G3 不能只靠 T109；无真机与 ROM 实测 |
| **G6** 我们的设置以独立标签页并入、不侵入 dsh 原生设置（PRD §2.1、§6.7 FR-SET-*） | 🔴 未具备 | M1 仅含 T115（webOnly 门禁/plugin-extensions 精简）且未开工；原生 Tabs T401/T402/T403 在 M4；D-5 决定 T403 是否首发；无真机 |
| plan §11：**alpha 内部包，10 条主流程通过** | 🔴 未具备 | 无 APK；plan/PRD 未见「10 条主流程」逐条清单与实测记录，验收前需负责人/QA 钉死口径 |

> 说明：「谁阻塞」分三类写清楚——**硬缺口 R4**（真机，外部条件）、**未决决策**（用户/负责人拍板）、**未投入的工作/依赖**（M1 卡尚无 owner、上游卡未完成）。后两类不是外部阻塞，但同样使出口不可达。

### 3.1 出口项：plan §5 T104「14 条工具真机跑通；`capability/list` 快照测试通过」

**判据原文**
- plan §5 T104（能力桥与 plugin-device 移植，9d，依赖 T102、T002）完成定义：「14 条工具真机跑通；`capability/list` 快照测试通过」。
- **口径缺口（须先钉死，本文不代定）**：plan 与 PRD 均**未逐条枚举这 14 条工具**；PRD FR-CAP-1 的验收口径写的是「`capability/list` 单测 + 真机跑通 files/screen/system/notifications **各 2 个**工具」（即 8 条）。「14 条工具」与「8 条（四组各 2）」是同一验收的两种表述还是不同范围，plan/PRD 没有说明；PRD §6.3 的工具总表远多于 14 条。**请负责人/QA 在 T104 开工前确认最终清单与分组**，否则无法判定「跑通 14 条」。建议由 M1 验收责任人与 T104 执行人共同签字确认。

**已具备**
- PRD §6.3 已给出设备能力工具面与风险分级（files / apps / screen / system / notifications / comms / media·clipboard / browser / rules 等），可作为需求输入拆解 T104。
- T002 台账 PASS、T001 libnode 产物与 PATCH-1 补丁门 PASS，提供 0.3 适配基线；T101-PREP 证明主机上 profile 能组合出 35 个终态行。
- **没有任何能力工具实现**：`android/` 仅有占位 README（「Kotlin 壳（M1 起填充）」）；`js/packages/` 只有台账 vendored 的 `llm-service-lite`（上游 `@snnh/dsh-llm-service-lite@0.2.1` 仓库内副本，供补丁作源，不是能力插件）；仓库无 Kotlin 源码、无 `plugin-device`、无 `capability/list` 测试。

**缺什么**
- T104（9d）本体：Kotlin `CapabilityHub` + `plugin-device` 移植（files/apps/screen/system/notifications/comms/media/clipboard/rules 工具），含 0.3 的 `tool-call-parent`、`tool-registry-roots` 适配。
- `capability/list` 快照测试（防工具清单漂移/计费重排）与工具调用经 WebUI 工具卡片返回的验证——仓库内无相关代码/测试。
- T106（5d）plugin-guard 0.3 化（hardline、预算、审批映射、`dangerous` 总要确认、会话数据/agents 适配等）——plan 列为 M1 任务并依赖 T104，能力工具的真机调用链要经过它；即使 T104 单独验收，M1 整体也不能漏 T106。
- T102 正式出包（T104 依赖）：`78dc4da` 时点只有方案 v1.0，t3 T102-PREP 草案未落仓，无可安装引擎包。
- 真机执行条件：已连接设备、运行时权限授予、可发消息的模型凭据/测试模型；工具结果回到 WebUI 的观测。

**谁阻塞**
- **硬缺口 R4**：无 arm64 真机 → 「真机跑通」拿不到证据。模拟器口径不计入字面「真机跑通」，也不覆盖 arm64 运行期。
- **前置依赖**：T102 正式产出未完成；T104/T106 尚无 owner、未开工（需要 Kotlin/JS 投入，plan 估 9d + 5d），属工作量/资源缺口。
- **口径未钉死**：14 条清单（与 PRD FR-CAP-1 8 条口径的关系）待负责人/QA 确认。
- D-4 minSdk 不阻止能力桥开发，但决定目标 Android/WebView 门槛与真机矩阵；D-3 不直接卡 T104 代码，但卡其验收所依赖的整包产出形态。

### 3.2 G1 — 单 APK 跑完整 DSH Web，App 内 WebView，无需 root/Termux/电脑

**判据原文**
- PRD §2.1 G1：「安装后首启 → **30 秒内**可发消息并看到回复；App 内不需外链浏览器」；相关 FR-ONB-1（任一步可跳过、引导完成后 30s 内可发第一条消息）、FR-ONB-2（第 1 步后立即拉起引擎、失败给可复制诊断摘要）。
- plan §11 M1 出口：「alpha 内部包，**10 条主流程通过**」。

**已具备**
- 可构建的前端 dist（S-1a）；可组合的 `dsh-mobile` bundle/profile 草案，主机侧 35/35 终态行校验（T101-PREP）；arm64 libnode 交叉编译产物与 N-API 导出表对齐（T001，构建机侧）；台账与补丁门 PASS（T002/PATCH-1）；进程图/安全边界/许可文档（T114）；D-3 决策简报已备（未决）。
- `engine/dist-payload-plan.md` v1.0 给出 `release-engine.yml` 的三段流水线设计与回滚矩阵，可作 T102/T103 的实现输入。

**缺什么**
- **Android 端零实现**：`android/` 只有占位 README。T103 引擎服务（多版本目录 + `current` 指针、环境变量、`mobile-env.cjs`、`--no-open`、`--port 0` 回报 entryUrl、连续 20 次启停无残留）、T107 WebView 壳（状态机、token 注入、返回/手势/边到边/IME insets、渲染进程死亡重建）、T110 引导流、T111 崩溃恢复与重启策略、T112 前台服务通知，均未开工/未验收；T102 正式引擎打包、manifest、确定性 zip 与体积报告也未产出。
- **没有任何 APK**：G1 的「30 秒内可发消息并看到回复」没有可测对象，仓库内无任何首启耗时实测值——本文件不填。
- **全部运行期证据为空**：libnode 未在设备 dlopen；引擎未在安卓 bionic 起；WebView/Chromium 未加载过 dist；无真机对话记录（S-1、S-2 均未执行实测）。
- 依赖 D-3 的首启路径：最终 APK 是否内嵌 `engine.zip`（A）还是首启联网下载（B），决定 T102 产物形态、T103 首次获取/解压或下载状态机、T110 首启进度/失败文案；未拍板前不能把任一方案当既成事实实现。
- 验收口径：「10 条主流程」清单未见明文，需负责人/QA 在 alpha 验收前确认。

**谁阻塞**
- **硬缺口 R4**：30 秒首启、真机对话、无外链浏览器、主流程都必须真机实测；当前无设备。
- **D-3 ⏳ 待拍板**：卡 T102 最终包形态与变体、T103 首次启动实现口径、T110 首启引导、S-6 两变体实测（详见 §6）。
- **未投入的工作**：T102 正式（目前仅 t3 草案在办）、T103、T107、T110、T111、T112 尚无 owner/未开工；T101 真机出口（无 GPU/低内存机型可启动）未验收。
- 即使 t1 EMU-1 收口 Go，S-1-EMU/S-2-EMU 的模拟器口径只能给前端/引擎早期信号，**没有 APK 与壳实现，不能关闭 G1**。

### 3.3 G2 — 设备能力与 DSH-Android 对齐（能力组、风险分级、Shizuku 增强）

**判据原文**
- PRD §2.1 G2：「能力组与风险分级表（§6.3）与 DSH-Android 一致；`adb_shell`、`setting_put`、后台屏在 Shizuku 就绪时可用」。
- PRD §6.3 工具面：files / apps / screen / system / notifications / comms / media·clipboard / rules 等（含 `adb_shell`、`termux_run`、后台屏 `screen: agent/main`、规则类工具）。

**已具备**
- PRD §6.3 已把工具、风险级别与前置权限写成需求；§6.5 权限目录、§6.4 FR-CAP-1..6（注册、`permission_missing` 授权卡自动重试、超时/取消、后台屏 P1 等）是明确的实现规格。
- `docs/SECURITY.md` §4 写明沿用 DSH-Android 两层授权模型；T002 台账完成 0.3 适配判定；T001/PATCH-1 提供原生与补丁底座。以上均为**规格或主机侧产物，不是能力实现**。

**缺什么**
- T104 的全部设备能力（Kotlin CapabilityHub + `plugin-device` 移植）与 T106 的守卫/审批/预算/`dangerous` 确认；工具风险分级与 DSH-Android 对齐的测试证据；`capability/list` 快照。
- Shizuku（T201）、自连 ADB（T202/自连配对、T203 DeviceShell）、后台屏（T204，FR-CAP-4）、保活（T205）按 plan 属 **M2**，M1 任务表里没有对应实现。
- 真机上的权限授予、授权卡跳转与授权后自动重试、超时取消、回环/工具结果回到 WebUI 卡片的实测。

**谁阻塞**
- **硬缺口 R4**：能力工具、Shizuku/ADB、后台屏均需真机实测（且需对应 Android 版本与 ROM）。
- **口径待确认**：plan 说 M1 对应 G2，但 G2 判据里的 Shizuku/ADB/后台屏由 plan 自身排在 M2（T201–T205）。若 M1 alpha 要求整条 G2 全绿，就必须把 M2 这些卡前移或调整门禁；若 M1 只要求基线能力工具（T104 的 14 条），则应在验收口径里写明「G2 的 Shizuku 增强部分于 M2 验收」。**由负责人/用户确认，本简报不代改范围。**
- T104/T106 无 owner 未开工；T104 依赖 T102 正式产出。D-4 minSdk 影响目标系统/权限行为矩阵；D-3 不直接卡能力桥开发。

### 3.4 G3 — 权限配置页与 DSH-Android 一致

**判据原文**
- PRD §2.1 G3：「同一套 14 项 + Shizuku 卡 + 自连 ADB 卡 + 保活引导 + 通知 App 白名单」；判据「§6.5 的 FR-PERM-* 全绿；国产 ROM 体检覆盖」。
- PRD §6.5：原生页，数据源 = `PermissionCatalog.all`（沿用 14 项语义：notifications / battery / files / accessibility / notif_access / exact_alarm / dnd / write_settings / location / bg_location / bluetooth / comms / termux / overlay）；FR-PERM-1 页面结构 1:1 对齐 `PhoneSection`（权限卡 → 更多（通知 App 白名单、ROM 保活）→ Shizuku 卡 → 自连 ADB 卡 → 后台屏开关），验收「逐项截图比对通过」。

**已具备**
- 规格与数据源定义已在 PRD §6.5 / FR-PERM-*；`docs/SECURITY.md` §4 给出授权分层与 `dangerous` 总要确认的安全边界。**没有实现、没有截图、没有 ROM 实测。**

**缺什么**
- T109（4d，plan 表列依赖「—」）：原生权限页、`PermissionCatalog.all` 14 项与状态点、授予/永久拒绝「打开系统设置」、`onResume` 重算、从系统页返回自动继续挂起调用、受限设置人工确认提示；`PermissionCatalog` 与 `locales_config.xml` 一致性单测（PRD DoD 质量项）。
- 与上游 DSH-Android `PhoneSection` 的逐项截图比对、国产 ROM 体检与可执行修复提示。
- FR-PERM-1 结构里的 Shizuku 卡、自连 ADB 卡、保活引导、后台屏开关、通知 App 白名单由 M2（T201–T205）承接，M1 只有 T109；授权卡从 WebView 跳到原生授权页依赖 T105 控制副通道/T108 深链，二者未开工（T105 依赖 S-4、T103；S-4 未实测）。

**谁阻塞**
- **硬缺口 R4**：运行时权限、受限设置（无障碍、通知使用权）、系统页跳转、永久拒绝行为、逐项截图、国产 ROM 体检都必须在真机/对应 ROM 上做；x86_64 模拟器的原生系统页也不能替代真机 ROM 覆盖。
- **口径待确认**：G3 判据包含 Shizuku/ADB/保活等 M2 内容，plan M1 只排了 T109。与 G2 同理，需负责人确认 M1 alpha 的 G3 是「T109 的 14 项权限页」还是「整个 FR-PERM-* 全绿」。
- T109/T105/T108 无 owner 未开工；D-4 minSdk 决定覆盖的 Android/WebView 版本下限（权限行为随版本不同），D-3 不直接卡权限页；D-5 的 android-settings 插件是设置页增强，不是权限页前置。
- 提醒：**「14 项权限」是 `PermissionCatalog` 的 14 项，与 T104 的「14 条工具」不是同一个清单**，不要互相充当验收证据。

### 3.5 G6 — 我们的设置以独立标签页并入，不侵入 dsh 原生设置

**判据原文**
- PRD §2.1 G6：「我们的设置以独立标签页并入设置界面，不侵入 dsh 原生设置内容；判据 §6.7 FR-SET-*」。
- PRD §6.7：FR-SET-1 默认打开 dsh 原生设置页、绝不复制/覆写/注入 DOM；FR-SET-2 我们的设置只在原生 Tab；FR-SET-3 Tab 可发现 + 顶部细横幅深链；FR-SET-4（P1 增强）`@dshdroid/plugin-android-settings` 走官方 `ctx.slots` 扩展点、不改上游；FR-SET-5 生效时机标注 + 立即重启引擎；FR-SET-6 不重复放 dsh 已有页面；FR-SET-7 解除 `webOnly` 安装门禁（只拦原生模块与不兼容 `engines.dsh`，桌面专属给提示不拒装）；FR-SET-8 坏插件崩溃归因 + 安全模式。

**已具备**
- PRD §6.7 的 FR-SET-1..8 规格、§2.1 G6 判据；T101-PREP 的 bundle/profile 草案在主机侧组合正确（35/35），其中保留 dsh `web-runtime` 行仅关 `openBrowser`，未覆写 dsh 原生设置；S-1a dist、T002 台账、T001/PATCH-1 为插件门禁改造的前置。

**缺什么**
- M1 范围内与 G6 直接相关的只有 **T115**（plugin-extensions 精简 + 拆除 webOnly 门禁，4d，依赖 T104）：移除 `plugin-extensions/precheck.js` 的 `ANDROID_UNAVAILABLE_SERVICES` 预检、只拦原生模块与不兼容 `engines.dsh`、对桌面专属依赖给「部分功能不可用」提示、保留 pnpmfile/崩溃归因/安全模式、丢弃面板协议与精选索引；验收「皮肤市场等 Web-only 插件可安装且面板出现在 dsh 设置内」「坏插件自动归因并可安全模式恢复」。**均未开工，仓库内无 plugin-extensions 实现。**
- FR-SET-2/3 的原生 Tab、深链横幅与原生设置项，对应 **T401 SettingsTabsHost、T402 设置横幅**（及 T403 可选插件）——按 plan 在 **M1 之后的 M4**；M1 任务表没有 T401/T402。
- 真机/WebView 上 dsh 原生设置页渲染、安装真实 Web-only 插件（如皮肤市场）、保存生效与坏插件恢复的实测证据为零。

**谁阻塞**
- **硬缺口 R4**：插件安装与 dsh 设置页/面板渲染、安全模式恢复都要设备实测。
- **口径待确认**：plan 标 M1「对应 G6」，但完整 FR-SET-* 需要 M4 的 T401/T402（+ 条件性的 T403）；M1 实际能交付的是 T115 的插件门禁部分。需负责人确认 M1 alpha 对 G6 的验收边界，或把 M4 相应卡前移（本简报不代改范围）。
- **T115 未开工、无 owner**，且依赖 T104（能力桥与工具链）；D-5 决定 T403 客户端插件是否进首发（不阻塞 T115，但影响 FR-SET-4 是否纳入首发验收）；D-6 决定远端 host/终端是否延期，只影响后续范围，不直接卡 M1 的 T115；D-4 影响目标 WebView/Android 版本。

### 3.6 里程碑整体：alpha 内部包 + 10 条主流程通过

- **已具备**：无 alpha 包、无主流程实测记录。
- **缺什么**：可安装的 alpha APK（依赖 T102 正式出包 + Android 壳实现）；「10 条主流程」的逐条清单、步骤与实测记录在仓库内未见明文，需负责人/QA 在验收前钉死。plan/PRD 各里程碑摘要与验收口径也需一致（见 §3.3–3.5 的 G2/G3/G6 范围问题）。
- **谁阻塞**：R4 真机 + 全部 M1 实现未投入 + D-3/D-4 待定。

---

## 4. M1 工作包现状（T101–T115，对照 plan §5）

> 状态只到 `78dc4da`；估时/依赖取自 plan §5 M1 表。plan 未逐卡指派到当前团队成员；「无 owner」= 尚未见任务分派或代码，不等于永久无人做。

| 任务 | 估 / 依赖（plan） | 本快照状态 | 主要卡点 |
|---|---|---|---|
| T101 bundle-mobile profile | 3d / S-2,S-3,T002 | 🟡 仅 T101-PREP 主机侧部分（`c343ef9`） | 缺 S-1/S-2 真机证据；出口「无 GPU/低内存机型可启动」未验收；无 T101 owner |
| T102 build-engine.sh（确定性 zip + manifest + 体积报告） | 2d / T101 | 🟡 t3 T102-PREP 草案进行中（ledger3），未落仓 | 草案≠T102；最终包形态/是否内嵌 APK 取决于 D-3；无真正 `engine.zip` 实测 |
| T103 引擎服务（多版本目录、current、--no-open、--port 0） | 3d / T001,T101 | 🔴 未开工 | 依赖 T101；D-3 决定首启解压或下载状态机；R4 真机 |
| T104 能力桥 + plugin-device（含 0.3 工具链适配） | 9d / T102,T002 | 🔴 未开工 | R4；T102 正式未出；14 条口径未钉死；无 owner |
| T105 控制副通道 plugin-host（/android/host/*、RPC、授权卡事件） | 4d / S-4,T103 | 🔴 未开工 | S-4 未实测、T103 未开工；G2/G3 的跳转与授权卡依赖它 |
| T106 plugin-guard 0.3 化（hardline、预算、审批、dangerous 确认） | 5d / T104 | 🔴 未开工 | 依赖 T104；R4 真机；无 owner |
| T107 WebView 壳（状态机、token 注入、insets、渲染重建） | 6d / T103 | 🔴 未开工 | T103；D-4 决定兼容下限；R4；无 owner |
| T108 深链 dshdroid://…（权限/引擎/诊断/设置） | plan 表该行数值/依赖在抽取件中缺失 | 🔴 未开工 | 依赖 T105/T107 等实际贯通；口径/估时待按 plan 原表核对 |
| T109 权限页 1:1（PermissionCatalog 14 项 + 更多、刷新） | 4d / plan 表列「—」 | 🔴 未开工 | R4；G3 范围口径；无 owner |
| T110 引导流（登录/key → 增强能力可跳 → 权限速览 → 就绪） | 3d / T107 | 🔴 未开工 | T107；T105/T109 联动；D-3 影响首启步骤与进度/失败页 |
| T111 崩溃恢复与重启策略（退避、熔断、安全模式、日志轮转） | 4d / T103 | 🔴 未开工 | T103；R4 真机；无 owner |
| T112 前台服务通知 + FOREGROUND_SERVICE_SPECIAL_USE | 1d / T103 | 🔴 未开工 | T103；需 Android 12–16 真机/系统验证通知合规 |
| T113 i18n zh/en/ru + locale 一致 | 1.5d / T107,T109 | 🔴 未开工 | T107/T109；LocaleConfig 一致性测试 |
| T114 文档 SECURITY/ARCHITECTURE/NOTICE + Upstream-Commit 约定 | 1.5d / — | ✅ 已完成（`6df3cb2`） | — |
| T115 plugin-extensions 精简 + 拆除 webOnly 门禁 | 4d / T104 | 🔴 未开工 | T104；G6 范围口径；D-5 影响 T403 首发；无 owner |

**观察**：当前团队（native1 / ledger3 / docs3）在执行的是第二波收口卡 t1–t4；plan M1 主体（尤其 Kotlin 壳层 T103/T105/T107/T109/T110/T111/T112 与 JS 侧 T104/T106/T115）尚无实现 owner 与排期。这是 M1 就绪度最大的「工作量缺口」，与 R4 的真机硬缺口相互独立。

---

## 5. 唯一硬缺口 R4：arm64 安卓真机

| 项 | 内容 |
|---|---|
| 缺什么 | **≥1 台可用的 arm64 安卓真机**（可接 adb / 开启调试；或等效的 ARM64 云真机实测通道）。本机 USB 无 ADB 设备、无线调试 5555 扫描无应答；宿主 AMD64，不能跑 arm64 guest。M5 还需 ≥8 台 × Android 10–16 的矩阵，M1 至少先有 1 台 arm64 真机起步 |
| 关闭它需要谁 | **用户/负责人提供真机或可用的云真机通道**（外部资源，不是 team 内某张卡能独立解除）。提供后：S-1 真机 WebView 实测、S-2 真机引擎 bionic 起服、S-3..S-6 真机用例才能开工；G1/G2/G3/G6 的真机验收也才有证据 |
| 为何模拟器不能替代 | ① **arm64 ABI 运行期**：x86_64 模拟器跑不了 arm64 `libnode.so`，T001 产物的设备 dlopen/运行期只能 arm64 真机（或为模拟器另建 x86_64 ABI）；② **国产 ROM 保活/后台/权限页真实行为**（S-5、G3）需真 ROM；③ **多档体积/内存**（S-6）需不同档位真机；④ 「14 条工具真机跑通」与 G1 的 30 秒实测字面要求真机 |
| 模拟器能承担什么（有条件） | 若 t1 EMU-1 收口测得 `sys.boot_completed=1` 等真实值并判 Go：**S-1-EMU**（前端静态冒烟/主链路/窄屏/Chromium 数据采集 → 喂 D-4）与 **S-2-EMU**（需先由 t2 T001-X64 产出 x86_64 libnode，按模拟器口径验证起服/端口/token/启停）可按模拟器口径开工，加速早期反馈。两者证据都必须标注「模拟器口径」，并列明仍需 arm64 真机的项；**不得据此关闭 R4、不得整体声称 S-1/S-2/S-3 完成** |
| EMU-1 本快照状态 | 第一版判定 `repo@78c846d`（`spike/evidence/EMU-1/README.md`）：x86_64 路线技术成立（WHPX 可用、emulator 37.1.12、镜像已取、AVD 曾建成功），当时冷启动被 DSH workspace-write 沙箱拒绝（access denied），`sys.boot_completed`、boot 耗时、adb 可见性、GPU 模式**均未实测**。第二波工作区产物丢失，**t1（native1）🚧 正在重建系统镜像/AVD 并做非沙箱冷启动实测**；截至本简报定稿**尚无新测值落仓、未判 Go**。t2 T001-X64 ⏸ 依赖 t1 Go 未开工。看板已按此口径登记，不以旧的「已就位/只差一次」措辞当现状 |

---

## 6. 决策请求表（D-3 / D-4 / D-5 / D-6 / D-7）

> **本表只是请求，不是决定。** plan §10 的待决表没有指名具体决策人；下表「由谁定」统一写为：**最终拍板＝负责人/用户**，「技术输入」列出提供数据/方案的角色线，供拍板参考，不构成授权或派单。状态以 plan §10、D-3 简报与看板为准；任何一项在负责人记录决定前都不得写成已决。

| 决策 | 问题与当前状态 | 何时必须定 | 由谁定 / 技术输入 | 不定会卡哪张卡、哪项验收 |
|---|---|---|---|---|
| **D-3** | **首发包内嵌 `engine.zip`（方案 A，简报有条件推荐） vs 首启下载引擎（方案 B）**。状态 **⏳ 待拍板（未决）**：决策简报 [`docs/decisions/D-3-engine-delivery.md`](decisions/D-3-engine-delivery.md) 顶部标「待拍板」，§7 决策记录各选项未勾选、实际决定=「（待拍板）」。推荐 A 是**有条件建议**（以 T102 出包与 S-6 实测复核为前提），不等于结论；B 保留为 P2 瘦身变体/A 超限备选。两种方案都要建 M3 升级链路，原生库只随 APK 更新（AD-7），dist 进引擎包 v1.0 是共同输入 | **plan §10 截止列：T102 出包后**；简报建议 T101 前可先做方向性沟通，正式拍板按 plan 在 T102 候选包与 S-6 实测回填后（负责人另有指示以负责人为准）。**最迟必须在 T102 最终包形态冻结、T103/T110 按某一首启流程开工前定**；T102-PREP 共同基线草案（t3）可先做、不等于选边 | 负责人/用户拍板并记录到 D-3 §7（决策人、日期、依据证据、附加条件），同步 plan §10。技术输入：T102/打包线（ledger3）出包与体积；S-6 两变体（A/B）APK 实测；docs3 维护简报待填槽 | **卡 T102 最终产物形态与 APK/assets 打包（是否内嵌出厂 zip、是否要两变体）**；卡 **T103 首次启动**（解压出厂 zip vs 联网下载进度/重试/验签失败状态机）；卡 **T110 首启引导**的步骤与失败诊断；卡 **S-6** 两变体实测取数；影响 M3 T301–T309 的出厂引擎保护/回滚基线（A 需保护 assets 基线；B 首启前需下载器/验签/清单链路先行）。不卡 T101 文档草案、T104 能力桥代码本身。未定前所有文档只能引用「D-3 待拍板 · 推荐 A（有条件）」 |
| **D-4** | **minSdk 29 是否保留**（plan §10 原文；0.3 前端是 React 19，可能把 Chromium 门槛抬到 120+）。状态 **⏳ 待 S-1 Chromium 实测数据，minSdk 未定**；本简报不填任何版本号结论，不预设 29 通过 | **S-1 结束立即定**（plan §10）；最迟在 manifest/构建脚本的 `minSdk` 定稿、WebView 兼容基线与目标机型矩阵冻结之前 | 负责人/用户拍板。技术输入：S-1 Chromium 矩阵实测（首版 S-1 / 后续 S-1-EMU 采集的版本数据，执行人由 captain 指派）；`docs/environment-requirements.md` §6 设备口径 | 卡 **S-1 验收结论**与 **minSdk 定稿**；卡 **T107 WebView 壳**的 minSdk/低内核降级与兼容基线、**T109/T201–T207** 的可运行系统范围与权限行为矩阵、**S-6 选机范围**、M5 真机矩阵选型；影响受影响机型比例、WebView 兼容测试面、市场覆盖。不阻塞 T104/T106 等不依赖 minSdk 的编码，但影响其验收设备 |
| **D-5** | **`@dshdroid/android-settings` 客户端插件（T403）是否进首发**。plan §10 待决；看板口径：T401 后评估。状态：未到决策时点、未决。它对应 FR-SET-4（P1 增强，官方 `ctx.slots` 扩展点，客户端半裸包名 + React 19 构建链风险 R3），不是 G6 的核心 P0 | **T401 后评估**（plan §10）；在 **M4 首发范围冻结 / T403 开工前**必须定。不属 M1 决策关键路径 | 负责人/用户拍板。技术输入：T401 SettingsTabsHost 落地后评估、T403 原型与前端构建链维护成本（R3，ledger3/JS 线成本评估） | 卡 **T403 是否开工/进首发**、FR-SET-4 是否纳入首发验收范围；影响「我们设置项的可见性与前端构建链维护成本」。**不卡 M1 的 T101–T115 与本次 alpha 出口**（T115 的 webOnly 门禁与插件可安装性是 FR-SET-7，不依赖 T403 决定） |
| **D-6** | **远程主机（SSH）、终端面板是否转为后续独立特性**（plan §10 原文）；两者都受「Node 运行时/原生模块边界」限制。状态：未到决策时点、未决。M0/S-3-PREP 已按 Android 不可用把 `terminal-controller`/`ui-sidebar-terminal` 等列为禁用候选（静态推导），T101-PREP 已落位为禁用行，这只说明当前草案不启用它们，不等于产品层决定延期 | **M4 结束**（plan §10）；在 **M4 范围/版本规划冻结前**定；若要减范围，越早确认越能省 M4 工作 | 负责人/用户拍板。技术输入：native1/JS 线关于 Node 运行时与原生模块边界的可行性评估；产品范围/版本规划 | plan §10 只写影响「版本规划」，**未点名具体任务卡**；不直接卡 M1 任何卡或 alpha 出口。若拖过 M4 结束，卡 **M4 范围/版本规划定稿**及终端/远端入口是否投入的取舍（相关壳层入口与面板范围无法冻结） |
| **D-7** | **引擎包发布位置：GitHub Releases（跟 DSH-Android 一致）还是自建发布服务 + 镜像**。plan §10 待决；看板旧口径写 M5，本简报与看板已按 **plan §10 原文「T302 前」**校正。状态：未定、未到决策时点 | **plan §10：T302 前**；若 D-3 选 B（首启下载），发布源/镜像/下载竞速可达性须在 **B 的首启方案冻结前**提前定，否则首启下载无可用分发通道 | 负责人/用户拍板。技术输入：发布/运维侧（私钥托管、下载竞速源、国内可达性）；ledger3（T302 清单获取方案）；QA 对源可达性的实测 | 卡 **T302 清单获取与源配置**、**T303/T304 验签/下载器链路**的验收；直接决定 **D-3 方案 B** 的首启下载成功率与速度（简报 §6）。若选 A，仍影响 M3 OTA 的 T302+。**不卡 M1 的 T101–T115 编码与本次 alpha 出口**（但它决定后续升级链路，不应拖过 T302） |

### D-3 简报引用（本简报不复制决策内容）

- 文件路径：**`repo/docs/decisions/D-3-engine-delivery.md`**（仓内相对路径 [`docs/decisions/D-3-engine-delivery.md`](decisions/D-3-engine-delivery.md)），2026-12-22，219 行。
- 顶部状态原文：**「⏳ 待拍板（未决）· 本文件是决策前简报，不是决策记录；未列入已接受决策，也不改变 plan §10 的『剩余待决』状态」**。
- 使用约定：决策人明确选择并记录前，所有文档/看板/注释只能引用为「D-3 待拍板 · 推荐 A（有条件）」，不得写成已决或把任一方案当既成事实施工；决策后由负责人/记录人更新该文件顶部状态并注明日期，改 plan §10 走 plan 维护渠道。
- 证据状态：尚无 APK/`engine.zip` 最终实测；T102 正式出包与 S-6 实测均未完成；简报中除注明 S-1a 实测外的体积/内存数字均为 PRD/plan 目标或估算（例如 §4.2 回填槽均为「（待填）」）。本简报同样不填这些槽。

---

## 7. 本快照的变更与复核方式

### 7.1 本次 t4 做了什么

| 项 | 处置 |
|---|---|
| 看板 v2 | `C:\LOCAL\DSHA\任务看板.md`（**repo 外，不入仓**）：登记 dsh-mobile-m2 的 t1 EMU-1 收口（native1 🚧）/ t2 T001-X64（native1 ⏸ 依赖 t1 Go）/ t3 T102-PREP（ledger3 🚧）/ t4 本卡（docs3 🚧）；S-2-EMU、S-1-EMU 标 ⛔ 并写明依赖 t1 Go（S-2-EMU 还需 t2 产出）；T101-PREP 改列 ✅ 已完成（`c343ef9`，注明 PREP≠T101）；R4、进展与决策行同步校正；删除已失效的旧第二波署名（dsh-mobile-m1、webjs3、「待重加 docs3」「ledger3 待派」「待重发」） |
| repo 卫生：`js/packages/` | 核实为 PATCH-1 入库时漏 `git add` 的**台账 vendored 源**：`js/packages/llm-service-lite/` 仅 3 文件（`package.json` 2,194 B、`lib/index.js` 226,849 B、`locale/en.json` 268 B），mtime 2026-12-22 19:34–19:37（早于 PATCH-1 提交）；`js/ledger/dsh-ledger.config.json` 的 `vendored` 映射与补丁 14/16/17/18 等以它为唯一打补丁源；`git check-ignore` 表明它未被忽略。**处置：提交入仓**（commit `78dc4da`），不加入 `.gitignore`。未改任何 vendored 文件内容 |
| 保持不动 | `engine/prebuilts/` 保持 gitignore（本次复核 `engine/.gitignore:3 prebuilts/`；`git ls-files engine/prebuilts` 为空；arm64 libnode 仍在构建机磁盘）；`spike/evidence/S-3-prep/` 产物已在仓，未动；未 add 任何他人文件或第二波进行中产物 |

### 7.2 复核入口

- 本文件随独立 docs commit 入仓；提交前 HEAD 为 `78dc4da`。复核基线事实可跑：`git show --stat 78dc4da`、`git show --stat c343ef9`、重放 `repo/spike/evidence/T101-prep/run-dump.ps1`、对照 `repo/spike/evidence/T001/README.md` 哈希。
- 后续更新规则：t1 EMU-1 收口回填真实测值后，更新 `spike/evidence/EMU-1/README.md` 与看板（不改写已归档的历史判定）；t3 T102-PREP 落仓后以其 commit 更新 §4 的 T102 行；D-3 拍板后由负责人/记录人更新 D-3 简报 §7 与状态、看板与 plan §10，本简报再引用结论而非推荐。

*简报完 · 状态：M1 未就绪（硬缺口 R4；M1 主体未开工；D-3 ⏳ 待拍板、D-4 待 S-1 数据）· 本文不替用户拍板，不含任何未实测数值。*
