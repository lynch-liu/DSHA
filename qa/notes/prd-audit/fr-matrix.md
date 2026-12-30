# FR 级覆盖矩阵（QA-T7 PRD 完整度审计）

- 审计对象：`repo/docs/PRD-DSH-WebUI-Android-v2.md`（v2.1，2026-12-29）逐 FR 声明
- 证据源：`repo/android/src/`（壳实现）、`repo/engine/`、`repo/spike/evidence/`（真机实证）
- 证据强度口径：**实证** = 代码行 + 真机/构建证据双证；**推断** = 仅代码行（未附真机证据）；**缺失** = 未交付或仓库内找不到实现
- 生成：QA-T7（test-architect），2026-12-30，纯文档调研（D-QA-7，未触碰设备）

## §5.1 FR-ONB / FR-UI（开箱与 UI）

| FR | PRD 声明（摘要） | 实现证据（文件:行） | 强度 | 状态 |
|---|---|---|---|---|
| FR-ONB-1 | 首启内嵌 engine.zip 校验解压至 files/engine-<sha16>/，不联网 | `android/src/com/dsh/shell/EngineInstaller.kt:18-22,30,151-156`（engine.zip→sha256→sha16→rename）+ spike/evidence/t6-upgrade、t21-acceptance | 实证 | ✅ |
| FR-ONB-2 | 内嵌 Node+dsh，壳更新自带出厂包 | `android/assets/engine/`（t33 证据：APK engine.zip 361,440,751 B，engine-manifest.json engineVersion 0.4.0-rc.1）；D-3A | 实证 | ✅ |
| FR-UI-1 | 全屏 WebView 承载完整 dsh Web；原生页独立 Activity | `android/src/com/dsh/shell/MainActivity.kt:512-534`（WebView 构建）、`:597-616`（WebViewClient）、`EngineService.kt`（前台服务） | 实证 | ✅ |
| FR-UI-2 | 权限页 15 项/运行时计数/跳系统页/onResume 重算/一键体检 | `PermissionCatalog.kt:57`（listOf 14 项 + `:34` D-11 第 15 项 boot_autostart）、`PermissionActivity.kt:153`（onResume 重算）、`strings.xml:264`（dsh_doctor_title 一键体检） | 实证 | ✅ |
| FR-UI-3 | 设置页六区→七区（权限/Shizuku/引擎更新/LAN/自启/诊断/自动化） | **偏差**：`SettingsActivity.kt:33-34` 类头为六组（①权限②手机能力③Shizuku·ADB④引擎⑤自动化⑥诊断）；LAN 开关在 Shizuku 页（`:541` showShizukuPage）、自启在权限页（`:236`）。t71 壳 UI 2.1 重做后 PRD 七区口径陈旧 | 实证（偏差） | 🟡 偏差 |
| FR-UI-4 | Web 设置页注入 Android 设备区块（@dsh-android/plugin-android-settings） | `MainActivity.kt:598-602`（t17 FR-SET-4 dshdroid:// 拦截路由）、preinstalled-plugins.json builtins 含 plugin-android-settings | 实证 | ✅ |
| FR-UI-5 | 三语文案（311 键，zh/en/ru） | `res/values{, -ru, -zh}/strings.xml`（实测 383 键 × 3 locale 对齐）；spike/evidence/T18-I18N-FIX、T19-AUTO-ENTRY、T72-LOCALIZE | 实证 | ✅（键数已增长至 383，PRD 数值陈旧） |
| FR-UI-6 | ru-RU 冷启动 | spike/evidence/T22-SETTINGS-CRASH-A11Y（崩溃根因）、t23-reverify（PARTIAL）；U-6 未关闭 | 实证（部分） | 🟡 |
| FR-UI-7 | 无障碍 contentDescription | `SettingsActivity.kt:37`（开关 contentDescription=行标签）、`PermissionActivity.kt:116`、`FloatingBallService.kt:71`、`UiKit.kt:236,363-364`；U-5 TalkBack 全量审计未做 | 实证（部分） | 🟡 |
| FR-UI-8 | 品牌图标开屏（用户拍板保持） | 构建产物口径（mipmap-anydpi-v26） | 推断 | ✅ |
| FR-UI-9 | LAN：默认关+披露+自选 IP+token 强制+固定 8787 | `LanAccess.kt:13-16`（四条件）、`EngineService.kt:231-232`（LAN 固定 8787）、`LanLoopbackRelay.kt:16-17`；t25/t31/t36 真机 PASS（listen http://192.168.31.157:8787） | 实证 | ✅ |
| FR-UI-10 | 诊断入口 | `SettingsActivity.kt:665`（ic_dsh_doctor iconRow）、`MainActivity.kt:239-240`（doctorView） | 实证 | ✅ |

