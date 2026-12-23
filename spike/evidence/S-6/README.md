# S-6 · 体积内存 · Evidence

> **状态：🧾 模板 · 待执行（尚无实测证据）** · 建立 2026-12-22 · 模板维护：文档/QA（docs2）
> 对应手册：[`spike/S-6-size-memory.md`](../../S-6-size-memory.md) · 前置：[S-2 evidence](../S-2/README.md) 判 Go（真实引擎 + libnode 产物）
> **填写规则**：`（待填）` 替换为实测值/实际命令；先保存原始数据（存本目录），再填表判定。未执行前不要勾选 Go/No-Go；不要把估算值或 S-1a 的 dist 实测写成本项结果。**S-6 只提供数据，不代替用户拍板**（简报见 [`docs/decisions/D-3-engine-delivery.md`](../../../docs/decisions/D-3-engine-delivery.md)）。
>
> **2026-12-24 · t60 · 真机 S-6 基线实测（本目录 [`真机/`](真机/README.md)）**：d25353bb（OnePlus 7T Pro / Android 12 / arm64-native）——变体 A split APK 181.6 MiB超手册 ≤120MB、贴线超 PRD ≤180MB、未触发 220MB 复评线；内存三档 PSS 230–398 MB / RSS 352–461 MB（超手册冷启 ≤350MB、在 PRD ≤1.2GB 内；对照 t25 模拟器 RSS 108 MB，真机 3.26–3.97×）；engine ready 冷启 ≈7.2 s（单样本超 P50≤5s 目标）；合成负载 CPU ≈9% 单核。综合判定 **部分通过/待阈值校准**（数据齐、阈值落两口径之间，交负责人统一口径）。弱网/首屏探针/功耗档/多样本未做，如实记遗留。
>
> **t12 拍板同步（2026-12-23，用户已定，优先于下方旧口径）**：**D-3＝A，首发引擎随 APK 内嵌**（不是首启下载）；**D-4＝APK `minSdk = 31`（Android 12）/`targetSdk = 36`**（引擎 native 的 NDK 目标 API 26 是编译参数，不重编）。本模板仍是**待填的实测模板**，尚无 S-6 实测；按 D-3 A 以**变体 A（含 `assets/engine.zip`）为发布验收对象**，变体 B/下载包作对照与越线复评，不再等 D-3 二选一；弱网下载只属 M3 OTA 或对照包，不是首启路径、不属 M1 首发。D-3/D-4 拍板、t14 主机 libnode 数据（非成品 APK）均不是 S-6 结果，不填入下表。**U-1 首发 ABI 仍待用户确认**，不预设只 arm64 或双 ABI。

## 1. 目的

回答：**首包 APK / 引擎包 / 内存占用是否在预算内？弱网（300KB/s）下引擎包下载进度 UI 是否可用？**并产出成品体积/内存基线，用于验证已拍板 D-3 A 的发布门禁、U-1 ABI 复核与后续 M3 OTA 弱网参考（弱网结果不属首发 M1 结论）。

### 1.1 口径前置说明（两套阈值并列，执行前必读，不擅自放宽）

