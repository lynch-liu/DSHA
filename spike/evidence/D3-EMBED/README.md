# D-3 内嵌形态设计（t14）：装载布局 · 接口变更 · 体积账 · 升级口径

**任务**：t14（D-3 = 引擎内嵌进 APK，用户已拍板） **执行**：pack2（attempt 3，attempt_id f7072eed-8ed4-4ab3-888c-4a72620c96d8）
**边界**：只做设计与主机侧干跑——不建 Gradle 工程、不碰 repo/android/、不签名、不 commit。产物为**主机侧暂存树 + 清单**，不是已打包 APK。
**证据源**：`out/t14/`（gitignore，不入库）下的原始日志；本文只摘录关键行，不改写。

---

## 〇、结论速览

1. **装载布局定案**：`libnode.so` + `libc++_shared.so` 走 **APK 原生库通道 `lib/<abi>/`**（System.loadLibrary 语义 + linker namespace）；纯 JS 引擎载荷（engine.zip + 清单）走 **`assets/engine/`**，壳首启解包到 `no_backup/engine/<sha16>/`（或 `files/`，U-3 待用户拍板）后启用。**libnode 不进 engine.zip**——PRD:76（Android 14+ 禁止 dlopen 未随 APK 分发的 .so）+ R4 探针（shell 域与 app 进程 namespace 语义不同）双重约束。
2. **接口变更**：`engine-pack.mjs` **零改动**（t3 确定性干跑重跑哈希一致，见 §二）；`build-engine.sh` 新增 `--layout apk-embed`、`--runtime-libs`、`--abis`；新增包装器 `engine/tools/engine-apk-embed.mjs` 产出 `apk-embed-manifest.json` + 暂存树（`assets/engine/*` + `lib/<abi>/*`）。
3. **体积账（核心数字，decimal MB=1e6 B）**：

| 档 | 打包模式 | native（strip-unneeded） | 估算 APK | 对照 PRD §8（软 180 / 硬 220） |
|---|---|---|---|---|
| ① 单 ABI arm64 | stored（useLegacyPackaging=false） | 121.68 MB | **144.5–146.5 MB**（+壳 1–3 MB + 引擎 JS 待 t10） | 软上限内；硬上限内 |
| ② 双 ABI arm64+x86_64 | stored | 243.36 MB | **266.2–268.2 MB** | **必然爆**（native 已超 220） |
| ③ 单 ABI arm64 | legacy-deflate（useLegacyPackaging=true，.so 压缩） | 42.86 MB | **65.7–67.7 MB** | **可行且余量最大** |
| ④ 双 ABI | AAB per-abi split | 每包 = ① 的数 | 每包 **144.5–146.5 MB**（stored）/ **65.7–67.7 MB**（deflate） | 双 ABI 的唯一可行分发形态 |

   **哪一档可行 / 哪一档必然爆**：② 双 ABI stored **必然爆**（仅 native 就 243 MB > 220 MB 硬上限，与 strip/压缩无关）。① 单 ABI stored 可行但贴近软上限。③ 单 ABI deflate 最省。④ AAB split 是「双 ABI（U-1 已拍板）+ 体积」同时成立的唯一解：每个 per-abi APK 都等于①的量级。
   **缓解项**（按优先级）：strip-unneeded（−26.6 MB/ABI）→ legacy-deflate（−78.8 MB/ABI，代价：extractNativeLibs=true + 安装时解包 + Android 10 以下注意）→ 只发单 ABI → AAB per-abi split → dist 已在 engine.zip 内压缩（0.5 MB 量级，无关大局）。
4. **升级口径**：内嵌不影响后续 OTA 通道（M3），但首发包体积换升级灵活性——见 §五。

---

## 一、装载布局设计（逐条查证）

### 1.1 通道划分

| 载荷 | 通道 | 理由 |
|---|---|---|
| `libnode.so`（node 运行时） | `lib/<abi>/libnode.so` | System.loadLibrary 只认 lib/ 通道；linker 从 APK 内页对齐 mmap（extractNativeLibs=false 时无需安装解包）。PRD:76：Android 14+ 禁止 dlopen 未随 APK 分发的 .so——「塞进 engine.zip 压缩发布」不合法。R4 探针（repo@1e0e26a，证据 `../R4-PROBE/README.md`）证明 shell 域与 app 进程 linker namespace 语义不同，app 进程内行为**待真机/模拟器 APK 验证**（见 §六 待核实 #1）。 |
| `libc++_shared.so`（DT_NEEDED 闭包） | `lib/<abi>/libc++_shared.so` | libnode 的 DT_NEEDED 含 libc++_shared.so；R4 探针矩阵 I/J 证明依赖闭合的 DSO 闭包才能 dlopen 成功。与 libnode 同通道、同页对齐约束。 |
| 引擎 JS 载荷（engine.zip + engine-manifest/sha256/size-report） | `assets/engine/` | 纯 JS/资源，APK 内压缩存储（实测 deflate-9 后 511,321 B，t3 基线）；assets 可压缩、体积小，不占 native 通道。 |

