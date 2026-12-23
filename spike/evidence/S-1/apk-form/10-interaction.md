# S-1 常驻形式 — 核心交互实测（10-*）

- 工具：`repo/spike/tools/s1-apk-form/interact.ps1`（peek.mjs 附加 CDP 不重导航，避免 control stream 被重导航拆掉）
- 证据：`10-toggleinfo-stdout.txt`（按钮清单）、`10-drawer-stdout.txt`（抽屉点击）、`10-newbtn-stdout.txt`（抽屉态 DOM）、`10-click-stdout.txt`（New Session 点击）、`10-workspace-stdout.txt`、`10-session-stdout.txt`（会话视图）、`10-apkform-interact*-cdp-events.jsonl`（事件流）、`10-apkform-interact-screencap.png`

## 交互序列（interact5，全部 consoleErrors=0 exceptions=0）

1. **抽屉开关（真实导航）**：点击屏上 "Open sidebar"（x=26,y=25）→ 抽屉打开，DOM 文案：
   `DSH Local Build / New Session / Plugins / Automation tasks / More / Workspaces / No sessions yet / More / Into the Unknown / Preview / Choose workspace / Standard mode / Choose a workspace to start`
   —— 侧栏含会话列表（"No sessions yet"）与工作区（"Into the Unknown"）。
2. **New Session**：按钮进入可视区（x=140,y=85）→ JS click → 状态切换（回到工作区选择态）。
3. **控制流活性**：全程 `Network.webSocketFrameReceived 9 / webSocketFrameSent 1`（run37 样本 10/1）——WebView 与常驻 Host 的控制流在真实收发帧，不是静态页。
4. **会话列表域**：`/api/session/list` 200（run37 探针，页面自身 fetch），DOM 渲染 "No sessions yet"。
5. **原生集成**："Choose workspace" 流程拉起系统 photo picker（`com.google.android.photopicker`，run37 实测 topResumedActivity）。

## 环境交叉（记录，非本卡引入）

interact5 的 picker 检查窗口里 `topResumedActivity` 变为 `com.dsh.t103/.MainActivity`（并行队友的 t103 应用抢焦点）。本卡未触碰该应用，其 WebView CDP 仍指向本应用 target（wsPath 不变），读数有效。

## 与 host 形态对比

host 形态（01–08）点抽屉即崩：`[session-controller] control stream failed: RemoteError: signal is aborted without reason` + `[cordis-client-runner] syncing inspect providers failed: cannot get required service "remote" in inactive context`，且 app 进程随后死亡。常驻形式同点位点击全程存活——引擎与 WebView 同进程，生命周期由 APK 持有。
