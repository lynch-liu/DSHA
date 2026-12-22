# S-1 · 前端 × WebView 兼容

> **状态（2026-12-22 同步）**：**S-1a（构建上游前端 dist）✅ 已完成**，证据见 [`spike/evidence/S-1a/build.md`](evidence/S-1a/build.md)（产物清单 [`dist-manifest.txt`](evidence/S-1a/dist-manifest.txt)）；**S-1 主 spike（真机 WebView 兼容）尚未执行**——dist 硬阻塞已解除，当前阻断**仅剩真机/模拟器接入**，结论待实测，不预填 Go/No-Go。设备侧另设 **hello-addon dlopen / N-API 解析用例**（T001 的运行时补测，归 S-1/S-2 设备项），模板见 [`evidence/S-1/README.md`](evidence/S-1/README.md)，同样待实测、不预填结论。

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

## 设备项 · hello-addon dlopen / N-API 解析用例（归 S-1/S-2 设备线）

T001 在 Windows 构建机无法 dlopen Android arm64 ELF（无设备、无模拟器）；T001 evidence 只到「arm64 addon 编译 + N-API 符号在 `libnode.so` 导出表逐一对齐」的静态/链接期证据。本用例在设备上补足运行期验证。**详细命令、原始输出槽位与判定表见 [`evidence/S-1/README.md`](evidence/S-1/README.md)；当前真机/模拟器未接入、用例待执行，不预填结果。**

- **环境要求**：arm64-v8a 真机（首选）或 arm64-v8a 系统镜像的模拟器，Android API ≥26（S-1 主目标 Android 10–16 / API 29+），`adb` 可连；T001 最终交付的 `libnode.so` + `hello-addon.so` + 能加载 libnode 的 arm64 Node 运行时载体就位。x86_64 模拟器不算 arm64-v8a 结论。
- **执行命令（概要）**：把 `libnode.so`、`hello-addon.so`（在设备上复制为 `.node` 供 Node 加载）与 T001 的 arm64 Node 运行时推到 `/data/local/tmp/dsh-s1-hello/`；在设备上用该运行时 `require('./hello-addon.node')`（内部 `process.dlopen`）加载并调用 `hello()` / `version()`，原样保存 stdout/stderr、退出码与 logcat。完整可复制命令见模板 §3；若只交 `libnode.so` 无直接运行时，改用调试壳 harness 并如实记偏差。
- **判定**：dlopen 成功（无 `ERR_DLOPEN_FAILED`/`dlopen failed`/`UnsatisfiedLinkError`）、运行期无 `cannot locate symbol`/`undefined symbol` 且 T001 导入清单中的 N-API 符号（版本查询如 `napi_get_version`/`napi_get_napi_version` 等，以实际导入清单为准）全部解析、`hello()` 返回 `world`、`version()` 返回 `napi <major>` 并记录实测版本、退出码 0 无原生崩溃 → 本用例 Go；**任一失败即本用例 No-Go**，保存 stderr/logcat/tombstone 回 T001 排查。数值/版本阈值留空待实测，模板不预设。
- **边界**：只验证设备运行时能 dlopen 并调用 N-API addon，是 S-1/S-2 共用最小前置；**不等同于 S-1 WebView 主链路或 S-2 整引擎 hello-node**，其 Go 不自动放行 S-1/S-2。

## 证据

`spike/evidence/S-1/`：截屏（每步一张）、console 导出、WebView UA 版本、minSdk 结论；hello-addon 设备用例按 [`evidence/S-1/README.md`](evidence/S-1/README.md) 归档（模板待填）。

## 失败处理

- React 19 需要新语法而 WebView 太旧 → 请上游调 vite target（记入上游对齐表），或抬 minSdk，或切备选 3（降级 Compose）。
