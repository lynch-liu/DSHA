# DSHA

把 dsh（DeepSeek Harness）跑在安卓手机上：本地引擎（`dsh --profile dsh-mobile`）+ 官方 Web UI 承载在 WebView + 能力层按模块移植自 DSH-Android + 引擎热更新。（项目名与 App 名统一为 DSHA，见 D-8；`dsh-mobile` 此处为引擎 profile 名，技术标识符不改名。）

- PRD：`docs/PRD-DSH-WebUI-Android.md`（v0.10）
- 开发计划：知识库 `../knowledge-base/plan.html`（M0→M5，≈142 人日）
- 壳层原型：`docs/proto-DSH-Mobile-壳层原型.html`（单文件，可直接浏览器打开）
- 知识库总入口：`../knowledge-base/index.html`

## 当前状态

**M0 Spike 阶段** —— 地基未验证。按 `spike/README.md` 的顺序开工：

```
S-1 前端×WebView  ┐
S-2 bionic 起引擎 ├ 并行（S-2 依赖 T001）
T001 libnode 产物线 ┘ 关键路径第一块硬骨
```

任务看板（多 agent 认领制）：`../任务看板.md`

## 目录

```
tools/          升级台账门禁（dsh-upgrade-ledger.mjs，零依赖 Node）
js/ledger/      台账数据（补丁/引脚/指南判定）——无台账不得进 stable
.github/        engine-ledger.yml：每发一个 dsh rc 跑一次门禁
docs/           PRD、原型、台账工具文档与报告样例
spike/          M0 Spike 执行手册（S-1..S-6 + T001）
android/        Kotlin 壳（M1 起：WebView 宿主 + CapabilityHub + TriggerHub + EngineManager）
engine/         引擎侧：libnode 产物线（T001）、升级目录结构（PRD §4.1）
test/           契约测试（真引擎 + 假模型 + 假桥）
```

## 硬约束（来自台账 0.3.0-rc.4 实测）

- dsh 0.3 要求 Node ≥24.22.3 → libnode 必须自建产物线（T001）
- 补丁池 25 条：13 可用 · 1 小漂移 · 4 待重锚（04/05/13/19）· 5 弃用
- 上游指南 83 条已判 23、60 条待判定 → **CI FAIL 是设计如此**；填完前 stable 引擎通道不得发布，beta 可 `--allow-known` 演练

## 台账用法

```bash
node tools/dsh-upgrade-ledger.mjs --candidate 0.3.0-rc.4 --base 0.2.2-rc.5 --write-report
node tools/dsh-upgrade-ledger.mjs --candidate <ver> --scaffold js/ledger/guides-scaffold.json
```

## 台账运行前置

补丁池（`js/patches/` 25 个 .patch）移植自 DSH-Android，属 M1 引擎侧工作；入仓前台账以退出码 2 fail-closed（清单与判定见 `js/patches/README.md`）。

## 许可

Apache-2.0（移植自 DSH-Android 保留归属；NOTICE 与 Upstream-Commit 尾注见各模块）。
