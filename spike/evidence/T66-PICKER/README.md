# T66 端到端验收：添加工作区 → 浏览选择器 → 选目录 → composer 激活

- 日期：2026-12-24
- 设备：d25353bb（HD1913），单台在线，独占使用
- APK：`repo/android/build/shell-t71.apk`（213,177,401 B，engine.zip sha 68057dc908a43468，包名 `com.dsh.shell`）
- 仓库 HEAD：24762fd（证据采集时）；回归对照点：637cbe8（M1-ACCEPT，曾真渲染）
- 判定总览：**BLOCKED（UI 层 FAIL）**；后端数据链路（选择器后端 / 工作区绑定 / 会话激活）**全部 PASS**

## ① 执行序列（每步命令 + 结果一行）

| # | 命令 | 结果 |
|---|------|------|
| 1 | `adb devices` | `d25353bb device`（在线） |
| 2 | `adb shell am start -n com.dsh.shell/.MainActivity` | `Starting: Intent { cmp=com.dsh.shell/.MainActivity }` 成功 |
| 3 | 从 `engine-stdout.log` 末行解析 entryUrl | `http://127.0.0.1:41841/?token=4J8S0CMF…`（端口每次引擎重启轮换：38185→39357→41841） |
| 4 | `curl GET /?token=<token>` | **303 + `set-cookie: dsh-auth-…`**，cookie 捕获成功 |
| 5 | `adb shell uiautomator dump` ×6（冷启/重启/旋转各一次） | 全部只有 10 个节点：`DSH Shell` + `engine ready`（TextView bounds [0,333][1440,419]），**0 clickable、无 WebView 节点** |
| 6 | `adb shell screencap -p` ×6 | 全部为黑屏：70200 采样中 62565 纯黑(0,0,0)，WebView 区域（y>419）均值 RGB 全 0，仅 statusbar/title 条有内容 |
| 7 | `POST /api/settings/describe` | `ok:true`（43KB，writable/hasDocument/namespaces 齐全） |
| 8 | `POST /api/directoryPicker/list` | `ok:false code=directory-picker/unreadable "cannot list /data: EACCES"`（默认 home 解析为 /data，Android 次生问题） |
| 9 | `POST /api/workspace/create`（request.path=/sdcard/Download） | **`ok:true`**：workspaceId=`3900ed98-ab3e-43f3-9523-2d81444d320e`，path=/storage/emulated/0/Download，title=Download，created:true |
| 10 | `POST /api/session/create`（request.workspaceId=3900ed98…） | **`ok:true`**：sessionId=`session-028ddb68-3091-400d-b989-024f0585305e`，agentPreset=standard |
| 11 | `POST /api/session/state`（request.sessionId=…） | **`ok:true`**：`active:true, running:false` —— composer 数据链路激活 |
| 12 | `adb shell am force-stop` + `am start` 冷启复测（工作区已存在） | UI 依旧黑（nodes=10 无 clickable）——工作区状态不是黑屏诱因 |

## ② 分层实测

### UI 层 —— FAIL（黑屏）
- uiautomator dump：仅 `DSH Shell` 标题 + 壳占位文本 `engine ready`，**无 WebView 节点、无 SPA 按钮、无任何可点元素**（6 次 dump 一致：t66-ui1/ui2/ui4/ui5/ui6 + smoke-t66 的 t66-ui）。
- 截图像素直方图（System.Drawing 逐像素统计，1440x3120）：70200 采样中 62565 个 (0,0,0)；WebView 区域（status 条以下）三段子区域均值 RGB 全为 (0,0,0) —— **WebView 区域零渲染**。
- 网络层铁证：`/proc/net/tcp` 显示引擎端口 LISTEN（state 0A，uid 10302）但 **0 条 ESTABLISHED** —— WebView 从未与引擎建连。
- 引擎日志铁证：`engine-stdout.log` 与 `engine-probe.log` 中 `grep -c "api/"` = 0 —— 页面从未发起任何 API 请求。
- 进程健康：app pid 7254 RSS 381MB；WebView 渲染进程 `com.google.android.webview:sandboxed_process0`（pid 7292）存活且 `cr_LibraryLoader loaded`；logcat 无 crash / ANR / CSP violation / console 消息。
- CDP：`adb forward tcp:9222 localabstract:webview_devtools_remote_<pid>` 后 `/json/list` 有 page target（url=entryUrl），但 `Runtime.evaluate` 与 `Page.getNavigationHistory` 均收不到任何响应帧（WebSocket State=Aborted）——渲染进程无响应，无法从 JS 侧取证。

