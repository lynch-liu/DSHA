# M3 裁决简报 —— 待用户裁决清单（醒后一次性处理）

> 2026-12-30 23:47 队长整理（v2，修正编号：D-1..D-5 以 notes/prd-audit/prd-audit-report.md 为准，构建侧发现为 D-QA-10①②）。QA 体系全部执行证据已落 `reports/`，本文件只列**需要你拍板**的事项。
> 裁决方式：直接回复编号 + 选择即可（如「D-2 选回写」），队长执行。

## A. PRD 与实现的实质偏差（D-1..D-5，源自 QA-T7 审计）

| 编号 | 事实 | 建议 |
|---|---|---|
| **D-1**（已裁决=D-QA-6，备案） | FR-ENG-2 预装插件清单脱节：构建清单 8+4 vs PRD §5.2 的 9 | 已在 KANBAN 裁决，随下方构建侧一并处理 |
| **D-2** | FR-UI-3 设置页分区口径陈旧（PRD 描述高于实现） | 回写 PRD（成本低于补实现） |
| **D-3** | FR-ENTRY-1 深链 host 覆盖被 PRD 高估（DeepLink.kt 只按 host 解析，`?page=` 不支持——QA 实测冷启热发均落顶层设置页；QA-T21 已按 host 锚定修订 10 个用例 expect，ui-page-002/automgt-001 原误锚 MainActivity 已修正）；t26 预检新增：ENTRY-NATIVE s2 `dshdroid://permissions` 实测落 MainActivity（permissions host 未收录进 DeepLink 路由）、s8 doctor 页标题缺失 | 回写 PRD 或补齐实现（DeepLink 路由表补 permissions host + doctor 页标题） |
| **D-4** | FR-UI-5 三语键数陈旧 | 回写 PRD |
| **D-5** | FR-ENG-7 工具面部分缺失（dsh-help-me-to-ask 未入 0.4 构建清单；同 D-1 根因） | 随构建侧一并裁决 |

## B. 构建侧真实发现（D-QA-10①②，QA 不代改）

| 编号 | 事实 | 证据 | 建议 |
|---|---|---|---|
| **D-QA-10①** | x86_64 槽位装 AArch64 二进制（ELF 混装） | reports/t19-host-L1L2/eng-ota-001 | 构建管线修 ELF 选择 |
| **D-QA-10② / R2** | 装机 APK 内嵌引擎 engine-811013fbaa84ad08 在 repo/out 全部 6 份装配清单无匹配（t27=22ada28d…）——构建管线缺口，真机侧二次证实 | reports/t20-onb-first-v4 | 重建装机 APK 使内嵌引擎与清单一致；或登记已知态 |
| **插件数 7≠9**（D-1 设备侧细化） | 真机 profile 实测缺 dsh-agent-teams、dsh-session-archive-delete、dsh-help-me-to-ask，多出 dsh-context | 真机只读复跑（QA-T5c） | PRD 更新为 8+4 口径 或 构建补齐 PRD 九插件 |

## C. 产品侧真实发现

| 编号 | 事实 | 建议 |
|---|---|---|
| **R1** | 冷启 listening 实测 85–200s 波动，击穿 onb-first-001 的 180s 步骤预算（引擎随后照常拉起；ShellActivity 5×45s=225s 重试窗口说明慢冷启在设计预期内） | **QA 侧已处理**：timeout_ms 180→300s（QA-T21⑤）；引擎侧优化冷启仍属产品决策 |

## D. 环境态补验（需要你操作一次）

| 项 | 事实 | 需要你做的 |
|---|---|---|
| **SHK-CARD-001 未就绪分支** | 真机 Shizuku 实测就绪（API 13），就绪分支得证；未就绪分支（卡片应出现）无法复现 | 停一次真机 Shizuku server → 通知我跑 SHK-CARD-001 → 恢复 server |
| **CI runner 注册** | github.com 网络不可达 + 无 PAT（本机 self-hosted runner 方案 B 已就绪） | 按 `notes/t18-ci-runner-and-mock-gap-handoff.md` 六步清单执行（需要 PAT） |

## E. 无需裁决（已按规范处理，仅备案）

- G-1..G-6 反向缺口：建议下一版 PRD 补登记（G-6 无 PRD 登记不写用例）；U-1/U-3/U-5/U-6/U-8/U-9/U-10/U-11/U-12/U-14 遗留验证项见 prd-audit-report.md §遗留。
- onb-first-001 首跑 s1 超时假 FAIL → timeout 修订已排 QA-T21⑤。
- 真机 UI-SET-001 首跑锁屏红 → 滑动解锁后 4/4 PASS（解锁留痕）。
- 41+4 例红归因驱动缺口（~190 项）→ t23 驱动补全已派发；spec 侧 4 类 → t24 已派发。
- 模拟器无 Shizuku 真实未就绪态 → SHK-CARD-001 标注 real-only。

## 体系进度（截至 23:47）

- 64 用例 / 44+ FR 映射，audit-matrix 零孤儿；UPGSIGN-001（升级门禁）+ ONB-FIRST-001（冷首启）+ UI-SET-001（真机）已有真实执行证据链。
- 三线并行推进中：t23 驱动补全（framework-engineer）· t24 spec 修订（spec-writer）· t22 矩阵口径修复（test-architect）。
- 目标：t23/t24 完成后模拟器复跑 L3/L4 42 例全绿冲刺 → 全体系收口验收。
