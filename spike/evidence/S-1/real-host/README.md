# S-1 real-first-screen run (t19) — 真实 DSH Host × WebView 首屏实测

日期：2026-12-23 · 设备：emulator-5556（API 37.2 / WebView 149 / x86_64 AVD）· 执行：host2
证据目录：本目录（`real-host/`，不覆盖 01–08）。工具：`repo/spike/tools/s1-real-host/`。

## 结论（先说结论）

**S-1 在开发桥口径下 Go：真实产品首屏在模拟器 WebView 里真实挂载，核心交互（会话列表加载 + 会话创建）端到端走通，无 console error。**
**未闭合的部分：引擎在设备内运行（最终 APK 传输形态）——被出包阻塞，走 t10/T102-PREP 通道，本卡不实测。**

## 三步实测结果

### 第一步 主机侧 Host 全激活（复现 t6 的 24/4 entries 缺失并定位根因）

- 复现命令：`node apps/cli/lib/bin.js --profile web --no-open --host 127.0.0.1 --port 8788`（DSH_HOME=repo/out/s1-real-host/dsh-home）。
- **根因：不是构建裁剪、不是缺插件、不是入口清单未注册——是 dsh-src 的 node_modules 安装不完整**（前任中断的部分 install）。缺失包实测报错原文：`Cannot find package 'jsbi'`、`Cannot find module 'js-tokens'`、`Cannot find package 'pkce-challenge'`、`Cannot find module '@opentelemetry/core'`、`Cannot find module '@opentelemetry/semantic-conventions'`、`Cannot find package '@earendil-works/pi-telemetry'`、`Cannot find package '@js-temporal/polyfill'` 等（全部存在于 pnpm-lock.yaml）。
- 处置：`pnpm install --frozen-lockfile`（Node 需在 PATH，postinstall 脚本要 node）。重装后重启 Host。
- **重装后 stderr 只剩 1 条：`dsh: warning: 1 entry did not activate`**，唯一失败条目：
  - `cua-windows (@deepseek-ai/dsh-cua-windows)`：Computer Use native preparation failed — Windows 侧原生编译要 .NET SDK（`The application 'publish' does not exist` / `No .NET SDKs were found`）。**与 Android 目标无关**（cua-windows 是 Windows 专用 computer-use provider；设备侧 profile 不含它）。23/24 条目全部激活。
- 页面侧：`GET /?token=…` → 200，Host 注入 `window.__ModuleLoader__` bootstrap facade（`mode:"queue"`），前端模块契约满足。

### 第二步 引擎进模拟器（传输形态）

- **采用口径：开发桥（captain 裁定合法中间步）**。真实 Host 跑在 Windows 主机（同一份 dsh-src 构建，`127.0.0.1:8788`），`adb -s emulator-5556 reverse tcp:8786 tcp:8788` 把设备回环 8786 桥到主机 8788；WebView 加载 `http://127.0.0.1:8786/?token=…`。
- **明确标注：这是开发桥口径，不是最终 APK 形态。** t17 传输契约的唯一生产路径是设备内引擎 `:engine` 绑定 127.0.0.1 动态端口；设备内完整引擎需要把 dsh-src 全量闭包（node_modules 实测 2,225 MB + packages lib 202 MB + web dist 4 MB）打包进 APK——那是 t10 出包 / T102-PREP 的活，本卡不重复造。
- Cleartext 处理（minSdk 31 口径，已实测生效）：APK 用 `networkSecurityConfig`——`base-config cleartextTrafficPermitted=false` + 仅 `domain-config` 豁免 `127.0.0.1`/`localhost`；**不用**全局 `usesCleartextTraffic=true`。WebView 加载 http://127.0.0.1:8786 无 cleartext 拒绝（首次跑错端口 8788 时是 ERR_CONNECTION_REFUSED，修 URL 后全通）。
- 实测证据：`adb-reverse.txt`（reverse list）、`install.txt`、`target.json`（CDP target 握手）。

