# S-1-EMU · x86_64 模拟器 WebView 兼容性冒烟（t6）结论件

> **结论状态（2026-12-23）：子集证据已落盘；S-1 核心流程与 D-4 均未判定（Host 阻塞，非 WebView No-Go）。**
> 可在本卡背书的是「WebView 124 的基础运行能力」：HTTP 静态资源加载、JS/CSS 执行、Host 注入后的客户端模块加载、WebSocket 升级、错误边界的窄屏排版均实测工作。
> **不能**背书的是「dsh 官方 Web 前端首屏/核心流程在 WebView 里跑通」：直挂 dist 缺注入（按设计）；官方源码 Host 自构建不完整，产品 UI 没有挂载；因此不能写 S-1 Go，也没有证据判 WebView No-Go。D-4 **不出结论**，单点 124 不做矩阵推断。
>
> **t12 回填（2026-12-23，保留上文为 t6 当时结论）**：用户随后已拍板 **D-4＝APK `minSdk = 31`（Android 12）/`targetSdk = 36`**，产品支持矩阵为 Android 12–16；D-4 不再等待本卡或后续 WebView 矩阵。本卡「D-4 不出结论／不能据此判兼容达标」仍成立——124 单样本仅作基础能力证据，不证明矩阵达标；下方「仍缺 Android 10–16」的取证缺口属兼容矩阵覆盖，不改变已拍板安装下限。S-1 产品首屏仍未判定，由 t17 运行入口/transport → t19 完整 Host + 产品首屏接续。

| 元信息 | 值 |
|---|---|
| 执行人 | webjs3（AgentTeams · dsh-mobile-m2） |
| 任务 / attempt | t6 / `5a5f0eaf-38ef-4a0b-a45e-af040de80652` |
| 实测时间 | 2026-12-23 08:05–08:45（Asia/Shanghai；原始时间戳见各 logcat/CDP JSONL） |
| 仓库基线 | `repo` HEAD `eb0186182c880ae218e55a13100f36bbe2d8bcef`（本卡只在 `spike/tools/s1-webview-host/`、`spike/evidence/S-1/` 落盘，未 commit）；dsh-src HEAD `9e7a0955611d0ce6ad198b8b750cbb90ee1d120b`（已有他人改动，未改源码） |
| 被测前端 | `dsh-src/apps/web/dist`，即 S-1a 的 20 文件 dist；本目录不复制 dist，清单/校验见 [`../../S-1a/`](../../S-1a/) |
| 设备 | `emulator-5554`（仅 -s 此串口；期间出现的 emulator-5556 属其他成员，未操作），`sdk_gphone64_x86_64`，Android 15 / API 35，build `AE3A.240806.043` |
| WebView | `com.google.android.webview` **124.0.6367.219**（versionCode 636771938，minSdk29/targetSdk34，系统启用）；UA `Mozilla/5.0 (Linux; Android 15; sdk_gphone64_x86_64 Build/AE3A.240806.043; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/124.0.6367.219 Mobile Safari/537.36` |
| 图形口径 | 模拟器 headless + SwiftShader/lavapipe 软件渲染（见 EMU-1）；本页所有耗时**不是性能基线、不得用于 S-6** |
| 环境原始记录 | [`environment.txt`](environment.txt)、[`webview-devtools-version.json`](webview-devtools-version.json) |

## 1. 宿主与测试工具（均在 `repo/spike/tools/s1-webview-host/`）

