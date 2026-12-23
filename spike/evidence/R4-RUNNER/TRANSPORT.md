# APK 内 WebView ↔ 引擎传输规范（M1 T107 最小落地口径）

> 范围：只回答「APK 里的 WebView 从哪里、用什么 URL 协议取到 DSH 前端及其后端通道」。
> 作者：emu17（t17 B 段）。日期：2026-12-23。
> 状态：**规范草案**。本机没有可运行的 M1 壳层（`:main` / `:engine` 尚未实现）；本文的 WebView/Android 行为来自官方文档，实测证据只到 S-1 探针。文中标 `[待 M1 实测]` 的条目不得当作已通过验收。

## 1. 结论（T107 照此实现）

**唯一生产路径：应用内 `:engine` 服务在设备本机回环 `127.0.0.1` 的动态端口上提供真实 HTTP，`WebView.loadUrl(entryUrl)` 直接加载引擎发来的同源入口 URL。**

1. 前端 `dist/engine/` 随 `engine.zip` 由引擎提供；**不要**塞进 APK assets，也**不要**用 `file:///android_asset/`、`loadDataWithBaseURL`、`shouldInterceptRequest` 整站代理或 `content://` 作为生产传输。
2. `entryUrl` 的 scheme 必须是 `http`，host 必须是字面量 `127.0.0.1`（不是 `localhost`、不是 `10.0.2.2`），port 是引擎每次启动协商出的动态端口。壳层只消费 `EngineManager` 发布的 `{port, protocol, entryUrl}`，**不硬编码端口、不自行拼 token**。
3. 明文只对回环地址开口：使用 Network Security Config，把 `base-config` 设为禁明文，只给 `127.0.0.1` 一条窄豁免；**禁止**照抄 S-1 探针的 `android:usesCleartextTraffic="true"` 全局开关。
4. 生产不需要 `adb reverse`、也不需要模拟器别名 `10.0.2.2`；它们是开发/探测期把「设备上的 WebView」接到「开发机上的服务」的桥。`adb reverse` 是 S-1 在 API 35 上实测走通过 HTTP + WebSocket 101 的路径，但不是产品运行时依赖。
5. WebView 设置按 `docs/SECURITY.md` / PRD：JS 开、DOM storage 开、filesystem/content 访问关；不给前端页面挂 `@JavascriptInterface`；混合内容保持默认拒绝；不覆盖 UA/不启 file URL 跨源。native 桥只走 `dshdroid://` 与 `/android/host/rpc`。

**依据层级**：`[实测-S1]` 来自 `repo/spike/evidence/S-1/webview-smoke/README.md`（API 35 / WebView 124 软件渲染探针）；`[文档]` 为下文脚注的 Android 官方页，取于 2026-12-23；`[规范]` 是本文给 M1 的约束；`[待 M1 实测]` 是文档已说明但本机尚未在真壳层验证的点。

## 2. 三种候选传输对照

