# t16-emulator-verify-handoff.md — QA-T16 模拟器全面验证交接

- 执行：framework-engineer（t19，attempt 520f9fb8-05da-4ecc-b45b-616cc00dd44a）
- 日期：2026-12-30 23:30
- 依据：KANBAN 任务卡 QA-T16 + D-QA-11（设备验证挂起解除）

## 1. 环境状态

- 模拟器 emulator-5554（KANBAN 写 5556，实际 adb 序列号为 emulator-5554，API35 x86_64）
- 安装：shell.apk 已装（pm clear 后冷启动，adb install 完成）
- 引擎：Web GUI http://127.0.0.1:56058 在线；引擎进程存活（app_process_alive=true 实测）
- 冒烟：UI-SET-001 4/4 PASS，exit 0（reports/t19-smoke-ui-settings-v3/，shots 3 张）

## 2. 分层实跑结果

| 批次 | 目录 | 用例数 | 全绿 | 结论 |
|---|---|---|---|---|
| L1/L2 主机侧 | reports/t19-host-L1L2/ | 15 | 10 | host-engine 契约用例基本可用 |
| L3/L4 模拟器 | reports/t19-emulator-L3L4/ | 42 | 1 | 驱动覆盖缺口集中爆发 |
| L3/L4 首批（误按 emulator 跑） | reports/t19-emulator/ | 57 | — | 分层失误，L1/L2 噪音污染，gap 数据有效 |

L1/L2 绿：AUTOSTEPS-001, AUTOTRIG-001, CAPBRIDGE-001, CAPTOOLS-001, COMPATGUARD-001, UPGCACHE-001, UPGINDEP-001, UPGJOURNAL-001, UPGROLL-001, UPGSIGN-001
L3/L4 绿：UI-SET-001（唯一）

## 3. 根因分类（关键交接内容）

### 3.1 驱动 action 参数缺口（emulator.mjs applyAction，~40 种形状未实现）
明细见 reports/t19-emulator-L3L4/_gap.json（missAct 字段）。典型：{"trigger":"time"}、{"form_action":"create_rule"}、{"shell_entry":"DeviceShell"}、{"display_mode":"virtual"}、{"permission":"notification_listener"}、{"pickers":"workdir"}、{"fetch_url_type":"plugin_asset_alias"}、{"launcher":"long_press"}、{"overlay":"floating_ball"}、{"gestures":[...]} 等。报错文案「无法识别的 action 参数：{…}」。

### 3.2 驱动 assert 键缺口（emulator.mjs evaluateAssert，~150 键未收录）
明细同上（missKey 字段）。典型：doctor_entry_present、shizuku_not_ready_card_present、alarm_armed、accessibility_granted、webview_height_px_min…… 报错文案「驱动未实现该断言键（键名未收录）」。

### 3.3 spec 侧问题（非驱动之责，需 spec-writer/队长裁决）
1. **deep_link page 参数不被 App 支持**：DeepLink.kt:63-76 只按 host 解析（session/page/settings/share/open），忽略 ?page=xxx 查询参数。大量 L4 用例（DIAGDOCTOR、DIAGMGMT、COMPATSCAN、UPGADV、SHK-CARD 等）假设 dshdroid://settings?page=xxx 直接落子页，实际落顶层设置页 → 子页断言全红。实测冷启+热发两种方式均落顶层（dump 9 节点：Permissions/Phone capabilities/Shizuku · ADB/Engine/Automation/Diagnostics/App experience notes）。子页导航应改走 resource_id 点按，spec 需修订或驱动需补 tap 导航序列。
2. **ENG-OTA-001 / ENG-PTY-001 / ENG-RUNTIME-001 / UI-LANG-001**：spec 为纯 assert 型（无 s1 解包 action 步），host-engine 在 state.apk=null 时全键报「APK 未解包（s1 action 未成功执行）；主机侧驱动无测量数据」。spec 需补 s1 解包步（params: apk_source: build_apk_artifact）或驱动自动解包。
3. **UI-WEB-001 s1**：activity 参数写成裸 "MainActivity"（缺包名），am start 报 Bad component name → s1/s3/s5 连锁红。spec 修订为 com.dsh.shell/.MainActivity。
4. **SHK-CARD-001**：未就绪态在模拟器不可复现（adb 通道恒就绪，卡片不显示；且 pm 层面无法安全屏蔽 adb）。该用例只能真机+Shizuku 未启态验证，或改判 emulator 不可验。
5. **ONB-ASSETS-001**：D-QA-10 已知构建侧问题（assets 缺失），非驱动之责。

### 3.4 其他
- ENG-PLUG-001 s1/s4 步骤超时（120s/30s）：engine_listening 等待窗口不足或引擎冷启慢，需复测。
- 首批批量失误已纠正：L1/L2 用例误按 --device emulator 跑（reports/t19-emulator/），分层批次已重跑。

## 4. 对 t20（真机）的预判

真机实跑将命中相同的驱动缺口（3.1/3.2 与设备无关）。真机的增量价值：
- real-only 7 例（autoagent-001, autocharge-001, onb-first-001, shkadb-001, ui-ru-001, upgcheck-001, upgcompat-001）
- pm clear 冷首启闭环、真实权限弹窗、真实 Shizuku 未就绪态（SHK-CARD-001 真机可验）
- 真机 API31 与模拟器 API35 的行为差异

建议：t20 按原计划执行（real.mjs 复用 emulator 基座），红例按本交接 §3 分类归因；同时建议队长裁决是否插入「驱动补全」任务（补 3.1/3.2 缺口约 190 项 + spec 修订 3.3），否则真机批次同样大面积红、证据价值有限。

## 5. 产物清单

- reports/t19-smoke-ui-settings-v3/（冒烟 result.json + report.html + shots/）
- reports/t19-host-L1L2/（15 例 result.json/report.html/shots）
- reports/t19-emulator-L3L4/（42 例 + _gap.json 缺口明细）
- reports/t19-emulator/（首批 57 例，教训留痕）
- engine/probe-nodes.mjs（uiautomator dump 文本探针，驱动补全可复用）
- reports/_probe.xml、_probe2.xml（deep_link page 参数实测证据）
