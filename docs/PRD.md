# DSHA 产品需求文档（PRD）v3.2

> **唯一活需求文档**。本版在 v3.1 基础上同步 UI 精简整改（分支 `feat/ui-streamline`）：隐藏正常态顶部 `"engine ready"` 横幅、原生设置中心由 7 页精简为 **4 大对齐分组**、修复弹窗未 `.show()` 与双层卡片框线缺陷，并美化 Web UI 设置注入卡片。
> 完整历史版本留档：[`archive/PRD-v2-dsh-2027-01-01.md`](archive/PRD-v2-dsh-2027-01-01.md)（v2.0–v2.7 原稿）、[`archive/PRD-DSH-WebUI-Android.md`](archive/PRD-DSH-WebUI-Android.md)（v0.12–v0.17）。

| 项 | 内容 |
| --- | --- |
| 文档版本 | **v3.2** |
| 更新日期 | 2027-01-02 |
| 适用范围 | `com.dsh.shell`（应用名 `DSHA`）/ `minSdk 34`（Android 14+）/ `targetSdk 36` / `versionCode 1` / `versionName 0.1.0-dev` |
| 引擎基线 | `@deepseek-ai/dsh` **`0.4.0-rc.1`**（内嵌 Node `>=24.22.3` bionic `libnode.so`；profile 技术标识保留 `dsh-mobile`） |
| 关联文档 | 总入口 [`../AGENTS.md`](../AGENTS.md) · 当前状态 [`STATUS.md`](STATUS.md) · 路线图 [`ROADMAP.md`](ROADMAP.md) · 架构 [`ARCHITECTURE.md`](ARCHITECTURE.md) · 安全 [`SECURITY.md`](SECURITY.md) · 测试标准 [`QA-STANDARD.md`](QA-STANDARD.md) · 工程标准 [`ENGINEERING-STANDARD.md`](ENGINEERING-STANDARD.md) · 决策库 [`decisions/README.md`](decisions/README.md) |

---

## 1. 产品定位与目标

**DSHA（DeepSeek Harness Android）** 的目标是把桌面端 DeepSeek Harness（`dsh`）引擎完整带到 Android 手机上：开箱即用、渲染官方 Web UI、支持社区插件生态，并通过 Shizuku 与无障碍权限像操作电脑一样控制手机。

| 目标 | 定义 | 当前状态 |
| --- | --- | --- |
| **G1 开箱即用** | APK 内嵌出厂引擎，首启不联网下载引擎即可进入工作界面 | ✅ 已交付（冷启首屏约 `8.0s`，待优化） |
| **G2 桌面级生态** | 承载完整原始 dsh Web UI 与插件/皮肤市场（不重绘主界面），应用内可安装与热加载，且新增扩展页视觉整齐统一 | 🟡 核心功能已交付（8 个 npm + 4 个内置插件）；扩展设置页视觉与对齐待整改（`FR-UI-12`） |
| **G3 手机控制能力** | 通过 Shizuku / LocalAdb / 无障碍像操作电脑一样控制手机，并具备 App 经验记忆自动闭环 | 🟡 核心链路已交付（18 个注册工具）；**缺 `screen_type` 文本输入/手势与经验记忆自动闭环**（`FR-CAP-8`、`FR-UI-11`） |
| **G4 后台与自动化** | 支持定时、通知、充电、区域规则，无人值守执行 Steps 或 Agent 会话 | ✅ 壳层与充电/Agent 链路已交付（区域/OEM 保活待多机型验证） |
| **G5 稳定自愈** | 崩溃退避、熔断、引擎更新失败自动回滚、版本可回退 | 🟡 核心机制已交付；回滚按钮真机目检与安全模式待补 |
| **G6 引擎独立热更** | 纯 JS 引擎包经 Ed25519 验签后独立 OTA，原生 `.so` 随 APK 更新 | ✅ 已交付（`0.3.0-rc.4` → `0.4.0-rc.1` 实测通过） |
| **G7 私有与安全** | 默认仅绑回环、token 鉴权、Origin/Host 围栏、零遥测；LAN 按需开启 | ✅ 已交付（无逐插件沙箱为已知边界） |
| **G8 多入口** | 深链、通知、分享、快捷方式、磁贴、悬浮球 | ✅ 已交付（9 条 `dshdroid://` 深链路由） |
| **G9 全域文件系统控制** | 打破私有沙箱限制，在安全锁保护下像 Windows 一样操作手机常规文件、跨应用可访问目录与跨平台共享文件夹 | 📋 规划中（高优先级，`FR-FS-1..4`） |

---

## 2. 范围与非目标

### 2.1 当前交付物

