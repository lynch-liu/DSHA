# ARCHITECTURE · 进程图与模块职责

| 项 | 内容 |
|---|---|
| 状态 | v1.0 · 随 M0 定稿（2026-12-22） |
| 适用 | DSH-Mobile（WebUI 承载版） |
| 依据 | `docs/PRD-DSH-WebUI-Android.md` §4.1 / §4.2 / §4.3 / §7.1；`spike/evidence/S-1-recon-0.3.0-rc.4.md` §2/§3 |

---

## 1. 总览：两进程 + 一条桥

```
┌───────────────────────────── :main 进程（Kotlin 壳） ─────────────────────────────┐
│ ShellActivity        WebView(WebUI 宿主)   DshWebChromeClient   Bridge(JS↔Kotlin) │
│   ├ Tab: 对话/工作区  = dsh Web 前端（http://127.0.0.1:<rand>/?token=…）          │
│   ├ Tab: 设置         = 内嵌 dsh /settings + 我们的原生标签页                      │
│   └ 原生页: 权限助手 / 引擎升级 / 自检诊断 / 首次引导                              │
│ CapabilityHub（设备工具）─ TriggerHub（自动化）─ EngineManager ─ EngineUpdater     │
│ Services: 无障碍 · 通知监听 · 输入法 · 悬浮球 · 磁贴                              │
│ Platform: ShellAccess(Shizuku) · LocalAdb(自连无线调试) · SecretStore(Keystore)   │
└───────────────┬──────────────────────────────────┬─────────────────────────────┘
       AIDL: start(fd) │                       socketpair DSH_BRIDGE_FD
┌───────────── :engine 前台服务（specialUse） ───────────── │  （JSON-RPC 2.0，双向）
│ libdshengine.so → Node 24 (bionic) → dsh --profile dsh-mobile                    │
│   bundle: dsh-base + dsh-web-app + @dshdroid/bundle-mobile(android)               │
│   plugin: android-device(能力桥) · guard(hardline/预算) · android-host(设置/状态) │
│   rows:   @deepseek-ai/dsh-web-frontend(dist 静态) · host-webserver(127.0.0.1:0)  │
│   子进程: /system/bin/sh · toybox · rg(librg.so) · pnpm(插件安装)                 │
└──────┬───────────────────────────────────────────────────┘
       │ HTTPS（DeepSeek API / 模型服务）        │ OTA（engine.zip 清单与产物）
 Shizuku 用户服务(uid 2000, 可选) · 本机 adbd(无线调试)
```

与 DSH-Android 的最大结构性差别（PRD §4.1 要点 1）：**引擎不再走 stdio SDK**——壳不是 SDK 客户端，UI 状态全部由 dsh Web 前端自己管理（会话、事件、审批、轨迹）；壳只需要三样东西：**引擎生命周期**、**能力桥**、**原生授权/系统交互**。因此 Room 事件表取消（AD-3）。

---

## 2. `:main` · Kotlin 壳模块职责

| 模块 | 职责 | 关键接口 |
|---|---|---|
| **ShellActivity / WebView 宿主** | 承载 dsh Web 前端；状态机（引擎停止 → 启动中 → 就绪 → 断连 → 熔断）；沉浸式全屏给 WebUI，顶栏仅在异常态出现（FR-UI-1/2） | `WebView.loadUrl(签名入口URL)`；`shouldOverrideUrlLoading` 消费 `dshdroid://` |
| **CapabilityHub** | 设备能力实现与授权（移植 DSH-Android `core/capability/` ≈6.6k 行）：files / apps / screen / system / notifications / comms / media / rules / browser 组 | 能力桥方法 `capability/list` `capability/invoke` `capability/cancel`；返回 `permission_missing` 触发授权卡 |
| **TriggerHub** | 后台自动化（移植 `core/trigger/`，AD-8 不依赖 WebView 存活）：AlarmManager 定时 + Wi-Fi/充电/通知等事件源 + 规则白名单 + `cooldownSeconds`/`dailyLimit` | `steps` 直接调 CapabilityHub（不启引擎不调模型）；`agent` 起会话 |
| **EngineManager** | 引擎生命周期：启动 `:engine` 前台服务 + `bindService(BIND_IMPORTANT)`；解压/校验 engine.zip → `files/engine/<sha16>/`；崩溃退避 1/2/4s、10 分钟 3 次熔断；空闲 5 分钟 shutdown | AIDL `IEngineService.start(env)` 交 Bridge fd ×1 + 控制 fd ×1 |
| **EngineUpdater** | 引擎升级状态机（PRD §7.2）：Checking → Downloading → Verifying(sha256+ed25519) → Staged → Installing → Probe → Committed/RolledBack | 清单校验顺序：format → abi/minSdk → minShellVersionCode → keyId → 签名 → SHA-256 → 路径越界检查 |
| **Services** | 无障碍服务、通知监听、输入法、悬浮球、磁贴（移植 `service/`） | — |
| **Platform** | ShellAccess(Shizuku uid 2000) · LocalAdb(自连无线调试：SPAKE2/mDNS/TLS) · SecretStore(Keystore) | `DeviceShell` 统一入口，结果标注 `via Shizuku` / `via ADB`（FR-SHK-4） |

---

## 3. 能力桥（壳 ↔ 引擎唯一设备通道）