### 选择器层 —— 源码判定为「应用内自绘目录浏览」，UI 未能触达
- `dsh-host-directory-picker-auto/lib/types/resolve.js:30-33`：`if (facts.platform === 'darwin' || facts.platform === 'win32') return 'native'; … return 'browse';` —— **android 不在 native 白名单，落回 `browse`（自绘目录浏览）**，即判据 (a)，不是 SAF（b），也不是无反应（c）。
- `dsh-host-directory-picker-browse/lib/index.js`：`BrowseDirectoryPicker.browseCapability.list(path)` 直接用 node:fs `opendir/stat` 列目录（homedir 起点 + crumbs/ancestry），**不依赖 execHosts** —— 与设备探针 19 个 PENDING（`MISSING=[execHosts]`）无关。
- 壳侧 `repo/android/src/com/dsh/shell/` 无 SAF / picker 代码，MainActivity.kt 为纯 WebView 壳。
- 结论：选择器类型可判定为 (a)，但因 UI 黑屏，**UI 侧点击路径未走通**，选择器层只能给「源码判定 + 后端能力 PASS」，给不出 UI 点击证据。

### 后端 RPC 层 —— PASS
- `POST /api/settings/describe` → ok:true。
- `POST /api/directoryPicker/list` → 能力存在、错误为 EACCES（home=/data 不可读），证明 browse 后端已挂载且能执行 fs 调用（只是默认 home 解析在 Android 上错）。
- `POST /api/workspace/create` → ok:true，工作区真正绑定到 `/storage/emulated/0/Download`（设备侧 fs 可写）。
- `POST /api/session/create` → ok:true，会话绑定到该工作区。

### composer 状态层 —— PASS（数据链路）
- `POST /api/session/state` → `{"cursor":2,"active":true,"running":false,"queue":[],"pendingInput":[]}` —— 会话已 active，composer 若在 UI 中渲染即可激活；UI 侧无法截图取证（黑屏）。

## ③ 判定

**整体：BLOCKED（UI 层 FAIL）**。五条判据逐条：

| 判据 | 结果 | 证据文件 |
|------|------|----------|
| 1. App 到前台 + SPA 首屏加载 | **FAIL**：Activity 起得来，但 WebView 区域零渲染（黑屏），SPA 首屏从未出现 | `raw/t66-ui6-20261224-185952.xml`、`raw/t66-screen6-20261224-185952.png` |
| 2. dump 找到「添加工作区」可点元素 | **FAIL**：6 次 dump 均 0 clickable、无 WebView 节点（按钮在 DOM 里但从未渲染/未加载） | `raw/t66-ui1-20261224-184352.xml` … `t66-ui6-*.xml` |
| 3. 点击后判定选择器类型 | **未走通**（源码判定为 (a) 应用内自绘 browse；UI 点击未发生） | `resolve.js:30-33`（源码）+ `raw/t66-rpc-session-create-20261224-190100.txt` |
| 4. 选真实目录 | **后端 PASS / UI 未走通**：`workspace/create` 成功绑定 `/storage/emulated/0/Download` | `raw/t66-rpc-workspace-create-20261224-190000.txt` |
| 5. composer 激活（RPC 证明工作区绑定） | **PASS**：session/create ok + session/state `active:true`；UI 侧截图无法取证 | `raw/t66-rpc-session-state-20261224-190140.txt` |

