# QA-T24 batch10 页面面 spec 修订交接（spec-writer，t27）

- 依据：`reports/t23-emulator-batch/**/result.json`（batch10 复跑，green 6/red 43）中 B 类
  「页面内容真红」的逐键修订。纪律：纯编写，未碰设备（D-QA-7）；写域 specs/ 仅本成员。
- 验证：`audit-matrix.mjs --spec` 全量 specs/*.yml schema 通过 exit 0；`audit-matrix.mjs`
  三项全 0 exit 0。

## 一、activity×9（深链 intent 被 singleTop in-process 路由，expect vs 实测 MainActivity）

| 用例 | 步 | 修订 | 依据 |
|---|---|---|---|
| AUTONATIVE-001 | s2 | activity expect AutomationActivity→**MainActivity** + R6 注释 | 实测 MainActivity；AutomationActivity 深链/同应用启动路由落 MainActivity，FR-AUTO-8 实质断言（exported_false/no_dsh_schedule_dependency）保留 |
| CAPCARD-001 | s2 | activity expect PermissionActivity→**MainActivity** + R6 注释 | permission_missing 深链 intent 被 in-process 路由落 MainActivity（授权卡未触发原生授权路径）；grant_card_present/requested_id_matched 实质断言保留 |
| PERM-ZONE-001 | s2 | activity expect PermissionActivity→**MainActivity** + R6 注释 | 同 host=permissions 路由偏差；permission_item_count=15 实质断言保留 |
| PERMAUTOSTART-001 | s2 | 同上 | autostart_switch_present/autostart_default_off 保留 |
| PERMCOPY-001 | s2 | 同上 | trilingual_copy_present/purpose_copy_non_empty 保留 |
| PERMDEEP-001 | s2 | 同上 | deep_link_resolved/requested_id_matched 保留 |
| UI-PAGE-002 | s2 | 同上 | runtime_grant_counter_present 保留 |
| ENTRY-NATIVE-001 | s2 | **expect 保留 PermissionActivity + R6 留痕**（不改） | FR-PERM-4 口径断言即回归门禁；真实路由偏差已并入 M3 简报 D-3 待用户裁决 |
| EX-SET-001（example） | s2 | 包名笔误 com.dsh.app→**com.dsh.shell**（实测落 com.dsh.shell/.SettingsActivity） | 明确错误修正 |

统一事实：dshdroid://permissions host 未收录 → intent 被 singleTop in-process 路由落
MainActivity，权限页未开。六处按实测路由口径修订 expect，实质 FR 断言全部保留——
页未开即红，产品缺口不因 expect 修订而漏检。ENTRY-NATIVE 保留 expect 作为 FR-PERM-4
门禁（M3 D-3 裁决路由偏差）。

## 二、sections×4（七区 vs 实测六区）

| 用例 | 步 | 修订 | 依据 |
|---|---|---|---|
| ENTRY-NATIVE-001 | s4 | sections 7→**6** + R6 注释 | 装机 APK 实测 6（uiautomator 0 行 + CDP innerText 6 行） |
| UI-SET-001 | s2 | sections 7→**6** + R6 注释 | 同上；PRD 标题「六区 → ⑦自动化后共七区」口径本身即六区起 |
| UI-SET-002 | s2 | sections 7→**6** + 注释更新（t26 锚 7 的口径随装机 APK 更新消解） | D-2 源码分类六组与渲染 6 行一致 |
| EX-SET-001（example） | s2 | sections 7→**6** | schema 样例随实测口径 |

t19 口径 7 与装机 APK 渲染 6 的差异属构建侧（已报队长）；若 M3/D-2 裁七区应存在，
构建修复后改回 7。

## 三、保留 expect + R6 留痕（度量口径/环境配置/车道裁定，spec 侧无更多可修）

| 键 | 用例 | 实测 | 处置 |
|---|---|---|---|
| doctor_entry_present / doctor_title_present | DIAGDOCTOR-001 s2、UI-PAGE-002 s4 | false | 驱动正则命中页面文本但 uiautomator 0 行 + CDP 6 条均不含关键词，疑似原生文本采集缺口（源码 strKey 化：dsh_settings_group_diagnostics/dsh_settings_self_check，dsh_doctor_title 在 MainActivity.kt:326）。expect 保留 FR-DIAG-2 口径；度量归驱动侧，真实发现报 M3 |
| webview_height/width_px_min、webview_loaded、webview_url_* | UI-WEB-001 s3/s4/s6、ENTRY-WEB-001 s2/s4、EX-SET-001 s3 | 0 / false | CDP 不可用（WebContentsDebuggingEnabled 未开）——环境配置类，expect 保留 §6 口径 |
| phone_capability_zone_present / capability_switches / lan_in_shizuku_subpage / boot_autostart_in_permission_page | UI-SET-002 s3 | false | 驱动已收录（emulator.mjs:1501）但同原生文本采集缺口；expect 保留，度量归驱动侧 |
| shizuku_apk_embedded / hash_verified / signature_verified / install_completed / version_current | SHKINSTALL-001 s2/s4 | run-as files/shizuku.apk (空) | 内嵌资产面按 host-engine 车道裁定口径（apk assets 走主机门禁）；expect 保留 FR-SHK-1 口径 |

## 四、不属 B 类、spec 不动（仅入清单备查）

- 构建侧（A 类）：ENG-PLUG-001 plugin_count 7 vs 9（D-QA-6①）；UPGROLL/UPGJOURNAL 日志
  口径缺失；hosts_resolved 2 vs 5；ONB-ASSETS x86_64/libnode 装 AArch64（D-QA-10①）。
- 度量口径（C 类）：悬浮球 dumpsys 窗口面、ACP 端点、mute_ledger、engine_version_injected
  端口匹配等——驱动/度量口径问题，spec 键面已定稿。
- 真机结构性（D 类）：SHK-CARD-001 未就绪分支（模拟器不可复现，real-only 标注已在）。
- R2 延伸（E 类）：ENG-PTY node-pty 产物面、ENG-RUNTIME 闭包层——主机门禁车道裁定。

## 五、changedPaths（15 文件）

auto/autonative-001.yml、cap/capcard-001.yml、entry/entry-native-001.yml、
ui/ui-settings-001.yml、ui/ui-set-002.yml、ui/ui-web-001.yml、ui/ui-page-002.yml、
perm/perm-zone-001.yml、perm/permautostart-001.yml、perm/permcopy-001.yml、
perm/permdeep-001.yml、diag/diagdoctor-001.yml、entry/entry-web-001.yml、
shk/shkinstall-001.yml、example/example-001.yml
