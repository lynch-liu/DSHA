# RUN-ORDER — U-2 真机接入临战执行序（t50）

> **窗口**：2026-12-23 21:40 后起，约 8 小时，可能中途断电/掉线。**可打断、可交接**：每段结束在 §6 检查点打勾 + 时间戳；新会话从第一个未勾段续跑，不重跑已勾段。
> **纪律**：真机实测值只进 `spike/evidence/DEVICE-CHECKLIST/runs/`（kit 与本序共用该目录，kit 写 `item-NN.txt`，本序写 `segX-*`，不重名）；模拟器数字不得写入真机结论；不写主任务看板；不伪造未发生的采集。
> **引用口径**：队外产出写「看板 §五 tN（commit xxx）」，**无裸 tN**。关键已定案：队外 t23（commit `70d7728a79e84086498a0af61f96e7dd8e8c543e`）S-1 APK 形态模拟器口径 Go；队内 t15（`de29b4d`）APK 应用进程 dlopen 全绿零 shim；队内 t23 真机四项缺口由队内 t48（`e4a9ae2790d72971e68a62569d519b4de69cf819`）登记；U-3 已拍 C＝AAB per-abi split stored（队内 t44，`748b50b`）；app 域 exec 被 SELinux 拒、装载对象＝engine.zip **+ closure-extra**（`spike/evidence/S-1/apk-form/README.md:5,13`，队外 t23 实测）。
> **主机自检（本卡实测）**：adb 1.0.41 / 37.0.3-16887417，`adb help install(-multiple)` 子命令存在；**PATH 前置块见 §0**（本机 adb/llvm-readelf 均不在 PATH）；设备侧命令（getprop/dumpsys/wm）标「待设备」。

## §0 主机侧 PATH 前置块（**整段粘贴后再跑 §1**；本机实测 adb/llvm-readelf 均不在 PATH，件在位）

```powershell
# PATH 前置块：platform-tools 供 adb；NDK llvm 供 llvm-readelf/llvm-objdump/llvm-nm（build-tools 37.0.0 只有 zipalign/aapt2，无 readelf 系）
$env:PATH += ';C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools;C:\Users\ishan\AppData\Local\Android\Sdk\ndk\android-ndk-r30\toolchains\llvm\prebuilt\windows-x86_64\bin'

# 版本自检（两条都应回出版本串；本卡实测 adb.exe 8,659,608 B、llvm-readelf.exe 7,249,048 B）
adb version
& 'C:\Users\ishan\AppData\Local\Android\Sdk\ndk\android-ndk-r30\toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe' --version
```

- **执行策略**：PowerShell 一律带 `-ExecutionPolicy Bypass`（如 `powershell -NoProfile -ExecutionPolicy Bypass -File ...`）。
- **段B 的 `llvm-readelf -l` 从 NDK 路径取**（PATH 块已覆盖）；build-tools 37.0.0 **无** readelf/llvm-objdump/apkanalyzer。
- **单 APK 变体页对齐**：验的是 `.so` 本体，先 `unzip -p <apk> lib/arm64-v8a/libnode.so > $env:TEMP\libnode.so` 再对 TEMP 文件跑 readelf——直接对 apk 跑 readelf 无效（apk 是 zip 容器）。

## §1 开跑前 3 分钟基线块（**必须在任何安装、重启、发热之前**）

顺序即下表；每条一条命令，落盘文件名固定。**先全部跑完再进 §2。**

| # | 采什么 | 命令（`adb -s <serial>` 占位） | 落盘 |
|---|---|---|---|
| B1 | serial/型号 | `shell getprop ro.product.model` + `getprop ro.product.brand` | `01-model.txt` |
| B2 | ROM/Android | `shell getprop ro.build.version.release` + `getprop ro.build.version.sdk` + `getprop ro.build.fingerprint` | `02-rom.txt` |
| B3 | SELinux | `shell getenforce` | `03-selinux.txt` |
| B4 | ABI | `shell getprop ro.product.cpu.abi` + `getprop ro.product.cpu.abilist` | `04-abi.txt` |
| B5 | WebView 版本 | `shell dumpsys package com.google.android.webview \| grep version` + `pm list packages \| grep -i webview` | `05-webview.txt` |
| B6 | extractNativeLibs + split 名单 | `shell dumpsys package <pkg>`（grep `extractNativeLibs`、`splits`、baseCodePath） | `06-package.txt` |
| B7 | 剩余存储 | `shell df -h /data` + `df -h /data/data` | `07-storage.txt` |
| B8 | 电量 | `shell dumpsys battery \| grep -E "level\|status"` | `08-battery.txt` |