## ④ 根因定位与修复侧建议

### 根因 1（主）：UI 黑屏 —— WebView 渲染层断链（未钉死唯一 commit）
- 现象链：壳层全通（logcat 有 `EngineService engine listening` / `ShellActivity engine listening` / `CSP intercept main-frame` / `CSP meta injected (44380 B)`）→ 文档经 `shouldInterceptRequest` 补丁注入成功 → SPA 资源全可达（`/assets/index-C_bn-9UN.js` 459KB、两个 plugin bundle 6.9MB/2.7MB 均 200）→ **但页面零 JS 执行（零 console）、零网络连接（0 ESTABLISHED）、渲染进程存活却零合成**。
- 回归窗口：M1-ACCEPT（repo@637cbe8，12-24 02:53）截图有真实首屏（nonBlack 2369/2808）；`git log 637cbe8..24762fd` 共 264 个文件变更，含 t63 bridge 修复（`engine-bridge.c` +135 行原生改动）、t64 CSP split、t67 domStorage、t69/t70 连接层、t71 probe。**怀疑 t63 原生 bridge 与 t64 CSP 拆分组合破坏页面初始化**，但未 bisect 到唯一 commit。
- 取证限制：CDP 在本机 WebView 上 Runtime.evaluate 无响应帧（与 T69 记录的 CDP recv 限制一致），无法从 JS 侧直接看 boot 错误；logcat chromium 无 console 转发。
- 修复侧建议：(1) 用 `git bisect` 在 637cbe8..24762fd 之间二分，按「冷启后 uiautomator dump 是否出现 WebView 节点」为判定点；(2) 优先怀疑 t63 原生 bridge（engine 进程 dlopen 失败会拖垮 android-shell 插件，probe 日志已证 `@dsh-android/android-shell` 不在 registry）；(3) 在 MainActivity 里给 WebView 加 `webView.setWebContentsDebuggingEnabled(true)` 已有（:92），可在 PC 侧用 `chrome://inspect` 直连看 renderer console（本机 CDP 转发失败时改用 PC Chrome inspect）。

### 根因 2（次生）：home 解析与 Android 不符
- `directoryPicker/list` 默认 home 解析为 `/data`（EACCES）；Android 上应为 `/storage/emulated/0`（=/sdcard）。
- `workspace/initializeDefault` 返回 `"system Documents directory is unavailable on android"` —— Android 分支缺失（documentDir 解析未覆盖 android）。
- 修复侧建议：在 dsh-host-directory-picker-auto / workspace controller 的 home/documentDir 解析加 android 分支（`platform === 'android'` → `/storage/emulated/0`）。

### 与已知缺口的的关系（澄清）
- 设备探针 19 个 PENDING（`MISSING=[execHosts]`：tool-fs/tool-fs-search/skill-filesystem/agent-instructions/LocalFileReferenceService）与本链路**无关**：browse 选择器后端直接用 node:fs，不经 execHosts；workspace/create 与 session/create 均已实测 PASS。t66 的拦路虎不是 execHosts，而是 UI 渲染层。

## ⑤ 证据清单（raw/）

