# S-3 · 宿主行禁用清单 · Evidence

> **状态：🧾 模板 · 待执行（尚无实测证据）** · 建立 2026-12-22 · 模板维护：文档/QA（docs2）
> 对应手册：[`spike/S-3-host-disable-list.md`](../../S-3-host-disable-list.md) · 前置：[S-2 evidence](../S-2/README.md) 判 Go
> **填写规则**：`（待填）` 一律替换为实测值/实际命令；原始输出存本目录后再写判定。未执行前不要勾选 Go/No-Go，不要把候选清单当结论。

## 1. 目的

回答：**dsh-official-bundles / profile 里哪些插件行假设桌面宿主（pty、sqlite native、sharp native 等），在手机上必须禁用、需适配或可保留？禁用后引擎能否正常启动，每个被拦插件是否给调用方语义化错误？**

本记录必须产出：
- 一份可枚举的**全量插件清单**及逐项分类表（插件名 → 原因 → 错误码 → 补丁/适配状态）。
- 必需禁用 / 可选保留 / 需桥接（需适配）三类结论；其中 **pty、sqlite、sharp 三类宿主行必须各有明确结论**。
- 错误语义化证据：被拦插件被调用时 Web 前端拿到可读错误，不白屏。
- 禁用清单落进 profile 模板后的 S-2 主流程回归结果。
- 清单定稿写入 `docs/host-disable-list.md`（手册口径：M1 T103 输入；plan §2 S-3 另要求结论落入 T101 的 `bundle-mobile/cordis.patch.yml` 并注明每行原因——两者都要回填）。

| 记录元信息 | 值 |
|---|---|
| 执行人 | （待填） |
| 执行日期（起止，ISO 8601 含时区） | （待填） |
| S-2 基线 | S-2 结论 Go，证据 commit `（待填）`；引擎基线 commit/日期 `（待填）` |
| 代码基线 | repo commit `（待填）`；壳/测试 harness commit `（待填）` |
| 最终结论 | （待填：Go / No-Go / 部分通过待补测） |

## 2. 环境（设备 / NDK / 引擎版本）

> 与 S-2 同机时可引用 S-2 的环境记录并注明“复核无变化”；换机/换引擎必须重填。

### 2.1 前置核验

| 前置 | 核验方式 | 实测结果 |
|---|---|---|
| S-2 已判 Go（引擎裸跑上游 `0.3.0-rc.4` 成功） | S-2 结果与证据 | （待填） |
| 设备可用且与 S-2 同基线 | `adb devices -l`、`getprop` | （待填） |
| profile 可全量启用作为起点；有办法回切禁用集 | 实际方式填下 | （待填） |

### 2.2 被测设备与工具链

| 字段 | 实测值 |
|---|---|
| 设备型号 / Android 版本 / API level / ROM 构建号 | （待填） |
| ABI / WebView Chromium 版本 | （待填） |
| 设备类型（真机 / 模拟器）与是否 root / 壳 debug|release | （待填） |
| NDK（libnode 同源版本）/ JDK / adb | （待填；当前环境 JDK 21.0.13.1+2、NDK r30、adb 1.0.41，以实测为准） |

### 2.3 引擎与插件基线

| 字段 | 实测值 |
|---|---|
| 引擎版本 / pin commit | dsh `0.3.0-rc.4`；commit `（待填）` |
| libnode 产物 / profile | `engine/prebuilts/…`（sha256 `（待填）`）；profile `dsh-mobile` 或全量测试 profile `（待填）` |
| 补丁状态 | S-3 对照的补丁集合及编号 `（待填）`；已知 09-sharp-wasm-android 等在补丁池，是否已打以实测为准 |
| 插件枚举来源 | 来源包/清单文件/commit `（待填）`；采集命令见 3.2 |
| 全量启用方式 | （待填：实际 profile 文件/配置键/命令；执行后把实际用于启用的清单存 `full-enable-profile.txt`） |
| 被拦插件错误码约定 | （待填：执行后填实际语义化错误码，例如占位约定 `HOST-UNSUPPORTED`，不是既成结果） |

## 3. 执行命令

> 约定：`<PKG>`=applicationId，`<OUT>`=`spike/evidence/S-3`，`<PID>`=`pidof '<PKG>:engine'`。下例 PowerShell；实际命令与参数原样回填 §4。S-3 的启用/禁用操作按壳 harness 实际入口执行（执行后写明，不臆造 CLI 参数）。

### 3.1 环境取证与日志采集基线

```powershell
adb devices -l
adb logcat -c
adb logcat -v threadtime | Tee-Object -FilePath spike/evidence/S-3/logcat-full-enable.txt   # 操作完 Ctrl+C
```

### 3.2 步骤 1 · 枚举：全量启用并逐启动记录