> B3/B4 是后面所有判定的对照基线（原生 arm64 vs 译制污染；`DEVICE-CHECKLIST/README.md` §2 #1/#14/#15 依赖）；B7 低于 200 MB 触发升级阻止口径（`spike/evidence/R4-RUNNER/acceptance-checklist.md:78`）。

## §2 依赖序段（每段：目的 → 命令 → 判定阈值 → 证据目录 → 若失败跳到哪）

**段A 装 split（目的：arm64 真机装载首发包）**
- 命令：`install-multiple -r -t <base.apk> <config.apk> <arm64_v8a.apk>`（AAB split 三件套；手上只有单 APK 变体时用 `install -r -t <aligned.apk>`——队外 t23 的 `aligned.apk` 491,600,866 B 在 `spike/tools/s1-apk-form/build/`，未跟踪）。
- 判定：`pm list packages -f <pkg>` 回 `/data/app/<pkg-N>/base.apk`；dumpsys 无 INSTALL_FAILED。
- 证据：`runs/segA-install/`（install 输出原样）。
- 若失败：未知来源被厂商 ROM 拒 → 记录拒绝交互，跳段G 前先解决安装；abi 不匹配 → 回 B4。

**段B pm 校验 stored/对齐（目的：验 U-3=C stored 落盘口径）**
- 命令：`shell ls -l /data/app/<pkg>/lib/arm64/`；`shell dumpsys package <pkg> \| grep -iE "extractNativeLibs\|legacy"`。
- 判定：stored 口径下 lib/ 无解包副本（或为 apk 内引用）；`llvm-readelf -l` 页对齐 0x4000（16 KB）。**readelf 取自 NDK 路径**（§0 PATH 块）；单 APK 变体页对齐验 `.so` 本体：先 `unzip -p <apk> lib/arm64-v8a/libnode.so > $env:TEMP\libnode.so` 再验，直接对 apk 跑 readelf 无效。
- 证据：`runs/segB-stored/`。若失败：落盘解包（legacy deflate）→ 两档实测值回填 `DEVICE-CHECKLIST` §2 #15（U-3 口径档证据），不判死。

**段C mmap 直读（目的：stored 语义＝libnode 从 apk 页对齐 mmap）**
- 命令：段D 起服后 `shell cat /proc/<engine-pid>/maps \| grep libnode`。
- 判定：maps 出现 `/data/app/<pkg>/.../base.apk` 的 offset 段（stored mmap）或 `lib/arm64/libnode.so`（解包口径）；对照 `spike/evidence/S-1/apk-form/README.md:13`（进程内托管，DT_NEEDED 由 dlopen 拉起）。
- 证据：`runs/segC-mmap/`。若失败：命名空间错误 → `DEVICE-CHECKLIST` §2 #22（R5）路径。

**段D 进程内托管起服（目的：真机 arm64 原生起引擎——exec 被拒已定案，t23 `README.md:13`）**
- 命令：启动 app → `logcat -s dsh`；`shell ps -A \| grep dsh` 取 pid；`run-as <pkg> node -e "console.log(process.platform, process.arch)"`。
- 判定：`android arm64`（真机值，非 `android x64` 译制污染——`DEVICE-CHECKLIST` §2 #1）；engineReady、node 版本串、loopback 端口监听（真机重采队外 t23 的 `00-run-capture.md:27-38` 模拟器口径值）。
- 证据：`runs/segD-engine/`。若失败：崩溃退避 1/2/4 s 记录；3 次熔断记 No-Go + 原因。

**段E 首屏/窄屏三档（目的：S-1 真机面——模拟器 Go 之外的真机/窄屏/兼容矩阵）**
- 命令：三档 `wm size`：360×640 / 412×915 / 设备原生；每档截图 + `dumpsys meminfo` 前后各一次。
- 判定：首屏真实产品 DOM + console error=0（真机重采队外 t23 口径，队内 t48 `e4a9ae2…` 回填节）；窄屏无横向溢出、无白屏。
- 证据：`runs/segE-screen/`。若失败：白屏 → Chromium 版本矩阵（`DEVICE-CHECKLIST` §2 #3/#13，WebView 版本回看 B5）。

