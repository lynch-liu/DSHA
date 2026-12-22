# EMU-1 · 本机能用的安卓运行环境 · Evidence

> **状态：🔶 条件性结论 —— 路径①（x86_64 模拟器）判定「沙箱内 NoGo / 沙箱外大概率 Go」，唯一受阻点已定位并给出解除条件与一键验证脚本；路径②（arm64 宿主跑 arm64 镜像）NoGo（确定，无需再测）；路径③（远程/外接 adb）当前 NoGo（无可连设备）。**
> 执行人：native1（构建机 / 原生线）· 执行时间 2026-12-22 23:50 → 2026-12-23 00:35（Asia/Shanghai，+08:00）
> 对应卡片：`EMU-1`（共享任务 t1 · attempt 2）· 关联看板 R4 / S-1 / S-2 / T001-X64
> **诚实声明**：`sys.boot_completed`、boot 耗时、adb 可见性、GPU 渲染模式 **均未实测**（模拟器进程在本沙箱内无法启动，见 §4.3）。本文不写任何"已通过"的启动结论；已实测项与未实测项在 §5 分列。

---

## 0. 结论摘要（三条路径）

| # | 路径 | 判定 | 关键事实（实测） |
|---|---|---|---|
| 1 | **x86_64 Android 模拟器** | 🔶 **沙箱内 NoGo / 沙箱外条件性 Go** | WHPX 可用（`WHvCreatePartition` 成功）；`emulator 37.1.12 (build_id 17269585)` 已装；`system-images;android-35;google_apis;x86_64`（1658 MB）已下载并解包；AVD `dsh_x86_64` **创建成功**；`emulator -accel-check` 三连败于**无法打开自建临时目录**（access denied），根因是 **DSH 文件沙箱（workspace-write）**，不是虚拟化缺失。 |
| 2 | **Windows-on-ARM 路线 / arm64 guest** | ⛔ **NoGo（确定）** | 宿主架构 `AMD64`（`PROCESSOR_ARCHITECTURE=AMD64`，i7-10700KF），非 Windows on ARM；Google 的 arm64 guest 支持只在 WoA 宿主（发行包 `emulator_windows_aarch64-17269585.zip`）+ Arm64 Hyper-V 上。**⇒ 本机模拟器跑不了 arm64-v8a 二进制，因此不能直接承载 T001 产出的 arm64 `libnode.so`。** |
| 3 | **远程 / 外接 adb** | ⛔ **当前 NoGo（无可连设备）** | `Get-PnpDevice -PresentOnly` 无 ADB Interface / Android 设备；`adb kill-server && start-server && devices -l` → `List of devices attached`（空）；adb 链路本身正常（daemon 起在 `127.0.0.1:5037`）；本机 WLAN `192.168.31.113/24`，对 `/24` 全段扫 5555 无一应答。 |

**本次推翻 / 修正的看板前提（3 条，重要）**

1. ❌「BIOS VT-x 关闭」→ ✅ **VT-x 实际在用**：`HypervisorPresent=True` + `hypervisorlaunchtype=Auto` + WSL2/`vEthernet (WSL)` 运行中 + WHPX API 实测可用。WMI 的 `VirtualizationFirmwareEnabled=False / SLAT=False` 是「已被 hypervisor 占用」时的典型**假阴性**。
2. ❌「无 WHPX API（`Get-WindowsOptionalFeature HypervisorPlatform` 报 0xc0040009）」→ ✅ 该错误码是**沙箱内 DISM 不可用**，不是功能缺失；`WinHvPlatform.dll` 在位且 `WHvCreatePartition` 返回有效句柄。
3. ❌「dl.google.com 走 TLS 失败，需找镜像」→ ✅ **是沙箱内 schannel 的问题**（连 `www.baidu.com` 都失败、报 `SEC_E_NO_CREDENTIALS`）。用 Python（OpenSSL）直连 `dl.google.com` **TLSv1.3 握手成功**，实测 ~11 MB/s 下载了 1.66 GB 镜像，无需镜像/代理。

