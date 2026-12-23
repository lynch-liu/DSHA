# R4-RUNNER · 只能真机独占验证的清单（t18 草案）

> **状态（2026-12-23）**：无真机接入，本表全部 `NOT RUN`。这是范围清单，不是实测报告，也不表示这些能力已实现。配套执行命令与判据见 [`acceptance-checklist.md`](acceptance-checklist.md)；S-1/S-2/S-3/S-5/S-6 原有证据模板仍是各专项正式归档处。

## 0. 为什么必须真机；现有模拟器能做什么

本机已有两台可工作的 x86_64 模拟器（`dsh_x86_64` / emulator-5554、`dsh_api37` / emulator-5556）。它们适合 WebView/前端兼容、壳 UI 布局、文件/HTTP transport、shell 域原生探针等**功能级**探索；即使翻译层跑通 arm64 `libnode.so`，仍不满足本表。

| 已实测边界 | 原始证据 | 不能外推到什么 |
|---|---|---|
| API 37.2 模拟器：`ro.product.cpu.abi=x86_64`，`abilist=x86_64,arm64-v8a`，配置 `libndk_translation.so` 翻译桥 | [`../EMU-17/README.md`](../EMU-17/README.md)（device-info/getprop 原始文件） | `abilist` 含 arm64 不是原生 arm64；WHPX 加速 x86 指令也不是真 ARM 芯片。真机门槛须 `abi=arm64-v8a` + `uname -m=aarch64` + 非 qemu（RUNBOOK A3） |
| `dsh_api37` 实际 GPU：GLES SwiftShader Indirect + Vulkan Lavapipe 软件渲染；`-gpu host` 未测；API 35 模拟器同类限制 | [`../EMU-17/README.md`](../EMU-17/README.md)（证据 commit `eb01861`）的 `gpu-runtime.txt`、`emulator-boot.log` | 软件渲染的启动、交互、GPU 指标不代表手机真实硬件，也不能用来填性能/功耗门禁 |
| 两台模拟器冷启动实测：`dsh_x86_64`（API 35，WebView 124.0.6367.219）约 **+69 s**；`dsh_api37`（API 37.2，WebView 149.0.7827.5）**+213.5 s**（约 3.1×，单样本不作基准） | [`../EMU-17/README.md`](../EMU-17/README.md)（commit `eb01861`）的 `boot-timeline.txt` | 翻译层+软件渲染+虚拟闪存的启动耗时不能外推到真机冷启 KPI（T1/T2），更不能当功耗/发热证据 |
| t5 的 arm64 `libnode.so`/N-API 仅在模拟器翻译层、uid=2000 shell 域做过功能探针 | `spike/evidence/R4-PROBE/`、`repo/spike/S-2-bionic-engine.md` 状态段 | 不等于真机 bionic/dlopen、应用 UID、APK 壳内服务、真实 arm64 启动时间或稳定性 |
| 模拟器系统永远是 AOSP/Google APIs 类镜像 | `docs/RUNBOOK-device.md` §1、§4 | 不能代替 MIUI/HyperOS、ColorOS、OriginOS、MagicOS、One UI 等厂商后台/省电/权限策略，也不覆盖 Android 12–16 真机矩阵 |

**总原则**：模拟器上的通过只能写「模拟器功能证据」；本文件 RD 项无真机即 `NOT RUN` 或 `BLOCKED`，不得估填、借测、或用主机数据代替。主机可静态核对的内容（源码、APK 哈希/签名/体积、单元测试）不列为本表独占项，但也不因此变成真机通过。

## 1. 真机独占项

优先级 P0＝影响当前 M1 功能/安全/正确性的真机准入门禁；P1＝PRD 正式性能/发布 KPI；P2＝后续自动化阶段或需硬件外设。依赖中的 T 编号沿用团队任务，未落地产物前不预填。

