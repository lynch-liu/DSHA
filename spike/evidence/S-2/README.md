# S-2 · bionic 起引擎 · Evidence

> **状态：🧾 模板 · 待执行（尚无实测证据）** · 建立 2026-12-22 · 模板维护：文档/QA（docs2）
> 对应手册：[`spike/S-2-bionic-engine.md`](../../S-2-bionic-engine.md) · 上游输入：[T001 evidence](../T001/README.md)
> **填写规则**：把 `（待填）` 换成实测值/实际命令；先有原始输出（存本目录），再写判定。未执行前不要勾选 Go/No-Go，不要把本模板当结果引用。完成后同步 `spike/S-2-result.md` 与 `spike/README.md` 状态表。
>
> **t12 拍板同步（2026-12-23，用户已定）**：**D-3＝A 首发引擎随 APK 内嵌；D-4＝APK `minSdk = 31`（Android 12）/`targetSdk = 36`**；libnode 的 NDK 目标 API 26 是编译参数，与安装下限分立。本模板仍是**真机 arm64 运行期**模板；T001-X64 第二 ABI 不进首发（U-1 首发 ABI 待用户确认），T102-PREP 只是包清单草案、不能当成品或实测。真机采集顺序与预检见 [`docs/RUNBOOK-device.md`](../../../docs/RUNBOOK-device.md) §2（引用本模板步骤 1–6 与 §5 判据）。

## 1. 目的

回答：**`dsh --profile dsh-mobile` 能否在 Android（bionic）上由 Node ≥24.22.3 拉起，webserver 绑 `127.0.0.1:0`，WebView 能打开签名入口 URL，且引擎能存活、崩溃后自动恢复？**

本记录必须覆盖的验收面（判据与阈值见 §5）：

1. hello-node 在目标 ABI 跑通（隔离验证 libnode 产物，先于整机排障）。
2. 引擎经前台服务 `:engine` 拉起 <10s（从点击到首页可见），webserver 绑回环随机端口。
3. 壳取到端口 + 签名入口 URL，WebView 加载后 S-1 主链路用**真引擎**复测通过。
4. 切后台 10 分钟进程仍存活、端口不漂移、socketpair 桥不断。
5. `kill -9` 引擎后壳自动重启并恢复会话（幂等）。

| 记录元信息 | 值 |
|---|---|
| 执行人 | （待填） |
| 执行日期（起止，ISO 8601 含时区） | （待填） |
| 代码基线 | repo commit `（待填）`；spike 壳/测试 harness 位置与 commit `（待填）` |
| 引擎版本 | dsh `0.3.0-rc.4`（pin commit `（待填）`）；profile `dsh-mobile` |
| 最终结论 | （待填：Go / No-Go / 部分通过待补测） |

## 2. 环境（设备 / NDK / 引擎版本）

### 2.1 前置条件核验（执行当日实测，不沿用旧记录）

| 前置 | 核验方式 | 实测结果 |
|---|---|---|
| T001 状态（按任务看板）：🚧 进行中——手工驱动 Release 编译已到 v8 阶段；最终交付 `engine/prebuilts/` 的 arm64-v8a `libnode.so` + headers 是否就位以执行当日为准 | 产物清单、sha256、T001 evidence 与任务看板 | （待填：产物是否就位/证据） |
| hello-addon 构建机侧记录：arm64 addon 编译 + N-API 符号在 `libnode.so` 导出表逐一对齐（静态/链接期证据，**不是运行时通过**；状态以 T001 evidence/看板为准） | T001 evidence 摘录 | （待填：已见记录/未就绪） |
| hello-addon 设备 dlopen / N-API 运行期解析：按 S-1 设备用例实测，未跑通前不得写“已通过” | [`evidence/S-1/README.md`](../S-1/README.md) 的 H1–H6 与原始日志 | （待填：未测/Go/No-Go） |
| 壳可安装运行；`:engine` 前台服务 harness 可启动 | APK 路径/包名/commit | （待填） |
| Android 真机或模拟器可用（arm64-v8a 为首发必测 ABI；x86_64 模拟器可选，不替代 arm64 结论） | `adb devices -l` | （待填） |
| NDK r27+、JDK 17+、SDK platform（构建机） | 见 2.3 | （待填） |

### 2.2 被测设备

