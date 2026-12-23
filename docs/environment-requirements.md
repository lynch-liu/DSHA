# 本地开发环境要求 · DSH Mobile

> 按工作流分组，版本以 PRD / 开发计划 / 实测为准。标注「本机现状」为 2026-12-22 实测（第二轮复检：用户已安装 Android SDK + NDK + CMake）。

## 0. 第二轮复检后的总览（2026-12-22 16:07 全部就位 ✅）

| 组件 | 状态 | 位置 / 备注 |
|---|---|---|
| Android SDK | ✅ | `C:\Users\ishan\AppData\Local\Android\Sdk`：build-tools 37.0.0、platforms android-37.2、platform-tools（adb 1.0.41）、cmdline-tools、cmake 3.22.1 |
| Android NDK | ✅ | r30（`C:\Android\ndk\android-ndk-r30`），junction 到 `$ANDROID_HOME/ndk/android-ndk-r30` |
| CMake | ✅ | SDK 内 3.22.1，已在 PATH |
| **JDK** | ✅ **已装** | Temurin 21.0.13.1+2，`C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2`（java -version 验证通过） |
| **真 Python** | ✅ **已装** | 3.12.10 per-user，`...\Programs\Python\Python312`（PrependPath 已生效，压过商店 stub） |
| Node / pnpm | ✅ 已进 PATH | dsh 运行时 v24.22.3 / pnpm 11.28.5（pnpm 无 .cmd shim，已在 `C:\Users\ishan\tools\bin\pnpm.cmd` 建 shim 并入 PATH） |
| adb | ✅ | 1.0.41 |
| 环境变量 | ✅ 已设（用户级） | JAVA_HOME、ANDROID_HOME、ANDROID_SDK_ROOT、ANDROID_SDK_HOME、ANDROID_NDK_HOME/ROOT |
| PATH 追加 | ✅ | JDK bin、Python(+Scripts)、node bin、pnpm bin、platform-tools、cmake bin、build-tools 37 |
| 真机 | ❌ | 设备未接（S-2..S-6 需要；arm64 运行期只有真机可覆盖，见 §6） |
| **安卓模拟器** | 🔶 **部分可用** | emulator 37.1.12 + android-35 google_apis **x86_64** 镜像 + AVD `dsh_x86_64` 已就位（2026-12-23 EMU-1）；WHPX 实测可用；**冷启动实测待沙箱外一次执行**，见 §6 |

**唯一剩余**：真机（≥1 台安卓设备 + OEM USB 驱动）。NDK r30 × Node 24 兼容性在 T001 产物线首跑时验证（r30 偏新，必要时降 r27/r28）。

> 2026-12-23 EMU-1 修正了三条旧结论：① 「BIOS VT-x 关闭 / 无 WHPX」为**假阴性**（VT-x 实际在用，见 §6.1）；② 「`dl.google.com` 走 TLS 失败」是**沙箱内 schannel 问题**（`SEC_E_NO_CREDENTIALS`，连 baidu 都失败），Python+OpenSSL 直连可用（见 §6.2）；③ 「本机无安卓运行环境」→ 已装齐 emulator/镜像/AVD（见 §6.3）。

## 1. Android 壳（Kotlin / Gradle）—— M1 起必需

| 组件 | 要求 | 用途 | 本机现状 |
|---|---|---|---|
| JDK | **17+**（AGP 8.x 要求 17；推荐 21） | Gradle 构建 | ✅ Temurin 21（见 §0） |
| Android SDK | platform-tools（adb）、build-tools、platforms（minSdk 起） | 构建 + 装机 | ✅ 已装（见 §0；环境变量未设） |
| Android NDK | **与 libnode ABI 对齐**（T001 产物线决定；建议 r27+，arm64-v8a 为主） | libnode / flock addon / rg 原生件 | ✅ r30 已装（`C:\Android\ndk`，T001 验证 Node 24 兼容性） |
| Gradle | wrapper 自带（仓库内 gradlew，首次运行联网下载） | 构建 | ❌ 无 wrapper（M1 建工程时生成） |
| Android Studio | 可选但强烈推荐（ emulator + SDK 管理） | 模拟器调试 | ❌ 无 |

## 2. 引擎 / libnode（T001，M0 关键路径）—— 构建机必需

| 组件 | 要求 | 用途 | 本机现状 |
|---|---|---|---|
| Node.js | **≥24.22.3**（dsh 0.3 硬要求；构建 libnode 用其官方构建流程） | libnode 交叉编译 | ⚠️ 仅 dsh 运行时目录有（`C:\Users\ishan\.dsh\dsh-runtimes\dsh-next-primary-runtime\dependencies\node\bin\node.exe`），不在 PATH |
| Python | **3.10+**（gyp 是 Node 构建系统依赖） | libnode configure/build | ✅ 3.12.10（见 §0） |
| CMake | libnode 可选路径（gyp 默认用 make/ninja；Windows 上建议装 CMake） | 原生构建 | ✅ 3.22.1 已在 PATH |
| Git | 任意近期版 | 取源码 | ✅ Git for Windows |
| 磁盘 | libnode 构建产物 + node tarball + 引擎 stage ≈ **10–20 GB** 临时空间 | | 需确认 |

