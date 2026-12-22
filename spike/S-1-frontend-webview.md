# S-1 · 前端 × WebView 兼容

> **状态（2026-12-22 同步）**：**S-1a（构建上游前端 dist）✅ 已完成**，证据见 [`spike/evidence/S-1a/build.md`](evidence/S-1a/build.md)（产物清单 [`dist-manifest.txt`](evidence/S-1a/dist-manifest.txt)）；**S-1 主 spike（真机 WebView 兼容）尚未执行**——dist 硬阻塞已解除，当前阻断**仅剩真机/模拟器接入**，结论待实测，不预填 Go/No-Go。

**问题**：dsh 0.3.0-rc.4 的官方 Web 前端能否在 Android WebView 里跑起来（React 19 + 动态客户端插件）？
**Go/No-Go**：核心流程可渲染、无致命 console 错误 → Go；需要改上游构建目标或降级 → No-Go（切备选）。

## 前置（侦察已确认，见 spike/evidence/S-1-recon-0.3.0-rc.4.md）

1. **dist 构建（原硬阻塞）✅ S-1a 已完成**：dsh 0.3.0-rc.4 的 npm tarball **不含前端 dist**——`dsh-web-app` 从 workspace 包 `@deepseek-ai/dsh-web-frontend/dist/index.html` 取 dist，缺 dist 启动即停且无源码回退。已在 dsh 源码 checkout 构建产出 dist（构建命令链、耗时、沙箱适配、产物清单与引用校验见 [`spike/evidence/S-1a/build.md`](evidence/S-1a/build.md)）。dist 交付方案已**定稿 v1.0**（2026-12-22，R2 已 resolved，commit `6e31398`）：整树原子切换、不做 dist 单独热更、发布工作流内独立 CI job `build-dsh-web-dist` 构建并注入引擎包；详见 [`engine/dist-payload-plan.md`](../engine/dist-payload-plan.md)。
2. 构建机 Node ≥24.22.3，取得 webserver 产物与前端 dist。
3. 起一个最小壳：WebView 载 `http://127.0.0.1:<port>/index.html`（先不接引擎，用静态 mock 页面顶替也行，但最终必须真引擎过一遍）。

## 步骤

1. **静态冒烟**：WebView 直接开上游 dist 首页，截屏 + `WebView.setWebContentsDebuggingEnabled(true)` 抓 console。
   - 记录所有 console error / 资源 404。
2. **核心流程**：登录态 mock → 会话列表 → 发消息（mock SSE）→ 设置页 → 皮肤市场面板。
3. **窄屏**：360dp 宽模拟（Android Studio 设备模拟器），确认无横向溢出、无触控目标 <44dp。
4. **Chromium 门槛**：WebView 版本矩阵（120 / 130 / 最新 stable），逐步降级记录首个崩点 → 定 D-4 minSdk。
5. **动态客户端插件**：装一个 clientBundle（index-inject 只读区块）验证注入路径（为 T403 摸底）。

## 通过标准（全部满足）

- [ ] 首页 + 会话列表 + 发消息三条主链路渲染正常，console 无未处理异常
- [ ] 360dp 窄屏无溢出，触控目标达标
- [ ] Chromium 最低可用版本记录在案 → D-4 minSdk 定稿
- [ ] 动态插件注入路径走通（或明确记录为 T403 风险）

## 证据

`spike/evidence/S-1/`：截屏（每步一张）、console 导出、WebView UA 版本、minSdk 结论。

## 失败处理

- React 19 需要新语法而 WebView 太旧 → 请上游调 vite target（记入上游对齐表），或抬 minSdk，或切备选 3（降级 Compose）。
