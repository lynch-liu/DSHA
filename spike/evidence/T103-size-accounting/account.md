# T103 体积账（主机侧重算，非设备实测）

> 本文件为 account.mjs 运行产物（正常写入 gitignore 的 out/）的**入库快照**；重跑 `node account.mjs --out <dir>` 可复现全部数字。

> **口径**：decimal MB = 1e6 B；本表全部为主机侧 zlib 测量与算术，**不是 APK/设备/Play 实测**。X（引擎 JS 包）未实测，不估算。

## 1. 输入件（路径 + sha256，可对点复核）

| 输入 | 路径 | 原始 B | sha256 |
|---|---|---|---|
| arm64 libnode 未 strip（T001 baseline 线） | `C:\LOCAL\DSHA\repo\out\t14\libnode.arm64.unstripped.so` | 138,701,472 | `0cde2414d82e5382…` |
| arm64 libnode strip --strip-debug | `C:\LOCAL\DSHA\repo\out\t14\libnode.arm64.stripped-debug.so` | 136,353,080 | `ed3b2ac84cfa9219…` |
| arm64 libnode strip --strip-unneeded（NDK r30 llvm-strip） | `C:\LOCAL\DSHA\repo\out\t14\libnode.arm64.stripped.so` | 112,195,712 | `271b6cc7a7291711…` |
| x86_64 libnode 未 strip（t2 第二 ABI 产物） | `C:\LOCAL\DSHA\repo\engine\prebuilts\x86_64\libnode.so` | 140,568,104 | `b497c3cc5e40ce91…` |
| libc++_shared.so arm64（NDK r30 sysroot） | `C:\LOCAL\DSHA\repo\out\t14\runtime-libs\arm64-v8a\libc++_shared.so` | 9,485,032 | `7466ed097631a564…` |
| libc++_shared.so x86_64（NDK r30 sysroot） | `C:\LOCAL\DSHA\repo\out\t14\runtime-libs\x86_64\libc++_shared.so` | 9,091,400 | `7918ebd0b8074c31…` |

注：`engine/prebuilts/` 与 `out/` 均被 `.gitignore` 排除（百 MB 级二进制不入库），输入件以路径+sha256 标识；`engine/prebuilts/arm64-v8a/libnode.so` 现为 t9 新构建（sha256 46732354…，未落仓），与本账输入（0cde2414… baseline 线）不同——t9 落仓后须按新件重测。

## 2. 与 pack2/t14 数字逐项对照

| 对象 | 项 | pack2/t14 | 本脚本重算 | 一致 |
|---|---|---|---|---|
| arm64Unstripped | raw | 138,701,472 | 138,701,472 | ✅ |
| arm64Unstripped | deflate | 44,452,792 | 44,452,792 | ✅ |
| arm64Unstripped | gzip | 44,452,810 | 44,452,810 | ✅ |
| arm64Unstripped | brotli | 35,000,570 | 35,000,570 | ✅ |
| arm64StripDebug | raw | 136,353,080 | 136,353,080 | ✅ |
| arm64StripDebug | deflate | 43,908,684 | 43,908,684 | ✅ |
| arm64StripDebug | gzip | 43,908,702 | 43,908,702 | ✅ |
| arm64StripDebug | brotli | 34,464,405 | 34,464,405 | ✅ |
| arm64StripUnneed | raw | 112,195,712 | 112,195,712 | ✅ |
| arm64StripUnneed | deflate | 40,443,694 | 40,443,694 | ✅ |
| arm64StripUnneed | gzip | 40,443,712 | 40,443,712 | ✅ |
| arm64StripUnneed | brotli | 31,829,748 | 31,829,748 | ✅ |
| cxxArm64 | raw | 9,485,032 | 9,485,032 | ✅ |
| cxxArm64 | deflate | 2,419,776 | 2,419,776 | ✅ |
| cxxArm64 | gzip | 2,419,794 | 2,419,794 | ✅ |
| cxxArm64 | brotli | 2,003,798 | 2,003,798 | ✅ |

**差异说明**：本脚本对 pack2 全部四个 libnode 档 + libc++ 的 raw/deflate/gzip/brotli 16 项逐一重算，字节数全部一致，pack2 数字照抄成立，差异为零。gzip 头含 mtime/OS 字节，字节数一致即口径一致。

## 3. 三档 × strip 档体积表（decimal MB；APK 估 = native + 壳 S 1–3 MB + 引擎 JS X 未实测）