### 1.2 asset 是否需要首启解包——**需要**，且是设计的一部分

- **assets 是 APK 内只读流**：无法 dlopen（不是文件系统路径）、Node 的 fs/require 不能直接在 ZIP 流上执行。解包到应用私有目录是硬约束，不是优化。
- **解包目标**：`no_backup/engine/<engine.zip sha256 前 16 位>/`（推荐）或 `files/engine/<sha16>/`。
  - 推荐 `no_backup/`：引擎是 APK 的派生物，可随时从 assets 重解，不该进云备份（files/ 会被 Android Backup 传走，百 MB 级浪费流量与隐私面）。
  - `files/` 作为备选：换来换机恢复免重解。**放哪个是 U-3，已登记待用户拍板**（含安装后磁盘占用口径：解包后 native 仍由 linker 直接 mmap APK 内 lib/，落盘只有 ~0.5 MB 的 JS 树 + 缓存）。
- **解包流程**（写进 apk-embed-manifest.json `install` 段）：首启流式解包 → 整树 sha256 校验 → 原子 rename 启用；失败回退重解，不动 native。
- **libnode 不解包**：lib/ 通道由 linker 直接从 APK 映射（extractNativeLibs=false），零落盘。

### 1.3 Android 12+ 约束逐条查证

| 约束 | 状态 | 依据 |
|---|---|---|
| `extractNativeLibs=false`（AGC 现代默认，targetSdk≥23）下 .so 必须 stored 且页对齐 | 采纳 | APK 原生库通道的标准语义；本设计 lib/ 下 .so 全部实测 PT_LOAD p_align=16384（§二），满足 16 KB 页（Android 11+ 设备）与 4 KB 页设备双兼容 |
| `extractNativeLibs=true`（legacy）允许 .so 压缩，但安装时解包到 /data/app，Android 10 以下有 dex2oat 兼容注意 | 采纳为可选档 | ③ 档体积账的代价项；首发是否启用属打包配置决策，数字已备好 |
| `useEmbeddedDex` | 不适用 | 影响 dex 打包（pre-API 29），与 native 通道无关 |
| 只读 asset 无法 dlopen | 成立并已按此设计 | assets → 首启解包到 no_backup//files/（§1.2） |
| Android 14+ dlopen 未随包 .so 被禁 | 成立 | PRD:76；libnode 必须在 lib/ 通道 |

**未在真机/模拟器验证的**（诚实边界）：app 进程内 dlopen libnode 是否仍需 R4 探针里的 liblog shim（shell 域测出 libnode 缺 DT_NEEDED liblog，app namespace 可能解析 liblog）——**未验证前不得声称 T001 产物可直接上线**（沿用 R4 §四 口径）。

---

## 二、主机侧干跑（原始输出摘录；完整日志 `out/t14/*.log`）

环境：Windows + Git Bash；Node v24.22.3（dsh-next-primary-runtime）；预编译 `engine/prebuilts/{arm64-v8a,x86_64}/`；`libc++_shared.so` 取自 NDK r30 sysroot 真件（arm64 9,485,032 B / x86_64 9,091,400 B，经 `--runtime-libs` 传入）。

### 2.1 t3 原路径回归（证明 zip 布局未被破坏）

命令：`build-engine.sh --dry-run-fixture --allow-reference-dist … --out out/t14/zip-regression`（默认 `--layout zip`）

```
[engine-pack] payload: 31 文件 / 940027 B / 清单摘要=fe36a81f2402f97dfd56ec966d16c049fa5d18332e485e6c4f74f357a9fd394c
[engine-pack] engineSha16=9d95e038f53a9bbf（sha256=9d95e038f53a9bbfa3ddf54023b135fa67f50a93ebb65ee5110a5c1b96d7baac）
[engine-pack] engine.zip: 511321 B / sha256=967efffcc920aedb47e2805409e74d6362414f21c724cd7bfbb1be9b71f85def
[engine-pack] 体积: 原始 940027 B → 归档 511321 B（节省 45.61%，归档/原始=0.5439）
[engine-pack] artifact-name=engine-dryrun-fixture-9d95e038f53a9bbf
[engine-pack] PASS（dry-run-fixture；非发布件）
zip-regression exit: 0
```