- **Android 壳 APK**：`com.dsh.shell`（`DSHA`），当前由 `android/build.ps1` 构建（计划阶段三迁移为标准 Gradle 工程）。当前清单仍为开发态（`versionCode=1`、`versionName=0.1.0-dev`、`android:debuggable="true"`），正式发版前需切换发布构建配置。
- **出厂引擎与运行时**：`dsh 0.4.0-rc.1` + bionic `libnode.so` + `libbili_node.so` + `libdshshell.so` + `proot_dynamic` / `libtalloc.so` 与最小 bionic rootfs。
- **预装插件**：8 个社区 npm 插件 + 4 个内置 `@dsh-android/*` 插件（以 `android/build/preinstalled-plugins.json` 构建快照为准；待改为锁版文件 `plugins.lock.json`）。
- **签名信任链**：Ed25519 公钥内置于 `engine/trusted-keys/`（`keyId=dsh-prod-20261228`）；私钥加密保存于仓库外 `../private/`。

### 2.2 明确非目标

- 不支持 Android 13 及以下（D-11：`minSdk 34`），不支持 iOS。
- 非 DeepSeek 官方产品，为社区移植项目，不宣称官方背书。
- 不 fork / 重写 `dsh` 上游源码，不修改任何第三方插件文件（兼容修复仅在壳层拦截或通过 `js/patches/` 补丁池管理）。
- 不实现首启联网下载引擎（D-3 选 A：出厂包内嵌 APK）。
- 不提供云端多用户账号体系或第三方遥测/crash 上报。

---

## 3. 目标用户与核心旅程

| 用户角色 | 核心场景 | 对应验收链路 |
| --- | --- | --- |
| 日常自用玩家 | 手机上登录 DeepSeek、对话、装插件和皮肤、切模型 | L4-1 / L4-2 / L4-3 / L4-7 |
| 手机自动化用户 | 让 Agent 读通知、操作第三方 App、点击/输入/后台运行 | L4-4 / L4-5 / L4-6 |
| 无人值守用户 | 定时、充电、通知触发自动化规则或起后台 Agent 会话 | L4-10 |
| 升级维护者 | 管理页检查引擎 OTA、验签升级、必要时回滚 | L4-8 |
| 局域网协作用户 | 按需打开 LAN 开关，让同 Wi-Fi 设备带 token 访问 | `FR-UI-9` |

> 核心真机冒烟旅程清单（L4-1 至 L4-10）统一维护在 [`QA-STANDARD.md`](QA-STANDARD.md)。

---

## 4. 架构概览（以代码为准）

完整进程图与启动细节见 [`ARCHITECTURE.md`](ARCHITECTURE.md)。核心模块如下：

| 模块 | 源码/位置 | 职责 |
| --- | --- | --- |
| **WebView 宿主** | `MainActivity.kt` | 全屏加载回环签名入口 URL、开屏叠层、深链分发、登录弹窗、悬浮球入口；不注入 `@JavascriptInterface` |
| **引擎前景服务** | `EngineService.kt` + `jni/dshshell.c` | `:engine` 进程内 `dlopen` `libnode.so` 启动 `dsh --profile dsh-mobile`；watchdog 保活、退避与熔断 |
| **子进程启动器** | `jni/node_runner.c`（`libbili_node.so`） | 为插件（如 `billion-context`）与 bundled `pnpm` 提供可执行 Node 入口；支持 `linker64` `argv[0]` 归一化 |
| **预加载与穿墙层** | `android/preload/android-env.cjs` | 重定向 `HOME`/`TMPDIR`、暴露 bundled `pnpm`、为 `DSH_HOME/bin` 与 `rootfs` 请求提供透明 `linker64`/`proot` 包装 |
| **`proot` 运行时** | `ProotRuntime.kt` | 解压并维护 `proot_dynamic`（`termux/proot v5.1.107.99` FORCE_INTERP 补丁，299,048 B）、`libtalloc.so`（2.3.1，44,664 B）与最小 bionic rootfs 至 `files/dsh-home/{bin,rootfs}/` |
| **能力桥与设备工具** | `CapabilityHub.kt` + `DeviceShell.kt` | 经 `DSH_BRIDGE_FD` socketpair 暴露 **18 个设备工具**；`DeviceShell` 统一封装 Shizuku/LocalAdb、`execViaLinker64()`、`prootLaunch()` 与后台屏操作 |
| **配置与兼容层** | `ProfilePatchMerge.kt` / `PluginAssetCompat.kt` | 升级保留用户 `cordis.patch.yml`；请求期为缺失 `./assets/*` 导出或裸根引用的插件提供只读资源别名 |
| **LAN 与回环中继** | `LanAccess.kt` / `LanLoopbackRelay.kt` / `LoopbackPort.kt` | LAN 开关默认关 + token 强制；代理 `127.0.0.1` 解决 LAN 模式下 OAuth 回调 origin 限制 |
| **原生设置中心** | `SettingsActivity.kt` | **4 个精简分组入口**：权限与控制（Shizuku·ADB + 能力五开关 + 权限清单与自启）/ 引擎与连接（引擎管理 + LAN + 悬浮球 + 诊断）/ 自动化 / App 经验记忆 |
| **自动化与经验记忆** | `TriggerHub` / `AutomationActivity.kt` / `AppNotesStore.kt` | 规则触发、冷却与日限静默防打扰；三层 App 经验记忆（内置指南 + 动态笔记信封格式） |
| **引擎升级器** | `EngineUpdater.kt` / `EngineManagementScreen.kt` | 检出、断点下载、64 KB 流式 SHA-256 与 Ed25519 验签、暂存、探针激活与回滚 |

