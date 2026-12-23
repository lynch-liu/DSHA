# EMU-17 · Android 17（API 37.2）模拟器安装与冷启动实测

> 状态：**已完成（2026-12-23，emu17 / t11；功能口径 Go）** · 实测机：本机 Windows x86_64 + WHPX · 新 AVD `dsh_api37`（独立 `ANDROID_AVD_HOME=C:\LOCAL\DSHA\tools\avd17`）· 新实例 **`emulator-5556`**，冷启动后保持在线。
>
> **一句话结论**：**API 37 模拟器已可用。** 便携 Temurin JDK 21.0.13.1+2 驱动本机既有 cmdline-tools，`sdkmanager --list` 实测到 Android 17/API 37.2 的 x86_64 Google APIs 镜像并安装成功；`dsh_api37` 首次 `-wipe-data` 无窗口冷启动 **+213.5 s 首次观测到 `sys.boot_completed=1`**，guest 实测 `ro.build.version.release=17`、`ro.build.version.sdk=37`、`ro.build.version.sdk_full=37.2`，桌面已起、截图已取，ABI/WebView/GPU 口径全部落原始输出。
>
> **边界**：CPU 由 WHPX 加速，但 `-gpu auto` 实际选择 **GLES SwiftShader Indirect + Vulkan Lavapipe 软件渲染**（不是 host GPU；`-gpu host` 未测）⇒ **仅功能口径可用，性能/硬件 GPU 口径仍不成立**。本机新增的是 **x86_64 模拟器**：`abilist` 含 `arm64-v8a` 且已配置 NDK 翻译桥属性，但 **t11 没有运行任何 arm64 原生载荷，不据属性宣称翻译运行期可用，更不替代 arm64 真机**；R4 不因本证据关闭，D-4（minSdk=Android 12/API 31）不因此改变。

---

## 0. 结论速览（实测值）

