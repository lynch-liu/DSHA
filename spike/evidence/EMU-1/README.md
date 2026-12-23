# EMU-1 · 本机能用的安卓运行环境 · Evidence

> **状态：✅ Go（功能口径，真实非沙箱冷启动已闭合）—— x86_64 Android 15（API 35）模拟器在 2026-12-23 07:58:37 +08 冷启动，`sys.boot_completed=1` 于 07:59:46 观测到（+69 s）；adb 可见 `emulator-5554`；`emulator -accel-check` 报 `WHPX(10.0.22622) is installed and usable.`。**
> **口径限制：CPU 由 WHPX 加速；图形是软件渲染（`-gpu auto` 实际落到 GLES SwiftShader / Vulkan Lavapipe），不是硬件 GPU 通过，也没有测 `-gpu host`。因此只支持功能口径（S-1-EMU / S-2-EMU 可按模拟器口径开工），性能/体积数据、arm64 ABI 运行期、国产 ROM 保活、多档体积内存不能由它替代。**
> 执行人：native1（构建机 / 原生线）· 第一版实测 2026-12-22 23:50 → 2026-12-23 00:35；第二波重建与冷启动 2026-12-23 07:51 → 08:03（均为 Asia/Shanghai）· 共享任务 `t1`（attempt 1，attempt_id `bb8e76c9-bfcc-49dd-ae5d-202b19bb7a6e`）
> 对应卡片：`EMU-1`（收口）· 关联看板 R4 / S-1 / S-2 / T001-X64

---

## 0. 结论摘要（三条路径）

| # | 路径 | 判定 | 关键事实（以本机实测为准） |
|---|---|---|---|
| 1 | **x86_64 Android 模拟器（WHPX）** | ✅ **Go（功能口径）** | 重建后冷启动成功：`accel-check` exit 0、WHPX usable；新 AVD 首次冷启动 +69 s 见 `sys.boot_completed=1`；`adb devices -l` 为 `emulator-5554 device ...`；Android 15 / API 35，1080×2400 @420 dpi，系统 WebView `124.0.6367.219`。GPU 为软件渲染 SwiftShader/Lavapipe，不是 host GPU。 |
| 2 | **原生 arm64 guest / Windows-on-ARM 路线** | ⛔ **NoGo（确定）** | 宿主是 `AMD64`（i7-10700KF），不是 Windows on ARM；不可能在本机开原生 arm64 Windows 模拟器 guest。本次 x86_64 guest 的 `ro.product.cpu.abilist` 实测为 `x86_64,arm64-v8a`，只说明镜像暴露了 ARM 翻译兼容列表；本卡没有验证翻译层能否运行 arm64 libnode。**模拟器不能替代真机 arm64 ABI 运行期结论。** |
| 3 | **远程 / 外接 adb** | ⛔ **无外部真机（与本次模拟器无关）** | 第一波实测无 USB ADB 设备、`/24` 无 5555 在线设备；本次未重新扫网。本次新增的在线设备仅是本机模拟器 `emulator-5554`，不是真机。 |

**必须随结论保留的三项替代边界（R4 仍不关闭）**

- **arm64 ABI 运行期**：本次可用镜像是 x86_64；`abilist` 含 `arm64-v8a` 不等于已实测 arm64 bionic 运行期。T001 的 arm64 `libnode.so` 不能在 x86_64 模拟器上当作原生 ABI 验收；S-2 模拟器口径走 T001-X64 第二 ABI，真机 arm64 运行期仍需 ≥1 台 arm64 真机。
- **国产 ROM 保活 / 后台限制**：google_apis AOSP/GMS 镜像不含国产 ROM 的厂商省电、自启、后台冻结策略，S-5 必须真机。
- **多档体积 / 内存**：模拟器是固定虚拟硬件与虚拟存储，不能代表真机档位的存储、RAM、性能，S-6 及性能类数据必须真机。

---

## 1. 目的

回答：**R4「无安卓运行环境」能否在本机关闭？** 具体三问 ——
1. x86_64 模拟器能否装起来、`-accel-check` 结果、能否 `sys.boot_completed=1`、adb 是否可见、实际 GPU 渲染模式；
2. 本机能否跑原生 arm64 guest（决定能否直接用模拟器跑 T001 的 arm64 libnode，即 S-2 与 T001-X64 的路线选择）；
3. 有没有可连的实体/网络设备（USB adb / 无线调试 5555）。

---

## 2. 环境与重建后的真实工具链

### 2.1 宿主（第一波实测，未变）

| 项 | 实测值 |
|---|---|
| OS | Windows 11 家庭版 中国单语言 `10.0.22622` / Build 22622 / 64-bit |
| CPU | `Intel(R) Core(TM) i7-10700KF CPU @ 3.80GHz`，20 逻辑处理器 |
| 内存 / 磁盘 | 31.88 GB（可见 32634 MB）；第一波 C: 空闲 451 GB |
| GPU | `NVIDIA GeForce GTX 1080` + `GameViewer Virtual Display Adapter`；本次 emulator 日志探测到 host GPU `vendor id 10de device id 0x1b80` |
| 宿主架构 | **AMD64**（非 ARM64） |
| 虚拟化 | `HypervisorPresent=True`、`hypervisorlaunchtype=Auto`、WSL2 在跑；第一波 `WHvCreatePartition()` 直测 rc 0；本次 `emulator -accel-check` 实测 WHPX usable（见 §4.3） |

