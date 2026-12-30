# 阶段 3 批次 4（batch 4）交接（QA-T15，spec-writer）

- 交付：ui 组 7 条 + entry 组 5 条 + eng 组 7 条，共 **19 条新用例**；onb 组无需新写
  （ONB-FIRST-001 已在盘：矩阵已登记，含 pm clear 冷首启流，L5 real-only，供真机闭环用）
- 验证：`node tools/audit-matrix.mjs`（全量）→ exit 0；`audit-matrix.mjs --spec` ×19 → 19/19 schema 通过 exit 0
- 矩阵：已登记 prd-traceability.json（19 specs 条目 + 13 个 FR 条目；FR-UI-3/FR-ENTRY-1/FR-ENG-2 三处 cases 追加），全量审计三项 0
- 纪律：D-QA-7 纯编写，未碰设备

## id ↔ FR 映射

| 用例 id | 文件 | FR | 层级/执行面 | 设备 |
|---|---|---|---|---|
| UI-SET-002 | specs/ui/ui-set-002.yml | FR-UI-3 | L4/native | emulator+real |
| UI-PAGE-002 | specs/ui/ui-page-002.yml | FR-UI-2 | L4/native | emulator+real |
| UI-INJECT-001 | specs/ui/ui-inject-001.yml | FR-UI-4 | L4/webview | emulator+real |
| UI-LANG-001 | specs/ui/ui-lang-001.yml | FR-UI-5 | L1/engine | 主机（零设备） |
| UI-RU-001 | specs/ui/ui-ru-001.yml | FR-UI-6 | L5/device | real only |
| UI-ACCESS-001 | specs/ui/ui-access-001.yml | FR-UI-7 | L4/native | emulator+real |
| UI-BRAND-001 | specs/ui/ui-brand-001.yml | FR-UI-8 | L4/device | emulator+real |
| ENTRY-DEEP-002 | specs/entry/entry-deep-002.yml | FR-ENTRY-1 | L3/native | emulator+real |
| ENTRY-NOTIFY-001 | specs/entry/entry-notify-001.yml | FR-ENTRY-2 | L4/device | emulator+real |
| ENTRY-WIDGET-001 | specs/entry/entry-widget-001.yml | FR-ENTRY-3 | L4/device | emulator+real |
| ENTRY-BALL-001 | specs/entry/entry-ball-001.yml | FR-ENTRY-4 | L4/device | emulator+real |
| ENTRY-SHORTCUT-001 | specs/entry/entry-shortcut-001.yml | FR-ENTRY-5 | L4/device | emulator+real |
| ENG-RUNTIME-001 | specs/eng/eng-runtime-001.yml | FR-ENG-1 | L1/engine | 主机（零设备） |
| ENG-PLUG-002 | specs/eng/eng-plug-002.yml | FR-ENG-2 | L3/device | emulator+real |
| ENG-MARKET-001 | specs/eng/eng-market-001.yml | FR-ENG-3 | L4/device | emulator+real |
| ENG-SKIN-001 | specs/eng/eng-skin-001.yml | FR-ENG-4 | L4/device | emulator+real |
| ENG-OTA-001 | specs/eng/eng-ota-001.yml | FR-ENG-5 | L1/engine | 主机（零设备） |
| ENG-PTY-001 | specs/eng/eng-pty-001.yml | FR-ENG-6 | L1/engine | 主机（零设备） |
| ENG-TOOLS-001 | specs/eng/eng-tools-001.yml | FR-ENG-7 | L3/device | emulator+real |

## 偏差项处理（锚定审计实证现状，注释标注待裁决）

| 偏差 | 处理 |
|---|---|
| D-2 设置页分区（PRD 七区 vs 实现六组） | UI-SET-002 按 SettingsActivity.kt:23-39 六组实证锚定（手机能力区五组开关/LAN 入子页/自启入权限页）；旧七区 UI-SET-001 保留 PRD 口径；注释标 D-2 待裁决 |
| D-3 深链 host 高估（实现仅 5 host） | ENTRY-DEEP-002 按 DeepLink.kt:68-74 实证（session/page/settings/share/open），permissions/engine/diagnostics 三 host 注释标 D-3 待裁决（engine/诊断经 Activity extra 到达） |
| D-1/D-5 插件清单脱节 | ENG-PLUG-002 按构建清单 8+4 锚定（dshmarket 1.89.3、缺 agent-teams/help-me-to-ask、多出 dsh-context）；装机 FAIL＝真实发现按裁决上报；ENG-TOOLS-002 口径同（D-5） |
| D-4 三语键数陈旧（311 vs 实测 383） | UI-LANG-001 按实测 383 键锚定，注释标 D-4 待裁决 |
| FR-UI-6/7 部分覆盖 | UI-RU-001（U-6 locale 切换验证受限）、UI-ACCESS-001（U-5 全量图标审计未做）expect 内 icon_audit_status/侧键 binding 如实标 pending |
| FR-UI-8 开屏 0.703× | 用户 2026-12-29 拍板保持现状，UI-BRAND-001 按拍板口径验收（非缺陷） |

## 编写期发现（schema 口径）

- spec id 模式 `^[A-Z]+(-[A-Z]+)*-[0-9]{3,}$`：段内不得含数字（UI-SET2/ENG-PLUG2 等命名被拒，已改名 UI-SET-002/ENG-PLUG-002 等）。
- spec device enum 仅 emulator/real；零设备主机门禁用例省略 device 字段（矩阵 JSON 仍可用 host-engine，matrix 与 spec schema 口径不同，此前 UPGSIGN-001 等已如此）。

## 覆盖说明

- FR-UI-9（LAN 设置）/FR-UI-10（诊断入口）：FR-UI-10 由 DIAGDOCTOR-001 覆盖；FR-UI-9 LAN 对话框用例未在本批（任务口径 FR-UI-1..8），如需补 LAN 专项可后续批。
- FR-ENTRY-6（Web 设置页入口）由 UI-INJECT-001（FR-UI-4 注入区块）覆盖。
- FR-ENG-8/9 在 PRD v2.1 §5.2 不存在（表止于 FR-ENG-7），无需用例。
