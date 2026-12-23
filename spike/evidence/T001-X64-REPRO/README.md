# T001-X64-REPRO —— t39「x86_64 libnode 整线可复现自证」证据档（人档）

本目录是 t39 的证据归档：两次被中断的整线干净重建跑次、盘上基准登记、只读工具链。
**逐位对账至今未发生**（见 §6 遗留）——本档如实记录「跑到哪、为什么停」，不冒充已对账。

## 1. 目的

t39 验收要求：Git Bash 干净重建 x86_64 libnode → 与盘上基准（`engine/prebuilts/x86_64/libnode.so` = 140,568,104 B / sha256 `b497c3cc5e40ce914098db5fc10df5a40c89ea77e1ecd7d4d3a6975269b897d6`，12-23 09:27）逐位对账，并给出产物可得性口径。
本档记录：两次跑次的完整现场（原始件在 `out/`，不入库）、0xC000013A 定性、只读工具链，以及「为什么还没对账」的如实结论。

## 2. 环境（2026-12-23 现测）

| 项 | 值 |
| --- | --- |
| bash | `C:\Program Files\Git\bin\bash.exe`（GNU bash 5.3.20(1)-release，x86_64-pc-cygwin；PATH 上的 bash.exe 是坏掉的 WSL bash） |
| 构建目录 | `C:\LOCAL\DSHA\.build-x86_64`（`T001_WORK_DIR` 未设，脚本默认） |
| NDK | `C:\Android\ndk\android-ndk-r30` |
| 命令 | `bash engine/build-libnode.sh x86_64 --clean --skip-hello` |
| 磁盘 | C: 余量 392+ GB（12-23 13:25 实测 392.4 GB） |

## 3. 命令与两次跑次（原始件登记，路径+字节数；不入库大文件）

### attempt#1 —— 13:42:46 → 13:47:54（+298.2s，止于 `ar` 归档步）

- `out/T001-X64-REPRO/build-raw-attempt1-TRANSIENT-FAIL.txt`：12,491 B（首行 `started_local=2026-12-23 13:42:46`）
- `out/T001-X64-REPRO/t001-x64-exec-attempt1.log`：17,362 B
- `out/T001-X64-REPRO/t001_failures-attempt1/`：`ar-*.rsp` × 13（13:43:11–13:47:54）+ `fail-02207.txt` 1,518 B
- 死亡点：`[+298.2s] FAIL[2207] kind=cmd-ar`（`ar rcsT libtorque_base.a`），`rc=3221225794 after 0.0s`；SUMMARY `ran=2164 skipped=5 failed=1`
- **定性（当场已验证）**：手工复现同一条 `ar` 命令 rc=0 ⇒ 单次瞬时故障，原始件已改名标 `TRANSIENT`。attempt#1 死因同为进程树被打断（见 §5），不是 `ar` 本身必败。

### attempt#2 —— 13:50:43 → 14:10:54（END 标记 +1201.6s；实际墙钟 ≈1211s）

- `out/T001-X64-REPRO/build-raw.txt`：58,312 B / 597 行（末写 14:10:54）
- 头：`started_local=2026-12-23 13:50:43 epoch=1798005043`；`command=bash engine/build-libnode.sh x86_64 --clean --skip-hello`；`LIBNODE_PREBUILTS=C:/LOCAL/DSHA/repo/out/T001-X64-REPRO/prebuilts`；`T001_WORK_DIR=<unset; 默认 C:/LOCAL/DSHA/.build-x86_64>`；`T001_JOBS=<unset; 默认 14>`
- 进度：跑到编译索引 3160（`before[3160]touch 931/931 ran=553 skipped=0 elapsed=908s`），远深于 attempt#1 的 2207
- 死亡点：`[+1165.5s] FAIL compile[3157/3158/3159] failed rc=3221225794`（三连）；`[+1201.6s] END compiles ... ok=False ran=553 skipped=0 elapsed=908.0s`；`[build] executor FAILED rc=1`
- **全文 FAIL 行 379 条**（现测 `Select-String 'FAIL'` = 379）
- **页脚缺失**：`run-repro.ps1` 设计的 `# exit_code=` / `# ended_local=` / `# wall_seconds=` 三行**没有落盘**——进程树在 `Add-Content` 之前就被终止，追加写没执行到。这是「进程树被打断」的直接证据之一。
- `.build-x86_64` 现状（14:24 现测）：54,051 文件 / 1,559,070,217 B，树末写 14:10:54；`bash`/`ninja` 进程 = 0。**（队长 14:20 实测为 54,026 文件 / 1,442,062,434 B，与我 14:24 的计数略有出入——疑为其计数口径或当时仍有句柄未释放；定性结论一致：树静止、无 x86_64 libnode.so。）**
- `out/T001-X64-REPRO/prebuilts/`（改道暂存目录）：**空**（0 文件）——构建死在 install/暂存步之前，产物从未落暂存。