| 字段 | 实测值 |
|---|---|
| 设备型号 / 代号 | （待填） |
| 设备类型 | （待填：真机 / 模拟器；模拟器写镜像与宿主） |
| Android 版本 / API level | （待填） |
| ROM / 构建号（如 MIUI/HyperOS、ColorOS、OriginOS；原生则写 AOSP） | （待填） |
| ABI（`ro.product.cpu.abi` / `ro.product.cpu.abilist`） | （待填；须含 arm64-v8a） |
| SoC / 内存 / 可用存储 | （待填） |
| WebView 提供方与 Chromium 版本 | （待填） |
| 是否 root / 壳为 debug 还是 release 构建 | （待填；`run-as` 采集依赖 debuggable） |
| 电池优化/后台限制/自启动设置（是否白名单） | （待填；影响步骤 5） |
| 连接方式（USB / 无线调试） | （待填） |

### 2.3 构建机与工具链（NDK / JDK / adb / Node）

| 字段 | 实测值 |
|---|---|
| 构建机 OS | （待填；本机现为 Windows，出问题时换机重测须注明） |
| JDK（`java -version`） | （待填；当前环境为 Temurin 21.0.13.1+2） |
| Android NDK（`source.properties` 的 `Pkg.Revision`） | （待填；libnode 实际使用的 NDK 必须与 T001 记录一致） |
| Android SDK：platforms / build-tools | （待填；当前为 android-37.2 / 37.0.0） |
| CMake | （待填；当前 3.22.1） |
| adb（`adb version`） | （待填；当前 1.0.41） |
| Node / pnpm（仅构建与壳侧工具用） | （待填） |
| Gradle / AGP（壳工程） | （待填） |

### 2.4 引擎与产物版本

| 字段 | 实测值 |
|---|---|
| 引擎版本 / 上游 pin | dsh `0.3.0-rc.4`；commit `（待填）` |
| profile | `dsh-mobile`；模板文件清单见 §4 `profile-template.txt` |
| libnode 产物 | 路径 `（待填）`；Node `v24.22.3`；NDK `（待填）`；大小 `（待填）`；sha256 `（待填）` |
| hello-addon | 路径 `（待填）`；ABI `（待填）`；sha256 `（待填）` |
| 补丁状态 | 已知：04/05/13 等尚未进，本 spike **先裸跑上游**；如实际打了补丁，逐条列 patch 编号与版本 |
| 被测 APK | 路径 `（待填）`；applicationId `（待填）`；versionName/Code `（待填）`；debug/release；大小 `（待填）`；sha256 `（待填）` |

## 3. 执行命令

> 统一约定：`<PKG>`=applicationId，`<ACTIVITY>`=入口 Activity，`<TAG>`=壳/引擎日志 tag，`<OUT>`=`spike/evidence/S-2`。
> 下例以 Windows PowerShell 书写；Linux/macOS 把 `Tee-Object -FilePath` 换成 `tee`、`Select-String` 换成 `grep` 即可。**实际执行的命令必须原样记入 §4；命令与手册不同时注明偏差原因。**
> 证据脱敏：入口 token 是凭据；归档的日志/截图把 `token=` 后值打码为 `***`，不要提交明文 token。

### 3.1 通用取证：设备、工具链、安装基线

```powershell
adb devices -l
adb shell getprop ro.product.model
adb shell getprop ro.build.version.release
adb shell getprop ro.build.version.sdk
adb shell getprop ro.product.cpu.abi
adb shell getprop ro.product.cpu.abilist
adb shell dumpsys webviewupdate
adb shell dumpsys package <PKG> | Select-String -Pattern 'versionName|versionCode|primaryCpuAbi|debuggable|flags='
adb install -r <APK>
```

记录点：输出存 `env-raw.txt`；填入 §2。若 `dumpsys webviewupdate` 无版本字段，改从系统设置 → 关于手机/WebView 实现或 `dumpsys package com.google.android.webview | Select-String versionName` 取证。

### 3.2 步骤 1 · hello-node（隔离验证 libnode 产物）

1. 在测试壳内触发 `System.loadLibrary("node")` + JNI 调用 `node_start` 跑 hello world（触发方式：`（待填：壳内按钮/am 命令/测试 Activity）`）。
2. 采集壳进程日志与原生 tombstone（若崩）。

```powershell
adb logcat -c
# 触发 hello-node 后按壳进程 PID 抓日志（PowerShell 不支持 $(...) 直接嵌套时先取 PID 再传入）
adb shell pidof <PKG>
adb logcat -d -v threadtime --pid=<PID> | Tee-Object -FilePath spike/evidence/S-2/hello-node.txt
# 仅当发生原生崩溃时：
adb shell ls -lt /data/tombstones 2>$null
adb bugreport spike/evidence/S-2/bugreport-hello 2>$null   # 可选，体积大，失败不阻塞
```