| 维度 | A. `file:///android_asset/`（或 assets 拦截） | B. 本机 HTTP `127.0.0.1:<动态端口>`（选定） | C. `content://`（自建 ContentProvider） |
|---|---|---|---|
| 能否读到前端 | 能。WebView 即使 `allowFileAccess=false` 仍能读 `file:///android_asset/` 与 `file:///android_res/`。[文档 1] | 能。真实 HTTP 资源由引擎进程提供。[规范] | 可借助 `allowContentAccess=true` 读取 Provider 暴露的流；但它不是正常 HTTP 源。[文档 1] |
| 明文策略 | 不是 HTTP 明文，不受 cleartext 策略影响；但这是绕开产品模型的另一套模型。[规范] | 受明文策略约束；API 31–36 必须显式 NSC 豁免，API 37 有 localhost 隐式默认但仍显式收敛。[文档 4/5] | 不走 HTTP cleartext；`SECURITY.md`/PRD 要求关闭 content 访问，若为此改为开启是扩大攻击面。[规范] |
| 同源/存储/流式通道 | `file://` 为不透明源；`fetch/XHR` 到 `http://127.0.0.1` 是跨源（`Origin: null`），cookie/localStorage/IndexedDB 不与 HTTP 入口同源；WebSocket/SSE 的 Origin 校验和认证 cookie 都别扭。[规范] | 页面与 API、WebSocket 同为 `http://127.0.0.1:<port>` 同源；入口 URL 自带进程级签名/token，可正常升级 WebSocket、SSE、长轮询。[规范 + 实测-S1：真实 WS 101] | `content://` 不是 HTTP(S) 源，没有正常的 HTTP Origin/Host/端口语义；不能作为 WebSocket/SSE 后端，也不符合 PRD 的 `trustedHosts` 校验模型。[规范] |
| `shouldInterceptRequest` | 官方明确：不会拦截经 `file:///android_asset/` 或 `android_res` 访问的资源；用它把请求改道到引擎，仍绕不开不透明源与流式升级限制。[文档 3] | 不需要拦截。`shouldInterceptRequest` 返回 `null` 让 WebView 正常走网络栈；这才是真实 HTTP、真实 Host/Origin 与升级握手。[规范] | Provider 是另一套 IPC/权限模型，不是 WebView 的网络栈路径，无法承载 DSH 全量 HTTP/WS 协议面。[规范] |
| 与既定架构一致性 | 违反 AD-4（dist 在 `engine.zip` 内由引擎服务）与 PRD「不允许整站 `shouldInterceptRequest` 代理」。[规范] | 完全一致：AD-1 WebView、AD-4 引擎供前端、真实 loopback HTTP+WS。[规范] | 不一致；且 PRD 安全项明确 `allowContentAccess=false`。[规范] |
| 结论 | **仅允许**作为壳层自身极简静态错误页/启动占位（不承载产品前端、不访问引擎 API）；不是生产传输。 | **采用。** | **不采用**，不为它打开 content 访问或导出 Provider。 |

补充：

- `WebViewAssetLoader` 用虚拟 `https://<domain>/` 从 APK 提供 assets，是 Google 推荐的「替代 file:// 加载本地静态资源」方案，不涉及明文豁免；但它是通过请求拦截的静态资源加载器，**不是** DSH 引擎/WebSocket 服务器。PRD 把它列为兼容性兜底，本波不改选型，T107 不实现。[文档 1/2]
- `file://` 下 `allowFileAccessFromFileURLs` / `allowUniversalAccessFromFileURLs` 已被 Android 标为不安全且在 API 30 弃用；不要为了跨源 API 调用去打开它们。[文档 1]

## 3. 明文（cleartext）口径：minSdk 31 的真实含义

### 3.1 规则

- Android 9（API 28）起，`targetSdkVersion >= 28` 的 app 默认禁止明文 HTTP；`android:usesCleartextTraffic` 的默认值随 target 变化，且 **target ≥ 38 时该属性被忽略**。[文档 4/5]
- `usesCleartextTraffic` 对 WebView 的考量只适用于 **target ≥ 26** 的 app；一旦配置了 Network Security Config，该 manifest 属性也被忽略。[文档 4]
- 因此入门门槛由 `targetSdk` + 运行时版本决定，不是 `minSdk 31` 自动决定；但本应用 `minSdk 31` 意味着必须覆盖 API 31–37，**不能只靠 API 37 的新默认**。[规范]
- **Android 17（API 37）新增默认**：若没有为 localhost 定义配置，平台会附一个隐式 localhost 配置，默认允许明文、无 CT、无 pinning、信任锚点继承 base-config。localhost 指字面量 `localhost`、`ip6-localhost`，或 `InetAddress.isLoopback()` 为真的数值地址，如 `127.0.0.1`、`[::1]`。[文档 5] 这是文档结论，**本机尚未对 API 37 的 `dsh_api37` 做黑盒对照实测**；旧 API 31–36 没有这个默认，S-1 探针（API 35）必须显式允许才通了 `10.0.2.2` 和随后 `127.0.0.1`。[实测-S1]
- 因为 API 37 的隐式豁免只覆盖 localhost 且我们不希望多套行为，**T107/Gradle 壳层显式声明「base 禁明文 + 仅 `127.0.0.1` 允许」**。这不依赖 API 37 新默认，也让 31–37 语义一致；其他域名（含 `10.0.2.2`、公网域、`localhost` 名字）均不获豁免。[规范]
- 明文仍只在回环网卡地址上走，不出设备外部网络；但它是明文，不是端到端加密的替代品。保留进程级入口 token、可信 Host/Origin 校验与源 IP 边界，不能因「只绑 127」就取消认证。[规范，见 SECURITY.md]

