# DSHA（WebUI 承载版）产品需求文档 PRD

| 项 | 内容 |
|---|---|
| 代号 | **DSHA**（DeepSeek Harness Android 缩写；原代号「DSHA」已弃用作项目名，见 D-8）· 内部模块名 `dshdroid-web` |
| 版本 / 状态 | v0.12 · 产品设计基线 + **真机实施快照（2026-12-27）** · t80–t88 已落地并在真机验收的能力以 §0.1 为准，未列出的设计条目仍是规划口径 |
| 作者 | Lynch · 千问办公(QwenWork) 协助整理 |
| 日期 | 2026-12-21 |
| 参考项目 | [jackwener/DSH-Android](https://github.com/jackwener/DSH-Android)（Apache-2.0，v0.3.11 / versionCode 29，engine=dsh 0.2.2-rc.5 · Node 24.22.1）；**复用方式已定：不 fork，新建仓库 + 按模块移植**（见 §4.2 AD-11） |
| 上游引擎 | [deepseek-ai/deepseek-harness](https://github.com/deepseek-ai/deepseek-harness)（MIT）；**引擎基线已定：`@deepseek-ai/dsh` 0.3.0-rc.4**（见 §4.4，含 0.2.2-rc.5→0.3.0-rc.4 的迁移台账与补丁实测） |
| 配套文档 | `DSH-WebUI-Android-开发计划.md`（同目录） |

---

## 0.1 实施快照（2026-12-27，t80–t88）

> 设计基线写于 M0；下列行为已在 `origin/main` 落地并有构建/真机证据。与旧设计描述冲突时，本节的已实现口径优先；未列出的能力不因此视为已实现。

| 主题 | 已实现口径 | 验收依据 |
|---|---|---|
| 应用身份与窗口 | 桌面/最近任务显示名为 **DSHA**；`MainActivity` 使用 `Theme.Material.Light.NoActionBar`，Web 内容上方不再有原生深色标题栏。页面内 dsh 自身按钮、系统状态栏不在此项范围 | `2c04eed`；真机截图 `t86-fresh-main.png`、`t88-ready.png`（构建产物，未入库） |
| 引擎入口与官方账号登录 | `EngineService` 把 `android/host/listen` 的入口在进程内直连 UI，广播与 `lastEntryUrl` 轮询保留兜底；OAuth 授权页在 overlay WebView 内完成，对官方授权源放行脚本/连接，不放宽业务页面 CSP；入口脚本的 `DSH_CLIENT_VERSION` 在构建时内联 | `db7a94c`；真机完成官方 DeepSeek 登录并到达主界面，随后重启仍为已登录 |
| 九个默认插件 | `android/ci/preinstall-plugins.mjs` 在**每次构建**用捆绑 DSH runtime 从 npm 解析九个包的 `latest` 中满足 DSH peer 要求的版本，`--save-exact --ignore-scripts` 装入 staging profile 并随 `engine.zip` 内嵌。t88 的版本见下表。旧安装的 `node_modules` 软链一次性迁为实体目录；升级 seed 默认保留已有 runtime-owned `package.json`、lockfile、`node_modules` 与用户在运行时的安装/更新，不重新覆盖成构建时刻的版本 | `d3cc6b5`；JVM `HomeSyncCheck` 55/55；`t88` 构建报告及真机已安装清单 |
| billion-context 压缩代理 | 引擎预加载 `android/preload/android-env.cjs` 把 HOME 指向 app 私有 `DSH_HOME`，将 `TMPDIR/TEMP/TMP` 与 `os.tmpdir()` 指到其私有 `tmp`，并设置 `BILLION_CONTEXT_NODE=<nativeLibraryDir>/libbili_node.so`。该 `.so` 由 `android/jni/node_runner.c` 生成，以同一 APK 的嵌入式 Node 启动插件拥有的子进程。官方插件因此从「未绑定代理」降级态转为运行态，ACP 代理监听 `127.0.0.1:18787`，设置页显示正常统计 | `2c04eed`；`acp-proxy` 启动与 `/bili/origin` 就绪日志；真机设置页截图 `t86-settings-tabs.png`、`t86-bili-ui-1.png` |
| Web 插件市场内安装 | 设备无需系统 pnpm。构建时把宿主同版本 pnpm CLI 分发复制进引擎 `node_modules/pnpm`；preload 通过公开 `runCli(options)` 的 `packageManager` 注入 `{command: libbili_node.so, args: [pnpm.mjs], env: …}`，同时把 `process.execPath/process.argv[1]` 校正为 runner 与无扩展名 `bin/dsh`，使 dsh-market 的回调子进程再次加载预加载。真实市场 UI 能下载、装包、刷新并热加载 | `812b84b`；t88 在 fresh engine 上从 `Installed (8)` 安装临时验收插件 `dsh-plugin-save-token@2.4.1` 到 `(9)`，引擎日志 `save-token v2 loaded`；再从市场卸载回 `(8)`，`package.json`/`node_modules` 无残留 |

t88 构建时解析并装入的九个默认插件：

| npm 包 | 版本 | npm 包 | 版本 |
|---|---:|---|---:|
| `dshmarket` | 1.89.1 | `dsh-skin-market` | 0.1.88 |
| `@nanmicoder/dsh-agent-teams` | 0.1.34 | `dsh-claude-style` | 0.24.0 |
| `@device1999/dsh-session-archive-delete` | 0.1.4 | `dsh-better-sidebar` | 0.36.0 |
| `billion-context` | 0.1.219 | `dsh-help-me-to-ask` | 1.0.5 |
| `dsh-subagent-models` | 0.1.5 | | |

**边界与残余项**：表中的版本是 t88 **构建报告**的解析结果，不是永久锁定；重新构建会请求 npm，上游发布可能改变产物，离线/锁版 CI 尚未实现。九个包与用户在市场安装的第三方插件仍以应用权限运行且可启动 Node 子进程，隔离边界见 `SECURITY.md` §8。真机结论来自本轮连接的 `d25353bb` 设备与截图/日志，不等于全机型矩阵通过；Shizuku、自连 ADB、OTA、保活 6h、正式签名发布链等未在本轮验收范围内。实现与提交对应见 `android/README.md`、`docs/ARCHITECTURE.md` §7。

---

## 0. 术语

| 术语 | 含义 |
|---|---|
| **DSH / dsh** | DeepSeek Harness，agent 引擎，npm 包 `@deepseek-ai/dsh`，profile 由 Cordis 插件组合包叠加 |
| **DSH-Android** | 参考实现：把 dsh 跑在安卓上的社区 App，纯原生 Compose UI |
| **DSH Web** | dsh 官方浏览器形态：`dsh --profile web`，由 `@deepseek-ai/dsh-web-app` 提供 HTTP 服务与前端 |
| **本项目 / DSHA** | 本 PRD 描述的 App：**本地跑 dsh Web 形态 + App 内 WebView 承载 UI + 安卓设备能力桥**（项目名与 App 名统一为 DSHA，见 D-8） |
| **壳（Shell）** | App 的原生部分：进程管理、WebView 容器、权限页、引擎升级、能力实现 |
| **引擎（Engine）** | `:engine` 进程内的 Node 24 + dsh Web profile + 安卓适配插件 |
| **能力桥（Bridge）** | `DSH_BRIDGE_FD` socketpair 上的换行分隔 JSON-RPC 2.0（双向），引擎↔壳的唯一设备通道 |
| **engine.zip** | 纯 JS 引擎包（npm 树 + bundle + patches 产物），可 OTA 替换；按 D-3，**首发**出厂包随 APK 内嵌，后续仍可独立 OTA |
| **Shizuku / 自连 ADB** | 两条 shell（uid 2000）身份通道，解锁 `setting_put`、`adb_shell`、后台屏等能力 |

---

## 1. 背景与机会

### 1.1 上游现状（已核实的事实）

**DSH-Android 的取舍**：它把 dsh 以 `--profile android` 嵌进 App 进程（`libnode.so` 经 JNI 在 `:engine` 前台服务里启动，不用 proot/Termux），**没有开任何 HTTP 服务**（账号 OAuth 的 127.0.0.1 回调除外），对话/轨迹/审批/插件管理/设置全部用 Kotlin + Compose 复刻了一遍。它给自己划了一条硬边界——`js/packages/plugin-extensions/precheck.js` 把下列服务列为 `ANDROID_UNAVAILABLE_SERVICES`：

```
connection, sessionController, workspaceRegistry, webServer, webserver, modules,
jobController, terminalController, workspaceFiles, directoryPicker,
pluginInventory, webStartup, settingsController, fileUploads
```

任何声明 `inject` 这些服务的插件在安装时被拦下并标记为 `webOnly`。为了在手机上给插件一个 UI，DSH-Android 另造了一套受限的**原生面板协议** `androidPanel` + `android/ext/page/*`（ENGINE-CONTRACT §2.9 / PLUGINS-CONTRACT §9），只允许 Column/Card/Switch/Input/Choice/Button/Progress 等控件，明确写："no WebView, no plugin code in the app"、"not charts, graphs, diffs or wizards; those stay web-only"。

**结论**：DSH-Android 的能力层很强（读屏、Shizuku、自连 ADB、后台屏、自动化、60+ 设备工具），但它的 UI 层是与 dsh Web **平行演化**的复刻品。凡是依赖 Web 服务的插件（皮肤市场、设计/评审类、可视化类插件）在手机上装不上或只能降级；插件作者要维护两套 UI；本项目想做的产品也拿不到 dsh 官方 Web 前端的持续演进。

### 1.2 机会：把 dsh Web 形态原样搬进手机

dsh 官方 Web 形态在 npm 上是**完整可安装**的（本次实测）：

| 包 | 版本 | 说明 |
|---|---|---|
| `@deepseek-ai/dsh` | 0.3.0-rc.4 | `dsh --profile web --port 8080`；`dsh` 的 `dependencies` 已内含 `@deepseek-ai/dsh-web-app` |
| `@deepseek-ai/dsh-web-app` | 0.3.0-rc.4 | 浏览器平面 bundle：`dsh-base` 之上的 patch 层 + 运行时胶水（dist 服务、web-surface 提示、URL 打印） |
| `@deepseek-ai/dsh-web-frontend` | 0.3.0-rc.4 | **已构建的 Vite dist**（`dsh-web-app/lib/index.js:78` 正是解析它的 `dist/index.html`）：**2.53MB / 21 文件**，单个 `assets/index-*.js` chunk + CSS + 图标 + `manifest.webmanifest` + woff2 字体，含 `<meta name="viewport" content="width=device-width, initial-scale=1">`，BSD-3-Clause |

> **关键结论**：`@deepseek-ai/dsh` 的 `dependencies` 里**已经包含** `@deepseek-ai/dsh-web-app`（同版本锁定），后者带出前端 dist —— 也就是说 `npm i @deepseek-ai/dsh` 之后 `--profile web` 就可用，**不需要额外的前端构建**，引擎包体积只多约 2.5MB。这决定了本路线的成本结构。
| `@deepseek-ai/dsh-host-webserver` | 0.3.0-rc.4 | 监听/路由/准入/gzip/index 注入；配置 `host`(仅本机字面量或具体网卡，**明确拒绝未指定地址**)、`port`(0 = 系统分配)、`tls`、`compression`；Web 组合默认 `127.0.0.1:3080` |

也就是说：**"在手机上跑一个能对外提供 UI 的 dsh" 在产品形态上不是 fork，而是换一个 profile**——把 DSH-Android 的能力层 + 权限层搬过来，把它的 Compose UI 层换成官方 dsh Web UI。而且这个生态是真实且活跃的（npm 实测）：`dsh-dream-skin`、`@smalltailqwq/dsh-client-ui-skin-deep-whale-manager`（自述"Find it under Settings → …"）、`dsh-ui-tweaks`（"在设置面板中实时调整对话界面"）、`dsh-opencode-palette`、`open-sea-skin`、`dsh-550c-skin` 等一批改皮肤/面板类插件，其 UI 都挂在 **dsh Web 的设置面板 slot** 上——在手机 App 里它们目前一律不可装（`needs-web-services`），这正是用户诉求的直接来源。

顺带一个好消息：DSH-Android 锁定的 dsh **0.2.2-rc.5 依赖树里已经带着 `@deepseek-ai/dsh-web-app`、`@deepseek-ai/dsh-web-frontend`（前端 dist）、`@deepseek-ai/dsh-host-frontend-static`、`@deepseek-ai/dsh-plugin-market`、`@deepseek-ai/dsh-terminal`**（`js/engine/package-lock.json` 可查）。也就是说**现有引擎包里已经躺着整套 Web 平面与前端产物**，只是 `bundle-android` 主动把 `connection` / `workspace` / `file-upload` 等行关掉了；本路线的主要工作量在"关掉错误的行、打开正确的行 + WebView 载体 + 系统权限桥"，而不是搬运前端资源。升级 dsh 版本因此也不是本路线的前置条件。

收益：

1. **插件生态一次性对齐桌面** — 皮肤市场这类只认 Web 服务的插件终于可以装、UI 就在 dsh 原生设置页里显示（用户已明确提出这个诉求）。
2. **不再复刻对话/轨迹/审批/插件管理/设置**，UI 迭代跟随上游（dsh 每两周一个 rc）。
3. **同一套 UI 可以手机/平板/桌面网页三处出现**，且 App 只是"载体"之一（官方 Desktop 也是载体）。
4. 用户已定的产品框架：**本地引擎 + WebUI 展示 + Shizuku 增强 + 与 DSH-Android 对齐的权限页 + 引擎升级页 + 沿用 dsh Web 原生设置页 + 我们的设置以独立标签页形式并入**。

### 1.3 为什么这件事不容易（本 PRD 要解决的问题域）

| 难点 | 说明 |
|---|---|
| Android 运行时限制 | targetSdk≥29 只能 exec `nativeLibraryDir` 里的 `lib*.so`；`AT_SECURE` 让 Node 忽略 `NODE_OPTIONS` 等环境变量；无 bwrap/landlock/seatbelt 沙箱 |
| 原生扩展无法 OTA | Android 14+ 禁止从应用目录 `dlopen` 未随 APK 分发的 `.so`，因此 `libnode.so`/`librg.so` 及任何 native addon 只能随 APK 版本升级 |
| 端口暴露面 | 同机其他 App 可以连 `127.0.0.1:<port>`；dsh Web 拥有 shell / 文件 / 全部设备工具，必须有 token + Origin/Host 校验 + 每次启动随机端口 |
| WebView 与浏览器的差异 | 无 Service Worker/PWA 安装、`<input type=file>` 需接管、无 `showDirectoryPicker`（目录选择要回落）、软键盘与视觉视口、剪贴板权限、WebView 内核版本随系统 |
| 权限流必须原生 | 无障碍/通知使用权/悬浮窗/电池优化/所有文件访问只能跳系统页；`RECORD_AUDIO`/短信等运行时权限需要 Activity 上下文（`ACTION_MANAGE_*` + `RequestMultiplePermissions`） |
| 引擎版本耦合 | 引擎（dsh + bundle + 我们的插件）与壳（能力桥、profile 模板、升级清单）必须协商协议版本：DSH-Android 的 patch 层（25 个）、`android/ext/*` 扩展方法都依赖 dsh 具体 minor 版本 |

---

## 2. 目标与非目标

### 2.1 产品目标

| # | 目标 | 可验证判据 |
|---|---|---|
| G1 | 单 APK 在安卓手机上跑完整的 **DSH Web**，UI 通过 App 内 WebView 呈现，无需 root / Termux / 电脑 | 安装后首启 → 30 秒内可发消息并看到回复；App 内不需外链浏览器 |
| G2 | 与 DSH-Android 对齐的**设备能力**：读屏 / 点按 / 输入 / 文件 / 通知 / 系统设置 / 短信 / 剪贴板 / 自动化，Shizuku 与自连 ADB 增强 | 能力组与风险分级表（§6.3）与 DSH-Android 一致；`adb_shell`、`setting_put`、后台屏在 Shizuku 就绪时可用 |
| G3 | **权限配置页与 DSH-Android 一致**（同一套 14 项 + Shizuku 卡 + 自连 ADB 卡 + 保活引导 + 通知 App 白名单） | §6.5 的 FR-PERM-* 全绿；国产 ROM 体检覆盖 |
| G4 | **引擎可自升级**：在 App 内检查/下载/校验/切换/回滚 dsh 引擎（纯 JS 层） | §7 全部 FR-UPG-*；升级失败可回退且会话不丢 |
| G5 | **沿用 dsh Web 自己的设置页**，插件（皮肤市场等）UI 正常显示 | §6.7 FR-SET-1：安装一个 Web-only 插件，其设置项出现在 dsh Web 设置内 |
| G6 | 我们的设置以**独立标签页**并入设置界面，不侵入 dsh 原生设置内容 | §6.7 FR-SET-* |
| G7 | **Shizuku + 无障碍授权后进行手机操作**（桌面端 cua/computer-use 的安卓等价能力，**新增能力项**，2026-12-23 用户目标复核登记，见 D-8） | FR-CAP-7；需规划 spike（新增）+ M1+ 里程碑落点；集成方式（Shizuku 集成路径、无障碍服务形态）留 M1+ 规划，本 PRD 不代拍技术方案 |
| G8 | **后台运行、定时任务唤醒 app 照常跑**（2026-12-23 用户目标复核登记，见 D-8） | S-5 保活实测通过（含 OnePlus OxygenOS 保活策略纳入实测范围）；FR-AUTO-1 后台自动化 24h 漏跑率 ≤2% |

> **目标复核登记（2026-12-23 19:53 用户，D-8）**：用户原话要点——成品 APK 装到手机后「**像在电脑上使用 dsh 桌面端一样**」：① 可安装插件和皮肤（既有 G5 范围，确认口径）；② 可利用 Shizuku 及无障碍授权后进行手机操作（**新增能力项**，桌面 cua 的安卓等价物）；③ 最好支持后台运行，让定时任务能唤醒 app 照常跑（对应 S-5 保活，OnePlus OxygenOS 保活策略纳入实测范围）。三条均登记为需求项，Shizuku 集成方式与无障碍服务形态**不代拍技术方案**，留 M1+ 规划。

### 2.2 非目标（本期不做）

- ❌ 不做 Root 模式、不做 proot/Termux 内置发行版（可选 `termux_run` 复用用户自己的 Termux，与 DSH-Android 相同）。
- ❌ 不 fork dsh、不改 dsh 源码（只用 profile / bundle patch / 插件 / 构建期补丁，与 DSH-Android 同路子）。
- ❌ 不在本期做远程 SSH 主机模式（DSH-Android 的设置 → 远程主机功能，列为 P2）。
- ❌ 不面向 x86_64 用户设备发布、不做 32 位、不支持 Android 13（API 33）及以下（D-11：最低 Android 14 / API 34，2026-12-27 用户拍板，取代 D-4 的安卓12口径）；不做 Google Play 分发（能力组合决定了不可上架 Play）。**U-1 已拍板（用户 m01236，2026-12-23）：arm64+x86_64 双 ABI 同进首发 APK**（旧「x86_64 仅开发/CI/模拟器、首发是否纳入待 U-1」口径作废）；T001-X64 的 x86_64 产物进入首发包体，安装后磁盘占用口径见 §4.6 U-3（待 t14 出数后提请用户）。
- ❌ 不自建模型代理或中转计费；不做账号体系（DeepSeek OAuth 登录 + 用户自带 API key）。
- ❌ 不重写 dsh 的对话/轨迹 UI（这是本项目相对 DSH-Android 的立项目标）。

### 2.3 成功的判据（发布后 4 周）

| 指标 | 目标 |
|---|---|
| 首启到首次成功对话 | P50 ≤ 60s（含授权），失败率 ≤ 3% |
| 引擎崩溃率 | ≤ 0.5% 会话/次；熔断（10 分钟 3 次）触发率 ≤ 0.2% 设备/天 |
| 冷启动到可交互 | P50 ≤ 5s，P90 ≤ 9s（DSH-Android 基线约 5s，本项目多一次 WebView 首屏） |
| Web-only 插件安装成功率 | ≥ 90%（测试集：皮肤市场 + 任意 3 个依赖 `webServer` 的插件） |
| 引擎升级成功率 | ≥ 99%（含失败自动回滚后仍可用） |
| 后台自动化 24h 触发漏跑率 | ≤ 2%（开启保活引导后） |

---

## 3. 目标用户与核心场景

### 3.1 Persona

| Persona | 描述 | 关键诉求 | 反感 |
|---|---|---|---|
| **P1 极客用户**（DSH 现有 Web/桌面用户） | 会用 Shizuku/无线调试，装过 dsh 插件市场插件 | 手机上要"和电脑上一样"的 dsh，能装插件、能换皮肤 | 功能被阉割、要连电脑才能激活 |
| **P2 效率用户** | 想让 AI 代填表、整理文件、读群聊、自动打卡 | 说人话就能干活；授权流程别绕 | 反复跳系统设置、任务半途要我接手 |
| **P3 开发者/插件作者** | 写 dsh 插件，想在手机验证自己的 UI | 手机 = 一台能跑 WebUI 的最小 Linux 设备；插件 UI 直接在 App 里显示 | 需要为手机再写一套 UI |
| **P4 尝鲜用户** | 看到"免 root 手机 Agent"想试 | 装完就动、别吓我 | 权限墙、"已屏蔽有害应用" |

### 3.2 核心场景（Job Story）

1. **JS-1 装好就用**：我在手机浏览器下载安装 APK → 打开 → 登录 DeepSeek / 填 API key → 说"列出下载目录里最大的 5 个文件" → 直接在 App 内 WebUI 里看到结果与文件卡片。
2. **JS-2 它操作我照常用手机**：我派"帮我在 12306 订明早去上海的票"，我在 WebUI 里点授权，看到读屏轨迹（浏览器平面原生能力）；配好 Shizuku 后它走虚拟屏（后台屏），我锁屏继续做别的事。
3. **JS-3 装 Web-only 插件**：我在 dsh Web 的插件市场装「皮肤市场」→ 换主题 → 它的控制面板出现在 **dsh 设置页里**，App 不需要为它做任何适配。
4. **JS-4 手机专属权限**：Agent 第一次要读屏 → WebUI 里出现"需要无障碍"卡片 → 点「去开启」跳到系统无障碍页 → 回来自动继续；也可从原生「权限」标签页一次性开完。
5. **JS-5 升级引擎**：设置里看到 "DeepSeek Harness 0.3.0-rc.4 → 0.3.1 可用（24MB）" → 点升级 → 校验 SHA-256 + 签名 → 空闲时重启引擎 → 新特性可用；如果起不来，自动回滚到旧版本并告诉我原因。

### 3.3 与 DSH-Android 的定位差异

| 维度 | DSH-Android | DSHA（本项目） |
|---|---|---|
| UI 层 | Kotlin/Compose 复刻（含 `androidPanel` 受限面板） | dsh 官方 Web 前端（WebView 承载） |
| 插件 UI 兼容 | 仅纯 JS + 不依赖 Web 服务的插件；受限面板 | 官方 Web 平面插件（皮肤市场、可视化、diff、向导类） |
| 设置 | 自绘 9 个 section | dsh 原生设置页 + 我们的原生标签页 |
| 引擎形态 | `--profile android`，无 HTTP | `--profile web`（本地 loopback + token），仅本机能连 |
| 更新 | App 内更新 APK（dsh 版本随 APK） | **APK 更新 + 引擎热更新双通道**（本项目新增） |
| 后台自动化 | 原生 TriggerHub | 复用 App 侧 TriggerHub（不依赖 WebView 存活） |
| 远程主机 | MINA SSHD 驱动电脑 dsh | P2 |

---

## 4. 总体方案

### 4.1 架构

```
┌────────────────────────────── :main 进程（Kotlin 壳） ──────────────────────────────┐
│ ShellActivity        WebView(WebUI 宿主)   DshWebChromeClient   Bridge(JS↔Kotlin)   │
│   ├ Tab: 对话/工作区  = dsh Web 前端（http://127.0.0.1:<rand>/?token=…）              │
│   ├ Tab: 设置         = 内嵌 dsh /settings（沿用原生设置页） + 我们的标签页            │
│   ├ 原生页: 权限助手 / 引擎升级 / 自检诊断 / 首次引导                                  │
│ CapabilityHub（设备工具）─ TriggerHub（自动化）─ EngineManager ─ EngineUpdater        │
│ Services: DshAccessibilityService · DshNotificationListener · 输入法 · 悬浮球 · 磁贴 │
│ Platform: ShellAccess(Shizuku) · LocalAdb(自连无线调试) · SecretStore(Keystore)      │
└───────────────┬────────────────────────────────────────────┬────────────────────────┘
       AIDL: start(fd) │                             socketpair DSH_BRIDGE_FD
┌───────────── :engine 前台服务（specialUse） ──────────────  │  （JSON-RPC 2.0，双向）
│ libdshengine.so → Node 24 (bionic) → dsh --profile DSHA                       │
│   bundle: dsh-base + dsh-web-app + @dshdroid/bundle-mobile(android)                  │
│   plugin: android-device(能力桥) · guard(hardline/预算) · android-host(设置/引擎状态) │
│   rows:   @deepseek-ai/dsh-web-frontend(dist 静态) · host-webserver(127.0.0.1:0)     │
│ 子进程: /system/bin/sh · toybox · rg(librg.so) · pnpm(插件安装)                       │
└──────┬───────────────────────────────────────────────────────┘
       │ HTTPS（DeepSeek API / 模型服务）      │ OTA（engine.zip 清单与产物）
   Shizuku 用户服务(uid 2000, 可选) · 本机 adbd(无线调试)
```

**要点**

1. **引擎不再走 stdio SDK**：壳不是 SDK 客户端，UI 状态全部由 dsh Web 前端自己管理（会话、事件、审批、轨迹）。壳只需要三样东西：**引擎生命周期**、**能力桥**、**原生授权/系统交互**。这是与 DSH-Android 最大的结构性差别。
2. **Web 服务器只绑 `127.0.0.1`，端口由系统分配（`port: 0`）**，URL 带一次性启动 token；`host` 明确写死为回环字面量，`trustedHosts` 只加 `127.0.0.1:<port>` 与 `[::1]:<port>`。
3. **能力桥保留 DSH-Android 的既有协议**（`capability/list` / `capability/invoke` / `capability/cancel`），因此 `@dsh-android/plugin-device`、Kotlin `CapabilityHub`、Shizuku/ADB 通道可以近乎原样移植。
4. **WebView 不直连文件、不做全量 `shouldInterceptRequest` 代理**（SSE / 长轮询 / WebSocket 升级会被截断），走真实 loopback HTTP。
5. **两条更新通道**：APK（含 `libnode.so`、`librg.so`、WebView 兼容基线）与 engine.zip（纯 JS 引擎树），彼此独立、版本矩阵由清单声明。
6. **我们的设置项以原生页为主**（因为必须跳系统设置/申请运行时权限），并在 dsh Web 设置页里注入一个入口卡片/独立区块指向它（可选增强，见 FR-SET-4）。

### 4.2 关键设计决策（AD）

| ID | 决策 | 选项与取舍 | 结论 |
|---|---|---|---|
| **AD-1** | UI 承载方式 | (a) 继续用 Compose 复刻（DSH-Android 路线）→ 与 Web 插件生态永久分叉；(b) WebView 加载 dsh Web → 拿到全部官方能力，代价是系统权限流必须另外做 | **(b)** |
| **AD-2** | 引擎 profile | (a) 直接 `dsh --profile web`：会用 `open` 命令打开浏览器、`--host 0.0.0.0` 语义、Desktop 默认值；(b) 新增 `DSHA` profile 模板：叠 `dsh-base` + `dsh-web-app` + `bundle-mobile`（关 `otel`/`plugin-manager` 延迟挂载/关掉 `tool-terminal` 等无 native 支撑的行，插 `android-device`/`android-host`/`guard`） | **(b)**，与 DSH-Android 的 `bundle-android` 同构，dsh 仍零 fork |
| **AD-3** | 引擎↔壳通道 | (a) App 继续当 SDK 客户端（stdin/stdout）+ 同时跑 Web：两个客户端抢同一份会话状态，双写风险；(b) 只留能力桥（socketpair）+ 一条**控制副通道**（同 socket，`android/*` 方法） | **(b)**。壳不再解析 `session.event`，Room 事件表取消；仅需 `android/host/*` 取状态（引擎版本、待审批数、活跃会话数）用于通知与体检 |
| **AD-4** | 前端产物从哪来 | (a) 依赖 npm `@deepseek-ai/dsh-web-frontend` dist 打进 engine.zip（实测 2.53MB，随引擎一起升级）；(b) 自己 clone 仓库构建 vite（维护负担）；(c) 指向公网官方站点（离线不可用、隐私、断网白屏） | **(a)**；(c) 仅作为"远程主机"扩展场景且默认关闭 |
| **AD-5** | 权限页归属 | (a) 全塞进 Web 设置页 → 无法跳系统页/申请运行时权限，体验断裂（且无障碍/通知使用权是受限设置）；(b) 原生页 `手机权限` 1:1 对齐 DSH-Android + Web 里放"仍缺 3 项权限"横幅与深链 | **(b)**：`dshdroid://permissions#<id>` 深链双向打通 |
| **AD-6** | 我们的设置放哪 | (a) 独立原生「设置」Activity；(b) 在壳内底部 Tab「设置」内做多标签：`引擎` / `设备权限` / `数据与存储` / `关于`，同时把「打开 DSH 设置」深链到 Web `/settings` | **(b)**：满足"沿用 dsh 原生设置页 + 我们的设置作为独立标签页"的诉求 |
| **AD-7** | 引擎升级范围 | (a) 只升 JS 引擎（engine.zip）；(b) 连 `libnode.so` 一起 OTA → Android 14+ 禁止从应用目录加载未随 APK 分发的 `.so`，且绕开 Play/系统校验，安全与合规双雷 | **(a)**；壳在升级页明确"引擎运行时（Node/原生库）随 APK 更新"，Node 大版本变更时引导升 APK |
| **AD-8** | 后台自动化 | (a) 交给 dsh 的 `schedule` 行（Web 平面有 `dsh-schedule`）→ 引擎被空闲停止后不动，且无法在锁屏下驱动无障碍；(b) 保留 App 侧 TriggerHub（AlarmManager / 事件源 / 规则白名单） | **(b)**，复用 DSH-Android `core/trigger/` |
| **AD-9** | 兼容性 | **minSdk 34（Android 14，D-11 已由用户拍板 2026-12-27，取代 D-4 的 31）、targetSdk 36**；WebView 最低内核要求 Chromium **120+**（低于则只读降级页并提示升级 Android System WebView）；首发 ABI：**已拍板（用户 m01236，2026-12-23）：arm64+x86_64 双 ABI 同进首发 APK**（旧「待 U-1、x86_64 仅开发/模拟器」口径作废）；安装后磁盘占用口径见 §4.6 U-3（待 t14 出数后提请用户，不代拍） | APK 平台基线采纳；双 ABI 已定。注意 APK minSdk 34 与引擎 native 的 NDK 目标 API 26 是两个参数（§4.6） |
| **AD-10** | 上游基线 | ① 先用 DSH-Android 已验证的 0.2.2-rc.5 打通再升版；② 直接 0.3.0-rc.4（Web 平面行齐全、内置插件设置、React 19 运行时、0.2.2 的若干遗留问题已修） | **已决：②直接 0.3.0-rc.4**。实测依据（§4.4-A）：23 个上游补丁中 **4 个随 SDK 通道一起丢弃、1 个（07 profile 模板）改为自带模板**，剩下 18 个里**真正需要重锚的只有 04 / 05 / 13 三个，且失败原因全是"上下文漂移"而非 API 删除**——代价可控，同时省掉"先做 0.2 再删 SDK 通道"的双份返工。新增硬成本：**dsh 0.3 要求 Node ≥24.22.3 → 必须自建 libnode 产物线**（关键路径 T001） |
| **AD-11** | 复用方式 | ① fork DSH-Android 仓库改造；② 新建仓库、按模块移植并注明来源 | **已决：②新建仓库 `DSHA` + 按模块移植**（移植清单与工作量见 §4.5）。理由：我们要删掉的是它最大的一块（`feature/conversation` 4.7k 行、`core/session` 3.8k 行、`feature/extensions` 2.6k 行的面板/权限卡逻辑），fork 会把"不该存在的代码"长期留在树里，且上游仍在快速演化（10 天内 rc.1→rc.4），保持"上游 + 移植来源"双线可追 |

### 4.3 进程与启动时序

```
App 冷启
 └─ 引导检查（首次：登录 → 增强能力(Shizuku/ADB，可跳过) → 权限速览）
     └─ EngineManager.ensure()
         ├─ startForegroundService(:engine) + bindService(BIND_IMPORTANT)
         ├─ IEngineService.start(env)：SDK 不再需要 → 只交Bridge fd ×1 + 控制 fd ×1
         ├─ EngineManager: 校验并解压**随 APK 内嵌的出厂 engine.zip**（assets；D-3）→ files/engine/<sha16>/（新：支持多版本目录，见 §7）
         ├─ node::Start → dsh --profile DSHA --host 127.0.0.1 --port 0
         ├─ 引擎 webserver 绑定 → 控制通道回报 `android/host/listen {port, protocol, entryUrl}`
         │    （entryUrl = 上游 token 载体贡献的签名入口 URL，token 与引擎进程同生命周期）
         └─ ShellActivity: WebView.loadUrl(entryUrl)
```

约束：`node` 每进程只能初始化一次 → 引擎独占 `:engine`，退出即杀进程（同 DSH-Android）；WebView 在端口就绪前显示"引擎启动中 + 进度 + 自检入口"；崩溃按 `RestartPolicy` 1/2/4s 退避、10 分钟 3 次熔断，熔断期间明确提示而不是无限重启。

### 4.4 基线 = dsh 0.3.0-rc.4：迁移台账（已实测）

**A. 构建期补丁实测**：取 0.3.0-rc.4 的 11 个目标包（`dsh-sdk-jsonrpc-server`、`dsh-bash-local`、`dsh-attachment-local`、`dsh-commands`、`dsh-http-proxy`、`dsh-plugin-market`、`dsh-official-bundles`、`dsh-spill-local`、`dsh-util-ripgrep`、`sharp`、`@snnh/dsh-llm-service-lite` 等），把 DSH-Android 的 **23 个补丁按串行顺序**打到这棵树上（`patch -p1 --dry-run` 再应用，看 `.rej`）：

| 结论 | 补丁 | 实测原因 |
|---|---|---|
| **可直接应用** | 02、06、09、12、15、20（+ llm-lite 系列 14/16/17/18/22/23 属 vendored 适配器，与 dsh 基线无关） | 无冲突或仅小偏移 |
| **需重锚（本项目真正要动手的只有 3 个）** | **04 shell-system-bin-sh**、**05 hardlink-copy-fallback**、**13 attachment-dir-sync** | **全是上下文漂移、不是 API 删除**：`dsh-bash-local` 的 `execute(spec)` 上方多了几行；`dsh-attachment-local` 的 `node:fs/promises` import 增加了 `stat`。机械工作，估 2d 含回归 |
| **需重锚但可被取代** | 07 android-profile-template（目标 `dsh-official-bundles` 的行结构已变） | 我们不打这个补丁：由 `bundle-mobile` 自带 profile 模板（首次启动写 `$DSH_HOME/profiles/DSHA`），比塞补丁更干净 |
| **随 SDK 通道一起丢弃** | 10 sdk-extension-methods、11 sdk-prompt-time-zone、21 sdk-prompt-steer、25 sdk-query-plugin-commands（+ `plugin-account`） | AD-3 不用 stdio SDK；其中 11 的时区注入改由 `plugin-guard` 的 prompt section 承担（0.3 已有 time-context 机制，需验证） |
| **待完整树确认** | 01 flock（目标 `@deepseek-ai/node-addon-system` 是 0.1.x 独立版本线，不随 dsh 版本号）、19/24 的第二目标文件（本轮未取样） | M0/S-2 用完整 stage 树复跑一次台账（已固化为 `tools/dsh-upgrade-ledger.mjs`） |

> 口径说明：上表是**部分取样**（11 个目标包 / 23 个补丁）的结论，不是全量流水线跑通；但它足以证明"升 0.3 的补丁代价 = 3 个机械重锚"，并把不确定性收敛到 01/19/24 三处。

**B. 上游升级指南的处置**：工具实测 `(0.2.2-rc.5, 0.3.0-rc.4]` 区间共 **83 条**（比初稿估的 60 条多，口径以 `out/engine-upgrade-report.json` 为准）。下表 **23 条已判定**（11 条真要处理 + 12 条明确不适用/由上游承担），其余 ~60 条需在 T002 里逐条落 `disposition + note` —— **没填完不发 stable 引擎通道**：

| 指南 | 对我们的影响 | 处理 |
|---|---|---|
| `node-24-22-3` | **dsh 0.3 要求 Node ≥24.22.3**；DSH-Android 的预编译产物标签是 `native-node24.22.1-…` | **必须自建并发布 libnode 24.22.3+ 预编译产物**（`native/build.sh` + `prebuilt.sh publish`），列入 M1 关键路径 |
| `session-store-package`、`session-data-package`、`session-construction-data`、`session-state-map`、`session-panel-activities-api` | `ctx.sessionData` 成为会话创建/恢复/fork 入口；`dsh-session` 不再是插件 | `plugin-guard`（fork / title / continuation）与 `plugin-mode` 的移植改造，主要工作量在此 |
| `tool-call-parent` | `ToolExecutionInput.parent` 由 token 变为 `{token,target}` | `plugin-device` 的调用归属与取消传播需改（有单测保护） |
| `tool-registry-roots` | 工具执行包改为"root tool registry"，步内工具条件被 provider 侧工具取代 | `plugin-mode` 的 `agent.ctx.tools.restrict` + guard 兜底逻辑重写（本项目仍需会话级工具裁剪） |
| `workspace-write-boundary-follows-root` | `workspace-write` 边界跟随会话工作目录而非原项目 | 与 FR-CAP-5（会话工作目录/共享存储）直接相关：自动放行范围语义要在测试里固化 |
| `unrecorded-session-preset` | Web/Desktop 会话首轮会记录 agent preset，headless 一次性运行拒绝接管 | 会话模式（`android/session/mode` 的取代方案）要按 preset 记录点重设计 |
| `client-packages-dynamic-plugins`、`react-19-client-runtime`、`responsive-standard-props`、`general-settings-group-slots` | 客户端半变成动态插件、React 19、手写 slot props 要补 responsive/document hooks、覆写内置"通用"行须打 group item slot | 直接决定 **FR-SET-4 / T403** 的实现方式（P1 的插件式设置区块） |
| `sqlite-event-rows` | 可选 SQLite 会话存储改为每事件一行，`frameEvents` 移除 | 我们继续用 JSON 存储（默认），只在文档里记录；若启用需一并处理 |
| `directory-picker-composition` | 自适应目录选择器只挂 Host 后端，浏览器侧变常驻 Factory | 影响 FR-CAP-5 的"目录选择"：Android 无原生 picker，需把入口改指向我们的存储/工作目录页 |
| `deepseek-chat-import-bundle-retired` | 导入入口从"新建会话"旁移到 **设置 → 通用** | 对我们有利：正好落在要沿用的 dsh 原生设置页里，无需移植 |
| `invalid-tool-arguments-code` | 工具参数非法的错误码从 `MALFORMED_RESPONSE` 改为 `INVALID_TOOL_ARGUMENTS` 并进入重试策略 | 桥侧错误码表与契约测试要更新（`ToolResult.error.code`） |

**C. Web 平面在 Android 上的三个具体适配点**（读源码确认，不是猜测）：

1. **不能让它去开浏览器**：`dsh-web-app` 默认 `openBrowser: true`，内部 `import.meta.resolve("open")` 起一个"平台 opener"子进程（`xdg-open` 一类），Android 上必然失败 → `bundle-mobile` 里设 `openBrowser: false`（或启动参数 `--no-open`），URL 由壳自己拿（上游已有 `webserver/entry-url` 事件，Token 载体负责签名的登录 URL）。
2. **`open-in-app` / `shared-texture` / `terminal-controller` 类行必须关**：这些是桌面宿主语义（探测本机应用、共享纹理、pty 终端），在 `bundle-mobile` 里 `disabled: true`；"在应用中打开"若要保留，改由桥接 `android/host/open-url` → Android Intent/自定义标签页。
3. **账号登录走 Web 平面**：上游已有 `settings-controller` / `ui-settings-account` / `mcp-account`，因此**不需要移植 `plugin-account` + patch 10 的 `account/*` 那一套**；只需保证 OAuth 回调的 loopback 服务能与主 webserver 共存（一个 provider 注册路由，一个 `openBrowser:false` 下的可见 URL）。

### 4.5 移植清单（按 DSH-Android 实测 LOC，决定 M1 的真实工作量）

| 模块 | LOC | 处置 | 备注 |
|---|---|---|---|
| `core/capability` | 6,634 | **移植** | 能力组与工具实现，本项目最大的一块资产 |
| `core/platform`（Shizuku/LocalAdb/Termux/DeviceShell/SecretStore） | 3,909 | **移植** | 自连 ADB 协议（SPAKE2/mDNS/TLS 导出）零新依赖，价值最高 |
| `feature/settings` 中的权限页族（`PermissionCatalog`、`ShellGuide`、`LocalAdbCard`、`ReliabilityDoctor`、`RomKeepAlive`、`KeepAliveLauncher`、`EnhanceStep`） | ≈1,600 | **移植+改造** | 拆成独立 `feature/permissions` |
| `service`（无障碍/通知监听/输入法/磁贴/悬浮球/语音助手） | 1,228 | **移植**（悬浮球/语音可延 P1） | 屏幕读取与输入回退链在这里 |
| `core/engine` | 1,630 | **移植+改造** | 去掉 SDK 客户端与 `SessionStore` 耦合，加 `current` 多版本目录与端口回报 |
| `core/update` | 881 | **移植+扩展** | App 通道已有，引擎通道新增（§7） |
| `core/designsystem` / `core/data` / `core/model` / `core/diagnostics` | 3,077 | **移植** | 原生页面仍需设计系统（且上游 `docs/design-tokens.md` 已有 dsh→M3 的映射表，可直接借用） |
| `core/trigger` | 780 | **移植** | 自动化（AD-8） |
| `js/packages/plugin-device` / `plugin-guard` | 483 / 2,047 | **移植+按 §4.4-B 改造** | 0.3 的 sessionData / tool-registry 变化集中在这里 |
| `js/packages/plugin-mode` | 563 | **移植+改造** | 与 `agent-presets` 语义对齐后再决定保留范围 |
| `js/packages/plugin-extensions` | 3,909 | **缩减到约 1/3** | 只保留：pnpmfile 原生模块门禁、崩溃归因/安全模式、本地插件源。**删除** `precheck.js` 的 `ANDROID_UNAVAILABLE_SERVICES` 门禁——**这一条正是"皮肤市场能装"的开关**（改为只拦原生模块）；同时丢弃 `androidPanel` 面板协议（#103，被 Web UI 取代）与精选索引/镜像竞速（Web 插件市场自带） |
| `js/packages/plugin-account` | 308 | **不移植** | 由 Web 平面承担（§4.4-C.3） |
| `js/packages/bundle-android` | 119 | **替换** | 变成 `bundle-mobile`（叠 dsh-web-app） |
| `feature/conversation` 4,745 · `feature/trajectory` 414 · `core/session` 3,784 · `core/remote` 1,066 · `feature/settings` 的 Providers/Modes/Remote UI · `feature/extensions` 2,483 | ≈12.5k | **不移植** | 这正是"WebUI 承载"买到的最大红利：**≈1.25 万行 Kotlin 不用写** |

移植净量：**Kotlin ≈ 19.7k 行（含 105 个测试文件 / 10k 行单测可大部分复用）+ JS ≈ 4.5k 行**。对照 §11 的估算，说明 M1/M2 的成本主要是"接口改造 + 真机回归"，而不是从零实现能力。

### 4.6 平台基线：D-3 / D-4 已拍板后的交付与兼容口径（2026-12-23）

> **决策来源**：用户原话「安卓版本最低我想支持到安卓12，引擎我想包括在apk里。」（2026-12-23，由队长转达）。这是**用户拍板**，不是实测结论，也不代表实现或真机验证已完成。**2026-12-27 更新：兼容下限已由用户改为安卓14 / API 34（D-11），本句历史原话保留不改写。** D-3 的决策前论证见 [`docs/decisions/D-3-engine-delivery.md`](decisions/D-3-engine-delivery.md)（历史保留，状态已回填为已定）；本节只登记拍板后的产品口径、约束与待办。

| 决策 | 拍板结果 | 生效范围 | 不等同于 / 未完成 |
|---|---|---|---|
| **D-4** minSdk（**已被 D-11 取代，2026-12-27**） | ~~**最低支持 Android 12，即 API 31**~~ → **D-11：最低 Android 14 / API 34** | APK 的 `minSdk = 34`（D-11）；兼容矩阵以 Android 14–16（API 34–36）为目标档；Android 13 及以下不再支持。构建机尚未创建 Gradle 工程，`android/app/build.gradle.kts` 的 `defaultConfig.minSdk = 34` 是落地要求，当前未写入代码。 | 不代表 Android 14–16 已真机验证；不规定所有设备都必须有 Chromium 120+；首发 ABI 范围已由用户拍板（U-1：双 ABI 同进首发，2026-12-23），安装后磁盘口径见 U-3。 |
| **D-3** 引擎交付 | **首发引擎包含在 APK 内**（出厂内嵌 `engine.zip` 于 APK `assets`，首次启动校验后解压到 `files/engine/<sha16>/` 再拉起） | 只覆盖首发/随 APK 出厂的引擎；M3 的引擎 OTA 双通道不变。**本阶段不实现"首启下载引擎"分支**，该备选仅作为历史方案保留在 D-3 简报中。 | 当前只有脚本草案（`engine/build-engine.sh`，T102-PREP）与文档口径；正式出厂包、嵌入 APK、首次装载与校验均未实现、未实测；具体 assets 路径/压缩容器由 T102/T103 落地时确认。 |
| **D-8** 命名与目标复核 | **项目名与 App 名统一为 DSHA**（「DSHA」「DSHA」作为项目名弃用）；三条目标复核登记：插件/皮肤可安装（既有 G5）、**Shizuku+无障碍授权后进行手机操作（新增能力项）**、**后台运行/定时任务唤醒 app 照常跑（S-5 保活，OnePlus OxygenOS 纳入实测范围）** | 全部当前面向文档；App 包名建议 `com.dsha.app`（提请 M1 壳层开工时定）；引擎 profile 名 `DSHA` 是技术标识符，**不随项目名改名** | 用户 2026-12-23 19:53 直接指示（原话见 [`docs/decisions/D-8-naming-and-goals.md`](decisions/D-8-naming-and-goals.md) §1）；Shizuku 集成方式、无障碍服务形态**无技术方案**（留 M1+ 规划）；S-5 保活未实测 |
| **D-4 追认**（2026-12-24 19:35，用户）兼容性下限（**已被 D-11 取代，2026-12-27**） | ~~**维持最低 Android 12 / API 31，不上抬不下探**；并写死一条此前未明写的硬约束：高 API 能力**不得**靠抬 `minSdk` 实现，必须运行时门控 + 优雅降级（当前唯一条目 = FR-CAP-4 后台屏 `:406`）~~ → **D-11 抬到 Android 14 / API 34**；「不得抬 minSdk」硬约束随之作废（抬 minSdk 正是本次用户所选路径），FR-CAP-4 门控保留为防御性代码 | 只补「门控而非抬 minSdk」这一面；`:106`/`:287`/`:203`/`:639`/`:676` 与 RUNBOOK `:4`、M1-readiness `:245` 原口径不变（**上述各处已由 D-11 同步改为安卓14**） | 不代表 Android 14–16 已真机验证；不代表已具备 Android 14 设备；登记见 [`docs/decisions/D-10-compat-floor-and-m2-revision.md`](decisions/D-10-compat-floor-and-m2-revision.md) ①（历史） |
| **D-10** M2 里程碑定义修订 | **M2 拆为 M2a / M2b**：**M2a 载荷与工具面真实化**（组合层 execHosts、14 项设备工具从桩转真、保活与体检、FR-CAP-5 工作目录、内存红线治理）出口 **alpha-2**；**M2b Shizuku/ADB 增强 + 后台屏**（FR-SHK-1..5、FR-CAP-4）出口 **beta-1** | 只改排期语义与 FR 归属（§11 `:649` 已拆两行、`:406`/`:407`、DoD `:665`/`:666` 已加注）；FR 编号、优先级、判据实质不变 | **仅文档口径，未开工**（用户：「做完之后先别急着开工，等我指示」）；登记见 [`docs/decisions/D-10-compat-floor-and-m2-revision.md`](decisions/D-10-compat-floor-and-m2-revision.md) |
| **D-11** 兼容下限抬升 + 局域网访问 + 开机自启开关（2026-12-27 20:25，用户） | ① **最低支持 Android 14 / API 34**（取代 D-4/D-10① 的安卓12 口径，理由：全设备统一支持后台屏）；② **局域网访问提升为正式功能**（FR-UI-9：默认关 + 风险披露 + 自选 IP + 固定 token，token 强制）；③ **开机自启做成开关**，放权限授权页面（默认关，取代「open-to-start 不做自启」口径） | §2.2 非目标、AD-9、§4.6、§6.2 FR-ENG-1、§6.3 FR-CAP-4、§6.4 FR-UI-9/FR-UI-10、§6.5 权限表（新增自启项）、§7.3 清单 minSdk、§8 兼容、§10 R-1、Q-6、§11、M0/M2a/M2b、DoD 真机矩阵 | 拍板≠实现：minSdk 34 落地（构建脚本已改）、LAN 访问与自启开关的代码改造按 `TASK-BOARD-20261227.md` n2–n4 执行；登记见 [`docs/decisions/D-11-min-sdk34-and-lan-access.md`](decisions/D-11-min-sdk34-and-lan-access.md) |

**两个不同的版本参数（不得混写）**

| 参数 | 值 | 现状 / 落点 | 说明 |
|---|---|---|---|
| APK `minSdk` | **34**（Android 14，D-11） | 尚未建 Android 工程；落地时写 `android/app/build.gradle.kts` → `defaultConfig.minSdk = 34`（文件尚不存在，当前仅 `android/README.md`）；**无 Gradle 管线的 dev 冒烟包已按 D-11 改 `repo/android/build.ps1` / `build-t73-fix.ps1` 的 `--min-sdk-version 34`** | 决定可安装的系统下限、系统 API 可用性与部分平台行为。 |
| 引擎 native 的 NDK 目标 API | **26** | 已存在于 `engine/build-libnode.sh:29`（`ANDROID_API="${ANDROID_API:-26}"`）与 `engine/tools/prepare_libnode_build.py` 的 `--api` 默认值 26 | 决定 libnode 编译所用 sysroot/符号基线；**不是**用户可见的系统下限。 |

**结论与边界**：APK minSdk 原计划 29 → D-4 抬到 31 → **D-11 再抬到 34（Android 14）**，只改变壳的安装/运行平台基线；引擎 native 目标仍是 API 26，原有 T001（arm64）与 T001-X64 产物**不因此作废、无需因 D-4/D-11 重编**。低 API 级编译产物在更高 API 设备上可运行的判断是 Android 链接/ABI 的常规预期，但因 R4（无 arm64 真机）**尚未在真机上验证**，不得写成已通过；若后续要收紧 native 目标需另立任务，不在本次拍板范围。

**平台约束逐条（D-4 抬高下限后的影响面）**

| # | 约束 | 判定 | 对实现的含义 / 待验证 |
|---|---|---|---|
| P-1 | `minSdk` 与 `targetSdk` 是独立参数；行为变更主要跟 `targetSdk` 走，抬 `minSdk` 不会豁免 target 行为 | 确定（Android 平台规则） | 维持 `targetSdk = 36`；后台启动 FGS 限制、通知运行时权限、精确闹钟、附近设备权限等按 target 36 与运行 API 逐项处理，不能因"最低 Android 14"而删掉。 |
| P-2 | API 29/30 才有的旧分支不再需要：`MANAGE_EXTERNAL_STORAGE` 在所有支持设备上均走系统授权页而非旧运行时分支；`BLUETOOTH`/`BLUETOOTH_ADMIN` 的旧权限兼容分支不覆盖目标区间 | 确定 | 权限表 files 行已改为统一系统页；Android 12+ 蓝牙扫描/连接按 `BLUETOOTH_SCAN`/`BLUETOOTH_CONNECT` 等运行时权限处理。 |
| P-3 | 通知运行时权限 `POST_NOTIFICATIONS`：API 33+ 需运行时申请；API 31–32 安装后通知默认开启（用户仍可在设置关闭） | 确定 | 权限页 notifications 项须按运行 API 分支。**D-11 后 minSdk=34，API 31–32 分支实际不可达**，仅作平台事实保留；Android 13 及以下设备不在支持范围。 |
| P-4 | 前台服务：Android 12+ 限制从后台启动 FGS；target 36 下 `foregroundServiceType` 必须声明，`specialUse` 类型还需清单属性与上架审核说明 | 确定 | `:engine` 的 specialUse FGS 声明与启动路径/通知渠道按 Android 14–16 全部验证；开机自启（D-11 ③）走系统 `BOOT_COMPLETED` 广播，仍受该后台启动限制约束，需保活引导配合。 |
| P-5 | 精确闹钟 `SCHEDULE_EXACT_ALARM` 的特殊访问授权、target 33+ 的默认授予/拒绝差异及替代权限 `USE_EXACT_ALARM` 的资格 | 部分待核实 | FR-AUTO-1/权限页 exact_alarm 在 Android 14–16 各版本行为以真机实测为准；文档不预填"默认已授予/已拒绝"结论。 |
| P-6 | 无障碍、通知使用权等受限设置的侧载保护：较新 Android 上侧载应用可能需要用户在应用信息页允许受限设置 | 部分待核实（版本差异与安装渠道影响大） | 首次引导/权限页需在目标真机矩阵实测并给修复指引；不在文档里假定 adb 安装与商店安装等价。 |
| P-7 | 所有文件访问（`MANAGE_EXTERNAL_STORAGE`）始终是特殊系统页授权；精确闹钟、写系统设置、电池优化、悬浮窗同理 | 确定 | 原生权限页跳转与 `onResume` 重算保持；移除仅 API 29 的运行时分支。 |
| P-8 | 系统 API 级别不等于 WebView 内核版本：Android 14+ 设备仍可能因未更新 WebView 而低于 Chromium 120+ | 确定（机制） | WebView ≥120 的基线检查与低内核只读降级页保留；D-11 已由用户定 minSdk 34，S-1 的 Chromium 采样只作降级/兼容验证，不再用于决定或提高 minSdk。 |
| P-9 | Android 15（API 35）+ 的 16 KB page size 设备加载旧对齐 native 库的兼容性；以及本机是否支持 16 KB 模拟器镜像 | **构建侧已对齐，真机未测** | T001/T001-X64 的 libnode.so 与该类设备的加载：**arm64 实测 3×PT_LOAD p_align=16384（队长解析 ELF），x86_64 产物 SHA256SUMS.json 亦记录全 16384——构建侧两枚均已对齐**；真机 16 KB 设备加载仍未测，列为真机接入时的检查项（R4 未关闭），不下「已解决」结论。 |
| P-10 | 内嵌 `engine.zip` 与原生运行时叠加后的安装包/下载体积 | **风险，已有主机侧首批实测，成品 APK 仍待实测** | 见 §8 包体与 §10.1 R-10：arm64 libnode 原件 138,701,472 B；主机 `llvm-strip --strip-unneeded` 副本 112,195,712 B。双 ABI 即使两份都 strip 也已超 220 MB 触发线（不含任何引擎 JS 与壳）；这些是主机侧实测，不是成品 APK 体积。 |

**U-1 已拍板（用户 m01236，2026-12-23，队长转达）：arm64+x86_64 双 ABI 同进首发 APK**——旧「首发是否只发 arm64、x86_64 是否只保留开发/CI」之问作废，旧队长建议「首发仅内嵌 arm64」不再适用（历史建议留档）。连带新待拍板项 **U-3**：PRD 只有 APK ≤220 MB 触发线/≤180 MB 目标，**没有「安装后磁盘占用」口径档**——stored 档双 ABI strip=224,391,424 B 超线 4.39 MB；legacy deflate 档文件体积可进线但丢 mmap；AAB split 下载量无代价。三档口径**待 t14 出数后提请用户，不代拍**；在 U-3 答复前不把任一档写成已决，也不删除 T001-X64 的产出。

---

## 5. 安全与隐私模型

### 5.1 Loopback 服务的暴露面（最高优先级）

dsh Web 拥有 shell、任意文件读写、全部设备工具，等于一部手机的根权限。**同设备上的其他 App 可以直接连 `127.0.0.1:<port>`**，因此：

| 控制 | 实现 |
|---|---|
| 只绑回环 | `webserver.host = 127.0.0.1`（未指定地址 `0.0.0.0` 在 dsh 侧本就是加载期错误，保持） |
| 随机端口 | `port: 0`，每次引擎启动都换 |
| 启动 token | **优先复用上游 `dsh-host-authentication-token`**（它处理根 token 交换并以匿名 auth 注册 `/connect`，并向 `webserver/entry-url` 贡献带签名的登录 URL）：壳不打开浏览器，而是从 `android/host/listen` 里拿到该签名 URL 直接喂给 WebView；若上游路径不满足（如需 `open` 命令或桌面载体语义），再由 `bundle-mobile` 注册一个自有 `connection.authentication` Provider 等价实现 |
| Origin/Host 围栏 | `trustedHosts = ["127.0.0.1:<port>", "[::1]:<port>"]`；Connection 检查 Host/Origin，拒绝 `localhost`（其他 App 可用 WebView 伪装 `localhost`？→ 不放行，除非用户在"局域网访问"里显式开启） |
| 无 TLS 但不出机 | 明文 HTTP 仅在回环上，永远不出网卡；不提供 `--public-url`；"局域网访问（调试）"是**默认关**的开发者选项，开启时强制展示风险并要求自选 IP + 固定 token |
| token 存活期 | token 与引擎进程同生命周期（进程重启即失效），不写日志、不进诊断报告；壳通过控制通道拿 token，不持久化 |

### 5.2 WebView 侧

- `setJavaScriptEnabled(true)`；`DOM Storage` 开（前端要存 UI 偏好）；**禁用 `allowFileAccess`、`allowContentAccess`**；不注入任何 `@JavascriptInterface` 到 dsh 前端页面（防被 Web-only 插件的 XSS 直接打穿原生能力），原生交互一律通过 **`dshdroid://` scheme + `WebViewClient.shouldOverrideUrlLoading`** 与一条 `/android/host/rpc` HTTP 路由（由 `android-host` 插件注册，token 同源）完成。
- 加固：`WebViewAssetLoader` 把 `https://dsh.local/` 作为虚拟域（可选路径，见 §13.3）；`setAllowUniversalAccessFromFileURLs(false)`；`mixedContentMode` 保持默认；`safeBrowsing` 打开（Chromium 105+）。
- 下载/上传：`<input type=file>` → `ActivityResultContracts.OpenMultipleDocuments`/`GetContent`，取持久 URI 权限后拷进 `HOME`（或按用户选择保留树 URI）；`Content-Disposition` / APK 链接下载走 `setDownloadListener` → 系统下载或 `PackageInstaller`。
- 新窗口：`setSupportMultipleWindows(false)`，`target=_blank` 由 `CreateWindow` 回调转成同源内部导航或外部浏览器（外链必须用户确认）。

### 5.3 能力与授权分层（沿用 DSH-Android 的两层模型）

- **引擎侧 `android-guard`**：hardline 禁止清单（`rm -rf /`、刷分区、恢复出厂、卸载系统包、`curl|sh` …）任何模式下拒绝；只读命令与 `HOME`/`TMPDIR` 内的 write/edit 不打扰。
- **Web 侧权限模式**：直接用 dsh 自带的 permission presets UI（仅可查看 / 询问 / 完全访问）与 `ui-permission`，**壳不再实现审批卡片**；`dangerous` 的设备工具（`sms_send`、`notification_reply`）在 `plugin-device` 里强制 `ask`，即使用户选了完全访问 —— 与 DSH-Android 行为一致，需要在 M1 用测试固化。
- **无人值守（自动化）**：白名单工具自动允许，其余拒绝；`ask_user_question` 直接答"没人在场"。
- **锁屏**：`needsUnlock` 工具挂起 + 通知"解锁后继续"；锁屏时系统 API 类任务照常。
- **凭据**：API key / DeepSeek 账号凭据 / token 存 `SecretStore`（Android Keystore 加密，`noBackupFilesDir`），不进 engine.zip、不进日志、不参与云备份（`dataExtractionRules` 排除）。
- **预算**：会话/每日 token 与费用上限继续由 `android-guard` 检查（配置入口放在我们的原生标签页，见 FR-SET-2）。

### 5.4 供应链

- dsh / pnpm / 依赖全部来自 npm，**lockfile 精确锁定 + sha512 校验**（复用 `js/scripts/fetch-locked.mjs` 思路）；engine.zip 由 CI 用 `scripts/make-zip.py` 确定性打包（排序、固定 mtime、拒绝符号链接）。
- 原生产物（libnode/librg/libdshengine）走"预编译 + 哈希校验"（复用 DSH-Android `native/prebuilt.sh fetch`），标签由 Node 版本 + 全部原生补丁哈希生成；按 D-3，**出厂 `engine.zip` 随 APK 内嵌**，APK 签名是外层完整性保护，壳首次装载仍须校验出厂包的 SHA-256 / Ed25519 签名（细节见 `docs/SECURITY.md` §5.1，当前只是决策口径，T102/T103 尚未实现与实测）。
- 内置官方 Shizuku APK：构建期 `tools/fetch-shizuku.sh` 下载 + 校验哈希与签名（Apache-2.0，许可声明保留）。
- 引擎升级清单需 **Ed25519 签名**（§7.3），公钥内置在 APK 且可随 APK 轮换。

---

## 6. 功能需求

优先级：**P0** = 首发必须；**P1** = 首发尽量、可随后补丁；**P2** = 明确后续版本。

### 6.1 首次引导（FR-ONB）

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| FR-ONB-1 | 三步引导：① 登录 DeepSeek 或填 API key ②「增强能力」（Shizuku 一键安装 / 自连 ADB 配对，均可跳过）③ 权限速览（只列出高危项） | P0 | 任一步可跳过，不阻塞进入主界面；引导完成后 30s 内可发出第一条消息 |
| FR-ONB-2 | 引导第 1 步完成后**立即拉起引擎**并加载 WebUI；失败给出可复制的诊断摘要 | P0 | 引擎起不来时不白屏：显示原因 + 「自检」+「重试」 |
| FR-ONB-3 | 模型服务入口与 dsh 的模型选择器复用（不在壳里重复实现 provider 管理） | P0 | 壳内不再出现"模型服务"页；跳 Web `/settings` |
| FR-ONB-4 | 未登录/无 key 时 WebUI 首屏给"去配置"卡片（深链到 Web 设置），壳只在引擎完全无法启动时兜底 | P1 | 冷启无凭据 → 不崩、不进熔断 |

### 6.2 引擎运行时（FR-ENG）

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| FR-ENG-1 | `:engine` 前台服务（`specialUse`）内用 `libdshengine.so` 起 Node 24 → `dsh --profile DSHA`，不依赖 root/Termux/proot | P0 | 在 Android 14–16 目标矩阵的主流机上通过（原计划的台数/ROM 覆盖不因 D-4/D-11 收缩；真机实测未做）；`adb shell dumpsys activity services` 可见服务与通知 |
| FR-ENG-2 | 引擎参数：`--expose-internals`（argv）、`--require mobile-env.cjs`、`--host 127.0.0.1 --port 0`、`NODE_OPTIONS=--max-old-space-size=768`；`AT_SECURE` 导致被忽略的 env 由预加载脚本恢复 | P0 | 与 DSH-Android `android-env.cjs` 等价测试通过 |
| FR-ENG-3 | 目录与环境：`HOME=files/home`（工作区，经 DocumentsProvider 暴露为"DSH"）、`DSH_HOME=files/dsh-home`、`TMPDIR=cacheDir/tmp`、`NODE_EXTRA_CA_CERTS`（系统 CA ∪ 用户安装 CA − 用户停用）、`NODE_COMPILE_CACHE`、代理透传（`HTTP(S)_PROXY`/`NO_PROXY`，回环总走直连） | P0 | 改系统代理后重启引擎生效；自定义 CA 可访问 MITM 测试服务器 |
| FR-ENG-4 | **绑定信息回报**：引擎通过控制通道把 `port`/`protocol` 告知壳；壳超时 30s 判定启动失败 | P0 | 端口变化后 WebView 重新加载，不残留旧 token |
| FR-ENG-5 | 生命周期：空闲（无会话/无面板/无后台插件活动）5 分钟后 `shutdown`；"引擎常驻（后台保活）"开关可关闭空闲停止，配常驻通知 | P0 | 常驻开启后 `dsh` 进程在 6h 后台不被杀（白名单机型实测）；关闭时 5min±30s 内停止 |
| FR-ENG-6 | 崩溃恢复：SDK/bridge EOF、binder 死亡只算一次；`RestartPolicy` 1/2/4s 退避，10min 内 3 次失败熔断；引擎重启后壳保留 UI 状态并提示"已恢复"（Web 前端自己从会话日志续） | P0 | 手动 `kill -9 :engine` → 自动重启且会话可继续；熔断时给"安全模式启动（暂停三方插件）" |
| FR-ENG-7 | 时区/语言变化在空闲时重启引擎；配置项变更（provider/key/模型）按 DSH-Android 语义处理（未开会话热更、已开则空闲重启） | P1 | 单测 + 手测各 1 例 |
| FR-ENG-8 | `termux_run`（可选）：装了 Termux 时申请 `com.termux.permission.RUN_COMMAND`，把命令交给用户 Termux 执行 | P1 | 错误码齐全：`termux_unavailable` / `termux_not_allowed` / `permission_missing` / `termux_no_reply` |

> **实现校正（2026-12-27）**：上表保留需求基线。FR-ENG-1/2 的已落地载体是由 `node_runner.c` 链接嵌入式 Node 的 `libbili_node.so` 启动器、引擎入口预加载 `android-env.cjs` 与宿主同版本 pnpm CLI；FR-ENG-4 的入口送达除广播外还有进程内直连与轮询兜底。实际边界与验收见 §0.1。

### 6.3 设备能力（FR-CAP）

能力实现**移植 DSH-Android 的 `core/capability/`**，经同一能力桥暴露给 dsh（`@dsh-android/plugin-device` 直接复用）。风险等级沿用 `read / write / sensitive / dangerous`，描述静态（实时可用性只写在调用结果里，避免重排 prompt 重新计费）。

| 组 | 工具（与 DSH-Android 对齐） | 需要的授权 |
|---|---|---|
| files | `file_search` `file_read`(抽 PDF/docx/xlsx/pptx) `file_list` `file_stat` `file_write` `file_move` `file_mkdir` `archive_*` `file_delete`(危险) | 所有文件访问（`Android/data` 需 Shizuku） |
| apps | `app_list` `app_info` `app_launch` `app_open_link` `app_send_intent` `share_to_app` | 查询所有应用；后者需解锁 |
| screen | `screen_read` `screen_capture` `screen_wait` `screen_tap` `screen_swipe` `screen_scroll` `screen_type` `screen_key` `hand_to_user`；`screen: agent/main`（后台屏） | 无障碍（+ Shizuku/ADB 用于虚拟屏与 `input` 回退） |
| system | `device_status` `setting_get/put` `volume_set` `dnd_set` `brightness_set` `flashlight` `wifi_toggle` `bluetooth_toggle` `mobile_data_toggle` `alarm_set/show` `location_get` `adb_shell` `termux_run` | 电池优化/勿扰/写设置/Shizuku 或 ADB |
| notifications | `notification_list`(敏感) `notification_dismiss` `notification_open` `notification_reply`(危险) | 通知使用权 |
| comms | `contacts_search` `sms_read`(敏感) `sms_send`(危险) `calendar_read/add/new_event` `call_log_read`(敏感) | 通讯录/短信/日历/通话记录 |
| media / clipboard | `media_control` `clipboard_get`(敏感) `clipboard_set` | 通知使用权；Shizuku 可选 |
| browser | 壳内不可见 WebView 的 `browser_*`（读屏/点击/输入） | 无（受权限模式约束） |
| rules | `rule_create/list/update/delete` | 精确闹钟（可选） |

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| FR-CAP-1 | 上述工具在 dsh 里按 `--profile DSHA` 正常注册、可被模型调用，结果回到 WebUI 的工具卡片（用 dsh 官方 `ui-tool`/`action-cards` 平面，不再自绘） | P0 | `capability/list` 单测 + 真机跑通 files/screen/system/notifications 各 2 个工具 |
| FR-CAP-2 | 缺权限时桥返回 `permission_missing`，`android-host` 插件把它转成 Web 可见的授权卡（含"去开启"，点击跳原生页 `/android/host/grant#<id>`） | P0 | 授权完成后自动重试原调用 |
| FR-CAP-3 | 超时与取消语义照搬 §3.1：`timeoutMs` 单源、App 提前 5s 应答、`capability/cancel`、动手前 re-check、引擎丢失全量取消 | P0 | 与 DSH-Android 相同的取消测试用例通过（陈旧坐标不点击、短信不重发） |
| FR-CAP-4 | 后台屏（虚拟屏）：Android 14+ 且有 shell 身份时 `app_launch` 自动建后台屏（"它操作，我照常用手机"）；失败把原因带回（`lastDisplayError`） | P1 | 开启后 Agent 操作期间前台不被抢占。**归 M2b（D-10）**；Android 14+ 是**运行时门控**——**D-11 后 minSdk=34，API 31–33 降级分支实际不可达**，`SDK_INT < 34` 门控保留为防御性代码（防引擎清单/设备低于下限时仍给可见原因）；不再存在「不得抬 minSdk」约束（D-11 取代 D-4 追认）。 |
| FR-CAP-5 | 工作目录：会话可选 `home` 子目录或外部存储/SD 卡路径（树 URI → 真实路径），每次 prompt 前校验权限/存在性 | P1 | 无权限时卡片引导，用户选择不丢失（不被 dsh 静默回落 HOME）。**归 M2a（D-10）**：t66 已于 2026-12-24 19:13 真机 UI 端到端 PASS（`spike/evidence/T66-PICKER/`），余 android `home`/`documentDir` 分支 = t78 |
| FR-CAP-6 | 只给用户看的卡片（`ToolResult.card`）由 `android-host` 转成 dsh 前端自定义 tool renderer，或退化为纯文本 | P1 | 不进入发给模型的结果、不改变计费 |
| FR-CAP-7 | **Shizuku + 无障碍授权后进行手机操作**（桌面端 cua/computer-use 的安卓等价能力，**新增能力项**，D-8 目标复核登记）：在 Shizuku（shell 身份）与无障碍授权就绪后，Agent 可执行手机级操作（读屏/点按/输入等），等价于桌面端 cua 的安卓形态 | P1 | 需规划 spike（新增）+ M1+ 里程碑落点；集成方式（Shizuku 集成路径、无障碍服务形态）留 M1+ 规划；依赖真机实测 |

### 6.4 WebUI 容器（FR-UI）

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| FR-UI-1 | 主界面 = `WebView` 宿主 + 极薄原生外壳；顶栏仅在"引擎未就绪 / 加载失败 / 非安全页"时出现，正常态全屏给 WebUI（沉浸式、边到边、`statusBarsPadding` 交给 CSS `env(safe-area-inset-*)`） | P0 | 1080×2400/折叠屏/平板三档无遮挡、无双层顶栏 |
| FR-UI-2 | 状态机覆盖：`引擎停止 → 启动中(带阶段文案) → 就绪 → 断连/崩溃 → 熔断`；断连时显示重连倒计时与"打开自检" | P0 | 拔网/杀进程/切后台 30min 三种场景表现正确 |
| FR-UI-3 | 返回手势：Web 内路由可回退（先 `WebView.canGoBack()`，再关弹层，最后回主屏）；支持预测式返回（Android 13+） | P0 | 系统返回不退出 App；侧滑不误杀会话 |
| FR-UI-4 | 软键盘：`adjustResize` + `WebItemConsumer` 视觉视口同步，输入框不被遮挡；`useMobile()` 生效（`navigator.maxTouchPoints>0` + UA 标记） | P0 | 20 个 App 的输入框打字/回车/表情不遮挡（覆盖 3 个 ROM） |
| FR-UI-5 | 字体缩放跟随系统但不破坏布局（`textZoom` 上限 130%）、深色模式跟随（`prefers-color-scheme` 注入）、横屏不强制（可跟随） | P0 | 深/浅各截屏比对，无对比度不达标文本 |
| FR-UI-6 | 外链、`intent://`、`market://`、`tel:`、`mailto:`、非 http(s) scheme 一律交给系统且先确认；`dshdroid://` 由壳消费 | P0 | 无静默外部跳转；深链白名单测试通过 |
| FR-UI-7 | 文件与图片：`<input type=file>` 接管、图片压缩（长边 ≤4096）、会话附件落 `HOME`；WebUI 里的图片查看（`ImageView` 或原生预览） | P1 | 相册/文件/PDF 各选一次可用 |
| FR-UI-8 | 下拉刷新=引擎重启（危险，须二次确认）或"重新加载页面"（可配置）；长按复制/选中保持浏览器默认 | P1 | 不会误触重启 |
| FR-UI-9 | **局域网访问（D-11 提升为正式功能）**：设置开关（**默认关**）开启后引擎绑定本机局域网 IP，PC/平板经 `http://<手机IP>:<port>` + **固定 token** 访问官方界面；开启时风险披露（同 Wi-Fi 任何人可访问）+ 自选 IP；关闭回退全回环。token 强制，不允许无 token 对外暴露；trustedHosts/NSC/CSP 只放行所选 IP。debug 包另允许 `setWebContentsDebuggingEnabled(true)` | P0 | release 包同样可用（不再限 debug）；默认关、token 强制、风险披露三条件缺一不可；release 包不可从 Chrome DevTools 连接。**（2026-12-28 t1 真机已验：重启后开关复位关（绑 127.0.0.1），自检页开启后绑 `0.0.0.0:192.168.31.157`，PC 同 Wi-Fi `Test-NetConnection` True，无 token 请求 401 门禁生效。遗留：引擎端口随机 + 设备侧按端口过滤（PC→设备新端口 SYN 超时，8787 规则管不到该方向）⇒ 建议 LAN 模式固定端口，不阻塞验收）** |
| FR-UI-10 | WebView 内核过低（<120）：原生提示页 + 跳 Play/厂商市场升级，可选择"仍要尝试"（只读模式） | P0 | 即使 Android 14+ 设备仍停留在低于 120 的未更新 WebView，也不白屏/死循环（需真机或等效旧内核环境实测；Android 13 及以下已不在支持范围） |
| FR-UI-11 | 崩溃后恢复：`onSaveInstanceState` 只存 URL/token-less 引用；恢复时走引擎重启+首 token 再签 | P0 | 进程被杀重建后回到同一视图，不泄漏 token |
| FR-UI-12 | 首帧加速：Web 前端资源预加载（`WebView` 预热 + 引擎并行）、`NODE_COMPILE_CACHE` 命中、本地 `gzip` level 1 / 1KB 阈值（沿用 dsh 默认） | P1 | P50 冷启动 ≤5s（含首屏渲染） |

**适配最小化口径（用户 m00074，2026-12-28）**：WebUI 侧**不做过度适配**——做太多可能与插件冲突、违背「原生 DSH」体验。FR-UI-* 维持既有出口判据（顶栏/返回/键盘/深色/字体），窄屏 patch 保持最小集；平板/折叠屏沿用既有三档验收。移动端与桌面端的差异不靠改 WebUI 适配来抹平，而是靠壳层能力（FR-COMPAT 的资产兼容、§5 的 CSP/NSC 宿主策略等）在宿主侧纠正。

**品牌素材（用户 m00386，2026-12-28 落地）**：App 图标＝自适应图标（`mipmap-anydpi-v26` 前景层 logo 66% 居中 + 品牌黑背景 + monochrome，legacy jpg 兜底）；开屏画面口径＝**不缩放图片、黑色背景填满整个屏幕**——Android 12+ 系统开屏配纯黑背景 + 透明图标（避免系统缩放图标），首帧前由 `MainActivity` 叠原生层按位图固有像素 1:1 绘制（`drawable-nodpi`），引擎 ready / 首帧 / 引擎死亡三条路径撤层。通知栏小图标与快捷方式图标（FR-ENTRY-2）复用同一图标资源。

### 6.5 权限配置页（FR-PERM，与 DSH-Android 对齐）

原生页，数据源 = `PermissionCatalog.all`（沿用 14 项语义，新增 `engine`/`notifications_access` 排序）：每项显示标题、用途说明、状态点（已授予=绿色 Done，未授予=Idle），右侧「去授权」/「已授权」，被永久拒绝时变「打开系统设置」并在底部提示「部分权限属于受限设置，需要手动确认」。

| # | id | 标题 | 用到的能力组 | 授权方式 |
|---|---|---|---|---|
| 1 | notifications | 通知 | 全部 | 运行时（33+） |
| 2 | battery | 不受电池优化限制 | 全部 | 系统页 |
| 3 | files | 所有文件访问 | files | 系统页（全部支持版本；D-11 minSdk 34，不再覆盖 API ≤33 的旧运行时分支） |
| 4 | accessibility | 无障碍（屏幕操作） | screen, apps | 受限设置 |
| 5 | notif_access | 通知使用权 | notifications, media, rules | 受限设置 |
| 6 | exact_alarm | 闹钟和提醒 | rules | 系统页 |
| 7 | dnd | 勿扰模式权限 | system | 系统页 |
| 8 | write_settings | 修改系统设置 | system | 系统页 |
| 9 | location | 位置 | rules | 运行时 |
| 10 | bg_location | 后台位置 | rules | 应用详情页 |
| 11 | bluetooth | 附近设备（蓝牙） | rules | 运行时（31+） |
| 12 | comms | 联系人、短信、通话记录、日历 | comms | 运行时（受限） |
| 13 | termux | Termux 命令 | system | 运行时（装了才显示） |
| 14 | overlay | 悬浮窗 | — | 系统页 |
| 15 | **boot_autostart** | **开机自启**（D-11 ③）：开关默认关；打开 = 注册 `RECEIVE_BOOT_COMPLETED`，重启后自动拉起引擎；厂商 ROM（ColorOS 等）无公开 API，仍引导用户去系统设置开「自启动」 | 保活 | 开关 + 系统引导双路径 |

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| FR-PERM-1 | 页面结构 1:1 对齐 DSH-Android `PhoneSection`：权限卡 → 更多（通知 App 白名单、ROM 保活）→ Shizuku 卡 → 自连 ADB 卡 → 后台屏开关 | P0 | 逐项截图比对通过 |
| FR-PERM-2 | 列表页每次 `onResume` 重算状态（`resumeTick`），从系统页返回即时刷新；被拒后自动继续原调用（若有挂起的授权卡） | P0 | 授权返回后无需手动重发 |
| FR-PERM-3 | 运行时权限被"不再询问"后按钮改为「打开系统设置」（`permanentlyDenied` 判定） | P0 | 二次拒绝场景正确 |
| FR-PERM-4 | 「一键体检」（ReliabilityDoctor）：精确闹钟/后台弹出界面/自启动/电池/无障碍等，每项带修复 Intent，与设置 → 关于里的自检共用一套检查 | P0 | 小米/ vivo / OPPO / 华为 各 1 台跑通 |
| FR-PERM-5 | 在 WebUI 里也可访问：设置页「手机权限」行 → `dshdroid://permissions` → 打开原生页；从引擎工具返回的 `permission_missing` 卡片同源跳转 | P0 | 双向跳转链路无死链 |
| FR-PERM-6 | 通知 App 白名单页、勿扰/媒体控制相关子页保持与 DSH-Android 一致 | P1 | — |
| FR-PERM-7 | **开机自启开关（D-11 ③）**：权限页新增「开机自启」开关行（默认关），状态可见；打开后注册 `BOOT_COMPLETED` receiver（幂等：引擎已在跑不重复拉起）；厂商 ROM 无公开 API 时引导系统设置「自启动」；机器可采日志沿用 PermissionPage tag 口径 | P1 | 真机重启：开关开→引擎自起、界面可达；开关关→不自起。**（2026-12-28 t1 真机已验两态 PASS：开=重启自启、关=无；UI 开关行待 D-11 WIP 目录接线，已装机 APK 早于接线，文件级验证可用）** |

### 6.6 Shizuku 与自连 ADB（FR-SHK）

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| FR-SHK-1 | 内置官方 Shizuku APK，App 内一键安装/升级（`PackageInstaller`，构建期校验哈希+签名），随后引导到 Shizuku 里启动 | P0 | 未装 Shizuku 的手机 3 步内完成 |
| FR-SHK-2 | 指引 Shizuku「开机启动（无线调试）」（13.6+/Android 11+），并说明重启后需重启 Shizuku | P0 | 文案与实际入口一致 |
| FR-SHK-3 | 自连 ADB（无线调试配对，无需 Shizuku）：mDNS 发现配对/连接端口、SPAKE2 配对、通知栏 RemoteInput 输码、`pm grant` 自取 `WRITE_SECURE_SETTINGS`、空闲 3 分钟断开、状态机（未配对/已断开/连接中/就绪/连不上） | P0 | 移植 DSH-Android `core/platform/adb/` 全套单测通过；Pixel/MU50/小米各 1 台实测 |
| FR-SHK-4 | `DeviceShell` 统一入口：Shizuku 优先，否则自连 ADB；结果里写明 `via Shizuku` / `via ADB`；仅 Shizuku 用户服务 binder 可用的能力（后台屏、`ShellFiles`）单独标注 | P0 | 两条通道分别跑 `setting_get/put`、`adb_shell` 用例 |
| FR-SHK-5 | "必需 Shizuku"的调用在未就绪时显示 Shizuku 卡，就绪后自动继续 | P0 | 与 §6.3 FR-CAP-2 同一机制 |

### 6.7 设置信息架构（FR-SET）——"沿用 dsh 原生设置 + 我们的独立标签页"

设置入口分两层，**互不覆盖**：

```
原生壳 · 设置（Tab 容器，我们的东西都在这里）
  ├─ Tab「引擎」          → §7 检查更新 / 通道 / 版本矩阵 / 回滚 / 日志 / Node 运行时说明
  ├─ Tab「手机权限」      → §6.5（含 Shizuku/ADB 卡）
  ├─ Tab「DSH 设置」(Web) → 复用同一个 WebView 实例深链到 <base>/settings，
  │                          ← 插件（皮肤市场等）在这里显示自己的 UI，我们不碰
  ├─ Tab「数据与存储」    → HOME/DSH_HOME 占用、缓存清理、导出诊断包、删除会话数据
  └─ Tab「关于」          → App 版本 / 引擎版本 / 协议版本 / 后台保活 / 检查更新 / 开源许可 / 声明
```

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| FR-SET-1 | 默认打开 dsh 原生设置页（在「DSH 设置」标签内），我们绝不复制、覆写或注入 DOM 去改它的布局；插件设置项在其原本位置渲染 | P0 | 安装皮肤市场后，其面板出现在 dsh 设置内并可交互（保存生效） |
| FR-SET-2 | 我们的设置**只在**原生 Tab 里，不与 dsh 设置混排；包含：引擎常驻、预算（会话/每日 token、费用）、后台屏、悬浮球、允许其他 App 调用（`RUN_TASK`）、语言、自动检查更新、开发者选项 | P0 | 每项都有开关持久化（DataStore）且写清影响范围 |
| FR-SET-3 | Tab 结构可发现：主界面侧边栏/底部导航有「设置」；dsh 设置页顶部由壳给一条细横幅「Android 相关设置在原生侧 ›」深链到我们的 Tab | P0 | 新增横幅不遮挡 dsh 自身内容，可关闭（关闭后 7 天不再提示） |
| FR-SET-4 | （增强，走官方扩展点，不改上游）发布 `@dshdroid/plugin-android-settings` 插件：用 `ctx.slots` 往 `settings.section` 贡献一个「Android 设备」区块（只读状态 + 跳原生），客户端半用官方 `dsh.client` 惰性 CJS 格式，经 `webserver/index-inject` 装载 | P1 | 该区块在 dsh 设置与插件页两处出现（官方 `settings.section` 行为），关闭插件后消失 |
| FR-SET-5 | 设置项变更 → 引擎行为的生效时机明确标注（立即 / 下次启动 / 空闲重启），并提供「立即重启引擎」 | P0 | 每个开关旁有生效说明，无静默延迟 |
| FR-SET-6 | 我们的 Tab 内**不放**模型服务、提示词、技能、插件管理等 dsh 已有页面，避免双份实现漂移；只放 Android 侧独有的 | P0 | 代码评审检查表项 |
| FR-SET-7 | **解除 `webOnly` 安装门禁**：`plugin-extensions/precheck.js` 的 `ANDROID_UNAVAILABLE_SERVICES` 检查移除（改为只拦**原生模块**与不兼容 `engines.dsh`）；对声明依赖桌面专属能力（`open-in-app`、`shared-texture`、pty 终端）的插件给"部分功能在本机不可用"提示而非拒装 | P0 | 皮肤市场等 Web 服务依赖插件可安装并出现在 dsh 设置内；原生模块插件仍被拒且原因清晰 |
| FR-SET-8 | 安装 Web 侧插件后若导致引擎启动失败，沿用崩溃归因 + 安全模式（暂停三方插件启动），并给出"哪个插件哪一行"的可读结论 | P0 | 注入一个坏插件后能自动定位并恢复 |

### 6.8 自动化与随处唤起（FR-AUTO / FR-ENTRY）

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| FR-AUTO-1 | TriggerHub 平移：定时（AlarmManager 精确）、Wi-Fi/蓝牙/充电/低电量/耳机/亮灭屏解锁、通知到达、某 App 打开、进出区域；条件（时段/星期/电量/充电中）；`cooldownSeconds`+`dailyLimit`+不重叠 | P0 | 与 DSH-Android 相同的规则模型与数据库迁移脚本；15 分钟以下间隔的深度休眠推迟提示；API 34+ / target 36 下的精确闹钟特殊访问须在 Android 14–16 真机核验并在权限页给修复入口（授权默认值以实测为准，见 §4.6 P-5） |
| FR-AUTO-2 | 无人值守动作：`steps` 直接调 CapabilityHub（不启引擎不调模型）；`agent` 起 `auto_<ruleId>_<uuid>` 会话（Web 平面可见，同样受权限模式约束） | P0 | 断网/无权限/hardline 命中时的错误码可测 |
| FR-AUTO-3 | 自动化管理 UI 由 dsh Web 的 `dsh-schedule` 平面承担？**否**：本期沿用原生自动化页，并在其中提供"在 Web 里查看该次运行"深链 | P1 | 从规则执行记录能跳到对应会话视图 |
| FR-ENTRY-1 | 悬浮球（可关）：对话/派活/发送当前屏幕；主界面在前台时自动隐藏 | P1 | 悬浮球入口不需要 WebView 在前台（QuickActivity 共用桥） |
| FR-ENTRY-2 | 快捷方式（新会话/语音任务/发送当前屏幕）+ `ShortcutActivity`；可绑厂商侧键 | P2 | 长按图标可见 |
| FR-ENTRY-3 | 快捷设置磁贴、分享目标（`SEND`/`SEND_MULTIPLE`）、`io.github.*.RUN_TASK` 对外接口（默认关闭） | P1 | 关时提示并拒绝，不带屏幕内容 |
| FR-ENTRY-4 | 有任务在跑/待审批/等待解锁时发通知，点击回到对应 WebUI 视图（深链带 session id，经 `/settings` 同源的 token 处理） | P0 | 通知不因 WebView 未启动而失败；点击后自动拉起引擎+加载 |

### 6.9 诊断、日志与自检（FR-DIAG）

| ID | 需求 | 优先级 |
|---|---|---|
| FR-DIAG-1 | `files/logs/engine.log` 轮转 `.1..3`；`:main` 读 `ApplicationExitInfo` 写 `exit-*.txt`，原生崩溃存 tombstone，各留 3 份；debug 开 GWP-ASan | P0 |
| FR-DIAG-2 | 自检页（Doctor）：引擎状态、端口/token 是否就绪、WebView 内核版本、Shizuku/ADB、无障碍、通知使用权、后台启动限制、精确闹钟、存储余量、系统时间偏差、代理 | P0 |
| FR-DIAG-3 | 一键导出诊断包（zip：日志 + 版本矩阵 + 设备信息；**剔除**凭据与用户文件路径明细），发送前完整预览 | P0 |
| FR-DIAG-4 | 引擎"安全模式启动"（本轮暂停全部三方插件）与崩溃归因（哪个插件的行导致 crash，safe-mode 语义沿用 `PLUGINS-CONTRACT §1.3`） | P0 |
| FR-DIAG-5 | Web 侧错误可见：WebView `onReceivedConsoleError`/`renderProcessGone` 记录并上报到自检；渲染进程挂掉 → 自动重建 WebView（保留 URL+重签 token） | P0 |

### 6.10 插件资产兼容（FR-COMPAT）——桌面式插件在移动端的自动纠正

**问题**：部分插件按典型**桌面** dsh 安装环境构建，其客户端产物里的资产引用是**裸根相对路径**（`/<package>/assets/xxx.webp`、`<package>/fonts/xxx.woff2`），且 `package.json` `exports` 缺 `"./assets/*"`。而现行 dsh web 的插件资产路由只有 `/plugins/<package>/assets/*`（且经 `exports` 自引用解析）——两类形态都 404，表现为图片/字体/动画加载不出来（首个实例：dsh-claude-style v0.24.0，mascot 动画帧 + @font-face 字体）。

**设计口径（用户 m00234 拍板）**：不能指望上游原作者改正——**补丁打在插件外面**：用户执行插件更新或新装后，壳自动检测这类问题并自动修正；桌面与移动环境的每一处差异都要有防范方案；**通用**——用户再安装任何其他有同类问题的插件，也能在安装后被自动修正。

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| FR-COMPAT-1 | **请求期资产别名**（`MainActivity.shouldInterceptRequest` 子资源分支调用 `PluginAssetCompat.intercept`）：loopback 主机 + `/<pkg>/<segment>/<file>` 资产形态（支持 `@scope/name`）+ 扩展名白名单（svg/png/webp/jpg/jpeg/gif/woff2/woff/ttf/otf/css/js）+ 物理文件存在 + canonical 防穿越 → 从 profile/engine 两个 node_modules 根读盘回造响应（正确 MIME + `X-DSH-Compat: plugin-asset-alias` 头），**不依赖插件 `exports`**；其余请求原样放行（合法 `/plugins/...` 由引擎路由服务） | P0 | 桌面式插件的图片/字体/动画在真机实际加载成功；logcat `DSH-COMPAT` 有 serve 记录；合法 `/plugins/...` 资产不受影响 |
| FR-COMPAT-2 | **安装/更新后自动发现**：`PluginAssetCompat.scan` 扫 profile 与引擎两处 node_modules——`exports` 缺 `"./assets/*"` 的包、`lib/client.js` 含裸根相对资产引用的包都进兼容清单；`onResume` 重扫（插件新装/更新后回前台即纳入纠正），清单供诊断页展示 | P0 | 新装/更新一个同类问题插件后无需任何操作即生效；清单可在自检页查看 |
| FR-COMPAT-3 | **桌面 vs 移动差异防范表**（实现见 `PluginAssetCompat.kt` 文件头）：G1 裸根相对资产 URL → 请求期别名；G2 CSS `url()` 包相对引用（相对文档解析为根绝对）→ 同上；G3 `exports` 缺 assets 段（`require.resolve` 自引用解析失败）→ 壳直接读盘；G4 WebView 字体策略 → 回造 `font/woff2` 正确 MIME；G5 文档 base 挂载位置差异 → 别名判定只看 pathname；G6 合法 `/plugins/...` 资产 URL → 不接管，原样放行 | P0 | 六项逐条有对应实现与验证记录 |

**非目标**：不修改插件文件本身（上游修复可并存，互不冲突）；不做通用 HTTP 反向代理（仅覆盖资产形态路径白名单）。

**实现状态（2026-12-28）**：已实现（`repo/android/src/com/dsh/shell/PluginAssetCompat.kt` + `MainActivity` 接线），kotlinc 全量编译 EXIT=0；真机验证待派（首验目标＝dsh-claude-style mascot webp 帧 + woff2 字体）。

---

## 7. 引擎升级设计（核心新功能，详见开发计划 §4）

### 7.1 什么可以被升级

| 组件 | 载体 | OTA | 说明 |
|---|---|---|---|
| dsh 本体 + Web 平面 bundle + 前端 dist + 我们的 JS 插件 + 构建期补丁 | `engine.zip`（扁平 npm 树，无符号链接）；**首发内嵌于 APK assets（D-3）**，之后的升级包走 OTA 下载 | ✅（首发随 APK；之后的升级走 OTA） | **t2 实测（Windows 树，2026-12-28）**：engine.zip 177,886,961 B（169.7 MiB），27,170 文件，原始 498.19 MiB，压缩率 0.3405；大头是 `@deepseek-ai/libreoffice-kit-win32-x64`（zip 内 74.6 MB）与 `sherpa-onnx-win-x64`（8.9 MB）。**t14 剪枝实测（2026-12-28）**：按用户拍板在装配脚本加平台剪枝清单（libreoffice-kit-{win32,darwin,linux,wasm}、sherpa-onnx-{win,linux,darwin,macos,wasm}、dsh-cua-{windows,darwin,linux} 及 win32 原生 helper；纯 JS 壳保留），重装配+重打包实测 **engine.zip 135,548,087 B（129.2 MiB）**，42,423 文件，原始 452,745,117 B，压缩率 0.2994，sha256 `7ac55ff7…806b`，较基线 −23.8%；E2E 主机侧演练 24/24 全绿。**CI Linux 口径**（`spike/evidence/T102-CI-LINUX-SIZE/`）：Linux CI 会装同量级的 `libreoffice-kit-linux-x64-glibc`，**全量闭包预计仍 ~165–170 MiB**；移动引擎剪枝后 129.2 MiB，剩余大头为 web 平面 bundle 与保留包 optionalDependencies 里的平台原生件（tmeet/cua-driver/sharp/rolldown/node-pty/esbuild 等，下一轮剪枝候选）。原 25–35MB 估算仍作废；D-3 只决定首发出厂包内嵌，不改变 M3 OTA 设计 |
| 三方 dsh 插件（含皮肤市场） | profile 目录下 pnpm 安装 | ✅（由 dsh 插件管理器负责，非本流程） | 装在引擎目录**之外**，引擎升级不影响 |
| Node 运行时 / `librg` / `libdshengine` | APK `nativeLibraryDir` | ❌（随 APK 更新） | Android 14+ 不可从应用目录 `dlopen`；由 APK 更新通道覆盖 |
| profile 模板 / 能力桥协议 / 控制副通道 | APK `assets` + Kotlin | ❌（随 APK 更新） | 版本矩阵保护：清单声明 `bridgeCompat`、`minShellVersion` |

### 7.2 状态机

> **D-3 首发路径补充（2026-12-23）**：首次启动没有网络下载阶段——`EngineManager` 直接校验并解压随 APK `assets` 出厂的 `engine.zip` 到 `files/engine/<sha16>/`，再进入探针/提交。下图是 **M3 OTA 升级**的状态机，首发后继续适用，本阶段不实现"首启下载引擎"分支。出厂包装载（T102/T103）尚未实现。

```
Unknown → Checking → UpToDate | Available(version)
Available → Downloading(%, resume) → Verifying(sha256 + ed25519) → Staged
Staged → Installing(解压到 engine/<sha16>/，写 .installed) → Probe(起一次引擎，等 android/host/ready)
Probe → Committed(切换 current 指针) | RolledBack(删除新目录，保留 lastError)
任意态 → Failed(reason) → 用户可见「重试 / 换源 / 查看日志 / 反馈」
```

要点：**先暂存后切换**（`current` 是指向 `engine/<sha16>` 的符号链接/记录文件），旧版本目录在升级成功后保留 N=1 份用于回滚（DSH-Android 现在装完即删其他版本，需改造）；探针失败自动回滚并给可读原因；下载支持断点续传与多源竞速（GitHub Release → raw.githubusercontent → jsDelivr ×4，3 秒轮询下一个，最多 60 秒，沿用 DSH-Android `UpdateFetch` 策略）；用户可自选镜像源与（可选）本地导入 engine.zip（校验签名）。

### 7.3 清单格式（`engine-latest.json`，format 1）

```jsonc
{
  "format": 1,
  "channel": "stable",
  "engine": { "version": "0.3.1", "dshVersion": "0.3.0-rc.4", "nodeVersion": "24.22.1" },
  "zip":  { "name": "engine-0.3.1.zip", "size": 31457280, "sha256": "…", "urls": ["…", "…"] },
  "sig":  { "algo": "ed25519", "value": "…", "keyId": "8f2c…" },
  "compat": { "minShellVersionCode": 30, "bridgeProtocol": 2, "abi": ["arm64-v8a"], "minSdk": 34 },
  "notes": { "zh": "markdown", "en": "markdown" },
  "publishedAt": "2026-12-20T00:00:00Z",
  "revertTo": "0.3.0"
}
```

壳侧校验顺序：`format` → `abi/minSdk` → `minShellVersionCode`（低于则提示"请先升级 App"）→ `keyId` 是否内置且未被撤销 → 签名 → SHA-256 → 解压路径越界检查（沿用 `require(out.path.startsWith(dir.canonicalPath))`）→ 探针。任何一步失败都**不得**切换 `current`。

### 7.4 UI（原生 Tab「引擎」）

1. **当前状态卡**：dsh 版本 · Node 版本 · 前端 dist 版本 · 协议版本 · 引擎进程状态（就绪/启动中/停止/失败） · 占用空间。
2. **更新卡**：通道选择（`stable` / `beta`，默认 stable；beta 需二次确认）·「检查更新」+「自动检查（每次开启引擎时检查一次，默认开）」· 可用更新显示大小与 Markdown 说明 · 进度条（下载字节、校验阶段文案、耗时、可取消）· 「已暂存，等待空闲重启生效」· 「立即重启」。
3. **高级**：回滚到上一版本 · 清除下载缓存 · 自定义源 URL · 本地导入 engine.zip · 引擎启动参数（沿用 DSH-Android 的兼容模式/JIT 开关与启动参数白名单校验）· 引擎常驻开关。
4. **风险提示**：升级说明里若含 breaking（对照上游 `docs/upgrade-guide/` 摘要）以 `Danger` 标签显示；三方插件与新版引擎不兼容时列出被拦插件（错误码 `engines.dsh` 范围不匹配）。

| ID | 验收 |
|---|---|
| FR-UPG-1 | 从 stable 检查→下载→校验→暂存→空闲重启→提交全链路成功；kill 进程/断网/低电情况下不损坏现有版本 |
| FR-UPG-2 | sha256 或签名不符：拒绝安装、删除文件、提示"校验失败"且不切换 current |
| FR-UPG-3 | 新版本起不来（探针超时/崩溃）：自动回滚，UI 显示失败日志入口，旧版本继续可用 |
| FR-UPG-4 | 会话数据（`DSH_HOME`）、三方插件、工作区文件在升级前后完整可用；升级说明里列出影响 |
| FR-UPG-5 | 回滚、清缓存、自定源、本地导入四项操作可用且有确认弹窗 |
| FR-UPG-6 | App 更新（APK）与引擎更新互相独立，UI 分别显示版本与通道，且版本矩阵不兼容时阻断（不是静默降级） |

### 7.5 升级客户端硬规则（借鉴官方桌面版，2026-12-28 回写）

> 依据：官方 dsh 桌面版（Electron）升级实现源码，详见知识库 [`sources/官方桌面版升级机制参考.md`](../../knowledge-base/sources/官方桌面版升级机制参考.md)（发布四步 + 客户端九条政策的浅显版）。以下四条为**不可协商的硬规则**，M3 升级客户端实现与验收必须逐条满足：

| # | 硬规则 | 口径 | 验收对应 |
|---|---|---|---|
| 1 | **只升不降** | 清单版本必须 semver **严格大于**本机版本才认；绝不降级（官方 `allowDowngrade=false` + `gt(版本, 本机)` 双保险） | FR-UPG-1 附则：降级清单视为"无更新" |
| 2 | **下载 + 安装双确认** | 检查到新版本只是提醒；**下载要用户确认一次**（显示目标版本号），**安装（重启生效）再确认一次**；两次确认的版本号必须与当时一致，不一致即作废；绝不自动下载、绝不趁退出偷装 | FR-UPG-1；§7.4 更新卡"已暂存，等待空闲重启生效"即第二道闸 |
| 3 | **开启即检查** | 引擎每次启动时自动检查一次更新，**不周期轮询**（用户 2026-12-28 拍板：取消每天定时检查；±20% 抖动随轮询取消而移除）；检查失败在「引擎」页给可读原因，手动「检查更新」可重试；**下载/安装失败的重试退避逻辑保留**（逐次翻倍、封顶） | FR-UPG-1；每次开启引擎的自动检查路径 |
| 4 | **白名单日志** | 升级过程落盘只记**白名单字段**：阶段、目标版本、整数进度、失败操作、固定错误码（认不出记 `UNCLASSIFIED`）；**原始报错文字、URL、请求数据一律不落盘**；JSONL 一行一条，带 schema 版本/序号/时间/本机版本 | FR-UPG-3 失败日志入口；§9 本地统计口径一致 |

其余可借鉴政策（**差分下载**→我们以 zip 整体 SHA-256 校验替代、**失败回滚**→§7.2 探针失败自动回滚已含、**强更策略**→可选增强、**换通道串行化**→通道切换期间禁止开始安装、旧确认作废）在参考文档 §二/§三有对照，实现时按知识库文档执行。

---

## 8. 非功能需求

| 类别 | 要求 |
|---|---|
| 性能 | 引擎冷启 ≤5s（P50）/≤9s（P90）；WebUI 首屏（含 JS 解析）≤2.5s（P50，中端机）；工具调用桥往返 ≤15ms（P50）；内存：`:engine` 堆上限 768MB，RSS 峰值（含 pnpm 子进程）≤1.2GB，超限前触发 GC 提示与优雅停止 |
| 包体 | APK（含 libnode/librg/内嵌 engine.zip）目标 **≤185MB**（**U-3 口径拍板 2026-12-26：用户选 C——真机 split APK 实测 181.6 MiB 超原 ≤180MB 软线 0.9%，未超 220MB 触发线，目标线抬至 185MB；220MB 触发线不变**）（原 DSH-Android 基线约 110MB + 前端 dist + Web 平面依赖增量）。**D-3 内嵌后的体积风险（2026-12-23）**：t14 主机实测 arm64 `libnode.so` 原件 138,701,472 B、`llvm-strip --strip-unneeded` 后 112,195,712 B（压缩只减分发体积，安装后仍占此量级）；前端 dist 发布载荷参考 0.858 MB。单 ABI 未 strip 含 dist ≈139.56 MB，占 220 MB 触发线的 63.44%，留给引擎 JS+壳 ≈81.30 MB；相对 ≤180 MB 目标只余 ≈41.30 MB。**引擎 JS 包（X）尚无实测值**。若同时内嵌 arm64+x86_64，两份均 strip 也已达 224,391,424 B，超过 220 MB（十进制）4.39 MB，加 dist 超 5.25 MB，且不含任何引擎 JS 与壳——**双 ABI 内嵌 + ≤220 MB 不成立**；详见 R-10。原「首次启动下载引擎」瘦身变体按 D-3 **本阶段不实现**（P2 仅作历史备选）。以上为预算风险，成品 APK 实测待 T102/S-6 |
| 存储 | 建议预留 500MB；低于 200MB 可用时阻止升级并提示；`files/engine/<old>` 仅保留 1 份 |
| 功耗 | 空闲（无常驻）时 `:engine` 停止、无 wakelock、通知不常驻；有任务时持 `PARTIAL_WAKE_LOCK`（10 分钟超时、30 秒节流续期；等待用户时不持有）；后台自动化在 Doze 下允许被推迟 ≥15min 并在 UI 说明 |
| 稳定 | 崩溃率（App）<0.3%，引擎熔断触发率 <0.2%/设备/天；WebView 渲染进程被杀后 3s 内自动重建 |
| 兼容 | **Android 14–16（API 34–36，D-11 已定最低 Android 14，取代 D-4 的安卓12）**；首发 ABI **已拍板（用户 m01236，2026-12-23）：arm64+x86_64 双 ABI 同进首发**（旧「x86_64 仅开发/模拟器、是否进包待 U-1」口径作废；安装后磁盘口径见 U-3，待 t14 出数后提请用户）；主流 ROM（MIUI/HyperOS、ColorOS、OriginOS、MagicOS、One UI、Pixel）；**OnePlus OxygenOS 保活策略纳入 S-5 实测范围（D-8 目标复核）**；WebView 内核 ≥120（低版本走降级提示；API 级别高不等于内核新）；不假设 GMS（区域围栏退化为 `addProximityAlert`） |
| i18n | 中文（默认）/ 英文 / 俄文，与 dsh 前端语言联动（`DSH_ANDROID_LOCALE` 语义沿用），新增语言只改 `locales_config.xml` + `values-<code>` |
| 无障碍 | 原生页通过 TalkBack 朗读（标题+用途+状态），触摸目标 ≥48dp；Web 平面无障碍由上游负责 |
| 安全 | §5 全部；不收集任何遥测（`otel`/`session-telemetry-otel` 行禁用）；日志脱敏；崩溃栈不外发（仅本地）|
| 合规 | 开源许可清单（App 内「关于」可读）；"社区项目，与 DeepSeek 官方无关联"声明；安装被 Play 保护机制拦截时的指引文案（v1+v2+v3 签名 + SHA-256 公布，沿用 DSH-Android 的做法与文档）|

---

## 9. 埋点与运维

- **默认零遥测**。仅本地统计（不外发）：引擎启动耗时、崩溃次数、权限授予率、升级成功/回滚次数，存 `files/dsh-home/metrics.json`，在「关于」里可查看与一键清除。
- 崩溃：不接入第三方 crashreporting；本地 `ApplicationExitInfo` + tombstone + bugreport 导出（FR-DIAG-3）。
- 若后续要加匿名统计：单独开关（默认关）、只发计数不发内容、独立域名、写入隐私说明。

---

## 10. 风险与开放问题

### 10.1 技术风险

| ID | 风险 | 影响 | 缓解 |
|---|---|---|---|
| R-1 | **dsh Web 前端在 WebView 内核上不可用**（esbuild/vite target、`??=`、`Array.prototype.at`、`structuredClone`、Container Queries、`Intl.Segmenter` 等） | 直接不可发布 | **Spike S1** 先验证 `@deepseek-ai/dsh-web-frontend` dist 在 Android WebView 120/130 上跑通并建立浏览器兼容基线。**D-11 已由用户定为 minSdk 34**，S-1 不再用于决定或提高 minSdk；Chromium 门槛只用于内核过低时的降级提示与兼容验证。注意系统 API ≥34 不保证 WebView ≥120（未更新内核的设备仍需实测）；截至 2026-12-23 S-1 为 Host 阻塞、未判定 |
| R-2 | **Web 平面在 bionic 上的隐藏依赖**：`dsh-terminal`(`pty`)、`node:sqlite`（`session-query-sqlite` 用 `:memory:`，0.2.2 时 Node 24 已带）、`sharp`(wasm 补丁)、`code-runtime-worker`(worker_threads)、`file-upload`(multer)、`dsh-cua` | 部分行启动失败 → 引擎整体起不来 | Spike S2：在 `:engine` 里逐行禁用不可用项（`terminal`、`cua-native`、`workspace-dependencies`、`directory-picker-native` → `-browse`），用 dsh 的 `optional` 启动语义，失败仅降级不阻断（沿用 DSH-Android 补丁 01–04 的思路）。**t21 初查更新（2026-12-23，模拟器实测+源码 grep，详见 `docs/M1-readiness.md` §9 与 RUNBOOK §2.4.1）**：① **内置 `node:sqlite` 模拟器实测可用**（SQLite 3.54.1，内存库建表/写读成功）——利好，本项风险下调；② **`node-pty`/`sharp` 未改包不可加载**（缺 `libutil.so.1`/`libvips-cpp.so.8.18.7`），但二者均**懒加载**（`subprocess-local`、`attachment-local`），失败有优雅降级路径（`SUBPROCESS_PTY_UNAVAILABLE` / sharp 失败测试可 mock），**不在 web server 启动路径上**，不会阻断引擎启动；影响是功能级（终端/PTY、附件图像）。**推断**：node-pty 缺失可能只是 Android util 并入 libc 所致，非根本不可移植——不得写成「Android 不可能」；模拟器口径 ≠ 真机，R4 未关闭 |
| R-3 | **无 SDK 通道后，壳丢失"会话真相"**：通知、悬浮球、后台屏、锁屏等待需要知道会话状态 | 关键体验缺失或需要双客户端 | AD-3 的控制副通道 `android/host/*`（引擎→壳推送最小事件集：turn 起止、待审批、等待用户）；Spike S4 确认不需要复制 `session.event` 全量 |
| R-4 | **两个客户端并发**（WebUI + 我们的原生入口），dsh 的会话/权限语义按 Peer 隔离 | 行为不一致（例如悬浮球任务不在 Web 里出现） | 原生入口一律"创建会话 + 深链到 Web 视图"，不自己跑 prompt；文档化 Peer 模型 |
| R-5 | 上游**每 2–4 周一个 rc 且带破坏性变更**（已基线在 0.3.0-rc.4：该区间 60 条升级指南、`ctx.sessionData` 重构、tool registry roots、React 19 客户端运行时；下一轮还会再来） | 引擎自升级 = 把上游 breaking 直接推到用户手机上 | 把 §4.4 的**迁移台账变成发布流程的强制环节**：每个 rc 先跑「补丁 dry-run → 契约测试 → 冒烟」进 beta 通道，稳定后进 stable；配合双通道 + 自动回滚（§7.2），让 beta 用户承接试错 |
| R-6 | **回环服务被同机 App 探测/暴力猜 token** | 手机被接管，最高危 | 随机端口 + 256bit token + Origin/Host 围栏 + 失败限流（5 次/分钟封禁本进程内该来源）+ 默认无任何非回环绑定；红队用例：从另一个测试 App 尝试 `curl 127.0.0.1:*` |
| R-7 | WebView 与 CSS 层面把 dsh 桌面布局挤爆（侧栏 + 会话 + 工作区文件树） | 可用性差 | 依赖上游 `useMediaQuery` 响应式；不足处在 `bundle-mobile` 里加窄屏 patch 行（只改配置，不改上游代码）；平板/折叠屏单独设计验收 |
| R-8 | pnpm 插件安装在手机存储上失败/慢（网络、镜像、磁盘） | 插件装不上 | 多镜像竞速（沿用上游 + DSH-Android 的 fallback）；安装进度与失败码可见；建议引擎升级与插件安装不同时进行 |
| R-9 | 系统杀后台 / ROM 省电策略 | 自动化漏跑、引擎被杀 | 保活引导 + 常驻通知 + 体检页 + 明确机型 FAQ（沿用 DSH-Android 文案与 `RomKeepAlive`） |
| R-10 | **D-3 内嵌后包体与下载量**：APK 目标 ≤185MB（U-3 口径拍板 2026-12-26 抬线，原 ≤180MB 软线作废），plan >220MB 触发复评（引擎升级 30MB 为原估算） | 转化率低、安装/分发门槛 | 主机实测（t14，非成品 APK）：arm64 libnode 原件 138,701,472 B、strip 后 112,195,712 B（安装后仍占 112–139 MB，压缩只救分发）；压缩参考：未 strip gzip 44.45 MB / deflate 44.64 / brotli 35.00；strip 后 gzip 40.44 / deflate 40.62 / **brotli 31.83 MB**。单 ABI 未 strip 含 dist ≈139.56 MB，占 220 MB 线 63.44%，余 ≈81.30 MB 给引擎 JS+壳（相对 ≤180MB 只余 ≈41.30 MB）；**引擎 JS 包 X 仍无实测值**。**双 ABI 即使两份都 strip = 224,391,424 B，已超 220 MB 4.39 MB；加 dist 0.858 MB 超 5.25 MB，且不含任何引擎 JS 与壳 → 双 ABI 内嵌 + ≤220 MB 不成立**。**U-1 已拍板（用户 m01236，2026-12-23）：双 ABI 同进首发**——旧队长建议「首发仅内嵌 arm64、x86_64 只作开发/CI」作废（历史建议留档）；连带 **U-3（安装后磁盘口径）待 t14 出数后提请用户，不代拍**：stored 档双 ABI strip 超线 4.39 MB；legacy deflate 文件体积可进线但丢 mmap；AAB split 下载量无代价。缓解：压缩/仅单 ABI/裁不可达包；首启下载瘦身变体与增量升级本阶段不实现。成品 APK 实测待 T102/S-6 |

### 10.2 产品/生态风险

| ID | 风险 | 缓解 |
|---|---|---|
| R-11 | 用户认为"WebUI 不像手机 App"（手势、返回、键盘、深色、字体） | FR-UI-* 的验收必须进发布门槛；壳尽量薄但不可少（顶栏/返回/键盘/升级提示） |
| R-12 | 插件 Web UI 为桌面设计，手机上不可用（皮肤市场的编辑器尤其明显） | 建立"手机已实测"标签机制（沿用 DSH-Android 插件索引的 `phone-tested`），实测反馈推给上游作者 |
| R-13 | 上游若改变 Web 分发形态，或 rc 节奏加快到跟不上 | 引擎包由我们自己构建与发布（含前端 dist，全部来自 npm 已发布产物，可镜像锁版）+ 台账门禁 + 与作者沟通；必要时**冻结 stable 通道的 dsh 版本**，只在新基线跑通后才推进 |
| R-14 | "已屏蔽有害应用" / 国内厂商安装拦截 | 三签名 + SHA-256 公告 + 安装指引页（照搬 DSH-Android 的两节文档） |
| R-15 | 法律与道德：短信发送、代下单、群聊抓取 | 明确红线：`sms_send`/`notification_reply` 每次确认；hardline 清单；首次使用高风险能力时弹说明；提供"能力总开关" |

### 10.3 开放问题（需决策，建议 M0 内定）

| ID | 问题 | 备选 | 建议 |
|---|---|---|---|
| Q-1 | ~~是否直接 fork DSH-Android 仓库改造~~ | — | **已决（2026-12-21）：新建仓库 `DSHA` + 按模块移植**（清单与 LOC 见 §4.5）。保留 Apache-2.0 归属声明（NOTICE + 提交注明来源）；不移植 `feature/conversation`、`feature/trajectory`、`core/session`、`core/remote` 等被 WebUI 取代的部分（≈12.5k 行） |
| Q-2 | 主界面是否需要原生 Tab 栏（对话/设置/自动化） | 全 WebView / 薄壳双 Tab（浏览器内导航 + 原生设置/权限页） | 薄壳双 Tab：默认停留 WebUI，原生页面只在权限/引擎/诊断/引导时出现，避免双重导航 |
| Q-3 | 引擎升级通道与签名私钥管理 | GitHub Release + CI 签 / 自建发布服务 | GitHub Releases 为主（沿用 update.json 机制），发布私钥进 CI Secret，支持 `keyId` 轮换与吊销列表内置 |
| Q-4 | 悬浮球/语音/输入法等入口是否首发 | P0 / P1 | P1：WebUI 首发不依赖；能力桥与授权链路首发完备，随后加壳层入口 |
| Q-5 | 是否需要远程主机（SSH 驱动电脑 dsh）| P0 / P2 | P2（本项目重点在本地引擎 + WebUI；SSH 客户端可后移至 M6） |
| Q-6 | minSdk / WebView 内核门槛 | **已定（D-11，取代 D-4）** | **用户拍板（2026-12-27）：最低 Android 14 / minSdk 34**（原 D-4 拍板安卓12/31 已被取代；原备选 29/31/33 不再待选，不再由 S-1 数据决定）。WebView <120 的低内核只读降级提示页保留；S-1 的 Chromium 结果只用于兼容/降级验证与记录最低可用经验值 |

---

## 11. 里程碑与人力（摘要，细节见开发计划）

| 里程碑 | 目标 | 出口 |
|---|---|---|
| **M0 可行性 Spike（1–2 周）** | 真机上：`:engine` 起 **0.3.0-rc.4 的 profile `DSHA`** → WebView 加载 → 能对话；同批启动 **libnode ≥24.22.3 产物线** | S-1…S-6 有实测结论、风险表更新、AD/Q 决策定稿。**注（2026-12-23）**：minSdk 不再等 S-1，已由用户 D-4 定为 31；**注（2026-12-27，D-11）**：下限再抬至 34（Android 14）；S-1 尚未判定，且 arm64 真机（R4）仍缺；不以决策已定冒充 Spike 已通过 |
| **M1 最小可用内核（4–5 周）** | **自建 libnode 预编译产物（Node ≥24.22.3，dsh 0.3 硬要求）** + profile `DSHA`（0.3.0-rc.4 基线，重锚补丁 04/05/13、弃用 SDK 通道相关补丁）+ 能力桥 + 权限页 + 引擎生命周期 + 引导 + 崩溃恢复 | alpha 内部包，10 条主流程通过 |
| **M2a 载荷与工具面真实化（2–3 周）** | 组合层补 execHosts 提供端 + 14 项设备工具从桩转真 + 保活/重启策略与体检页 + FR-CAP-5 工作目录端到端 + 壳侧 `files/dsh-home` 增量同步 + 息屏/锁屏冷启 + 内存红线治理（D-9 ①） | **alpha-2**：现有 Android 14+（API 34+）真机上工具面经 RPC 实测可调、息屏后可自恢复、工作目录端到端可用；**无 Shizuku 依赖、无新硬件依赖，可立即开工** |
| **M2b Shizuku/ADB 增强 + 后台屏（2–3 周）** | FR-SHK-1..5 全量、FR-CAP-4（Android 14+ 运行时门控保留为防御性代码——D-11 后 minSdk=34，API<34 分支实际不可达） | **beta-1**，能力对齐 DSH-Android 的 shell 侧部分；**进入条件**：16KB page 机型（RD-12）（DoD 真机矩阵已于 2026-12-27 按用户决定改为单设备+模拟器口径，不再作为进入条件；Android 14+ 已成 D-11 下限） |
| *（D-10 注，2026-12-24）* | 原单行「**M2 Shizuku/ADB 增强 + 后台屏**｜FR-SHK 全量、FR-CAP-4/5、保活与体检」按用户拍板拆为上方两行：**FR-CAP-5、保活、体检归 M2a**；**FR-SHK 全量与 FR-CAP-4 归 M2b**；beta-1 档位定义不变，只是推迟到有 shell 身份与 Android 14+ 机型的阶段 | 登记 [`docs/decisions/D-10-compat-floor-and-m2-revision.md`](decisions/D-10-compat-floor-and-m2-revision.md)；本轮只改口径，未开工 |
| **M3 引擎升级（2–3 周）** | §7 全量（含回滚、探针、多源、签名） | beta-2，升级演练 20 次全绿 |
| **M4 入口/自动化/打磨（2–3 周）** | FR-AUTO、FR-ENTRY、i18n、无障碍、性能达标 | RC，公开测试（100 人） |
| **M5 发布（1 周）** | 三签名发布 + 引擎清单 + 文档 | v1.0 GA |

人力：Android/Kotlin 1–2 人（壳 + 能力 + 生命周期）、Node/JS 1 人（bundle/插件/补丁/引擎产物线/升级）、QA/真机矩阵 0.5 人、设计 0.3 人（壳 + 权限页 + 引擎升级页）。**因 D-2 直接选 0.3 基线，M1 多出自建 libnode（3d）与 0.3 API 适配（约 4d）**，总量 ≈142 人日、日历 **13–17 周**（明细见开发计划 §5/§8）。

---

## 12. 发布验收清单（Definition of Done）

**功能**

- [ ] 冷启 ≤5s 进入 WebUI；无 root/Termux；引导三步可跳过且不阻塞
- [ ] 对话 / 轨迹 / 审批 / 提问 / 停止 / 插话在 WebUI 中可用；权限模式（仅可查看 / 询问 / 完全访问）行为与上游一致且 `dangerous` 设备工具总要确认
- [ ] 14 项权限页 1:1 对齐；授权后自动重试；「去系统设置」路径正确；体检页在 4 个主流 ROM 上给出可执行修复
- [ ] Shizuku 一键安装 + 开机启动引导；自连 ADB 配对一次成功；两条 shell 通道结果标注 `via …`
- [ ] 后台屏（Android 14+）：Agent 操作时前台不被占用；失败原因可见。**属 M2b（D-10）**；**D-11 后 minSdk=34，API<34 设备不可安装**，「API 31–33 降级原因可见」的预期结果随之下线（门控保留为防御性代码）
- [ ] 装一个 Web-only 插件（皮肤市场）→ 安装成功，其面板出现在 **dsh 原生设置页**，保存生效
- [ ] 引擎升级：正常链路 + 校验失败 + 探针失败自动回滚 + 回滚到上一版 + 本地导入，5 条用例全绿
- [ ] 自动化：定时/通知/充电/区域四类各 1 条规则 24h 内准点（±1min）跑通；漏跑有可见原因
- [ ] 诊断包导出脱敏；安全模式启动可用；熔断有引导

**质量**

- [ ] 单测：能力桥（超时/取消/挂起重查）、清单解析与校验、`RestartPolicy`、`PermissionCatalog` 与 `locales_config.xml` 一致性
- [ ] 契约测试：真引擎 + 假模型 + 假桥（对齐 DSH-Android `js/test/`），含 `capability/list` 快照与工具清单基线（防计费重排）
- [ ] 真机矩阵（**2026-12-27 用户决定：放弃多厂真机矩阵，改单设备+模拟器口径**）：现有真机 d25353bb（OnePlus 7T Pro，LineageOS 24 / Android 17 / API 37，高于 D-11 下限）+ x86_64 模拟器（API 31 档）过 P0 用例；多厂 ROM（小米/vivo/OPPO/三星等）覆盖降为设备到位后补验，不阻塞本期出口
- [ ] 性能基线：冷启、首屏、桥往返、内存峰值、后台 8h 耗电（对比无 DSH 的空载）
- [ ] 安全用例：同机 App 连回环端口被拒；无 token 的 API/upgrade 请求 401/403；诊断包不含 key；WebView 内核过低走降级页
- [ ] 无障碍（TalkBack）、字体缩放 200%、深色、i18n（zh/en）过一遍，无阻断
- [ ] 合规：许可清单、"与 DeepSeek 官方无关联"声明、SHA-256 公告、三方案签名校验（构建期检查脚本）

---

## 13. 附录

### 13.1 上游事实与引用位置

| 结论 | 出处 |
|---|---|
| DSH-Android 无 HTTP 服务、Compose 复刻 UI、`androidPanel` 受限面板 | `DSH-Android/docs/ARCHITECTURE.md`、`docs/ENGINE-CONTRACT.md §2.9` |
| Web 服务在 Android 侧缺失、`webOnly` 插件被拦 | `js/packages/plugin-extensions/precheck.js`（`ANDROID_UNAVAILABLE_SERVICES`）、`errors.js` 错误文案 |
| 引擎嵌入方式、环境变量、崩溃恢复、保活、Shizuku/ADB 细节 | `docs/ARCHITECTURE.md`（进程模型 / 生命周期 / 能力层） |
| 权限页 14 项与文案 | `app/src/main/java/io/github/jackwener/dsh/feature/settings/PermissionCatalog.kt`、`SettingsScreen.kt:PhoneSection` |
| 更新清单格式与容错策略 | `core/update/{UpdateManifest,AppUpdater,UpdateFetch}.kt`、`docs/RELEASE.md` |
| `dsh --profile web`、默认 `127.0.0.1:3080`、拒绝未指定地址、`--trusted-host`/`--public-url` | `@deepseek-ai/dsh` docs/subsystems/web-server.zh.md、`bundle/web-app/cordis.patch.yml` |
| 前端 dist 由 `dsh-web-app` 解析 `@deepseek-ai/dsh-web-frontend` 同包目录下的 `dist/index.html` 提供 | 实测 0.3.0-rc.4 的 `bundle/web-app/lib/index.js:78`；`@deepseek-ai/dsh-web-frontend@0.3.0-rc.4` dist 实测 2.53MB / 21 文件（BSD-3-Clause） |
| dsh Web 默认 `openBrowser: true`，经 npm `open` 起平台 opener 子进程；可用 `--no-open` / `openBrowser: false` 关闭 | 实测 0.3.0-rc.4 的 `bundle/web-app/lib/index.js:31-45, 169-188` |
| **23 个上游构建期补丁在 0.3.0-rc.4 上的可应用性**（部分取样，11 个目标包）：可直接应用 02/06/09/12/15/20 + llm-lite 系列 / **需重锚 04、05、13、07、11、21** / 待全树确认 01、19、24 | 本次实测：串行 `patch -p1 --dry-run` + 应用后看 `.rej`；失败点全是上下文漂移（`dsh-bash-local` 的 `execute(spec)` 上方增行、`dsh-attachment-local` 的 import 增加 `stat`、`dsh-official-bundles` 行结构变化、`dsh-sdk-jsonrpc-server` 偏移） |
| dsh 0.3 要求 **Node ≥ 24.22.3**（DSH-Android 的预编译产物标签是 24.22.1） | `docs/upgrade-guide/v0.2.3-alpha.1/node-24-22-3` |
| `(0.2.2-rc.5, 0.3.0-rc.4]` 区间共 **83 条**升级指南，其中 23 条已判定（11 条真要处理） | `tools/dsh-upgrade-ledger.mjs` 实测输出 `out/engine-upgrade-report.json`（见 §4.4-B） |
| 皮肤/面板类插件的 UI 确实挂在 dsh Web 设置面板上（G5 的证据） | npm：`dsh-dream-skin`、`@smalltailqwq/dsh-client-ui-skin-deep-whale-manager`（"Find it under Settings →"）、`dsh-ui-tweaks`（"在设置面板中实时调整对话界面"）、`dsh-opencode-palette`、`open-sea-skin` 等 |
| DSH-Android 各模块代码量（移植清单的分母） | 本次实测统计：`app/src/main/java/**` capability 6,634 / platform 3,909 / session 3,784 / conversation 4,745 / extensions 2,621 …；`js/packages` plugin-extensions 3,909 / plugin-guard 2,047 / plugin-device 483 |
| 设置页扩展点 `settings.section`、客户端模块（`dsh.client`）、`webserver/index-inject` | `docs/upgrade-guide/v0.2.2-rc.3/settings-section-plugins-page/`、`docs/cookbook/adding-a-settings-card.*`、`docs/subsystems/client-modules.zh.md` |

### 13.2 深链约定

```
dshdroid://permissions               原生 · 手机权限
dshdroid://permissions#accessibility 原生 · 手机权限（定位到项）
dshdroid://engine                    原生 · 引擎 Tab（升级）
dshdroid://diagnostics               原生 · 自检
dshdroid://web/settings              WebUI · dsh 设置
dshdroid://web/session/<id>          WebUI · 指定会话（需控制通道可解析，待 Spike S4 确认）
```

### 13.3 备选承载方案（若 S1 失败）

1. **`WebViewAssetLoader` + 反代**：把 `https://dsh.local/*` 代理到 loopback（同源、可上 HTTPS 特性），但需自己处理 SSE/upgrade 流式转发，复杂度显著上升，只作为兼容性兜底。
2. **官方 Desktop 形态复用**：长期与上游沟通一个"移动载体"契约（类似 Desktop 的 IPC 凭据交付），使 WebView 成为受支持的第二载体，而不是逆向适配。
3. **降级路线**：回到 DSH-Android 的 Compose UI + `androidPanel`，WebUI 仅作为"插件面板查看器"在需要时打开（保留插件 UI 可见性，代价是主界面双份实现）。

### 13.4 变更日志

- **v0.17（2026-12-28，品牌素材落地：App 图标 + 开屏画面）**：用户提供 logo（`DSHA-Logo-No-Text-Gold.jpg`，App 图标）与开屏图（`DSHA-Logo-Gold.jpg`），口径「启动画面不缩放图片，背景用黑色来填充整个屏幕」。§6.4 加**品牌素材**段：自适应图标（前景 66% 居中 + 品牌黑背景 + monochrome + legacy 兜底）+ 开屏两层实现（系统开屏纯黑不显示图标、`MainActivity` 原生层按固有像素 1:1 不缩放、三路径撤层）；`build.ps1` res 整树编译 + link 去 `-R`。验证 kotlinc EXIT=0、aapt2 compile+link EXIT=0；看板流水 120。通知栏/快捷方式图标复用同资源（FR-ENTRY-2 派工时接）。
- **v0.16（2026-12-28，用户拍板：插件资产兼容层进 PRD）**：新增 §6.10 **FR-COMPAT**（FR-COMPAT-1 请求期资产别名 / FR-COMPAT-2 安装更新后自动发现 / FR-COMPAT-3 桌面-移动差异防范表 G1–G6）——设计口径＝补丁打在插件外面、不修插件文件、通用自动纠正（用户 m00234：不能指望上游原作者改正，插件更新/新装后自动检测修正，桌面与移动差异全防范，其他同类插件同样被修正）；§6.4 FR-UI 表后加**适配最小化口径**（m00074：WebUI 不做过度适配，避免与插件冲突、违背原生 DSH 体验）。实现已落地（`PluginAssetCompat.kt` + `MainActivity` 接线，kotlinc 全量编译 EXIT=0），真机验证待派；看板流水 112/113。
- **v0.17（2026-12-28，t14 平台原生二进制剪枝实测）**：按用户 m00948 拍板在 `engine/tools/assemble-engine-tree.mjs` 加平台剪枝清单（libreoffice-kit-{win32,darwin,linux,wasm}、sherpa-onnx-{win,linux,darwin,macos,wasm}、dsh-cua-{windows,darwin,linux} 及 win32 原生 helper；纯 JS 壳保留），重新装配（42,408 文件，平台剪枝 3 项：libreoffice-kit-win32-x64 189.8MB / sherpa-onnx-win-x64 22.4MB / node-addon-require-builtin-win32-x64-msvc 0.3MB 原始体积）+ `--release` 重打包：**engine.zip 135,548,087 B（129.2 MiB）**，sha256 `7ac55ff75281936fb079639f7f447dec4002e76d72838fd85e8e427e5346806b`，较 t2 基线 169.7 MiB **−23.8%**；主机侧真实包 E2E 24/24 全绿（`repo/android/EngineRealPackageE2E.java`，阶段1 真实包升级提交→阶段2 探针失败回滚→阶段3 staged 双确认→阶段4 受保护基线/GC/回落）。§7.1 实测值回写；台账 `spike/evidence/T102-CI-LINUX-SIZE/ledger-record.md`；未达 25–35MB 估值，剩余大头为 web 平面 bundle 与保留包 optionalDependencies 平台件（下一轮剪枝候选）。未触碰 GitHub Release `engine-v0.3.0-rc.4`。
- **v0.16（2026-12-28，队长收尾两件小事）**：① CI Linux 引擎树体积口径落档（`spike/evidence/T102-CI-LINUX-SIZE/`）：本机无 Linux 环境、CI build-engine 仍有两处故意硬失败，用 t2 实测数据诚实推得 Linux 树预计 ~165–170 MiB（libreoffice-kit linux 变体同量级，**不会更小**），并给出移动引擎树剪枝排除 libreoffice-kit/sherpa-onnx 平台包可降至 ~95 MiB 的 M4 候选；§7.1 实测值回写。② 诊断页插件兼容清单（FR-COMPAT-1 消费端）接线任务 t13 已派 ui-engineer。仅改 §7.1 与本 changelog。
- **v0.15（2026-12-28，用户拍板：取消周期轮询，改为开启时检查）**：§7.4 更新卡自动检查口径由「每天一次」改为「每次开启引擎时检查一次，默认开」；§7.5 硬规则 3 由「失败翻倍退避」改为「**开启即检查**」——引擎每次启动自动检查一次更新、不周期轮询、±20% 抖动随轮询取消而移除；检查失败在「引擎」页给可读原因、手动「检查更新」可重试；下载/安装失败的重试退避逻辑保留。代码侧移除周期轮询调度，新增引擎启动时一次性检查入口。仅改 §7 与本 changelog，其余章节不动。
- **v0.14（2026-12-28，t1 文档回写）**：§7 新增 **7.5 升级客户端硬规则**（只升不降 / 下载+安装双确认 / 失败翻倍退避封顶 1h±20% 抖动 / JSONL 白名单日志四条硬规则，借鉴官方桌面版升级实现）；知识库新增 [`sources/官方桌面版升级机制参考.md`](../../knowledge-base/sources/官方桌面版升级机制参考.md)（发布四步 + 客户端九条政策浅显版）。仅改 §7 与本 changelog，其余章节不动。
- **v0.13（2026-12-27，用户决定：放弃多厂真机矩阵）**：§12 DoD 真机矩阵条目由「Android 14/15/16 × Pixel/小米/vivo/OPPO/三星至少 8 台」改为**单设备+模拟器口径**——现有真机 d25353bb（OnePlus 7T Pro，LineageOS 24 / Android 17 / API 37）+ x86_64 模拟器（API 31 档）过 P0 用例，多厂 ROM 覆盖降为设备到位后补验，不阻塞本期出口；§11 M2b 进入条件同步去掉「DoD `:676` 真机矩阵台数」一项（16KB page 机型 RD-12 保留为遗留检查项）。决策背景：设备不足，用户 2026-12-27 拍板放弃多厂矩阵（见 [`docs/M2-exit-review.md`](M2-exit-review.md) §5）。**（2026-12-28 补：t1 真机验收四项已回——① LAN 访问 PASS（同 Wi-Fi 可达、无 token 401 门禁生效；遗留：引擎端口随机，建议 LAN 模式固定端口）；② 开机自启开关两态 PASS（UI 开关行待 D-11 WIP 接线）；③ 32 次真实 prompt ~35min soak PASS（峰值 PSS ~501MB、RSS ~618MB 无漂移）；④ RD-12 如实：设备仅 4KB 页、无 16KB 机型可测，构建侧原生库 PT_LOAD 全 0x4000）——FR-UI-9/FR-PERM-7 验收列已标真机已验，详见 [`docs/M2-exit-review.md`](M2-exit-review.md) §5。）**
- **v0.12（2026-12-27，t80–t88 真机交付快照，lead）**：新增 §0.1 已实现口径与九个默认插件的 t88 版本表，更新文档状态；§6.2 加实现校正。交付范围：官方账号登录链路、九个最新兼容插件的构建期预装与运行时保留、去原生标题栏及应用名 DSHA、billion-context 代理启动、dsh-market 真机市场内安装/加载/卸载。提交 `db7a94c`、`d3cc6b5`、`2c04eed`、`812b84b` 均已推送；t88 全量 APK 的实测与残余边界见 §0.1。本版只记录 t80–t88 交付，不改写既有决策状态。
- **v0.11（2026-12-27，D-11 用户拍板口径）**：① **最低支持 Android 14 / minSdk 34**（取代 D-4/D-10① 的安卓12/31；构建脚本 `build.ps1`/`build-t73-fix.ps1` 已改 34，AndroidManifest 注释同步）；② **局域网访问提升为正式功能**（FR-UI-9 重写：默认关 + 风险披露 + 自选 IP + 固定 token，token 强制，release 包可用）；③ **开机自启开关**（FR-PERM-7 + 权限表 #15：默认关、`BOOT_COMPLETED` receiver、厂商 ROM 系统引导）；④ §2.2 非目标、AD-9、§4.6（决策表加 D-11 行、D-4/D-4追认标被取代）、P-1/P-3/P-4/P-5/P-8、FR-ENG-1、FR-CAP-4（门控保留为防御性代码）、FR-UI-10、权限表 files 行、FR-AUTO-1、§7.3 清单 minSdk、§8 兼容、R-1、Q-6、M0/M2a/M2b、§12 DoD 真机矩阵全部同步。历史证据文件（`spike/evidence/*` 等）不改写；决策登记见 [`docs/decisions/D-11-min-sdk34-and-lan-access.md`](decisions/D-11-min-sdk34-and-lan-access.md)。
- v0.9（2026-12-21）：首版草稿，含 M0 Spike 计划与 6 项待决问题。
- v0.9 同步（2026-12-23，D-3/D-4 用户拍板口径；实现与真机验证状态不变）：新增 §4.6（APK minSdk 31 与引擎 NDK 目标 API 26 分立、Android 12–16 平台约束与待核实项、D-3 首发内嵌/后续 OTA）；同步术语、非目标、AD-9、架构时序、供应链、FR-ENG-1/FR-UI-10/权限表/FR-AUTO-1、§7 首发路径说明与清单示例 minSdk、§8 包体/兼容（t14 主机实测体积风险）、R-1/R-10、Q-6、M0 注与真机矩阵。Q-6 关闭为已定；新增待用户确认 U-1（首发 ABI），未替用户作决定；无任何真机/成品 APK 数据被写成实测通过。
- v0.10（2026-12-23，D-8 用户拍板口径）：项目名与 App 名统一为 **DSHA**（「DSHA」「DSHA」作为项目名弃用；引擎 profile 名 `DSHA` 为技术标识符不改名；App 包名建议 `com.dsha.app` 提请 M1 定）；三条目标复核登记——插件/皮肤可安装（既有 G5 确认）、**Shizuku+无障碍授权后进行手机操作（新增能力项 G7/FR-CAP-7，集成方式留 M1+ 规划）**、**后台运行/定时任务唤醒 app 照常跑（G8，S-5 保活实测范围，OnePlus OxygenOS 纳入）**；决策登记表加 D-8 行；决策简报见 [`docs/decisions/D-8-naming-and-goals.md`](decisions/D-8-naming-and-goals.md)。历史证据文件（`spike/evidence/*` 等）不改写。
- v0.10（2026-12-23，t21 文档同步；实现与真机验证状态不变）：① **U-1 已由用户拍板（m01236）：arm64+x86_64 双 ABI 同进首发 APK**——§2.2、AD-9、D-4、§4.6、§8 兼容、R-10 各处旧「待 U-1」口径同步作废；旧队长建议「首发仅内嵌 arm64」留档不再适用；连带新待拍板项 **U-3**（PRD 缺「安装后磁盘占用」口径档，三档：stored 超线 4.39 MB / legacy deflate 丢 mmap / AAB split 无代价），待 t14 出数后提请用户，不代拍。② **P-9 更新**：T001/T001-X64 两枚 libnode.so 构建侧均已 16 KB 对齐（arm64 实测 3×PT_LOAD p_align=16384；x86_64 SHA256SUMS.json 全 16384），真机 16 KB 设备加载仍未测。③ **R-2 追加 t21 初查**：内置 `node:sqlite` 模拟器实测可用（利好，风险下调）；`node-pty`/`sharp` 未改包不可加载但均懒加载、有优雅降级，不阻断引擎启动，影响为功能级；node-pty 缺失疑为 bionic util 并入 libc，未验证，不下「Android 不可能」结论；模拟器口径 ≠ 真机（R4 未关闭）。实测与推断已分开标注。
