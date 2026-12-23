# S-1 · WebView CSS 能力双通道探针与窄屏布局实测（t16）

> **状态：本卡取证完成；S-1 产品兼容性仍未判定。** 本文是 t6 之后新增的独立实测记录，不改写 t6 的产品错误边界结论，也不是 API 31–34/36 的兼容结论或内核最低版本结论。D-4 的 APK `minSdk = 31` / `targetSdk = 36` 是用户另行拍板，本矩阵不重开该决定；但**两个样本点不足以反推任何更低内核或其它 Android API 可达标**。
> 执行：webjs3 · 2026-12-23（Asia/Shanghai）· 仅新增 `spike/tools/s1-webview-host/` 下的探针与 `spike/evidence/S-1/` 证据，并补充 S-1 手册/RUNBOOK 用法；未 commit。

## 1. 结果摘要

| 项目 | 实测 | 结论 / 边界 |
|---|---|---|
| 双通道检测是否自洽 | WebView 124、149 均 `17/17` 条件一致，`anomalies=[]`，4 个正/负控制全部符合预期，`probeHealthy=true` | 探针方法及控制有效；**一致不等于每个 at-rule 都受支持**，见 §3 |
| WebView `124.0.6367.219` / Android 15 / API 35 | 11 项特性行为探针：9 项工作，`round()` 与 `text-autospace` 不工作；另有 4 个控制、2 个 at-rule 诊断全部一致 | 单一样本实测；不能写成“所有 Chromium 124 都如此”，更不能据此否定整个产品 |
| WebView `149.0.7827.5` / Android 17 / API 37（实验 AVD） | 11 项特性全部工作；4 个控制通过；2 个 at-rule 诊断 direct/at-supports 均 true | API 37 超出当前产品 API 31–36 基线，仅作较新内核对比样本；不代表真实 OEM 设备或其它 API 37 镜像 |
| API 37 探针页真实窄屏三档 | `wm size/density` 分别 320×568、360×640、412×915 @160dpi；三档 viewport 与请求一致，CSS 视口无横向溢出，页面内顶层块无重叠，截图为对应物理像素尺寸 | **只证明本探针页在 API 37/WebView 149 三档的布局**；不证明 DSH 产品 UI、触控目标、输入法/软键盘、安全区或横屏 |
| 版本矩阵 / 最低版本 | 仅 2 个端点样本 | API 31–34、36 及真实 OEM WebView、Chromium 120/130/中间版本均未采样；不能定 D-4 下限、不能算矩阵完成、不能写 S-1 Go/No-Go |

两个样本的可观察差异只有 `round()` 与 `text-autospace`；其余被测特性在两端都工作。没有测试中间版本，**不知道分界点在哪**，也不能由 Android API level 推断 Chromium 版本。

## 2. 环境、渲染后端与收尾状态

| 字段 | 样本 1 | 样本 2 |
|---|---|---|
| 串口 / AVD | `emulator-5554` / `dsh_x86_64` | `emulator-5556` / `dsh_api37`（独立 `ANDROID_AVD_HOME=tools\avd17`） |
| 系统 | Android 15 / API 35 / patch 2024-09-05；`google/sdk_gphone64_x86_64/emu64xa:15/AE3A.240806.043/12960925:userdebug/dev-keys` | Android 17 / API 37 / patch 2026-11-05；`google/sdk_gphone64_x86_64/emu64xa:17/CE4A.260930.018/17096306:userdebug/dev-keys` |
| WebView（`dumpsys webviewupdate`） | `com.google.android.webview 124.0.6367.219`，versionCode 636771938，targetSdk 34，enabled | `com.google.android.webview 149.0.7827.5`，versionCode 782700509，targetSdk 36，enabled |
| UA（CDP 原始） | `Mozilla/5.0 (Linux; Android 15; sdk_gphone64_x86_64 Build/AE3A.240806.043; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/124.0.6367.219 Mobile Safari/537.36` | `Mozilla/5.0 (Linux; Android 17; sdk_gphone64_x86_64 Build/CE4A.260930.018; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/149.0.7827.5 Mobile Safari/537.36` |
| 采样时 viewport | 412×915 CSS px，DPR 2.625；原始1080×2400、420dpi | 411×914 CSS px，DPR 2.625；原始1080×2400、420dpi（API 37 返回宽度比 1080/2.625 少 1px） |
| GPU / 渲染 | 原 t6 余留重启实例，`-gpu auto`：日志 GLES SwiftShader + Vulkan lavapipe，全软件 | **用 `-gpu swiftshader` 重启后可用**：日志 GLES/Vulkan 均 SwiftShader。原 `-gpu auto` 两次启动宿主后模拟器失去 shell 响应，未消除根因 |
| 宿主 | 自建最小 `com.dsh.s1host/.MainActivity`（t6 已有；JS/DOM storage 启用、混合内容策略记录见 `../webview-smoke/README.md`）；页面由本机静态服务经 `10.0.2.2:8790` 提供 | 同左 |
| 收尾 | `am force-stop`、`wm size reset`、`wm density reset`；最终回读 `Physical size: 1080x2400` / `Physical density: 420` | 同左；模拟器保持运行供后续任务使用 |