### 2.2 第一波到第二波：失实记录修正与重建过程

> **修正**：第一版 README 与看板曾写 emulator / system image / AVD「已就位」「均已到位」，那是 **2026-12-23 00:35 时的历史状态**。第二波开工时工作区运行环境产物已丢失：`tools\asdk` 只剩 `emulator\`（不完整的 37.1.12）与 `dl\` 两个 zip，`system-images\` 目录不存在，`C:\Users\ishan\.android\avd` 与 `tools\avd` 都没有 `dsh_x86_64`。因此第一版结论只能算历史诊断，**不能沿用为运行环境就绪**；以下全部是第二波重新实测、重建后的事实。

1. **本地系统镜像重建（未重新下载）**
   - 输入：`C:\LOCAL\DSHA\tools\asdk\dl\x86_64-35_r09.zip`，**1,738,815,903 B**，mtime 2026-12-23 00:24:06；全程保留未删未改。
   - 解包：`tar.exe -xf <zip> -C C:\LOCAL\DSHA\tools\asdk\system-images\android-35\google_apis`，exit 0，耗时 13.9 s；zip 根目录是 `x86_64\`，落到 `...\google_apis\x86_64\`。
   - 核对 `source.properties`（357 B）：`Pkg.Desc=System Image x86_64 with Google APIs.`、`Pkg.Revision=9`、`Pkg.Dependencies=emulator#33.1.24`、`AndroidVersion.ApiLevel=35`、`AndroidVersion.ExtensionLevel=13`、`AndroidVersion.IsBaseSdk=true`、`SystemImage.Abi=x86_64`、`SystemImage.TagId=google_apis`、`SystemImage.TagDisplay=Google APIs`、`SystemImage.GpuSupport=true`、`Addon.VendorId=google`。
   - 解包文件真实大小：`system.img` 3,576,692,736 B、`vendor.img` 116,391,936 B、`kernel-ranchu` 20,374,528 B、`NOTICE.txt` 20,115,976 B、`encryptionkey.img` 18,874,368 B、`ramdisk.img` 2,154,591 B 等。原 zip 内**不带 `package.xml`**；离线解包包必须补本地元数据。本次手写 `package.xml` 最初误用单数 `<abi>`，`avdmanager` 读出的 ABI 列表为空；用 `javap` 核对 `SysImgDetailsType` 后改为复数 `<abis>x86_64</abis>`，才被识别为合法本地系统镜像。该文件是本地推断元数据，不是 Google 原包签名内容。