---

## 1. 目的

回答：**R4「无安卓运行环境」能否在本机关闭？** 具体三问 ——
1. x86_64 模拟器能否装起来、`-accel-check` 结果、能否 `sys.boot_completed=1`、adb 是否可见、是否只能软件渲染；
2. 本机能否跑 arm64 镜像（决定"能否直接用模拟器跑 T001 的 arm64 libnode"，即 S-2 与 T001-X64 的路线选择）；
3. 有没有可连的实体/网络设备（USB adb / 无线调试 5555）。

---

## 2. 环境（2026-12-22 深夜实测）

### 2.1 宿主

| 项 | 实测值 |
|---|---|
| OS | Windows 11 家庭版 中国单语言 (`MUILanguage=zh-CN`) `10.0.22622` / **Build 22622** / 64-bit |
| CPU | `Intel(R) Core(TM) i7-10700KF CPU @ 3.80GHz`（`Manufacturer=GenuineIntel`），20 逻辑处理器；`NumberOfCores` 见 WMI |
| 内存 / 磁盘 | 31.88 GB（可见 32634 MB）；C: 空闲 **451 GB**；F: 空闲 **294 GB** |
| GPU | `NVIDIA GeForce GTX 1080`（驱动 32.0.15.8195，2026-10-25）+ `GameViewer Virtual Display Adapter`（虚拟显示，注意可能干扰枚举） |
| 机型 | ASUS System Product Name（自组机）；BIOS 1202（2020-03 发布，2024-11 更新） |
| 宿主架构 | **AMD64**（非 ARM64） |

### 2.2 虚拟化实测值（EMU-1 核心证据）

| 探测 | 方式 | 实测结果 |
|---|---|---|
| BIOS 虚拟化标志 | `Get-CimInstance Win32_Processor` | `VirtualizationFirmwareEnabled=False`、`SecondLevelAddressTranslationExtensions=False`、`VMMonitorModeExtensions=False` |
| 是否已在 hypervisor 下 | `Win32_ComputerSystem.HypervisorPresent` | **True** |
| 虚拟机监控启动类型 | `bcdedit /enum {current}`（实测可读） | **`hypervisorlaunchtype  Auto`** |
| hypervisor 相关服务 | `Get-Service` | `hvhost` Running、`vmcompute` Running、`LxssManager` Running、`WslService` Running、`MDCoreSvc` Running、`vmms` Stopped、`HNS` Running |
| 已存在的虚拟机网络 | `Get-NetIPAddress` | **`vEthernet (WSL) 172.21.48.1/20`** ⇒ WSL2 正在用 Hyper-V 隔离 |
| WHPX 组件 | 文件存在性 | `WinHvPlatform.dll` True、`WinHvEmulation.dll` True、`vmcompute.exe` True、`hvservice.sys` True |
| **WHPX 运行时直测** | Python ctypes 调 `WinHvPlatform.dll` | `WHvGetCapability(HypervisorPresent)` → **1**；`MaximumVpCount` → **767**；**`WHvCreatePartition()` → rc 0x0 + 有效句柄** |
| 「无 WHPX API」原判断 | `Get-WindowsOptionalFeature -Online -FeatureName HypervisorPlatform` | 报 **0xc0040009**（`STATUS_...`）——**沙箱内 DISM 不可用的假象**（`bcdedit` 同参数却成功），不作为功能缺失依据 |

> 判读：`VirtualizationFirmwareEnabled=False` 与 `HypervisorPresent=True` 同时出现时，前者不可信（SMT/已运行 hypervisor 场景的已知假阴性）。**本机 hypervisor 在跑且 WHPX 可用**，x86_64 模拟器加速的前置条件成立。

### 2.3 工具链现状