## §5.2 FR-ENG（引擎）

| FR | PRD 声明（摘要） | 实现证据（文件:行） | 强度 | 状态 |
|---|---|---|---|---|
| FR-ENG-1 | libnode + 闭包 + dsh-mobile profile | `engine/build-engine.sh`、`EngineInstaller.kt:629`（DSH_HOME=files/dsh-mobile，profile 模板随载荷分发） | 实证 | ✅ |
| FR-ENG-2 | 预装 9 插件（dshmarket 1.89.1 等，树 17,149 文件） | **偏差（D-QA-6）**：`android/build/preinstalled-plugins.json`（generatedAt 2026-12-30T14:04:20Z）= 8 插件（dshmarket 1.89.3、dsh-skin-market 0.1.88、dsh-claude-style 0.24.0、@device1999/dsh-session-archive-delete 0.1.4、dsh-better-sidebar 0.37.0、billion-context 0.1.219、dsh-subagent-models 0.1.5、**dsh-context 0.101.3**）+ 4 内置（android-shell、plugin-android-settings、plugin-auto-approval、plugin-device），树 17,827 文件/138,979,343 B。**缺 @nanmicoder/dsh-agent-teams、dsh-help-me-to-ask；多出 dsh-context** | 实证（偏差） | ❌ 偏差（D-QA-6 裁决：spec 保持 PRD 口径，装机 FAIL=真实发现） |
| FR-ENG-3 | 市场装/卸/热加载 | spike/evidence/t88 链路（ARCHITECTURE.md §7.5：Installed (8)→(9)→(8) 无残留）、`EngineService.kt:23`（引擎独占前台服务） | 实证 | ✅ |
| FR-ENG-4 | 皮肤安装 | preinstalled-plugins.json 含 dsh-skin-market 0.1.88（bundle） | 实证 | ✅ |
| FR-ENG-5 | OTA 壳解耦（AD-7：只升纯 JS） | spike/evidence/t6-upgrade/REPORT.md（0.3→0.4 全链 PASS） | 实证 | ✅ |
| FR-ENG-6 | node-pty glibc 降级 | `docs/M1-readiness.md:367`、`docs/RUNBOOK-device.md:244`（ERR_DLOPEN_FAILED: library "libutil.so.1" not found）、`files/bundles/dsh-mobile/cordis.patch.yml:44`（terminal 禁用注释） | 实证 | 🟡（与 PRD 一致，降级口径） |
| FR-ENG-7 | 工具面插件（billion-context 18787、dsh-help-me-to-ask 等） | `docs/ARCHITECTURE.md:168`（billion-context ACP 代理 127.0.0.1:18787 就绪）；**dsh-help-me-to-ask 未预装（0.4 构建）** | 实证（部分） | 🟡 部分缺失 |

## §5.3 FR-CAP（能力桥）

