# 阶段 3 批次 3（batch 3）交接（QA-T12，spec-writer）

- 交付：auto 组 8 条 + compat 组 3 条，共 **11 条用例**
- 验证：`node tools/audit-matrix.mjs --spec <11 files>` → 11/11 schema 通过；矩阵审计三项 0（矩阵未收录本批 id，登记由队长做，R9）
- 纪律：D-QA-7 纯编写，未碰设备

## id ↔ FR 映射（供队长登记 prd-traceability.json）

| 用例 id | 文件 | FR | 层级/执行面 | 设备 |
|---|---|---|---|---|
| AUTOTRIG-001 | specs/auto/autotrig-001.yml | FR-AUTO-1 | L2/bridge | 主机（零设备） |
| AUTOALARM-001 | specs/auto/autoalarm-001.yml | FR-AUTO-2 | L4/device | emulator+real |
| AUTONOTIFY-001 | specs/auto/autonotify-001.yml | FR-AUTO-3 | L4/device | emulator+real |
| AUTOCHARGE-001 | specs/auto/autocharge-001.yml | FR-AUTO-4 | L5/device | real only |
| AUTOSTEPS-001 | specs/auto/autosteps-001.yml | FR-AUTO-5 | L2/bridge | 主机（零设备） |
| AUTOAGENT-001 | specs/auto/autoagent-001.yml | FR-AUTO-6 | L5/device | real only |
| AUTOMGT-001 | specs/auto/automgt-001.yml | FR-AUTO-7 | L4/native | emulator+real |
| AUTONATIVE-001 | specs/auto/autonative-001.yml | FR-AUTO-8 | L4/native | emulator+real |
| COMPATALIAS-001 | specs/compat/compatalias-001.yml | FR-COMPAT-1 | L4/device | emulator+real |
| COMPATSCAN-001 | specs/compat/compatscan-001.yml | FR-COMPAT-2 | L4/native | emulator+real |
| COMPATGUARD-001 | specs/compat/compatguard-001.yml | FR-COMPAT-3 | L1/engine | 主机（零设备） |

## G-5/G-6 反向缺口处理（本批任务特别注记）

- **G-5 Geofence 触发**：PRD §5.5 FR-AUTO-1 需求文本含「四类触发器：定时/通知/充电/**区域**」——按 PRD 需求文本拆解，AUTOTRIG-001 的 expect.trigger_types 含 geofence（围栏进入/离开事件，TriggerReceiver.kt:31 / TriggerHub.kt:196,412-413）。审计 G-5 指出 FR-AUTO 表枚举只列 TIME/NOTIFICATION/CHARGING——需求文本与表枚举不一致，属 PRD 内部矛盾，已在本交接报 M3，建议下一版 PRD 补登记或统一口径。
- **G-6 手机能力五组开关设置区**（CapabilityStore 接线）+ 磁贴状态刷新：**PRD 无登记**（审计原文：PRD 设置页描述未含该区，同 D-2）→ 按任务口径**不写用例**，走 M3 报用户，随 D-2 设置页分区裁决一并处理。

## 编写期注记

- AUTOCHARGE-001 / AUTOAGENT-001 为 real-only（物理拔插 / LAN 真机口径），执行需用户放行。
- FR-AUTO-4 已真机闭环（FR-AUTO-DEVICE-CLOSED.md），本用例按复验口径写。
- FR-COMPAT-1/2 真机验收已完成（t5/t21），本批用例为 0.4 基线复验口径。

## 后续批次（计划见 stage3-plan.md §4）

- 批次 4：ui + entry + eng（M3 裁决 D-1..D-5 落定后）