**哈希与 t3 验收基线逐字节一致**（engine.zip sha256=967efffcc920aedb47e2805409e74d6362414f21c724cd7bfbb1be9b71f85def；engineSha16=9d95e038f53a9bbf）→ engine-pack.mjs 零改动成立。

### 2.2 apk-embed 单 ABI（arm64-v8a，真预编译）

```
[engine-apk-embed] layout=apk-embed profile=dry-run-fixture releaseEligible=false
[engine-apk-embed] lib/arm64-v8a/libc++_shared.so: 9485032 B sha256=7466ed09… ELF64 AArch64 PT_LOAD p_align=[16384,16384,16384] min>=16384 PASS
[engine-apk-embed] lib/arm64-v8a/libnode.so: 138701472 B sha256=0cde2414… ELF64 AArch64 PT_LOAD p_align=[16384,16384,16384] min>=16384 PASS
[engine-apk-embed] 16KB 对齐断言（arm64-v8a libnode.so）：实测 PT_LOAD p_align=[16384,16384,16384] min=16384；记录核对：SHA256SUMS.json 无 elf_alignment 记录段，仅实测
[engine-apk-embed] assets/engine/engine.zip: 511321 B sha256=967efffc…（1 ABI 字节一致）
[engine-apk-embed] apk-embed-manifest.json: 5737 B sha256=5f92cea5…
[engine-apk-embed] PASS
apk-embed-arm64 exit: 0
```

### 2.3 apk-embed 双 ABI（arm64-v8a + x86_64，真预编译）

```
[engine-apk-embed] lib/arm64-v8a/libnode.so: 138701472 B sha256=0cde2414… PT_LOAD p_align=[16384,16384,16384] PASS
[engine-apk-embed] lib/x86_64/libnode.so: 140568104 B sha256=b497c3cc… PT_LOAD p_align=[16384,16384,16384] PASS
[engine-apk-embed] lib/x86_64/libc++_shared.so: 9091400 B sha256=7918ebd0… PT_LOAD p_align=[16384,16384,16384] PASS
[engine-apk-embed] 16KB 对齐断言（arm64-v8a libnode.so）：实测 min=16384；SHA256SUMS.json 无记录段，仅实测
[engine-apk-embed] 16KB 对齐断言（x86_64 libnode.so）：实测 PT_LOAD p_align=[16384,16384,16384] min=16384；SHA256SUMS.json 记录 min=16384 all=[16384,16384,16384] 与实测一致
[engine-apk-embed] assets/engine/engine.zip: 511321 B sha256=967efffc…（2 ABI 字节一致）
[engine-apk-embed] artifact-name=apk-embed-dryrun-fixture-967efffcc920aedb
[engine-apk-embed] PASS
apk-embed-dual-real exit: 0
```

**对齐断言两枚 ABI 都验**（队长要求）：arm64 实测（无记录段可核对，标注）；x86_64 实测与 SHA256SUMS.json 的 elf_alignment 记录**逐段一致**。四枚 .so（双 ABI × libnode/libc++_shared）全部 PASS；manifest `pageSize16k.checked` 逐文件留档。

**多 ABI 一致性门禁**：两 ABI 的 engine.zip sha256 逐字节一致（纯 JS 载荷与 ABI 无关），不一致即 fail closed——已验证通过。

---

## 三、接口变更清单（进 M1 T102/T107 的约定）

### 3.1 新增/变更（build-engine.sh + 新增 engine-apk-embed.mjs）

