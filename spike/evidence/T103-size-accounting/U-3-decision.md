# U-3 体积口径提请单（真数版 · t44 已拍板 C）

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

## 拍板登记（t44，2026-12-23 13:48）

- **决策内容**：**U-3＝C（AAB per-abi split，stored 档）已采纳**。即按 AAB per-abi split 出包、每包单 ABI 档 stored（保 mmap、体积双线内）；双 ABI 用户各下一包，下载量＝双 ABI 总和，需 AAB 发布渠道。
- **采纳理由**（用户采纳推荐时的口径）：**B 丢 mmap**（双 ABI stored 放弃 mmap）／**A 双 ABI 爆 220 MB 硬线**（超 9.06 MB）／**唯 C 兼得**（保 mmap 且每包单 ABI 在线）。
- **采纳时间**：2026-12-23 13:48（Asia/Shanghai；t44 卡面初记 13:42，以队长转达的用户回复时刻 13:48 为准）。
- **依据来源**：**用户 2026-12-23 13:48 指示，经队长转达**（原话「U-3：按推荐的方法做吧」；队长登记于任务看板，本卡只落文档；看板主表由队长独占写入，本卡不写）。
- **连带未定项（不得替用户扩权写成已定）**：
  1. **交付通道：重建 vs 带外发布**——产物 gitignored（`engine/.gitignore:3`，`git ls-files engine/prebuilts`=0，`SHA256SUMS` tracked=0）⇒ 走「重建」则 t39 时长/依赖进表；走「带外发布」则发布源与
   > **t52 拍板登记（2026-12-23 15:00，队长转达）**：用户拍板 **libnode 产物走「干净重建」**（方案一）。本节「待拍板」作废——时长格待 x64 重建 job 实测补齐；带外案降级备选；D-7 条件触发。 D-7 权重上升。**此两案仍未定**。
  2. **D-7 发布渠道**（GitHub Releases vs 自建发布服务+镜像）——U-3 选 C 需 AAB 发布渠道，D-7 决策权重上升，**仍待拍板**。
- **本登记不改写上文**：三选项体积算术（§选项对照表、§判定、§算术结论）与未实测项一节**原样保留**；上文推荐节为 t40 终稿的历史推荐，节标题保留「（提请，非决定）」字样系历史记录，实际决策以本节为准。

## 拍板登记（追加，2026-12-26 21:21，队长）

- **决策内容**：**U-3 真机体积口径已拍板＝C（修改 PRD 把目标线抬到 185MB）**。真机 split APK 实测 181.6 MiB（t60 bfc8bc8）：超原 ≤180MB 软线 0.9%、未超 220MB 硬线。用户 2026-12-26 21:21 拍板（队长呈报四案：A 接受现状记档 / B 花 1-2 天优化体积 / C 抬线到 185MB / 交付通道与 D-7 已关闭）。PRD §8 包体行与 R-10 已同步抬线（本批次落仓）。
- **采纳理由**：超 0.9% 在工程误差边缘；为 1.6MB 重跑全套真机验证（t77/t73）不值；真要优化体积等 M2b 有真实需求时一并做。
- **连带口径**：220MB 触发线不变；装配通道仍＝C（AAB per-abi split stored 档，748b50b）；交付通道＝干净重建（t52 拍板）、D-7＝GitHub Releases 条件触发（v18 af8ec65）——均已拍板，不再提请。

## 遗留未跟踪件处置登记（t44，只登记不改不提交）

> 实测口径：字节级 LF 计数（不用 `Get-Content .Count`，陷阱见 `spike/evidence/BOARD-SYNC/README.md` §5 @`dbeb99d04ebe7959ed70b60df663e87ce2f828cc`）；目录事实为 t44 实测（`Get-ChildItem -Recurse -File` 求和）。**四个目录均未跟踪（`??`），本卡一律只读。**

| 目录 | 归属 | 是否 t43 复用 | 提交或丢弃建议 |
|---|---|---|---|
| `spike/tools/s1-apk-form/` | 前成员 **host2 遗留**（S-1 APK 形态工具链：build.ps1/cdp.mjs/interact.ps1/run-capture.ps1 等 36 文件 / **1,474,812,097 B**，无 README；`build/aligned.apk` 实测 **491,600,866 B**——注意：卡面记 470,231,201 B 与实测不符，或指旧版 APK，以实测为准） | **是**（S-1 APK 形态复跑工具，脚本可直接复用） | 文本工具件（约 50 KB）**建议提交入仓**；`build/` 内 APK 与大二进制**不提交**（gitignored 产物口径）；是否入库由 t43 负责人定 |
| `spike/evidence/S-1/apk-form/` | 前成员 **host2 遗留**（S-1 APK 形态实测证据：README + 8 组 cdp-events/probe/screencap，42 文件 / **10,267,153 B**） | **是**（对照基线，t43 复跑后增量更新） | 文本证据件（jsonl/probe）**建议提交入仓**（约 10 MB）；t43 复跑后按增量更新；不提交他人在飞内容 |
| `spike/tools/t103-install/` | **native1 在飞（t30）**（T103 装载安装工具：build.ps1/run.ps1 等 17 文件 / **72,731,559 B**，无 README；含 `build/aligned.apk` 与 `base.apk` 各 24,146,400 B、`debug.keystore`） | 可能（装载/安装链复用，t30 收口后定） | **在飞，只登记不提交**；待 t30 收口由其负责人决定文本件提交；**`debug.keystore` 属密钥类，建议不入库**；`build/` 产物不提交 |
| `spike/evidence/T103-INSTALL/` | **native1 在飞（t30）**（装载布局候选 A 证据：README 7,561 B——t40 测 5,760 B 后仍在增长，佐证在飞编辑中——+ raw/ 3 件，共 4 文件 / **399,171 B**） | 是（装载布局候选 A 的依据） | **在飞，只登记不提交**；README 定稿与 raw/ 文本证据随 t30 收口提交；当前不动 |

*t44 拍板登记完（2026-12-23 13:42）· U-3＝C（AAB per-abi split，stored 档）已采纳；交付通道与 D-7 两问仍待拍板；四个未跟踪目录只登记不改不提交。*
