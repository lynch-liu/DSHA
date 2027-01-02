# Changelog

本项目版本日志遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/) 规范，版本号遵循 [Semantic Versioning](https://semver.org/lang/zh-CN/)。

> 规范详见 [`docs/ENGINEERING-STANDARD.md`](docs/ENGINEERING-STANDARD.md)。后续每次合入 `main` 的用户可见变更均需记录在 `[Unreleased]`，发版时归入具体版本号并递增 `versionCode`。

## [Unreleased]

## [0.2.0] - 2027-01-02

### Added
- **M4.1 `linker64` 穿墙通道（`D-12`）与 M4.3 `proot` 运行时集成**：在 `DeviceShell.kt` 与 `android-env.cjs` 中集成 `FORCE_INTERP` 路线、`LD_LIBRARY_PATH` 前置与旧二进制自愈逻辑（`8a3e6ce`、`e0048ba`、`9b900ee`）。
- **内置配置文件查看与编辑器 `ConfigViewerActivity`**：通过 `ControlChannel` `android/host/open_file` + `android-env.cjs` `__dshaOpenNativePath` + `js/patches/27-android-native-path-opener.patch` 打通 Web 设置页「打开配置文件」，支持编辑保存、复制路径与分享（单文件上限 2 MB，限定于允许目录）。
- **回归单测与完整 CI 门禁**：新增 `android-env-spawn-test.cjs`（16 项）与 `PermissionMatchTest.kt`（7 项），CI 接入全部 13 套 Kotlin JVM 主机单测；`verify-apk-gate.mjs` 升级全 ABI ELF `e_machine` 校验与 `open_file` 勾子校验。
- **跨 Agent 总入口与文档体系重构**：新增 [`AGENTS.md`](AGENTS.md)、分层 `docs/`、[`PRD.md`](docs/PRD.md) v3.2、[`QA-STANDARD.md`](docs/QA-STANDARD.md) v2.0（含 ADB 一键授权、双模式真机验收与 OPPO Find N3 验证规划）及架构决策 [`D-13`](docs/decisions/D-13-external-home-documents-dsha.md)（锁定外置 `HOME` 为 `Documents/DSHA/`）。

### Changed
- **界面精简与对齐整改**：正常运行时隐藏顶部 `"engine ready"` 横幅；原生设置中心由 7 页精简整合为 4 大对齐分组（权限 / 引擎 / 自动化 / App 经验记忆）；美化 Web 设置注入卡片。
- **经验记忆与权限列表收敛**：`App 经验记忆` 改为仅动态展示已有记录的 App；移除无用的 `Termux 集成` 与重复的「完整权限页」入口。
- **签名统一与无损覆盖保数据**：统一回到项目正式调试签名钥匙（`68010003...`），配合 `ProfilePatchMerge`、`LoopbackPort` 与 SELinux `fs.link` fallback 实现覆盖安装完整保留账号、配置与会话。
- **包体瘦身**：`build.ps1` 构建前清理陈旧 `build/lib/`，干净单 ABI `arm64-v8a` 包体较此前残留混包瘦身约 `121.3 MB`（`488.5 MB` / `465.88 MiB`）。

### Fixed
- 修复 `SettingsActivity` 3 处弹窗缺失 `.show()`（LAN / 失败原因 / 笔记编辑）、双层卡片框线、Shizuku 重复英文提示与滚动内容压住顶部状态栏。
- 修复 `无障碍` 与 `通知使用权` 长短组件名匹配漏判、`修改系统设置` 错误设为 `RUNTIME` 导致点按无效与无法回读状态。
- 修复 `android-env.cjs` `execFile` 丢回调、`wrapShellCommand` 引号与 env 前缀解析、`isUnderHomeBin` 路径穿越与 `readElfType` 架构校验。
- 修复 `build.ps1` 双 ABI `libnode.so` 混包缺陷（`D-QA-10①`）与工作区重组后 `pnpm.cjs` 路径解析。

## [0.1.0] - 2026-12-28

### Added
- 首个 GitHub Releases 公开发布版本（`DSHA-v0.1.0.apk`，`396,928,501 B`）。
- 内嵌 bionic Node 24（`libnode.so`）与 `dsh` 本地引擎，全屏 `WebView` 承载官方 Web UI。
- `CapabilityHub` socketpair 能力桥、Shizuku/LocalAdb 统一 `DeviceShell`、无障碍 `screen_read`/`screen_tap` 与 Android 14+ 后台虚拟屏。
- 预装社区插件打包、官方 DeepSeek 登录流、`PluginAssetCompat` 插件资产兼容层与 `LanLoopbackRelay` 回环中继。
- Ed25519 签名引擎热更新（`EngineUpdater`、`engine-v0.4.0-rc.1` 已发布）。
- Shell UI 2.1 深色分层界面、三语国际化（en/zh/ru）、App 经验记忆与 TriggerHub 自动化框架。
