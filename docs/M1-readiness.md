# M1 就绪度简报（Alpha Readiness）

> **评估**：docs3 · 团队 dsh-mobile-m2 · 任务 t4（初版基线）＋ **t7 增补（2026-12-23 第二波收口快照）**；时区 Asia/Shanghai。
> **评估基线**：t4 初版定稿时 `repo` HEAD = `78dc4da`；需求基线 = `knowledge-base/plan.html` §5 M1 与 `docs/PRD-DSH-WebUI-Android.md` v0.9（**PRD/plan 正文的 D-3/D-4 旧口径由 t12 另行同步，本文件只登记已拍板决定与就绪度影响**）。
> **口径声明**：只把仓库内可复核的证据、或证据文件里已落下原始输出的测值写成「已实测」；计划/PRD 里的数字一律是**目标或估算**，不当作实测。本文件是就绪度评估与决策请求，**不替用户/负责人拍板，不填任何未实测数值**；用户 2026-12-23 的拍板只按原话登记，不替用户扩权或猜实现细节。
> **快照说明（t7 最新，优先于 t4 历史正文）**：t4 正文的基线是 `78dc4da`，当时 t1/t3 仍在进行、t2 阻塞、D-3/D-4 未决。**这些状态已变化**：t1 EMU-1 已实测落仓 `ad8fc42`（功能口径 Go）；t3 T102-PREP 草案已落仓 `008f221`；t2 T001-X64 进行中（native1）；t5 R4 探针进行中（ledger3）；t6 S-1-EMU 进行中（webjs3）；**用户已拍板 D-3＝引擎内嵌 APK、D-4＝minSdk Android 12（API 31）**。后文已在相关句子就地更新；逐项变化、证据与回改占位以 **§8** 为准。t4 的历史评估段落保留用于追溯，不当作当前状态。

---

## 0. 一页结论

- **M1 目标（plan §5）**：最小可用内核，对应 PRD **G1 / G2 / G3 / G6 → alpha**；§5 M1 出口原文为「**14 条工具真机跑通；`capability/list` 快照测试通过**」，§11 里程碑摘要为「**alpha 内部包，10 条主流程通过**」。
- **已具备的只是 M0 底座 + 一台构建机上的主机侧产物**：
  - M0 六卡 **T001 / S-1a / T002 / PATCH-1 / T302 前置 / T114**，外加 **S-3-PREP**（纯静态推导，零实测）——逐项见 §2。
  - 第二波已落仓的 **T101-PREP**（`c343ef9`）：bundle/profile 草案 + 主机侧 `--dump-config` 35/35 校验——只证明主机上 profile 组合语义正确，**PREP ≠ T101，非安卓实测**。
- **总体判定：🔴 M1 未就绪，尚不能进入出口验收。**
  1. **唯一硬缺口 R4：没有 ≥1 台 arm64 安卓真机**（§5）。「真机跑通」、G1 的 30 秒首启对话、G3 的逐项截图与国产 ROM 体检都拿不到证据。
  2. **M1 主体实现尚未开工**：`repo/android/` 只有占位 `README.md`，仓库内没有 Kotlin 壳、WebView 壳、能力桥、权限页实现，也**没有任何 APK 产物**；T101 真机验收、T102 正式出包、T103–T113、T115 均未完成。这是工作量/投入缺口，不是外部阻塞。
  3. **D-3、D-4 已由用户拍板（2026-12-23），不再是未决项；落地实现仍未完成**：**D-3＝引擎内嵌 APK**（不是首启下载）——T102 最终包形态、T103/T110 首启流程按内嵌方向实现，S-6 变体口径待负责人按拍板收敛；**D-4＝minSdk Android 12 / API 31**（推翻 t4 时「待 S-1 Chromium 数据」的旧状态）。拍板不等于代码已具备：T102 正式出包、T103 首次装载/解压出厂包、T110 首启引导仍未实现/未验收；内嵌×体积预算收紧、双 ABI 使包体翻倍的新冲突见 §8.3。D-5/D-6/D-7 仍未决、不在 M1 关键路径，见 §6。
- **模拟器路线不关闭 R4（t7 更新）**：t4 时「EMU-1 未实测、不判 Go」已过时。**t1 EMU-1 已完成并实测落仓（native1，2026-12-23 08:03，repo `ad8fc42`）**：重建官方 emulator 37.3.10 + x86_64-35_r09 系统镜像 + AVD 后非沙箱冷启动 **+69 s `sys.boot_completed=1`**，WHPX 10.0.22622 usable，`adb devices -l` 见 `emulator-5554 device`，Android 15/API 35，WebView `124.0.6367.219`；`-gpu auto` 实际为 **GLES SwiftShader + Vulkan Lavapipe 软件渲染**（非 host，`-gpu host` 未测）。**判定 Go 仅功能口径；性能/硬件 GPU 口径不成立**，不作 S-6 依据。证据 `repo/spike/evidence/EMU-1/README.md` §4.3/§5.2、`emu1_boot.ps1`。x86_64 模拟器可承担 S-1-EMU（前端冒烟/主链路/窄屏/Chromium 数据，供兼容矩阵；**t6 webjs3 🚧 进行中**）与 S-2-EMU（需 t2 T001-X64 第二 ABI 产物；**t2 native1 🚧 进行中**，截至 t7 快照未落仓，S-2-EMU ⏸ 待 t2）；**arm64 运行期、国产 ROM 保活、多档位体积内存仍必须 arm64 真机**。t5 R4 探针（ledger3 🚧）在查 x86_64 模拟器跑 arm64 翻译的可行性与边界，**未出结论前不改判、不松动 R4**（见 §8.4、§8.5）。
- **决策请求表现状（t7 更新）**：§6 中 **D-3、D-4 已登记用户拍板**；仍待拍板的是 **D-5 / D-6 / D-7**，以及拍板后新暴露的**内嵌包×双 ABI 的体积口径、首发是否只发 arm64**（提请用户确认，本文件不代定）。本文不代任何一项拍板，不填未实测数值。

---

## 1. 评估基线

