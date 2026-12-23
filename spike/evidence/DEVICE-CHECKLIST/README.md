# DEVICE-CHECKLIST — U-2 合并版真机验证清单（真机到位即可执行）

> **口径**：本表把散在五处的「需真机复核」收成为一张执行表。**模拟器口径已关闭的项**单列一节（关闭什么、为何仍关不掉真机项）；**真机执行项**逐条给「为什么模拟器给不了（具体机制）」+「可判定标准（可直接粘贴的命令 + 期望输出）」。**真机未到位前，本表全部条目状态 = 待真机，不得引用为已测。**
>
> **基线（git 实测，2026-12-23）**：`repo` HEAD `bb5d49c`（t20 BOARD-CHECK 对账件）；已关闭项哈希全部 `git cat-file -t` 验证为 commit：`de29b4d`、`d670498`、`fcb9d5b`、`9f3173c`、`eb21d3c`、`ca07cb9`、`1637829`。他线与 host2 在飞件（`spike/evidence/S-1/apk-form/`、`spike/tools/s1-apk-form/`、`spike/tools/s1-real-host/`、`out/s1-apk-form/`）**只读引用，不改不提交**。
>
> **采集方法**：五源静态推导 + 看板条目合并——① spike/evidence/S-3-prep/README.md §5（L138–149）十项；② spike/evidence/T101-prep/README.md §6（L100–110）九项；③ spike/evidence/T103-size-accounting/U-3-decision.md（L27–30）；④ spike/evidence/T001-RUNPATH/README.md §6（L65–68）+ docs/decisions/D-3-engine-delivery.md §9.4（L252–256）；⑤ 任务看板.md §三 S-1..S-6 出口行 + §六 R4/R5/R7。同断言多处出现归一条，来源列全。

---

## §1 已关闭项（模拟器/主机口径已销项）

| # | 关闭项（哈希经 git 实测为 commit） | 关闭了什么 | 为何仍关不掉真机项 |
|---|---|---|---|
| 1 | **`de29b4d`**（t15）：APK 应用进程 dlopen 语义全绿零 shim（arm64 翻译桥）——loadLibrary / dlopen RTLD_GLOBAL / dlsym `__android_log_print` / t9 重链 addon / node::Start 全过 | 「R4 shell 域缺陷（缺 liblog、插件缺 -lnode）是否迁移到 APK 应用进程」——**不迁移**，shell 域 workaround 在应用进程不需要 | 全程走 `libndk_translation` 译制层：真机 arm64 原生 linker 命名空间、`app_data_file` 域 SELinux、性能/功耗/内存行为均未测；模拟器数字不得写入性能验收 |
| 2 | **`d670498`**（S-2 真引擎启停 20/20）：模拟器功能口径下引擎可启可停 | 「引擎能否在功能口径下启动并对外服务」——可（模拟器口径） | 模拟器是 x86_64 宿主 + 译制 + SwiftShader 软件渲染；真机 S-2 正式结论（性能/功耗/ROM/多档内存）等 arm64 真机（R4/U-2） |
| 3 | **`fcb9d5b`**（T001-RUNPATH）：tmpfs 域（`/data/local/tmp`）symlink 在 DT_RUNPATH 中被 bionic 跟随 + 原子切换语义保住（四组合全通） | 「symlink 原子切换在 bionic 语义上可行」——可行，候选 A 成立 | 实验域是 tmpfs（tmpfs 无 SELinux 类型策略）；**真实应用沙盒目录内 symlink 的 `app_data_file`/`apk_data_file` search 权限未测**——真机项 #14 |
| 4 | **`9f3173c` + `eb21d3c`**（T103 体积账）：双 ABI stored 实测超线（295.4 MB 必爆，唯一出路 AAB per-abi split）；单 ABI stored ≈145.8–148.9 MB | 「双 ABI stored 内嵌是否可行」——不可行已定；「单 ABI stored 可行」已定 | 安装后磁盘占用三档口径（stored / legacy deflate / AAB split 下载量）PRD 未定义 = U-3 待用户拍板；真机安装实测（extractNativeLibs 两档）= 真机项 #15 |

## §2 真机执行清单（去重全收录，来源行均可反查本表）

