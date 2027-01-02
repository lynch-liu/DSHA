# DSHA 产品需求文档（PRD）v2.0

> **活文档说明（2027-01-01）**：本文件已由 `PRD-DSH-WebUI-Android-v2.md` 重命名为唯一活需求文档 `docs/PRD.md`；旧版 `PRD-DSH-WebUI-Android.md` 已归档至 [`archive/`](archive/INDEX.md)。下一阶段将与 QA 体系同步修正更新，当前缺陷与边界以 [`STATUS.md`](STATUS.md) 为准。

> 本版为**按实现态重做的完整 PRD**。取代 `docs/archive/PRD-DSH-WebUI-Android.md`（v0.12–v0.17 系列）。旧版不删除、不修改，仅作历史追溯；两文冲突时以本文为准，本文与代码/实测证据冲突时以代码与证据为准并回改本文。

| 项 | 内容 |
|---|---|
| 文档版本 | v2.0（重构版） |
| 成文日期 | 2026-12-29（Asia/Shanghai） |
| 取代关系 | 取代 `docs/PRD-DSH-WebUI-Android.md`（旧版 v0.12 → v0.17，保留不动） |
| 编写依据 | 旧版 PRD 全文；`docs/ARCHITECTURE.md`（v1.1，t88 快照）；`docs/SECURITY.md`（v1.1，t88 快照）；`docs/decisions/D-3`、`D-8`、`D-9`、`D-10`、`D-11`；`任务看板.md`（§〇 摘要 + 12-29 尾部流水 t1–t26）；`docs/` 下 M1/M2 交付文档；`repo/spike/evidence/` 下的真机报告；`repo/android/` 当前源码与构建产物；`android/build/preinstalled-plugins.json` |
| 基线 | 引擎 **v0.4.0-rc.1**（自 0.3.0-rc.4 升级）；壳 `com.dsh.shell` / label `DSHA` / versionName `0.1.0-dev`；minSdk 34 / targetSdk 36 |
| 编写时点 | 2026-12-29 09:50 左右。t25（最终壳真机复验）**仍在进行**，本文对其只记「进行中」，不预判结论 |

> ⚠️ 阅读提示：`ARCHITECTURE.md` 与 `SECURITY.md` 正文目前仍是 t88 时点的快照（写的还是 profile `DSHA`、随机端口、M0 设计口径等），**尚未回写 M3/M4 的实现**。本文第 4 章按代码与看板流水重写了实现态；两文回写由文档线另行跟踪。历史文档（`M1-readiness.md`、`M2-*.md`、旧 PRD、证据 README）中的「尚未实现/待派」等表述均按其成文时点阅读。

---

## 1. 产品定位与目标

**DSHA = DeepSeek Harness Android**：把在电脑上运行的 DeepSeek Harness（dsh）引擎装进 Android 手机的原生应用。壳是 Kotlin 原生 + 全屏 WebView，引擎是随 APK 内嵌的 Node.js 运行时 + dsh 闭包，产品目标是「装到手机上，像在电脑上用 dsh 桌面端一样」——完整 Web 前端与插件/皮肤生态、手机系统能力、后台自动化、可独立热更新的引擎、私有回环的安全边界。

| 编号 | 产品目标 | 现状（2026-12-29） |
|---|---|---|
| G1 | **开箱即用**：安装即自带引擎，首启不联网下载引擎 | 已落地：APK 内嵌 engine.zip，首启校验落盘后拉起；真机冷启可用（t4/t6）。首屏冷启 ≈8.0s，高于早期目标（见 §9 U-10） |
| G2 | **像桌面端一样**：完整 dsh WebUI 与插件/皮肤体系 | 已落地：WebView 加载 dsh Web；8 个 npm 插件预装（v2.1 修订：M4 用户裁决移除 dsh-agent-teams、dsh-help-me-to-ask，新增 dsh-context，见 §5.2）、市场内可装/可热加载（t88）；0.4.0-rc.1 下插件预装 + SPA 正常（t6） |
| G3 | **手机能力**：Shizuku / 无障碍授权后操作手机、读取系统状态 | M2b 已交付：能力桥 + 14 项设备工具；Shizuku via=shizuku（uid=2000）真机打通；后台屏（虚拟屏）可用 |
| G4 | **后台可用**：保活、定时唤醒、自动化无人值守 | M4 已交付壳侧：TriggerHub 四类触发器、steps 直调能力、Agent 动作腿；真机验收部分通过、部分待 t25 复验 |
| G5 | **稳定自愈**：崩溃退避/熔断、引擎探针失败回滚、版本可回退 | 已实现并有主机单测；真机可复验到的部分见 §5/§8；回滚按钮实弹触发待目检（U-3） |
| G6 | **引擎可独立升级**：纯 JS 引擎包 OTA，验签、先暂存后原子切换 | M3 已交付：0.3.0-rc.4 → 0.4.0-rc.1 真机全流程 PASS（t6，journal seq57–67） |
| G7 | **私有与安全**：默认只绑回环、token/Origin/Host 围栏、默认零遥测 | 已落地；LAN 为 D-11 用户拍板的正式功能，默认关、token 强制、白名单 IP |
| G8 | **多入口**：通知、深链、分享、磁贴、悬浮球 | M4 已交付四件入口（t11/t21）；通知入口真机抽验范围见 §5 |

---

## 2. 范围

### 2.1 交付物（当前）

| 交付物 | 说明 |
|---|---|
| Android 壳 APK | 包名 `com.dsh.shell`，应用名 `DSHA`；`android/build.ps1` 手动构建（非 Gradle）；产物 `repo/android/build/shell.apk`，609,249,563 B（581.0 MiB），sha256 `3160688D86DA835CF0ABFA159F779A80A7F4B0769D5F045573D6A2AB69CC3347`（t24 口径，含 t18–t24 全部修复）。内含 arm64-v8a 与 x86_64 两份 libnode.so（各 112,194,968 B）、libbili_node.so、classes.dex、STORED 方式内嵌的 `assets/engine/engine.zip` 361,440,752 B（sha256 `A4EE1FFB…C2A67`） |
| 出厂引擎 | dsh **v0.4.0-rc.1**，Node 运行时内嵌于 APK；profile/bundle 技术标识保留 `dsh-mobile`（D-8）；8 个预装 npm 插件（v2.1 修订口径）+ 4 个内置 `@dsh-android/*` 插件 |
| 引擎 OTA 包 | GitHub Releases（D-7）发布；0.4.0-rc.1 已发布并由真机下载 361,425,766 B 完成升级（t6，sha16 `9f862ad1aaa4f417`）；用户 2026-12-29 拍板**不再继续精简**，**slim 129.2 MiB 为终态基线**（该实测值 135,548,087 B / sha256 `7ac55ff7…806b` 出自 0.3.0-rc.4 的平台原生二进制剪枝 t14；0.4.0-rc.1 的已发布 OTA 资产仍为 361,425,766 B，两者关系见 U-1） |
| 引擎发布信任链 | Ed25519 清单签名，keyId `dsh-prod-20261228`；私钥 AES-256-GCM 加密存仓库外 `private/`；公钥在 `repo/engine/trusted-keys/`，经 `build.ps1` + `seedTrustedKeys` 注入 App |
| 文档 | PRD（本文）、ARCHITECTURE、SECURITY、RUNBOOK-device、决策登记、产品介绍/运维手册（文档线在办） |

### 2.2 非目标（明确不做）

- 不支持 Android 13 及以下（D-11：minSdk 34）；不支持 iOS / 非 Android 系统。
- 不做与 DeepSeek 官方关联的宣称：本项目为社区项目。
- 不 fork / 不重写 dsh 上游：引擎取样自上游制品，改动只以**补丁台账**管理（t1：applies=16 / drift=1 / retired=7，门禁强制）；不修改任何第三方插件文件（FR-COMPAT 只在壳侧加请求别名）。
- 不实现「首启下载引擎」（D-3 选 A；方案 B 仅保留为历史备选/P2）。
- 不做逐插件沙箱、不做安全模式/恶意插件自动拦截（截至当前**未交付**，见 §9 U-12，不可宣称 SEC-6 全过）。
- 不承诺原生 Node 模块可用：node-pty 等 glibc 依赖模块真机不可加载，相关功能（终端面板等）降级或不可用（D-6 保留 M4 范围、以 JS 替代或降级为前提）。
- 不做公共多用户账号体系、不做云端遥测/第三方 crash 上报。

---

## 3. 用户与关键场景

| 用户/场景 | 描述 | 支撑能力 |
|---|---|---|
| 单机自用者 | 在手机上直接对话、装插件和皮肤、切换模型/凭据 | WebView + dsh Web + 插件市场（热加载） |
| 手机自动化用户 | 让 dsh 读通知、发通知、查联系人/位置、操作屏幕、后台执行 | 能力桥 14 工具 + Shizuku/无障碍 + 后台屏 + TriggerHub |
| 无人值守场景 | 到点/收到通知/插电/进出区域时自动跑规则；Steps 直调能力，Agent 起 `auto_<ruleId>_<uuid>` 会话 | TriggerHub 四类触发器 + 冷却/日限/不重叠 + 通知反馈 |
| 引擎升级者 | 管理页检查更新→下载→校验→暂存→重启激活；必要时回滚 | EngineUpdater + 签名清单 + 原子切换 + 回滚入口 |
| 局域网使用者 | 在设置页打开 LAN、选本机 IP，让同 Wi-Fi 设备访问（token 强制） | D-11 LAN 正式功能 |
| 国际/多语言用户 | 英语、简体中文、俄语（壳）；插件区块含 ja | values/values-zh/values-ru 三语 383 键对齐（v2.1 回写） |

---

## 4. 当前架构（实现态）

### 4.1 组件全景

