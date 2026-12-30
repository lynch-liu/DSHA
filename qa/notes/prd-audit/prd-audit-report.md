# PRD 完整度审计报告（QA-T7）

- 任务：t9 [qa-t9] QA-T7 PRD 完整度审计（阶段 2）
- 审计对象：`repo/docs/PRD-DSH-WebUI-Android-v2.md`（v2.1，2026-12-29，452 行）
- 方法：逐 FR 核对 PRD 声明 vs 仓库实现证据（`android/src` 代码行 + `engine/` + `spike/evidence/` 真机实证文档），纯文档调研（D-QA-7），未触碰设备
- 配套交付：`fr-matrix.md`（FR 级覆盖矩阵，66 个 FR 条目）
- 生成：test-architect，2026-12-30

## 1. 总体结论

PRD v2.1 与仓库实现的**主体高度一致**：66 个 FR 条目中 52 个完全实证覆盖、8 个部分/代码级覆盖、4 个登记项、3 个缺失（PRD 已自标 ❌ 的 FR-DIAG-4/FR-DIAG-5/FR-SET-8，与 PRD 声明一致，无隐瞒）。**发现 5 条 PRD 与实现的实质偏差**（D-1..D-5，其中 D-1 即 D-QA-6 的 FR-ENG-2 插件清单脱节，已在 KANBAN 裁决），**6 条反向缺口**（实现存在但 PRD 未覆盖，G-1..G-6）。PRD 的 ❌/📝 标记总体诚实（R6 口径），但有 2 处 PRD 声明**高于实现实际能力**（FR-ENTRY-1 深链 host、FR-UI-3 设置页分区），需要修正 PRD 或补齐实现。

## 2. 偏差清单（PRD 声明 vs 实现）

### D-1【核心】FR-ENG-2 预装插件清单脱节（= D-QA-6，队长已裁决）