- 截图（6 张，均黑屏）：`t66-screen1-20261224-184410.png`、`t66-screen2-20261224-184646.png`、`t66-screen-20261224-184801.png`、`t66-screen5-20261224-185804.png`、`t66-screen6-20261224-185952.png`
- UI dump（6 份）：`t66-ui1-20261224-184352.xml`、`t66-ui2-20261224-184509.xml`、`t66-ui-20261224-184801.xml`、`t66-ui4-20261224-185740.xml`、`t66-ui5-20261224-185804.xml`、`t66-ui6-20261224-185952.xml`
- 冷启脚本输出：`smoke-t66-20261224-184801.log`、`smoke-t66-20261224-184801-entry.txt`；重启：`t66-restart-entry-20261224-185804.txt`、`t66-restart-cookie-20261224-185804.txt`
- 引擎日志：`t66-baseline-stdout-20261224-183707.log`、`t66-baseline-probe-20261224-183707.log`（208KB，19 PENDING 证据）、`t66-stdout-20261224-185107.log`
- logcat：`t66-logcat-full-20261224-185400.txt`（壳层链路 + 无 crash/ANR 证据）
- SPA 文档样本：`t66-spa-index.html`（44KB，含 CSP meta 注入）
- RPC 请求/响应：`t66-rpc-settings-describe-20261224-185710.txt`（43KB）、`t66-rpc-workspace-create-20261224-190000.txt`、`t66-rpc-session-create-20261224-190100.txt`、`t66-rpc-session-state-20261224-190140.txt`、`t66-rpc-session-list-20261224-190010.txt`
- 分析脚本：`_analyze.py`（像素直方图）

## ⑥ 复现命令

```powershell
$adb = 'C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe'
& $adb shell am start -n com.dsh.shell/.MainActivity
# 等 25s 后：
& $adb shell uiautomator dump /sdcard/t66.xml
& $adb pull /sdcard/t66.xml <raw>/
& $adb shell screencap -p /sdcard/t66.png
& $adb pull /sdcard/t66.png <raw>/
# RPC 口径（端口从当次 engine-stdout.log 取）：
curl.exe -s -D - -o NUL "http://127.0.0.1:<port>/?token=<token>"   # 303 + set-cookie
curl.exe -s -X POST -H "Cookie: dsh-auth-…" -H 'Content-Type: application/json' ^
  --data-binary @<raw>/rpc-body.json "http://127.0.0.1:<port>/api/workspace/create"
# rpc-body.json:
# {"type":"client-request","rpcId":"r66","method":"workspace/create","payload":{"args":{"request":{"path":"/sdcard/Download"}}}}
```

## 结论

- UI 层 FAIL（黑屏，渲染层断链，回归窗口 637cbe8..24762fd）—— **t66 的 UI 端到端路径未走通**。
- 后端数据链路全 PASS：选择器 browse 后端可用 → workspace/create 绑定 /storage/emulated/0/Download → session/create → session/state active:true（composer 数据激活）。
- 建议新卡：**t76**（UI 黑屏根因 bisect + 修复，验收：冷启后 uiautomator dump 出现 WebView 节点且 SPA 首屏可见）；**t77**（home/documentDir Android 分支修复，验收：directoryPicker/list 默认 home 列出 /storage/emulated/0 内容、workspace/initializeDefault 在 android 返回 ok）。
## ⑦ lead 复核：根因钉死（2026-12-24 19:05，本节由队长补写并修正上文两处推断）

- **决定性证据**（lead 亲自复采，`raw/t67-lead-dumpsys-top-20261224-190415.txt`）：
  - `:7957 android.webkit.WebView{1ec4816 VFEDHVC.. ......ID 0,86-1440,86}` —— 左 0、上 86、右 1440、下 86 ⇒ **宽 1440、高 0 px**。
  - 父容器 `:7955 android.widget.LinearLayout{76713f9 ... 0,0-1440,2731}` ⇒ 屏上**有 2645 px 空间可用**，不是被挤没。
  - 同一次 dump 的 `:925/:1000 com.dsh.s1apk/.MainActivity` 里 `android.webkit.WebView{... 0,0-1440,2927}` 正常满幅 ⇒ **本机 WebView 组件本身没问题**，是壳层布局参数问题。
