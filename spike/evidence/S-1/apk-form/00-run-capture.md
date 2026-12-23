# S-1 真实 Host 常驻形式（APK 常驻）— 实测记录

- 日期：2026-12-23 · 设备：emulator-5556（Pixel 6 API 33, arm64 翻译层）· 软渲（非性能基线）
- 产物：`repo/spike/tools/s1-apk-form/`（build.ps1 / run-capture.ps1 / interact.ps1 / cdp.mjs / peek.mjs / Android 工程）
- 证据：本目录（00-run-capture* 为常驻形态主证据，10-* 为交互证据；01–08 属 host 形态，未改动）

## 结论（先说）

**S-1 判定：Go（功能口径）。** 真实 DSH Host（web 构建）常驻跑在模拟器进程内，WebView 打开**真实产品首屏**（非错误边界页），核心交互（侧栏抽屉 + New Session + 会话列表域）走通，console error = 0。

与 host 形态（01–08）相比，常驻形式补上了两块：
1. **引擎常驻**：Host 进程与 APK 同生命周期（`node-runner.sh` in-process fork），不再依赖 adb 拉起；
2. **交互不再崩控制流**：host 形态下点抽屉即崩（`control stream failed: signal is aborted`），常驻形态下抽屉/New Session 点击全程存活，WebSocket 控制流持续收发帧。

## 常驻形态为什么能起来（根因链）

host 形态失败的三层根因，逐层解决（全部实测）：

| 层 | host 形态症状 | 常驻形式根因与修法 |
|---|---|---|
| 1. Node 运行时 | `SyntaxError: Unexpected token 'export'` | Node 24 ESM loader 链需要 `--expose-internals`；`node-runner.sh` 透传该 argv 契约（argv[0]=node, argv[1]=--expose-internals, argv[2..]=业务参数） |
| 2. 内建模块门 | `internal module internal/modules/esm/loader requires --expose-internals` | Android shim `node-addon-require-builtin-android-x64` 按构建变体限制内建 require；web 构建无限制（桌面同款），shim 改为无条件透传 |
| 3. 传输绑定 | `127.0.0.1:18788 refused`（host 形态 adb 隧道） | 常驻形态**不用隧道**：WebView 与引擎同进程同 uid，WebView 直接访问 `http://127.0.0.1:8788`（loopback 无需 cleartext 例外；minSdk 31 下 `usesCleartextTraffic` 也不需要——loopback 明文在 API 31+ 恒允许） |

## 实测数据（run-capture 流程，run37 为完整成功样本）

- APK：491,611,836 字节，BUILD_EXIT=0（build.ps1：aapt2 link → javac → d8 → zipalign → apksigner）
- 引擎启动：`engineReady=True`，`engineUrl=http://127.0.0.1:8788/?token=<32+>`（token 每次启动轮换，`run-as` 读 `files/engine/engine.log` 获取）
- 引擎进程：app 主进程内 fork（`ndk_translation` 翻译层跑真 libnode v24.22.3），RSS 490,020 KB，ETIME 00:41
- WebView 沙箱进程：RSS 173,432 KB
- CDP（webview_devtools_remote_<pid> socket，`adb forward tcp:9222 localabstract:...`）：
  - title="DSH Local Build"（真实产品标题）· readyState=complete · rootChildren=1
  - consoleErrors=0 · exceptions=0 · loadingFailed=0
  - `dsh={hasModuleLoader:true, hasBoot:true, hasBootReady:true, hasTransport:false, hasDesktopBoot:false}` —— Host 注入契约在（`window.__ModuleLoader__`/`__BOOT__`/`__BOOT_READY__`），传输走控制流而非桌面 bridge
  - localStorage keys = `dsh.workspace.view.v5`（真实产品状态）
  - 导航时序：domContentLoaded 1214ms · load 5605ms
  - 资源：/assets/index-C_bn-9UN.js 200 (132,586B) · /assets/index-kOaPdgKf.css 200 · 插件包 200 (1.98MB + 890KB) · /api/session/list 200
  - 首屏文案（真实产品 DOM）："Workspaces / Into the Unknown / Preview / Choose workspace / Standard mode / Choose a workspace to start…"

## 引擎侧未激活条目（5 条，均不阻断 webapp 服务）

| 条目 | 结果 | 原因 |
|---|---|---|
| otel (@deepseek-ai/dsh-otel) | failed import | `ERR_MODULE_NOT_FOUND: Cannot find package '@opentelemetry/otlp-exporter-base'`（web profile 依赖未含 otel exporter，桌面专属依赖） |
| desktop-product-telemetry | failed import | 同上（同一 otel 依赖） |
| session-telemetry-otel | pending | 级联：waiting for service: otel |
| spill-local | failed | `EACCES: permission denied, mkdtemp '/tmp/dsh-spill-XXXXXX'`（应用沙箱内 /tmp 不可写） |
| product-analytics | pending | 级联：waiting for service: productTelemetry |

之后引擎正常打印 `dsh web: http://127.0.0.1:8788/?token=...` 并持续服务。

## 原生模块（模拟器口径，沿用 t17 结论）

- node:sqlite（内建）：可用（SQLite 3.54.1）
- node-pty / sharp（stock）：不可用（无 android-arm64 prebuild，dlopen 缺 glibc 依赖）——本次常驻形态未用到，未重试
- 目录选择：真实系统 photo picker（`com.google.android.photopicker`）被产品"Choose workspace"流程拉起（run37 实测 topResumedActivity）

## 边界

- 软渲，非性能基线；RSS/ETIME 仅功能口径记录
- 未引入新依赖（shim 为构建产物内已有文件改写，d8 打包既有 .so）
- 不覆盖 01–08；未 commit；未动 AVD 配置
- 清理：测后 `am force-stop`、移除 tcp:9222 forward、`wm size/density` 复位