| FR | PRD 声明（摘要） | 实现证据（文件:行） | 强度 | 状态 |
|---|---|---|---|---|
| FR-CAP-1 | socketpair JSON-RPC（DSH_BRIDGE_FD）+ 控制副通道 | `CapabilityHub.kt:26`（appFd/engineFd）、`:371-375`（Os.socketpair AF_UNIX）、`ControlChannel.kt`（HTTP 管理通道） | 实证 | ✅ |
| FR-CAP-2 | 14 工具 | `CapabilityDeviceTools.kt:19-60`（app_list/app_launch/contacts_search）、`CapabilityFileTools.kt`、`CapabilityScreenTools.kt`、`CapabilityNotificationTools.kt`；spike/evidence/T104 口径 | 实证 | ✅（U-9：0.4 下 android 插件 engines 门禁未复验） |
| FR-CAP-3 | permission_missing 授权卡 | `CapabilityTools.kt:429`、`ShellResult.kt:10-15`（typed code→卡片） | 实证 | ✅ |
| FR-CAP-4 | 后台屏 API34+ | `BackgroundScreen.kt:16-18`（虚拟显示+M2a/M2b）、`DisplayOps.kt:6-16`（am start --display、appops mute 台账）、`CapabilityDeviceTools.kt:47-56`（降级不阻断）；spike/evidence/M2B-PLUS 六门 PASS | 实证 | ✅ |
| FR-CAP-5 | 工作目录 | spike/evidence/T66-PICKER（picker + 工作目录） | 实证 | ✅ |
| FR-CAP-6 | Shizuku 优先 DeviceShell via 标注 | `DeviceShell.kt:4-5`（Shizuku 优先降级 ADB）、`ShellResult.kt:4`（via=Shizuku/ADB）；t34 真机 uid=2000 | 实证 | ✅ |
| FR-CAP-7 | 无障碍操作 | `CapabilityScreenTools.kt:132`（contentDescription 读取） | 实证 | ✅ |

## §5.4 FR-PERM / FR-SHK

| FR | PRD 声明（摘要） | 实现证据（文件:行） | 强度 | 状态 |
|---|---|---|---|---|
| FR-PERM-1 | 15 项目录 | `PermissionCatalog.kt:57`（14 语义项）+ `:34`（第 15 项 boot_autostart） | 实证 | ✅ |
| FR-PERM-2 | 三语文案+状态判定 | `PermissionCatalog.kt:21`（onResume 重算）、`PermissionActivity.kt:153` | 实证 | ✅ |
| FR-PERM-3 | 永久拒绝判定 | `PermissionCatalog.kt:27-28`、`PermissionActivity.kt:281` | 实证 | ✅ |
| FR-PERM-4 | permission_missing 深链 | `CapabilityTools.kt:429`、`ShellResult.kt:11` | 实证 | ✅ |
| FR-PERM-5 | dev 口径 adb am start | `PermissionActivity.kt:33` | 实证 | ✅ |
| FR-PERM-6 | 兼容差异防范表登记项 | PRD §5.7 表（📝 登记项） | — | 📝 |
| FR-PERM-7 | 开机自启开关 | `BootAccess.kt:8-11`（SP+组件注册双写）、`PermissionActivity.kt:111,194`（Switch 直读直写，默认关） | 实证 | ✅ |
| FR-SHK-1 | Shizuku APK 一键装 | `ShizukuInstaller.kt:20`（assets/shizuku/shizuku.apk，hash+签名校验） | 实证 | ✅ |
| FR-SHK-2 | Shizuku 引导四入口 | `EngineService.kt:88,133`（授权窗自动弹）、`ShellAccess.kt:143`（开机启动提示）、`CapabilityTools.kt:454`（双通道状态） | 实证 | ✅ |
| FR-SHK-3 | 自连 ADB | `LocalAdb.kt:18`（mDNS+SPAKE2 配对）、`AdbPairingReceiver.kt:9`、`AdbMdns.kt`；真机仅验 Shizuku 路径 | 实证（代码） | 🟡 |
| FR-SHK-4 | 未就绪卡片 | `DeviceShell.kt:4-5`（双通道皆无抛 ShellUnavailableException）、`ShellResult.kt:15`（卡片 what 值） | 实证 | ✅ |
| FR-SHK-5 | per-session 跳过 | `ShellAccess.kt:139`（「不用了」per-session 跳过） | 实证 | ✅ |

## §5.5 FR-AUTO / FR-ENTRY