| 维度 | 内容 |
|---|---|
| 进度基线 | plan.html §5「M1 · 最小可用内核（对应 PRD G1/G2/G3/G6 → alpha）」任务表（T101–T115、依赖、估时）与 §11 里程碑摘要 |
| 验收基线 | PRD §2.1 产品目标 G1/G2/G3/G6 及判据；§6.3 设备能力工具表；§6.5 权限页 FR-PERM-*；§6.7 设置 FR-SET-*；FR-CAP-1..6；FR-ONB-1/2 |
| 仓库快照 | **t7 增补时**：`repo@008f221`（当前 HEAD，t3 T102-PREP 草案）及其前序 `repo@ad8fc42`（t1 EMU-1 实测落仓）、`repo@314c33d`（t4 简报落仓）、`repo@78dc4da`（vendored 源补录）、`repo@c343ef9`（T101-PREP）。本次 t7 增补将随 docs commit 入仓，最终 HEAD 以该 commit 为准；t4 初版快照为 `repo@78dc4da` |
| 可复核入口 | `repo/spike/evidence/`（T001、S-1a、T101-prep、EMU-1、S-3-prep、T102-PREP 等；t5/t6 新证据按其负责人落仓为准）；`repo/js/ledger/reports/`；`repo/engine/README.md`、`repo/engine/dist-payload-plan.md`、`repo/engine/build-engine.sh` + `repo/spike/evidence/T102-PREP/README.md`；`repo/docs/RUNBOOK-device.md`（t7 真机接入清单）、`repo/docs/SECURITY.md`、`ARCHITECTURE.md`、`decisions/D-3-engine-delivery.md`；`repo/spike/README.md`（状态速览） |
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
| **T302 前置** dist 进引擎包方案 | 定稿 v1.0：D1 把真实包 `@deepseek-ai/dsh-web-frontend`（最小 `package.json` + 发布载荷 `dist/`）注入引擎 `node_modules/`，零补丁、无 env、无参数，探针补「GET / 200 + 哈希资源 200」；D2 整树 `ATOMIC_MOVE`（fsync、`.installed` 最后写、`current` 原子替换、F1–F12 回滚矩阵）；D3 新建 `release-engine.yml`，独立 `build-dsh-web-dist` job。**R2 resolved** | **只是设计定稿**。t4 时（`78dc4da`）`release-engine.yml`/`build-engine.sh` 尚未落仓；**t7 更新**：t3 T102-PREP 已落仓 `008f221`（`build-engine.sh` 草案 + 真实 `release-engine.yml` 骨架 + 干跑夹具证据），但只是打包器干跑验证、**T102 正式出包未完成、无可安装引擎包/APK**，夹具实测值见 §8.2。D-3 用户已拍板内嵌（A）；设计 v1.0 对 A/B 都成立，不因拍板作废 | `engine/dist-payload-plan.md`（v1.0）；`spike/evidence/T102-PREP/` |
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
| **G1** 单 APK 首启 30s 内对话、无需 root/Termux/电脑（PRD §2.1） | 🔴 未具备 | 无 APK、无 Kotlin 壳/引擎服务/WebView 壳/引导；全部运行期未实测；D-3 已拍板内嵌（首启装载出厂包，实现未做）；无真机 |
| **G2** 设备能力与 DSH-Android 对齐（PRD §2.1、§6.3） | 🔴 未具备 | T104/T106 未开工；Shizuku/自连 ADB/后台屏按 plan 属 M2，与 M1「对应 G2」的门禁口径需确认；无真机 |
| **G3** 权限页与 DSH-Android 一致（PRD §2.1、§6.5 FR-PERM-*） | 🔴 未具备 | T109 未开工；Shizuku 卡/ADB 卡/保活引导/白名单含 M2 任务，完整 G3 不能只靠 T109；无真机与 ROM 实测；保活/白名单设备清单已备 `docs/RUNBOOK-device.md` §4（未执行） |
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
- T102 正式出包（T104 依赖）：t4 时点（`78dc4da`）只有方案 v1.0；**t7 更新**：t3 T102-PREP 脚本草案已落仓 `008f221`，但只干跑夹具、不是可安装引擎包，T102 正式仍未产出（t10 计划接续）。
- 真机执行条件：已连接设备、运行时权限授予、可发消息的模型凭据/测试模型；工具结果回到 WebUI 的观测。

**谁阻塞**
- **硬缺口 R4**：无 arm64 真机 → 「真机跑通」拿不到证据。模拟器口径不计入字面「真机跑通」，也不覆盖 arm64 运行期。
- **前置依赖**：T102 正式产出未完成；T104/T106 尚无 owner、未开工（需要 Kotlin/JS 投入，plan 估 9d + 5d），属工作量/资源缺口。
- **口径未钉死**：14 条清单（与 PRD FR-CAP-1 8 条口径的关系）待负责人/QA 确认。
- D-4 已由用户拍板 minSdk **Android 12 / API 31**（不再待定），目标系统门槛为 Android 12–16；不阻止能力桥编码，但影响验收设备。D-3 已拍板内嵌，不直接卡 T104 代码，但验收所依赖的整包产出形态为「内嵌引擎包的 APK」。

### 3.2 G1 — 单 APK 跑完整 DSH Web，App 内 WebView，无需 root/Termux/电脑

**判据原文**
- PRD §2.1 G1：「安装后首启 → **30 秒内**可发消息并看到回复；App 内不需外链浏览器」；相关 FR-ONB-1（任一步可跳过、引导完成后 30s 内可发第一条消息）、FR-ONB-2（第 1 步后立即拉起引擎、失败给可复制诊断摘要）。
- plan §11 M1 出口：「alpha 内部包，**10 条主流程通过**」。

**已具备**
- 可构建的前端 dist（S-1a）；可组合的 `dsh-mobile` bundle/profile 草案，主机侧 35/35 终态行校验（T101-PREP）；arm64 libnode 交叉编译产物与 N-API 导出表对齐（T001，构建机侧）；台账与补丁门 PASS（T002/PATCH-1）；进程图/安全边界/许可文档（T114）；D-3 决策简报已备，**用户已拍板内嵌（见 §6/§8.3）**。第二波新增：EMU-1 x86_64 模拟器功能口径 Go（`ad8fc42`）与 T102-PREP 脚本草案 `008f221` 只是主机/模拟器前置，不是 G1 的 APK 或真机证据。
- `engine/dist-payload-plan.md` v1.0 给出 `release-engine.yml` 的三段流水线设计与回滚矩阵，可作 T102/T103 的实现输入。

**缺什么**
- **Android 端零实现**：`android/` 只有占位 README（t7 复核仍未变）。T103 引擎服务（多版本目录 + `current` 指针、环境变量、`mobile-env.cjs`、`--no-open`、`--port 0` 回报 entryUrl、连续 20 次启停无残留）、T107 WebView 壳（状态机、token 注入、返回/手势/边到边/IME insets、渲染进程死亡重建）、T110 引导流、T111 崩溃恢复与重启策略、T112 前台服务通知，均未开工/未验收；T102 正式引擎打包、manifest、确定性 zip 与体积报告也未产出（已有打包器脚本草案与夹具干跑，非正式包）。
- **没有任何 APK**：G1 的「30 秒内可发消息并看到回复」没有可测对象，仓库内无任何首启耗时实测值——本文件不填。
- **全部运行期证据为空**：libnode 未在设备 dlopen；引擎未在安卓 bionic 起；WebView/Chromium 未加载过 dist；无真机对话记录（S-1、S-2 均未执行实测）。
- D-3 已由用户拍板：**最终 APK 内嵌引擎包（方案 A），非首启下载**（用户原话见 §8.3）。T102 产出形态、T103 首次装载/解压出厂包状态机、T110 首启进度/失败文案均须按内嵌方向实现；截至 t7 这些实现仍未开始，体积预算风险见 §8.3。
- 验收口径：「10 条主流程」清单未见明文，需负责人/QA 在 alpha 验收前确认。