> 命令统一 `adb -s <serial>` 占位（真机 serial 到手后替换）；命令块为可直接粘贴的 shell（adb shell 内），不与 PowerShell 混写。**模拟器可先做的项**在「机制」列注明——模拟器先做可收窄真机工作量，但**真机项状态不得因此记为已测**。

### A. 运行期能力门（S-3-prep §5 十项 → 本表 #1–#10）

| # | 真机执行项 | 为什么模拟器给不了（机制） | 可判定标准（命令 + 期望输出） | 来源 |
|---|---|---|---|---|
| 1 | **`process.platform` 实际值**：引擎进程报告 `android` 且 `process.arch` 为真机值 | 模拟器进程是 x86_64 二进制经译制层（t17 raw 实测 `uname.machine=x86_64`），`process.arch`/`cpu` 特性非真机值；真机 arm64 设备上 arch=`arm64`、cpu 特性集不同，牵动 `base.ts:271/303/307`、`std.ts:25/28`、`cua.patch.yml:3` 的平台门判定 | `adb -s <serial> shell "run-as <pkg> node -e \"console.log(process.platform, process.arch)\""` → 期望 `android arm64`（真机 arm64）；若报告 `android x64`/`ia32` 即为译制污染 | S-3-prep L140 |
| 2 | **四遥测行运行期确认**：`bundle-mobile` profile 下 `context-printer`/`session-log-*`（telemetry/llm-deepseek/deepseek-search/file-download）进程**不出现** | 模拟器能起引擎，但真实设备流量/后台行为（Doze、厂商 ROM 后台策略）不同；运行期进程树是 S-3 正式证据的一部分 | `adb -s <serial> shell "ps -A | grep -E 'context-printer\|session-log'"` → 期望空；引擎侧 `console.log(ctx.tools.list().map(t=>t.name))` 不含四遥测名 | S-3-prep L141；`spike/S-3-host-disable-list.md:L28–32`（通过标准，三项未勾；真实进程树/`kill -9` 等运行期项见 docs/RUNBOOK-device.md §3） |
| 3 | **禁 `session-log-deepseek` 后 `llm-deepseek` 请求链完好**：真实 API 请求成功、错误语义化 | 模拟器可跑配置面（dump-config 35/35 已做），但真实模型链路（API 端点可达、TLS、真实配额）在模拟器验收口径外；真机验证「请求真的以 llm-deepseek 身份发出且被拒/降级语义化」 | `adb -s <serial> shell "run-as <pkg> node -e \"require('./app/preset/...')\""`（或经控制通道发一条消息）→ 期望：请求以 `llm-deepseek` 身份到达上游、profile 层报「插件未启用」类语义化错误；**不是** `MODULE_NOT_FOUND`/`Cannot read properties of undefined` | S-3-prep L142；T101-prep L104 |
| 4 | **profile 补丁对 preset 组内嵌行按 id 覆盖 `disabled` 生效**：`minimal` preset 内嵌的 `web-search-deepseek` 等行被 profile 补丁覆盖为 disabled | 纯配置行为，模拟器可先做（主机 `--dump-config` 已验 35/35）；真机意义 = 真实 preset 组内嵌行（不同 preset 版本）的覆盖行为与运行期不挂载 | 主机：`node --import tsx/esm src/profile.ts --dump-config --profile bundle-mobile`（已做，35/35）；真机：引擎进程 `ctx.tools.list()` 不含被覆盖行 | S-3-prep L143 |
| 5 | **`cuaEnabled:false` 悬空时组内无门行不挂载**：`cua` 组不注册工具面 | 模拟器同样无 cua 能力（macOS 专属），此项模拟器可验；真机意义 = 真实设备状态下的门联动（`runtime-group.ts:13,30` 首见注册） | 引擎进程 `console.log(ctx.tools.list().filter(t=>t.name.startsWith('cua')))` → 期望 `[]`；profile 补丁里 `cuaEnabled` 删行后仍 `[]` | S-3-prep L144 |
| 6 | **原生宿主缺失的错误形态**：`node-pty`（bionic `libutil` 并入 libc 未验证）、`IOSurface` sink（macOS 专属）、`bwrap`（Landlock 内核 + SELinux）缺失时的语义化错误码 | 模拟器上 `node-pty` 失败可能是译制层假象（stock 包找 glibc `libutil.so.1`）；真机判定「Android bionic 是否根本没有 libutil」必须真机 bionic；IOSurface 在真机安卓同样不触发（确认项）；bwrap 真机内核版本/Landlock 支持与模拟器内核不同 | `adb -s <serial> shell "run-as <pkg> node -e \"try{require('node:pty')}catch(e){console.log(e.code)}\""` → 期望 `ERR_DLOPEN_FAILED` 语义化错误（不是裸 stack）；`adb -s <serial> shell getprop ro.build.version.release` 记内核/Android 版本对照模拟器 | S-3-prep L145（T101-prep 半引已删——该文件 L109 实为 `migrateCuaBundle` 项，与本条无关） |
| 7 | **`directory-picker-auto` 探测失败回退 browse**：真机 SAF 权限弹窗/浏览器回退可用 | 模拟器可模拟部分 SAF，但真机 SAF 权限流（厂商 ROM 差异）与浏览器下载语义不同 | 触发一次目录选择 → 期望回退到 browse 形态且可完成选择；错误为语义化（不是白屏） | S-3-prep L146 |
| 8 | **WebView 下载/上传语义**：`session-log-download` 禁用后下载动作语义；上传经 T104 桥接 | 模拟器无真实浏览器下载管理器/SAF 上传路径；真机 WebView 下载落点与上传权限流是 T104 桥接实测项 | 触发下载 → 期望语义化提示（`ui-file-actions` 契约）；上传经 `android/host/*` → 期望真实 SAF 流 | S-3-prep L147；T101-prep L106 |
| 9 | **`subprocess`/`ptc-runtime` 在 bionic exec 起子 node**：真机 fork/exec 行为 | 模拟器经译制层 exec 有差异（t17 合成 fixture 过但非生产链路）；真机 bionic fork/exec + 子进程回收是 S-2 运行期证据 | 引擎进程 spawn 子 node → 期望子进程正常起且退出码回收；`adb -s <serial> shell "ps -A | grep node"` 见子进程 | S-3-prep L148 |
| 10 | **`sandbox`/`fs-sandbox` 保留行 fail-closed**：真机 SELinux 策略下保留行要么生效要么显式报错 | 模拟器内核 ≠ 真机 SELinux policy（`app_data_file` 域规则不同）；fail-closed 语义（静默无沙箱不可接受）必须真机策略环境验证 | 保留行加载 → 期望要么沙箱生效（`adb shell ps` 见 sandbox 进程）要么语义化错误；**不得**静默无沙箱 | S-3-prep L148；T101-prep L110 |

