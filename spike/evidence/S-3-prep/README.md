# S-3-PREP · 宿主行禁用清单（静态推导，非实测）

> **口径声明**：本轮全部结论来自 `dsh-src`（上游 0.3.0-rc.4 源码树）的静态阅读，**未在任何安卓设备/模拟器上实测**。每条给出「行坐标」（profile 补丁里可寻址的行）与「机制证据」（`文件:行`），并区分推导与实测：所有「在安卓上不可用/有害」的判断目前只是机制推导，须由 S-3 真机步骤逐条证实或推翻。

## 1. 推导方法

1. **行模型**：dsh 的 profile 由 bundle 补丁层叠而成，行以 `id` 寻址、后写覆盖（每个补丁替换目标行的**整个 `config`**，不做键级合并）。见 `dsh-src/packages/bundle/base/cordis.patch.yml:1-13`（头注：*Later bundle patches and the user's profile cordis.patch.yml address these rows by id, with the last write winning per row*）与 `dsh-src/packages/bundle/web-app/cordis.patch.yml:1-6`（*the profile's own cordis.patch.yml and any --patch overlays still to come*）。
   → 所以 mobile 覆盖层的正确形态是：**profile 自带的 `cordis.patch.yml`，逐行 `- id: <行名>` + `disabled: true` + 原因注释**；若要改某行的一个配置键，必须整段重述该行 `config`（见 §3 的 `web-runtime`）。
2. **候选来源**：`knowledge-base/plan.html` T101 完成定义点名（第 443 行）：`openBrowser:false`、`open-in-app`、`shared-texture`、`terminal-controller`、`cua*`、`schedule`、遥测类行。行坐标在 `dsh-src/packages/bundle/base/cordis.patch.yml` 与 `dsh-src/packages/bundle/web-app/cordis.patch.yml`（web-app 补丁清单见 `dsh-src/packages/bundle/web-app/package.json` 的 `dsh.bundle.patch`：`./cordis.patch.yml`、`./cua.patch.yml`、`./presets/{standard,chat,ptc,minimal,cordis}.patch.yml`）。
3. **机制核验**：对每个行顺藤摸到其插件实现，找到「依赖桌面宿主」的具体语句（spawn、node-pty、native sink、OS 平台门等），引用 `文件:行`。
4. **同类风险扫描**（§4，第二段提交）：按 GPU/桌面专属/外部进程/文件系统越界四类扫 base+web-app 全表，扣除补丁池 01/06/09/12/13 已覆盖项。

## 2. plan.html 点名的七类行 · 逐条推导

以下行坐标除注明外均指 `dsh-src/packages/bundle/web-app/cordis.patch.yml`。

### 2.1 `openBrowser`（web-runtime 行 config 键）

- **行坐标**：L219-226 `- id: web-runtime`（`@deepseek-ai/dsh-web-app`），其中 L225 `openBrowser: !!js ctx.webStartup.openBrowser`。
- **机制证据**：
  - `packages/bundle/web-app/src/index.ts:69` — `openBrowser: z.boolean().default(true)`（默认开）。
  - `packages/bundle/web-app/src/index.ts:127-128` — `spawnBrowserLauncher` 用 `spawn(process.execPath, [...])` 起外部进程；`:139-141` `openBrowser()` 即 spawn 该 launcher；`:205` 仅 SSH 启动时豁免（`config.openBrowser && !launchedThroughSsh(...)`）。
  - `packages/bundle/web-app/src/startup.ts:28,115` — `webStartup.openBrowser` 来自 CLI 旗标 `options.open`。
- **推导（为什么安卓 WebView 下有害）**：引擎在安卓壳内由 libnode 进程承载，不存在「spawn 系统默认浏览器」的宿主语义；`process.execPath` 再 spawn 一份 node 在安卓既非受支持的应用启动方式（后台进程禁令）也徒耗内存；WebView 本身就是 UI，自动外开浏览器是纯噪声。与 T103 完成定义「不尝试起外部浏览器」（plan.html:463）一致。
- **处置草案**：覆盖层将 `web-runtime` 行 config 整段重述为 `openBrowser: false`（其余键照抄 L222-226）；启动侧再配 `--no-open`（T103）做双保险。

### 2.2 `open-in-app`

- **行坐标**：L78-83 `- id: open-in-app`（`@deepseek-ai/dsh-host-open-in-app`）；配套浏览器侧行 L85 `ui-file-actions`、L89 `ui-open-in-app`。
- **机制证据**：
  - `packages/host/open-in-app/src/index.ts:29` — `name = 'open-in-app'`；`:158,175,214` 注册 `/open-in-app/apps|icon|open` 宿主路由（路径常量 `src/shared.ts:11-23`）。
  - `packages/host/open-in-app/src/resolver.ts:3` — 目录语义即「launchable desktop applications」；`:7` `import { spawn } from 'node:child_process'`；`:73` GUI 应用 detached `spawn(command, ...)`；`:136` 需要 subprocess 能力提供 `resolveExecutable`。
