# HE-LINE-DEFECTS · 他线 file:line 缺陷登记（t33 验收 ③a）

> 执行：ledger3（队内 t33）· 2026-12-23 · 数据源：`audit.ps1` 本轮 tracked 跑次（被审计 HEAD `7e48820`）的 `lineClaims` FAIL 条目，**实测 31 条**（卡面写「当前 19」为 t31 期间口径，以本轮实测为准）。
> **性质：只登记，不改他线正文。**修复权属各归属线；本件不改任何被引用文件。
> 行号口径：`[System.IO.File]::ReadAllLines`。

| # | 引用（文件:行） | 出处（谁写的） | 错在哪 | 建议改法 | 归属线 |
|---|---|---|---|---|---|
| 1 | `assets/index-C_bn-9UN.js:84` | spike/evidence/S-1/webview-smoke/README.md:51 | 引用构建产物（带内容哈希的文件名）当源码行证，仓内无此路径 | 改引对应源码文件:行；产物引用注明「构建产物，行号以产物计」 | S-1（native1） |
| 2 | `attachment-local/package.json:43` | docs/RUNBOOK-device.md:243 | 设备端伪路径当仓内文件 | 标「设备端路径，非仓内声称」或改引仓内对应件 | docs（captain） |
| 3 | `AUDIT-refs/README.md:361` | BOARD-CHECK/board-snapshot-t31.md:189 | 快照长行引用了撰写后才存在/已漂的行号 | 快照加注「行号以撰写时为准」或改用章节引用 | BOARD-CHECK（ledger3） |
| 4 | `AUDIT-refs/README.md:409` | 同上 :189 | 同上 | 同上 | BOARD-CHECK（ledger3） |
| 5 | `AUDIT-refs/README.md:573` | 同上 :245 | 同上 | 同上 | BOARD-CHECK（ledger3） |
| 6 | `BOARD-CHECK/README.md:80` | 同上 :189 | 同上 | 同上 | BOARD-CHECK（ledger3） |
| 7 | `bundle/web-app/lib/index.js:31` | docs/PRD-DSH-WebUI-Android.md:691 | 上游 dsh-src 路径缺 `dsh-src/` 前缀 | 加前缀 `dsh-src/bundle/web-app/lib/index.js` | docs（captain） |
| 8 | `bundle/web-app/lib/index.js:78` | docs/PRD-DSH-WebUI-Android.md:690 | 同上 | 同上 | docs（captain） |
| 9 | `cdp.mjs:99` | spike/evidence/S-1/webview-smoke/README.md:81 | 裸文件名（实际在 spike/tools/ 或 s1-webview-host 下） | 补目录前缀 | S-1（native1） |
| 10 | `chat.patch.yml:10` | BOARD-CHECK/board-snapshot-t31.md:189 | 裸 patch 文件名（实为 files/bundles/dsh-mobile/chat.patch.yml） | 快照引用补 `files/bundles/dsh-mobile/` 前缀 | BOARD-CHECK（ledger3） |
| 11 | `cordis.patch.yml:1` | 同上 :189 | 同上 | 同上 | BOARD-CHECK（ledger3） |
| 12 | `cua.patch.yml:3` | 同上 :189；DEVICE-CHECKLIST/README.md:28 | 同上 | 同上 | BOARD-CHECK（ledger3）/ DEVICE-CHECKLIST（ledger3） |
| 13 | `cordis.patch.yml:155` | docs/M1-readiness.md:369 | 缺 `files/bundles/dsh-mobile/` 前缀 | 补前缀 | docs（captain） |
| 14 | `dist-payload-plan.md:344` | BOARD-CHECK/board-snapshot-t31.md:189 | 缺 `engine/` 前缀（实为 engine/dist-payload-plan.md） | 快照引用补前缀 | BOARD-CHECK（ledger3） |
| 15 | `dist-payload-plan.md:350` | 同上 :189 | 同上 | 同上 | BOARD-CHECK（ledger3） |
| 16 | `dist-payload-plan.md:43` | T102-REAL/verify-captain/verify-report.md:39 | 缺 `engine/` 前缀 | 补前缀 | T102-REAL（captain 复核件） |
| 17 | `engine-apk-embed.mjs:224` | 同上 :5 | 裸脚本名（实为 spike/tools/engine-apk-embed.mjs） | 补 `spike/tools/` 前缀 | T102-REAL（captain 复核件） |
| 18 | `engine-pack.mjs:843` | 同上 :5 | 同上 | 同上 | T102-REAL（captain 复核件） |
| 19 | `dsh-web-app/lib/index.js:78` | docs/PRD-DSH-WebUI-Android.md:55 | 上游路径缺 `dsh-src/` 前缀 | 补前缀 | docs（captain） |
| 20 | `lib/index.js:78` | spike/evidence/S-1-recon-0.3.0-rc.4.md:9 | 裸文件名（实为 dsh-src/web-app/lib/index.js） | 补 `dsh-src/web-app/` 前缀 | S-1-recon（native1） |
| 21 | `pwsh-sandbox/README.md:32` | spike/evidence/S-3-prep/README.md:97 | dsh-src 包路径缺 `dsh-src/` 前缀 | 补前缀 | S-3-prep（ledger3） |
| 22 | `RUNBOOK-device.md:280` | R4-RUNNER/acceptance-checklist.md:206 | 缺 `docs/` 前缀 | 补前缀 | R4-RUNNER（native1） |
| 23 | `RUNBOOK-device.md:322` | 同上 :271 | 同上 | 同上 | R4-RUNNER（native1） |
| 24 | `RUNBOOK-device.md:403` | 同上 :202 | 同上 | 同上 | R4-RUNNER（native1） |
| 25 | `RUNBOOK-device.md:468` | 同上 :275 | 同上 | 同上 | R4-RUNNER（native1） |
| 26 | `S-3-prep/README.md:7` | BOARD-CHECK/board-snapshot-t31.md:189 | 缺 `spike/evidence/` 前缀 | 快照引用补前缀 | BOARD-CHECK（ledger3） |
| 27 | `S-3-prep/README.md:16` | 同上 :189 | 同上 | 同上 | BOARD-CHECK（ledger3） |
| 28 | `spill-policy/package.json:81` | docs/M1-readiness.md:369 | dsh-src 路径缺前缀 | 补 `dsh-src/spill-policy/` 前缀 | docs（captain） |
| 29 | `T101-prep/README.md:48` | 同上 :189 | 缺 `spike/evidence/` 前缀 | 快照引用补前缀 | BOARD-CHECK（ledger3） |
| 30 | `U-3-decision.md:13` | 同上 :189 | 缺 `spike/evidence/T103-size-accounting/` 前缀 | 快照引用补前缀 | BOARD-CHECK（ledger3） |
| 31 | `web-app/cordis.patch.yml:25` | docs/M1-readiness.md:370；docs/RUNBOOK-device.md:241 | 缺 `engine/` 前缀（实为 engine/web-app/cordis.patch.yml） | 补前缀 | docs（captain） |