- [`serve.py`](../../../tools/s1-webview-host/serve.py)：只读静态服务，`--root dsh-src/apps/web/dist --bind 0.0.0.0 --port 8787 --log …`，补齐 `.js/.css/.woff2/.map/.webmanifest` 等 MIME，逐请求记录客户端、URL、状态、UA、Referer。
- [`build.ps1`](../../../tools/s1-webview-host/build.ps1) + [`AndroidManifest.xml`](../../../tools/s1-webview-host/AndroidManifest.xml) + [`MainActivity.java`](../../../tools/s1-webview-host/src/com/dsh/s1host/MainActivity.java)：手写最小原生 WebView Activity，`com.dsh.s1host/.MainActivity`，单全窗 WebView，URL 由 `--es url` 传入。`javac`→`d8`→`aapt2 link`→zipalign→apksigner，产物 `build/s1-webview-host.apk`（12,691 B，v2/v3 签名校验通过），`adb -s emulator-5554 install -r -t` 成功。
- **显式启用的设置**：JS=true、DOM storage=true、database=true、file/content access=true、`MIXED_CONTENT_COMPATIBILITY_MODE`、媒体不要求手势、`useWideViewPort=true`、`loadWithOverviewMode=false`、禁用缩放控件、禁止 JS 弹窗/多窗口（`setJavaScriptCanOpenWindowsAutomatically(false)`、`setSupportMultipleWindows(false)`）；默认 UA 不改；`WebView.setWebContentsDebuggingEnabled(true)` 仅用于取实测证据；Console/onPageStarted/onPageFinished/onReceivedError/onReceivedHttpError/onReceivedSslError 写 logcat tag `S1HOST`。
- `AndroidManifest.xml`：`uses-sdk minSdkVersion=26 targetSdkVersion=35`、`INTERNET`、**`android:usesCleartextTraffic="true"`**、`hardwareAccelerated=true`。minSdk26 只是探针取值；**产品 minSdk 已定 31**，见 §2 cleartext 硬约束。Activity 的 `configChanges` 含 `screenSize|density`；因此外部 `wm` 改动不会重建 Activity，本轮每档用 `am force-stop` + 新进程实测（§5）。
- [`cdp.mjs`](../../../tools/s1-webview-host/cdp.mjs)：无依赖 Node DevTools 客户端，`adb forward tcp:9222 localabstract:webview_devtools_remote_<pid>` 后连 WebView 的 `/devtools/page/<id>`；启用 Runtime/Log/Network/Page，记录全部 CDP 事件 JSONL，`Runtime.evaluate` 取视口/溢出/资源/导航/CSS 探针。注意探针属性名 `dsh.hasTransport` 的局限见 §3。
- [`capture-runs.ps1`](../../../tools/s1-webview-host/capture-runs.ps1)：可复跑 native + 320×568/360×640/412×915 四档（每档 force-stop/新进程、重取 pid/socket/target、截图、logcat、wm state，结束复位 wm），最终证据即由它产生；[`summarize-evidence.mjs`](../../../tools/s1-webview-host/summarize-evidence.mjs) 从原始 JSONL/probe 生成 [`cdp-summary.json`](cdp-summary.json)。
- 收尾：两个后台任务已终止，8787/8788 无监听，工具内临时 `dsh-home` 运行态已删（含凭据/token），设备端 `force-stop com.dsh.s1host`、删 `/sdcard/s1-*.png`、移除 reverse/forward，`wm size=1080x2400`、`wm density=420` 已复位。APK 仍安装但未运行，可复跑。

## 2. 服务地址口径、8788 从何而来、cleartext 与 M1 RUNBOOK

| 证据组 | 页面 URL（模拟器 WebView 内） | 宿主侧 | 怎么到设备的 |
|---|---|---|---|
| **01 原始 dist 冒烟**（raw-only，仅 native） | `http://10.0.2.2:8787/index.html` | `serve.py` 监听 `0.0.0.0:8787`，root=`dsh-src/apps/web/dist` | `10.0.2.2` 是 Android 模拟器内置的宿主 loopback 别名，标准 HTTP 明文直连；无引擎、无注入 |
| **05–08 官方源码 Host 实测**（native + 三档窄屏） | `http://127.0.0.1:8788/`（根路径，自动找入口） | 用 dsh-src 自构建的 CLI/Host：`DSH_HOME=<工具目录>/dsh-home`，`node dsh-src/apps/cli/lib/bin.js --profile web --no-open --host 127.0.0.1 --port 8788`，stdout 打印带一次性 `token` 的本地 URL（token 不落仓）；Host 只监听 **127.0.0.1:8788**，按官方 web 入口注入 `__ModuleLoader__`/boot/plugins | **`adb -s emulator-5554 reverse tcp:8788 tcp:8788`**：方向是「设备 localhost:8788 → 宿主 localhost:8788」的隧道，不是把模拟器端口转发到别处。于是 WebView 地址保持 `http://127.0.0.1:8788/` 同源 loopback，不碰 10.0.2.2:8788。CDP `ws://127.0.0.1:8788/api/remote.mux` 也因此可达 |

> 为什么官方 Host 不直接用 `10.0.2.2:8788`：它只绑定宿主 loopback，且 web 入口的来源/鉴权按 `127.0.0.1` URL 口径；`adb reverse` 让设备端的 `127.0.0.1:8788` 直达该监听而不改变 Host/Origin 口径。8788 不是另一个静态服务器，也不是端口反向代理改写；它是真实 Node Host（含 webserver + 客户端插件资产服务 + WebSocket 网关）。Host 启动日志见 [`official-host-startup-excerpt.txt`](official-host-startup-excerpt.txt) 与 05–08 CDP/probe。

**cleartext / minSdk31 硬约束（T104/T107 输入，M1 不要照抄翻车）**