| 组件 | 实测 |
|---|---|
| Android SDK（原始） | `C:\Users\ishan\AppData\Local\Android\Sdk`：build-tools 37.0.0 / platforms android-37.2 / platform-tools（**adb 1.0.41，Version 37.0.3-16887417**）/ cmdline-tools\latest / ndk(android-ndk-r30) / licenses。**原本无 `emulator` 目录、无 `system-images`** |
| emulator（本卡新增） | **37.1.12 (build_id 17269585)**，解包到 `C:\LOCAL\DSHA\tools\asdk\emulator\`（105,302,575 B 的 zip，21 s 下完）与 `C:\LOCAL\DSHA\tools\aroot\sdk\emulator\` |
| system-images（本卡新增） | `system-images;android-35;google_apis;x86_64`：`x86_64-35_r09.zip` **1,658 MB**，~11 MB/s，解包 19 s（bsdtar）→ `C:\LOCAL\DSHA\tools\asdk\system-images\android-35\google_apis\x86_64\`（`abi.type=x86_64`、`system-image.tag=google_apis`、2048 MB） |
| AVD（本卡新增） | **`dsh_x86_64` 创建成功**，位于 `C:\Users\ishan\.android\avd\`（dsk+ini 各 12 MB 稀疏文件）；另有历史 `dsh_spike_x86_64`（前次 attempt 遗留） |
| JDK（`PATH` 里没有） | `C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2`（Temurin 21.0.13 LTS）——`sdkmanager/avdmanager` 需显式设 `JAVA_HOME`（全盘首次搜索 `java.exe` 无果，因为不在 PATH，只在 `tools\jdk21` 与 Android Studio 目录下） |
| Python | **`C:\Users\ishan\AppData\Local\Programs\Python\Python312\python.exe` 3.12.10（MSC v.1943, AMD64）**；`C:\Users\ishan\AppData\Local\Microsoft\WindowsApps\python.exe` 是 Store stub（**无任何输出，勿用**，脚本里必须写绝对路径） |
| Node / pnpm / NDK r30 / CMake 3.22.1 | 见 §0 之前的 T001 记录（本卡未复测，不在范围） |
| 网络出网 | 普通 TCP 出网正常（`Test-NetConnection dl.google.com:443` TcpTestSucceeded=True）；系统代理 `ProxyEnable=1, ProxyServer=127.0.0.1:15715`（winhttp 为 Direct） |

---

## 3. 执行命令（索引）

```powershell
# 3.1 虚拟化 / OS 事实
Get-CimInstance Win32_ComputerSystem | Select HypervisorPresent
Get-CimInstance Win32_Processor | Select VirtualizationFirmwareEnabled,SecondLevelAddressTranslationExtensions
& C:\WINDOWS\System32\bcdedit.exe /enum {current}          # hypervisorlaunchtype Auto
Get-Service hvhost,vmcompute,LxssManager,WslService,MDCoreSvc,vmms,HNS

# 3.2 WHPX 直测（ctypes，见 §4.1 原始输出）
& <python312> $env:TEMP\p1.py      # WHvGetCapability + WHvCreatePartition + TLS 探测

# 3.3 下载通道分层（schannel vs OpenSSL）
curl.exe -sS -I https://dl.google.com/android/repository/...   # SEC_E_NO_CREDENTIALS
& <python312> -c "import ssl,socket; ...握手测试..."            # TLSv1.3 OK

# 3.4 取包 + 解包（Python urllib + 系统 tar.exe）
& <python312> $env:TEMP\dl_emu.py  <URL> <dest>
tar.exe -xf C:\LOCAL\DSHA\tools\asdk\dl\x86_64-35_r09.zip -C C:\LOCAL\DSHA\tools\asdk

