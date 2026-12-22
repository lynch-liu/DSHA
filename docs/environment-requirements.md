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
| 真机 | ❌ | 设备未接（S-2..S-6 需要） |

**唯一剩余**：真机（≥1 台安卓设备 + OEM USB 驱动）。NDK r30 × Node 24 兼容性在 T001 产物线首跑时验证（r30 偏新，必要时降 r27/r28）。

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
| adb | platform-tools 内 | 装机 / logcat / 深链回跳 | ❌ 无 |
| 设备 | ≥1 台（S-2..S-6）；M5 要 ≥8 台 × Android 10–16 | 验证 | ❌ 无 |
| USB 驱动 | OEM 驱动（尤其国产 ROM） | 真机调试 | ❌ 无 |

## 最小增量清单（本机补齐即可开工）

1. **JDK 21**（Temurin/Oracle 任一）
2. **Android Studio**（自带 SDK + 可勾选 NDK + 平台工具）
3. **真 Python 3**（非商店 stub）—— libnode gyp 需要
4. **CMake**（Windows 安装包）
5. 把 dsh 运行时的 node/pnpm 目录加进 PATH（或装独立 Node 24）
6. 一台安卓真机 + OEM USB 驱动

> 挡住当前进度的按顺序是：**JDK + Android SDK/NDK**（壳构建与 T001 都无法开始）与**真 Python**（libnode 构建）。Node/pnpm 其实已经可用（运行时目录里），只是没进 PATH。