**谁阻塞**
- **硬缺口 R4**：30 秒首启、真机对话、无外链浏览器、主流程都必须真机实测；当前无设备。
- **D-3 已拍板、实现仍缺**：用户 2026-12-23 选定内嵌 APK；不再卡在「待拍板」，但 T102 正式包形态/变体与体积口径、T103 首次装载、T110 首启引导、S-6 口径均尚未落地（详见 §6、§8.3）。
- **未投入的工作**：T102-PREP 草案已落仓 `008f221`、正式出包待 t10；T103、T107、T110、T111、T112 无实现、未验收；T101 真机出口（无 GPU/低内存机型可启动）未验收。
- **EMU-1 已功能口径 Go（t7 更新）**：S-1-EMU（t6 webjs3 🚧 进行中）与 S-2-EMU（待 t2 产物）的模拟器口径只能给前端/引擎早期信号；**没有 APK 与壳实现，不能关闭 G1**。EMU-1 功能 Go 也不等于 G1 的首启 30s/对话目标达成（其冷启动 +69s 是模拟器 boot，非 App 首启对话耗时）。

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
- T104/T106 无 owner 未开工；T104 依赖 T102 正式产出。D-4 已由用户定为 minSdk **API 31（Android 12）**，目标系统/权限行为矩阵为 Android 12–16；D-3 已定为内嵌包，不直接卡能力桥开发，但 T104 验收依赖内嵌引擎包的正式产出。

### 3.4 G3 — 权限配置页与 DSH-Android 一致

**判据原文**
- PRD §2.1 G3：「同一套 14 项 + Shizuku 卡 + 自连 ADB 卡 + 保活引导 + 通知 App 白名单」；判据「§6.5 的 FR-PERM-* 全绿；国产 ROM 体检覆盖」。
- PRD §6.5：原生页，数据源 = `PermissionCatalog.all`（沿用 14 项语义：notifications / battery / files / accessibility / notif_access / exact_alarm / dnd / write_settings / location / bg_location / bluetooth / comms / termux / overlay）；FR-PERM-1 页面结构 1:1 对齐 `PhoneSection`（权限卡 → 更多（通知 App 白名单、ROM 保活）→ Shizuku 卡 → 自连 ADB 卡 → 后台屏开关），验收「逐项截图比对通过」。

**已具备**
- 规格与数据源定义已在 PRD §6.5 / FR-PERM-*；`docs/SECURITY.md` §4 给出授权分层与 `dangerous` 总要确认的安全边界。**没有实现、没有截图、没有 ROM 实测。** 第二波新增 `docs/RUNBOOK-device.md` §4 逐厂（小米/华为/OPPO/vivo/三星）保活/省电白名单的候选路径、取证命令与空登记表——只是未执行的设备清单，候选路径未经真机核验，不等于官方 S-5 权限深链完成。

**缺什么**
- T109（4d，plan 表列依赖「—」）：原生权限页、`PermissionCatalog.all` 14 项与状态点、授予/永久拒绝「打开系统设置」、`onResume` 重算、从系统页返回自动继续挂起调用、受限设置人工确认提示；`PermissionCatalog` 与 `locales_config.xml` 一致性单测（PRD DoD 质量项）。
- 与上游 DSH-Android `PhoneSection` 的逐项截图比对、国产 ROM 体检与可执行修复提示。
- FR-PERM-1 结构里的 Shizuku 卡、自连 ADB 卡、保活引导、后台屏开关、通知 App 白名单由 M2（T201–T205）承接，M1 只有 T109；授权卡从 WebView 跳到原生授权页依赖 T105 控制副通道/T108 深链，二者未开工（T105 依赖 S-4、T103；S-4 未实测）。

**谁阻塞**
- **硬缺口 R4**：运行时权限、受限设置（无障碍、通知使用权）、系统页跳转、永久拒绝行为、逐项截图、国产 ROM 体检都必须在真机/对应 ROM 上做；x86_64 模拟器的原生系统页也不能替代真机 ROM 覆盖。
- **口径待确认**：G3 判据包含 Shizuku/ADB/保活等 M2 内容，plan M1 只排了 T109。与 G2 同理，需负责人确认 M1 alpha 的 G3 是「T109 的 14 项权限页」还是「整个 FR-PERM-* 全绿」。
- T109/T105/T108 无 owner 未开工；D-4 已由用户定为 minSdk **API 31（Android 12）**、覆盖目标 Android 12–16，权限行为随 ROM/版本不同的实测仍待真机，WebView 版本数据由 S-1/S-1-EMU 继续采集供兼容矩阵与降级口径；D-3 不直接卡权限页；D-5 的 android-settings 插件是设置页增强，不是权限页前置，仍未决。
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
- **T115 未开工、无 owner**，且依赖 T104（能力桥与工具链）；D-5 仍待拍板，决定 T403 客户端插件是否进首发（不阻塞 T115，但影响 FR-SET-4 是否纳入首发验收）；D-6 仍待拍板，决定远端 host/终端是否延期，只影响后续范围，不直接卡 M1 的 T115；D-4 已定 minSdk API 31，目标 Android 12–16，WebView 兼容下限继续由 Chromium 实测数据支撑（不预填）。

### 3.6 里程碑整体：alpha 内部包 + 10 条主流程通过

- **已具备**：无 alpha 包、无主流程实测记录。
- **缺什么**：可安装的 alpha APK（依赖 T102 正式出包 + Android 壳实现）；「10 条主流程」的逐条清单、步骤与实测记录在仓库内未见明文，需负责人/QA 在验收前钉死。plan/PRD 各里程碑摘要与验收口径也需一致（见 §3.3–3.5 的 G2/G3/G6 范围问题）。
- **谁阻塞（t7 更新）**：**R4 真机 + 全部 M1 实现未投入**（Android 端零实现、无 APK）；口径类未决项为「14 条工具/10 条主流程」清单与 G2/G3 范围，D-5/D-6/D-7 仍待定。D-3/D-4 已由用户拍板，不再是阻塞项；但按拍板落地内嵌 APK + minSdk 31 的实现工作全部尚未开始。

---

## 4. M1 工作包现状（T101–T115，对照 plan §5）

> t4 初始状态到 `78dc4da`；**t7 增补已把第二波相关行更新到 `008f221` 快照**（t1 EMU-1 `ad8fc42`、t3 T102-PREP `008f221`、t2 进行中、t5/t6 进行中、t7 本卡、t9–t12 见 §8.6 与看板）。估时/依赖取自 plan §5 M1 表；D-4 拍板后目标区间为 Android 12–16。plan 未逐卡指派到当前团队成员；「无 owner」= 尚未见任务分派或代码，不等于永久无人做。

