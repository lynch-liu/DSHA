# DSHA 路线图（ROADMAP.md）

> 整合自原 `docs/后续开发方向.md` 与 2027-01-01 工作区工程升级规划。
> 本文件描述**方向与优先级**；当前状态与缺陷见 [`STATUS.md`](STATUS.md)。

---

## 一、工程基础升级（四阶段）

### 阶段一：工作区与文档重组（已完成 · `chore/workspace-reorg`）
- [x] 全量安全复制并整理后切换至 `C:\LOCAL\DSHA\`，旧工作区冻结归档至 `C:\LOCAL\DSHA-Archived\`
- [x] 隔离敏感凭据至仓库外 `../private/`，归档 170 项根目录过程文件并建 `../archive/INDEX.md`
- [x] 建立统一入口 [`AGENTS.md`](../AGENTS.md) 与分层 `docs/`（活文档 / ADR / runbooks / archive）
- [x] 编写 [`ENGINEERING-STANDARD.md`](ENGINEERING-STANDARD.md) 与 [`QA-STANDARD.md`](QA-STANDARD.md)，冻结旧 YAML 用例新增
- [x] 同步纠偏 Hindsight 记忆库 `coding-agent::DSHA`

### 阶段二：产品整顿、缺陷修复与门禁补漏（紧接下一步）
- [ ] **PRD 与 QA 整顿**（用户明确指定优先级）：按当前实现态修正 [`PRD.md`](PRD.md) 并制定旧 YAML 分批退役清单
- [ ] 修复 `android/build.ps1` `x86_64/libnode.so` 混包缺陷，增加构建期 ELF `e_machine` 断言
- [ ] 修复 `android/preload/android-env.cjs` 中 `execFile` 丢回调、`wrapShellCommand` 解析与路径规范化问题
- [ ] 核查仓库内 3 个小体积 `.credentials.yaml` 文件，必要时移除追踪并完善 `.gitignore`
- [ ] 引入 `plugins.lock.json` 锁版本机制，停止构建时无条件拉取 npm `latest`
- [ ] 在 `.github/workflows/ci.yml` 补齐 **Kotlin 编译 + `android/test/` JVM 单测 + APK 资产/ELF/签名校验**
- [ ] 补充 `app_uid` 下 `proot` `ptrace` 真实验证

### 阶段三：构建、测试与界面底座标准化
- [ ] 将 `android/build.ps1` 平滑迁移为标准 **Gradle（Kotlin DSL）** 工程（支持 Android Studio 直接打开、消除本机硬编码路径、原生支持 ABI Split / App Bundle）
- [ ] 将 `android/test/` 下 15 个 JVM 检查文件正式接入 **JUnit 5/4**
- [ ] 使用 **Espresso / UI Automator** 编写 8–10 条核心端到端冒烟旅程，逐步替代冻结的 `qa/specs/` YAML
- [ ] 原生设置/扩展页与 Web 注入区视觉统一重构（`FR-UI-12`）：统一 `8dp`/`16dp` 间距网格与同行对齐，迁移 Gradle 后采用 **Jetpack Compose + Material 3**
- [ ] 配置 Git Tag 触发的自动化 GitHub Releases 发版流水线（自动递增版本校验、生成 `CHANGELOG` 摘要与 SHA-256）

---

## 二、核心产品功能规划（已与 PRD v3.1 对齐）

1. **三层全域文件系统控制（`FR-FS-1..4` / 高优先级）**
   - 第一层：基于 `MANAGE_EXTERNAL_STORAGE` 解除 `file_read`/`file_write` 仅限私有沙箱的限制，自由操作手机常规目录（`/sdcard`），并配齐工作区外删除/覆盖二次确认安全锁。
   - 第二层：通过 Shizuku `ShellFiles` 通道操作跨应用可访问目录（如 `Android/data/...`），修改前自动留备份。
   - 第三层：设立 `Documents/DSHA-Shared/` 等跨平台共享目录对接 Windows/macOS（Syncthing / SMB / LAN），支持分享/选择器快速投喂文件。

2. **App 经验记忆自动闭环（`FR-UI-11` / 高优先级）**
   - 在现有 `AppNotesStore` 存储与管理页基础上，补齐「进入 App 前自动注入对应笔记与 `APP.md` 指南」和「任务结束后自动沉淀成功路径与踩坑陷阱」的闭环。

3. **原生扩展页与 Web 注入区视觉对齐整改（`FR-UI-12` / 高优先级）**
   - 短期修复现有设置页/权限页/Web 注入区块的文字边距、行高与按钮/开关垂直居中对齐问题；长期随 Gradle 迁移用 Compose + Material 3 重做，真机截图逐页验收。

4. **通用文本输入与节点动作层（`FR-CAP-8` / `screen_type` / 高优先级）**
   - 现状：`CapabilityScreenTools.kt` 仅有 `screen_read` 与 `screen_tap`，`adb_shell input text` 仅支持 ASCII，中文地址/输入直接失败。
   - 目标：基于无障碍 `ACTION_SET_TEXT` 新增 `screen_type`（支持任意语言、无需 root），并扩展为通用节点动作层（滚动/滑动、长按、Back/Home/Recents）。
   - 典型场景：打车/外卖等第三方 App 的「打开 → 输入 → 选择 → 确认（支付留人工）」闭环。
   - 备注：Flutter 等自绘控件无障碍树可能稀疏，需真机实测与兜底。

5. **用户数据外置与防卸载丢失（高优先级 · 已拍板 `D-13`）**
   - 现状：配置、插件设置与会话均在应用私有沙箱内，卸载重装会丢失。
   - **已锁定方案（[`D-13`](decisions/D-13-external-home-documents-dsha.md)）**：将外置 `HOME` 锁定为 `/sdcard/Documents/DSHA/`，采用动静分离——`.dsh/` 与插件通过 `$HOME` 创建的同级点目录（如 `.dsh-wallpaper-engine/`）落于 `Documents/DSHA/`（授 `MANAGE_EXTERNAL_STORAGE` 后启用，未授权时平滑回退沙盒），`engine-*`、`node_modules`、`tmp`、`bin`、`rootfs` 继续留在内部私有沙盒保证速度与链接兼容。
   - 与跨平台迁移插件共享同一套目录/归档结构。

6. **跨平台迁移插件（Windows / macOS → DSHA）**
   - 桌面端从 `~/.dsh` 导出 `tar` 包（含 `skills`、`plugins`、`settings`、`plugin settings`）→ 手机端一键导入复原。

7. **社区插件兼容性矩阵与 DSHA 专属插件市场**
   - 先对高频社区插件（Top 20–30）做系统兼容性实测，按真实失败类别修复（如 `git`、`rg`、`curl`、`python`、`sharp`/`node-pty`）。
   - 在已内置的 `dshmarket` 基础上，调研并建设面向 Android 环境的专属插件发布与管理通道。

8. **Root 用户免手动授权（可选增强）**
   - 检测到 Root 后自动完成无障碍（`enabled_accessibility_services`）、通知监听（`cmd notification allow_listener`）与运行时权限（`pm grant`）授权；Shizuku 配对流程仍按安全边界处理。