- Android 9（API 28）起 `usesCleartextTraffic` 默认 **false**；产品 minSdk 已定 **31**，所以任何 `http://` 明文默认都会被拦。本卡 01 与 05–08 能走 HTTP，**明确依赖探针 Manifest 的 `android:usesCleartextTraffic="true"`**（targetSdk35 在 API35 上实测生效）；`MIXED_CONTENT_COMPATIBILITY_MODE` 只影响 HTTPS 页里混入 HTTP 子资源，不能让纯 HTTP 页绕过 cleartext 策略，主因是 `usesCleartextTraffic`。本卡页面是纯 HTTP，无 HTTPS、无自签证书、无 networkSecurityConfig。
- 同时 `hardwareAccelerated=true`，但本机实际 GPU 是 SwiftShader/lavapipe 软件渲染，只证明功能不证明硬件 GPU 性能。
- **M1 做法建议**：不要把全局 `usesCleartextTraffic=true` 带进发布包。调试/模拟器阶段若必须 HTTP loopback，用 debug-only Manifest 覆盖或 `networkSecurityConfig` 仅对 `127.0.0.1`/`10.0.2.2` 放行；正式壳应把资源收敛到本地可信来源（如 HTTPS + 本地证书/受控 Scheme）或对内嵌引擎的 loopback 连接采用受控明文白名单，并在 minSdk31 真机/模拟器验证默认策略。另：`10.0.2.2` 仅模拟器别名，真机不存在，真机开发用 `adb reverse` 或壳内本地服务；正式离线产品需自带本地引擎/资源，不能依赖宿主 PC 服务。
- **复跑命令要点**：见 `serve.py`、`capture-runs.ps1` 文件头/参数；官方 Host 需先有完整可用的 dsh-src 构建产物（当前自构建不完整，见 §4，仅换地址不解决问题）。每轮结束恢复 `adb shell wm size reset` / `wm density reset`、移除 reverse/forward。

## 3. `dsh.hasTransport:false`、`4 required entries did not activate` 与 M1 服务输入

**先定性：这些是 Host/注入侧现象，不是 WebView 兼容性失败，也不能拿来判 React/前端目标不支持。**

1. **01 raw dist**：直接把 `dist/index.html` 静态挂到 HTTP，页面 title `DSH Local Build`、`readyState=complete`、`rootChildren=1`（详见 [`01-raw-index-probe.json`](01-raw-index-probe.json)），但没有 Host 注入的引导。探针 `dsh={hasModuleLoader:false,hasBoot:false,hasBootReady:false,hasTransport:false,hasDesktopBoot:false}`；控制台唯一根因 `Error: web boot: window.__ModuleLoader__ bootstrap facade is missing`（源 `assets/index-C_bn-9UN.js:84`，logcat 原样见 [`01-raw-index-logcat.txt`](01-raw-index-logcat.txt)）。页面被 React 错误边界捕获并**实际画出** `HARNESS / Failed to load plugins / web boot: window.__ModuleLoader__ bootstrap facade is missing`（[`01-raw-index.png`](01-raw-index.png)）。这是「静态直挂缺 facade」的**预期失败**，证明 JS 包能解析执行、错误边界能渲染，不代表官方前端能在裸静态下独立启动；它没有进入产品首屏。
2. **05–08 官方源码 Host**：HTML 由 Host 注入，探针 `dsh={hasModuleLoader:true,hasBoot:true,hasBootReady:true,hasTransport:false,hasDesktopBoot:false}`。即客户端 boot 引导确实被 WebView 加载并执行，客户端插件资产也批量通过 HTTP 取回。真实 transport 也建立了：CDP 观察到 `Network.webSocketCreated ws://127.0.0.1:8788/api/remote.mux`、`webSocketHandshakeResponseReceived status=101`，05–08 四档分别收到 16/16/10/16 个 WS 帧（含 gateway 返回的 `gateway/service-unavailable`、`gateway/internal … Failed to fetch` 及少量基线/item 帧）。
   - **`hasTransport:false` 只说明探针猜测的全局 `window.__DSH_TRANSPORT__` 不存在，不能推断页面没有连接**；官方 Host 下 WebSocket 实际已 101。后续应改名/删除这个歧义字段，改以 CDP Network 的 WebSocket 事件为 transport 证据。01 裸静态则确实无任何 transport，false 与预期一致。
   - Host stderr 启动告警：**24 entries did not activate**；WebView console 的致命错误为 `Error: web boot: 4 required entries did not activate`。四个 required 未激活项与等待服务（原样摘录）：`@deepseek-ai/dsh-client-ui-session`（required，等 `sessions`）、`@deepseek-ai/dsh-client-ui-sidebar`（required，等 `uiWorkspace`）、`@deepseek-ai/dsh-client-ui-chat`（required，等 `sessions, uiWorkspace, uiSession, uiConversation, sidebarRight`），另有 `@deepseek-ai/dsh-client-ui-open-in-app` 等一长列 pending，等待 `sessions / uiWorkspace / uiSession / uiSession.sessionStatus / uiConversation / sidebarRight / sidebarRightTabs / inputTriggers`。完整 2,000 字符错误页文本见 [`05-official-host-partial-native-probe.json`](05-official-host-partial-native-probe.json) `.rootInnerText` 与 [`official-host-startup-excerpt.txt`](official-host-startup-excerpt.txt)。
   - 原因是**本次自构建 Host 的依赖/服务图不完整**（CLI/lib 构建后多个第三方/原生 provider 依赖无法解析，Host 只带起一部分插件；同时可见 `dynamicCordisRunner/syncInspectManifest`、`dynamicCordisRunner/inventory` 客户端调用 `Failed to fetch`）。不是 WebView 缺 API、不是 JS 语法/引擎崩溃（`Runtime.exceptionThrown=0`，无未捕获异常），不是前端兼容性结论。官方已安装的完整运行态属用户自己的桌面 GUI，未接管/未复用其登录态。
   - **给 T104/T107 的输入**：M1 壳层/引擎侧必须提供完整 Host 服务图与可用传输，使客户端 boot 所需服务就绪（观测到的阻塞名单：`sessions`、`uiWorkspace`、`sidebarRight`、`sidebarRightTabs`、`uiSession`、`uiSession.sessionStatus`、`uiConversation`、`inputTriggers`，以及 required 的 `ui-session/ui-sidebar/ui-chat` 激活）。这些是 DSH 客户端插件体系的服务名；M1 的 native 壳不能「只把 dist 放进 WebView」，也不能靠手写 mock 把 required 插件骗成完整产品；需把完整 Host 运行时（含 engine、web gateway、插件资产图）接通到 WebView，再复测产品流程图。若某服务预期由壳内引擎以 arm64 Node 注入，应以官方 Host 插件契约逐项对照并留证，本卡只给实测 pending 服务清单，不把它冒充壳层 API 设计。