记录点：JNI 返回/输出 hello 文本、进程是否存活、有无 `UnsatisfiedLinkError` / `SIGSEGV` / `SIGILL`。**判据**：目标 ABI 上 hello 输出可见且无原生崩溃。若失败：保存 tombstone/backtrace，回 T001，不要带病进入步骤 3。

> 设备侧最小运行时用例「hello-addon dlopen / N-API 解析用例」见 [`evidence/S-1/README.md`](../S-1/README.md)：它可先于壳集成执行，用于隔离 addon 加载与 N-API 符号解析问题；**其结论单独记录，不替代本步骤壳内 hello-node 的验收**。

### 3.3 步骤 2 · profile 模板落盘

1. 首次启动壳，让壳写 `files/dsh-home/profiles/dsh-mobile`（debug 构建可用 `run-as` 查看）：

```powershell
adb shell run-as <PKG> ls -la files/dsh-home/profiles/dsh-mobile
adb shell run-as <PKG> find files/dsh-home/profiles/dsh-mobile -maxdepth 3 -type f -exec ls -l {} \;
# 记录文件清单与关键内容摘要（可另存，不含凭据）：
adb shell run-as <PKG> sh -c "cd files/dsh-home/profiles/dsh-mobile && ls -la" | Tee-Object -FilePath spike/evidence/S-2/profile-template.txt
```

记录点：模板实际由壳生成（07-android-profile-template 已 retired），记录生成器 commit 与落盘文件清单；确认无手工拷贝步骤。release 构建不可 `run-as` 时，由壳提供导出诊断包的入口并注明。

### 3.4 步骤 3 · 前台服务 `:engine` 拉起引擎

1. 清日志，点击/启动壳，触发引擎启动；同时持续抓 logcat 与引擎 stdout/stderr（壳应把引擎输出落文件或 logcat，记录实际采集路径）。

```powershell
adb logcat -c
adb logcat -v threadtime | Tee-Object -FilePath spike/evidence/S-2/logcat-full.txt   # 保持运行，操作结束后 Ctrl+C
adb shell dumpsys activity services <PKG> | Select-String -Pattern ':engine|foreground|isForeground|ServiceRecord'
adb shell pidof '<PKG>:engine'
adb shell ps -A | Select-String -Pattern '<PKG>|node'
```

2. 从壳的控制通道日志/日志输出中取实际监听端口与入口 URL（期望字段见 plan：`android/host/listen {port, protocol, entryUrl}`；spike 壳字段若不同，按实际值记录并在 §6 记偏差）：

```powershell
# 例：从已保存的 logcat 中筛 listen/端口相关行（按实际 tag 调整）
Select-String -Path spike/evidence/S-2/logcat-full.txt -Pattern 'listen|entryUrl|127\.0\.0\.1|port' | Select-Object -First 30
# 可选：确认监听地址；设备无 ss/curl 时不必强求，注明命令不可用
adb shell "ss -ltn 2>/dev/null || cat /proc/net/tcp /proc/net/tcp6 2>/dev/null"
```

记录点：触发到引擎就绪的时间戳、实际端口号（OS 随机分配，不硬编码）、bind 地址必须 `127.0.0.1`（**不是** `0.0.0.0`）、:`engine` 进程 PID、是否前台服务。引擎 stdout/stderr 原文另存 `engine-stdout-stderr.txt`；`listen-port.txt` 只留脱敏后的协商记录。

### 3.5 步骤 4 · 握手：WebView 加载签名入口 URL，真引擎复测 S-1 主链路

1. 壳读取端口 + token 拼入口 URL，WebView 加载 `http://127.0.0.1:<port>/?token=<t>`（日志中 `token=` 打码）。
2. 打开 WebView 调试（壳已 `setWebContentsDebuggingEnabled(true)`），抓 console 与截屏；操作三条主链路（首页、会话列表、发消息）并截屏。

```powershell
# 截屏（先落设备再 pull，避免 PowerShell 重定向破坏二进制）
adb shell screencap -p /sdcard/s2-01-home.png
adb pull /sdcard/s2-01-home.png spike/evidence/S-2/
# WebView console：logcat 常见 tag=chromium 的 CONSOLE 行；或经 chrome://inspect 导出
adb logcat -d -v threadtime | Select-String -Pattern 'chromium|CONSOLE|Uncaught' | Tee-Object -FilePath spike/evidence/S-2/console.txt
adb forward --list   # 如需 devtools 转发再记录；凭据类内容不入档
```