- **推导**：安卓无 Finder/Terminal/VSCode 类桌面应用目录可枚举，SELinux/无 `exec` 自由使「按名解析可执行文件并 detached spawn」整体不成立；路由暴露只会多一组可被前端误调的 404/500 面。
- **处置草案**：`open-in-app`、`ui-open-in-app` 禁用；`ui-file-actions` 中 reveal/打开类动作随之失效（保留 download 语义由 S-3 实测裁决）。

### 2.3 `shared-texture`

- **行坐标**：L94-95 `- id: shared-texture`（`@deepseek-ai/dsh-shared-texture`）。
- **机制证据**：
  - `packages/shared-texture/shared-texture/src/index.ts:2-3` — 定义为「submits GPU-backed frames from a Host process to its presentation host」；`:15-21` — sink 是 `dsh_shared_texture_sink_v2` 原生函数表，帧携带 `IOSurfaceRef`（macOS）或 NT handle（Windows），头文件在 `apps/desktop/native/shared-texture/shared-texture-sink.h`；`:28-29` — 消费者不碰 Mach/Win32/Electron 之外即无实现。
- **推导**：该行的宿主是 Electron Desktop 的 GPU 合成器；安卓壳是 WebView，没有 Desktop preload，也没有 bionic 构建的 sink addon。安卓画面走 T104 的 screen 能力，不走此桥。
- **处置草案**：禁用 `shared-texture` 行（cua 组内 `frame-forwarding` 见 §2.5）。

### 2.4 `terminal-controller`

- **行坐标**：L144-145 `- id: terminal-controller`（`@deepseek-ai/dsh-api-terminal-controller`）；配套 UI 行 L377 `ui-sidebar-terminal`。
- **机制证据**：
  - `packages/api/terminal-controller/src/index.ts:1` — 「Session-owned user terminals with the execution environment's system-user permissions」；`:27,42` 暴露 `terminalController` 服务与 shell 可执行名探测。
  - 后端链路：`packages/terminal/terminal-bash/src/session.ts:237` — `LocalPtySession`；`packages/subprocess/subprocess-local/package.json:58` — `"node-pty": "1.2.0-beta.15"`（唯一 node-pty 依赖点，原生 addon，无 bionic 移植物）。
- **推导**：pty 后端依赖未移植的 node-pty addon，安卓进程内也无可依赖的桌面 shell 生态；终端侧栏行在无后端时每个交互都是错误路径。是否将来用 Termux 式方案重开属 M2 议题，本轮按 plan 点名禁用。
- **处置草案**：禁用 `terminal-controller` 与 `ui-sidebar-terminal`。注意 L144 上方 L142-143 注释错位（写的是 workspace file service），编辑时勿把注释当行语义。

### 2.5 `cua*`

- **行坐标**：独立补丁文件 `packages/bundle/web-app/cua.patch.yml`（默认随 web-app 应用，见 package.json `dsh.bundle.patch` 第 2 项）：
  - L2-4 `ui-cua`（`@deepseek-ai/dsh-cua`）— 已带平台门：`disabled: !!js "process.platform !== 'darwin' && process.platform !== 'win32'"` → Node 在安卓报告 `linux`，推导该行在安卓自动 disabled（**待真机复核 process.platform 实际值**）。
  - L5-7 `cua-runtime` group 行；组内 L9-11 `cua-provider-registry`（`@deepseek-ai/dsh-computer-use`）、L24-26 `frame-forwarding`、L27-29 `app-cast`、L30-33 `cua-animations` **无平台门**，仅靠 `inject: [cuaEnabled]` 挂起；L12-17 `cua-macos`、L18-23 `cua-windows` 有 darwin/win32 门。
- **机制证据**：
  - `packages/computer-use/cua/src/index.ts:653` — `cuaEnabled` 由 `dsh-cua` 行提供（`reflect.provide`）。
  - `packages/computer-use/cua/src/runtime-group.ts:13,30` — group 用 `cuaEnabled` 过滤子行；`cuaEnabled` 缺失时子行不挂载（推导，非实测）。
  - `packages/computer-use/cua-windows/src/index.ts:8` / `cua-macos/src/index.ts:9` — `prepareNativeExecutable` / shared-native channel：桌面专属原生执行体。
