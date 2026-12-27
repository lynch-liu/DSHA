# D-10 决策登记：兼容性下限追认（Android 12 / API 31）+ M2 里程碑定义修订（拆 M2a / M2b）

| 项 | 内容 |
|---|---|
| 决策编号 | **D-10**（顺延 D-9 批次登记；同步写入 PRD §4.6 决策登记表） |
| 2026-12-27 补注 | **其中兼容下限相关口径已被 D-11 取代（安卓14/34）**，见 D-11-min-sdk34-and-lan-access.md |
| 状态 | **✅ 已由用户拍板（2026-12-24 19:35）**：原话「先记录一下我的决策，项目兼容性将支持最低到安卓12，另外M2进行修订，按照你推荐的想法来。做完之后先别急着开工，等我指示」 |
| 决定的问题 | ① 兼容性下限是否变动 → **不变，维持 Android 12 / API 31**（对 D-4 的再确认，并首次明确「高 API 能力不得靠抬 minSdk 实现」这条硬约束）；② PRD §11 的 M2 把两条**依赖面不同**的工作捆在一个里程碑里 → **拆为 M2a / M2b** |
| 修订口径来源 | 「按照你推荐的想法来」——拆分方案、进入条件与 alpha-2 出口由队长（lead）提出，用户采纳；本文件即该推荐口径的正式登记 |
| 生效方式 | **只改文档口径与排期语义，不启动实现**。开工时点等用户指示（用户原话「做完之后先别急着开工，等我指示」） |
| 边界 | 不动代码、不动 APK/出包脚本、不改 FR 编号与优先级、不改写历史证据；被移动的只是 FR 所属里程碑与出口档位，判据实质内容不变 |

---

## ① D-4 追认：兼容性下限 = Android 12（API 31）

- **再确认**（2026-12-24 19:35，用户）：项目兼容性**最低支持到 Android 12（API 31）**。与 2026-12-23 的 D-4 拍板一致，因此既有口径全部维持有效：PRD §3 非目标 `:106`（不支持 Android 11 及以下）、§4.6 `:287`、AD-9 `:203`、Q-6 `:639`、DoD `:676`（真机矩阵 Android 12–16 × 5 厂 ≥8 台）、`docs/RUNBOOK-device.md:4`/`:667`、`docs/M1-readiness.md:245`。**不上抬、也不下探。**
- **本次新增的硬约束（D-4 此前未写死的一面）**：`minSdk` 固定 31 ⇒ 任何只在更高 API 级别可用的能力，**不得**通过抬高 minSdk 来获得，必须走**运行时 API 门控 + 优雅降级**。项目内当前唯一一条是 **FR-CAP-4 后台屏（PRD `:406`，Android 14+）**：在 API 31–33 设备上必须给出可见原因（`lastDisplayError`）并以非虚拟屏路径继续工作，而不是把安装门槛抬到 34。已据此在 PRD `:406` 与 DoD `:666` 就地加注。
- **推论（对采购与排期的影响）**：Android 14+ 机型是 **M2b 的进入条件**，不是全项目的进入条件。这解除了「手上只有一台 API 31 设备 ⇒ 整个 M2 停摆」的错误绑定（该误绑定是本轮盘点暴露的口径问题之一，见 `docs/M2-exit-review.md` §0.2）。

## ② M2 拆分：M2a 载荷与工具面真实化 / M2b Shizuku·ADB 增强 + 后台屏

### 为什么拆（推荐依据，三条）

1. **依赖面不同**：原 M2 内容里，FR-SHK-1..5 与 FR-CAP-4 依赖 Shizuku / shell 身份 / **Android 14+ 机型**；而 FR-CAP-5、保活与体检、以及「能力对齐」里的 14 工具真实化只吃**现有 Android 12 真机**。捆在一起 ⇒ 缺一种设备就卡住整段里程碑，且缺口的代价被误读为「M2 全部不能动」。
2. **口径撞车**：KANBAN 的「M2 并行面」实为连接层收口批次（t64–t78），与 PRD §11 L649 的 M2 不是同一批工作（已记 `docs/M2-exit-review.md` §0.2）。拆分后连接层与工具面归 **M2a**，撞车消除，历史证据的归属也清楚了。
3. **出口语义保持不变，只是下移一档**：beta-1 仍然要求「Shizuku 两条 shell 通道 + 后台屏可用」，改挂 M2b；M2a 新增中间出口 **alpha-2**，让不依赖 shell 身份的成果可以先出包、先被用户用上。