2. **emulator：本地 zip 不完整 → 换 Google 官方完整稳定包**
   - 检查发现 `dl\emulator_windows_x64-17269585.zip`（105,302,575 B）只是约 104 项的增量/局部包，缺少 `hardware-properties.ini` 与大量运行库，不能单独作为完整模拟器；原 zip 保留在 `dl\`。
   - 从 `https://dl.google.com/android/repository/emulator-windows_x64-16970787.zip` 下载官方完整稳定包到 `%TEMP%\emu1_emulator_fix\`：**456,613,348 B，SHA-1 `7599293267e61ce67423f87848ff8219da09258b`**，与 Google `repository2-3.xml` 的 stable 记录一致（revision 37.3.10，build 16970787）。
   - 解包校验后替换：旧的不完整预览版 37.1.12 移到 `C:\LOCAL\DSHA\tools\asdk.backup\emulator.partial-37.1.12`；`tools\asdk\emulator\` 现为官方 **37.3.10.0 (build_id 16970787)**，`source.properties`：`Pkg.UserSrc=false`、`Pkg.Revision=37.3.10`、`Pkg.Path=emulator`、`Pkg.BuildId=16970787`；带 `lib\hardware-properties.ini`（31,499 B）。最终目录 387 个文件、1,130,061,073 B（含本地生成的 `package.xml`）。`emulator.exe -version` 实测 37.3.10.0。
3. **补齐 SDK root 的 `platform-tools` 校验**
   - `emulator.exe` 要求 SDK root 下存在 `platform-tools\`；workspace `tools\asdk` 原本没有，即使 pin 了 `ANDROID_SDK_ROOT` 仍报 `platform-tools subdirectory is missing ... does not seem to be valid` → `Broken AVD system path`。
   - 新建目录联接 `C:\LOCAL\DSHA\tools\asdk\platform-tools` → `C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools`（LinkType Junction，目标已有 `adb.exe`）。不复制、不修改用户原 SDK；这是本机持久依赖，若只拷贝 `tools\asdk` 到别机需重建该 junction 或安装 platform-tools。
4. **AVD 重新创建成功**
   - 工作区 `cmdline-tools\latest` 是用户 SDK 的副本，`avdmanager.bat` 由自身位置推导 SDK root，可解析 `-k "system-images;android-35;google_apis;x86_64"`，无需改用户 SDK 的镜像目录。
   - 环境：`JAVA_HOME=C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2`，`ANDROID_SDK_ROOT=ANDROID_HOME=C:\LOCAL\DSHA\tools\asdk`。
   - 命令：`avdmanager.bat create avd -n dsh_x86_64 -k "system-images;android-35;google_apis;x86_64" -d pixel_6 -c 512M --force`，exit 0。
   - 产物：`C:\Users\ishan\.android\avd\dsh_x86_64.ini`（117 B）、`C:\Users\ishan\.android\avd\dsh_x86_64.avd\config.ini`（3,586 B，创后）、`sdcard.img`（536,870,912 B，按配置分配，不全是物理占用）。`avdmanager list avd` 实测：Name `dsh_x86_64`、Device `pixel_6`（Google）、Based on Android 15.0 ("VanillaIceCream")、Tag/ABI `google_apis/x86_64`、Sdcard 512M。
   - `config.ini` 关键值：`abi.type=x86_64`、`hw.cpu.arch=x86_64`、`hw.cpu.ncore=4`、`hw.ramSize=2G`、`vm.heapSize=228M`、`hw.lcd.width=1080`、`hw.lcd.height=2400`、`hw.lcd.density=420`、`hw.keyboard=no`、`hw.mainKeys=no`、`hw.gpu.enabled=no`、`hw.gpu.mode=auto`、`hw.gltransport=pipe`、`disk.dataPartition.size=10G`、`hw.device.name=pixel_6`、`image.sysdir.1=system-images\android-35\google_apis\x86_64\`、`tag.id=google_apis`、`target=android-35`、`PlayStore.enabled=no`。
5. **`emu1_boot.ps1` 非沙箱实测中修掉的脚本问题（最终脚本 13,454 B，PowerShell AST 解析 0 错误）**
   - DSH 注入大小写重复的代理环境变量（`NO_PROXY` 与 `no_proxy` 等），Windows PowerShell 5.1 `Start-Process` 构造大小写不敏感字典时抛 `Item has already been added`。脚本在 PS<6 时仅从当前子进程移除小写重复项，保留大写值。
   - 显式把当前进程 `ANDROID_SDK_ROOT` / `ANDROID_HOME` pin 到 `-SdkRoot`（本机即 `tools\asdk`）；脚本仍单独使用用户 SDK 的 `adb.exe`。
   - 初版截图用 PowerShell 原生 stdout 重定向 `adb exec-out screencap -p > screen.png`，PS5.1 把二进制当文本解码，产物不是合法 PNG。已改为 guest 上 `screencap -p /sdcard/emu1-screen.png` 后 `adb pull`，本次截图已重采为真正可解码的 1080×2400 PNG；最终脚本用独立临时目录 `-SkipStart` 冒烟验证能取到有效 PNG。
   - 判定输出改为从 emulator 日志识别实际 GLES renderer；检测到 SwiftShader 时明确打印 `Go (functional) ... GPU is SOFTWARE rendering`，不再把 WHPX CPU 加速误写成 GPU 加速。实测原始证据文件仍保留首次成功冷启动的值，未被冒烟重跑覆盖。

### 2.3 工具链最终状态（本机实测）

| 组件 | 实测状态 |
|---|---|
| workspace SDK root | `C:\LOCAL\DSHA\tools\asdk`：`.sdk\`、`cmdline-tools\latest\`、`dl\`、`emulator\`、`licenses\`、`platform-tools`（Junction）、`system-images\`、`.knownPackages` |
| bootloader/加速 | 官方 emulator 37.3.10.0，WHPX 10.0.22622 usable；QEMU 参数含 `-cpu android64 -enable-whpx -smp cores=4 -m 2560 -lcd-density 420` |
| 系统镜像 | `system-images;android-35;google_apis;x86_64`，本地重建，`Pkg.Revision=9`，source.properties 见 §2.2 |
| AVD | `dsh_x86_64`，路径 `C:\Users\ishan\.android\avd\dsh_x86_64.avd`，Pixel 6 设备模板，API 35 x86_64 google_apis，cold data |
| adb | `C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe`（也可经 junction 访问），server 在线，设备 `emulator-5554` |
| 本地缓存 | `dl\` 两个原 zip 保持原样；官方完整 emulator zip 缓存于 `%TEMP%\emu1_emulator_fix\`；旧不完整 emulator 备份于 `tools\asdk.backup\` |

---

## 3. 复现命令

```powershell
# 3.1 系统镜像从本地 zip 重建（已执行，exit 0，13.9 s）
New-Item -ItemType Directory -Force -Path 'C:\LOCAL\DSHA\tools\asdk\system-images\android-35\google_apis' | Out-Null
tar.exe -xf 'C:\LOCAL\DSHA\tools\asdk\dl\x86_64-35_r09.zip' -C 'C:\LOCAL\DSHA\tools\asdk\system-images\android-35\google_apis'
Get-Content 'C:\LOCAL\DSHA\tools\asdk\system-images\android-35\google_apis\x86_64\source.properties'