| 项目 | 实测结果 | 证据 |
|---|---|---|
| 可用性结论 | ✅ **Android 17（API 37）模拟器已安装并可冷启动使用** | `boot-timing.txt`、`device-info.txt`、`screen.png` |
| 交付平台包 | `platforms/android-37.2` **2.0.0**（`platforms;android-37.2` 是旧式分号写法；**本机新版 CLI 原始列表/安装名是斜杠形式**） | `sdkmanager-list.txt`、`sdkmanager-list-after-install.txt`、`platforms/android-37.2/source.properties` |
| 交付系统镜像 | `system-images/android-37.2/google_apis/x86_64` **8.0.0**（rev 8） | `sdkmanager-list.txt`、`sdkmanager-install.printable.txt`、`system-images/android-37.2/google_apis/x86_64/source.properties` |
| 便携 JDK | Eclipse Temurin **21.0.13.1+2 LTS**，`C:\LOCAL\DSHA\tools\jdk21\`；官方 zip SHA-256 校验通过；仅进程内设置环境变量 | `java -version`、`release`、`jdk21.zip` SHA-256 |
| 模拟器 | **37.3.10.0（build 16970787）**，既有 `C:\LOCAL\DSHA\tools\asdk\emulator\emulator.exe` | `emulator-version.txt`、`emulator-boot.log` |
| AVD | `dsh_api37`，`ANDROID_AVD_HOME=C:\LOCAL\DSHA\tools\avd17`，基于 Pixel 6 配置、Google APIs x86_64；与旧 `dsh_x86_64` 完全分离 | `avdmanager-list-avd.txt`、`avdmanager-create.log`、`tools\avd17\dsh_api37.avd\config.ini` |
| 序列号/端口 | **`emulator-5556`**（`-port 5556`，transport_id 3）；同时在线的 `emulator-5554` 是原有 API 35，未触碰 | `adb-devices.txt` |
| CPU 加速 | `accel-check` exit 0：`WHPX(10.0.22622) is installed and usable.`；日志 `-enable-whpx`、`WHPX on Windows 10.0.22622 detected.` | `accel-check.txt`、`emulator-boot.log` |
| 冷启动耗时 | 启动 `08:25:48.186` → **首次观测 `sys.boot_completed=1` 于 `08:29:21.332`，+213.5 s**（无快照、`-wipe-data` 首次开机、无窗口、`-gpu auto`） | `boot-timing.txt` 全量 38 行 |
| 与 API 35 基线对比 | API 35 `dsh_x86_64` 基线 **+69 s**（EMU-1，同为本机首次观测）→ API 37.2 本次为 **约 3.1× / +144.5 s**；单样本，仅记录，不作性能基准结论 | 本文件 §5.1、`EMU-1/README.md` |
| 系统版本（guest） | `ro.build.version.release=17`；`ro.build.version.sdk=37`；`ro.build.version.sdk_full=37.2`；`ro.build.version.release_or_codename=17`；`ro.build.version.codename=REL`；fingerprint `google/sdk_gphone64_x86_64/emu64xa:17/CE4A.260930.018/17096306:userdebug/dev-keys` | `getprop-selected.txt`、`getprop-full.txt` |
| ABI / 翻译属性 | `ro.product.cpu.abi=x86_64`；`ro.product.cpu.abilist=x86_64,arm64-v8a`；`abilist32` 空、`abilist64=x86_64,arm64-v8a`；`ro.dalvik.vm.native.bridge=libndk_translation.so`；`ro.enable.native.bridge.exec=1`；`ro.dalvik.vm.isa.arm=x86`、`arm64=x86_64` | `getprop-native-bridge.txt`（t5 第二样本） |
| SELinux | `Enforcing` | `getenforce.txt` |
| WebView | 当前/首选 **`com.google.android.webview` `149.0.7827.5`**（versionCode `782700509`，targetSdkVersion `36`） | `webviewupdate.txt` 全量 |
| GPU 实际路径 | **软件**：`vulkan_mode_selected:lavapipe gles_mode_selected:swiftshader`；guest RenderEngine `OpenGL ES 3.0 SwiftShader 4.0.0.1` | `emulator-boot.log`、`gpu-runtime.txt` |
| 屏幕 | `Physical size: 1080x2400`；`Physical density: 420`；前台 `NexusLauncherActivity`；截图 1080×2400 PNG，1,391,971 B | `wm-size-density.txt`、`ui-focus.txt`、`screen.png` |
| 对 S-1/S-2 的意义 | 独立 API 37 实例在线，可作为 **Android 17 / WebView 149** 的补充功能环境；S-1/S-2 的模拟器口径可开工/继续。**不是真机通过，不给性能/保活/内存证据** | 本文件 §5 |

---

## 1. 目的与范围

用户明确要求在本机安装 Android 17 虚拟机（模拟器），并授权完成必要 UI 步骤。本卡只解决**运行环境有没有、实测是什么**：

1. 本机原先没有任何 Java，`sdkmanager`/`avdmanager` 不可用 → 装**便携 JDK 21**，不写系统环境、不进 Program Files、不要管理员。
2. 以 `sdkmanager --list` 的真实清单为准确定 API 37 的包名与可用 x86_64 镜像（**没有猜 XML 直链、没有使用第三方镜像**）。
3. 下载安装平台 + 镜像，创建独立 AVD `dsh_api37`，在独立端口 **5556** 冷启动到 `sys.boot_completed=1`，记录耗时。
4. 落证据：设备可见性、版本/ABI/翻译属性、SELinux、WebView、GPU 实际渲染路径、分辨率/密度、截图。
5. 明确边界：性能口径、arm64 真机替代均不由本卡宣称。

**不在本卡范围**：S-1 WebView 冒烟、S-2 引擎运行、t5 翻译运行期探针、性能 benchmark、warm boot/快照恢复、Play Store 镜像、`-gpu host` 或 GPU 直通、改 D-4/关闭 R4、git commit。

实际全程**无需任何 UI 点击**：已有 `asdk\licenses\android-sdk-license` 许可被 CLI 接受，安装/启动均为命令行；未使用 computer-use。

---

## 2. 环境、安装与版本实测

### 2.1 主机与隔离约束

- 主机：Windows x86_64，WHPX 10.0.22622 可用；原有工作模拟器 `dsh_x86_64`（API 35 / Android 15）运行在 **emulator-5554**（emulator PID 35528 / qemu PID 34972，07:58:37 启动），有其他成员正在其上做 WebView 冒烟。
- 本次使用**独立 AVD 名、独立 AVD home、独立端口**：`dsh_api37` / `C:\LOCAL\DSHA\tools\avd17` / `5556`。
- 未执行 `adb kill-server`、未对 `emulator-5554` 发任何 shell/控制命令、未改其 wm size/density；结束时 `dsh_x86_64.avd\config.ini` SHA-256 仍为 `644D54749DC3C8CC4D4ECBFA12F076238423321CBAF940560D49A956E3F5105B`（与动工前一致）。
- 所有 `JAVA_HOME` / `ANDROID_SDK_ROOT` / `ANDROID_HOME` / `ANDROID_AVD_HOME` / `PATH` 只设在子进程内；未改系统/用户环境变量、未装服务、未提权。

### 2.2 便携 JDK 21（Temurin / Adoptium）

- 取版 API（实测 HTTP 200）：`https://api.adoptium.net/v3/assets/latest/21/hotspot?architecture=x64&image_type=jdk&os=windows&vendor=eclipse` → `jdk-21.0.13.1+2`，官方资产 `OpenJDK21U-jdk_x64_windows_hotspot_21.0.13.1_2.zip`（205,447,663 B）。
- 下载缓存：`C:\LOCAL\DSHA\tools\dl21\jdk21.zip`，SHA-256 实测 **`BBEBEA1469996B276683C9299C227B294F85C847039C82633218186A4AD4FBF2`**，与 Adoptium 公布值一致。
- 解压安装到 **`C:\LOCAL\DSHA\tools\jdk21\`**（目录含 `bin\conf\include\jmods\legal\lib\NOTICE\release`；约 328.48 MB）。`tools\dl21\` 是下载暂存（zip + 已解包的空暂存目录，约 195.93 MB），非运行依赖，可按需清理；`tools\jdk21` 才是便携 JDK。

```text
openjdk version "21.0.13.1" 2026-11-17 LTS
OpenJDK Runtime Environment Temurin-21.0.13.1+2 (build 21.0.13.1+2-LTS)
OpenJDK 64-Bit Server VM Temurin-21.0.13.1+2 (build 21.0.13.1+2-LTS, mixed mode, sharing)
```

`release` 关键行：`IMPLEMENTOR="Eclipse Adoptium"`、`JAVA_VERSION="21.0.13.1"`、`OS_ARCH="x86_64"`。

后续命令的进程内环境（不落系统）：

```powershell
$env:JAVA_HOME='C:\LOCAL\DSHA\tools\jdk21'
$env:ANDROID_SDK_ROOT='C:\LOCAL\DSHA\tools\asdk'
$env:ANDROID_HOME='C:\LOCAL\DSHA\tools\asdk'
$env:ANDROID_AVD_HOME='C:\LOCAL\DSHA\tools\avd17'
$env:Path="$env:JAVA_HOME\bin;$env:Path"
```

### 2.3 `sdkmanager --list` 实测的包名（原始输出节选）

命令：`C:\LOCAL\DSHA\tools\asdk\cmdline-tools\latest\bin\sdkmanager.bat --sdk_root=C:\LOCAL\DSHA\tools\asdk --list`（exit 0，3.3 s）。原始全量 696 行保存在 `sdkmanager-list.txt`（146,261 B）。

> ⚠️ **包名口径纠正**：本机这版 `sdkmanager.bat` 已带弃用警告并委托新的原生 Android CLI；清单里**不是**旧式 `platforms;android-37.2` / `system-images;android-37.2;google_apis;x86_64` 写法，而是**斜杠列名** `platforms/android-37.2`、`system-images/android-37.2/google_apis/x86_64`。以下为清单原行（仅裁掉行尾多余填充空格以便阅读；完整对齐原样见 raw 文件）。安装也按斜杠名执行。文档/脚本若用分号旧写法，需以实际 CLI 解析为准，本文不声称分号写法在本机测过。

安装前 `Installed packages:` 原行：

```text
Installed packages:
  cmdline-tools/latest                                                                    unknown              ->        24.0.0  Android SDK Command-line Tools (latest)
  emulator                                                                                37.3.10                                Android Emulator
  platform-tools                                                                          37.0.3                                 Android SDK Platform-Tools
  system-images/android-35/google_apis/x86_64                                             9.0.0                                  Google APIs Intel x86_64 Atom System Image
```

`Available packages:` 中 API 37 家族相关原行（节选）：

```text
  platforms/android-37.0                                                                  2.0.0                                  Android SDK Platform 37.0
  platforms/android-37.1                                                                  1.0.0                                  Android SDK Platform 37.1
  platforms/android-37.2                                                                  2.0.0                                  Android SDK Platform 37.2
  platforms/android-37.2-beta1                                                            1.0.0                                  Android SDK Platform 37.2-beta1
  platforms/android-37.2-beta2                                                            2.0.0                                  Android SDK Platform 37.2-beta2
  platforms/android-37.2-beta3                                                            3.0.0                                  Android SDK Platform 37.2-beta3
  platforms/android-37.2-ext25                                                            1.0.0                                  Android SDK Platform 37.2-ext25
  system-images/android-37.0/google_apis/x86_64                                           8.0.0                                  Google APIs Intel x86_64 Atom System Image
  system-images/android-37.1/google_apis_ps16k/x86_64                                     9.0.0                                  16 KB Page Size Google APIs Intel x86_64 Atom System Image
  system-images/android-37.2/aosp_atd/x86_64                                              8.0.0                                  AOSP ATD Intel x86_64 Atom System Image
  system-images/android-37.2/default/x86_64                                               8.0.0                                  Intel x86_64 Atom System Image
  system-images/android-37.2/google_apis/x86_64                                           8.0.0                                  Google APIs Intel x86_64 Atom System Image
  system-images/android-37.2/google_apis_playstore/x86_64                                 8.0.0                                  Google Play Intel x86_64 Atom System Image
  system-images/android-37.2/google_apis_ps16k/x86_64                                     8.0.0                                  16 KB Page Size Google APIs Intel x86_64 Atom System Image
  system-images/android-37.2/google_apis_playstore_ps16k/x86_64                           8.0.0                                  16 KB Page Size Google Play Intel x86_64 Atom System Image
  system-images/android-37.2/google_atd/x86_64                                            8.0.0                                  Google APIs ATD Intel x86_64 Atom System Image
  system-images/android-37.2/android-wear-signed/x86_64                                   1.0.0                                  Wear OS 7.1 Intel x86_64 Atom System Image (signed)
