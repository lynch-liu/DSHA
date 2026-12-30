# DSHA CI 测试体系 · 标准工作指南（RUNBOOK.md）

> 定位：MAINTENANCE.md 是**原则路由表**（M1–M7 做什么），本文件是**操作手册**（每一步怎么做、做到什么程度、证据是什么）。两者配套使用。
> 铁律：**任何测试体系变更，先写测试再改产品；任何 FAIL 先归因再动手；任何删除必留痕（R10）。**

---

## §0 总则（所有场景通用）

1. **先定标准，再写代码**：新功能/新测试项的第一产出物是 spec（`qa/specs/<组>/<id>.yml`），不是驱动代码。spec 通过 `tools/validate.mjs --spec`（schema）后才允许写驱动。
2. **单一事实源**：FR↔用例映射只存在于 `matrix/prd-traceability.json`（R9）。矩阵未登记 = 用例不存在。
3. **双写一致**：spec `status` 字段与矩阵条目状态必须一致（active/deprecated/retired），改一边必须改另一边。
4. **证据链**：任何签收/归档必须附证据（报告路径、退出码、截图数），口头结论不算完成。
5. **挂起不消失**：设备验证挂起（D-QA-7）时，编写类工作照常推进，但交付物必须标注「未实跑」，不得以编写完成冒充验证完成。

---

## §1 M1 · 功能新增（PRD 新增 FR）

**触发**：PRD 版本更新出现新 FR，且现有用例未覆盖。

| # | 动作 | 具体做法 | 完成标准 |
|---|------|----------|----------|
| 1 | PRD 拆解 | 按 `prd/_work/fr-matrix.md` 口径：新 FR 编号（FR-ONB-x / FR-UI-x / FR-ENTRY-x / FR-ENG-x），确认与现有 FR 无重叠 | fr-matrix 新增一行 |
| 2 | 定层级 | 按 L1（资产/数据）/L2（web 逻辑）/L3（原生逻辑）/L4（端到端）/L5（真机）归类；L2/L3 优先复用既有框架，禁重复造轮子 | 层级结论记录在 spec 头部 |
| 3 | 写 spec | `qa/specs/<组>/<id>.yml`：R1 声明式（params/setup/actions/assertions）、每个 step 必有 step_id、shot 步标注截图、params 默认值即报告默认环境 | `validate.mjs --spec` 通过 |
| 4 | 登记矩阵 | 队长在 `matrix/prd-traceability.json` 加 frs[] 条目（fr_id/spec_id），**只增不改** | audit-matrix exit 0 |
| 5 | 补驱动 | framework-engineer 按 spec 声明扩展驱动（新 action/新断言键）；驱动缺实现时 spec 保持声明态并登记缺口 | 用例可执行（非空跑） |
| 6 | 首跑验证 | mock → emulator → real 按层级推进；设备挂起期只跑 mock/主机侧，L5 标注未实跑 | 报告落 `reports/` |
| 7 | 签收 | 队长按 §5 签收流程核证据 | 看板更新 |

**红线**：不允许「先写驱动后补 spec」；不允许新 FR 无矩阵条目直接进 CI。

---

## §2 M2 · 发现新测试项 / bug（防「修一个出三个」的核心流程）

**触发**：测试 FAIL、人工发现疑似缺陷、或复盘发现覆盖缺口。

### 2.1 归因（第一步，不可跳过）

| 归因分支 | 判据 | 动作 |
|----------|------|------|
| 真缺陷（产品 bug） | 断言符合 PRD/真实行为，与实现不符 | **先写回归用例**（复现步骤原样入 spec actions），再修代码 |
| 用例错 | spec 与 PRD/真实口径不一致（如字段名、映射规则） | 改 spec + 登记矩阵；**不改断言迁就实现** |
| 环境错 | 设备未装/驱动缺实现/环境退役 | 修环境或标 deprecated，不算产品缺陷 |

### 2.2 真缺陷修复流程（防回归三件套）

