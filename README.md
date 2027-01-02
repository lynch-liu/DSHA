# DSHA（DeepSeek Harness Android）

把 [DeepSeek Harness（dsh）](https://github.com/lynch-liu/DSHA) 跑在 Android 手机上的开源/社区原生应用：内嵌 Node 24（bionic `libnode.so`）+ `dsh` 本地引擎（`0.4.0-rc.1`）+ 官方 Web UI（全屏 WebView 宿主）+ Shizuku / 无障碍手机控制能力 + JS 引擎独立签名热更新。

> **Agent 与开发者唯一总入口**：[`AGENTS.md`](AGENTS.md)

## 当前状态

- **里程碑**：M0–M4.3 已完成；当前正在进行 **工作区规范化整理与工程升级**（见 [`docs/STATUS.md`](docs/STATUS.md) 与 [`docs/ROADMAP.md`](docs/ROADMAP.md)）。
- **平台要求**：`minSdk 34`（Android 14+）/ `targetSdk 36`；主测试机 OnePlus 7T Pro（LineageOS 24 / API 37）+ 模拟器 API 35。
- **许可证**：Apache-2.0（移植自 DSH-Android 的模块保留归属，见 `NOTICE`）。

## 文档导航

- **总指南**：[`AGENTS.md`](AGENTS.md)
- **需求与架构**：[`docs/PRD.md`](docs/PRD.md) ｜ [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) ｜ [`docs/SECURITY.md`](docs/SECURITY.md)
- **进度与规划**：[`docs/STATUS.md`](docs/STATUS.md) ｜ [`docs/ROADMAP.md`](docs/ROADMAP.md) ｜ [`CHANGELOG.md`](CHANGELOG.md)
- **工程与测试标准**：[`docs/ENGINEERING-STANDARD.md`](docs/ENGINEERING-STANDARD.md) ｜ [`docs/QA-STANDARD.md`](docs/QA-STANDARD.md)
- **决策库（ADR）**：[`docs/decisions/README.md`](docs/decisions/README.md)
- **操作手册**：[`docs/runbooks/`](docs/runbooks/)（构建环境、真机调试、引擎发版、GitHub 发版、CI Runner、备份恢复）
- **历史归档**：[`docs/archive/INDEX.md`](docs/archive/INDEX.md)

## 快速目录

```text
android/    Kotlin 壳层、JNI 原生入口、预加载脚本、构建脚本与 JVM 检查
engine/     libnode 产物线、引擎打包工具与受信签名公钥
js/         内置 JS 插件（@dsh-android/*）与上游补丁池（js/patches/）
docs/       分层活文档、ADR 决策库、操作手册与历史归档
qa/         旧 YAML 测试体系（已冻结，逐步迁至 JUnit + Espresso/UI Automator）
spike/      历史技术预研代码与实测报告
```