**段F 完整建会话（目的：队内 t48 登记缺口——photo picker 集成未跑）**
- 命令：UI 走查（选工作区 → photo picker → New Session → 会话列表）+ `logcat -s dsh`。
- 判定：会话创建成功、列表出现记录；SAF 权限弹窗可完成（`DEVICE-CHECKLIST` §2 #7）。
- 证据：`runs/segF-session/`。若失败：SAF 回退 browse 可用即部分 Go；白屏记 No-Go。

**段G 保活/自启动五厂路径登记（目的：S-5 出口）**
- 命令：`shell dumpsys deviceidle wh + <pkg>`；按 `docs/RUNBOOK-device.md` §4 五厂清单逐厂登记（小米/华为/OPPO/vivo/三星管家路径）；切后台 3 秒恢复实测。
- 判定：深链回跳可用；端到端 3 秒恢复；逐厂限制/白名单如实登记（厂商 ROM 差异不判死）。
- 证据：`runs/segG-keepalive/`。若失败：记录厂商差异清单，标「需该厂真机复核」。

**段H 性能组（目的：S-2/S-6 三档——**必须最后跑**）**
- ⚠️ 前面任何步骤都会污染性能组（安装缓存、进程驻留、发热、Doze 态）。**若主机侧 x86_64 重建 job 在跑：性能组要么延后、要么标 contended**（标注污染来源与时间窗）。
- 命令：清场后冷启动录屏计时（首帧）；`shell dumpsys meminfo <pkg>`（RSS 峰值含子进程）；`shell dumpsys batterystats <pkg>`（功耗）。
- 判定（三档并列，**不得混写、不得自行放宽**，出处逐条带 `文件:行`）：
  - **APK 体积**：手册初版首包 **≤120MB**（`spike/evidence/S-6/README.md:17`，双口径与 PRD §8 校准并列）｜ PRD 目标 **≤180MB**（`docs/PRD-DSH-WebUI-Android.md:577`）｜ **>220MB 触发复评**（`spike/evidence/S-6/README.md:17` / `spike/evidence/R4-RUNNER/acceptance-checklist.md:78`）；低于 200MB 可用空间阻止升级、建议预留 500MB（`docs/PRD-DSH-WebUI-Android.md:578`）。
  - **内存**：手册冷启动 RSS **≤350MB**（`spike/evidence/R4-RUNNER/acceptance-checklist.md:77` T6 行）｜ PRD **`:engine` 堆上限 768MB + 全状态 RSS 峰值（含 pnpm 子进程）≤1.2GB**（`docs/PRD-DSH-WebUI-Android.md:576`）；**同时登记 PSS**（T6 行要求）。
  - **今晚判定线取 PRD §8 档**（手册档更严、只作登记不放宽；>220MB 复评线与 200MB 存储阻止线不受判定线影响，照常触发）；冷启动首帧计时记原始值。
- 证据：`runs/segH-perf/`。若失败：数值如实记 No-Go（预算未达），不放宽阈值。

## §3 止损序（跑不完时按此砍）

1. **先保**：段D 起服 + 段E 首屏一次对话（S-1 真机出口）+ 段G 保活（S-5 出口）——两项出口在窗口内必须拿到。
2. **次保**：段B/C stored 校验 + 段F 完整建会话（U-3 口径档与 t48 缺口闭合）。
3. **可砍**：段H 性能组（标 contended/延后到明早）、窄屏三档减为一档、`DEVICE-CHECKLIST` §2 #2–#10 运行期能力门（登记未完成，不冒充已测）。

## §4 与 t46 kit 的接合点（`spike/tools/device-kit/collect.ps1`）

- **kit 自动采**（只读探针，一条命令浅采）：基线块 B1–B8 之外的全部 22 项静态面——`getprop`/`dumpsys`/`ps`/`ls -Z`/`run-as node -e`（kit `collect.ps1:35-80` 项表）。kit 跑在段A 之后、`-Serial <serial>` 命中时：`powershell -NoProfile -ExecutionPolicy Bypass -File spike/tools/device-kit/collect.ps1 -Serial <serial>`。
- **本序手工**（kit 采不了）：装 split（kit 不安装）、UI 交互（首屏/窄屏/建会话）、段C mmap（需起服后 pid）、段H 计时（需清场冷启）。
- **不打架**：kit 写 `runs/item-NN.txt`，本序写 `runs/segX-*`，同目录不重名；kit 的 #15/#18/#19 静态值由 kit 采，动态面由本序段补；RUNLOG 回填按 `RUNLOG-TEMPLATE.md` §2。