### 第三步 WebView 打开真实首屏（CDP 实测）

- 环境：WebView 149（UA `Chrome/149.0.0.0`），viewport 411×914，dpr 2.625，软渲（**功能口径，非性能基线**）。
- **真实产品首屏（不是错误边界页）**：`title="DSH Local Build"`，`#root` 1 个子节点，真实 DOM 含侧栏（logo/品牌）、中心面板 "Into the Unknown / Preview / Default workspace / Standard mode / Describe what you want to build, / commands, @ files or sessions / Select model"（新会话 composer 首屏）。截图 `01-devbridge-real-host.png`。
- 哈希资源 200：`./assets/index-C_bn-9UN.js`（encoded 132,286 B）、`./assets/index-kOaPdgKf.css`（1,535 B）均加载成功；插件模块 bundle（ui-session / ui-sidebar / ui-conversation / ui-session-status 等 previously-required 条目全部在内）200。
- **核心交互走通**：`/api/session/list` 200、`/api/session/create` 200（localStorage 落 `dsh.conversation.session-63bf2581-…`、`dsh.sidebar-right.v1.*`、`dsh.workspace.view.v5`）、`/api/workspace/initializeDefault` 200、`/api/models/catalog`、`/api/pluginInventory/list` 全部 200。
- **console error：0**。唯一 console 消息是一条 WARNING：`[connection] generation is still not ready after 3000ms`（connection 模块重试提示，非致命）。无 `required entries did not activate` 致命错误、无 exceptionThrown。
- 引擎侧数字（**功能口径**）：主机引擎进程 RSS 262 MB（pid 21184）；页面 `domContentLoaded` 12.6 s、`load` 14.6 s（经 adb reverse 开发桥 + 软渲，**不作性能基线**）。

## 引擎依赖的原生模块不可用清单（arm64/翻译层 + Android 口径）

本卡为开发桥口径（引擎在主机跑），**未在设备内复跑引擎**，因此不产生设备内原生模块失败样本。既有证据（t17 R4-RUNNER A 段，emulator-5554/arm64 翻译层）：stock `node-pty` 0.35.5 不可加载（无 android-arm64 prebuild；dlopen 上游 linux-arm64 ELF → `ERR_DLOPEN_FAILED`，缺 `libutil.so.1`）；stock `sharp` 0.35.5 不支持 android-arm64 runtime（glibc 入口 → `ERR_DLOPEN_FAILED`，缺 `libvips-cpp.so.8.18.7`）；内置 `node:sqlite` 可用（SQLite 3.54.1 建表/插入/读回 OK）。**未 mock 任何引擎模块**；这些结论直接约束 M1 的 T107/T103：凡依赖 node-pty/sharp 的能力在设备内不可用，需原生重编或降级口径。

## S-1 判定

- **Go（开发桥口径）**：真实 Host（同一 dsh-src 构建）× WebView149 真实首屏 + 会话列表/创建交互全通。t6 的 "24/4 entries 未激活" 根因 = node_modules 安装不完整，已修复并留证；唯一未激活条目 cua-windows 与 Android 无关。
- **No-Go（未闭合项）**：设备内引擎（生产传输形态）未实测——被出包阻塞（全量闭包 2.4 GB 级打包 = t10/T102-PREP 通道）。S-1 的最终 APK 形态判定需待出包后复跑本目录的 `run-capture.ps1`（把 HostUrl 换成设备内 `:engine` 端口即可）。

## 复现

```
powershell -File repo/spike/tools/s1-real-host/build.ps1     # 出 APK（NSC 版）
powershell -File repo/spike/tools/s1-real-host/run-capture.ps1  # reverse+install+launch+CDP
```
前置：主机 Host 在 127.0.0.1:8788（`node apps/cli/lib/bin.js --profile web --no-open --host 127.0.0.1 --port 8788`）。
