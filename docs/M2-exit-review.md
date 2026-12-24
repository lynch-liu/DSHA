# M2 出口盘点（原文 → 判定）

> 2026-12-24 18:48 · 19:17 补 t66/t77/t78 结论 · 19:38 补 §0.5 决策记录（D-4 追认 + D-10） · lead · 判定格式沿用 M0 出口盘点（仓外 `..\任务看板.md` §二）。
> 本文只做**判据核对**，不是对已完成工作的否定，也不是项目层面的 No-Go 决议。
> 实测方法：`repo/android/src`（8 个 .kt）与 `repo/js/packages`（plugin-device / android-shell / llm-service-lite）全文关键词扫描 + `adb -s d25353bb shell getprop` + 引擎内探针读数（`spike/evidence/T69-CONNECT/`）。

## 0. 先纠正三处口径引用

1. **设备身份**：当前在线设备 `d25353bb` 实测是**真机**——`ro.product.model=HD1913`、`ro.product.brand=OnePlus`、`ro.build.version.release=12`、`ro.build.version.sdk=31`、`ro.kernel.qemu=`（空）、`ro.hardware=qcom`，`adb devices -l` 显示 `product:OnePlus7TPro`，且仅此一台。KANBAN v27 头部与《DSHA-M2-载荷侧探针-提示词》把它写成「arm64 模拟器 / Android 17 / serial emulator-5556」有误（历史上的 S-2-EMU 证据确实用过 `emulator-5556`，与本机无关）。**意义**：`docs/M1-readiness.md:417` B4 那条「出口判据字面要求真机，模拟器口径不计入」对本轮 t69/t71/t72 证据**不再构成折扣**。
2. **里程碑编号撞车**：PRD §11 L649 的 **M2 = Shizuku/ADB 增强 + 后台屏**，而 KANBAN 的「M2 并行面」指的是**连接层收口批次（t64–t76）**，两者不是同一批。按 PRD 原文，连接层/能力桥/引擎生命周期属 **M1**（L648「+ 能力桥 + 权限页 + 引擎生命周期 + 引导 + 崩溃恢复」）。本文按 PRD 原文判 M2，并在 §3 单列本轮实际闭合项属于哪一格。**（2026-12-24 19:35 用户已拍板 D-10：PRD 该行拆为 M2a/M2b，连接层与工具面归 M2a，撞车就此消除 —— 见 §0.5 与 `docs/decisions/D-10-compat-floor-and-m2-revision.md`）**
3. **流水号撞车**（既有口径，提醒勿混）：根看板 v22 记的「M2 四卡全收（t34/t35/t36/t37）」是**卡号批次**，与本节里程碑 M2 无关。

## 0.5 决策记录（2026-12-24 19:35，用户拍板）

> 用户原话：「先记录一下我的决策，项目兼容性将支持最低到安卓12，另外M2进行修订，按照你推荐的想法来。做完之后先别急着开工，等我指示」
> 正式登记：`docs/decisions/D-10-compat-floor-and-m2-revision.md`；PRD 落点 = §4.6 决策表（新增 D-4 追认行与 D-10 行）、§11 里程碑表（M2 行拆两行）、`PRD:406`/`:407`/DoD 后台屏条就地加注。

**决策一（D-4 追认）**：兼容性下限**维持 Android 12 / API 31**（2026-12-23 已拍板，本次为再确认），不上抬也不下探。**新增硬约束**：高 API 能力不得靠抬 `minSdk` 获得，必须运行时门控 + 优雅降级（项目内唯一条目 = FR-CAP-4 后台屏，Android 14+）。

**决策二（D-10）**：PRD 的 M2 拆为两档，逐项归属如下（判定列不变）：

| 本文 §1 判定表条目 | 新归属 | 本轮判定 |
|---|---|---|
| #1–#5 FR-SHK-1..5（内置 Shizuku 装、指引、自连 ADB、`DeviceShell`、授权卡片） | **M2b** | ❌ 未开工 |
| #6 FR-CAP-4 后台屏 | **M2b**（API 31–33 必须降级原因可见，不抬 minSdk） | ❌ 未开工 |
| #7 FR-CAP-5 工作目录 | **M2a** | ◐ 部分（t66 UI 端到端已 PASS，余 t78） |
| #8 保活 | **M2a** | ◐ 部分（FGS + 常驻通知，无 `RestartPolicy`/watchdog，t73 未修） |
| #9 体检 | **M2a** | ❌ 未开工 |
| #11 能力对齐中**不依赖 shell** 的部分（14 项设备工具真实化） | **M2a** | ❌ 未对齐（全桩） |
| #11 能力对齐中依赖 shell 的部分 | **M2b** | ❌ 未开工 |
| #10 出口 beta-1 | **M2b** 出口 | ❌ 不具备 |
| 新增出口 **alpha-2**（M2a 出口） | **M2a** | ❌ 未达成 |
| D-9 ① 内存红线治理（RSS ≤300MB） | **M2a**（原「M2 backlog」的落点就此明确） | ❌ 未治理 |

