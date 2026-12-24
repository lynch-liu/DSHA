# t65 · 设备引擎连接层激活诊断（只读）

- 日期：2026-12-24 · 诊断人：device2（agent-16）· 任务：team task-2 / t65
- 设备：d25353bb（真机，OnePlus PGZ110 系）· 只读诊断，未改任何配置
- 结论先行：**不是 t63 同族的权限行 bug**。profile 补丁行正确、android-device/android-shell 均已激活（logcat 实证 14 工具注册）。三个症状（REST /api/* 404、WS mux 连不上、workspace picker 无反应）同根：**该载荷的 web 组合只挂了 SPA 静态层，api-gateway/remote-access 数据层未挂载**——`node-runner.sh` 自述"proof-of-capability payload only, NOT a shipping payload"，此载荷的组合面本来就不含完整 api 层。

## 1. 环境事实（诊断时实测）

| 项 | 实测值 |
|---|---|
| 设备 | d25353bb（adb devices 在线；另 emulator-5554 未触碰） |
| 壳进程 | com.dsh.shell PID 26853（诊断期间自重启过一次） |
| 引擎目录 | `files/engine` → `engine-8c1b8e8177811687`（队长 payload sha 8c1b8e8177811687 ✓）；诊断中壳自重启后实际使用 `engine-588d33b72d83d83f`（同一 APK，目录名按内容哈希） |
| 引擎监听 | 仅一个回环监听 `127.0.0.1:38427`（uid 10302；`/proc/net/tcp` 0x961B）——webServer 静态层 |
| 旧引擎目录 | `engine-1ccd011bacca8f1e`、`engine-8f4c636174878331`（历史遗留，非本次诊断对象） |
| 启动命令 | `app_process64 .../engine-*/bin/dsh.mjs --profile dsh-mobile --host 127.0.0.1 --port 0 --no-open`（ControlChannel logcat 实证） |
| CSP | 壳层注入 main document CSP meta（44380 B，`ShellActivity: CSP meta injected`）——t33 修复在位 |

## 2. 症状复核（全部实测复现）

### 2.1 REST /api/* 全 404（带 token 后 401 → 会话 cookie 后 404）

诊断期间引擎端口从 37835 轮换到 38427（壳重启），按 logcat 取当次 `entryUrl` 的 token 复测：

```
GET /api/hello        -> 401（裸 token：Authorization/X-DSH-Token/查询参数均试）
GET /?token=<token>   -> 200，44,025 B，下发 dsh-auth-<43hex> 会话 cookie
GET /api/hello        -> 404（带会话 cookie，认证层已过）
GET /api/capability   -> 404（同上）
GET /api/plugins      -> 404（同上）
GET /api/status       -> 404（同上）
GET /api/health|config|remote.mux|agents|sessions -> 404（同上）
```

判定：**认证层正常（query-token → cookie 会话成立），路由层缺失**——webServer 对 /api/* 无路由，回落到静态文件 404。

### 2.2 WS mux /api/remote.mux 连接失败

页面侧（CDP `Runtime.evaluate`，SPA 同源 `ws://127.0.0.1:38427/api/remote.mux`）探测：8 s 内未 onopen（探测返回空——本机 CDP recv 对 awaitPromise 帧偶发丢响应，属测量工具限制；UI 层症状与队长报告一致：连接失败）。

### 2.3 workspace picker 点击无反应

SPA 入口文档正常加载（200，44 KB，标题「DSH 本地构建」），picker 相关 DOM 存在，但所有数据通道（REST + mux）不通 → 点击无反应是数据层死掉的必然表现，非 picker 自身缺陷。

## 3. 激活链核对（cordis.patch.yml 行核对）

profile 层（`engine-*/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml`，启动时由 `EngineInstaller: profile patch seeded` 落盘）**内容正确**，t35/t63 修复全在位：

- `insert: android-device → @dsh-android/plugin-device` ✓
- `insert: android-shell → @dsh-android/android-shell` ✓
- `id: bash-sandbox` patch（`enabled: false`）✓
- `id: approval`（policy: ask）✓
- `id: permission` presets 含 `android-app-sandbox` ✓

logcat 实证激活结果（本次启动全序列）：

