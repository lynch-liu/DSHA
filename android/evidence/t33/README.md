# t33 证据索引：WebView CSP 适配（plugin bundle 加载 + capability/list 14 工具复跑 + WebView 版本登记）

设备：d25353bb（OnePlus 7T Pro，API31/arm64）。APK：shell-complete.apk 213,161,017 B，payload sha256 627d9a2f640ee94e。

## ① 根因与修复（壳层 CSP 注入）

- 根因（t32 补跑 BLOCKED）：WebView 默认 CSP 拦截 plugin bundle 多源 URL——引擎响应头 csp=null、SPA 静态 index 无 CSP meta，拦截发生在 WebView 侧（shouldInterceptRequest 之前 Chromium 默认策略对无 meta 文档按 null CSP 处理时，插件 bundle 的多源 script 加载被拒）。
- 修复（`repo/android/src/com/dsh/shell/MainActivity.kt:89-180`）：WebViewClient.shouldInterceptRequest 拦主文档请求，壳层自取引擎响应体，在 `</head>` 前注入 permissive CSP meta：
  `default-src 'self' http://127.0.0.1:* http://localhost:* 'unsafe-inline' 'unsafe-eval'; script-src …; connect-src … ws://127.0.0.1:* ws://localhost:*`
  回造响应同时把 CSP 头写进响应头。口径：dev/local 构建（loopback 多源放行），非生产策略。
- 设备日志实锤（logcat）：
  - `ShellActivity: CSP intercept: main-frame http://127.0.0.1:42035/?token=…`（06:26:34.356 / 06:32:14.011）
  - `ShellActivity: CSP meta injected into main document (44344 B)`（06:26:34.783 / 06:32:14.149）
  - 一次 `CSP intercept: no </head> marker`（06:31:57，自取 body 截断的中间态，warning 后重试成功）。

## ② CDP 确认 plugin bundle 加载

- 通道：`adb forward tcp:9222 localabstract:webview_devtools_remote_<pid>` → `/json/list` 取 page target → WebSocket `Runtime.evaluate`。
- 实测（`cdp-page-state.txt`，页面 readyState=complete、title="DSH 本地构建"）：
  - document.scripts 2 个主源（plugins/??@deepseek-ai/dsh-client-modules/client.js + assets/index-C_bn-9UN.js）；
  - performance.getEntries() 60+ 条 plugin bundle 全部 `http://127.0.0.1:42035/plugins/??@deepseek-ai/…` 同源加载成功，含 **dsh-device-hub/client.js**（设备能力桥 bundle）、dsh-client-connection、dsh-api-session-controller 等；
  - 后续 react 子 bundle（client.react.js / react-dom.js / rolldown-runtime.js 等 6 条）与 api/* JSON 请求（settings/describe、models/catalog、session/list、deviceHub/reportBrowserDetails 等）全部完成；
  - **无 CSP 拦截/Refused 记录**。

## ③ capability/list 14 工具注册冒烟复跑（设备侧）

- logcat（`capability-list.txt`）：
  - `CapabilityHub: bridge <- {"jsonrpc":"2.0","id":1,"method":"capability/list"}`（06:26:33.777）
  - `CapabilityHub: bridge -> {…"tools":[file_read, file_list, file_write, screen_read, screen_tap, device_status, setting_get, notification_list, notification_dismiss, notification_reply, app_list, app_launch, contacts_search, clipboard_get]…}`（14 工具全字段）
  - `[android-device] device tools: 14 registered (14 new)`（06:26:34.240）
- 与 docs/T104-tools-14.md 口径一致（14/14 描述符）。

## ④ WebView 实读版本登记

- `dumpsys webviewupdate`（`webview-version.txt`）：`Current WebView package (name, version): (com.google.android.webview, 159.0.8154.107)`，versionCode 815410703，targetSdkVersion 37，installed/enabled for all users。

## ⑤ 附带修复（能力桥激活链，t32 BLOCKED 的另一半根因）

- EngineInstaller.kt：seedProfilePatch（载荷内 cordis.patch.yml 幂等回灌 DSH_HOME）+ seedNodeModulesLink（profile 目录 node_modules symlink → engineDir/node_modules，修复裸包名导入 ModuleNotFoundError）。
- 设备实测：install wall=6007 ms；`profile patch seeded` / `node_modules link seeded` 日志在案。
