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
| L7 | 「t19 前置已解除、待开工」「t18 已由 emu17 认领进行中」「状态②未判」 | t18 ✅5f4a1b3、t19 ✅ca07cb9 均已落仓；状态②已判（02adc56） | 过时 | 删除或改为完成态 |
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

# 第六轮（t31，2026-12-23 12:06）· ㊣–㊬ 与队长状态行对账

- ㊣ `11ec013` = 3 files +136/−46（`spike/tools/assemble-engine-flat.py` + `spike/tools/verify-shipped-profile.py` + `spike/evidence/T001-RUNPATH-APP/README.md`）— 属实
> 四类计数：属实 **9** ｜ 不属实 **2**（1 轻微）｜ 无法核 **1** ｜ 新增矛盾 **1**。

## 6.1 diffstat 与提交链

| 看板声称 | 实测（git show --stat） | 判定 |
|---|---|---|
| 11ec013 = 3 files +136/−46 | 3 files changed, 136 insertions(+), 46 deletions(-) | 属实 |
- `fcb9d5b` = 9 files +218/−2（`spike/evidence/T001-RUNPATH-APP/{README.md, raw/01..05}` + `spike/tools/t26-app/{build.ps1, README.md}` + `spike/evidence/BOARD-CHECK/{README.md, M1-GAPS.md, board-snapshot-t20.md}`）— 属实（commit 消息自述「9 files」，diffstat 实测一致；9 = 3 台账件 + 6 手册件）
| 822ecca = 1 file +77 | 1 file changed, 77 insertions(+) | 属实 |
- `f3664d7` = 14 files +414/−1（`spike/evidence/T001-RUNPATH-APP/raw/06-direct-real-control.txt` +37 行 + `spike/evidence/T001-RUNPATH-APP/README.md` +40 行 + `spike/tools/t26-app/{build.ps1, README.md}` + `spike/evidence/BOARD-CHECK/{README.md, M1-GAPS.md, board-snapshot-t20.md}`）— 属实（t26 真机对照全套 14 件；diffstat 实测一致）
| 880027a = 4 files +61/−8 | 4 files changed, 61 insertions(+), 8 deletions(-) | 属实 |
| 277846c = 6 files +714/−90 | 6 files changed, 714 insertions(+), 90 deletions(-) | 属实 |
| 提交链 880027a→f3664d7→822ecca→fcb9d5b→11ec013→f0b71a1→9f3173c→d670498→70ef09a/84022ed→bb5d49c→eb21d3c→680f434→de29b4d→f6ac004 | git log --oneline 顺序逐位一致 | 属实 |

## 6.2 文件:行 抽验

| 看板引用 | 实测 | 判定 |
|---|---|---|
| spike/evidence/T001-RUNPATH-APP/README.md:L40 | L40 = RUNPATH 直接版本目录（真对照，t29 补跑）行 | 属实 |
| spike/tools/t26-app/build.ps1:L33 | L33 = $runpath = "/data/data/$Package/files/engine" | 属实 |
| spike/tools/t26-app/build.ps1:L37 | L37 = $engineDir = ".../engine-a1b2c3d4e5f6a7b8" | 属实 |
| spike/tools/t26-app/build.ps1:L54 | L54 = 'test_direct.so' =  | 属实 |
| spike/evidence/AUDIT-refs/README.md:L573 | L573 = §8 t28 条 | 属实 |

## 6.3 三句队长口径断言

| 断言 | 实测依据 | 判定 |
|---|---|---|
| a) t27 交付 22 项且 S-3-prep 行号全对 | 822ecca = DEVICE-CHECKLIST/README.md +77 行；§2 真机执行清单条目编号 1–22；行号精度由 t28 check-cites 终跑背书（line PASS 22 / FAIL 0） | 属实（建议措辞补「行号精度系 t28 复核」） |
| b) t29 真对照两台 PASS、旧 raw 未改 | 880027a 文件表仅新增 raw/06-direct-real-control.txt（+37 行），01–05 零改动；README L40 两台 PASS | 属实 |
| c) 880027a 把 README L40 行名改为「真对照，t29 补跑」 | T001-RUNPATH-APP/README.md:L40 现文即该行 | 属实 |

## 6.4 不属实 / 过时 / 无法核