1. **回归用例先行**：FAIL 复现步骤逐条转为 spec step（含触发条件、期望 vs 实际），用例先 FAIL（红）再修。
2. **相邻用例重跑**：修完不只跑本用例——按矩阵查同 FR、同组、同驱动（device/params 相同）的用例全量重跑，FAIL 扩散即修复引入新 bug。
3. **变异抽检**（M7）：每周对 ≥5 个 active 用例故意改坏断言，确认用例能抓到（用例有效性验证）。

### 2.3 用例错修订流程

1. 队长裁决口径（参考真实代码/PRD 原文，不凭印象），记入 KANBAN §4 决策日志。
2. spec-writer 改 spec（声明式内容），framework-engineer 同步驱动映射（如键名映射规则）。
3. 重跑该用例 + audit-matrix 复绿。
4. 若口径变化源于 PRD 本身 → 转 M3。

---

## §3 M3 · PRD 变更（迭代主通道）

**触发**：PRD 版本更新（新增/修改/下线 FR 或功能）。

| # | 动作 | 具体做法 | 完成标准 |
|---|------|----------|----------|
| 1 | 影响分析 | 对照 fr-matrix 列出：受影响 FR、对应 spec、对应矩阵条目、需重跑用例清单 | 影响清单文档化（notes/） |
| 2 | 用例增删改 | 新增走 M1；下线 FR 的用例走 retired（归档 specs/archive/ + 矩阵移除引用 + 决策日志）；改口径走 M2.3 | 状态双写一致 |
| 3 | 口径裁决 | PRD 与实现/构建不一致时（如插件数 9 vs 构建 8+4），队长裁决并报用户，**spec 保持 PRD 口径**，装机 FAIL 走真实发现上报 | 决策日志记录 |
| 4 | 矩阵同步 | 队长登记（R9 唯一写入权），audit-matrix 全量 exit 0（孤儿/失效/断链三项为零） | 零孤儿 |
| 5 | 重跑 | 受影响用例按层级重跑；全量跑不可行时至少跑同 FR + 同驱动组 | 报告归档 |
| 6 | 复盘 | 更新 MAINTENANCE.md（若流程本身有缺口）；看板升版 | 版本号更新 |

---

## §4 M4 · 用例失效 / 环境退役

- 长期 FAIL 且归因=环境退役（如设备退役、驱动废弃）→ 标 `deprecated`（spec status + 矩阵双写），保留文件不删（R10）。
- 环境恢复后复活：改回 active + 重跑验证。
- 用例下线（产品功能移除）→ retired：归档至 `specs/archive/`，矩阵移除引用，决策日志登记。

---

## §5 评审与签收流程（所有交付物通用）

```
交付 → 证据核验 → 队长签收 → 看板更新 → 归档
```

**证据核验清单**（队长签收必查）：
- [ ] 交付物落盘且路径正确
- [ ] 执行证据：报告 result.json + report.html + 截图（shot 步截图数 > 0，R11）
- [ ] 退出码如实（PASS=0 / FAIL=1，不掩盖）
- [ ] 失败项有归因（真缺陷/用例错/环境错），不悬空
- [ ] 矩阵/双写一致（audit-matrix exit 0）
- [ ] 决策类变更有 KANBAN §4 日志（R10）

**签收格式**（看板）：任务卡状态列写「已签收（队长）+ 一句话证据摘要」，不写「已完成」了事。

---

## §6 常见坑与对策（真实教训库）