**修订不制造进度**：拆分只改变归属与门槛绑定，达成计数不变 —— **M2a 当前 0 达成 / 2 部分**，**M2b 当前 0 达成 / 0 部分**，两档出口（alpha-2、beta-1）均未达成。真正被解除的是「缺一台 Android 14 设备 ⇒ 整段里程碑停摆」这条错误绑定：**M2a 全部条目在现有 API 31 真机上即可验证**。

**状态**：本轮只落文档，**未开工**（用户指示「做完之后先别急着开工，等我指示」）。M2a 各卡的开工时点待指示后进 KANBAN 计划树。

## 1. PRD M2 行逐条判定

> 原文（`docs/PRD-DSH-WebUI-Android.md:649`）：「**M2 Shizuku/ADB 增强 + 后台屏（2–3 周）**｜FR-SHK 全量、FR-CAP-4/5、保活与体检｜beta-1，能力对齐 DSH-Android」

| # | 条件（PRD 行号） | 判定 | 依据与缺口 |
|---|---|---|---|
| 1 | FR-SHK-1 内置官方 Shizuku APK 一键装/升级（L462，P0：PackageInstaller + 构建期哈希/签名校验） | ❌ 未开工 | `repo/android/` **无 `assets/` 目录**（无内置 APK）；全仓 `Shizuku` 在 `android/src` 仅 1 处命中（`src/com/dsh/shell/PermissionCatalog.kt:80`，权限清单行），`js/packages` 0 处；无 `PackageInstaller` 调用 |
| 2 | FR-SHK-2 Shizuku「开机启动（无线调试）」指引（L463，P0） | ❌ 未开工 | 无引导页/文案实现，无入口 |
| 3 | FR-SHK-3 自连 ADB：mDNS 端口发现、SPAKE2、通知栏 RemoteInput 输码、`pm grant` 自取 `WRITE_SECURE_SETTINGS`、空闲 3 分钟断开、五态状态机（L464，P0；验收=移植 DSH-Android `core/platform/adb/` 全套单测通过） | ❌ 未开工 | `SPAKE2`、`mDNS` 在 `android/src` 与 `js/packages` **0 命中**；无 `adb/` 移植目录，无对应单测 |
| 4 | FR-SHK-4 `DeviceShell` 统一入口（Shizuku 优先否则自连 ADB，结果标 `via Shizuku`/`via ADB`；仅 binder 可用能力单独标注）（L465，P0） | ❌ 未开工 | `DeviceShell` 全仓 **0 命中** |
| 5 | FR-SHK-5 必需 Shizuku 的调用未就绪时显示卡片、就绪后自动继续（L466，P0，与 FR-CAP-2 同机制） | ❌ 未开工 | `permission_missing` 在壳侧 **0 命中**；FR-CAP-2 授权卡本身也未落地（见 #11） |
| 6 | FR-CAP-4 后台屏（虚拟屏）：Android 14+ 且有 shell 身份时 `app_launch` 自动建后台屏，失败带回 `lastDisplayError`（L406，P1） | ❌ 未开工 | `VirtualDisplay` **0 命中**；`app_launch` 只有清单描述符（`CapabilityHub.kt:41`），无可执行路径；且前置条件（shell 身份）随 #3 未做而不存在 |
| 7 | FR-CAP-5 工作目录：会话可选 `home` 子目录或外部存储/SD（树 URI → 真实路径），每次 prompt 前校验权限/存在性（L407，P1） | ◐ 部分（不计入达成） | t66 已 **PASS**（19:13 真机 UI 端到端：添加工作区 → browse 列表 → 进子目录 → 打开 → 芯片变「WeiXin」、composer 可见，见 `spike/evidence/T66-PICKER/README.md` §⑦/§⑧）。剩余结构性缺口：① PRD `:250` `directory-picker-composition` 要求把选择入口改指向**壳侧存储/工作目录页**，壳侧无该页；② 选完目录之后的文件操作依赖引擎 `tool-fs` 族，而 `execHosts` 提供端未进组合（本文 §4，卡 t76）⇒ 即便选择器通了，「真实路径 + prompt 前校验」仍验不了；③ 选择器默认 home 在 Android 解析为 `/data` → `EACCES` 空列表（**t78**，像素证据 `raw/t77-screen-05-picker-eacces-data-20261224-191015.png`），需手输路径才可用 |
| 8 | 保活（PRD L649 第三项；关联 FR-PERM-*、`RestartPolicy` 单测见 DoD L674） | ◐ 部分 | 已有：前台服务 + 常驻通知（`EngineService.kt:41`、`:115` `FOREGROUND_SERVICE`）、stdout/stderr tee 落盘（t70）、t36 的 14 项权限页。缺口：`RestartPolicy`/watchdog/开机自启/被杀恢复 **0 命中**；**t73 未修**——屏灭/锁屏无前台时 `START` 被 ActivityManager 拒（`Background start not allowed`，`spike/evidence/T69-CONNECT/README.md` §9.5-2），即「后台常驻」这条在最基础的冷启路径上就不成立 |
| 9 | 体检（关联 FR-PERM-4 一键体检 `ReliabilityDoctor` L454；FR-DIAG-1..4 日志轮转/自检页/诊断包/安全模式 L509-512） | ❌ 未开工 | `ReliabilityDoctor`/`Doctor`/`ApplicationExitInfo`/`tombstone` 全 **0 命中**；`files/logs/engine.log` 轮转 `.1..3` 未实现（现只有 `engine-stdout.log`/`engine-probe.log` 两个追加文件）；诊断包导出、safe-mode 未做 |
| 10 | 出口 = **beta-1** | ❌ 不具备 | #1–#9 无一条达成；beta-1 要求的两条 shell 通道与后台屏均无代码；发布验收清单里 M2 相关条目（`PRD:665` Shizuku 一键装 + 自连 ADB 配对一次成功 + `via …` 标注、`:666` 后台屏）为空 |
| 11 | 出口 = **能力对齐 DSH-Android** | ❌ 未对齐 | ① 14 项设备工具**只有清单没有实现**：`CapabilityHub.kt:29-44` 声明 14 条 descriptor，`:91-100` 的 `capability/invoke` 是 dev stub（返回 `[dev stub] tool=<名> args=<json>` 且 `ok:true`，注释自述「真实现 T105/T104」），引擎侧 `plugin-device/index.js:212` 确实把请求发到该 stub ⇒ 端到端「通」但**结果全是桩**；② 引擎原生工具族（`tool-fs`/`tool-fs-search`/`skill-filesystem`/`agent-instructions`/`LocalFileReferenceService`）因组合缺 `execHosts` 在设备上 17 条 PENDING（§4）；③ FR-CAP-2/3（授权卡、超时/取消语义）无实现（`permission_missing`/`capability/cancel` 0 命中） |