---

## 5. 功能需求（按能力域）

状态口径：`✅ 已交付`（代码已落盘且有实测依据）｜`🟡 部分交付`（核心可用但存在已知缺口/未全验）｜`📋 规划中`｜`❌ 未交付`。

### 5.1 引导、壳层与原生界面（`FR-ONB` / `FR-UI`）

| ID | 需求与验收口径 | 状态 | 说明 |
| --- | --- | --- | --- |
| `FR-ONB-1` | 首启校验并解压 APK 内嵌 `engine.zip` 至 `files/engine-<sha16>/`，不联网下载引擎 | ✅ 已交付 | 出厂 assets 只读保留可兜底 |
| `FR-ONB-2` | 内嵌 Node 运行时与 `dsh` 引擎，壳更新可安全刷新内置资产 | ✅ 已交付 | 双 ABI 槽位受 [`STATUS.md`](STATUS.md) 中 `build.ps1` 混包缺陷影响，待阶段二修复 |
| `FR-UI-1` | 全屏 WebView 承载官方 dsh Web，独立 Activity 承载原生管理页；**正常运行时隐藏顶部 `"engine ready"` 状态条**（`View.GONE`，仅启动重试或异常退出时展示可点击横幅） | ✅ 已交付 | `feat/ui-streamline` 已隐藏常规状态条 |
| `FR-UI-2` | 原生权限页（15 项 `PermissionCatalog`），支持状态重算与一键体检 | ✅ 已交付 | 含开机自启开关（默认关） |
| `FR-UI-3` | 原生设置中心精简为 **4 大分组入口**：①权限与控制（Shizuku·ADB + 五组能力开关 + 精简权限清单与自启；已移除无用的 Termux 占位与旧「完整权限页」按钮）、②引擎与连接（引擎管理 + LAN 访问 + 悬浮球 + 诊断自检/失败日志）、③自动化、④App 经验记忆（仅展示已有记录的 App）；另提供内置 `ConfigViewerActivity` 支持 Web 设置页「打开配置文件」 | ✅ 已交付 | 见 [`SettingsActivity.kt`](../android/src/com/dsh/shell/SettingsActivity.kt) 与 [`ConfigViewerActivity.kt`](../android/src/com/dsh/shell/ConfigViewerActivity.kt) |
| `FR-UI-4` | 在 dsh Web 设置页注入只读「Android 设备」区块与跳转按钮 | ✅ 已交付 | 由 `@dsh-android/plugin-android-settings` 提供 |
| `FR-UI-5` | 壳层 `en / zh / ru` 三语资源全量对齐（383 键 × 3），俄语零中文残留 | ✅ 已交付 | Web 设置区块另含 `ja` |
| `FR-UI-6` | 俄语（`ru-RU`）冷启动设置页无崩溃 | 🟡 部分交付 | 已补 Application 级兜底注入；无 root 切系统语言真机终验待补 |
| `FR-UI-7` | 无障碍播报（TalkBack `contentDescription`）与触摸目标 `>=48dp` | 🟡 部分交付 | 核心 Switch 已补齐；全量图标节点审计待做 |
| `FR-UI-8` | 品牌图标（自适应图标）与开屏叠层（约 `0.703×` 等比缩放黑底居中） | ✅ 已交付 | 用户 2026-12-29 拍板保持现状 |
| `FR-UI-9` | 局域网访问（D-11）：默认关、风险披露、自选 IP、强制 token、固定端口 `8787`、白名单 IP 与 NSC/CSP 同步 | 🟡 部分交付 | 开关、回环中继与 watchdog 同源修复已落盘；LAN 模式下完整 TLS/严格 NSC 策略仍待强化 |
| `FR-UI-10` | 诊断入口（`ReliabilityDoctor` 一键体检 + 上次引擎失败原因弹窗） | ✅ 已交付 | — |
| `FR-UI-11` | **App 经验记忆自动闭环（对齐 DSH-Android）**：① 存储与管理页（`AppNotesStore` `{nextId, notes}` 信封格式、单条合并保存、回环接口；**管理页仅动态展示已有记录的 App，不平铺系统全部应用**）；② **自动注入**：进入某 App 前自动向 Agent 提供对应笔记与 `APP.md` 指南；③ **自动沉淀**：任务完成后自动记录有效路径与踩坑陷阱 | 🟡 部分交付 | 存储与仅展示已记录应用的管理页已交付；**自动注入与任务后自动反思沉淀待补齐** |
| `FR-UI-12` | **原生扩展页与 Web 注入区视觉规范与对齐改造**：覆盖 `SettingsActivity`、`UiKit`、`PermissionActivity`、`EngineManagementScreen`、`AutomationActivity`、`AppNotes` 页及 `@dsh-android/plugin-android-settings` 注入区块；统一 `8dp`/`16dp` 间距网格、外边距与手势栏安全区（insets），确保同行图标/文字/按钮/开关**严格垂直居中对齐**、字号与卡片边框统一，并通过真机截图逐页复核 | 🟡 部分交付 | 第一批已完成（`feat/ui-streamline`：去除双层卡片、修复 3 处未 `.show()` 弹窗与 2 处漏 `addView` 按钮、统一开关/圆点/按钮对齐、美化 Web 设置卡片）；阶段三迁移 Gradle 后用 **Jetpack Compose + Material 3** 彻底重构 |

