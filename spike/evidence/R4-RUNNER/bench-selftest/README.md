# device-bench.ps1 模拟器预检自测（t22）

- 日期：2026-12-23 09:47–09:49（Asia/Shanghai）
- 脚本：`repo/spike/tools/device-bench.ps1`（t18 交付，本次首次真实执行）
- 目的：真机到手前验证脚本可运行性、参数解析、输出目录结构、summary.json 生成与采集完整性。
- 纪律：全程 `adb -s <serial>`；未 kill 任何进程、未 adb kill-server；未碰 5554 以外的设备操作之外的任何写入；5556 上 ps 无 dsh/node 进程（host2 t19 未在跑），只读采集无打扰。

## 1. 运行记录

| 设备 | 模式 | 目录 | 退出码 | 结果 |
|---|---|---|---|---|
| emulator-5554（API35, WebView 124.0.6367.219） | Preflight | `5554-api35-preflight/` | 3 | 采集完整（22 文件），模拟器被正确拒绝（预期） |
| emulator-5556（dsh_api37, API37.2, WebView 149.0.7827.5） | Preflight | `5556-api37-preflight/` | 3 | 采集完整（21 文件），模拟器被正确拒绝（预期）+ API37>targetMax36 警告（预期） |

两台均 `eligible_for_collection=False`，`rejection_reasons` 恰为三条预期项：
`ro.product.cpu.abi='x86_64'`、`uname -m='x86_64'`、emulator signals（qemu/qemu.avd_name/ranchu）。
`adb_state='device'`（get-state 修复后正确）。`integrity_failed=false`，manifest.sha256 独立复核一致
（样例：02-getprop.txt 75958f53… 与 manifest 逐字节一致）。

## 2. 发现的脚本 bug 与修复（改动限 device-bench.ps1，parser errors=0）

1. **adb 候选路径空参崩溃**（原 114–118 行）：`Join-Path $env:ANDROID_HOME 'platform-tools'` 在
   `$env:ANDROID_HOME` 未设置时对 `$null` 绑定抛
   `ParameterBindingValidationException: Cannot bind argument to parameter 'Path' because it is null`（exit 1）。
   → 改为逐候选判空后再 Join-Path。本机 adb 实际路径 `C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe`（脚本
   `repo\..\tools\asdk` 候选命中），adb version 1.0.41。
2. **`-Serial` 参数被清空**（原 148 行 `$script:Serial = ''`）：脚本级同名变量即 `-Serial` 参数本体，
   初始化把绑定值清成空串 → `Invoke-Preflight` 内 `$Serial` 恒空 → 永远走自动探测 → 双模拟器在时误报
   "Multiple adb devices"（exit -1）。→ 删除该初始化；`Invoke-Adb` 本就判空才加 `-s`（204–205 行），容忍未解析 serial。
   定位手段：脚本作用域调试输出（已删）。
3. **`get-state` 走 shell 通道**（原 441 行 `Invoke-Shell @('get-state')`）：get-state 是 adb 客户端命令而非
   shell 命令，`adb shell get-state` 在模拟器上输出 `/system/bin/sh: get-state: inaccessible or not found`，
   `adb_state` 被污染成错误文本（真机上同样会失败）。→ 改为 `Invoke-Raw -Arguments @('get-state')`，
   落 `01-adb-state.txt`，修复后两台均为 `device`。

修复后两台 Preflight 均一次跑通，未再改动判定逻辑/阈值口径（acceptance-checklist.md 未动）。

## 3. 与真机差异清单（模拟器上无意义/必失败的字段）

| 字段/阶段 | 模拟器上的情况 | 真机上的意义 |
|---|---|---|
| `ro.product.cpu.abi` / `uname -m` | x86_64（abilist 含 arm64-v8a 但为翻译层）→ 必触发拒绝 | 真机必须 arm64-v8a/aarch64，是脚本自检的硬门槛 |
| emulator signals（qemu/ranchu） | 恒为 4 项 → 恒拒绝 | 真机上应为 0；这是"不得用模拟器数据作性能基线"的代码级护栏 |
| GPU（`07-*`） | lavapipe/SwiftShader 翻译器，GLES 行含 swiftshader token → `not_assessed_emulator` | 真机需人工确认真实 SoC 驱动名；模拟器 GPU 数据不得作性能证据 |
| `page_size_bytes`（getconf PAGESIZE） | 4096（x86_64 宿主页） | 真机 arm64 应为 4096 或 16384；**16384 真机加载仍未测**（RD-12，模拟器非 ps16k 镜像答不了） |
| `page_size_max_prop` | 16384 只是宿主 CPU 能力面 | 真机是否真按 16 KB 加载由 linker 实际行为决定 |
| 冷启动/首启下载（T1/T2, 01/02） | 未跑（Preflight 模式不启动应用）；EMU-17 实测 API37.2 冷启动 +213.5 s | 真机首启下载 ≤15s/安装 ≤30s（阈值待拍板） |
| 稳态 RSS/峰值（T3, 04-memory） | Preflight 不采集；且翻译层内存画像失真 | 真机 ≤300 MB（PRD 出处待拍板） |
| 交互 P95/FPS（T4/T5, 05-interaction） | 软件渲染下无意义 | 真机 P95 ≤120 ms（S-6）、FPS 待拍板 |
| 保活/低内存 OOM（T7/T8, 06/07） | 模拟器无厂商 ROM 保活策略、无真实LMK压力 | 真机独占：S-5 五厂白名单、OOM 压力（T106） |
| 功耗（电池/电流） | 模拟器 dumpsys battery 为虚拟值 | 真机独占 RD 项 |
| `selinux`/`getenforce` | Enforcing（可采） | 真机同采，SELinux 域差异影响 dlopen 语义（t15） |
| WebView 版本（06-dumpsys-webviewupdate） | **可采且可信**：5554→124.0.6367.219、5556→149.0.7827.5，与 EMU-17 样本一致 | 真机同样可采，用于 Chromium 能力矩阵对齐 |
| `wm size/density`、`dumpsys battery`、`df -h /data`、`date`、`CLK_TCK` | 可采（基线值） | 真机同采，作环境基线 |

结论：Preflight 的"环境画像"类采集（getprop/uname/getenforce/wm/WebView/电池/存储/时钟）在模拟器上完整可跑、
parser errors=0、summary.json 结构完整；"性能/保活/GPU/16KB"类字段在模拟器上按设计拒绝或失真，
**N/A-emulator 是预期行为，不是脚本缺陷**。真机到手后同一命令即可开测：
`powershell -File repo/spike/tools/device-bench.ps1 -Serial <真机serial> -Mode All -Package <包名> -Activity <Activity>`（脚本模式集为 Preflight/Launch/Memory/Background/Soak/All，无 `Full`；`All` = Preflight+Launch+Memory+Background）。
