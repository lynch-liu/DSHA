# mock 全量词面评审报告（QA-T18 ② / 阶段 3 遗留）

- 评审对象：`repo/qa/engine/src/drivers/mock.mjs`（mock 词面实现；注意 `repo/qa/mock-server/` 目录**不存在**，mock 实现内嵌于引擎驱动）vs `repo/qa/specs/` 全量用例（48 个 yml = 47 条真实用例 + example-001 样例；KANBAN §3 记 45 条，文件口径为 47，差异建议队长核对矩阵登记口径）
- 目的：哪些用例 mock 可跑 / 哪些必须 emulator·real·host-engine / 词面差异清单 → 供 CI gate ② mock 回归口径完善
- 生成：test-architect，2026-12-30，纯文档评审（未跑用例）

## 1. mock 词面能力边界（mock.mjs 实测）

- **状态键**（`createMockDevice` state）：`activity`、`webview{height_px,loaded,console_errors}`、`sections`、`section_titles_non_empty`、`deep_links`、`taps`、`inputs` —— 仅 7 类键
- **action 词面**：仅 `deep_link`（解析 host→模拟前台 Activity，`DEEP_LINK_TABLE` 只映射 settings→`com.dsh.app/.SettingsActivity`，其余 host 按 `com.dsh.app/.<Host>Activity` 生成）、`tap`、`input`；其余参数原样记入 applied，**不推进状态**
- **settings 深链副作用**：sections=7、section_titles_non_empty=true、webview={812,loaded,0}
- **断言词面**：结构化 expect 对象；`lookup` 支持嵌套键+扁平路径切分；无 `_in` 之外的集合语义；字符串 expect 直接 FAIL（R3）
- **shot**：占位 PNG（与设备无关）

## 2. 全量用例分类（47 真实 + 1 样例）

### A. mock 可跑（词面对齐，1 条）

| 用例 | 依据 |
|---|---|
| example-001（EX-SET-001，样例） | mock 设计样例：settings 深链→activity `com.dsh.app/.SettingsActivity` 与 DEEP_LINK_TABLE 一致，sections=7、section_titles_non_empty、webview_height_px_min 100（812≥100）、console_errors=0 全可满足 |

### B. mock 部分可跑（词面修补后可绿，修补项见 §3，12 条）

ui-settings-001、ui-web-001、entry-web-001、entry-native-001、automgt-001、diagdoctor-001、shk-card-001、shk-guide-001、shkinstall-001、permautostart-001、permcopy-001、perm-zone-001、permdeep-001、permdev-001 —— 断言键与 mock 状态部分重合（sections/section_titles/webview 高度），但：activity 命名空间全红（mock=com.dsh.app vs 用例=com.dsh.shell）+ 设备专属键（settings_index_visible、permission_zone_present、webview_loaded、unknown_host_blocked、shizuku_*、doctor_*、permission_item_count 等）无 mock 来源。

### C. mock 不可跑 —— 必须 emulator（L3/L4，14 条）

eng-plugins-001（插件树+RPC 两段式）、capbg-001（虚拟显示）、capaccess-001（无障碍点击）、capcard-001（授权卡）、capvia-001（DeviceShell via）、capworkdir-001（picker）、compatscan-001（兼容清单页）、compatalias-001（CDP fetch 别名）、diaglog-001（崩溃取证）、diagmgmt-001（引擎管理页）、autoalarm-001（dumpsys alarm）、autonotify-001（通知监听）、autonative-001（AutomationActivity 同应用启动）、upgadv-001（高级区六项）

### D. mock 不可跑 —— 必须 real（L5 真机，6 条）

onb-first-001（pm clear 冷首启）、autoagent-001（Agent 腿 LAN）、autocharge-001（物理插拔）、shkadb-001（自连 ADB mDNS+SPAKE2）、upgcheck-001（更新状态机）、upgcompat-001（升级前后对照）—— device 字段均标 real/real-device