| 坑 | 现象 | 对策 |
|----|------|------|
| run-as glob 不展开 | run-as shell 的 `ls /data/local/0/*.zip` 返回假 0 | 用具体文件名或 find；路径解析按已知布局（如 `files/engine-current` 指针） |
| adb devices \r 解析 | 设备行尾 \r 破坏正则锚点 | 按行解析后 trim |
| 插件目录键映射 | 目录名连字符 vs spec 下划线口径不一致（dsh-skin-market→plugin_dsh_skin_market_present） | 统一映射规则：去 @scope 前缀 + 连字符转下划线 + `plugin_` 前缀 + `_present` 后缀；spec 注释写明规则 |
| env 缺变量 | engine 启动即崩（缺 QA_ECOSYSTEM_ROOT 等） | params 缺省值即报告默认环境；启动前 env 自检 |
| 驱动缺实现空跑 | 用例"跑过"但断言键全空 | 首跑必须核 assertions 非空；空跑=未完成 |
| 设备挂起期冒充验证 | 编写完成当验证完成 | 交付标注「未实跑（D-QA-7）」；只读诊断可作编写期证据 |
| 矩阵误覆盖 | 队长登记时整段重写丢失决策日志 | 决策日志只增不改；登记用追加式编辑 |
| CI runs-on 标签大小写 | 作业 queued 卡死 20+ 分钟，runner 在线 busy=False | GitHub 内置标签大写：`[self-hosted, Windows, X64, adb]`（runner 实际标签 self-hosted/Windows/X64/adb），小写 windows 永不匹配 |
| runner 会话冲突 | 重复启动报 "A session for this runner already exists" | 30s 自动重试自愈；仍冲突则杀旧进程（Get-Process Runner.Listener）后重启 run.cmd |
| 仓库变量 404 | PUT /actions/variables/{name} 404 | 创建须 POST 集合端点（body name+value→201）；PUT 是更新端点，变量不存在即 404 |
| runner 代理环境 | git push Connection reset | git 需 `-c http.proxy=http://127.0.0.1:15715`（系统代理）；runner 进程勿继承代理 env（NO_PROXY='*' 启动） |

---

## §6.1 CI runner 运维速查（QA-T10/QA-T18c 实测）

- **注册**：`config.cmd` 交互式打标签 `self-hosted,Windows,X64,adb`（内置标签大写）；runner 装 `C:\actions-runner`，分离进程 `cmd /c run.cmd` 运行（新版无 svc.cmd，服务模式未装）。
- **放行设备作业**：仓库变量 `QA_DEVICE_JOBS=true` + `QA_EMULATOR_SERIAL=emulator-5554` + `QA_REAL_SERIAL=<usb-serial>`（创建走 POST 集合端点）。
- **触发**：push 自动跑 gate；手动 `POST /repos/{owner}/{repo}/actions/workflows/ci.yml/dispatches {"ref":"main"}`（PAT header）。
- **观察**：`GET /actions/runs/{id}/jobs` 看派发；runner 日志 `C:\actions-runner\_diag\Runner_*.log`（"Listening for Jobs" 后无新行=未派发，先查标签大小写，再查 GitHub 状态页事故）。
- **GitHub 侧事故**：作业全员 queued（含托管作业）时查 `https://www.githubstatus.com/api/v2/incidents/unresolved.json`——Actions degraded_performance 时本侧无解，等事故解除（实测 2026-12-31 事故 7tc25rmr251l「Run start delays for Actions runners」即此情形）。
- **首跑口径**：gate 作业=audit-matrix（全量动态发现）+ mock 回归 + host-engine L1；设备作业=emulator/real 集；host-engine L1 在构建修复前如实红（D-QA-10），不放宽。

---

## §7 迭代节奏与度量

| 节奏 | 内容 | 责任人 |
|------|------|--------|
| 每次 PR | M5：audit-matrix + 变更用例校验 + 相关用例 mock/emulator 跑 | CI 自动 |
| 每次 PRD 更新 | M3 全量：影响分析 + 矩阵同步 + 受影响重跑 | spec-writer + lead |
| 每周 | M7：audit-matrix 全绿 + 变异抽检 ≥5 + 看板盘点 | lead |
| 里程碑 | 全量双环境跑通 + 报告归档齐备 + 复盘 | lead |

**体系健康度指标**（每周看板附注）：
- 矩阵孤儿率 = 0（audit-matrix 硬门）
- active 用例 last_run 覆盖率（本周有报告的占比）
- 变异抽检通过率（应 100%）
- 挂起项清单（设备验证类，D-QA-7 解除后清零）

---

## §8 版本与变更

- 本指南与 MAINTENANCE.md、KANBAN.md 头部版本号随体系结构变化同步升版。
- 指南自身的修订走队长提议 → 用户确认 → 升版（与 R 规章同节奏）。
- 修订记录追加至 KANBAN §4 决策日志。