1. 记录枚举来源：从引擎安装目录/上游 bundle 清单列出全部插件行（按实际包名与行 ID），保存原始清单 `plugin-inventory.txt`。
2. 在测试 profile 中全量启用 bundle（记录实际启用方式与 diff）；冷启动引擎，保存完整启动日志、告警、退出码、崩溃/tombstone（如有）。
3. 对全量启动失败或可疑的行，用分组/二分/逐行禁用的方式隔离到单个插件，每组或每插件独立启动并保存日志 `plugin-<名>-boot.log`。一次启动的日志与结论不得套用到另一插件。

```powershell
# 示例：采集 :engine 启动阶段日志（触发启动后执行）
adb logcat -d -v threadtime --pid=<PID> | Tee-Object -FilePath spike/evidence/S-3/full-enable-boot.txt
adb shell run-as <PKG> ls -la files/dsh-home/profiles/<测试 profile>   # debug 构建可读；记录实际启用清单
```

记录点：枚举总数、每个插件行的包名/行 ID、全量启用时现象（启动崩溃/启动阻塞/运行调用报错/仅告警/正常）。

### 3.3 步骤 2 · 分类：逐插件填表

按证据分到三类（可多标签但需给主分类）：

- **必需禁用（disabled）**：桌面专属（pty 终端、桌面文件、Computer Use macOS/Windows 等）→ 禁用 + 语义化错误码（如 `HOST-UNSUPPORTED`，实际码待执行确认）。
- **需适配/桥接（patched 或待桥接）**：手机可用但需适配（如 sharp → wasm 补丁 09，以实测为准）；或需原生桥（文件选择器等）。
- **可保留（enabled）**：手机可用。

逐插件记录表（行数按枚举结果扩展；**pty、sqlite native、sharp native 三类必须各至少有一行落到明确结论**）：

| 插件名（包名/行 ID） | 承担能力（pty/sqlite native/sharp native/其他） | 全量启用时现象 | 证据文件 | 分类（disabled/patched/桥接/enabled） | 原因 | 错误码（被拦时） | 补丁/适配状态 | 复核启动结果 |
|---|---|---|---|---|---|---|---|---|
| （待填） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） | （待填） |

**plan §2 S-3 的必查候选起点**（来自读 `bundle/web-app/cordis.patch.yml` 0.3.0-rc.4 的已知起点；**是待逐行核对的候选，不是已判定结果**，实际行名/增删以枚举为准）：

| 候选域 | 已知线索 | 手机侧要回答的问题 | 实测分类 |
|---|---|---|---|
| `open-in-app` + `ui-open-in-app` | 探测桌面应用 | 是否需禁用或改为 Android Intent | （待填） |
| `shared-texture` | 桌面纹理桥 | 手机无此桥，禁用后其他预览是否正常 | （待填） |
| `terminal-controller` + `dsh-terminal*` | pty / native | 属于 pty 宿主行：禁用/替代？错误是否可读 | （待填） |
| `desktop-product-telemetry` + `product-analytics` + `otel` | 禁遥测 | 是否全部禁用；有无残留上报 | （待填） |
| `job-controller` / `schedule` | AD-8 用 App 侧 TriggerHub | 禁用后调度相关 UI/调用是否报可读错误 | （待填） |
| `file-upload` / `workspace-files`、`directory-picker` | Android 无原生 picker：改 browse 或桥到原生选择器 | 归入需桥接还是禁用+替代 | （待填） |
| `cua*` + `computer-use` | 0.3 默认开启，必须显式关 | 是否彻底禁用；调用时返回什么 | （待填） |
| `plugin-inventory` / `mcp-*` | 评估保留度 | 手机可用性结论 | （待填） |
| `code-runtime-worker`、`office*`、`harness-dev-context`、`script-realm-iframe` | 需逐行评估 | 各自分类与原因 | （待填） |
| SQLite native 相关行 | 手册点名的三类之一（具体包名以枚举为准） | native 模块是否可加载；否则禁用/改 wasm 等 | （待填） |
| sharp native 相关行 | 手册：sharp → wasm 补丁 09 已 covers（待实测确认） | 打补丁后能否转换图片；patched 证据 | （待填） |

### 3.4 步骤 3 · 错误语义化验证

1. 应用候选禁用清单后，在 Web 前端触发每个被拦插件的调用入口（记录入口/操作路径）。
2. 保存前端表现（截屏/录屏）、能力桥/控制通道返回的错误载荷（脱敏）、引擎日志。判据：调用方拿到可读错误（含语义化错误码与说明），页面不白屏、引擎不崩。

```powershell
adb shell screencap -p /sdcard/s3-error-<插件名>.png
adb pull /sdcard/s3-error-<插件名>.png spike/evidence/S-3/
```

### 3.5 步骤 4 · 回归：清单落入 profile 模板后复跑 S-2 全流程

1. 把定稿禁用清单写入 profile 模板（记录 profile 文件 diff/commit）；重新安装或清空后首次启动，确认模板生成带清单。
2. 复跑 S-2 步骤 3–6（引擎拉起、签名入口握手 + 主链路、后台存活、kill -9 恢复），保存回归记录 `s2-rerun.txt`。任何回归失败记 §6，不带病判 Go。

