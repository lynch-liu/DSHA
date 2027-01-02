# ARCHITECTURE · 进程图与模块职责

> **当前实现快照（2027-01-01，M4.3 完成后核实）** — 本节优先于下方 M0/t88 历史正文：
> - **宿主与引擎**：`:engine` 前台服务（[`EngineService.kt`](../android/src/com/dsh/shell/EngineService.kt)）同进程通过 `android/jni/dshshell.c`（`libdshshell.so`）`dlopen` `libnode.so`（Node `>=24.22.3` bionic）运行 `@deepseek-ai/dsh` **`0.4.0-rc.1`**（profile 技术标识 `dsh-mobile`）；`android/jni/node_runner.c` 编译为 `libbili_node.so` 供插件子进程与 bundled `pnpm` 启动。注：`spike/` 下的 `engine-bridge.c` / `libnode-runner-bridge.so` 仅属预研实验载体，非生产代码。
> - **UI 与平台能力**：全屏 `WebView` 宿主（`MainActivity.kt`）、`PluginAssetCompat.kt`（插件资产兼容层）、`LanLoopbackRelay.kt`（LAN 登录回环中继）、`CapabilityHub.kt` + `DeviceShell.kt`（Shizuku / LocalAdb + M4.1 `execViaLinker64` + M4.3 `prootLaunch`）、`CapabilityScreenTools.kt`（`screen_read` / `screen_tap`）、`BackgroundScreen.kt`（Android 14+ 后台虚拟屏）、`TriggerHub`（自动化）、`AppNotesStore.kt`（App 经验记忆）、`EngineUpdater.kt`（Ed25519 签名纯 JS OTA）。
> - **已知差异与边界**：见 [`STATUS.md`](STATUS.md)（`build.ps1` `x86_64/libnode.so` 混包缺陷、`android-env.cjs` `execFile` 丢回调、`app_uid` 下 `proot` `ptrace` 待补测等）。下方 §1–§7 为历史演进记录。

| 项 | 内容 |
|---|---|
| 状态 | v1.1 · 保留 M0 设计基线，追加 **t80–t88 已运行架构快照（2026-12-27）**，见 §7 |
| 适用 | DSHA（WebUI 承载版；项目名统一见 D-8） |
| 依据 | `docs/PRD-DSH-WebUI-Android.md` §4.1 / §4.2 / §4.3 / §7.1；`spike/evidence/S-1-recon-0.3.0-rc.4.md` §2/§3 |
| 拍板同步（2026-12-23，2026-12-27 D-11 更新） | 只同步口径，不改变「M0 已定稿、M1 未开工」的实现状态。**D-3＝首发引擎内嵌 APK**（不是首启下载；后续 OTA 不变，见 PRD §4.6）；**D-4＝APK `minSdk = 31`（Android 12）→ 已被 D-11 取代：2026-12-27 用户拍板抬到 `minSdk = 34`（Android 14）、`targetSdk = 36` 不变**。APK `minSdk 34` 是壳的安装门槛；引擎 native 的 NDK 目标 **API 26** 是编译参数，T001/T001-X64 产物不作废、不需重编，两者不要混写。**D-8＝项目名与 App 名统一为 DSHA**（「DSHA」「DSHA」弃用作项目名；引擎 profile 名 `DSHA` 是技术标识符不改名）；三条目标复核（Shizuku+无障碍手机操作＝新增能力项、后台定时唤醒＝S-5 实测范围）见 PRD §2.1 G7/G8 与 D-8 简报。**D-11 另两项**：局域网访问提升为正式功能（默认关 + token 强制 + 自选 IP）；开机自启做成权限页开关（默认关） |