### 5.2 引擎与插件生态（`FR-ENG` / `FR-COMPAT`）

| ID | 需求与验收口径 | 状态 | 说明 |
| --- | --- | --- | --- |
| `FR-ENG-1` | 独立 `dsh-mobile` profile 与补丁台账门禁（`js/patches/`），零 fork 上游 | ✅ 已交付 | 升级保留用户 `cordis.patch.yml`（`ProfilePatchMerge.kt`） |
| `FR-ENG-2` | 构建期预装 **8 个社区 npm 插件** + **4 个内置 `@dsh-android/*` 插件**，首启自动生效且升级不覆盖用户插件状态 | ✅ 已交付 | npm 8 个：`dshmarket`、`dsh-skin-market`、`dsh-claude-style`、`@device1999/dsh-session-archive-delete`、`dsh-better-sidebar`、`billion-context`、`dsh-subagent-models`、`dsh-context`；内置 4 个全部适配 `0.4.0-rc.1`（原 U-9 已关闭） |
| `FR-ENG-3` | 应用内插件市场支持安装、卸载、热加载（经 `libbili_node.so` 调 bundled `pnpm`） | ✅ 已交付 | 依赖系统 `git` 或原生编译（`node-gyp`）的包除外 |
| `FR-ENG-4` | 社区插件与皮肤主题正常加载 | ✅ 已交付 | 含 `dsh-claude-style` 兼容别名与 `.webp.br` 支持 |
| `FR-ENG-5` | 纯 JS 引擎 OTA 与原生 `.so` 解耦（AD-7） | ✅ 已交付 | — |
| `FR-ENG-6` | 远端 host（SSH）/ 终端面板（D-6） | 🟡 部分交付 | `node-pty` 依赖 glibc 在 Android 真机不可加载，须以纯 JS 方案替代或降级 |
| `FR-ENG-7` | `billion-context` 等带子进程插件通过 `BILLION_CONTEXT_NODE` 正常运行 | ✅ 已交付 | 代理仅监听本机回环 |
| `FR-ENG-8` | 预装插件锁版（`plugins.lock.json`），禁止构建期无条件拉取 npm `latest` | 📋 规划中 | 阶段二工程升级项（见 [`ENGINEERING-STANDARD.md`](ENGINEERING-STANDARD.md)） |
| `FR-COMPAT-1` | 请求期只读资产别名：为裸根引用 / 缺 `./assets/*` 导出的插件回造 MIME 并带 `X-DSH-Compat` 头，防路径穿越 | ✅ 已交付 | 仅拦截回环请求，合法 `/plugins/...` 原样放行 |
| `FR-COMPAT-2` | 自动扫描两处 `node_modules` 并输出兼容清单，支持 `onResume` 重扫 | ✅ 已交付 | — |
| `FR-COMPAT-3` | 兼容层不修改任何第三方插件文件、不做通用反代 | ✅ 已交付 | — |

### 5.3 执行运行时与 Linux 兼容（`FR-EXEC` / `FR-ENV` / `FR-PROOT`）