| ID | 真机独占的验证内容 | 为什么模拟器不能代替 | 最低证据 / 执行入口 | 优先级 / 依赖 |
|---|---|---|---|---|
| RD-01 | **真实 arm64 设备、真实应用包身份下的 bionic 引擎**：签名候选 APK 经真实安装后，`:engine` 前台服务/实际应用 UID 在 SELinux 域里加载真实 arm64 `libnode.so`，拉起 Node 24、health OK、WebView 打开签名入口，pty/sqlite/sharp 宿主禁用行为正确 | x86_64 模拟器靠 NDK 翻译且 t5 是 shell 域探针；不同内核、bionic、厂商链接库、SELinux 策略、UID 权限和 APK 装载/签名语义无法由它证明 | 01 接入证据（必须 A3 合格）；S-2/S-3 真机原始日志、进程/服务、首页截图；清单 02/04。前置：T001-L 真机可用产物、壳 APK、真实成品首次装载 | P0；当前 BLOCKED（无真机/壳成品） |
| RD-02 | **真实 GPU 驱动下的 WebView/Chromium 合成、渲染正确性与性能**：不同手机 GPU 无黑块/闪屏/文字裁切/颜色异常，硬件加速生效 | SwiftShader/Lavapipe 软件渲染路径与手机 GLES/Vulkan 驱动不同；软件渲染样本的信号/耗时不可当硬件 | 01 GPU 人工复核、03 交互截图/录屏、gfxinfo 原始；异常厂商驱动清单 | P0 功能样本 / P1 性能；真机 + 可复现成品 |
| RD-03 | **启动时延正式 KPI 与首个可信分布**：点击→引擎就绪、点击→首页可见（S-2 <10s）、WebUI 首屏，以及冷启到可交互 P50≤5s/P90≤9s、引擎冷启 P50≤5s/P90≤9s、WebUI 首屏 P50≤2.5s（中端机）、首启首对话≤60s 等 | 模拟器 CPU 翻译、无真实手机闪存 I/O、GPU 软件路径、内存/调度不同；脚本只在 fake adb 上验证，不能产出可信 T1/T2 分布 | 05 的仪器化/埋点原始样本、足够次数与多档真机、成品哈希、温度/电量；PRD:110/112/576、S-2:29 | P1 正式 KPI；T3 功能线 P0；成品/埋点未就绪 NOT RUN |
| RD-04 | **真实内存压力下的 RSS/PSS/VmHWM、堆上限与子进程峰值**：冷启/空闲 10min/真实会话/工具/插件运行，含 pnpm 等后代与 OOM/LMK 行为 | 模拟器内存布局/内核统计/翻译层及软件渲染开销不同，也非真实手机可用内存/厂商杀后台策略；`VmHWM` 不能由主机或模拟值推断 | 06 自动 `memory/*` 原始 + 真实会话人工多次采样、计算口径、堆参数证据；S-6 三档；TH≤350MB初版/≤1.2GB PRD/堆768MB | P1 / P0 若出现 OOM 功能故障；真机 + 真实会话 |
| RD-05 | **真实 SoC 的 CPU 占用、GPU/热节流、功耗与电池**：运行/空闲/后台的占用、机身发热/降频、充电状态影响；PRD:671 后台 8h 耗电相对无 DSH 空载差值 | 模拟器的“CPU 占用/电池/温度”是虚拟化或宿主映射，不是手机 Wi‑Fi/蜂窝射频+屏幕+SoC 真实耗电；软件渲染热特征不具代表性 | 06 多时点 CPU/热/电池原值、`dumpsys battery`/power/thermal（可得时）、Soak + 同条件空载对照日志；8h 实测 | P1 性能/功耗；真机、供电/温控/时长可控；8h 未执行 NOT RUN |
| RD-06 | **真实后台/Doze/锁屏及 OEM 保活**：HOME/灭屏后进程被冻结或杀死、关闭常驻 5min±30s 自动停、开启常驻 6h 后台存活、通知不常驻/常驻说明、厂商自启/省电白名单设置前后行为 | AOSP 模拟器无各厂管家/省电策略，模拟器“一直活着”不证明手机 6h 存活；`dumpsys deviceidle` 只能辅助，最终是 OEM 行为 | 07 后台/Soak 原始、白名单前后截图+dumpsys、回前台交互截图、RUNBOOK §4 各厂记录；FR-ENG-5、FR-UI-2 | P0 常驻/恢复行为 + P1 6h 长稳；需各 OEM 真机，未有则 NOT RUN/未覆盖 |
| RD-07 | **真实网络与弱网/切换**：Wi‑Fi/蜂窝切换、断网重连、DNS/代理/弱网高延迟丢包、真实 WebView 页面加载失败/重试提示；M3 弱网下载进度仅作后续参考 | 模拟器 NAT/`10.0.2.2`/`adb reverse` 是宿主转发，不覆盖手机射频切换、运营商网络、厂商省流量/私有 DNS 等；M1 内嵌首发不等同 M3 OTA | 07 网络场景矩阵、壳日志/截图、丢包/限速设置与测试时间线；FR-UI-2、PRD:579/弱网注记 | P0 断网态正确性；真机+受控网络；未测 NOT RUN |
| RD-08 | **真实权限对话框、深链回跳与 Android 12–16 × OEM 差异**：通知运行时授权（33+）、FGS specialUse/后台启动、精确闹钟特殊访问、文件/附近设备/蓝牙等 14 项权限授权卡与拒绝语义，`dshdroid://` 回跳 | AOSP 模拟器可探查部分系统流程，但版本/厂商定制弹窗、设置页、AppOps 默认值、后台限制策略不同；现有 API35/37 模拟器也不是 31–36 全矩阵，API37 更不自动属于目标矩阵 | 08 权限矩阵前后截图、深链 resolve、拒绝/未授权错误原文；S-5 模板、RUNBOOK §1/§4；PRD FR-AUTO-1 等 | P0 权限安全；需目标版本 OEM 真机；未测 NOT RUN |
| RD-09 | **真实签名成品 APK 的安装/升级/回退与存储约束**：未知来源/企业分发安装交互、升级保数据、失败回滚、低可用空间阻止升级、首次内嵌 `engine.zip` 在手机真实闪存的解压耗时/空间/失败恢复 | 构建机/模拟器可测包体和部分 `adb install`，但真实签名分发、厂商安装器、数据迁移、真实存储 I/O 与低空间行为须真机；调试壳/拆分 debug 安装不能代表发布成品 | 02 安装/升级/哈希/退出日志、08 体积与存储实验记录、成品 APK/哈希；PRD:577–578、D-3 A | P0 发布安装路径 / P1 体积 KPI；需 T102/S-6 成品与真机；当前 NOT RUN |
| RD-10 | **硬件相关触发与系统事件（自动化阶段）**：Wi‑Fi/蓝牙/充电/低电量/耳机/亮灭屏解锁/通知/某 App 打开/进出区域等 TriggerHub 与 Doze 延迟；若产品后续包含，需实际射频、电池、传感器/定位、系统事件 | 模拟器可注入部分 craft，但真实射频/蓝牙外设、电池耗电、GPS/围栏、厂商后台限制与 Doze 组合不能全面虚构 | 对应 M2/M3 自动化测试记录；PRD FR-AUTO-1、§8 功耗；本轮不据此扩充 M1 范围 | P2；依赖相应功能实现，现 NOT RUN/不适用本轮 |
| RD-11 | **真实用户规模崩溃/ANR/熔断率与现场恢复**：崩溃率≤0.5%/会话、熔断触发≤0.2%/设备天等统计 KPI，以及真实不同机型上自动恢复、会话续接、支持 6h 长期运行 | 少量模拟器/单机手工 `kill -9` 只能验机制，不构成统计率；需要按真实设备分布收集带版本的匿名崩溃/会话分母 | 发布后或内测设备遥测/日志汇总、统计窗口与分母；PRD:111；现场开关/安全模式验证 | P1 运营 KPI；本轮不可由脚本得出，标 NOT RUN/待内测数据 |
| RD-12 | **16 KB 页大小设备上真实加载 `p_align=16384` 的引擎 `.so`**：真机 16 KB（`getconf PAGESIZE=16384`）设备上 `:engine` 加载两枚 libnode 构建（PT_LOAD `p_align` 均已构建侧记录为 16384：`repo/engine/prebuilts/x86_64/SHA256SUMS.json` 的 `elf_alignment`、`repo/out/t14/apk-embed-arm64/apk-embed-manifest.json` 的 `minLoadAlign` fail-closed 策略）及 addon 成功，冷启/会话两档无加载失败 | x86_64 模拟器选的是非 ps16k 镜像（运行时 4 KB），且 `ro.product.cpu.pagesize.max=16384` 只是 CPU 能力面（EMU-17 getprop 实测如此），翻译层也不代表真机 bionic 的 16 KB 装载语义；构建侧对齐≠真机加载通过 | 01 `12-getconf-pagesize.txt` + 04 引擎加载原始 logcat；16 KB 真机（Android 15+ 档，如 Pixel 8 系） | P0 若目标矩阵含 16 KB 设备 / P1 兼容覆盖；**未实测** |

