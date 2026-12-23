# R4-RUNNER · 真机验收执行清单（t18 草案 v0.1）

> **状态（2026-12-23）**：这是**待执行的验收入口规范**，不是验收报告。尚无壳 APK 的实测产物，也没有任何真机测量值；下列 01–08 全部 `NOT RUN`，不得据此写「达标 / Go」。
>
> 采集脚本：[`spike/tools/device-bench.ps1`](../../tools/device-bench.ps1)。目前只在 gitignored 的 fake-adb 夹具上自测了采集流程，**夹具数字不是设备实测，不入证据**。真实硬件、真实候选 APK、人工交互/OEM 步骤仍待执行；只能在真机上做的项目见 [`real-device-only.md`](real-device-only.md)。
>
> 上游依赖未齐：S-2 的 arm64 真机 R4 尚未开始，T001-L 修复产物与壳 APK 均未落仓。本清单可与构建并行评审，但不能把模拟器翻译层、构建机或 fake adb 的结果填入真机结论。

## 0. 使用方式

### 0.1 一条命令先采集机器可采的部分

前提：Windows 主机已装 adb（PATH，或仓库同级 `tools/asdk/platform-tools/adb.exe`）；**一台已解锁、已授权 USB 调试的真实 arm64 Android 手机**；已拿到候选 APK、实际 `applicationId`、Launcher Activity 和引擎进程名。

```powershell
Set-Location C:\LOCAL\DSHA\repo
# 先用默认 Preflight（只读，不改变设备）；退出码 0 才继续
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\spike\tools\device-bench.ps1 -Mode Preflight -Serial '<真实设备序列号>'

# 真实测试包可用后：一条命令跑 Preflight + Launch + Memory + Background(home)
# 占位符全部替换；脚本不安装不存在的示例包。
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\spike\tools\device-bench.ps1 -Mode All `
  -Serial '<真实设备序列号>' -Package '<applicationId>' -Activity '<LauncherActivity>' `
  -EngineProcess '<applicationId>:engine' -Apk '<候选APK绝对路径>' -InstallApk
```

- 默认输出到**新建**的 `repo/out/device-bench/<UTC 时间戳>/`（gitignored）；或给 `-OutputDir` 一个新建/空的绝对目录，脚本拒绝覆盖非空目录。一次 `-Mode All` 默认包含 Memory 的 10 分钟空闲等待和 Background 的 5/15 分钟检查点，需保持连接与供电。
- 已装好测试包时可去掉 `-InstallApk -Apk`；只测量不安装。其他模式：`Launch`、`Memory`、`Background`（默认检查点 5/15 分钟，默认发 HOME；`-BackgroundScenario sleep` 为 HOME+灭屏）、`Soak`（默认检查点 5/15/360 分钟，可用 `-CheckMinutes '5,15,360'`；只是采样器，**不等于**已实现 6h 保活或耗电判定）。`-EngineProcess` 默认值为 `-Package` 加 `:engine`，必须以真实成品进程名为准，不假设它已存在。
- 所有 `adb -s $Serial` 只指向指定真机；不要用 `dsh_x86_64`、`dsh_api37` 或任何模拟器填验收表。脚本预检会用 ABI/ABI list/`uname -m`/qemu 标记识别并拒绝模拟器。

### 0.2 退出码与判定权

| 退出码 | 含义 | 能否写「通过」 |
|---|---|---|
| 0 | 请求的采集模式跑完；预检合格，若含 Launch 则启动/截图/哈希核对均正常 | **不能**。只说明原始数据采集完成，尚需按 01–08 人工判定；GPU 的 `hardware_candidate_requires_human_review` 也必须人工确认 |
| 3 | 预检拒绝（未授权/离线、非真 arm64、模拟器、API<31 等） | 不能；停止后续，不得换模拟器凑数 |
| 4 | 采集完成但启动失败、截图失败、安装失败或 APK 哈希不一致等 | 不能；按失败证据定位，不覆盖为成功 |
| 2 | 用法/依赖错误，尚未采集 | 不能 |
| 1 | 脚本运行异常 | 不能；保留错误原文 |

脚本只做采集与一致性检查，不计算 P50/P90/P95、不判 Go/No-Go，也不替代登录、发消息、点击系统权限框、厂商白名单设置等人工步骤。

### 0.3 新开一次证据 run

模板：[`acceptance-template/README.md`](acceptance-template/README.md)。**不要把实测写进模板。**

```powershell
# 在 repo 根目录；run-id 示例 20261223-0930-<设备代号>-<build短哈希>，实际自定且唯一
$runId = '<run-id>'
$runDir = "spike/evidence/R4-RUNNER/acceptance/$runId"
Copy-Item -Recurse -LiteralPath 'spike/evidence/R4-RUNNER/acceptance-template' -Destination $runDir
# 机器采集进独立 automated/；该目录需尚不存在
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\spike\tools\device-bench.ps1 -Mode All `
  -Serial '<serial>' -Package '<applicationId>' -Activity '<LauncherActivity>' `
  -Apk '<候选APK绝对路径>' -InstallApk -OutputDir "$runDir/automated"
```

原始 adb 输出保持只读，`result.md` 记结论，`RUN-RESULT.md` 汇总八项。任何失败也归档。**脱敏**：URL 中 token、Cookie、API key、登录凭据、隐私通知正文不入仓；原始文件里若出现，归档前只把敏感值替换成 `<redacted>` 并注明。不要为了好看删掉失败/权限拒绝的原始回显。

### 0.4 证据命名规则

- 每个 run 内固定八个主题目录 `01-…` 到 `08-…`；手工新增证据放对应目录，以 `NN-` 开头且小写连字符命名，如 `04-fd-sample-01.txt`。
- 机器原始证据统一放 `automated/`，保留脚本原文件名与 `manifest.sha256`，不改写。每个 `result.md` 引用具体相对路径；截图用 PNG、原始文本用 UTF-8、CSV 必须有表头与单位。
- 每条结论必须能追到：设备序列号（或统一代号）+ 日期时间 + APK/引擎版本与哈希 + 测量定义/样本数 + 原始文件。无证据填 `NOT RUN`，采集失败填 `BLOCKED`，不合门槛填 `FAIL`，只有证据和判据都满足才填 `PASS`。

