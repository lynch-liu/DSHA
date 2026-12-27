# S-6 · 体积内存

> **状态（2026-12-23 t12 同步）**：🧾 **待执行（仅建有 evidence 模板，尚无 S-6 实测，不预填结论）** · 前置：S-2 判 Go + 可测的成品壳 APK 与真实 `engine.zip`（T102/T103 等尚未产出）+ 真机设备（plan 口径 3 台不同档位）。**D-3 已由用户拍板 A（首发内嵌 APK）**、**D-4＝APK minSdk 31（Android 12）→ 已被 D-11（2026-12-27）取代：APK minSdk 34（Android 14）/targetSdk 36**；S-6 按变体 A 备测，瘦包与 OTA 包保留作预算对照/复评，不再等待 D-3 二选一。t14 仅有主机侧 libnode/压缩算法数据，**不是成品 APK 或 S-6 实测**，不填入本手册结论。执行时按本手册，并在 [`evidence/S-6/README.md`](evidence/S-6/README.md) 逐项回填；手册初版阈值与 PRD 校准口径并列见模板 §1.1，**不擅自放宽或选边**。

**问题**：首包 APK / 引擎下载包 / 内存占用是否在预算内？
**Go/No-Go**：首包 ≤120MB、引擎增量包 ≤60MB、冷启动内存 ≤350MB（目标值按 PRD 校准）→ Go。

> **阈值口径提醒**：以上为手册初版阈值（原文注明“目标值按 PRD 校准”）。PRD §8 的校准口径为：APK（arm64，含 libnode/librg/engine.zip）目标 **≤180MB**；`:engine` 堆上限 **768MB**、RSS 峰值（含 pnpm 子进程）**≤1.2GB**；plan §9 以 APK **>220MB** 触发「首启下载引擎」方案复评（见 [`engine/dist-payload-plan.md`](../engine/dist-payload-plan.md) 与模板 §1.1 的并列对照）。两套口径的差异实测后交负责人校准，本手册不自行改判。

## 前置

S-2 通过（真实引擎 + libnode 产物）；T102/造包侧能产出可测的首发包候选（内嵌 `engine.zip` 的变体 A）、瘦包基线（不含 `engine.zip` 的变体 B）及完整 `engine.zip`。**D-3 已拍板 A**，首发验收对象是变体 A；变体 B 与不含引擎的下载包只作体积/OTA 对照或越线复评输入，不预设为发布件（见 [`docs/decisions/D-3-engine-delivery.md`](../docs/decisions/D-3-engine-delivery.md) §7）。**注意**：t14 主机实测双 ABI 均 strip 的 libnode 已 224,391,424 B，超 plan 220MB 线；U-1（首发是否仅 arm64）待用户确认，不因 D-3 已定而视为已决。

## 步骤

1. **首包**：实测成品 APK 体积，**首发对象变体 A** = 壳含 libnode/librg 等原生库 + `assets/engine.zip`（D-3 A 已选）；**变体 B** = 壳含原生库但不含 `engine.zip`（瘦包/OTA 基线对照）。对照手册初版 ≤120MB、PRD §8 ≤180MB 目标及 plan >220MB 触发线，把真实成品字节作为发布门禁与 U-1/复评证据；不再把真实字节当作 D-3 二选一输入。首发 ABI 未确认前分别登记 arm64-only 与双 ABI，不预设发布矩阵。
2. **引擎包**：对实际打出的完整 `engine.zip` 测 zip 体积、解压后体积与成员清单。`engine.zip` = dsh 本体 + Web 平面 bundle + 前端 dist + 我们的 JS 插件 + 构建期补丁（PRD §7.1；PRD 估值 zip ≈25–35MB、解压后 ≈60–90MB）；**profile 与 `plugin-sources/` 不属 `engine.zip`**。dist 按已定稿 v1.0（2026-12-22，R2 已 resolved，commit `6e31398`）由独立 CI job `build-dsh-web-dist` 同源构建并注入 `node_modules/@deepseek-ai/dsh-web-frontend/`，排除 `*.map`/`preview.html`/`preview/`，随整棵 `<sha16>` 目录原子安装、不做单独热更；S-1a 参考发布载荷 14 文件 857,748 字节只是上游 dist 参考，不是引擎包实测。
3. **内存**：冷启动→首页、空闲 10min、跑一条会话三档 RSS 采样（`dumpsys meminfo`）。
4. **弱网**：300KB/s 下 `engine.zip` 下载进度 UI（原型里已画，做真机验证）。**D-3 A 首启不下载引擎**，弱网下载只针对 M3 OTA 升级链路（或对照的下载包候选），不能把首启描述为等待下载；该链路不在首发 M1 内，其验证时点以发布计划为准、当前未测。

## 通过标准

- [ ] 三档体积/内存数据成表，预算内或给出越线报告与 U-1/发布复评输入（D-3/D-4 已拍板，不再等待本项）
- [ ] 弱网下载进度可用

## 证据

`spike/evidence/S-6/`：体积表、meminfo 导出、弱网录屏（弱网仅 M3 OTA/对照范围）。真实成品 APK/引擎包未出，本目录无本项实测结论。