记录点：入口 URL 被接受（带 token 打开 → 收签名 cookie → 重定向）、首页/会话列表/发消息渲染正常、console 无未处理异常、资源无 404；token 明文不入证据。与 S-1 的差异（mock vs 真引擎）写入 §6。**计时口径**：从点击启动到首页首屏可见；用 `screenrecord` 回放数帧或秒表，两者择一并记录工具/方法。

```powershell
adb shell screenrecord --time-limit 30 /sdcard/s2-startup.mp4   # 触发启动前开始，可见首页后 Ctrl+C 结束录制
adb pull /sdcard/s2-startup.mp4 spike/evidence/S-2/
```

### 3.6 步骤 5 · 后台存活 10 分钟

1. 确认前台服务通知存在；按 Home 切后台，记录 T0（含设备时间与主机时间）。
2. 期间不要主动唤醒 App；保持 USB/调试连接，记录屏幕亮灭与是否充电/Doze 状态。
3. T0+10min：核进程、服务、端口/入口 URL 是否仍一致；回前台截屏并确认 WebView 可继续操作。

```powershell
adb shell input keyevent KEYCODE_HOME
# T0 记录（时间、PID、端口）后等待 >=600s，再执行：
adb shell pidof '<PKG>:engine'
adb shell dumpsys activity services <PKG> | Select-String -Pattern ':engine|isForeground'
# 回前台：用壳的 launcher Activity 或最近任务恢复；截屏
adb shell screencap -p /sdcard/s2-after-10min.png
adb pull /sdcard/s2-after-10min.png spike/evidence/S-2/
```

记录点：T0/T+10min 的 PID、端口、进程存活、socketpair 是否仍通（回前台后 WebUI 仍能取状态/发消息即为通；有桥日志则另存）。端口未漂移 = 与步骤 3 记录一致。若被 OEM 杀：如实记录为失败/偏差，并写明电池白名单状态，不把白名单后的结果与前一次混记。

### 3.7 步骤 6 · `kill -9` 引擎与自动恢复

1. 确认引擎 PID（只杀 `:engine` 进程，**不要**用 `am force-stop` 代替——那会连壳一起杀，属另一种场景）；记录 T_kill。
2. 持续抓日志，记录壳检测到断开 → 重启引擎 → 新端口/token → WebView 重新加载 → 会话恢复的时间线；恢复后截屏并检查原会话内容仍在且不重复（幂等）。

```powershell
adb shell ps -A | Select-String -Pattern '<PKG>:engine|<PKG>'
# debug 构建：借 run-as 以同 uid 发信号（<PID> 为 :engine 的 PID）
adb shell run-as <PKG> kill -9 <PID>
# 仅 root/调试模拟器可用：adb shell su 0 kill -9 <PID>
# 随后观察（持续抓日志到 crash-recovery.txt）：
adb logcat -v threadtime | Tee-Object -FilePath spike/evidence/S-2/crash-recovery.txt
adb shell pidof '<PKG>:engine'
```

记录点：T_kill、观察到退出的时间、新 `:engine` PID、重启完成时间、新端口、WebView 重载完成、会话恢复结果（含是否重复消息/丢消息）、是否触发重试上限。若 `run-as kill` 不可用，记录实际替代手段与偏差，不伪造完成。通过标准要求“自动重启并恢复会话（幂等）”，手动点重试不算自动。

## 4. 原始输出

> 原始文件放本目录，保持原样不改写；本节只摘录关键行并给相对链接。**以下全部为待填占位。**

### 4.1 证据文件清单

| 文件（本目录） | 产生步骤 | 内容 | 状态 |
|---|---|---|---|
| `env-raw.txt` | 3.1 | 设备/工具链/安装信息原始输出 | （待填：已产出/不适用） |
| `hello-node.txt` | 3.2 | JNI hello 输出 + 日志 | （待填） |
| `profile-template.txt` | 3.3 | profile 落盘文件清单 | （待填） |
| `engine-stdout-stderr.txt` / `logcat-full.txt` | 3.4 | 引擎启动原始输出 | （待填） |
| `listen-port.txt` | 3.4 | 端口协商记录（token 已打码） | （待填） |
| `01-home.png` / `02-sessions.png` / `03-send.png` | 3.5 | 真引擎主链路截屏 | （待填） |
| `console.txt` | 3.5 | WebView console 导出 | （待填） |
| `s2-startup.mp4` | 3.5 | 启动到首页录屏（计时证据） | （待填） |
| `survival-10min.md` + `s2-after-10min.png` | 3.6 | T0/T+10min 记录、回前台截屏 | （待填） |
| `crash-recovery.md` / `crash-recovery.txt` | 3.7 | 崩溃恢复时间线、日志 | （待填） |

