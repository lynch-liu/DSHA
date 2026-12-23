# T103 体积账（主机侧重算，非设备实测）

> 本文件为 account.mjs 运行产物（正常写入 gitignore 的 out/）的**入库快照**；重跑 `node account.mjs --out <dir>` 可复现全部数字。
>
> **口径**：decimal MB = 1e6 B；本表全部为主机侧 zlib 测量与算术，**不是 APK/设备/Play 实测**。**t19 更新：X（引擎 JS 包）已由 t10 实测落定**（engine.zip 24,108,644 B；载荷原始 88,154,452 B），下表 APK 估 = native + X + 壳 S（1–3 MB 规划假设），不再留空。

## 1. 输入件（路径 + sha256，可对点复核）

| 输入 | 路径 | 原始 B | sha256 |
|---|---|---|---|
| arm64 libnode 未 strip（**t9 现件，已落仓**） | `engine/prebuilts/arm64-v8a/libnode.so` | 138,701,472 | `4673235487491a431ddc42dbd9f98503c16c50b14983194b0df944d2f47bfb5f` |
| arm64 libnode strip-unneeded（**t9 现件**） | `engine/prebuilts/arm64-v8a/libnode.so.stripped` | 112,194,968 | t9 卡 §4（sha16 `43c228f9…`） |
| arm64 libnode 未 strip（t14 baseline 线，pack2 对照用） | `out/t14/libnode.arm64.unstripped.so` | 138,701,472 | `0cde2414d82e5382…` |
| arm64 libnode strip --strip-debug（t14 件） | `out/t14/libnode.arm64.stripped-debug.so` | 136,353,080 | `ed3b2ac84cfa9219…` |
| arm64 libnode strip --strip-unneeded（t14 件） | `out/t14/libnode.arm64.stripped.so` | 112,195,712 | `271b6cc7a7291711…` |
| x86_64 libnode 未 strip（t2 产物，t10 沿用） | `engine/prebuilts/x86_64/libnode.so` | 140,568,104 | `b497c3cc5e40ce91…` |
| libc++_shared.so arm64（NDK r30 sysroot） | `out/t14/runtime-libs/arm64-v8a/libc++_shared.so` | 9,485,032 | `7466ed097631a564…` |
| libc++_shared.so x86_64（NDK r30 sysroot） | `out/t14/runtime-libs/x86_64/libc++_shared.so` | 9,091,400 | `7918ebd0b8074c31…` |
| **X：engine.zip（t10 实测，t19 复核）** | `out/t10/zip/engine.zip` | 24,108,644（载荷原始 88,154,452） | `22ada28d0f500f2bbdb7f81a462261839db5469ab8941e4e1d8f1c802f8800bb` |

注：`engine/prebuilts/` 与 `out/` 均被 `.gitignore` 排除（百 MB 级二进制不入库），输入件以路径+sha256 标识。t9 与 t14 的 arm64 strip-unneeded 相差 744 B（112,194,968 vs 112,195,712，链选项差异）；本账主口径取 **t9 现件**（已落仓、t10 沿用），t14 件仅作 pack2 对照。

## 2. 与 pack2/t14 数字逐项对照（pack2 口径件 = t14 线）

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

## 3. 三档 × strip 档体积表（decimal MB；APK 估 = native + X(24,108,644 B 实测) + 壳 S 1–3 MB）

| strip 档 | 打包档 | 单 ABI native | 单 ABI APK 估 | 双 ABI native | 双 ABI APK 估 | 单 ABI 占硬线 | 双 ABI 占硬线 |
|---|---|---|---|---|---|---|---|
| 未 strip | ① stored | 148,186,504（148.19） | 173.3–175.3 | 297,846,008（297.85） | 322.0–324.0 | 78.8%–79.7% | 146.4%–147.3% |
| 未 strip | ③ legacy-deflate | 46,872,568（46.87） | 72.0–74.0 | 94,349,742（94.35） | 119.5–121.5 | 32.7%–33.6% | 54.3%–55.2% |
| 未 strip | brotli 参考 | 37,004,368（37.00） | 62.1–64.1 | 74,784,677（74.78） | 99.9–101.9 | 28.2%–29.1% | 45.4%–46.3% |
| strip-debug | ① stored | 145,838,112（145.84） | 170.9–172.9 | 295,497,616（295.50） | 320.6–322.6 | 77.7%–78.6% | 145.7%–146.6% |
| strip-debug | ③ legacy-deflate | 46,328,460（46.33） | 71.4–73.4 | 93,805,634（93.81） | 118.9–120.9 | 32.5%–33.4% | 54.0%–54.9% |
| strip-debug | brotli 参考 | 36,468,203（36.47） | 61.6–63.6 | 74,248,512（74.25） | 99.4–101.4 | 28.0%–28.9% | 45.2%–46.1% |
| **strip-unneeded（推荐档）** | ① stored | **121,680,000（121.68）** | **146.8–148.8** | **271,339,504（271.34）** | **296.4–298.4** | **66.3%–67.6%** | **134.3%–135.6%** |
| **strip-unneeded（推荐档）** | ③ legacy-deflate | **42,862,907（42.86）** | **68.0–70.0** | **90,340,081（90.34）** | **115.4–117.4** | **30.4%–31.8%** | **52.0%–53.4%** |
| strip-unneeded | brotli 参考 | 33,833,546（33.83） | 58.9–60.9 | 71,613,855（71.61） | 96.7–98.7 | 26.8%–27.7% | 43.9%–44.9% |

