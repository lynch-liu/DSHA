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