## 4. 静态冒烟实测：资源、console、失败分类

原始数据：[`static-host-curl.txt`](static-host-curl.txt)（宿主侧 curl 20/20 全 200，MIME 正确；在 WebView 前取证）、[`static-requests.log`](static-requests.log)（Python 服务端逐请求，含 curl 与 WebView UA，**status404=0**）、各档 `-cdp-events.jsonl` / `-probe.json` / `-logcat.txt`、汇总 [`cdp-summary.json`](cdp-summary.json)。

| 组 | viewport CSS（dpr） | HTTP 实测（CDP responseReceived） | loadingFailed | console.error 次数 / 根因 | 截图首屏 |
|---|---|---|---|---|---|
| 01 raw dist | 412×915（2.625） | 200×4：index.html、index-C_bn-9UN.js、index-kOaPdgKf.css、favicon.svg（CDP 3 子资源传输 468,117 B；字体未请求不适用） | 0 | 2 次同根因（CDP 事件重复发出，logcat 见 `CONSOLE level=ERROR`）：`web boot: window.__ModuleLoader__ bootstrap facade is missing` | `HARNESS / Failed to load plugins / …` 错误边界，实际渲染 |
| 05 official-source native | 412×915（2.625） | 200×52：js10、css1、html1、json38、svg2；无 4xx/5xx；资源条目 36、transfer 486,737 B（部分缓存） | 7，全部 `net::ERR_ABORTED canceled=True`，非取消=0 | 3 次：2× `web boot: 4 required entries did not activate`；1× `[cordis-client-runner] syncing inspect providers failed: … dynamicCordisRunner/syncInspectManifest failed: Failed to fetch` | `HARNESS / Failed to load plugins / web boot: 4 required entries did not activate …` 错误边界，实际渲染 |
| 06 official 320×568 d160 | 320×568（1） | 200×53：js10、css1、html1、json39、svg2 | 6，全部 canceled `net::ERR_ABORTED`，非取消=0 | 3 次：2× required；1× syncInspectManifest Failed to fetch（同 05） | 同错误边界，320 宽排版 |
| 07 official 360×640 d160 | 360×640（1） | 200×42：js10、css1、html1、json28、svg2 | 2，全部 canceled，非取消=0 | 2 次均为 required 根因 | 同错误边界，360 宽排版 |
| 08 official 412×915 d160 | 412×915（1） | 200×43：js10、css1、html1、json29、svg2 | 13，全部 canceled，非取消=0 | 4 次：2× required；1× `[cordis-client-runner] syncing …`；1× `[ui-cordis] reading the Cordis inventory failed: … inventory failed: Failed to fetch` | 同错误边界，412 宽排版 |