**AAB per-abi split（④）**：每包 = 单 ABI 档数字（stored strip-unneeded 每包 146.8–148.8 MB；deflate strip-unneeded 每包 68.0–70.0 MB）；双 ABI 下载量 = 两包之和。

**t12 算术账 → t19 真数账对齐（队长点名的两处）**：
1. **271,340,248 B（t12 双 ABI stored 实测上界，native only）→ 296.4–298.4 MB（t19 双 ABI APK 估）**：差异 = X 24,108,644 B（zip 内 JS 载荷，t12 留空）+ 壳 S 1–3 MB（t12 已计）。native 本体 271,339,504 B（t9 strip 112,194,968 + t14 件 112,195,712 的 744 B 链差已注明）。
2. **90,340,644 B（t12 双 ABI deflate，native only）→ 115.4–117.4 MB（t19 双 ABI deflate APK 估）**：差异同 = X 24,108,644 + S。**判定变化**：t12 口径下双 ABI deflate 91.3–93.3 MB 已在线内；计入实测 X 后 115.4–117.4 MB **仍在 220 硬线与 180 软线内**——B 档双 ABI 体积可行（代价见 §5：丢 mmap）。

## 4. 算术结论（脚本算死）

- **arm64StripUnneed（推荐档）**：双 ABI stored APK 估 296.4–298.4 MB，超 220 MB 硬线 **76.4–78.4 MB**（134.3%–135.6%）；单 ABI stored APK 估 146.8–148.8 MB（66.3%–67.6% 硬线、81.0%–82.7% 软线）**双线内**；单 ABI deflate APK 估 68.0–70.0 MB **双线内、余量最大**。
- **arm64StripDebug / arm64Unstripped**：双 ABI stored APK 估 320.6–322.6 MB / 322.0–324.0 MB，超线更甚；均不推荐。
- **B 档双 ABI deflate**：115.4–117.4 MB（52.0%–53.4% 硬线、63.6%–65.2% 软线）**体积可行**——但需 `extractNativeLibs=true` 安装解包、丢 APK 直读 mmap（见 §5）。
- **总算术结论**：双 ABI + stored + ≤220 MB **不成立**（296.4 MB 起）；双 ABI + deflate + ≤220 MB **成立**（115.4 MB 起，代价 = 无 mmap）；单 ABI stored **成立**（146.8 MB 起，mmap 保留）；**双 ABI + 体积 + mmap 兼得的唯一解仍是 AAB per-abi split**（每包 146.8–148.8 MB stored / 68.0–70.0 MB deflate）。

## 5. U-3 待用户拍板选项（不代拍）

| 选项 | APK/下载体积 | 安装后磁盘 | mmap | 代价 |
|---|---|---|---|---|
| A. stored（useLegacyPackaging=false） | 单 ABI 146.8–148.8 MB ✅；双 ABI 296.4–298.4 MB ❌爆线 | native 落盘 = native 字节（双 ABI strip 后 271.3 MB） | ✅ linker 直接从 APK 页对齐 mmap，零落盘 | 双 ABI 超硬线 76.4 MB 起 |
| B. legacy-deflate（useLegacyPackaging=true） | 单 ABI 68.0–70.0 MB ✅；**双 ABI 115.4–117.4 MB ✅（t19 新：计入实测 X 后仍在双线内）** | 安装时解包到 /data/app，仍占 native 全字节 | ❌ 需 extractNativeLibs=true 安装解包，mmap 直读 APK 内压缩段不可用 | 丢 mmap；安装耗时增加（解包百 MB 级） |
| C. AAB per-abi split | 每包 = 单 ABI 档（146.8–148.8 MB stored / 68.0–70.0 MB deflate） | 只装当前设备 ABI 的那包 | ✅/❌ 随所选档 | 双 ABI 用户各下一包，下载量 = 双 ABI 总和；需 AAB 发布渠道 |

三档的「安装后磁盘占用」口径 PRD 未定义（PRD 只有 APK ≤220 MB 触发线/≤180 MB 目标）——stored 档双 ABI 安装后 271.3 MB（native 全字节），deflate 档安装后磁盘同 native 全字节（压缩只救下载/APK，不救磁盘），split 档只落当前 ABI。**口径档位请用户拍板，本卡只出对照与算术。**

## 6. 未实测项（诚实边界）

- ~~X（引擎 JS 包）未实测~~ → **t10 已实测**：engine.zip 24,108,644 B（载荷原始 88,154,452 B，3260 文件），t19 独立复核 PASS
- x86_64 strip 三档无产物（t9 只落 arm64 strip）——双 ABI deflate/stored 的 x86_64 侧按未 strip 140,568,104 B 计，真实值只会更小
- 壳层 S 仍为规划假设（1–3 MB）
- extractNativeLibs 两档设备实测
- app 进程 dlopen libnode 是否仍需 liblog shim（R4 遗留）——**S-2-EMU 已用 APK 应用进程实测：零 shim 全绿**（de29b4d，`spike/evidence/S-2-EMU/APP-PROCESS-DLOPEN.md`），此项可销