| 项 | 类型 | 说明 |
|---|---|---|
| `--layout apk-embed` | 新增参数 | 走内嵌暂存树；默认 `--layout zip`（t3 路径不变，回归已证） |
| `--runtime-libs <dir>` | 新增参数 | 各 ABI 的 `libc++_shared.so` 等运行时库目录（`<dir>/<abi>/libc++_shared.so`）；预编译目录不含该文件（R4 事实），必须显式提供，缺失即 fail closed |
| `--abis <list>` | 新增参数 | 单 ABI（默认 arm64-v8a）或多 ABI（`arm64-v8a,x86_64`）；每 ABI 独立过 engine-pack 全部门禁 |
| 产物 `apk-embed-manifest.json` | 新增产物 | schemaVersion 1 / kind apk-embed-bundle；含 abis[].libs（字节+sha256+ELF 对齐）、archive（assets/engine/engine.zip）、assets（5 文件清单+sha256）、pageSize16k（策略+逐文件 checked+recordedAlignment）、install（nativeLibs/assetDir/runtimeDir/extraction） |
| 暂存树 `assets/engine/*` + `lib/<abi>/*` | 新增产物 | 与 APK 内布局一一对应；Gradle 侧 T102 直接消费（本卡不建工程） |
| 指纹/增量 | 退化口径 | APK 场景指纹即 `apk-embed-<engine.zip sha256 前 16 位>`；同版重跑字节一致（确定性），跨 ABI 引擎载荷必须字节一致（门禁已实现） |

### 3.2 不变（engine-pack.mjs）

零改动——t3 确定性干跑重跑 exit 0、哈希逐字节一致（§2.1）。内嵌布局复用 engine-pack 产出的 engine.zip/engine-manifest.json/engine.sha256/engine-size-report.{json,md}，只加一层暂存与 apk-embed-manifest.json。

---

## 四、体积账（X 待 t10，dual 为 2×arm64 代理值）

**基线实测**（`out/t14/compress-matrix.json`，arm64 真件）：

| 对象 | 原始 B | deflate-9 B | brotli q6 B |
|---|---|---|---|
| libnode.so 未 strip | 138,701,472 | 44,452,792 | 35,000,570 |
| libnode.so strip-debug | 136,353,080 | 43,908,684 | 34,464,405 |
| libnode.so strip-unneeded | 112,195,712 | 40,443,694 | 31,829,748 |
| libc++_shared.so（NDK r30） | 9,485,032 | 2,419,776 | 2,003,798 |
| 前端 dist（t3 切片） | 857,748 | 500,419（写入 archive） | — |
| engine.zip（t3 基线，含 dist） | 940,027 | 511,321 | — |

**三档 × strip 档（decimal MB；APK 估算 = native + 壳层 S(1–3 MB 规划假设，待 M1 壳实测) + 引擎 JS 载荷 X）**：

| 打包档 | strip | 单 ABI native | 单 ABI APK 估 | 双 ABI native | 双 ABI APK 估 |
|---|---|---|---|---|---|
| ① stored | unstripped | 148.19 | **171.0–173.0** | 296.37 | **319.2–321.2** |
| ① stored | strip-debug | 145.84 | **168.7–170.7** | 291.68 | **314.5–316.5** |
| ① stored | strip-unneeded | 121.68 | **144.5–146.5** | 243.36 | **266.2–268.2** |
| ③ legacy-deflate | unstripped | 46.87 | **69.7–71.7** | 93.75 | **116.6–118.6** |
| ③ legacy-deflate | strip-debug | 46.33 | **69.2–71.2** | 92.66 | **115.5–117.5** |
| ③ legacy-deflate | strip-unneeded | 42.86 | **65.7–67.7** | 85.73 | **108.6–110.6** |
| ④ AAB per-abi split | strip-unneeded | 每包 = ① | 每包 **144.5–146.5**（stored）/ **65.7–67.7**（deflate） | 2 包合计 = 双 ABI 数 | — |

**X（引擎 JS 包真实上界）待 t10**：上表 APK 估算未含 X（t3 的 940,027 B 是合成夹具，不得冒充真实上界）。t3 实测 engine.zip 压缩后 511,321 B——即便真实 X 比夹具大数倍（如 10 MB 原始 → ~5 MB 压缩），单 ABI stored 仍 <150 MB、deflate 仍 <75 MB，档①③结论不变；双 ABI stored 在 X=0 时已爆（243 MB > 220 MB 硬上限），**X 只会让爆得更狠**。

**对照 PRD §8（软 180 / 硬 220 MB）结论**：
- **必然爆**：② 双 ABI stored（native 243 MB > 220，与 strip/压缩无关）。
- **可行**：① 单 ABI stored strip-unneeded（~145 MB，贴软上限、硬上限内余量 ~75 MB）；③ 单 ABI deflate（~66 MB，余量最大）。
- **双 ABI + 体积兼得**：只有 ④ AAB per-abi split——每包 ~145 MB（stored）或 ~66 MB（deflate）。

