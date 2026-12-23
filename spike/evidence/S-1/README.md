# S-1 · 设备侧 hello-addon dlopen / N-API 解析用例 · Evidence 模板

> **状态：🧾 模板 · 待执行（尚无运行时实测证据，不预填 Go/No-Go）** · 建立 2026-12-22 · 模板维护：文档/QA（docs2）
> 对应手册：[`spike/S-1-frontend-webview.md`](../../S-1-frontend-webview.md)（「设备项 · hello-addon dlopen / N-API 解析用例」节）· 上游输入：[T001 evidence](../T001/README.md) · 关联：[S-2 evidence](../S-2/README.md)
> **范围**：本 README 是 S-1 evidence 目录的模板与索引，本次只补设备侧「hello-addon dlopen / N-API 解析用例」。它只验证 T001 的 arm64 N-API addon 能否在 Android 运行时里加载并被调用，**不替代 S-1 WebView 主链路，也不替代 S-2 的壳内 hello-node 与整引擎启动**。S-1 主链路的截屏、console、UA 等原始证据按手册另行归档到本目录，不写进下方判定表。
> **填写规则**：把 `（待填）` 换成实测值/实际命令；先在 §4 留下原样输出，再写 §5 判定。未执行前不要勾选 Go/No-Go，不要把本模板、T001 的构建机记录或源码预期当成运行时结果。
> **t12 口径（2026-12-23，用户拍板）**：**D-4 已定 APK `minSdk = 31`（Android 12）/`targetSdk = 36`**；引擎 native 的 NDK 目标 API 26 是编译参数，与 APK 安装下限分立、产物不重编。**D-3 已定首发引擎内嵌 APK**。本模板仍是**真机 arm64 运行期**模板；T001-L（t9）链接修复与新产物尚未落仓，主机静态/模拟器 shell 域探针都不等于设备 dlopen 通过，不填入本表判定。下方 t6 记录中「D-4 不出结论」是当时决策前的证据边界，拍板后 D-4 不再等待该矩阵。

## 0. 本目录其他 S-1 实测（与下方 dlopen 模板分开）

- **2026-12-23 · t6 · x86_64 模拟器 WebView 兼容性冒烟**：[`webview-smoke/README.md`](webview-smoke/README.md)。在 `emulator-5554`（Android 15/API 35，WebView **124.0.6367.219**，软件渲染）实采原始 dist 与自构建官方 Host：资源全 200 无 404；CSS `:has()`/嵌套/`@container` 的 `CSS.supports` 与真实渲染对照通过；`wm size/density` 真改 320×568/360×640/412×915 三档，仅错误边界无横向溢出。**主链路未判定（Host 阻塞，非 WebView No-Go）**：裸 dist 缺 Host 注入是预期 boot 错误，自构建 Host 依赖不完整导致 4 个 required 客户端项未激活，产品首屏/会话流程/触控目标未到达；不能据此写 S-1 Go，也不是 WebView/React 不兼容的 No-Go；样本仅一个 WebView 版本，不能写兼容达标/不达标。**D-4 已由用户另行拍板 minSdk 31，不再由 t6/本模板决定；此记录保留当时「D-4 不出结论」的历史边界。** 证据/命令/边界全部见该结论件（已入仓 `1637829`）。下方 hello-addon 模板仍独立待真机执行，本卡未替其填值。
- **2026-12-24 · t57 · 真机 WebView × dsh web UI 视觉证据（CDP 取证）**：[`真机视觉/README.md`](真机视觉/README.md)。在 d25353bb（OnePlus 7T Pro / Android 12 / arm64-native / Enforcing）复跑真机 full closure（`split-arm64-v8a.apk`，sha256 `099893544cd9…`，t53 fixed twin shim 口径）：engine ready 达成，dsh web 起在 `http://127.0.0.1:8788/`；WebView（Chrome/159.0.8154.107，`setWebContentsDebuggingEnabled(true)`）经 `adb forward` + 纯 stdlib CDP 客户端（`真机视觉/cdp.py`）取证：页面 title「连接到此 Host」、正文/输入框均为 dsh web UI 内容，CDP 截图 `01-login-page.png`（135,165 B，1440×3120）非白屏 ⇒ **WebView 在真机渲染 dsh web UI 达成（视觉 Go）**。**设置页/插件面板 NoGo（鉴权门）**：`/#/settings`、`/#/plugins` 均 401 unauthorized——登录页明示验证登录需已登录设备的「设置 → 远程连接」链接或配对码批准，本环境无第二台已登录设备 ⇒ 设置页/插件面板视觉证据本轮无法取得，如实记录不伪造；解除条件（已登录设备或有效令牌）见该结论件。下方 hello-addon 模板独立，本卡未替其填值。
- **2026-12-23 · t16 · CSS 能力双通道探针矩阵 + API 37 三档真实窄屏**：[`webview-matrix/README.md`](webview-matrix/README.md)。可复用 `css-probe.js` / `matrix-cdp.mjs` / `layout-metrics.mjs`；强调 `CSS.supports` 必须单参数、用注入 `@supports` 对照并带控制，列出两参数假阴性及 `at-rule(@property/@layer)` 误判反例。实测 WebView **124.0.6367.219** 与 **149.0.7827.5** 两样本：均 17/17 自洽、控制通过；`round()`/`text-autospace` 仅 124 缺失，其余被测项两端工作，含 `@property`/`@layer` 行为证据。API 37 真实 `wm size/density` 320×568、360×640、412×915 @160dpi 仅探针页无横向溢出/顶层重叠，随后两端恢复 1080×2400/420dpi。**仍只 2 个模拟器样本，API 31–34/36 与真机 OEM WebView 未采，不能定最低内核/D-4 下限，也不替代真实 Host 产品首屏；S-1 主链路仍按 t6 未判定。** 下方 hello-addon 模板独立待真机，本卡未填。