归类小结：
- **裸文件名/缺目录前缀**（1, 9, 10–12, 14–15, 17–18, 20, 22–31）：27 条，主因是跨目录引用写时省略前缀；修复口径统一为「补限定目录，不是造文件」（t18 同款口径）。
- **上游 dsh-src 路径缺前缀**（7, 8, 13, 19, 28）：5 条。
- **快照自引用行号漂移**（3–6, 26–27, 29–30）：9 条，全部出自 `board-snapshot-t31.md` 长引行——**本线自留缺陷**，修复 = 快照加注「行号以撰写时为准」。
- **设备/构建产物伪路径**（1, 2）：2 条，应改「非仓内声称」口径。
- **注**：第 12 条两处出处（BOARD-CHECK 快照 + DEVICE-CHECKLIST/README.md:28），DEVICE-CHECKLIST 侧引用同样需补前缀。

## 字节卫生扩面（t33 验收 ③b）

`scan-repo-hygiene.ps1`（只读、无参、零写入、末行 TOTAL、>0 exit 1）扫 `spike/` + `docs/` 的 tracked `*.md`/`*.ps1`：74 个文件全部 `=0`，**TOTAL=0**，exit 0。与 t32 六文件结论一致——C0/DEL/U+FFFD 污染此前只出现在本队三目录，已被 t32 清除；扩面后全仓 tracked 面干净。**在飞四目录未扫（untracked，按 t33 口径不入 tracked 跑次）。**
