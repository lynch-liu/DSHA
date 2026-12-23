# U-3 提请单 · APK 装配通道三选一（stored / legacy-deflate / AAB per-abi split）

> **口径（先说清楚）**：PRD 只定义了 **APK ≤220 MB 触发线 / ≤180 MB 目标**两档，**未定义「安装后磁盘占用」档**——
> U-3 由此而来：装配通道不仅决定 APK 体积，也决定安装后磁盘与 mmap 能力，但 PRD 没有给磁盘口径，
> 这一档必须由用户拍板，本卡不代拍。
> 全部数字为主机侧 zlib 测量与算术（`account.mjs`，Node v24.22.3），**不是 APK/设备/Play 实测**；
> 出处标注为 `README.md:行` / `account.md:节`（本目录入库文件）或 `dist-payload-plan.md:行`。

## 一张表（三选项）

| 选项 | APK 下载体积 | 安装后磁盘占用 | 是否保留 mmap | 对用户的代价 | 双 ABI 是否可行 |
|---|---|---|---|---|---|
| **A. stored**（`useLegacyPackaging=false`） | 单 ABI strip-unneeded **121,680,744 B**（122.7–124.7 MB，README.md:47）；双 ABI **爆线**（见下） | native 落盘 ≈ native 全字节（双 ABI strip 后 ≥243,361,488 B 代理下界 / 实测上界 271,340,248 B） | ✅ linker 直接从 APK 页对齐 mmap，零落盘（`engine/dist-payload-plan.md:344`，官方口径未实测本产品） | 双 ABI 超 220 MB 硬线 **23,361,488 B 起（代理下界）/ 51,340,248 B（实测上界）**——双 ABI 用户装不上 | ❌ 双 ABI stored 实测上界 271,340,248 B（123.3% 硬线，README.md:43-45）超线 |
| **B. legacy-deflate**（`useLegacyPackaging=true`） | 单 ABI strip-unneeded **42,863,470 B**（43.9–45.9 MB，README.md:48）；双 ABI 90,340,644 B（91.3–93.3 MB） | 安装时解包到 `/data/app`，仍占 native 全字节（压缩只救下载/APK，**不救磁盘**） | ❌ 需 `extractNativeLibs=true` 安装解包，mmap 直读 APK 内压缩段不可用（`engine/dist-payload-plan.md:345`，未实测） | 丢 mmap；安装耗时增加（解包百 MB 级）；Android 10 以下另有 dex2oat 注意 | ✅ 双 ABI deflate 90,340,644 B（41.1% 硬线）在 220 MB 内 |
| **C. AAB per-abi split** | 每包 = 单 ABI 档数字（stored 每包 144.5–146.5 MB / deflate 每包 65.7–67.7 MB，spike/evidence/T103-size-accounting/account.md section 3，本目录入库快照） | 只落当前设备 ABI 的那包（≈单 ABI 档磁盘） | ✅/❌ 随所选档（stored 保 mmap，deflate 不保） | 双 ABI 用户各下一包，下载总量 = 双 ABI 总和；需 AAB 发布渠道（Play 分发形态变化） | ✅ 每包单 ABI 数字，天然过线 |

## 算术结论（脚本算死，README.md:43-49 + spike/evidence/T103-size-accounting/account.md section 4，本目录入库快照）

- **双 ABI stored 实测上界 271,340,248 B（123.3% 硬线）**——x86_64 未 strip libnode 140,568,104 B 实测在盘（README.md:33），比 arm64 138,701,472 B 更大；
- **代理下界 243,361,488 B（110.6%）**——pack2 按 2×arm64 strip-unneeded 估，同样超线 23,361,488 B；
- **单 ABI stored strip-unneeded 121,680,744 B（55.3% 硬线、67.6% 软线）可行**；
- **双 ABI + ≤220 MB 的唯一解是 AAB per-abi split**（每包 = 单 ABI 档数字，天然过线）。

## 未实测项（不补估）

- **x86_64 strip 三档无产物**（t9/t10 未落仓，README.md:56）——双 ABI strip 档真实值介于代理下界 243,361,488 B 与实测上界 271,340,248 B 之间，**不许补估**；
- X（引擎 JS 包）未实测，不进本账数字（README.md:55）；
- 壳层 S 为规划假设 1–3 MB（README.md:57）；
- `extractNativeLibs` 两档、首启解包耗时、dlopen libnode 是否仍需 liblog shim——均待真机/成品实测（`engine/dist-payload-plan.md` section 11.3）。

## 推荐项

**推荐 C（AAB per-abi split，stored 档）**：它是唯一同时满足「双 ABI 全覆盖 + ≤220 MB 硬线 + 保留 mmap」的选项，
且每包数字即单 ABI stored 档（121,680,744 B，余量充足）；代价仅是双 ABI 用户下载两包与 AAB 发布渠道。
若发布渠道必须是单 APK（不经 Play 的 AAB 分发），则退而取 **A（stored，单 ABI）**——单 ABI 数字可行且保 mmap，
但放弃另一半 ABI 用户。

**待用户拍板，本卡不代拍**——尤其「安装后磁盘占用」PRD 未定义口径，需用户先补口径再定档。