| strip 档 | 打包档 | 单 ABI native | 单 ABI APK 估 | 双 ABI native（实测上界） | 双 ABI APK 估 | 单 ABI 占硬线 | 双 ABI 占硬线 |
|---|---|---|---|---|---|---|---|
| 未 strip | ① stored | 148,186,504（148.19） | 149.2–151.2 | 297,846,008（297.85） | 298.8–300.8 | 67.4% | 135.4% |
| 未 strip | ③ legacy-deflate | 46,872,568（46.87） | 47.9–49.9 | 94,349,742（94.35） | 95.3–97.3 | 21.3% | 42.9% |
| 未 strip | brotli 参考 | 37,004,368（37.00） | 38.0–40.0 | 74,784,677（74.78） | 75.8–77.8 | 16.8% | 34.0% |
| strip-debug | ① stored | 145,838,112（145.84） | 146.8–148.8 | 295,497,616（295.50） | 296.5–298.5 | 66.3% | 134.3% |
| strip-debug | ③ legacy-deflate | 46,328,460（46.33） | 47.3–49.3 | 93,805,634（93.81） | 94.8–96.8 | 21.1% | 42.6% |
| strip-debug | brotli 参考 | 36,468,203（36.47） | 37.5–39.5 | 74,248,512（74.25） | 75.2–77.2 | 16.6% | 33.7% |
| strip-unneeded | ① stored | 121,680,744（121.68） | 122.7–124.7 | 271,340,248（271.34） | 272.3–274.3 | 55.3% | 123.3% |
| strip-unneeded | ③ legacy-deflate | 42,863,470（42.86） | 43.9–45.9 | 90,340,644（90.34） | 91.3–93.3 | 19.5% | 41.1% |
| strip-unneeded | brotli 参考 | 33,833,546（33.83） | 34.8–36.8 | 71,613,855（71.61） | 72.6–74.6 | 15.4% | 32.6% |

**AAB per-abi split（④）**：每包 = 单 ABI 档数字（stored strip-unneeded 每包 144.5–146.5 MB；deflate strip-unneeded 每包 65.7–67.7 MB）；双 ABI 下载量 = 两包之和，与 stored 双 ABI 相同但按 ABI 分包下发。

## 4. 算术结论（脚本算死）

- **arm64Unstripped**：双 ABI stored 实测上界 297,846,008 B，超 220 MB 硬线 **77.85 MB**；即便按 pack2 代理下界（2×arm64-stripped = 296,373,008 B）也超线 76,373,008 B。单 ABI stored ≤180 MB 软线内；单 ABI deflate ≤180 MB 软线内。
- **arm64StripDebug**：双 ABI stored 实测上界 295,497,616 B，超 220 MB 硬线 **75.50 MB**；即便按 pack2 代理下界（2×arm64-stripped = 291,676,224 B）也超线 71,676,224 B。单 ABI stored ≤180 MB 软线内；单 ABI deflate ≤180 MB 软线内。
- **arm64StripUnneed**：双 ABI stored 实测上界 271,340,248 B，超 220 MB 硬线 **51.34 MB**；即便按 pack2 代理下界（2×arm64-stripped = 243,361,488 B）也超线 23,361,488 B。单 ABI stored ≤180 MB 软线内；单 ABI deflate ≤180 MB 软线内。

**总算术结论**：双 ABI stored（strip-unneeded）实测上界 271,340,248 B（123.3% 硬线），代理下界 243,361,488 B（110.6%）——**双 ABI 内嵌 + ≤220 MB 不成立，且真实值比 pack2 代理更爆**（x86_64 未 strip 140,568,104 B > arm64 138,701,472 B；x86_64 strip 后实测缺失，真实值介于代理下界与实测上界之间）。单 ABI stored strip-unneeded 121,680,744 B（55.3% 硬线、67.6% 软线）可行；单 ABI legacy-deflate 42,863,470 B（19.5%）余量最大。**双 ABI + 体积兼得的唯一解仍是 AAB per-abi split**。

## 5. U-3 待用户拍板选项（不代拍）

| 选项 | APK/下载体积 | 安装后磁盘 | mmap | 代价 |
|---|---|---|---|---|
| A. stored（useLegacyPackaging=false） | 双 ABI 爆线；单 ABI 144.5–146.5 MB | native 落盘 = native 字节（双 ABI strip 后 ≥224 MB） | ✅ linker 直接从 APK 页对齐 mmap，零落盘 | 双 ABI 超硬线 23,361,488 B 起（23.36 MB，实测口径 51,340,248 B） |
| B. legacy-deflate（useLegacyPackaging=true） | 双 ABI 108.6–110.6 MB（实测）；单 ABI 65.7–67.7 MB | 安装时解包到 /data/app，仍占 native 全字节 | ❌ 需 extractNativeLibs=true 安装解包，mmap 直读 APK 内压缩段不可用（Android 10 以下另有 dex2oat 注意） | 丢 mmap；安装耗时增加（解包百 MB 级） |
| C. AAB per-abi split | 每包 = 单 ABI 档 | 只装当前设备 ABI 的那包 | ✅/❌ 随所选档 | 双 ABI 用户各下一包，下载量 = 双 ABI 总和；需 AAB 发布渠道 |

三档的「安装后磁盘占用」口径 PRD 未定义（PRD 只有 APK ≤220 MB 触发线/≤180 MB 目标）——stored 档双 ABI 安装后 ≥243,361,488 B（代理下界；实测上界 271,340,248 B，即超 APK 线的同一直径问题），deflate 档安装后磁盘同 native 全字节（压缩只救下载/APK，不救磁盘），split 档只落当前 ABI。**口径档位请用户拍板，本卡只出对照与算术。**

## 6. 未实测项（诚实边界）

- X（引擎 JS 包）未实测——不估算充数
- x86_64 strip 三档无产物
- 壳层 S 为规划假设
- extractNativeLibs 两档设备实测
- app 进程 dlopen libnode 是否仍需 liblog shim（R4 遗留）