# 3.5 sdkmanager / avdmanager（需先设 JAVA_HOME）
$env:JAVA_HOME="C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2"; $env:Path="$env:JAVA_HOME\bin;$env:Path"
& "$Sdk\cmdline-tools\latest\bin\avdmanager.bat" list target
& "$Sdk\cmdline-tools\latest\bin\avdmanager.bat" create avd -n dsh_x86_64 -k "system-images;android-35;google_apis;x86_64" -d pixel_6 -c 80M -p 512M --force

# 3.6 模拟器（三次尝试，均败于临时目录）
& C:\LOCAL\DSHA\tools\asdk\emulator\emulator.exe -accel-check
& C:\LOCAL\DSHA\tools\asdk\emulator\emulator.exe -accel-check        # ANDROID_TMP/AUTH/LOGS/AVD/SDK_HOME -> workspace
$env:ANDROID_TMP="C:\LOCAL\DSHA\tools\emutmp"                        # owner-only DACL 后再试

# 3.7 路径③：adb / USB / 局域网
Get-PnpDevice -PresentOnly | Where FriendlyName -match 'ADB|Android|USB'
& $Sdk\platform-tools\adb.exe kill-server; & ...adb.exe start-server; & ...adb.exe devices -l
# /24 端口 5555 并发扫描（Python socket，见 §4.6）
```

---

## 4. 原始输出（逐段摘录，未加工）

### 4.1 WHPX 直测（决定性）

```
WHvGetCapability code=0 (HypervisorPresent) ret=1 written=4 val=1
WHvGetCapability code=1 (MaximumVpCount) ret=1 written=8 val=767
WHvGetCapability code=9 (ProcessorFeatures) ret=-2143878400 written=0
WHvCreatePartition rc=0x0 part=0x664
open \\.\WHvGlobalController rc 0 gle 2
Get-CimInstance Win32_OptionalFeature HypervisorPlatform -> no rows
Win32_ComputerSystem : Name=SHANGCANPC Manufacturer=ASUSTeK COMPUTER INC. Model=System Product Name TotalPhysicalMemory=34220462080
Win32_Processor      : Name=Intel(R) Core(TM) i7-10700KF CPU @ 3.80GHz Manufacturer=GenuineIntel Architecture=9
services             : Hyper-V Host Compute Service=Running; Hyper-V VM Marp...=Running; LxssManager=Running; WslService=Running; vmms=Stopped
vEthernet (WSL) : 172.21.48.1/20
TLS OK TLSv1.3 dl.google.com:443 (www.googleapis.com)
TLS OK TLSv1.2 www.baidu.com:443
TLS OK TLSv1.3 github.com:443
TLS OK TLSv1.3 mirrors.tuna.tsinghua.edu.cn:443
TLS OK TLSv1.2 services.gradle.org:443
TLS FAIL proxy.golang.org:443 timed out
TLS FAIL dl.google.cn:443 getaddrinfo failed
```

### 4.2 下载通道分层（schannel 全挂 / OpenSSL 全通）

```
# Invoke-WebRequest（沙箱内）
FAIL Invoke-WebRequest -> 基础连接已经关闭: 接收时发生错误。      # 对 dl.google.com 与 www.baidu.com 都一样
FAIL curl.exe: (000)
# curl.exe 显式错误
curl: (35) schannel: AcquireCredentialsHandle failed: SEC_E_NO_CREDENTIALS (0x8009030E)
# git 同样
git ls-remote https://github.com/git/git -> fatal: unable to access ... (schannel)
# Python（OpenSSL）
OK TLSv1.3 dl.google.com:443
OK TLSv1.3 mirrors.tuna.tsinghua.edu.cn:443  OK TLSv1.3 mirrors.aliyun.com:443
OK TLSv1.2 maven.aliyun.com:443  OK TLSv1.3 github.com:443  OK TLSv1.2 services.gradle.org:443
```

实际取包（Python urllib，直连 dl.google.com，无代理无镜像）：

```
attempt https://dl.google.com/android/repository/emulator_windows_x64-17269585.zip -> 200 chunked=True
got 105302575 bytes  <- 21 秒
attempt https://dl.google.com/android/repository/sys-img/google_apis/x86_64-35_r09.zip -> 200 chunked=True
1658 MB  <- 约 150 秒（后台任务，完成）
```

### 4.3 模拟器启动受阻（唯一受阻点，三次原始报错）

```
# 尝试 1（默认 %TEMP% = 沙箱重定向目录）
FATAL        | emuglConfig_getAngleInfoCpp: Failed creating temp dir for angle_file_name 'EGLDriver.dll': Failed to resolve user path 'angle': Failed to init global settings directory

