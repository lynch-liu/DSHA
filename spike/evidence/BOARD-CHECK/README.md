# BOARD-CHECK · 看板断言 vs 仓内证据 对账件

> 执行：ledger3（队内 t20，attempt 3e6c6968）· 2026-12-23 · 对账对象：`任务看板.md`（v6 快照 2026-12-23 10:39，241 行）
> **性质：只读对账**。本件不改看板、不改 docs/engine/S-1；被审计文件零触碰。判定一律以 `git` 实测为准（commit 对象存在性 + 内容行号），**不拿看板另一行的话当证据**。
> 行数口径统一 `[System.IO.File]::ReadAllLines`（PowerShell `Measure-Object -Line` 会少计，不采用）。

## 0. 方法与三态口径

- **A 类（git 声称）**：看板写的 commit hash → `git cat-file -t <hash>` 必须解析为 `commit` 对象；43 条全部 PASS（清单见 §5 汇总）。
- **B 类（文件:行 声称）**：文件必须存在于 HEAD，行号不超文件总行数；历史行数按被引 commit 的树内版本计。
- **C 类（状态声称）**：以 team.json（只读）+ 仓内文件存在性/状态为准。
- **三态**：tracked（已提交）/ 已改未提交（M/D 行）/ 未跟踪在飞（`??`）。当前在飞件：`spike/evidence/S-1/apk-form/`、`spike/tools/s1-apk-form/`（native1 的 S-1 APK 形态工作，**只读引用，不算已完成证据**）；另有 `spike/tools/assemble-engine-flat.py`（M +73/−6，未提交，属另一线，未动）。
- 判定取值：【一致 / 过时 / 矛盾 / 无法核】。

## 1. §三 S-1..S-6 出口行对账（行 105–110）

| # | 看板位置 | 断言（短引） | 仓内证据 | 判定 | 建议 |
|---|---|---|---|---|---|
| S-1 | L105 | S-1a ✅3683829 已产出 dist | `git cat-file -t 3683829`=commit；`spike/evidence/S-1a/README.md` 在 HEAD（55 行 ReadAllLines） | 一致 | 保留 |
| S-1 | L105 | t6 ✅1637829 webview-smoke README 195 行 | README 在 HEAD（195 行 ✓）；**但 195 是当前行数**——t6 落仓时为 152 行（`git show 1637829:…/webview-smoke/README.md`） | 一致（口径注） | 措辞改为「README 现 195 行（t6 落仓时 152 行，t16 增补后）」 |
| S-1 | L105 | spike/S-1-result.md ❌未写 | 文件不存在于 HEAD | 一致 | 保留 |
| S-2 | L106 | EMU-1 ✅30317ac（README §8 事故记录） | commit 对象存在；`spike/evidence/EMU-1/README.md` L318 = `## 8. 追加：09:09 复跑覆盖原始日志的事故记录` | 一致 | 保留 |
| S-2 | L106 | t17 ✅9fc18f3 状态①（arm64 libnode 就位） | commit 存在；`spike/evidence/R4-PROBE/README.md` 在 HEAD（50 行）；android/README.md 2,790 B（t17 扩写后） | 一致 | 保留 |
| S-2 | L106 | S-2 模板 ✅082b299 307 行模板 | 模板在 HEAD（309 行）；@082b299 时为 307 行 | 一致（历史口径） | 保留 |
| S-3 | L107 | S-3-PREP ✅441dbd6 + f4c80f8，153 行 | 两 commit 均存在；`spike/evidence/S-3-prep/README.md` 现 153 行（@f4c80f8=68、@441dbd6=112 行，153 为 t18 修口后） | 一致 | 保留 |
| S-3 | L107 | S-3 模板 208 行 | 模板在 HEAD；@082b299 时 208 行 | 一致（历史口径） | 保留 |
| S-4 | L108 | t11 ✅eb01861，模板 242 行 | commit 存在；`spike/evidence/S-4/README.md` 现 242 行（@082b299=178，eb01861 后扩至 242） | 一致 | 保留 |
| S-5 | L109 | t12 ✅e1142f8 + dcbdd29，250 行 | 两 commit 存在；`spike/evidence/S-5/README.md` 现 250 行（@082b299=208） | 一致 | 保留 |
| S-6 | L110 | t14 ✅69f0069，体积数据在仓 | commit 存在；`spike/evidence/T103-size-accounting/{README.md,account.md,U-3-decision.md}` 在 HEAD（56/89/34 行） | 一致 | 保留 |

底座行（L95–L103）：T101-PREP ✅c343ef9、T102-PREP ✅008f221+4c653b9、R4 t5 ✅1e0e26a、t6 ✅1637829、t7 ✅01adc56、T001 ◐R4-B、t4 ✅314c33d —— commit 全部实测存在，文件在仓，判定一致（t7 的「M1-readiness 331 行」与 t12 的「352 行」为历史口径，见 §4）。

