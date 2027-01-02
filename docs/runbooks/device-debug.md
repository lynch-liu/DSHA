# 真机接入即用 RUNBOOK（S-2 / S-3 / S-5 设备侧清单）

> **实现态前置说明（2026-12-27，t88，lead）**：本文件正文仍是 t7 的 S-2/S-3/S-5 研究模板与空登记表，**不是当前 dev APK 的安装/冒烟手册**。当前可运行工程、t88 真机已验收范围（官方登录、九插件出厂预装、billion-context、市场内安装）和已知限制见 [`android/README.md`](../android/README.md)、[`ARCHITECTURE.md`](ARCHITECTURE.md) §7、[`PRD-DSH-WebUI-Android.md`](PRD-DSH-WebUI-Android.md) §0.1。下方「无壳 APK / 无设备执行」等句子是历史状态，不代表 t88；保活、OTA、Shizuku、全机型矩阵等仍未验收，不能因已有 dev APK 就填成本模板的 Go。复跑操作只针对仓库构建目录与设备应用私有/测试路径，禁止对宿主 `C:\Users\ishan\.dsh` 或用户主目录做脚本写入。

> **文档状态：🧾 未执行模板 · 待 arm64 真机接入**（t7，docs3，2026-12-23，Asia/Shanghai）
> **用户拍板追记（2026-12-23，2026-12-27 D-11 更新）**：**minSdk = Android 14（API 34）**（D-11 取代 D-4 的安卓12/31；用户原话：「安卓版本最低我想支持到安卓12，引擎我想包括在apk里。」为 12-23 历史拍板，12-27 用户再拍板「最低支持还是改成安卓14，这样都支持后台屏」）；**D-3 = 引擎内嵌 APK**。本文件已按拍板更新接入门槛（§1 A4）、WebView 数据用途与 §5：minSdk 不再「待 S-1 数据」，按 **≥34** 执行；D-3 内嵌不改变任何设备侧运行判据，也不等于设备运行证据。全仓其他文档的同步以各自修订为准。
> **适用**：第一台可接 adb 的 **arm64-v8a 安卓真机**。本文件只给接手顺序、可直接复制的命令、判据出处与**空的结果登记表**；**没有在真机上执行过任何一步，不预填任何 Go/No-Go，也不填任何未实测数值**。
> **不是新手册**：执行口径仍以 `spike/S-2-bionic-engine.md`、`spike/S-3-host-disable-list.md`、`spike/evidence/S-1/README.md`、`spike/evidence/S-5/README.md` 为准，原始证据仍归档到 `spike/evidence/<S>/`。本文件只把设备侧动作按接手顺序串起来；三处口径偏差（`/api/hello`、运行时载体、S-5 保活）见 §2.0、§2.1、§4.0，均已如实标出，不另造用例。
> **命令校验范围**：构建机 `C:\LOCAL\DSHA\repo` + `adb 1.0.41 (platform-tools 37.0.3)`；只读查询命令（`getprop` / `getenforce` / `dumpsys webviewupdate` / `dumpsys deviceidle` / `dumpsys activity processes` / `ps` / `pidof` / `netstat` / `sha256sum` 等）在现有 **x86_64 模拟器 emulator-5554（Android 15/API35）** 上核过语法与可用性；`nc -l -p 40123` 临时占用端口后已清理。校验回显只证明命令可用，**不是 arm64 真机结果，不得抄进结果登记表**。`adb push` 未在本卡实际推入设备（形式取自 `adb --help` 与 S-1 模板 §3.2），首次执行以真实回显为准。`run-as` 读取 fd 仅对 debuggable 构建可能可用，未在带壳设备上验证，已标「候选」。

## 0. 接手顺序（写死）

```text
设备到手
  └─ §1 接入自检（只读；全项有回显并登记）
        ├─ 任一项不满足硬门槛 → 停止，登记原因；不得进入 S-2、不得判任何 Go
        └─ 通过 → §2 S-2
              ├─ §2.1 先确认交付物与运行入口是否齐（当前缺运行时载体/壳，见下表）
              ├─ §2.2 推入 libnode.so + hello-addon.so 并核对 sha256（可先做，只证明文件到位）
              ├─ §2.3 最小探针：S-1 evidence H1–H6（可选前置；不替代 S-2）
              └─ §2.4 官方 S-2 步骤 1 → 2 → 3 → 4 → 5 → 6，按 S-2 手册判定
                    ├─ 非 Go → 停止；原生/加载问题回 T001，引擎问题回 S-2 负责人；不进入 S-3
                    └─ Go → §3 S-3（官方步骤 1–4 + 本波追加的设备侧补测项）
                          └─ §4 S-5 保活/省电白名单（壳的 :engine 前台服务与「引擎常驻」开关可用后，逐厂执行）
```

**到机后当下能做什么（不粉饰前置缺口）**

| 环节 | 设备到机即可执行？ | 前置缺口（截至本文件定稿） |
|---|---|---|
| §1 接入自检 | ✅ 可以（只读） | 只缺真机本身（R4）；adb 主机工具已在位 |
| §2.2 推入两件 .so + 哈希核对 | ✅ 可以 | 无（仅文件到位证据，不等于加载/运行） |
| §2.3 H1–H6 / §2.4 S-2 步骤 1（hello-node） | ❌ 还不能 | **缺可执行的 arm64 Node 运行时载体或调试壳 harness**：`engine/prebuilts/arm64-v8a/` 只有 `libnode.so`/TOC/headers；`android/` 只有占位 `README.md`，无 APK。两件 `.so` 不能靠 `adb shell` 直接执行 |
| §2.4 S-2 步骤 2–6 | ❌ 还不能 | **缺壳**：`System.loadLibrary`/JNI `node_start`、`:engine` 前台服务、签名 URL 注入、生命周期/恢复均未实现；S-2-EMU 所需 x86_64 第二 ABI（t2）截至本快照也尚未落仓 |
| §3 S-3（含追加补测项） | ❌ 还不能 | 手册前置 **S-2 判 Go**；且需壳/被禁用插件运行期入口、logcat 采集对象 |
| §4 S-5 保活白名单 | ❌ 还不能 | 需壳的 `:engine` 前台服务、通知、`引擎常驻（后台保活）` 可操作，以及对应厂商真机；官方权限深链模板另需权限页实现 |

> 结论：**RUNBOOK 现已备好，但设备到机后只能立即完成接入自检与推入校验；整引擎路径仍须等运行时载体/壳（或先由 t2/T001-X64 + 模拟器路线给出 x86_64 运行入口）。** 这不改变 R4，也不是本文件的判定，只是前置清单。

**变量约定（每个 PowerShell 窗口先设一次）**

```powershell
$adb    = "C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe"
$Repo   = "C:\LOCAL\DSHA\repo"
$Serial = "<从 adb devices -l 第一列原样抄入>"
$PKG    = "<壳 applicationId；壳实现后填，不预设>"
$Out    = "$Repo\spike\evidence\S-2"   # 按阶段可改 S-3 / S-5；原始日志写到对应官方 evidence 目录
```

- 所有 adb 调用都带 `-s $Serial`，避免多设备/模拟器混用。
- 原始输出优先落文件（`Tee-Object -FilePath`）或粘贴进对应 evidence 的「原始输出」节；下表只填摘要并写原始文件路径/行号。占位符 `<...>` 未替换前不是可执行命令。

---

## 1. 接入自检（只读）

### 1.1 主机 adb 与设备状态

```powershell
& $adb version
& $adb devices -l
& $adb -s $Serial get-state
```

| 编号 | 检查项 | 合格判据（看到什么算合格） |
|---|---|---|
| A1 | 主机 adb | 命令正常回显 Android Debug Bridge 版本；`adb devices`/`get-state` 可用（本机已验证 `adb 1.0.41`、platform-tools 37.0.3） |
| A2 | 设备可见 | `adb devices -l` 中目标序列号状态为 **`device`**（不是 `unauthorized`/`offline`/`no permissions`）；`get-state` 回显 `device`。`unauthorized` 先在手机解锁并勾选「始终允许这台计算机」；`offline` 先重插/重启 adb 服务，不得继续后续步骤 |

### 1.2 ABI / 架构（防「模拟器 abilist 含 arm64-v8a」误判）

```powershell
& $adb -s $Serial shell getprop ro.product.cpu.abi
& $adb -s $Serial shell getprop ro.product.cpu.abilist
& $adb -s $Serial shell uname -m
& $adb -s $Serial shell getprop ro.kernel.qemu
& $adb -s $Serial shell getprop ro.boot.qemu
```

| 编号 | 检查项 | 合格判据（看到什么算合格） |
|---|---|---|
| A3 | 真 arm64 运行环境 | **三条同时满足**：`ro.product.cpu.abi` = **`arm64-v8a`**；`ro.product.cpu.abilist` 按逗号拆分后含 **`arm64-v8a`**；`uname -m` = **`aarch64`**。且为真机口径：`ro.kernel.qemu` / `ro.boot.qemu` **不应为 `1`**（实际值照记）。⚠️ 已知陷阱：本机 x86_64 模拟器 `abilist` 也回显 `x86_64,arm64-v8a`（ARM 翻译名单，未验证），但 `ro.product.cpu.abi=x86_64`、`uname -m=x86_64`、`ro.kernel.qemu=1`——**只看到 abilist 含 arm64-v8a 不算合格**；x86_64 模拟器不得填本表「合格」 |

### 1.3 Android API 与厂商/ROM

```powershell
& $adb -s $Serial shell getprop ro.build.version.sdk
& $adb -s $Serial shell getprop ro.build.version.release
& $adb -s $Serial shell getprop ro.build.version.security_patch
& $adb -s $Serial shell getprop ro.product.manufacturer
& $adb -s $Serial shell getprop ro.product.brand
& $adb -s $Serial shell getprop ro.product.model
& $adb -s $Serial shell getprop ro.product.device
& $adb -s $Serial shell getprop ro.product.name
& $adb -s $Serial shell getprop ro.build.display.id
& $adb -s $Serial shell getprop ro.build.version.incremental
# 厂商 ROM 候选属性：有值仅作辅助证据；空值不代表不是该厂商，以「设置 → 关于手机/我的设备」页面为准
& $adb -s $Serial shell getprop ro.miui.ui.version.name
& $adb -s $Serial shell getprop ro.miui.ui.version.code
& $adb -s $Serial shell getprop ro.build.version.emui
& $adb -s $Serial shell getprop ro.build.version.oplusrom
& $adb -s $Serial shell getprop ro.build.version.opporom
& $adb -s $Serial shell getprop ro.vivo.os.version
& $adb -s $Serial shell getprop ro.vivo.os.name
& $adb -s $Serial shell getprop ro.build.version.oneui
& $adb -s $Serial shell getprop ro.build.version.sem
& $adb -s $Serial shell getprop ro.product.first_api_level
```