**PRD M2 行整体判定：❌ 不满足（11 条里 0 条达成、2 条部分）。** 按 PRD §11 的排期语义，M2（2–3 周）**尚未开始**——本轮真正推进的是 M1 里的连接层与引擎可见性（见 §2）。**按 D-10 拆分后重算：M2a 0 达成 / 2 部分（#7、#8），M2b 0 达成 / 0 部分；两档出口均未达成，计数不因修订而改变。**

## 2. 本轮（2026-12-24 下午–晚间）实际闭合与新增

| 项 | 判定 | 证据 / 归属（PRD 口径） |
|---|---|---|
| t69 连接层验收 | ✅ PASS | `POST /api/models/catalog` 等四条 200 `ok:true` + WS 握手 101；两次连跑（18:21 / 18:25）→ `spike/evidence/T69-CONNECT/README.md` §10，commits `879866e`/`f6b1659`。**属 M1**（引擎生命周期 / WebUI 连通） |
| t71 引擎内探针定位 | ✅ 结论 | 「api 激活静默失败」**不存在**：稳态 345 ACTIVE / 19 PENDING，api 纤维（`typert-loader` #60、`TypertGatewayService` #61/#211/#212、`WebServer` #85、`registerWebCarrier` #111、`RemoteAccessService` #121/#144、`TypertRegistry` #167）全 ACTIVE，零 FAILED；根因是**探测口径**——`/api` 是 POST-only RPC 通道（`node_modules/@deepseek-ai/dsh-client-connection/lib/types/rpc-host.js:169-176`），GET 一律 404 且属设计行为 → README §9 |
| t72 冒烟脚本修正口径 | ✅ 落盘 | `spike/tools/t69-smoke/smoke-t72.ps1`（stage 0 含点亮/解锁/`logcat -c`，60×2s 轮询），UTF-8 with BOM，PSParser 0 错误 |
| t64 / t65 / t67 | ✅ 已闭（前序） | CSP 引号、连接层诊断（其载荷级归因已被 t71 推翻）、opaque-origin storage |
| t66 选择器端到端 | ✅ PASS（19:13） | 真机 UI 全链路 + 后端 RPC 双证；`spike/evidence/T66-PICKER/`（README §⑦ 根因、§⑧ 判据表；`raw/` 45 件，含 10 张 t77 截屏） |
| t77 壳层 WebView 0 高度 | ✅ 已修（回归自 `ea207cb` t32） | `MainActivity.kt:88-89` 补 `LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)`；修前 `WebView{… 0,86-1440,86}` 高 0、nearBlack≈89%，修后 `0,86-1440,2731`、nearBlack 3.0%，`uiautomator` 出现 WebView 节点 |
| ⚠ M1 出口口径回补 | 修正 | 「SPA 首屏真渲染」自 t32 起并不成立；t33（`25ba929`）与 t64/t67（`6e73f53`）的「真机 PASS」取证面是 CDP/console，从未看像素 ⇒ 验收必须含**像素面证据**（已入 KANBAN §四 v29） |
| 当前产物 | — | `repo/android/build/shell-t77.apk` 213,177,401 B，sha256 `1AB94EC28261B02F…`（t71 为 `3617EA69…8BB271C1`），payload 16,606 文件 sha `1cae666db2211afb…`，设备解包目录 `files/engine-1cae666db2211afb`；已装 `d25353bb` |