## 2. §五 t1..t21 状态与提交列对账（行 166–189）

| 行 | 任务 | 看板声称 | 仓内证据 | 判定 |
|---|---|---|---|---|
| L166 | t1 | ✅ ad8fc42 | commit 存在；web 平面 dist 证据在仓 | 一致 |
| L167 | t2 | ✅ c9f9772（x86_64 libnode） | commit 存在；R4-PROBE 证据在仓 | 一致 |
| L168 | t3 | ✅ 008f221 | commit 存在；T102-PREP 在仓 | 一致 |
| L169 | t4 | ✅ 314c33d | commit 存在；T001 证据在仓 | 一致 |
| L170 | t5 | ✅ 1e0e26a | commit 存在；x86_64 libnode + 双 ABI 证据在仓 | 一致 |
| L171 | t6 | ✅ 1637829 | commit 存在；webview-smoke 在仓 | 一致 |
| L172 | t7 | ✅ 01adc56，「M1-readiness 331 行」 | commit 存在；但**实际 M1-readiness@01adc56=248 行、现 389 行**（331 从未成立） | **过时**（commit 一致，行数断言错） |
| L173 | t8 | ✅ 本板 | 非 git 声称，无法核（看板自身记录） | 无法核（保留） |
| L174 | t9 | ✅ 730e8dc | commit 存在；`docs/decisions/D-3-engine-delivery.md` 在 HEAD（225 行） | 一致 |
| L175 | t10 | ✅ f6ac004 | commit 存在；`spike/evidence/S-2-EMU/README.md` 在 HEAD（181 行） | 一致 |
| L176 | t11 | ✅ eb01861 | commit 存在；S-4 模板在仓 | 一致 |
| L177 | t12 | ✅ e1142f8 + dcbdd29，「M1-readiness 352 行」 | 两 commit 存在；**实际@e1142f8=264 行、现 389 行** | **过时**（行数断言错） |
| L178 | t13 | 🚫 取消 9f1f000 | commit 存在（取消归档） | 一致 |
| L179 | t14 | ✅ 69f0069 | commit 存在；T103 数据在仓 | 一致 |
| L180 | t15 | ✅ de29b4d | commit 存在；T102 脚本在仓 | 一致 |
| L181 | t16 | ✅ 9f1f000 | commit 存在；`spike/evidence/AUDIT-refs/` 在仓（419 行 README） | 一致 |
| L182 | t17 | ✅ 9fc18f3 | commit 存在；R4-PROBE + android/README 在仓 | 一致 |
| L183 | t18 | ✅ 5f4a1b3 | commit 存在；AUDIT-refs 修口件在仓（t18 报告 21 PASS/0 FAIL） | 一致 |
| L184 | t19 | ✅ ca07cb9 | commit 存在；`spike/evidence/T102-REAL/` + `verify-captain/` 在仓；README L18/L19 为第 7/8 条 | 一致 |
| L185 | t10（重复行） | ✅ f6ac004，标注「09:35 快照」 | 与 L175 同 commit 同结论 | 一致但**冗余**（同一任务两行，建议合并） |
| L186 | t21 | ✅ 0e88b37 | commit 存在；`docs/M1-readiness.md` 在 HEAD | 一致 |
| L187 | t23 | 🚧 在跑（native1） | team.json：t23 claimed/active；`spike/tools/s1-apk-form/` + `spike/evidence/S-1/apk-form/` 未跟踪在飞 | 一致（在飞，未提交，不算完成证据） |
| L188 | t22 | ✅ 9d5d721 | commit 存在；T103 account.md + U-3-decision 在仓 | 一致 |
| L189 | 队内 t10/t4/t11 | 状态列 | team.json：t10 claimed(native1)、t4/t11 completed(ledger3) | 一致 |

## 3. captain 点名疑点的独立复核

| 疑点 | 复核过程 | 结论 |
|---|---|---|
| t2 与 c9f9772 | `git cat-file -t c9f9772`=commit；R4-PROBE 证据在仓；看板 L167 t2 行 ✅c9f9772 自洽 | **看板无误**。captain 记忆的「t2 无落仓产物」应指更早版本或 R1 行——R1 L201「t2 x86_64 仍在编」才是过时项（c9f9772 已落仓） |
| t3/t9/t10/t14/t15/t18/t19 vs 730e8dc/f6ac004/de29b4d/69f0069/9d5d721/ca07cb9 | 六个 commit 全部 `git cat-file -t`=commit，对应文件均在 HEAD（§1/§2 已列） | **全部一致**，无需开卡 |
| L185「09:35 快照」行 | L160 标题「截至 2026-12-23 09:35」vs L191 页脚「v6 快照 2026-12-23 10:39」——表内已含 10:39 落仓的 t19/t22/t21 行 | **内部不一致**：标题时间戳过时；建议标题改「截至 2026-12-23 10:39」或注明「09:35 起持续更新」 |
| docs/M1-readiness.md 未提交改动 | `git status -- docs/` 干净；最近提交 0e88b37（t21）→ e1142f8 → 01adc56 → 314c33d | **当前无未提交改动**。此前未提交改动已被 t21（0e88b37）包含——captain 担心的「未提交改动是否被后续提交包含」：是，已包含 |

