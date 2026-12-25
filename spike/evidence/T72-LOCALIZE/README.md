# T72-LOCALIZE —— api-gateway / remote-access 激活链定位结论

任务 t1（t70 修复入口）的定位结论与修复补丁。日期：2026-12-25。
执行：native2（engine/payload）。探针：`spike/tools/t71-probe/`（A：组合态全量落盘）、`spike/tools/t72-probe/`（B：import/activate 显式 try/catch）。

## 结论

**api-gateway 与 remote-access 的激活链在主机上完全健康**：

- 两个包动态 import 成功：`@deepseek-ai/dsh-api-gateway` → default `TypertGatewayService`；`@deepseek-ai/dsh-api-remote-access` → default `RemoteAccessService`。
- 全部相关插件纤维 ACTIVE：typert-loader#60、TypertGatewayService#61/#213/#214、WebServer#85、registerWebCarrier#111、RemoteAccessService#121/#144、TypertRegistry#168、client-connection#191/#201/#202/#216。
- `ctx.get("typertGateway"|"remoteAccess"|"webServer"|"connection")` 每个 dump 节拍（t+2s/8s/20s）均可取到实例。
- `internal/status` 订阅全程零 FAILED 迁移（两个 api 包）。

t70 的两个假设（①模块导入错误被吞 ②激活成功但 webServer 路由注册静默失败）**均被证伪**。

**t70 报告里「REST /api/* 全 404」的成因是冒烟口径错误，不是激活失败**：`/api` 是 **POST-only RPC 通道**（`dsh-client-connection` 的 rpc-host 对非 POST 返回 404 `not found`，属设计行为）。带 cookie 的 POST + `{"type":"client-request","rpcId":"r0","method":"<service>/<method>","payload":{"args":{}}}` 信封实测：

- `POST /api/models/catalog` → 200 `{"ok":true}`
- `POST /api/settings/describe` → 200 `{"ok":true}`（返回 9 个 settings 分区）
- `POST /api/account/getState` → 200 `{"ok":true}`
- `POST /api/session/list` → 200 `{"ok":false,"error":"gateway/arguments-invalid: missing \"_request\""}` —— 需要真实 args 形状（`{"args":{"_request":...}}`），同样证明网关到达并校验 RPC 参数。

引擎每次 boot 只有 3 行 stdout（ARGV / 14 工具注册 / dsh web URL）也不异常：激活成功路径本来就不写 stdout；`DSH-ENGINE` tag 与 `engine-stdout.log` 落盘此前已验证生效（t70/v25）。

## 主机环境噪声（非本 bug，修复入口不涉及）

- `permission-presets` pending（waiting shell）。
- `android-device` / `android-shell` import 失败（`ModuleNotFoundError @dsh-android/plugin-device|android-shell`，主机无这两个包）—— payload 专有包，主机缺属预期。
- `LocalSandboxProvider#157` FAILED：ENOENT `node_modules\@deepseek-ai\dsh-sandbox-windows-acl\assets\diagnose-windows-sandbox-acl\SKILL.md`（主机专有 skill 资产被 payload 裁剪）。
- `ComputerUseGroup#119` PENDING（MISSING=[cuaEnabled]）、`scope#279` PENDING（MISSING=[pluginMarket]）——配置缺失导致的等待态，与 api 链无关。

## 修复补丁

### P1（已落仓）冒烟脚本 GET→POST 口径修正

`spike/tools/t69-smoke/smoke.ps1` stage 1 由 GET `/api/*`（含编造的 `/api/hello`、`/api/health`、`/api/capability`）改为带 cookie 的 POST + client-request 信封（endpoints 用真实 `<service>/<method>` 两段式）。修正后与 `smoke-t72.ps1`（真机口径）一致。

历史证据（`spike/evidence/T69-CONNECT/README.md`）里的「路由层 FAIL 全 404」结论按本 README 口径修正：那是 GET 探针口径的产物，不是引擎缺陷；该 README 保留为历史记录。

### P2（诊断资产保留）

探针 `spike/tools/t71-probe/`、`spike/tools/t72-probe/` 入仓；home 层 patch 为 `files\dsh-home-probe\cordis.patch.yml`（t71+t72 两段 insert）。「引擎 boot stdout 只有 3 行」在后续报告中应改写为「激活成功路径无 stdout 输出属设计行为」。

## 验证

- 主机复跑（2026-12-25 19:22–19:32）：boot OK；GET /api/* 404（设计行为）；POST /api/{models/catalog,settings/describe,account/getState} 200 ok:true；POST /api/session/list 200 ok:false gateway/arguments-invalid。
- 探针 A：api 插件纤维全 ACTIVE，FAILED 仅 LocalSandboxProvider（主机噪声）。
- 探针 B：import OK×2、service 取回 OK×4×3 节拍、零 FAILED 迁移。
- 真机 `d25353bb`（OnePlus 7T Pro）已授权；模拟器 5554/5556 未在线。

## Raw evidence

- `raw/engine-probe.log` —— 探针 A 全量落盘（纤维状态、FAILED/PENDING、api 纤维 ACTIVE）。
- `raw/engine-probe-t72.log` —— 探针 B（import OK、service dump 节拍）。

## 证据纪律

落仓以 `git show` 可解析 + 文件在树为唯一有效标准（本 README 与探针均已提交）。