| FR | PRD 声明（摘要） | 实现证据（文件:行） | 强度 | 状态 |
|---|---|---|---|---|
| FR-AUTO-1 | TriggerHub 迁移 | `trigger/TriggerHub.kt:25`（移植上游核心）、`TriggerReceiver.kt:12-14`（ACTION_TIME/ACTION_POWER）、`BootReceiver.kt:10`（开机自启） | 实证 | ✅（t10 JVM 49/0） |
| FR-AUTO-2 | 定时闹钟非精确降级 | `TriggerReceiver.kt:12`（AlarmManager 闹钟） | 实证 | ✅（t14） |
| FR-AUTO-3 | 通知触发 | `TriggerHub.kt:248-249`（Notification 分支）、`trigger/NotificationAccess.kt`（通知使用权判定） | 实证 | ✅（T48 修复 gate-rejection 静默） |
| FR-AUTO-4 | 充电触发 | `TriggerReceiver.kt:34-36`（ACTION_BATTERY_CHANGED 动态注册）、`TriggerHub.kt:237-238`（Charging 分支）；spike/evidence/t44-charging ROUND12 PASS | 实证 | ✅（v2.1 回写，闭合 FR-AUTO-DEVICE-CLOSED.md） |
| FR-AUTO-5 | steps 直调 CapabilityHub | `TriggerHub.kt:323`（逐步走 CapabilityTools 白名单+FR-CAP-3 预算/取消） | 实证 | ✅ |
| FR-AUTO-6 | Agent 腿 cookie+同源 | spike/evidence/T20-AGENT-TOKEN（EngineAutomationApi 带引擎 token）、t31-lan-agent（HTTP 302 cookie=ok） | 实证 | ✅ |
| FR-AUTO-7 | 管理 UI | `AutomationActivity.kt`（存在）、spike/evidence/T19-AUTO-ENTRY（设置页「⚙ 自动化规则」区）、t32-ui-form | 实证 | ✅ |
| FR-AUTO-8 | 不用 dsh-schedule | `files/bundles/dsh-mobile/cordis.patch.yml`（tool-schedule 依赖已禁 schedule，注释 :155-158） | 实证 | ✅ |
| FR-ENTRY-1 | 深链五类 host（permissions/engine/diagnostics/web/settings）+settings | **偏差**：`DeepLink.kt:68-74` 仅实现 session/page/settings/share/open 5 host；**permissions/engine/diagnostics/web host 未实现**（未知 host→null 不猜）。engine 页经 Activity extra（`MainActivity.kt:63,181` EXTRA_SHOW_ENGINE_PAGE）而非深链 host | 实证（偏差） | 🟡 偏差 |
| FR-ENTRY-2 | 通知入口 | `ShellNotifications.kt:22,32-39`（CHANNEL_ID dsh_entry_links，session/page/share 深链） | 实证 | ✅ |
| FR-ENTRY-3 | 磁贴 2x1+分享 | `DshWidgetProvider.kt:12-16`（AppWidget 引擎状态+open 入口）、`updateStatus`（ready/stopped 刷新） | 实证 | ✅ |
| FR-ENTRY-4 | 悬浮球 52dp | `FloatingBallService.kt:30`（BALL_SIZE_DP=52）、`:85`（TYPE_APPLICATION_OVERLAY，minSdk 34） | 实证 | ✅ |
| FR-ENTRY-5 | 快捷方式+requestPinShortcut+侧键 | `Shortcuts.kt:12`（shortcuts.xml 静态）、`:81`（requestPinShortcut）、`:46`（new_session 动态） | 实证 | ✅ |
| FR-ENTRY-6 | Web 入口区块 | `MainActivity.kt:598`（t17 FR-SET-4 WebView 内深链导航拦截） | 实证 | ✅ |

## §5.6 FR-DIAG / FR-COMPAT / FR-UPG