# 3.2 AVD（已重建；cmdline-tools 为 workspace 副本，以自身位置推导 SDK root）
$env:JAVA_HOME = 'C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2'
$env:ANDROID_SDK_ROOT = 'C:\LOCAL\DSHA\tools\asdk'
$env:ANDROID_HOME     = 'C:\LOCAL\DSHA\tools\asdk'
& 'C:\LOCAL\DSHA\tools\asdk\cmdline-tools\latest\bin\avdmanager.bat' create avd -n dsh_x86_64 `
    -k 'system-images;android-35;google_apis;x86_64' -d pixel_6 -c 512M --force

# 3.3 本次真实冷启动实测（非沙箱会话，exit 0，总 wall 71 s；脚本默认 -gpu auto、-no-window）
powershell -NoProfile -ExecutionPolicy Bypass -File 'C:\LOCAL\DSHA\repo\spike\evidence\EMU-1\emu1_boot.ps1' -BootTimeoutSec 420

# 3.4 下游直接使用正在运行的模拟器
$adb = 'C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe'
& $adb devices -l
& $adb -s emulator-5554 shell getprop sys.boot_completed
```

> 脚本现在会保留模拟器运行（本次复测后 `emulator` PID 35528、`qemu-system-x86_64-headless` PID 34972 仍存活，adb 串口 `emulator-5554`，console/adb 端口 5554/5555）。若要重新做一次从零冷启动，请先 `-Shutdown` 或 `adb -s emulator-5554 emu kill`，并注意重跑会覆盖同目录原始证据。`-Gpu host`、显式 `-Gpu swiftshader_indirect`、温启动/快照启动本卡未测，不引用为结果。

---

## 4. 原始输出（本次成功实测，未加工）

### 4.1 虚拟化 / 宿主依据（第一波直测，本次 accelerator 确认）

- 第一波 `WinHvPlatform.dll` 直测：`WHvGetCapability(HypervisorPresent)=1`、`MaximumVpCount=767`、`WHvCreatePartition()` rc 0。WMI 的 `VirtualizationFirmwareEnabled=False` 是已运行 hypervisor 的假阴性。
- 第一波下载通道分层：沙箱内 schannel 失败是 DSH 沙箱问题；Python+OpenSSL 直连 `dl.google.com` TLSv1.3 正常，本地已有 zip 不需要重新下载系统镜像。本次 emulator 完整包用官方 URL 补齐并校验 SHA-1。

### 4.2 历史阻断（第一版，不是最终结果）

第一波三次 emulator 在 DSH `workspace-write` 沙箱内启动均 FATAL：准备临时目录 `angle` / `%TEMP%\dsh-CW...` / 自建 `tools\emutmp` 时 `Failed to open directory ... 拒绝访问`。这是 DSH 文件沙箱的目录 ACL/完整性级别限制，不是 WHPX 缺失；第一版因此 **未测到** boot 值。第二波在非沙箱会话运行后该阻断消失；真正要补的是丢失的镜像/AVD、不完整 emulator 包、SDK root 校验与脚本环境兼容性（见 §2.2）。

### 4.3 非沙箱冷启动实测（真实测值）

命令（`-BootTimeoutSec 420`，脚本内部 `-Gpu auto`）：

```text
"C:\LOCAL\DSHA\tools\asdk\emulator\emulator.exe" -avd dsh_x86_64 -no-window -no-audio -no-boot-anim -no-snapshot-save -gpu auto -verbose -ports 5554,5555
```

`accel-check.txt`（2026-12-23 07:58:37，124 B，exit 0）：

```text
accel:
0
WHPX(10.0.22622) is installed and usable.
accel
```

`boot-timing.txt`（原始计时，首行 run started 是计时起点；AVD 为新建首次启动，无既有快照）：

```text
emu1_boot.ps1 run started: 12/23/2026 07:58:37
avd=dsh_x86_64 gpu=auto emulator=C:\LOCAL\DSHA\tools\asdk\emulator\emulator.exe
adb wait-for-device returned at 12/23/2026 07:59:05 (output: )
07:59:06  +  28s  sys.boot_completed=''  boot_progress=''
07:59:11  +  34s  sys.boot_completed=''  boot_progress=''
07:59:16  +  39s  sys.boot_completed=''  boot_progress=''
07:59:21  +  44s  sys.boot_completed=''  boot_progress=''
07:59:26  +  49s  sys.boot_completed=''  boot_progress=''
07:59:31  +  54s  sys.boot_completed=''  boot_progress=''
07:59:36  +  59s  sys.boot_completed=''  boot_progress=''
07:59:41  +  64s  sys.boot_completed=''  boot_progress=''
07:59:46  +  69s  sys.boot_completed='1'  boot_progress=''
RESULT sys.boot_completed reached: True   elapsed=69s
```