| 编号 | 检查项 | 合格判据（看到什么算合格） |
|---|---|---|
| A4 | API level | `ro.build.version.sdk` 为纯数字且 **≥ 34**（**用户 2026-12-27 拍板（D-11）：minSdk = Android 14 = API 34**，取代 12-23 的 31）。另记 `release`、`security_patch` 原值。API 34–36（Android 14–16）为当前目标矩阵区间；低于 34 不合格，不得作为 D-11 兼容样本计入。API >36（如 Android 17/API 37）原值另记、是否纳入矩阵由负责人确认，不预设通过。⚠️ 两个不同参数：T001 产物的 **NDK 目标 API 26** 是编译参数，**APK minSdk 34** 是应用安装门槛；API 26 编出的 `libnode.so` 在 API 34+ 向前兼容，**minSdk 抬高不需要重编 libnode，T001/T001-X64 产物与哈希基线不作废** |
| A5 | 厂商 / ROM / 机型 | 原样记录 `manufacturer`、`brand`、`model`、`device`、`name`、`build.display.id`、`incremental` 与「设置 → 关于手机」上的 ROM 名/版本（截图或文字）。用于 §4 路由到 小米 / 华为 / OPPO / vivo / 三星 五行；五者之外（Pixel、荣耀 MagicOS 等）记「其他」，不硬套别厂开关，S-5 覆盖缺档如实登记 |

### 1.4 SELinux 与 WebView

```powershell
& $adb -s $Serial shell getenforce
& $adb -s $Serial shell dumpsys webviewupdate
```

| 编号 | 检查项 | 合格判据（看到什么算合格） |
|---|---|---|
| A6 | SELinux | `getenforce` 回显合法状态并原样记录。零售默认应为 **`Enforcing`**；若为 `Permissive`/`Disabled`，标注「非零售默认 SELinux 状态」，后续结论只代表该设备状态 |
| A7 | WebView | `dumpsys webviewupdate` 原样保存。应能看到 `Current WebView package (name, version): (<包名>, <版本>)`，且安装/启用状态为真（本机校验环境回显含 `Any WebView package installed: true` 与该包 `installed/enabled for all users`）。**记录包名 + versionName 原值**（例：版本形如 `124.0.6367.219`；本机模拟器回显仅作格式示例，不填入结果）。版本是否达到 PRD L544 的 WebView 内核 ≥120 目标，按 PRD 原文记「达/未达/待确认」；低版本按 PRD 走降级口径，不能据此改写已拍板的 minSdk 或自定门槛。原始输出喂 WebView/Chromium 兼容矩阵与降级策略（minSdk 已由用户 D-11 定为 API 34，不再由版本数据决定） |

> **兼容核对提示（t16，仅方法不改变 A7 判据）**：要确认某个 CSS 特性时用 `CSS.supports('<一个完整条件>')`，并与注入 `@supports <同一条件>` 的计算样式结果对照、带正负控制；`CSS.supports('selector(:has(*))', '*')` 两参数写法是错误重载（124/149 均返回 false 的假阴性），`at-rule(@property)` 在 124 也假阴性；`@property`/`@layer` 应查规则解析与行为。工具、矩阵与边界见 [`spike/evidence/S-1/webview-matrix/README.md`](../spike/evidence/S-1/webview-matrix/README.md)；当前仅两个模拟器样本，不能由 API level 推 WebView 内核或写兼容达标。

### 1.5 推入前的设备可写性与空间（只读探测）

```powershell
& $adb -s $Serial shell "test -w /data/local/tmp && echo writable || echo NOT_WRITABLE"
& $adb -s $Serial shell df -h /data/local/tmp
& $adb -s $Serial shell "which sha256sum; which pidof; which ps; which nc; which netstat"
```

| 编号 | 检查项 | 合格判据（看到什么算合格） |
|---|---|---|
| A8 | 推入/取证前提 | `/data/local/tmp` 回显 `writable`；`df -h` 记录可用空间原值（需能容纳 §2.2 待推文件总字节，按实际文件大小核对，不自设数值门槛）；记录 `sha256sum`/`pidof`/`ps` 是否存在。`nc`/`netstat` 是 §3 端口占用补测的工具前提，缺失时如实记「工具不可用、该项待补」，不得伪造回显或以其他未验证工具冒充 |

> 若 OEM 禁止从 `/data/local/tmp` 执行，如实记偏差；S-1 模板 §3.5 的调试壳 harness 是备用运行方式，需另记 APK/commit/触发方式；本清单不假设该路径一定可执行。

### 1.6 结果登记 · 接入自检（空）

| 编号 | 检查项 | 实测值（原始回显） | 原始输出文件 / 证据位置 | 合格？（是 / 否 / 不适用） | 备注（偏差/异常） |
|---|---|---|---|---|---|
| A1 | 主机 adb 版本 |  |  |  |  |
| A2 | `adb devices -l` 状态 / serial |  |  |  |  |
| A3 | `ro.product.cpu.abi` |  |  |  |  |
| A3 | `ro.product.cpu.abilist` |  |  |  |  |
| A3 | `uname -m`；`ro.kernel.qemu` / `ro.boot.qemu` |  |  |  |  |
| A4 | `ro.build.version.sdk` / `release` / `security_patch` |  |  |  |  |
| A5 | manufacturer / brand / model / device |  |  |  |  |
| A5 | ROM 名与版本 / build.display.id / incremental（含关于手机截图路径） |  |  |  |  |
| A6 | `getenforce` |  |  |  |  |
| A7 | WebView Current package / version；installed/enabled |  |  |  |  |
| A8 | `/data/local/tmp` 可写；可用空间；取证工具在位 |  |  |  |  |

| 接入自检结论（空位，实测后勾） | 记录 |
|---|---|
| [ ] 全部硬门槛合格，可进入 §2 ｜ [ ] 不合格，停止（原因：待填） | 判定人 / 日期 / 证据文件：待填 |

---

## 2. S-2 · bionic 起引擎（设备侧最小运行期优先）

### 2.0 口径校正与出处

- **`/api/hello` 在仓内不存在**：本卡对 `repo/` 全仓文本检索（含 `spike/`、`engine/`、`js/`、`docs/`）没有名为 `/api/hello` 的 HTTP 路由、探针或用例编号；`engine/tools/hello-addon/hello-addon.c` 是 N-API 探针（导出 `hello()` 返回 `"world"`、`version()` 返回 `napi <major>`），不是 HTTP 服务。
- 官方 `spike/S-2-bionic-engine.md`（40 行）只有 **步骤 1–6**（L16–24）与通过标准（L28–31），**没有 `/api/hello` 这一用例，也没有 S2-xx 形式的用例编号**；S-2 evidence 中的 `S2-01` 是遗留问题编号格式，不是测试用例号。
- 因此本清单把「引擎侧最小运行验证」映射到 **S-2 手册步骤 1（hello-node）**；设备侧 addon 最小探针使用 **`spike/evidence/S-1/README.md` 的 H1–H6**（那是 S-1 evidence 的设备项模板，不是 S-2 的编号）。S-2 手册 L17 明言：H1–H6 可先做以隔离问题，**其 Go 不替代 S-2 步骤 1 的 hello-node 验收**。若负责人手上有仓外 `/api/hello` 测试壳，请先更新手册并登记编号，本 runbook 不把它编进官方步骤。

### 2.1 交付物与入口现状（先核对，缺一不可）

| 前置 | 期望/路径 | 截至本文件定稿的事实 | 缺失时如何登记 |
|---|---|---|---|
| 真机 | §1 合格 | 无 arm64 真机（R4，用户尚未答复设备来源） | 未执行待补测 |
| `libnode.so` | `engine/prebuilts/arm64-v8a/libnode.so`，T001 产物 | ✅ 构建机磁盘在位（gitignore 不入仓）：138,701,472 B；T001 evidence sha256 `0cde2414d82e53822e93db7ed3f48f81797a4ae80d2039479294a786dd30519c`（t7 重新计算一致）。**仅构建机静态/链接期证据**。用户拍板 minSdk 34（D-11）后本产物仍有效：其 NDK 目标 API 26 与 APK minSdk 34 是两个参数，产物向前兼容、不需重编 | — |
| `hello-addon.so` | T001 交付路径 `engine/tools/hello-addon/hello-addon.so`（**不在** `engine/prebuilts/` 下） | ✅ 构建机在位：7,056 B；sha256 `486ceda94beaa0b3d5c0ff853f106e2d251afeed134506006fe1f006edc9142a`（T001 evidence + t7 重算一致）。4 个 N-API 导入全部命中 libnode 导出表（`missing=0`）——**链接期对齐，不是运行期解析** | 若 T001 后续交付路径/哈希变化，以实际重算值为准并在登记表注明 |
| 可执行运行时载体 | arm64 `node` 可执行文件/包装脚本，或内嵌 libnode 的调试壳 harness APK | ❌ 仓内未见：`engine/prebuilts/` 无 node 可执行文件；`android/` 只有占位 README；无 APK。**仅两件 `.so` 无法执行 hello-node/H1–H6** | 记「入口未就绪」；不得用构建机静态证据填运行结果 |
| 壳 `:engine` | 前台服务起 `dsh --profile dsh-mobile`、上报随机端口、拼签名 URL、重启策略 | ❌ 未实现（`android/` 占位；T103/T107/T110/T111/T112 未开工） | S-2 步骤 2–6 记未执行待补测 |
| 备用：x86_64 模拟器口径 | EMU-1 已功能口径 Go；S-2-EMU 需 t2 T001-X64 的 x86_64 libnode 产物 | t2 进行中（native1），截至快照无落仓 commit/产物；且同样需要运行入口/壳 | 模拟器结论只能标「模拟器口径」，不回填本表真机列、不关闭 R4 |