| ID | 需求与验收口径 | 状态 | 说明 |
| --- | --- | --- | --- |
| `FR-EXEC-1` | 壳层 `execViaLinker64(binaryPath, args)` 经 `/system/bin/linker64` 执行私有目录动态 ELF，透传参数与退出码（D-12） | ✅ 已交付 | M4.1 已在 `targetSdk 36` / API 37 真机与 API 35 模拟器验证 |
| `FR-ENV-1` | `android-env.cjs` 透明层拦截 `DSH_HOME/bin` 动态二进制改写为 `linker64`，并透传 `proot` 路径 | 🟡 部分交付 | 存在 `execFile` 丢回调与 `wrapShellCommand` 解析缺陷，见 [`STATUS.md`](STATUS.md)（阶段二修复） |
| `FR-PROOT-1` | 集成 `proot_dynamic` + `libtalloc.so`（`FORCE_INTERP` 路线），`DeviceShell.prootLaunch` 透传 guest 参数与退出码 | ✅ 已交付 | M4.3 已集成；**`untrusted_app` UID 下的 `ptrace` 仍为未验证边界** |
| `FR-PROOT-2` | 最小 bionic rootfs（`dash`/`sh`/`apt-stub`/`argvprinter`/`hello` + `/etc` 骨架）幂等首次解压与 `env` 透传 | ✅ 已交付 | 真实 Debian/debootstrap rootfs 未覆盖（如需完整生态应改为可选下载包） |

### 5.4 设备能力、权限与 Shizuku（`FR-CAP` / `FR-PERM` / `FR-SHK`）

当前 [`CapabilityHub.kt`](../android/src/com/dsh/shell/CapabilityHub.kt) 共注册 **18 个设备工具**（14 个基础工具 + 4 个 shell 通道工具）：
- **files（3）**：`file_read`、`file_list`、`file_write`
- **screen（2）**：`screen_read`、`screen_tap`
- **system（2）**：`device_status`、`setting_get`
- **notifications（3）**：`notification_list`、`notification_dismiss`、`notification_reply`
- **apps（2）**：`app_list`、`app_launch`
- **comms（1）**：`contacts_search`
- **clipboard（1）**：`clipboard_get`
- **shell（4）**：`adb_shell`、`shizuku_status`、`shizuku_install`、`adb_pair`

| ID | 需求与验收口径 | 状态 | 说明 |
| --- | --- | --- | --- |
| `FR-CAP-1` | `DSH_BRIDGE_FD` socketpair 双向 JSON-RPC 2.0 能力桥 + `android/host/*` 控制副通道 | ✅ 已交付 | 含 `CallRegistry` 超时提前 5s 应答与取消语义 |
| `FR-CAP-2` | 上述 18 个注册工具真实实现并与引擎侧互通 | ✅ 已交付 | 受 `SettingsActivity`「手机能力」五组开关门控 |
| `FR-CAP-3` | 缺失权限返回 `permission_missing` 引导原生授权，永久拒绝引导系统设置 | ✅ 已交付 | — |
| `FR-CAP-4` | Android 14+ 后台虚拟屏启动应用、按应用静音（`appops` + 台账）与空闲 10 分钟自动释放 | ✅ 已交付 | D-11 后作为全基线能力 |
| `FR-CAP-5` | 工作目录管理（home 子目录 / 外部存储）与 prompt 前校验 | ✅ 已交付 | — |
| `FR-CAP-6` | 统一 `DeviceShell`：Shizuku 优先，否则回退 LocalAdb，结果携带 `via=` 来源标签 | ✅ 已交付 | — |
| `FR-CAP-7` | 无障碍树读取（`screen_read`）与坐标点击（`screen_tap`） | ✅ 已交付 | — |
| `FR-CAP-8` | **通用文本输入与节点动作层**：基于 `ACTION_SET_TEXT` 的 `screen_type`（支持中文/任意语言），以及滑动/滚动、长按、Back/Home/Recents | 📋 规划中 | 解决当前 `adb_shell input text` 仅支持 ASCII 的痛点（高优先级） |
| `FR-PERM-1..4` | 15 项权限目录与状态刷新、三语说明、默认关开机自启开关、`dshdroid://permissions` 深链 | ✅ 已交付 | — |
| `FR-PERM-5` | Root 用户检测到 root 后自动授权无障碍、通知监听与运行时权限（可选增强） | 📋 规划中 | Shizuku 配对仍按安全边界处理 |
| `FR-SHK-1..4` | 内置官方 Shizuku APK 一键装/升、引导与未就绪提示卡、LocalAdb 自连无线调试 | 🟡 部分交付 | Shizuku 主路径真机通过；LocalAdb 真机主验证待补 |

### 5.4b 全域文件系统控制（`FR-FS`，高优先级新支柱）

> 目标：解决 Android 文件系统难以自由操作的痛点，按三道门逐级解锁，并强制配合安全锁防止误删误改。