### 刻意偏离裸命令的两处（复现者必读，理由不能只躺在脚本注释里）

1. **`LIBNODE_PREBUILTS` 改道**到 `repo/out/T001-X64-REPRO/prebuilts`（gitignored 暂存树）：裸命令会把产物直接写进 `engine/prebuilts/x86_64`，覆盖 `b497c3cc` 基准件——对账的前提是基准不动。对账改为「暂存树 vs 跑前清单（`00-pre-x86_64.txt`）」。
2. **`--skip-hello`**：`engine/build-libnode.sh` 把步骤 [4/4] 的 `-EvidenceDir` 硬编码到 `spike/evidence/T001-X64/hello-addon`（**另一张卡的已入库证据**），脚本化跑次不得写他卡目录。[4/4] 由 `tools/run-addon-step.ps1` 以完全相同的参数集单独跑、只把 `-EvidenceDir`/`-Output` 指向本卡证据目录。

### 今早历史跑（**不要**与 attempt1/2 混为一轮）

`baseline-snapshot/90-*` 三件（08:57:19 / 09:27:23 / 09:27:25 落盘）是 12-23 早间的历史跑元数据：`90-build-meta.json.txt`（701 B，node v24.22.3 / commit `e63cab040c09d43ceef8cb35508c40044614e906` / android_api 26 / x86_64 / configure 参数 / 三个 source patch 的 sha256 / commands=5961）、`90-t001-x64-exec.log.txt`（41,213 B）、`90-t2-build5.log.txt`（62,948 B）。

## 4. 原始输出（关键行引用；全文见 out/ 登记件）

```text
# attempt#2 头（build-raw.txt L1-8）
# t39 whole-line clean rebuild - raw stdout+stderr (byte-exact, redirected inside bash)
# started_local=2026-12-23 13:50:43 epoch=1798005043
# bash_version=5.3.20(1)-release
# cwd=/c/LOCAL/DSHA/repo
# command=bash engine/build-libnode.sh x86_64 --clean --skip-hello
# env LIBNODE_PREBUILTS=C:/LOCAL/DSHA/repo/out/T001-X64-REPRO/prebuilts
# env T001_WORK_DIR=<unset; script default C:/LOCAL/DSHA/.build-x86_64>
# env T001_JOBS=<unset; script default 14>

# attempt#2 尾（build-raw.txt L594-597）
[+1165.5s] FAIL compile[3157] failed rc=3221225794 -> ...\fail-03157.txt
[+1165.5s] FAIL compile[3158] failed rc=3221225794 -> ...\fail-03158.txt
[+1165.5s] FAIL compile[3159] failed rc=3221225794 -> ...\fail-03159.txt
[+1201.6s] END compiles before[3160]touch ok=False ran=553 skipped=0 elapsed=908.0s
[build] executor FAILED rc=1; see ...\t001-x64-exec.log and ...\t001_failures
# （页脚 # exit_code= / # ended_local= / # wall_seconds= 不存在——追加写未执行到）

# attempt#1 尾（build-raw-attempt1-TRANSIENT-FAIL.txt）
[ +298.2s] FAIL[2207] kind=cmd-ar see C:\LOCAL\DSHA\.build-x86_64\t001_failures\fail-02207.txt
[build] executor FAILED rc=1; ...
# fail-02207.txt: FAIL[2207] kind=cmd-ar ... rc=3221225794 after 0.0s（手工复现同命令 rc=0 ⇒ 瞬时）
```

## 5. 判定：两次都不是技术 NoGo，是**进程树被打断**

