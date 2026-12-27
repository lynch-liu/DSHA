# S-1 · 前端 × WebView 兼容

> **状态（2026-12-23 t48 更新，取代 t12 快照；t12 原文见 git 历史）**：**S-1a（构建上游前端 dist）✅ 已完成**（历史证据 [`evidence/S-1a/build.md`](evidence/S-1a/build.md)）。**S-1 主链路＝模拟器口径 Go**：t23（commit `70d7728a79e84086498a0af61f96e7dd8e8c543e`）APK 常驻形态实测——设备内进程内托管真 libnode **v24.22.3**、WebView 打开真实产品首屏、**console error=0**、会话列表 `/api/session/list` 200、New Session 点击走通（验收实测回填见 [`evidence/S-1/apk-form/README.md`](evidence/S-1/apk-form/README.md)「验收实测」节，t48）；**真机与兼容矩阵待定**：360dp 窄屏/触控目标未取证、Chromium 兼容矩阵未取证（本次仅 WebView 149 单版本）、完整建会话（选工作区→会话记录）未走通。证据 [`evidence/S-1/webview-smoke/README.md`](evidence/S-1/webview-smoke/README.md)、[`evidence/S-1/apk-form/`](evidence/S-1/apk-form/)。**D-4 已由用户 2026-12-23 拍板：APK `minSdk = 31`（Android 12）→ 已被 D-11（2026-12-27）取代：APK `minSdk = 34`（Android 14）/`targetSdk = 36`**；本手册后续只补 Chromium 内核兼容矩阵与降级行为证据，不再由 S-1 定 minSdk。 引擎 native 的 NDK 目标 API 26 是编译参数，不因 D-4 重编。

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
4. **Chromium 门槛（D-4 已拍板后的兼容矩阵取证）**：在 Android 14+／APK minSdk 34 基线上（D-11 已取代原 12+/31 口径），用可控 WebView 内核版本（目标 120+、130、最新 stable；可回退的旧内核用于降级行为）记录启动、核心链路与首个崩点，核对 FR-UI-10 低内核提示与只读降级。**不再由本步骤定 minSdk**；兼容矩阵或旧内核问题回负责人评估降级/引导升级/兼容修复，不自行改拍板，也不把系统 API ≥31 当作内核 ≥120。
5. **动态客户端插件**：装一个 clientBundle（index-inject 只读区块）验证注入路径（为 T403 摸底）。

## 通过标准（全部满足）

- [ ] 首页 + 会话列表 + 发消息三条主链路渲染正常，console 无未处理异常 —— **差距（t48 判定）**：首页 ✓（真实产品首屏 DOM，`evidence/S-1/apk-form/00-run-capture.md:38`）、会话列表 ✓（`/api/session/list` 200 + DOM 渲染，`00-run-capture.md:37`）、console 无未处理异常 ✓（consoleErrors=0，`00-run-capture.md:33`）；**发消息未取证**——t23 捕获内无发消息（mock SSE）步骤，缺口＝发消息链路证据。
- [ ] 360dp 窄屏无溢出，触控目标达标 —— **差距**：未取证。t23 跑在模拟器默认尺寸，无 360dp 窄屏模拟、无触控目标 <44dp 测量；缺口＝窄屏/触控取证。
- [ ] Chromium 兼容矩阵与低内核降级行为记录在案（~~D-4 已拍板 minSdk 31~~ → D-11 后 minSdk=34，不等待本项；旧内核不得写成兼容达标） —— **差距**：未取证。t23 仅 WebView 149（API 37.2）单版本；目标 120+/130/旧内核降级矩阵均未跑；缺口＝兼容矩阵取证。
- [x] 动态插件注入路径走通（或明确记录为 T403 风险） —— **按备选口径勾选（t48）**：插件包资源 200 已证加载（1.98MB + 890KB，`evidence/S-1/apk-form/00-run-capture.md:37`），但 `index-inject` 只读区块的专门注入探针未跑——**明确记录为 T403 风险**，待专门探针补证。

## 设备项 · hello-addon dlopen / N-API 解析用例（归 S-1/S-2 设备线）

T001 在 Windows 构建机无法 dlopen Android arm64 ELF（无设备、无模拟器）；T001 evidence 只到「arm64 addon 编译 + N-API 符号在 `libnode.so` 导出表逐一对齐」的静态/链接期证据。本用例在设备上补足运行期验证。**详细命令、原始输出槽位与判定表见 [`evidence/S-1/README.md`](evidence/S-1/README.md)；当前真机/模拟器未接入、用例待执行，不预填结果。**