```text
┌──────────────────────── Android 应用进程（com.dsh.shell）────────────────────────┐
│ :main   MainActivity（全屏 WebView 宿主，Material.Light.NoActionBar）
│         ├─ 开屏原生叠层（drawable-nodpi 位图，引擎就绪/首帧/引擎死亡三路径撤层）
│         ├─ shouldOverrideUrlLoading：dshdroid:// 深链分发（未知 scheme 由 MainActivity 拦）
│         ├─ shouldInterceptRequest → PluginAssetCompat.intercept（FR-COMPAT-1 资产别名）
│         ├─ DshWebChromeClient / Bridge（dshdroid:// + /android/host/rpc；不注入 @JavascriptInterface）
│         ├─ 悬浮球（52dp 视图，t21 实测点按移除/长按拖动）
│         └─ 入口：分享目标（SEND/SEND_MULTIPLE）、快捷方式、Quick Settings 磁贴(2x1)
│         原生页面：PermissionActivity（15 项权限卡 + 自启开关）
│                   SettingsActivity（六组：①权限 ②手机能力 ③Shizuku·ADB ④引擎 ⑤自动化 ⑥诊断；LAN 移入 Shizuku·ADB 子页、自启移入权限页——v2.1 按 M3 裁决②回写实测口径）
│                   AutomationActivity（规则列表 + 表单，入口=设置页⑦）
│                   ReliabilityDoctor（一键体检）
│                   EngineManagementScreen（引擎管理页：状态卡/更新卡/高级区含回滚入口）
│         EngineService（:engine 前台服务，specialUse；同进程加载 libnode）
│         ├─ EngineInstaller：出厂 engine.zip 校验→files/engine-<sha16>/ → 启动
│         ├─ EngineManager：startForegroundService + bindService；崩溃退避 1/2/4s、10 分钟 3 次熔断；
│         │                 watchdog 探活基址取 lastEntryUrl host（t24 修 LAN 误杀）；空闲 5 分钟 shutdown
│         ├─ EngineUpdater：状态机 + 清单验签（t6 真机走通）
│         ├─ TriggerHub + TriggerStore（dsh-rules.db，RuleSchema）+ AlarmManager + StepExecutor
│         ├─ ShellAccess / LocalAdb / SecretStore（Keystore，noBackupFilesDir）
│         └─ AuthCookie：cookie 名 dsh-auth-<sha256(authority)>，authority=请求 Host 的 host:port
│ 引擎侧：libnode.so（API 37 实测）+ libbili_node.so（node_runner.c，作 execve 目标与 pnpm 启动器）
│         dsh.mjs → dsh 0.4.0-rc.1，--profile dsh-mobile --host 127.0.0.1 --port 0 --no-open
│         （LAN 模式：--host <所选局域网IP>，固定 8787，见 §4.6）
└──────────────────────────────────────────────────────────────────────────────────┘
```

### 4.2 引擎启动链（已实现）

1. `EngineService`（:engine 前台服务）同进程加载嵌入式 Node，运行出厂引擎 `bin/dsh.mjs --profile dsh-mobile --host 127.0.0.1 --port 0 --no-open`。
2. `build.ps1` 每次从 `out/t27/inputs/engine-tree` 取 runtime / 引擎树重打 `assets/engine/engine.zip`；`EngineInstaller` 校验后按 zip 条目 sha256 前 16 位落 `files/engine-<sha16>/`，整树落盘后才启动（新 APK 复用自己的出厂包）。
3. 入口回传：进程内直连 + 广播接收 + `lastEntryUrl` 轮询兜底；入口 URL 带临时 token（不落日志、不持久化）。
4. 预加载 `android-env.cjs`（先于 DSH 与任何第三方插件）：设置 `DSH_HOME`、私有 `tmp`（0700）、`TMPDIR/TEMP/TMP/os.tmpdir()`；`BILLION_CONTEXT_NODE=nativeLibraryDir/libbili_node.so`；把捆绑 pnpm 经 runner 暴露为 packageManager；修正 `process.execPath`/`argv[1]` 使 dsh-market CLI 自调用与模块解析落在同一出厂 payload。
5. profile/bundle：技术标识保留 `dsh-mobile`（`files/dsh-home/profiles/dsh-mobile`、`files/bundles/dsh-mobile`），bundle 包为 `@deepseek-ai/dsh-base` + `@deepseek-ai/dsh-web-app` + `@deepseek-ai/dsh-mobile` + 8 个预装插件（v2.1 修订）。
6. 观测：logcat tag `DSH-ENGINE`、`engine-stdout.log`、更新 journal（`engine-update-journal.jsonl`，白名单纯 JSONL）。

### 4.3 引擎升级链（M3，已交付）

- 状态机：Unknown → Checking → UpToDate | Available → Downloading → Verifying（sha256 + Ed25519）→ Staged → Installing（解压到 `engine/<sha16>` 写 `.installed`）→ Probe（起引擎等 `android/host/ready`）→ Committed | RolledBack；任意 → Failed(reason)。
- 清单 `engine-latest.json`（format 1）：channel / engine{version,dshVersion,nodeVersion} / zip{name,size,sha256,urls} / sig{algo,value,keyId} / compat{minShellVersionCode,bridgeProtocol,abi,minSdk} / notes / publishedAt / revertTo。壳校验顺序：format → abi/minSdk → minShellVersionCode → keyId → 签名 → SHA-256 → 路径越界 → 探针。
- 硬规则（旧 PRD §7.5，仍现行）：①只升不降（semver 严格大于）；②下载+安装双确认（两次确认版本号须一致，不一致作废；不自动下载不偷装）；③开启即检查（每次引擎启动检查一次，不周期轮询；失败可读原因+手动重试；下载/安装失败重试退避）；④白名单日志（只记阶段/目标版本/整数进度/固定错误码/失败操作；认不出记 `UNCLASSIFIED`；原始报错/URL/请求数据不落盘）。
- 边界：OTA 只升纯 JS 引擎包（`engine.zip` 含 dsh + web bundle + dist + 我们的 JS 插件/补丁）；`libnode.so`/`libbili_node.so`/`libc++_shared.so` 随 APK 更新（AD-7，Android 14+ 不允许 OTA 原生库）。旧版本保留 N=1 供回滚。
- 真机实测（t6，`repo/spike/evidence/t6-upgrade/REPORT.md`）：装新壳 → KEEP_CURRENT → 管理页检查更新（sha16=`9f862ad1aaa4f417`）→ 下载 361,425,766 B → 安装确认 → 提交 → 探针 ENGINE_LISTEN + HTTP 401 → 冷重启 `engine dir=engine-9f862ad1aaa4f417`、`dsh web listening` → **0.4 激活**（journal seq57–67）。途中修复 OOM 缺陷：sha256 对 361 MB zip 全量 `readBytes` → OutOfMemoryError（安装确认弹窗永不出现），改为流式 64 KB（`EngineDownloader.sha256OfFile` / `EngineManagementScreen` / `EngineUpdater`），重建 t6-shell-fixed.apk 后全流程通过。
- 证据快照：`m6-checkupdate.png`、`m6-mgmt.png`、`main-for-mgmt.png`、`mgmt-05-compat-list.png`、`mgmt-after-ascii.png`、`engine-update-journal.jsonl`、`oom-crash-logcat.txt`、`sec5-compat-list.txt`。

### 4.4 自动化（TriggerHub，M4）

- 核心为 DSH-Android 规则模型的 Kotlin 平移：规则含 trigger（定时 AlarmManager、通知到达/通知使用权、充电/电量、区域/Wi-Fi/蓝牙等）、条件（时段/星期/电量/充电中）、动作 steps、`cooldownSeconds`、`dailyLimit`、不重叠；JVM 单测 49 项全绿（t10，主机侧）。落地四类真实触发：定时、通知、充电、区域。
- 触发后：`rule_runs` 落库（`databases/dsh-rules.db`，与 RuleSchema 一致）+ automation 通知；steps 直调 CapabilityHub（不启模型）；agent 动作以 `auto_<ruleId>_<uuid>` 会话出现在 Web 平面。未授 `SCHEDULE_EXACT_ALARM` 时走非精确窗口降级。
- Agent 腿 HTTP 面（t20→t24 三修）：①先 `GET /?token=…` 取 `Set-Cookie`，带 Cookie 打 `session.create`/`prompt`，取不到报 `agent_failed:engine_token_unavailable`；②POST 基址取 `lastEntryUrl` 的 origin（`TriggerHub.engineOrigin(port)`，IPv6 加方括号，失败回落 `127.0.0.1`），与引擎 `dsh-auth-<sha256(authority)>` 同源；③watchdog 探活基址改 `probeEngineHost()`（同源口径）——修复 LAN 模式只绑 LAN IP 时回环探活失败 → ConnectException → 误杀重启 → 端口清零 → 规则恒 `engine_offline`。
- UI 修复（t24）：`AutomationActivity.showCreateDialog` 保存路径先 `hideIme` 再 `buildSpec/create/update/render`，成功后显式 `dismiss`；修复 IME 交互下 AlertDialog 被关、首击只收键盘不落库。

### 4.5 入口（FR-ENTRY，M4）

- 深链：`dshdroid://` 五类 host（permissions / engine / diagnostics / web/settings / web/session/<id>）+ `settings`；`MainActivity.shouldOverrideUrlLoading` 拦未知 scheme。
- Web 设置页注入：种子插件 `@dsh-android/plugin-android-settings`（客户端半 `ctx.slots.inject('settings.section')`，id=`android-settings`，order=90：只读状态行 + 跳 `dshdroid://settings` 按钮；locale en/zh/ja/ru 七键；主机半注入 `__DSH_DSHA_DEVICE__` 引擎真实版本）；`cordis.patch.yml` 挂载，删块即关。
- 通知：有任务在跑/待审批/等待解锁时通知，点击回对应 WebUI 视图；通知不因 WebView 未启动而失败。四类入口另有：静态/动态快捷方式 + `requestPinShortcut`、Quick Settings 磁贴（2x1）、分享目标（SEND/SEND_MULTIPLE）、悬浮球。
- 真机抽验（t21）：深链→SESSION、分享→SHARE、悬浮球 182 px 点按移除/长按拖动 PASS。

### 4.6 兼容层、权限与网络面

- **FR-COMPAT 插件资产兼容**：`PluginAssetCompat.kt` + `MainActivity.shouldInterceptRequest`（子资源分支，兼容调用位于 `isForMainFrame` 早退之前，t7 修）。仅 loopback 主机 + `/<pkg>/<segment>/<file>`（支持 `@scope/name`）+ 扩展名白名单（svg/png/webp/jpg/jpeg/gif/woff2/woff/ttf/otf/css/js）+ 物理存在 + canonical 防穿越；从 profile/engine 两处 `node_modules` 读盘回造 MIME + `X-DSH-Compat: plugin-asset-alias`；合法 `/plugins/...` 原样放行。扫描器在两处 `node_modules` 发现「exports 缺 `./assets/*` 或 client.js 裸根引用」即列入兼容清单（管理页⑤），onResume 重扫。不改插件文件、不做通用反代。
- **权限**：`PermissionCatalog` 15 项（notifications、battery、files、accessibility、notifications_access、exact_alarm、dnd、write_settings、location、bg_location、bluetooth、contacts、termux(装了才显示)、overlay、boot_autostart）；`PermissionActivity` 逐项 ✓/○ + 跳系统页 + onResume 重算；`ReliabilityDoctor` 体检；自启开关默认关（打开=注册 `RECEIVE_BOOT_COMPLETED`，幂等，ROM 层授权仍引导系统设置）。
- **安全边界**（SECURITY.md，仍现行）：只绑回环、随机端口、进程级临时 token；Origin/Host 围栏（trustedHosts 仅追加所选 LAN IP）；LAN：默认关 + 风险披露 + 自选 IP + token 强制 + 固定端口 8787 + NSC/CSP 同步放行（缺一不可）；失败限流 5 次/分钟；不注入 `@JavascriptInterface`；禁 file/content access；混合内容默认；SafeBrowsing 开；`sms_send`/`notification_reply` 强制逐次确认；SecretStore 存 Keystore；日志脱敏；零遥测。所有插件同 app uid、无逐插件沙箱（已知限制）。

---

## 5. 功能需求（按交付状态）

**状态图例**：✅ 已交付且真机/主机实测通过（注明证据）｜🟡 已实现，验证部分通过或仅主机单测、真机未复验｜⏳ 正在验证/修复后待复验｜⛔ 环境阻塞、待补测｜❌ 未交付｜📝 规划口径，未见实现证据