| 项 | PRD §5.2 | 实际（`android/build/preinstalled-plugins.json`，generatedAt 2026-12-30T14:04:20Z） |
|---|---|---|
| npm 插件数 | 9 | 8 |
| 缺失 | — | `@nanmicoder/dsh-agent-teams@0.1.34`、`dsh-help-me-to-ask@1.0.5` 均不在构建清单 |
| 多出 | — | `dsh-context@0.101.3`（PRD 9 清单未含） |
| 版本漂移 | dshmarket 1.89.1 | dshmarket 1.89.3 |
| 树规模 | 17,149 文件 / 138,026,061 B | 17,827 文件 / 138,979,343 B |
| 内置 @dsh-android/* | 4（未逐一列名） | android-shell、plugin-android-settings、**plugin-auto-approval**（新）、plugin-device |

证据：`android/build/preinstalled-plugins.json:7-78`。后果：按 PRD 口径写装机用例（dsh-agent-teams/dsh-help-me-to-ask 真机加载）必然 FAIL——这是**真实发现**，按 D-QA-6 裁决：spec 保持 PRD 口径，装机 FAIL 报用户 M3 裁决，不改 spec 迁就构建。

### D-2 FR-UI-3 设置页分区口径陈旧

PRD §5.1 FR-UI-3 写「设置页六区→七区（①权限 ②Shizuku ③引擎更新 ④LAN ⑤开机自启 ⑥诊断 ⑦自动化规则）」（t13+t19 口径）。实际 t71 壳 UI 2.1 重做后（`SettingsActivity.kt:23-39`）为**六组**：①权限 ②手机能力（五组开关，接 CapabilityStore）③Shizuku·ADB ④引擎 ⑤自动化 ⑥诊断；**LAN 开关移入 Shizuku·ADB 子页**（`:541` showShizukuPage 含 LAN）、**开机自启移入权限页**（`:236` BootAccess 行）、新增「手机能力」区（②，PRD 未描述）。PRD 的七区平铺描述已不反映实现，需回写 PRD 或在 spec 中注明实际分区。

### D-3 FR-ENTRY-1 深链 host 覆盖被 PRD 高估

PRD §5.5 FR-ENTRY-1 声称 `dshdroid://permissions`、`dshdroid://engine`、`dshdroid://diagnostics`、`dshdroid://web/settings`、`dshdroid://web/session/<id>` 五类 host + settings。实际 `DeepLink.kt:68-74` 仅解析 **session / page / settings / share / open** 5 个 host，未知 host 返回 null（不猜）。engine 管理页与诊断页经 **Activity extra**（`MainActivity.kt:63-64` EXTRA_SHOW_ENGINE_PAGE / EXTRA_SHOW_DOCTOR，`:181-182` 分发）而非深链 host 到达。`dshdroid://permissions` 仓库内无任何解析点。**按 PRD 口径写深链用例会命中「未知 host 无落点」**。建议：补齐实现或回写 PRD 为实际 host 集。

### D-4 FR-UI-5 三语键数陈旧

PRD §6 NFR 与 §5.1 FR-UI-5 写「311 键」。实测 `res/values/values-ru/values-zh/strings.xml` 各 **383 键**（三 locale 对齐，t18 基线 307 → 后续新增 76）。方向一致（zh 已不再是 en 回落），但数值陈旧，PRD 需更新。

### D-5 FR-ENG-7 工具面部分缺失

PRD §5.2 FR-ENG-7 列「dsh-help-me-to-ask、subagent-models 等预装插件可用」。实际 0.4 构建清单（preinstalled-plugins.json）**未含 dsh-help-me-to-ask**；billion-context（`docs/ARCHITECTURE.md:168`，ACP 代理 127.0.0.1:18787 就绪）与 subagent-models 在列。与 D-1 同源（构建清单差异），合并处理。

### 备注：代码注释 FR 编号漂移（非功能偏差）

代码注释使用 PRD v2.1 之外的旧编号：`FR-PERM-5/FR-PERM-7`（PRD 为 FR-PERM-1..4+7）、`FR-SHK-5`（PRD 为 FR-SHK-4 卡片）、`FR-SET-4`（PRD 为 FR-UI-4）、`FR-CAP-3` 在代码指 call registry（PRD FR-CAP-3 指授权卡）。属文档卫生问题，不影响功能，建议后续统一注释编号。

## 3. 反向缺口（实现存在，PRD 未覆盖）

| # | 实现 | 证据（文件:行） | PRD 覆盖情况 | 建议 |
|---|---|---|---|---|
| G-1 | **App 经验记忆**（app-notes）：设置页「手机能力」同层子页，`files/app-notes.json` 原子落盘，ControlChannel 暴露 GET/PUT /app-notes（token 门禁） | `AppNotesStore.kt`（壳 UI 2.1 移植 DSH-Android 口径）、`SettingsActivity.kt:34` | 无任何 FR 登记 | 补 FR 或登记为增强项 |
| G-2 | **allow-version 豁免开关**（t34）：壳写 profile compatibility.json，引擎侧按 `<pkg>@<version>` 精确豁免 engines.dsh gate | `EngineVersionExemption.kt`（原子写 temp+rename） | PRD 未登记 | 补 FR（影响升级门禁语义） |
| G-3 | **LAN 模式 App 内回环入口**（LanLoopbackRelay）：127.0.0.1:<port> 纯 TCP 中继到所选 LAN IP，解决 WebView origin 跨源 | `LanLoopbackRelay.kt:16-17` | PRD FR-UI-9 未提（只写引擎侧绑定） | 补 FR-UI-9 子项 |
| G-4 | **引擎更新检查节奏改版**：开启即检查（每次启动自动查 engine-latest.json，绝不下载）、不周期轮询（原「每日+±20% 抖动」取消）、failStreak 退避重试 | `EngineUpdateScheduler.kt:8-13`（注明 2026-12-28 用户拍板改版）、状态落 engine-update-scheduler.json | PRD §7.5 硬规则 3 仍为旧口径 | 回写 PRD §7.5 |
| G-5 | **Geofence 触发类型**：TriggerReceiver 处理 Geofence 事件（围栏进入/离开） | `TriggerReceiver.kt:31`、`TriggerHub.kt:196,412-413` | PRD FR-AUTO 表只列 TIME/NOTIFICATION/CHARGING | 补 FR-AUTO 或注明 |
| G-6 | **手机能力五组开关设置区**（CapabilityStore 接线）+ **磁贴状态刷新**（引擎 ready/stopped 文案） | `SettingsActivity.kt:33-34`、`DshWidgetProvider.kt:22-38` | PRD 设置页描述未含该区（同 D-2） | 随 D-2 回写 |

边界说明：`UiKit.kt`/`Strings.kt`/`ControlChannel.kt`/`CallRegistry.kt`/`DisplayOps.kt`/`ShellUserService.kt` 属基础设施（支撑 FR-CAP/SHK），不单列为缺口；`FloatingBallService` 长按 500ms 收起、`MainActivity` 授权弹窗子 WebView PKCE 属既有 FR 的实现细节。

## 4. 覆盖矩阵

见 [`fr-matrix.md`](fr-matrix.md)：66 个 FR 条目逐条列出 PRD 声明 / 实现证据（文件+行）/ 证据强度（实证|推断|缺失）。

统计：实证完全覆盖 52、部分/代码级 8、实证偏差 3（含 D-1 核心偏差）、缺失 3、登记项 4。

## 5. 开放项（与 PRD §9 一致，本审计未新增）

U-1 体积收口、U-3 回滚目检、U-5 TalkBack 全量、U-6 ru 冷启动、U-8 桥延迟、U-9 0.4 android 插件 engines 门禁复验（**与 D-1/D-5 相关：0.4 构建未预装 agent-teams/help-me-to-ask，14 工具/后台屏/Shizuku 在 0.4 未复验**）、U-10 冷启、U-11 版本号签名、U-12 安全模式、U-14 ARCHITECTURE 回写。本审计新增待裁决：**D-2/D-3/D-4 需回写 PRD 或补齐实现**（建议回写，成本低于补实现）；G-1..G-6 建议在下一版 PRD 补登记。

## 6. 证据纪律

- 所有「实证」条目均给出代码文件:行；真机证据引自 `spike/evidence/` 目录（t6-upgrade、t21-acceptance、t23-reverify、T44-charging、M4-PERF-BASELINE、T18-I18N-FIX、T19-AUTO-ENTRY、T20-AGENT-TOKEN、T22-SETTINGS-CRASH-A11Y、M4-FR-AUTO-DEVICE、t31-lan-agent、t32-ui-form、t36-final-shell、T48-notification-silence、T26-PRUNE-040、t25-u9-plugins 等）。
- 「推断」仅用于代码存在但无真机复验证据的条目（FR-UPG-3/4/5 回滚链路、FR-SHK-3 自连 ADB 真机路径）。
- 矩阵 JSON（`repo/qa/matrix/prd-traceability.json`）未改动（队长域，D-QA-7）。
- 本报告纯文档产出，未触碰设备、未跑任何构建。
