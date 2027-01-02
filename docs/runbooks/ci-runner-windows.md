# CI self-hosted Windows runner · 装机需求清单与首次运行计划（t3）

> 状态：**装机与首跑未执行**（需用户确认远程权限后执行）。本文是 t3 的交付物：
workflow↔脚本接口一致性核验结论 + runner 装机清单 + 「待确认」运行计划。
证据口径：本机（ishan）实测值标注「本机」；runner 上未实测项一律不写成可用。

## 1. 现状盘点（2026-12-25）

- `.github/workflows/ci-apk-split.yml` 已入库、**未在 GH 实跑**；四个 workflow 中
  唯一需要 Windows runner 的就是它（ci-lint / engine-ledger / release-engine 均
  `runs-on: ubuntu-24.04`，云端 runner，不需要本机 runner）。
- t37 本地双包 PASS 产物在 `android/ci/out/`（已核验落盘）：
  `split-arm64-v8a.apk` = **163,927,011 B**、`split-x86_64.apk` = **168,207,319 B**，
  两包 G1/G2/G3 全 PASS（见 `android/ci/README.md` §7 台账）。
- 本机工具链已齐（`docs/environment-requirements.md` §0：JDK 21 / SDK build-tools
  37.0.0 + platform android-37.2 / NDK r30 / Python 3.12.10）。
- 常见 runner 安装路径扫描（`C:\actions-runner`、`C:\runner`、用户目录等）
  **未命中**——runner 本体尚未安装。
- 依赖清单参考：`work_env_recovery/env-manifest.json` + 恢复脚本
  `work_env_recovery/scripts/03-verify-environment.ps1`（装机后自检用）。

## 2. 关键决策点（需用户确认）：构建输入的供给

t103-split/build.ps1 与 build-split.ps1 的必需输入大多被 .gitignore 排除，
**干净 checkout 不会有它们**（`git ls-files` 实测为空）：

| 输入 | 体积 / 规模 | 现状 |
|---|---|---|
| `out/t10/apk-embed-dual/assets/engine/engine.zip` | 24,108,644 B | 本机有，未入库 |
| `out/t10/inputs/closure-extra/node_modules` | 13,313 文件 | 本机有，未入库 |
| `engine/prebuilts/arm64-v8a/libnode.so.stripped` | 112,194,968 B | 本机有，未入库 |
| `engine/prebuilts/x86_64/libnode.so.stripped` | 116,864,568 B | 本机有，未入库 |
| `out/t10/apk-embed-dual/lib/<abi>/`（libc++_shared.so 等） | — | 本机有，未入库 |
| `out/t10/inputs/engine-tree/bin/dsh.mjs` | — | 本机有，未入库 |
| `out/r4-runner/dist/engine` | — | t103 输入检查**强制存在**（即使传 -ClosureTree） |

（`.gitignore:71` 排除 `out/`；`engine/.gitignore:3` 排除 `prebuilts/`。）
注意 `release-engine.yml` 的 build-engine job 有同款 TODO：libnode 预编译产物
未入库、clean runner 不存在——同一个坑，方案应一并定。

三个方案（首跑建议 B，长期建议 A）：

- **方案 A · 干净 CI（长期口径）**：把上述输入作为受控 artifact/发布物入库
  （或由 provisioning 步骤从受控源恢复），workflow 默认 `github.workspace`
  checkout 即可复现。代价：仓库/制品存储涨 ~350 MB + 13k 文件；收益：CI 真正
  测的是入库代码。
- **方案 B · 同机演练（首跑最快）**：runner 就注册在本机（ishan），dispatch 时
  传 `repo_root='C:\LOCAL\DSHA\repo'` 读活树。workflow 已支持（t3 增补的
  `repo_root` 输入 + 产物归集步）。注意：此口径下 CI 跑的是活树不是 checkout，
  「CI 绿」≠「干净 checkout 可复现」，两个口径都要留。
- **方案 C · workflow 内 provisioning**：加一步从受控源（网络共享/发布物）恢复
  输入到 checkout。需要用户先提供受控源位置。

## 3. 装机需求清单（Windows self-hosted runner）

脚本内工具链路径为**硬编码**（见 §5 遗留事项），清单按脚本口径列：

| # | 组件 | 要求 | 备注 |
|---|---|---|---|
| 1 | GitHub Actions runner | 注册到本仓库，标签 `self-hosted` + `windows` | **需用户确认远程注册权限**；服务方式运行 |
| 2 | Windows PowerShell 5.1 | 系统自带 | workflow 已从 `shell: pwsh` 改为 `shell: powershell`，不再要求 pwsh 7 |
| 3 | JDK 21（Temurin 21.0.13.1+2） | `C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2` | 三个脚本硬编码；apksigner/keytool 依赖 |
| 4 | Android SDK | `%LOCALAPPDATA%\Android\Sdk`：build-tools **37.0.0**（zipalign / apksigner / aapt2 / d8）+ platforms **android-37.2** | build-tools 37.0.0 **不在 SDK 备份内，需在线装**（env-manifest notes）；SDK 走 LOCALAPPDATA，runner 须以同用户跑 |
| 5 | Android NDK r30 | `C:\Android\ndk\android-ndk-r30`（clang 21.0.0） | bridge/logshim 交叉编译 |
| 6 | Python 3.12 | `C:\Users\ishan\AppData\Local\Programs\Python\Python312\python.exe` | zip_audit.py / zip_stored.py，stdlib only，无第三方依赖 |
| 7 | Git | checkout 用 | runner 自带 |
| 8 | Node / pnpm | **本 workflow 不需要**（载荷是预构建 engine.zip，CI 链 = clang/javac/d8/aapt2/python） | 若 runner 将来还要服务其他 Windows workflow 再装；release-engine.yml 在 ubuntu 上，不需要 Windows runner |
| 9 | 磁盘 | 工作盘 ≥ 20 GB 空闲 | checkout + closure 13k 文件暂存 + 双 zip + 两个 ~165 MB APK + artifact |
| 10 | 网络 | runner 可出网到 github.com（收 dispatch / 传 artifact） | 构建本身无网络依赖 |