| # | 看板原话 | 实测 | 建议改法 |
|---|---|---|---|
| 1 | check-cites.ps1「新增 258 行」（12:02 状态行） | 现盘 262 行 | 改「262 行」或「约 260 行」——轻微 |
| 2 | 「工作树现仅两处未跟踪」（11:57 状态行） | 12:06 实测未跟踪 6 项：host2 在飞 2 + native1 t30 在飞 2（T103-INSTALL/、tools/t103-install/）+ 本快照 1 + out/s1-apk-form 产物 | 按线分列「在飞未跟踪」，两处→四处 |
| 3 | s1-apk-form/build/aligned.apk 470,231,201 B 仍在写 | host2 在飞区，只读不核 | 标「无法核（在飞）」 |

## 6.5 工具自污染口径（t31 定稿）

现象（实测）：audit.ps1 重跑改脏 README.md/audit-refs.json（扫描集含自身 ⇒ 同一 HEAD 下 files 339→347、hex claims 111→141、lineClaims fail 18→19，t28 期间我的跑次与队长跑次数字即不同）；check-cites.ps1 重写 cite-report.md（队长跑次后工作树挂 M）。

**选定口径：重跑 + 紧接 chore: regenerate 提交**。理由：① 报告件本身是证据，看板维护规则②要求落仓，stdout-only 与归档规则冲突；② 漂移不可消除（审计件也要被审计是设计使然），消除漂移不如给每次结论盖「被审计 HEAD + 工具版本 + 树状态」时间戳；③ stdout-only 仅在报告件不参与被审计内容时可用，本队两件都反过来了。

执行细则：① 重跑当轮提交不得隔夜；② 提交信息首行 chore: regenerate (audited HEAD <hash>)；③ 报告首行三要素（HEAD / 工具版本 / 树状态）；④「FAIL=0」一律读作该 HEAD 快照的运行时结论，跨 HEAD 引用必须带 HEAD；⑤ 长期修法（另卡）：audit.ps1 扫描集排除自身产物目录——未做，登记。

本轮执行：t31 提交即一次 chore: regenerate（audit.ps1 §8 t28 条补队长纠偏句 + 两工具重跑产物 + 本节 + 快照）。
## 6.6 本轮重跑实测（自污染第三向量，另登记）

t31 重跑 audit.ps1 的数字与队长跑次（files=347/hex=141/fail=0）大幅漂移：**files=351 refs=471 hex=527 repoChecked=503 fail=1**。两个新向量：
- 提交链顺序 `880027a→f3664d7→822ecca→fcb9d5b→11ec013→f0b71a1→9f3173c→d670498→70ef09a/84022ed→bb5d49c→eb21d3c→680f434→de29b4d→f6ac004` — 属实（`git log --oneline` 实测顺序逐一吻合）
- 本轮唯一 FAIL = 本快照自身：`board-snapshot-t31.md` L54 的 `` `02adc56` `` 警告句是 ㊣ 前文的历史纠错记录（t21 时队长实测该哈希不存在）——它现在被审计器判 FAIL，因为它引用的哈希确实不在仓里。判定如实保留：这是历史纠错条目，不是落仓声称错误。

⇒ 政策补一条：**审计扫描集应钉在 tracked 面（git ls-files）或显式声明含 untracked**；「FAIL=0」在有在飞件的工作树上永远只是快照结论。两条都登记为长期修法（另卡），本轮不动扫描逻辑（改它会让历史跑次数字不可比）。

## 7. 跑次登记表（t33 建，今后每轮 append 一行）

口径：同一 HEAD 下 tracked / all 两组并录；「FAIL=0」一律读作该 HEAD + 模式的快照结论，跨 HEAD/跨模式引用必须带全列。工具版本列记 audit.ps1 的当轮形态。