# 尝试 2（同上，另一入口路径）
FATAL        | Failed to resolve user paths: Failed to prepare emulator temporary directory 'C:\Users\ishan\AppData\Local\Temp\dsh-cSWJR8': Failed to open created directory 'C:\Users\ishan\AppData\Local\Temp\dsh-cSWJR8': 拒绝访问。 . Ensure the directory is owned by the current user with owner-only write permissions and sufficient disk space, or set ANDROID_TMP to a writable private directory.

# 尝试 3（ANDROID_TMP 指向工作区内、DACL 已改成"仅属主可写"的目录）
#   目录 ACL（icacls 实测）：C:\LOCAL\DSHA\tools\emutmp  SHANGCANPC\ishan:(F)
#                                              Mandatory Label\Low Mandatory Level:(I)(OI)(CI)(NW)
WARNING | On windows boot animation slows down boot time significantly. It has been disabled by default. ...
FATAL        | Failed to resolve user paths: Failed to prepare emulator temporary directory 'C:\LOCAL\DSHA\tools\emutmp': Failed to open directory 'C:\LOCAL\DSHA\tools\emutmp': 拒绝访问。 . Ensure the directory is owned by the current user with owner-only write permissions and sufficient disk space, or set ANDROID_TMP to a writable private directory.
```

版本与可执行性本身没问题：

```
Android emulator version 37.1.12.0 (build_id 17269585) (CL:N/A)
Copyright (C) 2006 The Android Open Source Project
```

### 4.4 AVD 创建成功（说明工具链与镜像都到位）

```
=== AVD create (real HOME) ===
[AVD]: Created avd 'dsh_x86_64' in 'C:\Users\ishan\.android\avd'.
[AVD]: Selected CPU: x86_64
[AVD]: Available memory (MB): 2048, available storage: 53144 MB, available RAM: 2048 MB.

=== avdmanager list avd ===
    Name: dsh_spike_x86_64        Path: C:\Users\ishan\.android\avd\dsh_spike_x86_64.avd
    Name: dsh_x86_64              Path: C:\Users\ishan\.android\avd\dsh_x86_64.avd