> **实现态附注（2026-12-27）**：§1–§5 是 M0 目标设计，不是交付声明；随后列出的类名、自研 bundle 名、Shizuku/OTA 等仍属规划。t80–t88 已真机运行的最小架构（出厂引擎装载、账号登录入口、插件预装、billion-context 子进程、市场内 pnpm 安装）统一记在 §7；与正文冲突处以 §7 为准，未列出的模块未因此实现。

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
│ libdshengine.so → Node 24 (bionic) → dsh --profile DSHA                    │
│   bundle: dsh-base + dsh-web-app + @dshdroid/bundle-mobile(android)               │
│   plugin: android-device(能力桥) · guard(hardline/预算) · android-host(设置/状态) │
│   rows:   @deepseek-ai/dsh-web-frontend(dist 静态) · host-webserver(127.0.0.1:0)  │
│   子进程: /system/bin/sh · toybox · rg(librg.so) · pnpm(插件安装)                 │
└──────┬───────────────────────────────────────────────────┘
       │ HTTPS（DeepSeek API / 模型服务）        │ 出厂 engine.zip（APK assets）· 后续 OTA（engine.zip 清单与产物）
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
| **EngineManager** | 引擎生命周期：启动 `:engine` 前台服务 + `bindService(BIND_IMPORTANT)`；**首发**校验并解压随 APK `assets` 出厂的 `engine.zip`（D-3 选 A），之后启动时按 `current` 装载 `files/engine/<sha16>/`；崩溃退避 1/2/4s、10 分钟 3 次熔断；空闲 5 分钟 shutdown | AIDL `IEngineService.start(env)` 交 Bridge fd ×1 + 控制 fd ×1 |
| **EngineUpdater** | 后续引擎升级状态机（PRD §7.2，M3）：Checking → Downloading → Verifying(sha256+ed25519) → Staged → Installing → Probe → Committed/RolledBack。**首启不下载引擎**：首发路径为出厂包校验/解压，不实现「首启下载引擎」分支 | 清单校验顺序：format → abi/minSdk → minShellVersionCode → keyId → 签名 → SHA-256 → 路径越界检查。清单 `minSdk` 以 D-11 的 APK 基线 **34**（D-4 的 31 已被取代）为口径；`targetSdk = 36` |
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

启动链（PRD §4.3；已按 D-3 内嵌口径标注首发出厂包装载）。**落地状态：以下为设计，M1 主体未开工、无壳 APK；T102 仅脚本草案，T103/T107/T110 未实现。**

```
EngineManager.ensure()
 ├─ startForegroundService(:engine) + bindService(BIND_IMPORTANT)
 ├─ IEngineService.start(env)：只交 Bridge fd ×1 + 控制 fd ×1
 ├─ 首发：校验并解压 APK assets 内的出厂 engine.zip → 暂存 → files/engine/<sha16>/（整树原子 rename、.installed 最后写）
 │    后续启动/OTA：按 current 装载已安装版本；OTA 升级走实线下载/验签/暂存/回滚（M3）
 │    首启没有联网下载引擎阶段；assets 是出厂包来源，不是第二份可热更的 dist
 ├─ node::Start → dsh --profile DSHA --host 127.0.0.1 --port 0
 ├─ 引擎 webserver 绑定 → 控制通道回报 android/host/listen {port, protocol, entryUrl}
 │    （entryUrl = 上游 token 载体贡献的签名入口 URL，token 与引擎进程同生命周期）
 └─ ShellActivity: WebView.loadUrl(entryUrl)
```