### 3.2 必抄配置（release 与 debug 同一口径）

`app/src/main/res/xml/network_security_config.xml`（资源名可按工程调整，引用要一致）：

```xml
<?xml version="1.0" encoding="utf-8"?>
<network-security-config>
    <!-- 默认拒绝所有明文：公网、10.0.2.2、以及任何非回环主机 -->
    <base-config cleartextTrafficPermitted="false" />

    <!-- 仅引擎实际绑定的 IPv4 回环字面量；includeSubdomains 对 IP 无意义，显式 false -->
    <domain-config cleartextTrafficPermitted="true">
        <domain includeSubdomains="false">127.0.0.1</domain>
    </domain-config>
</network-security-config>
```

`AndroidManifest.xml` 的 `<application>` 只加资源引用，**不加** `android:usesCleartextTraffic="true"`：

```xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <!-- loopback socket 也需要 INTERNET；:main 与 :engine 按实际进程声明 -->
    <uses-permission android:name="android.permission.INTERNET" />
    <application
        android:networkSecurityConfig="@xml/network_security_config"
        ... >
        ...
    </application>
</manifest>
```

注意：

- 不为 `10.0.2.2`、`localhost`、`::1` 加豁免；如果未来引擎改绑 IPv6，再按 PRD/安全评审单独扩这条规则。[规范]
- 不要用 `debug-overrides` 来放行明文：它只覆盖信任锚点且仅 debuggable 生效，不是明文白名单；不要用 `usesCleartextTraffic` 或 base `true` 图省事。[文档 5]
- `<domain>127.0.0.1</domain>` 是 Nsc 域名匹配的 IP 字面量写法，预期由 WebView 网络栈按请求 host 命中。**`[待 M1 实测]`** 在真壳层（至少 API 31/35/37 各一台或模拟器）确认 XML 可解析、`http://127.0.0.1:<port>/` 能加载、`http://10.0.2.2:<port>/` 与任意公网 `http://` 被拒（典型日志 `Cleartext HTTP traffic to ... not permitted`）。若某 API 版本对 IP 字面量 domain 解析异常，上报评审，不得静默退回全局 true。

## 4. `127.0.0.1`、`localhost`、`10.0.2.2`、`adb reverse`：别混用