### 5.1 引导、壳与界面（FR-ONB / FR-UI）

| ID | 需求 | 状态 | 证据/说明 |
|---|---|---|---|
| FR-ONB-1 | 首启从 APK 内嵌 engine.zip 校验解压到 `files/engine-<sha16>/` 后启动，不联网下载引擎（D-3 A） | ✅ | M1 起交付；0.4.0-rc.1 出厂包 t6 真机探针 listening；出厂 assets 永不删除 |
| FR-ONB-2 | 内嵌 Node 运行时 + dsh 引擎；壳更新自带新出厂包 | ✅ | libnode.so 两 ABI 内嵌；t2/t4 实测；t6 升级激活 |
| FR-UI-1 | 全屏 WebView 加载完整 dsh Web；`dshdroid://` 由 MainActivity 处理；原生页面独立 Activity | ✅ | M1–M4；t21 真机 |
| FR-UI-2 | 原生权限页 15 项、运行时计数、跳系统授权页、onResume 重算、一键体检 | ✅ | t36 真机 14 项机器项全过（write_settings 等目检 5 项）；M4 收进设置页①权限区；t21① |
| FR-UI-3 | 原生设置页六组（v2.1 按 M3 裁决②「回写 PRD 承认六区」定稿）：①权限（含开机自启行）②手机能力（五组开关）③Shizuku·ADB（含 LAN 子页）④引擎 ⑤自动化 ⑥诊断；旧七区平铺口径作废 | ✅ | t13 六区（SettingsActivity.kt ~425 行纯代码构建）；t19 增⑦自动化入口；EntryCheck 35/35→43/43（t22）→50/0（t24）；t21①②真机在位且⑦可达；M3 裁决②=A 回写 PRD（2026-12-31 用户拍板） |
| FR-UI-4 | dsh Web 设置页注入「Android 设备」区块（只读状态行 + 跳原生设置页按钮），不复制/覆写 dsh 设置 | ✅ | t17：@dsh-android/plugin-android-settings，host-check 45/45、M4SettingsEntryCheck 10/10，四语；真机随 t21 抽验 |
| FR-UI-5 | 壳 UI 多语言：en / zh / ru 三语全量资源化（values / values-zh / values-ru 307→383 键对齐；ru 零 CJK；v2.1 按 M3 裁决④回写 311→383） | ✅ | t15（238 键）→t18 旧页补齐（307）→t19（311）→t29 实测锚 383（插件 locale 表 8 键为机器检锚，res 383 为构建侧证据）；EntryCheck 30/30→35/35；t21⑤ ru 热路径俄文正常 |
| FR-UI-6 | ru-RU 冷启动设置页可用 | 🟡 | t21 发现崩溃 `IllegalStateException: no app context`（AppContext 仅 EngineService.kt:131 注入）→t22 在 SettingsActivity.onCreate 开头加 Application 级兜底注入修复；t23 复验 PARTIAL（无 root 无法切应用 locale，三次冷启动无 FATAL）→ 完整验证待补（U-6） |
| FR-UI-7 | 无障碍：可点控件/图标有 TalkBack contentDescription，触摸目标 ≥48dp | 🟡 | UiCheck 41/41；t21 发现 TalkBack 图标节点 contentDescription 全 0 → t22 给 SettingsActivity/EngineManagementScreen 的 Switch 与 PermissionActivity 自启开关补 `contentDescription=label` → t23 PASS（开关播报在位）；**其余图标节点全量审计未做**（U-5） |
| FR-UI-8 | 品牌图标与开屏：自适应图标（前景层 logo 66% 居中 + 品牌黑底 + monochrome + legacy 兜底）；通知小图标/快捷方式图标复用；开屏不缩放 1:1 叠层 | ✅（已拍板保持现状） | M1 起交付；t5 实测开屏实际约 **0.703× 等比缩放**（1440/2048）、黑底满屏；**用户 2026-12-29 09:03 拍板「可以的」= 保持当前品牌图标与开屏**（U-2 关闭） |
| FR-UI-9 | 局域网访问（D-11 正式功能）：设置→LAN 开关默认关 + 风险披露 + 自选本机 IP；保存后 restartEngine；引擎绑所选 LAN IP，固定端口 8787；token 强制，trustedHosts 仅追加该 IP，NSC/CSP 同步放行；UI 展示地址+token | 🟡 ⏳ | 开关/披露/IP 选择/token 展示已交付（t13；t25 证据 t25-lan-dialog.xml / t25-lan-after.xml 显示设置页可操作）；t23 发现 LAN 下 watchdog 误杀→t24 修→t25 复验中；t12 记录 LAN 相关主机测试 |
| FR-UI-10 | 开发者选项/诊断入口（保留 M1 诊断面） | ✅ | 设置页⑥诊断（跳 ReliabilityDoctor + 上次失败原因弹窗）；t13 |

### 5.2 引擎与插件（FR-ENG）

| ID | 需求 | 状态 | 证据/说明 |
|---|---|---|---|
| FR-ENG-1 | 自建 libnode + 引擎闭包，bundle 组合层，独立 profile `dsh-mobile` 技术标识（D-8） | ✅ | M1/M2a；ARCHITECTURE §7；`build.ps1` 读 `files/dsh-home/profiles/dsh-mobile` |
| FR-ENG-2 | 预装 8 个 npm 插件（v2.1 修订：M4 用户裁决移除 dsh-agent-teams、dsh-help-me-to-ask，新增 dsh-context；构建时 npm latest 按宿主 peer 兼容解析、exact 安装、--ignore-scripts，快照 `preinstalled-plugins.json`）；首次装载落种子，运行时保留用户状态 | ✅ | 当前快照（引擎 0.4.0-rc.1）：dshmarket 1.89.3、dsh-skin-market 0.1.88、dsh-claude-style 0.24.0、@device1999/dsh-session-archive-delete 0.1.4、dsh-better-sidebar 0.37.0、billion-context 0.1.219、dsh-context 0.101.3、dsh-subagent-models 0.1.5；移除 dsh-agent-teams@0.1.34、dsh-help-me-to-ask@1.0.5（用户 2026-12-31 裁决）；版本漂移 dshmarket 1.89.1→1.89.3 以构建清单为准 |
| FR-ENG-3 | 插件市场可安装/卸载/热加载；pnpm 经 libbili_node.so 运行并写 `DSH_HOME/profiles/dsh-mobile` | ✅ | ARCHITECTURE §7.5：t88 实测临时装 dsh-plugin-save-token@2.4.1 8→9 热加载、卸载回 8 无残留；M4 未重做真机安装复验（t21 未含） |
| FR-ENG-4 | 插件/皮肤像桌面端一样安装 | ✅ | 同上；9 预装含皮肤市场与侧栏/团队/记忆等第三方插件 |
| FR-ENG-5 | 纯 JS 引擎 OTA 与壳解耦；原生库只随 APK（AD-7） | ✅ | M3；t6 |
| FR-ENG-6 | 远端 host（SSH）/终端面板等保留 M4 范围内；node-pty 不可加载时以 JS 替代或降级（D-6/D-9） | 🟡 | node-pty glibc 依赖 `ERR_DLOPEN_FAILED` 复验两次，真机不可加载；功能以降级/替代为前提，未在 0.4 下重新逐项确认终端面板可用性 |
| FR-ENG-7 | 其余工具面：billion-context（libbili_node.so，127.0.0.1:18787）、dsh-context、subagent-models 等预装插件可用（v2.1 移除 dsh-help-me-to-ask） | ✅ | 8 插件真机加载正常（t6）；单插件功能深度复验不在本轮范围 |

### 5.2b 穿墙执行与运行环境（FR-EXEC / FR-ENV，M4.1）

| ID | 需求 | 状态 | 证据/说明 |
|---|---|---|---|
| FR-EXEC-1 | 壳层 exec 穿墙：`execViaLinker64(binaryPath, args)` = `exec /system/bin/linker64 <私有目录动态二进制> <args>`，args 透传、exit code 回传（targetSdk 36 下获得 target 28 自由度，D-12） | ✅ | M4.1 交付：真机 API37 PASS 6/6（exit_code=42、args 透传、logcat 无 EACCES，reports/20261231-183843-cqtrks）；API35 模拟器口径由 spike T2/T3 覆盖；用例 ONB-EXEC-001 |
| FR-ENV-1 | android-env.cjs PATH 透明层：`DSH_HOME/bin/` 下动态二进制经 linker64 运行，node child_process 与插件裸 exec 透明受益（不改调用方）；静态与 nativeLibraryDir 二进制行为不变 | ✅ | M4.1 交付：真机 API37 PASS 5/5（exit_code=42、caller_unmodified=true，reports/20261231-183824-ghqxdd）；装机 APK 内透明层与 repo 源逐行一致；用例 ANDROID-ENV-001 |

### 5.3 设备能力（FR-CAP）

| ID | 需求 | 状态 | 证据/说明 |
|---|---|---|---|
| FR-CAP-1 | 能力桥：Kotlin ↔ 引擎 socketpair 换行 JSON-RPC 2.0（`DSH_BRIDGE_FD`），capability list/invoke/cancel；控制副通道 `android/host/listen`、`android/host/ready` | ✅ | M1 起；ARCHITECTURE §3 |
| FR-CAP-2 | 14 项设备工具从桩转真并经 RPC 真机可调 | ✅ | M2a：`docs/T104-tools-14.md`；`docs/M2-cap4-verification.md` |
| FR-CAP-3 | 权限缺失（permission_missing）→ 原生授权卡 → 用户授权后自动继续原调用；永久拒绝引导系统设置 | ✅ | M1/M2；PermissionActivity requestedId fallback；t36 真机 |
| FR-CAP-4 | 后台屏（虚拟屏）：Android 14+ 门控（D-11 后全量基线可用）；含按应用静音等 | ✅ | M2b：`docs/M2-cap4-verification.md`；M2b-plus 按应用静音真机六门 PASS |
| FR-CAP-5 | 工作目录：home 子目录 / 外部存储，树 URI → 真实路径，prompt 前校验 | ✅ | M2a：t66 真机 UI 端到端 PASS（19:13）；android home/documentDir 分支见 `M2-exit-review.md` / t78 |
| FR-CAP-6 | Shizuku 优先、否则自连 ADB 的 `DeviceShell` 统一入口，结果标注 via；仅 Shizuku binder 可做的能力（后台屏/ShellFiles）单列 | ✅ | M2b：t34 真机 `via=shizuku`（uid=2000）；LocalAdb 自连 ADB 代码移植完整，本轮真机验证走 Shizuku 通道 |
| FR-CAP-7 | 无障碍授权后的手机操作（D-8 新增目标） | ✅ | M2b 能力集真机通过；具体工具清单见 T104 文档；Xiaomi/ColorOS 等 ROM 未测 |

### 5.4 权限与 Shizuku（FR-PERM / FR-SHK）

