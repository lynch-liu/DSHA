# ARCHITECTURE · 进程图与模块职责

| 项 | 内容 |
|---|---|
| 状态 | v1.0 · 随 M0 定稿（2026-12-22） |
| 适用 | DSHA（WebUI 承载版；项目名统一见 D-8） |
| 依据 | `docs/PRD-DSH-WebUI-Android.md` §4.1 / §4.2 / §4.3 / §7.1；`spike/evidence/S-1-recon-0.3.0-rc.4.md` §2/§3 |
| 拍板同步（2026-12-23） | 只同步口径，不改变「M0 已定稿、M1 未开工」的实现状态。**D-3＝首发引擎内嵌 APK**（不是首启下载；后续 OTA 不变，见 PRD §4.6）；**D-4＝APK `minSdk = 31`（Android 12）、`targetSdk = 36`**。APK `minSdk 31` 是壳的安装门槛；引擎 native 的 NDK 目标 **API 26** 是编译参数，T001/T001-X64 产物不作废、不需重编，两者不要混写。**D-8＝项目名与 App 名统一为 DSHA**（「dsh-mobile」「DSH Mobile」弃用作项目名；引擎 profile 名 `dsh-mobile` 是技术标识符不改名）；三条目标复核（Shizuku+无障碍手机操作＝新增能力项、后台定时唤醒＝S-5 实测范围）见 PRD §2.1 G7/G8 与 D-8 简报 |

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
| **EngineUpdater** | 后续引擎升级状态机（PRD §7.2，M3）：Checking → Downloading → Verifying(sha256+ed25519) → Staged → Installing → Probe → Committed/RolledBack。**首启不下载引擎**：首发路径为出厂包校验/解压，不实现「首启下载引擎」分支 | 清单校验顺序：format → abi/minSdk → minShellVersionCode → keyId → 签名 → SHA-256 → 路径越界检查。清单 `minSdk` 以 D-4 的 APK 基线 **31** 为口径；`targetSdk = 36` |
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
 ├─ node::Start → dsh --profile dsh-mobile --host 127.0.0.1 --port 0
 ├─ 引擎 webserver 绑定 → 控制通道回报 android/host/listen {port, protocol, entryUrl}
 │    （entryUrl = 上游 token 载体贡献的签名入口 URL，token 与引擎进程同生命周期）
 └─ ShellActivity: WebView.loadUrl(entryUrl)
```

| 组件 | 说明 |
|---|---|
| **libdshengine.so** | 随 APK 分发（nativeLibraryDir）；Android 14+ 禁止从应用目录 dlopen 未随 APK 的 `.so`（AD-7） |
| **APK 平台基线与 native 编译参数** | 壳 APK：`minSdk = 31`（Android 12）、`targetSdk = 36`（D-4，用户 2026-12-23 拍板；落地待建 Gradle 工程）。Node/libnode：NDK 目标 API **26** 是 native 编译参数，不因 APK minSdk 抬高而重编；API 31+ 向前兼容属平台常规预期，真机运行仍待 R4，不写成已验证 |
| **Node 24 (bionic)** | 基线 **≥24.22.3**（dsh 0.3 硬要求，PRD §4.4-B `node-24-22-3`）；产物线 = T001 自建 libnode |
| **profile `dsh-mobile`** | `dsh-base` + `dsh-web-app` + `bundle-mobile`：关 `otel`/`plugin-manager` 延迟挂载/`tool-terminal` 等无 native 支撑行，插 `android-device`/`android-host`/`guard`；`openBrowser:false`（Android 上平台 opener 必然失败，PRD §4.4-C.1） |
| **webserver** | `host=127.0.0.1`（字面量，通配地址被上游显式拒绝——侦察 §2）、`port=0` 系统分配随机端口；`trustedHosts = ["127.0.0.1:<port>", "[::1]:<port>"]` |
| **前端 dist** | `@dsh-web-frontend` dist 静态行（workspace 包，不进 npm tarball → 每次引擎升级都要重建，侦察 §1 / R-2） |
| **约束** | `node` 每进程只能初始化一次 → 引擎独占 `:engine`，退出即杀进程；壳超时 30s 判定启动失败（FR-ENG-4） |

> **R4 runner 实验边界（2026-12-23，emu17/t17 A 段）**：上表是 M1 目标设计，不代表已实现。为 R4 预研的 `repo/scripts/node-runner.sh` + `repo/spike/tools/r4-runner/` 只是**实验载体**：在当前 x86_64 模拟器 `emulator-5554` 上，用 baseline `libnode.so`（`0cde2414…519c`）+ 临时 `liblogshim.so` 跑通 ARM64 Node 的三档冒烟（版本、N-API addon、合成 loopback HTTP fixture），详见 `spike/evidence/R4-RUNNER/A-runner.md`。它不是 `:engine` 壳、不是生产入口，未跑真实 `dsh.js`，不证明 t9 重链后不再需要 shim；性能、真机和翻译层通用性均不在此结论内。

---

## 5. 引擎热更新边界（AD-7 / PRD §7.1）

| 组件 | 载体 | OTA | 说明 |
|---|---|---|---|
| dsh 本体 + Web 平面 bundle + 前端 dist + 我们的 JS 插件 + 构建期补丁 | `engine.zip`（扁平 npm 树，无符号链接）；**首发版本随 APK `assets` 内嵌出厂**（D-3 A） | ✅（仅 M3 升级链路；首启不下载） | 解压后 ≈60–90MB、zip 约 25–35MB 是 PRD **估值**，真实 `engine.zip` 尚无成品实测；T102-PREP 夹具 zip 511,321 B 不是真实引擎包。dist 仍随整个 `<sha16>` 树同源同版、整树原子切换（`engine/dist-payload-plan.md`） |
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
| profile `dsh-mobile` 组成与 openBrowser 适配 | PRD §4.2 AD-2、§4.4-C |
| webserver 127.0.0.1:0、通配地址拒绝、端口回报 | PRD §5.1；`spike/evidence/S-1-recon-0.3.0-rc.4.md` §2/§3 |
| 签名入口 URL 喂 WebView | PRD §4.3、§4.4-C.3；侦察 §3 |
| 热更新边界（JS OTA / .so 随 APK） | PRD §4.2 AD-7、§7.1 |
| Node ≥24.22.3 与 libnode 产物线（T001） | PRD §4.4-B、§11 M1 |
| D-3/D-4 拍板登记、U-1 待确认与平台/体积边界 | PRD §4.6、§7.1/§7.2、§8 R-10；`docs/decisions/D-3-engine-delivery.md` §7；`docs/M1-readiness.md` §6、§8.3、§8.7 |
