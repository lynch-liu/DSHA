# T69-CONNECT · 连接层冒烟（真机 d25353bb，完整组合载荷）

- 日期：2026-12-24 · 执行：device2（agent-16）· 任务：t69（队长统筹接管派工）
- 载荷：`repo/android/build/shell-t69.apk`（213,169,209 B，agent-14/native2 出，内嵌 engine.zip 90,778,827 B，sha256 `51b747de106ad463f3078f2545033076ae4adf09c690b3891cb2f4e9ea56ba83`；manifest 声明 22ada28d…=t10 载荷与实际不符，t69 为完整组合载荷）
- 判定：**FAIL（连接层；归因见 §7：运行期激活失败，stdout 不可见——非载荷缺件）**——认证层 PASS、SPA 壳 PASS、引擎启动 PASS，但 /api/* 全 404、WS mux 无法握手。与 t65（R4-RUNNER 载荷）同签名：**api-gateway/remote-access 组合行未进组合**，包在 node_modules、行不在 patch。

## 1. 执行序列（证据：raw/smoke-20261224-143706.log）

1. `adb install -r shell-t69.apk` → Success；引擎目录 `engine-51b747de106ad463`（目录名=engine.zip sha 前缀，核对一致）。
2. `am start` → `ControlChannel: fallback listen from stdout: port=42661 entryUrl=http://127.0.0.1:42661/?token=3vuAqA46aWiS5o8sDzce6T9YjoEbQoF63FnUKt5e1TA`（端口/token 每 boot 轮换，按 t65 §6 口径从 logcat 取）。
3. `adb forward tcp:18427 tcp:42661` → REST 探测。

## 2. 分层实测

| 层 | 结果 | 证据 |
|---|---|---|
| 引擎启动 | PASS | ControlChannel entryUrl；UI dump「DSH Shell \| engine ready」；CDP page title「DSH 本地构建」 |
| 认证层 | **PASS** | `GET /?token=` → **303** + `set-cookie: dsh-auth-1CROaZDfPadrjdMBS-z-gmqs4dzRdQwEO6V93hVli6A=v1.eyJ…`（curl.exe 捕获；Invoke-WebRequest 跟随 303 得 200/44,025 B）。cookie 有效期 Max-Age=2592000 |
| 路由层（REST） | **FAIL** | 带有效 cookie：`/api/hello`、`/api/session/list`、`/api/models/catalog`、`/api/workspace/list`、`/api/capability`、`/api/health` **全 404**（非 401——认证已过，路由缺失，webServer 回落静态） |
| WS mux | **FAIL** | `ws://127.0.0.1:18427/api/remote.mux?token=` connect exception（smoke 日志） |
| SPA 壳 | PASS | WebView 加载正常（CDP + uiautomator dump raw/01-ui.xml） |

## 3. 归因（对照 t65 诊断口径）【⚠ 本节归因已被 §7 修正——当时 adb 内 grep 引号转义失效导致误判"行缺失"，以 §7 为准】

- **不是认证层**：303+cookie 交换成立；无效 cookie 才 401（smoke.ps1 首跑因 PowerShell 5.1 多值 Set-Cookie 头折叠捕获为空 → 发了空 cookie → 401，属工具限制非引擎缺陷；curl.exe 复测证伪）。
- **不是包缺失**：`dsh-api-gateway`（8 条目）、`dsh-api-remote-access`（5+ 条目）均在 `node_modules/@deepseek-ai/`。
- **是组合行缺失**：t69 载荷的 `dsh-base/cordis.patch.yml` 仅 2 条 insert 行，**无 typert-gateway/remote-access 行**；`dsh-mobile` profile 补丁同样无 api 行（两处 grep 均空）。包在、行不在 → api 层永不挂载 → /api/* 404 + WS 无路由。
- 与 t65 的差异：t65 载荷的 dsh-base **有** api 行（挂载失败或组合面不含）；t69 载荷连行都没有——重建时组合面未纳入 api 行。

## 4. 修复建议（交载荷侧）

1. 重建 engine.zip 时在 `dsh-base/cordis.patch.yml` 补 `typert-gateway → @deepseek-ai/dsh-api-gateway`、`remote-access → @deepseek-ai/dsh-api-remote-access` 两行（对照 t65 诊断 §3.1 的行样例），或确认 T101/T102 组合面清单并核对打包脚本为何丢行。
2. smoke.ps1 的 cookie 捕获改用 curl.exe 或 .NET 多值头遍历（PowerShell 5.1 `$r.Headers['Set-Cookie']` 折叠为空，首跑误判 401）。
3. CDP in-page 探测（cdp-apiprobe.ps1）受本机 CDP recv 限制（帧到达但 payload 空），REST 侧以 curl+forward 为准即可。

## 5. 证据清单（raw/）

- `smoke-20261224-143706.log` — smoke.ps1 全序列（install/start/forward/REST/WS）
- `01-screen.png` — 设备屏幕（93,026 B）
- `01-ui.xml` — uiautomator dump（「DSH Shell | engine ready」）
- `02-logcat.txt` — logcat 5,093 行（含 WebView console 检索：无 /api/ 命中）
- `cdp-apiprobe-*.log` — CDP 页面内探测尝试（工具限制记录）
- `03-boot-logcat.txt` — 全新冷启动全量 logcat（1,258 行，§7 复测依据）
- `dsh-base-cordis.patch.yml`、`dsh-mobile-cordis.patch.yml` — 落盘补丁行本地复核（§7）
- `cdp-apiprobe.ps1`（tools/t69-smoke/）— 修正括号 bug 后的探测脚本

## 6. 复现命令

```powershell
adb -s d25353bb install -r repo\android\build\shell-t69.apk
adb -s d25353bb logcat -d | Select-String 'entryUrl'           # 取当次端口/token
adb -s d25353bb forward tcp:18427 tcp:<端口>
curl.exe -s -i "http://127.0.0.1:18427/?token=<token>"          # 303 + set-cookie
curl.exe -s -o NUL -w '%{http_code}' -H "Cookie: dsh-auth-<名>=<值>" "http://127.0.0.1:18427/api/hello"
```

## 7. 归因修正（队长转达 agent-14 载荷核对后复核，14:47）

**本节修正 §3 的归因**。§3 依据的是经 `adb shell` 内 grep 的结果——PowerShell→adb→sh 三层引号转义把模式弄坏，grep 静默失败（无匹配≠行不存在）。本地复核（`run-as cat` 落盘后本机 grep）：

- `dsh-base/cordis.patch.yml`（46,344 B）**第 52–53 行有** `- id: typert-gateway / name: '@deepseek-ai/dsh-api-gateway'`，**第 57–58 行有** `- id: remote-access / name: '@deepseek-ai/dsh-api-remote-access'`（raw/dsh-base-cordis.patch.yml）。
- `dsh-mobile` profile 补丁（3,692 B）无 api 行——符合分层（base 层承载，raw/dsh-mobile-cordis.patch.yml）。
- 与 agent-14 静态核对一致：api 两行在位、api 包 0.3.0-rc.4、payload 为 t10 内容超集。

**修正后归因：运行期激活失败（不可见）**。载荷组合完整（行+包+dsh-base patch 全在），但 /api/* 仍 404：

1. **全新冷启动复测**（force-stop → am start → 清 logcat → 全量捕获 1,258 行，raw/03-boot-logcat.txt）：引擎启动正常（EngineInstaller seeded → bridgeFd=180 → 14 工具注册 → engine listening :37081），认证 303+cookie 正常，`/api/{hello,health,capability}` **仍全 404**——排除陈旧状态。
2. 全量 logcat 检索 `api|gateway|remote|activation|cordis|typert`：94 条命中全为系统噪声（ORMS_HAL/PerformanceManager/chromium DNS 等），**引擎侧零 api/激活行**——引擎 stdout 走 ControlChannel 管道不进 logcat（t65 诊断同口径），激活失败原因在可见面之外。
3. 结论：**壳侧 stdout 转发是定位前置条件**（队长派工口径一致）。在拿到转发前，不再怀疑载荷组合；下一步建议：壳侧把 ControlChannel 管道内容落 logcat（或 dsh.mjs console 重定向到 dsh-home 日志文件），重启后即可看到 api-gateway/remote-access 的激活错误行。

**冒烟判定不变**：FAIL（连接层），但失败层从"路由/组合缺件"修正为"运行期激活失败（stdout 不可见）"。证据文件：`raw/03-boot-logcat.txt`、`raw/dsh-base-cordis.patch.yml`、`raw/dsh-mobile-cordis.patch.yml`。

## 8. t70 定位（shell-t70.apk，stdout 转发已生效；2026-12-24 15:05–15:08）

**载荷**：shell-t70.apk（sha256 `60D3E908C7F6ACB4873EBAC38EC3C59D77986C9A8006F9DA662E05B8C3AE6271`，agent-14 壳侧 stdout 转发+重建，集成 c5f43c8）。装机后 engine.zip sha `70ed07beb9e3e384`（16,601 条目 6.2 s 解包，EngineInstaller 全序列见 raw/t70-capture-20261224-150458.log）。

**转发链路：生效**。每 boot 3 行 DSH-ENGINE 进 logcat + 落 `files/dsh-home/engine-stdout.log`（两次 boot 后 6 行，raw/t70-restart-stdout.txt）。**但引擎 stdout 每 boot 只有三行**：
```
ARGV ["/system/bin/app_process64","/data/data/com.dsh.shell/files/engine-70ed07beb9e3e384/bin/dsh.mjs","--profile","dsh-mobile","--host","127.0.0.1","--port","0","--no-open"]
[android-device] device tools: 14 registered (14 new)
dsh web: http://127.0.0.1:42425/?token=JLfa2PYXM86DyVHWsCJTLpfdlOhhqyOp_fsm5zVIBAo
```
**零 api-gateway/remote-access 激活行——成功与失败都没有**。

**复测（全新冷启动，端口 42425/新 token）**：REST `/api/{hello,health,capability,session/list}` **仍全 404**；WS mux 仍连不上（t70-capture 日志）。

**静态复核**：`dsh-api-gateway/lib/index.js` 含 `remote.mux` 路由代码（WS 路由注册者即此包）；包在位、dsh-base patch 行在位（见 §7）。

**定位结论**：壳侧转发已把引擎 stdout 全量暴露，但**引擎自身对 api 层零输出**——激活失败（或未激活）发生在引擎组合运行时内部，且不经过任何 console 出口（cordis 激活日志/taggedConsole 均无输出）。两种可能：① api-gateway 激活在 console 之前就失败（模块导入错误被吞/激活异常被静默处理）；② 激活成功但向 webServer 的路由注册静默失败。**两种都指向引擎内探针**：需要 payload 侧在 dsh.mjs 启动后打印组合态（已激活插件清单+激活异常），或对 api-gateway import/activate 包 try/catch 落日志——这是 agent-14 的载荷域。

**给修复侧的最小探针建议**：`dsh.mjs` 在 `runCli()` 前/后打印 `process.argv` + 组合结果；或临时在 dsh-base patch 加一行 `console.log('[probe] composed:', ...)`。当前可见面（logcat DSH-ENGINE + engine-stdout.log）已具备接收条件。

**证据**：`raw/t70-capture-20261224-150458.log`（装机/冷启动/REST/WS/激活 grep 全序列）、`raw/t70-boot-logcat-20261224-150458.txt`（1,894 行）、`raw/t70-restart-logcat.txt`、`raw/t70-restart-stdout.txt`（引擎 stdout 全文 6 行）、`raw/t70-engine-stdout.log`。

## 9. t71 载荷侧引擎内探针（2026-12-24 17:40–18:25，lead）—— 结论：**不存在「api 激活静默失败」**，§8 归因作废

### 9.1 探针落点与交付件

探针优先在载荷/引擎侧做（不破 §纪律 6：不动 `js/patches/`、不动 bundle/profile 载荷层）：

- **探针 A（组合态）+ 探针 B（导入/激活可见）**：`repo/spike/tools/t71-probe/probe-t71/`（cordis 插件 `@dsh-android/probe-t71`）——订阅 `internal/plugin|status|commit`，按 `DUMP_AT=[2s,8s,20s,45s]` 把 `ctx[Context.root].registry` 全纤维态（`runtime.name` / `uid` / `state` / `inject` 缺失服务 / `fiber._error`）落 **`$DSH_HOME/engine-probe.log`**，短行同时镜像 stderr（→ t70 的 `engine-stdout.log` 与 `DSH-ENGINE` logcat），全程 try/catch 包裹、探针自身绝不抛错。
- **入口替身**：`repo/spike/tools/t71-probe/dsh-entry.t71.mjs`（保留 `ARGV` 基线行；`runCli()` 包 try/catch，reject 记栈；`uncaughtException`/`unhandledRejection` 只记录不退出——诊断构建口径）。
- **注入/还原器**：`repo/spike/tools/t71-probe/inject-probe.ps1`（先删后拷复刻 build.ps1 载荷口径 → 装探针包 → 用哨兵把 `home-cordis.patch.yml` 追加进 **`files/dsh-home/cordis.patch.yml`（home 层，勘察证实出包树顶层该文件原本空缺）** → 换入口并备份 `bin/dsh.mjs.orig-t71`；`-Revert` 可整体还原）。
- **构建开关**：`repo/android/build.ps1` 新增 `-ProbeT71`（在 plugin-device/android-shell 拷贝之后、zip 之前注入），并修 D-8 回归：`:133` 的 `files\bundles\DSHA` 改回真名 `files\bundles\dsh-mobile`（磁盘一直是 dsh-mobile，误改会让 `-CompletePayload` 在 `ErrorActionPreference='Stop'` 下抛错）。
- **产物**：`repo/android/build/shell-t71.apk` **213,177,401 B**，sha256 `3617EA69A36B65803A3EA5BC0DDAA08BA33A8DF6EF8D7C51F8011C878BB271C1`；内嵌 payload **16,606 文件**（t70 为 16,601，+5=探针包 2 文件 + home 补丁 + 入口备份 + marker），engine.zip sha256 前缀 `68057dc908a43468`（设备解包目录 `files/engine-68057dc908a43468` 对应）。

### 9.2 主机先行复现（同 argv、同载荷树）→ 缺陷与 Android 无关

`node bin/dsh.mjs --profile dsh-mobile --host 127.0.0.1 --port 0 --no-open`（cwd=`repo/android/build/payload-staging`，`DSH_HOME=…files/dsh-home`，载体 `out-t71/t71-boot.cmd`）：

- `GET /?token=` → 303 + cookie；带 cookie 用 **GET** 打 `/api/health`、`/api/hello`、`/api/session/list`、`/api/capability`、`/api/workspace/list` → **全部 404 `not found`**；不带 cookie 401。**与真机 t69/t70 完全同签名**（`raw/t71-host-boot-out.txt`、`raw/t71-host-boot-err.txt`）。
- 引擎内探针读数（`raw/t71-host-engine-probe.log`，221,152 B）：`states={"ACTIVE":352,"PENDING":19,"FAILED":1}`，`rootState=ACTIVE`；**api 相关纤维无一非 ACTIVE**——`TypertGatewayService`、`RemoteAccessService`、`WebServer`、`TypertRegistry`、`typert-loader`、`registerWebCarrier`、`host-authentication-token`、`web-startup`、`web-app`、各 `*Controller` 全在。唯一 FAILED 是 host-only 的 `LocalSandboxProvider#156`（ENOENT `node_modules/@deepseek-ai/dsh-sandbox-windows-acl/assets/diagnose-windows-sandbox-acl/SKILL.md`，载荷剥了 skill 资产）；19 个 PENDING 全是 host-only 依赖缺口（`MISSING=[execHosts]`、`cuaEnabled`、`pluginMarket`）。
- ⇒ **§89 的两种假设（①导入错误在 console 之前被吞 ②激活成功但路由注册静默失败）双双证伪**：插件确实激活，路由也确实注册。
- 附带勘察结论：`--dump-config` 组合结果里 api 行本就在（`raw/t71-dump-config-host.yml` 行 35/38/44/46 = typert-gateway / remote-access 等）；bundle 解析失败会**出声**（`dsh: skipping profile bundle …` 走 stderr，见 §9.5-3）。

### 9.3 根因（代码级）：`/api` 是 **POST-only** RPC 通道，GET 一律 404 —— 设计行为，不是故障

```js
// payload-staging/node_modules/@deepseek-ai/dsh-client-connection/lib/types/rpc-host.js:169-176
const endpoint = endpointFromPath(channel, new URL(request.url).pathname);
if (request.method !== 'POST' || endpoint === undefined) {
  return new Response('not found', { status: 404 });
}
```

- `/api` 前缀由插件 `client-connection` 注册（`dsh-client-connection/lib/types/index.js:57-73`：`inject connection.authentication` → `inject webServer` → `webCtx.effect(() => webCtx.webServer.register(route), 'client-connection: /api route')`，`auth:'required'`）⇒ 无 cookie 先 401（与 §2 观测吻合），有 cookie 但方法≠POST 则 404 `not found`。前缀常量 `API_PATH='/api'`（`lib/types/api-path.js:6`）。
- 端点命名是两段 `<service>/<method>`（`endpointFromPath` `:219-228`；`dsh-api-gateway/lib/types/index.js:86,176-186` 的 `claimsEndpoint` 要求 `endpoint.split('/').length===2` 且 typert local 有该端点）；未认领的落回同一 handler → **同样是 404 `not found`**，与「GET 打错」在响应体上不可区分。
- 请求体信封（`dsh-client-connection/lib/index.js:290-295` + `dsh-api-gateway/lib/index.js:1500-1505`）：`{"type":"client-request","rpcId":"r1","method":"<service>/<method>","payload":{"args":{…}}}`——字段是 **`payload`**（非 `params`），且 `payload` 必须恰为单个 `args` 平面对象，否则 `Remote payload must contain exactly one plain-object args field`。
- WS 同理：`/api/remote.mux`（`REMOTE_STREAM_MUX_PATH`，`dsh-api-gateway/lib/types/stream-protocol.js:5`）需要**认证 cookie**；t69/t70 脚本用 `?token=` 查询串发起握手 ⇒ 拿不到 cookie ⇒ 连不上。
- ⇒ **t69/t70 的 REST 全 404 与 WS 失败都是冒烟口径错误**（GET + 臆造端点名 hello/health/capability/workspace/list + 查询串 token），载荷与引擎无缺陷。

### 9.4 修正口径后的真机实测（**在 t70 原载荷上即通，未依赖探针件**）

设备端口 42893（t70 payload，`adb forward tcp:18428 tcp:42893`）：

| 探测 | 结果 |
|---|---|
| `GET /?token=` | 303 + `set-cookie: dsh-auth-…` |
| `GET /`（带 cookie） | **200 / 44,025 B** |
| `GET /api/models/catalog`（带 cookie） | 404（**by design**，回归标记） |
| `POST /api/models/catalog` | **200 ok:true** `{"default":{"provider":"deepseek-official","model":"deepseek-flash"},…}` |
| `POST /api/settings/describe` | **200 ok:true**（`namespaces` 起首 `ns:"agent-default-model"`） |
| `POST /api/session/list` | **200 ok:true** `{"items":[]}` |
| `POST /api/account/getState` | **200 ok:true** `{"status":"signed-out",…}` |
| `POST /api/skills/list`、`/api/job/list` | 200 `gateway/input-invalid`「wire field "request" failed boundary validation」⇒ 已派发到真实方法，缺真实入参形状 |
| `POST /api/workspace/listSessions`、`/api/terminal/list`、`/api/schedule/list` | 404 not claimed（本构建无此端点名） |
| `WS /api/remote.mux`（带 cookie） | **101 Switching Protocols** |

### 9.5 探针过程挖出的真问题（与本判据无关，逐条落卡）

1. **壳侧不同步 home 层补丁（t74 候选）**：`EngineInstaller.kt:163-168` 每次 boot 只把载荷里的 `files/dsh-home/profiles/dsh-mobile/cordis.patch.yml` 迁进 DSH_HOME；`files/dsh-home/` 其余内容仅在**首启一次性**迁移（`:221-230`，`.home-migrated` 标记，本机时间戳 13:26）。⇒ APK 内新增的 **home 层 `cordis.patch.yml` 不会落到已装机设备**：首次跑 shell-t71.apk 时 `files/dsh-home/` 无该文件、探针插件未加载、`engine-probe.log` 只有 2 行 `probe-entry`。设备取证改用调试通道：`adb push … /data/local/tmp/home-cordis.patch.yml` → `run-as com.dsh.shell cp … files/dsh-home/cordis.patch.yml` → 重启引擎（此后探针正常，见 §10）。
2. **息屏/锁屏冷启引擎根本不起（t73，壳侧真缺陷）**：logcat 原文 `ActivityManager: Background start not allowed: service Intent { act=com.dsh.shell.START cmp=com.dsh.shell/.EngineService } … app is in background` + `ShellActivity: service start deferred: Not allowed to start service …` + `ShellActivity: no entryUrl in 45000ms; retry 1/5 in 2000ms`，并见 `OplusHansManager : freeze uid: 10302 com.dsh.shell … scene: LcdOff`。可用前置序列（已固化进 `smoke-t72.ps1` stage 0）：`input keyevent 26`（×2 唤醒）→ `svc power stayon true` → `wm dismiss-keyguard` → `input touchscreen swipe 540 1800 540 700 300` → `am start -n com.dsh.shell/.MainActivity`，约 15–45 s 后 `EngineService: engine listening …`。**不解锁就跑冒烟 → 必然是「无 entryUrl」，别误判成引擎崩溃。**
3. **D-8 改名脏值污染 staging 出包树**：`repo/android/build/payload-staging/files/dsh-home/profiles/dsh-mobile/package.json` 的 name 被改成 `dsh-profile-DSHA`、bundles 含 `@deepseek-ai/DSHA`，且 `node_modules/@deepseek-ai/dsh-mobile/package.json` 的 name 被改成 `@deepseek-ai/DSHA`、其内层 `cordis.patch.yml`（30,057 B，sha 前 16 `2154D0252450CD3E`）落后 repo 权威层（30,647 B，`43216AE6D24210E1`）590 B。主机 `--dump-config` 当时如实出声：`dsh: skipping profile bundle "@deepseek-ai/DSHA": cannot resolve profile bundle …` ⇒ 整层被跳过。出包路径因 build.ps1 先删后拷 repo 权威层而侥幸掩盖，但 staging 目录本身是脏的（改名脚本 56898ee 误改构建产物所致）。
4. **`dsh-mobile` 组合缺 `execHosts` 提供端（非 Android 专属，新卡 t76）**：设备探针 `states={"ACTIVE":345,"PENDING":19}`，19 个 PENDING 里 17 条是 `MISSING=[execHosts]`（`tool-fs#331/333/335/337`、`tool-fs-search#290-295`、`skill-filesystem#339-341`、`agent-instructions#287-289`、`LocalFileReferenceService#234`）+ `scope#270 MISSING=[pluginMarket]`。**同一 profile 在主机复现的 PENDING 是同一批纤维名**（`raw/t71-host-engine-probe.log` 亦 17 条 `MISSING=[execHosts]`，仅 uid 不同：`tool-fs#339/341/343/345` 等）⇒ 这是**载荷组合层缺口**，不是 Android 侧限制。提供方线索：`execHosts` 服务的 API 目录项在 `node_modules/@deepseek-ai/dsh-cordis-host-runner/lib/api-catalog.js`（`key: "execHosts"`，行 3241），而设备探针里 `host-runner` / `HostRunner` **零命中**（`repo/files/` 与 `node_modules/@deepseek-ai/dsh-mobile/cordis.patch.yml` 亦无 `cordis-host-runner` 行）⇒ 装载端就没进组合。后果：文件/搜索/技能/agent-instructions/本地文件引用五条工具族在设备上不可用，t66 的目录列举与后续工具类验收首当其冲；`@dsh-android/plugin-device` 只补自己的 14 个工具，不提供 `execHosts`。

### 9.6 探针自身缺陷（诚实记录，不作判据）

- `absent-from-registry=[…]` 是**假阳性**：WATCH 名单按包名（`@deepseek-ai/dsh-api-gateway` 等）匹配，而 `registry` 的 `runtime.name` 是插件短名（`TypertGatewayService` 等）⇒ 恒「缺失」。下版应按短名/registry key 匹配。
- `root provides=[]` 同样无意义（provides 记录在纤维级，根纤维不承载）。
- 首装 shell-t71.apk 后 `engine-probe.log` 只有 2 行，是 §9.5-1 的 home 层不同步，而非探针加载失败被吞——按 §9.5-1 注入后即为 208,799 B 全量日志。

### 9.7 本节证据文件

- `raw/t71-host-engine-probe.log`（221,152 B，主机 DUMP 全量）、`raw/t71-host-boot-out.txt` / `raw/t71-host-boot-err.txt`（303/404 同签名 + host 原生件缺失栈）
- `raw/t71-dump-probe-out.txt`（50,458 B，注入后 `--dump-config`：行 1407-1408 `- id: probe-t71` ⇒ home 层参与组合）、`raw/t71-dump-probe-err.txt`（697 B）
- `raw/t71-dump-config-host.yml`（1,411 行组合结果，api 行见 35/38/44/46、504/529/536）与 `raw/t71-dump-config-probe.yml`（注入后对照）——两份原为 `*>` 重定向的 UTF-16LE，已转存 UTF-8（52,988 / 52,923 B），行号不变
- `raw/t71-device-engine-probe.log`（208,799 B / 2,329 行，设备引擎内探针全量）、`raw/t71-device-engine-stdout.log`（6,815 B，含 ARGV 基线 + 探针镜像行）
- `raw/smoke-t72-20261224-182154.log`、`raw/smoke-t72-20261224-182521.log`（修正口径冒烟两次全文）+ 各自 `-entry.txt`（303 响应头原文）
- 工具件：`repo/spike/tools/t71-probe/`（探针包 / 入口替身 / home 补丁 / 注入器）、`repo/spike/tools/t69-smoke/smoke-t72.ps1`、`repo/android/build.ps1`（`-ProbeT71`）

## 10. t72 修正口径复验：**T69 判 PASS**（2026-12-24 18:21–18:25）

- 新冒烟件 `repo/spike/tools/t69-smoke/smoke-t72.ps1`：stage 0 唤醒+解锁+冷启并解析 logcat `entryUrl` → stage 1 curl 取 303 的 `set-cookie` → stage 2 SPA 200 → stage 3 `GET /api/*` 回归标记（**此处 404 属设计，不计失败**）→ stage 4 `POST /api/<service>/<method>` 六端点（自动按 `missing "x"` 补 `args` 字段）→ stage 5 带 cookie 的 WS 握手 → stage 6 读设备 `engine-probe.log` → 汇总判定。
- 两次实跑（shell-t71.apk 载荷）：18:21（首启，端口 39155）与 18:25（按 §9.5-1 推 home 补丁重启后，端口 42827），均为 **`claimed=9 ok-true=4 ws101=True → RESULT: PASS`**。
- 设备引擎内证据（`raw/t71-device-engine-probe.log`）：`---- DUMP(t+45s) runtimes=290 eventLines=808 rootState=ACTIVE ----`、`states={"ACTIVE":345,"PENDING":19}`（**零 FAILED**），api 纤维逐条 ACTIVE：`typert-loader#60`、`TypertGatewayService#61/#211/#212`、`WebServer#85`、`registerWebCarrier#111`、`RemoteAccessService#121/#144`、`TypertRegistry#167`、`client-connection#190/#199/#200/#214`。
- **判定：t69 连接层 PASS**——认证层（303+cookie）、SPA 壳（200/44,025 B）、REST RPC（4 个真实端点 ok:true）、WS mux（101）四层齐备，真机 + 主机双证。§3/§7/§8 的「载荷缺件 / 运行期激活失败」归因全部作废，保留作过程记录。
- 遗留（不属 t69 判据，已开卡）：**t73** 壳侧 `Background start not allowed` 导致息屏冷启不起（需前台服务/通知或 WorkManager 口径）；**t74 候选** 载荷 home 层补丁增量同步；设备 `execHosts` 工具族缺口（影响 t66 文件/终端端到端）；`/api/skills/list`、`/api/job/list` 需按 boundary schema 传真实 `request` 形状（前端接线时补）。

### 10.1 复现命令（修正口径）

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File repo\spike\tools\t69-smoke\smoke-t72.ps1 -Device d25353bb -FwdPort 18429
# 手工最小版（已有 entryUrl 时）：
# $r = curl.exe -s -i "http://127.0.0.1:18429/?token=<token>"; $ck = ($r | Select-String '^set-cookie:\s*([^;]+)').Matches[0].Groups[1].Value
# $b = '{"type":"client-request","rpcId":"r0","method":"models/catalog","payload":{"args":{}}}'
# curl.exe -s -X POST -H "Cookie: $ck" -H 'content-type: application/json' -d $b http://127.0.0.1:18429/api/models/catalog
```