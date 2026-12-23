# T102 正式出包证据（engine.zip + manifest + 体积报告）

> 卡：t27（T102 正式出包）· attempt 5f0ad56c-3bda-485e-b9c0-fce857bf0fa4 · 2026-12-23
> 替代 T102-PREP 夹具干跑（008f221 511,321 B 夹具）。**未 commit**，证据只新增。

## 1. 产物清单（repo/out/t27/）

| 件 | 路径 | 字节 | sha256（前 16） |
| --- | --- | ---: | --- |
| engine.zip（正式） | `out/t27/zip/engine.zip` | 24,108,644 | `22ada28d0f500f2b` |
| engine.zip 复跑（确定性） | `out/t27/zip2/engine.zip` | 24,108,644 | `22ada28d0f500f2b`（与首跑一致） |
| engine-manifest.json | `out/t27/zip/engine-manifest.json` | 4,806 | 字段见 §3 |
| engine.sha256 sidecar | `out/t27/zip/engine.sha256` | 77 | `22ada28d…` |
| engine-size-report.md/json | `out/t27/zip/` | — | 切片/包聚合明细 |
| 双 ABI apk-embed manifest | `out/t27/apk-embed-dual/apk-embed-manifest.json` | 8,934 | `456c014b67f0b787` |
| apk-embed.sha256 sidecar | `out/t27/apk-embed-dual/apk-embed.sha256` | 90 | `456c014b…` |
| 装配树（lib/ 双 ABI + assets/engine/） | `out/t27/apk-embed-dual/` | — | arm64 libnode 112,194,968 / x64 116,864,568 |
| 体积账脚本 | `out/t27/size-account.mjs` | — | 见 §4 |

## 2. 出包命令（原始）

```
ENGINE_SIGN_KEY_ID=t27-local-ephemeral-not-for-release \
node engine/tools/engine-apk-embed.mjs \
  --release \
  --engine-tree out/t27/inputs/engine-tree \
  --dist-bundle out/t27/inputs/web-dist \
  --prebuilts-root out/t27/inputs/prebuilts \
  --runtime-libs out/t14/runtime-libs \
  --stripped-root engine/prebuilts \
  --abis arm64-v8a,x86_64 \
  --ledger-report out/engine-upgrade-report.json \
  --expected-dsh-version 0.3.0-rc.4 \
  --engine-version 0.3.0-rc.4 \
  --expect-dist-digest 287aa4e571de298d2e14e14025e1fb4d9df9bee874c61d47edefae2789cbf5c2 \
  --expect-artifact-name web-dist-0.3.0-rc.4-287aa4e5 \
  --expect-upstream-commit 9e7a095570f6b222ea106ae229f847a584bbdad6 \
  --out out/t27/apk-embed-dual
```

- exit 0；`engine.zip sha256=22ada28d… 3260 files`；`release apk-embed manifest: 8934 bytes sha256=456c014b…`；`manifest artifact-name=apk-embed-22ada28d0f500f2b`。
- engine-pack 前置干跑（`--engine-tree … --out out/t27/zip`）exit 0，`3260 files`，`dist slice: 14 files, 857748 bytes, 500419 record bytes`。

## 3. 确定性验证（原始输出）

```
zip entries: 3260
manifest: payload.files = 3260  archive.entries = 3260  dist.fileCount = 14
dist 14 文件 zip 内哈希与 manifest.dist.files 全量比对: ALL MATCH
node_modules/@deepseek-ai/dsh/package.json zip==engine-tree: MATCH
node_modules/@deepseek-ai/dsh-web-frontend/package.json zip==engine-tree: MATCH
node_modules/zod/package.json zip==engine-tree: MATCH
engine.sha256 sidecar: 22ada28d… == engine.zip
engineSha16: arm64 manifest 6745e2a8e246ec21 / x64 manifest 6c9052a02aa8c7d4（同 zip 字节一致，双 ABI 指纹表按 ABI 分列）
```

出包原始输出（节选，完整见 `artifacts/apk-embed-dual-run.log`）：

