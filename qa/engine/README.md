# repo/qa/engine — 执行引擎（QA-T2）

Node CLI `qa run`：加载声明式用例（YAML 子集，按 QA-T1 冻结的 `tools/spec-schema.json` 校验）→ 按 `--device` 派发驱动 → 逐步执行 action/assert/shot → 产出 `result.json` + `report.html` + `shots/*.png`。

零依赖（仅 Node 内置模块，Node ≥ 18）。

## 用法

```powershell
# 端到端跑通（示例用例，mock 设备）
node repo/qa/engine/bin/qa.mjs run --spec repo/qa/specs/example/example-001.yml --device mock

# 产物默认落在 repo/qa/reports/<run-id>/（可用 --out 覆盖）
#   result.json   用例 × 步骤 × 断言明细（key/expect/actual/ok/detail）
#   report.html   步骤回放（断言表 + 截图引用，file:// 直接打开）
#   shots/*.png   截图（mock 驱动为确定性占位图：320×480 非黑）
```

### 选项

| 选项 | 说明 |
|---|---|
| `--spec <path>` | 用例 YAML，可重复（多用例一次跑） |
| `--device <name>` | 驱动名，默认 `mock`；`emulator` = 模拟器 adb 驱动（QA-T4）；`real` = 真机驱动 OnePlus 7T Pro（QA-T6，复用 emulator 基座 + L5 专项）；其余驱动显式报错，不静默 |
| `--serial <serial>` | emulator/real 驱动设备 serial（emulator 缺省取唯一 `emulator-*`；real 缺省取唯一非模拟器 device；多台时须显式传） |
| `--out <dir>` | 产物目录，默认 `repo/qa/reports/<run-id>` |
| `--run-id <id>` | 运行 ID，默认 `<时间戳>-<随机>` |
| `--schema <path>` | JSON Schema，默认 `repo/qa/tools/spec-schema.json` |
| `--mock-fail <sN>` | mock 故障注入：该步强制 FAIL（演练退出码语义，可重复） |
| `--mock-skip <sN>` | mock 故障注入：该步 SKIP（模拟设备忙，R6，可重复） |

### 退出码（CI 门禁口径）

| 码 | 语义 |
|---|---|
| 0 | 全绿；**纯 SKIP 不算失败**（R6：设备忙 = SKIP 不是 FAIL） |
| 1 | 存在 FAIL（用例 schema 校验失败不在此列，见下） |
| 2 | 用法/结构错误：未知参数、缺 `--spec`、用例读取/解析失败、**用例未通过 schema 校验**（R1：用例是数据，引擎拒绝执行非法用例）、未知设备/驱动 |

## 结构

```
bin/qa.mjs            CLI 入口
src/cli.mjs           编排：加载 → 派发 → 执行 → 汇总 → 产物
src/yaml.mjs          YAML 子集解析器（语义与 tools/audit-matrix.mjs 一致，QA-T1 冻结口径）
src/schema.mjs        JSON Schema 子集校验器（同口径；不支持的关键字显式报错）
src/spec.mjs          用例加载 + schema 校验 + 步骤超时解析
src/png.mjs           占位截图 PNG 编码器（零依赖，CRC32 + deflate）
src/drivers/mock.mjs  mock 设备驱动：模拟状态机 + 断言求值 + 故障注入
src/drivers/emulator.mjs  emulator 设备驱动（QA-T4）：adb + uiautomator + CDP + run-as
src/drivers/real.mjs  real 设备驱动（QA-T6）：复用 emulator 基座 + L5 首启专项（R7 pm clear 门控）
src/drivers/registry.mjs  驱动注册表
src/report/json.mjs   result.json 报告器
src/report/html.mjs   report.html 报告器（步骤回放）
```

## mock 驱动口径

- **状态机**：action 推进模拟设备状态（`deep_link` → 前台 Activity；`settings` 深链 → 七区标题在位 + WebView 非零高度 + console 0 错误，与 PRD FR-UI-3 / §6 像素面验收对齐）。
- **断言求值**（R3：判定走机器可检断言）：对象 expect 的每个键按约定求值——严格相等 / `_min` `_max` `_gt` `_lt` `_gte` `_lte` / `_contains` `_in` `_regex` `_starts_with` `_ends_with` `_truthy` `_non_zero` `_present`；键值先精确递归查找，再按扁平路径解析（`webview_height_px` → `webview.height_px`）。mock 状态中不存在的键 → 断言失败并如实报「mock 状态无该键」（R6）。字符串 expect 无法机检 → 断言失败并提示改结构化 expect。
- **截图**：确定性占位图（非黑，满足 §6「截屏非黑」口径）；R3 —— 截图仅供人审，report.html 明示「不是判定依据」。
- **隔离**：`quarantined: true` 的用例步骤全部 SKIP（reason=隔离中 R8），不静默删除。
- **故障注入**（`--mock-fail/--mock-skip`）只属于 mock 演练钩子，不属于用例数据（R1）。

## 阶段 1 接口（供后续驱动对齐）

驱动由 `src/drivers/registry.mjs` 的 `BUILDERS` 注册，实现接口：

```js
{
  name, state,
  isSkipped(stepId) → reason | null,
  isFailed(stepId)  → reason | null,
  applyAction(params) → { ok, applied, error? },        // action
  evaluateAssert(expect) → [{ key, expect, actual, ok, detail }],  // assert
  captureShot(stepPath, runDir) → { path, abs, bytes }, // shot
}
```

emulator（API35）/ real（OnePlus 7T Pro）等驱动按 layer+surface 派发时实现同一接口即可接入，引擎与报告器零改动。
