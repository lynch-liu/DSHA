# negative-examples.md — 历史负例哈希登记（t33）

口径（t33 验收 ②）：审计器 `audit.ps1` 读本文件；命中的哈希归入独立类 `negative`——
**既不进 PASS 也不进 FAIL**。豁免不靠猜：只有在此登记过的哈希才被豁免；
任何「repo@」标注但未登记的不可解析哈希照旧 FAIL。**不得**改成「看到中文/警示字样就降级」——
那是 t16/t19 同族的误判。

每行格式：哈希 | 它在警示什么 | 出处（文件:行）

| 哈希 | 它在警示什么 | 出处 |
|---|---|---|
| `02adc56` | 一个**不存在**的提交哈希：BOARD-CHECK 对账件曾把它当状态②的落仓提交引用，队长 `git log` 实测 unknown revision，正确应为 `de29b4d`。本行是历史纠错记录，不是落仓声称。 | `spike/evidence/BOARD-CHECK/README.md:82`、`spike/evidence/BOARD-CHECK/board-snapshot-t31.md:7` |

登记规则：
- 只有「明确记载该哈希不存在/是历史纠错」的哈希才进本表；
- 新增登记必须附出处 `文件:行`，由队长或发现者签字（提交信息）确认；
- 本文件位于 `spike/evidence/AUDIT-refs/`，审计扫描集按目录排除，不会自我引用。
