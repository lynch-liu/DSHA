# 交付通道提请单：干净重建 vs 带外发布（待用户拍板）

> **状态：待用户拍板。** 本卡为 U-3（装配通道，已拍板 C＝AAB per-abi split，stored 档，落档
> `748b50b56fbd35494d0fdf130d3a941648241aae`）连带的**交付通道**决策前置件，只预研对比、不代拍。
> 行数/字节口径：字节级 LF 计数（Windows PowerShell 5.1 的 `Get-Content` 不带 `-Encoding UTF8`
> 会按 CP936 吞 LF，陷阱见 `spike/evidence/BOARD-SYNC/README.md` §5 @`dbeb99d04ebe7959ed70b60df663e87ce2f828cc`）。

## 0 事实基线（本卡实测，2026-12-23）

| 事实 | 实测值 | 依据 |
| --- | --- | --- |
| `engine/prebuilts` 是否入库 | **否**：`engine/.gitignore:3` = `prebuilts/`；`git ls-files engine/prebuilts` = **0 行** | `engine/.gitignore:1-3`（注释写明「体积大且可由 build-libnode.sh 零人工步骤重建，不入库」）；本卡 `git ls-files` 实测 |
| 磁盘上现有产物规模 | **194 文件 / 584,290,460 B**（arm64-v8a 6+3+78+13、x86_64 3+78+13，含两 ABI libnode.so、头文件、TOC、SHA256SUMS.json、baseline） | 本卡 `Get-ChildItem repo/engine/prebuilts -Recurse -File` 实测 |
| CI 骨架自己的声明 | build-engine job 里「恢复 libnode 预编译产物」一步**故意硬失败**，错误文案写明：clean runner 上 `engine/prebuilts/arm64-v8a` 不存在，「需先把 T001 的 arm64-v8a 预编译归档上传为受控 artifact/发布物，再在此下载恢复」 | `.github/workflows/release-engine.yml:280-284`（T102-PREP 骨架 @`008f2214eba3772169ce83f4f3428409cfa13985`） |
| 产物身份基准 | x86_64 libnode.so **140,568,104 B / `b497c3cc…`**；strip 三档 116,864,568 / 116,865,312 / 26,314,648 B（**口径注记（t52 `f54cec5e` + 队长定夺）：基准件为 730e8dc（-llog）修复前陈旧产物，DT_NEEDED 无 liblog.so；**当前 operative 产物＝`2f47aa12…`**（修复后，含 liblog.so）——基准件仅作历史对账锚保留） | `c9f97721ecdcb53902b2775572ceb48647d43705` 提交语；`9f3173ca56ce98c9a2d5b45db1b382734dca2353`（t17 复核） |
| **干净重建对账（2026-12-23 23:34 实测）** | **非逐位一致**：`bash repo/engine/build-libnode.sh x86_64 --clean` 产出 sha256 `2f47aa129452e5e387d6d2e0f18e47d03531221555555cc9a70104ec1219005e`（同尺寸 140,568,104 B），与入库基准 `b497c3cc…` **不同**；hello-addon x86_64 N-API ABI 复核全绿（9784 B，DT_NEEDED/SONAME/导出符号全对） | 队长侧 job `pwsh-6612331a0ee04395`（22:27 起跑，executor 3993.6s，exit 0）；产物 sha256 实测 |

**结论先行**：两案都绕不开「新克隆/clean runner 拿不到 libnode」这个已实测事实（`.gitignore:3` + `ls-files=0`）；
分歧只在**谁在什么环节把它造出来或取回来**。

## 方案一：干净重建（每次从源码现造）

### 可复现命令

```bash
bash repo/engine/build-libnode.sh arm64-v8a        # 工作目录默认 <workspace>/.build
bash repo/engine/build-libnode.sh x86_64           # 工作目录默认 <workspace>/.build-x86_64（不得与 arm64 共享 out/Release）
# 诊断/复现口径开关（build-libnode.sh:65-74 usage）：
#   LIBNODE_LINK_LOG=1（默认）链接带 -llog → DT_NEEDED liblog.so，设备免 shim
#   LIBNODE_STRIP=1        staging 后发 prebuilts/<abi>/libnode.so.stripped 供体积核算
```

### 依赖清单

| 依赖 | 值/要求 | 依据 |
| --- | --- | --- |
| NDK | **r30**（默认 `C:/Android/ndk/android-ndk-r30`，脚本校验 `clang++.exe` 存在） | `engine/build-libnode.sh:28`、`:132-134` |
| Python | >= 3.10（找不到即 exit 1） | `engine/build-libnode.sh:114-126` |
| 宿主工具 | MinGW GCC + Ninja（Git Bash；缺失时 `bootstrap_host_tools.py` 自动拉取，或复用另一 ABI 工作目录里已 bootstrap 的宿主工具） | `engine/build-libnode.sh:135-157` |
| PowerShell | hello-addon 交叉编译步需要 | `engine/build-libnode.sh:207-214` |
| 构建机磁盘 | 本卡实测现有工作目录：node-src **2,678,967,908 B / 59,915 文件**；arm64 `.build` **4,740,540,931 B / 91,084 文件**；x86_64 `.build-x86_64` **882,229,292 B / 48,247 文件**（增量形态，复用 arm64 宿主工具） | 本卡 `Get-ChildItem` 实测（CI runner 上的需求未实测，见下） |
| CI 变量 | `ANDROID_API=26`（native 地板，不得为打包抬高）；`APK_MIN_SDK=31` 仅 manifest 面；`T001_JOBS=14` 默认 | `engine/build-libnode.sh:37-39`、`:29-38` |
| 签名密钥 | **不适用**（重建不涉发布签名；签名属 publish 通道，见方案二） | — |

