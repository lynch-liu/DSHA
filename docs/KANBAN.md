# DSHA 任务看板（KANBAN）

> 更新时间：2026-12-24 20:20 · 维护人：lead · 多 agent 并行开发唯一事实源
> v31：**用户 20:17 拍板 A/B/C 并指示 AgentTeams 开工** → 新建团队 `dsha-m2a`（4 名成员 + 队长收口）。**A 窄**：FR-CAP-5 在 alpha-2 只取「选择器默认可读 + 手输路径打开」，树 URI→真实路径留后续；**B 降**：体检页出口降为本机 1 ROM 通过 + 其余登记（DoD `:668` 的 4 ROM 属机型矩阵）；**C 是**：内存出口只收「口径修订 + 基线复测」（红线用 PRD `:582` ≤1.2GB 峰值，350/300MB 降为观测基线），真治理另开卡。同时**订正 D-10 原 `:60` 的错误绑定**：`t76`（execHosts）**不是** 14 工具真实化的前置——`plugin-device/index.js:269` 走 `ctx.tools.register()` + `DSH_BRIDGE_FD`，该包 grep `execHosts` 零命中；两卡可并行。alpha-2 六条判据表落 `docs/decisions/D-10-compat-floor-and-m2-revision.md`（含 `CapabilityHub.kt:91-100` 桩自报 ok=true ⇒ **当前 14/14「通」是假的**）。开工顺序 `t76 → t73 → t78 → m2a-tools → m2a-keepalive`（t74/t75 不进出口）。**纪律沿用 m01167**：成员不得自行 build/装机/git 提交，副作用统一队长串行。
> 设备：d25353bb（**真机** OnePlus 7T Pro / HD1913 / Android 12 / API 31 / qcom arm64；v27 及以前误记「arm64 模拟器」，历史 S-2-EMU 证据另属 `emulator-5556`）· 引擎端口 `--port 0` 每次轮换 · 当前 APK `repo/android/build/shell-t77.apk`（213,177,401 B · sha256 `1AB94EC28261B02F…`）· payload sha `1cae666db2211afb`（设备解包目录 `files/engine-1cae666db2211afb`）
> v30：**用户 19:35 两项拍板已落档**——① **D-4 追认**：兼容性下限维持 **Android 12 / API 31**，并新增硬约束「高 API 能力不得靠抬 minSdk，必须运行时门控 + 优雅降级」（FR-CAP-4 是项目内唯一条目，PRD `:406`/DoD 已加注）；② **D-10：M2 定义修订**，PRD §11 原 M2 单行拆为 **M2a 载荷与工具面真实化**（组合层 execHosts + 14 工具从桩转真 + 保活与体检 + FR-CAP-5 + t73/t74/t75/t78 + 内存治理；出口 **alpha-2**；现有 API 31 真机即可全验，**无新硬件依赖**）与 **M2b Shizuku/ADB 增强 + 后台屏**（FR-SHK-1..5 + FR-CAP-4；出口 **beta-1**；Android 14+ 与多厂矩阵是它的进入条件）。登记 `docs/decisions/D-10-compat-floor-and-m2-revision.md`、出口盘点新增 §0.5 逐项归属（**达成计数不变：M2a 0 达成/2 部分，M2b 0 达成**）。**本轮只改文档口径，未开工——开工时点等用户指示。**
> v29：**t66 改判 PASS（真机 UI 端到端，19:13）**——黑屏真因不是 t63 bridge / t64 CSP，而是 `MainActivity.kt:88-89` 缺 LayoutParams 使 WebView 高 0（`ea207cb` t32 引入的回归）；修复出包 `shell-t77.apk` 后首屏真渲染（nearBlack 3.0%、WebView `0,86-1440,2731`），点「添加工作区」→ browse 列表 → 进子目录 → 打开 → 芯片变「WeiXin」、composer 可见。新增 **t78**（picker 默认 home 解析 `/data` → EACCES，已有像素证据）；§四 加入「像素面验收口径」硬要求。
> v28：**M2 出口盘点落仓 `docs/M2-exit-review.md`**——按 PRD §11 L649 逐条判 → **M2 ❌ 未满足**（FR-SHK-1…5 与 FR-CAP-4 代码级 0 命中，保活 ◐、体检 ❌，beta-1 与「能力对齐 DSH-Android」不成立：14 条工具在 `CapabilityHub.kt:91-100` 仍是 dev stub）；本轮 t69/t71/t72 属 **M1** 连接层，不折算 M2
> v27：t71 探针定位 + t72 冒烟 → **t69 判 PASS**（口径修正：`/api` 是 POST-only RPC 通道，GET 404 为设计行为）
> v26：D-8 项目名统一为 DSHA（commit 56898ee）；引擎 profile 名 `dsh-mobile` 为技术标识符保留