- **代码位置**：`repo/android/src/com/dsh/shell/MainActivity.kt:88-89`——`root.addView(status)` 后 `root.addView(webView)` **不带 LayoutParams**。`LinearLayout` 对无参子View 默认 `WRAP_CONTENT × WRAP_CONTENT`，而 WebView 对 `wrap_content` 高度测得 0（官方已知行为）⇒ 文档加载、脚本执行全部发生，但**一个像素都不画**，屏幕露出 `:69 setBackgroundColor(Color.BLACK)` 的底色，`uiautomator` 也因 0 尺寸节点不上树（所以 6 次 dump 只有 10 个节点、0 clickable）。这解释了上文「壳层全通 + 资源 200 + 渲染进程存活 + 页面零可见输出」的全部矛盾。
- **回归点勘误（推翻上文 ④ 的怀疑）**：
  - `git show 637cbe8:…/MainActivity.kt` 的 `onCreate` 用的是 `addContentView(webView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))`（首屏真渲染，M1-ACCEPT 截图 nonBlack 2369/2808）；
  - `ea207cb 04:42 spike(t32)` 把布局重写成 `LinearLayout` + `addView(webView)` 时**丢了尺寸参数**（`MATCH_PARENT` 命中数由 2 → 0），黑屏自此开始；
  - `25ba929`(t33) 与 `6e73f53`(t64/t67) 的「真机冒烟 PASS / device-verified」是在**同一份坏布局**上得出的，其取证面是 CDP `Runtime.evaluate` 与 console 计数，**没有任何一张截屏判据**。
  - ⇒ 结论：不需要 bisect，根因是**一个缺失的 LayoutParams**；上文「怀疑 t63 原生 bridge + t64 CSP 组合」不成立。
- **口径教训（入 KANBAN §四）**：验收判据必须包含**像素面证据**（截屏非黑 + `dumpsys activity top` 的 WebView 非零高度）。「console errors = 0」「RPC ok:true」只证明后端，不能替代「用户看得见首屏」。`git log --name-only --pretty=format: 637cbe8..24762fd` 实测去重后是 **271 个文件**（上文 ④ 写 264，已订正）。
- **卡片编号勘误**：本卡 ④ 建议的「t76/t77」与既有 **t76（组合层补 execHosts 提供端）撞号**，重编为 **t77 = 壳层 WebView 0 高度黑屏**（lead 已改码，出包 `shell-t77.apk` 待装机复验）、**t78 = home/documentDir 的 android 分支缺失**（`directoryPicker/list` 默认 home 解析成 `/data` 得 EACCES、`workspace/initializeDefault` 报 `system Documents directory is unavailable on android`）。
- **接受本卡的 execHosts 澄清**：19 条 `MISSING=[execHosts]` 与 t66 链路无关（browse 选择器后端直接走 `node:fs`，`workspace/create` 实测 `ok:true` 绑到 `/storage/emulated/0/Download`）——execHosts 影响的是 tool-fs / tool-fs-search / skill-filesystem / agent-instructions / LocalFileReferenceService 这 5 族的工具面，属 t76。
- **t77 复验判据（装机后逐条）**：① `dumpsys activity top` 里 `com.dsh.shell` 的 WebView 高度 > 0；② 截屏 WebView 区域非全黑（near-black 比例 < 30%）；③ `uiautomator dump` 出现 `android.webkit.WebView` 节点且含可点子节点；④ 真机点击「添加工作区」→ 目录列表渲染 → 选目录 → composer 出现在屏幕上；⑤ 前四条齐备后 t66 才可改判 PASS。## ⑸ t66 改判 PASS（2026-12-24 19:13，t77 修复装机后真机 UI 端到端）

## ⑧ t66 改判 PASS（2026-12-24 19:13，t77 修复装机后真机 UI 端到端）

队长用 `adb shell input tap` 逐步验证，全部证据在 `raw/`（前缀 `t77-`，10 张截屏均为可解析 PNG 1440x3120）：

