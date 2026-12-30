# QA-T5c 交接：插件目录键映射修复（驱动侧）

- 任务：t11 [qa-t5c] QA-T5c 插件目录键映射修复，attempt `1eb7cfcf-05ec-4ff8-b69f-6eb3dd260e92`
- 写域：`repo/qa/engine/src/drivers/emulator.mjs`（插件树部分）
- 上游依赖：D-QA-8（队长裁决：驱动插件目录键映射 bug）；QA-T5b（t8）真机 s2 实测细节

## 根因

spec 断言键用下划线（`plugin_dsh_skin_market_present`），驱动 `plugin_*_present` 分支从键切出 `name=dsh_skin_market`（下划线形态）后直接拿 `KNOWN_PLUGINS`（目录名连字符形态 `dsh-skin-market`）做 `endsWith('/'+name)` 精确匹配——**非 scope 名漏了连字符→下划线转换**，匹配不到 → `actual=undefined→false`。scope 名（`@device1999/dsh-session-archive-delete`）因 key 里保留 scope 段而偶然可用，但非 scope 连字符名全部失配（D-QA-8：实测 7/9，漏 dsh-skin-market、billion-context）。

## 改动清单（emulator.mjs）

1. **统一映射函数（exported，可单测）**：
   - `dirNameToKey(dir)`：去 `@scope/` 前缀 → 连字符转下划线 → 前缀 `plugin_`、后缀 `_present`。
   - `keyToDirName(key)`：去 `plugin_`/`_present` → 下划线回连字符（scope 前缀由查询侧 `endsWith('/'+dir)` 展开）。
   - 实证对照：`dsh-skin-market↔plugin_dsh_skin_market_present`、`billion-context↔plugin_billion_context_present`、`@nanmicoder/dsh-agent-teams↔plugin_dsh_agent_teams_present`、`dshmarket↔plugin_dshmarket_present`、`@device1999/dsh-session-archive-delete↔plugin_dsh_session_archive_delete_present`。
2. **`plugin_*_present` 分支**：改为 `keyToDirName(key)` 得目录名，在 `profilePlugins()` 返回的**原始目录名** `dirs` 里查（`d === dir || d.endsWith('/'+dir)`），不再依赖 `KNOWN_PLUGINS` 精确匹配。断言 detail 现为 `node_modules/<目录名>=<bool>`，actual 恒为布尔（不再出现 undefined）。
3. **`profilePlugins()`**：额外返回原始 `dirs`（含 @scope/ 与连字符）；`count/present/names` 口径不变（KNOWN_PLUGINS 过滤，manifest 驱动）。
4. **`plugin_count` 分支**：加注释标注真实发现——真机 profile node_modules 实测 7 个 manifest 插件，PRD §5.2 期望 9（M3 裁决项，勿改 spec）；驱动按实测如实报告。
5. **`KNOWN_PLUGINS` 补齐** PRD §5.2 九插件清单缺项（`@nanmicoder/dsh-agent-teams`、`dsh-help-me-to-ask`；真机未装，计数不受影响——只统计 node_modules 实测目录）。

## 验证证据

| 验证 | 命令 | 结果 |
|---|---|---|
| 映射函数单测（5 组目录名↔键正反向 + 9 键在实测目录集命中查询） | `node --input-type=module -e "import {dirNameToKey,keyToDirName} …"` | 正反向 5/5 PASS；9 键查询 6 HIT + 3 MISS（如实） |
| mock 回归 | `qa run --spec specs/example/example-001.yml --device mock --run-id t5c-mock-regress` | PASS 4/4，exit 0 |
| 真机只读复跑 s2（D-QA-7） | `qa run --spec specs/eng/eng-plugins-001.yml --device real --run-id t5c-real-s2-rerun` | s2 **9 键逐一有 actual 值**：6 true（dshmarket、dsh-skin-market、dsh-claude-style、dsh-better-sidebar、billion-context、dsh-subagent-models）+ 3 false（dsh-agent-teams、dsh-session-archive-delete、dsh-help-me-to-ask，如实报）；`plugin_count` actual=7（明细 7 目录，含 spec 9 键外的 dsh-context） |

### 真机复跑明细（t5c-real-s2-rerun，serial 192.168.31.157:38479）

- s2 断言 10/10 有 actual（修复前 8 键 undefined→false）：映射修复成立。
- 数量口径：真机 node_modules 实测 7 个目录，其中 spec 9 具名键命中 6——**session-archive-delete 在本机也缺**（t5b 交接曾按 7=6+1 预估 7 true+2 false，实测为 6 true+3 false；差异项=dsh-session-archive-delete，属同一真实发现谱系：真机 profile 插件集与 PRD §5.2 九插件清单脱节，engine 目录 sha16=3d9ebfe2adb8aa83 为历史安装态）。
- s1 超时（120s 无 logcat entryUrl）+ s4/s5 连带 FAIL：引擎当前未 listening（只读探针 `run-as cat files/engine-current` 指针在位、logcat 无 listening 记录）——环境态，与本次改动无关；s3/s6 PASS。

## 遗留 / 建议

- 真机插件在位结论（6/9）待冷启动构建后复测；数量与清单差异（7 目录 vs PRD 9 插件、dsh-context 不在 PRD 清单）维持 M3 裁决项报用户。
- `dirNameToKey`/`keyToDirName` 已 exported，后续 spec-writer 或审计工具可直接复用同一映射口径。