| ID | 需求 | 状态 | 证据/说明 |
|---|---|---|---|
| FR-PERM-1 | 15 项权限目录、逐项状态 ✓/○、跳系统授权页、运行时授权后返页不丢上下文 | ✅ | t36 真机 14 项冒烟机器项全过 + 目检 5 项；M4 进设置页①权限区（PermissionCatalog 15 项逐项 + 计数摘要）；t21① |
| FR-PERM-2 | 权限说明与用途文案、三语资源化 | ✅ | t18：PermissionCatalog title/purpose strKey 化，values/values-zh/values-ru 各 307 键→383（t19/t29，v2.1 回写） |
| FR-PERM-3 | 开机自启开关（默认关，放权限页；设置页⑤也可达），幂等注册 BootReceiver | ✅ | t13（BootAccess）；t21①；ROM 厂商层自启仍引导系统设置 |
| FR-PERM-4 | 权限缺失卡片从 Web 侧（permission_missing）深链到对应原生授权项 | ✅ | dshdroid://permissions → PermissionActivity；t36 |
| FR-SHK-1 | 内置官方 Shizuku APK 一键装/升（构建期哈希+签名校验） | ✅ | M2b；v2 未在 0.4 基线重测 |
| FR-SHK-2 | Shizuku 引导（启动/无线调试/重启后需重启 Shizuku） | ✅ | M2b；设置页② Shizuku 区四入口（授权/打开/安装/开发者选项）+ ShellAccess 探针现状（t13） |
| FR-SHK-3 | 自连 ADB（mDNS 发现、SPAKE2 配对、通知 RemoteInput 输码、`pm grant` 取 `WRITE_SECURE_SETTINGS`、空闲 3 分钟断开） | 🟡 | 代码移植完整（LocalAdb）；本轮真机仅验证 Shizuku 路径，自连 ADB 未做真机主验证 |
| FR-SHK-4 | Shizuku 未就绪时显示卡片、就绪后自动继续 | ✅ | M2b；t34 |

### 5.5 自动化与入口（FR-AUTO / FR-ENTRY）

| ID | 需求 | 状态 | 证据/说明 |
|---|---|---|---|
| FR-AUTO-1 | TriggerHub 规则核心迁移（四类触发器：定时/通知/充电/区域；条件；cooldownSeconds/dailyLimit/不重叠；同规则模型与 DB） | ✅（主机） | t10：JVM 单测 49/0 全绿；t14 实库 DDL 与 RuleSchema 一致 PASS |
| FR-AUTO-2 | 定时触发：AlarmManager 精确闹钟，无权限走非精确降级并在 UI 说明 | ✅ | t14 真机：探针规则 Time onceAtEpochMs=now+100s，armed=1，`dumpsys alarm` RTC_WAKEUP *walarm*:com.dsh.shell.trigger.TIME 窗口内投递，rule_runs 落库 + automation 通知；设备未授 SCHEDULE_EXACT_ALARM，非精确窗口降级口径成立 PASS |
| FR-AUTO-3 | 通知触发：通知使用权授予 + 通知到达驱动 | ✅ | t14 通知使用权已授予 PASS；通知监听服务 BIND_NOTIFICATION_LISTENER 在 manifest |
| FR-AUTO-4 | 充电触发 | ✅ | t14 充电 BLOCKED（环境：dumpsys 不补发广播、USB 物理直连无法真拔）→ R8 坐实充电死代码（TriggerReceiver 无 BATTERY_CHANGED 分支、charging 分支忽略 connected+EXTRA_STATUS 误判）→ t43/t46 修复 → **ROUND9/10 真机物理拔插 rule 11/12 各 fired started + rule_runs + 通知（用户确认）** → t47 dropped 静默 → ROUND11 daily_limit 轰炸复发诊断 → t48 门禁拒绝全静默 → **t49 复验 PASS**（3 分钟插线零通知；daily_limit→1 直测 30+ 次拒绝且 dumpsys 通知计数＝零）。最终壳 sha256 E4938DA2…7F289A；闭合记录 `FR-AUTO-DEVICE-CLOSED.md`；遗留 t48 壳物理拔插机会性复确认（无代码风险） |
| FR-AUTO-5 | steps 直调 CapabilityHub（不启引擎不调模型） | ✅ | t14 触发→门禁→执行→落库→通知链路通；Steps 不受 Agent 腿 401 影响 |
| FR-AUTO-6 | Agent 动作腿：起 `auto_<ruleId>_<uuid>` 会话，带引擎认证 Cookie 且同源（origin）；LAN 下不因 watchdog 误杀离线 | ✅ | t20 修 cookie（主机 M4FrAutoTest 56/0）；t22 修 origin（回环同源通过，LAN Host 不匹配 401）；t23 LAN 真机 FAIL `engine_offline`（watchdog 探活 127.0.0.1）→t24 修；**t25 拆分 t31/t32/t33：t31 ✅ 真机 agent 腿端到端 PASS**（t38 壳 session.create 200 + rule_runs started + automation 通知，证据 t31-lan-agent/RESULT.md）；EntryCheck 50/0、UpdateCheck 105/105、其余 harness 全绿 |
| FR-AUTO-7 | 自动化管理 UI：列表、新建/编辑/启停、保存落库 | ✅ | AutomationActivity 存在；t14 发现入口不可达→t19 在设置页增设⑦自动化规则区（已启用规则数摘要，读失败回落 0，onCreate/onResume 双调用；t21② 可达 PASS）；t23 发现表单保存被 IME 交互关闭不落库→t24 修（保存前 hideIme，成功显式 dismiss；t24FixCheck 7 项门禁）；**t25 拆分 t32 ✅ 表单保存落库 PASS**（rules 表行+spec 正确+引擎采纳排程；t35 修 UI 可见性后 t36② 复验 PASS） |
| FR-AUTO-8 | 管理 UI 不用 dsh-schedule，沿用原生自动化页 + 跳 Web 会话深链 | ✅ | t19/t24；AutomationActivity 由设置页⑦同应用 startActivity 启动（exported=false 不受影响） |
| FR-ENTRY-1 | 深链 `dshdroid://`：permissions / settings / engine / diagnostics / web/settings / web/session/<id> | ✅ | t11；t21③ 深链→SESSION PASS |
| FR-ENTRY-2 | 通知入口（任务在跑/待审批/待解锁通知，点击回对应视图；不依赖 WebView 已启动） | ✅ | t11；通知渠道与深链主机测试通过；t21 清单未把通知点击列为抽验项 |
| FR-ENTRY-3 | 快捷设置磁贴（2x1）+ 分享目标（SEND/SEND_MULTIPLE） | ✅ | t11；t21③ 分享→SHARE PASS |
| FR-ENTRY-4 | 悬浮球（52dp，可关；主界面前台自动隐藏；点按/长按拖动/发送当前屏） | ✅ | t11；t21③ 悬浮球 182 px 点按移除、长按拖动 PASS |
| FR-ENTRY-5 | 静态/动态快捷方式 + requestPinShortcut；可绑侧键 | ✅ | t11/EntryCheck；真机是否绑定侧键未记 |
| FR-ENTRY-6 | Web 设置页入口区块（Android 设备）→ 原生设置页 | ✅ | t17；t21① |

### 5.6 诊断、兼容、升级（FR-DIAG / FR-COMPAT / FR-UPG）

| ID | 需求 | 状态 | 证据/说明 |
|---|---|---|---|
| FR-DIAG-1 | 引擎日志轮转与崩溃取证（ApplicationExitInfo → exit-*.txt、tombstone、logcat DSH-ENGINE、engine-stdout.log、更新 journal） | ✅ | EngineService/EngineManager；t6 证据含 oom-crash-logcat（属壳 OOM 事故取证）；轮转份数等逐项未复验 |
| FR-DIAG-2 | ReliabilityDoctor 一键体检（精确闹钟/后台弹出/自启/电池/无障碍等，带修复 Intent） | ✅ | 设置页⑥诊断；t13；t6 截图 |
| FR-DIAG-3 | 引擎管理页：当前状态卡、检查更新、下载/校验/进度、已暂存待空闲重启、高级区（回滚上一版等） | ✅ | t6 截图 m6-checkupdate.png / m6-mgmt.png；真实升级全流程 PASS |
| FR-DIAG-4 | 一键导出诊断包 zip（日志+版本矩阵+设备信息，剔除凭据，发送前预览） | ❌📝 | 旧 PRD 设计项；未见交付证据 |
| FR-DIAG-5 | 安全模式启动 + 坏插件崩溃归因 | ❌ | 旧 PRD FR-SET-8 / DIAG-4；**未交付**（U-12） |
| FR-DIAG-6 | WebView 渲染进程挂掉 3s 内重建、console error 自检 | 📝 | 尚未见实现/验证证据；M1 崩溃恢复 ≠ 该项已验 |
| FR-COMPAT-1 | 请求期插件资产别名（loopback + 裸根路径 + 白名单扩展 + 两处 node_modules + MIME + `X-DSH-Compat: plugin-asset-alias`） | ✅ | t5 首验 FAIL→t7 修（兼容调用移到 isForMainFrame 早退前）；t5 终验 PASS：200 + `Content-Type` 为 WOFF2 + `X-DSH-Compat: plugin-asset-alias` + `cache-control: no-store` + `client-via: shouldInterceptRequest`、FONTS 31/31 loaded、4 位图 OK、logcat 13 条 serve；t21 在 0.4.0-rc.1 复验 PASS：CDP fetch 3 字体 200 + x-dsh-compat 头、logcat 6 条 serve；**FR-COMPAT-1 真机验收完成** |
| FR-COMPAT-2 | 兼容扫描与清单（exports 缺 `./assets/*` 或 client.js 裸根引用 → 管理页⑤；onResume 重扫） | ✅ | t5/t6：⑤清单列 dsh-claude-style 缺 `./assets/*` export、裸根相对引用 8 条（`sec5-compat-list.txt`、`mgmt-05-compat-list.png`） |
| FR-COMPAT-3 | 不改插件文件、不做通用反代；合法 `/plugins/...` 不接管；防穿越 | ✅ | 代码审计 + 用例；t7 |
| FR-UPG-1 | 检查更新→下载→验签→暂存→空闲重启→提交 全链（stable/beta 通道、自动检查开关、双确认） | ✅ | t6 真机 0.3.0-rc.4→0.4.0-rc.1 PASS（KEEP_CURRENT→检查→下载 361,425,766 B→安装确认→提交→探针→0.4 激活） |
| FR-UPG-2 | sha256/Ed25519 不符拒装并删文件，不切 current；只升不降 | ✅ | EngineUpdater 状态机 + UpdateCheck 105/105 主机门禁；t4 生产密钥签名链路；真机负例（篡改包）未见报告，属主机测试 |
| FR-UPG-3 | 新版本探针失败自动回滚旧版可用 + 失败日志入口 | 🟡 | 代码路径 + 主机测试；真机未触发失败探针报告 |
| FR-UPG-4 | 升级后会话数据/三方插件/工作区完整 | 🟡 | t6：升级后 9 插件预装 + SPA 正常；会话历史与工作区逐项前后对照未在报告单列；profile 在 DSH_HOME 不随引擎目录替换 |
| FR-UPG-5 | 回滚上一版、清下载缓存、自定义源、本地导入、启动参数、常驻开关等高级项 | 🟡 | 管理页高级区与回滚入口已在 t6 截图/代码在盘；**回滚按钮实弹触发未验**（U-3）；其余子项本轮未逐项真机复验 |
| FR-UPG-6 | 卷下载健壮性：流式校验避免大包 OOM；kill/断网/低电不损坏现有版本；断点续传 | ✅ | t6 OOM 修复：64 KB 流式 sha256；重建壳后真机全流程通过 |
| FR-UPG-7 | APK 更新与引擎更新独立；minShellVersionCode 等不兼容时阻断不静默降级 | ✅ | 清单校验顺序实现；UpdateCheck 主机门禁 |
| FR-UPG-8 | 白名单纯 JSONL 更新日志 | ✅ | t6 证据 `engine-update-journal.jsonl` seq57–67 |