采集结果：脚本 07:59:48 完成，总 wall 71 s（≤ 300 s Go 阈值）。`bootreceiver.boot_progress` 非本镜像属性，空值不代表启动失败；决定性系统属性 `sys.boot_completed` 实测为 `1`。脚本完成后另行复核仍在运行：

```text
$ adb devices -l
List of devices attached
emulator-5554          device product:sdk_gphone64_x86_64 model:sdk_gphone64_x86_64 device:emu64xa transport_id:1

$ adb -s emulator-5554 shell getprop sys.boot_completed
1
```

### 4.4 GPU 模式（实际结果：软件渲染，不是 host）

`emulator-boot.log` 原始行（本次 `-gpu auto`，no-window headless）：

```text
INFO         | Android emulator version 37.3.10.0 (build_id 16970787) (CL:N/A)
DEBUG   | FeatureControl::initHostFeatureAndParseDefault: ForceSwiftshader = off
DEBUG   | FeatureControl::initHostFeatureAndParseDefault: ForceGpuHost = off
DEBUG   | FeatureControl::initHostFeatureAndParseDefault: ForceGpuSoftware = off
DEBUG   | Crash dump message: 'gpu found. vendor id 10de device id 0x1b80'
INFO         | emuglConfig_init: gpu_mode_requested: auto, no_window: 1
INFO         | emuglConfig_init: vulkan_mode_selected:lavapipe gles_mode_selected:swiftshader
DEBUG   | setCurrentRenderer: swiftshader lavapipe gles:Swiftshader Indirect vulkan:Lavapipe
DEBUG   | emuglConfig_init: GPU emulation enabled using Vulkan:'lavapipe' GLES:'swiftshader' modes
DEBUG   | vk icd software rendering, disable interop
INFO         | Graphics Adapter Android Emulator OpenGL ES Translator (Google SwiftShader)
INFO         | Graphics API Version OpenGL ES 3.0 (OpenGL ES 3.0 SwiftShader 4.0.0.1)
```

- 请求的是 `auto`，host GPU 被探测到（10de:1b80），但 emulator 自己选择 **GLES `swiftshader`（SwiftShader Indirect，OpenGL ES 3.0）+ Vulkan `lavapipe` 软件渲染**。因此不得写「host GPU 可用」「硬件加速图形已验证」。
- CPU 虚拟化仍是硬件 WHPX（QEMU `-enable-whpx -cpu android64 -smp cores=4 -m 2560`，日志 `WHPX on Windows 10.0.22622 detected.` / `Windows Hypervisor Platform accelerator is operational`）。运行期 adb `getprop ro.hardware.egl = emulation`、`ro.hardware.vulkan = ranchu`、`ro.opengles.version = 196608`。
- GPU 性能、帧率、显存、重负载图形兼容性、`-gpu host` 是否能在有桌面会话时使用硬件 GPU：**未实测，不在 Go 结论内**。

### 4.5 设备侧实测事实（`device-info.txt`，07:59:47；及后续只读复核）

```text
===== getprop =====
ro.product.cpu.abi = x86_64
ro.product.cpu.abilist = x86_64,arm64-v8a
ro.product.cpu.abilist32 =
ro.product.cpu.abilist64 = x86_64,arm64-v8a
ro.build.version.release = 15
ro.build.version.sdk = 35
ro.build.fingerprint = google/sdk_gphone64_x86_64/emu64xa:15/AE3A.240806.043/12960925:userdebug/dev-keys
qemu.hw.mainkeys =
dalvik.vm.heapsize = 576m
ro.kernel.qemu = 1
sys.boot_completed = 1
ro.debuggable = 1
init.svc.surfaceflinger = running

===== webview provider =====
  Current WebView package (name, version): (com.google.android.webview, 124.0.6367.219)
    Valid package com.google.android.webview (versionName: 124.0.6367.219, versionCode: 636771938, targetSdkVersion: 34) is installed/enabled for all users

===== chrome / system WebView packages =====
package:com.google.android.overlay.googlewebview
package:com.google.android.webview
package:com.android.chrome

===== display =====
Physical size: 1080x2400
Physical density: 420
```

- `sys.boot_completed=1`、`init.svc.zygote=running`、`init.svc.surfaceflinger=running`；截图实见 Android 主屏幕（日期、Gmail/Photos/YouTube/Chrome 等图标），不是只有 adb 守护进程在线。
- `screen.png`：1080×2400、真正 PNG、1,378,183 B（PNG 魔数 `89 50 4E 47 0D 0A 1A 0A`）；已由 `read_image` 与 `System.Drawing.Image.FromFile` 双重确认可解码。采集修复见 §2.2；截图本身不参与 Go 阈值，仅作真实 UI 旁证。
- `dalvik.vm.heapsize=576m` 是运行期属性，AVD 配置里 `vm.heapSize=228M` 是配置值，二者不是同一口径，不互相覆盖。
- `ro.product.cpu.abilist` 的 `arm64-v8a` 仅记录实测属性；翻译层是否存在/可运行 T001 arm64 `libnode.so` 未在本卡验证，留给真机 ABI 与专门实验。