## 4. 附加发现（行数/引用类 stale，均 git 实测）

| 看板位置 | 断言 | 实测 | 判定 | 建议措辞 |
|---|---|---|---|---|
| L69 | PRD `repo/docs/PRD-DSH-WebUI-Android.md` L604 | PRD 现 720 行，M0 里程碑行在 **L641**（L604 是旧版行号） | 过时 | 改引 L641 或「§5 M0 行」 |
| L71 | M1-readiness 352 行 | 现 389 行（历史峰值 264@e1142f8） | 过时 | 改「389 行」或去掉行数 |
| L172 | RUNBOOK 661 行 | 现 699 行（历史 523@01adc56） | 过时 | 改「699 行」或去掉行数 |
| L26 | android/README 312 B | 现 **2,790 B**（9fc18f3 扩写；e1142f8 时 1,280 B） | 过时 | 改「2.8 KB」——且该行「无壳 APK 工程」结论仍成立（android/ 仅 README.md） |
| L239 | 当前 HEAD 680f434 | 实际 HEAD **eb21d3c**（t19） | 过时 | 改 eb21d3c 或「以 git log 为准」 |
| L7 | 「t19 前置已解除、待开工」「t18 已由 emu17 认领进行中」「状态②未判」 | t18 ✅5f4a1b3、t19 ✅ca07cb9 均已落仓；状态②已判（`de29b4d`） | 过时 | 删除或改为完成态 |

> **自纠记录（t21）**：本行原引「状态②已判」并带一个 7 位哈希——该哈希经队长实测在 repo 与 dsh-src 两个 git 中均不存在（`git cat-file -t` FAIL），正确哈希为 `de29b4d`（t18 修复卡，见 §五 t18 行）。漏网原因：t20 的审计器只把 40 位十六进制当哈希声称，7 位缩写完全免检，所以「43/43 PASS」没覆盖到这条短哈希引用；t21 已把检测面扩至 7–40 位并重跑。正确证据链：`spike/evidence/S-2-EMU/APP-PROCESS-DLOPEN.md`（APK 应用进程 `System.loadLibrary("node")` OK → dlopen(RTLD_GLOBAL) → dlsym `__android_log_print` → t9 重链 addon/node::Start 全绿零 shim）。本记录刻意不再复述那个错误哈希的字面形态，以免自纠文字再次触发审计器的哈希声称检测。
| L105 | webview-smoke README 195 行 | t6 落仓时 152 行，现 195 行（t16 增补） | 口径注 | 注明「现 195（t6 时 152）」 |
| L110 | S-6 模板 312 行 | @082b299=312 ✓，现 314 行 | 口径注 | 保留历史口径即可 |
| L175+L185 | t10 两行重复 | 同 commit 同结论 | 冗余 | 合并删一行 |

其余 §一/§二/§四/§六/§七 行的 commit 声称（T101-PREP c343ef9、S-3-PREP 441dbd6/f4c80f8、T102-PREP 008f221/4c653b9、t14 69f0069、t15 de29b4d、t16 9f1f000、t17 9fc18f3、t18 5f4a1b3、t19 ca07cb9、t21 0e88b37、t22 9d5d721、t23 在飞、EMU-1 30317ac、EMU-17 eb01861、t5 1e0e26a）全部实测一致。

## 5. 汇总

- **A 类 git 声称**：43/43 PASS（无一伪造落仓）。
- **矛盾**：0 条。
- **过时**：10 条（L7 三处旧状态、L69 L71 L172 L26 L239 行数/引用 stale、L172 t7 行数、L177 t12 行数、L160 标题时间戳）。
- **冗余**：1 条（L185 与 L175 重复）。
- **口径注**：3 条（历史行数 vs 现行行数，结论不受影响）。
- **无法核**：1 条（t8「本板」自指记录）。
- 在飞件（未提交，不算完成证据）：`spike/tools/s1-apk-form/`、`spike/evidence/S-1/apk-form/`（native1，t23）；`spike/tools/assemble-engine-flat.py`（M 未提交，另一线）。

---

**t22 达成确认（队内续做卡作废）**：t22 的六项验收目标已由 epo@84022ed（t21）全部达成——分类器 7–40 位检测面、rev-parse 优先顺序、de29b4d 修正、自有/他线缩写清单、§9 三连教训节均在该提交落地；t22 续做卡前提失效，作废登记。遗留缺陷（2 条 FAIL 误判为 versionCode / sha16 指纹）转入 t23 处理。 t23 已收口：两条误判 FAIL 移入 AUDIT-refs §4.1（versionCode / sha16 指纹），分类器加纯数字串排除与邻标签降级，重跑 fail=0（repo@t23 commit）。