**缓解项优先级**（供用户定首发 ABI 范围）：strip-unneeded（每 ABI −26.6 MB）→ legacy-deflate（每 ABI −78.8 MB，代价 extractNativeLibs=true + 安装解包）→ 只发单 ABI → AAB per-abi split（双 ABI 场景唯一解）→ dist 压缩（已在 zip 内，量级无关）。

---

## 五、回滚 / 升级口径（M3 OTA 与 D-7 发布渠道）

- **内嵌不影响后续升级通道**：引擎 JS 载荷在 assets/engine/，manifest 带 engine.zip sha256；M3 OTA 拉新 engine.zip + 清单 → 首启校验 → 原子换目录（`no_backup/engine/<新 sha16>/`），旧版保留可回滚；libnode.so 属 native，随 APK/渠道更新（JS 与 native 解耦升级）。
- **权衡（供 D-7 拍板）**：首发内嵌用「APK 体积」换「升级灵活性」——内嵌后首发无需下载引擎（首启零等待），代价是 APK 体积按 §四 三档口径走；若走 OTA 通道，M3 之后引擎迭代不再动 APK。**首发包体积与升级通道的取舍 = D-7 的输入**，本卡只给数：stored 单 ABI ~145 MB / deflate 单 ABI ~66 MB / split 双 ABI 每包 ~145 MB。

---

## 六、待核实清单（诚实边界，不夸大）

1. **app 进程内 dlopen libnode 是否仍需 liblog shim**（R4 §四 遗留）：shell 域测出 libnode 缺 DT_NEEDED liblog；app namespace 行为未验证。未验证前不得声称 T001 产物可直接上线。→ T102 壳工程落地后第一件事。
2. **extractNativeLibs 两档在目标设备上的实测**（stored mmap 直读 vs deflate 安装解包）：主机侧已按语义设计，设备侧待壳工程验证。
3. **X（引擎 JS 包真实上界）**：待 t10（真实引擎树清单）。
4. **x86_64 strip 三档数值**：本账 dual 列为 2×arm64 代理值；x86_64 strip 后实测待 t10。
5. **壳层固定开销 S（1–3 MB 规划假设）**：含壳 dex/resources/签名，待 M1 壳实测替换。
6. **no_backup/ vs files/ 解包目标**（含安装后磁盘占用口径）：U-3 已登记，待用户拍板。
7. **16 KB 对齐断言 ≠ 真机 mmap/dlopen 成功**：仅 ELF 程序头核对；真机验证留 T102/T107。

---

## 七、复现命令

```bash
# t3 回归（zip 布局，默认）
bash engine/build-engine.sh --dry-run-fixture --allow-reference-dist \
  --engine-tree out/engine-dryrun-fresh/engine-tree \
  --dist-bundle out/engine-dryrun-fresh/inputs/web-dist \
  --ledger-report out/engine-dryrun-fresh/inputs/engine-upgrade-report.json \
  --expected-dsh-version 0.3.0-rc.4 --engine-version 0.0.0-dryrun \
  --expect-dist-digest 287aa4e571de298d2e14e14025e1fb4d9df9bee874c61d47edefae2789cbf5c2 \
  --expect-artifact-name web-dist-0.3.0-rc.4-287aa4e5 --out out/t14/zip-regression

# apk-embed 双 ABI（真预编译 + NDK r30 libc++_shared）
bash engine/build-engine.sh --dry-run-fixture --layout apk-embed --allow-reference-dist \
  --engine-tree out/engine-dryrun-fresh/engine-tree \
  --dist-bundle out/engine-dryrun-fresh/inputs/web-dist \
  --ledger-report out/engine-dryrun-fresh/inputs/engine-upgrade-report.json \
  --expected-dsh-version 0.3.0-rc.4 --engine-version 0.0.0-dryrun \
  --expect-dist-digest 287aa4e571de298d2e14e14025e1fb4d9df9bee874c61d47edefae2789cbf5c2 \
  --expect-artifact-name web-dist-0.3.0-rc.4-287aa4e5 \
  --runtime-libs out/t14/runtime-libs --abis arm64-v8a,x86_64 \
  --out out/t14/apk-embed-dual-real
```

原始日志：`out/t14/{zip-regression,apk-embed-arm64,apk-embed-dual-real}.log`；暂存树：`out/t14/{apk-embed-arm64,apk-embed-dual-real}/`（assets/engine/ + lib/<abi>/ + apk-embed-manifest.json）。
