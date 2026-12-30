# t25（QA-T22）mock 词面修补交接（W-1 包名 + W-2 host 状态覆盖）

- 任务：t25 · attempt 29c522ea-8672-4499-af84-0a5cc1b1be97 · 完成
- 日期：2026-12-31 · 写域：engine/src/drivers/mock.mjs、engine/src/yaml.mjs、specs/example/example-001.yml、notes/

## 一、W-1 包名（com.dsh.app → com.dsh.shell）——已修

- `DEEP_LINK_TABLE` 全部条目改 `com.dsh.shell/.XxxActivity`；生成式回退改 `com.dsh.shell/.${capitalize(host)}Activity`。
- `example-001.yml` 的 activity expect 已是 `com.dsh.shell/.SettingsActivity`（t27 修正，本任务复核确认 W-1 在示例侧已闭环）。
- mock 回归（`qa run --spec specs/example/example-001.yml --device mock`）：4/4 PASS，退出码 0。

## 二、W-2 host 状态覆盖——已修（applyHostState 按 host 推状态）

mock 深链副作用现按 host 推完整状态面（settings/session/page/settings/permissions/engine/diagnostics/unknown 各分支）：

| host | 推状态（节选） |
|---|---|
| settings | activity=SettingsActivity · sections=6（spec 口径）· section_titles_non_empty · settings_index_visible · settings_index_titles · permission_zone_present · webview 非空 |
| session | activity=MainActivity · webview_loaded · webview.url=`http://127.0.0.1:8443/?dsh=session/<id>` |
| page/settings | activity=MainActivity · webview_loaded · webview.url=`.../web/settings` · settings_android_section_present |
| permissions | activity=MainActivity（D-2：权限深链落 MainActivity WebView 页）· sections=6 · permission_item_count=15 · item_status_non_empty · trilingual_copy_present · purpose_copy_non_empty · autostart_switch_present · autostart_default_off · locales=[zh,en,ru] |
| engine | activity=MainActivity · engine_management_page_visible |
| diagnostics | activity=MainActivity · reliability_doctor_page_visible |
| unknown | unknown_host_blocked · app_process_alive · activity 保持 |

**连带修复（mock 词面修补带出的引擎级缺陷，均在写域内）：**

1. `engine/src/yaml.mjs` parseScalar：单引号标量此前与双引号共用反斜杠反转义——`webview_url_regex: '^https?://(127\.0\.0\.1|localhost):\d+'` 的 `\d`/`\.` 被剥成 `d`/`.`（spec 单引号字面量被误处理，ui-web-001 s4/s6 恒红根因）。现单引号仅 `''`→`'`、反斜杠原样保留；双引号才反转义。
2. mock 初始 state 扁平键 `webview_url: ''` 遮蔽嵌套 `webview.url`——已删，lookup 回落嵌套路径。
3. mock compare：数组期望此前用 `===`（引用比较）——`locales` 数组断言恒红；改为 JSON.stringify 深比较。
4. mock evaluateAssert 后缀剥离：状态键本身以后缀结尾（`rule_list_present`/`doctor_entry_present` 等）时 baseKey 剥离后落空——回退全键查找。

## 三、B 类 14 条 mock 车道验证结果

`reports/_t25-batch.mjs`（`GREEN 12 / RED 2`）：

- **GREEN 12**：ui-settings-001 · ui-web-001 · entry-web-001 · automgt-001 · diagdoctor-001 · shk-card-001 · shk-guide-001 · shkinstall-001 · permautostart-001 · permcopy-001 · perm-zone-001 · permdev-001
- **RED 2（如实留痕，非词面缺陷）**：
  - `entry-native-001` s2:activity —— mock 如实建模设备行为：`dshdroid://permissions` host 未收录 → 落 MainActivity；spec 保留 FR 期望 `com.dsh.shell/.PermissionActivity`。属 t27（QA-T24）spec 修订面（同 D-2 口径：权限深链实际落 MainActivity WebView 页）。
  - `permdeep-001` s2:activity —— 同上（权限深链 expect PermissionActivity，实际 MainActivity）。

## 四、回归验证（yaml.mjs/mock.mjs 改动零回归）

- host-engine 车道抽样 15 条（`reports/_t25-regress.mjs`）：GREEN 7（eng-ota/eng-pty/eng-runtime 等 t23/t24 修复项保持绿）/ RED 8，**全部为 t23 batch10 已留痕的既有红**（无门禁会话 gates：eng-market/eng-plugins/eng-skin/compatguard/upgcache/upgroll；词面未收录：captools tool_count；fixture 键数：ui-lang key_count_each 实测 8 vs expect 383）——与 t25 改动无关。
- `tools/audit-matrix.mjs`：矩阵审计通过（0 孤儿/0 失效引用）。

## 五、遗留（移交）

- entry-native-001 / permdeep-001 的 activity expect → t27（QA-T24）spec 修订（权限深链落 MainActivity 的 D-2 口径写进 spec 或改断言）。
- ui-lang-001 key_count_each（fixture locale 表仅 8 键 vs 383）→ 构建侧 fixture 补齐或 spec 修订（t27 面）。
- host-engine 无门禁会话 gates（plugin_count 等）需门禁会话环境，属 L4 环境配置面。