### 5.7 规划/未证实交付的旧 PRD 条目（如实登记为未交付 📝）

| 旧 ID | 内容 | 状态 |
|---|---|---|
| FR-SET-8 / FR-DIAG-4 / FR-DIAG-5 | 安全模式、坏插件归因、崩溃自动安全启动、诊断包导出 | ❌ 未交付（§9 U-12） |
| §9 本地统计 `files/dsh-home/metrics.json`（启动耗时/崩溃/升级成功回滚次数，可查看清除） | 本地指标文件 | 📝 未见实现证据；零遥测口径仍成立 |
| FR-DIAG-6 | 渲染进程挂 >3s 自动重建 WebView（保留 URL + 重签 token） | 📝 未见实现/验证证据 |
| — | 默认 9 插件之外的「兼容差异防范表 G1–G6」主机用例、FR-PERM-6 通知白名单/勿扰子页、FR-SET-2 中预算/常驻/语言等逐项设置 | 📝/🟡 部分实现，未逐项验证 |

---

## 6. 非功能需求与实测

### 6.1 性能与内存（t12 基线 / t21 复测，报告 `M4-PERF-BASELINE/REPORT.md`、`t21-acceptance/REPORT.md`）

| 指标 | 目标/口径 | 实测 | 判定 |
|---|---|---|---|
| 壳冷启 P50 | ≤5s（热启口径） | **1073 ms**（9 次，t12）；t21 复测 1071 ms | PASS |
| 首屏热启 | ≈1.0s | t12 ≈1.0s PASS；t21 同量级无劣化 | PASS |
| 首屏冷启 | 早期目标 ≤2.5s 等 | t12 **≈8.0s FAIL**：引擎冷启 **7.3s** + SPA 0.7s；t21 引擎 listening 7577 ms | 未达标（引擎侧成本，非壳）；见 U-10 |
| 能力桥往返延迟 | ≤15 ms P50 | 本设备 CDP `/json` 无响应，桥延迟 N/A；adb forward RTT P50=113 ms 仅上界 | 未测（U-8） |
| 30 分钟 soak 内存 | 堆上限 768 MB、RSS 峰值 ≤1.2 GB；无泄漏 | t12：峰值 RSS **597.0 MiB** / PSS 413.5 MiB；平台期 552.6 / 368.2；末-首漂移 **−44.6 MB**（GC 收敛）；t21：峰值 PSS **383.6 MiB** / RSS **569.2 MiB**，平台无爬升（优于基线） | PASS |
| 崩溃率 | 0 FATAL | t12 全窗口 0 FATAL；t18 修后 t21 仅 ru 冷启崩溃缺陷已由 t22 修复 | PASS（t25 再复核） |

### 6.2 体积与存储

| 项 | 数值 |
|---|---|
| 当前壳 APK | 609,249,563 B（581.0 MiB）；双 ABI libnode 各 112,194,968 B；内嵌 `assets/engine/engine.zip` 361,440,752 B（含壳层附加件：pnpm、种子插件等），APK 内以 STORED 存放 |
| 引擎 OTA 包（0.4.0-rc.1 已发布资产） | 361,425,766 B（真机 t6 下载量；sha16 `9f862ad1aaa4f417`） |
| slim 引擎包（0.3.0-rc.4，t14 实测） | 135,548,087 B（129.2 MiB），原始 452,745,117 B，sha256 `7ac55ff75281936fb079639f7f447dec4002e76d72838fd85e8e427e5346806b`（较 t2 基线 −23.8%；由平台原生二进制剪枝得到：libreoffice-kit / sherpa-onnx / dsh-cua 等平台变体与 win32 helper）。**用户 2026-12-29 拍板：引擎不再精简，slim 129.2 MiB 为终态基线** |
| 历史口径 | 早期「APK ≤180 MB / ≤185 MB」（U-3、D-9⑤ split per-abi ~146MB）为 M1 阶段估算，已被当前实测 581 MiB 取代，文档不得再引用为达标结论 |
| t26（安卓剪枝版） | 目标 ~150 MB 量级、替换 release 资产并重签 engines.dsh（同 versionId）。**首次尝试 failed（Model output-token limit，MAX_TOKENS），截至 09:55 看板上又回到 pending（待重做/重派），无成品**；证据仅 `T26-PRUNE-040/README.md` 剪枝清单与「产物待填」表。是否继续/取消以用户最新拍板与 captain 决定为准（U-1） |
| 存储建议 | 用户侧预留空间 ≥ 解压后引擎树大小 + 更新暂存 + 1 份旧版保留；具体门槛待按最终资产重算 |

### 6.3 兼容性

- Android 14–16（API 34–36）为设计目标档；minSdk 34、targetSdk 36（D-11，取代 D-4/D-10 的 31）；Android 13 及以下不支持。
- **真机实测环境**：OnePlus 7T Pro（序列号 d25353bb，USB 直连本机；实测系统版本高于 Android 16 设计档，具体构建以设备 `getprop` 为准）；模拟器仅用于早期可行性（x86_64 libnode 已验证）。MIUI/HyperOS、ColorOS、OriginOS、MagicOS、One UI、Pixel 等 **均未在多厂真机验证**（早期 DoD 矩阵未满足）；OEM 保活/自启拦截仍为已知风险。
- ABI：当前产物含 arm64-v8a + x86_64；`build.ps1 -Arm64Only` 可出单 ABI。首发正式发布形态（双包 or 单包）未最终定稿。
- WebView：内核 <120 降级提示；不假设 GMS。
- 可靠性：引擎崩溃退避 1/2/4s、10 分钟 3 次熔断、空闲 5 分钟 shutdown；引擎探针失败回滚；更新失败不损坏现版。

### 6.4 安全（详见 SECURITY.md；此处为 PRD 级要求与实现态）

| 要求 | 实现态 |
|---|---|
| 回环最小暴露面（token、Origin/Host、trustedHosts、限流） | ✅ M1 起 |
| LAN：默认关、风险披露、自选 IP、token 强制、白名单 IP、NSC/CSP 同步 | ✅ 代码/设置页；LAN 端到端可用性复验中（t25） |
| WebView 安全配置（无 @JavascriptInterface、dshdroid:// 受控、禁 file/content access） | ✅ |
| 能力授权分层：hardline、sms_send/notification_reply 每次确认、无人值守白名单、锁屏 needsUnlock、Keystore SecretStore | ✅ M2；细节见 SECURITY §4 |
| 供应链：lockfile、engine.zip 确定性、Ed25519 公钥内置、签名校验 | ✅ M3（keyId `dsh-prod-20261228`）；`--ignore-scripts` 仅构建期，运行时市场安装生命周期由 pnpm/市场决定 |
| 凭据与日志脱敏：验收截图/日志含账号标识与临时入口 token 仅留本机构建目录，不入公开仓库 | ✅ 口径 |
| 逐插件沙箱/安全模式/恶意插件拦截 | ❌ 未交付（所有插件同 app uid，可读应用私有文件、访问回环、拉 Node 子进程） |

### 6.5 隐私、合规、国际化与无障碍

- **零遥测**：不接第三方统计/crash 上报；不向官方回传本地指标（本地 metrics 文件为规划，未证实实现）。
- **合规**：开源许可与 NOTICE 随仓库；「社区项目，与 DeepSeek 官方无关联」声明；发布走 GitHub Releases；APK 三签名 + SHA-256 公示口径保留。
- **i18n**：壳 en / zh / ru 三语 383 键对齐（t19/t29，v2.1 回写）；Web 设置区块四语（en/zh/ja/ru）；dsh Web 前端语言随其自身。
- **无障碍**：触摸目标 ≥48 dp；开关 contentDescription 已补齐并真机 PASS（t23）；全量图标/播报审计未完成（U-5）。

---

## 7. 决策记录（保留理由；按时间）

> 完整论证见 `docs/decisions/*.md`、旧 PRD §4.6 与 §7–§10（历史文本）；下表为决策与理由摘要，状态按 2026-12-29 实现态刷新。