**host 静态验证（T001 已做，不再重做） vs 设备运行期（本清单要补）**

| 层次 | 已经有什么 | 仍缺什么 / 本清单动作 |
|---|---|---|
| 构建机静态/链接期 | 路线 A 交叉编译成功；libnode.so ELF64 AArch64、NDK r30 clang 21.0.0、API 26、Node v24.22.3、OpenSSL 3.5.9；92 个公有头 + SHA256SUMS；hello-addon.so AArch64/ SONAME/`napi_register_module_v1` 导出；4 个 N-API 导入符号在 libnode.so 导出表全命中，`missing=0` | 不重做、不得把它们当运行结果。证毕范围仅「能编译链接、符号表对齐」 |
| 设备运行期（本清单） | ❌ 全部未测 | ① 推入并核对设备侧哈希；② H1–H6：真实 dlopen/运行期 N-API 解析/`hello()`/`version()`/无崩溃；③ S-2 步骤 1：壳 `System.loadLibrary("node")` + JNI `node_start` 跑 hello world；④ 步骤 2–6 整引擎起服/握手/存活/恢复，由装备好的壳执行并留原始日志 |

### 2.2 B1 · 推入两件产物并核对哈希（设备到机即可执行）

```powershell
$LIB   = "$Repo\engine\prebuilts\arm64-v8a\libnode.so"
$ADDON = "$Repo\engine\tools\hello-addon\hello-addon.so"
$DIR   = "/data/local/tmp/dsh-s2-engine"

# 本机登记值（只作推入前基线）
Get-FileHash -Algorithm SHA256 -LiteralPath $LIB,$ADDON | Format-Table Hash,Path -AutoSize
Get-Item -LiteralPath $LIB,$ADDON | Select-Object Length,FullName

& $adb -s $Serial shell mkdir -p $DIR
& $adb -s $Serial push $LIB "$DIR/libnode.so"
& $adb -s $Serial push $ADDON "$DIR/hello-addon.so"
& $adb -s $Serial shell "cd $DIR && ls -l && sha256sum *"
```

**登记要点（不预设通过）**：记录实际命令、退出码、设备侧文件大小与 sha256 原文；与 T001 交付值逐字比对。只是「文件到位且一致」；若不一致停止并报传输/产物问题，不得进入加载步骤。若计划用 H1–H6 直接 `node require` 探针，`evidence/S-1/README.md` §3.2 另有 `cp hello-addon.so hello-addon.node` 与推入 `$NODE` 的步骤，按该模板执行，本处不重造载体。

### 2.3 B2 · 设备侧最小探针 H1–H6（S-1 evidence 模板；可选前置）

- **出处与编号**：`spike/evidence/S-1/README.md` §3.1–3.5（命令）、§5.1（H1–H6 判定表）、§5.3（规则）。H1 设备/运行时合法；H2 libnode 运行时启动并输出 N-API 版本；H3 `require('./hello-addon.node')` dlopen 成功；H4 运行期 N-API 符号全部解析；H5 `hello()` 返回 `world`、`version()` 返回 `napi <major>`（实际值实测填）；H6 退出码 0、无原生崩溃。
- **执行**：仅当可执行运行时载体到位后，按 S-1 模板 §3.2–3.4 推入/运行；若无直接运行时载体，按 §3.5 用调试壳 harness 并在原始输出记 APK/commit/触发方式。**本 runbook 不复制第二套命令，避免与模板漂移。**
- **边界**：H1–H6 只证明 addon 在设备运行时被加载并调用；**不替代 S-2 步骤 1，更不等于 S-1 WebView 主链路或 S-2 整引擎 Go**。任一 H 失败即该探针 No-Go（S-1 模板 §5.3），保存 stderr/logcat/tombstone 回 T001，不继续整引擎联调。

### 2.4 B3 · 官方 S-2 步骤 1–6（执行与登记骨架）

> 步骤名与判据逐字口径见 `spike/S-2-bionic-engine.md` L16–24、L28–31；原始证据归档 `spike/evidence/S-2/`。下表的「入口/命令」列在当前仓内**没有可执行实现**，由壳/载体交付后填写实际触发方式，本 runbook 不臆造 CLI、JNI 参数或 APK 控件。

| 官方步骤 | 手册要求（不增删） | 实际入口 / 命令（壳交付后填） | 要保存的原始输出 | 判定依据（手册原文行号） |
|---|---|---|---|---|
| **1 hello-node** | 壳内 `System.loadLibrary("node")`，JNI 调 `node_start` 跑 hello world，验证 libnode 产物可用 | （待填：harness/壳入口；当前缺载体） | 壳 stdout/stderr、logcat、退出码、设备侧产物哈希；建议另存 `s2-step1-hello-node.log` | 通过标准 L28「hello-node 在目标 ABI（arm64-v8a 首发；x86_64 模拟器可选）通过」 |
| **2 profile 模板** | 首次启动写 `files/dsh-home/profiles/dsh-mobile`（07-android-profile-template 已 retired，由壳自带模板生成） | （待填：首次启动/壳触发；debug 可参考 S-3 模板：`& $adb -s $Serial shell run-as $PKG ls -la files/dsh-home/profiles/dsh-mobile`） | 目录清单、profile 文件内容/哈希、logcat；实际命令与偏差原样记 | 手册步骤 L18（无独立数值阈值；事实登记） |
| **3 拉引擎** | 前台服务 `:engine` 启动 `dsh --profile dsh-mobile`，捕获 stdout/stderr；webserver 打印实际随机端口，壳读取后拼签名入口 URL | （待填：壳操作入口；观测：`& $adb -s $Serial shell pidof "${PKG}:engine"`、`& $adb -s $Serial shell netstat -ltn`） | 服务启动日志、stdout/stderr、实际端口原文、`pidof`、`netstat -ltn` 快照、前台服务通知/`dumpsys activity services`（如可用则记实际命令） | L29「引擎拉起 <10s（从点击到首页可见），webserver 绑定 127.0.0.1:0」；L21 回环设计；"20 次启停无残留"不是本手册条款，不在此自设 |
| **4 握手** | 壳拿端口 + token，WebView 加载 `http://127.0.0.1:<port>/?token=<t>`，首页渲染（S-1 的真引擎复测） | （待填：WebView 加载由壳完成；记录实际 URL 时脱敏 token，不把有效 token 入仓） | 实际入口 URL（token 脱敏）、首页渲染截图/录屏、console/UA、端口与 token 协商日志 | L30「签名 URL 打开后 S-1 主链路全绿」；L22 |
| **5 存活** | 切后台 10 分钟回前台，进程仍在、端口未漂移（socketpair 桥不断） | （待填：壳切后台/回前台操作；前后查 `pidof` 与 `netstat -ltn`、端口/日志） | 切后台起止时间（ISO 8601 含时区）、前后 PID、端口、存活截图、logcat | L31「后台 10min 存活」；L23 |
| **6 崩溃恢复** | `kill -9` 引擎进程，壳自动重启并恢复会话（幂等） | （待填：先由壳/手册确认目标 PID：`& $adb -s $Serial shell pidof "${PKG}:engine"`；kill 命令语义见 §3.2，实际执行入口待壳到位） | kill 前后 PID、时间戳、重启日志、恢复会话截图、logcat/tombstone（如有） | L31「kill -9 后自动恢复」；L24 |

**S-2 本清单的 Go/No-Go 阈值（只引用官方手册，不新设）**

- `spike/S-2-bionic-engine.md` L6：「引擎进程存活、health OK、WebView 能打开签名入口 URL → Go。」
- L28–31 四条通过标准：hello-node 目标 ABI 通过；引擎拉起 <10s（点击到首页可见）、webserver 绑 `127.0.0.1:0`；签名 URL 打开后 S-1 主链路全绿；后台 10min 存活、kill -9 后自动恢复。
- 任一条无实测原始输出就不算通过；x86_64 模拟器口径不得填入 arm64 真机结论。**正式判定：[ ] Go ｜ [ ] No-Go ｜ [ ] 未执行/待补测（实测后由判定人填写）**。

> **非真机参考 · R4 runner 实验载体（2026-12-23，emu17/t17 A 段）**：本清单的真机步骤与下方登记表不因这条改变。t17 新增实验包装器 `scripts/node-runner.sh` + tracked `spike/tools/r4-runner/`，在既有 `emulator-5554`（x86_64 模拟器/翻译执行 ARM64）把旧的 staged `dist/engine/` 契约跑出三档冒烟（`process.version=v24.22.3`；`hello-addon.node` 的 N-API 调用 `hello()="world"`、`version()="napi 10"`；合成 HTTP fixture `127.0.0.1:18788` 被 adb forward 后取到 200）。**只证明当前 baseline `libnode.so`（旧 hash `0cde2414…519c`）+ `liblogshim.so` 的实验路径可用**；`bin/dsh.js` 是合成传输 fixture，不是真实 DSH 引擎/壳 APK，不替代 §2.3 H1–H6 的正式壳内判定或 S-2 步骤 1–6，也不关闭 R4。等 t9 重链后可复跑“无 shim”，当前**未判**。同设备探针：内置 `node:sqlite` 建表/写读成功；stock `node-pty` 不可加载（上游 linux-arm64 ELF 直载报缺 `libutil.so.1`）；stock `sharp` 不可加载（官方 linux-arm64 入口直载报缺 `libvips-cpp.so.8.18.7`），均只是该模拟器运行时的信号，不是真机 S-3 分类。命令、原始输出、SHA-256 与边界见 `spike/evidence/R4-RUNNER/A-runner.md`。

### 2.4.1 原生运行时模块可用性矩阵（t21 初查，2026-12-23）

> **口径**：下表左列全部来自 t17 模拟器实测（`spike/evidence/R4-RUNNER/raw/A4–A6`，翻译层 + 当前 baseline + shim）；右列引用点为 dsh-src 源码初查（t21 grep）。**模拟器口径 ≠ 真机**，R4 未关闭；「推断」列不得写成已验证结论。