| 名称 | 从 WebView 看它指向哪 | 可用范围 | 在本项目中的角色 |
|---|---|---|---|
| `127.0.0.1:<port>` | **设备自身**的回环接口 | 真机与模拟器都一样 | **产品入口 URL 的 host**。`:engine` 在同设备绑定该地址；WebView 同设备访问。 |
| `localhost:<port>` | 通常也解析到设备回环，但是**不同的 URL origin**（host string 不同） | 真机/模拟器 | 不用。PRD 的 `trustedHosts` 只列 `127.0.0.1:<port>` 与 `[::1]:<port>`；若入口写 `localhost`，Host/Origin 校验会拒，且存储与 `127.0.0.1` 不共享。官方 adb reverse 文档用 localhost 作例子，不代表要把产品 URL 改成它。[规范] |
| `10.0.2.2:<port>` | 仅 Android 模拟器提供的**宿主机回环别名**（实际是跑 emulator 的电脑） | 仅模拟器；真机不可用 | 仅 S-1 早期把宿主机 `python -m http.server` 上的 dist 给探针 WebView 看时实测过。不能指向设备内 `:engine`；官方还明确 WebView 不把它当可信安全上下文，许多 Web API 不可用。生产不用。[文档 2 + 实测-S1：01 步骤] |
| `adb reverse tcp:DEVICE_PORT tcp:HOST_PORT` | 在设备回环 `DEVICE_PORT` 监听，把连接反向送到**开发机** `HOST_PORT` | USB 真机（需 adb）或模拟器；开发期 | 把设备 WebView 的 `http://127.0.0.1:8788/` 接到开发机上跑着的 DSH 宿主，让设备上看起来仍是本机回环同源。S-1 的 05–08 步骤用 `adb -s emulator-5554 reverse tcp:8788 tcp:8788` 实测到真实 HTTP 资源与 WS 101。[实测-S1][文档 2] 仅调试/探针：普通用户真机无 adb，且 reverse 连的是宿主上的进程，不是 APK 内 `:engine`。 |

要点：

- `10.0.2.2` 和 `adb reverse` 都是「WebView 在设备上、服务在电脑上」时的开发桥，**二选一都不是产品运行时拓扑**。产品拓扑是 WebView、`:engine` Node 进程、监听 socket 都在手机内；不依赖宿主机或 adb。[规范]
- 开发桥可以验证「Android WebView 真实 HTTP/WS 栈与 DSH 前端的兼容性」，不能替产品验收「同设备 :engine 已带 token 正确启动且 WebView 加载了入口 URL」。
- S-1 的结论要原样保留：探针用 `usesCleartextTraffic=true` 才通了 HTTP；WS 101 为真实观测，但当时宿主构建不完整、4 个必需插件入口未激活，**S-1 主验收未成立**。本文只引用其传输层事实，不把探针当生产证明。

## 5. M1 T107 壳层最小可执行序列

下面只描述传输接入顺序；`EngineManager` 的类名/方法名是契约占位（真实签名以 T103/T107 落地为准），`android.webkit.*` 调用是标准 API。先做这一条，不把 Gradle 工程、原生桥协议、文件选择器、后台保活混进传输首验收。

### 步骤 0：构建期

1. `:main` 与 `:engine` 的 manifest 都带 `INTERNET`；`:main` 的 `<application>` 指向 §3.2 的 NSC；release 不开 `android:debuggable`。
2. `dist/engine/` 进 `engine.zip`（已有契约），**不要**把前端放 `app/src/main/assets/` 当作产品入口。
3. 保留 WebView 默认 `mixedContentMode`（target ≥ Lollipop 默认 `MIXED_CONTENT_NEVER_ALLOW`），不要设 `MIXED_CONTENT_ALWAYS_ALLOW`；S-1 探针为访问 http 页面曾显式改过设置，那不是生产模板。[文档 1/实测-S1]

### 步骤 1：等 `:engine` 就绪，取权威入口

```kotlin
// 占位契约：EngineManager 必须暴露控制通道 listen 事件的同一份数据
// { port: Int, protocol: "http", entryUrl: String }；真实实现见 T103/T107。
val session = engineManager.awaitReady(timeout = 15_000) // 超时只显示壳层静态错误页
val entry = Uri.parse(session.entryUrl)
require(entry.scheme == "http")
require(entry.host == "127.0.0.1") // 字面量，拒绝 localhost / 10.0.2.2
require(entry.port in 1..65535)
require(entry.port == session.port) // 端口来自引擎，不写死
```