## §5 反查引用（本序全部可反查）

- 队外 t23 S-1 APK Go：`70d7728a79e84086498a0af61f96e7dd8e8c543e`；exec 拒/进程内托管口径：`spike/evidence/S-1/apk-form/README.md:13`；载荷（engine.zip+closure-extra）：同文件 `:5`。
- 队内 t15 dlopen 全绿：`de29b4d`；队内 t48 真机缺口登记：`e4a9ae2790d72971e68a62569d519b4de69cf819`；U-3 拍板 C：`748b50b`（`spike/evidence/T103-size-accounting/U-3-decision.md` 拍板登记节）。
- 22 项清单与判定标准：`spike/evidence/DEVICE-CHECKLIST/README.md` §2；执行顺序先例：同文件 §4；RUNLOG 模板：`RUNLOG-TEMPLATE.md`。

## §6 检查点（每段结束打勾 + 时间；中断交接读此表）

| 段 | 状态 | 时间 | 备注 |
|---|---|---|---|
| 基线块 B1–B8 | ☐ | | |
| A 装 split | ☐ | | |
| B stored/对齐 | ☐ | | |
| C mmap | ☐ | | |
| D 起服 | ☐ | | |
| E 首屏/窄屏 | ☐ | | |
| F 完整建会话 | ☐ | | |
| G 保活五厂 | ☐ | | |
| H 性能组（最后） | ✅ | 2026-12-23 21:47 / 22:28 | 主数（无竞争）TotalTime 476/450/490 ms（`runs/segH-coldstarts-main.txt`）；contended（x64 重建 job pwsh-6612331a0ee04395 进行中，ninja 14 jobs）TotalTime 491/457/467 ms（`runs/segH-coldstarts-contended.txt`）——两组同量级，无可辨劣化 |


## §7 真机口径勘误（t49 实测回填，2026-12-23）

以下三处在真机（OnePlus 7T Pro / Android 12）上与模拟器口径不同，按实测修正执行：

1. **aligned.apk 是未签名中间件**：`s1-apk-form/build/aligned.apk`（491,600,866 B）经 zipalign 后**未签名**（`apksigner verify` 回 `DOES NOT VERIFY / Missing META-INF/MANIFEST.MF`），直接 install 回 `INSTALL_PARSE_FAILED_NO_CERTIFICATES`。必须按 `build.ps1:252-268` 流程补签名：`apksigner sign --ks build/debug.keystore --ks-key-alias dsh --ks-pass pass:android --key-pass pass:android --out s1apk-form.apk aligned.apk`（v3 签名，CN=DSH S1 APK Form），**装 s1apk-form.apk**。t49 实测签名件 sha256 `a495476d40198f25aa41092bc80c3d4c5f27d4ac97618be03e2b0f862573d156`，15,333 ms streamed install 成功。
2. **`pm clear` 在真机被拒**：adb shell（非 root）回 `java.lang.SecurityException: PID … does not have permission android.permission.CLEAR_APP_USER_DATA`。清理 app 数据改用 `uninstall`/`reinstall`（或 `am force-stop` + 删 `files/engine` via run-as）。模拟器上 pm clear 可用，勿照抄。
3. **日志 tag 是 `s1apkform` 不是 `S1`**：`logcat -s S1:*` 在真机为空；app 进程 tag 实测为 `s1apkform`（引擎起服行 `I s1apkform: engine ready, loading http://127.0.0.1:8788/`）。lib 路径按 `pm path` 实际路径取——该 ROM 解包目录是 `lib/arm64/`（非模拟器的 `lib/arm64-v8a/`）。
4. **首次授权是人工步骤**：新设备 adb 首次调用回 `device unauthorized`（RSA 对话框须人在手机上点「允许」）；t49 实测 21:10 unauthorized → 21:36 授权恢复。S-1 真机 runbook 首步骤须含「人点授权」环节。

另：真机 `extractNativeLibs=true` 实测真实提取（libnode.so 落盘 `lib/arm64/`，138,701,472 B，与 prebuilt 逐位一致 sha256 `4673235487491a431ddc42dbd9f98503c16c50b14983194b0df944d2f47bfb5f`），无 SIGILL，CDP 求值 `EVAL 1+1 => 2`（详情与原始输出见 `README.md` 判定节与 `runs/`）。