装机后自检：`powershell -ExecutionPolicy Bypass -File work_env_recovery\scripts\03-verify-environment.ps1`
（JDK/SDK/NDK/Python/build-tools 工具可用性逐项点名；-Boot/-Build 可选）。

## 4. 首次真实运行计划（待用户确认后执行，本任务不执行）

0. **用户确认**：① runner 注册（远程权限）；② §2 供给方案 A/B/C；③ runner 装本机还是新机。
1. **装机**：按 §3 装齐（本机方案 = 复用现有环境，只差 runner 本体）；跑 03-verify-environment.ps1 全绿。
2. **冒烟 dispatch**：`workflow_dispatch`，ABIs 默认 `arm64-v8a,x86_64`；方案 B 传 repo_root=`C:\LOCAL\DSHA\repo`，方案 A/C 不传。
3. **判读顺序**：预检步（fail-fast，缺失点名）→ 构建双包（~10 分钟，本机口径）→ verify G1/G2/G3 → artifact `apk-split-<run_id>`。
4. **期望结果**：arm64 163,927,011 B / x86_64 168,207,319 B 复现（与 android/ci/out 台账一致），G1/G2 PASS、G3 ok（156.3 / 160.4 MiB < 180 MB 软线）。
5. **归档**：ci-report-*.json 与本地产物 sha 对齐，回填 android/ci/README.md §7；首跑结论（含方案选择）同步看板。

## 5. t3 核验结论：workflow ↔ 脚本接口一致性

**已核验一致**：

- **apksigner JAVA_HOME**：verify-split-apk.ps1:25 与 t103-split/build.ps1:270 均在调用 apksigner
  前设 `$env:JAVA_HOME`（apksigner.bat 依赖它找 java）——两处口径一致；build-split.ps1 本身不直接调
  apksigner（签名委托 t103-split/build.ps1:270），链路无缺口。
- **zipalign LOCAL header extra**：zip_audit.py:54 从 **LOCAL header** 的 extra 长度（lh[28:30]）
  算 libnode.so 数据偏移（zipalign `-P 16` 的页对齐填充写 LOCAL extra，与 python zipfile
  暴露的 central-directory extra 不同）——与 t103 的 `zipalign -f -P 16 4`（t103-split/build.ps1:271）
  及 zip_stored.py 的 `.so STORED` 口径闭环一致。
- `-Abi @abis` 数组传参、默认 OutDir（`android\ci\out`）、产物文件名、artifact glob、
  `timeout-minutes: 45`（本机双包 ~10 分钟，余量充足）、`permissions: contents: read` +
  `persist-credentials: false` —— 一致。

**t3 修复（本任务内，已落仓）**：

1. workflow 此前**未传 -RepoRoot**：脚本默认 `C:\LOCAL\DSHA\repo`（build-split.ps1:24、
   verify-split-apk.ps1:15、t103-split/build.ps1:19），runner checkout 不会是该路径 → 首跑必挂。
   修复：增补 `repo_root` dispatch 输入（默认 `github.workspace`），构建/校验两步显式传参；
   repo_root 覆盖模式加产物归集步（artifact 上传口径不破）。
2. `shell: pwsh` → `shell: powershell`：脚本刻意 ASCII-only 兼容 Windows PowerShell 5.1
   （build-split.ps1:16-17 注释），原口径却要求 runner 装 pwsh 7 —— 改为 5.1 免装。
3. 新增「预检」步：工具链硬编码根 + 全部构建输入缺失时 fail-fast，错误直接点名缺什么。

**遗留（未改，需队长/用户定）**：

- **G3 语义文档/代码不一致**：android/ci/README.md §3 表写 G3「报告标注，不阻断构建」，
  但 verify-split-apk.ps1:65 `$allPass = $g1ok -and $g2ok -and ($status -eq 'ok')` 使
  `soft_exceeded`（180–220MB）也 FAIL。实测两包 156.3/160.4 MiB < 软线，当前无影响；
  按 PRD「软线只报告」口径需二选一改文档或改代码（政策决定，非本任务范围）。
- **工具链路径硬编码**（ishan 用户 + 固定盘符）：runner 必须同用户/同路径，或后续参数化
  （build.ps1 / verify-split-apk.ps1 / t103-split/build.ps1 的 $JdkHome/$Py/$NdkHome）。
  预检步已让缺失 fail-fast 点名，参数化列为 follow-up。

## 6. 首跑风险登记（诚实标注）

- 预检步在干净 checkout + 方案未定时**会红**（点名缺输入）——这是设计行为，不是故障；
  先定 §2 方案再 dispatch。
- 同机方案 B 下 CI 跑活树：工作树若有未提交改动，产物与入库代码可能不一致（口径见 §2）。
- 装机验证（装机到设备/模拟器）**不在 CI 门禁内**（android/ci/README.md §6 已知边界；
  t63 曾实测 build.ps1 直出 x64 包 install 失败，根因未根治），CI 绿 ≠ 可装机。