## 一、当前进展

### M0（收口）— ✅ 完成
- 开发桥真 Host 判定 Go（t19/S-1）；原生模块 arm64 翻译层缺口明确（node-pty/sharp ERR_DLOPEN_FAILED，node:sqlite 可用）
- 权限行激活修复（t63）：`cordis.patch.yml` 改扁平 id-addressed 条目（applyPatches 语义核实：`- patch:` 包裹格式无效，非插入条目按 id 整体替换 target）
- shell-t63.apk（213,169,209 B）装真机验证：权限错误消失，SPA 完整挂载（标题/侧栏/hero/composer 全在）

### 真机验证发现的新缺口（t63，2026-12-24）
| # | 缺口 | 根因（t65 定位 → t71 修正归因） | 状态 |
|---|------|------|--------|
| G1 | ~~设备引擎 `/api/*` REST 全 404（带 token 后 401 → 会话 cookie 后 404）~~ | **误判**（t71 证伪）：`/api` 是 POST-only RPC 通道（`rpc-host.js:169-176`：非 POST 直接 404），t65/t69 用 GET 探测故全 404；网关与路由在位且已激活 | ✅ t72 修正口径 PASS（POST `ok:true` ×4） |
| G2 | ~~WS mux `/api/remote.mux` 不可达~~ | 同 G1 的探测口径问题；换口径后握手 101 | ✅ t72 PASS（ws101=True） |
| G3 | ~~工作区选择器点击无反应~~ | 真因 = **壳层 WebView 高 0**（`MainActivity.kt:88-89` `addView` 无 LayoutParams，LinearLayout 默认 WRAP_CONTENT）⇒ 页面在跑但零像素；t77 修复后 t66 端到端走通 | ✅ t66/t77（19:13 真机） |
| G4 | ~~MainActivity.kt:163 CSP 引号 bug~~ ✅ t64 修复（directive/meta 分离 + 响应头只放 directive 值） | 真机 console error=0 | ✅ 已验证 |
| G5 | ~~WebView localStorage=null（opaque origin）~~ ✅ t67 修复（domStorageEnabled=true） | localStorageType=object、rehydration 错误清零 | ✅ 已验证 |

**t65 关键证据**：profile patch 行格式正确、android-device/android-shell 均激活（logcat 实证 14 工具注册）；`node-runner.sh` 头注自述 "proof-of-capability payload only, NOT a shipping payload"。与 t63 不同族（t63 是行格式 bug，已修）。

### 已验证可用
- SPA 首屏**真渲染**（t77 后 WebView `0,86-1440,2731`、nearBlack 3.0%、meanRGB 200/200/200；t63 时代「软渲 WebView149/411x914」口径作废）、console error=0、引擎 RSS ~262MB、domContentLoaded ~12.6s

## 二、接下来的开发计划

```
M1 收尾（已闭）        M2a 并行面（D-10 拆分后）
├─ t64 ✅ CSP 引号修复  ├─ t69 ✅ 连接层验收（t72 修正口径 PASS）
├─ t65 ✅ 连接层诊断    ├─ t66 ✅ 选择器 E2E（t77 修复后 PASS）
├─ t67 ✅ opaque-origin ├─ t71 ✅ 引擎内探针定位（口径工具）
├─ t72 ✅ 冒烟脚本落盘  ├─ t73 壳侧 background start（新）
└─ shell-t71.apk 现役  ├─ t74 壳侧 home 层增量同步（新）
                       ├─ t76 组合补 execHosts 提供端（新）
                       ├─ t77 ✅ 壳层 WebView 0 高度（已修）
                       ├─ t78 picker 默认 home 解析 /data（新）
                       ├─ M2a 工具面真实化+保活体检（D-10）
                       └─ M2b FR-SHK + 后台屏（需 Android 14+）
```

关键判断更新（t71 推翻 t65 的载荷级归因）：换 T101/T102 完整组合载荷后，引擎内探针实证 api 纤维**全部 ACTIVE**（`typert-loader` #60、`TypertGatewayService` #61/#211/#212、`WebServer` #85、`registerWebCarrier` #111、`RemoteAccessService` #121/#144，零 FAILED），主机与设备同构；t65/t69 看到的 404 出自探测方法本身——用 GET 打 POST-only 通道。⇒ 载荷层无需修补，M2 连接面已打开。t65 的格式结论（扁平 id-addressed 条目）仍有效。