## 3. 前端 dist（S-1 硬阻塞）—— 构建机必需

| 组件 | 要求 | 用途 | 本机现状 |
|---|---|---|---|
| dsh 源码 checkout | `github.com/deepseek-ai/deepseek-harness`（apps/cli） | dist 只存在于源码侧（npm tarball 无 dist） | 需 clone |
| pnpm | 11.x（与 dsh 仓库一致） | `pnpm install && pnpm run build` | ⚠️ dsh 运行时目录有 pnpm 11.28.5 |
| Node ≥24.22.3 | 同上 | dist 构建 | 同上 |

## 4. 台账 / CI 工具（M1 起）

| 组件 | 要求 | 用途 | 本机现状 |
|---|---|---|---|
| Node ≥24.22.3 | 同上 | `tools/dsh-upgrade-ledger.mjs` | ⚠️ 仅运行时目录 |
| pnpm | 11.x | 引擎取样装包 | ⚠️ 同上 |
| GitHub Actions | 已有 workflow（engine-ledger.yml） | 门禁 | 云端，无需本地 |

## 5. 真机 Spike（S-2..S-6）与 M5 矩阵

| 组件 | 要求 | 用途 | 本机现状 |
|---|---|---|---|
| adb | platform-tools 内 | 装机 / logcat / 深链回跳 | ✅ 1.0.41（Version 37.0.3-16887417），daemon 正常起在 `127.0.0.1:5037` |
| 设备 | ≥1 台（S-2..S-6）；M5 矩阵按 **D-4 已拍板 Android 12–16（API 31–36）**取真机（原环境清单写 Android 10–16，已随用户拍板收窄；台数按 M5 口径另核） | 验证 | ❌ 无（USB 无 ADB Interface；WLAN 192.168.31.113/24 内 /24 扫 5555 无应答，见 §6.4） |
| USB 驱动 | OEM 驱动（尤其国产 ROM） | 真机调试 | ❌ 无 |

## 6. 安卓运行环境（模拟器 / 设备）——2026-12-23 EMU-1 实测

> 证据全文：[`spike/evidence/EMU-1/README.md`](../spike/evidence/EMU-1/README.md)。下表只记结论与解除条件，**未实测项不写成可用**。

### 6.1 宿主虚拟化（实测）

| 项 | 实测值 | 判读 |
|---|---|---|
| CPU / 宿主架构 | `Intel Core i7-10700KF @ 3.80GHz` / **AMD64**；RAM 31.88 GB；C: 空闲 451 GB | 非 Windows on ARM |
| `Win32_Processor` 虚拟化位 | `VirtualizationFirmwareEnabled=False`、`SLAT=False`、`VMMonitorModeExtensions=False` | **假阴性**：与下行同时出现时不可信 |
| `HypervisorPresent` | **True**；`bcdedit` → `hypervisorlaunchtype Auto`；`vEthernet (WSL) 172.21.48.1/20`；`hvhost`/`vmcompute`/`LxssManager` 运行中 | 已运行在 Hyper-V hypervisor 之下（WSL2 在用） |
| **WHPX 直测**（ctypes `WinHvPlatform.dll`） | `WHvGetCapability(HypervisorPresent)=1`、`MaximumVpCount=767`、**`WHvCreatePartition()` 成功返回句柄** | **模拟器加速前置成立**；`Get-WindowsOptionalFeature` 的 0xc0040009 是沙箱内 DISM 不可用，不是功能缺失 |

### 6.2 取包通道

| 通道 | 结果 |
|---|---|
| schannel（`Invoke-WebRequest` / `curl.exe` / `git` HTTPS） | ❌ `SEC_E_NO_CREDENTIALS (0x8009030E)`，对 baidu 亦失败 ⇒ 沙箱拦截，非网络问题 |
| Python 3.12 + OpenSSL 直连 `dl.google.com` | ✅ TLSv1.3，实测 ~9–11 MB/s；已取 `emulator_windows_x64-17269585.zip`(105 MB/21 s)、`sys-img/google_apis/x86_64-35_r09.zip`(1658 MB) |
| 元数据 | `repository2-3.xml`、`sys-img/google_apis/sys-img2-3.xml` 可正则解析（`sdkmanager` 需 `JAVA_HOME=C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2`，PATH 上无 java） |

### 6.3 x86_64 模拟器（路径①：沙箱内 NoGo / 沙箱外条件性 Go）