| 指标 | 手册 S-6 初版阈值 | PRD 校准口径 | plan 触发线 / 补充口径 |
|---|---|---|---|
| 首包 APK | **≤120MB**（原文注“目标值按 PRD 校准”；步骤 1 写“壳 APK（含 libnode arm64）…超 120MB 则评估首启下载变体”；**未写明是否含 engine.zip**） | §8：APK（arm64，含 libnode/librg/engine.zip）目标 **≤180MB**（DSH-Android 基线约 110MB + dist ≈2.5MB + Web 平面依赖增量） | plan §2 S-6 / §9：APK **>220MB** 触发“首启下载引擎”方案讨论 |
| 引擎下载包（engine.zip） | **≤60MB**（升级链路下载的增量包；本模板按 **zip 文件字节数**理解初版阈值） | §7.1：engine.zip 是完整引擎 JS 包（非二进制差分），**zip ≈25–35MB；解压后 ≈60–90MB** | 两者都登记；解压后体积不套用 ≤60MB，只对照 PRD 估值区间 |
| 内存 | **冷启动内存 ≤350MB**；步骤 3 要求三档 RSS 采样（冷启动→首页、空闲 10min、跑一条会话） | §8：`:engine` 堆上限 **768MB**；**RSS 峰值（含 pnpm 子进程）≤1.2GB**；超限前 GC 提示/优雅停止 | 同时记 PSS 与 RSS；初版冷启阈值按 **RSS** 对照，PRD 峰值按全状态 RSS 对照 |
| 弱网下载 | 300KB/s 下引擎包下载进度 UI **可用** | §7.2：下载支持 Range 续传/多源等（M3 完整能力，spike 只验进度 UI 可用性） | 记录限速手段、实测吞吐、进度可见性与完成/失败表现 |
| 启动性能（补充，不替代手册判据） | — | §2.3/§8：引擎冷启 **P50≤5s / P90≤9s**；WebUI 首屏 **P50≤2.5s**；桥往返 P50≤15ms | plan §2 S-6：debug APK 测 **3 台不同档机**的 APK/解压体积、`:engine` RSS、**WebUI 首屏耗时**；S-2 另有“点击到首页可见 <10s”（口径不同，分别记录） |

> **冲突处理**：手册阈值注明“按 PRD 校准”。本模板不自行选边：先按手册初版阈值给初判，再按 PRD 预算给对照；落在两套之间时标 **“待阈值校准（发布口径，交负责人复评）”**，由负责人决定采用哪套口径，不自行宣布通过或放宽。首发按已拍板 D-3 A 实测 `含 engine.zip（首发包）`；`不含 engine.zip（瘦包基线）`与下载包仍登记作对照/越线复评，不预设为发布候选。

**已知上游输入（S-1a 实测 + dist 方案定稿 v1.0 的筛选口径，不是 S-6 结果）**：S-1a 工作树构建的前端 dist 原始 20 个文件共 4,027,494 字节（含 3 个 sourcemap 共 2,840,706 字节及 preview 等）。[`engine/dist-payload-plan.md`](../../../engine/dist-payload-plan.md) **定稿 v1.0（2026-12-22，R2 已 resolved，commit `6e31398`）** §2.3 按上游发布规则排除 `*.map`、`preview.html`、`preview/` 后，S-1a 参考发布载荷为 **14 个文件 857,748 字节**（`dist-sha8=287aa4e5`）；定稿同时明确：独立 CI job `build-dsh-web-dist` 从锁定上游 commit 干净构建、注入 `node_modules/@deepseek-ai/dsh-web-frontend/` 锚点、随整个 `<sha16>` 目录整树原子切换、不做 dist 单独热更、发布归档保留最近 4 个引擎版本、首版引擎即带 dist。上述只是前端 dist 一项上游参考，**不是 `engine.zip`/APK 实测**；正式发布件以 CI 构建、T102 打包和本项实测为准。

**术语**：`engine.zip` = 完整 JS 引擎包（PRD §7.1）；D-3 A 下首发那一份随 APK `assets` 内嵌出厂，后续升级仍走 OTA 下载路径（M3）。它**不是** bSDIFF/xdelta 二进制差分（PRD §10.1 P2）。「zip 自身字节/解压体积」与「APK 是否内嵌」分别登记，不把首启写成等待下载。

| 记录元信息 | 值 |
|---|---|
| 执行人 | （待填） |
| 执行日期（起止，ISO 8601 含时区） | （待填） |
| S-2 基线 | S-2 Go；证据 commit `（待填）` |
| 造包基线 | T102 脚本/commit 或 spike 打包脚本 commit `（待填）` |
| 最终结论 | （待填：Go / No-Go / 待阈值校准 / 部分通过待补测） |

## 2. 环境（设备 / NDK / 引擎版本）

### 2.1 前置核验