### 修订后的排期语义（PRD §11 落点）

| 里程碑 | 目标 | 出口 | 进入条件 |
|---|---|---|---|
| **M2a 载荷与工具面真实化（2–3 周）** | 组合层补 execHosts 提供端（t76）、14 项设备工具从桩转真（`CapabilityHub.kt:29-44` 声明 / `:91-100` 桩）、保活与重启策略 + 体检页、FR-CAP-5 工作目录端到端（含 t78）、壳侧 `files/dsh-home` 增量同步（t74）、息屏/锁屏冷启（t73）、出包树一致性（t75）、内存红线治理（D-9 ① 落点） | **alpha-2**：现有真机（`d25353bb` / HD1913 / Android 12 / API 31）上「工具面经 RPC 实测可调 + 息屏后可自恢复 + 工作目录端到端可用」，全程**无 Shizuku 依赖** | **无新硬件依赖，可立即开工**（开工时点等用户指示） |
| **M2b Shizuku/ADB 增强 + 后台屏（2–3 周）** | FR-SHK-1..5 全量、FR-CAP-4（按 ① 的硬约束做 API 34 门控 + 降级） | **beta-1**，能力对齐 DSH-Android 的 shell 侧部分 | 需 Android 14+ 机型（FR-CAP-4）、16KB page 机型（RD-12）、DoD `:676` 矩阵台数 |
| M3 / M4 / M5 | 不变（§7 引擎升级 / 入口·自动化·打磨 / 发布） | beta-2 / RC（公开测试 100 人）/ v1.0 GA | 不变 |

### FR → 新里程碑映射（逐条，判据不改）

| 条目 | PRD 行号 | 原属 | 现属 | 备注 |
|---|---|---|---|---|
| FR-SHK-1 内置官方 Shizuku APK 一键装（构建期哈希/签名校验） | `:462` | M2 | **M2b** | PackageInstaller，判据不变 |
| FR-SHK-2 Shizuku 开机启动（无线调试）指引 | `:463` | M2 | **M2b** | 文案与实际入口一致 |
| FR-SHK-3 自连 ADB（mDNS 配对/连接端口、SPAKE2、通知栏 RemoteInput 输码、`pm grant` 自取 `WRITE_SECURE_SETTINGS`、空闲 3 分钟断开、五态状态机） | `:464` | M2 | **M2b** | 判据不变 |
| FR-SHK-4 `DeviceShell` 统一入口（Shizuku 优先否则自连 ADB，结果标 `via …`） | `:465` | M2 | **M2b** | 判据不变 |
| FR-SHK-5 必需 Shizuku 的调用未就绪时显示卡片、就绪后自动继续 | `:466` | M2 | **M2b** | 与 FR-CAP-2 同机制 |
| FR-CAP-4 后台屏（虚拟屏） | `:406` | M2 | **M2b** | **加注**：Android 14+ 门控，API 31–33 走 `lastDisplayError` 降级；不抬 minSdk（D-4 追认） |
| FR-CAP-5 工作目录（`home` 子目录 / 外部存储，树 URI → 真实路径，prompt 前校验） | `:407` | M2 | **M2a** | t66 已真机 UI 端到端 PASS（19:13）；余 android home/documentDir 分支 = **t78** |
| 保活（`RestartPolicy`、后台 8h 耗电、FGS） | `:649` 第三项 / DoD `:664`、`:674`、`:677` | M2 | **M2a** | 现仅有前台服务 + 常驻通知（`EngineService.kt:41`、`:115`）；息屏冷启缺口 = **t73** |
| 体检（FR-PERM-4 `ReliabilityDoctor` `:454`、FR-DIAG-1..4 `:509-512`） | `:649` 第四项 | M2 | **M2a** | 不依赖 shell 身份 |
| 出口「能力对齐 DSH-Android」中**不依赖 shell** 的部分（14 工具真实化） | `:649` 出口列 / `:663` | M2 | **M2a** | 依赖 shell 的对齐项留 M2b |
| 出口「能力对齐 DSH-Android」中依赖 shell 的部分 | `:649` | M2 | **M2b** | beta-1 |
| D-9 ① 内存红线治理（RSS ≤300MB，实测 480–728MB，`M1-readiness.md:249`） | D-9 批次 | 「M2 backlog」 | **M2a** | 拆分后落点由模糊的 M2 明确为 M2a |