### B. 端到端与配置面（T101-prep §6 九项 → 本表 #11–#19）

| # | 真机执行项 | 为什么模拟器给不了（机制） | 可判定标准 | 来源 |
|---|---|---|---|---|
| 11 | **bionic + libnode 端到端起进程 + WebUI WebView 可达**：真机 arm64 原生进程起引擎、WebView 打开真实产品首屏 | 模拟器已做功能口径（`d670498` 20/20、t19 开发桥 Go `ca07cb9`），但真机 = arm64 原生进程 + 真实网络 + 真实 WebView 版本（厂商 ROM 自带 Chromium 版本，模拟器 WebView 由镜像决定） | 真机装壳 APK → `:engine` 起 → WebView 加载首屏 + 一次对话（或设置页 + 插件面板）；最低 WebView 内核矩阵目标 API 31–36（t16 仅 124/149 两样本，缺 31–34/36） | T101-prep L102；看板 §三 S-1 行 |
| 12 | **模型工具面无 `tool-bash`/`schedule`/`document`/`terminal-bash`/`persistent-bash`**：真实模型请求下工具面干净 | 模拟器可验配置面（dump-config）；真机意义 = 真实模型请求往返下工具面不泄漏宿主工具 | 真实对话一次 → `ctx.tools.list()` 快照不含五名；`adb -s <serial> shell "dumpsys activity ..."` 无宿主进程 | T101-prep L103 |
| 13 | **`mcp-manager` 禁后 web 设置页 tab 空态非白屏**：真实 WebView 渲染 | 模拟器可验渲染面；真机意义 = 厂商 WebView 渲染差异下的空态 | 设置页 MCP tab → 期望空态文案（非白屏/非 JS error） | T101-prep L105 |
| 14 | **真实应用沙盒内 symlink 的 SELinux 放行**：`app_data_file`/`apk_data_file` 对 symlink 的 search 权限（T103 落地时） | **模拟器给不了的典型**：`fcb9d5b` 实验在 `/data/local/tmp`（tmpfs 域，无 SELinux 类型策略）；真机应用沙盒有 `app_data_file` 类型策略，symlink search 权限可能 deny——决定候选 A（symlink RUNPATH）在真机是否可行 | T103 落地后：`adb -s <serial> shell "ls -Z <app sandbox>/engine"` → 期望 symlink 与目标目录同可 search；引擎重启后 dlopen 成功（对照 `dlopen failed: library "libdep.so" not found: needed by … in namespace (default)` 失败报文） | T001-RUNPATH L68；D-3 §9.4 L256（两源合并） |
| 15 | **`extractNativeLibs` 两档设备实测**（U-3 口径档决策依据）：stored（`extractNativeLibs="false"`，mmap 不落盘）vs legacy deflate（落盘） | 模拟器装 APK 可测两档，但真机 = arm64 原生 linker namespace + 真实存储（eMMC/UFS 行为不同）+ 真实安装后磁盘占用口径（U-3 三档待用户拍板） | 装两版 APK（仅 `extractNativeLibs` 一处差异）→ `adb -s <serial> shell "ls -l /data/app/<pkg>/lib/arm64/"` + `df -h /data` → 记录安装后磁盘占用两档实测值，回填 U-3 决策 | U-3-decision L29；看板 §七 U-3 |
| 16 | **`dsh.bundle.platforms` 是否补 `["android"]`**：真机运行期确认 platforms 判定 | 纯配置，模拟器可先做；真机意义 = 真机 `process.platform`（#1）联动确认 | 真机进程 `process.platform`=`android` 时 bundles 加载正常；补行与否按 #1 实测值定 | T101-prep L108 |
| 17 | **`migrateCuaBundle`/`normalizeShippedProfile` 改写 app 私有目录 profile**：真机首启绕不开 | 模拟器 `/data/local/tmp` ≠ 真机应用私有域 SELinux；首启改写 profile 在真机沙盒的权限/原子性未测 | 真机首启 → `adb -s <serial> shell "ls -l <app sandbox>/files/"` → 期望 profile 改写成功且引擎可重启读到 | T101-prep L109 |
| 18 | **S-2 正式结论（性能/功耗/ROM/内存）**：真机三档基线（内存 RSS / 首屏延迟 / 功耗） | **模拟器给不了的典型**：模拟器 CPU 翻译 + SwiftShader/Lavapipe 软件渲染，冷启动 +69 s/+213.5 s 只是单样本环境记录；真机数值不可类比 | `adb -s <serial> shell "dumpsys meminfo <pkg>"`（RSS）；首屏延迟录屏计时；功耗 `adb -s <serial> shell "dumpsys batterystats <pkg>"`（或外部功率计）——三档记入 `spike/evidence/S-6/` | 看板 §三 S-2 行、S-6 行 |
| 19 | **S-5 五厂权限/保活**：14 项权限页深链/回跳/重试 + 逐厂自启动/后台限制/省电白名单 + 端到端 3 秒恢复 | **模拟器给不了的典型**：模拟器无厂商管家（小米/华为/OPPO/vivo/三星）、无真实功耗策略、无 `ro.dalvik.vm.native.bridge` 真机场景 | 按 docs/RUNBOOK-device.md §4 五厂清单逐厂登记：`adb -s <serial> shell "dumpsys deviceidle wh + <pkg>"` 等；端到端 3 秒恢复实测 | 看板 §三 S-5 行 |