| 前置 | 核验方式 | 实测结果 |
|---|---|---|
| S-2 通过（真实引擎 + libnode 产物） | S-2 结果与证据 | （待填） |
| 可安装的壳 APK（plan 口径：debug APK；若同时有 release/候选包，分别标注并都测） | APK 路径、构建命令、sha256 | （待填） |
| 可用的 `engine.zip` 引擎包（完整 JS 引擎树：dsh 本体 + Web 平面 bundle + 前端 dist（注入 `node_modules/@deepseek-ai/dsh-web-frontend/`）+ 我们的 JS 插件 + 构建期补丁；**不含 profile / `plugin-sources/`**；由 T102 脚本或 spike 同口径打包产出） | 包路径、打包 commit/命令、sha256 | （待填） |
| 设备：plan 口径 3 台不同档机（低/中/高）；至少 1 台真机 | `adb devices -l`、逐台 `getprop` | （待填：几台/档位覆盖） |
| 下载进度 UI 可用（原型/测试入口，或 M3 T304 实现） | 构建/commit/入口 | （待填；未就绪则步骤 4 记未完成） |

### 2.2 被测设备（plan：3 台不同档位；每台一行）

| 设备编号/档位 | 型号/代号 | 真机或模拟器 | SoC | RAM | 可用存储 | Android / API | ROM 构建号 | WebView Chromium | 是否 root / 壳构建类型 |
|---|---|---|---|---|---|---|---|---|---|
| D-L（低档） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） |
| D-M（中档） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） |
| D-H（高档） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） |

> 体积是包属性，与设备无关；RSS 与启动耗时是设备相关，每台各测一次并列出完整原始值。缺档位如实记 §6，不把 1 台结果写成 3 台基线。

### 2.3 构建机与工具链（NDK / JDK / adb / 打包工具）

| 字段 | 实测值 |
|---|---|
| 构建机 OS | （待填） |
| JDK（`java -version`） | （待填；当前环境 Temurin 21.0.13.1+2） |
| Android NDK（libnode 同源；`source.properties`） | （待填；当前 r30，以 T001 实产为准） |
| Android SDK platforms / build-tools / adb | （待填；当前 android-37.2 / 37.0.0 / adb 1.0.41） |
| Gradle / AGP / 构建类型（debug/release、minify/shrink 是否开） | （待填） |
| Node / pnpm（造包用） | （待填；当前 Node v24.22.3 / pnpm 11.28.5） |
| 体积/压缩工具（`python -m zipfile` 等） | （待填） |
| 设备连接与供电/屏幕状态（采样时） | （待填） |

### 2.4 引擎与产物版本

| 字段 | 实测值 |
|---|---|
| 引擎版本 / pin commit | dsh `0.3.0-rc.4`；commit `（待填）` |
| libnode 产物 | 路径 `（待填）`；大小 `（待填）`；sha256 `（待填）`；NDK `（待填）` |
| profile / 补丁状态 | `（待填）`；已知先裸跑上游/补丁以实际为准 |
| 首发包候选 APK（内嵌 engine.zip，变体 A） | 路径 `（待填）`；debug/release `（待填）`；构建 commit `（待填）`；sha256 `（待填）` |
| 瘦包基线 APK（不含 engine.zip，变体 B） | 路径 `（待填）`；debug/release `（待填）`；构建 commit `（待填）`；sha256 `（待填）` |
| engine.zip | 路径 `（待填）`；zip 字节 `（待填）`；解压后字节 `（待填）`；文件数 `（待填）`；sha256 `（待填）`；是否含 `node_modules/@deepseek-ai/dsh-web-frontend/dist` 锚点包、是否混入 `*.map`/`preview.html`/`preview/`（定稿 v1.0：应含 dist 且不含上述排除项，实测如实填） `（待填）` |
| 安装后引擎目录 | `files/engine/<sha16>/` 实际路径/大小 `（待填）` |

## 3. 执行命令

> 约定：`<OUT>`=`spike/evidence/S-6`，`<PKG>`=applicationId，`<PID>`=目标进程 PID。下例 PowerShell；实际执行命令与参数原样回填 §4。**仅在测试设备上安装/清数据**；不卸载用户日常设备上的正式应用。

### 3.1 步骤 1–2 · 体积测量（APK 两个变体 + engine.zip + 解压后）

