# QA-T19 矩阵口径修复交接（孤儿条目 + device 字段漂移 · test-architect）

- 任务：t22 [qa-t22]，attempt 07eb3502-ff62-4c9c-8dfd-a62bb1d3ac23
- 日期：2026-12-30 23:50
- 前置：r12-audit 匹配器已由队长修复（spec 文件按 id 缩写形容匹配）

## 一、完成内容

### 1. 15 条 spec 补 device 字段（口径以矩阵为准）

| 用例 | spec device | 矩阵口径 | 一致 |
|---|---|---|---|
| ONB-ASSETS-001 | [emulator, real] | [emulator, real] | ✓ |
| UPGSIGN-001 | [host-engine] | [host-engine] | ✓ |
| CAPBRIDGE-001 | [host-engine] | [host-engine] | ✓ |
| CAPTOOLS-001 | [host-engine] | [host-engine] | ✓ |
| UPGROLL-001 | [emulator, real] | [emulator, real] | ✓ |
| UPGCACHE-001 | [emulator, real] | [emulator, real] | ✓ |
| UPGINDEP-001 | [emulator, real] | [emulator, real] | ✓ |
| UPGJOURNAL-001 | [emulator, real] | [emulator, real] | ✓ |
| AUTOTRIG-001 | [host-engine] | [host-engine] | ✓ |
| AUTOSTEPS-001 | [host-engine] | [host-engine] | ✓ |
| COMPATGUARD-001 | **[emulator, real]**（spec 侧口径修正） | [host-engine] | **≠（有意分歧，见 §三）** |
| UI-LANG-001 | [host-engine] | [host-engine] | ✓ |
| ENG-RUNTIME-001 | [host-engine] | [host-engine] | ✓ |
| ENG-OTA-001 | [host-engine] | [host-engine] | ✓ |
| ENG-PTY-001 | [host-engine] | [host-engine] | ✓ |

插入位置统一：`fr:` 块后、`status:` 前（与既有 50 条带 device 字段用例同格式）。

### 2. spec-schema.json device 枚举扩展（必要伴随修复）

补 device 字段后 CI gate ①（audit-matrix --spec 全量 schema 校验）立即暴露 schema 缺口：
`spec-schema.json` device items enum 原为 `["emulator","real"]`，不含 `host-engine`——
9 条矩阵口径为 host-engine 的用例（UPGSIGN/CAPBRIDGE/CAPTOOLS/AUTOTRIG/AUTOSTEPS/UI-LANG/ENG-RUNTIME/ENG-OTA/ENG-PTY）
schema 校验必红。已扩展为 `["emulator","real","host-engine","mock"]`（与
`engine/src/drivers/registry.mjs` AVAILABLE_DEVICES 同口径），description 同步更新。
此为 t1 产物的口径补齐，不改任何校验语义。

### 3. 验证结果

| 验证 | 命令 | 结果 |
|---|---|---|
| R12 审计（修复前基线） | `node tools/r12-audit.mjs --run-id t22-baseline` | 顶替 0 · **漂移 15**（全部「spec 未声明 device」） |
| R12 审计（修复后） | `node tools/r12-audit.mjs --run-id t22-final` | 顶替 0 · **漂移 1**（仅 COMPATGUARD-001 有意分歧） |
| 矩阵审计 | `node tools/audit-matrix.mjs` | orphan_fr=0 / orphan_case=0 / broken_ref=0 · **exit 0** |
| 全量 schema 校验 | `node tools/audit-matrix.mjs --spec <48 个 yml>` | **48/48 schema 通过** · exit 0 |
| mock 回归（保险） | `cli.mjs run --spec example-001.yml --device mock` | 4/4 PASS · exit 0（reports/t22-mock-regression/） |

## 二、compatguard-001 spec 侧口径修正（任务卡 ②）

- 词面为 WebView 请求面（host-engine 驱动不可跑，QA-T14 基线红实证）
- spec device 补为 `["emulator","real"]`，注释标注 D-QA-12 口径修正依据
- 矩阵侧保持 `["host-engine"]`（R9 不动矩阵）——**由此产生 1 条有意口径分歧**，见 §三

## 三、待队长动作（R9 矩阵域，本任务不触碰）

1. **矩阵同步（1 字段）**：`prd-traceability.json` COMPATGUARD-001.device
   `["host-engine"]` → `["emulator","real"]`，按 R9 登记 KANBAN §4 决策日志。
   同步后 r12-audit 即为 顶替 0 · 漂移 0（任务卡 ③ 的最终态）。
   注：矩阵 title 现为「L1/engine 零设备」、surface=engine——若同步 device，
   title/surface 口径建议一并复核（词面已确认为 WebView 请求面）。
2. **r12-audit 退出码缺陷（建议修）**：成功路径从不 `process.exit()`——
   有 findings/drift 时进程仍 exit 0（仅结构错误 exit 2），「exit 0」验收项实际为空转；
   真实信号是控制台 ✓/✗ 标记。建议 main() 末尾 `process.exit(findings.length || drift.length ? 1 : 0)`。

## 四、变更文件

- repo/qa/specs/：15 个 yml（device 字段插入，见 §一.1）
- repo/qa/tools/spec-schema.json（device enum 扩展）
- repo/qa/reports/mutation/t22-baseline/、t22-final/（审计产物）
- repo/qa/reports/t22-mock-regression/（mock 回归产物）
- 本交接文档