## 1. 目的

回答：**T001 产出的 arm64-v8a `libnode.so` 与同源头交叉编译的 `hello-addon.so`，能否在 Android arm64 运行时中成功 dlopen，运行期 N-API 符号全部解析，并实际调用导出函数 `hello()` / `version()`？**

- **为什么单列设备用例**：T001 在 Windows 构建机无法执行 Android arm64 ELF（无设备、无模拟器）。T001 evidence 只到「arm64 addon 编译 + N-API 符号在 `libnode.so` 导出表逐一对齐」的**静态/链接期**证据，不等于运行期通过；真机 dlopen 归 S-1/S-2 设备项。在设备接入前本用例保持**未执行**，不写成已跑通。
- **探针现有行为（源码事实，不是实测）**：[`engine/tools/hello-addon/hello-addon.c`](../../../engine/tools/hello-addon/hello-addon.c) 是 N-API 模块，注册符号 `napi_register_module_v1`，导出：
  - `hello()`：返回字符串 `"world"`；
  - `version()`：调用 N-API 版本查询后返回 `"napi <major>"`（实际主版本号必须填实测值，模板不预设）。
- 本用例要补的正是「编译并链接对齐」之后缺失的那一段：**运行期加载、符号解析、函数真正执行**。

| 记录元信息 | 值 |
|---|---|
| 执行人 | （待填） |
| 执行日期（起止，ISO 8601 含时区） | （待填） |
| 仓库基线 | repo commit `（待填）`；运行时载体/测试壳位置与 commit `（待填）` |
| T001 产物批次（T001 evidence 引用/commit） | （待填） |
| 本用例最终结论 | （待填：Go / No-Go / 未执行待补测） |

## 2. 环境（设备 / NDK / 引擎版本）

### 2.1 运行环境要求与就绪核验