## 4. 原始输出

> 原始文件存本目录；以下全部为待填占位。

### 4.1 证据文件清单

| 文件（本目录） | 产生步骤 | 内容 | 状态 |
|---|---|---|---|
| `plugin-inventory.txt` | 3.2 | 全量插件枚举原始清单（来源/commit 注明） | （待填） |
| `full-enable-profile.txt` / `full-enable-boot.txt` | 3.2 | 全量启用配置与启动原始日志 | （待填） |
| `plugin-<名>-boot.log` | 3.2 | 逐插件隔离启动日志 | （待填） |
| `disable-list-draft.md` | 3.3 | 禁用清单初稿（供落 `docs/host-disable-list.md`） | （待填） |
| `error-<插件名>.png` / `error-payloads.txt` | 3.4 | 错误语义化截屏与错误载荷（脱敏） | （待填） |
| `s2-rerun.txt` | 3.5 | 应用清单后的 S-2 回归记录 | （待填） |
| `profile-template-diff.txt` | 3.5 | profile 模板改动 diff | （待填） |

### 4.2 关键摘录（执行后粘贴，注明来源文件与行号）

**全量启用首轮启动结果（枚举总数、失败/告警行）：**

```text
（待填）
```

**pty / sqlite native / sharp native 三类宿主行结论摘录：**

| 类别 | 命中的插件行 | 现象证据（文件:行） | 结论 |
|---|---|---|---|
| pty | （待填） | （待填） | （待填） |
| sqlite native | （待填） | （待填） | （待填） |
| sharp native | （待填） | （待填） | （待填） |

**错误语义化实测（每类被拦插件至少一例）：**

```text
（待填：请求入口、返回错误码/可读文案、前端截图文件）
```

## 5. 判定（Go/No-Go 及阈值）

### 5.1 阈值与实测对照（手册口径）

| # | 验收项 | 阈值 / 判据 | 实测 | 达标？ |
|---|---|---|---|---|
| 1 | 禁用清单成表 | 表含：插件名 → 原因 → 错误码 → 补丁/适配状态；枚举清单每项有分类，无悬空未定项 | （待填） | （待填） |
| 2 | 带清单启动正常 + 三类各有结论 | 应用清单后引擎正常启动到 WebUI 可用；pty / sqlite / sharp 三类宿主行各有明确结论及证据 | （待填） | （待填） |
| 3 | 错误语义化 | 被拦插件被调用时调用方拿到可读错误/错误码，不白屏、不崩引擎 | （待填） | （待填） |
| 4 | 清单落仓 | `docs/host-disable-list.md` 已写入（插件名→原因→错误码→适配状态）；plan 口径另需回填 T101 的 `bundle-mobile/cordis.patch.yml` | （待填：路径+commit） | （待填） |
| 5 | S-2 回归 | 清单落进 profile 模板后 S-2 主流程复跑通过（拉起/握手/存活/恢复） | （待填） | （待填） |

> 口径备注：手册通过标准为第 1–2 项（并在通过标准中要求写入 `docs/host-disable-list.md`，即第 4 项）；第 3 项来自手册 Go/No-Go 定义与步骤 3；第 5 项来自手册步骤 4。plan §2 S-3 还要求三张表（必需禁用集 / 可选保留集 / 需桥接集）落进 T101 bundle-mobile，按补充输出登记，不替代手册验收。

### 5.2 判定规则

- **Go**：清单可枚举且分类完整，带清单启动正常，pty/sqlite/sharp 三类各有结论，错误语义化可读不白屏，S-2 回归通过，`docs/host-disable-list.md` 落仓。
- **No-Go**：带清单仍无法正常启动/被拦插件导致白屏或引擎崩溃且无可行规避；或关键类别无结论即宣称通过。
- **部分通过/未完成**：测试设备/入口未覆盖的项如实记录，不得判 Go。

### 5.3 结论

- [ ] **Go**
- [ ] **No-Go**
- [ ] **部分通过 / 未完成（待补测）**

结论摘要（只引用 §4 实测）：（待填）

判定人 / 日期：（待填）

回填清单：[ ] `docs/host-disable-list.md` 已提交（commit `（待填）`）· [ ] 更新 `spike/README.md` 状态表 · [ ] 写 `spike/S-3-result.md` · [ ] T101/T103 输入已交接。

## 6. 遗留问题

| 编号 | 遗留问题 / 偏差（含未测项） | 影响 | 归属（任务/人） | 关闭条件 | 状态 |
|---|---|---|---|---|---|
| S3-01 | （待填） | （待填） | （待填） | （待填） | 待处理 |

补充记录：
- 未覆盖插件/入口及原因：（待填）
- 需桥接项的后续任务映射（如文件选择器、TriggerHub）：（待填）
- 补丁依赖：sharp → wasm 等若依赖补丁，注明补丁号、版本重锚状态与实测结果。（待填）