**本轮新开的卡**（都不是 M2 判据，是过程挖出的真缺陷）：

- **t73** 壳侧 background start：屏灭/锁屏时 `EngineService` 起不来（`spike/evidence/T69-CONNECT/README.md` §9.5-2）；无人值守冒烟/回归全依赖它。写域 `repo/android/src/com/dsh/shell/`（启动路径）。
- **t74** 壳侧 home 层增量不同步：`EngineInstaller.kt:163-168` 每次 boot 只迁 `files/dsh-home/profiles/dsh-mobile/cordis.patch.yml`，`files/dsh-home/` 其余内容仅首启一次性迁移（`:221-230`，`.home-migrated`）⇒ APK 里新增的 home 层补丁落不到已装机设备。写域同上。
- **t75** 出包树 D-8 脏改名残留：`payload-staging` 内 `files/dsh-home/profiles/dsh-mobile/package.json` name=`dsh-profile-DSHA`、bundles 含 `@deepseek-ai/DSHA`（不可解析，`--dump-config` 如实出声 `skipping profile bundle`），`node_modules/@deepseek-ai/dsh-mobile/package.json` name 也被改成 `@deepseek-ai/DSHA`，其内层 `cordis.patch.yml`（30,057 B，sha 前 16 `2154D025…`）比 repo 权威层（30,647 B，`43216AE6…`）旧 590 B。
- **t76** 组合层补 `execHosts` 提供端（详见 §4）。
- **t66** 工作区选择器端到端：✅ 已闭（19:13 真机 PASS；PRD 口径属 M1/M2 交界，FR-CAP-5）。
- **t77** 壳层 WebView 0 高度黑屏：✅ 已修并真机复验（根因、回归点、复验判据见 `spike/evidence/T66-PICKER/README.md` §⑦）。
- **t78** 选择器默认 home 解析 `/data`：打开即 `EACCES` 空列表；同因还包括 `workspace/initializeDefault` 报 `system Documents directory is unavailable on android`。写域 `repo/files/`（profile 层）或上游 `dsh-host-directory-picker-*`。

## 3. 出口判据未达成项 → 建议开工顺序（待负责人拍板，不代拍）

> **D-10 后重排（仅登记，不启动）**：下表 **#1、#1b、#6** 属 **M2a**（现有 API 31 真机即可验证，无新硬件依赖）；**#3、#4、#5** 依赖 shell 身份与 Android 14+ 机型，属 **M2b**。M2a 内建议顺序：**t73 → t76 → t74 → t78 → t75 → 14 项工具真实化 → 保活与体检收尾**。开工时点等用户指示。