## 1. 阈值与口径（引用磁盘原文）

行号是 2026-12-23 本稿写入时的磁盘位置，文档并行编辑后以同句原文重定位。

| 编号 | 指标 / 口径 | 原文阈值或判据 | 来源 | 本清单位置 |
|---|---|---|---|---|
| T1 | 冷启动到可交互（产品 KPI） | P50 ≤5s，P90 ≤9s；是分布目标，单次或 3 次样本不能宣称 P50/P90 达标 | `docs/PRD-DSH-WebUI-Android.md:112` | 05 |
| T2 | 引擎冷启 / WebUI 首屏 / 桥往返 | 引擎冷启 P50≤5s、P90≤9s；WebUI 首屏（含 JS 解析）P50≤2.5s（中端机）；工具调用桥往返 P50≤15ms | `docs/PRD-DSH-WebUI-Android.md:576` | 05 / 04 |
| T3 | S-2 功能通过线（与 T1/T2 不同口径） | 引擎拉起 **<10s（从点击到首页可见）**；webserver 绑 `127.0.0.1:0` 随机回环端口 | `spike/S-2-bionic-engine.md:29`；同文 §步骤 3–4 | 04 / 05 |
| T4 | 首次成功对话 / 引导后首条消息 | 首启到首次成功对话 P50≤60s（含授权）、失败率≤3%；引导完成后 30s 内可发第一条消息 | `docs/PRD-DSH-WebUI-Android.md:110`、`:362`（FR-ONB-1） | 02 / 03 |
| T5 | 引擎握手 / 生命周期 / 崩溃恢复 / UI 异常 | 壳等握手超时 30s；空闲 5min 后 shutdown（关闭常驻时 5min±30s）、常驻开启后 6h 后台不被杀（白名单机型实测）；重启退避 1/2/4s、10min 内 3 次失败熔断；拔网/杀进程/切后台 30min 状态正确 | `docs/PRD-DSH-WebUI-Android.md:374–376`（FR-ENG-4/5/6）、`:410`（FR-UI-2） | 04 / 07 |
| T6 | 内存 | 初版手册：冷启动 RSS **≤350MB**；PRD：`:engine` 堆上限 **768MB**，全状态 RSS 峰值（含 pnpm 子进程）**≤1.2GB**；同时登记 PSS。两套不得混写、不得自行放宽 | `docs/PRD-DSH-WebUI-Android.md:576`；`spike/evidence/S-6/README.md:19,143–144,256–261,273–277` | 06 |
| T7 | 安装包 / 存储 | APK 含 `libnode/librg/engine.zip` 目标 ≤180MB；手册初版首包 ≤120MB，>220MB 触发复评，冲突交负责人；低于 200MB 可用空间阻止升级，建议预留 500MB | `docs/PRD-DSH-WebUI-Android.md:577–578`；`spike/evidence/S-6/README.md:17,256,273–277` | 02 / 08 |
| T8 | 平台与内核 | minSdk 31；目标矩阵 Android 12–16（API 31–36）；WebView 内核 ≥120；API>36 原值另记、不自动纳入矩阵；<120 只能走只读降级而非全功能通过 | `docs/PRD-DSH-WebUI-Android.md:199,581`；`docs/RUNBOOK-device.md:110,123`；`docs/RUNBOOK-device.md:65–137`（A1–A8） | 01 / 03 |
| T9 | 设备接入硬门槛 | 状态 `device`；主 ABI=`arm64-v8a`、abilist 含 `arm64-v8a`、`uname -m`=`aarch64`，且非 qemu 模拟器；API 31–36；SELinux 原值（零售默认 Enforcing）；WebView 包名/版本/启用；`/data/local/tmp` 可写、空间足够、工具在位 | `docs/RUNBOOK-device.md:65–137` | 01 |

### 1.1 任务示例里出现、但磁盘尚无正式出处的预算——只登记，不判过

以下数字来自 t18 分工示例（「下载≤15s、安装≤30s、稳态 RSS≤300MB、交互 P95≤120ms、FPS 阈值」）。截至本稿落盘，在 PRD、RUNBOOK、S-6 中**未找到这些指标的正式阈值与测量定义**；且 D-3 已拍板 A（首发内嵌引擎，不实现首启下载），当前首发验收没有「首次下载引擎包」这一步。故：

| 候选预算 | 本稿处理 |
|---|---|
| 客户端下载引擎包 ≤15s | 不设 Pass/Fail。M3 OTA/弱网另定义；当前内嵌首发记 N/A，不拿弱网 300KB/s 的 M3 参考数值冒充首发门槛 |
| 安装 ≤30s | 可由执行人用主机秒表/时间戳记录 `adb install` 往返，放 `02-install-timing.md`；无负责人确认的正式阈值前只报原值 |
| 稳态 RSS ≤300MB | 只报 RSS/PSS 原值。与 S-6 冷启 ≤350MB 是不同状态/口径，不互相替代，也不据此判 Fail |
| 交互 P95 ≤120ms、FPS 阈值 | 脚本**不测**点击到帧的端到端延迟，也不计算帧率分布；需指定设备档位、场景、埋点/高速摄像/Perfetto 方法与正式阈值，由负责人确认后才判 |

如负责人要采用这些预算，请把指标定义、样本量、设备档位与来源写入 PRD/任务书后再升级本表；执行人不得静默当硬门槛。

## 2. 八项验收

每项均有 `result.md`，建议固定小节：状态（PASS/FAIL/BLOCKED/NOT RUN）、结论一句、证据表、未覆盖/偏差。

### 01 · 设备身份、平台基线与接入资格

**回答**：这台机器是不是可计入结论的「真 arm64 测试环境」？对应 RUNBOOK A1–A8。

**执行**

```powershell
# 自动：Preflight 已采下表全部只读项，不做任何应用变更
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\spike\tools\device-bench.ps1 -Mode Preflight -Serial '<serial>' -OutputDir '<runDir>\automated'
# 人工补：设置 → 关于手机/我的设备 的实际 ROM 名、版本与机型截图；GPU 渲染路径人工复核
```