| 模块 | 模拟器实测（t17 raw/A4–A6） | dsh-src 引用点（初查） | 加载时机 | 失败时的行为（源码口径） | 真机待验证 |
|---|---|---|---|---|---|
| `node:sqlite`（Node 内置） | ✅ 可用：SQLite `3.54.1`，内存库建表/插入/查询成功 `__RC=0`（仅内存库） | `packages/session/session-query-sqlite/src/schema.ts:52` `await import('node:sqlite')`；`session-persistence-sqlite`、`storage-sqlite` 同用；`web-app/cordis.patch.yml:25-27` 注释 defers import | 延迟 import（首次 SQLite 操作） | 不适用（内置模块随 libnode） | 磁盘库/并发/备份/性能未测；真机 bionic 上应同样可用（推断，随 libnode 自带，无额外 .so） |
| `node-pty`（subprocess-local） | ❌ 未改包不可加载：stock 无 `prebuilds/android-arm64`；直载上游 glibc `prebuilds/linux-arm64/pty.node` 报 `ERR_DLOPEN_FAILED: library "libutil.so.1" not found` | `packages/subprocess/subprocess-local/src/index.ts:55` `createLazyRequire('node-pty', …)`；`package.json:58` 依赖 `1.2.0-beta.15`；base bundle 组合含 subprocess-local（`packages/bundle/base/cordis.patch.yml:250`） | **懒加载**（首次 pty 调用） | **优雅降级**：捕获后抛 `SUBPROCESS_PTY_UNAVAILABLE`（`index.ts:57-63`；测试 `tests/local.spec.ts:493`） | **推断**：缺失可能只是 bionic 把 util 并入 libc、glibc 构建的 `libutil.so.1` 解析不到——**不是「Android 不可能」**；上游 android-arm64 prebuild 或重编即可验证；真机/重编产物未测 |
| `sharp`（attachment-local / spill-policy / computer-use cua） | ❌ 未改包不可加载：stock 拒 `android-arm64`；直载官方 `@img/sharp-linux-arm64@0.35.5` 报 `ERR_DLOPEN_FAILED: library "libvips-cpp.so.8.18.7" not found` | `packages/attachment/attachment-local/src/sharp.ts:7` `createLazyRequire('sharp', …)`；调用点 `request-image.ts:112`、`normalization.ts:117`、`image.ts:93/117`；`attachment-local/package.json:43`、`spill-policy/package.json:81`（`0.35.5`）；`packages/computer-use/cua-*/package.json`（`^0.35.3`） | **懒加载**（首次图像处理） | 有失败测试（`lazy-sharp-failure.spec.ts`），native binding 不可用时可 mock 降级 | **推断**：需 Android 重编 libvips 或换 wasm/纯 JS 方案（RUNBOOK §3.1 步骤 2 已提「sharp→wasm 补丁 09」候选）；真机/重编产物未测 |

**对 S-2/S-3 判定的影响（初查结论）**：

- 三者均**不在 web server 启动路径上**（懒加载/延迟 import），不会因缺模块导致引擎启动崩溃；受影响的是**功能级**：PTY/终端（`node-pty`）、附件图像处理（`sharp`）、SQLite 存储（`node:sqlite`，利好）。
- `npm ls node-pty sharp` 口径：均为**直接依赖**（subprocess-local、attachment-local、spill-policy），无更深传递链。
- M1 若含终端/图像功能 → 需 Android 化或替代方案（未决）；SQLite 存储层可优先评估内置 `node:sqlite`（减少一条 R5 类原生链接依赖）。
- 与 R5 的关系：若走「重编原生 addon」路线，必须遵守 t9 规范（`-lnode`、DT_NEEDED 完整、新哈希新目录）。

### 2.5 结果登记 · S-2（空）

**2.5.1 环境与产物登记**

| 字段 | 实测登记值 |
|---|---|
| 执行人 / 起止时间（ISO 8601 含时区） / 仓库 commit |  |
| 设备 serial / 型号 / ROM / Android API / ABI（同 §1） |  |
| 执行口径（arm64 真机 / 其他） |  |
| `libnode.so` 本机 vs 设备侧字节数、sha256、ELF 信息 |  |
| `hello-addon.so` 本机 vs 设备侧字节数、sha256 |  |
| 运行时载体类型 / 路径 / commit / 版本输出 |  |
| 壳 APK 路径 / applicationId / commit（如适用） |  |

**2.5.2 最小探针 H1–H6（引用 S-1 evidence §5.1，仅登记归档位置；不在此重复判定）**

| 编号 | 实测原始输出文件 | H1–H6 结果（是/否/未测，由 `spike/evidence/S-1/README.md` 判定表回填） |
|---|---|---|
| H1–H6 |  |  |

**2.5.3 官方 S-2 步骤登记**

| 官方步骤 | 实际执行时间 | 实测摘要（只抄原始输出） | 原始输出 / 截图 / 日志路径 | 结果（通过/不通过/未执行/不适用） |
|---|---|---|---|---|
| B1 推入与哈希核对（非官方运行步骤） |  |  |  |  |
| 1 hello-node |  |  |  |  |
| 2 profile 模板 |  |  |  |  |
| 3 拉引擎（含端口） |  |  |  |  |
| 4 握手（首页可见） |  |  |  |  |
| 5 后台 10min 存活/端口不漂移 |  |  |  |  |
| 6 kill -9 自动恢复 |  |  |  |  |

**2.5.4 S-2 判定空位**

| 判定项（来源：S-2 手册 L28–31） | 是否满足（是/否/证据不足） | 证据文件 / 行号 |
|---|---|---|
| hello-node 在目标 ABI 通过 |  |  |
| 引擎拉起 <10s（点击→首页可见） |  |  |
| webserver 绑定 127.0.0.1:0（回环、随机端口） |  |  |
| 签名 URL 打开后 S-1 主链路全绿 |  |  |
| 后台 10min 存活；kill -9 后自动恢复 |  |  |
| **S-2 综合判定** | [ ] Go ｜ [ ] No-Go ｜ [ ] 未执行/待补测 — 判定人 / 日期：待填 |  |

---

## 3. S-3 · 宿主行禁用清单（真机运行期；不重复 PREP）

### 3.0 已完成（不在本清单重做）与设备侧边界

| 已完成/已具备（只引用） | 性质与边界 | 证据 |
|---|---|---|
| S-3-PREP：宿主行禁用清单静态推导 + `mobile-overlay.cordis.patch.yml` 覆盖层草案 | **全程静态推导、零实测**；`process.platform` 实值、各禁用行运行期错误形态等 §5 十项需真机复核。产物已在仓，本卡不动 | `spike/evidence/S-3-prep/README.md`、`mobile-overlay.cordis.patch.yml`；`f4c80f8`/`441dbd6` |
| T101-PREP：bundle/profile 草案 + 主机 `--dump-config` 35/35 | **主机侧 Windows + Node v24.22.3** 终态行值校验；非安卓 bionic 运行、非真机装载 | `spike/evidence/T101-prep/README.md`、`verify-dump.out`；`c343ef9` |
| S-3 手册状态 | 🧾 待执行；前置 **S-2 判 Go**；至少需要带 `dsh-mobile`（或待测覆盖层）与壳的运行期入口 | `spike/S-3-host-disable-list.md` L9–10、L18–30 |

**设备侧必须补的**（官方手册步骤 1–4 本身全部未测）：枚举候选禁用清单运行期证据、分类验证（桌面专属 disabled + HOST-UNSUPPORTED；需适配/可用类结论）、被拦插件错误语义化（Web 前端可读非白屏）、落清单后 S-2 全流程回归。**本波任务书追加的四项**（真实进程树、kill -9 重启、端口占用、fd 泄漏、SIGPIPE 其中 kill -9 与进程树等）在原手册没有独立条款/编号，下表明确标为「任务书追加补测项，无官方编号」，挂靠 S-3 官方**步骤 4 回归**（该步骤原文要求用禁用后的 profile 复跑 S-2 步骤 3–6，证据写 `s2-rerun.txt`），或 S-3 步骤 1–2 的观测；不另造 S3-xx 正式用例号，不改变手册 Go/No-Go。

### 3.1 官方 S-3 步骤 1–4（出处：`spike/S-3-host-disable-list.md` L18–24、L28–30；`spike/evidence/S-3/README.md`）

| 官方步骤 | 手册要求 | 实际执行入口/命令（由执行人回填） | 原始证据归档 |
|---|---|---|---|
| 1 枚举 | profile 全量启用 bundle，逐次启动记录崩溃/告警 → 候选禁用清单 | 待壳 + 待测 profile 到位后填；logcat 采集参考 `evidence/S-3/README.md` §3.1 | `S-3/logcat-*.txt` 等 |
| 2 分类 | 桌面专属 → disabled + HOST-UNSUPPORTED；需适配（如 sharp→wasm 补丁 09）→ patched；手机可用 → enabled | 待填（需真实插件装载结果） | 清单表、各插件启动日志 |
| 3 错误语义化 | Web 前端拿到可读错误，非白屏 | 待填（入口随壳/桥实现） | 前端错误文本/截图、日志 |
| 4 回归 | 禁用清单落 profile 模板后，复跑 S-2 全流程（步骤 3–6）；保存 `s2-rerun.txt`，任何回归失败记 §6 不带病判 Go | 待填；本文件 §3.2 追加项在本步一并取证 | `S-3/s2-rerun.txt` + 补充原始文件 |

### 3.2 必须补的设备侧项（逐项：如何取证 + 空结果表）

> 统一前置：§1 合格；S-2 官方 Go；壳已可启动/停止引擎且可取得引擎进程 PID（PRD/模板约定进程名 `<PKG>:engine`，实际以 `pidof` 回显为准，不一致原样记）。下列命令中 `$PKG`、`$Out` 按实际填写。**所有项无预设通过阈值**；仅 kill -9 的「自动恢复」本身是 S-2 手册 L31 已有条款，其耗时/重试次数是否纳入 S-3 验收见 §3.3。

#### 3.2.1 真实进程树（任务书追加；挂靠 S-3 步骤 1/2 观测与步骤 4 回归）