- `rc=3221225794` = **`0xC000013A`（STATUS_CONTROL_C_EXIT，控制台/进程树被终止）**，不是编译器报错、不是链接失败、不是资源不足。
- attempt#2 终止时刻 **14:10:54**，与 t46 交卡收口（14:10:01 前后、会话转 idle）**同一分钟**；attempt#1 终止于 13:47:54，恰逢成员会话 429 断轮时刻。两次死亡时刻都精确落在「成员会话状态切换」上。
- **由此得出硬规矩（本档写死）**：成员会话转 idle / 被 429 打断会连带杀掉该成员持有的后台构建进程树 ⇒ **三小时级长跑不得由成员轮次持有**，必须由队长侧起 job、或先确认时序窗口（native1 t30 模拟器窗口关闭后）再跑。这同时修正此前「429 杀轮次不杀进程」的旧记法——那条只在 t46 存活期间观察成立；attempt#2 的直接证据（活到 14:10:54、随后随 idle 一起死）推翻它。两次证据并陈，不写成一边倒。
- 构建本身**无技术障碍证据**：attempt#2 深至编译索引 3160/3159 三连死于同一退出码；attempt#1 的 `ar` 故障手工复现即过。x86_64 编不编得出来，**至今没有答案**。

## 6. 遗留（只写真发生的事）

1. **逐位对账未发生，不得写成已对账**：x86_64 侧 `.build-x86_64` 树内**没有** `libnode.so`（现测递归过滤只有 `t2-arm64-baseline\libnode.so` 138,701,472 B，12-22 22:47——arm64 基线件，未被本卡触碰）；`engine/prebuilts/x86_64/libnode.so` 仍是盘上基准件（现测 140,568,104 B / `b497c3cc5e40…97d6`）。对账待重建成功后用 `tools/compare.ps1` 跑。
2. **产物可得性口径（t39 真正的交付结论）已落 §7（t56）**：产物 gitignored（`git ls-files engine/prebuilts` = 0）⇒ 新环境三条通路（源码重建 / 带外发布 / stripped+xz 入库）的代价账与推荐已按实测数字整理成**提请项**（结论归队长与用户，D-7 条件触发），见下节。
3. **跑前清单曾缺失、已于 14:25 补生成**：`00-pre-x86_64.txt`（94 文件 / 142,813,718 B）与 `00-pre-arm64-v8a.txt`（100 文件 / 441,476,742 B）——attempt1/2 期间清单件未落盘（去向不明，疑被 `--clean` 或路径笔误吞掉），compare/check 两件工具依赖它们；本卡以只读哈希补生成（未动任何产物），下次跑次前先跑 `tools/inventory.ps1` 再开构建。
4. **真缺陷候选（只登记，不改他线件）**：`spike/evidence/S-1/apk-form/README.md:13` 用 `（m00915）`/`（m00954）` 这类串作探针标识，形似对话消息 ref 而非用例 id，跨窗口不可解析——判定归队长。
5. PS 5.1 坑（工具链已绕开，记录备查）：PowerShell 5.1 把无 BOM 的 UTF-8 .ps1 按 ANSI 解码，CJK 注释可吞掉后随引号炸解析器（全部工具件 ASCII-only）；PS 侧 `*>>` 重定向曾产出 UTF-16LE/ErrorRecord 混合文件——故 `run-repro.sh` 把重定向放进 bash 内部做字节精确。
6. `01-pre-addon-artifacts.txt`（581 B，13:46:13）：跑前登记的既有 hello-addon 三件身份（`engine/tools/hello-addon/hello-addon-x86_64.so` 9,784 B `3ab8e5e7…`、`spike/evidence/T001-X64/hello-addon/hello-addon-x86_64.so` 6,536 B `5f7b5d7c…`、`-x86_64-dtneeded.so` 9,784 B `51dda411…`），供 [4/4] 单跑后比对。
7. **t52 差异溯源已入档（2026-12-24）**：重建件 `2f47aa12…` vs 基准 `b497c3cc…` 的差异根因 = **源码漂移**（两次构建之间落了 730e8dc 的 `-llog` 默认链接开关，DT_NEEDED 多 liblog.so），**非构建不确定性**；对 §5 判定与 0e9dc47 决策档的勘误、同源可复现性正证安排，见 **`variance-sourcing.md`**（本目录）。
8. **t54 arm64 增量实测已入档（2026-12-24 01:09–01:12）**：同工作目录 `C:/LOCAL/DSHA/.build` 不 --clean 再跑一遍 arm64-v8a——wall **109.6s**（干净全量 3421.4s，≈31.2×），executor commands=5968 全部 `ran=0`（sum skipped=81,687，零重编译连 link 都未重跑）；增量 re-stage 产物 sha256 `196caf28…`（138,701,472 B）与干净重建产物、盘上 prebuilt **三处逐位一致** ⇒ arm64「同源可复现」双路径（全量/增量）均成立。详见 **`arm64-incremental.md`**。
9. **t55 x64 同源二次干净构建已入档（2026-12-24 01:13–02:09）**：同源码状态（含 730e8dc）`--clean` 全量重建 x86_64——executor elapsed=3241.8s（ran=5826/skipped=5/failed=0），wall ≈55.5min；新产物 sha256 **`2f47aa129452e5e387d6d2e0f18e47d03531221555555cc9a70104ec1219005e`（140,568,104 B）与 operative 产物逐位一致** ⇒ 「prebuilt = 当前源码状态的确定性函数」**arm64+x64 双 ABI 全绿**（arm64 双路径背书 + x64 同源二次构建正证）。详见 **`x64-same-source.md`**。
10. **t56 产物可得性代价账已入档（2026-12-24 02:10）**：三条通路（① 源码重建 / ② 带外发布 / ③ stripped+xz 入库）的实测代价与推荐整理于 **§7**，属**提请项**——结论归队长与用户（D-7 条件触发），本卡只整理既有实测数字、不新增实验、不写成「已解决」。
11. **t59 x64 增量路径补测已入档（2026-12-24 02:13–02:17）**：两次不 --clean 重跑（空跑 + touch `node_os.cc` 后）executor **ran=0 / skipped=5831**——**executor 重跑路径是状态制 no-op 重跑，非 mtime 增量编译**（源 touch 不触发重编）；wall ≈103–114s（stage 拷贝+addon 重编为主），产物 sha256 逐位不变。arm64 t54「增量」同为此机制（5968 全 ran=0），两 ABI 口径一致；真实增量（只重编受影响 TU）当前脚本做不到，迭代代价 = 每次全量 ≈55.5min。详见 **`x64-same-source.md` §7**。