自动原始文件：`00-host-adb-version.txt`、`00-adb-devices-l.txt`、`01-adb-state.txt`、`02-getprop.txt`、`03-uname-m.txt`、`04-getenforce.txt`、`05-wm-size.txt`、`05-wm-density.txt`、`06-dumpsys-webviewupdate.txt`、`07-dumpsys-SurfaceFlinger.txt`、`07-gpu-signal-source.txt`、`08-df-data.txt`、`08-proc-meminfo.txt`、`09-dumpsys-battery.txt`、`10-device-date.txt`、`11-clock-ticks.txt`、`12-getconf-pagesize.txt`、`run-status.json`、`summary.json`。人工：`01-about-phone.png`（放本项目录）、`01-gpu-review.md`。

**判定（全部硬门槛才 PASS；脚本 exit 0 本身不算 PASS）**

- **A1/A2 在线**：`adb` 版本正常；目标序列号状态 `device`，`get-state`=`device`。`unauthorized/offline` → BLOCKED，先解锁/授权/重连。
- **A3 真 arm64**：`ro.product.cpu.abi=arm64-v8a`、abilist 含 `arm64-v8a`、`uname -m=aarch64`；`ro.kernel.qemu`、`ro.boot.qemu` 非 `1`，且无模拟器特征。⚠️ abilist 里的 `arm64-v8a` 可能是翻译名单；本机模拟器第二样本见 [`../EMU-17/README.md`](../EMU-17/README.md)（证据 commit `eb01861`：`dsh_api37`/API 37.2/WebView 149.0.7827.5/冷启 +213.5 s，x86_64+翻译桥+SwiftShader），**绝不能填真机验收**。
- **A4 版本**：`ro.build.version.sdk` 为数字且在 31–36；同时记录 release/security_patch。API>36（如 37）只原值登记、是否纳入由负责人定，不自动 PASS；<31 FAIL。NDK 目标 API 26 是编译参数，不是这里门槛。
- **A5 OEM/ROM**：原样记 manufacturer/brand/model/device/name/build.display.id/incremental 与本项截图；空白属性不猜想品牌。
- **A6 SELinux**：原样记 `getenforce`；正常零售口径 `Enforcing` 才按默认合格。`Permissive/Disabled` 必须醒目标「非零售默认」，不作为默认 PASS，交负责人决定是否例外。
- **A7 WebView**：当前包名 + versionName 原值、installed/enabled for all users；主版本 ≥120 才满足全功能基线（T8）。<120 记「未达全功能基线」，降级只读路径另按 03 验，不改 minSdk。此处只证明系统当前 WebView，不等同页面实际内核，见 03。
- **A8 可取证**：`/data/local/tmp` 回显 writable；`df` 可用空间原值足以容纳本轮待推文件；记录 `sha256sum/pidof/ps/nc/netstat` 是否可用。权限拒绝、缺工具原样记；需要 `nc/netstat` 的端口占用项缺工具则标待补。
- **A9 页大小（16 KB）**：记录运行时页大小 `getconf PAGESIZE`（当前值）与 `ro.product.cpu.pagesize.max`（能力值）。注意：模拟器 `getprop` 出现 `pagesize.max=16384` 只说明 CPU 能力（本机 EMU-17 实测如此），非 ps16k 镜像运行时仍是 4 KB，不能当 16 KB 真机证据。真机 16 KB（当前 16384）时，引擎 `.so` 以 `p_align=16384` 构建（构建侧记录：`repo/engine/prebuilts/x86_64/SHA256SUMS.json` 的 `elf_alignment`、`repo/out/t14/apk-embed-arm64/apk-embed-manifest.json` 的 `minLoadAlign` 策略）必须在应用进程内实际加载成功；该加载未实测前标 NOT RUN，见 [`real-device-only.md`](real-device-only.md) RD-12。
- **GPU 生效确认（组合判据，缺一不可）**：单看 `getprop ro.hardware.egl/vulkan` 或 SurfaceFlinger 一行都不足以判硬件 GPU，可信组合是——① `ro.kernel.qemu`/`ro.boot.qemu` 非 1 且无 ranchu/goldfish 特征（排除模拟器）；② `dumpsys SurfaceFlinger` 的 `GLES:` 行指向真实 SoC 驱动名（vendor/adreno/mali/ powervr 等），且 07 采集文本不含 SwiftShader/Lavapipe/llvmpipe/softpipe/软件渲染器/Android Emulator OpenGL ES Translator 任一 token；③ `ro.hardware.egl/vulkan` 与②一致、无 Android Emulator Translator；④ 由人看实际帧输出无黑块/闪屏/文字裁切并复核 `01-gpu-review.md`。四项齐才写「硬件 GPU 生效」；任一不满足只能写「软件渲染/未确认」，其数据不得当性能基线。脚本只自动做到①②的 token 检测（`hardware_candidate_requires_human_review`），③④必须人工。
- **显示与功耗背景**：记录 `wm size/density`、电池电量/温度/充电状态、主机与设备时钟差；若测试期间充电、发烫降频、省电模式等，写入偏差，不能当无偏性能基线。

### 02 · 候选 APK 来源、安装、启动与首轮可用

**回答**：装的是哪一个二进制？能否安装、启动到真实 UI、完成首轮登录/引导并开始对话？不把 `am start -W` 当产品可交互时延。

**执行**

```powershell
# 主机侧候选指纹与签名证书（不输出私钥）；示例
Get-FileHash -Algorithm SHA256 -LiteralPath '<候选APK绝对路径>'
# 自动安装+多轮 Launch；或已安装时只跑 Launch
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\spike\tools\device-bench.ps1 -Mode Launch -Serial '<serial>' -Package '<applicationId>' -Activity '<LauncherActivity>' -Apk '<候选APK绝对路径>' -InstallApk -ColdRuns 3 -WarmRuns 1 -OutputDir '<runDir>\automated-launch'
# 手动交互/授权过程中保留原始崩溃与退出信息（若有）
adb -s '<serial>' logcat -d -b crash -t 2000 > '<runDir>\02-artifact-install-launch\02-crash-log.txt'
adb -s '<serial>' shell dumpsys activity exit-info '<applicationId>' > '<runDir>\02-artifact-install-launch\02-exit-info.txt'
```