| 组件 | 现状 |
|---|---|
| emulator | ✅ 37.1.12 (build_id 17269585) → `C:\LOCAL\DSHA\tools\asdk\emulator\`（工作区内，另有 `tools\aroot\sdk\emulator`） |
| system-images | ✅ `system-images;android-35;google_apis;x86_64` → `C:\LOCAL\DSHA\tools\asdk\system-images\android-35\google_apis\x86_64\`（2048 MB，`abi.type=x86_64`） |
| AVD | ✅ `dsh_x86_64`（`avdmanager create avd -d pixel_6 -c 80M -p 512M`）→ `C:\Users\ishan\.android\avd\`；另有历史 `dsh_spike_x86_64` |
| 启动 | 🔶 **未在沙箱内跑通**：`emulator -accel-check` FATAL —— `Failed to prepare emulator temporary directory ... 拒绝访问`，即沙箱拒绝 emulator 打开/加固其临时目录（`icacls /reset` 亦返回 5）。与虚拟化、镜像、磁盘无关 |
| **解除动作** | 普通 PowerShell（非沙箱、免管理员）跑：`powershell -NoProfile -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\evidence\EMU-1\emu1_boot.ps1"`（本机有效执行策略为 Restricted，必须带 `-ExecutionPolicy Bypass`；`pwsh.exe` 不在 PATH）。产出 `accel-check.txt` / `emulator-boot.log` / `boot-timing.txt` / `device-info.txt` / `screen.png` |
| 待补实测 | `sys.boot_completed`、冷启动耗时（阈值 ≤300 s）、`adb devices` 可见性、GPU 模式（host 还是 `swiftshader_indirect`）、WebView 版本、`ro.product.cpu.abilist` |

### 6.4 arm64 guest 与远程设备（路径②③：NoGo）

| 路径 | 判定 | 依据 / 替代 |
|---|---|---|
| ② arm64 模拟器 | ⛔ NoGo（确定） | 宿主 AMD64，Google 的 arm64 guest 仅在 Windows on ARM（`emulator_windows_aarch64` 包）+ Arm64 Hyper-V；x86_64 宿主无 arm64 guest 路径。**⇒ S-2（arm64 libnode 运行期）与 T001 arm64 产物验证必须真机**；x86_64 镜像的 ARM 翻译（libndk_translation）能否 dlopen arm64 addon 属**未证实假设**，列为 EMU-1 遗留 O3，随冷启动脚本采集 abilist 后再判 |
| ③ 远程 / 外接 adb | ⛔ 当前 NoGo | 无 USB ADB 设备、无 OEM 驱动；`adb devices` 空；/24 全段 5555 无应答。**若用户提供手机**：开发者选项 → 打开 USB 调试 → 插线并允许授权（国产 ROM 另装 OEM USB 驱动）；或无线调试（Android 11+：配对码 `adb pair <ip>:<配对端口>` 后 `adb connect <ip>:<调试端口>`；注意新版端口是随机的，需 mDNS `_adb-tls-connect._tcp` 发现，静态 5555 仅老设备/已开 root 调试） |
| 云真机（补充替代） | 未评估 | 若真机短期拿不到：阿里云手机/华为云测等可跑 S-1 主链路与 S-2（arm64 实例），但需评估外网、装包与数据合规 |

### 6.5 最小增量清单（安卓运行环境）

1. 沙箱外跑一次 §6.3 的 `emu1_boot.ps1`，把实测值回填 `spike/evidence/EMU-1/README.md` §5.2 并更新看板 R4。
2. Go 之后：S-1 静态冒烟 + 主链路 + 窄屏可在本机 x86_64 模拟器上开跑（`evidence/S-1/`、`evidence/S-1a/` 已有 dist）。
3. S-2 仍需 ≥1 台 **arm64** 真机（Android 12+ 更佳）；S-5/S-6 需国产 ROM 与多档位真机，模拟器数据不得充当。
4. 磁盘清理项：`tools\asdk\dl\*.zip`（约 1.8 GB）、实验目录 `tools\andemu|emutmp|emuavd|emuuser|aroot`；保留 `tools\asdk\emulator` 与 `tools\asdk\system-images`。

### 6.6 若要在 agent 沙箱内直接跑模拟器（工程侧待议）

需要放开：在工作区（或 `%LOCALAPPDATA%\Android`）创建目录并可 `CreateFile(DELETE|WRITE_DAC|WRITE_OWNER)` + 设置完整性标签（即 `SetSecurityInfo`）。当前 workspace-write 沙箱拒绝，导致 emulator 无法准备临时目录。建议 DSH 侧提供「安卓模拟器/设备调试」任务预设（或允许一次性 `danger-full-access` 运行），否则本线所有冷启动类实测都必须由人工在沙箱外执行。

## 最小增量清单（本机补齐即可开工）

1. **JDK 21**（Temurin/Oracle 任一）
2. **Android Studio**（自带 SDK + 可勾选 NDK + 平台工具）
3. **真 Python 3**（非商店 stub）—— libnode gyp 需要
4. **CMake**（Windows 安装包）
5. 把 dsh 运行时的 node/pnpm 目录加进 PATH（或装独立 Node 24）
6. 一台安卓真机 + OEM USB 驱动（**arm64**，S-2/S-5/S-6 必需；模拟器是 x86_64，不可替代）
7. 沙箱外执行一次 `spike/evidence/EMU-1/emu1_boot.ps1` 完成 x86_64 模拟器冷启动实测（§6.3；工具链已就位，只差这一步）

> 挡住当前进度的按顺序是：**JDK + Android SDK/NDK**（壳构建与 T001 都无法开始）与**真 Python**（libnode 构建）。Node/pnpm 其实已经可用（运行时目录里），只是没进 PATH。
