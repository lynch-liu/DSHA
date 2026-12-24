# t64+t67 — shell WebView 修复（CSP 引号 + domStorage）

设备：d25353bb（OnePlus 7T Pro, API 31, arm64）
APK：repo/android/build/shell-t64.apk（213,169,209 B，build.ps1 -CompletePayload -Out shell-t64.apk）
证据：final-shell.log（整段 logcat）、final-cdp-probe.out（CDP 探针结果）、summary.json、probe.js/probe-console.js/cdp-probe.mjs（复跑件）

## 1. 修复内容（写域 repo/android/src/com/dsh/shell/MainActivity.kt）

### G4/t64 — CSP meta 构造（t63 诊断：content 属性尾 `ws://localhost:*">` 字面量 → meta directive 解析错误 + connect-src 非法源）
- 拆开构造：`cspDirectives`（纯 directive 列表）与 `csp`（包好的 meta 标签）分离。
- 响应头修正：原实现把整段 `<meta ...>` 字面量塞进 `Content-Security-Policy` 响应头（header 应只放 directive 值），双策略（header+meta）解析互相污染；header 现与 meta 共用同一份合法 directive 值。
- connect-src 补 `wss://127.0.0.1:* wss://localhost:*`（ws/wss 双保险）。

### G5/t67 — WebView domStorage（t63 诊断：localStorage=null opaque origin → 约 15 条 snapshot store rehydration failed）
- WebView 设置补 `settings.domStorageEnabled = true`（默认关闭所致）。

## 2. 真机验证（fresh cycle：force-stop → monkey 启动 → 90s）

- logcat（final-shell.log）：`engine listening: http://127.0.0.1:38427/?token=...`、`CSP meta injected into main document (44380 B)`。
- **console error/warning 数：0**（CSP meta 解析错误清零）。
- **CSP/rehydration 噪音数：0**（rehydration 错误清零）。
- console 采集路径有效性已证：CDP 注入 console.log/warn → logcat 出现 `ShellActivity: console LOG/WARNING: t64-probe: ...`（probe-console.out/shell.log 交叉验证），故"0 条"为真实静音而非采集缺失。

## 3. CDP 探针结果（final-cdp-probe.out）

```
localStorageType: "object"        ← 非 null（G5 闭合）
localStorageNull: false
localStorageLen: 1
localStorageKeysSample: ["dsh.workspace.view.v5"]
cspMetaPresent: true
cspMetaContent: "default-src 'self' http://127.0.0.1:* http://localhost:* 'unsafe-inline' 'unsafe-eval'; script-src ...; connect-src 'self' http://127.0.0.1:* http://localhost:* ws://127.0.0.1:* ws://localhost:* wss://127.0.0.1:* wss://localhost:*"
cspMetaWellFormed: true           ← 以 default-src 开头、无 `">` 尾字面量（G4 闭合）
title: "DSH 本地构建"              ← SPA 完整挂载
readyState: "complete"
scriptsLoaded: 9
```

## 4. 口径与边界（如实）

- 修复为壳层 WebView 设置/主文档响应注入层面；引擎侧 csp=null、SPA 静态 index 无 CSP meta 的现状未动（口径不变）。
- localStorage 现有 1 个键 `dsh.workspace.view.v5`——SPA 启动即写回，rehydration 走真实存储。
- 未 commit，交队长集成；设备 d25353bb 保持运行未 force-stop（验证脚本内 force-stop 仅针对 com.dsh.shell 应用自身，属验证口径）。
- 复跑：`powershell -File repo/android/build/t64-final.ps1`（node 路径：DSH runtime bundled node v24.22.3；CDP forward tcp:9222 → localabstract:webview_devtools_remote_<pid>，多 pid 时取第一个能响应 /json/list 的）。