- 载体：**`DSH_BRIDGE_FD` socketpair**，换行分隔 JSON-RPC 2.0，**双向**（PRD §0 术语表）。
- 引擎侧对端：`android-device` 插件（移植 `@dsh-android/plugin-device`），壳侧 `CapabilityHub`——协议保留 DSH-Android 既有形态，Shizuku/ADB 通道近乎原样移植（PRD §4.1 要点 3）。
- 同一条 socket 上另开**控制副通道**（`android/*` 方法）：`android/host/listen {port, protocol, entryUrl}`、`android/host/ready`、最小事件集（turn 起止、待审批、等待用户）——不复制 `session.event` 全量（AD-3 / R-3）。
- 超时与取消语义照搬 DSH-Android：`timeoutMs` 单源、App 提前 5s 应答、`capability/cancel`、动手前 re-check、引擎丢失全量取消（FR-CAP-3）。

---

## 4. `:engine` · 前台服务（specialUse）

启动链（PRD §4.3）：

```
EngineManager.ensure()
 ├─ startForegroundService(:engine) + bindService(BIND_IMPORTANT)
 ├─ IEngineService.start(env)：只交 Bridge fd ×1 + 控制 fd ×1
 ├─ 解压/校验 engine.zip → files/engine/<sha16>/（.installed 最后写）
 ├─ node::Start → dsh --profile dsh-mobile --host 127.0.0.1 --port 0
 ├─ 引擎 webserver 绑定 → 控制通道回报 android/host/listen {port, protocol, entryUrl}
 │    （entryUrl = 上游 token 载体贡献的签名入口 URL，token 与引擎进程同生命周期）
 └─ ShellActivity: WebView.loadUrl(entryUrl)
```

| 组件 | 说明 |
|---|---|
| **libdshengine.so** | 随 APK 分发（nativeLibraryDir）；Android 14+ 禁止从应用目录 dlopen 未随 APK 的 `.so`（AD-7） |
| **Node 24 (bionic)** | 基线 **≥24.22.3**（dsh 0.3 硬要求，PRD §4.4-B `node-24-22-3`）；产物线 = T001 自建 libnode |
| **profile `dsh-mobile`** | `dsh-base` + `dsh-web-app` + `bundle-mobile`：关 `otel`/`plugin-manager` 延迟挂载/`tool-terminal` 等无 native 支撑行，插 `android-device`/`android-host`/`guard`；`openBrowser:false`（Android 上平台 opener 必然失败，PRD §4.4-C.1） |
| **webserver** | `host=127.0.0.1`（字面量，通配地址被上游显式拒绝——侦察 §2）、`port=0` 系统分配随机端口；`trustedHosts = ["127.0.0.1:<port>", "[::1]:<port>"]` |
| **前端 dist** | `@dsh-web-frontend` dist 静态行（workspace 包，不进 npm tarball → 每次引擎升级都要重建，侦察 §1 / R-2） |
| **约束** | `node` 每进程只能初始化一次 → 引擎独占 `:engine`，退出即杀进程；壳超时 30s 判定启动失败（FR-ENG-4） |

---

## 5. 引擎热更新边界（AD-7 / PRD §7.1）

| 组件 | 载体 | OTA | 说明 |
|---|---|---|---|
| dsh 本体 + Web 平面 bundle + 前端 dist + 我们的 JS 插件 + 构建期补丁 | `engine.zip`（扁平 npm 树，无符号链接） | ✅ | ≈60–90MB 解压后；zip 约 25–35MB |
| 三方 dsh 插件 | profile 目录下 pnpm 安装 | ✅（dsh 插件管理器） | 装在引擎目录之外，升级不影响 |
| **Node 运行时 / librg / libdshengine** | APK `nativeLibraryDir` | ❌ 随 APK 更新 | Android 14+ 不可从应用目录 dlopen；Node 大版本变更时引导升 APK |
| profile 模板 / 能力桥协议 / 控制副通道 | APK `assets` + Kotlin | ❌ 随 APK 更新 | 清单声明 `bridgeCompat`、`minShellVersion` 版本矩阵保护 |

**结论：引擎热更新只更纯 JS；`.so` 随 APK。** 升级失败可回滚且会话不丢（`DSH_HOME`、三方插件、工作区文件不受升级影响，FR-UPG-4）。

---

## 6. 引用索引

| 结论 | 出处 |
|---|---|
| 进程图与壳/引擎分工 | PRD §4.1、§4.3 |
| 无 SDK 客户端（AD-3）、控制副通道 | PRD §4.2 AD-3、§10.1 R-3 |
| 能力桥协议与超时语义 | PRD §0、§6.3 FR-CAP-3 |
| profile `dsh-mobile` 组成与 openBrowser 适配 | PRD §4.2 AD-2、§4.4-C |
| webserver 127.0.0.1:0、通配地址拒绝、端口回报 | PRD §5.1；`spike/evidence/S-1-recon-0.3.0-rc.4.md` §2/§3 |
| 签名入口 URL 喂 WebView | PRD §4.3、§4.4-C.3；侦察 §3 |
| 热更新边界（JS OTA / .so 随 APK） | PRD §4.2 AD-7、§7.1 |
| Node ≥24.22.3 与 libnode 产物线（T001） | PRD §4.4-B、§11 M1 |