| 编号 | 决策（日期/来源） | 理由 | 落地状态 |
|---|---|---|---|
| AD-1 | UI 承载 = WebView 加载 dsh Web，而非 Compose 复刻 | 复刻会与 Web 插件生态永久分叉；WebView 直接获得全部官方能力，代价是系统权限流需另做 | ✅ M1 起 |
| AD-2 | 新增自有 profile/bundle（最终技术标识 `dsh-mobile`），dsh 零 fork | 避免 `web` profile 的桌面默认行为（open/0.0.0.0/otel 等）；与 DSH-Android 的 bundle-android 同构 | ✅ |
| AD-5 | 权限页做成原生页（对齐 DSH-Android PhoneSection），Web 侧只放深链/缺口卡 | 系统运行时权限与受限设置（无障碍/通知使用权）无法在纯 Web 完成 | ✅（演进为独立 PermissionActivity + 设置页①区 + dshdroid://permissions） |
| AD-6 | 「我们的设置」独立承载：原生设置页多区 + Web 设置页仅经官方扩展点注入 Android 区块 | 沿用 dsh 原生设置页、不复制/覆写其设置项 | ✅ M4 实际为独立 `SettingsActivity` 七区（旧「壳内底部 Tab」作废），加 `@dsh-android/plugin-android-settings` settings.section |
| AD-7 | OTA 只升纯 JS 引擎；libnode/librg 等原生库随 APK | Android 14+ 禁止从应用目录加载未随 APK 分发的 .so；绕开系统校验是安全与合规双雷；Node 大版本变更引导升 APK | ✅ M3 |
| D-3 | 首发引擎随 APK 内嵌 `engine.zip`（方案 A），不做首启下载（2026-12-23 用户拍板） | 首启不联网、不被升级链路卡首启、出厂 assets 永不删除可兜底；方案 B 仅留作 P2 | ✅ M1 起；首启解压校验后启动；仍要建完整 OTA 链 |
| D-4 → 被取代 | 曾定 minSdk 31（Android 12） | — | 被 D-11 取代 |
| D-5 | `@dsh-android/android-settings` 客户端插件进首发（D-9 ②） | 沿用 dsh 设置扩展点 | ✅ 以 `plugin-android-settings` 落地（t17）；包名与旧文档 `@dshdroid/android-settings` 不同 |
| D-6 | 远端 host（SSH）/终端面板保留 M4 范围（D-9 ③） | 不延期；但 node-pty 原生模块真机不可加载（glibc，ERR_DLOPEN_FAILED 复验两次），须以 JS 替代或降级为前提 | 🟡 范围保留，原生 pty 不做默认 |
| D-7 | 引擎发布源 = GitHub Releases（D-9 ④） | 与 DSH-Android 一致；国内可达性为已知风险，不达标时复评镜像 | ✅ t4/t6 发布与下载验证 |
| D-8 | 项目名/App 名统一 DSHA；三条目标复核：插件皮肤可装（确认）、Shizuku+无障碍手机操作（新增能力）、后台运行定时唤醒（保活扩展）；profile 技术标识不改名（2026-12-23 用户指示） | 品牌统一；技术标识随项目改名会破坏解析链 | ✅ 命名已统一；三条目标随 M2b/M4 落地；App 包名最终为 `com.dsh.shell`（旧建议 com.dsha.app 未采用） |
| D-9 ① | 内存红线：功能优先，先接受超线（M1 实测 RSS 480–728 MB 超早期 ≤300 MB 目标），内存专项进 M2 | 真实载荷 + 原生渲染正常水位；PRD 目标按实测修订 | ✅ 目标已按实测改为堆 768 MB / RSS ≤1.2 GB；t12/t21 soak PASS |
| D-9 ⑤ / U-3 | APK 交付走 CI 重建通道，split per-abi 双包各 ~146 MB（当时口径） | — | 早期估算已被当前产物（581 MiB 单 APK 双 ABI）取代；CI 重建口径保留 |
| D-10 | 2026-12-24：M2 拆 M2a（载荷与工具面真实化，出口 alpha-2）/ M2b（Shizuku·ADB 增强+后台屏，出口 beta-1） | 两半依赖面不同（M2b 需 shell 身份与 API34/后台屏），捆在一起一处缺设备全段停摆；拆后工具面先出包先用 | ✅ 结构生效；D-10 ① 的 Android 12 口径被 D-11 取代；M2a/M2b 均已交付 |
| D-11 | 2026-12-27 用户拍板：① 最低支持抬到 Android 14 / API 34（全设备统一支持后台屏）；② 局域网访问提为正式功能（默认关、风险披露、自选 IP、token 强制、白名单 IP）；③ 开机自启做成开关放权限页（默认关） | 用户原话「最低支持还是改成安卓14，这样都支持后台屏……程序应该支持局域网访问，所以要向外开放接口。开机自启可以考虑做成开关放在计划中的权限授权页面」 | ① ✅ minSdk 34 代码落地；② 🟡 已实现、t25 复验 LAN 端到端；③ ✅ |
| 2026-12-29 用户拍板（m01093） | ① 引擎不再精简（以既有 slim 129.2 MiB 实测为终态基线，不继续精简）；② 引擎直接更新到目前最新 v0.4.0-rc.1；③ 真机已插着（OnePlus 7T Pro / d25353bb），测试可以进行 | 用户直接指示 | ② ✅ t6 升级 E2E PASS；③ t6/t21/t23 已用；① t26「安卓剪枝」与「不再精简」的关系见 U-1，待口径收口 |
| 2026-12-29 用户拍板（~09:03） | 品牌图标与开屏保持现状（logo 已拍板保持；开屏实测 0.703× 等比缩放可接受） | 用户回复「可以的」 | ✅ 关闭 U-2，不再改开屏 |
| 引擎升级硬规则（旧 PRD §7.5） | 只升不降；下载+安装双确认且版本一致；开启即检查（每次引擎启动一次，不周期轮询）；白名单纯 JSONL 日志 | 安全与可解述性：不让用户装到不确定版本、不偷装、不泄露 URL/原始报错 | ✅ M3 落地（UpdateCheck 105/105） |

---

## 8. 里程碑状态（M0–M5）

| 里程碑 | 目标 | 状态 | 依据/出口 |
|---|---|---|---|
| **M0 可行性 Spike** | S-1…S-6 实测（Node 内嵌、dsh 启动、回环、插件、原生模块、内存等） | ✅ 已签（eff97d6） | 旧 PRD §11；ARCHITECTURE §4 |
| **M1 最小可用内核** | 自建 libnode + profile/bundle、能力桥、权限页、引擎生命周期、引导、崩溃恢复；内嵌 engine.zip（D-3）；品牌图标/开屏 | ✅ 已交付（alpha 内部包，真机可用） | `docs/M1-readiness.md`；D-9① 内存超线登记；t31 真机机器可采项全过 |
| **M2a 载荷与工具面真实化** | 14 项设备工具从桩转真、组合层、保活与体检、工作目录、内存治理 | ✅ 已交付（alpha-2） | `docs/T104-tools-14.md`、`docs/M2-cap4-verification.md`、`docs/t34-memory-governance.md`、`docs/T35-android-shell-combination.md` |
| **M2b Shizuku/ADB 增强 + 后台屏** | FR-SHK-1..5、后台屏、按应用静音等 | ✅ 已交付（beta-1） | t34 via=shizuku uid=2000；M2b-plus 按应用静音真机六门 PASS；后台屏（D-11 后全基线） |
| **M3 引擎升级** | 引擎清单/签名/下载/验签/暂存/探针/提交/回滚、管理页；发布 0.4.0-rc.1 | ✅ 已交付 | t4 生产密钥签名；t6 真机 0.3.0-rc.4→0.4.0-rc.1 全流程 PASS，OOM 修复后激活 engine-9f862ad1aaa4f417；0.4 下 FR-COMPAT-1 PASS |
| **M4 入口·自动化·打磨** | FR-AUTO、FR-ENTRY、原生设置页收纳、i18n/无障碍、性能基线、真机总验收 | 🟡 **功能基本交付，出口未关闭** | 壳侧：t10 TriggerHub ✅、t11 入口 ✅、t12 性能基线（冷启首屏 FAIL、桥延 N/A、回滚 BLOCKED）、t13 设置页六区 ✅、t15/t18/t19/t20/t22/t24 修复 ✅；真机总验收 t21 **6/9 PASS**（⑥ TalkBack、⑦ Agent 腿未过；ui 缺陷 ru 冷启崩）→ t23 复验（TalkBack PASS；ru 冷启 PARTIAL；LAN Agent 腿 FAIL + 表单保存缺陷）→ t24 两修 → t25 拆分 t31/t32/t33 全收（agent 腿端到端 PASS、表单保存落库 PASS、U-9 核查完成）；**FR-AUTO 充电触发全链真机验收完成**（t48 门禁拒绝全静默 + t49 复验 PASS，最终壳 E4938DA2…7F289A，闭合记录 FR-AUTO-DEVICE-CLOSED.md）。t21 九项中：①设置七区 ✅ ②⑦入口 ✅ ③FR-ENTRY 四件 ✅ ④FR-COMPAT-1 ✅ ⑤ru 热路径 ✅ ⑧冷启无劣化（1071ms/7577ms）✅ ⑨Soak ✅；⑥⑦ 经 t31/t32 修复确认 |
| **M4.1 linker64 穿墙** | 壳层 exec 穿墙能力（targetSdk 36 下获得 target 28 自由度）：execViaLinker64 包装函数、android-env.cjs PATH 透明层、node_runner.c 生态适配 | ✅ **已交付出口关闭**（2027-01-01：真机 API37 双用例 PASS 6/6 + 5/5，audit-matrix exit 0，见 `docs/M4.1-linker64-plan.md` 与 D-12） | 出口=内部 nightly 包达成：穿墙 exec 用例真机 PASS + audit-matrix gate 绿；不改变引擎进程内托管架构与 nativeLibraryDir 出口 |
| **M4.2 proot 链路 Spike** | proot 经 linker64 完整链路可行性：静态/动态 proot 经 linker64、ptrace 拦截、sysroot/ld.so 伪造、execve 重定向链、apt/dash 生态端到端 | ✅ **出口关闭（2027-01-01）**：REPORT 定案（`repo/spike/proot/build/notes/REPORT.md`）——**可行，但必须走「真实解释器 execve」路线（FORCE_INTERP）**：动态 guest 直接 execve 真实 linker64（argv=[interp, guest argv...]，内核在 tracee 主栈构造栈，API37 安全），静态 guest 走 SKIP_LOADER 直 execve。五格实测：T2/T4/T5 可行、T1 部分可行（stock built-in loader 在 API37 对任何 guest 全灭——MAKE_STACK_EXEC fresh-mmap 栈被 API37 bionic execve 拒绝）、T3 shell uid 可行（真 app-uid 验证待 app 侧 harness，登记边界）；apt-stub 端到端验证（真 debootstrap rootfs 未覆盖，登记边界）。**实施里程碑待用户批准**（merge 门禁=CI 全绿+全量测试） |
| **M4.3 proot 运行时集成** | 把 M4.2 证明可行的 proot FORCE_INTERP 路线集成进产品：proot 动态形态打包进 APK + 最小 rootfs 首次解压 + DeviceShell.prootLaunch + android-env 透明层扩展（rootfs 内请求改写）+ QA proot 组 + 真机验证 + 新架构 APK | ✅ **已交付出口关闭（2027-01-01）**：merge main（82c8486 + 3c56ca1，D-QA-25）——真机 RUNTIME-001 8/8 + ROOTFS-001 9/9 PASS（bionic 库进 rootfs、PROOT_TMP_DIR 自备、驱动部署口径对齐三处修复），模拟器 proot 断言全绿（x86_64 ABI 重解压修复），本地 CI gate 全绿；interim APK 资产路径 bug（`engine/` 前缀缺失）已修 | 边界维持 D-QA-23（真 debootstrap rootfs、真 app-uid ptrace） |
| **M4.4 数据持久化主存储** | 文档级数据（会话/设置/账号）持久化到共享存储：Documents/DSHA 为 master + 内置 dsh-home 为运行缓存（壳层导入/导出，引擎零改动），解决卸载重装丢数据（Find N3 崩溃暴露）+ ColorOS 存储拒绝场景 | ⚪ **已立项待开工（2027-01-01 用户指示「先按这个方案记下来」）** | 方案细节与待探索项见 `docs/M4.4-documents-master-plan.md`；用户提示「今后得找到更好的解决方案」——引擎原生外部存储路径/云同步/FUSE 等方向待评估；merge 门禁同 D-QA-22 |
| **M5 发布** | 正式发布（v1.0 GA）：release 资产与签名清单终稿、体积定稿、文档齐全、合规声明、用户侧验收 | ❌ 未开始/未定稿 | 发布资产仍是 361,425,766 B 的原 OTA 包（t26 安卓剪枝首次尝试 failed、任务回到 pending，无成品）；ARCHITECTURE/SECURITY 待回写；RUNBOOK/产品介绍在办（t29/t30）；正式验收范本见 `docs/RUNBOOK-device.md` |

