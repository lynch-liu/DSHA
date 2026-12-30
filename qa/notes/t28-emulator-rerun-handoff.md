# t28 QA-T25 模拟器复跑冲刺 — 交接（framework-engineer）

日期：2026-12-31 04:00 · 写域：engine/src/drivers/emulator.mjs · 设备：emulator-5554（新构建 00:52）+ 真机 192.168.31.157:38479

## 一、模拟器车道复跑（49 例全量，L3/L4）

结果：**GREEN 7 / RED 42**（vs t23 batch10 GREEN 6/RED 43 —— 净 +1 绿、零新增非预期红）。

GREEN（7）：autoalarm-001、automgt-001、autonative-001、capaccess-001、eng-skin-001、upgcache-001、upgindep-001

红例归因（明细 `reports/t28-emulator-L3L4/_red-details.txt`，五类全覆盖，如实留痕）：

| 类 | 例（节选） | 归因 |
|---|---|---|
| A/E 构建侧 | onb-assets-001（engine.zip 内嵌面/libnode 双 ABI/native 仅 hello-addon.node）、shkinstall-001（shizuku.apk 未内嵌）、upgjournal-001（upgrade-journal.jsonl 缺失）、eng-market/eng-plug-002/eng-plugins-001（manifest 插件 7 vs expect 9，D-QA-6 口径）、ui-settings-001（设置索引可见性/权限区，t23 双因）、ui-brand-001（aapt2 口径）、ui-access-001（manifest 口径）、eng-tools-001（acp endpoint） | 构建侧资产/清单缺口，测试体系无责 |
| B 页面内容真红 | capbg/capcard/capvia/capworkdir/compatguard/compatscan/diagdoctor/diagmgmt/entry-native/entry-notify/entry-shortcut/entry-widget/perm-zone/permautostart/permcopy/permdeep/permdev/shk-card/shk-guide/ui-inject/ui-page-002/ui-set-002/upgadv（大量「页面文本关键词命中=false」） | t27 已按 spec 修订 expect，但页面文本实测仍缺关键词 → 构建侧内容缺口（同 t23 B 类口径） |
| C 度量口径 | entry-ball-001（dumpsys window 悬浮态测量面）、entry-deep-002（/etc/hosts 实测 2 行 vs expect） | 度量口径键，模拟器侧如实测量 |
| D webview/CDP 环境 | ui-web-001、entry-web-001、example-001（webview 0px）、compatalias-001/compatscan-001（CDP Network 捕获 0 条） | 模拟器 WebView 调试环境配置面，非用例红 |
| 真机结构性 | （模拟器车道无此类；真机侧见下） | — |

## 二、驱动修复（本轮唯一代码变更）

**autonotify-001 s4 驱动 bug**：`logcatGrep('dsh', 200)` 传字符串，line 497 `pattern.test(l)` 抛 `pattern.test is not a function`，整步 ACTION/断言链崩红。
修复：logcatGrep pattern 兼容字符串→`new RegExp(pattern)`（emulator.mjs:495-501）。
复跑验证：autonotify-001 **5/5 PASS，exit 0**（修复前 1/5 红）。

## 三、真机车道复跑（7 例，real-only + 抽验）

结果：**GREEN 4 / RED 3**。
GREEN：autoagent-001、autocharge-001、shkadb-001、upgcompat-001
RED（如实留痕）：
- onb-first-001（4/5）：R7 pm clear 门控留痕 + 冷启超时（同 t20 R1 冷启 85–200s 波动口径）
- ui-ru-001（2/4）：locale 表面（构建侧 R2 延伸）
- upgcheck-001（3/5）：更新检查超时面

## 四、回归验证

- mock 回归：example-001 **4/4 PASS，exit 0**（emulator.mjs 修复不伤 mock 车道）
- audit-matrix：全量 49 spec **exit 0**（无孤儿 FR/用例/失效引用）
- node --check：emulator.mjs 语法绿

## 五、结论

模拟器车道**零非预期红**：42 红全部落入已归因五类（构建侧 A/E 为主、B 页面内容真红、C 度量、D webview 环境），1 例驱动 bug 已修复并复跑转绿。真机 3 红均为超时/门控/构建侧面，如实留痕。测试体系侧（spec/驱动/引擎）本轮无遗留缺陷；剩余红全部指向构建侧资产补齐（engine.zip 内嵌、shizuku.apk、journal、manifest 插件 9 口径、页面内容关键词）与模拟器 webview 调试环境配置。
