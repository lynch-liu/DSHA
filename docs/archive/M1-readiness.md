# M1 就绪度简报（Alpha Readiness）

> **评估**：docs3 · 团队 DSHA-m2 · 任务 t4（初版基线）＋ **t7 增补（2026-12-23 第二波收口快照）**＋ **t12 拍板口径同步（2026-12-23）**；时区 Asia/Shanghai。
> **评估基线**：t4 初版定稿时 `repo` HEAD = `78dc4da`；需求基线 = `knowledge-base/plan.html` §5 M1 与 `docs/PRD-DSH-WebUI-Android.md` v0.9。**t12 已把 PRD 正文同步到 D-3/D-4 拍板口径（新增 §4.6，v0.9 同步注与 changelog）并把 `docs/decisions/D-3-engine-delivery.md` 更新为已拍板＋§7 决策记录；plan 正文仍由 plan 维护方回写。**
> **口径声明**：只把仓库内可复核的证据、或证据文件里已落下原始输出的测值写成「已实测」；计划/PRD 里的数字一律是**目标或估算**，不当作实测。本文件是就绪度评估与决策请求，**不替用户/负责人拍板，不填任何未实测数值**；用户 2026-12-23 的拍板只按原话登记，不替用户扩权或猜实现细节。
> **快照说明（t7 最新，优先于 t4 历史正文）**：t4 正文的基线是 `78dc4da`，当时 t1/t3 仍在进行、t2 阻塞、D-3/D-4 未决。**这些状态已变化**：t1 EMU-1 已实测落仓 `ad8fc42`（功能口径 Go）；t3 T102-PREP 草案已落仓 `008f221`；t2 T001-X64 进行中（native1）；t5 R4 探针进行中（ledger3）；t6 S-1-EMU 进行中（webjs3）；**用户已拍板 D-3＝引擎内嵌 APK、D-4＝minSdk Android 12（API 31）——D-4 的 minSdk 口径已被 D-11（2026-12-27）取代为 Android 14 / API 34**。后文已在相关句子就地更新；逐项变化、证据与回改占位以 **§8** 为准。t4 的历史评估段落保留用于追溯，不当作当前状态。
> **最新快照说明（t12，2026-12-23，优先于 t7 与 t4 正文）**：t7 写于第二波收口中段，其后状态已变化——**D-3/D-4 拍板口径已由 t12 落到 PRD 与 D-3 简报**（本文件 §6、§8.3 已改注）；**t14 主机实测取代 t7 时「strip 约 112 MB 属估算」的旧措辞**（实测 112,195,712 B；仍非成品 APK，证据落仓前为 ledger3 任务实测汇报）；t5/t6/t11/t9/t10 等任务后续状态与新增卡以 **看板 v3** 及各证据目录为准，本文件 §8.5–§8.6 是 t7 时点历史表，不当作实时任务板。**M1 就绪度总判定不变：🔴 未就绪；唯一硬缺口仍是 R4 arm64 真机；M1 主体实现未开工；D-5/D-6/D-7 仍待拍板；U-1（首发 ABI）仍待用户确认。** 增量与回改位置见 **§8.7**（t12）。

---

## 0. 一页结论

- **M1 目标（plan §5）**：最小可用内核，对应 PRD **G1 / G2 / G3 / G6 → alpha**；§5 M1 出口原文为「**14 条工具真机跑通；`capability/list` 快照测试通过**」，§11 里程碑摘要为「**alpha 内部包，10 条主流程通过**」。
- **已具备的只是 M0 底座 + 一台构建机上的主机侧产物**：
  - M0 六卡 **T001 / S-1a / T002 / PATCH-1 / T302 前置 / T114**，外加 **S-3-PREP**（纯静态推导，零实测）——逐项见 §2。
  - 第二波已落仓的 **T101-PREP**（`c343ef9`）：bundle/profile 草案 + 主机侧 `--dump-config` 35/35 校验——只证明主机上 profile 组合语义正确，**PREP ≠ T101，非安卓实测**。
- **总体判定：🔴 M1 未就绪，尚不能进入出口验收。**
  1. **唯一硬缺口 R4：没有 ≥1 台 arm64 安卓真机**（§5）。「真机跑通」、G1 的 30 秒首启对话、G3 的逐项截图与国产 ROM 体检都拿不到证据。
  > **t42 更正注（2026-12-23 午后，只增不改）**：「唯一硬缺口 R4」是 t7/t12 时点口径。**t15（`de29b4d`）已把 R4 的应用进程语义面实测关闭**（APK 应用进程 dlopen 全绿零 shim，见 §10.1-A1），R4 剩余缺口已细化为「真机性能/ROM/内存 + U-2 设备来源」残余项清单。**三分类重算见 §10.1**；本节历史断言保留作 t7/t12 时点记录。
  2. **M1 主体实现尚未开工**：`repo/android/` 只有占位 `README.md`，仓库内没有 Kotlin 壳、WebView 壳、能力桥、权限页实现，也**没有任何 APK 产物**；T101 真机验收、T102 正式出包、T103–T113、T115 均未完成。这是工作量/投入缺口，不是外部阻塞。
  3. **D-3、D-4 已由用户拍板（2026-12-23），不再是未决项；落地实现仍未完成**：**D-3＝引擎内嵌 APK**（不是首启下载）——T102 最终包形态、T103/T110 首启流程按内嵌方向实现，S-6 变体口径待负责人按拍板收敛；**D-4＝minSdk Android 12 / API 31（已被 D-11 取代，现行 minSdk Android 14 / API 34）**（推翻 t4 时「待 S-1 Chromium 数据」的旧状态）。拍板不等于代码已具备：T102 正式出包、T103 首次装载/解压出厂包、T110 首启引导仍未实现/未验收；内嵌×体积预算收紧、双 ABI 使包体翻倍的新冲突见 §8.3。D-5/D-6/D-7 仍未决、不在 M1 关键路径，见 §6。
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
| 已交付 | commit `c343ef9`。`files/bundles/DSHA/`（`package.json` + `cordis.patch.yml`，142 行、35 个目标行）、`files/dsh-home/profiles/DSHA/`（`package.json` / `cordis.yml` / 空 `cordis.patch.yml` 占位 / `pnpm-workspace.yaml`）；证据 `spike/evidence/T101-prep/`（`dump-config.out`、`verify-dump.out`、可重放 `verify-dump.mjs` / `run-dump.ps1`） |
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
- D-4 已拍板 minSdk **Android 12 / API 31（已被 D-11 取代，现行 Android 14 / API 34）**（不再待定，原口径），目标系统门槛为 Android 14–16；不阻止能力桥编码，但影响验收设备。D-3 已拍板内嵌，不直接卡 T104 代码，但验收所依赖的整包产出形态为「内嵌引擎包的 APK」。

### 3.2 G1 — 单 APK 跑完整 DSH Web，App 内 WebView，无需 root/Termux/电脑

**判据原文**
- PRD §2.1 G1：「安装后首启 → **30 秒内**可发消息并看到回复；App 内不需外链浏览器」；相关 FR-ONB-1（任一步可跳过、引导完成后 30s 内可发第一条消息）、FR-ONB-2（第 1 步后立即拉起引擎、失败给可复制诊断摘要）。
- plan §11 M1 出口：「alpha 内部包，**10 条主流程通过**」。

**已具备**
- 可构建的前端 dist（S-1a）；可组合的 `DSHA` bundle/profile 草案，主机侧 35/35 终态行校验（T101-PREP）；arm64 libnode 交叉编译产物与 N-API 导出表对齐（T001，构建机侧）；台账与补丁门 PASS（T002/PATCH-1）；进程图/安全边界/许可文档（T114）；D-3 决策简报已备，**用户已拍板内嵌（见 §6/§8.3）**。第二波新增：EMU-1 x86_64 模拟器功能口径 Go（`ad8fc42`）与 T102-PREP 脚本草案 `008f221` 只是主机/模拟器前置，不是 G1 的 APK 或真机证据。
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
- T104/T106 无 owner 未开工；T104 依赖 T102 正式产出。D-4 已由用户定为 minSdk **API 31（Android 12）→ 已被 D-11 取代（现行 API 34 / Android 14）**，目标系统/权限行为矩阵为 Android 14–16；D-3 已定为内嵌包，不直接卡能力桥开发，但 T104 验收依赖内嵌引擎包的正式产出。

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
- T109/T105/T108 无 owner 未开工；D-4 已由用户定为 minSdk **API 31（Android 12）→ 已被 D-11 取代（现行 API 34 / Android 14）**、覆盖目标 Android 14–16，权限行为随 ROM/版本不同的实测仍待真机，WebView 版本数据由 S-1/S-1-EMU 继续采集供兼容矩阵与降级口径；D-3 不直接卡权限页；D-5 的 android-settings 插件是设置页增强，不是权限页前置，仍未决。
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
- **T115 未开工、无 owner**，且依赖 T104（能力桥与工具链）；D-5 仍待拍板，决定 T403 客户端插件是否进首发（不阻塞 T115，但影响 FR-SET-4 是否纳入首发验收）；D-6 仍待拍板，决定远端 host/终端是否延期，只影响后续范围，不直接卡 M1 的 T115；D-4 已定 minSdk API 31（已被 D-11 取代，现行 API 34），目标 Android 14–16，WebView 兼容下限继续由 Chromium 实测数据支撑（不预填）。

### 3.6 里程碑整体：alpha 内部包 + 10 条主流程通过

- **已具备**：无 alpha 包、无主流程实测记录。
- **缺什么**：可安装的 alpha APK（依赖 T102 正式出包 + Android 壳实现）；「10 条主流程」的逐条清单、步骤与实测记录在仓库内未见明文，需负责人/QA 在验收前钉死。plan/PRD 各里程碑摘要与验收口径也需一致（见 §3.3–3.5 的 G2/G3/G6 范围问题）。
- **谁阻塞（t7 更新）**：**R4 真机 + 全部 M1 实现未投入**（Android 端零实现、无 APK）；口径类未决项为「14 条工具/10 条主流程」清单与 G2/G3 范围，D-5/D-6/D-7 仍待定。D-3/D-4 已由用户拍板，不再是阻塞项；但按拍板落地内嵌 APK + minSdk 34（D-11，2026-12-27 取代 D-4 的 31 口径）的实现工作全部尚未开始。