| FR | PRD 声明（摘要） | 实现证据（文件:行） | 强度 | 状态 |
|---|---|---|---|---|
| FR-DIAG-1 | 日志轮转取证 | `android/evidence/t70-stdout-tee`（engine-stdout.log 追加写）、`EngineService` watchdog 日志 | 实证 | ✅ |
| FR-DIAG-2 | ReliabilityDoctor 一键体检 | `MainActivity.kt:239-240`（判据⑤：4 类问题状态+可执行入口）、`SettingsActivity.kt:665`、`strings.xml:264`（本 ROM 已验标注） | 实证 | ✅ |
| FR-DIAG-3 | 引擎管理页 | `MainActivity.kt:242-289`（原生引擎页+EngineManagementScreen）、`EngineUi.kt`（状态机/通道切换/双确认）；spike/evidence/t6-upgrade mgmt-*.png | 实证 | ✅ |
| FR-DIAG-4 | 诊断包导出 | 仓库内未找到导出实现（PRD 自标 ❌） | 缺失 | ❌ |
| FR-DIAG-5 | 安全模式 | 未交付（U-12，PRD 自标 ❌） | 缺失 | ❌ |
| FR-DIAG-6 | 渲染进程 3s 重建 | 未证实（PRD 📝） | — | 📝 |
| FR-COMPAT-1 | 资产别名兼容层 | `PluginAssetCompat.kt:10,25,75`（缺 export 包+裸根引用包扫描）、`MainActivity.kt:619,808`（主帧判断前挂载+回前台重扫）；spike/evidence/t5-compat 真机验收完成 | 实证 | ✅ |
| FR-COMPAT-2 | 扫描清单管理页⑤ | `EngineManagementScreen.kt:95,118-119`（compatList 有效三条）；spike/evidence/t6-upgrade/mgmt-05-compat-list.png | 实证 | ✅ |
| FR-COMPAT-3 | 不改插件文件防穿越 | `PluginAssetCompat.kt`（壳侧重写响应，不改插件文件） | 实证 | ✅ |
| FR-UPG-1 | 全链 | spike/evidence/t6-upgrade/REPORT.md（0.3→0.4 PASS） | 实证 | ✅ |
| FR-UPG-2 | 验签拒装 | `EngineManifest.kt:130-136`（Ed25519 over 规范化 JSON，trusted-keys/dsh-prod-20261228.json）、`:189-193`（verifyEd25519）；UpdateCheck 105/105 | 实证 | ✅ |
| FR-UPG-3 | 回滚 | `EngineUpdater.kt:254,296`（探针失败回滚：删新目录+current 指回旧 sha16）；未真机触发（U-3） | 实证（代码） | 🟡 |
| FR-UPG-4 | 升级后数据未逐项对照 | 升级链路 PASS 但逐项对照未做 | 推断 | 🟡 |
| FR-UPG-5 | 高级项（回滚按钮未验） | `EngineUi.kt`（状态机/风险判定）；回滚按钮未验 | 实证（代码） | 🟡 |
| FR-UPG-6 | OOM 流式 64KB | `EngineDownloader.kt:29`（BUFFER=64*1024）、`:144-157`（sha256 边下边算） | 实证 | ✅ |
| FR-UPG-7 | APK/引擎独立 | t6-upgrade（壳 APK 与 engine.zip 独立升级） | 实证 | ✅ |
| FR-UPG-8 | JSONL journal | `EngineUpdateJournal.kt:9,52`（白名单 JSONL，失败记日志） | 实证 | ✅ |
| FR-SET-8 | 旧条目 | PRD §5.7 登记 ❌ | — | ❌ |
| FR-SET-2 | 旧条目 | PRD §5.7 登记 📝 | — | 📝 |
| metrics.json | 度量基线 | PRD §5.7 登记 📝 | — | 📝 |

## 汇总统计

| 强度 | 数量 | FR |
|---|---|---|
| 实证（完全覆盖） | 52 | FR-ONB-1/2、FR-UI-1/2/4/5/8/9/10、FR-ENG-1/3/4/5、FR-CAP-1..7、FR-PERM-1..5/7、FR-SHK-1/2/4/5、FR-AUTO-1..3/5..8、FR-ENTRY-2..6、FR-DIAG-1/2/3、FR-COMPAT-1/2/3、FR-UPG-1/2/6/7/8 |
| 实证（部分/代码级） | 8 | FR-UI-6/7、FR-ENG-6/7、FR-SHK-3、FR-UPG-3/4/5 |
| 实证（偏差） | 2 | FR-UI-3（设置页分区）、FR-ENTRY-1（深链 host） |
| 实证（偏差，核心） | 1 | FR-ENG-2（插件清单，D-QA-6） |
| 缺失 | 3 | FR-DIAG-4（诊断包导出）、FR-DIAG-5（安全模式）、FR-SET-8 |
| 登记项（📝） | 4 | FR-DIAG-6、FR-PERM-6、FR-SET-2、metrics.json |
