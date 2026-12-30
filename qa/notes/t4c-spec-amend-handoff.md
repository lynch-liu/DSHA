# QA-T4c 交接：口径修订（permission 口径 + RPC 两段式）

- 完成时间：2026-12-30 22:15 · 写域（互斥）：`repo/qa/specs/ui/ui-settings-001.yml`、`repo/qa/specs/eng/eng-plugins-001.yml`
- 上游：D-QA-6（队长裁决，源自 QA-T5 待裁决三项）+ QA-T5（驱动口径已明）
- 下游：QA-T5b（RPC 两段式驱动侧修复，framework-engineer，依赖本口径定稿）

## ① 修订内容（两文件）

**ui-settings-001.yml（FR-UI-3，L4/native）**
- s3 expect：`permission_summary_present: true` → **`permission_zone_present: true`**（D-QA-6②）。
- 口径入注释：设置 index 页无 `tvPermissionSummary` 节点（原键不可测量）；驱动按「权限区条目在位」测量——uiautomator 只见壳层节点（§6 tap 口径），权限区标题条目 + 区内容条目在位即 PASS。
- s3 name 同步改为「权限区条目在位」。

**eng-plugins-001.yml（FR-ENG-2，L3/device）**
- s4 params：`api: plugins` → **`api: pluginInventory/list`**（两段式，D-QA-6③）；新增 `rpc_envelope: client-request`（POST /api/<service>/<method> + client-request 信封：`{"type":"client-request","rpcId":"...","method":"<svc>/<method>","payload":{}}`）；s4/s5 name 与文件头注释同步标明两段式口径与证据（t65 §7 / T69 §9.3 / S-1 真实流量：单段 POST /api/plugins 必然 404，GET /api/* 回落静态层是设计行为）。
- s2 `plugin_count: 9` 与 9 个具名插件断言**保持不动**（D-QA-6①）：注释标注 spec 按 PRD §5.2 口径不迁就构建物——今日构建清单 `android/build/preinstalled-plugins.json` = 8 预装 + 4 内置，与 PRD 9 插件清单脱节（缺 dsh-agent-teams、dsh-help-me-to-ask，多出 dsh-context）→ 装机 FAIL = 真实发现，走 M2/M3 报用户裁决（更新 PRD 或修构建）。

## ② 全量扫描（requirement ③）

`grep -r 'api:|rpc' repo/qa/specs/**/*.yml`：修订前仅 eng-plugins-001.yml 一处 `api:` 参数（已改）；onb-first-001.yml s4 用 `http_status: 401`（未鉴权探活，无 api 参数，无需改）；其余用例（ui-web-001 / ui-settings-001 / entry-native-001 / entry-web-001 / onb-assets-001）无 api/rpc 参数。**无需队长登记的其它文件改动**。

## ③ 验证记录（commandsRun）

1. `node repo/qa/tools/audit-matrix.mjs --spec repo/qa/specs/ui/ui-settings-001.yml --spec repo/qa/specs/eng/eng-plugins-001.yml` → **2/2 `[schema 通过]`**（UI-SET-001 L4/native 4 步；ENG-PLUG-001 L3/device 6 步），**矩阵审计段全绿：orphan_fr=0 / orphan_case=0 / broken_ref=0，exit=0**（队长已按 D-QA-4/t3/t6 交接笔记完成矩阵登记）。

## ④ 遗留 / 风险

- s3 `permission_zone_present` 与 s4 `rpc_envelope: client-request` 为驱动契约新键（schema expect/params 自由对象，校验通过）；QA-T5b（framework-engineer）按本笔记①实现，键未实现按 R6 如实报驱动缺口。
- plugin_count:9 与构建清单脱节的裁决（更新 PRD 或修构建）仍待用户——用例侧已按 D-QA-6① 固定为 PRD 口径，装机实测 FAIL 时按真实发现上报，不在本任务范围。
