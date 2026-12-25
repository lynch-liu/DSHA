# work_env_recovery — DSH 工作环境恢复工具包

本文件夹把「从零恢复 DSH 安卓开发工作环境」的完整流程固化成可重复执行的脚本，
防止再次发生用户目录（C:\Users\ishan）丢失导致开发环境全灭的事故。

## 文件夹内容

| 路径 | 内容 |
|---|---|
| `scripts/01-restore-android-sdk.ps1` | 从本地备份恢复 Android SDK（platforms / system-images / emulator / platform-tools / licenses / cmdline-tools），联网补装 build-tools;37.0.0，接受 licenses |
| `scripts/02-restore-emulator.ps1` | 重建/修复两个项目 AVD（dsh_x86_64、dsh_api37），删除损坏的 0 字节 qcow2，注册 .ini；`-Boot` 可冷启动验证 |
| `scripts/03-verify-environment.ps1` | 全环境冒烟检查：adb、模拟器加速、build-tools 工具链、platforms、JDK/NDK/kotlinc；`-Boot` 冷启动两个 AVD，`-Build` 跑 repo 冒烟构建 |
| `avd-templates/*.config.ini` | 两个 AVD 的 config.ini 模板（恢复时缺失则按模板重建） |
| `env-manifest.json` | 环境清单：版本、路径、AVD 规格、历史踩坑记录 |

## 前置条件

1. **SDK 离线备份**必须存在：`C:\LOCAL\DSHA\tools\asdk`（约 14.8GB，含 platforms/android-37.2、
   system-images/android-35 与 android-37.2（google_apis x86_64）、emulator、cmdline-tools、
   platform-tools、licenses）。该备份在 repo 之外（体积原因不入仓），脚本通过 `-SdkBackup` 参数指向它。
   若备份也不存在，需先从 dl.google.com 重下 platforms / system-images / emulator / platform-tools。
2. JDK 21（`C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2`）、NDK r30（`C:\Android\ndk\android-ndk-r30`）、
   kotlinc 2.1.20 不在本工具包恢复范围内（见 `env-manifest.json` 的 `native` 段，另行重装）。

## 使用方法（按顺序执行）

```powershell
cd C:\LOCAL\DSHA\repo\work_env_recovery

# 1) 恢复 Android SDK（约几分钟，主要是复制 14.8GB 备份）
powershell -ExecutionPolicy Bypass -File scripts\01-restore-android-sdk.ps1

# 2) 重建 AVD（加 -Boot 可顺便冷启动验证，约 2-3 分钟/个）
powershell -ExecutionPolicy Bypass -File scripts\02-restore-emulator.ps1 -Boot

# 3) 全环境冒烟检查（加 -Boot -Build 可端到端验证）
powershell -ExecutionPolicy Bypass -File scripts\03-verify-environment.ps1 -Boot -Build
```

参数均可覆盖默认路径：`-SdkBackup`、`-SdkRoot`、`-AvdDir`、`-Api37AvdDir`、`-RepoRoot`。

## 历史踩坑（脚本已内置处理）

- **cmdline-tools 24.0 的 android.exe 在本机损坏**（LoadLibraryExW, os error 193）→ 脚本确保经典
  12.0 位于 `<Sdk>\cmdline-tools\12.0` 作为可用替身。
- **build-tools;37.0.0 不在备份里** → 脚本联网 `sdkmanager` 补装。
- **AVD 目录缺 config.ini** → 按 `avd-templates/` 模板重建。
- **0 字节 userdata-qemu.img.qcow2 / encryptionkey.img.qcow2** 会让 qemu-img 探测为 raw 导致模拟器
  崩溃 → 脚本在首次启动前删除。
- **dsh_api37 的 .avd 目录可能在别处**（本机在 `C:\LOCAL\DSHA\tools\avd17`）→ `-Api37AvdDir` 参数。

## 恢复后验收标准

1. `03-verify-environment.ps1` 全部 OK；
2. 两个 AVD 冷启动到达 `sys.boot_completed=1`；
3. `android/build.ps1`（arm64）一次跑通，产出 `android/build/shell.apk`，apksigner v3 + zipalign 双通过。
## 运维备注：git push 的凭据坑（本机实测）

本机系统级 `credential.helper=manager` 在无交互环境下会挂起；`~/.git-credentials`
（helper=store）里存有 gitcode 凭据。push 时用内联 URL 方式绕开 helper：

```powershell
$line = Get-Content $HOME\.git-credentials | Where-Object { $_ -like 'https://*' -and $_ -match 'gitcode' }
$m = [regex]::Match($line, 'https://([^:]+):([^@]+)@gitcode\.com')
git -c credential.helper= push --progress ('https://' + $m.Groups[1].Value + ':' + $m.Groups[2].Value + '@gitcode.com/lynch_liu/DSHA.git') main
```

另注：18GB 历史仓库首次 push 需上传全部历史，耗时可能远超预期（约 15 分钟量级），
期间 git 进程 CPU 接近 0 属正常，勿误判为卡死。