- 两端均为 **x86_64 模拟器、软件渲染**：只能作功能/兼容样本，不能用于 GPU 性能、帧率、功耗、冷启动、长稳或 S-6。API 37 的 SwiftShader 启动绕行是环境工作记录，不是性能结论。
- 设备最终回读与 AVD 属性：`environment/api35-device-final.txt`、`environment/api37-device-final.txt`、`environment/adb-devices-final.txt`。仿真器重启原始日志/诊断在 `environment/`。
- 取证期间 API 37 曾用原 `-gpu auto` 冷启成功但宿主一装/一启即失联；停止并保留同 AVD 数据，改 `-gpu swiftshader` 后恢复。未清数据、未改镜像。API 35 在诊断时被误停过一次，随即同 AVD、同配置、无 wipe 重启，版本与数据未变后完成采样；详见 §7。

## 3. 可复用工具、命令与检测口径

### 3.1 工具

| 文件（`repo/spike/tools/s1-webview-host/`） | 用途 |
|---|---|
| `css-probe.js` | 纯浏览器探针：`globalThis.dshCssProbe.run()` 返回 `{version, methods, conditions, legacyTwoArgumentMisuse, render, summary}`；每项同时记录 direct、注入 `@supports` 的检测、以及代表性样式的 `getComputedStyle`/CSSOM 行为证据 |
| `matrix-probe.html` | 探针页；加载 `css-probe.js`，完成后把结果写入 `globalThis.__DSH_MATRIX_RESULT__` 并显示 JSON 摘要 |
| `matrix-cdp.mjs` | 通过 WebView DevTools 协议导航到探针页、等待结果、落盘结果和 CDP 事件流；`node matrix-cdp.mjs <httpBase> <wsPath> <outPrefix> <url> [timeoutMs]`。退出码非 0 或未等到结果时不应写通过 |
| `layout-metrics.mjs` | 同一 DevTools 端点读取页面几何并输出 JSON；`node layout-metrics.mjs <httpBase> <wsPath> <outputJson>` |

原有 t6 工具 `serve.py`、宿主源码/APK 仍是静态服务和容器；本文只记录新探针的用法。

### 3.2 实跑命令骨架（PowerShell）

```powershell
$adb = 'C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe'
$node = '<Node 可执行文件>'       # 实跑用 DSH 安装目录 runtime 内的 node.exe；Node 需带 WebSocket 全局
$python = 'C:\Users\ishan\AppData\Local\Programs\Python\Python312\python.exe'
$tools = 'C:\LOCAL\DSHA\repo\spike\tools\s1-webview-host'
$serial = 'emulator-5556'

# 1) 本机静态服务；正文 matrix-probe.html 同目录 css-probe.js。日志另存，勿用 WindowsApps 的 python 占位别名。
& $python "$tools\serve.py" --root $tools --port 8790 --bind 0.0.0.0 --log '<matrix-http.log>'
# 2) 仅示例：宿主已安装时加载探针。实际采样时宿主的默认地址不应替代本步显式 URL。
& $adb -s $serial shell am force-stop com.dsh.s1host
& $adb -s $serial shell am start -n com.dsh.s1host/.MainActivity --es url 'http://10.0.2.2:8790/matrix-probe.html'

# 3) 取新 PID 与 DevTools page；force-stop 或重装后 socket/PID 会变，必须重新 forward。
$appPid = ((& $adb -s $serial shell pidof com.dsh.s1host) -join '').Trim()
& $adb -s $serial forward tcp:9232 "localabstract:webview_devtools_remote_$appPid"
$list = (curl.exe -s 'http://127.0.0.1:9232/json/list') -join "`n" | ConvertFrom-Json
$wsPath = ([uri]$list[0].webSocketDebuggerUrl).AbsolutePath

