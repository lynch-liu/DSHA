# Changelog

本项目版本日志遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/) 规范，版本号遵循 [Semantic Versioning](https://semver.org/lang/zh-CN/)。

> 规范详见 [`docs/ENGINEERING-STANDARD.md`](docs/ENGINEERING-STANDARD.md)。后续每次合入 `main` 的用户可见变更均需记录在 `[Unreleased]`，发版时归入具体版本号并递增 `versionCode`。

## [Unreleased]

### Changed
- **工作区与文档体系重构（阶段一，分支 `chore/workspace-reorg`）**：
  - 新增跨 Agent 统一总入口 [`AGENTS.md`](AGENTS.md)，整合工作要求红线、文档地图、工具位置、Git 规范与 Hindsight 记忆联动规则。
  - 将 `docs/` 重组为活文档（`PRD.md`、`ARCHITECTURE.md`、`SECURITY.md`、`STATUS.md`、`ROADMAP.md`、`ENGINEERING-STANDARD.md`、`QA-STANDARD.md`）、`decisions/`（含索引 `README.md`）、`runbooks/` 与 `archive/`（含索引 `INDEX.md`）。
  - 冻结 `qa/specs/` YAML 测试新增，确立 Android 行业标准测试金字塔迁移路线（JUnit + Espresso / UI Automator + CI 编译/包体门禁）。
  - 将原根目录 170 项过程文件分类归档至 `archive/` 并建立索引表，将敏感凭据隔离至仓库外 `private/`；整理完成后已正式切换为 `C:\LOCAL\DSHA\`，旧工作区冻结归档于 `C:\LOCAL\DSHA-Archived\`。

### Added（近期 M4.1–M4.3 已合入 `main`）
- **M4.3 `proot` 运行时集成**：在 `DeviceShell.kt` 与 `android-env.cjs` 中集成 `FORCE_INTERP` 路线及 `LD_LIBRARY_PATH` / 旧版升级自愈逻辑（`8a3e6ce`、`e0048ba`、`9b900ee`）。
- **M4.1 `linker64` 穿墙通道**：新增 `DeviceShell.execViaLinker64()`、`android-env.cjs` PATH 透明层及 `node_runner.c` `argv[0]` 归一化（D-12）。
- **D-QA-17 深链补齐**：补充深链路由、旧版出厂基线升级与 `fs.link` fallback 保障（`9b900ee`）。

## [0.1.0] - 2026-12-28

### Added
- 首个 GitHub Releases 公开发布版本（`DSHA-v0.1.0.apk`，`396,928,501 B`）。
- 内嵌 bionic Node 24（`libnode.so`）与 `dsh` 本地引擎，全屏 `WebView` 承载官方 Web UI。
- `CapabilityHub` socketpair 能力桥、Shizuku/LocalAdb 统一 `DeviceShell`、无障碍 `screen_read`/`screen_tap` 与 Android 14+ 后台虚拟屏。
- 预装社区插件打包、官方 DeepSeek 登录流、`PluginAssetCompat` 插件资产兼容层与 `LanLoopbackRelay` 回环中继。
- Ed25519 签名引擎热更新（`EngineUpdater`、`engine-v0.4.0-rc.1` 已发布）。
- Shell UI 2.1 深色分层界面、三语国际化（en/zh/ru）、App 经验记忆与 TriggerHub 自动化框架。