## 三、任务看板（可并行）

| 任务 | 写域（互斥） | 依赖 | 验收 |
|------|------------|------|------|
| t64 ✅ CSP 引号修复 | `repo/android/src/com/dsh/shell/MainActivity.kt` | 无 | console 无 CSP meta 错误 ✅ |
| t65 ✅ 连接层诊断 | 只读；产出 `repo/docs/t65-connection-diag.md` | 无 | 根因定位：载荷级非 patch 级 ✅ |
| t67 ✅ opaque-origin storage | `repo/android/src/com/dsh/shell/` | 无 | localStorage 非 null ✅ |
| t69 ✅ 连接层验收换载荷 | 设备验证（T101/T102 完整组合载荷出包 + REST/WS 冒烟） | t65 结论 | **PASS**（t72）：`POST /api/models/catalog`、`/api/settings/describe`、`/api/session/list`、`/api/account/getState` 均 200 `ok:true`；WS mux 101；picker 端到端移交 t66 |
| t71 ✅ 载荷侧引擎内探针 | `repo/spike/tools/t71-probe/`、`repo/android/build.ps1`（`-ProbeT71`） | t69 首跑 FAIL | 定位「静默失败」不存在；根因 = 探测口径（POST-only）；证据 `repo/spike/evidence/T69-CONNECT/README.md` §9 |
| t72 ✅ 冒烟脚本修正口径 | `repo/spike/tools/t69-smoke/smoke-t72.ps1` | t71 | 连跑两次 PASS，落盘证据 + 可复现命令（§10） |
| t66 ✅ 选择器 E2E | 设备验证；产出 `repo/spike/evidence/T66-PICKER/` | t69 ✅、t77 | **PASS**（19:13 真机）：添加工作区 → browse 列表（Bluetooth/Lark/netease/update/WeiXin）→ 进子目录 → 打开 → 芯片变「WeiXin」、composer 可见；10 张截屏 + dumpsys + uiautomator 落 `raw/` |
| t73 壳侧 background start | `repo/android/src/com/dsh/shell/`（启动路径） | t72 首跑 FAIL 记录 | 屏灭/锁屏（无前台）也能起引擎并出 entryUrl —— 现需先点亮屏幕，M2 无人值守前置 |
| t74 壳侧 home 层增量同步 | `repo/android/src/com/dsh/shell/EngineInstaller.kt:163-230` | 无 | 载荷 `files/dsh-home/` 非 profiles 内容随 APK 更新（现仅首启一次性迁移，`.home-migrated` 标记后不再同步） |
| t76 组合补 execHosts 提供端 | `repo/files/`（bundle/profile 层 `cordis.patch.yml`）+ 装载复验 | t71 读数 | 17 条 `MISSING=[execHosts]` 转 ACTIVE；`tool-fs`/`tool-fs-search`/`skill-filesystem`/`agent-instructions`/`LocalFileReferenceService` 在设备上真能调用（RPC 实证，不看探针自报） |
| t77 ✅ 壳层 WebView 0 高度 | `repo/android/src/com/dsh/shell/MainActivity.kt` | t66 首跑 BLOCKED | `root.addView(webView, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))`；复验判据 ①–⑤ 全中（`T66-PICKER/README.md` §⑦/§⑧） |
| t78 picker 默认 home 解析 | `repo/files/`（profile 层）或上游 `dsh-host-directory-picker-*` | t66 像素证据 | 打开选择器即列 `/data` → EACCES；应落可读目录（`/storage/emulated/0` 或 app 外部目录）；同因还包括 `workspace/initializeDefault` 报 `system Documents directory is unavailable on android` |
| docs v6 快照 | `repo/docs/`（M1-readiness 增量） | t69 ✅ | 看板与仓一致 |

并行规则：写域互斥；设备验证串行（同一模拟器单写者）；诊断与修复分离（t65 只读不写）。

## 四、风险与口径