| 项 | 要求 | 实测 / 证据 |
|---|---|---|
| 被测运行时 | **Android arm64-v8a 真机（首选）或 arm64-v8a 系统镜像的模拟器**；`ro.product.cpu.abilist` 必须含 `arm64-v8a`。x86_64 模拟器不算 arm64-v8a 结论 | （待填） |
| Android 版本 | **产品支持基线 Android 12–16（APK API 31–36，D-4 已拍板）**，真机优先；`API ≥ 26` 只是 libnode 以 `aarch64-linux-android26` 编译的 NDK 目标，不是 APK 可安装下限。x86_64 模拟器不算本用例 arm64 结论；实际版本/API 原样记录 | （待填） |
| 设备连接 | `adb devices -l` 能看到 `device`（非 `unauthorized`/`offline`）；USB 调试或无线调试方式记录在案 | （待填） |
| 执行位置 | `/data/local/tmp/` 可写且 `adb shell` 可执行推入的 arm64 文件；若 OEM/策略限制，改用调试壳 harness（见 §3.5）并如实记偏差 | （待填） |
| T001 / T001-L 产物 | `libnode.so`（arm64-v8a，T001）+ 与其同源且正确链接 libnode 的 `hello-addon.so`（T001-L）+ 能加载它的 arm64 Node 运行时载体就位。**状态（2026-12-23）**：T001 构建机产物已出，但缺 `liblog.so`、旧 hello-addon 未链 libnode，不可直接作为通过输入；T001-L（t9）修复与新哈希产物**尚未落仓**。arm64 真机 dlopen/运行期待 R4；本行只登记就位情况，不预填通过 | （待填：产物/载体是否就位、修复版证据；设备运行结果） |
| 构建机静态证据（对照基线） | T001 的 `hello-addon` 编译成功且 `llvm-nm` 对齐清单可读；只作基线，**不填入 §5 运行判定** | （待填：T001 evidence 路径/摘要） |

### 2.2 被测设备

| 字段 | 实测值 |
|---|---|
| 设备型号 / 代号 | （待填） |
| 设备类型（真机 / 模拟器；模拟器写镜像 ABI 与宿主） | （待填；必须为 arm64-v8a 运行时） |
| Android 版本 / API level / 安全补丁 | （待填） |
| ROM / 构建号（原生 AOSP 则注明） | （待填） |
| ABI（`ro.product.cpu.abi` / `ro.product.cpu.abilist`） | （待填；须含 `arm64-v8a`） |
| SoC / 内存 / 可用存储 | （待填） |
| 是否 root / 是否可执行 `/data/local/tmp` | （待填） |
| adb 版本与连接方式 | （待填；当前构建环境记录为 platform-tools 1.0.41） |

### 2.3 产物与工具链版本

| 字段 | 实测值 |
|---|---|
| T001 Node 版本 / 源码 pin | `v24.22.3`；源码 commit `（待填）` |
| T001 libnode.so：路径 / 字节数 / sha256 / ELF ABI | 路径 `（待填）`；大小 `（待填）`；sha256 `（待填）`；架构 `（待填）` |
| NDK（实际编译 libnode 与 addon 的版本，`source.properties`） | （待填；环境当前为 r30，以 T001 记录为准，须同源） |
| hello-addon.so：路径 / 字节数 / sha256 / 编译 API | 路径 `（待填；build-addon.ps1 默认输出 engine/tools/hello-addon/hello-addon.so，最终以 T001 交付为准）`；大小 `（待填）`；sha256 `（待填）`；API `（待填）` |
| 设备侧 Node 运行时载体 | （待填：T001 交付的 arm64 `node` 可执行文件/包装脚本路径与版本输出；若使用调试壳 harness，写 APK 路径、applicationId、commit） |
| 对照：T001 静态导入清单 | `hello-addon.undefined.txt`（导入的 N-API 符号逐条列表）+ `napi-symbol-resolution.txt`（构建机对齐结果）；存放于 T001 evidence，路径 `（待填）` |

## 3. 执行命令

> 统一约定：以下以 Windows PowerShell 为例，产物本机路径用变量占位；`<...>`/`（待填）` 均须替换为实际值。实际执行的每条命令、真实路径与偏差都记入 §4。若使用 bash/zsh，把 `Tee-Object -FilePath` 换成 `tee` 即可。
> **前置未满足（无 arm64 设备/模拟器，或 T001 最终产物未交付）时不要执行/不要预填结果；记录为未执行待补测。**

### 3.1 设备基线取证

```powershell
adb devices -l
adb shell getprop ro.product.model
adb shell getprop ro.product.cpu.abi
adb shell getprop ro.product.cpu.abilist
adb shell getprop ro.build.version.release
adb shell getprop ro.build.version.sdk
adb shell uname -m
adb version
```