### 4.6 证据文件

| 文件 | 内容 / 来源 |
|---|---|
| `accel-check.txt` | 本次非沙箱 `emulator -accel-check` 原始 stdout，124 B |
| `boot-timing.txt` | 本次真实冷启动计时原始记录，07:58:37 → 07:59:46 +69 s |
| `emulator-boot.log` | 本次 emulator `-verbose` stdout（持续增长）；版本、WHPX、GPU 选择、渲染器依据 |
| `emulator-boot.err.log` | 本次 stderr（emulator/netsim 启动日志，日志打开期间实时追加） |
| `device-info.txt` | 本次 adb devices、getprop、WebView、显示、GPU 日志摘录（07:59:47 快照） |
| `screen.png` | 重采的合法 1080×2400 截图（8:00:24，1,378,183 B） |
| `emu1_boot.ps1` | 最终复现脚本 13,454 B，含环境净化、SDK root pin、二进制安全截图、软件 GPU 判定；小规模 `-SkipStart` 冒烟仅在 `%TEMP%` 隔离目录运行并已清理，未覆盖本目录冷启动原始值 |

---

## 5. 判定（Go / NoGo）

### 5.1 已实测判定

| 判定项 | 结论 | 依据 |
|---|---|---|
| `emulator -accel-check` | **通过：WHPX 可用** | §4.3：exit 0，`WHPX(10.0.22622) is installed and usable.`，`accel` 返回 0 |
| 冷启动 `sys.boot_completed=1` | **通过，观察到 1 耗时 +69 s** | §4.3：新 AVD 首次冷启动，5 s 轮询；≤300 s 阈值；总 wall 71 s |
| `adb devices` 可见性 | **通过：`emulator-5554 device`** | §4.3/4.5：`adb devices -l` 显示 `emulator-5554 device product:sdk_gphone64_x86_64 ... transport_id:1`，`sys.boot_completed=1` |
| GPU 模式 | **实际为软件渲染，非 host** | §4.4：auto → GLES SwiftShader Indirect / Vulkan Lavapipe；`-gpu host` 未测。CPU WHPX 加速与 GPU 软件渲染分开记录 |
| 系统 UI / 设备侧服务 | **通过（旁证）** | §4.5：zygote/surfaceflinger running，合法截图见主屏，WebView 124.0.6367.219 enabled |
| 工具链重建 | **通过** | §2.2/2.3：本地镜像重解包、官方 emulator 37.3.10、AVD 重建、platform-tools junction、脚本冒烟 |
| arm64 guest / 替代边界 | **原生 arm64 路径 NoGo；仿真不可替代真机项保留** | 宿主 AMD64；x86_64 guest 仅功能口径；arm64 ABI 运行期/国产 ROM 保活/多档体积内存仍须真机 |
| 外部真机 adb | **无（第一波实测，本次未变）** | 第一波无 USB ADB、无局域网 5555 响应；本机模拟器不算真机 |

**EMU-1 最终判定：✅ Go（功能口径）**。满足可执行脚本 Go 条件（WHPX 可用 + boot_completed=1 + adb 可见 + 冷启动 ≤300 s），但必须带两个限定词：**功能口径**、**CPU WHPX 加速 / GPU 软件渲染**。不放行硬件 GPU 性能、S-6 或任何真机 ABI/ROM 结论；R4 真机缺口保持。

### 5.2 冷启动测值回填（原「未实测」项已闭合）

| 原未实测问项 | 本次真实测值 | 可直接引用口径 |
|---|---|---|
| `emulator -accel-check` 是否可用 | **WHPX 10.0.22622 installed and usable；exit 0，accel=0** | 非沙箱，37.3.10 官方 emulator |
| `sys.boot_completed=1` 是否达成 / 冷启动耗时 | **达成；07:59:46 首次观测到 1，自 07:58:37 起 +69 s**（5 s 轮询粒度；总 wall 71 s） | 新建 AVD 首次冷启动、headless `-gpu auto`、无既有快照 |
| `adb devices` 是否出现模拟器 | **是，`emulator-5554 device`，product/model `sdk_gphone64_x86_64`，device `emu64xa`，transport_id 1** | 运行期实测，现在仍在线 |
| GPU 渲染模式（host / swiftshader） | **软件：GLES SwiftShader Indirect（OpenGL ES 3.0 SwiftShader 4.0.0.1）+ Vulkan Lavapipe**；请求 auto，未用 host | 功能可测；不代表硬件 GPU/性能；`-gpu host` 未测 |
| 镜像、Android 版本与 ABI | **android-35 google_apis x86_64，Pkg.Revision 9；Android 15 / API 35；abi=x86_64，abilist=x86_64,arm64-v8a** | abilist 含翻译名单不等于已验证 arm64 运行期 |
| WebView 提供方 / Chromium 版本 | **com.google.android.webview 124.0.6367.219，versionCode 636771938，targetSdkVersion 34，enabled for all users**；另有 com.android.chrome | 仅设备事实采集，不是 S-1 兼容性通过；Chromium 矩阵仍需真机 |
| 显示与运行时配置 | **1080×2400、density 420；emulator QEMU `-cpu android64 -enable-whpx -smp cores=4 -m 2560`；Android 启动完成且主屏可见** | 与配置值区分；无 S-6 代表性 |