## 7. 产物可得性三条通路代价账（t56 · 提请项）

> 背景（t39 §必作 4 口径）：`engine/.gitignore:3` = `prebuilts/`，实测 `git ls-files engine/prebuilts` = **0 个 tracked** ⇒ **两个 ABI 的 libnode 产物、`.TOC`、`SHA256SUMS.json` 全部不在版本控制内**，`c9f9772` 提交语说的「产物入 prebuilts」实为「落在这台机器的 gitignore 目录里」。**新克隆的机器拿不到 libnode.so**，唯一通路是重建或带外发布。本节只整理既有实测数字，**推荐是提请，结论归队长与用户**。

### 通路 ① 从源码重建（本卡链实测背书）

| 口径 | 实测值 | 来源 |
| --- | --- | --- |
| x64 全量干净构建 | executor **3993.6s**（t52 重建）/ **3241.8s**（t55 二次），wall ≈55.5–66.6min | t52 / t55 |
| arm64 全量干净构建 | executor **3421.4s**（≈57min） | t54 通报 |
| arm64 no-op 重跑（不 --clean） | wall **109.6s**（≈31.2×），零重编译（同 x64：状态制 no-op 重跑，t59 澄清口径） | t54 |
| x64 no-op 重跑（不 --clean） | executor **31.1–41.9s**（ran=0/skipped=5831），wall ≈103–114s；产物 sha256 逐位不变（**状态制 no-op 重跑，非 mtime 增量**——源 touch 不触发重编，t59 实测） | t59 |
| 磁盘（工作目录） | x64 `.build-x86_64` **2.69 GB** / arm64 `.build` **4.41 GB**（out/Release 为主） | 本卡现测 |
| 依赖 | Python 3.12.10 / Git / PowerShell（系统装）；NDK r30（`ANDROID_NDK_ROOT`）；MinGW-w64 GCC + Ninja 1.13.2（`bootstrap_host_tools.py` 固定 URL + SHA-256 下载，或 `T001_TOOL_CACHE` 复用）；**无 JDK 依赖**（libnode 交叉编译不需要 Java） | `engine/README` |
| 单命令 | `bash engine/build-libnode.sh x86_64 --clean`（arm64 同理，`T001_WORK_DIR` 按 ABI 分离） | — |
| 可复现性 | **同源码状态逐位一致**（arm64 全量/增量双路径 + x64 同源二次构建，t52/t54/t55 实测） | t52/t54/t55 |

