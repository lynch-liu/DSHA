# U-3 体积口径提请单（真数版 · 待用户拍板）

> **口径置顶**：PRD 只定义了「APK ≤220 MB 触发 / ≤180 MB 目标」，**没有「安装后磁盘占用」档位**——本单第三列按 native 全字节陈述，不代拍口径。**t19 更新：全部数字已换真数账**——X（引擎 JS 包）由 t10 实测落定（engine.zip 24,108,644 B，载荷原始 88,154,452 B，t19 独立复核 20 项全 PASS），native 取 t9/t10 落仓件；本单全部数字为主机侧 zlib 测量与算术，**不是 APK/设备/Play 实测**。
>
> **t40 终稿更新（2026-12-23 13:28，被审计 HEAD `2831df5`）**：① **证据审计线已关闭**（t38 `2831df5`，十向量机器化）——本单引用的所有体积/哈希声称此后按交付卡口径维护；② **t30 已核到真 `engine.zip` = 24,108,644 B / sha256 `22ADA28D…00BB`**（与 t10 数字一致，双源互证）；③ **装载布局候选 A 已定**（`spike/evidence/T103-INSTALL/README.md`：files/engine.zip 暂存 + engine-current 一行 sha16 + symlink 版本指针 + `<sha16-v1>/` 整树）；④ **产物 gitignored 这一条对交付通道选择的影响**见下节——它不改变本单三选项的体积算术，但改变「重建 vs 带外发布」的可行性（§交付通道影响）。

## 选项对照表（strip-unneeded 推荐档；decimal MB；APK 估 = native + X 24.11 MB + 壳 S 1–3 MB）

| 选项 | APK/下载体积 | 安装后磁盘 | mmap | 代价 |
|---|---|---|---|---|
| **A. stored**（useLegacyPackaging=false） | 单 ABI **146.8–148.8 MB** ✅ 双线内；双 ABI **296.4–298.4 MB** ❌ 爆线（134.3%–135.6%） | native 落盘 = native 字节（双 ABI strip 后 271.3 MB） | ✅ linker 直接从 APK 页对齐 mmap，零落盘 | 双 ABI 超硬线 76.4 MB 起 |
| **B. legacy-deflate**（useLegacyPackaging=true） | 单 ABI **68.0–70.0 MB** ✅；**双 ABI 115.4–117.4 MB ✅（t19 新：计入实测 X 后仍在双线内）** | 安装时解包到 /data/app，仍占 native 全字节 | ❌ 需 extractNativeLibs=true 安装解包，mmap 直读 APK 内压缩段不可用 | 丢 mmap；安装耗时增加（解包百 MB 级） |
| **C. AAB per-abi split** | 每包 = 单 ABI 档（stored 146.8–148.8 MB / deflate 68.0–70.0 MB） | 只装当前设备 ABI 的那包 | ✅/❌ 随所选档 | 双 ABI 用户各下一包，下载量 = 双 ABI 总和；需 AAB 发布渠道 |

**判定**（220 硬线 / 180 软线）：
- A 单 ABI：146.8–148.8 MB → **✅ 双线内**（硬线 66.3%–67.6%，软线 81.0%–82.7%）
- A 双 ABI：296.4–298.4 MB → **❌ 爆硬线**
- B 单 ABI：68.0–70.0 MB → **✅ 双线内**（硬线 30.4%–31.8%）
- B 双 ABI：115.4–117.4 MB → **✅ 双线内**（硬线 52.0%–53.4%，软线 63.6%–65.2%）——**t19 新结论**：双 ABI deflate 体积可行，代价是丢 mmap
- C：每包 = 单 ABI 档 → **✅ 双线内**（随档）

**算术结论**（真数账，t19）：双 ABI stored 296.4 MB 起爆线；双 ABI deflate 115.4 MB 起在线（丢 mmap）；单 ABI stored 146.8 MB 起在线（保 mmap）；**双 ABI + 体积 + mmap 兼得的唯一解仍是 AAB per-abi split**。

**安装后磁盘口径**：stored 档双 ABI 安装后 271.3 MB（native 全字节）；deflate 档安装后磁盘同 native 全字节（压缩只救下载/APK，不救磁盘）；split 档只落当前 ABI。PRD 未定义此档位——**口径档位请用户拍板，本卡不代拍**。

## 未实测项（诚实边界）

- ~~X（引擎 JS 包）未实测~~ → **t10 已实测**（24,108,644 B），t19 复核 PASS
- **产物与 SHA256SUMS 均不在版本控制内**（t40 实测）：`engine/.gitignore:3` = `prebuilts/`，`git ls-files engine/prebuilts` = 0（磁盘 194 文件），`SHA256SUMS.json` 全仓 tracked = 0。**本单所有 native 字节数（138,701,472 / 112,195,712 / 140,568,104 / 229,059,536）均为落盘件测量**——重建可得性依赖构建机磁盘或按 `build-libnode.sh` 重建，**不依赖 git 历史**。
- x86_64 strip 三档无产物（t9 只落 arm64）——双 ABI 数的 x86_64 侧按未 strip 140,568,104 B 计，真实值只会更小
- 壳层 S 仍为规划假设（1–3 MB）
- extractNativeLibs 两档设备实测
- ~~app 进程 dlopen libnode 是否仍需 liblog shim~~ → **S-2-EMU 已实测销项**：APK 应用进程零 shim 全绿（de29b4d，`spike/evidence/S-2-EMU/APP-PROCESS-DLOPEN.md`）

## 交付通道影响（t40 新增，gitignored 产物 → U-3 拍板时的连带面）

产物不在版本控制内 ⇒ 交付通道两案的可行性格不同：
- **若选「重建」路线**（引擎每次从构建机/CI 重建）：t39（真实出包/装载）时长与依赖进表——依赖 `build-libnode.sh` + NDK r30 + 构建机磁盘（产物 ~140 MB/ABI 落盘）；`engine/prebuilts` 不入 git，CI 取用依赖构建机持久磁盘或脚本重建，**重建时长是交付链的新增变量**。
- **若选「带外发布」路线**（产物走 GitHub Releases/自建服务，D-7 渠道）：发布通道进表——产物与 `SHA256SUMS.json` 需先入发布源（当前两者均 gitignored、无发布源登记），D-7「引擎包发布渠道」决策的权重上升。
- **本单三选项（A/B/C）的体积算术不受此条影响**——它只影响「产物从哪来」，不影响「产物装进 APK 后占多少」。**此节提请用户拍板 U-3 时一并考虑，不代拍。**

## 推荐（提请，非决定）

**推荐 C（AAB per-abi split，stored 档）**：唯一同时保住 mmap 与双线内体积的形态；**退路 A**（单 ABI stored）保 mmap、单 ABI 体积在线，但放弃 x86_64 设备。B 双 ABI 现为体积可行选项，若用户接受「丢 mmap + 安装解包」可作第四案。**待用户拍板，本卡不代拍。**（t40 终稿：推荐与三选项对照不变；新增的只是 gitignored 产物对交付通道的连带面。）

## 推荐（提请，非决定）

**推荐 C（AAB per-abi split，stored 档）**：唯一同时保住 mmap 与双线内体积的形态；**退路 A**（单 ABI stored）保 mmap、单 ABI 体积在线，但放弃 x86_64 设备。B 双 ABI 现为体积可行选项，若用户接受「丢 mmap + 安装解包」可作第四案。**待用户拍板，本卡不代拍。**