- 引擎侧：绑定 `127.0.0.1:0` 取随机空闲端口，`trustedHosts` 只含 `127.0.0.1:<port>` 与 `[::1]:<port>`，生成带一次性签名/token 的 `entryUrl`，只经控制通道交给壳层；token 不落日志、不持久化、不硬编码。这是 PRD/SECURITY.md 的既有要求，T107 只消费结果。[规范]
- 壳层不重写 host 为 `localhost` 或 `10.0.2.2` 之类，不把 token 改放 URL fragment 或自定义 header，不把 `entryUrl` 打日志。URL 原样交给 WebView。

### 步骤 2：WebView 安全设置（UI 线程）

```kotlin
webView.post {
    webView.settings.apply {
        javaScriptEnabled = true       // WebSettings 默认是 false，必须显式开
        domStorageEnabled = true       // 默认 false，前端存储需要
        allowFileAccess = false        // 不读 filesystem；不影响 android_asset，但我们不加载 asset
        allowContentAccess = false     // PRD/SECURITY.md 要求，不加载 content://
        @Suppress("DEPRECATION")
        allowFileAccessFromFileURLs = false
        @Suppress("DEPRECATION")
        allowUniversalAccessFromFileURLs = false
        // 不设置 mixedContentMode = MIXED_CONTENT_ALWAYS_ALLOW
        // 不覆盖 userAgentString；safeBrowsing 默认启用，不关
    }
    webView.webViewClient = object : WebViewClient() {
        // 不拦截资源；真实 HTTP/WS 全部交给 Chromium 网络栈
        override fun shouldInterceptRequest(
            view: WebView,
            request: WebResourceRequest
        ): WebResourceResponse? = null

        // 传输规范只要求入口加载；导航白名单/外部 scheme 权限由 T107 安全设计补全
    }
    // debug 构建才允许：WebView.setWebContentsDebuggingEnabled(true)
    webView.loadUrl(session.entryUrl)
}
```

关键校验：不要 `loadDataWithBaseURL("http://127.0.0.1/...", html, ...)` 用假 base 伪装同源；不要注册 `addJavascriptInterface` 给前端；不要用 Service Worker/资产 shim 绕开 HTTP。前端 native 调用只走既有 `dshdroid://` / `/android/host/rpc`，其鉴权与来源校验由 PRD 安全项定义。

### 步骤 3：运行期验证（开发/CI 探针）

在模拟器上先装 debug 包，保持 `:engine` 在设备内启动，然后：

```powershell
$adb = 'C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe'
& $adb devices -l
# 由 EngineManager 控制通道/受控诊断取得本次 entryUrl 与 port；以下为占位示例，不要写死
# $entry = "http://127.0.0.1:<本次动态端口>/<本次一次性入口>"
# & $adb -s emulator-5554 shell "dumpsys activity top | grep -i webview"   # 仅辅助
& $adb -s emulator-5554 logcat -d | Select-String -Pattern 'chromium|Cleartext|CONSOLE|WebView'
```

- 通过标准：WebView 通过真实 HTTP 取到 `/` 页面（网络面板/Chromium 日志见 `127.0.0.1:<port>` 200）；后续 API 与 WebSocket 都连同一 `origin`，升级返回 101；页面无 `ERR_CLEARTEXT_NOT_PERMITTED`；关掉 adb reverse 仍能工作（证明不是开发桥）。
- 反向对照：临时把入口换成 `http://10.0.2.2:<任意端口>/` 或公网 `http://example.com/`（仅测试包），应被明文策略拦；NSC 解析后 `dumpsys package`/`aapt2 dump xmltree` 可核对不是全局 true。
- 本机已有资源：API 35 `emulator-5554` 与 API 37 `emulator-5556`（`dsh_api37`，现由 webjs3 做 t16 矩阵，尺寸/密度可能被其改动）；使用前先 `adb devices -l` 协调，不 kill 别人进程、不改系统环境。T107 真壳层未落地前，这些只能作为未来 M1 验证环境，不能填成 B 段实测通过。