**要回答**：运行时实际有哪些进程（应用主进程、`:engine`、它派生的子进程）？父子关系（PPID）、各自 PID/NAME/ARGS 是什么？前台、切后台后、执行工具/插件时、kill -9 重启后是否变化？不预设进程树形状，不拿 `ARCHITECTURE.md` 设计图当实测。

```powershell
$Out = "$Repo\spike\evidence\S-3"
$EngineProc = "${PKG}:engine"

# 各时间点重复采集：① 冷启动前/刚启动 ② 首页就绪稳态 ③ 切后台后 ④ 运行工具/插件时 ⑤ kill -9 恢复后
& $adb -s $Serial shell ps -A -o PID,PPID,NAME,ARGS | Tee-Object -FilePath "$Out\s3-processes-<时间点>.txt"
& $adb -s $Serial shell ps -A -o PID,PPID,NAME,ARGS | Select-String -Pattern $PKG
& $adb -s $Serial shell pidof $PKG
& $adb -s $Serial shell pidof $EngineProc
& $adb -s $Serial shell dumpsys activity processes | Tee-Object -FilePath "$Out\s3-activity-processes-<时间点>.txt" | Select-String -Pattern "ProcessRecord.*$PKG"
```

**登记字段**：时间点、执行命令原文、退出码、`pidof` 两值、`ps` 中与 `$PKG`/引擎相关行或全量文件、`ProcessRecord` 行；子进程若 NAME/ARGS 不含 `$PKG`，以 PPID 追溯并把行原样抄入。原始文件用 `s3-processes-<时间点>.txt` 等追加文件名，不覆盖官方模板文件。

| 时间点 | 命令/退出码 | `pidof $PKG` | `pidof <PKG>:engine` | 相关 `ps` 行（PID/PPID/NAME/ARGS）/原始文件 | `ProcessRecord` 摘录/原始文件 | 备注（意外退出/偏差） |
|---|---|---|---|---|---|---|
| ① 启动前/刚启动 |  |  |  |  |  |  |
| ② 首页就绪稳态 |  |  |  |  |  |  |
| ③ 切后台后 |  |  |  |  |  |  |
| ④ 运行工具/插件时 |  |  |  |  |  |  |
| ⑤ kill -9 恢复后 |  |  |  |  |  |  |

#### 3.2.2 `kill -9` 重启回归（官方 S-2 步骤 6 的 S-3 步骤 4 回归取证）

**出处**：S-2 手册 L24（`kill -9` 引擎进程，壳自动重启并恢复会话，幂等）与 L31（kill -9 后自动恢复）；S-3 步骤 4 要求带禁用清单复跑 S-2 步骤 3–6。**目的**：禁用清单落位后，真实原生进程被强杀仍能自动恢复，不只是静态推导。不要 kill 错进程（先 `pidof "${PKG}:engine"` 确认，不杀应用主进程以外的系统进程）。

```powershell
$Out = "$Repo\spike\evidence\S-3"
$EngineProc = "${PKG}:engine"
$enginePid = (& $adb -s $Serial shell pidof $EngineProc | Out-String).Trim()
"kill 前 PID=[$enginePid] 时间=$(Get-Date -Format o)"
& $adb -s $Serial shell ps -A -o PID,PPID,NAME,ARGS | Select-String -Pattern $PKG
& $adb -s $Serial logcat -d -v threadtime | Tee-Object -FilePath "$Out\s3-before-kill-logcat.txt" | Select-Object -Last 20

# 确认 $enginePid 是单个有效数字后再执行；实际由壳/调试入口触发 kill -9
& $adb -s $Serial shell kill -9 $enginePid
"kill 发出时间=$(Get-Date -Format o)"

# 之后由执行人观察并手工记录：新 PID 首次出现时间、端口、首页/会话恢复时间
& $adb -s $Serial shell pidof $EngineProc
& $adb -s $Serial shell pidof $PKG
& $adb -s $Serial shell ps -A -o PID,PPID,NAME,ARGS | Select-String -Pattern $PKG
& $adb -s $Serial logcat -d -v threadtime | Tee-Object -FilePath "$Out\s3-after-kill-logcat.txt"
```

**记录/判定口径**：保存 kill 前 PID、kill 命令实际时间（含时区/毫秒级原值）、新 PID 首次出现时间及观察间隔、恢复期间 logcat、恢复后端口与首页/会话状态。**阈值只引用**：S-2 手册 L31「kill -9 后自动恢复」/ L24「自动重启并恢复会话（幂等）」、S-3 步骤 4 回归；PRD FR-ENG-6 L341 有「RestartPolicy 1/2/4s 退避，10min 内 3 次失败熔断；kill -9 → 自动重启且会话可继续」的产品目标，但 S-3 手册未把它列为独立量化门限——**是否按 1/2/4s、10min/3 次作为 S-3 验收判据待负责人确认**，本清单只记实测，不预填通过。

| 项目 | 实测登记 |
|---|---|
| 执行前 `$EngineProc` PID（原始回显） |  |
| kill 命令 / 退出码 / 发出时间（ISO 8601 含时区/毫秒） |  |
| 新 PID（若重启）及首次观测到的时间 / 观测方式 |  |
| kill 到新 PID 可见的实测间隔；到首页/会话恢复的间隔 |  |
| 恢复后端口是否保持/变化；会话是否可继续（截图） |  |
| 反复 kill 次数及每次结果（次数口径待负责人确认，不预填） |  |
| `s3-before-kill-logcat.txt` / `s3-after-kill-logcat.txt` / 截图路径 |  |
| 结果（自动恢复/未恢复/部分/未测）与备注 |  |

#### 3.2.3 端口占用（任务书追加；挂靠 S-3 步骤 4 回归 / S-2 步骤 3–5 观测）

**要回答**：引擎声明的 webserver 是 `127.0.0.1:0`（OS 分配随机端口）。旧端口被别的进程占用时，重新拉起是否仍能取得可用端口并完成握手？停止后旧监听是否残留？不预设阈值；通过口径待负责人确认。

```powershell
$Out = "$Repo\spike\evidence\S-3"
# 前置：引擎已按官方 S-2 步骤 3–4 启动并拿到首页；从上-step 3 的 stdout/壳日志抄下实际端口 P1（只填数字）
# 1) 记录当前监听（原始输出归档）
& $adb -s $Serial shell netstat -ltn | Tee-Object -FilePath "$Out\s3-netstat-engine-running.txt"

# 2) 按壳的官方正常停止方式停引擎（入口：待填），再确认 P1 已不监听
& $adb -s $Serial shell netstat -ltn | Tee-Object -FilePath "$Out\s3-netstat-after-stop.txt"

# 3) 用设备自带 toybox nc 占用 P1（把 40123 替换为实际 P1；该命令形式已在 API35 模拟器验证可绑定并可用 kill 清理）
& $adb -s $Serial shell 'nc -l -p 40123 </dev/null >/dev/null 2>&1 & echo port_holder_pid=$!'
& $adb -s $Serial shell netstat -ltn | Tee-Object -FilePath "$Out\s3-netstat-port-held.txt"

# 4) 按同一官方入口再次启动引擎；记录壳读到的实际端口 P2、握手结果；预期观察：P2 可用且 != P1（若失败/端口冲突原样记录，不先判通过）
# 5) 清理占用者（holderPid 用第 3 步回显值）并核对消失、引擎正常停止后监听清理
& $adb -s $Serial shell kill <holderPid>
& $adb -s $Serial shell netstat -ltn | Tee-Object -FilePath "$Out\s3-netstat-final.txt"
```

> 说明：`nc -l -p <P1>` 是 toybox 用法（本机 API35 模拟器验证：临时绑定 40123 成功，`kill` 返回后监听消失）；若目标设备无 `nc`/`netstat`（§1 A8 记录），如实记「工具不可用、该项待补」，不得用未验证命令或伪造输出。若 P1 为低端口或 `nc` 绑定权限受限，原样记录。

| 项目 | 实测登记 |
|---|---|
| 首次启动实际端口 P1（来源 logcat/stdout 原始行） |  |
| 正常停止后 P1 是否仍 LISTEN（`s3-netstat-after-stop.txt`） |  |
| 占用者回显 PID / 占用后 `netstat -ltn` 中 P1 原始行 |  |
| 占用状态下再次启动是否成功、实际端口 P2、P2 是否可用且 != P1 |  |
| 握手/首页是否正常；失败时原始错误/日志 |  |
| 清理 holder 后是否仍有占用；引擎停止后是否仍有引擎监听残留 |  |
| 原始文件路径 |  |
| 结果（通过/失败/未执行/工具不可用）与负责人确认的判定口径（待填） |  |

#### 3.2.4 fd 泄漏（任务书追加；挂靠 S-3 步骤 4 长稳回归观测）

**要回答**：引擎进程的打开 fd 数量与种类随启动/停止、工具调用、切后台、kill -9 恢复如何变化？是否持续累积不回落？**原始手册无 fd 条款、无阈值**；本清单只采数，任何判定上限/循环次数待负责人确认，不预填。引擎 PID 每次重启会变，需用当前 `pidof` 重取。

```powershell
$Out = "$Repo\spike\evidence\S-3"
$EngineProc = "${PKG}:engine"
$enginePid = (& $adb -s $Serial shell pidof $EngineProc | Out-String).Trim()
"PID=[$enginePid] 时间=$(Get-Date -Format o)"

# 先试普通 shell 读取；本机模拟器对非本 shell 的应用进程回显 Permission denied，手机是否可读以实测为准
& $adb -s $Serial shell "ls -l /proc/$enginePid/fd" 2>&1 | Tee-Object -FilePath "$Out\s3-fd-$enginePid.txt"
& $adb -s $Serial shell "ls /proc/$enginePid/fd | wc -l" 2>&1

# 候选（仅 debuggable 壳可能可用；t7 未在带壳设备上验证，失败/拒绝即如实记权限受限）
& $adb -s $Serial shell "run-as $PKG ls -l /proc/$enginePid/fd" 2>&1 | Tee-Object -FilePath "$Out\s3-fd-runas-$enginePid.txt"
& $adb -s $Serial shell "run-as $PKG ls /proc/$enginePid/fd | wc -l" 2>&1
```