| ID | 需求与验收口径 | 状态 | 说明 |
| --- | --- | --- | --- |
| `FR-FS-1` | **第一层 · 共享存储自由读写（`/sdcard`）**：基于 `MANAGE_EXTERNAL_STORAGE` 解除 `file_read`/`file_list`/`file_write` 仅限私有沙箱的人为限制，支持像桌面端一样访问 Downloads、Documents 与用户指定工作目录 | 📋 规划中 | 高优先级；须先配合 `FR-FS-4` 安全锁 |
| `FR-FS-2` | **第二层 · 跨应用可访问文件桥（Shizuku `ShellFiles`）**：经 Shizuku 通道读写其他应用可访问目录（如 `Android/data/...`）；修改前自动生成备份副本 | 📋 规划中 | 安全边界：受系统加密保护的私有 `/data/data` 仍需 Root，不在 Shizuku 范围内 |
| `FR-FS-3` | **第三层 · 跨平台共享目录与快速导入**：指定共享目录（如 `Documents/DSHA-Shared/`）对接 Windows/macOS 文件同步（Syncthing / SMB / LAN），支持通过系统分享或文件选择器直接投喂给 Agent | 📋 规划中 | 与 `FR-DATA-1/2` 共享归档/目录规范 |
| `FR-FS-4` | **文件操作安全锁**：对工作区外的删除/覆盖操作必须先弹二次确认；跨应用文件修改前自动留备份以便回滚 | 📋 规划中 | 开放全域文件权限的硬前置条件 |

### 5.5 自动化与快捷入口（`FR-AUTO` / `FR-ENTRY`）

| ID | 需求与验收口径 | 状态 | 说明 |
| --- | --- | --- | --- |
| `FR-AUTO-1..3` | `TriggerHub` 规则模型（定时/通知/充电/区域，含冷却、日限、不重叠）、AlarmManager 非精确降级、通知监听触发 | ✅ 已交付 | 区域（Geofence）真机专项与多 ROM 保活待验 |
| `FR-AUTO-4` | 充电/拔电触发，拦截拒绝（冷却/日限/条件不符）静默只记日志，真实触发才发通知 | ✅ 已交付 | 已闭环物理拔插与防刷屏治理 |
| `FR-AUTO-5..6` | Steps 直调 `CapabilityHub`；Agent 动作腿自动带鉴权 Cookie 与同源 origin（兼容 LAN 模式） | ✅ 已交付 | — |
| `FR-AUTO-7..8` | 原生自动化规则管理页（列表/新建/编辑/启停/保存落库，避开软键盘遮挡） | ✅ 已交付 | — |
| `FR-ENTRY-1` | `dshdroid://` 深链统一路由（[`DeepLink.kt`](../android/src/com/dsh/shell/DeepLink.kt) **9 条路由**：`session`、`page`、`settings`、`permissions`、`engine`、`diagnostics`/`doctor`、`automation`、`share`、`open`） | ✅ 已交付 | 未知 scheme/host 按安全规则拦截 |
| `FR-ENTRY-2..6` | 通知入口、快捷方式、Quick Settings 磁贴、系统分享目标（SEND）、悬浮球、Web 设置页入口区块 | ✅ 已交付 | — |

### 5.6 引擎升级、诊断与数据持久化（`FR-UPG` / `FR-DIAG` / `FR-DATA`）

| ID | 需求与验收口径 | 状态 | 说明 |
| --- | --- | --- | --- |
| `FR-UPG-1..2` | 检查更新（每次引擎启动一次 + 手动）、双确认（版本一致）、只升不降、流式 SHA-256 + Ed25519 验签拒绝篡改包 | ✅ 已交付 | 64 KB 流式校验避免大包 OOM |
| `FR-UPG-3..5` | 新版探针失败自动回滚、升级保留会话/用户插件、管理页高级区（手动回滚/清缓存/本地导入/换源） | 🟡 部分交付 | 代码与主机单测就绪；**回滚按钮真机实弹目检待完成** |
| `FR-UPG-6..8` | 断网/杀进程不损坏现版、`minShellVersionCode` 兼容阻断、白名单纯 JSONL 日志 | ✅ 已交付 | — |
| `FR-DIAG-1..3` | 崩溃/退出日志留存、`ReliabilityDoctor` 一键体检、引擎管理页状态与升级卡片 | ✅ 已交付 | — |
| `FR-DIAG-4` | 一键导出诊断包 zip（脱敏剔除凭据，发送前可预览） | ❌ 未交付 | 后续规划 |
| `FR-DIAG-5` | 安全模式启动与坏插件崩溃自动归因 | ❌ 未交付 | 后续规划 |
| `FR-DIAG-6` | WebView 渲染进程挂掉 3s 内自动重建并恢复会话 URL | ❌ 未交付 | 后续规划 |
| `FR-DATA-1` | **用户数据外置与防卸载丢失（M4.4 / `D-13`）**：**已锁定 `Documents/DSHA/` 作为外置 `HOME`**（动静分离）：`.dsh/` 配置/会话/Skills 与插件通过 `$HOME` 创建的同级点目录（如 `.dsh-wallpaper-engine/`）落于 `Documents/DSHA/`（授 `MANAGE_EXTERNAL_STORAGE` 后启用，未授权时回退沙盒）；高频小文件（`engine-*`/`node_modules`/`tmp`/`bin`/`rootfs`）留在内部私有沙盒 | 📋 规划中 | 决策见 [`D-13`](decisions/D-13-external-home-documents-dsha.md) |
| `FR-DATA-2` | **跨平台迁移插件（Windows/macOS → DSHA）**：导出 `~/.dsh` 的 `tar` 包并在手机端复原 `skills`/`plugins`/`settings` | 📋 规划中 | 与 `FR-DATA-1` 共享同一套归档格式 |