### 5.3 对下游卡片的直接影响

| 卡片 | 影响 |
|---|---|
| **S-1-EMU**（前端×WebView 功能冒烟） | **可开工**：直接使用在线 `emulator-5554`，API 35 / 1080×2400 / density420 / WebView 124.0.6367.219 为初始环境。只做模拟器口径静态、主链路、窄屏等；性能数字不作 S-6，国产 ROM/Chromium 矩阵仍须真机，不得整体宣称 S-1 完成。 |
| **S-2-EMU**（模拟器口径起引擎） | **环境侧可开工，且不需要 T001-X64 第二 ABI**（本行写于 09:00，09:33 已被实测推翻）：`abilist` 里的 `arm64-v8a` 经 `ndk_translation` 验证可用，T001 原样 arm64 `libnode.so` 即可在模拟器起 node 并跑 N-API。证据与两个必要条件（`libc++_shared.so` 绝对路径预加载 + 宿主 `-rdynamic` 导出 `__android_log_print`）见 `spike/evidence/S-2-EMU/README.md`。剩余真活：把 `dist/engine/bin/dsh.js`（自陈为夹具）换成真引擎 dist 后测 `GET /` 含 `#root`、token、20 次启停、`checks/{node-pty,sharp,sqlite}.js`。 |
| **T001-X64**（t2 第二 ABI） | **前置 EMU-1 Go 已满足**（功能环境真实可用）；x86_64 模拟器 API35 已运行，可供其产物后续实测。t2 本身不是本卡工作，不在本文宣称完成。 |
| **S-5 国产 ROM 保活** | **模拟器不可替代**：google_apis 镜像无国产厂商后台策略，必须真机。 |
| **S-6 多档体积内存 / 性能** | **模拟器不可替代**：固定虚拟硬件、固定 heap/屏幕、软件 GPU，不能代表真机档位；必须真机。 |
| **R4（真机未接）** | **仍是硬缺口**：EMU-1 Go 只解除 x86_64 功能模拟器这一条阻塞，使部分 S-1/S-2 模拟器口径可开工；arm64 ABI 运行期、国产 ROM 保活、多档体积内存三项必须 ≥1 台 arm64 真机，M5 多机矩阵同理。 |

---

## 6. 遗留 / 开放问题（不阻塞 EMU-1 功能 Go）