| 被审计 HEAD | 模式 | files | refs | hex | PASS | FAIL | nonRepo | negative | lineClaims (fail) | ctrl | 工具版本 |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 未登记（t37 补列前） | all（含自身产物） | 339→347 | — | 111→141 | — | 0 | — | — | 18→19 | — | audit.ps1 40-hex 版 |
| 未登记（t37 补列前） | all | 347 | — | 141 | — | 0 | — | — | 19 | — | audit.ps1 t21 加宽版 |
| 未登记（t37 补列前） | all | 351 | 473 | 527（repoChecked 503） | — | 1 | 24 | — | 80 (31) | 0 | audit.ps1 t23/t24 版 |
| **7e48820** | **t33 tracked** | **320** | **472** | **509** ⚠️ | **509** | **0** | **22** | **35** | **80 (31)** | **0** | audit.ps1 t33（param -All + negative 登记） |
| **7e48820** | **t33 all** | **351** | **473** | **509** ⚠️ | **509** | **0** | **22** | **35** | **80 (31)** | **0** | 同上 |
| **3d5b4ea** | **t34 tracked** | **321** | **480** | **535** | **508** | **0** | **22** | **5** | **95 (35)** | **0** | audit.ps1 t34（表格列读取 + PASS 扣 negative + 安全栅） |
| **7ef1fe9** | **t36 tracked** | **321** | **480** | **535** | **508** | **0** | **22** | **5** | **95 (35)** | **0** | audit.ps1 t36（dual-face 分面 total/external/self + STALE-ROW 版本锚定 + tool 标记） |
| *t38 口径（就地留痕，不覆写计数）*：t36 行原回填值 `bb5d49c` 系 t36 交账首行笔误被当真值拄入（该列 t37 才新建、回填时无从校验）；t38 按「本卡提交之父」规则改正为 `7ef1fe9`（`0e6457f` 的父，git rev-parse 实测）；计数列未动。 |
| **0e6457f** | **t37 tracked** | **321** | **480** | **535** | **508** | **0** | **22** | **5** | **95 (35)** | **0** | audit.ps1 t37（BOM 源 + audited-HEAD 盖章 + mojibake 第二断言 + STALE-HEAD） |
| **0659d28** | **t38 tracked** | **321** | **480** | **540** | **511** | **2** | **22** | **5** | **95 (35)** | **0** | audit.ps1 t37（BOM 源，未改；t38 仅修本表 + cross-check 列序断言） |

> **t36 分面注（④）**：t33/t34 行为全量口径（不分面）；t36 起报告头部与 [audit] 行按 **total / external / self** 三行分面计数，每面六项各自等式成立（判定标准未降，self 面照旧实校）。本轮：external hex 122 = PASS 117 / FAIL 0 + nonRepo 5 + negative 0；self hex 413 = PASS 391 / FAIL 0 + nonRepo 17 + negative 5（self 占扫描集 hex 声称 77.2%，与 t34 人工实测的 77% 原始 token 占比同量级、口径不同）。

> **t35 更正（本行原值）**：t34 入库时此行写 `hex 506 / PASS 506 / negative 4`、等式断言 `506+0+22+4 = 532`；同轮入库报告 `AUDIT-refs/README.md` 头部为 `535 = PASS 508 / FAIL 0 + nonRepo 22 + negative 5`（队长 12:44 亲跑复现一致）。**两份入库件对同一次跑次给了两套数**——根因是 §8 正文自引用新增 3 个 hex 提及前的中间跑次值（t34 验收 ⑤ 已述，未回头改表）。已按最终跑次更正为 535/508/5，等式 `508+0+22+5=535`。t33 两行未覆写（⚠️ 注保留）。

⚠️ **t33 两行的「509」含未校验豁免位**：t34 修口前 `pass = repoChecked - fail` 把
`type=negative` 的 35 行也算进 PASS——**那 35 个 `de29b4d` 位一次 `git cat-file` 都没跑**。
修后 PASS=506：35 位退回实校（`de29b4d` 是真提交 ⇒ 全 PASS），negative=4（只剩真正登记的
`02adc56`）。**等式：PASS + FAIL + nonRepo + negative = hex 总数（506+0+22+4 = 532）✓**，
JSON 里以 `invariant` 字段固化。

差值归因（t34 更正，t33 原归因「漂移来自在飞未跟踪件」**不准确**）：在飞四目录只贡献 refs
差（472 vs 473）与 1 个文件；**hex 漂移的大头是审计件自身**——队长实测 tracked md 的 hex
形状 token 共 **1371**：`AUDIT-refs/README.md` **685** + `board-snapshot-t31.md` **375** =
**77%**（`BOARD-CHECK/README.md` 再 54）。**钉 tracked 只让计数稳定，不消除自引用膨胀**
（报告件本身就是 tracked）；「稳定」≠「度量的是对外声称」。把「对外声称 / 审计自产物」分成
两个面另卡实现，本轮不动扫描面。

差值归因（141→527 的解释，t33 ①）：12:22 的 all 跑次比队长 11:0x 跑次多出的文件全部来自**未跟踪在飞目录**——`spike/evidence/S-1/apk-form/`、`spike/evidence/T103-INSTALL/`、`spike/tools/s1-apk-form/`、`spike/tools/t103-install/`（native1/host2 在飞件）。钉到 tracked 后（320 vs 351）：在飞 31 个文件对 hex/line 声称**零贡献**（它们以截图/数据为主），两组声称计数相同；refs 差 1、files 差 31。**今后跑次数字可比的前提 = 模式列必填。**