```

生成目录内容（`C:\Users\ishan\.android\avd\`）：`dsh_x86_64.avd\`（`dsh_x86_64.avd` 12 MB + `dsh_x86_64.ini` 12 MB 稀疏文件）、`dsh_x86_64.ini` 等。

### 4.5 沙箱能力边界（三条独立证据）

| 操作 | 结果 |
|---|---|
| 向 `C:\Users\ishan\AppData\Local\Android\Sdk\EMU1-PROBE.txt` 写文件（SDK 在 workspace 外） | ❌ `Access to the path ... is denied.` |
| 把工作区内目录的 ACL 改掉（`icacls /inheritance:r /grant:r "<SID>:(OI)(CI)F"`） | ❌ 退出码 5（拒绝访问）；`SetFileSecurity` 在已存在继承树上不可用 |
| 由沙箱进程直接写工作区外的 AVD 目录（`C:\Users\ishan\.android\`） | ⚠️ avdmanager（Java 子进程）**写成功了**，说明"我的 HOME 的 .android"可写；但 emulator 对**临时目录**要求的额外权限（打开目录 + 设置 owner-only DACL / 完整性标签）被拒 |
| `git.exe`（PATH 上有 `C:\Program Files\Git\cmd\git.exe`）执行 `git ls-remote https://github.com/git/git` | ❌ `Program 'git.exe' failed to run: Access is denied.`（与 schannel 问题叠加，故本卡不走 git clone） |
| Python 在 `$env:TEMP`（重定向到 `C:\Users\ishan\AppData\Local\Temp\dsh-cSWJR8\`）写脚本并执行 | ✅ 可用（本卡所有探针脚本都放这里） |
| 单条 pwsh 命令时长上限 | 约 150 s 后转后台（长任务用后台任务 + 轮询，或拆步） |

### 4.6 路径③（adb / USB / 局域网）原始输出

```
### USB / PnP Android devices ###   （-PresentOnly，过滤 ADB|Android|Phone|MTP|Composite|USB）
OK     HIDClass      USB Input Device (xN)
Error  USB           Unknown USB Device (Port Reset Failed)
OK     USBDevice     AURA LED Controller
OK     System        Composite Bus Enumerator
OK     USB           Generic USB Hub / Intel(R) USB 3.1 eXtensible Host Controller - 1.10 (Microsoft) / USB Root Hub (USB 3.0) / USB Composite Device (x3)
OK     SCSIAdapter   USB Attached SCSI (UAS) Mass Storage Device
OK     USBDevice     Generic Billboard Device
（无 "ADB Interface"、无 "Android"、无 Android USB Debugging / OEM 驱动条目）

### adb devices (fresh server) ###
* daemon not running; starting now at tcp:5037
* daemon started successfully
List of devices attached
                       <- 空

### TCP listeners ###
127.0.0.1  5037  pid 21408

### LAN IPv4 ###
vEthernet (WSL) 172.21.48.1/20      WLAN 192.168.31.113/24      vgate0 172.30.255.134/32

### /24 扫描 5555 + .142 常见端口（Python socket，0.35 s 超时）###
（无输出行 = 无端口开放）
scan done