```powershell
# 文件字节数与哈希（PowerShell）
Get-Item <APK_WITH_ENGINE>, <APK_WITHOUT_ENGINE>, <ENGINE_ZIP> | Select-Object Name, Length
Get-FileHash <APK_WITH_ENGINE>, <APK_WITHOUT_ENGINE>, <ENGINE_ZIP> -Algorithm SHA256 | Format-List
# 归档成员清单（压缩前/后字节）：python -m zipfile -l <archive>
python -m zipfile -l <APK_WITH_ENGINE> | Tee-Object -FilePath spike/evidence/S-6/apk-with-engine-listing.txt
python -m zipfile -l <APK_WITHOUT_ENGINE> | Tee-Object -FilePath spike/evidence/S-6/apk-without-engine-listing.txt
python -m zipfile -l <ENGINE_ZIP> | Tee-Object -FilePath spike/evidence/S-6/engine-zip-listing.txt
# 解压后总字节与文件数（解到临时目录；也可直接对 zipfile 清单求和 file_size）
python -m zipfile -e <ENGINE_ZIP> <TMP_EXTRACT_DIR>
Get-ChildItem <TMP_EXTRACT_DIR> -Recurse -File | Measure-Object Length -Sum -Count
```

安装与确认：

```powershell
adb install -r <APK>
adb shell dumpsys package <PKG> | Select-String -Pattern 'versionName|versionCode|primaryCpuAbi|codePath|debuggable'
adb shell pm path <PKG>
# 设备侧安装后引擎目录大小（debug 构建；run-as 不可用时改写实际取证方式）
adb shell run-as <PKG> du -sk files/engine/<sha16>
adb shell run-as <PKG> find files/engine -type f | wc -l
```

记录点（字节 → 同时给 MiB，注明 1 MiB=1,048,576 B 与四舍五入）：
- APK 变体 A（含 engine.zip）总字节；成员中 `lib/arm64-v8a/libnode.so`、`librg` 等 `.so`、`classes.dex`、`resources.arsc`、`assets/engine.zip`（在 APK 内通常已压缩，记录 APK 内条目大小与原始大小）各占多少；是否含其它 ABI（arm64 首发 only 是否符合预期）。
- APK 变体 B（不含 engine.zip）总字节；与 A 的差值。
- debug 与 release 若都测：分别登记，不混为一个数；发布门禁优先看成品/release 候选（若尚不存在，明确标 debug 值并注明偏大/非最终）；D-3 已拍板 A，数据用于验证/复评而不是二选一。
- `engine.zip`：zip 字节（下载量）、解压后总字节（安装占用）、文件数、sha256；是否含注入锚点 `node_modules/@deepseek-ai/dsh-web-frontend/`（最小 `package.json` + `dist/**`）、是否混入 `*.map`/`preview.html`/`preview/`、是否误带 profile/`plugin-sources/`（按定稿 v1.0 与 PRD §7.1 记录观察，发现偏差如实登记遗留，不在本项自行裁剪产物）。
- 解压后目录若保留在设备 `files/engine/<sha16>`，记录 `du -sk`（KB）与解压目录合计，解释差值（块对齐/文件系统）。
- 估算（**不是实测**）：若只有壳 APK 与 engine.zip 两个数，可在 §6 记“首发包估算 ≈ 壳 APK + engine.zip 增量（需实打包含 engine.zip 的 A 包实测确认）”，禁止把估算填进实测列。

### 3.2 步骤 3 · 内存三档 RSS 采样（每台设备分别执行）

1. 冷启动前：`adb shell am force-stop <PKG>`（记录此时刻）。安装后首次冷启动与后续冷启动可能不同（首次有解压/初始化），记录是哪一种。
2. 启动到首页可见后立即采样“冷启动→首页”。找齐进程树（`:engine` 主进程及其派生的 node/pnpm 子进程，如存在）。

```powershell
adb shell am force-stop <PKG>
adb shell am start -W -n <PKG>/<ACTIVITY>
adb shell ps -A | Select-String -Pattern '<PKG>|node|pnpm'
adb shell pidof '<PKG>:engine'
adb shell pidof <PKG>
# 主进程与每个子进程各采样：
adb shell dumpsys meminfo <PID> | Tee-Object -FilePath spike/evidence/S-6/<设备>-meminfo-cold-<PID>.txt
adb shell "cat /proc/<PID>/status | grep -E 'Name|VmPeak|VmRSS|VmHWM'" | Tee-Object -FilePath spike/evidence/S-6/<设备>-procstatus-cold-<PID>.txt
```