```
[engine-pack] dist: 14 文件 / 857748 B / sha256=287aa4e571de298d2e14e14025e1fb4d9df9bee874c61d47edefae2789cbf5c2 / sha8=287aa4e5
[engine-pack] dist artifact=web-dist-0.3.0-rc.4-287aa4e5 upstreamCommit=9e7a095570f6b222ea106ae229f847a584bbdad6
[engine-pack] libnode: sha256=b497c3cc5e40ce914098db5fc10df5a40c89ea77e1ecd7d4d3a6975269b897d6 bytes=140568104（93 项预编译清单逐文件复核通过）
[engine-pack] 锚点: 幂等复用 node_modules/@deepseek-ai/dsh-web-frontend；require.resolve 自检通过
[engine-pack]   resolved=C:\LOCAL\DSHA\repo\out\t27\inputs\engine-tree\node_modules\@deepseek-ai\dsh-web-frontend\package.json
[engine-pack]   dist/index.html 存在；stub.version=0.3.0-rc.4 == dist.version == 台账目标；exports 含 ./package.json 与 ./dist/*
[engine-pack] payload: 3260 文件 / 88154452 B / 清单摘要=dd62ba67246a9ae8371933d4738d8ddf2142f1bd6f5facbf65dca4964e0d98ec
[engine-pack] engine.zip: 24108644 B / sha256=22ada28d0f500f2bbdb7f81a462261839db5469ab8941e4e1d8f1c802f8800bb
[engine-pack] 体积: 原始 88154452 B → 归档 24108644 B（节省 72.65%，归档/原始=0.2735）
[engine-pack] 前端 dist 切片: 14 文件 / 原始 857748 B / 写入 archive 500419 B
[engine-pack] artifact-name=engine-bundle-6c9052a02aa8c7d4
[engine-pack] PASS（release）
[engine-apk-embed] lib/arm64-v8a/libnode.so: 112194968 B sha256=43c228f9ca3aadb79100aacb3aeaea2dbfd1dceef7a871be84f38b05020513c1 ELF64 AArch64 PT_LOAD p_align=[16384,16384,16384] min>=16384 PASS
[engine-apk-embed] lib/x86_64/libnode.so: 116864568 B sha256=ccf4da7767ce44485f6c802c95f51532c49ba6d34a43234cea82208198a1214f ELF64 x86-64 PT_LOAD p_align=[16384,16384,16384] min>=16384 PASS
[engine-apk-embed] 16KB 对齐断言（arm64-v8a libnode.so）：实测 PT_LOAD p_align=[16384,16384,16384] min=16384；记录核对：SHA256SUMS.json 记录 min=16384 all=[16384,16384,16384] 与实测一致
[engine-apk-embed] 16KB 对齐断言（x86_64 libnode.so）：实测 PT_LOAD p_align=[16384,16384,16384] min=16384；记录核对：SHA256SUMS.json 记录 min=16384 all=[16384,16384,16384] 与实测一致
[engine-apk-embed] assets/engine/engine.zip: 24108644 B sha256=22ada28d…（2 ABI 字节一致）
[engine-apk-embed] apk-embed-manifest.json: 8934 B sha256=456c014b67f0b78782a959f7b686f67523fd4274d76bfaa2f6a064d39d30621a
[engine-apk-embed] artifact-name=apk-embed-22ada28d0f500f2b
[engine-apk-embed] PASS
```

- 载荷范围说明（engine-pack.mjs:796-810）：zip 只收 `node_modules/` 全树（3260 条全部在 `node_modules/` 下，已全量过滤验证）；引擎树其余顶层（bin/native/runtime/checks/node-runner.sh）不进 zip——D1 前端锚点注入发生在 `node_modules/@deepseek-ai/dsh-web-frontend`，dist 14 文件即落该包 `dist/**`。
- apk-embed 双 ABI 自检（脚本内建，原始输出见上）：两 ABI libnode 均从 `lib/<abi>/libnode.so` 以 stripped 变体装载；16KB 对齐断言两 ABI 各一次，实测与 `SHA256SUMS.json` 的 `elf_alignment` 记录（min=16384 all=[16384,16384,16384]）**均一致 PASS**；assets/engine/engine.zip 双 ABI 字节一致。

## 4. 体积账（对照 PRD ≤180MB 软线 / plan >220MB 触发线）

实测输入（t9/t27）：arm64 libnode stripped **112,194,968 B**；x86_64 libnode stripped **116,864,568 B**（t27 新产物，llvm-objcopy --strip-all，PT_LOAD p_align=[16384,16384,16384]，DT_NEEDED=[libc++_shared.so,libm.so,libdl.so,libc.so]——**无 liblog**，见 §6 待核实）；libc++_shared.so arm64 9,485,032 B / x64 9,091,400 B；engine.zip 24,108,644 B（原始 88,154,452 B，压缩率 72.65%）。

| 档 | 组成 | 合计 | vs 180MB 软线 | vs 220MB 触发线 | 结论 |
| --- | --- | ---: | --- | --- | --- |
| ① 单 ABI arm64 内嵌 | lib/ arm64 121.68MB（store）+ assets engine.zip 24.11MB | **145.79 MB** | 未超 | 未超 | **可行**（壳/SDK ~10–20MB 估在内仍 <180） |
| ② 双 ABI 内嵌（U-1 口径） | lib/ 双 ABI 247.64MB（store）+ assets 24.11MB | **271.74 MB** | +91.74 MB | **+51.74 MB** | **必然爆**：触发线已触发 |
| ③ 单 ABI arm64 + lib/ 压缩化（理论下限） | deflate-9 libnode 38.81MB + libc++ 9.49MB + assets 24.11MB | 72.40 MB | 未超 | 未超 | 理论可行，但 lib/ 压缩 .so 需 extractNativeLibs=true 且破坏 16KB 对齐页，**非标准布局，不推荐** |

