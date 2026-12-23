# D-8 决策登记：项目/App 命名统一为 DSHA + 三条目标复核（Shizuku/无障碍/后台定时唤醒）

| 项 | 内容 |
|---|---|
| 决策编号 | **D-8**（顺延 D-3…D-7；见 PRD §4.6 决策登记表、M1-readiness §6） |
| 状态 | **✅ 已拍板（2026-12-23 19:53，用户）**：项目名与 App 名统一为 **DSHA**；「dsh-mobile」「DSH Mobile」作为项目名弃用；三条目标复核登记为需求项（见 §3） |
| 决定的问题 | ① 产品叫什么（品牌名）；② 成品 APK 的目标能力边界是否扩充（Shizuku+无障碍手机操作、后台定时唤醒） |
| 编写 | docs4（文档/QA）· 2026-12-23 · 按用户 2026-12-23 19:53 三条指示落档 |
| 证据状态 | 命名决策为**用户直接指示**（记录原话）；三条目标复核为**需求登记**，Shizuku 集成方式、无障碍服务形态**无技术方案**（留 M1+ 规划，本登记不代拍）；后台唤醒依赖 S-5 保活实测（OnePlus OxygenOS 纳入实测范围），**尚无实测结论** |
| 边界 | 只写文档，不动代码与证据历史；历史证据文件（`spike/evidence/*`、`BOARD-SYNC`、`js/patches` 的 From 行等）**不改写**，仅在需要处注明口径 |

> **状态变更记录（2026-12-23，docs4 登记）**：用户已拍板（见 §1、§3）。本文件为决策登记，不含决策前论证（决策由用户直接给出，无需简报轮次）。

---

## 1. 命名决策（用户原话）

> 用户 2026-12-23 19:53 指示（原话要点）：**「这个项目叫DSHA，APP名称以后也叫DSHA……dsh-mobile这个名字以后不用了」**。项目名与 App 名统一为 **DSHA**（DeepSeek Harness Android 缩写）；「dsh-mobile」「DSH Mobile」作为项目名弃用（本产品不支持 iOS/其他系统）。

**落地口径**：

- 工作区目录（`C:\LOCAL\DSHA`）与 gitcode 仓名已是 DSHA；本次只统一**文档内**的项目名引用。
- 当前面向文档（PRD / ARCHITECTURE / SECURITY / NOTICE / README / environment-requirements / M1-readiness / plan 等）中的项目名引用统一为 **DSHA**。
- **历史证据不改写**：`spike/evidence/*`（含 `BOARD-SYNC`、`BOARD-CHECK`、`AUDIT-refs`）、`js/patches/*.patch` 的 `From: DSH-Mobile port bot` 行等历史记录保持原样，只在需要处注明「当时项目名口径为 dsh-mobile」。
- **关键区分（不改名）**：`dsh-mobile` 同时是**引擎 profile 名**——profile `dsh-mobile`、bundle `@deepseek-ai/dsh-mobile`、`files/bundles/dsh-mobile/`、`files/dsh-home/profiles/dsh-mobile/`（T101-PREP 草案）。这是**技术标识符**，不是项目名；随项目名统一改名会破坏 profile 解析（`--profile dsh-mobile`、bundle 解析链），**保持原样**。文档里写「DSHA 项目的 profile `dsh-mobile`」即可。
- **App 包名建议**：`com.dsha.app`（提请 M1 壳层开工时定；本登记不代拍最终值）。

## 2. 目标复核（用户原话要点）

> 用户 2026-12-23 19:53 指示（原话要点）：成品 APK 装到手机后**「像在电脑上使用 dsh 桌面端一样」**——可安装插件和皮肤；可**利用 Shizuku 及无障碍授权后进行手机操作**；**最好支持后台运行，让定时任务能唤醒 app 照常跑**。

三条按性质登记（见 §3 登记表与 §4 落点）：

1. **插件与皮肤可安装** —— 属既有 FR 范围（FR-ENG 插件体系、PRD §2 产品目标「像桌面端一样」），无需新增风险项，登记确认口径。
2. **Shizuku + 无障碍授权后进行手机操作** —— **新增能力项**：桌面端 cua/computer-use 的安卓等价物。需登记为需求项并规划 spike/里程碑落点；集成方式（Shizuku 集成路径、无障碍服务形态）**留 M1+ 规划**，本登记不代拍技术方案。
3. **后台运行、定时任务唤醒 app 照常跑** —— 对应 **S-5 保活**实测范围；**OnePlus OxygenOS 保活策略纳入实测范围**（与 D-4 覆盖收缩后的 ROM 矩阵口径一致，其余 ROM 保活仍待真机）。

## 3. 登记表（三条目标复核）

| # | 目标复核条目 | 性质 | 需求登记 | spike/里程碑落点 | 实测状态 | 备注 |
|---|---|---|---|---|---|---|
| 1 | 插件与皮肤可安装（像桌面端一样） | 既有 FR 范围确认 | PRD §2 产品目标 + FR-ENG 插件体系 | M1+（FR-ENG 已排） | 未实测（插件体系 FR 已登记） | 确认口径，不新增风险项 |
| 2 | **Shizuku + 无障碍授权后进行手机操作**（桌面 cua 的安卓等价能力） | **新增能力项** | PRD §2 目标节 + FR 表新增条目（FR-CAP 扩展） | **需规划 spike（新增）+ M1+ 里程碑** | 未规划、未实测 | 集成方式（Shizuku 集成、无障碍服务形态）留 M1+ 规划；依赖真机 |
| 3 | 后台运行、定时任务唤醒 app 照常跑 | S-5 保活扩展 | PRD §2 目标节 + S-5 手册范围扩展 | S-5（既有 spike）+ M1+ | **未实测**；OnePlus OxygenOS 保活策略**纳入实测范围** | 与 D-4 ROM 矩阵口径一致；其余 ROM 保活待真机 |

## 4. 落点与影响面

- **PRD**：§2 产品目标登记三条；§4.6 决策登记表加 D-8 行；§5 功能需求表登记 Shizuku/无障碍条目（FR-CAP 扩展，集成方式留 M1+）；§8 兼容性表把 OnePlus OxygenOS 保活纳入 S-5 实测范围；changelog 加 v0.11 行。
- **ARCHITECTURE / SECURITY / NOTICE / README / environment-requirements**：项目名统一为 DSHA（标题/适用行）；SECURITY 同步登记 Shizuku/无障碍的能力面与安全边界（授权面扩大）。
- **M1-readiness**：§6 决策表加 D-8 行；§8.7 拍板登记表加行；Shizuku/无障碍作为新增能力项列入 M1+ 规划缺口。
- **RUNBOOK-device**：S-5 手册范围扩展（OnePlus OxygenOS 保活实测）；Shizuku/无障碍实测步骤留 M1+ 增补（本登记不实测）。
- **任务看板（repo 外）**：加一行登记 D-8。

## 5. 待办（不阻塞本登记）

- App 包名最终值（M1 壳层开工时定，建议 `com.dsha.app`）。
- Shizuku 集成方式与无障碍服务形态（M1+ 规划，本登记不代拍）。
- S-5 保活实测（含 OnePlus OxygenOS）——按既有 S-5 手册口径执行。
