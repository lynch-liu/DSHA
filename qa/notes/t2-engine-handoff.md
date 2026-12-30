# QA-T2 交接：执行引擎 + 报告器（framework-engineer）

- 完成时间：2026-12-30 21:50 · 写域：`repo/qa/engine/`（产物落 `repo/qa/reports/<run-id>/`，README 定义归档位）
- 依赖：QA-T1（spec schema 已冻结，引擎按冻结口径解析/校验，未改动 schema 与解析语义）
- 下游：QA-T3（无需对接，引擎不写矩阵）· 阶段 1（新驱动按 engine/README.md 接口接入）

## 交付物（repo/qa/engine/）

| 文件 | 说明 |
|---|---|
| `bin/qa.mjs` + `package.json` | CLI 入口（`qa run`），bin 字段可链接为 `qa` |
| `src/cli.mjs` | 编排：加载用例 → 按 `--device` 派发 → 逐步执行 → 汇总 → 写产物 → 退出码 |
| `src/yaml.mjs` / `src/schema.mjs` | YAML 子集解析器 + JSON Schema 子集校验器（自包含版，语义与 `tools/audit-matrix.mjs` 内置实现一致；QA-T1 冻结口径：声明式用例不涉及锚点/多行字符串） |
| `src/spec.mjs` | 用例加载 + schema 校验（失败=结构错误退出码 2，R1 拒绝执行非法用例）+ 步骤超时解析 |
| `src/drivers/mock.mjs` | mock 驱动：模拟设备状态机（deep_link→Activity；settings 深链→七区+WebView 非零高度+console 0 错误，对齐 PRD FR-UI-3/§6）+ 断言求值 + 故障注入 |
| `src/drivers/registry.mjs` | 驱动注册表（阶段 0 仅 mock；emulator/real 显式报「未实现」） |
| `src/png.mjs` | 零依赖占位截图 PNG 编码器（CRC32+deflate；320×480 非黑隔带图） |
| `src/report/json.mjs` / `html.mjs` | result.json（用例×步骤×断言明细）+ report.html（步骤回放：断言表 expect/actual/判定 + 截图引用，R3 明示「非判定」） |
| `README.md` | 用法/选项/退出码/结构/mock 口径/阶段 1 驱动接口 |

## 验证记录（commandsRun，均在本机 Node v24 实跑）

1. `node repo/qa/engine/bin/qa.mjs run --spec repo/qa/specs/example/example-001.yml --device mock` → **全绿 exit 0**：4/4 步 PASS（s2 3/3 断言、s3 2/2 断言），截图 1，产物 `reports/20261230-214953-fj1be4/`（result.json + report.html + shots/example-001-s4.png）。
2. 同命令加 `--mock-fail s3` → **exit 1**（存在 FAIL）；`--mock-skip s1..s4` → **exit 0**（纯 SKIP 不算失败，R6）。
3. 结构错误 exit 2：用例不存在 / 未知设备 `--device real` / 缺 `--spec` / 非法用例（临时负向样例 layer=L9 + assert 缺 expect → 精确报 enum 与必填错误后删除）。
4. PNG 完整性：签名 `\x89PNG\r\n\x1a\n` ✓；IHDR 320×480 colorType 6 ✓；IDAT inflate 后字节数 = 480×(1+320×4) ✓。
5. report.html 结构：标题/用例/步骤/断言键/截图引用/R3 声明/退出码均在（UTF-8 校验）。
6. 回归：`node repo/qa/tools/audit-matrix.mjs --spec repo/qa/specs/example/example-001.yml` → `[schema 通过]`（引擎未改动 tools/ 与矩阵，矩阵审计结论不变：orphan_fr=4/orphan_case=0/broken_ref=0）。

## 冻结口径（供阶段 1 与后续代理对齐）

- 退出码：0 全绿或纯 SKIP · 1 FAIL · 2 用法/结构（含用例 schema 失败）。CI 门禁按此接。
- 断言键约定（mock 驱动）：严格相等 + `_min/_max/_gt/_lt/_gte/_lte/_contains/_in/_regex/_starts_with/_ends_with/_truthy/_non_zero/_present`；键查找=精确递归→扁平路径（`webview_height_px`→`webview.height_px`）；mock 状态无该键=断言失败如实报（R6）。
- 字符串 expect 在 mock 态无法机检 → 断言失败并提示改结构化 expect（R3）。
- `quarantined: true` 用例：步骤全 SKIP（隔离中，R8），不静默删除。
- 驱动接口与接入方式见 `engine/README.md`「阶段 1 接口」；新驱动零改动引擎/报告器。
- 产物目录默认 `repo/qa/reports/<run-id>/`（result.json + report.html + shots/），`--out` 可覆盖。