```

实测结论：**Android 17 有可用 x86_64 模拟器镜像**，无需退化。稳定线最新为 `android-37.2`；它同时有 `aosp_atd`/`default`/`google_apis`/`google_apis_playstore`/`google_atd` 及 16 KB Page Size 变体（大多同时有 arm64-v8a 与 x86_64 行）。`37.1` 清单只有 `*_ps16k` 变体，37.2-beta1..3 也只有 ps16k。本卡选择口径：**最新稳定 + 常用 Google APIs + x86_64** → `platforms/android-37.2` + `system-images/android-37.2/google_apis/x86_64`；未选 Play Store（不需要登录/商店）、未选 ps16k（非本卡目标）。

### 2.4 实际安装与下载

安装调用（`sdkmanager.bat` 自动委托原生 `android-cli.exe`，`--no-downgrade`，上述两个斜杠包名；耗时 385.6 s，exit 0）：

```powershell
& 'C:\LOCAL\DSHA\tools\asdk\cmdline-tools\latest\bin\sdkmanager.bat' `
  --sdk_root='C:\LOCAL\DSHA\tools\asdk' `
  'platforms/android-37.2' 'system-images/android-37.2/google_apis/x86_64'
```

- 下载源均为 `dl.google.com`，未卡死、未换源。安装期原生 CLI 只在里程碑刷新进度，监控其写入计数持续推进；无失败退出。
- 原始安装日志 `sdkmanager-install.log` 为 **UTF-16LE**（带 BOM 与终端控制字符，直接文本工具会判 binary）。派生可读副本 `sdkmanager-install.printable.txt` **仅**转码并去掉控制字符，不改文字；可读原文如下：

```text
WARNING: The SDK Manager CLI tool (sdkmanager) is deprecated. Android CLI will be used instead.
The 'android' binary can also be found in the cmdline-tools directory, and 'android sdk' is the replacement for 'sdkmanager'.
To learn more about the Android CLI and how to use it, see the documentation (https://d.android.com/tools/agents/android-cli)

Tip: For the best experience using Android CLI with agents, we strongly recommend running android init to install the necessary skills and resources.

https://dl.google.com/android/repository/platform-37.2_r02.zip [################] 100% (  64.9 MB/  64.9 MB) ETA: -----
...le.com/android/repository/sys-img/google_apis/x86_64-37.2_r08.zip [##########] 100% (   2.3 GB/   2.3 GB) ETA: -----
Unzipping platforms/android-37.2... [###########################################] 100% ( 122.0 MB/ 122.0 MB) ETA: -----
Unzipping system-images/android-37.2/google_apis/x86_64... [####################] 100% (   8.2 GB/   8.2 GB) ETA: -----
```

（raw 中下载/解压行前有回车刷新的残留，可读副本已清控制字符；数字与包名保持原样。）

安装完成后重新运行 `sdkmanager --list`（exit 0，16.1 s），另存 `sdkmanager-list-after-install.txt`（146,687 B），`Installed packages:` 原行证明四项就绪：

```text
Installed packages:
  cmdline-tools/latest                                                                    unknown              ->        24.0.0  Android SDK Command-line Tools (latest)
  emulator                                                                                37.3.10                                Android Emulator
  platform-tools                                                                          37.0.3                                 Android SDK Platform-Tools
  platforms/android-37.2                                                                  2.0.0                                  Android SDK Platform 37.2
  system-images/android-35/google_apis/x86_64                                             9.0.0                                  Google APIs Intel x86_64 Atom System Image
  system-images/android-37.2/google_apis/x86_64                                           8.0.0                                  Google APIs Intel x86_64 Atom System Image
```

`sdkmanager-list.err.txt` / `sdkmanager-list-after-install.err.txt` 仅含同一段弃用 WARNING 与 `android init` 提示，无报错。

落地占用（递归文件大小实测）：`tools\jdk21` 328.48 MB；`tools\dl21` 195.93 MB；`tools\avd17` 约 4.59 GB（冷启动后含运行时 userdata/cache）；`asdk\platforms\android-37.2` 122.01 MB；`asdk\system-images\android-37.2` 8.22 GB。结束时 C: 剩余 **403.9 GB**（动工前约 438 GB；同时段其他成员也在构建/运行，差值不作精确安装占用账）。

### 2.5 平台包与镜像包内的版本证据（`source.properties`）

`C:\LOCAL\DSHA\tools\asdk\platforms\android-37.2\source.properties` 原文（平台包内 `${PLATFORM_VERSION}` 是官方模板占位，原样保留；真实 API 级别由列表/安装元数据与 guest 实测交叉确认）：

```properties
Pkg.Desc=Android SDK Platform ${PLATFORM_VERSION}
Pkg.UserSrc=false
Platform.Version=${PLATFORM_VERSION}
Platform.CodeName=
Pkg.Revision=2
AndroidVersion.ApiLevel=37.2
AndroidVersion.ExtensionLevel=24
AndroidVersion.IsBaseSdk=true
AndroidVersion.PreviewSdkInt=0
Layoutlib.Api=15
Platform.MinToolsRev=22
```

`C:\LOCAL\DSHA\tools\asdk\system-images\android-37.2\google_apis\x86_64\source.properties` 原文：

```properties
Pkg.Desc=System Image x86_64 with Google APIs.
Pkg.Revision=8
Pkg.Dependencies=emulator#36.5.11
AndroidVersion.ApiLevel=37.2
AndroidVersion.ExtensionLevel=24
AndroidVersion.IsBaseSdk=true
SystemImage.Abi=x86_64
SystemImage.TagId=google_apis
SystemImage.TagDisplay=Google APIs
SystemImage.GpuSupport=true
Addon.VendorId=google
Addon.VendorDisplay=Google Inc.

AndroidVersion.PreviewSdkInt=0
AndroidVersion.BetaVersion=
```

落地文件关键项：`platforms\android-37.2\android.jar` 44,042,952 B；`system-images\android-37.2\google_apis\x86_64\system.img` 8,601,468,928 B、`vendor.img` 121,634,816 B、`kernel-ranchu` 23,749,632 B、`ramdisk.img` 2,327,818 B（完整目录含 `package.xml`/`build.prop`/`vendor-build.prop` 等）。

版本口径汇总：**发行名 Android 17 → SDK 整数 API `37`，本平台/镜像精确级别 `37.2`（`ro.build.version.sdk_full=37.2`）**。不是猜 API 号，也不是 beta/preview（`PreviewSdkInt=0`、guest `codename=REL`、`preview_sdk=0`）。本机原有 `platforms/android-37` / `asdk` 其他成员工作未被本卡改动。

### 2.6 模拟器与 AVD

既有 emulator `-version` 原始首行与末行（`emulator-version.txt` 全量）：

```text
Android emulator version 37.3.10.0 (build_id 16970787) (CL:N/A)
...
INFO         | Android emulator version 37.3.10.0 (build_id 16970787) (CL:N/A)
INFO         | Graphics backend: gfxstream
```

创建命令（exit 0，19 s；stdin 管道回答 `no` 不自定义硬件配置；无 UI 许可弹窗）：

```powershell
$env:ANDROID_AVD_HOME='C:\LOCAL\DSHA\tools\avd17'
& 'C:\LOCAL\DSHA\tools\asdk\cmdline-tools\latest\bin\avdmanager.bat' create avd `
  -n dsh_api37 -k 'system-images/android-37.2/google_apis/x86_64' -d pixel_6 -c 512M --force
```

`avdmanager-create.log` 原文关键行：`Loading local repository...`、`Auto-selecting single ABI x86_64`。`avdmanager list avd`（`avdmanager-list-avd.txt`）：

```text
Name: dsh_api37
Device: pixel_6 (Google)
Path: C:\LOCAL\DSHA\tools\avd17\dsh_api37.avd
Target: Google APIs (Google Inc.)
Based on: Android 17.0 ("CinnamonBun") Tag/ABI: google_apis/x86_64
Sdcard: 512M
```

`C:\LOCAL\DSHA\tools\avd17\dsh_api37.ini`（88 B）含 `avd.ini.encoding=UTF-8`、`path=C:\LOCAL\DSHA\tools\avd17\dsh_api37.avd`、`target=android-37.2`。`dsh_api37.avd\config.ini`（3590 B）关键值：`abi.type=x86_64`、`hw.cpu.arch=x86_64`、`hw.cpu.ncore=4`、`hw.ramSize=2G`、`vm.heapSize=228M`、`hw.lcd.width=1080`、`hw.lcd.height=2400`、`hw.lcd.density=420`、`hw.gpu.enabled=no`、`hw.gpu.mode=auto`、`hw.gltransport=pipe`、`image.sysdir.1=system-images\android-37.2\google_apis\x86_64\`、`tag.id=google_apis`、`target=android-37.2`、`PlayStore.enabled=no`、`sdcard.size=512M`。注：实际启动日志的 QEMU argv 为 `-cpu android64 -enable-whpx -smp cores=4 -m 4096`（emulator 运行时上调了 RAM），故不能把 config 的 2G 当实测 guest RAM，也不将 RAM 大小用于 S-6 口径。

---

## 3. 启动脚本与复现命令

脚本：`repo/spike/evidence/EMU-17/emu17_boot.ps1`（269 行，仅用系统既有 PowerShell + 本机 JDK/SDK；所有 env 进程内）。它只操作 `emulator-5556` 与其 pid 日志，**不调用 `adb kill-server`，不触及 `emulator-5554`/`dsh_x86_64`**。

```powershell
# 默认参数即本次实测口径；注意 -wipe-data 会清 dsh_api37 的 userdata，ONLY 用于新 AVD/需要全新首次开机时
& "$env:SystemRoot\System32\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -ExecutionPolicy Bypass `
  -File 'C:\LOCAL\DSHA\repo\spike\evidence\EMU-17\emu17_boot.ps1' -BootTimeoutSec 600
```

脚本内部等效启动命令（实测 stdout `emulator-boot.log`、stderr `emulator-boot.err.log`）：

```powershell
& 'C:\LOCAL\DSHA\tools\asdk\emulator\emulator.exe' -avd dsh_api37 `
  -no-window -no-audio -no-boot-anim -no-snapshot -wipe-data -gpu auto -verbose -port 5556
```

脚本流程：① `emulator -accel-check` → `accel-check.txt`；② `Start-Process` 启动（记录 launched 时间/PID）→ 每约 5 s `adb -s emulator-5556 get-state` + `getprop sys.boot_completed` 写 `boot-timing.txt`；③ 到 `1` 后等 5 s，采集全部属性/服务/窗口并 `adb pull` 截图；④ 按实测输出打印判定与总 wall time。`-SkipStart` 可只采已有实例；`-Shutdown` 仅对 `$Serial` 发 emu kill（本次未用）。

驱动本次实测的后台调用（工具层）：

```powershell
& "$env:SystemRoot\System32\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -ExecutionPolicy Bypass `
  -File 'C:\LOCAL\DSHA\repo\spike\evidence\EMU-17\emu17_boot.ps1' -BootTimeoutSec 600 2>&1 |
  ForEach-Object { "$_" }; "script exit=$LASTEXITCODE"
```

**一次自动化包装层小插曲（如实记录）**：第一次 08:23:06 启动因 PowerShell 把 adb 早期 `not found/offline` 的 stderr 包成多行 NativeCommandError，污染了 `boot-timing.txt`。我没有把那次当结果：只停止自己启的脚本/实例（确认原有 35528/34972 未受影响），将状态捕获改为经 `cmd.exe /c ... 2>&1` 返回纯文本，清理**自己 AVD** 下残留的 `hardware-qemu.ini.lock` 目录后，从 08:25:48 重新做了一次干净冷启动。**本文件所有测值均来自第二次干净运行**；第一次仅说明为何日志从 08:25:48 起。

干净运行打印了全部四步、截图字节及 VERDICT，原始产物已落盘；但其 Windows PowerShell 包装进程在打印 `total wall time 270s` 后未自行退出（PID 23524，CPU 不再增长）。我只终止了这个已跑完的脚本进程，其后 `emulator-5556` 的 emulator/qemu 仍在、`getprop sys.boot_completed` 仍返回 `1`。这是包装层退出行为的注记，不影响脚本已写完的证据或运行中的模拟器；其他人直接在交互终端跑通常无需关心，若在自动化里调用请以 `boot-timing.txt`/`device-info.txt` 落盘为判据并确认进程回收。工具记录的该 job exit code 4294967295（即 -1）来源是这次人工终止包装进程，不是模拟器启动失败或证据脚本判定失败。

事后快速核验（只读）：

```powershell
$adb='C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe'
& $adb devices -l
& $adb -s emulator-5556 shell getprop sys.boot_completed
& $adb -s emulator-5556 shell getprop ro.build.version.release
```

---

## 4. 原始输出

### 4.1 `adb devices -l`（`adb-devices.txt` 全文）

```text
List of devices attached
emulator-5554          device product:sdk_gphone64_x86_64 model:sdk_gphone64_x86_64 device:emu64xa transport_id:1
emulator-5556          device product:sdk_gphone64_x86_64 model:sdk_gphone64_x86_64 device:emu64xa transport_id:3
```

`emulator-5556` 的 product/model 字符串与旧 API 35 相同都是通用 `sdk_gphone64_x86_64`/`emu64xa`；区分实例必须用序列号/端口，不能只看 model。真实版本以下面 guest 属性为准。

### 4.2 冷启动时间线（`boot-timing.txt` 关键行原文）

```text
emu17_boot.ps1 started: 2026-12-23 08:25:48.186
avd=dsh_api37 avdhome=C:\LOCAL\DSHA\tools\avd17 gpu=auto serial=emulator-5556 port=5556 emulator=C:\LOCAL\DSHA\tools\asdk\emulator\emulator.exe
emulator pid=27604 launched at 2026-12-23 08:25:48.186
poll every 5s; elapsed measured from emulator launch (started timestamp above)
08:25:57.185  +  9.0s  state='error: device 'emulator-5556' not found'  sys.boot_completed=''
...
08:26:16.074  + 27.9s  state='error: device 'emulator-5556' not found'  sys.boot_completed=''
08:26:21.999  + 33.8s  state='error: device offline'  sys.boot_completed=''
...
08:27:04.116  + 75.9s  state='error: device offline'  sys.boot_completed=''
adb -s emulator-5556 get-state first returned 'device' at 08:27:10.589 (+82.4s)
08:27:11.146  + 83.0s  state='device'  sys.boot_completed=''
...
08:28:55.667  +187.5s  state='device'  sys.boot_completed=''
08:29:01.744  +193.6s  state='device'  sys.boot_completed=''
08:29:08.748  +200.6s  state='device'  sys.boot_completed=''
08:29:14.974  +206.8s  state='device'  sys.boot_completed=''
08:29:21.332  +213.1s  state='device'  sys.boot_completed='1'
RESULT sys.boot_completed reached: True   elapsed=213.5s (first observed at 08:29:21.697)
```

（以上以 `...` 标出的是规则轮询行，完整 38 行不删改见 `boot-timing.txt`，SHA-256 `C2E11B6533D05934236E608DB221BB3B88593BA0F4C391E5D66A054CDE71823D`。）

读法：emulator 进程 08:25:48.186 启动；约 +82.4 s adb 首次可见 `device`；+213.5 s 轮询首次见 `sys.boot_completed=1`。内核/框架实际瞬间可能更早，粒度受轮询与 adb RTT 限制；与 API 35 基线（+69 s，同为轮询首次观测）按同口径比较。等待期间脚本还检查到 `init.svc.zygote=running`、`surfaceflinger=running`、`vold=running`，logcat 有持续 SystemUI/SystemServer 活动、qemu CPU 活跃，不是卡死无响应。启动后脚本另花约 56 s 采集各证据/传截图，所以打印的总 wall 270 s **不是**启动时间。

### 4.3 guest 版本/构建属性（`getprop-selected.txt` 原文节选；完整见 raw 与 `getprop-full.txt`）

```text
ro.build.version.release = 17
ro.build.version.sdk = 37
ro.build.version.release_or_codename = 17
ro.build.version.codename = REL
ro.build.version.incremental = 17096306
ro.build.version.security_patch = 2026-11-05
ro.build.id = CE4A.260930.018
ro.build.display.id = sdk_gphone64_x86_64-userdebug 17 CE4A.260930.018 17096306 dev-keys
ro.build.fingerprint = google/sdk_gphone64_x86_64/emu64xa:17/CE4A.260930.018/17096306:userdebug/dev-keys
ro.build.type = userdebug
ro.build.tags = dev-keys
ro.product.name = sdk_gphone64_x86_64
ro.product.device = emu64xa
ro.product.model = sdk_gphone64_x86_64
ro.product.board = goldfish_x86_64
ro.product.first_api_level = 37
ro.hardware = ranchu
ro.kernel.qemu = 1
ro.debuggable = 1
ro.secure = 1
ro.adb.secure = 0
sys.boot_completed = 1
dev.bootcomplete = 1
init.svc.zygote = running
init.svc.surfaceflinger = running
dalvik.vm.heapsize = 576m
```

`getprop-full.txt` 额外相关原行：`[ro.build.version.sdk_full]: [37.2]`、`[ro.build.version.release_or_preview_display]: [17]`、`[ro.build.version.preview_sdk]: [0]`、`[ro.build.version.min_supported_target_sdk]: [28]`、`[ro.hardware.egl]: [emulation]`、`[ro.hardware.vulkan]: [ranchu]`、`[ro.opengles.version]: [196608]`、`[ro.soc.manufacturer]: [AOSP]`、`[ro.soc.model]: [ranchu]`、`[ro.boot.qemu.avd_name]: [dsh_api37]`。`getprop-full.txt` 25 KB 含全部属性原本；只摘与本卡相关行，未修改。

### 4.4 ABI / native bridge 专节（t5 第二样本，属性证据）

`getprop-native-bridge.txt` **全文**（脚本从 guest `getprop` 取相关键后保留的原始行）：

```text
[ro.dalvik.vm.isa.arm]: [x86]
[ro.dalvik.vm.isa.arm64]: [x86_64]
[ro.dalvik.vm.native.bridge]: [libndk_translation.so]
[ro.enable.native.bridge.exec]: [1]
[ro.product.cpu.abi]: [x86_64]
[ro.product.cpu.abilist]: [x86_64,arm64-v8a]
[ro.product.cpu.abilist32]: []
[ro.product.cpu.abilist64]: [x86_64,arm64-v8a]
[ro.system.product.cpu.abilist]: [x86_64,arm64-v8a]
[ro.system.product.cpu.abilist32]: []
[ro.system.product.cpu.abilist64]: [x86_64,arm64-v8a]
[ro.vendor.product.cpu.abilist]: [x86_64,arm64-v8a]
[ro.vendor.product.cpu.abilist32]: []
[ro.vendor.product.cpu.abilist64]: [x86_64,arm64-v8a]
[ro.zygote]: [zygote64]
[ro.zygote.disable_gl_preload]: [1]
```

`getprop-selected.txt` 中同名标量/其他探测键原文：`ro.dalvik.vm.native.bridge = libndk_translation.so`、`ro.enable.native.bridge.exec = 1`、`ro.enable.native.bridge.exec64 =`（空）、`ro.vendor.enable.native.bridge.exec =`（空）、`ro.ndk_translation.enable =`（空）、`ro.houdini.enable =`（空）、`persist.sys.nativebridge =`（空）、`ro.dalvik.vm.isa.arm = x86`、`ro.dalvik.vm.isa.arm64 = x86_64`、`ro.zygote = zygote64`。空值只表示该属性未设置，不等价于功能关闭；以原始键值为准。

**证据能说明什么 / 不能说明什么**：

- 能说明：Android 17.2 x86_64 Google APIs guest 的 ABI 名单仍是 **`x86_64,arm64-v8a`**（32 位列表为空），原生桥指定 `libndk_translation.so`，执行开关 `ro.enable.native.bridge.exec=1`，并有 `ro.dalvik.vm.isa.arm=x86` / `arm64=x86_64` 映射。与 EMU-1 的 API 35 基线在“主 ABI x86_64 + 允许表含 arm64-v8a”这一点上同形；API 37.2 样本额外给出了上述 NDK 翻译桥键值。
- 不能说明：属性/名单只是**配置面**；本卡**未安装/推送/启动任何 arm64-v8a 原生二进制或 APK**，未测 bionic、dlopen、N-API、JIT、异常、信号或性能。**运行期是否可用是 t5 探针的结论范围**（其落仓以 t5 证据为准，本卡不转述/不背书具体运行结果）。即便翻译层功能可用，也绝不能写成 arm64 真机通过或关闭 R4。
- 原始样本：`getprop-native-bridge.txt`、`getprop-selected.txt`、`getprop-full.txt`（SHA-256 `4F8F6487136281E2AACF8F4312DA772C2D9E1D3B3D21103274E84ED5C5B7201D`）。

SELinux：`adb -s emulator-5556 shell getenforce` → **`Enforcing`**（`getenforce.txt`）。

### 4.5 WebView（`dumpsys webviewupdate`，`webviewupdate.txt` 全文）

```text
Current WebView Update Service state
  Current WebView package (name, version): (com.google.android.webview, 149.0.7827.5)
  Minimum targetSdkVersion: 33
  Minimum WebView version code: 782700509
  Number of relros started: 1
  Number of relros finished: 1
  WebView package dirty: false
  Any WebView package installed: true
  Preferred WebView package (name, version): (com.google.android.webview, 149.0.7827.5)
  WebView packages:
    Valid package com.google.android.webview (versionName: 149.0.7827.5, versionCode: 782700509, targetSdkVersion: 36) is  installed/enabled for all users
    com.google.android.webview.beta is NOT installed.
    com.google.android.webview.dev is NOT installed.
    com.google.android.webview.canary is NOT installed.
    com.google.android.webview.debug is NOT installed.
    com.android.webview is NOT installed.
```

`pm list packages` 相关行（`packages-webview-chrome.txt`）：`package:com.google.android.overlay.googlewebview`、`package:com.google.android.webview`、`package:com.android.chrome`。当前提供 WebView 的是 `com.google.android.webview 149.0.7827.5`；相对 EMU-1 API 35 的 `124.0.6367.219`，这是新版 Chromium/WebView 的独立样本。本卡只采版本，未跑前端/JS 冒烟（由 S-1-EMU 负责）。

### 4.6 GPU 实际渲染路径（主机日志 + guest RenderEngine）

guest 系统属性（`gpu-runtime.txt` 开头原文）：`ro.hardware.egl = emulation`、`ro.hardware.vulkan = ranchu`、`ro.opengles.version = 196608`、`ro.kernel.qemu.gles =`（空）、`ro.gfx.driver.0 =`（空）。

主机 `emulator-boot.log` 原始行（同时汇总进 `device-info.txt` §runtime log）：

```text
INFO         | Android emulator version 37.3.10.0 (build_id 16970787) (CL:N/A)
INFO         | Graphics backend: gfxstream
DEBUG   | FeatureControl::initHostFeatureAndParseDefault: ForceSwiftshader = off
DEBUG   | FeatureControl::initHostFeatureAndParseDefault: ForceLavapipe = off
DEBUG   | FeatureControl::initHostFeatureAndParseDefault: ForceLavapipeForSoftwareRendering = off
DEBUG   | Crash dump message: 'gpu found. vendor id 10de device id 0x1b80'
DEBUG   | emuglConfig_init: gpu_mode_requested: auto, no_window: 1
INFO         | emuglConfig_init: vulkan_mode_selected:lavapipe gles_mode_selected:swiftshader
DEBUG   | setCurrentRenderer: swiftshader lavapipe gles:Swiftshader Indirect vulkan:Lavapipe
DEBUG   | emuglConfig_init: GPU emulation enabled using Vulkan:'lavapipe' GLES:'swiftshader' modes
DEBUG   | Crash dump message: 'Deciding if GLDirectMem/Vulkan should be enabled. Selected GLES renderer: Swiftshader Indirect Selected Vulkan renderer: Lavapipe API level: 37 '
DEBUG   | GPU emulation enabled using Vulkan:'lavapipe' GLES:'swiftshader' modes
DEBUG   | Adding to the library search path: C:\LOCAL\DSHA\tools\asdk\emulator\lib64\gles_swiftshader
DEBUG   | Checking whether Windows Hypervisor Platform (WHPX) is available.
DEBUG   | WHvGetCapability found. Querying WHPX capabilities...
DEBUG   | WHPX (10.0.22622) is installed and usable.
INFO         |      Ok: Hypervisor compatibility to run avd: `dsh_api37` are met
DEBUG   | CPU Acceleration status: WHPX(10.0.22622) is installed and usable.
INFO         | initIcdPaths: ICD set to 'lavapipe', using Lavapipe ICD
INFO         | initIcdPaths: Resolved Lavapipe driver DLL path for direct loading: C:\LOCAL\DSHA\tools\asdk\emulator\lib64\vulkan\libvulkan_lvp.dll
VERBOSE | SharedLibrary::open succeeded for [libGLESv2.dll]. File name: [C:\LOCAL\DSHA\tools\asdk\emulator\lib64\gles_swiftshader\libGLESv2.dll]
VERBOSE | SharedLibrary::open succeeded for [libEGL.dll]. File name: [C:\LOCAL\DSHA\tools\asdk\emulator\lib64\gles_swiftshader\libEGL.dll]
INFO         | Graphics Adapter Vendor Google (Google Inc.)
INFO         | Graphics Adapter Android Emulator OpenGL ES Translator (Google SwiftShader)
INFO         | Graphics API Version OpenGL ES 3.0 (OpenGL ES 3.0 SwiftShader 4.0.0.1)
INFO         | 	hw.gpu.mode = lavapipe
INFO         | 	 argv[14] = "-enable-whpx"
...
WHPX on Windows 10.0.22622 detected.
Windows Hypervisor Platform accelerator is operational
```

guest `dumpsys SurfaceFlinger` 过滤后的实际 RenderEngine 行（`gpu-runtime.txt` 原文；其下大段 GL 扩展/ Skia 缓存等全量保留在文件）：

```text
 ------------RE GLES (Ganesh)------------
GLES: Google (Google Inc.), Android Emulator OpenGL ES Translator (Google SwiftShader), OpenGL ES 3.0 (OpenGL ES 3.0 SwiftShader 4.0.0.1)
...
RenderEngine supports protected context: 0
RenderEngine is in protected context: 0
RenderEngine shaders cached since last dump/primeCache: 97
RenderEngine chosen blur algorithm: KawaseDualFilterV2
RenderEngine LinearEffects (RuntimeEffects): 22
RenderEngine tracked buffers: 13
RenderEngine AHB/BackendTexture cache size: 13
```

判定：尽管 egl 初始化枚举到主机 NVIDIA GPU（vendor 10de / device 0x1b80），`-gpu auto` + no-window 实际选择的是**主机端软件光栅化**：GLES 走 `gles_swiftshader\libGLESv2.dll` / `libEGL.dll`（SwiftShader Indirect，`ForceSwiftshader=off` 只是未强制，最终自动仍选软渲），Vulkan 走 Lavapipe ICD `libvulkan_lvp.dll`；guest 的 GLES 字符串也直接显示 SwiftShader。**不是 host GPU 加速渲染，不是 GPU 直通。**`-gpu host`、`-gpu angle_indirect` 或其他模式本次未测，不推断其效果。CPU 加速（WHPX）与 GPU 软件路径是两回事。

### 4.7 显示、焦点、截图

```text
# wm size（wm-size-density.txt）
Physical size: 1080x2400
# wm density
Physical density: 420
```

`ui-focus.txt` 原文（桌面已真正拉起，不是只到 boot 属性）：

```text
  mCurrentFocus=Window{938ae2 u0 com.google.android.apps.nexuslauncher/com.google.android.apps.nexuslauncher.NexusLauncherActivity}
  mFocusedApp=ActivityRecord{68544237 u0 com.google.android.apps.nexuslauncher/.NexusLauncherActivity t7}
      topResumedActivity=ActivityRecord{68544237 u0 com.google.android.apps.nexuslauncher/.NexusLauncherActivity t7}
  ResumedActivity: ActivityRecord{68544237 u0 com.google.android.apps.nexuslauncher/.NexusLauncherActivity t7}
```

截图由 guest `adb -s emulator-5556 shell screencap -p /sdcard/emu17-screen.png` → `adb pull` 得到 `screen.png`（PNG 1080×2400，**1,391,971 B**，SHA-256 `370F46088FB3B4D0ADB19145C849A83DC31177EAED4754ADA3AB05D8CAE667CD`）。已人工查看：Pixel Launcher 主屏正常渲染，状态栏时间 8:29、电池充电图标、日期 `Wed, Dec 23`、Gmail/Photos/YouTube/Phone/Messages/Chrome 图标及搜索栏均清晰可见，无花屏/黑屏。原始设备截图仅作功能证据，不作色彩/帧率/GPU 性能测值。

![EMU-17 dsh_api37 冷启动后 Pixel Launcher 截图](screen.png)

---

## 5. 判定、口径与边界（不可省略）

### 5.1 冷启动判读

- **结论：Go（功能口径）**。独立 AVD `dsh_api37` 从 `-wipe-data` 首次开机到 `sys.boot_completed=1` 真实成功，ADB 在线、桌面可达、截图正常。Android 17/API 37 模拟器**可用**；不存在“API 37 镜像不可得”的退化情况。
- **本次测值：+213.5 s**（launch→首次观测，poll 约 5 s，实际间隔受 adb 往返影响，早期 adb 不可达轮询较长）。API 35 基线 **+69 s**（EMU-1）。本次是基线的 **约 3.1× / 多 144.5 s**，但实测条件不同：Android 版本/系统镜像、WebView、系统服务体量不同，且 API 37 这次是较重的 Google APIs 完整镜像，全程软件渲染、无窗口首次冷启动；测量时主机还同时运行原有 API 35 模拟器及其他成员任务。故这是**可复现的功能/耗时观测记录（单样本）**，不是受控性能基准，不能拆出“Android 17 比 15 慢多少”的因果或外推到其他硬件/镜像/热启动。
- 不是 G1 App 首启/首屏 30 s 实测；+213.5 s 不能写进 G1，也不能当用户可感知 App 启动耗时。冷启动仅证明运行环境可用；具体 WebView/引擎交互时延由后续 S-1/S-2 在各自口径下测。
- 只在 `-gpu auto`（实际软渲）、`google_apis` x86_64、Pixel 6 默认 AVD 下测得。hot boot、快照恢复、`aosp_atd` 轻量镜像、Play Store/ps16k 等未测，不预填。

### 5.2 性能/硬件 GPU 口径：不成立

- 实际 GPU 路径是 SwiftShader + Lavapipe **主机 CPU 软件渲染**（§4.6 原始日志），不是 host OpenGL/Direct3D 硬件加速；WHPX 只加速 guest CPU 执行。API 35 同一结论。因此本环境只适合**功能、兼容性、接口冒烟**，**不能作为硬件 GPU/帧率/渲染性能/图形兼容极限/S-6 体积内存/功耗或综合性能证据**，也不据此关闭任何性能门槛。
- 若后续需要硬件 GPU 口径，应另立任务实测 `-gpu host`/可用直通方案并记录原始主机日志、guest 渲染器与驱动，不在本卡预称。

### 5.3 arm64 / 真机口径：不替代、R4 不关闭

- 本机是 x86_64 宿主上的 x86_64 模拟器；主 ABI 是 x86_64。`ro.product.cpu.abilist=x86_64,arm64-v8a` 与 `libndk_translation.so`/`ro.enable.native.bridge.exec=1` 是配置层第二样本，说明 Android 17 镜像仍携带 NDK 翻译配置并对外列 arm64-v8a，但 t11 **没有验证任何 arm64 原生执行**；能否运行 arm64 .so/Node/N-API、哪些 syscall/JIT/指令边界不行，由 t5 的运行期探针落仓，本卡不预判。
- 即便翻译层功能实测可用，它仍是 x86_64 宿主翻译环境：**不能替代 arm64 真机 bionic 运行期、真实 CPU 性能/ISA、厂商 ROM 保活与后台限制、多档真实内存/体积、真实 WebView/系统集成**。R4（至少 1 台 arm64 真机，当前仍缺）**保持开放**。x86_64 模拟器可承担 S-1 功能冒烟/主流程/窄屏兼容与 S-2 模拟器口径，不承担 M5 真机矩阵与 S-5/S-6 真机结论。
- 用户已拍板 **D-4 minSdk=Android 12 / API 31**，安装/验证 Android 17 环境不等于提高 minSdk 或修改目标矩阵；决策与全仓配置同步仍按既定 t12/各归属执行，本卡不改。

### 5.4 对 S-1 / S-2 的可用口径（交接）

- 现有环境：**`emulator-5556`（dsh_api37）仍是 `device` 且 `sys.boot_completed=1`**，独立于 `emulator-5554`。S-1 如要扩 Android 17/API 37 + WebView `149.0.7827.5` 的兼容样本，可显式 `adb -s emulator-5556 ...` 并在自己会话内记录；S-2 的 x86_64 引擎功能验证也可用此实例或既有 API 35，**必须标明“模拟器口径”**。
- 但本卡**没有**跑 dist 冒烟、没有跑引擎、没有声称 S-1/S-2 完成；它们仍是各自 owner 的实测任务。模拟器实例是共享运行资源，后续成员切 wm/前台/安装包前自行协调，勿把测试结果记到本卡。若需复现全新首次开机才用 `emu17_boot.ps1` 默认 `-wipe-data`；日常保留数据启动不要带该参数，也勿重复跑脚本覆盖证据 `boot-timing.txt`/`screen.png`（可另存）。

### 5.5 Go / NoGo 结论表

| 口径 | 结论 | 依据 |
|---|---|---|
| API 37 镜像可得/安装 | ✅ Go | 列表实测 + 安装 exit0 + 安装后列出 `platforms/android-37.2`、`system-images/android-37.2/google_apis/x86_64` |
| 冷启动/ADB/桌面功能 | ✅ Go | boot +213.5 s、device、launcher focus、PNG 有效 |
| 模拟器功能补充环境（WebView 149 / API37） | ✅ 可用，待各 card 自测 | 实测版本 + 在线实例；本卡未测 S-1/S-2 |
| 硬件 GPU/性能/帧率/S-6 | ❌ 不成立 | 实际软件渲染；仅功能口径 |
| arm64 翻译运行期 | ⏸ 不在本卡结论内（仅配置属性样本） | 属性见 §4.4；无运行期测试；以 t5 为准 |
| 替代 arm64 真机 / 关闭 R4 | ❌ 不可 | x86_64 模拟器边界 §5.3 |

---

## 6. 遗留/未做与清理交接

1. **模拟器保持在线供后续使用**：结束时 `emulator-5556` device、`sys.boot_completed=1`；emulator PID 27604、qemu PID 34244（08:25:48 启动）。PID 仅快照，若会话重启/资源回收请以 `adb devices -l` 为准，不要误杀 5554 的 35528/34972。未停模拟器、未删 AVD/镜像/JDK。
2. 终止的只是第一次失败尝试（已核实无残留进程、清理自有锁）和第二次已跑完不自动退出的 PowerShell 包装进程 PID 23524；未对原有 emulator-5554/共享 adb server 进程做 kill/stop（adb server PID 33636 从 08:01:01 保持原样）。
3. `tools\dl21\` 是下载暂存（zip 与空解压暂存目录），不是运行时依赖；如需释放约 196 MB 可人工清理，不影响 `tools\jdk21`。便携 JDK 不会自动注入系统 PATH/JAVA_HOME，新 shell 须按 §2.2 进程内设置；未建任何系统级安装或管理员改动。
4. raw `sdkmanager-install.log` 是 UTF-16LE 控制字符原始流，`sdkmanager-install.printable.txt` 是去控制字符的派生可读副本；raw 列表文件保留原宽表。`boot-timing.txt` 是第二次干净运行的唯一计时原始记录；`emulator-boot.err.log` 0 B。
5. 未提交 git（按任务边界交队长集成）；本卡新增文件全部在 `repo/spike/evidence/EMU-17/`，看板在 repo 外另行同步。未改 D-4/R4/其他成员证据、脚本、构建产物。
6. 未测项：warm boot/快照、`-gpu host`/直通、arm64 运行期、WebView 页面/JS 兼容、x86_64 Node 引擎运行、App 启动时延/性能/内存/功耗、Play Store/ps16k/aosp_atd。均已明确不预填。

---

## 7. 证据文件清单（均在 `repo/spike/evidence/EMU-17/`）

| 文件 | 内容 | 性质 |
|---|---|---|
| `README.md` | 本报告 | 汇总 |
| `emu17_boot.ps1` | 冷启动+采集脚本（269 行；WHPX、`-wipe-data`、`-gpu auto`、独立 5556、不 kill-server） | 可复现脚本 |
| `sdkmanager-list.txt` / `.err.txt` | 安装前全量包清单（696 行、146,261 B）与 stderr（弃用提示） | 原始输出 |
| `sdkmanager-list-after-install.txt` / `.err.txt` | 安装后全量清单（146,687 B），证明新平台/镜像已登记 Installed | 原始输出 |
| `sdkmanager-install.log` / `.printable.txt` | 安装原始 UTF-16LE 流；派生去控制字符可读副本（含 Google 下载/解压行） | 原始 + 派生 |
| `avdmanager-create.log` | AVD 创建输出（`Auto-selecting single ABI x86_64` 等） | 原始输出 |
| `avdmanager-list-avd.txt` | AVD 注册与目标/ABI | 原始输出 |
| `emulator-version.txt` | emulator `-version` 输出（37.3.10.0 build 16970787 / gfxstream） | 原始输出 |
| `accel-check.txt` | `emulator -accel-check`（WHPX usable，exit0） | 原始输出 |
| `boot-timing.txt` | 干净冷启动时间线（38 行，最终 +213.5 s） | 原始计时 |
| `emulator-boot.log` / `emulator-boot.err.log` | emulator `-verbose` 主机运行日志（含 GPU/WHPX/QEMU argv）；stderr 空 | 原始日志 |
| `getprop-selected.txt` / `getprop-full.txt` | guest 精选属性 / 全量 `getprop` | 原始输出 |
| `getprop-native-bridge.txt` | ABI + NDK 翻译桥专节原行（t5 第二样本） | 原始输出 |
| `getenforce.txt` | SELinux `Enforcing` | 原始输出 |
| `webviewupdate.txt` / `packages-webview-chrome.txt` | `dumpsys webviewupdate` 全量；相关包名 | 原始输出 |
| `wm-size-density.txt` | 1080x2400 / density 420 | 原始输出 |
| `gpu-runtime.txt` | guest EGL/Vulkan/OpenGL 属性 + SurfaceFlinger RenderEngine 过滤输出 | 原始输出 |
| `ui-focus.txt` | 当前焦点/恢复的 NexusLauncherActivity | 原始输出 |
| `device-info.txt` | 脚本汇总：上述原始采样值 + 日志相关行 + 截图字节数（15,752 B） | 汇总原始快照 |
| `screen.png` | guest 截屏 PNG 1080×2400，1,391,971 B，SHA-256 `370F…67CD` | 原始图像 |

— 完 —