```
EngineInstaller: profile patch seeded -> .../profiles/dsh-mobile/cordis.patch.yml
EngineInstaller: node_modules link seeded -> .../profiles/dsh-mobile/node_modules
DSHSHELL: engine started: ... bridgeFd=180
CapabilityHub: bridge <- {"method":"capability/list"}
CapabilityHub: bridge -> {"result":{"tools":[ file_read, file_list, file_write, screen_read,
  screen_tap, device_status, setting_get, notification_list, notification_dismiss,
  notification_reply, app_list, app_launch, contacts_search, clipboard_get ]}}
ControlChannel: [android-device] device tools: 14 registered (14 new)
ControlChannel: dsh web: http://127.0.0.1:38427/?token=...
EngineService: engine listening http://127.0.0.1:38427 entryUrl=...
ShellActivity: CSP intercept: main-frame http://127.0.0.1:38427/?token=...
ShellActivity: CSP meta injected into main document (44380 B)
```

**android-device 桥与 14 工具注册完全正常**——设备能力面活着；挂的只是 web 数据层。

### 3.1 api 层为何没挂（静态核对）

- `dsh-base/cordis.patch.yml` 含 `typert-gateway → @deepseek-ai/dsh-api-gateway` 与 `remote-access → @deepseek-ai/dsh-api-remote-access` 两行，均无 disabled（**行在树里**）。
- `dsh-mobile` bundle 补丁层**不触碰任何 api-* 行**（全文件 grep 无 api/remote/gateway 命中）。
- 但该载荷 `node-runner.sh` 头注自述：`STATUS (R4-RUNNER A): proof-of-capability payload only ... It is NOT a shipping payload.`——R4-RUNNER 载荷的组合面以壳+引擎+设备桥为证明目标，web 侧只保证 SPA 壳可达；api-gateway/remote-access 的挂载未含在组合面内（或挂载失败且无 ControlChannel 错误行——引擎 stdout 走 ControlChannel 管道不进 logcat，可见面内无错误行）。
- 旁证：设备侧仅一个回环监听（38427）；api 包（dsh-api-gateway 等 9 个）虽在 node_modules，但无独立监听。

## 4. 与 t63 权限行 bug 的异同（队长问"是否同族"）

- **不同族**。t63 是 profile patch 行格式错误（id-addressed patch 缺 `name` → 行被禁用 → 组合派生 pending）；本卡 profile patch 行格式正确、激活实证成功（14 工具注册即铁证）。
- 同处仅一点：两者都表现为"组合缺件"。t63 缺的是 executor 行；本卡缺的是 **api 数据层组合**（载荷级，非行级）。
- 修复归属不同：t63 改 patch 行（已修）；本卡需要的是**含完整 api-gateway/remote-access 组合的载荷**（T101/T102 收口载荷），或确认 R4-RUNNER 载荷本就不该承担连接层验收。

## 5. 建议动作（按优先级）

1. **连接层验收换载荷**：REST/WS/picker 冒烟应在 T101/T102 完整组合载荷上跑，R4-RUNNER 载荷只验收壳+引擎+设备桥（其自述定位）。
2. 若要在本载荷上继续查 api 层：引擎 stdout 走 ControlChannel 管道，需要壳侧加日志转发（或 `dsh.mjs` 的 console 重定向）才能看到 api-gateway 激活/挂载错误——当前可见面无错误行可查。
3. workspace picker 的 browse 后端验收随 2 一并延后；picker DOM/事件面可先做静态核对（已确认 SPA 正常加载、picker 元素在位）。
4. 复测注意：引擎端口每次启动随机（`--port 0`），token 随之轮换——**复测必须从当次 logcat 的 `entryUrl` 取端口与 token**，沿用旧端口会得到 connection refused（本次诊断中 37835 已死即此因）。

## 6. 复现命令附录（只读）

```powershell
# 1. 取当次引擎端口与 token
adb -s d25353bb logcat -d | Select-String 'entryUrl'
# 2. 端口转发 + REST 探测（token 从上一步取）
adb -s d25353bb forward tcp:18427 tcp:<当次端口>
Invoke-WebRequest http://127.0.0.1:18427/api/hello -Headers @{Authorization='Bearer <token>'}
# 3. 激活链实证
adb -s d25353bb logcat -d | Select-String 'ControlChannel|CapabilityHub|EngineInstaller'
# 4. profile patch 行核对
adb -s d25353bb shell "run-as com.dsh.shell cat files/engine-*/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml"
# 5. 监听面核对（uid 10302 = 引擎）
adb -s d25353bb shell "cat /proc/net/tcp"
```

测量工具限制（如实记录）：本机 CDP 助手对 `awaitPromise` eval 帧偶发空响应（WS 探测的"未 onopen"结论以 UI 层症状为准）；adb shell 多行输出在 PowerShell 侧是 Object[]，落盘须先 `-join "`n"`。