记录点：输出存 `spike/evidence/S-1/hello-addon-env.txt`；确认 `devices` 为 `device`、ABI 列表含 `arm64-v8a`。不满足时停止，写 §6「未执行：环境不满足」。

### 3.2 推入 libnode.so、hello-addon.so 与运行时载体

```powershell
$ADDON = "（待填：T001 交付的 hello-addon.so 本机路径）"
$LIB   = "（待填：T001 交付的 arm64-v8a libnode.so 本机路径）"
$NODE  = "（待填：T001 交付的 arm64 Node 可执行文件/包装脚本本机路径）"
$DIR   = "/data/local/tmp/dsh-s1-hello"

adb shell mkdir -p $DIR
adb push $ADDON "$DIR/hello-addon.so"
adb push $LIB   "$DIR/libnode.so"
adb push $NODE  "$DIR/node"
adb shell chmod 755 "$DIR/node"
# Node 的 addon 扩展名是 .node；在设备上用副本别名加载，原推入件仍是 hello-addon.so
adb shell cp "$DIR/hello-addon.so" "$DIR/hello-addon.node"
adb shell "cd $DIR && ls -l && sha256sum *" | Tee-Object -FilePath spike/evidence/S-1/hello-addon-push.txt
```

记录点：核对设备侧 `ls -l`/`sha256sum` 与 §2.3 的本机 sha256 一致。若 `$NODE` 是包装脚本或依赖同目录 companion 文件，按 T001 实际交付把同套文件一并推入并在此原样记录；若 T001 未交可执行的 Node 运行时，改用 §3.5，不跳过运行时验证。

### 3.3 在 arm64 运行时加载 hello-addon 并调用导出

```powershell
adb logcat -c
# 运行时基线（只记录，不预设值）
adb shell "cd $DIR && LD_LIBRARY_PATH=. ./node -p `"process.versions.napi`"" 2>&1 | Tee-Object -FilePath spike/evidence/S-1/hello-addon-runtime-napi.txt
# dlopen + N-API 注册 + 实际调用探针导出
adb shell "cd $DIR && LD_LIBRARY_PATH=. ./node -e `"const a=require('./hello-addon.node'); console.log('LOADED hello-addon.node'); console.log('hello=' + a.hello()); console.log('version=' + a.version());`"" 2>&1 | Tee-Object -FilePath spike/evidence/S-1/hello-addon-runtime.log
"exit=$LASTEXITCODE"
```

记录点：
- `require('./hello-addon.node')` 走 Node 的 `process.dlopen`，会实际 dlopen 该 ELF、处理后由 `napi_register_module_v1` 注册、再调用导出的 `hello()` 与 `version()`；保存**原样** stdout/stderr 与退出码，不只是写“成功”。
- 真实运行时载体若不是可直接执行的 `node`（例如包装脚本、调试壳内触发），保留等价语义：加载 `libnode.so` → 让 Node 运行时 dlopen `hello-addon` → 调用 `hello()` / `version()`；实际命令、应用包名与偏差全部写入 §4。
- 若失败，不要清理现场；继续 §3.4 采集错误与 tombstone。

### 3.4 采集 logcat / 崩溃证据（成功也留档，失败必采）

```powershell
adb logcat -d -v threadtime | Select-String -Pattern 'hello-addon|libnode|dlopen|UnsatisfiedLink|ERR_DLOPEN|cannot locate symbol|undefined symbol|Fatal signal|SIGSEGV|SIGILL|SIGABRT' | Tee-Object -FilePath spike/evidence/S-1/hello-addon-logcat.txt
# 仅发生运行时崩溃时尝试；无权限/取不到时如实记入 §4，不要伪造
adb shell ls -lt /data/tombstones 2>$null
```

记录点：`dlopen failed` / `ERR_DLOPEN_FAILED` / `cannot locate symbol` / `undefined symbol` 的具体符号名与报错文本是定位根因的关键，原样保存；必要时另把设备上的 tombstone 拉回 `spike/evidence/S-1/`（若设备/权限允许）。

### 3.5 备用运行方式：调试壳 harness（仅当直接运行时载体不可用）

