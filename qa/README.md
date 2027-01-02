# repo/qa — DSHA 测试体系（已冻结过渡）

> **冻结说明（2027-01-01）**：本目录下的 YAML 声明式测试体系**已冻结，不再新增 `.yml` 用例或扩展自定义驱动断言键**。
> 新的 Android 行业标准测试金字塔（L0 编译/Lint → L1 JUnit/Node 单测 → L2 APK 校验 → L3 Espresso/UI Automator → L4 8–10 条核心真机旅程）及分批退役方案，请见 [`../docs/QA-STANDARD.md`](../docs/QA-STANDARD.md)。

声明式用例 + 通用执行引擎 + 分层金字塔：L0 静态（CI ubuntu）→ L1 引擎行为（主机 Node）→ L2 桥契约（主机 JVM）→ L3 壳仪器（模拟器 API35）→ L4 UI E2E（CDP + uiautomator，每步截图）→ L5 真机专项（OnePlus 7T Pro）。

## 目录

- `specs/` — 用例数据（YAML，声明式，新增用例零代码）
- `engine/` — 执行引擎（Node CLI `qa run`，按 layer+surface 派发驱动）
- `tools/` — schema（`spec-schema.json`）与审计工具（`audit-matrix.mjs`）
- `matrix/` — `prd-traceability.json`：FR↔用例追溯矩阵（唯一事实源）
- `reports/` — 运行产物归档（`<run-id>/` = result.json + report.html + shots/）
- `notes/` — 交接笔记与 backlog（维护指南 M2 的入口）

## 管理

- 看板：`KANBAN.md`（所有代理开工必读；R1–R12 规章）
- 维护指南：`MAINTENANCE.md`（阶段 5 落仓；M1–M7 场景路由）