### C. 原生模块与风险台账（看板 §六 → 本表 #20–#22）

| # | 真机执行项 | 为什么模拟器给不了（机制） | 可判定标准 | 来源 |
|---|---|---|---|---|
| 20 | **R7 真机复核**：`node-pty`/`sharp` 在真机 bionic 的可加载性；`node:sqlite` 真机磁盘/并发 | 模拟器上 `node-pty` 失败可能是译制层假象（stock 包找 glibc 路径）；真机 bionic `libutil` 并入 libc 的判定必须真机；`sharp` 需 Android 重编/补齐 libvips 或替代 | `adb -s <serial> shell "run-as <pkg> node -e \"require('node:pty')\""` → 真机语义化结果；`sharp` 同理；不得下「Android 不可能」结论（未验证不下结论） | 看板 §六 R7 行 |
| 21 | **R4 设备来源（U-2）**：arm64 真机到位（型号/Android 版本/是否含国产 ROM） | 无设备则 S-5、S-6、真机 S-1/S-2 出口、M5 全部无法实测——本表 #11–#20 的前置 | 设备到手 → 登记 serial/型号/Android 版本 → 按本表顺序执行 | 看板 §七 U-2 行 |
| 22 | **R5 运行期复核**：`DT_NEEDED: libnode.so` 硬规范在真机插件加载全链路 | 模拟器已验（t9/t15 翻译桥）；真机 = 原生 linker 命名空间下插件依赖解析 | 真机装含原生插件的 APK → 插件加载成功（无 `cannot locate symbol` 类错误）；对照 `docs/SECURITY.md` | 看板 §六 R5 行 |

