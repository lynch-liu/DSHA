# S1-FORM · 「加载（dlopen）可用 ≠ 执行（exec）可用」口径（t48 收口）

> 收口对象：队外线 t23 提交 `70d7728a79e84086498a0af61f96e7dd8e8c543e` 结论 1 与 t25/t26/t29 dlopen×symlink×Enforcing Go 之间的表面矛盾。**不改写对方结论文本**，只立一条不矛盾的口径。

## 口径（一句话）

**在 app 沙盒域（`u:r:untrusted_app_34` × `app_data_file`/`apk_data_file`）内：`dlopen` 加载 `.so` 可用（t15/t25/t26 实测 Go），`exec` 执行 ELF 不可用（t23 实测 denied）——两条能力面由 SELinux 域的 `search`（加载）与 `execute_no_trans`（执行）两个独立权限决定，互不推导。**

## 证据链（每条可反查）

| # | 断言 | 证据 | 判定 |
|---|------|------|------|
| 1 | app 域 exec 被拒：`execute_no_trans` denied，shebang 脚本与直接 exec runner ELF 均被拒，`forkAndExec` 抛 `error=13, Permission denied`；run-as 域能 exec 但仅调试口径 | `spike/evidence/S-1/apk-form/README.md:13`（t23 `70d7728` 结论 1 原文） | exec 面 **No-Go**（app 域） |
| 2 | app 域 dlopen 可用：引擎改为进程内托管——bridge `.so` 进 APK `lib/`（jniLibs 属 `apk_data_file`，app 可 dlopen），`System.loadLibrary` 后守护线程调 `node::Start`，DT_NEEDED libnode/libc++_shared 由 dlopen 自动拉起 | `spike/evidence/S-1/apk-form/README.md:13`（同段解法）；t15 `de29b4d` APK 应用进程 dlopen 全绿零 shim | dlopen 面 **Go** |
| 3 | symlink 在 DT_RUNPATH 中被 bionic 跟随（tmpfs 域，四组合全 PASS），原子切换语义保住 | `spike/evidence/T001-RUNPATH/README.md:60`（t25 `fcb9d5b`） | 加载布局 Go |
| 4 | 同结论在真实 app 沙盒复现：候选 A（app 私有目录 symlink + RUNPATH）两台 × SELinux `Enforcing` AVC granted 零 denied | `spike/evidence/T001-RUNPATH-APP/README.md:58-59`（t26 `f3664d7`） | 加载布局 Go（app 域） |
| 5 | 直接指向真实版本目录（不经 symlink）同样可解析——可加载性不依赖 symlink | `spike/evidence/T001-RUNPATH-APP/README.md:40`（t29 `880027a` 真对照补跑，raw/06） | 加载布局 Go（对照） |

## 为什么不矛盾

- t25/t26/t29 的 Go 全部是 **dlopen（加载）**面：探针 `dlopen`+`dlsym`+调用，测的是链接器命名空间与 `search` 权限。
- t23 结论 1 的 denied 是 **exec（执行）**面：shebang 与 ELF 直接 exec 测的是 `execute_no_trans` 权限。
- 两个权限在 `app_data_file` 域上**同时存在但取值不同**：`search` granted（dlopen Go）、`execute_no_trans` denied（exec No-Go）。因此「symlink×RUNPATH Go」与「app 私有目录 exec 不可能」是同一域的两面，不冲突。

## 下游约定（t30/t43 已按此改约）

- **引擎 runner 一律进程内托管**（in-process `node::Start`），不依赖从 app 私有目录 exec 任何 ELF——exec 面在 app 域不可用的实测结论（t23）直接决定此架构。
- exec 型 runner 仅保留 run-as/manual 调试口径（`spike/evidence/S-1/apk-form/README.md:13`）。
- 装载布局（symlink + RUNPATH / `$ORIGIN`）按 t25/t26/t29 结论选型，与 exec 约束正交。

## 登记（本卡新增）

- 出包再现性：`spike/evidence/S-1/apk-form/README.md` L5 引用的 `C:\LOCAL\DSHA\out\t10\` 已不存在；替代 `spike/tools/s1-apk-form/build/aligned.apk` = 491,600,866 B（实测），但 build 目录未跟踪——出包不可从本仓单端复现（详见该 README「证据缺口登记」节）。
- `09-apkform-peek-cdp-events.jsonl` = 0 B；五个 `10-apkform-interact-*-cdp-events.jsonl` 各 294 B（仅一条 `Runtime.executionContextCreated`），交互结论效力在对应 stdout 件。
