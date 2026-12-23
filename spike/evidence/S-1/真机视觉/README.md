# S-1 真机视觉证据（t57）

## 目的

在真机（d25353bb OnePlus 7T Pro / Android 12）上复跑真机 full closure 构建
（split-arm64-v8a.apk，sha256 099893544cd9…，t43/t53 修复 twin shim 后口径），
用 CDP（Chrome DevTools Protocol）取证 WebView 渲染 dsh web UI 的视觉证据，
并尝试导航到 dsh 设置页 + 一个插件面板截图。

## 环境

| 项 | 值 |
|---|---|
| 设备 | d25353bb（OnePlus 7T Pro，HD1913，Android 12，arm64-native，SELinux Enforcing） |
| APK | split-arm64-v8a.apk（sha256 099893544cd9…，真机 full closure：closure-extra 13,311 文件 + twin shim 修复口径） |
| WebView | Chrome/159.0.8154.107（MainActivity setWebContentsDebuggingEnabled(true)，抽象 socket @webview_devtools_remote_<pid>） |
| dsh web | http://127.0.0.1:8788/?token=4SknyGWF48uZuLBGxBtst8LYG9VvEWiDS-SWAfgxLtE（engine.log 实证，engine ready 达成） |
| 取证通道 | adb forward tcp:9222 localabstract:webview_devtools_remote_<pid> + 纯 stdlib CDP 客户端 cdp.py（本目录） |

## 执行命令

```powershell
adb -s d25353bb install -r split-arm64-v8a.apk
adb -s d25353bb shell am start -n com.dsh.s1apk/.MainActivity
adb -s d25353bb shell "cat /proc/net/unix | grep webview_devtools_remote"   # 取当前 pid socket
adb -s d25353bb forward tcp:9222 localabstract:webview_devtools_remote_<pid>
python cdp.py "JSON.stringify({...})"                                        # DOM 取证
python cdp.py --shot 01-login-page.png                                     # CDP 截图
python cdp.py "(async()=>{...fetch 探测路由...})()"                          # 路由探测
```

## 原始输出（节选，全文见 raw/）

CDP DOM dump（02-dom-dump.txt）：

```json
{"href":"http://127.0.0.1:8788/","title":"连接到此 Host",
 "ua":"Mozilla/5.0 (Linux; Android 12; HD1913 Build/SKQ1.211113.001; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/159.0.8154.107 Mobile Safari/537.36",
 "text":"连接到此 Host\n\n请用以下任意方式验证登录\n\n输入登录令牌或链接\n\n在已登录设备的「设置 → 远程连接」中复制链接，粘贴到此处\n\n继续\n配对此设备\n…",
 "inputs":[{"type":"password","name":"token","placeholder":"http://127.0.0.1:8788/?token=xxx"}]}
```

路由探测（03-route-probe.txt）：

```
/#/settings  -> 401 unauthorized（12,921 B SPA shell）
/#/plugins   -> 401 unauthorized
/api/health  -> 401 {"unauthorized"}
/settings    -> 404
```

截图：01-login-page.png（CDP Page.captureScreenshot，135,165 B，1440×3120）。

## 判定

- **Go（部分）**：WebView 在真机上渲染 dsh web UI 达成——CDP 实证页面 title/正文/输入框
  均为 dsh web UI 内容（「连接到此 Host」登录页），UA 确认 Chrome/159 WebView；
  CDP 截图 135 KB（非白屏）。真机 full closure（t53 fixed shim）× WebView 链路视觉可用。
- **NoGo（设置页/插件面板）**：dsh web UI 的设置页与插件面板均鉴权门后——
  `/#/settings`、`/#/plugins` 返回 401 unauthorized。登录页明确：验证登录需
  「已登录设备的设置 → 远程连接」复制链接，或另一台已登录设备批准配对码。
  本环境无第二台已登录设备 ⇒ 设置页/插件面板的视觉证据无法在本轮取得，
  如实记录，不伪造。

## 遗留与替代方案

1. 设置页视觉证据：需要一台已登录的 dsh 设备发起配对（「设置 → 远程连接」生成
   链接/配对码）→ 本设备输入或自动批准 → 登录后导航截图。解除条件：提供已登录设备
   或有效登录令牌。
2. WebView devtools HTTP /json 端点不稳（响应一次后挂起，cdp.py 已改为
   Content-Length 精确读 + 重试 + 直连 WS URL 绕过）；app 重启后 socket 名变化
   （@webview_devtools_remote_<pid>），每次取证前需重新枚举。
3. 登录页本身（token 输入 + 配对申请）已截图留证，作为 WebView × dsh UI 渲染的
   视觉基准；后续配对完成后可复用同一 cdp.py 流程补拍设置页。