### 本轮做了什么 / 没做什么

- **做了（仅文档）**：新建本登记；PRD §4.6 决策表加 D-4 追认行与 D-10 行；PRD §11 M2 行改为 M2a/M2b 两行；PRD `:406` 与 DoD `:666` 就地加门控注记；`docs/M2-exit-review.md` 补决策记录与逐项归属；`docs/KANBAN.md` 升 v30 并把「里程碑口径撞车」条目改为已按 D-10 修订。
- **没做**：任何代码、出包、设备侧改动，M2a 任务卡的正式排期进计划树（等指示）。当前工作树只有 `docs/` 与本文件的差异。

## 已确认：开工与口径（2026-12-24 20:17 用户拍板）

User said (m01297): "「A 窄 / B 降 / C 是」，然后用AgentTeams创建团队开工"

| 编号 | 口径 | 内容 |
|---|---|---|
| **A 窄** | FR-CAP-5 在 **alpha-2 取窄口径** | 工作目录选择器默认落在**可读**目录、列表非空、能进能退 + 手输路径打开（t66 已证链路）；PRD `:407` 的「树 URI → 真实路径 + 每次 prompt 前校验」**不进 alpha-2**，保留为后续工作项，不搬其他里程碑 |
| **B 降** | 体检页在 **alpha-2 降为本机 1 ROM 通过 + 其余登记** | DoD `:668`「4 个主流 ROM」与 M2b 一样属机型矩阵依赖；alpha-2 只锁本机（OnePlus PHK110 / Android 12 / ColorOS），其余 ROM 在体检页与文档登记为未验 |
| **C 是** | 内存在 alpha-2 只收「**口径修订 + 基线复测**」，不收达标 | 真治理（载荷闭包 / WebView / native heap）另开独立卡；红线改用 PRD `:582` **峰值 ≤ 1.2GB**，350MB 冷启与 300MB 稳态**降为观测基线**（不作为阻断门禁）；新增「稳态 RSS 观测基线 ≈350–550MB（真机）」；判据 = 相对 `t31` 实测 481/539MB 不回退超 15% |

### § 订正（本文件原 `:60` 的错误绑定）

- 原句「`t76`（组合层补 execHosts，一次解 17 条 PENDING，**是 14 工具真实化的前置**）」**不成立**，现予订正。
- 依据：14 条 capability 工具由 `repo/js/packages/plugin-device/index.js:269` 的 `ctx.tools.register(definitionFor(d))` 注册，调用走 `DSH_BRIDGE_FD` 上的 `capability/invoke`（`:212`）/ `capability/cancel`（`:222`）；`repo/js/packages/plugin-device/` 全目录 grep `execHosts` **零命中**。
- 结论：**execHosts 只关乎 dsh 自带的引擎内置工具**（`tool-fs` / `tool-fs-search` / `skill-filesystem` / `agent-instructions` / `LocalFileReferenceService`，共 17 条纤维）。`t76` 与 `m2a-tools` 是**两块互不依赖的工具面，可并行**。同口径已同步到计划树 `t76` note。
- `docs/t65-connection-diag.md:119` 把这些缺口**并列**为「真问题另立卡」，无前置关系表述，不需订正。

### § alpha-2 出口判据（正式口径，取代 PRD `:651` 出口列的三个短句）