| # | 事项 | 说明 / 下一步 |
|---|---|---|
| O1 | **`-gpu host` 硬件 GPU 能否启用** | 本次 `-gpu auto` 明确选软件渲染；若后续需要图形性能，另起实验显式 `-gpu host`（可能需要交互桌面/窗口，避免覆盖本次冷启动证据），成功前不得引用硬件 GPU。当前功能测试不等它。 |
| O2 | **x86_64 guest 的 `arm64-v8a` 翻译名单** | ✅ **已闭合（2026-12-23 09:33，captain 实测）**：翻译层可用 —— `libndk_translation.so` native bridge 下，T001 的 arm64 `libnode.so` 能 dlopen，`node::Start` 跑出 `24.22.3`（1.9 s），N-API addon `hello()=world`/`napi 10`，loopback `127.0.0.1:0` 监听+自请求 200。全部条件与踩坑见 **`spike/evidence/S-2-EMU/README.md`**。**边界不变**：这是「x86_64 模拟器 + 译制层」的功能口径，仍不得据此把 **arm64 真机**运行期标通过，也不能替代真机的性能/ABI 结论（见 §5.3 R4 行）。 |
| O3 | **模拟器不能覆盖的用例** | 国产 ROM 保活/后台限制（S-5）、真机档位体积内存（S-6）、Chromium 矩阵、arm64 真机 ABI 性能与 dlopen 运行期——必须真机，R4 不因 EMU-1 Go 关闭。 |
| O4 | **环境持久性注意** | `tools\asdk\platform-tools` 是指向用户 SDK 的 junction；`%TEMP%\emu1_emulator_fix\` 只是下载缓存；`tools\asdk.backup\emulator.partial-37.1.12` 是已弃用预览包备份；`tools\asdk\dl\` 两份原始 zip 保留勿删。若只备份/搬运 workspace，需同时保留 system-images、完整 emulator、cmdline-tools、licenses 并重建 platform-tools 依赖；AVD 在用户目录 `.android\avd\dsh_x86_64*`。 |
| O5 | **真机路径** | 第一波结论不变：需要 ≥1 台 arm64 真机才能关闭 R4；本卡没有真机可接。 |

---

## 7. 本目录文件

| 文件 | 内容 |
|---|---|
| `README.md` | 本文（EMU-1 重建过程、实测值、Go 口径与限制） |
| `emu1_boot.ps1` | 最终复现脚本：环境清理、SDK root pin、accel-check、冷启动、boot 计时、adb/props/WebView/截图采集、真实 GPU 模式判定 |
| `accel-check.txt` | 本次 raw：exit 0，WHPX usable |
| `boot-timing.txt` | 本次 raw：+69 s `sys.boot_completed=1` |
| `emulator-boot.log` / `emulator-boot.err.log` | 本次官方 emulator 37.3.10 原始日志与软件渲染依据 |
| `device-info.txt` | 本次 adb 可见性、设备属性、WebView、显示、渲染日志快照 |
| `screen.png` | 本次实机主屏截图（合法 PNG，1080×2400） |

> 历史第一版证据（沙箱阻断原始报错、WHPX ctypes 直测、下载通道分层）保存在本仓 Git 历史 `repo@78c846d` 的旧 README；其「已就位」仅指当时，第二波已按本文 §2.2 重建并实测。关联：`spike/evidence/S-1/README.md`、`docs/environment-requirements.md` §6、`docs/M1-readiness.md`。看板 EMU-1 / R4 同步回填。

---

## 8. 追加：09:09 复跑覆盖原始日志的事故记录（captain，2026-12-23 09:40）

> 只追加、不改写：§4.4 / §4.6 的原文一律保留，本节记录其中两份 raw 文件的现状。

**事实**：2026-12-23 09:09:31，captain 为验证「沙箱是否为唯一受阻点」，在**会话已切到 danger-full-access** 后复跑了一次 `emu1_boot.ps1 -Gpu auto -BootTimeoutSec 480`（后台任务 `pwsh-9d43f4fe4b044c66`，**exit 1**：本次启动被 `multiinstance.lock` / `hardware-qemu.ini.lock` 挡住，报 `FATAL | Running multiple emulators with the same AVD is an experimental feature. Please use -read-only flag`，因 5554/5556 两台已在跑）。脚本按默认 `OutDir = 脚本所在目录` 重写同目录文件，于是 **§4.4 与 §4.6 所引用的 `emulator-boot.log` / `emulator-boot.err.log` 被本次（失败）运行覆盖**，mtime 现为 09:09:30 / 09:09:34。

**受损范围核实**：

| 文件 | 是否入库 | 现状 |
|---|---|---|
| `emulator-boot.log` / `emulator-boot.err.log` | ❌ **被 `.gitignore:27 *.log` 忽略，从未入库** | 07:58 那一份**不可恢复**；现盘上是 09:09 二次运行件（20,369 B） |
| `boot-timing.txt` | ✅ tracked | 已核对首行仍为 `12/23/2026 07:58:37`、`+69 s` 口径（09:17:55 经 `git checkout` 恢复，未受影响） |
| `accel-check.txt` / `device-info.txt` / `screen.png` | ✅ tracked | 与 §4.3/§4.5 引用一致；`accel-check.txt` mtime 09:11:37 为 tracked 内容，无变化 |
| `README.md` 本文 | ✅ tracked | 未受影响 |

**为什么判定依据不受影响**：现存的 09:09 日志与 07:58 那份是**同一 emulator 二进制（37.3.10.0 / build_id 16970787）、同一参数（`-no-window -no-audio -no-boot-anim -no-snapshot-save -gpu auto -verbose -ports 5554,5555`）**产出的，§4.4 逐字引用的版本行与 GPU 选择在现盘文件中**逐字重现**（L1 版本行、L200 `vulkan_mode_selected:lavapipe gles_mode_selected:swiftshader`、L201 `setCurrentRenderer: swiftshader lavapipe gles:Swiftshader Indirect vulkan:Lavapipe`、L202 GPU emulation enabled）。冷启动 `+69 s` 的结论本身另有 tracked 件 `boot-timing.txt` 支撑。

**口径修正（请下游引用时注意）**：§4.6 表中 `emulator-boot.log` / `emulator-boot.err.log` 两行应读作「**同参数二次运行复现件**（09:09，未入库，仅旁证）」，不得再声称是 07:58 那次冷启动的原始日志。

**纪律补充（写给后续任何 agent）**：
1. 复跑 `emu1_boot.ps1` 前**必须**换输出目录或先 `-SkipStart`，禁止向已归档 evidence 目录直接重写；本机执行策略为 Restricted，`-ExecutionPolicy Bypass` 必带。
2. 该目录里 `*.log` 被 gitignore：**任何要长期引用的原始证据都不得只以 `.log` 形式存在**，需改名 `.txt` 入库或在 README 内逐字引用（本卡即靠后者幸免）。
3. 同一 AVD 多实例并存时启动会 FATAL；需要并行请用 `-read-only` 或另建 AVD（EMU-17 的 `dsh_api37` 就是为此分离的）。