| 组件 | 说明 |
|---|---|
| **libdshengine.so** | 随 APK 分发（nativeLibraryDir）；Android 14+ 禁止从应用目录 dlopen 未随 APK 的 `.so`（AD-7） |
| **APK 平台基线与 native 编译参数** | 壳 APK：`minSdk = 34`（Android 14，D-11 2026-12-27；D-4 原拍板 31 已被取代）、`targetSdk = 36`（落地待建 Gradle 工程；dev 冒烟包 `build.ps1` 已按 34 出包）。Node/libnode：NDK 目标 API **26** 是 native 编译参数，不因 APK minSdk 抬高而重编；API 34+ 向前兼容属平台常规预期，真机运行仍待 R4，不写成已验证 |
| **Node 24 (bionic)** | 基线 **≥24.22.3**（dsh 0.3 硬要求，PRD §4.4-B `node-24-22-3`）；产物线 = T001 自建 libnode |
| **profile `DSHA`** | `dsh-base` + `dsh-web-app` + `bundle-mobile`：关 `otel`/`plugin-manager` 延迟挂载/`tool-terminal` 等无 native 支撑行，插 `android-device`/`android-host`/`guard`；`openBrowser:false`（Android 上平台 opener 必然失败，PRD §4.4-C.1） |
| **webserver** | `host=127.0.0.1`（字面量，通配地址被上游显式拒绝——侦察 §2）、`port=0` 系统分配随机端口；`trustedHosts = ["127.0.0.1:<port>", "[::1]:<port>"]` |
| **前端 dist** | `@dsh-web-frontend` dist 静态行（workspace 包，不进 npm tarball → 每次引擎升级都要重建，侦察 §1 / R-2） |
| **约束** | `node` 每进程只能初始化一次 → 引擎独占 `:engine`，退出即杀进程；壳超时 30s 判定启动失败（FR-ENG-4） |

> **R4 runner 实验边界（2026-12-23，emu17/t17 A 段）**：上表是 M1 目标设计，不代表已实现。为 R4 预研的 `repo/scripts/node-runner.sh` + `repo/spike/tools/r4-runner/` 只是**实验载体**：在当前 x86_64 模拟器 `emulator-5554` 上，用 baseline `libnode.so`（`0cde2414…519c`）+ 临时 `liblogshim.so` 跑通 ARM64 Node 的三档冒烟（版本、N-API addon、合成 loopback HTTP fixture），详见 `spike/evidence/R4-RUNNER/A-runner.md`。它不是 `:engine` 壳、不是生产入口，未跑真实 `dsh.js`，不证明 t9 重链后不再需要 shim；性能、真机和翻译层通用性均不在此结论内。

---

## 5. 引擎热更新边界（AD-7 / PRD §7.1）

| 组件 | 载体 | OTA | 说明 |
|---|---|---|---|
| dsh 本体 + Web 平面 bundle + 前端 dist + 我们的 JS 插件 + 构建期补丁 | `engine.zip`（扁平 npm 树，无符号链接）；**首发版本随 APK `assets` 内嵌出厂**（D-3 A） | ✅（仅 M3 升级链路；首启不下载） | **实测（2026-12-28，Windows 树全量闭包）**：engine.zip **252,069,106 B（240.4 MiB）**，68,258 文件，原始 856,072,731 B（816.9 MiB），压缩率 0.2944，sha256 `8deef1ff…`（ZIP64 必需）。**原 PRD 估值 zip 25–35MB、解压后 60–90MB 均作废**（早前 177,886,961 B/27,170 文件为部分树测量，已被全量闭包取代）。dist 仍随整个 `<sha16>` 树同源同版、整树原子切换（`engine/dist-payload-plan.md`） |
| 三方 dsh 插件 | profile 目录下 pnpm 安装 | ✅（dsh 插件管理器） | 装在引擎目录之外，升级不影响 |
| **Node 运行时 / librg / libdshengine** | APK `nativeLibraryDir` | ❌ 随 APK 更新 | Android 14+ 不可从应用目录 dlopen；**t15 已在应用进程实测（模拟器，证据 `spike/evidence/S-2-EMU/APP-PROCESS-DLOPEN.md`）：`System.loadLibrary("node")` 与 DT_NEEDED libnode 插件 dlopen 全绿、无需 shim（shell 域缺陷不迁移）；libnode 的 `libc++_shared.so` 依赖 APK 必须内嵌（否则 clns-* 命名空间解析失败）；Node 大版本变更时引导升 APK |
| profile 模板 / 能力桥协议 / 控制副通道 | APK `assets` + Kotlin | ❌ 随 APK 更新 | 清单声明 `bridgeCompat`、`minShellVersion` 版本矩阵保护 |

**结论：引擎热更新只更纯 JS；`.so` 随 APK。** 升级失败可回滚且会话不丢（`DSH_HOME`、三方插件、工作区文件不受升级影响，FR-UPG-4）。