---

## 4. M1 工作包现状（T101–T115，对照 plan §5）

> t4 初始状态到 `78dc4da`；**t7 增补已把第二波相关行更新到 `008f221` 快照**（t1 EMU-1 `ad8fc42`、t3 T102-PREP `008f221`、t2 进行中、t5/t6 进行中、t7 本卡、t9–t12 见 §8.6 与看板）。估时/依赖取自 plan §5 M1 表；D-4 拍板后目标区间为 Android 14–16（D-11 已取代 D-4 的 Android 12 口径）。plan 未逐卡指派到当前团队成员；「无 owner」= 尚未见任务分派或代码，不等于永久无人做。

| 任务 | 估 / 依赖（plan） | 本快照状态 | 主要卡点 |
|---|---|---|---|
| T101 bundle-mobile profile | 3d / S-2,S-3,T002 | 🟡 仅 T101-PREP 主机侧部分（`c343ef9`） | 缺 S-1/S-2 真机证据；出口「无 GPU/低内存机型可启动」未验收；无 T101 owner |
| T102 build-engine.sh（确定性 zip + manifest + 体积报告） | 2d / T101 | 🟡 **T102-PREP 脚本草案已落仓 `008f221`（t3 ✅，ledger3）；T102 正式出包未完成**（后续由 t10 在 t5/t2 后做真实出包体积账） | 草案≠T102：干跑只用人工夹具（夹具 `engine.zip` 511,321 B ≠ 真实引擎体积预估）；真实装配/取回 T001 产物是脚本内故意失败的 TODO，未在真机装；D-3 已由用户拍板内嵌 APK，最终包形态/是否双 ABI 及体积口径待确认 |
| T103 引擎服务（多版本目录、current、--no-open、--port 0） | 3d / T001,T101 | 🔴 未开工 | 依赖 T101；D-3 已拍板内嵌：首启按装载/解压出厂 `engine.zip` 的状态机实现（非下载）；R4 真机；无 owner |
| T104 能力桥 + plugin-device（含 0.3 工具链适配） | 9d / T102,T002 | 🔴 未开工 | R4；T102 正式未出；14 条口径未钉死；无 owner |
| T105 控制副通道 plugin-host（/android/host/*、RPC、授权卡事件） | 4d / S-4,T103 | 🔴 未开工 | S-4 未实测、T103 未开工；G2/G3 的跳转与授权卡依赖它 |
| T106 plugin-guard 0.3 化（hardline、预算、审批、dangerous 确认） | 5d / T104 | 🔴 未开工 | 依赖 T104；R4 真机；无 owner |
| T107 WebView 壳（状态机、token 注入、insets、渲染重建） | 6d / T103 | 🔴 未开工 | T103；D-4 已定 minSdk API 31（Android 12 起）→ **已被 D-11 取代（现行 API 34 / Android 14）**，WebView 低内核降级待 Chromium 实测；R4；无 owner |
| T108 深链 dshdroid://…（权限/引擎/诊断/设置） | plan 表该行数值/依赖在抽取件中缺失 | 🔴 未开工 | 依赖 T105/T107 等实际贯通；口径/估时待按 plan 原表核对 |
| T109 权限页 1:1（PermissionCatalog 14 项 + 更多、刷新） | 4d / plan 表列「—」 | 🔴 未开工 | R4；G3 范围口径；无 owner |
| T110 引导流（登录/key → 增强能力可跳 → 权限速览 → 就绪） | 3d / T107 | 🔴 未开工 | T107；T105/T109 联动；D-3 已定内嵌，首启步骤/进度/失败页按出厂包装载口径实现（无首启下载阶段） |
| T111 崩溃恢复与重启策略（退避、熔断、安全模式、日志轮转） | 4d / T103 | 🔴 未开工 | T103；R4 真机；无 owner |
| T112 前台服务通知 + FOREGROUND_SERVICE_SPECIAL_USE | 1d / T103 | 🔴 未开工 | T103；需 Android 14–16 真机/系统验证通知合规 |
| T113 i18n zh/en/ru + locale 一致 | 1.5d / T107,T109 | 🔴 未开工 | T107/T109；LocaleConfig 一致性测试 |
| T114 文档 SECURITY/ARCHITECTURE/NOTICE + Upstream-Commit 约定 | 1.5d / — | ✅ 已完成（`6df3cb2`） | — |
| T115 plugin-extensions 精简 + 拆除 webOnly 门禁 | 4d / T104 | 🔴 未开工 | T104；G6 范围口径；D-5 影响 T403 首发；无 owner |

**观察（t7 更新）**：第二波（团队 DSHA-m2，native1 / ledger3 / docs3 / webjs3 / emu17）在执行 t1–t12 的收口/探针/证据补强，属 M0 收尾与 M1 前置，不等于 M1 实现。截至 t7 快照：t1 EMU-1 ✅、t3 T102-PREP ✅、t4 简报 ✅；t2 T001-X64、t5 R4 探针、t6 S-1-EMU、t11 EMU-17 进行中；t8（看板 v3）、t9（libnode strip 体积实测，未测）、t10（T102 真实出包体积账）、t12（D-3/D-4 拍板文档落地）待启动/待调度。**plan M1 主体（尤其 Kotlin 壳层 T101/T103/T105/T107/T109/T110/T111/T112 与 JS 侧 T104/T106/T115）仍无实现 owner 与排期**。这是 M1 就绪度最大的「工作量缺口」，与 R4 的真机硬缺口相互独立；EMU-1 功能口径 Go、T102-PREP 草案与 D-3/D-4 拍板都不改变这一点。

---

## 5. 唯一硬缺口 R4：arm64 安卓真机

> **t42 更正注（2026-12-23 午后，只增不改）**：本节标题与表格是 t7/t12 时点口径。t15（`de29b4d`）已实测关闭 R4 的**应用进程语义面**（dlopen 全绿零 shim），R4 从「唯一硬缺口」降级为具体残余项清单：**仍必须真机**的项（arm64 原生 bionic 运行期性能/ROM/内存、S-5 深链与国产 ROM 体检、S-6 多档体积内存、G1 30s 首启与 14 条工具真机跑通、M5 矩阵）与 **U-2 设备来源**（待用户）。**三分类完整重算与逐条反查依据见 §10.1**；本节历史正文保留。

| 项 | 内容 |
|---|---|
| 缺什么 | **≥1 台可用的 arm64 安卓真机**（可接 adb / 开启调试；或等效的 ARM64 云真机实测通道）。t4 时本机 USB 无 ADB 设备、无线调试 5555 扫描无应答；宿主 AMD64，不能直接跑 arm64 guest。**t7 用户尚未答复设备来源，R4 仍开放**。M5 原矩阵口径为 ≥8 台 × Android 10–16；**D-4 已由用户拍板 minSdk Android 12（API 31）→ 已被 D-11 取代（现行 Android 14 / API 34），目标设备口径为 Android 14–16（API 34–36）**，M1 至少先有 1 台 arm64 真机起步 |
| 关闭它需要谁 | **用户/负责人提供真机或可用的云真机通道**（外部资源，不是 team 内某张卡能独立解除）。提供后：S-1 真机 WebView 实测、S-2 真机引擎 bionic 起服、S-3..S-6 真机用例才能开工；G1/G2/G3/G6 的真机验收也才有证据 |
| 为何模拟器不能替代（t7 更新） | ① **arm64 ABI 运行期**：t4 时 x86_64 模拟器跑不了 arm64 `libnode.so`，T001 arm64 产物的设备 dlopen/运行期只能 arm64 真机；**t7 时 t5 R4 探针（ledger3 🚧）正在实测 x86_64 模拟器上 arm64 翻译的可行性与边界，尚未出结论**——若结论为可行，也只可能为「arm64 运行期」提供模拟器口径的部分证据，不能替代 ROM/真机矩阵（见 §8.4/§8.5）；为模拟器另建 x86_64 ABI（t2）只作开发/模拟器口径，不回填真机；② **国产 ROM 保活/后台/权限页真实行为**（S-5、G3）需真 ROM；③ **多档体积/内存**（S-6）需不同档位真机；④ 「14 条工具真机跑通」与 G1 的 30 秒实测字面要求真机；⑤ 模拟器 `-gpu auto` 实为 SwiftShader/Lavapipe 软件渲染，无硬件 GPU/性能/S-6 代表性 |
| 模拟器能承担什么（t7 更新） | **t1 EMU-1 已实测并判 Go（仅功能口径）**：`sys.boot_completed=1`、首次冷启动 +69 s、WHPX usable、adb `emulator-5554 device`、GPU 实际软件渲染（SwiftShader/Lavapipe，非 host）。据此可按模拟器口径开工：**S-1-EMU**（前端静态冒烟/主链路/窄屏/Chromium 数据采集，供兼容矩阵；t6 webjs3 🚧 进行中）与 **S-2-EMU**（需先由 t2 T001-X64 `native1` 🚧 产出 x86_64 libnode；截至 t7 快照未落仓，S-2-EMU ⏸ 待 t2；按模拟器口径验证起服/端口/token/启停）。两者证据都必须标注「模拟器口径」，并列明仍需 arm64 真机的项；**不得据此关闭 R4、不得整体声称 S-1/S-2/S-3 完成；EMU-1 Go 性能口径不成立** |
| EMU-1 本快照状态（t7 更新） | 历史：第一版判定 `repo@78c846d` 仅技术路线成立、当时沙箱阻断冷启动未实测。**最新：t1 EMU-1 已完成实测落仓（native1，repo `ad8fc42`，证据 `spike/evidence/EMU-1/README.md` §4.3/§5.2、`emu1_boot.ps1` 及同目录原始文件 `accel-check.txt`/`boot-timing.txt`/`device-info.txt`/`emulator-boot.log`/`screen.png`）**——本地 `x86_64-35_r09.zip` 重解包、官方 emulator 37.3.10 稳定版替换不完整预览包、重建 AVD `dsh_x86_64` + platform-tools junction；非沙箱首次冷启动 07:58:37→07:59:46 **+69 s `sys.boot_completed=1`**，WHPX 10.0.22622 usable；`emulator-5554 device`（Android 15/API35/x86_64，1080×2400@420，WebView 124.0.6367.219）；GPU 实际 GLES SwiftShader + Vulkan Lavapipe 软件渲染，非 host（`-gpu host` 未测）。**判定 Go 仅功能口径，性能/硬件 GPU 口径不成立**。**这不是真机测值，不关闭 R4。** t2 已转为进行中；t11 EMU-17 在独立 AVD `dsh_api37` 上另做取证（不动 emulator-5554），其结论落仓前不写入本表 |

---

## 6. 决策请求表（D-3 / D-4 / D-5 / D-6 / D-7）

> **t7 更新**：本表原为决策请求。**D-3 与 D-4 已由用户于 2026-12-23 拍板**（经队长转达，原话见对应行）；这两行由「请求」改为「已拍板登记」，实施缺口/新暴露冲突照实写。**D-5、D-6、D-7 于 2026-12-24 06:43 由用户拍板**（「①选A，②选A，③选A，④选A，⑤走 CI 重建」，登记见 [`docs/decisions/D-9-decisions-batch.md`](decisions/D-9-decisions-batch.md)）：D-5/D-6/D-7 由「请求」改为「已拍板登记」。本文不替用户拍板，只登记已拍板事实；plan §10、PRD 正文的同步由 plan/PRD 维护方执行。

| 决策 | 问题与当前状态 | 何时必须定 | 由谁定 / 技术输入 | 不定会卡哪张卡、哪项验收 |
|---|---|---|---|---|
| **D-3** | **首发包内嵌引擎包（方案 A） vs 首启下载（方案 B）**。**✅ 已由用户拍板（2026-12-23，经队长转达）**：原话「安卓版本最低我想支持到安卓12，**引擎我想包括在apk里**。」→ **选 A：引擎内嵌 APK，不是首启下载**（**D-11 补注：原话中「安卓版本最低…安卓12」的 minSdk 口径已被 D-11 取代为 Android 14 / API 34；「引擎内嵌 APK」部分不变**）。**t12 已同步**：决策简报 [`docs/decisions/D-3-engine-delivery.md`](decisions/D-3-engine-delivery.md) 顶部状态改 ✅、保留决策前基线并补 §7 决策记录；PRD §7 发布清单/§7.2 首发路径说明已按内嵌更新、§4.6 登记拍板口径；plan §10 待维护方回写 | **已拍板 2026-12-23**（原 plan §10 时点为 T102 出包后；用户提前给出方向） | **用户拍板**；技术输入：T102/打包线（ledger3）出包与体积、t14 主机 strip/压缩实测、S-6 体积/内存实测 | **按已定 A 执行**：T102 最终产物为出厂内嵌引擎包并随 APK 打包；T103 首次启动按**装载/解压出厂包**实现（不实现首启下载分支）；T110 首启引导不含联网下载阶段。**t14 主机实测（ledger3 报，非成品 APK）**：arm64 libnode 未 strip 138,701,472 B；NDK r30 strip 后 112,195,712 B；双 ABI 两份都 strip 已 224,391,424 B，超 220 MB（十进制）4.39 MB，加 dist 0.858 MB 超 5.25 MB，不含引擎 JS 与壳 → **双 ABI 内嵌 + ≤220 MB 不成立**；单 ABI 未 strip 含 dist 139.56 MB（余 81.30 MB），**引擎 JS 包 X 仍无实测**。**U-1 首发 ABI 待用户确认**（队长建议首发仅内嵌 arm64、x86_64 只作开发/CI，不写成已决）。仍卡 T102 正式出包/首次装载/引导的实现与真机验收；不卡 T104 能力桥代码本身 |
| **D-4** | **minSdk**：t4 时为「⏳ 待 S-1 Chromium 实测数据，minSdk 未定」。**✅ 已由用户拍板（2026-12-23，经队长转达）**：原话「**安卓版本最低我想支持到安卓12**，引擎我想包括在apk里。」→ ~~**minSdk = Android 12 = API 31**~~ → **D-11（2026-12-27）：minSdk = Android 14 = API 34**；目标系统/兼容矩阵为 Android 14–16（API 34–36），不再预设 29，也不再把 WebView Chromium 数据当作 minSdk 的前置。**参数区分**：`minSdk=34`（D-11）是 APK 构建参数；T001/T001-X64 libnode 的 NDK 目标 API 26 是 native 编译参数，产物不作废、不需重编。**t12 已同步**：PRD 术语/非目标/AD-9/FR-ENG-1/FR-UI-10/files 权限行/FR-AUTO-1/§7 清单示例/§8 兼容/§8 风险 R-1/R-10/Q-6/M0 注/真机矩阵/新增 §4.6 已改为 Android 14+、minSdk 34；D-3 简报 §1.3/§4.6 引用同步 | **已拍板 2026-12-23**（原 plan §10：S-1 结束立即定；现用户已提前给定）。**构建配置仍未写入**：`repo/android/` 目前只有 README，尚无 `build.gradle.kts` 可设 `minSdk = 34`（D-11 口径，不得把文档同步写成代码已具备）；plan 待维护方回写 | **用户拍板**；技术输入：t2 已保留 `ENGINE_NDK_API=26` 并规划独立 `APK_MIN_SDK=34`（D-11）；Chromium/WebView 数据由 S-1/S-1-EMU 继续采集供兼容与降级口径 | **解除「minSdk 待定」的文档口径阻塞**：按 API 34 落地构建配置（API 31 口径已被 D-11 取代）；**T107 WebView 壳**的 minSdk/低内核降级与兼容基线、**T109/T201–T207** 的目标系统范围与权限行为矩阵、**S-6 选机范围**、M5 真机矩阵选型均以 Android 14–16 为口径（M5 ≥8 台、ROM 覆盖按 PRD 执行）。低 Android 版本（如 API 26–30）不属最低支持范围，不得再列作承诺机型；WebView 版本数据仅作兼容/降级与实测登记。不阻塞 T104/T106 编码，但影响其验收设备；真机实测仍为零 |
| **D-5** | **`@dshdroid/android-settings` 客户端插件（T403）是否进首发**。**✅ 已拍板（2026-12-24 06:43，经队长转达）：A：进首发**——客户端半裸包名 + React 19 构建链维护成本（R3）照单接受，FR-SET-4 纳入首发验收；决策简报 [`docs/decisions/D-9-decisions-batch.md`](decisions/D-9-decisions-batch.md)；T401 SettingsTabsHost 落地后按既有评估流程执行 | **已拍板 2026-12-24**（原 plan §10：T401 后评估；用户提前给出方向） | **用户拍板**；技术输入：T401 SettingsTabsHost 落地后评估、T403 原型与前端构建链维护成本（R3，ledger3/JS 线成本评估） | **按已定 A 执行**：T403 进首发、FR-SET-4 纳入首发验收；不卡 M1 的 T101–T115 与本次 alpha 出口（T115 的 webOnly 门禁与插件可安装性是 FR-SET-7，不依赖 T403 决定） |
| **D-6** | **远程主机（SSH）、终端面板是否转为后续独立特性**（plan §10 原文）；两者都受「Node 运行时/原生模块边界」限制。**✅ 已拍板（2026-12-24 06:43，经队长转达）：A：保留在 M4 范围，不延期**——但如实登记技术边界：node-pty 原生模块真机不可加载（glibc 依赖，ERR_DLOPEN_FAILED 已复验两次），终端功能实现需以 JS 侧替代方案或降级路径为前提，不以原生 pty 为默认 | **已拍板 2026-12-24**（原 plan §10：M4 结束前定；用户提前给出方向） | **用户拍板**；技术输入：native1/JS 线关于 Node 运行时与原生模块边界的可行性评估；产品范围/版本规划 | **按已定 A 执行**：远端 host + 终端面板保留在 M4 范围；plan §10 回写；终端/远端入口在 M4 范围冻结时按 JS 侧替代方案口径规划 |

> **⚠️ 内存红线实测登记（t31，2026-12-24，如实单列；负责人拍板项，不代拍）**：t31 真机验收（`283f026`）机器可采项全过（安装 Success/真·首屏 12.1s/10 轮启停 10/10 OK avg 549ms/crash 零/权限矩阵机器口径有效/OEM Doze 双档+无后台限制+5/15min 存活）。**内存红线：PRD 目标 RSS ≤300MB，t31 实测 480–728MB 均超线**——驱动项：Node native heap 61MB + WebView Graphics 80MB + 292.6MB 载荷闭包上限。**✅ 已拍板（2026-12-24 06:43，经队长转达）：A：功能优先，先接受超线，内存专项进 M2 backlog**——M1 功能口径不阻塞，超线事实登记为已知口径修订；PRD 内存预算行需按真机实测修订（落 PRD 由 docs/PRD 维护方执行，M2 内存专项卡负责治理）。历史快照行「真机三档仍缺」已过时（t60 `bfc8bc8` 已入真机内存三档），看板 §三 S-6 行已按追加式补注。
| **D-7** | **引擎包发布位置：GitHub Releases（跟 DSH-Android 一致）还是自建发布服务 + 镜像**。**✅ 已拍板（2026-12-24 06:43，经队长转达）：A：GitHub Releases**——跟 DSH-Android 一致；国内可达性为已知风险如实登记（R-14 厂商拦截另计），M3 OTA 链路按此源配置，T302 前如实测不达标再按 plan §10 复评自建镜像 | **已拍板 2026-12-24**（原 plan §10：T302 前；用户提前给出方向） | **用户拍板**；技术输入：发布/运维侧（私钥托管、镜像、国内可达性）；ledger3（T302 清单获取方案）；QA 对源可达性的实测 | **按已定 A 执行**：T302 清单获取与源配置按 GitHub Releases 落地；T303/T304 验签/下载器链路按此源验收；M3 升级分发链路源已定；不卡 M1 的 T101–T115 编码与本次 alpha 出口 |
| **D-8** | **✅ 已拍板（2026-12-23 19:53，用户）**：① **项目名与 App 名统一为 DSHA**（「DSHA」「DSHA」弃用作项目名；引擎 profile 名 `DSHA` 是技术标识符不改名；App 包名建议 `com.dsha.app` 提请 M1 壳层开工时定）；② 三条目标复核：插件/皮肤可安装（既有 G5 确认）、**Shizuku+无障碍授权后进行手机操作（新增能力项，桌面 cua 的安卓等价物，需规划 spike+M1+ 里程碑，集成方式留 M1+ 规划不代拍）**、**后台运行/定时任务唤醒 app 照常跑（S-5 保活实测范围，OnePlus OxygenOS 纳入）** | 决策简报 [`docs/decisions/D-8-naming-and-goals.md`](decisions/D-8-naming-and-goals.md)；PRD §2.1 G7/G8、§4.6、FR-CAP-7 已同步；**Shizuku 集成方式与无障碍服务形态无技术方案**（M1+ 规划）；S-5 保活未实测 |

### D-3 简报引用与拍板登记（不复制简报论证）

- 文件路径：**`repo/docs/decisions/D-3-engine-delivery.md`**（仓内相对路径 [`docs/decisions/D-3-engine-delivery.md`](decisions/D-3-engine-delivery.md)）。2026-12-22 原稿 219 行为决策前简报；**t12 已于 2026-12-23 同步**：顶部状态改「✅ 已拍板（选 A）」，§0/§4.2/§4.3/§5/§6 加拍板后回读，保留 §0–§6 决策前论证作基线，§7 填为决策记录，补 t14 主机数据并明示非 APK 实测。原「待 t12」只是 t7 历史状态。
- **拍板登记（最新、优先）**：2026-12-23 用户经队长转达原话「安卓版本最低我想支持到安卓12，引擎我想包括在apk里。」→ **D-3 选内嵌 APK（A）**（**D-11 补注：其中 minSdk 口径「安卓12」已被 D-11 取代为 Android 14 / API 34；引擎内嵌部分不变**）。本简报按用户决定登记，不把决策简报的有条件推荐冒充用户决定；证据来源是用户答复（经队长 t12 转达），不是新的实测数据。
- 证据状态：仍无 APK / 正式 `engine.zip` 最终实测；T102-PREP 夹具干跑不是真实引擎包（§8.2）；T102 正式出包与 S-6 实测未完成。**新增 t14 主机侧 `libnode.so` strip/压缩实测（ledger3 报，非成品 APK、非引擎 JS 包）**：原件 138,701,472 B → strip 后 112,195,712 B；双 ABI 内嵌 + ≤220 MB 不成立。其余体积/内存数字仍为 PRD/plan 目标或估算；D-3 拍板只决定方向，不使估算或主机数据变成成品实测通过。

---

## 7. 本快照的变更与复核方式

### 7.1 本次 t4 做了什么

| 项 | 处置 |
|---|---|
| 看板 v2 | `C:\LOCAL\DSHA\任务看板.md`（**repo 外，不入仓**）：登记 DSHA-m2 的 t1 EMU-1 收口（native1 🚧）/ t2 T001-X64（native1 ⏸ 依赖 t1 Go）/ t3 T102-PREP（ledger3 🚧）/ t4 本卡（docs3 🚧）；S-2-EMU、S-1-EMU 标 ⛔ 并写明依赖 t1 Go（S-2-EMU 还需 t2 产出）；T101-PREP 改列 ✅ 已完成（`c343ef9`，注明 PREP≠T101）；R4、进展与决策行同步校正；删除已失效的旧第二波署名（DSHA-m1、webjs3、「待重加 docs3」「ledger3 待派」「待重发」） |
| repo 卫生：`js/packages/` | 核实为 PATCH-1 入库时漏 `git add` 的**台账 vendored 源**：`js/packages/llm-service-lite/` 仅 3 文件（`package.json` 2,194 B、`lib/index.js` 226,849 B、`locale/en.json` 268 B），mtime 2026-12-22 19:34–19:37（早于 PATCH-1 提交）；`js/ledger/dsh-ledger.config.json` 的 `vendored` 映射与补丁 14/16/17/18 等以它为唯一打补丁源；`git check-ignore` 表明它未被忽略。**处置：提交入仓**（commit `78dc4da`），不加入 `.gitignore`。未改任何 vendored 文件内容 |
| 保持不动 | `engine/prebuilts/` 保持 gitignore（本次复核 `engine/.gitignore:3 prebuilts/`；`git ls-files engine/prebuilts` 为空；arm64 libnode 仍在构建机磁盘）；`spike/evidence/S-3-prep/` 产物已在仓，未动；未 add 任何他人文件或第二波进行中产物 |

### 7.2 复核入口

- 本文件随独立 docs commit 入仓；提交前 HEAD 为 `78dc4da`。复核基线事实可跑：`git show --stat 78dc4da`、`git show --stat c343ef9`、重放 `repo/spike/evidence/T101-prep/run-dump.ps1`、对照 `repo/spike/evidence/T001/README.md` 哈希。
- 后续更新规则：t1 EMU-1 已回填真实测值（`ad8fc42`）；t3 T102-PREP 已落仓 `008f221` 并更新 §4；D-3/D-4 用户已拍板，**t12 已同步 PRD 与 D-3 简报（见 §8.7）**；plan §10 待维护方；t5/t6/t2/t9/t10/t11 等后续状态以看板 v3 与落仓证据为准，按需回改 §8.5 所述句子；始终不改写已归档的历史判定，不补写未实测数值。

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
- **边界**：干跑用人工夹具（fixture；`engine.zip` 511,321 B、sha256 `967effff…` 等夹具值仅说明脚本能产出格式正确的归档）；载荷是合成文件，未取回真实 T001 libnode、未做真实装配；真实产物获取处为脚本内故意保留的 TODO；未产出可用 APK，未在真机装载/起引擎/测量。**夹具体积 ≠ 真实引擎体积预估，不是实测引擎体积。** 后续 t10（ledger3）才做真实 libnode + 真 dist 出包与体积账；**t14（ledger3 报，2026-12-23）已给出主机实测：arm64 `libnode.so` 原件 138,701,472 B，NDK r30 `llvm-strip --strip-unneeded` 副本 112,195,712 B（取代 t7 时「约 112 MB 估算」；证据落仓前为任务实测汇报，不是本文件独立复核）；这是主机侧 native 库实测，不是 engine.zip/APK 成品实测，t9 若另指 strip 任务以实际落仓为准。**

**T102-PREP 的体积数值边界不变**：夹具 zip 511,321 B 仍不是引擎或 APK 体积；真实出包（t10）未做。t14 只量化了原生库这一项的主机实测值，不能拿来冒充 T102 成品。
- **对 M1 缺口的影响：无实质变化。** T102 正式出包/包形态/内嵌 APK 装配仍未完成；T103/T104/T106/T107/T110 等能力卡状态不变（多数未开工）；T104 「14 条工具真机跑通」的 14 条口径仍未钉死且无真机/无能力桥实现，**不因脚本草案前进一格**。D-3 已定内嵌后，T102 的最终交付形态须按内嵌 APK 与 t12/后续实施口径收敛，干跑脚本不能当作已经符合最终形态。

### 8.3 D-3 / D-4 已拍板：从决策请求变为实施约束（新暴露的体积口径仍在确认）

- **用户决定（2026-12-23，经队长转达原话）**：「安卓版本最低我想支持到安卓12，引擎我想包括在apk里。」（**D-11 补注：其中「安卓12」minSdk 口径已被 D-11 取代为 Android 14 / API 34；引擎内嵌部分不变**）
- **t12 更新**：PRD 与 `docs/decisions/D-3-engine-delivery.md` 已同步（见 §8.7）；以下保留 t7 原始登记并替换已被实测取代的估算。
  - **D-3 → 方案 A：引擎内嵌 APK**（不是首启下载）。原「⏳ 待拍板」结束；**t12 已把 `docs/decisions/D-3-engine-delivery.md` 顶部状态改为 ✅ 已拍板并补 §7 决策记录，保留 §0–§6 为决策前基线；PRD §7.1 交付物、§7.2 首发路径说明、§4.6、changelog 已按内嵌同步；plan §10 待维护方回写。** 实施影响：T102 出厂产物随 APK 打包；T103 首次装载/解压出厂包而非联网下载状态机；T110 首启引导无下载阶段；原「若 D-3 选 B 则提前定发布源」的 D-7 分支消失，但 D-7 对 M3 OTA 仍开放。**T102 正式出包、T103、T110、S-6 的实现/验证均未完成，拍板不等于任何一张卡完成。**
  - **D-4 → ~~minSdk = Android 12 = API 31~~ → D-11（2026-12-27）：minSdk = Android 14 = API 34**。目标系统/兼容矩阵口径为 Android 14–16（API 34–36）；原「待 S-1 Chromium 实测再定、可能保留 29」结束；Chromium/WebView 数据继续供兼容/降级与实测登记，不再是 minSdk 的前置，也不能反向改写用户决定。`APK minSdk=34`（D-11）是 APK 构建参数；T001/T001-X64 的 libnode 以 NDK API 26 编译是 native 参数，不作废、不需重编。**t12 已同步 PRD（新增 §4.6 及术语/AD-9/FR/§7/§8/R-1/R-10/Q-6/changelog），但 `android/` 仍只有 README、无 Gradle 构建配置可写，`minSdk = 34`（D-11 口径）尚未落代码；plan 待维护方；真机验证属 R4。**
- **新暴露、需向用户提请确认（不在用户已说过的两句话内替用户扩权；事实已由 t14 主机实测更新）**：选择内嵌使 PRD 的 **≤220 MB**（plan 触发线）体积预算收紧——t14 主机实测：arm64 `libnode.so` 原件 **138,701,472 B**；NDK r30 `llvm-strip --strip-unneeded` 副本 **112,195,712 B**（非成品 APK；安装后仍占 112–139 MB，压缩只减分发体积）。压缩参考：未 strip gzip 44.45 / deflate 44.64 / brotli 35.00 MB；strip 后 gzip 40.44 / deflate 40.62 / brotli 31.83 MB。**双 ABI 两份都 strip = 224,391,424 B，已超 220 MB（十进制）4.39 MB；加 dist 0.858 MB 超 5.25 MB，且不含任何引擎 JS 与壳 → 双 ABI 内嵌 + ≤220 MB 不成立。** 单 ABI 未 strip 含 dist ≈139.56 MB，占 220 MB 预算 63.44%，余 ≈81.30 MB 给引擎 JS+壳（PRD ≤180 MB 目标只余 ≈41.30 MB）；**引擎 JS 包（X）仍无实测值**（ledger3 在补）。因此原「首发是否只发 arm64、x86_64 是否仅用于开发/模拟器口径」之问 **已由用户拍板（m01236，t21 登记）：arm64+x86_64 双 ABI 同进首发 APK**，旧队长建议「首发仅 arm64」作废；连带 **U-3**：PRD 无「安装后磁盘占用」档，stored 档双 ABI strip=224,391,424 B 超 220 MB 线 4.39 MB、legacy deflate 文件体积可进线但丢 mmap、AAB split 下载量无代价——三档口径待 t14 出数后提请用户（t21 登记，不代拍）。本文不代定，不填 APK/S-6 未测数值。
- **仍待用户拍板**：D-5（T403 是否进首发，T401 后评估/M4 前定，不卡 M1）、D-6（远端 host/终端是否转后续独立特性，M4 结束前定，不直接卡 M1）、D-7（发布源，T302 前定，卡 M3 升级链路）。完整「何时必须定/由谁定/不定卡哪张卡」见 §6。

### 8.4 t5 探针结论落仓后的回改占位（t7 时点占位；已由 §8.7 的落仓事实更新）

- **当前事实（更新至 t12）**：t5 已由队长收口，commit `1e0e26a`，判定 **B（部分可用）**：Android 15/API 35 x86_64 模拟器的 arm64 翻译层可运行 arm64 `node-runner` + libnode，Node v24.22.3 + N-API 端到端功能可用（证据 `spike/evidence/R4-PROBE/README.md` 与 raw/01–06）。**仅模拟器翻译层功能口径，不是真机、不是性能/ROM/内存档证据，不关闭 R4。** 以下原占位保留为回改规则；t5 属「可用但仅限列明条件」分支，R4 硬缺口与 §5 结论不变。
- **若 t5 结论为「翻译运行期可用，但仅限列明的条件」**：只需改写 §0「模拟器路线不关闭 R4」中的「x86_64 模拟器跑不了 arm64 libnode」，§3.1 T104 行的 R4 注，§5「为何模拟器不能替代」第①条（以及 §5「模拟器能承担什么」补充为可含 arm64 翻译的模拟器口径部分证据），§8.1 补该事实与证据路径；同时把 §5「缺什么」中可由翻译部分替代的项降级为「只给模拟器口径、仍需真机的项」并逐项列明。**不得改写 R4「唯一硬缺口」结论、不得把翻译等同于真机 bionic/ROM/性能、不得关闭 S-2 arm64 真机项或把 t2 的 x86_64 产物写成 arm64 真机证据。**
- **若 t5 结论为「不可用/不稳定/仅极小范围」**：§5 四行与 §0、§8.1 维持「必须 arm64 真机」的现文并可引用 t5 证据加强；R4 不松动；S-2 的 arm64 证据继续等真机，x86_64 产物只供模拟器口径开发。
- **若 t5 仍是进行中/失败未出证据**：保持 §8.4 现状，不改写其他句子，不把探针的中间状态写进 R4 结论。

### 8.5 其他在途产物的回改位置（到哪张卡落仓，改哪几句）

| 在途项 | 当前口径（截至定稿） | 落仓后需要回改的句子/位置 |
|---|---|---|
| t2 T001-X64（native1 🚧） | 截至 t12 commit `1637829` 时点仍未落仓（任务在试；不预填 x86_64 测值）；arm64 现有产物哈希不变；`engine/prebuilts/` 保持 gitignore | §0 末条、§1 快照、§4 观察与相关行、§5「模拟器能承担什么」、§8.1「S-2-EMU 待 t2」、§8.6；仅当产物与证据落仓才写 x86_64 体积/哈希/symbol 结果，再解锁 S-2-EMU（模拟器口径）；不得写 arm64 真机运行期 |
| t6 S-1-EMU（webjs3 ✅ `1637829`） | **未判定：Host 阻塞，非 WebView No-Go**。见 §8.7 与看板 v3；样本只有 WebView 124.0.6367.219，不足以判兼容；新增 t19（webjs3，依赖 t17）把完整真实 Host 跑进模拟器打开产品首屏，是 S-1 出正式结论唯一通路 | §3.4 G3（Chromium 数据只作证据，D-4 已定 API31，不写达标/不达标）、§3.0 S-1 相关、§8.6；不得写 S-1 整体完成或真机 WebView 通过；不再把「静态 dist 裸部署缺 Host bootstrap」写成 WebView 能力缺陷 |
| t9 T001-L（native1 📋 待 t2） | 任务已重定义：链接期修复 `-llog`/DT_NEEDED liblog.so、插件强制 `-lnode` 规范、strip 与压缩实测（以团队任务板为准）。t14 先行主机实测 strip 后 112,195,712 B 已写入 §8.7，但原始证据落仓前仍标 ledger3 汇报；不改未 strip 的哈希 | §6 D-3 行、§8.3 体积段、§8.6；T001-L 产物落仓后按实际写链接修复与压缩率/哈希；不能沿用估算；只决定体积事实，不替用户定首发 ABI |
| t10 T102 真实出包（ledger3 📋 待 t2；其依赖 t5 已收口） | 未开始；T102-PREP 夹具干跑 ≠ 真实出包 | §4 T102 行、§8.2、§8.6；真实出包与体积报告落仓后把 T102 正式行从「🟡 仅草案」更新，写清真实 engine.zip 体积、压缩率、T103/T110 与内嵌 APK 口径；仍不等同真机装载或 M1 完成 |
| t11 EMU-17（emu17 ✅ `eb01861`） | Android 17 / API 37.2 独立 AVD `dsh_api37`（emulator-5556）冷启动 +213.5 s，WebView 149.0.7827.5，功能口径 Go；仅模拟器补充，未跑 arm64 载荷；不改 D-4 最低 Android 12（该口径已被 D-11 取代为 Android 14），不关闭 R4/真机矩阵 | §1 环境/快照（新增第二台模拟器）、§3.4 WebView/系统兼容证据、§8.6 |
| t12 用户拍板落地（docs3 ✅ 本卡） | 已同步 PRD、D-3 简报与本文档（见 §8.7）；plan §10 待维护方；`android/` 无 Gradle 工程可落 `minSdk = 34`（D-11 口径）仍是待实现；代码/Kotlin/JS/构建脚本未动 | 改动清单与证据以本卡 docs commit 为准；§6 D-3/D-4 行、§8.3、§8.7 已更新，不再称「文件仍是基线」 |
| t16/t17/t19（新增） | t16（webjs3）✅ 已落仓 `9f1f000`：API35/WebView 124 与 API37/WebView 149 双版本能力矩阵（仅两样本，不外推、不重开 D-4；CSS 两参 `CSS.supports` 为误用已校正）；t17（emu17）✅ `9fc18f3`（三档仅状态① baseline+shim，状态②未判）；t19（host2）前置已解除、待开工。t19 解 S-1 Host 阻塞；t16/t17 落仓事实已回改 §3.4/§4 | 实时状态看板 v3；t19 解 S-1 Host 阻塞，t16/t17 各自落仓后才能改 §3.4/§4 |

### 8.6 第二波任务状态与看板同步（t7 定稿时点）

| 任务 | 负责人 | 状态（落仓为准） | 对本简报/看板的同步 |
|---|---|---|---|
| t1 EMU-1 收口 | native1 | ✅ 完成，`repo@ad8fc42` | 看板 EMU-1/模拟器/进展/R4 行已按真实测值更新；功能口径 Go，性能口径不成立；不关闭 R4 |
| t2 T001-X64 | native1 | 🚧 进行中（尝试 2：编译收尾；依赖 t1 已满足） | 看板移出「待调度」，S-2-EMU 标 ⏸ 依赖 t2；未落仓不填测值 |
| t3 T102-PREP | ledger3 | ✅ 完成，`repo@008f221` | 看板 ✅；§4 T102 行保留「正式 T102 未完成」；不对夹具体积作真实引擎解读 |
| t4 看板 v2/repo 卫生/M1 简报 | docs3 | ✅ 完成（`314c33d` 简报；`78dc4da` 补录 `js/packages/` vendored 源） | 旧第二波署名校正；`js/packages/` 属 PATCH-1 漏 add 的 vendored 源已入仓，不进 .gitignore；`engine/prebuilts/` 仍忽略；`S-3-prep` 不动 |
| t5 R4 探针 | ledger3 / 队长收口 | ✅ 完成，`repo@1e0e26a`，判定 B 部分可用（模拟器翻译层功能口径） | 看板登记 ✅ 与边界；§8.4 已更新；不关闭 R4、不改写真机项 |
| t6 S-1-EMU | webjs3 | ✅ 已交 `1637829`，**未判定：Host 阻塞，非 WebView No-Go** | 看板写清 bootstrap 缺失、Host 24 entries 未激活、窄屏仅错误边界、样本仅 124 → D-4 不出结论；t19 接棒 |
| t7 真机 RUNBOOK + 看板/M1 同步 | docs3 | ✅ 交付：新增 `docs/RUNBOOK-device.md`、本文件 §8、看板外部同步；随中文 docs commit 入仓 | 本文件与 RUNBOOK 同 commit；看板为 repo 外文件单独说明，不入仓 |
| t8 看板 v3 | docs3 | ✅ 已完成（repo 外 `任务看板.md` v3，不入仓） | M0 出口盘点、M1 首批可派工、R5/R6、U-1/U-2；后由 t12 增补 §8.7 新事实 |
| t9 T001-L | native1 | 📋 待 t2（重定义见 §8.5） | 未落仓不写修复结果；t14 的 strip 主机实测见 §8.7 |
| t10 T102 真实出包 | ledger3 | 📋 待 t2（t5 已满足） | 夹具干跑不写成真实出包；落地后回改 §4 T102/§8.2 |
| t11 EMU-17（API 37） | emu17 | ✅ 已交，`repo@eb01861`，功能口径 Go | 仅模拟器补充，不改 D-4、不关 R4 |
| t12 拍板落地 | docs3 | ✅ 本卡完成（docs commit；同步 PRD/D-3 简报/M1） | D-3/D-4 已入 PRD §4.6 与 D-3 简报 §7；t14 体积账已记入；U-1 后由用户拍板双 ABI（m01236，t21 同步），连带 U-3 待提请 |
| t13–t19（t12 期间新增/变更） | native1/ledger3/webjs3/emu17 | t13 取消并入 t15；t14（ledger3）进行中并已向队长报首批主机实测；t15（native1）待 t9；t16（webjs3）进行中；t17（emu17）进行中；t18（docs3）待调度；t19（webjs3）待 t17 | 仅登记；实时负责与状态以团队任务板和看板 v3 为准；t14 证据落仓后把 §8.7 来源改为仓内路径 |

### 8.7 t12 拍板口径落地（2026-12-23）：D-3/D-4 文档同步与 t14 体积事实

> 本节晚于 §8.1–§8.6（t7 时点）；与前文冲突时以本节及文首「最新快照说明」为准。只做文档口径落地，不改代码、不替用户拍板。

| 项 | t12 处置 | 证据/复核 |
|---|---|---|
| **D-3 已拍板 → 方案 A 首发内嵌** | `docs/decisions/D-3-engine-delivery.md`：顶部状态改 ✅ 已拍板（选 A）、§0 拍板后回读、§4.2 增补 t14 先行数据、§4.3 改为 A 的验收前提、§5 标为已被采纳的历史建议、§6 说明 A 列为现行方向、**§7 填决策记录（用户原话见 PRD §4.6）**、§8 引用与文末状态同步；§0–§6 原论证保留。`docs/PRD-DSH-WebUI-Android.md`：§7.1 engine.zip 交付行改为首发内嵌+后续 OTA、§7.2 加首发路径说明（无首启下载）、§4.6 登记 D-3 与 U-1，其余旧口径同步。**未实现**：T102 正式出包、内嵌 APK、T103 首启校验/解压/装载、T110 无下载引导、S-6 实测；**未触碰** plan 与 Kotlin/JS 构建配置 | `git show --stat` 本卡 docs commit；PRD §4.6；D-3 简报 §7；`repo/android/` 仍只有 `README.md` |
| **D-4 已拍板 → ~~minSdk 31（Android 12）~~ → D-11：minSdk 34（Android 14）** | PRD 新增 §4.6；术语/非目标/AD-9/启动时序/供应链/FR-ENG-1/FR-UI-10/files 权限行/FR-AUTO-1/§7 清单示例/§8 包体兼容/R-1/R-10/Q-6（标已定）/M0 注/DoD 真机矩阵/changelog 同步。**区分**：APK `minSdk=34`（D-11）；引擎 native NDK `ANDROID_API=26` 不变（`engine/build-libnode.sh:29` 默认 26、`engine/tools/*` 默认 26），产物不作废、不重编。**未做**：无 Gradle 工程可落 `minSdk = 34`；真机验证未做 | PRD §4.6 的 D-4 行与两参数表；`grep minSdk` 复核示例与 R-1/R-10；plan 待维护方 |
| **U-1 首发 ABI** | ✅ **已拍板（用户 m01236，2026-12-23）：arm64+x86_64 双 ABI 同进首发 APK**（队长转达）。旧「队长建议首发仅 arm64、x86_64 只作开发/CI」口径作废（历史建议留档）；未把旧建议写成已决的历史句保留。连带新待拍板项 **U-3**：PRD 只有 APK ≤220 MB 触发线/≤180 MB 目标，无「安装后磁盘占用」档——stored 档双 ABI strip=224,391,424 B 超线 4.39 MB、legacy deflate 文件体积可进线但丢 mmap、AAB split 下载量无代价，三档口径**待 t14 出数后提请用户，不代拍** | PRD §4.6 U-1（t21 已按拍板同步）；D-3 简报 §7 |
| **t14 体积实测（ledger3 报；主机侧、非成品 APK）** | arm64 `libnode.so` 原件 **138,701,472 B** → NDK r30 `llvm-strip --strip-unneeded` 副本 **112,195,712 B**。压缩参考 MB：未 strip gzip 44.45 / deflate 44.64 / brotli 35.00；strip 后 gzip 40.44 / deflate 40.62 / brotli 31.83。**双 ABI 均 strip = 224,391,424 B > 220 MB（十进制）4.39 MB；加 dist 0.858 MB 超 5.25 MB，且不含引擎 JS 与壳 → 双 ABI 内嵌 + ≤220 MB 不成立**。单 ABI 未 strip 含 dist ≈139.56 MB，占 220 MB 的 63.44%，余 ≈81.30 MB（相对 ≤180 MB 只余 ≈41.30 MB）。**X（引擎 JS 包）无实测**。该组数已写入 PRD §4.6 P-10、§8 包体、R-10 与 D-3 简报 §4.2/§7；不用于填空 APK/engine.zip/S-6 槽位 | 来源为队长转达的 ledger3 t14 汇报；**截至本卡定稿未在 `repo/spike/evidence/` 找到 t14 专用落仓目录，标注为「主机实测汇报、证据待落仓」**，落仓后应回填路径；T102-PREP 夹具 zip 511,321 B 与此无关 |
| **第二波后续事实（仅登记落仓 commit）** | t5 R4 探针 `1e0e26a`：x86_64 模拟器 arm64 翻译层跑 Node v24.22.3 + N-API 端到端**功能口径可用**（仅模拟器边界，不是真机，不关闭 R4；原文以 `spike/evidence/R4-PROBE/` 为准）。t11 EMU-17 `eb01861`：Android 17/API 37.2 模拟器功能口径 Go（仅模拟器补充，不改 D-4 最低口径）。t6 S-1-EMU `1637829`：**未判定——Host 阻塞，非 WebView No-Go**；dist 静态裸部署缺 Host 注入的 `window.__ModuleLoader__` 只渲染错误边界；自构建 Host 可注入 boot/模块/WS 101 收帧，但 Host 24 entries vs 前端 4 required entries 未激活（sessions/uiWorkspace/uiSession），停 `Failed to load plugins`，产品 UI 未挂载；三档窄屏仅错误边界页可判（无横向溢出，产品触控目标/遮挡不可判）；样本仅 WebView 124.0.6367.219，**D-4 不改写、不写兼容达标/不达标**。新增 t19（webjs3，依赖 t17）把完整真实 Host 跑进模拟器打开产品首屏，是 S-1 出正式结论唯一通路，也是当前 M0 收尾最硬一块；任务实时状态以看板 v3 为准 | `git log` 的 `1e0e26a`、`eb01861`、`1637829`；各证据目录；本卡未改这些文件 |
| **仍未决（不代拍板）** | **D-5**（`android-settings` 插件是否进首发；T401 后评估、M4 首发冻结/T403 前定；不卡 M1）、**D-6**（远端 SSH/终端是否转后续；M4 结束前定；不卡 M1）、**D-7**（发布源；T302 前定；D-3 选内嵌后不挡首启，但仍卡 M3 OTA/T302，未决）、**U-1**（首发 ABI，建议仅 arm64，待用户确认） | 本文 §6；PRD §4.6；D-3 简报 §0/§7 |

**对缺口的影响**：不改变 M1 未就绪与 R4 唯一硬缺口的结论。PRD/D-3 简报口径同步只是把已拍板决定写一致；T102 正式出包、T103/T104/T106–T111 等 M1 主体实现、真机/成品测量都没有因文档更新前进。t5 翻译可用与 t11 API37 均只给模拟器参考，不替代 arm64 真机与硬件 GPU/性能；t6 的 Host 阻塞由 t19 解，不是 No-Go。**后续回改**：t14 证据落仓→§8.7 表与 PRD/D-3 加证据路径；t9/t10/t17–t19 落仓→更新 §8.5/§8.6 与看板；D-5/D-6/D-7/U-1 任一有用户答复→在对应表登记原话并同步 PRD/D-3 简报；plan §10/WBS 由 plan 维护方回写。

## 9. R7 原生运行时模块缺口影响面初查（t21，2026-12-23）

> **性质**：本节为**初查**（源码引用点 + 模拟器实测），不是「Android 不可用」结论。实测与推断分开标注；模拟器口径（翻译层 + 当前 baseline + shim）≠ 真机，R4 未关闭。

### 9.1 实测事实（t17 `9fc18f3`，`spike/evidence/R4-RUNNER/raw/A4–A6`，模拟器 emulator-5554 翻译层）

| 模块 | 实测结果 | 证据 |
|---|---|---|
| `node:sqlite`（Node 内置） | ✅ **可用**：SQLite `3.54.1`，内存库建表/插入/查询成功（`__RC=0`）。**利好**：M1 的 SQLite 存储层可能无需自研原生 addon（better-sqlite3 等）；仅测内存库，磁盘/并发/备份/性能未测 | `raw/A4` |
| `node-pty`（0.35.5，未改包） | ❌ **不可加载**：stock 无 `prebuilds/android-arm64`；直载上游 glibc `prebuilds/linux-arm64/pty.node` 报 `ERR_DLOPEN_FAILED: library "libutil.so.1" not found` | `raw/A5` |
| `sharp`（0.35.5，未改包） | ❌ **不可加载**：stock 拒 `android-arm64`；直载官方 `@img/sharp-linux-arm64@0.35.5` 的 `.node` 报 `ERR_DLOPEN_FAILED: library "libvips-cpp.so.8.18.7" not found` | `raw/A6` |

### 9.2 引用点与加载时机（源码初查，dsh-src/）

| 模块 | 引用点（实测 grep） | 加载时机 | 主链路启动即 require？ |
|---|---|---|---|
| `node-pty` | `packages/subprocess/subprocess-local/src/index.ts:55` `createLazyRequire<typeof NodePty>('node-pty', …)`；`package.json:58` 依赖 `1.2.0-beta.15` | **懒加载**（首次 pty 调用时 require） | 否；`subprocess-local` 在 base bundle 组合内（`packages/bundle/base/cordis.patch.yml:250`），但 pty 本身按需 |
| `sharp` | `packages/attachment/attachment-local/src/sharp.ts:7` `createLazyRequire<typeof sharp>('sharp', …)`；调用点 `request-image.ts:112`、`normalization.ts:117`、`image.ts:93/117`；`package.json:43` 依赖 `0.35.5`；`spill-policy/package.json:81` 同版本；`packages/computer-use/cua-*/package.json` `^0.35.3` | **懒加载**（首次图像处理时 require） | 否；`attachment-local` 在 base bundle 组合内（`cordis.patch.yml:155-156`），但 sharp 本身按需 |
| `node:sqlite` | `packages/session/session-query-sqlite/src/schema.ts:52` `await import('node:sqlite')`；`session-persistence-sqlite`、`storage-sqlite` 同用；`web-app/cordis.patch.yml:25-27` 注释「defers the node:sqlite import」 | **延迟 import**（首次 SQLite 操作时） | 否 |

### 9.3 影响判断（推断，标注清楚）

- **`node-pty`**：加载失败在源码里有**优雅降级路径**——`subprocess-local` 捕获后抛 `SUBPROCESS_PTY_UNAVAILABLE`（`index.ts:57-63`，测试 `tests/local.spec.ts:493` 佐证）。即：**终端/PTY 功能在 Android 上不可用时会以明确错误码降级，不会静默崩引擎**；但 M1 若承诺终端面板功能，则该功能在 Android 上**不可用**（除非 t9/t15 线补 bionic 兼容产物或替代实现）。**推断**：`node-pty` 缺失很可能只是**缺 bionic 兼容的 `libutil`**（Android 把 util 并入 libc，glibc 构建的 `libutil.so.1` 依赖解析不到），**不是根本不可移植**——上游若出 android-arm64 prebuild 或以 `-static-libgcc`/合并 libc 符号重编即可验证；此点**未验证，不得写成「Android 上不可能」**。
- **`sharp`**：同属懒加载 + 有失败测试（`lazy-sharp-failure.spec.ts` 证明 native binding 不可用时可 mock 降级）。影响面＝**附件图像处理**（请求图 fetch、归一化、图像操作）与 spill-policy、computer-use(cua) 图像面；**推断**：需要 Android 重编 libvips 或换 wasm/纯 JS 方案（RUNBOOK §3.1 步骤 2 已提「sharp→wasm 补丁 09」候选），**未验证**。
- **`node:sqlite`**：**利好**——M1 SQLite 存储层可优先评估内置模块，避免自研 N-API addon（减少一条 R5 类链接依赖）；Bionic 上 Node 内置模块随 libnode 自带，不引入额外 .so。
- **间接依赖口径**：`npm ls node-pty sharp` 口径下二者均为**直接依赖**（subprocess-local、attachment-local、spill-policy），无更深的传递链；均不在 web server 启动路径上。

### 9.4 对 M1 出口与后续卡的影响

- M1 的 **G2（终端）** 若含 PTY 面板 → 依赖 `node-pty` Android 化（进 t9/t15 或新增卡），**未决**；不含则无影响。
- M1 的**附件/图像功能** → 依赖 `sharp` Android 化或替代方案，**未决**。
- M1 的 **SQLite 存储** → 可走内置 `node:sqlite`，**利好**，但磁盘/并发/备份/性能未测，需 S-2/真机补测。
- 与 R5 的关系：node-pty/sharp 若走「Android 重编原生 addon」路线，同样必须遵守「声明 libnode 依赖（`-lnode`）+ DT_NEEDED 完整」的 t9 规范（R5）。
- **不做的事**：本节不据此改 M1 出口判定（仍 G1–G6 未通过、R4 唯一硬缺口）；不替用户/队长决定终端/图像功能是否砍范围；模拟器结论不外推真机。

*R7 初查完（t21）· 实测：node:sqlite 可用（SQLite 3.54.1）、node-pty/sharp 未改包不可加载（翻译层+baseline+shim 口径）；推断：两者均懒加载且有降级路径、node-pty 缺失疑为 bionic libc 合并所致未验证；M1 SQLite 利好、终端/图像功能未决。*

## 10. t42 增补（2026-12-23 午后）：M0/M1 边界重算——硬缺口三分类与决策表更新

> **性质**：本节为**增量增补**，只增不改写历史小节正文（§0/§5 的旧断言按 §8.5「到哪张卡落仓，改哪两句」惯例已就地加 t42 更正注并指向本节）。吸收 t15/t17/t19/t25/t26/t27/t29/t38 定案，重算 §5 硬缺口与 §6 决策表。**不替用户拍板，不填未实测数值。**

### 10.1 §5 硬缺口重算（三分类，逐条反查依据）

**A. 模拟器已关闭的项**（证据均为模拟器/主机口径，不外推真机）：

| # | 项 | 反查依据（commit + 入库件） |
|---|---|---|
| A1 | **R4 应用进程语义面**：APK 应用进程 dlopen 语义全绿零 shim（loadLibrary/dlopen RTLD_GLOBAL/dlsym `__android_log_print`/t9 重链 addon/`node::Start` 全过）；R4 shell 域缺陷**不迁移到应用进程**；`DT_NEEDED: libnode.so` 升为**已验证硬规范**；新发现 **`libc++_shared.so` 必须内嵌 APK** | `de29b4d`（t15，S-2-EMU）；证据 `spike/evidence/S-2-EMU/` |
| A2 | **x86_64 产物身份复核**：sha256 `b497c3cc5e40…97d6` 独立复核一致（ELF64/EM_X86_64、ANDROID_API 26 与 APK_MIN_SDK 31 分立、elf_alignment 3×16384、SHA256SUMS.json **files=93 条**，卡面 66 以实测为准）；strip 三档实测：strip 116,864,568 B / strip-unneeded 116,865,312 B（差 744 B 等价）/ xz-9e 26,314,648 B；**双 ABI strip 合计 229,059,536 B，超 plan 220 MB 触发线 9.06 MB**（U-3 stored 口径实测补强）；arm64 基线 `0cde2414…` 未动 | `9f3173c`（t17）；证据 `spike/evidence/T001-X64-t17/README.md`（LF=59） |
| A3 | **S-1 真实 Host × WebView 首屏开发桥**：23/24 激活根因＝node_modules 安装不完整；WebView149 真实首屏 + 会话创建交互全通、console error=0；**APK 形态判定留待 t10 出包后复跑**（开发桥口径 Go） | `ca07cb9`（t19）；证据 `spike/evidence/S-1/real-host/`（README + probe/cdp-events/screencap） |
| A4 | **RUNPATH×hash 后缀冲突 symlink**：两台模拟器四组合全通、原子切换语义保住（D1 口径限定：源码零补丁 + NARB shim 注入）；app 私有目录（app_data_file 域）symlink×SELinux **Enforcing** 实测 Go（两台、AVC granted 零 denied）；对照修正：direct 变体 RUNPATH 改正为真实版本目录后两台 PASS（可加载性不依赖 symlink，symlink＝版本指针） | `fcb9d5b`（t25）、`f3664d7`（t26）、`880027a`（t29）；证据 `spike/evidence/T001-RUNPATH/`（LF=75）、`T001-RUNPATH-APP/`（LF=87） |

**B. 仍必须真机的项**（模拟器/翻译层不能替代）：

| # | 项 | 为什么必须真机 |
|---|---|---|
| B1 | **arm64 原生 bionic 运行期**：性能、硬件 GPU、国产 ROM 行为 | 模拟器是 x86_64 宿主 + 翻译层 + SwiftShader/Lavapipe 软件渲染（EMU-1/R4-PROBE 边界）；t5 判定 B「部分可用」仅功能口径 |
| B2 | **S-5 权限深链与国产 ROM 体检**（G3 判据「国产 ROM 体检覆盖」） | 需真 ROM；ROM 保活/省电白名单行为无法模拟 |
| B3 | **S-6 多档体积/内存** | 需不同档位真机实测 |
| B4 | **G1 30 秒首启对话、14 条工具真机跑通、G2/G3 真机验收** | 出口判据字面要求真机；模拟器口径不计入 |
| B5 | **M5 真机矩阵**（≥8 台 × Android 14–16，ROM 覆盖按 PRD） | 设备来源依赖 U-2 |

**C. 已被定案改为实施约束的项**（不再算「缺口」，算「规范」）：

| # | 项 | 定案依据 |
|---|---|---|
| C1 | `DT_NEEDED: libnode.so` 硬规范（插件声明 libnode 依赖） | t15 `de29b4d` 已验证（应用进程 dlopen 全绿） |
| C2 | `libc++_shared.so` 必须内嵌 APK | t15 `de29b4d` 新发现 |
| C3 | U-2 设备来源 → 真机到位即可执行的合并验证清单（22 项 + 2 条两线矛盾） | `822ecca`（t27）；`spike/evidence/DEVICE-CHECKLIST/`（LF=79） |

### 10.2 §6 决策表更新（t42 时点）

| 决策 | t42 时点状态 | 依据 |
|---|---|---|
| **U-2**（真机来源：采购/借用/云真机通道） | **待用户**。合并版真机验证清单已备好（22 项 + 2 矛盾），真机到位即可执行；清单内 #21 直接对应 R4 设备来源 | `822ecca`；`spike/evidence/DEVICE-CHECKLIST/` §2 #21 |
| **U-3**（装配通道：stored / legacy-deflate / AAB per-abi split） | **推荐 C＝AAB per-abi split（stored 档），待用户拍板，不得代拍**。三选项体积算术不受产物可得性影响；退路 A（单 ABI stored）保 mmap | `spike/evidence/T103-size-accounting/U-3-decision.md`（t40 终稿，LF=48；推荐段 L42–46） |
| **产物可得性（新事实一）** | `engine/.gitignore:3 = prebuilts/`；`git ls-files engine/prebuilts` = **0**；SHA256SUMS 全仓 tracked = **0** ⇒ **新克隆须重建引擎产物**，不能靠 clone 取产物。基准：x86_64 产物 **140,568,104 B** / `b497c3cc5e40ce914098db5fc10df5a40c89ea77e1ecd7d4d3a6975269b897d6`（t17 `9f3173c` 复核一致） | 本卡实测（命令见 10.3）；`engine/.gitignore:3`；`9f3173c` |
| **证据审计线（新事实二）** | **已关闭 @`2831df5`**（t38 十向量关闭：resolvability/line-number back-trace/byte gates/exemption safety rail/cross-piece consistency/dual-face counts/temporal anchoring/encoding round-trip/MALFORMED-ROW column order/exemption face）。此后缺陷附交付卡，**不再开审计套审计** | `2831df5`；`spike/evidence/AUDIT-refs/`、`BOARD-CHECK/` |
| **D-8**（t24 登记，2026-12-23 19:53 用户拍板） | **✅ 已拍板**：项目名与 App 名统一为 DSHA（「DSHA」「DSHA」弃用作项目名；引擎 profile 名 `DSHA` 技术标识符不改名；App 包名建议 `com.dsha.app` 提请 M1 定）；三条目标复核——插件/皮肤可安装（既有 G5 确认）、**Shizuku+无障碍授权后进行手机操作（新增能力项，桌面 cua 安卓等价物，需规划 spike+M1+ 里程碑，集成方式留 M1+ 规划不代拍）**、**后台运行/定时任务唤醒 app 照常跑（S-5 保活实测范围，OnePlus OxygenOS 纳入）** | [`docs/decisions/D-8-naming-and-goals.md`](decisions/D-8-naming-and-goals.md)；PRD §2.1 G7/G8、§4.6、FR-CAP-7、§8 兼容行已同步；SECURITY 登记 Shizuku/无障碍授权面扩大 |

**D-5/D-6/D-7 仍待拍板**（不卡 M1 alpha 出口，见 §6 原表）；**U-1 首发双 ABI 已由用户拍板（m01236）**，连带 U-3 仍待拍板。

> **t44 更正（2026-12-23 13:42，只增不改）**：上表 U-3 行「推荐 C＝AAB per-abi split（stored 档），待用户拍板」**已过时**——**用户已拍板 U-3＝C（AAB per-abi split，stored 档）**（用户 2026-12-23 13:42 指示，经队长转达；看板主表由队长登记）。仍连带未定两问：**交付通道（重建 vs 带外发布）**与 **D-7 发布渠道**——**不代拍**。拍板登记全文见 [`spike/evidence/T103-size-accounting/U-3-decision.md`](../spike/evidence/T103-size-accounting/U-3-decision.md)「拍板登记」节（t44，LF 口径）。

### 10.3 测量口径与命令（本卡全部 LF 口径）

> **口径声明**：Windows PowerShell 5.1 的 `Get-Content` 不带 `-Encoding UTF8` 读无 BOM 中文 UTF-8 会按 CP936 解码并吞 LF 少计行数（陷阱实测四组见 `spike/evidence/BOARD-SYNC/README.md` §5 @`dbeb99d`）。**本卡所有行数/字节测量一律 LF 口径**（字节级 LF 计数），命令如下：

```powershell
# 本卡前文档基线（与卡面一致）
[System.IO.File]::ReadAllBytes('docs/M1-readiness.md').Length        # => 78498 B
[System.Text.Encoding]::ASCII.GetString([System.IO.File]::ReadAllBytes('docs/M1-readiness.md')).Split("`n").Count - 1   # => 389 LF
# 产物可得性
git ls-files engine/prebuilts | Measure-Object                     # => 0 tracked
git check-ignore -v engine/prebuilts/libnode.so                    # => engine/.gitignore:3:prebuilts/
git ls-files | Select-String 'SHA256SUMS'                           # => 0 tracked
```

本卡前实测：`docs/M1-readiness.md` = **78,498 B / LF 389**（与 t42 卡面「LF 389 行 / 78,498 B」一致，测量工具已校准）；最后一次提交 `0e88b37`（t21）确认（`git log --follow -- docs/M1-readiness.md`）。

### 10.4 旧哈希/行号声称复扫（§6.5 三戳口径）

- **哈希声称**：全文唯一 hex token 22 个，**17 个可解析为 repo commit（PASS）**；5 个非仓对象（arm64 libnode sha256 `0cde2414…`、t14 截断 sha256 `0d203947…`、dist-sha8 `287aa4e5`、T102-PREP 夹具 sha256 `967effff…`、上游补丁 HEAD `f826020`）按 t18 分类器口径（`spike/evidence/AUDIT-refs/`）属文件校验和/上游提交，**不算 FAIL**。
- **行号声称**：全文无裸 `文件:行` 声称（S-3-prep 的逐条行号在其自身证据件内）；§1/§2 各行引用均为 commit 或证据目录路径，可反查。
- **三戳**：被审计 HEAD = `dbeb99d`（本卡 docs commit 前）；工具 = 本卡无新审计工具（复扫用 `git cat-file -t` 逐 token）；树状态 = 仅本卡改动 `docs/M1-readiness.md`。

*§10 t42 增补完（2026-12-23 午后）· 硬缺口三分类：模拟器已关闭 4 项（t15/t17/t19/t25-29）、仍必须真机 5 项、已定案改实施约束 3 项；R4 降级为残余项清单 + U-2 设备来源；U-3 推荐 C 待用户拍板；产物可得性与证据审计线关闭两事实入表。*

*简报完（t4 历史基线 + t7 就地增补 + t12 拍板口径同步 + t21 R7 初查）· 总状态：M1 未就绪——唯一硬缺口 R4 arm64 真机；M1 主体未开工（14 条工具真机跑通与 G1/G2/G3/G6 均未通过）；D-3＝首发内嵌 APK、D-4＝minSdk Android 12/API 31 已由用户拍板并已由 t12 落 PRD 与 D-3 简报（**minSdk 口径已被 D-11 取代为 Android 14/API 34**，实现仍未做）；U-1＝首发双 ABI（arm64+x86_64）已由用户拍板（m01236），连带 U-3「安装后磁盘占用」口径档待 t14 出数后提请用户（t21 登记，不代拍）；D-5/D-6/D-7 仍待拍板；t14 主机实测双 ABI 内嵌 stored 档 + ≤220 MB 不成立（224,391,424 B 超线 4.39 MB），成品 APK/引擎 JS 包体积仍无实测。R7（t21 初查）：node:sqlite 模拟器可用（利好 M1 SQLite）；node-pty/sharp 未改包不可加载，均懒加载且有降级路径，node-pty 缺失疑为 bionic libc 合并所致（未验证），终端/图像功能是否受影响待 Android 化验证。本文不替用户拍板，不含任何未实测数值。*

## 11. t71/t72 之后的状态刷新（2026-12-24 18:52 · lead）

- **R4「无 arm64 真机」硬缺口已解除**：在线设备 `d25353bb` 实测 `ro.product.brand=OnePlus` / `ro.product.model=HD1913`（OnePlus 7T Pro）/ `ro.build.version.release=12` / `ro.build.version.sdk=31` / `ro.hardware=qcom` / `ro.kernel.qemu` 为空 ⇒ **arm64 真机**，且曾正好落在 :106 拍板的 minSdk Android 12 / API 31 起点（**该起点已被 D-11 抬到 Android 14 / API 34，本机 API 31 低于新下限**）。本文 :103「无 arm64 真机 → 拿不到证据」与 :417 B4「模拟器口径不计入」对 **2026-12-24 起**的取证不再构成折扣（历史 S-2-EMU 证据仍属 `emulator-5556`，那条口径不变）。
- **连接层已真机 PASS**：t69 判据达成——`spike/evidence/T69-CONNECT/README.md` §9.4/§10；`spike/tools/t69-smoke/smoke-t72.ps1` 两次 PASS：REST RPC `ok:true` + WS mux **101**。t65 旧归因已在 [`t65-connection-diag.md`](t65-connection-diag.md) §7 就地推翻：真因是冒烟口径（GET 打了 POST-only 的 `/api`，`dsh-client-connection/lib/types/rpc-host.js:169-176`），不是载荷缺 api 层。
- **但「14 条工具真机跑通」仍不成立**：`android/src/com/dsh/shell/CapabilityHub.kt:29-44` 声明 14 条 descriptor，`:91-100` 的 `capability/invoke` 对任何工具一律回 `[dev stub] tool=$tool args=$args`（引擎侧 `js/packages/plugin-device/index.js:212` 确实送达、`:276` 注册计数正常）⇒ **通道真机可用、能力本体是桩**。除 :105 的清单口径待钉，新增前置条件：桩换真实现（建议开 t77）。
 - **设备在手后可排期的真机残余项**：RD-12 arm64 **16KB 页**加载（HD1913 为 4KB 页，需 Android 15+/新机型，或明确 `getconf PAGESIZE` 口径后另议）；t31 内存红线 RSS ≤300MB（:249 记实测超标、负责人拍板未决，治理文 [`t34-memory-governance.md`](t34-memory-governance.md)）；G1 首启 30s 内完成对话；G2/G3/G6 真机验收；**FR-CAP-4 后台屏要求 Android 14+，本机 API 31 不满足**——要么补第二台设备，要么由负责人拍板降级口径，不能默认通过。（**D-11 补注：minSdk 已抬到 34，本机 API 31 低于新安装下限，该残余项随 D-11 失效**）
- **t72 定位落仓（`a5a94d3`，2026-12-25）**：激活链主机健康（import OK、纤维全 ACTIVE、服务实例可取、零 FAILED 迁移）；`/api` 为 POST-only RPC 通道（`rpc-host.js:169-176`），GET 404 属设计行为；修复入口 P1＝t68 冒烟脚本 GET→POST 口径修正（`smoke.ps1` stage 1 已改、smoke-t72.ps1 两次 PASS）、P2＝激活可见性探针保留（`spike/tools/t72-probe/`）；证据 `spike/evidence/T72-LOCALIZE/`。
- **t71 follow-up（`39c7989`）**：execHosts 缺口是 profile 组合问题而非 Android——同一 dsh-mobile profile 主机 run 同样挂 17 纤维（工具五家族：tool-fs/tool-fs-search/skill-filesystem/agent-instructions/LocalFileReferenceService）；`execHosts` api-catalog 已在 `dsh-cordis-host-runner lib/api-catalog.js:3241` 但无 host-runner 行被组合；开 t76。
- **M2 拆分（`08f0ea3`，D-10）**：M2 拆 M2a（payload/tool-surface 现实化，alpha-2 出口，现有 API31 设备可全验）/ M2b（Shizuku/ADB + 后台屏，beta-1 出口，Android 14+ 硬前置）；M2a 0 met/2 partial、M2b 0 met/0 partial（PRD §11 L649 逐条未满足）；D-4 再确认：minSdk 保持 Android 12/API 31（**已被 D-11 取代：minSdk = Android 14 / API 34，后台屏全设备支持，不再需要 31–33 降级分支**）。
- **M2 判据不在此文**：见 [`M2-exit-review.md`](M2-exit-review.md)（PRD §11 L649 逐条 → **❌ 未满足**）。本节不改变该判定，只更新 R4 与连接层的证据状态。