---

## 6. 非功能需求（NFR）

| 维度 | 目标 / 要求 | 当前实测基线 |
| --- | --- | --- |
| **启动耗时** | 壳冷启 P50 `<=5s`；首屏热启 `<=2.5s` | 壳冷启 `~1.07s` ✅；热启 `~1.0s` ✅；**冷启首屏 `~8.0s`（引擎占 `7.3s`）未达标，待优化** |
| **内存与稳定性** | 堆上限 `768 MB`、RSS 峰值 `<=1.2 GB`、无持续泄漏 | 30–35 min soak 峰值 RSS `569–597 MiB` / PSS `384–447 MiB`，无崩溃/OOM ✅ |
| **安装包体积** | 目标：按 ABI 分包并消除无效桌面载荷 | 当前全量双 ABI `shell.apk` 约 **`560–609 MB`**（`libnode.so` 未压缩 × 2 + `engine.zip`），**待阶段二/三通过 ABI 分包与精简治理** |
| **兼容性** | `minSdk 34`（Android 14+）/ `targetSdk 36`；WebView `<120` 降级提示 | 单机基线：OnePlus 7T Pro（LineageOS 24 / API 37）+ 模拟器 API 35；**其他 OEM ROM 与 16 KB 页设备未实测** |
| **安全与隐私** | 默认回环 + token、无 `@JavascriptInterface`、敏感操作逐次确认、零遥测 | 详见 [`SECURITY.md`](SECURITY.md)；已知边界：无逐插件沙箱、开发态清单 `debuggable=true` |
| **测试与发布** | L0 编译/Lint + L1 单测 + L2 APK/ELF 校验 + L3/L4 核心冒烟 | 迁移标准见 [`QA-STANDARD.md`](QA-STANDARD.md) 与 [`ENGINEERING-STANDARD.md`](ENGINEERING-STANDARD.md) |

---

## 7. 关键决策与里程碑总览

- **架构与产品决策（ADR）**：统一维护在 [`decisions/README.md`](decisions/README.md)（`D-3` 引擎内嵌、`D-8` 命名与目标、`D-9` 内存与发布通道、`D-10` M2 拆分、`D-11` Android 14 / LAN / 自启开关、`D-12` `targetSdk 36` + `linker64` 穿墙）。
- **里程碑状态**：

| 里程碑 | 范围 | 状态 |
| --- | --- | --- |
| **M0 – M2b** | 可行性 Spike、最小内核、14 基础工具、Shizuku/后台屏 | ✅ 已完成 |
| **M3** | Ed25519 签名引擎 OTA（`0.3.0-rc.4` → `0.4.0-rc.1`） | ✅ 已完成 |
| **M4 / M4.1 / M4.2 / M4.3** | 自动化与入口、Shell UI 2.1、`linker64` 穿墙、`proot` Spike 与集成 | ✅ 已完成（遗留边界见第 8 节） |
| **工程整理与升级（阶段一–三）** | 工作区规范化（已完成）→ 缺陷修复与 CI 门禁 → Gradle 与 JUnit/Espresso 迁移 | 🚧 进行中（见 [`ROADMAP.md`](ROADMAP.md)） |
| **M4.4 & 核心体验迭代** | `screen_type` 节点动作层、数据外置与跨平台迁移、插件兼容性矩阵 | 📋 规划中 |
| **M5（v1.0 GA）** | 正式版本号/签名/关闭 `debuggable`、分包体积定稿、安全模式/诊断包、发布验收 | ❌ 未开始 |

---

## 8. 开放产品决策与主要风险