### 1.1 设备档次速查（问题 → 需要什么档次的设备）

| ID | Android 版本 | 内存/存储 | 厂商 ROM | 说明 |
|---|---|---|---|---|
| RD-01 | 12–16（API 31–36，D-4 基线）优先；16 KB 设备另见 RD-12 | 高端档 RAM ≥8GB、存储余量 ≥2×APK+engine.zip | 原生 AOSP + 至少 1 台国产 ROM（MIUI/HyperOS、ColorOS、OriginOS、MagicOS 任一） | 引擎在真实应用 UID/SELinux 域加载 |
| RD-02/03/05 | 12–16；中端机口径按 PRD:576（首屏 P50≤2.5s 指中端机） | 中端档（PRD 性能口径）、高端档做对照 | 原生 + 至少 1 家 OEM（厂商 GPU 驱动差异） | 性能/功耗/GPU 样本；3 台不同档位（S-6） |
| RD-04 | 12–16 多档位 | 低/中/高三档（低档验 OOM/LMK） | 原生 + OEM（杀后台策略不同） | 内存压力/OOM |
| RD-06 | 12–16 | 中端即可 | **五厂真机**：小米/华为/OPPO/vivo/三星各 1 台（PRD:413 FR-PERM-4） | OEM 保活/白名单 |
| RD-07 | 12–16 | 任意 | 任意（运营商网络差异） | Wi-Fi/蜂窝切换、弱网 |
| RD-08 | **12–16 全矩阵**（31–36 逐档） | 任意 | 原生 + OEM（弹窗/AppOps 差异） | 权限/深链 |
| RD-09 | 12–16 | 低空间受控机（<200MB 阻止升级） | OEM 安装器差异 | 安装/升级/回退 |
| RD-11 | 发布后内测分布 | 按真实用户分布 | 按真实用户分布 | 统计 KPI |