- **16KB 页边界**：PAGESIZE=4096 是 x86_64 宿主页口径，arm64 真机 16KB 加载未测（RD-12），不得读作已了结
- **t19 证据口径**：S-1 的 API 200 全部来自 host 引擎（开发桥）；设备引擎 API 面自 t72 起为**已验证区**（G1/G2 转 ✅，同端口同 token 口径下 POST `ok:true`）
- **`/api` 探测口径（t71）**：`/api` 是 POST-only RPC 通道（`node_modules/@deepseek-ai/dsh-client-connection/lib/types/rpc-host.js:169-176`），GET 一律 404 且属设计行为。任何连接层验收必须 `GET /?token=` 取 `set-cookie` → `POST /api/<method>`；**GET 404 可留作回归标记，但不得作为挂载缺失的证据**
- **组合层缺 `execHosts` 提供端（t71 → t76）**：稳态 345 ACTIVE / 19 PENDING，其中 17 条 `MISSING=[execHosts]`（`tool-fs`、`tool-fs-search`、`skill-filesystem`、`agent-instructions`、`LocalFileReferenceService`）+ `scope` #270 `MISSING=[pluginMarket]`。**主机跑同一 `dsh-mobile` profile 得到同一批纤维名** ⇒ 载荷组合缺口，非 Android 专属。`execHosts` 的 API 目录项在 `@deepseek-ai/dsh-cordis-host-runner/lib/api-catalog.js:3241`，而组合里无 `cordis-host-runner` 行（`repo/files/` 与内层 patch 均无）⇒ 装载端缺件。影响 t66 目录列举与一切文件/搜索类验收
- **里程碑口径撞车（三个「M2」）→ 已按 D-10 修订（v30）**：PRD §11 的 M2 行已拆 **M2a（载荷与工具面真实化，出口 alpha-2）/ M2b（Shizuku/ADB + 后台屏，出口 beta-1）**，本板的连接层与工具面条目归 M2a，撞车消除；`docs/decisions/D-10-compat-floor-and-m2-revision.md` 为正式登记。原句：- **里程碑口径撞车（三个「M2」）**：本板「M2 并行面」= 连接层收口批次（t64–t76）；PRD §11 L649 的 M2 = Shizuku/ADB + 后台屏（判定见 `docs/M2-exit-review.md`，❌ 未满足）；根看板 v22「M2 四卡全收（t34/t35/t36/t37）」是卡号批次。行文须指名
- **载荷 patch 双层**：bundle 层实际生效的是 `node_modules/@deepseek-ai/dsh-mobile/cordis.patch.yml`（staging 内层比 `repo/files/bundles/dsh-mobile/` 权威副本旧 590 B：sha 前 16 位 `2154D0252450CD3E` vs `43216AE6D24210E1`）；改 patch 要认准内层，且 build.ps1 出包时先删后拷 `repo/files/dsh-home/profiles/dsh-mobile/` 覆盖 staging 同名文件（故设备看到真名 `dsh-profile-dsh-mobile`，staging 里的 `DSHA` 脏值是 D-8 改名脚本改构建产物留下的）
- **引擎可见性（t65 §5.2 已闭）**：引擎 stdout/stderr 经 t70 的 ControlChannel tee 落 `files/dsh-home/engine-stdout.log`；引擎内部激活态由 t71 探针件（cordis 插件 `@dsh-android/probe-t71`）写 `files/dsh-home/engine-probe.log`，`--dump-config` 在主机同树可复现
- **复跑口径**：t19 的 run-capture.ps1 出包后 HostUrl 换设备内 `:engine` 端口即闭合 APK 形态判定（已记入 t10 集成验收）
- **像素面验收口径（t77 教训）**：任何「UI 可用 / 真机 PASS」判定必须含**截屏非黑** + `dumpsys activity top` 里 WebView **非零高度**；`console errors=0`、`RPC ok:true`、CDP `Runtime.evaluate` 只证明后端。t33（`25ba929`）与 t64/t67（`6e73f53`）的「真机 PASS」正是在同一份坏布局上靠 console 口径通过、从未看像素
- **tap 坐标口径（t66）**：预览图 1391x3014 vs 设备 1440x3120（系数 1.0352），**目测比例可偏 >800px**（「打开」目测 y≈1663、实测中心 (293,2498)）；须先用 `System.Drawing` 扫像素取 bbox 再 tap。web 无障碍树默认不展开（`uiautomator` 只见壳层 11 节点）
- **RPC 鉴权口径（t66）**：`GET /?token=` → `set-cookie: dsh-auth-<…>` → 带 Cookie `POST /api/<method>`；**没有 `workspace/list`**（实测 `not found`），可用方法清单见 `T66-PICKER/README.md` §⑧
- **端口/token 轮换**：设备引擎每次启动 `--port 0` 随机端口、token 随之轮换——复测必须从**当次 logcat 的 entryUrl** 取端口与 token（t65 实测：沿用旧端口得到 connection refused）