自动原始：`app/dumpsys-package.txt`、`app/pm-path.txt`、`app/installed-base.sha256.txt`、`launch/{cold,warm}-NN-{am-start,force-stop,gfxinfo,gfxinfo-reset,activities}.txt`、`screens/{cold,warm}-NN.png`、`screens/*-pull.txt`、`summary.json`、`manifest.sha256`（实际目录与文件由脚本生成）。人工：`02-host-apk-sha256.txt`、`02-install-timing.md`（如记录）、`02-first-dialogue-record.md`、`02-crash-log.txt`、`02-exit-info.txt`、`02-screen-login.png`（脱敏）。

**判定**

- **产物身份**：记录 APK 路径、SHA-256、字节数、versionName/versionCode、minSdk/targetSdk、签名证书摘要、支持 ABI（不得只凭文件名）；设备侧 base APK 哈希与主机候选一致，versionCode/versionName 相符，`pkgFlags` 是否 debuggable 如实记录。多 split/App Bundle 时只对 base 的脚本散列注明范围，不能声称覆盖全部 split。哈希/版本不符 → FAIL/BLOCKED，不继续当候选结论。
- **安装/启动**：`adb install` 回显 `Success`（失败原文归档）；冷/暖各轮 `am start -W` 有 `Status: ok` 与可核对的 `TotalTime/WaitTime`；无即时崩溃，进程与可见 Activity 属正确包；截图 PNG 签名/尺寸有效、不是纯黑/白屏/系统错误页。脚本 exit 4 → 该项 FAIL 或 BLOCKED，不重试到成功为止；重试记录次数。
- **口径**：`am start -W` 的 TotalTime 是 Activity 启动代理值，host roundtrip 含 adb 开销，都不等于 T1/T2 的冷启到可交互或 WebUI 首屏；放 05 与仪器实测分开。安装耗时/大小只报原值，正式阈值见 §1.1/T7。
- **首轮功能**：在测试包/测试账号上完成引导（登录或有效 API key，三者任一步可跳过按 FR-ONB-1），记从引导完成到发出第一条消息是否≤30s（T4）及首启到首次成功对话的秒数/失败原因。真实登录凭据不入仓；需要网络时记录 Wi-Fi/蜂窝、模型与时间。未带凭据未测则标 NOT RUN，不填 0 或“应该可以”。
- **安装/升级边界**：D-3 首发内嵌出厂 `engine.zip`，首次启动应验证实际成品首次装载而非主机提前解包；若被测包未实现该装载或只是调试壳，结论只代表该构建，不外推首发。存储 <200MB 阻止升级为 T7，另在受控测试机按正式成品行为验证。

### 03 · WebView 真实内核、UI 交互与降级

**回答**：页面确实跑在目标 WebView 内核吗？点击/输入/滚动/返回/切页可用吗？低内核降级是否按设计？

**执行**

```powershell
# 已由 01 Preflight 采集；此处交叉核对当前生效 provider/version
adb -s '<serial>' shell dumpsys webviewupdate > '<runDir>\03-webview-ui-interaction\03-webviewupdate.txt'
# 可调试测试包：看 WebView devtools socket（存在才用，不假设一定可调试）
adb -s '<serial>' shell "cat /proc/net/unix | grep webview_devtools_remote" > '<runDir>\03-webview-ui-interaction\03-webview-sockets.txt'
# 人工在真机完成交互并录屏；这是取证辅助，不单独作为正式时延/FPS 判据
adb -s '<serial>' shell screenrecord --time-limit 30 /data/local/tmp/dsh-ui-acceptance.mp4
adb -s '<serial>' pull /data/local/tmp/dsh-ui-acceptance.mp4 '<runDir>\03-webview-ui-interaction\03-ui-interaction.mp4'
adb -s '<serial>' shell rm /data/local/tmp/dsh-ui-acceptance.mp4
```

自动原始在 `automated/06-dumpsys-webviewupdate.txt` 与 Launch 的 `launch/*-gfxinfo*.txt`、`screens/*.png`。人工：`03-webview-sockets.txt`（若可得）、`03-ui-interaction.mp4`（若录屏）、`03-ui-<场景>.png`、`03-ui-interaction-record.md`、`03-onboarding-record.md`、`03-degrade-*.png`（仅降级时）。

**判定**

- **内核证据**：系统当前 WebView 包/版本、启用状态明确；最佳是测试包可调试时从 devtools `/json/version` 记录真实 `Browser`/`UA`（含 Chromium 版本；URL/token 脱敏），或等效可复核的内核日志。只凭 Android API level 推内核版本不算；`dumpsys webviewupdate` 是必要起点，不等同页内自证。Android System WebView 与 Chrome 等 provider 版本不混记。已有模拟器样本（仅模拟器口径，真机另采不混记）：API 35 → WebView 124.0.6367.219、API 37.2 → 149.0.7827.5（[`../EMU-17/README.md`](../EMU-17/README.md)，commit `eb01861`）。
- **交互 P0**：至少逐项记录 ①冷/暖启动首屏完整可见（关键控件不遮挡/裁切）②点击可操作控件有预期变化 ③输入并发送一条测试消息（或离线明确错误状态）④滚动/展开面板 ⑤系统返回/主页再回前台不白屏不崩溃 ⑥登录/引导可跳过路径如适用。每项附时间、截图/录屏、通过/失败原文；ANR/crash/死循环/不可恢复白屏 → FAIL。仅截图首页不能写「交互通过」。
- **阈值**：T4 的引导后 30s 内发首条和首次对话 KPI 见 02；T1/T2 的 WebUI 首屏 ≤2.5s（P50 中端机）属正式 KPI，须用可定义首帧的仪器化方法并记录样本量/设备档位，`am start -W`、S-6 的 S-2 <10s 或录屏主观估计不能冒充；未做则 05 标 NOT RUN 而不是 PASS。§1.1 的 P95≤120ms/FPS 尚无正式阈值，只可原值探索。
- **低内核**：主版本<120 时确认原生提示/升级引导、可「仍要尝试」只读降级、不白屏死循环（FR-UI-10/PRD:418）；这证明降级路径，不把该机计为全功能兼容通过，不重开 minSdk 决策。≥120 也应记实际内核；兼容 CSS 细项用 `spike/evidence/S-1/webview-matrix/README.md` 方法，真机样本另归该矩阵。