仅保留**当前真正未决**的事项（已关闭的旧项见 [`archive/PRD-v2-dsh-2027-01-01.md`](archive/PRD-v2-dsh-2027-01-01.md)）：

| 编号 | 事项 / 风险 | 影响与待决策动作 |
| --- | --- | --- |
| **O-1** | **APK 分包与引擎精简终稿** | 当前 `shell.apk` 约 `560–609 MB`，发布前需决定：是否按 `arm64-v8a` / `x86_64` 分包（约可减半）以及 `0.4.x` 引擎是否常态执行 Android 平台载荷裁剪 |
| **O-2** | **冷启首屏约 `8.0s`** | 壳本身仅 `~1.07s`，引擎 Node 冷启占 `7.3s`。需决定是否接受该耗时或投入预热/常驻优化 |
| **O-3** | **`proot` 真实边界** | 尚未在 `untrusted_app` UID 下验证 `ptrace`，也未验证完整 Debian rootfs。需先补测 `app_uid` `ptrace`，再决定重型 rootfs 是否做成「可选下载扩展包」 |
| **O-4** | **数据外置架构（`FR-DATA-1`）** | ✅ **已由 [`D-13`](decisions/D-13-external-home-documents-dsha.md) 关闭**：锁定 `Documents/DSHA/` 作为外置 `HOME`，动静分离（用户数据与插件同级点目录外置，运行时与 `node_modules` 留内部沙盒） |
| **O-5** | **正式发版安全项与插件隔离** | 发布包须关闭 `android:debuggable="true"` 并递增 `versionCode`；无逐插件沙箱与安全模式（`FR-DIAG-5`）需决定是否在 v1.0 前补齐 |
| **O-6** | **多 OEM ROM 与 16 KB 页兼容性** | 当前仅 OnePlus 7T Pro（LineageOS 24 / 4 KB 页）与模拟器实测；ColorOS/HyperOS/OneUI 后台保活及 `linker64` 策略风险仍未验证 |
| **O-7** | **仓库历史遗留 `.credentials.yaml`** | 3 个小体积 tracked 文件（35 B / 309 B × 2）待核查确认是否为测试占位并清理 |
| **O-8** | **原生扩展页视觉重构选型（`FR-UI-12`）** | 待拍板节奏：先在现有手写视图上做快速间距/对齐修复止血，还是直接等阶段三 Gradle 落地后统一用 **Jetpack Compose + Material 3** 彻底重做 |

---

## 9. 修订记录

| 版本 | 日期 | 摘要 |
| --- | --- | --- |
| **v3.2** | 2027-01-02 | 同步 `feat/ui-streamline` 界面精简整改：`FR-UI-1` 隐藏正常态顶部 `"engine ready"` 横幅；`FR-UI-3` 将原生设置中心由 7 页精简整合为 **4 大分组**（权限与控制 / 引擎与连接 / 自动化 / App 经验记忆）；`FR-UI-12` 第一批对齐、弹窗修复与 Web 注入卡片美化落地 |
| **v3.1** | 2027-01-02 | 纳入用户明确的产品愿景与体验痛点：新增 **`G9` / `FR-FS-1..4`（三层全域文件系统控制 + 安全锁）**；将 **`FR-UI-11`（App 经验记忆）** 升级为包含「进入自动注入 + 结束自动沉淀」的完整闭环；新增 **`FR-UI-12`（原生扩展页与 Web 注入区视觉规范与对齐改造）** 与开放决策 **`O-8`** |
| **v3.0** | 2027-01-02 | 基于 `8a3e6ce` 真实代码重写精简为唯一活文档：统一为 **8 个预装 npm 插件 + 4 个内置插件**、**18 个设备工具**、**7 个原生设置入口**、**9 条深链路由**；正式纳入 M4.1–M4.3（`linker64`/`proot`）、`FR-CAP-8`（`screen_type`）、`FR-DATA-1/2`（数据外置/迁移）、`FR-ENG-8`（插件锁版）；清理已关闭旧项（U-4/U-7/U-9）、重复 `v2.7` 记录与 `t25`/`t26` 流水冗余；旧稿完整留档至 [`archive/PRD-v2-dsh-2027-01-01.md`](archive/PRD-v2-dsh-2027-01-01.md) |
| v2.0–v2.7 | 2026-12-29 – 2027-01-01 | DSH 期间按实现态持续追加的版本（已归档于 [`archive/PRD-v2-dsh-2027-01-01.md`](archive/PRD-v2-dsh-2027-01-01.md)） |
| v0.12–v0.17 | 2026-12-21 – 2026-12-28 | 早期需求文档（已归档于 [`archive/PRD-DSH-WebUI-Android.md`](archive/PRD-DSH-WebUI-Android.md)） |