- **资源 404：两组均无。** WebView/server 端 01 仅请求 index/css/js/favicon；05–08 请求 10 个 JS、1 CSS、HTML、favicon 等、38 左右 JSON 插件清单/资产，全 200。没有 `onReceivedHttpError`/`onReceivedError`/`onReceivedSslError` 的 S1HOST logcat 命中。
- **但「无 console error」不成立**：01 是缺注入的预期错误；05–08 是 Host 不完整引起的四项 required 未激活 + inspect/inventory fetch 失败。它们**不是** WebView 兼容性错误，但也**不能写成 console 干净/核心流程通过**。错误边界本身是 React 渲染到 WebView 的正面信号，不等于产品首屏。
- loadingFailed 全为 `net::ERR_ABORTED / canceled=True`，是部分 boot 失败后取消的 `/api/*` 请求等（如 cuaAccess、pluginInventory、settings/describe、dynamicCordisRunner、remoteConnection 等；CDP 对部分未知/已被取消条目不暴露 URL）。不是网络不可达、不是 404，也非稳定净清单；每档取消数 7/6/2/13 波动来自竞态和页面尝试，不作为后端正确性证明。
- 截图：[`01-raw-index.png`](01-raw-index.png) 41993 B（1080×2400）；[`05-official-host-partial-native.png`](05-official-host-partial-native.png) 545343 B（1080×2400）；[`06-…png`](06-official-host-partial-320x568-d160.png) 57262 B（320×568）；[`07-…png`](07-official-host-partial-360x640-d160.png) 71036 B（360×640）；[`08-…png`](08-official-host-partial-412x915-d160.png) 111288 B（412×915）。全部为 `adb shell screencap -p` + `adb pull` 真机像素，未用 DevTools viewport 模拟代替 wm。

## 5. CSS 能力探测：错误方法作废、修正方法与实测值

**结论先行：前一版 `supportsHas/supportsNesting=false` 是探针写法错误，已修正并重采全部 01/05–08；最终落盘 probe 中不再有错误值。** 正确写法下 Chromium 124 的 `:has()`、嵌套、container query 等均为 supported，且实际渲染对照通过。该探测只是探索性兼容记录，不替代 PRD 依赖矩阵，也不据单个 false 判产品失败。

**错误方法（已作废，仅留作教训）**：旧 `cdp.mjs` 写了 `CSS.supports('selector(:has(a))', 'a')` 和 `CSS.supports('selector(&)', 'a')`。`CSS.supports(property, value)` 两参重载把第一个字符串当属性/条件名、第二个当值；`selector()` 条件只接受**一个**选择器参数，多传一个值参数格式非法 → 返回 false。这会把已支持的能力误判为不支持，**比漏报更危险**（会导致错误降级/无谓改上游），不应进规范或 D-4。

**最终 `cdp.mjs:99–139` 的实际表达式（原文）**：

```js
// 方法 A：CSS.supports 直测；最终落盘 cdp.mjs:99 注释与下方取值
CSS.supports('corner-shape', 'round')
CSS.supports('text-autospace', 'normal')
CSS.supports('selector(&)')
CSS.supports('selector(& .child)')
CSS.supports('selector(:has(*))')
CSS.supports('selector(:has(> img))')
CSS.supports('container-type', 'inline-size')
CSS.supports('grid-template-columns', 'subgrid')
CSS.supports('height', '100dvh')
CSS.supports('height', '100svh')
CSS.supports('backdrop-filter', 'blur(1px)')
CSS.supports('color', 'color-mix(in srgb, red 50%, blue)')
CSS.supports('anchor-name', '--a')
```

```js
// 方法 B：注入真实样式表 + 临时 DOM，交给 Chromium 解析规则、布局，再读 computed style；返回前移除节点/样式
const style = document.createElement('style');
style.textContent = [
  '#' + tag + '-has:has(> .' + tag + '-child) { outline-style: solid; outline-width: 1px; }',
  '#' + tag + '-has:has(> .' + tag + '-absent) { outline-color: rgb(255, 0, 0); }',
  '#' + tag + '-nest { color: rgb(1, 2, 3); & .' + tag + '-nest-child { color: rgb(4, 5, 6); } }',
  '#' + tag + '-match { container-type: inline-size; width: 200px; }',
  '#' + tag + '-match .' + tag + '-cq-child { color: rgb(7, 8, 9); }',
  '@container (min-width: 150px) { #' + tag + '-match .' + tag + '-cq-child { color: rgb(10, 20, 30); } }',
].join('\n');
// DOM: <div id=…-has><span class=…-child></span></div>、nest 父/子、match(width200)>cq-child
// 读取：getComputedStyle(has).outlineStyle/outlineColor；nestChild.color；cqChild.color
```

**实测（最终所有档一致）：**

