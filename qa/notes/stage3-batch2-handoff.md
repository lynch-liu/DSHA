# 阶段 3 批次 2（batch 2）交接（QA-T11，spec-writer）

- 交付：perm/cap 两组 + 补 SHK-1/SHK-3、UPG-3/4/5/6/7/8、DIAG-1，共 **21 条用例**
- 验证：`node tools/audit-matrix.mjs --spec <21 files>` → 21/21 schema 通过；矩阵审计三项 0（矩阵未收录本批 id，登记由队长做，R9）
- 纪律：D-QA-7 纯编写，未碰设备

## id ↔ FR 映射（供队长登记 prd-traceability.json）

| 用例 id | 文件 | FR | 层级/执行面 | 设备 |
|---|---|---|---|---|
| PERM-ZONE-001 | specs/perm/perm-zone-001.yml | FR-PERM-1 | L4/native | emulator+real |
| PERMCOPY-001 | specs/perm/permcopy-001.yml | FR-PERM-2 | L4/native | emulator+real |
| PERMAUTOSTART-001 | specs/perm/permautostart-001.yml | FR-PERM-3 | L4/native | emulator+real |
| PERMDEEP-001 | specs/perm/permdeep-001.yml | FR-PERM-4 | L4/native | emulator+real |
| PERMDEV-001 | specs/perm/permdev-001.yml | FR-PERM-5 | L3/device | emulator+real |
| CAPBRIDGE-001 | specs/cap/capbridge-001.yml | FR-CAP-1 | L2/bridge | 主机（零设备） |
| CAPTOOLS-001 | specs/cap/captools-001.yml | FR-CAP-2 | L2/bridge | 主机（零设备） |
| CAPCARD-001 | specs/cap/capcard-001.yml | FR-CAP-3 | L4/native | emulator+real |
| CAPBG-001 | specs/cap/capbg-001.yml | FR-CAP-4 | L3/device | emulator+real |
| CAPWORKDIR-001 | specs/cap/capworkdir-001.yml | FR-CAP-5 | L3/device | emulator+real |
| CAPVIA-001 | specs/cap/capvia-001.yml | FR-CAP-6 | L3/device | emulator+real |
| CAPACCESS-001 | specs/cap/capaccess-001.yml | FR-CAP-7 | L3/device | emulator+real |
| SHKINSTALL-001 | specs/shk/shkinstall-001.yml | FR-SHK-1 | L4/native | emulator+real |
| SHKADB-001 | specs/shk/shkadb-001.yml | FR-SHK-3 | L5/device | real only |
| UPGROLL-001 | specs/upg/upgroll-001.yml | FR-UPG-3 | L1/engine | 主机（零设备） |
| UPGCOMPAT-001 | specs/upg/upgcompat-001.yml | FR-UPG-4 | L5/device | real only |
| UPGADV-001 | specs/upg/upgadv-001.yml | FR-UPG-5 | L4/native | emulator+real |
| UPGCACHE-001 | specs/upg/upgcache-001.yml | FR-UPG-6 | L1/engine | 主机（零设备） |
| UPGINDEP-001 | specs/upg/upgindep-001.yml | FR-UPG-7 | L1/engine | 主机（零设备） |
| UPGJOURNAL-001 | specs/upg/upgjournal-001.yml | FR-UPG-8 | L1/engine | 主机（零设备） |
| DIAGLOG-001 | specs/diag/diaglog-001.yml | FR-DIAG-1 | L3/device | emulator+real |

## 编写期注记

- CAPACCESS-001：原拟 id CAPA11Y-001 不合 schema 字母段模式（数字段仅允许结尾），改 CAPACCESS-001。
- CAPTOOLS-001 注记 U-9：0.4 构建 android 插件 engines 门禁未复验，执行时如门禁拦工具调用如实 FAIL 报 U-9，不改 expect。
- SHKADB-001 为 FR-SHK-3 首条真机主验证用例（PRD 🟡：自连 ADB 未做真机主验证）。
- UPGROLL-001/UPGADV-001 注记 U-3：回滚实弹触发未验，主机侧状态机可验、按钮目检待用户。
- UPG 组与 D-QA-10 构建态（x86_64 libnode ABI、apk-embed-manifest 未再生效）无编写冲突；UPGSIGN-001（上批）仍待驱动侧批 2 补 fixture（badsha/badsig/minshell）。
- FR-PERM-6（📝 登记项）与 FR-DIAG-4/5/6（缺失/登记项）按 R6 如实不写用例。

## 后续批次（计划见 stage3-plan.md §4）

- 批次 3：auto + compat
- 批次 4：ui + entry + eng（M3 裁决 D-1..D-5 落定后）