### 步骤 4：开发期宿主机对照（只用于理解 S-1，不是产品步骤）

S-1 历史命令顺序：宿主 dev 服务只绑 `127.0.0.1:8788` → `adb -s emulator-5554 reverse tcp:8788 tcp:8788` → 探针 WebView 加载 `http://127.0.0.1:8788/<entry>` → 采证 → `adb -s emulator-5554 reverse --remove tcp:8788`。探针早先直接 `http://10.0.2.2:8787/...` 访问宿主静态服务器已验证能拿到 dist（但仅静态、非完整引擎）。S-1 的 WebView 版本/旧壳行为不代表 API 37；不把它的全局明文开关复制进产品。

## 6. 验收清单（B 段给 M1 的 Definition of Done）

| 编号 | 检查 | 状态 |
|---|---|---|
| B-01 | T107 不加载 `file:///android_asset/` 产品前端；引擎经 `engine.zip` 提供 dist | 规范已定，待 M1 实现 |
| B-02 | `entryUrl` 动态端口/token 来自 EngineManager；scheme http、host 127.0.0.1 | 规范已定，待 M1 实现 |
| B-03 | release/debug NSC：base=false，仅 `127.0.0.1` true；无全局 usesCleartextTraffic=true | 规范已定，待 M1 真包核对 |
| B-04 | WebView JS/DOM storage 开；file/content 关；混合内容默认；无前端 JS interface；`shouldInterceptRequest` 返回 null | 规范已定，待 M1 实现 |
| B-05 | API 37 `dsh_api37` 文档所述隐式 localhost 默认、API 35 显式 NSC 行为在真壳层得到实测 | 未做（缺真壳层）；不阻塞规范交付 |
| B-06 | 无 adb reverse 时真机/模拟器均可加载并 WS 101；`10.0.2.2` 明文被拒 | 待 M1/T107 |

## 7. 参考（外部资料均为只读、外网抓取于 2026-12-23）

1. Android Developers — [`WebSettings`](https://developer.android.com/reference/android/webkit/WebSettings.md.txt)（setAllowFileAccess/Asset、setAllowContentAccess、allowFileAccessFromFileURLs、JS/DOM storage 默认、mixed content 默认）；[`WebViewAssetLoader`](https://developer.android.com/reference/androidx/webkit/WebViewAssetLoader.md.txt)（推荐替代 file:// 的静态资源加载）。
2. Android Developers — [Access a local server / adb reverse](https://developer.android.com/develop/ui/views/layout/webapps/access-local-server.md.txt)（adb reverse 用法；模拟器 10.0.2.2 与 WebView secure context 的限制）。
3. Android Developers — [`WebViewClient.shouldInterceptRequest`](https://developer.android.com/reference/android/webkit/WebViewClient.md.txt)（不拦截 `file:///android_asset/`、`android_res`；非通用流式代理）。
4. Android Developers — [`<application>` / usesCleartextTraffic](https://developer.android.com/guide/topics/manifest/application-element.md.txt)（默认值随 target 变化、target 38+ 忽略、WebView target≥26、NSC 优先）。
5. Android Developers — [Network security configuration](https://developer.android.com/privacy-and-security/security-config.md.txt)（目标 API 28+ 默认禁明文、domain-config、debug-overrides 仅信任锚点、**API 37+ localhost 隐式配置与 loopback 判定**）。
6. 项目内：[`docs/ARCHITECTURE.md`](../../../docs/ARCHITECTURE.md)（AD-1/AD-4、:main/:engine、entryUrl 与控制通道）、[`docs/PRD-DSH-WebUI-Android.md`](../../../docs/PRD-DSH-WebUI-Android.md) §4.1/§5.1–5.2/§13.3、[`docs/SECURITY.md`](../../../docs/SECURITY.md)；实测快照 [`S-1 webview-smoke README`](../S-1/webview-smoke/README.md)。
