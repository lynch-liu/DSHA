# t32 capability 冒烟结果（真机 d25353bb，shell-t32.apk）

- run：2026-12-24 05:03–05:14 +08:00（重跑轮；上一轮因上游 API 500 中断，无状态受损）
- 设备：OnePlus HD1913 / Android 12（Pixel-6 派生口径见 acceptance-checklist 01），serial d25353bb
- 构建：shell-t32.apk 213,144,633 B，payload sha256 5ef433c6…，引擎目录 `engine-5ef433c61d470d57`
- 口径：`docs/T104-tools-14.md`（FR-CAP-1 硬底 10 条 + 风险四档 4 条；media/browser/rules excluded）

## 状态：BLOCKED（设备侧前端启动被 WebView 默认 CSP 拦截 plugin bundle）

| 验收点 | 状态 | 依据 |
|---|---|---|
| 引擎启动（M1 前置） | PASS | `EngineService: engine listening http://127.0.0.1:40021`，logcat 见 `13-capability-list-logcat.txt` §1 |
| capability/list 14 条注册快照 | **BLOCKED** | logcat 不可观测（socketpair bridgeFd，plugin-device/index.js:289）+ WebUI 前端未启动（CSP 拦截 plugin bundle，`14-capability-cdp-events.jsonl`） |
| capability/invoke 端到端（14 条） | **BLOCKED** | 同上——工具卡片不渲染，无 ok=true 回路可测 |
| 引擎 HTTP 面无 capability 路由 | 已证 | `/api/capability` 404；`/` 只服务 SPA（`15-shell-csp-and-auth.txt`） |

## 根因链（均为实测，非推断）

1. SPA 的 plugin bundle 以 `plugins/??@deepseek-ai/dsh-*,…&rev=…` 多源 URL 加载 → WebView 默认 CSP `blockedReason:"csp"` 拦截（Network 事件实见 2 条）。
2. 引擎不发 CSP 响应头（in-page fetch 实测 csp=null）→ 拦截方是 WebView 侧默认策略，非引擎配置。
3. 前端 JS 不执行 → body.innerText 空 → 登录/工具卡片/capability 调用 UI 全部不可达。
4. WebView 版本实读 **159.0.8154.107**（与 EMU-17 样本 149.0.7827.5 不同，设备 WebView 已更新）——能力矩阵以本机实读为准。

## 后续（不在 t32 口径内）

- 前端侧适配（单源 script 标签或引擎补 CSP 头）解锁 WebUI 后，14 条端到端才可复测。
- capability/list 注册侧若需独立观测，需另加观测钩子（当前 stderr dup2 到 socketpair，logcat 不可见）。
- 本轮不预填 Go/No-Go、不填未实测数值；t31 已集成的 M1-ACCEPT 01–12 证据不受影响。