> APK 应用进程 namespace 内 dlopen 语义归 **t15**（队长分工），本表与清单只引用不重复：真机验收以 t15 的 dlopen 结论为输入，RD-01 的「真实应用 UID 下加载」不替代 t15 的 namespace 专项结论。

## 2. 不是「只能真机」但也不能拿模拟器冒充通过的项目

以下可在主机/模拟器/AOSP 上做功能预验，正式发布结论仍需匹配的真实成品/真机证据；列此防误读：

- **主机静态**：APK 哈希、版本号/minSdk/targetSdk/ABI、签名证书摘要、精确字节数、内嵌 `engine.zip` 成员清单、源码/单元测试、transport 规范等。可直接做且可入证据，但不写「真机通过」；体积 KPI 虽可主机量，最终发布用真实成品（RD-09/T7）。
- **模拟器功能**：WebView 版本/CSS/布局矩阵、UI 状态机、Debug 调试、transport `10.0.2.2`/`adb reverse`、N-API/sqlite 探针、部分权限弹窗机制。仅记模拟器口径；不填 01–08 真机 PASS、不替代 RD-01/02/06/08/09。
- **通用 adb 脚本采集**：`device-bench.ps1` 的逻辑可离线/fake adb 自测，脚本退出 0 只证明采集流程；真实 T1/T2、S-5 等正式数据必须实物，见主清单各项。

## 3. 真机到手后的最短开跑顺序

1. **先只读 Preflight**：真 arm64/API31–36/SELinux/WebView/存储/GPU 证据入 01；模拟器或 API>36 不自动计入，停止填表。有授权/连接问题先解决，不切到模拟器。
2. **有真实候选成品才继续**：落到 02 的哈希/安装/首轮功能；没有壳 APK 或 T001-L 修复产物时 RD-01/03/04/09 保持 BLOCKED，不拿调试探针补位。
3. **逐项真人+仪器**：交互/登录/真实会话→03/05/06；后台/权限/OEM/弱网按机型与风险排期，所有失败/未覆盖照实留档；原始日志脱敏。
4. **汇总复核**：按 `acceptance-checklist.md` 给每项 PASS/FAIL/BLOCKED/NOT RUN 与证据引用；负责人决定是否以及如何进入发版评审。

**当前真机独占项通过数：0；已执行：0。**
