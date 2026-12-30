# QA-T21 spec 侧修订交接（t24，spec-writer）

- 触发：framework-engineer t20 真机实证——DeepLink.kt:68-74 只按 host 解析，冷启/热发均落顶层设置页；`page` 参数从未实现。
- 验证：全量 `audit-matrix.mjs` exit 0（矩阵三项 0）；`--spec` 全量 63 文件 schema 通过 exit 0（含 example）。
- 纪律：纯编写，未碰设备。

## 修订项（5 项全落）

| # | 修订 | 落点 |
|---|---|---|
| ① | deep_link 去掉 `page` 参数，锚定 host；expect 按实证修正（engine host→EngineManagementActivity，settings host→SettingsActivity，permissions host→PermissionActivity） | 10 文件：diagdoctor-001、diagmgmt-001、compatscan-001、upgadv-001、upgcheck-001、shk-card-001、shk-guide-001、shkinstall-001、ui-page-002（原误锚 MainActivity→改 host=permissions 锚 PermissionActivity）、automgt-001（原误锚 MainActivity→改 SettingsActivity）。每个文件注释加「R6 实测偏差（QA-T21 修订，报队长入 M3）」 |
| ② | ENG-OTA/PTY/RUNTIME/UI-LANG 补 s1 解包 action 步（零设备门禁也走 action 步，兼容引擎逐步驱动） | eng-ota-001（unpack_engine_fixture）、eng-pty-001（load_node_pty env=glibc_missing）、eng-runtime-001（unpack_apk_assets）、ui-lang-001（load_string_tables）；shot 步号顺延 |
| ③ | UI-WEB-001 s1 activity 补包名 | `MainActivity` → `com.dsh.shell/.MainActivity` |
| ④ | SHK-CARD-001 未就绪分支标 real-only | 注释：模拟器 adb server 恒就绪不可复现未就绪；就绪分支真机已证（reports/t20-shk-card-real/） |
| ⑤ | onb-first-001 timeout 放大 | timeout 240→360；s1 timeout_ms 180000→300000（R1 冷启实测 85-200s） |

## 附带修复（schema 枚举，D-QA-12 spec 侧口径）

- 发现 9 个 host-gate spec 的 `device: [host-engine]` 不在 schema enum（["emulator","real"]）：eng-ota-001、upgsign-001、eng-runtime-001、eng-pty-001、ui-lang-001、capbridge-001、captools-001、autosteps-001、autotrig-001。
- 按 compatguard-001 已立的 D-QA-12 口径（spec 侧 emulator/real，矩阵侧 host-engine 不动 R9）统一改为 `device: [emulator, real]`。矩阵 JSON 未动（队长按 R9 同步）。

## 待队长/M3

- deep_link `page` 参数未实现属 R6 实测偏差：10 个修订文件已注释标注，建议并入 M3 裁决清单（实现补 page 解析 or spec 维持 host-only 口径）。
- 矩阵侧 device 字段（host-engine）与 spec 侧（emulator/real）的双轨口径如需统一，按 R9 由队长处理。