3. **空闲 10min**：保持 App 在后台或前台（记录实际状态、屏幕亮灭、是否 USB 供电、是否插调试器），T0 起等待 ≥600s 后再采同一组数据，命名 `*-meminfo-idle10min-*.txt`。
4. **跑一条会话**：发一条消息并拿到回复（记录模型/录制来源、是否真实网络、消息长度量级）。在发送前、等待/流式回复中、完成并稳定后分别采样；至少记录过程中的峰值（多采几次或读 `VmHWM`）与稳定值，命名 `*-meminfo-session-*.txt`。
5. 记录堆上限依据：引擎启动参数 / `NODE_OPTIONS` / 引擎日志中的堆上限设置（PRD 要求 `:engine` 堆上限 768MB），实际值 `（待填）`。

**采样字段说明**：
- **PSS**：`dumpsys meminfo <PID>` 中的 TOTAL PSS（KB）；多进程时逐 PID 记录后求和（注明是否包含子进程）。
- **RSS**：`/proc/<PID>/status` 的 `VmRSS`（kB）；多进程逐个记录后求和；`VmHWM` 为该进程启动以来 RSS 高水位（峰值）参考，子进程各自独立。
- 若设备/内核读不到 `/proc/<PID>/status`，记录实际替代工具与限制，不编数据。
- 不要挂调试器/内存分析器采样（会改变数值）；若必须用，注明工具及其开销。
- 空闲 10min 等待期间不要重启引擎/切换 App，否则该档作废重测并在备注说明。

**内存采样记录表（每台设备一份；下表为槽位）**：

| 设备 | 状态 | 采样时刻/相对 T0 | `:engine` 主 PID | 子进程 PID（node/pnpm 等） | PSS 合计（KB/MB） | RSS 合计（KB/MB） | 高水位参考 VmHWM | 备注（首次冷启/解压/GC/屏幕状态） |
|---|---|---|---|---|---|---|---|---|
| （待填） | 冷启动→首页 | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） |
| （待填） | 空闲 10min | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） |
| （待填） | 跑一条会话（峰值/稳定） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） |

### 3.3 步骤 4 · 弱网（300KB/s）引擎包下载进度 UI

> D-3 已选 A：首启不下载引擎、不依赖弱网；本步骤的下载进度 UI 只对应 M3 OTA 升级（或对照下载包），不属 M1 首发范围。模板保留该行作为 S-6 完整口径；若下载进度 UI/升级链路尚未就绪，记“未完成/不适用首发”，不得伪造通过，也不得把它写成阻断首启的项。

1. 记录限速手段：模拟器控制台 `network speed`/`network delay`（记录实际命令与档位）或真机经代理/路由器/流量整形限速（工具、配置、实测吞吐）。目标 **300KB/s**；同时记录实测平均吞吐（字节/用时）是否贴近目标。
2. 清空测试机的下载缓存/升级状态（仅测试设备；记录实际方式），开始下载已知大小的 `engine.zip`；从点击下载到安装/校验完成录屏与截屏。记录各阶段时间点（开始、首个进度更新、进度里程碑、下载完成、校验/安装结果）。

```powershell
adb shell screenrecord --bit-rate 4000000 --time-limit 180 /sdcard/s6-weak-network.mp4
# 另在进度 0%/中间/接近完成/完成或失败时各截一张：
adb shell screencap -p /sdcard/s6-dl-<阶段>.png
adb pull /sdcard/s6-weak-network.mp4 spike/evidence/S-6/
```

记录点：进度 UI 是否可见并持续更新（百分比/已下载字节/速度/预计剩余——实际显示了哪些就记哪些）；300KB/s 下是否卡顿、ANR、进度停滞；应用退后台/回前台时进度表现（若做）；下载失败/取消时有无可读提示（如实测到）；屏幕常亮与网络状态；若录屏 180s 上限不够，分段录制并标注。参考估算（**非实测**）：25–35MB 在 300KB/s 下约 85–120s，仅用于判断录制时长。

### 3.4 plan 补充 · 3 台档位机 × WebUI 首屏/引擎冷启耗时