若 T001 最终只交 `libnode.so`+headers 而无设备可执行的 Node 运行时，或设备禁止从 `/data/local/tmp` 执行：改用已内嵌 `libnode.so` 并能在 Android 上运行 Node 的调试壳 harness，由壳在自身允许的加载路径内 dlopen `hello-addon` 并调用 `hello()` / `version()`。把 APK 路径/commit、安装命令、addon 放置方式、触发方式、完整 stdout/stderr 与 logcat 记入 §4。**未实际跑通前保持未完成；构建机静态检查或仅 `System.loadLibrary("node")` 不能代替本用例。**

## 4. 原始输出

### 4.1 归档文件清单（本目录）

| 文件 | 内容 | 状态 |
|---|---|---|
| `hello-addon-env.txt` | §3.1 设备/ABI/Android/adb 原始输出 | （待填：已归档/未执行） |
| `hello-addon-push.txt` | 推入清单、设备侧文件大小与 sha256 | （待填） |
| `hello-addon-runtime-napi.txt` | 运行时 `process.versions.napi` 基线原始输出 | （待填） |
| `hello-addon-runtime.log` | 加载 addon 与调用 `hello()` / `version()` 的完整 stdout/stderr、退出码 | （待填） |
| `hello-addon-logcat.txt` | 采样窗口内 logcat 过滤输出（失败时含 dlopen/符号错误原文） | （待填） |
| `tombstone-*`（仅崩溃时） | 原生崩溃现场（若可取得） | （待填：不适用/未取得/已归档） |
| `（待填：其他，如 harness 截屏/录屏）` | | （待填） |

> T001 的 `hello-addon.undefined.txt`、`napi-symbol-resolution.txt`、编译日志属于**构建机静态证据**，留在 T001 evidence；此处只引用其路径作对照基线，不复制成运行时输出。

### 4.2 原样输出摘录（实测后填写）

设备与 ABI（来自 `hello-addon-env.txt`）：

```text
（待填：粘贴 adb devices -l / ro.product.cpu.abilist / ro.build.version.* 的原始行）
```

推入与校验（来自 `hello-addon-push.txt`）：

```text
（待填：粘贴设备侧 ls -l 与 sha256sum 原始行）
```

运行时基线与 addon 调用（来自 `hello-addon-runtime-napi.txt` / `hello-addon-runtime.log`）：

```text
（待填：粘贴完整原始 stdout/stderr 与 exit code；失败时保留报错原文）
```

失败现场（仅失败时；来自 `hello-addon-logcat.txt` / tombstone）：

```text
（待填：dlopen/符号解析/崩溃的原始日志行；成功则写“不适用”）
```

## 5. 判定（Go/No-Go 及阈值）

### 5.1 判定表（执行后回填）

| 编号 | 必测项 | 通过判据 | 实测值 / 原始证据引用 | 结果 |
|---|---|---|---|---|
| H1 | 设备与运行时合法 | arm64-v8a 真机或 arm64-v8a 模拟器；`abilist` 含 `arm64-v8a`；设备/Android API 与 T001 产物信息已记录 | （待填） | （待填：是/否/未测） |
| H2 | libnode 运行时启动 | T001 的 arm64 Node 运行时在设备上随同版 `libnode.so` 正常启动并输出运行时 N-API 版本（仅记录实测值） | （待填） | （待填） |
| H3 | **dlopen 成功** | `require('./hello-addon.node')` / `process.dlopen` 成功返回模块并输出 `LOADED hello-addon.node`；无 `ERR_DLOPEN_FAILED`、`dlopen failed`、`UnsatisfiedLinkError`、库找不到或 ELF/ABI 不匹配错误 | （待填） | （待填） |
| H4 | **N-API 符号运行期解析** | 加载/调用期间无 `cannot locate symbol` / `undefined symbol`；T001 `hello-addon.undefined.txt` 列出的每个导入 N-API 符号都在运行期解析成功（由同版 `libnode.so` 提供）；`version()` 内的 N-API 版本查询函数（`napi_get_version` / `napi_get_napi_version` 等，按实际导入清单）调用成功、不报未解析符号 | （待填：导入符号数、运行期解析证据） | （待填） |
| H5 | 探针函数实际调用 | `hello()` 返回 `world`；`version()` 返回 `napi <major>`，`<major>` 为实际观测到的 N-API 主版本号；原始输出可见 | hello=`（待填）`；version=`（待填）` | （待填） |
| H6 | 无原生崩溃 | 运行时退出码 0；无 `SIGSEGV`/`SIGILL`/`SIGABRT`/`Fatal signal`、无新增相关 tombstone | exit=`（待填）`；logcat/tombstone=`（待填）` | （待填） |