- **环境要求**：arm64-v8a 真机（首选）或 arm64-v8a 系统镜像的模拟器，**产品 APK 支持基线为 Android 14+（API 34–36，D-11；原 D-4 口径 Android 12+/31 已被取代）**；`API ≥26` 是引擎 native 的 NDK 编译目标，不是 APK 可安装下限。`adb` 可连；T001 最终交付的 `libnode.so` + 正确链接的 `hello-addon.so` + 能加载 libnode 的 arm64 Node 运行时载体就位。x86_64 模拟器不算 arm64-v8a 结论。**2026-12-23 状态**：T001 arm64 构建机产物已出，但 R4 探针暴露的链接缺陷归 T001-L（t9）且尚未落仓，不能把现有 T001 探针写成可交付；arm64 设备 dlopen/运行期仍待真机；模板 [`evidence/S-1/README.md`](evidence/S-1/README.md) 保留。
- **执行命令（概要）**：把 `libnode.so`、`hello-addon.so`（在设备上复制为 `.node` 供 Node 加载）与 T001 的 arm64 Node 运行时推到 `/data/local/tmp/dsh-s1-hello/`；在设备上用该运行时 `require('./hello-addon.node')`（内部 `process.dlopen`）加载并调用 `hello()` / `version()`，原样保存 stdout/stderr、退出码与 logcat。完整可复制命令见模板 §3；若只交 `libnode.so` 无直接运行时，改用调试壳 harness 并如实记偏差。
- **判定**：dlopen 成功（无 `ERR_DLOPEN_FAILED`/`dlopen failed`/`UnsatisfiedLinkError`）、运行期无 `cannot locate symbol`/`undefined symbol` 且 T001 导入清单中的 N-API 符号（版本查询如 `napi_get_version`/`napi_get_napi_version` 等，以实际导入清单为准）全部解析、`hello()` 返回 `world`、`version()` 返回 `napi <major>` 并记录实测版本、退出码 0 无原生崩溃 → 本用例 Go；**任一失败即本用例 No-Go**，保存 stderr/logcat/tombstone 回 T001 排查。数值/版本阈值留空待实测，模板不预设。
- **边界**：只验证设备运行时能 dlopen 并调用 N-API addon，是 S-1/S-2 共用最小前置；**不等同于 S-1 WebView 主链路或 S-2 整引擎 hello-node**，其 Go 不自动放行 S-1/S-2。

## CSS 能力双通道探针（M1 复用，t16）

取证脚本与原始结果见 [`tools/s1-webview-host/`](tools/s1-webview-host/) 和 [`evidence/S-1/webview-matrix/README.md`](evidence/S-1/webview-matrix/README.md)。在目标 WebView 的 DevTools 上下文里，对**同一个完整条件**做两次判断：`CSS.supports(condition)` 与注入 `@supports <condition>` 后读取计算样式是否生效；两者不一致才记 anomaly。还必须带正/负控制（合法/非法声明或已知真/假选择器），否则“两边都 false”可能只是探针写法不对。

```js
// ✅ 单参数：一个完整的条件字符串
CSS.supports('selector(:has(*))')
CSS.supports('(container-type: inline-size)')
CSS.supports('(width: 10cqi)')

// ❌ 两参数不是 selector 查询的正确重载；124 与 149 实测全为 false（假阴性）
CSS.supports('selector(:has(a))', 'a')
CSS.supports('selector(:has(*))', '*')
CSS.supports('selector(&)', 'a')
```

`at-rule(@property)` / `at-rule(@layer)` 也不是可靠的 `CSS.supports` 条件：124 实测返回 false，但 `@property`、`@layer` 的 CSSOM 解析与计算样式均生效。at-rule 类特性应校验行为（规则类型 + computed style），不要拿上述诊断值当不支持或降级依据。

本卡两样本（Android 15 / WebView 124.0.6367.219，Android 17 / WebView 149.0.7827.5，均 x86_64 模拟器）控制全部通过、17/17 一致；`round()` 与 `text-autospace` 仅在 124 缺失，其余被测项两端工作。**这只是一张两行样本矩阵，不是完整 Chromium 门槛，不用于重开 D-4 minSdk 拍板（该拍板已被 D-11 取代为 minSdk 34），也不能推导最低内核版本。** 真实 Host 首屏/核心流程、API 31–34/36（D-11 后下限 34，31 样本不再属支持矩阵）与真机 OEM WebView、软键盘/触控目标仍未验收；t6 的“Host 阻塞，未判定”继续有效。

## 证据

`spike/evidence/S-1/`：截屏（每步一张）、console 导出、WebView UA 版本、内核兼容矩阵与降级行为记录（D-4 拍板登记见 `docs/decisions/D-3-engine-delivery.md` §7）；hello-addon 设备用例按 [`evidence/S-1/README.md`](evidence/S-1/README.md) 归档（模板待填；2026-12-23 仅有主机侧替代，不等于真机运行）。

## 失败处理

- React 19 需要新语法而 WebView 内核太旧 → 请上游调 vite target（记入上游对齐表），保留低内核提示/兼容降级，或切备选；**~~D-4 minSdk 31 已拍板，不在测试中自动抬高或回退~~ → D-11（2026-12-27）后 minSdk=34 已拍板，不在测试中自动抬高或回退**，新证据回负责人复评。