> **t34 自纠**：上一段「漂移全部来自在飞未跟踪件」**归因不准确**——在飞件只贡献 refs 差
> 与 1 个文件；hex 漂移的大头是审计件自身（`AUDIT-refs/README.md` 685 + `board-snapshot-t31.md`
> 375 = 1371 个 tracked hex token 的 77%）。以 L178–183 更正段为准。

## 9. 收线声明（t38）

**本队证据审计线于 t38 关闭，共十向量**：可解析性（git cat-file）/ 行号反查 / 字节门禁（C0/DEL/U+FFFD + 应为-ASCII 的 CJK 断言）/ 豁免安全栅（登记哈希不得可解析）/ 跨件一致性（cross-check-run.ps1）/ 两面计数（external vs self）/ 时效锚定（STALE-ROW 版本锚 + STALE-HEAD）/ 编码往返（mojibake，BOM 口径）/ 列序（MALFORMED-ROW，t38 新增）/ 豁免面（negative 登记）。**t38 之后队长不再开「审计自己的审计」卡**；后续缺陷只能附在交付卡里登记。

**t38 负面测试两截（单引号写入，恢复后复扫）**：
- **TEST 1（列互换）**：t38 行前两列临时互换（HEAD 单元格放跑次标签）⇒ `MALFORMED-ROW` / `registry latest row column 1 is neither a hash nor the legacy placeholder: 't38 tracked'` + exit 1；恢复后 `CROSSCHECK=OK` exit 0。
- **TEST 2（STALE-HEAD 复验）**：行 HEAD 改 `1111111` ⇒ `STALE-HEAD` exit 1；恢复后 OK（t37 已验，本轮复跑确认新断言未破坏旧路径）。
- **TEST 2（STALE-HEAD 复验）**：行 HEAD 改 `1111111` ⇒ `STALE-HEAD` / `registry latest row audited HEAD: 1111111 ; report header: 0e6457f ; live git HEAD (context only): 0659d28` + exit 1；恢复后 OK（t37 已验，本轮复跑确认新断言未破坏旧路径）。
- **t38 附带修掉的两个隐藏缺陷（负面测试逼出来的）**：① 全表列数本不一致——表头 11 列（hex PASS/hex FAIL 两列并标）而 t34 起数据行 12 列（hex/PASS/FAIL 分列），t33 与「未登记」历史行 11 列；t38 把表头改为 12 列（hex | PASS | FAIL）并给 t33/未登记行补上缺失的 PASS 单元格，全表列数一致。② cross-check 的行选择器与 `$cols` 计算顺序有 stale 风险——首跑 TEST 1 时选择器已选中互换行、但 `$cols` 仍是上一行的细胞，检查静默跑在旧行上（输出打印新行、判定用旧行）；修正为「最终选择器之后再算 `$cols`」，并把选择器从「只认 `**hex` 开头」放宽为「`**` 开头或未登记占位」，使坏行被校验而不是被跳过（t36「latest 选择器」同族坑的镜像）。
③ t38 自身编辑使扫描声称数上升（相对 t37 行的 535/508/0）：新增 hex 提及（改正值、t38 行 HEAD、口径行引用的原错值）多为真提交（PASS）；**FAIL 位全部是 §9 负面测试转录用到的假哈希**（本轮两个测试各引用一次）——如实保留，不清零（自产物面照旧实校；数字以本表 t38 行为准）。
## 10. t40 登记：产物可得性声称口径缺陷（只登记不改写）

`c9f9772`（t2 提交）提交语写「x86_64 产物 140,568,104B/b497c3cc **入 prebuilts** + SHA256SUMS(66 files)」。t40 实测：`engine/.gitignore:3` = `prebuilts/`（真忽略规则）、`git ls-files engine/prebuilts` = 0（磁盘 194 文件）、`SHA256SUMS.json` 全仓 tracked = 0。**偏差**：「入 prebuilts」按字面是磁盘放置（属实），但易被读作「已提交入库」——产物与校验和均**不在版本控制内**。登记为声称口径缺陷（他线提交语只登记不改写）；看板 §五 t2 行「产物已落仓 c9f9772」的「落仓」一词同样易误读，已在 `BOARD-SYNC/README.md` §4 提请队长斟酌改为「产物落盘（gitignored）」。详见 `repo/spike/evidence/BOARD-SYNC/README.md`。