### 04 · 引擎进程、端口、fd、控制通道与宿主禁用

**回答**：`:engine` 是否作为正确 uid/进程树存活？端口是否只回环、协商一致？控制桥是否低时延、socketpair 不暴露网络？fd 是否泄漏？S-2/S-3/S-4 的设备侧证据是否成立？

**执行**

```powershell
$pkg='<applicationId>'; $eng='<applicationId>:engine'; $out='<runDir>\04-engine-process-channel'
adb -s '<serial>' shell "pidof $eng" > "$out\04-pidof.txt"
adb -s '<serial>' shell "ps -A -o USER,PID,PPID,NAME,ARGS | grep -E '$pkg|libnode|dsh'" > "$out\04-process-tree.txt"
adb -s '<serial>' shell dumpsys activity services $pkg > "$out\04-services.txt"
adb -s '<serial>' shell "dumpsys activity services $pkg | grep -E 'ServiceRecord|app=|foreground|isForeground'" > "$out\04-services-summary.txt"
adb -s '<serial>' shell dumpsys notification --noredact > "$out\04-notifications.txt"   # 归档前脱敏正文
adb -s '<serial>' shell "ss -ltn 2>/dev/null || netstat -ltn 2>/dev/null || cat /proc/net/tcp" > "$out\04-listening.txt"
# 可调试包才尝试看 fd；权限拒绝也原样保留，不伪造
adb -s '<serial>' shell "run-as $pkg sh -c 'for p in \$(pidof $eng); do echo PID=\$p; ls -l /proc/\$p/fd; done'" > "$out\04-fd-01.txt" 2>&1
```

自动原始：Preflight 的 `02-getprop.txt/08-proc-meminfo.txt/11-clock-ticks.txt`，Launch 的 `launch/*-activities.txt`，Memory 的 `memory/*-ps.txt`、`*-pidof.txt`。人工：`04-process-tree.txt`、`04-services*.txt`、`04-notifications.txt`、`04-listening.txt`、`04-port-negotiation-record.md`（token 不入仓）、`04-control-bridge.md`、`04-fd-*.txt`、`04-port-conflict-record.md`、`04-sigpipe-record.md`、`04-host-disable-result.md`。

**判定**

- **进程/服务**：引擎进程存活（或应用实际使用的运行时进程名；记录真实值），进程树、UID、父进程/服务关系、`specialUse` 前台服务/常驻通知可见性以 `dumpsys` 原值核实；日志/截图证明 health OK 且 WebView 打开签名回环入口。只看到某个 shell 探针 `libnode` 跑起来不算壳内引擎验收。
- **端口**：实际端口由 OS 分配且非 0，监听限定回环，不是 `0.0.0.0`/外部可达；壳使用协商的实际端口，重载后不残留旧 token。占端口回归按 `docs/RUNBOOK-device.md:367–401`：停引擎→占 P1→再启→核对新端口/握手；不得用未验证工具冒充。仅 `netstat` 无进程归属时如实写局限，结合日志/token 脱敏入口确认端口。
- **fd/泄漏**：按 `RUNBOOK-device.md:403–429` 在冷启、稳态、后台、工具调用、崩溃恢复等时点采样并记录 fd 计数/趋势；普通 shell 或 `run-as` 被拒时标权限受限，不能写 0 泄漏，也不因此伪造最终结论。阈值未在 PRD 找到具体数字，不以任意自定数判过，报告原始趋势与是否单调增长。
- **控制副通道**：S-4 方法表/`bridgeProtocol=2`、mock 与安全断言属离线/联调；设备侧工具调用桥往返 P50≤15ms（T2）需在真机由真实 instrumentation 采样足够多次并记样本量/冷热/工具类型。脚本不测，未做标 NOT RUN。socketpair 不暴露网络：结合监听清单、fd/日志/协议证据确认，不把 HTTP 回环端口当控制桥。
- **握手超时 30s（T5）**：故障注入/壳日志证明超时判定为启动失败且 UI 有对应状态；从发出启动到判失败的时戳归档。未实现时标 BLOCKED/未覆盖，不填脚本默认值。
- **16 KB 页设备加载（真机独占，见 RD-12）**：01 记录 `getconf PAGESIZE`；若为 16384，`:engine` 加载 `p_align=16384` 的 `libnode.so`/addon 必须成功（无 `UnsatisfiedLinkError`/加载失败），冷启/会话两档各留原始 logcat。构建侧已记录两枚 libnode 的 PT_LOAD `p_align=16384`（`repo/engine/prebuilts/x86_64/SHA256SUMS.json` 的 `elf_alignment`、`repo/out/t14/apk-embed-arm64/apk-embed-manifest.json` 的 `minLoadAlign` 策略），但真机 16 KB 设备上的实际加载**未实测**；x86_64 模拟器（非 ps16k 镜像）不能回答此项。未测标 NOT RUN，不推断通过。
- **宿主禁用（S-3）**：带清单启动日志、pty/sqlite/sharp 三类结论、语义化错误码及 WebUI 可读错误须按 `RUNBOOK-device.md:280–466` 记录；S-3 的文本条目本身不是通过。禁用后全流程复跑与进程树/端口/fd/SIGPIPE 的失败/成功原始证据放本项或 S-3 模板并交叉引用，禁止只写「应当被禁用」。

### 05 · 延迟：冷/暖启动、引擎就绪、WebUI 首屏与 S-2 功能线

**回答**：真实包从点击/启动服务到首页可见、引擎可服务、WebUI 首帧各多久？分布是否满足 KPI？这部分**不能**只靠 `am start -W`。

**执行**

```powershell
# 自动原始采样（Activity 代理，不等于 TTI）：默认冷 3 次、暖 1 次，可调整
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\spike\tools\device-bench.ps1 -Mode Launch -Serial '<serial>' -Package '<applicationId>' -Activity '<LauncherActivity>' -ColdRuns 10 -WarmRuns 3 -OutputDir '<runDir>\automated-latency'
# 仪器化样本需壳/引擎埋点、可调试 CDP/Perfetto 或测试人员认可的等效方法；脚本不自动生成正式 T1/T2 值。
```