### 4.2 关键摘录（执行后粘贴，标注来源文件与行号/时间）

**步骤 1 hello-node 输出：**

```text
（待填：执行后粘贴关键原始输出）
```

**步骤 3 引擎启动 + 端口协商（脱敏）：**

```text
（待填：启动日志尾部、listen/port 行、失败堆栈如有）
```

**步骤 4 WebView 真引擎主链路 console 关键行：**

```text
（待填：console 摘要；无致命错误也需贴出证明已检查）
```

**步骤 5 存活对照：**

| 时点 | 设备/主机时间 | `:engine` PID | 监听地址:端口 | 进程存活 | 桥/回前台可用 | 备注 |
|---|---|---|---|---|---|---|
| T0（切后台） | （待填） | （待填） | （待填） | 是 | （待填） | （待填：屏幕/充电/白名单） |
| T+10min | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） |

**步骤 6 崩溃恢复时间线：**

| 事件 | 时间戳 | PID | 端口 | 证据 |
|---|---|---|---|---|
| `kill -9` 发出 T_kill | （待填） | （待填） | （待填） | `crash-recovery.txt` |
| 壳检测到引擎断开 | （待填） | — | — | （待填） |
| 新引擎就绪 | （待填） | （待填） | （待填） | （待填） |
| WebView 恢复完成/会话幂等核验 | （待填） | — | — | 截屏（待填） |

## 5. 判定（Go/No-Go 及阈值）

### 5.1 阈值与实测对照（手册口径，不改写阈值）

| # | 验收项 | 阈值 / 判据 | 实测 | 达标？ |
|---|---|---|---|---|
| 1 | hello-node | 目标 ABI（arm64-v8a 首发；x86_64 模拟器可选）通过：hello 输出可见、无原生崩溃 | （待填） | （待填：是/否/未测） |
| 2 | 引擎拉起耗时 | **<10s**，从点击到首页可见；记录计时方法 | （待填） | （待填） |
| 3 | webserver 绑定 | 绑 `127.0.0.1:0`（OS 分配随机端口，仅回环；非 0.0.0.0、非硬编码端口） | （待填：地址/端口/证据） | （待填） |
| 4 | 签名入口握手 + 真引擎主链路 | 壳取到端口+签名 URL；加载后首页/会话列表/发消息渲染正常，无致命 console 错误 | （待填） | （待填） |
| 5 | 后台存活 | 切后台 **10min**：`:engine` 仍在、端口不漂移、socketpair 桥不断 | （待填） | （待填） |
| 6 | 崩溃恢复 | `kill -9` 后壳**自动**重启并恢复会话（幂等：不丢不重） | （待填） | （待填） |

### 5.2 判定规则

- **Go**：上表 1–6 全部实测达标（x86_64 模拟器为可选项，不阻断；arm64-v8a 必测）。
- **No-Go**：任一必测项经排查仍不达标 → 按手册“失败处理”与 `spike/README.md` 结论规则处理（libnode 原生崩溃回 T001；dsh 启动即退查 profile 模板与补丁池），并保存失败证据。
- **部分通过/未完成**：有环境未覆盖或步骤未执行的项，不得判 Go；在 §6 记明缺口与补测条件。

### 5.3 结论

- [ ] **Go**
- [ ] **No-Go**
- [ ] **部分通过 / 未完成（待补测）**

结论摘要（只引用 §4 实测，1–3 句）：（待填）

判定人 / 日期：（待填）

回填清单（完成后勾选）：[ ] 写 `spike/S-2-result.md` · [ ] 更新 `spike/README.md` 状态表 · [ ] 失败项已回 T001/补丁池并登记 · [ ] S-6 体积/内存实测已登记供发布复核（D-3/D-4 已拍板，不重开）。

## 6. 遗留问题

| 编号 | 遗留问题 / 偏差（含未测项） | 影响 | 归属（任务/人） | 关闭条件 | 状态 |
|---|---|---|---|---|---|
| S2-01 | （待填） | （待填） | （待填） | （待填） | 待处理 |

补充记录：
- 与手册/上游的偏差（如补丁状态、测试壳字段与 `android/host/listen` 契约不一致）：（待填）
- 未覆盖设备/ABI/ROM 及原因：（待填）
- 对下游的输入：S-3/S-4/S-5 依赖本项 Go；S-6 体积/内存用于发布验收与 U-1/预算复核（D-3 A 已定，不再等本项二选一）。（执行后更新状态）