### 通路 ② 带外发布产物（D-7 条件触发，成本未实测）

- **发布通道未定**：`engine/README` §T102-PREP 的 `release-engine.yml` 骨架里 `publish` job **故意硬失败**（T501 未实现：持久归档、`engine-latest.json` ed25519 签名、通道切换均无）；`build-engine` job 取回 prebuilts 的 TODO 也故意失败。**当前没有真实发布件**。
- **校验方式**（设计口径，非实测发布）：`SHA256SUMS.json`（94 文件口径 + `elf_alignment` 自检）+ `engine.sha256` 清单 + 确定性 ZIP（mtime 固定 1980-01-01、无时间戳无绝对路径，§T102-PREP 实测口径）。
- **体积**（盘上现测）：staged `libnode.so` x64 **140,568,104 B** / arm64 **138,701,472 B**；stripped arm64 **112,194,968 B** → xz **24,372,908 B**（当前盘上实测；t17 时代 `26,314,648 B` 为 -llog 修复前口径，勿混用）；x64 stripped **116,864,568 B**，xz 产物当前未生成。

### 通路 ③ 把 stripped+xz 产物入库

- **体积账**：arm64 xz 当前 **24,372,908 B**（≈24 MB 级；t17 记录的 26,314,648 B 为修复前口径）；x64 同类产物未生成，可按同法产出后 ≈25 MB 级。
- **代价**：仓库膨胀（每 ABI 每源码 commit 一份）；双份维护（入库件 vs 工作副本）；产物身份随源码 commit 漂移（t52 实测：跨 730e8dc 即变哈希，入库件需随源码 bump）。
- **收益**：新环境零构建取件；CI/干净 runner 无需 NDK/MinGW 工具链。

### 推荐（提请，结论归队长与用户）

- **短期（发布通道落地前）**：走 **①**——重建已实测可复现（同源码状态逐位一致），单命令 + 固定依赖，新机器取件成本 ≈1h（x64 全量实测 55.5–66.6min，含工具链准备），无需维护双份。
- **过渡选项**：若 CI/干净 runner 的构建成本成为瓶颈，**③** 的 ~25 MB/ABI 入库代价其实不高，可作为 ② 落地前的过渡；代价是随源码 commit 维护入库件哈希。
- **正式发布**：走 **②**（带外通道 + 清单校验），但 T501/发布签名未实现，属 D-7 条件触发项，本卡不代做。
- **口径**：以上为实测数字整理 + 整理者倾向，**不是结论**——选哪条通路、如何发布，请队长与用户按 U-3/M1 交付线需要定夺。

## 7.5 t61 · 构建脚本真实增量模式（2026-12-24 03:00–03:20）

> 卡号：t61（承接 t59 的「状态制 no-op 重跑」缺口）。改动仅 `engine/build-libnode.sh`（可选开关 `--incremental`，默认行为不变）与 `engine/tools/libnode_exec.py`（mtime 增量 + gen 产物 restat）；产物零改动（x64 `2f47aa12…` / arm64 `196caf28…` 全程逐位不变）。详证见 **`t61-incremental.md`（本卡交付文档）**。