### 5.2 阈值与版本记录（留空待实测）

本用例是运行期二元门禁，**不预设数值/版本阈值**；以下仅记录实测原始值，交负责人评估，模板不预填、不擅自放宽：

| 项 | 预设阈值 | 实测值 |
|---|---|---|
| `napi_get_version` / N-API 主版本（由 `version()` 报告） | （留空待实测） | （待填） |
| 运行时 `process.versions.napi` 基线 | （留空待实测） | （待填） |
| 设备 Android API level | （留空待实测；环境要求见 §2.1） | （待填） |
| 运行时启动/加载耗时（可选记录） | （留空待实测） | （待填） |
| `libnode.so` / `hello-addon.so` 字节数与 sha256 | （记录原始值，不设阈值） | （待填） |

### 5.3 判定规则

- **Go（仅本用例）**：H1–H6 全部有实测原始证据且通过——dlopen 成功、所有导入的 N-API 符号在运行期解析成功、`hello()`/`version()` 实际返回符合预期、退出码 0 且无崩溃。只说明设备运行时能加载并调用 hello-addon，**不自动把 S-1 主链路或 S-2 判 Go**。
- **No-Go**：dlopen 失败、任一 N-API 符号运行期未解析、调用报错/返回不符、或发生原生崩溃——**任一失败即本用例 No-Go**。保存 stderr/logcat/tombstone 与设备/产物哈希，不放行 S-2 后续引擎联调，回 T001 排查（ABI/API、符号可见性、链接/加载方式、libnode 是否完整），修正后重新走本表全量验证。
- **未执行 / 待补测**：无 arm64 设备或模拟器、T001 最终产物未就位、或只做了构建机静态检查——不得判 Go；在 §6 记缺口与补测条件。

结论勾选（实测后）：[ ] **Go**（仅本用例） · [ ] **No-Go** · [ ] **未执行 / 待补测**

结论摘要（只引用 §4 实测，1–3 句）：（待填）

判定人 / 日期：（待填）

回填清单（完成后勾选）：[ ] 同步 `spike/README.md` 状态表与 S-2 evidence 前置核验 · [ ] No-Go 时已归档原始日志并回 T001 · [ ] 若 Go，仅记录为设备运行时最小前置通过，S-1 WebView 主链路/S-2 结论仍分别实测。

## 6. 遗留问题

> 当前已知前置缺口（截至 2026-12-22，**不是实测结论**）：真机/模拟器尚未接入；T001 看板状态为 🚧 进行中（Release 编译已到 v8 阶段），最终产物尚未交付；T001 构建机侧证据不覆盖 dlopen/运行期调用。故本模板保持待执行。

| 编号 | 遗留问题 / 偏差 / 未测项 | 影响 | 归属（任务/人） | 关闭条件 | 状态 |
|---|---|---|---|---|---|
| S1-HELLO-01 | 无 arm64 真机/模拟器接入，运行时用例未执行 | 缺运行期 Go/No-Go；T001 静态对齐不能替代 | 设备线 / 负责人 | 接入 arm64 设备或模拟器并按本模板实测 | 待处理（未执行） |
| S1-HELLO-02 | （待填：T001 最终产物交付路径/批次或运行时载体偏差；或执行后遗留） | （待填） | （待填） | （待填） | （待填） |

补充记录：
- 实际运行时载体与命令偏差（直接 Node CLI / 包装脚本 / 调试壳 harness）：（待填）
- 未覆盖的设备/Android 版本/ABI 及原因：（待填）
- 对下游的输入：本用例是设备运行时最小前置；Go 不替代 S-1 WebView 或 S-2 整引擎判定，S-2 仍需按自身模板完成 hello-node、启动、握手、存活、崩溃恢复。
