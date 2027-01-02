# 备份与恢复操作手册（backup-and-restore.md）

> 精简自历史 `restore-guide-20261227.md`（原文件归档于外层 `../archive/boards/restore-guide-20261227.md`）。
> **安全提醒**：本手册不包含任何密钥或凭据内容。恢复时凭据文件原样复制即可，禁止打印或编辑。

## 1. 现有自动备份机制

- **Windows 计划任务**：`DSH-HourlyBackup`（每小时整点增量同步，使用 `robocopy /E` 只增不删，防止源端误删污染备份）。
- **备份基线目录**：`F:\DSH-backup\backup-20261230`（约 43 GB，18 项：DSH 核心数据、Hindsight、Android SDK/NDK/AVD、JDK/Kotlinc、包缓存、官方 DSH 应用本体）。
- **历史回滚备份**：`F:\DSH-backup\backup-20261227`（仅作历史回滚，日常恢复请用 `backup-20261230`）。
- **状态查询命令**：
  ```powershell
  schtasks /Query /TN DSH-HourlyBackup /FO LIST
  Get-Content 'F:\DSH-backup\backup-20261230\logs\status.txt' | Select-Object -Last 3
  ```

## 2. 恢复核心原则

1. **先退出占用进程**：官方 DeepSeek Harness、模拟器（qemu/emulator）必须完全退出后再恢复。
2. **严守用户目录红线**：执行任何针对 `C:\Users\ishan` 的恢复写操作前，必须先获得用户逐次明确授权。
3. **保留符号链接**：`pnpm-store`、`uv` 与 `.dsh` 必须带 `/XJ /SL`，避免展开符号链接导致膨胀损坏。
4. **不要带回 `.dsh\logs`**：日志目录主动排除，启动后会自动重建。
5. **不要使用 `robocopy /MIR`**：只使用 `/E` 增量覆盖，防止误删本地新增文件。

完整 18 项逐条恢复命令与环境变量核对表，请直接参阅 `F:\DSH-backup\backup-20261230\RESTORE-GUIDE.md` 或外层归档 `../archive/boards/restore-guide-20261227.md`。
