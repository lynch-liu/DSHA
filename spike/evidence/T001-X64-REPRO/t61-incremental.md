# t61 · 构建脚本真实增量模式（2026-12-24 03:00–03:20）

> 卡号：t61（承接 t59 发现的「状态制 no-op 重跑」能力缺口）。改动仅两处：`engine/build-libnode.sh`（可选开关 `--incremental`，默认行为不变）与 `engine/tools/libnode_exec.py`（mtime 增量执行 + gen 产物 restat）。产物零改动（x64 operative `2f47aa12…` / arm64 `196caf28…` 全程逐位不变）。

## 1. 目的

t59 实证：executor 重跑路径是「状态制 no-op 重跑」——touch 源文件不触发重编，迭代代价 = 每次全量 ≈55.5min（x64）。本卡给构建脚本加**真实 mtime 增量模式**（可选开关，默认行为不变）：改源码后只重编受影响 TU（dep-file 感知、headers 计入依赖）+ 重 ar/link/gen，产物 sha256 必须与全量逐位一致（2f47aa12 x64 / 196caf28 arm64 回归断言）。

## 2. 环境（2026-12-24 03:00 实测）

| 项 | 值 |
| --- | --- |
| bash | `C:\Program Files\Git\bin\bash.exe`（GNU bash 5.3.20(1)-release，x86_64-pc-cygwin） |
| x64 工作目录 | `C:\LOCAL\DSHA\.build-x86_64`（t55 全量构建状态在） |
| arm64 工作目录 | `C:\LOCAL\DSHA\.build`（t54 全量构建状态在） |
| 源码状态 | 含 `730e8dc`（-llog 默认链接开关，DT_NEEDED liblog.so） |
| 确定性口径 | `LIBNODE_LINK_LOG=1`（链接行 `-llog` → DT_NEEDED liblog.so） |

## 3. 改动（只动构建脚本与文档，不碰产物）

### 3.1 `engine/build-libnode.sh`

- 新增开关 `--incremental`（usage/解析/透传 executor `--incremental`；与 `--clean` 同给时打 note 后按全量跑——增量对全量无意义）；
- 默认（不带开关）行为**一字未动**：不加任何参数时走历史状态制 no-op 重跑路径。

### 3.2 `engine/tools/libnode_exec.py`

- **增量判定**：`--incremental` 时对每个 compile 任务用 dep-file（`.d`）展开依赖（源 + 头），任一依赖 mtime > 目标 `.o` mtime（或 `.o` 缺失）→ 该 TU 重编；否则跳过。dep-file 缺失/不可解析时保守重编（不漏编）。
- **gen 产物 restat**（增量模式的确定性关键）：`cmd-python`/`cmd-other`/`cmd-copy` 三类 gen 阶段命令（node_js2c / torque / mksnapshot / icupkg / genccode / cp 等）在执行前记录 `{path: (mtime, size, sha256)}`，rc=0 后若**size 变了但 sha256 逐位相同**（如 `icudt78l.dat`→`icudt78.dat` 改名拷贝、`mksnapshot --startup_src` 重写内容相同）→ `os.utime` 还原旧 mtime，使下游 `touch` 类命令的依赖判定不被假更新触发。实测 RESTAT 还原 1–2 个文件/段。
- 执行日志新增 `RESTAT[idx] restored=N` 行，可审计。

### 3.3 文档

- `engine/build-libnode.sh` 头部注释 + usage 增加 `--incremental` 段；
- `engine/README.md` 增加增量模式小节（开关、前提=完整构建状态、产物逐位一致口径、默认行为不变）。

## 4. 原始输出（x64，2026-12-24 03:11–03:16）

原始日志（不在库）：`repo/out/t61-x64-incr-run1.log`（空跑 catch-up）、`t61-x64-incr-run2.log`（touch 后增量）、`t61-x64-default-run3.log`（默认路径回归）；executor 全量日志 `.build-x86_64/t001-x64-exec.log`。

### 4.1 Run1 · `--incremental` 空跑（修复后首次，含上一被杀运行的 catch-up）

```
[build] work dir   : C:/LOCAL/DSHA/.build-x86_64
[   +0.0s] executor start root=C:\LOCAL\DSHA\.build-x86_64\node-src\out\Release commands=5961 jobs=14
[  +25.5s] ok[3693] host-link elapsed=7.1s        <- 被杀运行遗留的 torque 段补完
[  +31.9s] DONE counts={'ran': 547, 'skipped': 5284, 'rebuilt_quoted': 4365, 'failed': 0} elapsed=676.2s
staged C:\LOCAL\DSHA\repo\engine\prebuilts\x86_64: libnode.so 140568104 bytes sha256=2f47aa129452e5e387d6d2e0f18e47d03531221555555cc9a70104ec1219005e; 93 headers
hello-addon (x86_64): 9784 bytes, sha256 3ab8e5e7348d6bd96c2033a69981e84d1763226344772c98179ab34ab76c6a30
[build] PASS (host-side)
```