自动原始：`launch/*-am-start.txt`、`launch/*-activities.txt`、每轮 `screens/*.png`、`summary.json` 的 launch 数组。人工/仪器：`05-startup-samples.csv`（列至少 run_id,mode,cold_or_warm,device,build_sha,apk_sha,click_to_engine_ready_ms,click_to_home_visible_ms,webui_first_frame_ms,am_total_time_ms,host_roundtrip_ms,notes；缺失列留空不填 0）、`05-method.md`（埋点定义/工具/设备档位/样本量/剔除规则）、原始 trace/log/截屏时间戳、`05-screen-record.mp4`（若用）。

**判定**

- **可报告的原值**：每轮 `am start -W` 的 `TotalTime/WaitTime`（ms）逐轮保留；host wall roundtrip 独立列。脚本不计算或宣称 P50/P90。样本中位数/分位数若报告须写计算方法与样本量；默认 3 次只是冒烟，远不足以严谨估计 P90。多次运行前清后台/温度/电量/网络状态并记录，否则偏差。
- **T2 引擎冷启 P50≤5s/P90≤9s、WebUI 首屏 P50≤2.5s 中端机**：正式 KPI。需真实成品和定义清楚的起止点（如服务启动/点击→引擎就绪、点击→首帧/关键界面可见）。`am start -W TotalTime` 只测 Activity 启动且可能停在启动页，不能代替；未做仪器化则正式 KPI 为 NOT RUN/BLOCKED，不能写达标或失败。
- **T3 S-2 功能线**：同一真实测试正常条件下从点击到首页可见 <10s，逐次原值+首页截图/录屏证据；口径不同于 T1/T2，分开列。若冷启明显超 S-2 线先定位，不用「脚本 exit0」掩盖。
- **T1 冷启到可交互产品 KPI P50≤5s/P90≤9s**：需要预注册的可交互定义、真实用户路径和足够样本；测试账号登录/首次解压等冷热状态分层报告，不混样本制造达标。启动次数、失败/超时计入分母；不能只报最快一次。首次内嵌解压耗时单列且记录包大小/哈希，不可拿清理后的热启冒充。
- **温度/降频/多档机**：S-6 要求 3 台不同档位机，PRD 中端机口径需注明档位；本脚本只做单机原始采集。报告设备型号/SoC/RAM/存储/系统/充电状态，异常发热降频记偏差；不得用模拟器软件渲染耗时推断真机性能。

### 06 · 内存（RSS/VmHWM/PSS）、CPU、GPU 与功耗

**回答**：三档内存多少、超不超预算？CPU 占用多高、有无异常常驻耗电/温度？强调是 `:engine` 主进程及可归属后代，不是整个 Android 系统的内存。

**执行**

```powershell
# 自动三档（若前面 All 已跑过无需重复；单独跑时默认空闲 10min）
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\spike\tools\device-bench.ps1 -Mode Memory -Serial '<serial>' -Package '<applicationId>' -Activity '<LauncherActivity>' -EngineProcess '<applicationId>:engine' -IdleMinutes 10 -SettleSeconds 5 -CpuSampleSeconds 2 -OutputDir '<runDir>\automated-memory'
# 追加：运行真实会话/工具时的采样由执行人按 S-6 README §3.2 在发消息前、流式回复中、稳定后采；自动固定等待器不代替真实负载
```

自动原始：根目录 `memory/NN-<phase>-UTC-{pidof,ps,proc-<pid>-status,pid-<pid>-meminfo,start-stat-<pid>,end-stat-<pid>,cpu-end-pidof,cpu-end-ps}.txt`、`memory/am-start.txt`、`memory/force-stop.txt`、`summary.json` 的 `memory_samples` 数组。人工/派生：`06-memory-samples.csv`、`06-session-rss-pss.csv`（真实会话期间多次）、`06-cpu-samples.csv`、`06-gpu-review.md`、`06-battery-thermals.csv`、会话截图/发送时间点日志（脱敏）。

**判定**

- **候选进程范围**：`pidof -s <EngineProcess>` 为根，`ps -A -o PID,PPID` 得后代集合；把根和可归属子进程逐个列 PID/PPID/NAME。`VmRSS` 来自 `/proc/<pid>/status`，各进程 RSS 求和；`VmHWM` 仅合适作各进程高水位参考，**不能相加当系统峰值或共享内存去重后的值**。`dumpsys meminfo <pid>` 的 `TOTAL` 为每进程 PSS，只有所有候选进程都拿到值才合计，并另列未取得项。脚本不做去重/整机 meminfo，不能把结果叫「整机总内存」。应用 UI/renderer/无关系统进程默认不计入 `:engine` 口径，若产品预算定义不同须明示。同包其他进程占用另行观察记录，不混入引擎达标数。
- **三档定义**：①冷启到首页就绪即时/短稳（脚本 `cold-am-return`、`settled-plus-...`；真正的首屏可交互须与 05 仪器化对齐）②空闲约 10 分钟（默认；脚本 `IdleMinutes` 可调，**调短即自测/探索，不得标作正式 10min 档**）③执行一条真实会话/工具期间与结束稳定值，按 S-6 多次采样、至少记峰值参考。自动固定等待只覆盖采集，真实LLM回复/工具需人工触发并标注模型、是否真实网络/录制、消息长度量级。首次解压/建缓存与稳态分开记。
- **阈值 T6**：冷启到首页 RSS 初版对照 **≤350MB**；PRD 全状态含 pnpm 子进程 RSS 峰值 **≤1.2GB**、`:engine` 堆上限 **≤768MB**。同时给 PSS/RSS 原值、以 KB→MB 的换算（注明 1024 或 1000 进制；脚本 summary 用 MiB 请保留原始 KB）。若只超手册初版但未超 PRD，标「待阈值校准（发布口径，交负责人复评）」，不得自判 Go 或放宽；超 PRD 预算不能写达标。仅冷启/空闲未跑真实会话，不填全会话峰值结论。堆上限需读实际启动参数/NODE_OPTIONS/日志，不凭主机默认推断。
- **CPU**：脚本以每进程 `/proc/<pid>/stat` 的 utime+stime 差除以经过时钟 tick 与墙钟间隔估占用，只计区间内仍存活且 starttime 未变（防 PID 复用）的候选进程，退出子进程不计；多核可超 100%，只是候选进程合计、非整机。默认单次 2s 仅快照；空闲/工具运行/后台应多时点/更长窗口，说明采样频率、峰值/均值、屏幕亮灭、充电与温度。脚本没有 CPU 阈值，不自设达标线；异常持续高占用或发热降频记录并交性能负责人判断。
- **GPU/渲染**：01 中由人确认实际硬件渲染路径（不要只凭型号）；gfxinfo 仅原始。检测到软件渲染的模拟器数据不属真机性能证据；真机若退软件渲染，记录原因/影响并标异常。PRD/RUNBOOK 未给专属 FPS 阈值，本轮不判定 FPS 达标。
- **功耗/热**：记录测试阶段电池百分比、温度、`dumpsys battery`、屏幕/网络/唤醒状态。PRD:671 的「后台 8h 耗电对比无 DSH 空载」是基线待测，脚本 Soak 只收集设备侧快照/存活，**不自动算耗电差**；需设计同条件对照与时间窗，未测就 NOT RUN。PRD:579 空闲无 wakelock/通知不常驻以 `dumpsys power`、`dumpsys notification` 等人工核实并按 07 记录。不得用短时采样估算为 8h 结论。