**D-3 内嵌后的首次装载边界（2026-12-23）**：出厂 `engine.zip` 作为 APK `assets` 的只读来源参与首次装载，首次校验/解压/探针/提交与 DSH 安装同一整树原子规则；失败不得切换 `current`。它不是独立热更通道，不改变上面的 OTA 边界，也不改变「APK 才能更换 `.so`」。实际 `assets` 路径/APK 组装与装载实现归 T102/T103，当前未做。**体积提醒（t14 主机实测，非成品 APK）**：arm64 `libnode.so` 未 strip 138,701,472 B、strip 后 112,195,712 B；前端 dist 发布载荷参考 0.858 MB。两份 native 都 strip 仅 libnode 已 224,391,424 B，超过 plan 的 220 MB（十进制）触发线，尚未计 dist、引擎 JS 与壳 ⇒「双 ABI 内嵌 + ≤220 MB」不成立；首发是否仅内嵌 arm64 是 **待用户确认的 U-1**（队长建议仅 arm64，x86_64 只作开发/CI），本文件不代拍板，详见 PRD §4.6/§8 与 M1 就绪度简报。

---

## 6. 引用索引

| 结论 | 出处 |
|---|---|
| 进程图与壳/引擎分工 | PRD §4.1、§4.3 |
| 无 SDK 客户端（AD-3）、控制副通道 | PRD §4.2 AD-3、§10.1 R-3 |
| 能力桥协议与超时语义 | PRD §0、§6.3 FR-CAP-3 |
| profile `DSHA` 组成与 openBrowser 适配 | PRD §4.2 AD-2、§4.4-C |
| webserver 127.0.0.1:0、通配地址拒绝、端口回报 | PRD §5.1；`spike/evidence/S-1-recon-0.3.0-rc.4.md` §2/§3 |
| 签名入口 URL 喂 WebView | PRD §4.3、§4.4-C.3；侦察 §3 |
| 热更新边界（JS OTA / .so 随 APK） | PRD §4.2 AD-7、§7.1 |
| Node ≥24.22.3 与 libnode 产物线（T001） | PRD §4.4-B、§11 M1 |
| D-3/D-4 拍板登记、U-1 待确认与平台/体积边界 | PRD §4.6、§7.1/§7.2、§8 R-10；`docs/decisions/D-3-engine-delivery.md` §7；`docs/M1-readiness.md` §6、§8.3、§8.7 |

---

## 7. 实施快照：t80–t88 已运行的架构（2026-12-27）

> 本节只描述已提交到 `origin/main` 并由构建/真机证据确认的路径。它不替代 §5 的 OTA 设计，也不表示 §2 的全部模块已存在。代码均位于 `android/`。

### 7.1 进程、窗口与入口

- **主进程**：`MainActivity` 是全屏 WebView 宿主，清单使用 `@android:style/Theme.Material.Light.NoActionBar`，应用标签为 **DSHA**。原实现遗留的原生深色标题栏已移除；内容区顶部属于 dsh Web 自己的按钮/“自检”条不属于原生标题栏。`dsh WebView` 的入口始终是回环地址上的签名 URL；登录授权由同一 WebView 的 overlay 承载，官方授权页需要的 CSP 豁免收窄到指定源。
- **引擎进程**：`EngineService`（`:engine` 前台服务）在同一 Android 进程内加载嵌入式 Node 并运行出厂引擎 `bin/dsh.mjs --profile dsh-mobile --host 127.0.0.1 --port 0 --no-open`。`android-device` 提供设备工具，`EngineService` 输出 `engine listening … entryUrl=…`。嵌入运行时由 `libnode.so` 加载，JS 引擎不是另一个独立 APK。
- **入口回传**：引擎 `android/host/listen {port, protocol, entryUrl}` 的控制消息优先在服务进程内直连主进程 UI；动态广播接收与 `lastEntryUrl` 状态轮询保留作兜底。入口 URL 含短期启动 token，不写入日志文档或代码。t81 真机完成官方 DeepSeek 账号登录，重启后保持登录，证明 WebView 与引擎入口链路可用。