- 每台设备做多次冷启动（记录次数，如 3–5 次；逐次列原始值，不伪造分位数）；清后台后触发，用 `screenrecord` 回放数帧或日志时间戳计“点击→首页可见”（与 S-2 同口径）及 WebUI 首屏可见耗时（定义：从启动到 WebUI 首屏内容可见/可交互，记录选取的帧或日志依据）。
- 若用 debug 构建，需注明 debug 性能不代表 release 的绝对值，仅作基线对比。
- PRD 参照：引擎冷启 P50≤5s/P90≤9s；WebUI 首屏 P50≤2.5s；S-2 口径点击→首页可见 <10s。桥往返 P50≤15ms 若顺带能测则记，不属 S-6 必测。

| 设备（档位） | 构建类型 | 运行序号 | 点击→首页可见（ms） | 引擎冷启（ms） | WebUI 首屏（ms） | 计时方法/证据 |
|---|---|---|---|---|---|---|
| （待填） | （待填） | 1 | （待填） | （待填） | （待填） | （待填） |

## 4. 原始输出

> 原始文件存本目录；以下全部为待填占位。

### 4.1 证据文件清单

| 文件（本目录） | 产生步骤 | 内容 | 状态 |
|---|---|---|---|
| `apk-with-engine-listing.txt` / `apk-without-engine-listing.txt` / `apk-sha256.txt` | 3.1 | APK 成员清单与哈希、构建类型/commit | （待填） |
| `engine-zip-listing.txt` / `engine-zip-sha256.txt` | 3.1 | engine.zip 清单、大小、哈希 | （待填） |
| `size-table.md` | 3.1 | 体积实测汇总表（下 4.2） | （待填） |
| `<设备>-meminfo-cold-*.txt` / `*-idle10min-*.txt` / `*-session-*.txt` | 3.2 | dumpsys meminfo 原始导出 | （待填） |
| `<设备>-procstatus-*.txt` | 3.2 | `/proc/<PID>/status` 原始导出（VmRSS/VmHWM） | （待填） |
| `memory-table.md` | 3.2 | 三档内存汇总表（下 4.3） | （待填） |
| `s6-weak-network.mp4` + `s6-dl-*.png` + `weak-network.md` | 3.3 | 弱网录屏、进度截图、限速与时间点记录 | （待填） |
| `startup-timing.md` + 录屏 | 3.4 | 三档机启动/首屏原始耗时与证据 | （待填） |

### 4.2 体积实测汇总（只填实测；估算另起一行明确标注）

| 对象 | 实测字节 | 换算 MiB | 证据/备注 |
|---|---|---|---|
| APK 变体 A：含 engine.zip（构建类型：待填） | （待填） | （待填） | 首发包候选；sha256 待填 |
| APK 变体 B：不含 engine.zip（构建类型：待填） | （待填） | （待填） | 瘦包基线；sha256 待填 |
| engine.zip（下载包，zip 字节） | （待填） | （待填） | sha256 待填 |
| engine.zip 解压后总字节 / 文件数 | （待填） | （待填） | 安装占用 |
| 设备 `files/engine/<sha16>` 占用（可选参考） | （待填） | （待填） | `du -sk` |

APK / engine.zip 内主要成员分解（摘录关键行，完整见清单）：

```text
（待填：如 APK 内 lib/arm64-v8a/libnode.so、librg*.so、classes.dex、assets/engine.zip 等的大小；engine.zip 内如 node_modules/@deepseek-ai/dsh-web-frontend/dist/index.html、assets/*.js、*.css、字体等成员大小。按定稿 v1.0，dist 真实落点是 node_modules/@deepseek-ai/dsh-web-frontend/，不是独立 web/；profile/、plugin-sources/ 不属 engine.zip，不是预期成员）
```

### 4.3 内存实测汇总（每台设备三档；同时给 PSS 与 RSS）

| 设备/档位 | 冷启动→首页 RSS（MB） | 冷启动→首页 PSS（MB） | 空闲 10min RSS（MB） | 跑一条会话 RSS 峰值（MB） | 会话稳定后 RSS（MB） | 实测堆上限（若可取证） | 证据文件 |
|---|---|---|---|---|---|---|---|
| （待填） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） |

