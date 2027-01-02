# D-13：锁定外置主目录为 `Documents/DSHA/`（动静分离架构）

- **状态**：✅ 生效（2027-01-02 用户拍板）
- **关联需求**：`FR-DATA-1`、`FR-DATA-2`、`FR-FS-1..4`、`O-4`（已关闭）

## 背景

桌面端 DeepSeek Harness 依赖 `$HOME` 环境变量存放核心目录 `~/.dsh` 以及插件创作者在同级自建的目录（例如 `~/.dsh-wallpaper-engine`）。在 Android 上，若只放在应用私有沙盒（`/data/data/com.dsh.shell/files/dsh-home`），卸载重装即会清空用户数据，用户也无法在文件管理器或电脑上直接备份/同步。

但 Android 的公共存储 `/sdcard/Documents/` 基于 FUSE/sdcardfs，不支持符号链接、硬链接、套接字，且大量 `node_modules` 碎文件放在该层会导致启动与安装显著变慢。

## 决策

1. **外置 `HOME` 路径锁定为 `/sdcard/Documents/DSHA/`**（而非直接在 `/sdcard/Documents/` 根目录平铺）：
   - 保持手机 `Documents/` 根目录整洁；
   - 备份、迁移与 Windows/macOS 同步只需处理 `Documents/DSHA/` 一个目录；
   - 完全兼容社区插件的两种写入习惯：`.dsh/` 内部与 `.dsh/` 同级（如 `Documents/DSHA/.dsh-wallpaper-engine/`）。
2. **采用「动静分离」混合存储模型**：
   - **持久用户数据（`Documents/DSHA/`，卸载不丢）**：`.dsh/` 配置、会话、Skills、经验记忆及插件通过 `$HOME` 创建的同级点目录。前提是用户已授予「所有文件访问」（`MANAGE_EXTERNAL_STORAGE`）；未授权时平滑回退至私有沙盒。
   - **高速运行环境（内部私有沙盒 `files/`）**：`engine-*`、`node_modules`、`tmp`、`bin`、`rootfs`、`proot_dynamic` 等高频小文件与可执行运行时继续留在内部沙盒，避免 FUSE 性能与链接限制。
3. **本决策取代原开放项 `O-4`**，实现排期归入 [`../ROADMAP.md`](../ROADMAP.md) 阶段四（M4.4）。