1. **t76**（组合缺件，卡住五族工具与 FR-CAP-5 后半，且**与 Android 无关**，主机同 profile 同现）——修完才有「能力对齐」的分母。
1b. **t78**（选择器默认 home 解析 `/data` → EACCES；改动小，直接决定 FR-CAP-5 的首屏可用性）。
2. **t73**（无人值守前置）→ **t74/t75**（出包可信度：home 层同步、staging 脏改名清理）。
3. **FR-SHK-3 自连 ADB**（M2 最重的一块：mDNS/SPAKE2/RemoteInput/状态机 + DSH-Android `core/platform/adb/` 单测移植）——它同时是 FR-CAP-4 后台屏与 `ShellFiles` 的前置。
4. **FR-SHK-1/2/4/5**（内置 Shizuku 装、指引、`DeviceShell` 统一入口、Shizuku 卡片）与 **FR-CAP-2/3**（授权卡、超时/取消语义，DoD `PRD:674` 的单测要求）。
5. **FR-CAP-4 后台屏** → **保活（RestartPolicy）与体检（FR-PERM-4 / FR-DIAG-1..4）**。
6. **CapabilityHub 真实现**替换 dev stub（T104/T105，14 条工具逐条真机跑通；对齐 `docs/T104-tools-14.md`）。

## 4. 附：`execHosts` 缺口的定性（t71 读数 → t76）

- 设备稳态 `states={"ACTIVE":345,"PENDING":19}`，19 条 PENDING 里 **17 条 `MISSING=[execHosts]`**：`LocalFileReferenceService#234`、`agent-instructions#287-289`、`tool-fs-search#290-295`、`tool-fs#331/333/335/337`、`skill-filesystem#339-341`；另 `scope#270 MISSING=[pluginMarket]`。
- **主机跑同一 `dsh-mobile` profile 得到同一批 17 条纤维**（`raw/t71-host-engine-probe.log` 同样 136 次 `MISSING=[execHosts]`，仅 uid 不同：#235 / #294-296 / #297-302 / #339/341/343/345 / #347-349）⇒ **组合层缺件，不是 Android 专属**。
- 提供方线索：`execHosts` 的 API 目录项在 `payload-staging/node_modules/@deepseek-ai/dsh-cordis-host-runner/lib/index.js:3241`（`key: "execHosts"`）；`@deepseek-ai/dsh-exec-host/lib/index.js:1306` 与 `lib/types/index.js:74` 有 `super(ctx, "execHosts")`。**但 `repo/files/` 全仓无 `cordis-host-runner`/`exec-host` 行，内层 bundle patch 也无该包名，设备探针日志里 `host-runner`/`HostRunner` 0 命中**，且 389 个 `@deepseek-ai/*` 包的 `package.json` 的 `dsh` 段无一提 `execHosts` ⇒ 提供端由代码注册，而装载端从未进组合。
- t76 验收：17 条转 ACTIVE，且 `tool-fs`/`tool-fs-search`/`skill-filesystem`/`agent-instructions`/`LocalFileReferenceService` 五族**经 RPC 实测可调**（不看探针自报）。

## 5. 其他仍未闭的红线（不属 M2 判据但影响出口）

- **内存**：PRD 目标 RSS ≤300MB；稳态实测约 262MB（KANBAN §一已验证），但 `docs/M1-readiness.md:249` 记 t31 真机**长会话峰值超标**仍待负责人拍板（D-9 拍板 A：功能优先、内存专项进 M2 backlog）。
- **RD-12 16KB 页**：`PAGESIZE=4096` 是 x86_64 宿主页口径，arm64 真机 16KB 页加载**未测**（KANBAN §四）。
- **真机矩阵**：DoD `PRD:676` 要求 Android 12–16（API 31–36）× 5 厂 ≥8 台；当前只有 1 台（OnePlus 7T Pro / Android 12 / API 31，即最低档）。**按 D-10，这副牌只卡 M2b 与 DoD 收口，不再卡 M2a**；Android 14+ 与 16KB page 机型是 M2b 的进入条件。
- **docs 同步**：`docs/t65-connection-diag.md`（新增 §7）与 `docs/M1-readiness.md`（新增 §11）已按 t71 反转结论改写（commit `c09558b`）；`docs/ARCHITECTURE.md` 仍留 t65 的载荷级归因，待后续同步。