### 07 · 后台、弱网、异常恢复与 OEM 策略

**回答**：后台/灭屏后是否被系统或厂商杀？默认空闲会停止吗、常驻开关是否有效？拔网/弱网/杀进程/崩溃/熔断状态和会话恢复对不对？哪些是 OEM 真机独占？

**执行**

```powershell
# 自动后台采样：默认 HOME，检查点 5/15 分钟，可多检查点；长稳用 Soak（脚本不会自动让用户点白名单，也不测弱网）
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\spike\tools\device-bench.ps1 -Mode Background -Serial '<serial>' -Package '<applicationId>' -EngineProcess '<applicationId>:engine' -BackgroundScenario home -CheckMinutes '5,15' -OutputDir '<runDir>\automated-background'
# 6h 常驻/长稳仅在已人工配置厂商白名单、保持供电且记录条件后：
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\spike\tools\device-bench.ps1 -Mode Soak -Serial '<serial>' -Package '<applicationId>' -EngineProcess '<applicationId>:engine' -BackgroundScenario sleep -CheckMinutes '5,15,360' -OutputDir '<runDir>\automated-soak'
```

自动原始：`background/send-home.txt`（或其他实际 gesture）、`background/checkpoint-<实际分钟标记>min-{activities,deviceidle,whitelist}.txt`，各检查点的进程/内存/CPU 快照在同级 `memory/NN-background-<实际分钟标记>min-UTC-…txt` 与根目录 `memory-NN-background-…txt`，总览在 `summary.json`（`background.checkpoints`），完整性见 `manifest.sha256`；Soak 模式同类命名。人工：`07-background-matrix.md`（场景/开始结束时刻/屏幕/充电/网络/PID/是否恢复）、`07-oem-whitelist.md`（厂商、设置路径、截图、设置前后 dumpsys 原值）、`07-network-matrix.md`、`07-recovery-*.png`/log、`07-fuse-record.md`、`07-soak-8h-battery.csv`、`07-keepalive-toggle.md`。

**判定**

- **脚本自动判据（仅范围）**：Memory/Background/Soak 记录引擎根 PID；`survived_without_root_pid_change=true` 只表示采样时根 PID 仍在且同 starttime，不证明 UI 可恢复或系统没冻结。`pidof` 丢失、进程换 PID、shell 权限被拒/输出空要区分，不能把空结果当通过。脚本不自动解锁、不操作通知、不触发实际弱网/崩溃。
- **前台/后台 10min（T3/S-2）**：切后台 10min 回前台引擎仍在、端口未漂移、页面/桥仍可用（`RUNBOOK-device.md:322`、S-2:29–31）；脚本 HOME 快照是辅助，需人工回前台截图/交互或壳日志补证。`BackgroundScenario sleep` 为灭屏更严条件，记录厂商/系统是否冻结；不要将锁屏后 Doze 延迟当立即失败或未经核实当通过。
- **空闲停止/常驻开关（T5）**：关闭常驻且空闲（无会话/无面板/无后台插件）时 `5min±30s` 内停止，记录最后活动时刻、停止时刻、PID 消失；开启常驻后 6h 后台不被杀，需真机白名单和设置前后证据，脚本 Soak 经过 360min 仅说明采样到点，仍需人工核对进程/服务/通知/恢复。没有白名单条件就标未覆盖，不能拿模拟器常驻当 OEM 通过。
- **杀进程/崩溃恢复（T5）**：按 RUNBOOK:331–365 对已核实的单个引擎 PID `kill -9`（不是整个 adb/其他成员设备），由壳自动拉起，记录新 PID 首次出现、退避观察 1/2/4s、端口与 WebView 重载、会话是否续、是否保留 UI 提示「已恢复」。手动 kill 只算一次崩溃，不能自己反复杀到熔断来声称线上触发率；10min 内 3 次失败熔断、重连 → 熔断状态、倒计时/自检入口、熔断时安全模式入口按壳实际实现验证并留日志。若尚无壳自动恢复，如实 BLOCKED，不写通过。PRD:111 崩溃率≤0.5% 会话、熔断触发≤0.2% 设备/天是统计 KPI，非本轮少数次可判。
- **切后台/拔网/弱网（T5 FR-UI-2）**：分别做后台 30min、断网（飞行模式/受控路由，别影响宿主团队网络）、弱网/高延迟/丢包（用专用测试网络/壳配置；脚本不限速），记录引擎/webview 状态、错误 UI、重连倒计时、恢复后是否可继续会话。UI 状态机：停止→启动中带阶段文案→就绪→断连/崩溃→熔断，断连有重连倒计时和自检入口，页面不白屏、不无限重启。弱网 300KB/s 下载进度 UI 属 S-6/M3 参考，不冒充 M1 通过，见 §1.1；若当前内嵌首发无下载步骤则标 N/A 并保留证据说明。
- **OEM 真机独占**：小米/HyperOS、华为、OPPO/ColorOS、vivo/OriginOS、三星/One UI 等白名单/自启/后台清理/通知策略按 `RUNBOOK-device.md:468–638` 逐项人工设置并记原始状态与路径；未列厂商标「其他」不硬套。不能用模拟器 AOSP 行为代替，也不能从一台厂商推所有 ROM。