| 能力 | CSS.supports（方法 A） | 实际渲染 computed（方法 B） | 解读 |
|---|---|---|---|
| `:has()` | `supportsHas=true`（`selector(:has(*))`）；`supportsHasChild=true`（`selector(:has(> img))`） | `hasPositiveOutlineStyle="solid"`、`hasMatched=true`；无效选择器 `:has(> .absent)` 的红色 outline-color 未应用（实得 `rgb(15, 17, 21)`，`hasNegativeNotApplied=true`） | 正向匹配且负向不误匹配；不支持说法来自旧探针错误 |
| CSS 嵌套 | `supportsNesting=true`（`&`）；`supportsNestingDescendant=true`（`& .child`） | 子色计算值 `rgb(4, 5, 6)`、`nestingApplied=true`（父色另设 rgb(1,2,3) 未串） | 嵌套样式真实生效 |
| Container queries（基础 `@container`） | `supportsContainerQueries=true`（`container-type:inline-size`） | 200px 容器内子默认 `rgb(7,8,9)`，@container(min-width:150px) 后实际 `rgb(10, 20, 30)`、`containerQueryApplied=true` | 支持并实际匹配；`cqi/cqv` 等单位与实际 PRD 依赖另见 t16 矩阵 |
| Subgrid / dvh / svh / backdrop-filter / color-mix | 全 `true` | 未逐一做方法 B（仅布局环境确认） | 探索值，PRD 是否依赖另核 |
| `corner-shape` | `false` | 未做 | Chromium124 实际可能没有此新特性；只记版本差异，不推产品失败 |
| `text-autospace` | `false`（探针字段 `supportsAutospace`） | 未做 | 与 :has/嵌套误报性质不同，可能确为 Chromium124 未支持的新特性；是否影响产品必须看 PRD 真实依赖与降级策略，本卡不据此判失败 |
| `anchor-name` | `supportsAnchorPositioning=false` | 未做 | 同上 |
| 其他探针字段 | `hasModuleLoader/hasBoot/hasBootReady` 见 §3；`localStorage` 可访问 | — | `hasTransport` 字段有歧义，以 WebSocket CDP 为准 |

最终证据：01/05/06/07/08 各自 `-probe.json` 的 `.css`、`.cssRendered`，及 `cdp-summary.json` 对应节；`capture-runs-console.txt` 记录两轮（首轮中括号转义 bug 致 probe undefined，已修为 `join('\\n')` 后重跑全部有值；首轮输出被最终轮覆盖，不作证据）。修正后的结论：**Chromium124 支持 `:has()` 与嵌套、@container，方法 A/B 互相印证；只有旧探针误报，不是 WebView124 真不支持，更不是前端需降级的证据。** D-4 后续由 t16 两版本矩阵继续。

## 6. 窄屏三档实测（真实 `wm size` + `wm density`，每档新进程）

**方法**：`adb -s emulator-5554 shell wm size <WxH>` + `wm density 160`，每档 `am force-stop com.dsh.s1host` → 新进程 Activity 加载官方 Host URL → 重取 pid/reverse?（仅 forward WebView CDP）→ 采探针/截图/logcat，原始 wm 输出保存在各档 `-wm-state.txt`。density160 使 dpr=1，CSS px 与物理 px 一一对应，故 320/360/412 宽即 320dp/360dp/412dp 口径。默认 native 为 1080×2400@420dpi，CSS viewport 实为 412×915、dpr2.625。

| 组别（证据前缀） | 设备实际 wm 覆盖 | 探针 `innerWidth×innerHeight`、dpr、screen | `docScrollWidth / bodyScrollWidth / innerWidth` | `horizontalOverflow.overflowElements` | 溢出/遮挡目视结论（仅当前渲染的错误边界） |
|---|---|---|---|---|---|
| 01 raw native | Physical 1080×2400 / 420（无 override） | 412×915，2.625，412×915 | 412 / 412 / 412 | `[]` | 居中 HARNESS 标题+左对齐错误文本正常换行，无横向溢出；不是产品 UI |
| 05 official native | 同上 | 412×915，2.625，412×915 | 412 / 412 / 412 | `[]` | 错误列表正常换行，底部内容超出屏幕靠自然纵向滚动（可滚），无横向截断；非产品 UI |
| **06 official 320×568** | Override size 320×568 / density160 | **320×568，1，320×568** | 320 / 320 / 320 | `[]` | 长包名/`required` 文本在 320 宽内折行，没有超出右缘；标题完整；错误列表纵向延伸，底部裁剪来自可滚页面视口，不是横向溢出 |
| **07 official 360×640** | Override 360×640 / density160 | **360×640，1，360×640** | 360 / 360 / 360 | `[]` | 同错误边界在 360 宽正常折行/滚动，无横向溢出、无重叠遮挡 |
| **08 official 412×915** | Override 412×915 / density160 | **412×915，1，412×915** | 412 / 412 / 412 | `[]` | 同错误边界在 412 宽正常排版，底部仅列表继续可滚，无横向溢出 |