**采样点（次数 N 待负责人确认，不预填）**：启动稳态基线 → 每轮正常启停/工具调用/切后台后 → kill -9 恢复后 → 循环 N 轮后再采；每点保存 PID、fd 总数、`ls -l` 完整列表（含 socket/anon_inode/事件 fd 等可辨识目标）、时间。若设备只允许 root 工程机或壳内诊断接口导出，注明实际方式与权限影响，不把「读不到」写成通过。fd 单调增长只是证据，阈值/Go 待负责人确认。

| 采样点/轮次 | 时间 | 引擎 PID | fd 总数 | 新增异常 fd / 原始列表文件 | 读取方式/权限是否受限 |
|---|---|---|---|---|---|
| 基线 |  |  |  |  |  |
|  |  |  |  |  |  |
|  |  |  |  |  |  |
| 循环 N 轮后（N 待确认） |  |  |  |  |  |

#### 3.2.5 SIGPIPE（任务书追加；挂靠 S-3 步骤 4 回归 / 日志观测）

**要回答**：当引擎或其子进程/插件向已关闭的读端写管道/socket 时，是收到 SIGPIPE 默认终止、被 Node/运行时忽略转 EPIPE，还是优雅报错恢复？**原手册/S-3-PREP 未列 SIGPIPE 专项条款或阈值**；不能拿 `kill -13` 冒充「写端关闭」的真实场景。**当前缺口**：壳、插件/工具运行期入口未实现，仓内没有可用的触发钩子；因此该项只能先登记为必补，触发方式待已禁用/可用插件清单和壳日志机制到位后由执行人填具体入口，不得编造 CLI 命令。

**执行时须留的原始证据**：触发场景/操作步骤与入口、执行时间、相关 PID、`logcat` 原样输出、引擎是否存活/是否重启/会话是否恢复、是否有 tombstone；采集骨架：

```powershell
$Out = "$Repo\spike\evidence\S-3"
& $adb -s $Serial logcat -d -v threadtime | Tee-Object -FilePath "$Out\s3-sigpipe-logcat.txt" | Select-String -Pattern 'SIGPIPE|Broken pipe|EPIPE|SIG_IGN|Fatal signal|tombstone'
& $adb -s $Serial shell pidof "${PKG}:engine"
& $adb -s $Serial shell ps -A -o PID,PPID,NAME,ARGS | Select-String -Pattern $PKG
```

| 项目 | 实测登记 |
|---|---|
| 触发入口/操作（由壳/插件实现后填；当前：待实现） |  |
| 时间、引擎 PID；写端/读端各是谁（进程、fd/管道） |  |
| logcat 中 `SIGPIPE` / `Broken pipe` / `EPIPE` / 崩溃原文行 |  |
| 进程是否存活、是否触发自动重启、会话是否可继续 |  |
| 原始文件 `s3-sigpipe-logcat.txt` / tombstone 路径 |  |
| 结果（无异常/出现信号但恢复/崩溃/未执行待补）与判定口径（待负责人确认） |  |

### 3.3 S-3 判定口径与空位

- **已有判据（只引用）**：`spike/S-3-host-disable-list.md` L10 Go/No-Go：「清单可枚举、禁用后引擎正常启动、每个被拦插件有语义化错误码 → Go」；L28–30 通过标准：禁用清单成表（插件名→原因→错误码→补丁/适配状态）；带清单启动正常、pty/sqlite/sharp 三类各有结论；清单写入 `docs/host-disable-list.md`（M1 T103 输入）。evidence `S-3/README.md` §5.1 五条含「S-2 主流程复跑通过（拉起/握手/存活/恢复）」；§5.2 Go=全部达标，部分通过不得判 Go。是否把 §3.2 追加项作为独立否决门限，**待负责人确认**；在确认前它们作为回归证据附加，不替换手册标准。
- **R4 提示**：S-3 是用户手册的**真机**口径；x86_64 模拟器结果只能作早期信号并标口径，不填真机通过结论。

| S-3 官方通过标准（手册 L28–30） | 实测证据文件/行号 | 是否满足（是/否/证据不足） |
|---|---|---|
| 禁用清单成表（插件名→原因→错误码→补丁/适配状态） |  |  |
| 带清单启动正常；pty/sqlite/sharp 三类各有结论 |  |  |
| 清单写入 `docs/host-disable-list.md`（M1 T103 输入） |  |  |
| S-2 主流程复跑（evidence §5.1 第 5 条） |  |  |
| **S-3 综合判定** | [ ] Go ｜ [ ] No-Go ｜ [ ] 部分通过/未执行 — 判定人 / 日期：待填 |  |

---

## 4. S-5 · 保活 / 省电白名单（OEM 设备侧清单）

### 4.0 范围校正与阈值出处

- **官方 S-5 是权限深链**：`spike/S-5-permissions-deeplinks.md` 与 `spike/evidence/S-5/README.md` 测 `dshdroid://` + `PermissionCatalog` 14 项权限页全链路/回跳/错误语义（其 §4.4 要求记录 OEM ROM 差异）。**本节不替代官方 S-5 权限模板，也不替代 G3 的 14 项权限验收**；它是本波任务书要求的「保活/省电白名单」设备清单，结果作为补充证据归 `spike/evidence/S-5/`（如 `runbook-keepalive-*.txt/png`）并在官方 README §6 引用。
- **现状**：仓内无 APK/壳、无 `:engine` 前台服务与通知（`android/` 仅占位），`引擎常驻（后台保活）`开关不可操作，也无任何国产 ROM 实测。**本节整节未执行**；设备到机也不能在壳交付前执行。
- **D-8 范围扩展（2026-12-23 19:53 用户拍板，t24 登记）**：① **OnePlus OxygenOS 保活策略纳入 S-5 实测范围**（与 D-4 ROM 矩阵口径一致；OPPO/realme/OnePlus 分支在 §4.2.3 的处理见该节注记）；② **后台运行、定时任务唤醒 app 照常跑**作为 S-5 的产品验收目标之一（PRD §2.1 G8）；③ **Shizuku + 无障碍授权后进行手机操作**（PRD FR-CAP-7，新增能力项）的实测步骤**留 M1+ 增补**，本手册暂不实测、不代拍集成方式。
- **PRD/手册已有口径（是产品要求/目标，不是实测）**：
  - `docs/PRD-DSH-WebUI-Android.md` **L340 FR-ENG-5**：「空闲（无会话/无面板/无后台插件活动）5 分钟后 `shutdown`；‘引擎常驻（后台保活）’开关可关闭空闲停止，配常驻通知」；验收目标「**常驻开启后 `dsh` 进程在 6h 后台不被杀（白名单机型实测）；关闭时 5min±30s 内停止**」。
  - 同文件 **L341 FR-ENG-6**：`RestartPolicy` 1/2/4s 退避、10min 内 3 次失败熔断；kill -9 `:engine` 自动重启且会话可继续（时序目标，非本次实测）。
  - 同文件 **L413 FR-PERM-4**：一键体检（精确闹钟/后台弹出界面/自启动/电池/无障碍等，每项带修复 Intent）；验收「**小米/vivo/OPPO/华为 各 1 台跑通**」。L574 R-9：保活引导 + 常驻通知 + 体检页 + 明确机型 FAQ（沿用 DSH-Android 文案与 `RomKeepAlive`）。
  - 同文件 **L115**：后台自动化 24h 触发漏跑率 ≤2%（开启保活引导后）；**L544**（用户拍板前的 PRD 原文基线）：兼容 Android 10–16、arm64-v8a、主流 ROM（MIUI/HyperOS、ColorOS、OriginOS、MagicOS、One UI、Pixel），WebView ≥120；**L633**（同前原文）：M5 真机矩阵 Android 10/11/13/14/15/16 × Pixel/小米/vivo/OPPO/三星至少 8 台过 P0。⚠️ **用户 2026-12-27 已拍板（D-11）minSdk = Android 14（API 34）**（取代 12-23 的安卓12/31），矩阵下限从 Android 14/API 34 起、旧 API ≤33（Android 13 及以下）不再纳入目标；PRD 原文由文档同步修订，本节引用不用于把下限写回旧档。
  - `docs/SECURITY.md` **没有** OEM 保活路径/开关名或 6h 阈值；它只给安全边界（回环、无 `@JavascriptInterface`、WebView 低内核提示、授权分层等），本清单不借它编造路径。
- **本节的 Go/No-Go 阈值**：官方 S-5 权限模板 §5.3 的 Go/No-Go 只适用于 14 项权限，不套用于保活；保活专项在 S-2/S-3 手册无条款。PRD L340 给出「常驻开启 6h 后台不被杀（白名单机型实测）」与关闭「5min±30s 内停止」产品验收目标，是否直接作为本清单门限、置后台时长 N/样本量/机型数待负责人确认。**本文件不填写任何正式 Go/No-Go**。另外 FR-PERM-4 只点名 小米/vivo/OPPO/华为；三星在 PRD L544/L633 兼容/矩阵口径出现，五行均应登记，三星是否纳入某次 alpha 放行由负责人定。

### 4.1 通用取证命令（所有厂商同一套；空白实测后填）

```powershell
$Out = "$Repo\spike\evidence\S-5"
$EngineProc = "${PKG}:engine"
# 以下查询在设置白名单前、设置后、放置 N 分钟后各采一次，原样归档
& $adb -s $Serial shell pidof $PKG
& $adb -s $Serial shell pidof $EngineProc
& $adb -s $Serial shell dumpsys deviceidle whitelist | Select-String -SimpleMatch $PKG
& $adb -s $Serial shell dumpsys deviceidle | Tee-Object -FilePath "$Out\runbook-deviceidle-<阶段>.txt" | Select-String -Pattern 'mState|mLightState|mDeepState|mScreenOn|mCharging|mNetworkConnected'
& $adb -s $Serial shell dumpsys activity processes | Tee-Object -FilePath "$Out\runbook-activity-processes-<阶段>.txt" | Select-String -Pattern "ProcessRecord.*$PKG"
& $adb -s $Serial shell ps -A -o PID,PPID,NAME,ARGS | Select-String -Pattern $PKG
```

