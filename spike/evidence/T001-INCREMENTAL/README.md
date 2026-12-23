# T001-INCREMENTAL — 构建脚本真实 mtime 增量模式（t61）

## 目的

t59 实证：构建脚本的「重跑」路径是**状态制 no-op 重跑**（产物齐全即全跳过，与源 mtime 无关；
touch 源文件不触发重编），迭代改码一次代价 = 全量 ≈55.5min（x64）/ ≈57min（arm64）。
t61 给 `engine/build-libnode.sh` 加**可选** `--incremental` 开关（默认行为不变）：改源码后只重编
受影响 TU（dep 文件感知，含头文件），随后照常重跑归档/链接/生成；产物 sha256 必须与全量构建
逐位一致（x64 `2f47aa12…` / arm64 `196caf28…` 回归断言）。动机：x86_64 bridge 线程生命周期
修复（t43/t53 定的真缺陷）需要大量迭代循环。

## 环境

- 主机：Windows 11 x64（本地时区），Git Bash = `C:\Program Files\Git\bin\bash.exe`
  （GNU bash 5.3.20(1)-release，cygwin）；Python 3.12.10；NDK r30（`ANDROID_NDK_ROOT`）。
- 代码基线：`repo/engine/tools/libnode_exec.py`（executor）+ `repo/engine/build-libnode.sh`
  （driver）改动；产物与 prebuilt 一字节不动。
- 工作目录：x64 = `C:/LOCAL/DSHA/.build-x86_64`（t55 全量状态），arm64 = `C:/LOCAL/DSHA/.build`
  （t54 全量状态）。两目录均已有完整构建状态（out/Release + 全部 .o + dep 文件）。

## 命令

```bash
# x64 增量（touch node_os.cc 后）
cd /c/LOCAL/DSHA/repo
bash engine/build-libnode.sh x86_64 --incremental

# x64 默认路径回归（不带开关，touch 另一源后）
bash engine/build-libnode.sh x86_64

# arm64 增量（touch 源后，默认 ABI）
bash engine/build-libnode.sh --incremental
```

executor 侧改动：`libnode_exec.py` 新增 `--incremental`（argparse，默认关）；
`Build.__init__(..., incremental=False)`；`compile_task` 跳过条件增加
`not stale`，`stale = self._sources_newer_than_obj(outp, dep, argv)`（源/头 mtime vs .o mtime，
dep 文件感知，缺失 dep 或无法判定时保守重编）。归档/链接/生成/touch 阶段每次照跑（链接确定性
由 do_shlink 保证）。`build-libnode.sh` 透传开关 + usage/头注更新；`--clean` 语义未动。

## 原始输出

（见 raw/ 子目录：x64 增量全量脚本输出、x64 默认路径回归输出、arm64 增量输出、两次 executor
日志摘录与 sha256 对比。executor 日志在各自工作目录 t001-x64-exec.log / t001-exec.log。）

## 判定

全部实测通过（native2，2026-12-24，证据 `repo/out/t61-*.log` + `T001-X64-REPRO/t61-incremental.md`）：

| 场景 | 命令 | ran | 耗时 | 产物 sha256 | 结论 |
|---|---|---|---|---|---|
| x64 增量（touch node_os.cc） | `bash engine/build-libnode.sh x86_64 --incremental` | **1**（仅 node_os.o；另有空跑 catch-up ran=547/676s 一次） | 89.8s | `2f47aa129452e5e387d6d2e0f18e47d03531221555555cc9a70104ec1219005e` | ✅ 真实 mtime 增量，产物与全量逐位一致 |
| x64 默认路径回归（touch node_buffer.cc，不带开关） | `bash engine/build-libnode.sh x86_64` | **0**（5831 全跳过） | 31.9s | 同上不变 | ✅ 默认行为未破坏（状态制 no-op） |
| arm64 增量（touch node_os.cc，干净状态） | `bash engine/build-libnode.sh arm64-v8a --incremental` | **1** | 91.6s | `196caf28e6a789135b26394d4756aa33a8e0f1a24e6bd08ed54bf25b7c9b2a49` | ✅ 单 TU 增量，产物逐位一致 |
| arm64 增量（陈旧状态首次启用） | 同上（t54 no-op 重跑后） | 2056（级联 catch-up） | 46.8min | 同上逐位一致 | ⚠ 见遗留①：一次性级联，非缺陷 |

三次端到端均 `[build] PASS`（含 hello-addon ABI 校验），产物与 prebuilt 一字节未动前态即可复现。**核心断言成立：增量模式只重编受影响 TU，重 ar/link 后产物 sha256 与全量逐位一致（x64 2f47aa12 / arm64 196caf28）。**

## 遗留

1. **级联 catch-up（实测行为，非缺陷）**：默认模式 no-op 重跑会刷新 gen 产物 mtime（genccode/torque/mksnapshot 每次运行都重写 gen/*.cc、icudt78_dat.S 等）；restat 仅在「size 变且 sha256 相同」时还原 mtime，**size 相同的重写不覆盖**——若 gen 产物在 no-op 重跑中被重写且 size 不变，遗留「gen 产物比 .o 新」的陈旧状态。增量模式首次启用时把历史欠账一次性 catch-up（arm64 实测 ran=2056/46.8min），之后状态干净（Run5 实测 ran=1/91.6s）。**缓解**：迭代循环中统一用 `--incremental`；若中间跑过默认 no-op 重跑，下一次增量付一次级联代价。建议后续卡把 restat 扩展为无条件 sha256 判定（覆盖 size 相同的纯 mtime 重写）。
2. dep 文件缺失/无法判定时保守重编（宁可多重编不漏编）；`--clean` 全量路径与确定性口径未动（t55/t54 全量构建即其回归）。
3. 队长复跑验收命令：`cd repo/engine && touch ../.build/node-src/src/node_os.cc && bash build-libnode.sh x86_64 --incremental`（x64，预期 ran=1、sha256 2f47aa12）；arm64 同理。