**M4 出口清单（还差什么）**
1. ~~t25 结论~~ ✅ 已收：t31 agent 腿端到端 PASS、t32 表单保存落库 PASS（见 §5.5 FR-AUTO-6/7、U-7）；soak 沿用 t21⑨。
2. 回滚按钮目检（U-3）或 CDP 恢复后自动补测。
3. ~~充电触发物理拔插补测（U-4）~~ ✅ 已闭环：ROUND9/10 真机物理拔插 PASS、t48/t49 通知治理闭环；遗留 t48 壳机会性复确认（无代码风险）。
4. ru 冷启、全量 TalkBack 目检、桥延迟复测（U-6/U-5/U-8）——可登记为已知缺口随 M5 收口。

---

## 9. 未决项、已决快照与待补测

### 9.1 已拍板、不再反复（记录在案）

- **U-2 品牌图标 / 开屏**：✅ **已拍板保持现状**。开屏设计口径为原生叠层按位图固有像素 1:1（drawable-nodpi、黑底满屏、引擎 ready/首帧/引擎死亡三路径撤层）；t5 实测为 1440/2048 ≈ **0.703× 等比缩放**；用户 2026-12-29 09:03 回复「可以的」，接受保持；t21 开屏取证正常。不再作为缺陷跟踪。
- **引擎终态基线**：用户 2026-12-29 拍板引擎不再精简，slim 129.2 MiB 为终态。任何继续剪枝的提案须先经用户。事实口径：129.2 MiB（135,548,087 B）是 0.3.0-rc.4 平台原生二进制剪枝的实测（t14）；当前 0.4.0-rc.1 的已发布 OTA 资产与 APK 内嵌包均为未剪枝的全量包（361,425,766 B / 361,440,752 B），0.4 基线是否出 slim 包待 U-1 收口。

### 9.2 仍开放/待确认

| 编号 | 未决项 | 现状与需要的动作 | 责任/触发 |
|---|---|---|---|
| U-1 | **体积最终确认** | 当前壳 APK 609,249,563 B（581 MiB，双 ABI，内嵌 engine.zip 361,440,752 B），0.4.0-rc.1 已发布 OTA 资产 361,425,766 B；slim 129.2 MiB 的实测（135,548,087 B）出自 0.3.0-rc.4 t14，0.4.0-rc.1 尚无 slim/安卓剪枝成品。用户已拍板不再精简；而此前派出、目标为「0.4.0-rc.1 补发安卓剪枝版（~150 MB 量级）并替换 release 资产」的 t26 首次尝试 failed（MAX_TOKENS），截至 09:55 看板状态回到 pending（待重做），发布资产仍是原始全量包，证据 `T26-PRUNE-040/README.md` 中剪枝 zip 体积「待填」。需确认：用户「不再精简」是否意味着取消 t26 与放弃 0.4 安卓剪枝；发布/OEM 侧到底交付哪个体积口径；正式发布 APK 是否维持双 ABI | captain/用户确认；M5 前必须收口 |
| U-3 | **回滚按钮目检** | t6/t12：WebView 内容区 uiautomator/adb 不可滚动、CDP 端口连接被关、run-as 无写权限 → confirmRollback→doRollback 未触发；目标旧树 `engine-56ad7a19a5071d7e` 在盘实证、代码路径完整。建议用户手动 30 秒：管理 → ③高级 → 回滚上一版；或 CDP 恢复后补测 | qa/用户目检；未闭环前 FR-UPG-3/5 只能标 🟡 |
| U-4 | ~~充电触发补测~~ ✅ 已闭环（留一个机会性复确认） | t14 环境 BLOCKED（dumpsys 不补发广播、物理直连无法真拔）→ R8 坐实充电死代码 → t43/t46 修复 → **ROUND9/10 真机物理拔插 rule 11/12 各 fired started + rule_runs + 通知（用户确认）** → t47 dropped 静默 → ROUND11 daily_limit 轰炸复发 → t48 门禁拒绝全静默 → **t49 复验 PASS**（静默实证 + 30+ 次 daily_limit 拒绝零通知）。最终壳 E4938DA2…7F289A；闭合记录 `FR-AUTO-DEVICE-CLOSED.md`。唯一遗留：t48 壳上物理拔插 started 通知机会性复确认（无代码风险，t48 源码 + ROUND9/10 佐证） | 已闭环；遗留复确认不阻塞 |
| U-5 | 全量 TalkBack / 图标节点审计 | t22 仅补三处 Switch contentDescription，t23 对开关 PASS；图标节点此前 contentDescription 全 0，是否全量补齐未验 | M5 或后续打磨 |
| U-6 | ru-RU 冷启动完整验证 | t22 修复源码在位（Application 级兜底注入），t23 三次冷启动无 FATAL 但无 root 无法切应用 locale → PARTIAL。需 dev/root 环境或有 ru 系统用户真机确认设置页冷启正常 | 后续复验 |
| U-7 | ~~t25 真机复验结论~~ ✅ 已关闭 | t25 因 MAX_TOKENS failed 后拆分 t31/t32/t33：t31 ✅ agent 腿端到端 PASS（t38 壳 session.create 200 + rule_runs started + automation 通知，证据 t31-lan-agent/RESULT.md）；t32 ✅ 表单保存落库 PASS（t35 修 UI 可见性、t36② 复验 PASS）；t33 ✅ U-9 插件激活核查（确认 engines.dsh 门禁停用，证据 t25-u9-plugins/）；soak 复核沿用 t21⑨ PASS | 已关闭 |
| U-8 | 桥往返延迟基线 | 设备 CDP `/json` 无响应（与 t6 同限制），桥延迟 N/A；113 ms 只是 adb forward RTT 上界 | CDP 恢复后复测 |
| U-9 | 0.4 基线下内置 android 插件门禁与工具面 | t12 记录：0.4 引擎启动时按 `engines.dsh` 门禁停用 `@dsh-android/plugin-device@0.1.0` 与 `@dsh-android/android-shell@0.1.0`（均要求 dsh 0.3.0-rc.4），属版本门禁非崩溃。t21 仅在 0.4 下复验了设置页/入口/兼容/soak，**未直接复验 14 项设备工具与能力桥在 0.4.0-rc.1 上是否全量激活**；preinstalled-plugins.json 仍列 4 个 builtins。需核实并升级插件 engines 范围或出兼容版本 | build/qa；在证伪前 §5.3 全部能力项视为 M2b 证据、0.4 基线待复验 |
| U-10 | 冷启首屏 ≈8.0s | 引擎冷启 7.3s 主导（壳热启 1.07s PASS）；早期首屏目标未达。是否接受（引擎/Node 启动成本、预热策略、常驻开关）需产品拍板 | 产品决定；不阻塞 M4 功能出口 |
| U-11 | 正式发布 APK 版本号与签名 | manifest 仍 `versionName 0.1.0-dev`/`versionCode 1`；三签名与 SHA 公示、release 清单重签未做 | M5 |
| U-12 | 安全模式、逐插件沙箱、诊断包导出、渲染进程重建 | 旧 PRD 条目未交付/未证实（§5.7）。对外文档/安全结论不得宣称已具备；是否列入后续版本由 captain/用户决定 | M5+ backlog |
| U-13 | 多厂 ROM 矩阵与自连 ADB 真机 | 仅 OnePlus 7T Pro（d25353bb）单机 + 早期模拟器；MIUI/HyperOS、ColorOS、OriginOS、MagicOS、One UI、Pixel 未测；保活/自启/精确闹钟厂商差异未验；LocalAdb 自连 ADB 路径未作真机主验证 | 后续；DoD 矩阵未满足，如实登记 |
| U-14 | ARCHITECTURE / SECURITY 回写 | 两文仍为 t88 快照（旧 profile 名、随机端口、M3/M4 未写入）；本文已按实现态写第 4 章，需以正式修订版同步 | 文档线 |

---

## 10. 风险

| 编号 | 风险 | 可能性/影响 | 现状与缓解 |
|---|---|---|---|
| R-1 | 上游 rc 节奏快、制品漂移，补丁失配导致 0.4.x 无法复现 | 高/高 | 补丁台账门禁强制：t1 验证 applies=16 / drift=1 / retired=7；取样→门禁→web dist→slim 装配流程化；t26/T102 记录剪枝清单与依据 |
| R-2 | 0.4 基线下 `@dsh-android/*` 内置插件 engines 门禁导致设备能力静默降级 | 中/高 | U-9：按版本门禁停用具明确日志非崩溃，但 14 工具/后台屏/Shizuku 在 0.4 上未复验；需核对 engines 范围并补真机冒烟 |
| R-3 | 内存与冷启 | 中/中 | 30min soak 峰值 RSS 569–597 MiB 稳定、无泄漏（t12/t21）；冷启首屏 8s 未达早期目标（U-10） |
| R-4 | 体积（APK 581 MiB、0.4.0-rc.1 OTA 资产 361 MB；历史 slim 实测 129.2 MiB 尚未用于 0.4 发布）影响分发/安装/存储 | 高/中 | 用户已接受原词「不再精简」；安装 OOM 已修（流式校验）；低存储设备/下载失败体验仍需提示与恢复；t26 状态未收口（U-1） |
| R-5 | LAN 暴露面扩大（同 Wi-Fi 可访问） | 中/高 | 默认关 + 风险披露 + 自选 IP + token 强制 + 白名单 IP + NSC/CSP 同步；无 TLS，token 明文过局域网是已披露风险；LAN watchdog/Agent 腿刚修复待 t25 验证 |
| R-6 | 自动化无人值守可靠性：闹钟 Doze 推迟、精确闹钟权限缺失、ROM 杀后台、锁屏 needsUnlock | 中/中 | 非精确降级已真机成立；Doze ≥15min 需 UI 说明；Agent 腿在 LAN 下曾因 401/误杀全失效（已修待验）；充电触发未真机验 |
| R-7 | 所有插件同 app uid，无沙箱/安全模式；第三方插件可读私有文件、访问回环、拉 Node 子进程 | 中/高 | 已知边界（U-12）；文档不得夸大安全结论；市场安装生命周期由 pnpm/插件决定，`--ignore-scripts` 仅构建期 |
| R-8 | 原生模块不可用（node-pty 等）与缺系统 git | 高/中 | 如实登记降级口径；市场内依赖原生构建/git 的包可能安装失败 |
| R-9 | 多厂 ROM（国内 OEM）保活、自启、安装拦截 | 高/中 | 仅单台 OnePlus 7T Pro 真机（非 OEM 原厂 ROM 矩阵）+ 早期模拟器；三签名 + SHA-256 公示；用户为技术型自用者，风险接受但未验证 |
| R-10 | 发布与升级供应链：密钥保管、GitHub 可达性、清单重签 | 中/高 | keyId `dsh-prod-20261228`，私钥加密存仓库外；D-7 国内可达性已知风险；t26 若替换资产须同 versionId 重签，当前未完成 |
| R-11 | 回滚/失败探针的真实路径未真机演练，真出事依赖设计正确性 | 中/中 | 代码路径在盘、旧树在盘；U-3 目检 30 秒可闭环 |
| R-12 | 文档漂移（ARCHITECTURE/SECURITY/旧 PRD 与实现脱节） | 高/中 | 本文按实现态重做并逐项标状态；U-14 回写；历史文档保留但须标时点 |
| R-13 | 上游/插件 UI 变动打破 FR-COMPAT 或 Web 设置注入点 | 中/中 | 壳侧别名兼容与扫描器通用；版本门禁与验签链；真机复验纳入每次升级出口 |
| R-14 | 法律与合规红线：SMS/通知代回复、自动化对外接口滥用 | 低/高 | 危险动作逐次确认；hardline 引擎侧守卫；LAN 默认关；对外文档声明社区项目 |