关键原始摘录（注明来源文件与行号）：

```text
（待填：dumpsys meminfo TOTAL 行、/proc/<PID>/status VmRSS/VmHWM 行、进程树）
```

### 4.4 弱网下载记录

| 字段 | 实测值 |
|---|---|
| 限速手段与实际配置（命令/工具） | （待填） |
| 目标吞吐 / 实测平均吞吐 | 300KB/s；实测 `（待填）` KB/s |
| 下载包字节 / 录制覆盖的时间段 | （待填） |
| 进度 UI 是否可见、更新是否连续 | （待填） |
| 首次进度出现时间 / 下载完成时间 / 安装或校验结果 | （待填） |
| 异常（停滞/ANR/失败提示/取消）与截图 | （待填） |
| 证据文件 | `s6-weak-network.mp4`、`s6-dl-*.png`、`weak-network.md` |

```text
（待填：进度更新原始日志/时间点摘录）
```

### 4.5 启动/首屏耗时原始值（plan 补充）

```text
（待填：逐设备逐次实测值与录屏/帧证据；不足 3 台或未测的档位注明）
```

## 5. 判定（Go/No-Go 及阈值）

### 5.1 阈值与实测对照（两套口径并列；初判不擅自放宽）

| # | 指标 | 手册初版阈值 | 实测（引用 §4） | 手册初判（达标/未达标/待填） | PRD 预算/口径 | PRD 对照（预算内/超预算/待填） |
|---|---|---|---|---|---|---|
| 1 | 首包 APK——变体 A 含 engine.zip（首发包候选） | ≤120MB（初版；是否含 engine.zip 原文未明示，见 §1.1） | （待填） | （待填） | ≤180MB 目标（arm64 含 libnode/librg/engine.zip）；>220MB 触发首启下载讨论 | （待填） |
| 2 | 首包 APK——变体 B 不含 engine.zip（瘦包/首启下载方案的壳 APK） | ≤120MB（贴合手册步骤 1“壳 APK（含 libnode arm64）超 120MB 则评估首启下载变体”） | （待填） | （待填） | 记录为瘦包基线；PRD 180MB 针对完整 APK | （待填） |
| 3 | 引擎下载包 engine.zip（zip 字节） | ≤60MB | （待填） | （待填） | ≈25–35MB（PRD §7.1 估值） | （待填） |
| 4 | engine.zip 解压后体积 | —（初版未给阈值；仅登记，解释与 PRD 估值关系） | （待填） | 记录项 | ≈60–90MB（PRD §7.1 估值） | （待填） |
| 5 | 冷启动→首页 内存（RSS） | ≤350MB | （待填） | （待填） | RSS 峰值（含 pnpm 子进程）≤1.2GB | （待填） |
| 6 | 空闲 10min / 跑一条会话 内存峰值（RSS） | 需采样（初版只给冷启动阈值；其余两档登记并对照 PRD） | （待填） | （待填） | 全状态 RSS 峰值 ≤1.2GB；堆上限 768MB | （待填） |
| 7 | 弱网 300KB/s 引擎包下载进度 UI | 可用 | （待填） | （待填） | 下载体验要求见 PRD §7.2（进度/可取消等 M3 完整实现） | （待填） |

**plan 补充对照（不作手册 Go 判据，交发布/性能基线）**：

| # | 指标 | 参照 | 实测 | 结论 |
|---|---|---|---|---|
| P1 | 三台不同档机 | plan：3 台不同档机（低/中/高） | （待填：实际覆盖） | （待填） |
| P2 | 引擎冷启耗时 | PRD：P50≤5s / P90≤9s；S-2：点击→首页可见 <10s | （待填） | （待填） |
| P3 | WebUI 首屏耗时 | PRD：P50≤2.5s | （待填） | （待填） |
| P4 | 构建类型 | plan：debug APK（发布复评另看成品/release 候选实测，或明确标注用 debug 值；D-3 已拍板不由此二选一） | （待填） | （待填） |

### 5.2 判定规则