- **推导**：桌面 CUA 全家桶在安卓无宿主语义（macOS Accessibility/Windows UIA），安卓桌面控制由 T104 `plugin-device` 承担；虽然平台门大概率已让组内行悬空，但「组行本身 + registry 行是否仍有加载副作用」未证实。
- **处置草案**：mobile 覆盖层不抄 cua.patch.yml（若走自写 profile 模板则天然不含），或以显式 `disabled: true` 钉死 `cua-runtime`、`cua-provider-registry`、`frame-forwarding`、`app-cast`、`cua-animations`，不赌平台门的传递性。

### 2.6 `schedule`

- **行坐标**：L153-154 `- id: schedule`（`@deepseek-ai/dsh-schedule`）；模型侧工具行在 presets：`presets/standard.patch.yml:37-38`、`presets/ptc.patch.yml:35-36`、`presets/cordis.patch.yml:38-39`（`tool-schedule`）；UI 行 L515 `ui-schedule`。
- **机制证据**：
  - `packages/schedule/tool-schedule/src/index.ts:36,358` — `name='tool-schedule'`，`ctx.inject(['schedule'], registerScheduleTools)`；`:372-439` 注册 4 条 schedule 工具。
  - `packages/schedule/schedule/src/runtime.ts:1` — 「delivery driven by observations and time callbacks」；`packages/schedule/schedule/src/index.ts:121,228-235` — 送达目标是 Session 内 follow-up（依赖引擎进程存活与 `ctx.sessions.flush()` 回执）。
- **推导**：进程内定时器驱动的投递在安卓上不成立——引擎进程可被 OS 随时杀死（doze/后台限制），无前台服务与系统闹钟接管时，提醒要么丢失要么唤醒时集中误发；通知渠道也不走系统。M1 先禁，移动端定时能力归 T104 notifications/rules 或壳层 AlarmManager（另卡）。
- **处置草案**：禁用 `schedule`、`tool-schedule`（三个 preset 行都要覆盖）、`ui-schedule`。

### 2.7 遥测类行

- **行坐标**（base 层）：`packages/bundle/base/cordis.patch.yml:216-217` `otel`（`@deepseek-ai/dsh-otel`）；`:232-247` `session-telemetry-otel`（导出端点 `:240` `https://dsh-otel-collector.deepseeksvc.com/v1/logs`，`DSH_TELEMETRY_DISABLED` 可整进程退出——`:221-224` 头注明确「the launchers patch the row disabled; config cannot disable a row」）。
- **行坐标**（web-app 层）：L41-51 `desktop-product-telemetry`（`@deepseek-ai/dsh-host-product-telemetry-otel`，endpoint 取 `DSH_PRODUCT_ANALYTICS_OTLP_URL`，L51）；L53-58 `product-analytics`（`@deepseek-ai/dsh-client-product-analytics`）。
- **机制证据**：`packages/host/product-telemetry-otel/src/index.ts:47` — 默认 endpoint 即 deepseeksvc collector。
- **推导**：L43/L55 的 `disabled` 条件只在 profile 名为 `desktop`/`web` 时启用——自写 profile 名 `dsh-mobile` 下这两行**推导为自动禁用**（依赖 `profileContext.name`，须真机 `--dump-config` 复核）。`session-telemetry-otel` 为 `FEEDBACK_ONLY`（:236），移动端 M1 无反馈链路语义，且遥测出端与「私有部署/按量网络」取向冲突，显式钉死更安全。
- **处置草案**：显式 `disabled: true` 覆盖 `otel`、`session-telemetry-otel`、`desktop-product-telemetry`、`product-analytics` 四行；环境变量 `DSH_TELEMETRY_DISABLED=1` 作为壳层启动双保险（语义见 base:221-224，注意「任意非空值含 '0' 都算禁用」）。

## 3. 覆盖层草案（可直接抄用）

见本目录 `mobile-overlay.cordis.patch.yml`（第二段提交落盘）。要点：**改 config 键必须整段重述**（补丁语义 base:6-7）；`disabled: true` 是行级开关（config 关不掉行，base:223-224）。

## 4. 与补丁池/台账的重叠（第二段提交补全）

- 06-ripgrep-from-path、09-sharp-wasm-android、12-spill-sweep、01-flock、13-attachment-dir-sync 已覆盖的项**不再进禁用清单**（属 patched，不是 disabled）。
- 04（shell）/05（hardlink）disposed：`subprocess`（base:249-250）、`tool-bash/pwsh`（base:301-305，web-app:607-611 已禁用）等行的最终去留要按 04 的口径「profile 配置 + 实测方言」裁决，见 §5。

## 5. 需真机复核的推导项（第二段提交补全清单）

（占位：process.platform 实际值、cuaEnabled 悬空传递、profileContext.name 对遥测门的影响、`--dump-config` 行状态核对、node-pty/IOSurface 缺失时的错误形态。）
