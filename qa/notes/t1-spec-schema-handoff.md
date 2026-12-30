# QA-T1 交接：spec schema + 审计工具骨架（test-architect）

- 完成时间：2026-12-30 21:45 · 写域：`repo/qa/tools/` + `repo/qa/specs/example/`
- 下游：QA-T2（引擎，依赖 schema 冻结）· QA-T3（队长，矩阵字段已对齐）

## 交付物

| 文件 | 说明 |
|---|---|
| `tools/spec-schema.json` | 用例 JSON Schema（draft-07）：layer 枚举 L0–L5；surface 枚举 webview/native/engine/bridge/device；steps 枚举 action/assert/shot，且按 type 必填对应字段（action→params、assert→expect、shot→path）；顶层必填 id/title/layer/surface/fr/steps；additionalProperties=false；fr 引用格式 `FR-[A-Z]+-\d+` |
| `tools/audit-matrix.mjs` | 零依赖 Node 审计工具（ESM）。矩阵审计报三类问题：orphan_fr（FR 无用例）/ orphan_case（用例无 FR 收录）/ broken_ref（双向失效引用）；退出码 0=干净 / 1=有问题（CI 门禁）/ 2=结构错误。另支持 `--spec <file>` 用例 schema 校验（内置 YAML 子集解析器 + JSON Schema 子集校验器，支持 type/enum/required/properties/additionalProperties/items/pattern/minItems/minLength/minProperties/minimum/oneOf/allOf/if-then/const/$ref；不支持的关键字显式报错不静默放过） |
| `specs/example/example-001.yml` | 示例用例（id=EX-SET-001，与矩阵 specs 键对齐，覆盖 FR-UI-3；L4/webview；4 步：action 深链 → assert 七区标题 → assert WebView 非零高度+console 0 错误 → shot 取证），通过 schema 校验 |

## 验证记录（commandsRun）

1. `node repo/qa/tools/audit-matrix.mjs` → 当前骨架结论：**orphan_fr=4**（FR-ONB-1、FR-UI-1、FR-ENTRY-1、FR-ENG-2 均 active 但 cases 为空，属阶段 0 骨架预期状态，阶段 3 补用例）；orphan_case=0；broken_ref=0。exit=1（门禁语义：有问题非干净）。
2. `node repo/qa/tools/audit-matrix.mjs --spec repo/qa/specs/example/example-001.yml` → `[schema 通过] …（id=EX-SET-001，layer=L4，surface=webview，4 步）`。
3. 负向验证（临时文件已删）：坏 layer(L9) → enum 报错；step 缺 expect → 必填报错；未知属性 → additionalProperties 报错；临时矩阵含 EX-GHOST/FR-NOPE-9 失效引用 → broken_ref 精确报出；EX-ORPHAN → orphan_case 报出。

## 冻结口径（供 QA-T2/T3 对齐）

- 用例字段：`id, title, layer, surface, fr[], device[], status, quarantined, tags, owner, timeout, steps[]`；step 字段：`id(sN), type, name, params|expect|path(按 type), timeout`。
- 矩阵 `specs.<id>.fr` ↔ `frs.<fr>.cases` 双向必须一致，audit-matrix 即门禁。
- 用例 YAML 解析走 audit-matrix 内置子集解析器（嵌套 map / 块序列 / 行内数组 / 标量 / 引号 / 注释）；QA-T2 引擎若用完整 YAML 库，语义须与此子集兼容（声明式用例不涉及锚点/多行字符串）。
- schema 关键字子集之外的需求（如 pattern 之外的 format）先报队长扩 schema，勿在用例里绕。