1. **手册初判**：首包/瘦包变体 B ≤120MB、engine.zip（zip）≤60MB、冷启 RSS ≤350MB、弱网下载进度 UI 可用——四项按上表逐项判定；手册初版阈值全部达标且 PRD 预算不超 → **Go（手册口径）**。
2. **落在两套口径之间**（如超出手册初版但仍在 PRD ≤180MB / RSS ≤1.2GB 预算内）：不得擅自判 Go 或直接放宽；标 **“待阈值校准（发布口径，交负责人复评）”**，把两套对照与实测提交负责人决定统一口径。
3. **超出 PRD 预算**（APK 超 ≤180MB 目标、RSS 峰值超 ≤1.2GB、堆超 768MB）：不得判 Go；记 **No-Go（预算未达）** 或按负责人裁定进入瘦身/复评。变体 A（含 engine.zip）>220MB 触发的是 plan §9/§2 S-6 的**方案复评**；用户已拍板 D-3 A，复评先查体积构成、首发 ABI（U-1 待确认）与发布/范围补救，**不自动改成首启下载引擎，也不由执行者自行改拍板**；≤220MB 但 >180MB 也需给出瘦身缓解计划。
4. **数据缺口**：缺设备档位、只测 debug 未注影响、未做弱网进度验证、原始导出缺失 → 不得判 Go，记“部分通过/未完成”。

### 5.3 发布门禁 / U-1 复核的实测输入（实测后勾选；D-3/D-4 已拍板，不在本表重开；U-1 由用户确认）

- [ ] 变体 A（含 engine.zip）实测 `（待填）` MB：≤180MB 目标内 / 超目标（≤220MB）/ >220MB 触发复评。
- [ ] 变体 B（不含 engine.zip）实测 `（待填）` MB：≤120MB / >120MB。
- [ ] engine.zip 实测 `（待填）` MB（zip）/ 解压后 `（待填）` MB：对照 PRD ≈25–35MB / ≈60–90MB。
- [ ] 冷启 RSS `（待填）` MB；全会话 RSS 峰值 `（待填）` MB；是否超 PRD 1.2GB / 堆 768MB：是/否。
- [ ] 弱网 300KB/s 进度 UI：可用 / 不可用 / 未测。
- [ ] 需提交负责人校准的阈值/口径歧义：（待填）
- 关联简报：[`docs/decisions/D-3-engine-delivery.md`](../../../docs/decisions/D-3-engine-delivery.md)（**状态：✅ 已拍板选 A，§7 决策记录**）。实测只作发布验收/复评证据，不改写已拍板 D-3/D-4；如数值与预算/目标冲突，按 §5.2 交负责人复评并如实记入，不预填结果。

### 5.4 结论

- [ ] **Go（手册初版口径 + PRD 预算内）**
- [ ] **No-Go（超 PRD 预算或阻断项）**
- [ ] **待阈值校准（落在两套口径之间，交负责人/发布复评）**
- [ ] **部分通过 / 未完成（待补测）**

结论摘要（只引用 §4 实测）：（待填）

判定人 / 日期：（待填）

回填清单：[ ] 更新 `spike/README.md` 状态表 · [ ] 写 `spike/S-6-result.md` · [ ] 实测登记到 PRD/D-3 简报相关预算复核槽（不改拍板） · [ ] 阈值口径提交负责人。

## 6. 遗留问题

| 编号 | 遗留问题 / 偏差（含未测项） | 影响 | 归属（任务/人） | 关闭条件 | 状态 |
|---|---|---|---|---|---|
| S6-01 | （待填） | （待填） | （待填） | （待填） | 待处理 |

补充记录：
- **阈值口径待校准项**（必须逐条列出：手册初版 vs PRD 的差异、本次实测落在哪边、建议由谁拍板）：（待填）
- 设备档位不足 3 台或仅使用 debug 包的说明与影响：（待填）
- 采样局限（RSS 峰值可能被采样间隔低估、VmHWM 仅单进程、子进程退出后不可读等）：（待填）
- 待 T102 正式造包后需复测的项（debug 包 vs release 包、真实 `engine.zip` 大小与解压后体积、锚点注入与 sourcemap/preview 排除是否符合定稿 v1.0）：（待填）
- 待 M3 能力（下载器 Range/续传/验签/回滚）的完整验证不属 S-6 结论范围，记录对接任务：（待填）
