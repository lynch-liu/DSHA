# DSHA CI 测试体系 · 维护迭代标准工作指南（MAINTENANCE.md）

> 定位：本体系**活文档**。功能增加、发现新测试项目、PRD 更新、bug 修复后，按本指南维护迭代，
> 确保「改一个 bug 不修出三个 bug」。看板 `KANBAN.md` 是执行入口，规章 R1–R12 见其 §1。
> **操作细节（每步怎么做、证据清单、常见坑）见配套手册 `RUNBOOK.md`——本表是路由，RUNBOOK 是执行。**

## 1. 场景路由（M1–M7）

| 场景 | 触发 | 标准动作（按序） | 责任人 |
|------|------|------------------|--------|
| **M1 功能新增** | PRD 新增 FR | ① PRD 拆解新 FR → ② 按 FR 组写 spec（`qa/specs/<组>/`，R1 声明式） → ③ `audit-matrix --spec` 校验 → ④ 队长登记矩阵（R9 唯一事实源）→ ⑤ 跑用例落报告 → ⑥ 更新矩阵 last_run | spec-writer → lead |
| **M2 发现新测试项 / bug** | 测试 FAIL 或人工发现 | ① bug 归因（真缺陷 or 用例错）→ ② 真缺陷：先写回归用例（复现步骤入 spec）再修代码（R6 如实 FAIL，不掩盖）→ ③ 用例错：改 spec 并登记 → ④ 修复后重跑该用例+相邻用例 | 发现者 → spec-writer → framework-engineer |
| **M3 PRD 变更** | PRD 版本更新 | ① 影响分析（受影响 FR/用例清单）→ ② 用例增/删/改 → ③ 矩阵同步（R9 登记+§4 决策日志）→ ④ 全量 audit-matrix 转绿 → ⑤ 受影响用例重跑 | spec-writer → lead |
| **M4 用例失效 / 环境变更** | 用例长期 FAIL 或环境退役 | ① 归因（产品变更 or 环境）→ ② 产品变更走 M3；环境变更改 device/params → ③ 无法修复的标 `deprecated` 并登记，不删文件（R10 留痕） | spec-writer → lead |
| **M5 快车道（<10min）** | 每次 PR | ① audit-matrix（孤儿/失效）→ ② 变更用例 `--spec` 校验 → ③ 变更相关用例走 mock/emulator → ④ 报告归档 | CI runner（自动） |
| **M6 报告归档与复盘** | 每次全量跑 | ① 报告入 `reports/`（result.json+report.html+shots）→ ② FAIL 项归因记录 → ③ 矩阵 last_run 更新 | framework-engineer |
| **M7 体系自检** | 每周 / 里程碑 | ① audit-matrix 全绿 → ② 变异抽检 ≥5 用例（故意改坏验证用例能抓到）→ ③ 看板盘点 → ④ 发现体系缺口走 M1/M2 | lead |

## 2. 用例生命周期

```
draft（编写中，schema 未过）
  → active（矩阵已登记，可执行）
  → deprecated（环境/产品变更暂不可用，保留文件+矩阵标注）
  → retired（产品下线，用例归档至 specs/archive/，矩阵移除引用）
```
状态流转只在矩阵 JSON 与 spec `status` 字段双写一致（R9），retired 走 §4 决策日志。

## 3. 防回归门禁（硬规则）

- **R6 如实 FAIL**：任何 FAIL 不得为「让 CI 变绿」而放宽断言；归因走 M2。
- **R10 留痕**：删除用例/矩阵条目必须登记 §4 决策日志。
- **R11 截图取证**：shot 步不判 pass/fail，但报告必须含截图链。
- **R12 真机优先**：L5 真机用例不得长期以模拟器结果顶替。

## 4. 职责矩阵

| 角色 | 写域 | 维护职责 |
|------|------|----------|
| 队长 lead | 矩阵 JSON、KANBAN、MAINTENANCE、CI 配置 | 登记/签收/审计/复盘/体系自检 |
| spec-writer | `qa/specs/`、`qa/notes/` | 用例编写/修订/生命周期标注 |
| framework-engineer | `qa/engine/`、`qa/tools/`、`qa/reports/` | 驱动/引擎/报告/执行 |
| 用户 | PRD、裁决（R7 真机首启等） | PRD 更新触发 M3；重大变更确认 |

## 5. 评审节奏

- **每次 PR**：M5 快车道（矩阵审计+变更用例校验+相关用例跑）。
- **每次 PRD 更新**：M3 全量（影响分析+矩阵同步+受影响重跑）。
- **每周**：M7 体系自检（队长）。
- **里程碑（阶段收口）**：全量 audit-matrix 零孤儿 + 闭环切片双环境跑通 + 报告归档齐备。

## 6. 版本管理

- `KANBAN.md` 头部版本号随体系结构变化升版；规章 R 变更：队长提议 → 用户确认 → 升版。
- 矩阵 `schema_version` 变更必须同步 `tools/spec-schema.json` 与 `audit-matrix.mjs`（QA-T1 域）。
- 报告按时间戳归档，不覆盖历史（M6）。