### 7.2 出厂 payload 与启动预加载

`build.ps1` 每次构建从 `out/t27/inputs/engine-tree` 取得 runtime 与引擎树，重打包 `assets/engine/engine.zip`；`EngineInstaller` 校验 zip 后用条目 sha256 前 16 位作为 `files/engine-<sha16>/`，整树落盘后才启动。因此**设备上的安装目录与 APK 内出厂 zip 一一对应**；新 APK 即使引擎未变也会复用自己的出厂包，不等同于独立 OTA。t88 的引擎目录是 `files/engine-b2246456315c7dc3`。

构建侧对出厂 payload 的增量：

| 位置 | 作用 |
|---|---|
| `bin/dsh.mjs` | 引擎入口；`DSH_CLIENT_VERSION` 在构建时从捆绑 `@deepseek-ai/dsh` 版本写入内联前缀，避免设备误显示 0.1.0。入口最后调用 `runCli(globalThis.__dshaAndroidCliOptions)`（由 `build.ps1` 校验并替换唯一锚点，锚点不匹配即构建失败） |
| `bin/dsh.js` / `bin/dsh` | 前者既有启动接线；后者为入口副本的**无扩展名** wrapper，给市场插件重新调用 CLI |
| `bin/android-env.cjs` | 源文件 `android/preload/android-env.cjs`；以 Node 预加载方式先于 DSH 和任何第三方插件执行，也被 `bin/dsh` 子进程继承 |
| `node_modules/pnpm` | 与构建主机 DSH 配套的同版本 pnpm CLI 整包分发（包含 `bin/pnpm.mjs`），不依赖手机系统 PATH 或全局 npm |
| `node_modules/<packages>` + 出厂 profile 清单 | 九个默认插件及其依赖的预装种子；装包只在主机用 `--ignore-scripts`，见 §7.3 |

`android-env.cjs` 的已实现职责：

1. 当 `DSH_HOME` 存在时创建 `<home>/tmp`（0700），将 `HOME` 指向 `DSH_HOME`，`TMPDIR/TEMP/TMP` 及 `os.tmpdir()` 指向该私有 tmp。它是插件和子进程拿到真正可写临时目录的唯一来源。
2. 将 `nativeLibraryDir/libbili_node.so` 发布为 `BILLION_CONTEXT_NODE`，供官方压缩插件拉起自己的 ACP 子进程。
3. 若捆绑 pnpm 存在，设置 `DSH_DESKTOP_NODE_EXECUTABLE` 与 `NODE` 为同一 runner，并构建 `globalThis.__dshaAndroidCliOptions.packageManager = { command: runner, args: [pnpmEntry], env: {…, PATH: nativeLibraryDir:原PATH} }`。
4. 把 `process.execPath` 指向 runner、`process.argv[1]` 指向 `<payload>/bin/dsh`，使 dsh-market 的 CLI 自调用和其 node_modules 解析落在同一出厂 payload。

### 7.3 插件所有权与构建期预装

- **固定九个默认 npm 包（按需求清单）**：`dshmarket`、`dsh-skin-market`、`@nanmicoder/dsh-agent-teams`、`dsh-claude-style`、`@device1999/dsh-session-archive-delete`、`dsh-better-sidebar`、`billion-context`、`dsh-help-me-to-ask`、`dsh-subagent-models`。名称为市场目录标识与 npm 包名的对应表；t88 构建时实际装入了九个 npm 包。
- **解析发生在每次构建**：`build.ps1` 调 `android/ci/preinstall-plugins.mjs`，以捆绑 DSH runtime 读取 registry 的 `latest`，从候选版本中选与宿主 DSH peer 范围兼容者，使用 `pnpm --save-exact --ignore-scripts` 安装到 staging profile，输出 `android/build/preinstalled-plugins.json` 与日志。t88 的版本集合见 PRD §0.1；重新构建可得到更新的兼容版本，这是特性也是可复现性缺口（没有离线锁版门）。
- **首次装载落下种子，运行时保留用户状态**：`EngineInstaller` 把出厂 `profiles/dsh-mobile` 同步到 `DSH_HOME`；新增/升级时安装附带的 seed。对已有 runtime-owned profile，只在首次从旧版符号链接布局迁移时改为实体目录，不覆盖已存在的 `package.json`、lockfile、`node_modules` 或用户的市场安装/更新。升级不会把版本回滚到 APK 构建时那一组。
- **九个插件与市场是同一机制**：出厂 seed 只是预装于 payload，不是 Kotlin 里硬编码的加载列表。运行时市场的增删改仍落 `DSH_HOME/profiles/dsh-mobile`，重启保留；卸载最后一个临时测试插件后不残留依赖/目录。