- **可核查指标**：以上 `innerWidth/innerHeight/dpr/screenW/screenH`、`horizontalOverflow` 均为 `cdp.mjs` 在该档 WebView 页面 runtime 的 `Runtime.evaluate` 实值，见各 `-probe.json`；PNG 物理尺寸与 wm 设定一致（320×568、360×640、412×915；native 1080×2400）。
- **方法学纠偏**：最初在 Activity 存活时热切 `wm` 得到过不一致视口（320×568 屏幕却报告 inner 167×298；切 412×915 后 inner 仍 360×640），原因与 `configChanges` 不重建/WebView 旧布局有关；这些早期截图/probe 已全部删除、**不进入最终证据**。最终只采用 `capture-runs.ps1` 每档 force-stop+新进程并核对 `innerWidth==设定宽、dpr==1` 的 06–08。M1 RUNBOOK 同样应实读 WebView 视口核对，不可只看 wm 或截图尺寸。
- **触控目标 ≥44dp：无法判定**。当前只渲染纯文本错误边界，无按钮/链接等可测交互控件；产品会话列表、输入栏、侧栏、设置等未挂载，不能声称达标，也不能声称不达标。需完整 Host 后补测交互元素 bounding rect 与触控可用性。

**耗时实测（ms，navigation timing，仅记录不计性能基线）**：

| 组 | domContentLoadedEventEnd | loadEventEnd | 备注 |
|---|---|---|---|
| 01 raw native（最终重采） | 81 | 83 | 4 个静态资源；缺注入即停；最终轮命中缓存故远快于首轮 1519/1521，正说明这些数字不是基线 |
| 05 official native | 1859 | 3622 | 自构建 Host 部分 boot，有 cancelled 请求与 plugin 资产 |
| 06 official 320×568 | 1446 | 3855 | 同上 |
| 07 official 360×640 | 1917 | 3525 | 同上 |
| 08 official 412×915 | 2352 | 3804 | 同上 |

以上为软件渲染模拟器、冷/暖缓存不一、且 boot 失败后仍有取消/重试竞态的单次值；**不是性能基线，不得用于 S-6 或 UI 性能结论**。

## 7. 核心流程子集与 S-1 验收项逐条对照

| S-1 手册要求 / 通过项 | 本卡实测 | 判定与原因 |
|---|---|---|
| 问题：官方 Web 前端在 Android WebView 跑起来？ | WebView124 能执行 dist JS/CSS、承载官方注入 boot 与错误边界、WS 可连；但未到产品首页/会话 UI | **未判定（Host 阻塞）**；不写 Go，无证据写 WebView No-Go |
| Go 条件：核心流程可渲染、无致命 console 错误 | 核心流程未渲染；console 有致命 boot error（Host 服务缺失） | **未满足本轮 Go 条件**；归因 Host，不是引擎语法/兼容 |
| 步骤1 静态冒烟：首页截图 + console + 404 | 01/05–08 截图+CDP/logcat+server log 齐全；资源无 404；有 console error 记录并定性 | 证据交付完成；首屏为错误边界，非产品首页 |
| 步骤2 登录态 mock → 会话列表 → 发消息(mock SSE) → 设置页 → 皮肤市场 | **未执行产品 UI 流程**：裸 dist 缺注入不能跑；官方源码 Host 在 boot 阶段停于 required 未激活，UI 没挂。未伪造 mock 成功 | 不适用离线完成；需完整 Host + T104/T107 注入/引擎后复测，当前不能判通过 |
| 步骤3 窄屏 360dp：无横向溢出、触控≥44dp | 320/360/412 dp 实改，错误边界文本无横向溢出且可正常折行；产品控件不存在无法量触控 | 溢出仅对错误边界 Go；**产品窄屏/触控未判定**；三档均保留 screenshot/probe |
| 步骤4 Chromium 门槛矩阵 → D-4 minSdk | 只测 WebView **124.0.6367.219** 一个版本；属 x86_64 API35 软件渲染模拟器 | **D-4 不判定、不据此下任何 minSdk 结论**。把 124 作为样本一；见 §8 所需版本 |
| 步骤5 动态客户端插件注入路径（T403 摸底） | 观察到 Host 注入后 `__ModuleLoader__` 等存在，浏览器实际取回/执行 10 个 JS 与大量 json 客户端资产；但未完整激活，未验证单个 clientBundle/index-inject 只读区块渲染 | 仅「静态 boot 资产注入被加载」的早期正面信号；**完整动态插件路径未通过**，保留 T403 风险，需完整 Host 后补 |
| 手册「首页+会话列表+发消息渲染正常、console 无未处理异常」 | 未到首页/列表/消息；有受控 boot 错误但非未捕获异常计数 `Runtime.exceptionThrown=0` | 未通过/未覆盖（不可把异常为0解读为产品无错） |
| 手册「360dp 窄屏无溢出且触控达标」 | 仅错误边界无溢出 | 未满足完整项 |
| 手册「Chromium 最低可用版本记录 → D-4」 | 单点 124 | 未满足 |
| 手册「动态插件注入走通或记 T403 风险」 | 部分加载，未走通 | 记 T403 风险 |
| 手册失败处理：是否需改上游构建目标/降级？ | 没有证据显示 React19/新 CSS 语法在 WebView124 不可用；实际 :has/嵌套已印证支持；阻塞在 Host 完整性 | **暂不触发 No-Go**；补齐完整 Host 再判，若仍触 WebView API 缺失再按失败处理流程记上游 |