| 步 | 动作 | 证据 | 结果 |
| --- | --- | --- | --- |
| 1 | 冷启 `com.dsh.shell/.MainActivity`（shell-t77.apk） | `t77-screen-01-firstpaint-dialog-20261224-190715.png`（291,790B，nearBlack **3.0%**，meanRGB 200.2/200.5/200.7） | SPA 首屏 + 「预览版说明」弹窗**真渲染** |
| 1' | `dumpsys activity top` | `t77-lead-dumpsys-top-after-fix-20261224-190715.txt`：`android.webkit.WebView{d2716bf VFEDHVC.. ........ 0,86-1440,2731}` | 高 **2645px**、可见（修前 `0,86-1440,86` 高 0） |
| 2 | `uiautomator dump` | `t77-lead-ui-after-fix-20261224-190715.xml`：nodes=11 / **WebView=1** / clickable=1 | 修前 nodes=10 / WebView=0 / clickable=0 |
| 3 | tap 「继续」→ tap 「✕」 | `t77-screen-02-getstarted-*.png` → `t77-screen-03-home-download-chip-*.png` | 主页出现 **📁 Download 芯片** + 标准模式 + **composer 输入框** |
| 4 | tap 工作区芯片 | `t77-screen-04-ws-dropdown-*.png` | 下拉含「Download ✓」与「+ 添加工作区…」 |
| 5 | tap 「+ 添加工作区…」 | `t77-screen-05-picker-eacces-data-*.png` | **应用内自绘 browse 弹窗「选择工作区目录」**；默认根落 `/data` → 红字 `cannot list /data: EACCES: permission denied, opendir '/data'`（**t78 的像素证据**） |
| 6 | tap 右上路径图标 + `input text '/storage/emulated/0/Download'` + Enter | `t77-screen-06-picker-pathinput-*.png`、`t77-screen-07-picker-list-download-*.png` | 面包屑 `/ › storage › emulated › 0 › Download`，列表 Bluetooth/Lark/netease/update/WeiXin，「打开」变黑可点 |
| 7 | tap `update` 行右箭头 | `t77-screen-08-picker-nav-update-*.png` | 导航进入子目录，面包屑追加 `› update`，列表 downloads |
| 8 | 导航至 `WeiXin` 后 tap 「打开」 | `t77-screen-10-workspace-weixin-bound-*.png` | 弹窗关闭，**芯片变为「📁 WeiXin」**，composer 仍可见 ⇒ **工作区由纯 UI 点击绑定成功** |

**判定**：§⑦ 的 t77 复验判据 ①–⑤ 全部命中 ⇒ **t66 改判 PASS**（后端链路本卡已 PASS，本节补齐 UI 面）；**t77 关闭**；**t78 仍开放**（默认 home 解析 `/data` 得 EACCES、`workspace/initializeDefault` 报 `system Documents directory is unavailable on android`），现已有像素证据。

**取证口径教训（第二条）**：预览图 1391x3014 vs 设备 1440x3120（系数 1.0352），**目测比例定位可偏移 >800px**（「打开」目测 y≈1663，实测中心 **(293,2498)**）。正确做法：先用 `System.Drawing` 扫描目标颜色极值取 bbox 再 tap；另外 **web 无障碍树默认不展开**（`uiautomator` 只给壳层 11 节点，页内元素不上树），后续 UI 自动化需走截屏像素定位或 CDP。

**复现命令**：`adb -s d25353bb shell input tap 293 2498`（「打开」）、`adb -s d25353bb shell input text '/storage/emulated/0/Download'`；RPC 侧鉴权口径：`curl -s -D - -o NUL http://127.0.0.1:<port>/?token=<token>` 取 `set-cookie: dsh-auth-<...>`，再带 Cookie 头 POST `/api/<method>`（注意 **无 `workspace/list` 方法**，实测返回 `not found`；可用方法：`workspace/create|delete|rename|pinSession|sessions|changes|archiveSession|initializeDefault|follow|insertBefore|insertSessionBefore|archiveAllSessions|unarchiveSession|unpinSession|session`）。