# 4) 采结果与几何；outPrefix 按样本/档位单独命名，避免覆盖。
& $node "$tools\matrix-cdp.mjs" 'http://127.0.0.1:9232' $wsPath '<outPrefix>' 'http://10.0.2.2:8790/matrix-probe.html' 30000
& $node "$tools\layout-metrics.mjs" 'http://127.0.0.1:9232' $wsPath '<layout.json>'
```

- 采样结束用 `adb forward --remove tcp:9232` 清端口；换样本/档位重新取 PID 和 `$wsPath`。不要用旧 socket 对新进程下结论。
- 原始 PNG 用二进制安全的 `adb exec-out screencap -p`（本卡用 `environment/capture_screen.py <serial> <dest>` 校验 PNG 签名/IHDR/IEND/尺寸）。实测 PowerShell 文本重定向会把 PNG 写坏；不能把坏图当截图证据。
- API 37 的可用启动配置（无 wipe）：工作区 `emulator.exe -avd dsh_api37 -no-window -no-audio -no-snapshot-save -gpu swiftshader`，环境指向 `tools\avd17` 与工作区 SDK；仅记录本环境可用性。

### 3.3 双通道方法与反例（M1 应直接复用）

对同一完整条件字符串 `condition`（如 `selector(:has(*))` 或 `(container-type: inline-size)`）：

1. **direct**：`CSS.supports(condition)` —— 只传一个完整条件。
2. **at-supports 注入**：向页面插入唯一 `<style>@supports <同一个 condition> { #<唯一节点> { --dsh-probe-applied: applied; } }</style>`，读取 `getComputedStyle(节点).getPropertyValue('--dsh-probe-applied')` 是否生效，随后移除节点与 style。
3. 两者比较，`direct !== atSupports` 计为 anomaly；本卡两样本均 0。另设正控制 `selector(:is(*))`、`(display: grid)` 为 true，负控制未知伪类、非法值 `(display: dsh-probe-invalid-value)` 为 false。

**错误重载反例（两样本全部返回 false，不能据此判不支持）：**

```js
CSS.supports('selector(:has(a))', 'a')  // ❌ 两参数重载不是 selector 支持查询
CSS.supports('selector(:has(*))', '*')  // ❌ 同一 :has() 的错误写法
CSS.supports('selector(&)', 'a')        // ❌ 同一嵌套 selector 的错误写法
```

**at-rule 的诊断陷阱：** `CSS.supports('at-rule(@property)')` 与 `CSS.supports('at-rule(@layer)')` 在 WebView 124 返回 false（direct 与注入均 false），但 124 的 `@property`、`@layer` **实际生效**（CSSOM 解析出规则并得到预期 computed color）。所以这两个 false 是该方法/该内核的诊断限制，不是特性缺失，也不能拿它做 M1 的功能门禁。正确行为证据是用 CSSOM 检查规则类型 + `getComputedStyle` 读应用结果；例如本卡 `render.property.applied=true`、`render.layer.applied=true`。同理，`CSS.supports('@property ...')` 不是有效的直接条件写法。

## 4. 探针实测矩阵

以下“124/149 实测”均为对应 WebView 中 `conditions.id.direct/atSupports` 与 `render` 的实际原始结果，**不是文档推断**。`124` 栏的失败只说明该样本缺特性，不等于 S-1 整链 No-Go。

| 特性 | 124.0.6367.219 实测 | 149.0.7827.5 实测 | PRD / 上游样式依赖点 | 不支持时的降级成本（工程评估，未实施） |
|---|---|---|---|---|
| `@container` | ✅ 条件 true/true；内层命中 rgb(10,20,30)，负例保持回退背景 rgb(1,2,3)；规则为 `CSSContainerRule` | ✅ 同左 | **PRD R-1 明列 Container Queries**；上游大量实际使用，如 `ui-conversation/.../ConversationRoot.module.css:178`、`InputBar.module.css:324`、`ui-deliverables/.../Deliverables.module.css:32`、`ui-trajectory/.../TrajectoryTable.module.css:523`、`ui-workspace/.../WorkspaceBrowser.module.css:390` | 两样本天然支持，无需回退。旧端若不支持，条件块样式整体不生效，宽/窄布局切换会失效；需改 viewport 媒体查询、容器测量 + JS/CSS 变量，多处联动，**高** |
| `cqi`（容器查询单位） | ✅ `(width:10cqi)` true/true；真实宽度 20px，非法回退宽度 33px | ✅ 同左 | 同属容器查询；上游 `ui-session-panel/.../SessionPanel.module.css:47` 用 `100cqw` 配合 `round()`，`ui-plugin-manager/.../PluginManagerPage.module.css:111,247`、`ui-sidebar/.../SidebarRoot.module.css:559`、`ui-trajectory/.../TrajectoryTable.module.css:784` 等使用 cqw/cqi | 两样本支持。旧端不支持时尺寸声明倒退/丢失，可能塌缩或超宽；需 JS/容器实测像素替代，**高** |
| `:has()` | ✅ 条件 true/true；命中元素 outline rgb(4,5,6)、背景 rgb(1,2,3)，结构不符合时不命中 | ✅ 同左 | PRD 未逐项点名；上游状态/相邻关系广泛依赖，如 `ConversationRoot.module.css:33,105,403,626,632,636,699,715`、`ui-workspace/.../WorkspaceBrowser.module.css:24,92,167,174,179,217`、`ui-chat/.../ChatView.module.css:101–195`、`ui-primitives/.../MarkdownText.module.css` 多处 | 两样本支持。旧端条件完全失配，可能隐藏/显示、滚动锚点、溢出状态错误；需数据属性/状态类由 JS 显式切换，**中–高** |
| CSS 嵌套 `&` | ✅ `selector(&)` true/true；父规则 rgb(1,2,3)，嵌套子规则 rgb(4,5,6) | ✅ 同左 | PRD 未逐项点名；上游 CSS Modules 编写期大量使用嵌套；**构建链可能已展平，本次未证明运行时 dist 需要原生嵌套** | 若最终 bundle 需原生嵌套，旧端丢失嵌套规则；可在构建阶段转译或改写平铺选择器，**低–中（取决于构建链）** |
| `text-wrap: balance` | ✅ 条件 true/true；computed `balance` | ✅ 同左 | PRD 未逐项点名；上游美观/标题换行用，如 `ui-directory-picker-browse/.../DeviceSection.module.css:28,93`、`ui-settings-account/.../HeroGreeting.module.css:6` | 旧端忽略声明，退回 normal 换行，文字仍可读；主要影响标题均衡，**低** |
| `@property` | ✅ **行为生效**：声明解析为 `CSSPropertyRule`，computed rgb(12,34,56)；注意 `at-rule(@property)` 诊断 false/false 属检测限制（§3） | ✅ 条件 diagnostic true/true，且行为生效同左 | PRD 未逐项点名；上游类型化自定义属性用于尺寸/动画/滚动条，如 `ConversationRoot.module.css:459–532`、`ui-chat/.../ChatView.module.css:92`、`ui-dockkit/.../dockkit.module.css:273,279`、`ui-layout/.../AppFrame.module.css:130`、`ui-theme/src/styles/scrollbar.css:19,25` | 旧端声明被忽略，类型化初始值、继承/过渡插值可能退化；需改普通自定义属性/JS 或静态回退，**中–高（视用途）** |
| `@layer` | ✅ **行为生效**：解析出 `CSSLayerStatementRule`/`CSSLayerBlockRule`，computed rgb(10,20,30)；`at-rule(@layer)` 诊断 false 不能当不支持 | ✅ 行为与诊断均生效 | 本次组合 grep 前 250 条中未见直接使用（不是全仓不存在的证明）；PRD 未逐项点名；列为通用级联能力观察项，当前**未确认直接依赖** | 若未采用则暂无成本；未来若用，旧端整层规则被忽略，可用特异性/源码顺序替代，**当前低** |
| `dvh` | ✅ 条件 true/true；真实 computed 高 915.048px，非法回退高 37px（原生 viewport 915） | ✅ 条件 true/true；真实 computed 高 914.286px（viewport 914） | PRD 未逐项点名；上游浮层/菜单/对话框防越界大量用 `100dvh`，如 `dockkit.module.css:819,821`、`ui-directory-picker-browse/.../DirectoryBrowser.module.css:7`、`ui-approval/.../ApprovalPanel.module.css:97`、`ui-primitives/.../Menu.module.css:148,443,453,494`，且 `RiskConfirmation.module.css:13` 有 `@supports (height:100dvh)` 回退 | 旧端声明无效，浮层可能超出可视区；部分处已有变量/vh 回退，但需逐处核查，键盘弹出与地址栏变化更敏感，**中** |
| `svh` | ✅ 条件 true/true；真实 computed 高 915.048px（与 dvh 同值，回退已排除） | ✅ 条件 true/true；真实 computed 高 914.286px | PRD 未逐项点名；本次源码 grep 未确认直接使用；作为小视口单位覆盖项 | 旧端忽略，可退回 vh/固定高度；当前未确认上游依赖，**低–中** |
| `color-mix()` | ✅ 条件 true/true；computed `color(srgb 0.5 0 0.5)` | ✅ 同左 | PRD 未逐项点名；上游主题色/透明叠层大量使用，如 `dockkit.module.css:679,743`、`ui-theme/src/styles/design-platform.css:179,225,254,306,334,380,409,463,502,514`、`ui-trajectory/.../TrajectoryTimeline.module.css` / `TrajectoryTable.module.css`、`ImportSessions.module.css:124–125` 等 | 旧端含 `color-mix()` 的声明整体失效，背景/边框/文字可能透明、丢色或对比度不足；需预生成静态颜色或回退 token，贯穿主题与多组件，**高** |
| `round()` | ❌ 条件 false/false；`width: round(nearest,13px,4px)` 未生效，computed 宽为回退 77px（不是预期 12px） | ✅ 条件 true/true；computed 宽 12px（相对回退 77px） | PRD 未逐项点名；上游实测一处关键计算在 `ui-session-panel/.../SessionPanel.module.css:47`：`calc((round(nearest, 100cqw, 1px) - ...)*10000000 + 1px)` 用于侧栏面板净宽/定位耦合 | 旧端该 round/calc 无法按预期解析，实测仅证明探针回退保留；上游可能导致会话侧栏面板宽度或定位异常，需改写 calc/JS 测量或提供回退，**中** |
| `field-sizing: content` | ✅ 条件 true/true；computed `content` | ✅ 同左 | PRD 未逐项点名；上游 `ui-message-feedback/.../FeedbackDialog.module.css:77` textarea 自动随内容定尺寸 | 旧端 textarea 停留默认高度、可能需滚动；可用 rows/JS auto-size 回退，影响单个反馈对话框，**低–中** |
| `text-autospace: normal` | ❌ 条件 false/false；computed 为空串，声明未生效 | ✅ 条件 true/true；computed `normal`（探针同时写 `no-autospace` 回退与 `normal`，读出 normal） | PRD 未逐项点名；上游 `client/web/src/base.css:38` 与 `:126` 使用 normal/no-autospace，属中西文混排排版细节 | 旧端忽略，文字仍正常渲染，仅自动间距缺失；可接受或通过局部排版补偿，**低–中** |

**依赖点口径：** PRD 已确认明列的是 Container Queries 与总体内核/WebView 基线；其余逐项主要是**上游源码实际依赖**，不是把每一个 CSS 函数冒充为 PRD 原文要求。`dsh-src/packages/**/*.css` grep 是源码层证据；dist 会经构建/压缩/转译，动态插件 bundle 未逐一审计，故“源码使用”不等于“每个最终 bundle 都原样包含该语法”。矩阵用于评估降级面，不替代产品链路实测。

原始逐项值：各样本 `matrix-matrix.json`（`conditions[]`、`render.*`、`legacyTwoArgumentMisuse`、`summary`）与 `matrix-cdp-events.jsonl`；汇总见 `summary.json`。

## 5. API 37 真实窄屏三档（仅探针页）

每档先 `adb -s emulator-5556 shell wm size <WxH>`、`wm density 160`，force-stop 后新进程加载同一 `matrix-probe.html`，取新 PID/socket，再分别采集矩阵、几何和二进制截图；不是 DevTools device metrics 模拟。

| 档位 / 证据目录（`03-api37-narrow/`） | `wm` 回读 | `innerWidth×innerHeight` / DPR | document clientWidth / scrollWidth | max visible right | 横向溢出 / 页内顶层重叠 | 截图 |
|---|---|---|---|---|---|---|
| `01-320x568-d160` | `Physical size: 1080x2400` / `Override size: 320x568`；`Physical density: 420` / `Override density: 160` | 320×568 / 1 | 320 / 320 | 296px | false / `[]` | PNG 320×568，36,533 B |
| `02-360x640-d160` | `Physical size: 1080x2400` / `Override size: 360x640`；`Physical density: 420` / `Override density: 160` | 360×640 / 1 | 360 / 360 | 336px | false / `[]` | PNG 360×640，47,867 B |
| `03-412x915-d160` | `Physical size: 1080x2400` / `Override size: 412x915`；`Physical density: 420` / `Override density: 160` | 412×915 / 1 | 412 / 412 | 388px | false / `[]` | PNG 412×915，71,676 B |

- 三档均为 WebView `149.0.7827.5`、Chrome/149 UA，`matrix` 17/17 自洽且 `round()`/`text-autospace` 生效。`layouts` 中 `elementsExceedingViewportRight=[]`、`overlappingTopLevelBlocks=[]`；右侧 24px 为页面设计 margin，标题、正文、`pre` 均在容器内。
- 人工看图：h1 在 320/360 自然换行；等宽 JSON 摘要按探针页自有的 `white-space: pre-wrap; overflow-wrap: anywhere` 在边界换行，未横向截断；页面长，三档首屏底部内容本来在 fold 以下，需要纵向滚动，属预期。API 37 的透明系统手势条会覆盖屏幕底缘几像素，探针页底部文字滚动经过该区域时视觉上被系统导航条压住；这是 OS 窗口装饰，不是 DOM 元素互相重叠，也不是横向溢出。若用于产品结论，必须另验底部安全区/滚动 padding 与可点区域。
- 页内指纹是独立纯 HTML 探针，不是 DSH 产品错误边界，也不是产品 UI；所以这里的“无溢出”只说明该探针在两样本的渲染与三档几何正常，不替代真实 Host 首屏、会话列表、输入框、按钮 44dp、工具栏/侧栏、长英文/长路径、横屏、软键盘或缩放的验证。t6 的错误边界结论保持原样，不重判。
- 三档之后已重置 API 37，并与 API 35 一并回读 native 1080×2400 / 420dpi（见 §2）。

## 6. Chromium / WebView 矩阵还缺什么

| 样本 | 状态 | 能说明 | 不能说明 |
|---|---|---|---|
| Android 15 / API 35 x86_64，WebView 124.0.6367.219 | 已采（本报告） | 该镜像该内核：11 项中 9 项探针工作，`round()`、`text-autospace` 不工作；三档仅产品外探针的布局结论不可外推 | 其它 124 构建、OEM 设备、产品整链、性能 |
| Android 17 / API 37 x86_64 实验镜像，WebView 149.0.7827.5 | 已采（本报告，另属 emu17 的 AVD） | 较新内核样本 11 项全工作；探针页三档几何正常 | 当前支持 API 范围内的设备都如此、真实机/厂商 WebView、兼容达标签字 |
| Android 12 / API 31 | **未采** | — | 不能假定其 System WebView 与 124 相同；API 31 是 D-4 安装基线，需真机/镜像实测 |
| Android 13/14/16（API 32/33/34/36） | **未采** | — | 各系统镜像自带内核、可更新 WebView 均可能不同；API 36 是 targetSdk，不等于内核版本 |
| 真机 arm64 + 各 OEM WebView（三星/小米等可更新） | **未采** | — | 模拟器 Google WebView 不代表 OEM 内核或设备行为 |
| Chromium/WebView 120（PRD 目标基线）、130、当前稳定版与中间版本 | **未采** | — | 本卡只有 124 与 149 两个点，无法定 `round()`/`text-autospace` 分界，更不能定 D-4 最低内核；需可控旧内核/不同镜像或真机取证 |
| 低内核降级行为（FR-UI-10 提示、只读降级） | **未测** | — | 本探针只测 CSS 能力，不是产品降级实现；有旧内核设备后还需验证用户可见行为 |

**结论：** 双通道探针和两个实测样本已交付，t16 取证完成；**兼容矩阵仍未完成，S-1 产品首屏/核心流程仍未判定（Host 阻塞沿用 t6）**。真实 Host 产品取证由后续任务接续，不能用此探针页替代；D-4 已拍板，不由此表重定 minSdk，也不产生新的内核最低版本决定。

## 7. 偏差、事故与恢复记录

- **API 35 模拟器误停一次**：早期用 PowerShell `Start-Process` 尝试给 adb 加超时，因环境存在重复 `NO_PROXY` 键启动未成功，却把仍保存的旧进程对象当作新 adb 杀掉，实际终止了 `emulator-5554` 的 qemu。发现后立即用同 AVD、无 wipe 的 `-gpu auto` 重启；08:57:38 启动，08:58:10 前 boot 完成，旧应用/数据仍在。之后 API 35 样本由新 PID 采集，版本/分辨率回读一致。已告知同时使用设备的 emu17，确认未造成其数据损失；此处如实记录，避免把重启后的结果说成从未中断。
- **API 37 原配置失联**：`-gpu auto` 下模拟器 adb 为 device 但 shell/logcat 超时、qemu 高占用不前进，重启并保留数据后再次可复现；未查明是 `auto` 组合问题还是该实验镜像的偶发。改 `-gpu swiftshader` 后正常完成，故只宣称该工作配置可用，不宣称原配置稳定或已修复。软件渲染边界继续有效。
- **截图/解析早期失败已纠正**：PowerShell 文本重定向的 PNG 非合法二进制，已用二进制安全方式重采并校验，不入判定；`layout-metrics.mjs` 首次把 CDP `returnByValue` 的字符串当对象解析失败，修复为字符串 JSON.parse 后重跑三档几何并覆盖为有效结果。原始矩阵/事件流不受影响。

## 8. 证据清单与复现入口

- `01-api35-webview124/`、`02-api37-webview149/`：各含 `cdp-target.json`、`matrix-matrix.json`、`matrix-cdp-events.jsonl`、`matrix-capture-meta.json`、`probe-screen.png`。原始截图均已校验 PNG 并人工查看。
- `03-api37-narrow/01-320x568-d160/`、`02-360x640-d160/`、`03-412x915-d160/`：各含 `wm-size-after.txt`、`wm-density-after.txt`（该档实际生效的 `Physical` 与 `Override` 回读）、`am-start.txt`、`pid.txt`、`cdp-target.json`、`matrix-matrix.json`、`matrix-cdp-events.jsonl`、`matrix-capture-meta.json`、`matrix-cdp.stdout.txt`、`layout.json`、`layout-metrics.stdout.txt`、`probe-screen.png`。
- `environment/`：终态设备回读、重启/启动日志、有界 adb/截屏辅助脚本与排障记录；`server-logs/`：静态请求日志；`summary.json`：由原始结果抽取的机器可读汇总（不替代原始文件）。
- 工具：`repo/spike/tools/s1-webview-host/css-probe.js`、`matrix-probe.html`、`matrix-cdp.mjs`、`layout-metrics.mjs`；t6 静态宿主/服务见同目录既有文件及 `../webview-smoke/README.md`。
- M1 可直接复制 S-1 手册「CSS 能力双通道探针（M1 复用）」小节检测片段；检测结果只代表被问内核的那个 WebView，跨系统/设备必须重新实测。

## 9. 仍需真机 / 后续任务

1. **产品真实首屏与核心流程**：需要完整真实 Host 注入、产品 UI 挂载、登录态/会话列表/发消息/设置/插件注入等，由后续 Host/真机任务续做；本卡未修 Host、未改产品代码。
2. **更多内核样本**：API 31–36 真机或厂商镜像、PRD 基线与中间版本、低内核降级行为；记录每次 `dumpsys webviewupdate` 原始版本、UA 与启动/崩点。
3. **真机窗口因素**：软键盘/输入法、安全区/刘海/手势条、横屏与折叠、字体缩放、触摸目标、长内容；这些远非纯 CSS.supports 可覆盖。
4. **产品样式降级实施**：若实测落到不支持 `round()`/`text-autospace`（或未来缺其它项）的内核，按 §4 依赖面对照评估回退；本卡只量化缺项与成本，不改上游样式、不宣称已降级。