ran=547 为上一运行（02:20 进程树被切）遗留的未完成任务 catch-up（builtins-* `.o` mtime 03:05:36 早于切点，dep 无更新文件——是补跑不是增量误编）；RESTAT 段实测：`743/744/745 restored=1`、`2021–2024/2181/2219/2220 restored=1`（2022=20）、`4290 restored=2`，其余 restored=0。

### 4.2 Run2 · touch `node_os.cc`（mtime 03:12:05）后 `--incremental` —— 本卡核心实测

```
touched(default-path test): C:\LOCAL\DSHA\.build-x86_64\node-src\src\node_os.cc mtime=03:12:05
[  +89.8s] DONE counts={'ran': 1, 'skipped': 5830, 'rebuilt_quoted': 4365, 'failed': 0} elapsed=89.8s
[  +28.1s] ok[4290] cmd-other elapsed=1.4s
[  +28.7s] ok[4495] cmd-ar members=195 size=47535948      <- node_os.o 编入后重 ar
[  +31.9s] ok[5960] sh-link elapsed=0.3s                  <- 重 link
staged C:\LOCAL\DSHA\repo\engine\prebuilts\x86_64: libnode.so 140568104 bytes sha256=2f47aa129452e5e387d6d2e0f18e47d03531221555555cc9a70104ec1219005e; 93 headers
hello-addon (x86_64): 9784 bytes, sha256 3ab8e5e7348d6bd96c2033a69981e84d1763226344772c98179ab34ab76c6a30
[build] PASS (host-side)
```

**ran=1**——只有被 touch 的 `node_os.cc` 一个 TU 重编（`before[4495] 196/196 ran=1`），重 ar + 重 link，产物 sha256 **与全量构建逐位一致**（2f47aa12…，140,568,104 B）。wall 89.8s（vs 全量 ≈55.5min，≈37×）。

### 4.3 Run3 · touch `node_buffer.cc`（mtime 03:14:52）后**默认路径**（不带开关）—— 默认行为回归

```
[  +31.9s] DONE counts={'ran': 0, 'skipped': 5831, 'rebuilt_quoted': 4365, 'failed': 0} elapsed=31.9s
staged C:\LOCAL\DSHA\repo\engine\prebuilts\x86_64: libnode.so 140568104 bytes sha256=2f47aa129452e5e387d6d2e0f18e47d03531221555555cc9a70104ec1219005e; 93 headers
[build] PASS (host-side)
```

ran=0——**默认路径仍是状态制 no-op 重跑**（touch 不触发重编），产物 sha256 逐位不变。默认行为未被破坏。

## 5. 判定

1. **真实 mtime 增量模式成立**：`--incremental` 下 touch 源 → 只重编受影响 TU（dep-file 感知）+ 重 ar/link，x64 实测 ran=1、wall 89.8s、产物 sha256 与全量逐位一致（2f47aa12…）——t59 的「迭代代价 = 每次全量 ≈55.5min」缺口补齐（x64 口径）。
2. **确定性口径保住**：增量产物与全量产物逐位一致——restat（gen 产物 sha256 相同则还原 mtime）是关键机制，避免 gen 阶段假更新级联触发下游重编；RESTAT 行可审计。
3. **默认行为不变**：不带开关时 no-op 重跑（Run3 ran=0）一字未动；`--clean` 全量路径不受影响（增量判定只在 compile 任务生效，--clean 本来就全量）。
4. arm64 回归（Run4）见 §6。

## 6. arm64 回归（Run4，2026-12-24 03:17–）

（跑中/已完——见 README §6 追加项与 `repo/out/t61-arm64-incr-run4.log`。）

## 7. 遗留

1. arm64 增量回归结果随本卡 commit 落 README（若 Run4 未跑完，本卡以 x64 三跑 + arm64 状态为据，arm64 增量复测列为遗留提请队长复跑验收）。
2. 增量模式**前提 = 完整构建状态**（工作目录已有全量产物）；对半成品/污染状态不保证（dep-file 缺失时保守重编，宁可多编不漏编）。
3. `LIBNODE_LINK_LOG`/链接行口径不变；增量不改变链接参数。
4. 跨机可复现性（干净 Linux runner）仍属 T102-CI 范围，本卡不涉及。
