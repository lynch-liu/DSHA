# QA-T23/t26 spec 预检交接（spec-writer，模拟器复跑前）

- 触发：t19 模拟器 L3/L4 基线红后、复跑前预检——把 spec 侧能提前修的问题修掉，
  让复跑只红在驱动缺口上。数据源：`reports/t19-emulator/**/result.json` +
  `notes/t17-realdevice-verify-handoff.md` + `notes/t21-spec-revision-handoff.md`。
- 纪律：纯编写，未碰设备（D-QA-7）。
- 验证：`audit-matrix.mjs --spec` 全量 specs/*.yml（含 example 共 51 文件）schema 通过 exit 0；
  `audit-matrix.mjs` 矩阵审计三项全 0 exit 0。

## 一、t26 预检 spec 侧修订（3 文件）

| 文件 | 修订 | 依据 |
|---|---|---|
| eng/eng-plugins-001.yml | s1 `timeout_ms` 120000→**300000**（t19 s1 在 120s 击穿，R1 冷启 85-200s，模拟器更慢，与 onb-first-001 同口径）；s4 RPC 流补 `timeout_ms: 60000`（默认 30s 在引擎未 listening 时挂起击穿） | t19 result.json：s1 duration 120079ms 超时；t17 handoff R1 |
| ui/ui-set-002.yml | s2 `sections` 6→**7**（t19 模拟器 uiautomator 实测 7 行，UI-SET-001 同口径 sections:7 已通过；原按 D-2 源码口径锚 6 与渲染不符，按实证锚定） | t19 result.json：s2 sections actual=7 ok=false |
| ui/ui-web-001.yml | 新增 s2 `wait_for: engine_listening`（300s）action 步——WebView 加载源是引擎 origin，无此步则 webview_loaded 在引擎未就绪时误判；后续步号顺延（原 s2→s3 … shot s6→s7） | t19 result.json：s1 am start 失败为旧数据（t24 已补包名），s2/s3 断言红根因是引擎未就绪+驱动键缺口 |

## 二、D-QA-15 编码损伤恢复（9 文件，队长 git 恢复半边 + 本侧补结构性编辑）

- 队长已 `git checkout 4ea99a1` 恢复 9 文件为干净版（staged）；本侧补回丢失的结构性编辑：
  ① 9 文件补 `device: [host-engine]`（layer→surface→fr→device 标准序，与矩阵口径一致，
     schema enum 已含 host-engine，D-QA-12 反转：spec 侧按主机门禁用例如实声明）；
  ② t24 的 4 组解包步补回（shot 步号顺延）：
  - eng-ota-001 s1 `unpack_engine_fixture`
  - eng-pty-001 s1 `load_node_pty`（env=glibc_missing）
  - eng-runtime-001 s1 `unpack_engine_fixture`
  - ui-lang-001 s1 `unpack_apk_assets` + `load_string_tables`
- 9 文件：autotrig / autosteps / capbridge / captools / eng-ota / eng-pty / eng-runtime / ui-lang / upgsign。
- schema 本身未动（冻结契约维持；此前的词表越界报错全是编码损伤连锁误报）。

## 三、复跑预期红清单（均为驱动缺口/真实产品缺口，spec 侧无更多可修项）

| 用例 | 步 | 红因 | 处置 |
|---|---|---|---|
| ENTRY-NATIVE-001 | s2 | `dshdroid://permissions` 实测落 MainActivity 而非 PermissionActivity（D-3 host 未收录，R6 实测偏差） | 真实发现，报 M3，spec 不动 |
| ENTRY-NATIVE-001 | s8 | `reliability_doctor_page_visible` false（页面含目标区标题=false） | R6 实测偏差，报 M3，spec 不动 |
| UI-SET-002 | s3 | 4 键驱动未收录（phone_capability_zone_present / capability_switches / lan_in_shizuku_subpage / boot_autostart_in_permission_page） | 驱动补全（framework-engineer t23），spec 键名已定稿 |
| UI-WEB-001 | s3/s4 | webview_height_px_min / webview_width_px_min / webview_url_regex / webview_url_contains 驱动未收录；CDP 不可用（WebContentsDebuggingEnabled 未开） | 驱动补全；CDP 使能属环境配置 |
| ENG-PLUG-001 | s2 | plugin_count 实测 7 vs PRD 9（缺 dsh-agent-teams / dsh-session-archive-delete / dsh-help-me-to-ask，多出 dsh-context） | D-QA-6① 真实发现，走 M2/M3 构建侧裁决，spec 按 PRD 口径不动 |
| SHK-CARD-001 | 未就绪分支 | 模拟器 adb server 恒就绪不可复现未就绪 | real-only 标注已在（t24④），真机已证就绪分支 |

## 四、遗留（不阻塞复跑）

- UI-SET-002 s2 锚 7 行的「六组源码分类 vs 渲染 7 行」第 7 行构成差异：留 s4 截图像素面人审裁决（D-2 延伸）。
- onb-assets-001 L1 主机门禁 D-QA-10①②（x86_64/libnode.so 装 AArch64 二进制、apk-embed-manifest 未再生效）为构建侧问题，构建修复后重跑闭环。
