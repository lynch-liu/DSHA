# QA-T10 交接：CI 工作流落地（PR 门禁 + 设备作业门控）

- 任务：t13 [qa-t10] QA-T10 CI 工作流落地，attempt `855319f8-6d6d-4624-9b0f-e095a5348879`
- 写域：`repo/.github/workflows/`（新增 ci.yml）+ `repo/qa/engine/src/cli.mjs`（--reporter 最小扩展，引擎域自持）
- 上游依赖：QA-T2（引擎 CLI）、QA-T1（audit-matrix）、QA-T8（host-engine 驱动）、MAINTENANCE.md M5 快车道口径

## 交付物

### 1. `repo/.github/workflows/ci.yml`

**触发**：`pull_request` + `workflow_dispatch`。

**gate job（PR 门禁，M5 快车道，不碰设备，D-QA-7 兼容）**：
1. `audit-matrix.mjs --spec` 全量 8 个用例（孤儿 FR/孤儿用例/断链 + 每用例 schema 校验）——退出码 1 即门禁红（R9/R6）。
2. mock 回归：`qa run --spec example-001.yml --device mock --reporter json`——引擎管线端到端冒烟。
3. host-engine L1 资产用例：`qa run --spec onb-assets-001.yml --device host-engine --reporter json`——只读解包校验，不碰设备。
   - 注释已标注 D-QA-10：当前构建态本用例 s3/s5 预期红（x86_64 ELF 缺陷 + apk-embed-manifest 未再生效），构建修复后自动转绿，如实红不放宽。

**emulator / real 设备作业（单独 job，默认 skip）**：
- `if: github.event_name == 'workflow_dispatch' && vars.QA_DEVICE_JOBS == 'true'`——仅手动 dispatch 且仓库变量 `QA_DEVICE_JOBS=true` 时启用（用户放行后配置 `QA_EMULATOR_SERIAL` / `QA_REAL_SERIAL` 即可开跑，缺省取唯一设备）。
- emulator 集：example/ui-settings/ui-web/entry-native/entry-web/eng-plugins；real 集：onb-first + 同批（device 含 real 者）。
- real 作业注释载 R7 纪律（pm clear 需确认后 params.confirm_pm_clear=true）。

**Runner 标签约定（D-QA-1）**：`runs-on: [self-hosted, windows, adb]`——本机 self-hosted runner 注册时须打齐 self-hosted / windows / adb 三标签；设备作业另需设备可达（USB/WiFi adb）。

**mock 全量回归口径说明**：mock 驱动只评估 mock 状态内键（设备侧断言键不在 mock 域），全量数据面覆盖由 audit-matrix --spec 全量承担——避免设备键误红门禁（工作流内有注释）。

### 2. 引擎最小扩展：`--reporter <json|html|both>`（cli.mjs）

- 默认 both（兼容既有行为，QA-T2 签收口径不变）；`json` 只落 result.json；`html` 只落 report.html；非法值 exit 2（用法错误）。
- 用法文本同步更新。

## 验证证据

| 验证 | 命令 | 结果 |
|---|---|---|
| YAML 语法（PyYAML 解析 + 结构断言） | `python -c "yaml.safe_load(...)"` | YAML-OK；jobs=[gate, emulator, real]；triggers=[pull_request, workflow_dispatch] |
| gate ① audit-matrix 全量 | `node qa/tools/audit-matrix.mjs --spec ×8` | 矩阵审计 0 孤儿/0 失效/0 断链；8/8 schema 通过；exit 0 |
| gate ② mock 回归 | `qa run --spec example-001.yml --device mock --reporter json` | PASS 4/4，exit 0 |
| gate ③ host-engine | `qa run --spec onb-assets-001.yml --device host-engine --reporter json` | s1/s2/s4/s6 PASS；s3/s5 FAIL（**D-QA-10 已知构建态**，如实红）；exit 1 |
| --reporter 三态 | json（无 report.html）/ html（无 result.json）/ 非法值 | json/html 产物隔离正确；非法值 exit 2 用法错误 |
| 设备作业命令 | （未执行——D-QA-7 设备验证挂起） | 命令行与已验证形态同构，serial 经变量注入/缺省自动取唯一设备 |

## 遗留 / 建议

- 本机尚无 self-hosted runner 注册（阶段 5 队长域）：注册时打标签 self-hosted/windows/adb；`QA_DEVICE_JOBS` 变量放行后设备作业才可能跑（D-QA-7 前置）。
- gate ③ 当前红（D-QA-10 构建侧）：要么构建修复后自动转绿，要么队长裁决临时 continue-on-error（会弱化门禁，不推荐）。
- 后续如需「mock 全量回归」字面语义（全用例过 mock、设备键 SKIP），需 mock 驱动扩展 skipped-assertion 语义（报告格式变更，走队长评审）——本版未做。