### 7.4 插件子进程：为什么只需一个 `.so` 入口

- `android/jni/node_runner.c` 只有 `node_start(argc, argv)` 调用与 64 字节对齐的 TLS 锚点；构建脚本用 NDK clang 以 `-O2 -fno-emulated-tls` 生成 APK 原生库目录中的 **`libbili_node.so`**。它链接 APK 自带的同一套 `libnode.so` 及其依赖，因此可作为 `execve` 目标启动 Node，而无需从应用数据目录执行可执行文件。
- `billion-context@0.1.219` 是首个真实消费者：预加载给的 `BILLION_CONTEXT_NODE` 让它把内置代理作为 Node 子进程启动，ACP 代理在 `127.0.0.1:18787` 就绪，DSH 进程绑定该代理。修复前即使插件已安装，其设置页仍报“当前 dsh 进程未绑定 bili 代理”；修复后真机 UI 显示代理统计且 `/bili/origin` 返回就绪。该文件是通用 Node 启动器，不包含 billion-context 业务代码。
- `libbili_node.so` 也可执行 pnpm：pnpm CLI 是纯 JS，由同一 runner 以 `pnpm.mjs` 参数启动；pnpm 再启动 lifecycle 脚本时继承 `NODE`/runner 环境。默认预装显式 `--ignore-scripts`，因此不会在构建主机或首次安装时自动执行第三方 lifecycle。

### 7.5 市场内安装的完整链路（t88）

```
dsh Web UI / dshmarket
  → packageManager: libbili_node.so <payload>/node_modules/pnpm/bin/pnpm.mjs add …
  → 在 DSH_HOME/profiles/dsh-mobile 更新 package.json/lockfile/node_modules
  → 插件注册/热加载；需要再次拉起 DSH CLI 时使用 execPath=runner、argv[1]=<payload>/bin/dsh
  → 新 CLI 再加载 android-env.cjs，仍得到同一 packageManager 与 BILLION_CONTEXT_NODE
```

t88 fresh 构建的 `Installed (8)` 经真实市场安装了临时验收插件 `dsh-plugin-save-token@2.4.1`，到 `Installed (9)`；入口刷新出现 `dsh-plugin-save-token installed and live`，引擎输出 `save-token v2 loaded`。随后从市场卸载回 `(8)`，`package.json` 与 `node_modules` 验证无残留。验收插件仅用于证明运行时安装链路，不属于九个默认包；设备检查时设备已离线，最终状态以最后截图/日志为准。

### 7.6 已确认的边界

- Kotlin 当前仍是单模块/手动 `build.ps1` 产线的工程形态；§2 的 TriggerHub/Shizuku/OTA 等没有因为本轮登录、预装或市场成功而变成已交付。
- runner 只解决“用 APK 自带 Node 执行 JS”；系统命令（git 等）未随包分发。市场通过 npm registry 的包已验证；依赖系统 git 的包可能失败。pnpm 的 `node-gyp`/原生模块构建也未有安卓编译链验证。
- 第三方插件以应用 uid 运行，可启动 Node 子进程并读应用私有数据；没有逐插件沙箱。九个包与市场安装包均应按第三方代码治理，见 `SECURITY.md` §8。
- 文档未把未测的 OTA、保活、多机型、锁版构建、正式签名发布标记为完成；这些不影响 t88 已验收的出厂预装、billion-context 启动、官方登录与市场内安装/热加载。
