# 阶段 3 首批（batch 1）交接（QA-T9，spec-writer）

- 交付：`notes/stage3-plan.md`（分组计划）+ 首批 3 组 spec（shk/upg/diag，共 6 用例）
- 验证：`node tools/audit-matrix.mjs --spec <6 files>` → 6/6 schema 通过；矩阵审计三项 0（矩阵未收录本批 id，登记由队长做，R9）
- 纪律：D-QA-7 纯编写，未碰设备；真机/模拟器执行挂起待用户放行

## id ↔ FR 映射（供队长登记 prd-traceability.json）

| 用例 id | 文件 | FR | 层级/执行面 | 设备 |
|---|---|---|---|---|
| SHK-GUIDE-001 | specs/shk/shk-guide-001.yml | FR-SHK-2 | L4/native | emulator+real |
| SHK-CARD-001 | specs/shk/shk-card-001.yml | FR-SHK-4 | L4/native | emulator+real |
| UPGSIGN-001 | specs/upg/upgsign-001.yml | FR-UPG-2 | L1/engine | 主机（零设备） |
| UPGCHECK-001 | specs/upg/upgcheck-001.yml | FR-UPG-1 | L5/device | real only |
| DIAGDOCTOR-001 | specs/diag/diagdoctor-001.yml | FR-DIAG-2 | L4/native | emulator+real |
| DIAGMGMT-001 | specs/diag/diagmgmt-001.yml | FR-DIAG-3 | L4/native | emulator+real |

## 待登记说明

- 6 用例均不在矩阵 specs 键下（audit orphan_case 口径未计入 --spec 传入文件），请队长按上表登记并补 last_run 基线。
- UPGCHECK-001 为 L5 real-only：执行需 D-QA-7 放行 + R7 口径（pm clear 类操作需 confirm_pm_clear）。
- UPGSIGN-001 依赖主机 fixture（fixtures/engine-latest-badsha.json / engine-latest-badsig.json）——fixture 由驱动侧批次 2 补齐前，该用例仅 schema 就绪。

## 后续批次（计划见 stage3-plan.md §4）

- 批次 2：perm + cap + 补 SHK-1/SHK-3、UPG-3/4/5/6/7/8、DIAG-1
- 批次 3：auto + compat
- 批次 4：ui + entry + eng（M3 裁决 D-1/D-2/D-3/D-4/D-5 落定后）