## §3 两线矛盾待真机定案

| # | 矛盾 | 两侧证据 | 差异假设 | 真机定案方法 |
|---|---|---|---|---|
| 1 | **`$ORIGIN` RUNPATH 在真机是否展开** | native1 `spike/evidence/T001-RUNPATH/raw/05-origin-runpath.txt`：API 35 + `libndk_translation` 下 `$ORIGIN/../engine` **PASS**（`test_value=43`、`rc=0`，本机 bionic `$ORIGIN` 正常展开，host2「不展开」不适用此 build/布局）vs host2 `spike/evidence/S-1/apk-form/README.md` 关键结论 1：**「`$ORIGIN` 不展开，唯一可行固定绝对路径」**（host2 在飞，未提交） | runner 编译参数 / API 35 vs 37.2 / 目录布局 | 真机按 #14（沙盒 symlink SELinux）同批实测：真机 app 沙盒内 `$ORIGIN/../engine` RUNPATH 展开与否；两线结论以真机为准，模拟器两侧记录保留为「矛盾待真机」 |
| 2 | **host2「S-1 APK 形态 Go」未落仓** | host2 在飞件（`S-1/apk-form/`、`s1-apk-form/`、`s1-real-host/`、`out/s1-apk-form/`）含「S-1 APK 形态 Go」结论，但**未提交** | — | 按本板规矩：**不得引用为已落仓证据**；host2 提交后由对账件（BOARD-CHECK）核销；提交前本表 #11 的真机执行不以其为前提 |

## §4 真机到位后的执行顺序

1. **#21 设备登记**（serial/型号/Android 版本/国产 ROM 与否）→ 回填 U-2。
2. **#1 `process.platform`/`arch`** → 定 `base.ts` 平台门与 `dsh.bundle.platforms`（#16）。
3. **#14 沙盒 symlink SELinux** + **#15 extractNativeLibs 两档** → 定 T103 装载布局与 U-3 口径档（提请用户拍板）。
4. **#11 端到端**（引擎起 + WebView 首屏 + 一次对话）→ S-1 正式结论；顺带 #12–#13 工具面/空态。
5. **#18 S-2/S-6 三档** + **#19 S-5 五厂** + **#20 R7** → S-2/S-5/S-6 正式结论与 R4 收口。
6. **#2–#10 运行期能力门**逐项销号 → S-3 正式证据（三张表定稿）。

> **纪律**：真机实测值只进 `spike/evidence/` 新建目录（已提交证据只追加不改写）；本表条目销号时回填 commit 哈希（首行 `git log -1 --oneline`）；模拟器先做的项（#4/#5/#13/#16 等）销号时注明「模拟器口径 + 真机复核」两态，不得单态冒充。
>
> **引用自检（t28）**：本表全部 `文件:行` / `LNNN` / `§N` 引用经 `check-cites.ps1` 机器反查（目标存在 / 行号在界 / 该行非空 / 含项关键词；带文件名的章节引用断言该文件有 `## N` 标题），报告 `cite-report.md`（FAIL=0；无文件名的裸章节引用如「看板 §三 S-1 行」归 UNVERIFIED，不算 PASS）。**同族悬空锚点登记**：`RUNBOOK-device.md`、`docs/M1-readiness.md:56` 等他线件亦存在「§N」无对应章节的旧错引，按认领制**只登记不改**；`docs/S-3-profile-audit.md` 全仓不存在（glob 零命中），任何引用作废。