- 双 ABI 仅 libnode strip 合计 = **229,059,536 B**（arm64 112,194,968 + x64 116,864,568），已超 220 触发线 +9.06 MB——**队长预估口径 224,391,424 B（超 4.39MB）基于 x64≈112.2MB 估算；实测 x64 strip 后 116.86 MB，大 4.67 MB**，本报告一律用实测值。
- 触发线状态：**plan >220MB 触发线在双 ABI 口径下已触发**（lib/ 247.64MB 单项即超 27.64MB）。U-1「双 ABI 同进首发」与体积线冲突，需 D-7/用户拍板：缓解项 = split APK per-abi（双 ABI 分两包各 ~146MB，均可行）、首发单 ABI arm64、lib/ 压缩化（不推荐）、xz assets（engine.zip 已 deflate assets 可再压）。
- engine.zip 内部最大件：`@deepseek-ai/dsh-client-ui-sidebar-documentpreview` 4,909,657 record B（9 文件/原始 14.32MB）；625 包合计 88.15MB 原始 → 24.11MB 归档。

## 5. 与 PRD/plan 对照结论

- PRD §8 APK ≤220MB：双 ABI 口径**不可行**（271.74MB）；单 ABI arm64 可行（145.79MB）。
- plan >220MB 触发线：双 ABI **已触发**，报告如实标注；缓解首选 split per-abi（每包 <180MB 软线内）。
- engine.zip 24.11MB（assets 压缩件）不是体积主因；主因是 lib/ 双 ABI strip 后 .so 247.64MB（store 不压缩）。

## 6. 待核实清单（诚实边界）

1. **x86_64 strip 体积口径差异**：实测 116,864,568 B vs arm64 112,194,968 B（差 4.67MB），双 ABI 合计 229,059,536 B 高于队长预估 224,391,424 B；x64 是否同样受益于 t9 的 -llog 修复未验证（x64 DT_NEEDED 无 liblog，arm64 有）。
2. **x64 无 liblog（已核实，结论：建议同样补 -llog）**：`llvm-readelf -d` 实测——x64 libnode.so DT_NEEDED=[libc++_shared.so, libm.so, libdl.so, libc.so]（无 liblog.so）；arm64（t9 修复后）DT_NEEDED 首项即 liblog.so。但 `llvm-nm -D --undefined-only` 显示 **x64 与 arm64 同样存在未定义符号 `__android_log_print`（各 1 处）**——即 x64 也引用 liblog 函数却未声明依赖。Android 上 liblog.so 是系统公共库，多数设备可隐式解析，但 t9 在 arm64 上实证过该符号在特定 namespace 下解析失败的崩溃路径。**结论：x64 应同样补 `-llog`（与 arm64 修复对齐，零成本），待 x64 冒烟/t30 真机最终确认**；在补齐前 x64 产物存在与 t9 同类的潜在崩溃风险。

原始输出（`llvm-readelf -d` / `llvm-nm -D --undefined-only`，NDK r30）：

```
$ llvm-readelf -d out/t27/apk-embed-dual/lib/x86_64/libnode.so | grep NEEDED
  (NEEDED) Shared library: [libc++_shared.so]
  (NEEDED) Shared library: [libm.so]
  (NEEDED) Shared library: [libdl.so]
  (NEEDED) Shared library: [libc.so]

$ llvm-readelf -d out/t27/apk-embed-dual/lib/arm64-v8a/libnode.so | grep NEEDED
  (NEEDED) Shared library: [liblog.so]
  (NEEDED) Shared library: [libc++_shared.so]
  (NEEDED) Shared library: [libm.so]
  (NEEDED) Shared library: [libdl.so]
  (NEEDED) Shared library: [libc.so]

$ llvm-nm -D --undefined-only out/t27/apk-embed-dual/lib/x86_64/libnode.so | grep android_log
         U __android_log_print
$ llvm-nm -D --undefined-only out/t27/apk-embed-dual/lib/arm64-v8a/libnode.so | grep android_log
         U __android_log_print
```

即：x64 有 1 处未定义 `__android_log_print` 但 DT_NEEDED 无 liblog.so；arm64 同符号且 DT_NEEDED 含 liblog.so（t9 修复）。
3. **assets/engine/ 首启解包策略**（no_backup vs files、是否首启解包）待壳层定（t14 §1 装载布局设计已给推荐，壳层实现后复核）。
4. **split APK per-abi** 缓解项待壳层实现验证（本卡不建 Gradle 工程）。
5. 壳/SDK/其他 ~10–20MB 为估算，待壳层 t27 实测 APK 体积回填。
6. 签名：本次 apk-embed 为**无签名 dry-run**（`--expect-artifact-name` 模式），正式签名件待壳层 keystore。

## 7. 增补脚本变更（未 commit，供集成）

`engine/tools/engine-apk-embed.mjs`：VALUE_KEYS 增 `stripped-root`；每 ABI 支持 `libnodeSrc`/`libnodeVariant`（`--stripped-root <root>` 时取 `<root>/<abi>/libnode.so.stripped`，缺省保持旧口径未 strip）；manifest 增 `variant`/`libnodeVariant`/`strip{policy,perAbi}`。不给 `--stripped-root` 时行为与原版一致（t14/t10 干跑兼容）。`node --check` 通过。
