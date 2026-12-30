# t32（QA-T28）spec 与 PRD v2.2 对齐交接笔记

- 任务：t32 QA-T28 spec 与 PRD v2.2 对齐（8 插件 / 六组 / 383 键）
- 写域：repo/qa/specs/（仅注释/标题/步骤名/expect 口径，无结构变更）
- PRD v2.2 回写口径（git log 见 commit）：
  1. 预装插件 9→8：移除 @nanmicoder/dsh-agent-teams、dsh-help-me-to-ask；新增 dsh-context@0.101.3；dshmarket 以构建清单为准（1.89.3）
  2. 设置页承认六组（①权限/②手机能力/③Shizuku·ADB/④引擎/⑤自动化/⑥诊断），旧七区平铺作废（M3 裁决②）
  3. 三语 locale 键数 311→383（M3 裁决④）
  4. 深链 permissions host 补实现：产品最终形态需求，移交构建侧排期（spec 保留 expect+R6 留痕，**不动**）

## 逐项对齐清单（id ↔ 文件 ↔ 变更）

| id | 文件 | 变更 |
|----|------|------|
| ENG-PLUG-001 | specs/eng/eng-plugins-001.yml | plugin_count 9→8；named 移除 plugin_dsh_agent_teams_present / plugin_dsh_help_me_to_ask_present，新增 plugin_dsh_context_present（@nanmicoder/dsh-context@0.101.3）；标题/注释 v2.2 口径（D-QA-6① 装机 FAIL 消解） |
| ENG-PLUG-002 | specs/eng/eng-plug-002.yml | 注释 D-1/D-5 消解改 v2.2 已对齐；s3 名称「裁决移除项不在构建清单…预期非 FAIL」；title 去待裁决；tags 去 pending_adjudication |
| ENG-TOOLS-001 | specs/eng/eng-tools-001.yml | 注释 D-5 消解（help-me-to-ask 移除＝预期口径非真实发现）；s3 名称改；title 去 D-5 待裁决；tags 去 pending_adjudication |
| UI-SET-001 | specs/ui/ui-settings-001.yml | 标题/步骤名七区→六组；expect sections 保持实测锚 6（与六组一致） |
| UI-SET-002 | specs/ui/ui-set-002.yml | 注释 D-2 已裁决改 v2.2 定稿；s2 注释去「改回 7」；title 去待裁决 |
| EX-SET-001 | specs/example/example-001.yml | 注释与步骤名七区→六组 |
| ENTRY-NATIVE-001 | specs/entry/entry-native-001.yml | s4 名称七区→六组；注释改 v2.2 定稿 |
| PERMCOPY-001 | specs/perm/permcopy-001.yml | 注释 307→311 改 307→383（v2.2 裁决④） |
| UPGCOMPAT-001 | specs/upg/upgcompat-001.yml | 注释 t6「9 插件」补 v2.2 8 插件口径注（t6 为当时构建口径的历史证据） |

## grep 排查结论（其余 spec）

- 残留「七区/311/9 插件」命中均为**历史注释或 v2.2 作废口径说明**，无需改：
  - ui-lang-001.yml：D-4 注释（res 383 为构建侧证据，t29 已按插件表 8 键锚 s2）——D-4 与 v2.2 裁决④一致（383），注释口径已正确
  - ui-page-002.yml / perm-zone-001 / permautostart-001 / permcopy-001 / permdeep-001 / entry-deep-002.yml：M3 D-3（深链 permissions host 补实现）注释——v2.2 明确「移交构建侧排期」，spec 保留 expect+R6 留痕正确，**不动**
- 其余 20+ 个 spec 无 9 插件/七区/311 键旧口径残留

## 验证

- `node tools/audit-matrix.mjs --spec <9 个改动文件>`：9/9 schema 通过，exit 0
- `node tools/audit-matrix.mjs`（全量）：矩阵审计通过——orphan_fr 0 / orphan_case 0 / broken_ref 0，exit 0
- spec↔PRD↔矩阵零漂移：ENG-PLUG-001 named 8 项与 PRD v2.2 §5.2 清单逐项一致；UI-SET-001/ENTRY-NATIVE-001 sections=6 与 v2.2 六组一致；PERMCOPY-001 注释 383 与 v2.2 一致

## 遗留（不阻塞）

- res strings.xml 383 键的机器检口径仍待 framework-engineer 补 arsc 读取（t29 已留痕，D-4 注释）
- 深链 permissions host（dshdroid://permissions）实现待构建侧排期（v2.2 ③）——相关 spec 保留 expect+R6 留痕