### 时长

| 项 | 值 | 口径 |
| --- | --- | --- |
| arm64 全量干净重建 | **待实测**（本轮只跑了 x86_64；arm64 全量重建未跑，不得外推） | t39 arm64 卡或后续实测 |
| **x86_64 全量干净重建** | **实测 ≈ 67 分钟**（22:27:10 起跑 → 23:34:01 libnode.so staging 落盘；executor 3993.6s + prepare/staging/addon） | job `pwsh-6612331a0ee04395` 实测，`--clean` 全量 |
| 增量复用（同工作目录） | 待 t39 实测（本轮 `--clean` 未覆盖增量口径） | 同上 |

### 失败模式

1. **新克隆/clean runner 拿不到 libnode**——`.gitignore:3` = `prebuilts/` 且 `git ls-files engine/prebuilts` = 0（已实测）。重建案对此的应答即「现场造」，CI 侧需把编译步接进 workflow（现骨架无此 job，见对比表）。
2. **两 ABI 工作目录不得共享 `out/Release`**：configure 拥有该目录，arm64 产物不会被 x64 调用重建（脚本注释明示）。误共享会污染产物。`engine/build-libnode.sh:13-16`。
3. **`ANDROID_API` 与 `APK_MIN_SDK` 混用**：抬高 native API 会改 libc 符号依赖面；两者在脚本里刻意分离。`engine/build-libnode.sh:29-38`。
4. **宿主/target 工具链分裂**：obj.host V8 用 ARM64 target defines + V8 arm64 simulator，host 编译走 MinGW GCC（接受 48 字节布局补丁），target 代码一律 NDK r30 clang——只改 host defines 是已知陷阱。`engine/build-libnode.sh:7-10`。
5. **网络依赖**：node 源码检出 + 宿主工具下载（bootstrap），离线构建机不可用。

## 方案二：带外发布产物（受控渠道分发二进制）

### 发布/恢复步骤

1. 把 prebuilts 受控集——**libnode.so、libnode.so.TOC、SHA256SUMS.json**（CI 骨架点名的三件，`.github/workflows/release-engine.yml:283`）——上传发布渠道（GitHub Releases 或自建+镜像，D-7 未拍板）。
2. build-engine job 下载恢复进 `engine/prebuilts/<abi>/`（`release-engine.yml:280-284` 的占位硬失败步正是为这一步留的接线点）。

### 依赖清单

| 依赖 | 值/要求 | 依据 |
| --- | --- | --- |
| 发布渠道 | **D-7 未拍板**（GitHub Releases vs 自建发布服务+镜像）；走此案则 D-7 成为前置 | `docs/decisions/D-3-engine-delivery.md` 决策面；本卡提请 |
| 产物对账 | `SHA256SUMS.json` 与 libnode.so 逐件 sha256（t17 身份复核口径：b497c3cc 一致、ELF64/EM_X86_64、ANDROID_API 26 与 APK_MIN_SDK 31 分立、elf_alignment 3×16384） | `9f3173ca56ce98c9a2d5b45db1b382734dca2353` |
| 存储/分发体积 | 584,290,460 B / 194 文件（本卡实测磁盘全量；按 ABI 拆包后每包约为其一半量级，**拆分体积待实测**） | 本卡实测 |
| CI 变量 | `NODE_VERSION=24.22.3` 必须与 `engine/prebuilts/arm64-v8a/SHA256SUMS.json` 的 node_version 一致（骨架 env 注释明示） | `.github/workflows/release-engine.yml:46-47` |
| 签名密钥 | 发布件签名属 publish job（T501）：ed25519 私钥只从 environment: release 的受保护 secret 读，绝不打印、绝不进 artifact | `.github/workflows/release-engine.yml:344-396` |
| 留存策略 | artifact retention 90 天 vs 持久归档（发布清单要长期重下）——T501 定 | `.github/workflows/release-engine.yml:349-352` |

### 时长

| 项 | 值 | 口径 |
| --- | --- | --- |
| 上传/分发一版双 ABI | **待实测**（本卡无数据，不填估计值） | — |
| CI 内恢复（下载 584 MB 级） | **待实测**（体积为实测、耗时无数据） | — |

### 失败模式