**无需引擎后端的离线子集边界**：dist 是纯静态壳+客户端插件，设计上依赖 Host 注入与远程服务，裸静态只能到 boot 错误边界；官方源码 Host 的未完成运行时也没有可绕开的离线登录/会话 mock。因此本卡没有把设置页或皮肤市场等需要客户端服务/远端数据的面板伪测为通过；全部标未覆盖。t5 的 arm64 翻译层真 Node（v24.22.3）可作后续完整引擎/Host 接通路径（t13 已开），不在本卡范围。

## 8. Chromium 矩阵：本卡只有 124 一个采样点

| 样本 | 版本/环境 | 本卡状态 | 说明 |
|---|---|---|---|
| Google Android System WebView（x86_64 API35 模拟器） | **124.0.6367.219**，V8 12.4.254.16，Protocol 1.3 | **已采**：基础加载/JS/注入/WS/错误边界三档 | 只作一个版本样本；软件渲染、非真机，不代表硬件/OEM WebView |
| Android System WebView 120-ish（矩阵低端锚点） | 120.x 系 | **缺样本** | 手册门槛最低候选；需真机或带对应 WebView 的镜像/可更新版本（可 sideload 官方 WebView APK 的测试设备）；须实测 `:has/@container/嵌套/color-mix` 等真实依赖 |
| Android System WebView 130-ish（中间锚点） | 130.x 系 | **缺样本** | 定位回归区间与降级首个崩点 |
| 最新 stable（随发布滚动） | 发版时当前稳定版，需记录确切版本号/date | **缺样本** | 不能用 124 或 API37 的 149 替代「当前 latest stable」标签，测试时取实际 |
| 若 t16 后续补测 | API37 模拟器 WebView 149.0.7827.5 | 本 t6 未测；见 t16 新证据目录 | 仍是模拟器/软件渲染样本，不等于真机；D-4 的 API31–34/36 等中间系统仍缺，矩阵如实注明，不得写成已覆盖 |

- 仍缺（t6 当时清单）：Android 10–16 真机（尤其 OEM 自带/可更新 WebView）、API31 baseline 对应实际 WebView版本、低端 GPU 与触控实测、硬件加速性能；以及 Chromium 120/130/最新 stable 的指定样本。**t12 口径**：D-4 已由用户另行拍板 API31（不经本卡），兼容矩阵聚焦 Android 12–16（API 31–36）；仍缺的样本如实保留，不写成已覆盖，也不把 Android 10/11 列为发布门槛。

## 9. 文件索引（本目录）

- 环境/汇总：[`README.md`](README.md)、[`environment.txt`](environment.txt)、[`webview-devtools-version.json`](webview-devtools-version.json)、[`cdp-summary.json`](cdp-summary.json)、[`capture-runs-console.txt`](capture-runs-console.txt)、[`official-host-startup-excerpt.txt`](official-host-startup-excerpt.txt)（由落盘 probe/CDP 摘录，终端原始整段未单存）、[`host-index.html`](host-index.html)（官方 Host 注入后的 HTML 取证快照）、[`static-host-curl.txt`](static-host-curl.txt)、[`static-requests.log`](static-requests.log)、[`narrow-official-wm-settings.txt`](narrow-official-wm-settings.txt)。
- `01-raw-index*`：裸静态 native；`05-official-host-partial-native*`；`06-official-host-partial-320x568-d160*`；`07-official-host-partial-360x640-d160*`；`08-official-host-partial-412x915-d160*`。每组含 `.png`、`-probe.json`、`-cdp-events.jsonl`、`-logcat.txt`、`-target.json`，官方组另有 `-wm-state.txt`。`*` 不代表省略号文件，实际文件名以目录列表为准（例：`05-official-host-partial-native-probe.json`）。
- 工具源码与构建物：[`../../../tools/s1-webview-host/`](../../../tools/s1-webview-host/)（未 commit；仅本卡新增；未改 engine/、js/ 或 dsh-src）。本 README 与 webview-matrix 分开，t16 不得覆盖 01–08。

**最终一句话**：WebView124 的基础兼容性冒烟有真实正面测值，CSS 误探针已纠偏；但完整官方前端的首屏/核心流程在本轮因 Host 构建不完整而**未判定**，S-1 不能判 Go，D-4 不能定 minSdk，也不能把这些 Host 侧错误误记为 WebView/React 不兼容。