- **x64 实测（Run2）**：touch `node_os.cc`（mtime 03:12:05）后 `--incremental` → **ran=1**（只重编受影响 TU，dep-file 感知、headers 计入）+ 重 ar/link，wall 89.8s（vs 全量 ≈55.5min，≈37×），staged sha256 **`2f47aa129452e5e387d6d2e0f18e47d03531221555555cc9a70104ec1219005e`（140,568,104 B）与全量构建逐位一致**；hello-addon OK。
- **默认路径回归（Run3）**：touch `node_buffer.cc`（mtime 03:14:52）后**不带开关**重跑 → ran=0（状态制 no-op 重跑，31.9s），产物 sha256 逐位不变——**默认行为一字未动**。
- **restat 机制**：gen 阶段命令（node_js2c/torque/mksnapshot/icupkg/genccode/cp）执行后若产物 size 变而 sha256 相同 → 还原旧 mtime（日志 `RESTAT[idx] restored=N` 可审计），避免假更新级联触发下游重编——这是增量产物与全量逐位一致的关键。
- **arm64 回归（Run4）**：见 `t61-incremental.md` §6 与 `repo/out/t61-arm64-incr-run4.log`（不入库）。
- **边界**：增量模式前提 = 工作目录已有完整构建状态；dep-file 缺失时保守重编（宁可多编不漏编）；`--clean` 全量路径不受影响。

## 8. 文件表（本目录入库件）

| 文件 | 大小 | 作用 |
| --- | --- | --- |
| `README.md` | 本档 | 人档（目的/环境/命令/原始输出/判定/遗留） |
| `01-pre-addon-artifacts.txt` | 581 B | 跑前 hello-addon 身份登记 |
| `00-pre-x86_64.txt` | 见文件 | x86_64 基准跑前清单（14:25 补生成） |
| `00-pre-arm64-v8a.txt` | 见文件 | arm64-v8a 基线跑前清单（14:25 补生成） |
| `baseline-snapshot/90-build-meta.json.txt` | 701 B | 今早历史跑元数据（node v24.22.3 / commit / 补丁 sha256） |
| `baseline-snapshot/90-t001-x64-exec.log.txt` | 41,213 B | 今早历史跑执行日志 |
| `baseline-snapshot/90-t2-build5.log.txt` | 62,948 B | 今早历史跑构建日志 |
| `tools/run-repro.ps1` | 2,299 B | 重建 runner（PS 侧；含页脚设计——两次跑次页脚均未落盘，故障证据） |
| `tools/run-repro.sh` | 2,227 B | 重建 runner（bash 侧，字节精确重定向；两处刻意偏离见头注） |
| `tools/run-addon-step.ps1` | 2,469 B | [4/4] 单跑，参数集同脚本、输出指向本卡 |
| `tools/check-arm64.ps1` | 2,896 B | arm64 基线守卫（对比 00-pre-arm64-v8a.txt，mtime 漂移单列） |
| `tools/compare.ps1` | 4,024 B | 逐位对账（暂存树 vs 00-pre-x86_64.txt；mtime 不参与判定） |
| `tools/inventory.ps1` | 1,958 B | 只读清单器（relpath\|bytes\|sha256\|mtime；-Base 不存在退出码 2） |
| `tools/run-arm64-incremental.sh` | 见文件 | t54 增量 runner（bash 侧，字节精确重定向；cd 深度已修正） |
| `variance-sourcing.md` | 见文件 | **t52 交付**：两版产物差异溯源（DT_NEEDED/源码漂移 730e8dc 根因 + 对 0e9dc47 的勘误） |
| `arm64-incremental.md` | 见文件 | **t54 交付**：arm64 增量实测（109.6s / 零重编译 / 三处 sha256 逐位一致） |
| `arm64-incremental-raw.txt` | 见文件 | t54 增量跑原始日志摘录（runner 落盘于 .build/t54-arm64-incremental.log 的副本） |
| `x64-same-source.md` | 见文件 | **t55 交付**：x64 同源二次干净构建（executor 3241.8s，与 2f47aa12 逐位一致，双 ABI 全绿） |
| `t61-incremental.md` | 见文件 | **t61 交付**：构建脚本真实增量模式（--incremental：touch 后 ran=1 只重编受影响 TU，产物与全量逐位一致；默认路径回归 no-op 不变） |
| `variance/`（旧件+新件副本+diff 原始输出） | 见文件 | t52 字节级比对取证件（二进制不入库，见 `variance/README.md`） |

`out/`（不入库）登记：`build-raw.txt`（58,312 B，attempt#2）、`build-raw-attempt1-TRANSIENT-FAIL.txt`（12,491 B，attempt#1）、`t001-x64-exec-attempt1.log`（17,362 B）、`t001_failures-attempt1/`（13 .rsp + fail-02207.txt 1,518 B）。
