# S-6 · 体积内存

> **状态（2026-12-22 同步）**：🧾 **待执行（仅建有 evidence 模板，尚无实测证据，不预填结论）** · 前置：S-2 判 Go + 可测的壳 APK 与 `engine.zip`（T102 等产出）+ 真机设备（plan 口径 3 台不同档位） · 执行时按本手册，并在 [`evidence/S-6/README.md`](evidence/S-6/README.md) 逐项回填；手册初版阈值与 PRD 校准口径并列见模板 §1.1，**不擅自放宽或选边**。

**问题**：首包 APK / 引擎下载包 / 内存占用是否在预算内？
**Go/No-Go**：首包 ≤120MB、引擎增量包 ≤60MB、冷启动内存 ≤350MB（目标值按 PRD 校准）→ Go。

> **阈值口径提醒**：以上为手册初版阈值（原文注明“目标值按 PRD 校准”）。PRD §8 的校准口径为：APK（arm64，含 libnode/librg/engine.zip）目标 **≤180MB**；`:engine` 堆上限 **768MB**、RSS 峰值（含 pnpm 子进程）**≤1.2GB**；plan §9 以 APK **>220MB** 触发「首启下载引擎」方案复评（见 [`engine/dist-payload-plan.md`](../engine/dist-payload-plan.md) 与模板 §1.1 的并列对照）。两套口径的差异实测后交负责人校准，本手册不自行改判。

## 前置

S-2 通过（真实引擎 + libnode 产物）；T102/造包侧能产出可测的首发包候选（内嵌 `engine.zip` 的变体 A）、瘦包基线（不含 `engine.zip` 的变体 B）及完整 `engine.zip`；D-3（首发包 vs 首启引擎）**仍待拍板**，两变体都要备测（见 [`docs/decisions/D-3-engine-delivery.md`](../docs/decisions/D-3-engine-delivery.md)）。

## 步骤

1. **首包**：按 D-3 两个候选分别实测 APK 体积：**变体 A** = 壳含 libnode/librg 等原生库 + `assets/engine.zip`（首发包内嵌候选）；**变体 B** = 壳含原生库但不含 `engine.zip`（瘦包基线）。对照手册初版 ≤120MB、PRD §8 ≤180MB 目标及 plan >220MB 触发线，把真实字节作为 D-3 输入；D-3 未拍板前不预设发布件。
2. **引擎包**：对实际打出的完整 `engine.zip` 测 zip 体积、解压后体积与成员清单。`engine.zip` = dsh 本体 + Web 平面 bundle + 前端 dist + 我们的 JS 插件 + 构建期补丁（PRD §7.1；PRD 估值 zip ≈25–35MB、解压后 ≈60–90MB）；**profile 与 `plugin-sources/` 不属 `engine.zip`**。dist 按已定稿 v1.0（2026-12-22，R2 已 resolved，commit `6e31398`）由独立 CI job `build-dsh-web-dist` 同源构建并注入 `node_modules/@deepseek-ai/dsh-web-frontend/`，排除 `*.map`/`preview.html`/`preview/`，随整棵 `<sha16>` 目录原子安装、不做单独热更；S-1a 参考发布载荷 14 文件 857,748 字节只是上游 dist 参考，不是引擎包实测。
3. **内存**：冷启动→首页、空闲 10min、跑一条会话三档 RSS 采样（`dumpsys meminfo`）。
4. **弱网**：300KB/s 下 `engine.zip` 下载进度 UI（原型里已画，做真机验证；无论 D-3 选 A 还是 B，升级下载路径的弱网表现都要测）。

## 通过标准

- [ ] 三档体积/内存数据成表，预算内或给出 D-3/D-6 决策输入
- [ ] 弱网下载进度可用

## 证据

`spike/evidence/S-6/`：体积表、meminfo 导出、弱网录屏。
