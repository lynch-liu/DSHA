# T103-size-accounting · D-3 内嵌形态体积账（主机侧重算，可复跑）

> **口径声明**：本目录全部数字来自**主机侧 zlib 测量与算术**（Node v24.22.3），
> **不是 APK / 设备 / Play Console 实测**。pack2/t14 的原始 compress-matrix.json
> 未入库（`out/` 被 .gitignore 排除），本脚本以路径 + sha256 标识输入件并重算，
> 与 pack2 落盘数字逐项对照（16 项全部一致）。**装载布局与 build-engine 接口
> 变更点见 `engine/dist-payload-plan.md` §11/§12（设计草案，未经真机验证）。**

## 文件

| 文件 | 作用 |
|---|---|
| `account.mjs` | 体积账主脚本：读 6 个输入件 → zlib 三档压缩测量 → pack2 16 项对照 → 三档×strip 档体积表 → 算术结论 → 写 account.json/account.md |
| `account.md` | account.mjs 运行产物的**入库快照**（数值表 + 算术结论 + U-3 对照；重跑可复现） |
| `verify.mjs` | 验收脚本：跑两遍 account.mjs（不同输出目录）比对确定性 + 与 pack2 `out/t14/compress-matrix.json` 逐字节对点（raw/deflate/gzip/brotli + inputSha256） |
| `U-3-decision.md` | U-3 一页纸提请单（stored / legacy-deflate / AAB split 三选项对照，呈用户拍板） |
| `out/run-*`、`out/verify-*` | 运行产物（gitignore 的 `out/` 下，不入库；account.md 为其快照入库） |

## 复跑

```sh
node verify.mjs          # 验收：两遍确定性 + pack2 对点（本沙箱 Git Bash 不可用，直接 node）
node account.mjs --out <dir>   # 单跑，写 account.json + account.md
```

输入件（路径 + sha256 落 account.json，任何人可对点复核）：

| 输入 | 路径 | 原始 B | sha256（前 12） |
|---|---|---|---|
| arm64 libnode 未 strip | `out/t14/libnode.arm64.unstripped.so` | 138,701,472 | `0cde2414d82e…` |
| arm64 strip --strip-debug | `out/t14/libnode.arm64.stripped-debug.so` | 136,353,080 | `ed3b2ac84cfa…` |
| arm64 strip --strip-unneeded | `out/t14/libnode.arm64.stripped.so` | 112,195,712 | `271b6cc7a729…` |
| x86_64 libnode 未 strip | `engine/prebuilts/x86_64/libnode.so` | 140,568,104 | `b497c3cc5e40…` |
| libc++_shared arm64 | `out/t14/runtime-libs/arm64-v8a/libc++_shared.so` | 9,485,032 | `7466ed097631…` |
| libc++_shared x86_64 | `out/t14/runtime-libs/x86_64/libc++_shared.so` | 9,091,400 | `7918ebd0b807…` |

注：`engine/prebuilts/arm64-v8a/libnode.so` 现为 t9 新构建（sha256 `46732354…`，未落仓），
与本账输入（`0cde2414…` baseline 线）不同——t9 落仓后须按新件重跑本脚本。

## 结论速览（decimal MB = 1e6 B；native = libnode + libc++，不含壳 S 1–3 MB 规划假设与引擎 JS X）

- pack2/t14 数字**逐项复现成立**（16/16 一致），无差异。
- **双 ABI stored（strip-unneeded）实测上界 271,340,248 B（123.3% 硬线）**，
  pack2 代理下界（2×arm64）243,361,488 B（110.6%）——双 ABI 内嵌 + ≤220 MB
  不成立，且真实值比 pack2 代理更爆（x86_64 未 strip 140,568,104 B > arm64
  138,701,472 B；x86_64 strip 后实测缺失，真实值介于代理下界与实测上界之间）。
- 单 ABI stored strip-unneeded 121,680,744 B（55.3% 硬线、67.6% 软线）可行；
  单 ABI legacy-deflate 42,863,470 B（19.5%）余量最大。
- **双 ABI + 体积兼得的唯一解是 AAB per-abi split**（每包 = 单 ABI 档数字）。
- U-3（stored / legacy-deflate / AAB split 三选一 + 安装后磁盘口径）**不代拍**，
  提请单见 `U-3-decision.md`（本目录，一页纸三选项对照），请用户拍板。

## 未实测项（诚实边界，不估算充数）

- X（引擎 JS 包）未实测——不进本账数字。
- x86_64 strip 三档无产物（t9/t10 未落）→ 双 ABI strip 档只有上界与代理下界。
- 壳层 S 为规划假设（1–3 MB），待 M1 壳实测替换。
- `extractNativeLibs` 两档、首启解包耗时、app 进程 dlopen libnode 是否仍需
  liblog shim——均待真机/成品实测（对照见 engine/dist-payload-plan.md section 11.3）。