1. **渠道不可用/版本 skew**：产物与脚本、NDK 组合漂移后，渠道上的旧产物与新代码不匹配；需 sha256 对账 + 版本三元组（node_version/ANDROID_API/产物哈希）锁死。
2. **哈希对账失败即红**：CI 骨架的复核路径（下载 → 复核版本与摘要 → 注入）天然会把不一致打成 job 失败。`.github/workflows/release-engine.yml:229-231`。
3. **留存断档**：90 天 artifact retention 之外无持久归档 ⇒ 老版本拿不回（发布清单要长期重下的场景）。
4. **密钥管理**：签名私钥的生成/轮换/公钥分发属 T501，未接线。

## 下游影响面对比表

| 面 | 方案一 干净重建 | 方案二 带外发布 | 需新增什么 |
| --- | --- | --- | --- |
| **t43 出包**（U-3=C 每 ABI 单包 stored） | **支持**：出包前按 ABI 现场重建，产物新鲜且与源码同源 | **支持**：下载恢复后出包 | t43 流程里把「取产物」这一步二选一接线（两案都只需改这一步） |
| **CI**（T102-PREP 的 release-engine.yml 骨架） | **不支持（现状）**：骨架无编译 job，clean runner 上 prebuilts 不存在；L280-284 占位即缺口 | **支持（骨架已留位）**：L280-284 占位硬失败步就是为「下载恢复」准备的接线点 | 重建案：workflow 里新增 libnode 编译 job（Linux runner + NDK r30 + 磁盘配额 + Python + 宿主工具 bootstrap，时长未知）；带外案：新增产物上传 job + 渠道凭据 |
| **D-7 发布渠道** | **不依赖**：产物只活在 CI artifact/构建机，不进发布渠道 | **强依赖**：D-7 拍板成为前置（渠道选择、留存、签名） | 带外案：D-7 本身；重建案：无 |
| **可复现审计口径** | **中（2026-12-23 实测降档）**：同脚本同 NDK 同 API 可重放、产物**功能等价**（hello-addon ABI 全绿），但 **x86_64 干净重建与入库基准非逐位一致**（`2f47aa12…` vs `b497c3cc…`，同尺寸）——**勘误（t52 `f54cec5e`）：variance 根因＝源码漂移**——基准 b497c3cc 早于 t25/730e8dc 的 `-llog` 链接开关（09:27 构建），重建 2f47aa12 晚于修复（22:27），两次构建隔了一次源码修复，**非构建不确定性**；DT_NEEDED 4→5 条、.dynstr +10 B、节表整体平移均与 -llog 一致。**同源同开关逐位可复现**由 t54 arm64 口径正证；审计口径采纳**严格档（A）**：`LIBNODE_LINK_LOG` 显式记进 build-meta（建议字段 `link_liblog`）、工具链版本钉进 meta | **中**：依赖渠道留存与哈希对账记录；产物可核（sha256）但不可从本仓重放 | 带外案：渠道留存与对账记录入证据目录；重建案：variance 溯源 follow-up |

## 仍缺的输入（拍板前须补齐，不代拍）

1. **t39 重建实测时长**（arm64/x86_64 全量与增量）——x86_64 全量已实测（≈67 分钟，§方案一 时长表）；arm64 全量与增量仍未实测，不得用 x64 数据外推。
2. **产物 sha256 对账结果**（`SHA256SUMS.json` vs 发布物逐件）——带外案的对账前提。
3. **D-7 渠道选择**——仅当走带外发布时才是前置；走重建则 D-7 权重下降（但 publish job 的签名/归档仍与其相关）。

## 状态

**待用户拍板。** 本卡只预研对比；队长据此向用户提请，拍板落档另行登记（参照 U-3 的「拍板登记」节格式
@`748b50b56fbd35494d0fdf130d3a941648241aae`）。

> **拍板登记（2026-12-23 15:00，队长转达用户原话「libnode 产物走『干净重建』」）**：**方案一（干净重建）已采纳**。
> ⇒ ①「时长」格由 x86_64 干净重建 job 实测补齐（返场后队长侧起后台 job，t39 两次中断教训已固化）；② 方案二（带外发布）**降级为备选**，其 CI 留位（`release-engine.yml:280-284`）保留不动；③ **D-7 发布渠道转为「条件触发」**——仅当将来改走带外发布时才成为前置（`:71`/`:98` 口径不变）；④ 遗留 follow-up：**重建案在 CI 里没有 job**（对比表 `:98` 点名的不对称），发布 job 需另立卡补。
>
> **① 实测回填（2026-12-23 23:34，job `pwsh-6612331a0ee04395`）**：x86_64 `--clean` 全量 **≈67 分钟**（executor 3993.6s，exit 0，5961 命令/14 jobs）；产物 140,568,104 B / sha256 `2f47aa129452e5e387d6d2e0f18e47d03531221555555cc9a70104ec1219005e`——**与入库基准 b497c3cc 非逐位一致**（同尺寸不同哈希；**勘误 t52 `f54cec5e`：根因＝源码漂移（两次构建隔 730e8dc 的 -llog 开关），非构建不确定性；「逐位可复现」主张可恢复，待 t54 arm64 同源正证**）。arm64 全量与增量口径仍未实测，不得外推。**交付通道结论不受影响**（重建产出功能等价可用产物），但「逐位可复现」主张已按 §对比表 降档为「功能等价重建」。