- `dumpsys deviceidle whitelist` 命中时形如 `user,<包名>,<uid>` / `system,<包名>,<uid>` 等原样行；无命中即空，**不代表已优化或未优化，也不代表厂商自启动已允许**。`dumpsys activity processes` 的 `ProcessRecord{... <uid>:<进程名>/...}` 行证明当时进程仍被系统记录；`pidof` 证明进程存活。三者都要留原始文件，不仅写「存活」。
- `dumpsys deviceidle` 是全量状态快照；上句只抽取 `mState/mLightState/mDeepState/mScreenOn/mCharging/mNetworkConnected` 等字段便于对照，完整输出在归档文件。不得用单次 `mState` 值代替 N 分钟存活判断。
- 进程名约定 `<PKG>:engine` 来自 PRD FR-ENG-1/evidence 模板；若壳实际进程名不同，以 `ps` 回显为准并在登记表注明偏差。
- 每张截图/设置页文字记录：实际进入路径逐级、目标开关实际名称与状态、是否需二次确认/重启。以下厂商路径均为**常见候选，未在本次任何真机验证**；不同 ROM 版本/机型文案与层级可能不同，**以设备实际页面为准并回填「实际路径」**，不得把候选路径写成实测结果。

### 4.2 逐厂清单

#### 4.2.1 小米（Xiaomi / Redmi / POCO；MIUI / HyperOS）

- **识别机型/ROM**：§1 A5 的 `manufacturer`/`brand`/`model` + `ro.miui.ui.version.name`/`code`（有值辅助，空不代表不是）+「设置 → 我的设备/关于手机」显示的 MIUI/HyperOS 版本与机型名；截图留档。
- **候选设置路径与开关名（未实测，以实际为准）**：
  1. 自启动：「设置 → 应用设置 → 应用管理 → 目标应用 → 自启动」允许；或「设置 → 应用设置 → 授权管理 → 自启动管理」中找到目标应用开启。
  2. 省电策略：「设置 → 应用设置 → 应用管理 → 目标应用 → 省电策略 → **无限制**」；备选「设置 → 省电与电池 → 应用智能省电 → 目标应用 → 无限制」。
  3. 后台弹出/悬浮窗等（PRD FR-PERM-4 体检项来源）：「目标应用 → 其他权限 → 后台弹出界面 → 允许」；需要悬浮球时「显示悬浮窗 → 允许」；通知「通知管理 → 允许通知」。
  4. 可选：最近任务卡片下拉/长按 → 锁定（机型差异以实际为准）。
- **执行顺序**：记录候选→实际页面路径与开关原状 → 逐项改为目标态并回填开关实际名 → 运行 §4.1 设置后取证 → 开启「引擎常驻」后锁屏放置 N 分钟 → 再采 §4.1 全部查询 → 回前台确认 UI/会话（如要求）。
- **登记（空）**：

| 项目 | 实测登记 |
|---|---|
| 识别依据（model/manufacturer/ROM 版本/属性值/截图） |  |
| 实际设置路径（逐级，逐项） |  |
| 实际开关名与设置后状态 |  |
| 设置前后/放置后 `dumpsys deviceidle whitelist` 是否命中 `$PKG`（原始行） |  |
| 放置 N 分钟起止时间（ISO 8601 含时区）；屏幕/后台场景说明 |  |
| 结束时 `pidof $PKG` / `pidof <PKG>:engine` |  |
| 结束时 `dumpsys deviceidle` 摘录/文件；`dumpsys activity processes` 的 `ProcessRecord` 摘录/文件 |  |
| 结果（存活/被杀/部分/未测）与证据/截图路径 |  |
| 执行人 / 日期 |  |

#### 4.2.2 华为（HUAWEI；EMUI / HarmonyOS）

- **识别机型/ROM**：§1 A5 的 `manufacturer`/`brand`/`model` + `ro.build.version.emui`（有值辅助）+「设置 → 关于手机」显示的 EMUI/HarmonyOS 版本；截图留档。⚠️ 荣耀 HONOR/MagicOS 属 PRD L544 另一 ROM 名称，不要套用本行；单列为「其他/MagicOS」待补测。
- **候选设置路径与开关名（未实测，以实际为准）**：
  1. 应用启动管理：「设置 → 应用和服务 → 应用启动管理 → 目标应用 → 关闭『自动管理』」后出现手动项，打开「**允许自启动**」「**允许关联启动**」「**允许后台活动**」；备选入口「手机管家 → 应用启动管理」。
  2. 电池/后台相关：检查「设置 → 电池」内是否有本机可用的应用耗电管理/后台耗电开关并回填实际名称；另可记录全局项「设置 → 电池 → 更多电池设置 → 休眠时始终保持网络连接」是否开启（全局项，不能冒充单应用白名单）。
  3. 通知：「设置 → 通知和状态栏 → 目标应用 → 允许通知」；最近任务视图下拉/长按卡片锁定（若本机支持）。
- **执行顺序**：同 §4.2.1（实际路径→目标态→设置后取证→放置 N 分钟→结束时取证）。
- **登记（空）**：

| 项目 | 实测登记 |
|---|---|
| 识别依据（model/manufacturer/ROM 版本/属性值/截图） |  |
| 实际设置路径（逐级，逐项） |  |
| 实际开关名与设置后状态 |  |
| 设置前后/放置后 `dumpsys deviceidle whitelist` 是否命中 `$PKG`（原始行） |  |
| 放置 N 分钟起止时间；是否开启全局「休眠时保持网络」及原状 |  |
| 结束时 `pidof $PKG` / `pidof <PKG>:engine` |  |
| 结束时 `dumpsys deviceidle` / `dumpsys activity processes` 摘录与文件 |  |
| 结果（存活/被杀/部分/未测）与证据/截图路径 |  |
| 执行人 / 日期 |  |

#### 4.2.3 OPPO（OPPO / ColorOS；**OnePlus OxygenOS 保活策略已按 D-8（2026-12-23 用户拍板）纳入 S-5 实测范围**，realme 分支接入时单独确认）

- **识别机型/ROM**：§1 A5 的 `manufacturer`/`brand`/`model` + `ro.build.version.oplusrom` / `ro.build.version.opporom`（有值辅助）+「设置 → 关于手机」显示的 ColorOS 版本；截图留档。
- **候选设置路径与开关名（未实测，以实际为准）**：
  1. 应用耗电管理：「设置 → 电池 → 应用耗电管理 → 目标应用」中检查并开启本机实际存在的「**允许后台运行**」「**允许前台服务**」「**允许自启动**」「**允许关联启动**」（不同 ColorOS 版本可能显示「允许完全后台行为」等，按实际文案回填）。
  2. 自启动管理：「设置 → 应用 → 应用管理 → 目标应用」内自启动开关，或「设置 → 应用 → 自启动管理」/手机管家入口；以实际路径为准。
  3. 其他权限：「设置 → 应用 → 应用管理 → 目标应用 → 权限/其他权限」中检查「后台弹出界面」「悬浮窗/显示在其他应用上层」→ 允许；「通知 → 允许通知」；最近任务长按卡片/菜单 → 锁定（若支持）。
- **执行顺序**：同 §4.2.1。
- **登记（空）**：

| 项目 | 实测登记 |
|---|---|
| 识别依据（model/manufacturer/ROM 版本/属性值/截图） |  |
| 实际设置路径（逐级，逐项） |  |
| 实际开关名与设置后状态 |  |
| 设置前后/放置后 `dumpsys deviceidle whitelist` 是否命中 `$PKG`（原始行） |  |
| 放置 N 分钟起止时间；屏幕/后台场景说明 |  |
| 结束时 `pidof $PKG` / `pidof <PKG>:engine` |  |
| 结束时 `dumpsys deviceidle` / `dumpsys activity processes` 摘录与文件 |  |
| 结果（存活/被杀/部分/未测）与证据/截图路径 |  |
| 执行人 / 日期 |  |

#### 4.2.4 vivo（vivo / iQOO；OriginOS / Funtouch OS）

- **识别机型/ROM**：§1 A5 的 `manufacturer`/`brand`/`model` + `ro.vivo.os.version`/`ro.vivo.os.name`（有值辅助）+「设置 → 关于手机」显示的 OriginOS/Funtouch OS 版本；截图留档。
- **候选设置路径与开关名（未实测，以实际为准）**：
  1. 后台耗电：「设置 → 电池 → 后台耗电管理」或「设置 → 电池 → 应用耗电管理 → 目标应用 → **允许后台高耗电** / 允许后台运行」（按实际显示回填）。
  2. 自启动：「设置 → 应用与权限 → 权限管理 → 自启动 → 目标应用 → 允许自启动」；或 i管家 → 应用管理/自启动管理。
  3. 后台弹出界面：「设置 → 应用与权限 → 权限管理 → 后台弹出界面 → 目标应用 → 允许」；悬浮窗/通知同理在权限管理检查；最近任务下拉/长按卡片 → 锁定（若支持）。
- **执行顺序**：同 §4.2.1。
- **登记（空）**：

| 项目 | 实测登记 |
|---|---|
| 识别依据（model/manufacturer/ROM 版本/属性值/截图） |  |
| 实际设置路径（逐级，逐项） |  |
| 实际开关名与设置后状态 |  |
| 设置前后/放置后 `dumpsys deviceidle whitelist` 是否命中 `$PKG`（原始行） |  |
| 放置 N 分钟起止时间；屏幕/后台场景说明 |  |
| 结束时 `pidof $PKG` / `pidof <PKG>:engine` |  |
| 结束时 `dumpsys deviceidle` / `dumpsys activity processes` 摘录与文件 |  |
| 结果（存活/被杀/部分/未测）与证据/截图路径 |  |
| 执行人 / 日期 |  |

#### 4.2.5 三星（Samsung；One UI）