| 任务 | 估 / 依赖（plan） | 本快照状态 | 主要卡点 |
|---|---|---|---|
| T101 bundle-mobile profile | 3d / S-2,S-3,T002 | 🟡 仅 T101-PREP 主机侧部分（`c343ef9`） | 缺 S-1/S-2 真机证据；出口「无 GPU/低内存机型可启动」未验收；无 T101 owner |
| T102 build-engine.sh（确定性 zip + manifest + 体积报告） | 2d / T101 | 🟡 **T102-PREP 脚本草案已落仓 `008f221`（t3 ✅，ledger3）；T102 正式出包未完成**（后续由 t10 在 t5/t2 后做真实出包体积账） | 草案≠T102：干跑只用人工夹具（夹具 `engine.zip` 511,321 B ≠ 真实引擎体积预估）；真实装配/取回 T001 产物是脚本内故意失败的 TODO，未在真机装；D-3 已由用户拍板内嵌 APK，最终包形态/是否双 ABI 及体积口径待确认 |
| T103 引擎服务（多版本目录、current、--no-open、--port 0） | 3d / T001,T101 | 🔴 未开工 | 依赖 T101；D-3 已拍板内嵌：首启按装载/解压出厂 `engine.zip` 的状态机实现（非下载）；R4 真机；无 owner |
| T104 能力桥 + plugin-device（含 0.3 工具链适配） | 9d / T102,T002 | 🔴 未开工 | R4；T102 正式未出；14 条口径未钉死；无 owner |
| T105 控制副通道 plugin-host（/android/host/*、RPC、授权卡事件） | 4d / S-4,T103 | 🔴 未开工 | S-4 未实测、T103 未开工；G2/G3 的跳转与授权卡依赖它 |
| T106 plugin-guard 0.3 化（hardline、预算、审批、dangerous 确认） | 5d / T104 | 🔴 未开工 | 依赖 T104；R4 真机；无 owner |
| T107 WebView 壳（状态机、token 注入、insets、渲染重建） | 6d / T103 | 🔴 未开工 | T103；D-4 已定 minSdk API 31（Android 12 起），WebView 低内核降级待 Chromium 实测；R4；无 owner |
| T108 深链 dshdroid://…（权限/引擎/诊断/设置） | plan 表该行数值/依赖在抽取件中缺失 | 🔴 未开工 | 依赖 T105/T107 等实际贯通；口径/估时待按 plan 原表核对 |
| T109 权限页 1:1（PermissionCatalog 14 项 + 更多、刷新） | 4d / plan 表列「—」 | 🔴 未开工 | R4；G3 范围口径；无 owner |
| T110 引导流（登录/key → 增强能力可跳 → 权限速览 → 就绪） | 3d / T107 | 🔴 未开工 | T107；T105/T109 联动；D-3 已定内嵌，首启步骤/进度/失败页按出厂包装载口径实现（无首启下载阶段） |
| T111 崩溃恢复与重启策略（退避、熔断、安全模式、日志轮转） | 4d / T103 | 🔴 未开工 | T103；R4 真机；无 owner |
| T112 前台服务通知 + FOREGROUND_SERVICE_SPECIAL_USE | 1d / T103 | 🔴 未开工 | T103；需 Android 12–16 真机/系统验证通知合规 |
| T113 i18n zh/en/ru + locale 一致 | 1.5d / T107,T109 | 🔴 未开工 | T107/T109；LocaleConfig 一致性测试 |
| T114 文档 SECURITY/ARCHITECTURE/NOTICE + Upstream-Commit 约定 | 1.5d / — | ✅ 已完成（`6df3cb2`） | — |
| T115 plugin-extensions 精简 + 拆除 webOnly 门禁 | 4d / T104 | 🔴 未开工 | T104；G6 范围口径；D-5 影响 T403 首发；无 owner |

**观察（t7 更新）**：第二波（团队 dsh-mobile-m2，native1 / ledger3 / docs3 / webjs3 / emu17）在执行 t1–t12 的收口/探针/证据补强，属 M0 收尾与 M1 前置，不等于 M1 实现。截至 t7 快照：t1 EMU-1 ✅、t3 T102-PREP ✅、t4 简报 ✅；t2 T001-X64、t5 R4 探针、t6 S-1-EMU、t11 EMU-17 进行中；t8（看板 v3）、t9（libnode strip 体积实测，未测）、t10（T102 真实出包体积账）、t12（D-3/D-4 拍板文档落地）待启动/待调度。**plan M1 主体（尤其 Kotlin 壳层 T101/T103/T105/T107/T109/T110/T111/T112 与 JS 侧 T104/T106/T115）仍无实现 owner 与排期**。这是 M1 就绪度最大的「工作量缺口」，与 R4 的真机硬缺口相互独立；EMU-1 功能口径 Go、T102-PREP 草案与 D-3/D-4 拍板都不改变这一点。

---

## 5. 唯一硬缺口 R4：arm64 安卓真机

| 项 | 内容 |
|---|---|
| 缺什么 | **≥1 台可用的 arm64 安卓真机**（可接 adb / 开启调试；或等效的 ARM64 云真机实测通道）。t4 时本机 USB 无 ADB 设备、无线调试 5555 扫描无应答；宿主 AMD64，不能直接跑 arm64 guest。**t7 用户尚未答复设备来源，R4 仍开放**。M5 原矩阵口径为 ≥8 台 × Android 10–16；**D-4 已由用户拍板 minSdk Android 12（API 31），目标设备口径为 Android 12–16（API 31–36）**，M1 至少先有 1 台 arm64 真机起步 |
| 关闭它需要谁 | **用户/负责人提供真机或可用的云真机通道**（外部资源，不是 team 内某张卡能独立解除）。提供后：S-1 真机 WebView 实测、S-2 真机引擎 bionic 起服、S-3..S-6 真机用例才能开工；G1/G2/G3/G6 的真机验收也才有证据 |
| 为何模拟器不能替代（t7 更新） | ① **arm64 ABI 运行期**：t4 时 x86_64 模拟器跑不了 arm64 `libnode.so`，T001 arm64 产物的设备 dlopen/运行期只能 arm64 真机；**t7 时 t5 R4 探针（ledger3 🚧）正在实测 x86_64 模拟器上 arm64 翻译的可行性与边界，尚未出结论**——若结论为可行，也只可能为「arm64 运行期」提供模拟器口径的部分证据，不能替代 ROM/真机矩阵（见 §8.4/§8.5）；为模拟器另建 x86_64 ABI（t2）只作开发/模拟器口径，不回填真机；② **国产 ROM 保活/后台/权限页真实行为**（S-5、G3）需真 ROM；③ **多档体积/内存**（S-6）需不同档位真机；④ 「14 条工具真机跑通」与 G1 的 30 秒实测字面要求真机；⑤ 模拟器 `-gpu auto` 实为 SwiftShader/Lavapipe 软件渲染，无硬件 GPU/性能/S-6 代表性 |
| 模拟器能承担什么（t7 更新） | **t1 EMU-1 已实测并判 Go（仅功能口径）**：`sys.boot_completed=1`、首次冷启动 +69 s、WHPX usable、adb `emulator-5554 device`、GPU 实际软件渲染（SwiftShader/Lavapipe，非 host）。据此可按模拟器口径开工：**S-1-EMU**（前端静态冒烟/主链路/窄屏/Chromium 数据采集，供兼容矩阵；t6 webjs3 🚧 进行中）与 **S-2-EMU**（需先由 t2 T001-X64 `native1` 🚧 产出 x86_64 libnode；截至 t7 快照未落仓，S-2-EMU ⏸ 待 t2；按模拟器口径验证起服/端口/token/启停）。两者证据都必须标注「模拟器口径」，并列明仍需 arm64 真机的项；**不得据此关闭 R4、不得整体声称 S-1/S-2/S-3 完成；EMU-1 Go 性能口径不成立** |
| EMU-1 本快照状态（t7 更新） | 历史：第一版判定 `repo@78c846d` 仅技术路线成立、当时沙箱阻断冷启动未实测。**最新：t1 EMU-1 已完成实测落仓（native1，repo `ad8fc42`，证据 `spike/evidence/EMU-1/README.md` §4.3/§5.2、`emu1_boot.ps1` 及同目录原始文件 `accel-check.txt`/`boot-timing.txt`/`device-info.txt`/`emulator-boot.log`/`screen.png`）**——本地 `x86_64-35_r09.zip` 重解包、官方 emulator 37.3.10 稳定版替换不完整预览包、重建 AVD `dsh_x86_64` + platform-tools junction；非沙箱首次冷启动 07:58:37→07:59:46 **+69 s `sys.boot_completed=1`**，WHPX 10.0.22622 usable；`emulator-5554 device`（Android 15/API35/x86_64，1080×2400@420，WebView 124.0.6367.219）；GPU 实际 GLES SwiftShader + Vulkan Lavapipe 软件渲染，非 host（`-gpu host` 未测）。**判定 Go 仅功能口径，性能/硬件 GPU 口径不成立**。**这不是真机测值，不关闭 R4。** t2 已转为进行中；t11 EMU-17 在独立 AVD `dsh_api37` 上另做取证（不动 emulator-5554），其结论落仓前不写入本表 |

---

## 6. 决策请求表（D-3 / D-4 / D-5 / D-6 / D-7）

> **t7 更新**：本表原为决策请求。**D-3 与 D-4 已由用户于 2026-12-23 拍板**（经队长转达，原话见对应行）；这两行由「请求」改为「已拍板登记」，实施缺口/新暴露冲突照实写。**D-5、D-6、D-7 仍是请求，不是决定**；本文不替用户拍板，不给未决项预填答案。plan §10、PRD 正文、D-3 决策简报文件的同步由 t12 负责；在该同步落仓前，以用户拍板为最新口径。

| 决策 | 问题与当前状态 | 何时必须定 | 由谁定 / 技术输入 | 不定会卡哪张卡、哪项验收 |
|---|---|---|---|---|
| **D-3** | **首发包内嵌引擎包（方案 A） vs 首启下载（方案 B）**。**✅ 已由用户拍板（2026-12-23，经队长转达）**：用户原话「安卓版本最低我想支持到安卓12，**引擎我想包括在apk里**。」→ **选 A：引擎内嵌 APK，不是首启下载**。历史：决策前简报 [`docs/decisions/D-3-engine-delivery.md`](decisions/D-3-engine-delivery.md) 曾标「⏳ 待拍板」并有条件推荐 A；结论来自用户，不是把简报推荐当决定。简报文件状态/§7 记录及 plan §10、PRD 的同步由 t12 负责，本简报只登记决定与就绪度影响（§8.3） | **已拍板 2026-12-23**（原 plan §10 时点为 T102 出包后/T102 最终包形态冻结前；用户提前给出方向） | **用户拍板**；技术输入：T102/打包线（ledger3）出包与体积、t9 strip 实测、S-6 体积/内存实测 | **按已定 A 执行**：T102 正式产物形态为出厂内嵌引擎包并随 APK 打包；T103 首次启动按**装载/解压出厂包**实现（不再把首启下载/竞速/下载验签作为首启路径）；T110 首启引导不含联网下载阶段；S-6 口径与两变体实测待负责人按拍板收敛。**新暴露冲突**：内嵌使 PRD 的 ≤220MB 体积预算收紧（arm64 libnode 未 strip 实测 138,701,472 B；t9 strip 预期约 112MB 属估算未实测；双 ABI 使包体再翻倍），**首发是否只发 arm64、x86_64（t2）是否仅限开发/模拟器、体积口径如何确认，需向用户提请确认，本文件不代定**。仍卡正式出包/首次装载/引导的实现与真机验收；不卡 T104 能力桥代码本身 |
| **D-4** | **minSdk**：t4 时为「⏳ 待 S-1 Chromium 实测数据，minSdk 未定」（原问题：minSdk 29 是否保留）。**✅ 已由用户拍板（2026-12-23，经队长转达）**：用户原话「**安卓版本最低我想支持到安卓12**，引擎我想包括在apk里。」→ **minSdk = Android 12 = API 31**；目标系统/兼容矩阵为 Android 12–16（API 31–36），不再预设 29，也不再把 WebView Chromium 数据当作 minSdk 的前置。**参数区分**：`minSdk=31` 是 APK 构建参数；T001/T001-X64 libnode 的 NDK 目标 API 26 是 native 编译参数，产物不作废、不需重编（向前兼容，按 t12 口径） | **已拍板 2026-12-23**（原 plan §10：S-1 结束立即定；现用户已提前给定）。manifest/构建脚本的 minSdk 31 配置、PRD/plan 等全仓旧口径同步由 t12 落地；截至 t7 本文件定稿尚未修改构建配置 | **用户拍板**；技术输入：t2 已保留 `ENGINE_NDK_API=26` 并规划独立 `APK_MIN_SDK=31`；Chromium/WebView 数据由 S-1/S-1-EMU 继续采集供兼容与降级口径 | **解除「minSdk 待定」阻塞**：按 API 31 落地构建配置；**T107 WebView 壳**的 minSdk/低内核降级与兼容基线、**T109/T201–T207** 的目标系统范围与权限行为矩阵、**S-6 选机范围**、M5 真机矩阵选型均以 Android 12–16 为口径（M5 ≥8 台、ROM 覆盖按 PRD L633 原文执行；三星兼容/矩阵口径保留）。低 Android 版本（如 API 26–30）不属最低支持范围，不得再列作承诺机型；WebView 版本数据仅作兼容/降级与实测登记。不阻塞 T104/T106 编码，但影响其验收设备；真机实测仍为零 |
| **D-5** | **`@dshdroid/android-settings` 客户端插件（T403）是否进首发**。plan §10 待决；看板口径：T401 后评估。状态：未到决策时点、未决。它对应 FR-SET-4（P1 增强，官方 `ctx.slots` 扩展点，客户端半裸包名 + React 19 构建链风险 R3），不是 G6 的核心 P0 | **T401 后评估**（plan §10）；在 **M4 首发范围冻结 / T403 开工前**必须定。不属 M1 决策关键路径 | 负责人/用户拍板。技术输入：T401 SettingsTabsHost 落地后评估、T403 原型与前端构建链维护成本（R3，ledger3/JS 线成本评估） | 卡 **T403 是否开工/进首发**、FR-SET-4 是否纳入首发验收范围；影响「我们设置项的可见性与前端构建链维护成本」。**不卡 M1 的 T101–T115 与本次 alpha 出口**（T115 的 webOnly 门禁与插件可安装性是 FR-SET-7，不依赖 T403 决定） |
| **D-6** | **远程主机（SSH）、终端面板是否转为后续独立特性**（plan §10 原文）；两者都受「Node 运行时/原生模块边界」限制。状态：未到决策时点、未决。M0/S-3-PREP 已按 Android 不可用把 `terminal-controller`/`ui-sidebar-terminal` 等列为禁用候选（静态推导），T101-PREP 已落位为禁用行，这只说明当前草案不启用它们，不等于产品层决定延期 | **M4 结束**（plan §10）；在 **M4 范围/版本规划冻结前**定；若要减范围，越早确认越能省 M4 工作 | 负责人/用户拍板。技术输入：native1/JS 线关于 Node 运行时与原生模块边界的可行性评估；产品范围/版本规划 | plan §10 只写影响「版本规划」，**未点名具体任务卡**；不直接卡 M1 任何卡或 alpha 出口。若拖过 M4 结束，卡 **M4 范围/版本规划定稿**及终端/远端入口是否投入的取舍（相关壳层入口与面板范围无法冻结） |
| **D-7** | **引擎包发布位置：GitHub Releases（跟 DSH-Android 一致）还是自建发布服务 + 镜像**。plan §10 待决；看板旧口径写 M5，本简报与看板已按 **plan §10 原文「T302 前」**校正。状态：**未定、未到决策时点**。D-3 已由用户定为内嵌（A），原「若选 B 需提前定首启下载源」的分支不再适用，但 M3 引擎升级包（OTA）仍需分发源 | **plan §10：T302 前**（内嵌只改变首启路径，不取消 M3 升级链路所需的发布源） | 负责人/用户拍板。技术输入：发布/运维侧（私钥托管、镜像、国内可达性）；ledger3（T302 清单获取方案）；QA 对源可达性的实测 | 卡 **T302 清单获取与源配置**、**T302 之后 T303/T304 验签/下载器链路**的验收与 M3 升级分发。**不卡 M1 的 T101–T115 编码与本次 alpha 出口**，但决定后续升级链路，不应拖过 T302 |

### D-3 简报引用与拍板登记（不复制简报论证）

- 文件路径：**`repo/docs/decisions/D-3-engine-delivery.md`**（仓内相对路径 [`docs/decisions/D-3-engine-delivery.md`](decisions/D-3-engine-delivery.md)），2026-12-22 定稿的决策前简报，219 行；**截至 t7 本文件定稿，该简报正文仍是决策前基线**（顶部原标「⏳ 待拍板（未决）· …决策前简报，不是决策记录…」）。把它从「待拍板」更新为已拍板、补 §7 决策记录与全仓口径同步，由 **t12** 负责（不是本次 t7 改动范围）。
- **拍板登记（最新、优先）**：2026-12-23 用户经队长转达原话「安卓版本最低我想支持到安卓12，引擎我想包括在apk里。」→ **D-3 选内嵌 APK（A）**。本简报按用户决定登记，不把决策简报的有条件推荐冒充用户决定；证据来源是用户答复（经队长 t12 转达），不是新的实测数据。
- 证据状态：仍无 APK 最终实测；T102-PREP 夹具干跑不是真实引擎包（§8.2）；T102 正式出包与 S-6 实测未完成；简报中除注明 S-1a 实测外的体积/内存数字均为 PRD/plan 目标或估算。本简报不填这些槽；D-3 拍板只决定方向，不使任何估算变成实测。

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
- 后续更新规则：t1 EMU-1 已回填真实测值（`ad8fc42`）；t3 T102-PREP 已落仓 `008f221` 并更新 §4；D-3/D-4 用户已拍板，D-3 简报 §7/状态与 plan §10/PRD 等全仓同步由 t12 负责；t5/t6/t2/t9/t10 落定后按 §8.5 回改对应句子；始终不改写已归档的历史判定，不补写未实测数值。

---

## 8. t7 增补：本波变化对缺口/决策的影响

> 本节是 **2026-12-23 第二波收口中（t7 定稿时）** 的增量快照。§0–§7 保留 t4 历史正文并已就地打 t7 更新标注；若两处文字不一致，以本节与各节「t7 更新」为准。只登记已落仓证据、已观察到的任务状态与用户已作出的决定；不把进行中任务写成完成，不给未实测项补数值。

### 8.1 EMU-1 功能口径 Go：关闭了哪条阻塞、没有关闭什么

- **变化**：t1 EMU-1 已由 native1 完成并落仓（repo `ad8fc42`，2026-12-23 08:03；证据 `spike/evidence/EMU-1/README.md` §4.3/§5.2 与同目录原始文件）。真实测值：本地 `x86_64-35_r09.zip` 重解包、官方 emulator 37.3.10.0 完整包替换不完整预览包、重建 AVD `dsh_x86_64` + platform-tools junction；非沙箱首次冷启动 07:58:37→07:59:46 **+69 s 时 `sys.boot_completed=1`**（wall 71 s）；`emulator -accel-check` exit 0，WHPX 10.0.22622 usable；`adb devices -l` 见 `emulator-5554 device`；Android 15/API 35/x86_64，1080×2400@420，WebView 124.0.6367.219；`-gpu auto` 实际 GLES SwiftShader Indirect + Vulkan Lavapipe **软件渲染**（非 host，`-gpu host` 未测）。判定 **Go 仅功能口径**（CPU WHPX 加速、GPU 软件渲染）。
- **已解除**：t4 时「冷启动未实测 / t1 未判 Go → S-1-EMU、S-2-EMU 被 t1 门挡」的阻塞。现 **S-1-EMU 由 webjs3（t6）按模拟器口径进行中**；**S-2-EMU 仍待 t2 T001-X64 产出 x86_64 libnode**（native1 t2 🚧，截至定稿未落仓），尚未开工。两项证据必须标注「模拟器口径」，不得据此整体声称 S-1/S-2 完成。
- **没有关闭 R4**：t1 是 x86_64 模拟器功能可用性证据，不是安卓真机测值；**唯一硬缺口仍是 ≥1 台 arm64 安卓真机**（用户尚未答复设备来源/云真机通道）。arm64 bionic 运行期、国产 ROM 保活/后台/权限页、多档体积内存与硬件 GPU/性能都必须真机；EMU-1 的 +69 s 是虚拟机系统首次冷启动，不是 G1 的 App 首启 30 s 指标，不能互相替代。t5 R4 探针（ledger3 🚧）尚在进行，结论落仓前不改变上述口径。
- **谁阻塞、怎么解**：R4 的设备来源/采购/借用由用户/负责人决定，团队不能自行取得设备；在设备到位前，可从 t5 探针获得翻译可行性的边界证据，并先做模拟器口径工作，但不得把这些写成真机通过。真机接入步骤见 [`RUNBOOK-device.md`](RUNBOOK-device.md)，逐项留空登记，无预填判定。

### 8.2 T102-PREP 只到脚本草案：T102 正式卡与真机口径未动

- **变化**：t3 T102-PREP 已由 ledger3 完成并落仓（repo `008f221`，7 个自有文本文件）：`engine/build-engine.sh`、`engine/tools/{dist-payload,engine-pack,make-dryrun-fixture}.mjs`、`engine/README.md` T102-PREP 节、`spike/evidence/T102-PREP/README.md`、`.github/workflows/release-engine.yml` 骨架。**这是出包脚本与干跑证据，不是正式引擎包交付。**
- **边界**：干跑用人工夹具（fixture；`engine.zip` 511,321 B、sha256 `967effff…` 等夹具值仅说明脚本能产出格式正确的归档）；载荷是合成文件，未取回真实 T001 libnode、未做真实装配；真实产物获取处为脚本内故意保留的 TODO；未产出可用 APK，未在真机装载/起引擎/测量。**夹具体积 ≠ 真实引擎体积预估，不是实测引擎体积。** 后续 t10（ledger3，📋 待 t5、t2）才做真实 libnode + 真 dist 出包与体积账；t9（native1，📋 待 t2）才做 strip 后体积实测，目前「strip 后约 112 MB」只是估算，不写实测值。
- **对 M1 缺口的影响：无实质变化。** T102 正式出包/包形态/内嵌 APK 装配仍未完成；T103/T104/T106/T107/T110 等能力卡状态不变（多数未开工）；T104 「14 条工具真机跑通」的 14 条口径仍未钉死且无真机/无能力桥实现，**不因脚本草案前进一格**。D-3 已定内嵌后，T102 的最终交付形态须按内嵌 APK 与 t12/后续实施口径收敛，干跑脚本不能当作已经符合最终形态。

### 8.3 D-3 / D-4 已拍板：从决策请求变为实施约束（新暴露的体积口径仍在确认）

- **用户决定（2026-12-23，经队长转达原话）**：「安卓版本最低我想支持到安卓12，引擎我想包括在apk里。」
  - **D-3 → 方案 A：引擎内嵌 APK**（不是首启下载）。原「⏳ 待拍板」结束；`docs/decisions/D-3-engine-delivery.md` 仍是决策前简报正文（t12 负责把它更新为已接受决策记录并同步 plan §10、PRD 等，不在 t7 范围）。实施影响：T102 出厂产物随 APK 打包；T103 首次装载/解压出厂包而非联网下载状态机；T110 首启引导无下载阶段；原「若 D-3 选 B 则提前定发布源」的 D-7 分支消失，但 D-7 对 M3 OTA 仍开放。**T102 正式出包、T103、T110、S-6 的实现/验证均未完成，拍板不等于任何一张卡完成。**
  - **D-4 → minSdk = Android 12 = API 31**。目标系统/兼容矩阵口径为 Android 12–16（API 31–36）；原「待 S-1 Chromium 实测再定、可能保留 29」结束；Chromium/WebView 数据继续供兼容/降级与实测登记，不再是 minSdk 的前置，也不能反向改写用户决定。`minSdk=31` 是 APK 构建参数；T001/T001-X64 的 libnode 以 NDK API 26 编译是 native 参数，不作废、不需重编（按 t12 口径）。**manifest/构建配置写入 minSdk 31、全仓旧口径同步与真机验证尚未完成（t12 📋 待调度；真机为 R4）。**
- **新暴露、需向用户提请确认（不在用户已说过的两句话内替用户扩权）**：选择内嵌使 PRD 的 **≤220 MB** APK 体积预算更紧——T001 README 已登记的 arm64 `libnode.so` 未 strip 体积为 138,701,472 B（约 132.3 MiB；该数为 T001 构建产物事实，不是 APK 体积）；若 strip 预期约 112 MB 则属 t9 估算、尚未实测；若同时内置 x86_64 第二 ABI 会使原生库体积再增加约一倍。因此 **「首发是否只发 arm64、x86_64 是否仅用于开发/模拟器口径、内嵌后接受多大众包」需要用户确认**；本文只登记问题和已知事实，不代替用户决定，也不填 APK/S-6 任何未测数值。
- **仍待用户拍板**：D-5（T403 是否进首发，T401 后评估/M4 前定，不卡 M1）、D-6（远端 host/终端是否转后续独立特性，M4 结束前定，不直接卡 M1）、D-7（发布源，T302 前定，卡 M3 升级链路）。完整「何时必须定/由谁定/不定卡哪张卡」见 §6。

### 8.4 t5 探针结论落仓后的回改占位（现在不预填结论）

- **当前事实**：t5「模拟器 arm64-v8a 翻译运行期是否可用」由 ledger3 执行，截至 t7 定稿为 **🚧 进行中、无落仓结论**。R4 仍为唯一硬缺口，§5 四行与 §0「模拟器路线不关闭 R4」保持现文；不把任务开跑、命令尝试或口头中间现象写成结论。
- **若 t5 结论为「翻译运行期可用，但仅限列明的条件」**：只需改写 §0「模拟器路线不关闭 R4」中的「x86_64 模拟器跑不了 arm64 libnode」，§3.1 T104 行的 R4 注，§5「为何模拟器不能替代」第①条（以及 §5「模拟器能承担什么」补充为可含 arm64 翻译的模拟器口径部分证据），§8.1 补该事实与证据路径；同时把 §5「缺什么」中可由翻译部分替代的项降级为「只给模拟器口径、仍需真机的项」并逐项列明。**不得改写 R4「唯一硬缺口」结论、不得把翻译等同于真机 bionic/ROM/性能、不得关闭 S-2 arm64 真机项或把 t2 的 x86_64 产物写成 arm64 真机证据。**
- **若 t5 结论为「不可用/不稳定/仅极小范围」**：§5 四行与 §0、§8.1 维持「必须 arm64 真机」的现文并可引用 t5 证据加强；R4 不松动；S-2 的 arm64 证据继续等真机，x86_64 产物只供模拟器口径开发。
- **若 t5 仍是进行中/失败未出证据**：保持 §8.4 现状，不改写其他句子，不把探针的中间状态写进 R4 结论。

### 8.5 其他在途产物的回改位置（到哪张卡落仓，改哪几句）

| 在途项 | 当前口径（截至定稿） | 落仓后需要回改的句子/位置 |
|---|---|---|
| t2 T001-X64（native1 🚧） | x86_64 第二 ABI 编译收尾中，未落仓、无正式验收测值；arm64 现有产物哈希不变；`engine/prebuilts/` 保持 gitignore | §0 末条、§1 快照、§4 观察与相关行、§5「模拟器能承担什么」、§8.1「S-2-EMU 待 t2」、§8.6；仅当产物与证据落仓才写 x86_64 体积/哈希/symbol 结果，再解锁 S-2-EMU（模拟器口径）；不得写 arm64 真机运行期 |
| t6 S-1-EMU（webjs3 🚧） | x86_64 模拟器上前端 dist 静态冒烟/窄屏/Chromium 版本采集进行中，无落仓结论；仅模拟器口径 | §3.4 G3（Chromium 实测数据只作证据，D-4 已定 API31）、§3.0 S-1 相关、§8.1/§8.6；不得写 S-1 整体完成或真机 WebView 通过；若采集版本与兼容现象有冲突，登记为兼容矩阵/降级问题交负责人，不自行改 minSdk |
| t9 libnode strip 体积（native1 📋 待 t2） | 未开始；不改现有未 strip 的哈希；「约 112 MB」为估算 | §6 D-3 行、§8.3 体积段、§8.6；只有实测原始输出落仓后才写 strip 后体积/压缩率/哈希，不能沿用估算值；它只决定压缩后体积事实，不替用户定首发 ABI |
| t10 T102 真实出包（ledger3 📋 待 t5、t2） | 未开始；T102-PREP 夹具干跑 ≠ 真实出包 | §4 T102 行、§8.2、§8.6；真实出包与体积报告落仓后把 T102 正式行从「🟡 仅草案」更新，写清真实 engine.zip 体积、压缩率、T103/T110 与内嵌 APK 口径；仍不等同真机装载或 M1 完成 |
| t11 EMU-17（emu17 🚧） | 独立 AVD `dsh_api37` 安装 Android 17/API 37 模拟器的冷启动取证进行中；不动 `emulator-5554`；尚未落仓结论 | §1 环境/快照（如需列）、§3.4 WebView/系统兼容证据、§8.6；只写实际落仓测值，仅作模拟器补充，不扩展 D-4 用户已定的最低版本口径、不关闭 R4/真机矩阵 |
| t12 用户拍板落地（docs3 📋 待调度） | 尚未修改 manifest/构建脚本/PRD/plan/D-3 简报；本简报与看板已登记用户口径，M1/Kotlin/JS 实现未动 | 完成后把 §6 D-3/D-4 行、§8.3、D-3 引用小节的「t12 负责、尚未同步」改为「已落地 commit …」，并复核 D-3 简报路径；同步前仍保留「文件仍是基线/配置未改」提示，不让读者误以为已实施 |

### 8.6 第二波任务状态与看板同步（t7 定稿时点）

| 任务 | 负责人 | 状态（落仓为准） | 对本简报/看板的同步 |
|---|---|---|---|
| t1 EMU-1 收口 | native1 | ✅ 完成，`repo@ad8fc42` | 看板 EMU-1/模拟器/进展/R4 行已按真实测值更新；功能口径 Go，性能口径不成立；不关闭 R4 |
| t2 T001-X64 | native1 | 🚧 进行中（尝试 2：编译收尾；依赖 t1 已满足） | 看板移出「待调度」，S-2-EMU 标 ⏸ 依赖 t2；未落仓不填测值 |
| t3 T102-PREP | ledger3 | ✅ 完成，`repo@008f221` | 看板 ✅；§4 T102 行保留「正式 T102 未完成」；不对夹具体积作真实引擎解读 |
| t4 看板 v2/repo 卫生/M1 简报 | docs3 | ✅ 完成（`314c33d` 简报；`78dc4da` 补录 `js/packages/` vendored 源） | 旧第二波署名校正；`js/packages/` 属 PATCH-1 漏 add 的 vendored 源已入仓，不进 .gitignore；`engine/prebuilts/` 仍忽略；`S-3-prep` 不动 |
| t5 R4 探针 | ledger3 | 🚧 进行中，无落仓结论 | 看板只登记进行中；§8.4 占位，不预判、不改写 R4 |
| t6 S-1-EMU | webjs3 | 🚧 进行中（依赖 t1 已满足），仅模拟器口径 | 看板 S-1-EMU 从 ⛔ 改 🚧 webjs3；不写 S-1 整体完成；D-4 已拍板不再等它 |
| t7 真机 RUNBOOK + 看板/M1 同步 | docs3 | ✅ 交付：新增 `docs/RUNBOOK-device.md`、本文件 §8、看板外部同步；随中文 docs commit 入仓 | 本文件与 RUNBOOK 同 commit；看板为 repo 外文件单独说明，不入仓 |
| t8 看板 v3 | docs3 | 📋 待 t7 完成 | 本卡不做 v3 盘点，不预写其结论 |
| t9 strip 体积口径 | native1 | 📋 待 t2 | 估算不写成实测；落地后回改 §6 D-3/§8.3 |
| t10 T102 真实出包 | ledger3 | 📋 待 t5、t2 | 夹具干跑不写成真实出包；落地后回改 §4 T102/§8.2 |
| t11 EMU-17（API 37） | emu17 | 🚧 进行中 | 看板登记进行中，不预填 API37 结果；仅补充模拟器证据 |
| t12 拍板落地 | docs3 | 📋 待调度 | 用户 D-3/D-4 已登记于 §6/§8.3；全仓同步未做，留给 t12，不在 t7 越权改 PRD/plan/构建配置 |

*简报完（t4 历史基线 + t7 就地增补）· 总状态：M1 未就绪——唯一硬缺口 R4 arm64 真机；M1 主体未开工（14 条工具真机跑通与 G1/G2/G3/G6 均未通过）；D-3＝内嵌 APK、D-4＝minSdk Android 12/API 31 已由用户拍板，落地仍待 t12 与实现；D-5/D-6/D-7 仍待拍板；内嵌×双 ABI 的体积/首发口径待用户确认。本文不替用户拍板，不含任何未实测数值。*
