# T104「14 条工具」口径钉死（proposed，待签）

- 状态：**proposed（本卡钉死候选口径）**。M1-readiness.md §3.1 登记的口径缺口（「14 条工具」vs FR-CAP-1 的「四组各 2」= 8 条，plan/PRD 未说明两者关系）在本卡给出**可签的候选清单**，最终签认仍归 M1 验收责任人/QA（本文不代签）。
- 机器可读清单：`repo/js/packages/plugin-device/capability-manifest.json`（快照测试与 fake-bridge 均以此为准）。

## 口径

「14 条工具真机跑通」= 下表 14 条，每条在真机上**端到端跑通一次**（`capability/invoke` 返回 ok=true，结果回到 WebUI 工具卡片）。不是 14 条注册成功就算——注册成功只是 `capability/list` 快照口径。

| # | 工具 | 组 | risk | 在清单里的理由 |
|---|---|---|---|---|
| 1 | `file_read` | files | read | FR-CAP-1 指定 |
| 2 | `file_list` | files | read | FR-CAP-1 指定 |
| 3 | `file_write` | files | write | 审批瀑布（allow→ask）必须有 write 样本，否则 14 条里全是 read 时审批路径零覆盖 |
| 4 | `screen_read` | screen | read | FR-CAP-1 指定 |
| 5 | `screen_tap` | screen | write | FR-CAP-1 指定（screen 组唯一非读样本） |
| 6 | `device_status` | system | read | FR-CAP-1 指定 |
| 7 | `setting_get` | system | read | FR-CAP-1 指定 |
| 8 | `notification_list` | notifications | sensitive | FR-CAP-1 指定 |
| 9 | `notification_dismiss` | notifications | write | FR-CAP-1 指定 |
| 10 | `notification_reply` | notifications | dangerous | dangerous 强制 `ask`（SECURITY.md：sms_send/notification_reply 即使完全访问也问）必须有样本 |
| 11 | `app_list` | apps | read | apps 组进 M1（app_launch 是 G1 主流程之一） |
| 12 | `app_launch` | apps | write | 同上 |
| 13 | `contacts_search` | comms | sensitive | comms 组最小读面 |
| 14 | `clipboard_get` | clipboard | sensitive | clipboard 组最小读面 |

## 推导规则（为什么是这 14 条）

1. **FR-CAP-1 硬底 8 条**：files/screen/system/notifications 各 ≥2（#1–#10 满足，files 与 notifications 各多 1 条）。
2. **风险等级全覆盖**：read / write / sensitive / dangerous 四档各有样本（#3 file_write、#5 screen_tap、#9 notification_dismiss=write；#8/#13/#14=sensitive；#10=dangerous），否则审批瀑布与 dangerous 强制确认无法在 14 条内自证。
3. **组覆盖**：files / screen / system / notifications / apps / comms / clipboard 七组进清单（media / browser / rules 三组不进，见下）。
4. **未进清单的组**：media（`media_control`）、browser（`browser_*`）、rules（`rule_*`）——P1 或 M2 范围（PRD §6.3 优先级 + plan §5 里程碑），不进 M1 的 14 条，但**全部留在 `capability/list` 全目录里**（快照是全目录口径，不是 14 条口径；防计费重排看的是全目录漂移）。

## 明确不是这 14 条的东西（防口径混用）

- **`PermissionCatalog` 的「14 项权限」**：壳侧权限目录（SECURITY.md / RUNBOOK），与「14 条工具」无关，不得互为验收证据（M1-readiness.md §5 提醒）。
- **`capability/list` 快照全目录**：上游 DSH-Android 全量 62 条（board-snapshot-t31 记录的原型口径），快照测试锁的是**全目录**，14 条只是真机跑通子集。
- **「10 条主流程」**（plan §11 里程碑摘要）：主流程用例数，与工具条数不是同一口径，本文不展开。

## 待签项

- 队长/QA 确认本表即「14 条」最终口径（或改表后重跑快照）。
- 若改为「四组各 2 = 8 条」口径，则本表第 3、10、11、12、13、14 条移出 acceptance，M1 出口改写为 8 条——两种口径本文都留痕，改哪边都要更新 `capability-manifest.json` 与快照基线。