- **识别机型/ROM**：§1 A5 的 `manufacturer`/`brand`/`model`（常为 `SM-…`）+ `ro.build.version.oneui`/`ro.build.version.sem`（有值辅助）+「设置 → 关于手机 → 软件信息」显示的 One UI 版本；截图留档。
- **候选设置路径与开关名（未实测；中文译名随 One UI 版本可能不同，以实际为准）**：
  1. 后台使用限制：「设置 → 电池和设备维护 → 电池 → 后台使用限制」；把目标应用加入「**从不自动休眠的应用**」（Never auto sleeping apps），并确认其不在「自动休眠/深度休眠的应用」列表（各版本页面名称按实际回填）。
  2. 应用电池：「设置 → 应用程序 → 目标应用 → 电池 → **不受限制**」（Unrestricted）。
  3. 通知/显示在其他应用上层：应用信息里按实际允许通知、允许显示在其他应用上层（悬浮球需要时）；最近任务中打开应用卡片菜单/长按图标 → 锁定此应用（若本机支持）。
- **执行顺序**：同 §4.2.1。
- **登记（空）**：

| 项目 | 实测登记 |
|---|---|
| 识别依据（model/manufacturer/ROM 版本/属性值/截图） |  |
| 实际设置路径（逐级，逐项） |  |
| 实际开关名与设置后状态 |  |
| 设置前后/放置后 `dumpsys deviceidle whitelist` 是否命中 `$PKG`（原始行） |  |
| 放置 N 分钟起止时间；屏幕/后台场景说明 |  |
| 结束时 `pidof $PKG` / `pidof <PKG>:engine` |  |
| 结束时 `dumpsys deviceidle` / `dumpsys activity processes` 摘录与文件 |  |
| 结果（存活/被杀/部分/未测）与证据/截图路径 |  |
| 执行人 / 日期 |  |

### 4.3 结果登记 · S-5 保活白名单汇总（空）

| 要求来源 | 要求原文（目标/验收，不是实测） | 本波登记（待填） |
|---|---|---|
| PRD FR-PERM-4 L413 | 小米 / vivo / OPPO / 华为 各 1 台跑通一键体检（精确闹钟/后台弹出界面/自启动/电池/无障碍等） |  |
| PRD FR-ENG-5 L340 | 常驻开启后 `dsh` 进程在 6h 后台不被杀（白名单机型实测）；关闭时 5min±30s 内停止 |  |
| PRD FR-ENG-6 L341 | RestartPolicy 1/2/4s 退避、10min 内 3 次失败熔断；kill -9 后自动重启且会话可继续 |  |
| PRD L115（M2 相关，参考） | 后台自动化 24h 触发漏跑率 ≤2%（开启保活引导后） |  |

| 厂商 | 本次是否有对应真机（有/无） | 机型/ROM/Android | 实测结果（存活 N 分钟/被杀/部分/未测） | 关键证据文件 |
|---|---|---|---|---|
| 小米 |  |  |  |  |
| 华为 |  |  |  |  |
| OPPO |  |  |  |  |
| vivo |  |  |  |  |
| 三星 |  |  |  |  |
| 其他（Pixel/MagicOS 等，如有） |  |  |  |  |

| S-5 保活专项判定空位（非官方权限模板判定） | 记录 |
|---|---|
| 观察时长 N、循环次数、样本量、正式 Go/No-Go 阈值 | （待负责人拍板；PRD L340 的 6h / 5min±30s 是否直接采用：待填；本 runbook 不预填） |
| 结论 | [ ] 达到所选口径 ｜ [ ] 未达到 ｜ [ ] 未执行/覆盖不足 — 判定人 / 日期 / 依据：待填 |
| 官方 S-5 权限深链 14 项（另见 `spike/evidence/S-5/README.md`） | 未由本清单覆盖；单独按该模板执行，不得用本节结果代替 |

---

## 5. 已拍板口径与待拍板口径汇总（不代拍板）

| 事项 | 出处/现状 | 缺的阈值/口径由谁定 |
|---|---|---|
| S-2 通过标准 | S-2 手册 L6、L28–31 已有：hello-node 目标 ABI；拉起 <10s；绑 127.0.0.1:0；S-1 主链路全绿；后台 10min 存活、kill -9 自动恢复 | 已有手册条款，本清单仅引用，不改写 |
| S-3 官方判定 | S-3 手册 L10、L28–30 与 evidence §5.1/5.2 已有 | 已有手册条款；§3.2 追加项的验收门限（是否作为独立否决项）请负责人确认 |
| kill -9 的时序/熔断是否量化验收 | PRD FR-ENG-6 L341 有产品目标；S-3 手册未列量化门限 | 负责人/用户确认是否采用 1/2/4s、10min/3 次作为 S-3 验收；本清单只记录实测 |
| 端口占用、fd 泄漏、SIGPIPE、真实进程树 | S-2/S-3 手册无对应数值阈值/专项条款；本波任务书追加的必补取证 | 负责人/用户确认验收口径；执行人只回填原始观测，不编造阈值 |
| S-5 保活时长 N、循环次数、样本量、正式 Go/No-Go | PRD FR-ENG-5 L340 / FR-ENG-6 L341 / FR-PERM-4 L413 有产品验收目标；S-5 手册是权限深链；无保活专项正式门限 | 负责人/用户确认；尤其是否以 L340 的 6h（常驻开）/5min±30s（关闭停）为门限、三星是否纳入首批放行。本文件不填数值、不判 Go |
| **D-4 minSdk** | ✅ **已被 D-11 取代（用户，2026-12-27）：minSdk = Android 14 / API 34**（12-23 原拍板安卓12/31 作废；原话「安卓版本最低我想支持到安卓12」为历史记录）；本 runbook §1 A4 按 ≥34 判定 | 不再待定；WebView 版本原值仍采集，用于兼容矩阵/降级策略，不用于重开 minSdk |
| **D-3 引擎交付** | ✅ **已拍板（用户，2026-12-23）：引擎内嵌 APK**（原话「引擎我想包括在apk里」）；不属于设备侧自检阈值，不改变本文件任何 Go/No-Go | 决策内容见 `docs/decisions/D-3-engine-delivery.md`；本清单只登记设备运行证据 |

### 5.1 证据纪律（t21 登记，2026-12-23）

- **已提交证据只追加、不改写**：任何已落仓的 evidence 原始记录（`raw/`、README 判定表、采集脚本输出）不得被复跑覆盖或原地改写；**补样本一律新建目录/新文件**（如 `raw/A8`、新 `runbook-` 前缀文件），旧记录保留并在引用处注明「已被 X 取代/补充」。
- **事故案例（2026-12-23 09:11）**：有人复跑 `emu1_boot.ps1`（多设备场景未带 `-s`）把 EMU-1 的 **69 s 冷启动原始记录覆盖成 9 s 热态无效数据**；队长已 `git checkout` 恢复原文。此案例即本节规则的由来。
- 判定表/看板/简报引用证据时，只指向原始文件路径与行号；**热态/复跑数据与冷启动原始数据不得混写**，口径（冷启动/热启动/翻译层/真机）必须随数据一起登记。
- 本节为登记性规则，不改变 §2.5/§3.3 等既有登记表的填法；执行人违反时由队长按 git 历史恢复并登记。

---

## 6. R4 后续：dlopen 语义与模拟器边界（t15，2026-12-23）

R4 探针（repo@1e0e26a）证明 arm64 翻译可执行但仅 uid=2000 shell 域功能口径；t15 用最小 APK 在**应用进程**补测（模拟器 emulator-5554，证据 `spike/evidence/S-2-EMU/APP-PROCESS-DLOPEN.md`）：

- **应用进程 dlopen 语义**：`System.loadLibrary("node")` → libnode（APK nativeLibraryDir）与 DT_NEEDED libnode 插件 dlopen **全绿、无需 shim**——shell 域的 `__android_log_print` 缺陷不迁移（t9 libnode 的 DT_NEEDED 已含 liblog.so）。`node::Start()` 进程内 rc=0，插件 `hello()==world`。
- **静态 arm64 SIGSEGV(139) / 动态 PIE 正常**：静态 arm64 执行体在翻译桥下段错误，**必须动态 PIE**（R4 判定 B 的补充，真机同此判据）。
- **标准形态插件在应用进程同样失败**：不 DT_NEEDED libnode 的插件 `cannot locate symbol "napi_create_function"`（与 shell 域一致）——`DT_NEEDED: libnode.so` 是硬规范，构建期断言（`engine/tools/hello-addon/build-addon.ps1` 强制 `-lnode`）。
- **打包硬断言**：libnode 的 `libc++_shared.so` 依赖 APK 必须内嵌（否则应用命名空间 clns-* 解析失败：`library "libc++_shared.so" not found`）。
- **模拟器跑通 ≠ 验收**：以上只答 dlopen 语义；性能/功耗、16 KB 真机加载、OEM 保活、国产 ROM 杀进程仍只能真机回答（见真机验收清单）。

## 7. 总结果登记与状态

| 阶段 | 当前状态（2026-12-23 定稿时） | 设备接入后执行结果（空） | 证据目录 |
|---|---|---|---|
| §1 接入自检 | 未执行：无 arm64 真机；命令已在本机 x86_64 模拟器核过可用性（非结果） | [ ] 合格 ｜ [ ] 不合格，原因待填 | 见执行时归档 |
| §2.2 推入与哈希核对 | 未执行：无真机；两产物在构建机在位 | 待填 | `spike/evidence/S-2/`（建议 `runbook-push.txt` 等） |
| §2.3 H1–H6 | 未执行：无 arm64 载体/壳 | 待填（判定在 `spike/evidence/S-1/README.md` §5） | `spike/evidence/S-1/` |
| §2.4 S-2 步骤 1–6 | 未执行：无运行时载体/壳；t2 模拟器路线未落仓 | 待填（判定见本文件 §2.5.4） | `spike/evidence/S-2/` |
| §3 S-3（含追加项） | 未执行：前置 S-2 Go 未达，无壳；仅 S-3-PREP 静态/T101-PREP 主机 35/35 | 待填 | `spike/evidence/S-3/`（追加文件以 `s3-` 前缀） |
| §4 S-5 保活白名单 | 未执行：无壳/常驻开关/国产 ROM 真机；官方权限模板另未执行 | 待填 | `spike/evidence/S-5/`（建议 `runbook-` 前缀） |

*RUNBOOK 完 · 状态：🧾 未执行模板，无任何真机测值；不预填 Go/No-Go，不替用户拍板。设备/运行时入口到位后按 §0 顺序执行并只回填原始证据。*