### 邻居表（WLAN，Reachable）###
192.168.31.1 / .30 / .91 / .95 / .134   （.142/.174/.112 为 Probe）
```

---

## 5. 判定（Go / NoGo）

### 5.1 已实测判定

| 判定项 | 结论 | 依据 |
|---|---|---|
| 本机虚拟化能力 | **具备（Go）** | §4.1：HypervisorPresent=True、hypervisorlaunchtype=Auto、WSL2 在跑、`WHvCreatePartition` 成功、`MaximumVpCount=767` |
| `emulator -accel-check` 结果 | **未取得（NoGo 于本沙箱）** | §4.3：进程在读取加速状态之前即因临时目录 FATAL 退出 |
| 工具链完整性（emulator + x86_64 google_apis 镜像 + AVD） | **齐备（Go）** | §2.3、§4.4：版本 37.1.12、镜像解包成功、`dsh_x86_64` 创建成功 |
| 下载通道 | **无需镜像/代理（Go）** | §4.2：Python+OpenSSL 直连 dl.google.com TLSv1.3，实测 11 MB/s |
| arm64 guest 路线 | **NoGo（确定）** | §2.1 宿主 AMD64；Google 无 x64 Windows 宿主的 arm64 guest 支持（arm64 guest 走 `emulator_windows_aarch64` + WoA） |
| 远程/外接 adb | **NoGo（当前无设备）** | §4.6 |

### 5.2 **未实测**项（不得引用为通过；留给 §6 的一键脚本）

- `sys.boot_completed=1` 是否达成；冷启动耗时；`adb devices` 是否出现 `emulator-5554`；GPU 模式（host / `swiftshader_indirect`）与是否卡顿；WebView 提供方与 Chromium 版本；`ro.product.cpu.abilist`。
- 原因：模拟器无法在 DSH workspace-write 沙箱内启动（§4.3/§4.5）。**判定倾向"沙箱外可 Go"**的依据是：加速与工具链两项硬前置均已实测通过，且唯一报错与虚拟化/镜像无关（是文件系统权限），属于可绕开的环境限制而非技术不可行。

### 5.3 对下游卡片的直接影响

| 卡片 | 影响 |
|---|---|
| S-1 主体（WebView 主链路/窄屏/Chromium 矩阵） | 一旦 §6 跑通，**可立即用本机 x86_64 模拟器开测**（google_apis 镜像自带 Android System WebView，Chromium 版本较新，够跑静态冒烟 + 主链路 + 窄屏；**国产 ROM/Chromium 矩阵仍需真机**） |
| S-2（bionic 起引擎，依赖 T001 arm64 libnode） | **模拟器不能直接替代**：路径②已判 NoGo。除非 §7-O3（x86_64 镜像的 ARM 翻译）验证可行，否则 S-2 仍压真机 |
| T001-X64（x86_64 libnode，为模拟器配套） | **前置成立**：模拟器镜像是 x86_64 + API 35（glibc→bionic API 21+ 足够），可继续；建议 target API 35 x86_64 |
| S-3 / S-4 / S-5 / S-6 | S-3/S-4/S-5 若 S-2 Go 则模拟器可做部分；S-6 体积内存按 plan 要求真机档位，模拟器数据不能充当 |
| R4（真机未接） | 从「唯一硬缺口」降级为「**部分可自闭环 + 真机仍需要（arm64 + 国产 ROM + 矩阵）**」；解除条件见 §6 |

---

## 6. 解除条件与一键验证（推荐的下一步动作）

**解除条件**：在有完整用户桌面会话权限的**普通 PowerShell**（非 DSH workspace-write 沙箱；不需要管理员）里跑本目录的脚本，约 3–6 分钟给出决定性答案。emulator、镜像、AVD **都已就位**，脚本会自动跳过下载。

```bat
:: Win+R / 开始菜单 → powershell（用户 ishan），粘贴运行；输出写到本目录
powershell -NoProfile -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\evidence\EMU-1\emu1_boot.ps1"
```

```bat
:: 可选参数
powershell -NoProfile -ExecutionPolicy Bypass -File "...\emu1_boot.ps1" -Gpu swiftshader_indirect -BootTimeoutSec 420
powershell -NoProfile -ExecutionPolicy Bypass -File "...\emu1_boot.ps1" -SkipStart   :: 已在跑，只补采集
powershell -NoProfile -ExecutionPolicy Bypass -File "...\emu1_boot.ps1" -Shutdown     :: 收工关模拟器
```

> **必须带 `-ExecutionPolicy Bypass`**：本机执行策略 Scope 全为 `Undefined`（有效值 Restricted），直接 `& "…\emu1_boot.ps1"` 会被拦：「无法加载文件 …，因为在此系统上禁止运行脚本」（实测）。另外 **`pwsh.exe`（PowerShell 7）不在 PATH**，请用 `powershell.exe`（5.1）；脚本本身已通过纯 ASCII 与 `-File` 早退路径的解析验证（用不存在的 SDK 根运行 → 打印 FATAL 并 `exit 2`，证明全文件语法可解析）。

脚本做四件事并把原始日志落到本目录：① `emulator -accel-check` → `accel-check.txt`；② 冷启动 `-no-window -no-snapshot-save -no-boot-anim` → `emulator-boot.log`；③ 轮询 `sys.boot_completed` 并计时 → `boot-timing.txt`；④ `adb devices -l`、`getprop ro.product.cpu.abilist`、`dumpsys webviewupdate`、`screencap` → `props.txt` / `screen.png`。

**判定阈值（写死在脚本输出里，供回填本文件 §5.2）**

- Go：`accel-check` 报告 WHPX/Hyper-V 可用 **且** `sys.boot_completed=1` **且** `adb devices` 出现 `emulator-5554`（冷启动 ≤ 300 s）。
- 条件 Go：仅 `-gpu swiftshader_indirect` 能起（软件渲染，主链路可测、性能类用例 S-6 不可用）。
- NoGo：`accel-check` 报 hypervisor 不可用，或 300 s 起不来 / 反复重启 / GPU 崩溃 ⇒ 回到路径③（真机 / 云真机），并把该日志贴回本 §6。

---

## 7. 遗留 / 开放问题

| # | 事项 | 说明 / 下一步 |
|---|---|---|
| O1 | **沙箱外冷启动实测未完成** | EMU-1 唯一未闭合项。需要一次非沙箱执行（§6），或由具备 `danger-full-access` 的会话代跑 |
| O2 | GPU 模式未知 | 本机有 GTX 1080 + `GameViewer Virtual Display Adapter` 虚拟显示；若 host GPU 崩溃，用 `-gpu swiftshader_indirect` |
| O3 | **x86_64 镜像的 ARM 翻译能否 dlopen arm64 `libnode.so`** | 决定"模拟器能否部分顶替 S-2"。§6 脚本已采集 `ro.product.cpu.abilist`；若含 `arm64-v8a`（google_apis 镜像的 libndk_translation），再试 push arm64 hello-addon。**先验假设，未证实** |
| O4 | 模拟器不覆盖的用例 | 国产 ROM 保活/后台限制（S-5）、真机档位体积内存（S-6）、Chromium 版本矩阵、arm64 ABI（S-2）——这些**必须真机**，R4 不能只靠模拟器关闭 |
| O5 | 若希望沙箱内跑模拟器 | 需要放开的权限：在工作区外（或工作区内）创建目录并能 `CreateFile(DELETE|WRITE_DAC|WRITE_OWNER)` + 设置完整性标签 —— 即 `SetSecurityInfo`（实测 `icacls /reset` 返回 5）。建议 DSH 侧给"安卓模拟器"类任务开一个允许 `%LOCALAPPDATA%\Android` + 目录 ACL 操作的预设，或允许单次 `danger-full-access` |
| O6 | 工作区遗留目录（可清理） | 本卡实验产物：`C:\LOCAL\DSHA\tools\andemu`、`emutmp`、`emuavd`、`emuuser`、`aroot\{sdk,tmp,avd,user}`、`asdk\dl\*.zip`（约 1.8 GB 压缩包）。**建议保留 `tools\asdk\emulator` 与 `tools\asdk\system-images`（沙箱外脚本要用），zip 包可删**；另 `C:\Users\ishan\.android\avd\` 有 `dsh_spike_x86_64`（前次 attempt 遗留）与本次 `dsh_x86_64` |
| O7 | cmdline-tools 无自带 JRE | 全盘无 PATH 上的 `java.exe`；实际 JDK 在 `C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2`（Android Studio 目录内也有一份）。脚本与文档里调用 `sdkmanager/avdmanager` 必须显式设 `JAVA_HOME`（本卡已验证可行） |
| O8 | 共享任务台账不一致 | 成员 `native1` 的 `activity=completed/idle`，但共享任务 t1/t4/t8 仍显示 `in_progress/claimed` 并挂在我的名字下（t1 另有 attempt 2 在执行）。请 captain 核对台账，避免调度误判 |

---

## 8. 本目录文件

| 文件 | 内容 |
|---|---|
| `README.md` | 本文（EMU-1 判定 + 证据） |
| `emu1_boot.ps1` | 沙箱外一键：accel-check + 冷启动 + boot_completed 计时 + adb/props/截图采集（纯 ASCII，PowerShell 5.1 / 7 通用） |

> 关联既有记录：`spike/evidence/S-1/README.md`（设备侧 hello-addon 用例模板，等本卡 Go 后可在模拟器上跑 O3 分支）、`docs/environment-requirements.md` §6（本卡新增「安卓运行环境」小节）。
