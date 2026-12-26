# MASTER-CHECKLIST — 真机验证总清单（DSHA M2 收尾）

- 日期：2026-12-25 · 执行：device2（agent-10）· 任务：t5
- 设备：OnePlus 7T Pro（HD1913，Android 12 / SDK 31）序列号 d25353bb（已授权）
- 口径前提（t70 定位 / t72 复验，详见 T69-CONNECT README §9–§10）：`/api` 是 **POST-only** RPC 通道，
  GET 一律 404 属设计行为；端点为两段 `<service>/<method>`；请求体信封
  `{"type":"client-request","rpcId":"r1","method":"<svc>/<method>","payload":{"args":{}}}`；
  WS `/api/remote.mux` 需认证 cookie（不是 `?token=` 查询串）。

## 总清单

| # | 项目 | 状态 | 证据 / 阻塞 | 下一步 |
|---|---|---|---|---|
| 1 | **t69 连接层复测** | **PASS**（修正口径两跑 PASS） | `T69-CONNECT/raw/smoke-t72-*.log`（claimed=9 ok-true=4 ws101=True）；POST models/catalog、settings/describe、session/list、account/getState → 200 ok:true；WS 101 | 已交付复测脚本 `spike/tools/t69-smoke/t69-retest.ps1`（可重复跑，-Strict 严格口径） |
| 2 | **t66 picker 端到端** | **阻塞**（载荷组合层缺口） | 设备引擎内探针 17 条 `MISSING=[execHosts]`（tool-fs×4、tool-fs-search×6、skill-filesystem×3、agent-instructions×3、LocalFileReferenceService），主机同型复现 ⇒ 非 Android 侧限制；`cordis-host-runner` 行未进组合 | payload 侧补 execHosts 提供端（卡 t76）→ 再跑 t66 目录列举/文件/终端端到端 |
| 3 | **t71 权限页深链 14 项** | **DONE**（t2 覆盖） | `spike/evidence/S-5/t71-14item/`（commit 3c72e95）：runtime dialog 类 6 项（notifications/write_settings permanently-denied、location granted、bg_location denied、bluetooth/comms granted、dnd granted）+ opened-settings 类 6 项 BACK 逐层验证 + 终态回显 14 项混合；终态 idle×8 / granted×6 | 无需重跑 |
| 4 | **长会话 ≥30min 峰值** | **DONE**（t2 覆盖） | `spike/evidence/S-5/soak-30min-r2/`（commit 2d821dc）：1810.7s，checkpoints 5/15/30min，PSS 242.2→235.5MB、VmRSS 376.03→366.48MB、VmHWM 峰值 **487.64MB** < 550，全在 350–550MB 治理带内；pid 恒定 23701（engine_alive=True） | 内存红线 A（功能优先）无需治理动作 |
| 5 | **t73 息屏冷启** | 待办（壳侧真缺陷） | logcat `Background start not allowed … app is in background` + `OplusHansManager freeze`；不解锁跑冒烟必然「无 entryUrl」 | 壳侧加前台服务/通知或 WorkManager 口径；smoke 脚本 stage 0 已固化唤醒序列 |
| 6 | **t74 home 层补丁增量同步** | 候选 | `EngineInstaller.kt:221-230` 首启一次性迁移 ⇒ APK 内新增 home 层 cordis.patch.yml 不落已装机设备（t71 首装探针未加载的根因） | 壳侧改增量同步（build.ps1 -ProbeT71 注入口径已有） |
| 7 | **execHosts 提供端（t76）** | 待办（阻塞 t66） | 见 #2；API 目录项在 `dsh-cordis-host-runner/lib/api-catalog.js`（key: "execHosts"） | payload 组合面补行 → 重建 engine.zip → t66 |
| 8 | **t68 冒烟口径修正（P1）** | 待办（脚本侧） | t72 定位 P1：冒烟脚本 GET→POST 口径修正（信封见上） | t69-retest.ps1 已按修正口径实现；t68 旧脚本同步替换 |
| 9 | **/api/skills/list、/api/job/list 真实入参** | DONE (t10, host engine 2026-12-27) | 前端接线结论：SPA 本来就按 schema 发 request.sessionId（S-1 真机 CDP 证据 + 出货插件 bundle dsh-client-ui-skill/skills.list 均正确）；缺口在 smoke 脚本发空 args。已修：t69-retest.ps1/smoke-t72.ps1 自动补 request.sessionId（session/list 的 seed 走 `_request`，见下）；新增 t10-host-retest.ps1 主机复测。主机引擎复测：session/create 播种 session-ac996394 后，skills/list POST request.sessionId → 200 ok:true（2 skills）；job/list 为 stream 模式 REST 拒收（signature-invalid「stream Remote methods must be opened through the stream carrier」）⇒ 经 WS mux（/api/remote.mux，open frame endpoint=job/list）打开成功，返回 {"type":"rows","jobs":[]}。证据：spike/evidence/MASTER-CHECKLIST/t10/（t10-host-retest-*.log、t10-ws-verification.txt、t10-joblist-ws.js）。真机复测随 t6（设备未连接） | 最终复测（t10-host-retest.ps1 自足运行，20261227-021923）：session/list 用 `_request` 播种 session-ac996394 后 skills/list ok:true（5/6 ok:true，PASS）；job/list REST 拒收为设计行为，WS mux 单独验证通过（t10-ws-verification.txt）。
| 10 | 主机噪声项（非判据） | 记录 | permission-presets PENDING；android-device/android-shell import fail（payload-only 包）；LocalSandboxProvider FAILED ENOENT（skill 资产被剥）；ComputerUseGroup/scope PENDING（配置缺） | 不影响真机判据，载荷打包线择机治理 |

## t69 复测脚本（交付件）

- 路径：`repo/spike/tools/t69-smoke/t69-retest.ps1`（165 行，parse 校验 0 错误）
- 序列：stage 0 唤醒+解锁+冷启解析 entryUrl（t73 教训）→ 1 curl 303 取 cookie（多值 Set-Cookie 安全）→
  2 SPA 200 → 3 GET /api 回归标记（404 属设计）→ 4 POST 六端点（missing-arg 自动补字段，5 次重试）
  → 5 带 cookie WS 握手 → 6 设备 engine-probe.log 尾读 → summary + 判定（PASS/PARTIAL/FAIL，-Strict 严格档）
- 用法：`powershell -NoProfile -ExecutionPolicy Bypass -File repo\spike\tools\t69-smoke\t69-retest.ps1 -Device d25353bb -FwdPort 18429`
- 证据落盘：`spike/evidence/T69-CONNECT/raw/t69-retest-<stamp>.log` + `-entry.txt`（303 响应头原文）

## 呈交口径（给用户）

1. 连接层（t69）已真机 PASS：引擎无缺陷，t69/t70 的 404 是冒烟脚本用 GET 打 POST-only 通道的口径错误；
   修正后 REST 4 端点 ok:true + WS 101，主机+真机双证。
2. 真机两项（t71 权限 14 项、30 分钟长会话峰值）均已完成且落仓（3c72e95、2d821dc），峰值 487.64MB 在治理带内。
3. 剩余真机工作只有一条主线：**execHosts 工具族缺口（t76）→ t66 picker 端到端**；另有 t73 息屏冷启（壳侧前台服务）
   与 t74 home 层同步两个壳侧小项。