---

## 11. 证据索引与术语

### 11.1 关键证据

| 主题 | 位置 |
|---|---|
| 引擎升级 0.3.0-rc.4→0.4.0-rc.1 真机 E2E（t6） | `repo/spike/evidence/t6-upgrade/REPORT.md` 及同目录 journal/截图/logcat |
| 最终壳真机总验收（t21，6/9 PASS） | `repo/spike/evidence/t21-acceptance/REPORT.md` |
| 三修复验（t23：TalkBack PASS / ru 冷启 PARTIAL / LAN Agent 腿 FAIL） | `repo/spike/evidence/t23-reverify/REPORT.md` |
| t24 修复（LAN watchdog 误杀 + 表单保存） | `T24-WATCHDOG-SAVE/`（EntryCheck 50/0、t24FixCheck 7 项） |
| t25 最终壳复验（进行中） | `repo/spike/evidence/t25-reverify/`（仅有取证文件，无 REPORT.md） |
| 性能与内存基线（t12） | `M4-PERF-BASELINE/REPORT.md` |
| 原生设置页（t13） | `M4-NATIVE-SETTINGS/README.md` |
| i18n/无障碍（t15/t18/t19/t20/t22） | `M4-I18N-A11Y/README.md`、`T18-I18N-FIX/`、`T19-AUTO-ENTRY/`、`T20-AGENT-TOKEN/`、`T22-SETTINGS-CRASH-A11Y/` |
| 定时/通知/DDL 真机抽验（t14） | `M4-FR-AUTO-DEVICE/REPORT.md` |
| 0.4 安卓剪枝尝试（t26：首次 failed(MAX_TOKENS)，09:55 状态 pending） | `T26-PRUNE-040/README.md` |
| 剪枝正则清单 | `T102-CI-LINUX-SIZE/ledger-record.md`、`T102-CI-LINUX-SIZE/README.md` |
| 预装插件快照（0.4.0-rc.1） | `repo/android/build/preinstalled-plugins.json` |
| 当前壳/引擎包 | `repo/android/build/shell.apk`（sha256 `3160688d…3347`，t24 最终壳）、`repo/android/build/assets/engine/engine.zip`（361,440,752 B） |
| 历史交付文档 | `docs/M1-readiness.md`、`docs/M2-exit-review.md`、`docs/M2-cap4-verification.md`、`docs/T104-tools-14.md`、`docs/T35-android-shell-combination.md`、`docs/t34-memory-governance.md`、`docs/RUNBOOK-device.md` |

> 证据目录根：`C:\LOCAL\DSHA\repo\spike\evidence\`；看板：`C:\LOCAL\DSHA\任务看板.md`（行 760+ 为 12-29 的 t1–t26 流水）。验收截图与 logcat 含账号标识/临时 token，仅留本机不入公开仓库。

### 11.2 术语

| 术语 | 含义 |
|---|---|
| 壳 / Shell | Kotlin 原生应用 `com.dsh.shell`（label DSHA） |
| 引擎 / Engine | dsh 本体 + Node 运行时闭包，当前 0.4.0-rc.1；出厂包内嵌，OTA 只升纯 JS 包 |
| 出厂引擎 / factory engine | APK assets 内嵌的 engine.zip，永不删除，可作回落 |
| engine-<sha16> | 引擎安装目录 `files/engine-<sha16>/`，如 0.4.0-rc.1 的 `engine-9f862ad1aaa4f417`、旧树 `engine-56ad7a19a5071d7e` |
| engine.zip | 壳装载载荷（含 node runner 接入、pnpm、种子插件等壳层附加件）；OTA 包为发布资产 zip |
| 能力桥 / CapabilityHub | socketpair JSON-RPC，14 项设备工具 + 控制副通道 |
| TriggerHub | 自动化规则引擎（四类触发器、steps、agent） |
| 兼容清单 | FR-COMPAT 扫描出的需资产别名的插件列表（管理页⑤） |
| slim | 引擎包体积优化口径：平台原生二进制剪枝后 135,548,087 B / 129.2 MiB（t14，0.3.0-rc.4 实测，sha256 `7ac55ff7…806b`），用户定为终态基线，不再继续精简 |
| 双确认 | 引擎升级下载前确认一次、安装前再确认一次，两次版本必须一致 |
| 台账门禁 | 上游取样补丁必须与台账匹配，applies/drift/retired 可审计 |

---

## 12. 变更记录

| 版本 | 日期 | 摘要 |
|---|---|---|
| v2.0 | 2026-12-29 | 按实现态重做的完整 PRD：取代旧版 v0.17；重写架构（含 M3/M4 实物）、功能需求逐项标注 M0–M4 实测状态与证据、刷新 NFR 实测（性能/内存/体积/安全）、保留并刷新 D-3…D-11 与最新用户拍板理由、M0–M5 里程碑现状（M4 出口未关闭、t25 进行中）、未决项 U-1…U-14（含 logo 已拍板保持、体积确认、回滚按钮目检、充电触发补测、t25、0.4 android 插件门禁核实等）、风险 R-1…R-14 |
| v2.1 | 2026-12-29 | FR-AUTO 真机验收链闭合回写（docs-writer，t50）：FR-AUTO-4 充电触发 ⛔→✅（t14→t19→t46→t47→t48→t49 全链，最终壳 E4938DA2…7F289A，闭合记录 FR-AUTO-DEVICE-CLOSED.md）；FR-AUTO-6/7 ⏳→✅（t25 拆 t31/t32/t33 全收）；U-4 核心闭环（留 t48 壳机会性复确认）、U-7 关闭；M4 出口清单第 1/3 项同步勾销 |
| v2.2 | 2026-12-31 | M3 裁决回写（QA 侧，2026-12-31 用户逐项拍板）：①预装插件 9→8（承认 M4 用户裁决：移除 dsh-agent-teams、dsh-help-me-to-ask，新增 dsh-context@0.101.3；dshmarket 版本漂移 1.89.1→1.89.3 以构建清单为准）；②设置页承认六组实测口径（旧七区平铺作废）；④三语键数 311→383（t29 实测锚）；⑤冷启预算 300s 保持（t24 已落）+ 新增要求：开屏对首次开启用户提示「首次引擎开启最长约需 5 分钟」（壳侧文案，随构建侧页面内容缺口排查一并落地）；③深链 `dshdroid://` 进入最终形态：补实现 `permissions` host（现装机仅 webui/settings/workspaces/files 四 host，ENTRY-NATIVE 如实 FAIL 待实现后复验）——产品最终形态需求，移交构建侧排期；⑥⑦构建侧资产与版本漂移按新构建锚定（已落） |
| v2.3 | 2027-01-01 | M4.1 立项（队长）：新增里程碑 M4.1 linker64 穿墙（targetSdk 36 下获得 target 28 自由度）——依据 execwall spike 定案（T1/T4 撞墙 error=13、T2 linker64 降级全绿，模拟器 API35 + 真机 API37 双验证）与用户 2026-12-31 拍板维持 target 36；任务卡 T-M41-1..6（壳层 execViaLinker64 包装、android-env.cjs PATH 透明层、node_runner.c 生态适配、QA spec execwall 组、真机验证、文档留痕）；不改变引擎进程内托管架构、nativeLibraryDir 出口、Shizuku shell 域与 24 个补丁；proot 完整链路不在本里程碑（后续 spike） |
| v2.4 | 2027-01-01 | M4.2 立项开工（用户批准，AgentTeams 队）：新增里程碑 M4.2 proot 链路 Spike——proot 经 linker64 完整链路可行性（静态/动态 proot、ptrace 拦截、sysroot/ld.so 伪造、execve 重定向链、apt/dash 生态端到端）；出口=REPORT 定案，并入 D-QA-22 merge 门禁（实施代码 CI 全绿+全量测试后方可 merge main） |
| v2.5 | 2027-01-01 | M4.2 Spike 出口关闭（队长）：REPORT 定案——proot 经 linker64 在 targetSdk 36/API37/arm64 真机可行，必须走 FORCE_INTERP（真实解释器 execve）路线；stock built-in loader 在 API37 对任何 guest 全灭（MAKE_STACK_EXEC 栈被 bionic execve 拒绝）；T2/T4/T5 可行、T1 部分可行、T3 shell uid 可行；边界登记（真 app-uid ptrace 待 app 侧 harness、真 debootstrap rootfs 未覆盖）；实施里程碑待用户批准 |
| v2.6 | 2027-01-01 | M4.3 立项开工（用户批准）：新增里程碑 M4.3 proot 运行时集成——把 FORCE_INTERP 路线集成进产品（proot 动态形态打包 APK、最小 rootfs 首次解压、DeviceShell.prootLaunch、android-env 透明层扩展、QA proot 组、真机验证、新架构 APK）；出口=interim APK 预览 → CI gate 全绿+全量测试 → merge main（D-QA-22）；工作进展留档 `docs/PROGRESS-2027-01-01.md`；计划文档 `docs/M4.3-proot-runtime-plan.md` |
| v2.7 | 2027-01-01 | M4.3 出口关闭（队长）：merge main 完成（82c8486 + 3c56ca1，D-QA-25）——真机 RUNTIME-001 8/8 + ROOTFS-001 9/9 PASS、模拟器 proot 断言全绿（x86_64 ABI 重解压）、本地 CI gate 全绿；修复三处（bionic 库进 rootfs、PROOT_TMP_DIR 自备、驱动部署口径对齐）+ interim APK 资产路径 bug（`engine/` 前缀）。另：M4.4 数据持久化主存储立项（用户指示「先按这个方案记下来」）——Documents/DSHA 为 master + 内置 dsh-home 为缓存，解决卸载重装丢数据（Find N3 崩溃暴露）；用户提示今后需更好方案（引擎原生外部存储路径/云同步/FUSE 待评估），方案文档 `docs/M4.4-documents-master-plan.md`，merge 门禁同 D-QA-22 |
| v2.7 | 2027-01-01 | ① M4.3 interim APK 装机验证：发现并修复 t2 资产路径 bug（ProotRuntime.kt 常量缺 `engine/` 前缀，OnePlus 7T Pro 实测 extraction FAILED→修复后 proot 9 条目解压成功）；② Find N3（ColorOS 17）EACCES 崩溃归因中（硬链接原子保存被拒+设置回退，run-as 检查待用户无线调试）；③ 新增里程碑 M4.4 数据持久化主存储（Documents/DSHA master + 内置缓存，壳层导入/导出，引擎零改动；用户指示先按此方案记录，更好的方案待探索）——计划 `docs/M4.4-documents-master-plan.md`，见 D-QA-25 |

---

*旧版 `docs/PRD-DSH-WebUI-Android.md` 全文保留，仅供追溯设计过程与历史编号映射（旧 FR 编号在本版中按能力域重新分组，含义一致）。*
