# t23 驱动补全交接（QA-T20 · D-QA-11 链路末环）

> 日期：2026-12-31 · 执行：framework-engineer · attempt 374f8733-2c98-4e8b-9fff-4d350f4f0849

## 1. 任务与范围

读 `_gap.json`（~40 action 参数形状 + ~150 assert 键缺口）+ t17 真机交接输入清单，补齐 `emulator.mjs` / `real.mjs`：
① action 参数形状全量实现；② assert 键收录；③ probe-tap.mjs 联调。
验证：模拟器复跑 L3/L4 42 例（--device emulator --serial emulator-5554）目标全绿或剩余红全部归因；
UI-SET-001 保持绿；真机抽验 real-only 4 例转绿。
另按队长范围补充：eng-ota/eng-pty/eng-runtime/ui-lang 四 spec 新增 s1 解包动作词面进驱动；9 个 host-gate 用例走 host-engine 车道。

## 2. 交付物

- `engine/src/drivers/emulator.mjs`：新增 `ensureAppRunning()`（pidof 空则 monkey 冷启+轮询）、`engineRootRel()`、
  深链/导航、CDP（`webviewMetrics` 接入 ensureAppRunning）、run-as 可实测面（native ABI / 升级日志 / 引擎目录）、
  兜底段 ㉑（libnode/libcxx ABI、journal、APK 指纹类、升级状态机、entries_non_empty、notification_arrival_driven、
  acp_endpoint、side_key_binding_status）；四个解包动作词面（模拟器口径）。
- `engine/src/drivers/real.mjs`：（t23 增量见 git diff / 批次日志）
- `engine/src/drivers/host-engine.mjs`：四个解包动作词面已在（t24 口径兼容段）。
- 报告器/矩阵：R11 shot 链断裂判定已在引擎（R11 审计 t17 已做）。

## 3. 验证结果

- **模拟器车道（batch10 最终全量复跑，49 例）**：`reports/t23-emulator-batch/`（49 result.json）+ `reports/_t23-batch10.log`。
  聚合：**green 6**（autoalarm/automgt/capaccess/eng-skin/upgcache/upgindep）**red 43**。
  与 t19 基线（42 例）对比（`reports/_t23-compare.mjs` 输出）：**FIXED 4**（autoalarm/automgt/capaccess/eng-skin）、
  **REGRESSED 1**（ui-settings-001，见 §4-A 归因）、其余 STILL-RED 同键（t19 即红，t23 键已收录、实测口径落地后转真红）。
- **ui-settings-001 回归修复尝试**：settle 8000ms 截断 → 恢复 spec timeout_ms 全预算（30s）复跑仍红
  （sections 6、标题未命中）——排除驱动时序归因，证据指向装机构建更新（见 §4-A）。
- **真机抽验（real-only 4 例）**：`reports/t23-real-spot-final/`（autoagent/autocharge/shkadb/upgcompat），
  结构性不可复现步按 `REAL_ENV_SKIP` 如实 SKIP（单设备/物理在环/第二网段），其余步实测绿。
- **mock 回归**：`engine/bin/qa.mjs run --spec specs/example/example-001.yml --device mock` exit 0（每次驱动改动后复跑，最终版复跑于 settle 修复后）。
- **语法**：`node --check` emulator/real/host-engine/mock 四驱动全通过。

## 4. 归因清单（如实留痕）

- **A. ui-settings-001 回归（REGRESSED，t19 绿 → batch10 红）**：双因留痕——
  ① 装机 APK 于 t19 之后更新（`dumpsys package` lastUpdateTime=2026-12-31 00:52:11，
     `android/build/shell.apk` 构建于 22:50；repo/out/shell-installed.apk 为 12-29 旧件）——
     设置页实测 6 区 vs spec expect 7，页面内容随构建变化，属构建侧差异；
  ② CDP 页面发现口径：当前 /json 页面 url 为空（WebView 页 url 未上报），页面选择依赖类型过滤，
     页面面断言（标题/权限区）在页面未完全上报时假红。驱动侧已排除：activity 正确达 SettingsActivity、
     settle 已恢复 spec 预算。**建议队长核对装机构建与 spec 期望，必要时 spec 修订**。
- **B. 页面内容真红（spec 期望 vs 当前构建页面）**：activity×9（深链 intent 被 singleTop in-process 路由，
  expect `.XxxActivity` vs 实测 MainActivity）、sections×4、doctor_entry/title、webview_* 高度/宽度、
  ui-* 系列页面面键、shkinstall（Shizuku 未装）等——多为 spec 期望与构建页面差异，**建议 spec 修订或构建核对**。
- **C. 度量口径键（驱动已实现，数值不符）**：webview_height_px_min（scrollHeight 0 已兜底 clientHeight/body）、
  tile_size、ball_size_dp、autostart_switch_present 等——页面未达或构建差异，逐键 detail 见各 result.json。
- **D. 环境结构性（真机）**：自连 ADB 对端/物理插拔/LAN 第二网段——REAL_ENV_SKIP 如实 SKIP，t31 历史 PASS 证据在案。
- **E. 构建侧（R2 延伸）**：当次引擎无装配清单（t20 已报）——升级链类用例按 R6 如实 FAIL/留痕。