| # | 判据 | 证据口径 | 当前差距 |
|---|---|---|---|
| ① | **14 条 capability 工具逐条有真实副作用**（T104 清单 #1..#14，`capability/invoke` ok=true 且结果回到 WebUI 工具卡片） | 交叉验证：`file_write` 能被 `file_read` 回读一致；`screen_tap` 要有 uiautomator 节点变化；`clipboard_get` 与主机写入值一致。**不接受「RPC 没报错」作为证据** | `CapabilityHub.kt:91-100` 无条件返回 `ok:true` + `[dev stub] tool=…` ⇒ **现在的 14/14「通」是桩自己写死的** |
| ② | **引擎内置工具面补 execHosts**：探针 `MISSING=[execHosts]` 由 17 → 0 | 抽 `tool-fs`、`tool-fs-search`、`skill-filesystem` 三条**真调一次**（不得凭工具存在判通过） | 设备侧 345 ACTIVE / 19 PENDING；`scope#270 MISSING=[pluginMarket]` 需单独决定补齐或登记为可接受缺口 |
| ③ | **息屏后可自恢复**：灭屏+锁屏冷启能在有限秒数内拿到 entryUrl，或改为 foreground service / 显式触发并留 logcat | `adb shell input keyevent 26` + `wm dismiss-keyguard` 既有脚本口径，**连跑 10 轮全绿** | 现在直接 `Background start not allowed` + `OplusHansManager : freeze … scene: LcdOff`（t72 两轮 FAIL） |
| ④ | **工作目录端到端可用（窄口径 = A）** | t66 的像素面 + RPC 双证据模板 | t78：默认解析 `/data` → EACCES 空列表；`workspace/initializeDefault` 报 `system Documents directory is unavailable on android` |
| ⑤ | **保活与体检可用（体检口径 = B）**：`kill -9` 引擎后自恢复或 UI 一键重启 + 原因可见 | 存活/重启计时 + 体检页本机截屏 | 仅有前台服务（`EngineService.kt:41`、`:115`），无 RestartPolicy / watchdog、无体检页 |
| ⑥ | **内存口径修订 + 基线复测（= C）** | PRD 红线数字改定并重测三档，相对 481/539MB 不回退 >15% | `M1-readiness.md:249` 已拍「功能优先」但 PRD 数字至今未同步；300MB 按现状**数学上不可达**，不得写入出口 |

**不进 alpha-2 出口**：`t74`（home 层增量同步）与 `t75`（出包树脏改名清理）属调试效率与工程卫生，用户不可见，不作为阻断门禁。

### § 开工顺序（订正版）与团队分工

依赖关系（订正后）：`t76 ∥ m2a-tools ∥ t78 ∥ t74/t75` **互不依赖**；唯一硬依赖是 **`m2a-keepalive` 的自恢复部分吃 `t73`**（息屏冷启与重启策略是同一片 Oplus Hans / 前台服务问题，不能两人同时改 `EngineService.kt`）。

推荐串行顺序：`t76`（1–2d，改动面最小、一次解 17 条、把「改组合层 → 出包 → 装机 → 探针复验」链路跑顺，后续所有卡复用）→ `t73`（2–3d）→ `t78`（1d）→ `m2a-tools`（4–5d，**唯一可能失控的块**：先普通权限 6 条，再特殊权限 8 条）→ `m2a-keepalive`（2–3d）。合计 ≈**11–15 人日**，与 PRD 给 M2a 的「2–3 周」自洽。

团队：AgentTeams `dsha-m2a`（用户 20:17 指示开工）。分工：`payload-eng` → t76/t78/t75（组合层与出包树）；`shell-kotlin` → t73/t74/m2a-keepalive（壳侧 Kotlin）；`capability-eng` → tools-p1/tools-p2（14 工具转真）；`verifier` → 真机回归与 alpha-2 六条判取证；队长统一收口与提交。**写操作约束（沿用 m01167 的教训）**：各成员不得自行执行 `build.ps1`、`adb install`、设备侧写入或 git 提交；产生这些副作用的需求汇总给队长串行执行。