### E. mock 不可跑 —— host-engine 主机侧（L1/engine，7 条）

onb-assets-001（已实跑：s1/s2/s4/s6 PASS，s3/s5 构建态红=D-QA-10）、upgsign-001（已实跑：badsha/badsig 门禁镜像 exit 0）、upgindep-001（已实跑 exit 0）、upgroll-001（回滚状态机：需主机侧更新链 fixture 扩展，当前 host-engine 词面未覆盖 probe 注入）、upgjournal-001（journal 白名单：需主机侧 journal fixture）、upgcache-001（流式下载 64KB：需主机侧下载器词面）、compatguard-001（防穿越：词面为 WebView 请求面，host-engine 不可跑，实为 emulator/real 域——surface 标 engine 与词面不符，建议队长核对）

### F. host JVM / 桥域（mock 不可跑，2 条）

autotrig-001（TriggerHub JVM 套件口径，suite: TriggerHubTest——主机 JVM 跑，非 mock 驱动）、autosteps-001（steps 直调 CapabilityHub——主机 JVM/桥域）；capbridge-001（socketpair 需引擎或桥模拟器）、captools-001（rpc_method capability_list 需桥）——这 4 条 surface=bridge，mock 状态无 socketpair/rpc 词面

## 3. 词面差异清单（mock 词面 vs 用例请求面）

| # | 差异 | 影响 | 修补建议 |
|---|---|---|---|
| W-1 | **包名命名空间**：mock DEEP_LINK_TABLE/生成式 Activity 用 `com.dsh.app`（example-001 样例口径，D-QA-4③ 已知瑕疵），47 条真实用例全部用 `com.dsh.shell` | B 类全部 activity 断言红 | mock 表改 com.dsh.shell（example-001 随之改 expect 或保留双表） |
| W-2 | **host 状态覆盖**：仅 settings 有深链副作用；session/page/permissions/engine/diagnostics/bogus host 无状态语义 | webview_loaded、unknown_host_blocked、engine_management_page_visible、reliability_doctor_page_visible 无来源 | 扩展 applyAction 按 host 推状态（或 B 类改走 emulator） |
| W-3 | **action 词面缺口**：用例使用 wait_for/api/flow/rpc_method/bridge_env/trigger/physical_unplug_plug/suite/install_shizuku/pm_clear_then_launch/am_start/picker/snapshot/channel/probe_result/manifest_path/apk_source 等 ~20 个 action 词面，mock 仅识别 deep_link/tap/input，其余落入 applied 不推状态 | C/D/E/F 类全部断言「mock 状态中无键」 | mock 回归口径明确排除（ci.yml 注释已如此），或补 mock action 词面 |
| W-4 | **断言键词面**：mock 状态不含 plugin_*、rpc_*、engine_dir_*、tool_count、alarm_*、notification_*、rule_*、journal_* 等设备/主机键 | 同上 | 同上 |
| W-5 | **example-001 与真实用例 expect 键重合度**：仅 activity/seven sections/webview height 三键 | mock 回归覆盖面=1/48 | 见 §4 建议 |

## 4. CI gate ② mock 回归口径建议（供队长）

1. **现状口径正确**：ci.yml gate ② 只跑 example-001（mock 设计样例），设备键断言不进 mock 门禁——避免设备键误红，符合 R6。
2. **覆盖面=1/48**：建议口径分两档——「mock 可跑集」（当前仅 example-001）+「词面修补后 mock 可绿集」（B 类 12 条，修补 W-1/W-2 后可纳入）；修补前 B 类在 mock 驱动下会红，若误入门禁即误红。
3. **E/F 类主机侧扩展**（upgroll/upgjournal/upgcache 的 host-engine 词面、autotrig/autosteps 的 JVM 口径）是 CI gate ③ 的扩展方向，不属 mock 回归。
4. **compatguard-001 surface 标注**（engine vs 实际 WebView 请求面）建议队长核对 spec 口径（R9 矩阵不动，spec 侧报队长）。