### 08 · 权限、安全、包体与发布判定

**回答**：权限请求/拒绝语义、深链回跳是否可靠？敏感数据与网络暴露面是否安全？成品 APK 大小/存储/升级等发布门禁是否满足？**谁有权宣布 Go？**

**执行**

```powershell
# 权限/深链/拒绝路径由壳实际实现与真机 UI 逐项操作，示例原始采集；按实际 package、权限名、deeplink 替换占位符
adb -s '<serial>' shell dumpsys package '<applicationId>' > '<runDir>\08-security-release\08-package-permissions.txt'
adb -s '<serial>' shell cmd package query-activities -a android.intent.action.VIEW -d 'dshdroid://<实际测试路径>' > '<runDir>\08-security-release\08-deeplink-resolve.txt'
adb -s '<serial>' shell settings get secure enabled_accessibility_services > '<runDir>\08-security-release\08-accessibility.txt'
adb -s '<serial>' shell dumpsys connectivity > '<runDir>\08-security-release\08-connectivity-redacted.txt'
# 体积：成品 APK 的精确字节数/哈希与归档成员按 S-6 README §3.1；zip 内库文件名/ABI 必须与候选哈希对应
Get-Item -LiteralPath '<候选APK绝对路径>' | Select-Object Length,LastWriteTimeUtc
Get-FileHash -Algorithm SHA256 -LiteralPath '<候选APK绝对路径>'
```

自动原始：`app/dumpsys-package.txt`、`09-dumpsys-battery.txt`、`manifest.sha256`、`summary.json`（含已采值）。人工：`08-deeplink-resolve.txt`、`08-permission-<name>-before.png`/`-prompt.png`/`-after.png`、`08-permission-matrix.md`、`08-security-review.md`、`08-apk-size.md`、`08-release-gate.md`。

**判定**

- **S-5 权限与深链**：对已实现权限逐项验证「授权卡发起→系统设置/弹窗→允许或拒绝→回跳 `dshdroid://`→App 权限状态刷新」。14 项范围以 `spike/S-5-permissions-deeplinks.md` 与当前壳原型为准，不能因未实现就填过；未授权/拒绝时对应能力桥方法有明确错误、不崩溃不白屏。Android 12–16 版本差异按目标矩阵实机覆盖：`POST_NOTIFICATIONS` API33+ 运行时请求，31–32 不弹不存在框；FGS/specialUse、精确闹钟等按运行 API 与 target 36 逐项原值记录，不假设 GMS。截图/结果脱敏。
- **安全**：检查组件导出/权限保护/深链输入校验/WebView file access/凭据存储等以 `docs/SECURITY.md` 与最终威胁模型为准；引擎 webserver 回环不可被外部访问，控制桥不暴露网络（与 04 联合）；日志/证据无 token、key、cookie、隐私明文，release 构建不遗留调试 devtools/弱鉴权。发现未缓解高危→FAIL/不发布，不因功能通过绕过。此项工程 owner/security review 负责最终签认，不由采集脚本自签。
- **包体/存储（T7）**：对**真实成品 APK**（不是 t14 主机 `libnode.so` 估算或调试拼装）记录精确字节数、ABI/内嵌 `engine.zip` 与 dist/壳构成、哈希；对照 PRD ≤180MB 目标与手册初版 ≤120MB，>220MB 触发复评，中间冲突按 S-6:275–277 标待阈值校准交负责人，不自行选边或擅自改 D-3。200MB 可用空间阻止升级、建议预留 500MB 需受控真机按实际实现验证。安全/权限等未过不能被体积达标抵消。
- **发版结论**：`RUN-RESULT.md` 只汇总各项状态与未覆盖范围，最终 Go/No-Go 由负责人/发布评审按 PRD 门禁签署，不由 `device-bench.ps1` 或执行人自批。任一 P0 硬门槛失败/无证据，不写整机通过；性能 KPI 单独列分布与样本量，不能用一次冒烟或模拟器数值填发布表。历史 S-1/S-2/S-3/S-4/S-5/S-6 模板各自 Go 与总发版决策分开记，均以真实成品/真机实测为准。

## 3. 自动化覆盖与人工缺口一页表

| 项 | 脚本自动采集 | 必须人工/仪器/后续成品补足 |
|---|---|---|
| 01 | adb/状态/getprop/ABI/API/WebView/SELinux/GPU 信号/存储/电量 | 关于手机截图、GPU 硬件归属人工判、非零售 SELinux 裁定 |
| 02 | 安装（可选）、启动多轮、am 代理时延、截图、APK/版本/哈希核对 | 真实签名/ABI 审核、首次引导/登录/对话、下载/安装预算确认、成品首次内嵌解压 |
| 03 | WebView dumpsys、gfxinfo 原始、每轮 launch 截图 | 实际 Chromium 自证（可调试时）、点击输入滚动返回/录像、降级页、P95/FPS 口径 |
| 04 | 进程列表/PID/内存相关原始（脚本不自动抓 ss/fd/services/notif） | 服务通知、监听/端口冲突、fd 权限受限、桥往返埋点、30s 握手注入、S-3 运行日志 |
| 05 | `am start -W`+host roundtrip 多轮 | 真正 T1/T2 埋点与首帧、P50/P90 足够样本、多档真机 |
| 06 | 起停后 RSS/VmHWM/PSS/CPU 多时点快照（engine 根+后代） | 真实会话负载、GPU/功耗/温度、8h 耗电对照、堆上限来源、阈值冲突复评 |
| 07 | 后台 HOME/灭屏采样、PID 存活趋势、部分 deviceidle/whitelist 输出 | 前后台交互、弱网/拔网、杀进程/熔断、空闲停服/常驻、OEM 白名单、自动恢复实现 |
| 08 | 包/电池/哈希原始 | 权限弹窗/深链/拒绝语义、安全审阅、成品 APK 体积/升级、正式 Go 签署 |

**本稿当前结论：八项均未执行真机验收；无任何 PASS 或 Go。脚本夹具自测只证明采集代码路径可运行，不写入设备实测表。**
