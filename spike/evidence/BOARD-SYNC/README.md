# BOARD-SYNC · 看板同步 delta 提案件（t40，承接 t8）

> **口径先行**：`C:\LOCAL\DSHA\任务看板.md` 的唯一写入者是队长（docs3 换防后确立）；本卡只交 delta，由队长落笔。**每条建议文本都带可反查依据**（文件:行 或 commit；沿用 §6.5 三戳口径：被审计 HEAD / 工具版本 / 树状态）。
>
> **三戳（本 delta 生成时）**：被审计 HEAD `2831df5`（t38 收线提交）；工具版本 `audit.ps1 t37`（t38 未改审计器）；树状态 = tracked 干净 + 四个在飞目录未跟踪（`spike/evidence/S-1/apk-form/`、`spike/evidence/T103-INSTALL/`、`spike/tools/s1-apk-form/`、`spike/tools/t103-install/`，只读未动）。所有 git 事实 13:26–13:28 实测。

## 1. §三 S-1..S-6 出口行建议文本块

### S-1（L91 行，现「❌ 未满足；t6 未判定（Host 阻塞，非 WebView No-Go）」）

建议改为（保留「未满足」总判，补进展）：

> ❌ 未满足（正式结论未出）。进展：t6 API 35 冒烟已落仓 `1637829`（`spike/evidence/S-1/webview-smoke/README.md` 195 行）；t19 开发桥口径 Go 已落仓 `ca07cb9`（真实 DSH Host × WebView 首屏实测，23/24 激活根因＝node-runner 缺省端口）；t23 APK 形态终判 🚧 在跑（依赖 t10 已满足）。

依据：`任务看板.md:L91`（现文）；`ca07cb9`（t19 提交，git log 实测在位）；`spike/evidence/S-1/webview-smoke/README.md`（195 行，t6 落仓件）。

### S-2（L92 行，现「❌ 未满足（正式结论未出）」）

建议改为：

> ❌ 未满足（正式结论未出）。进展：t2 第二 ABI 已落仓 `c9f9772`、t9 链接修复已落仓 `730e8dc`、t15 APK 应用进程 dlopen 全绿零 shim 已落仓 `de29b4d`；S-2-EMU 复证件已销项（APK 应用进程零 shim，de29b4d）。**t30 装载布局实装 README 已落仓**（`spike/evidence/T103-INSTALL/README.md` 72 行：files/engine.zip 暂存 + engine-current 一行 sha16 指针 + symlink 版本指针 + `<sha16-v1>/` 整树，候选 A 已定）；t30 在飞（engine.zip 24,108,644 B / sha256 `22ADA28D…00BB`，按 t30 卡片口径，本地 T103-INSTALL 目录暂只见 raw/ 与 README）。

依据：`任务看板.md:L92`；`c9f9772`/`730e8dc`/`de29b4d`（git log 实测）；`spike/evidence/T103-INSTALL/README.md:1-40`（本卡只读实测）。

### S-3（L93 行，现「❌ 未满足」）

建议改为（仅补静态推导状态，正式结论仍 ❌）：

> ❌ 未满足（真机三张表未出）。主机侧静态推导 S-3-PREP 已落仓（`441dbd6`/`f4c80f8`，153 行 README，零实测）；设备侧 RUNBOOK 清单已备（t7 `01adc56`，`docs/RUNBOOK-device.md` 699 行）。证据审计线 t38 收线（`2831df5`），后续缺陷附交付卡。

依据：`任务看板.md:L93`；`441dbd6`/`f4c80f8`；`2831df5`（t38 收线提交，§9 收线声明）。

### S-4 / S-5（L94/L95 行）

维持现判（❌ 未满足），无需改文。t23 APK 形态终判与 t30 装载布局均不解锁 S-4/S-5（分别依赖 Kotlin 壳与真机/ROM）。

### S-6（L96 行，现「◐ 有真实体积账输入，仍缺真机基线」）

建议改为（补 U-3 终稿落仓 + 产物可得性口径）：

> ◐ 有真实体积账输入，仍缺真机基线。t10 真实出包 Go 已落仓 `f6ac004`（zip 24,108,644 B / 88.15 MB 原始）；**U-3 提请单终稿已更新（t40）**：证据审计线 t38 收线、t30 engine.zip 核到、产物 gitignored 对交付通道的影响已并入（见 `repo/spike/evidence/T103-size-accounting/U-3-decision.md`，仍待用户拍板）。

依据：`任务看板.md:L96`；`f6ac004`；`repo/spike/evidence/T103-size-accounting/U-3-decision.md`（本卡更新件）。

## 2. §五 流水建议增行

| 任务 | 建议文本 |
|---|---|
| **t38** | ✅ `2831df5`（4 files：BOARD-CHECK §7 表两处缺陷修正 + cross-check MALFORMED-ROW 列序断言 + §9 收线声明）——**证据审计线关闭（十向量）**；`repo/spike/evidence/{AUDIT-refs,BOARD-CHECK}/` |
| **t30**（现「🚧 在跑」行补一句） | 在跑现状：`spike/evidence/T103-INSTALL/` 已落 README（72 行，装载布局定稿）；engine.zip 按 t30 卡片口径 24,108,644 B / sha256 `22ADA28D…00BB`（本地目录暂只见 raw/ 与 README，zip 在 t30 工作面）；`spike/tools/t103-install/` 在飞 |
| **t23** | 🚧 在跑（不变）：S-1 正式结论前置终判；t19 开发桥口径 Go（`ca07cb9`）已就位 |

依据：`git log --oneline`（2831df5/ca07cb9 在位）；`spike/evidence/T103-INSTALL/README.md`（只读实测）；`任务看板.md:L187`（t23 现文）。

## 3. repo 卫生复核（t40 实测，替代 t8 旧记忆）

1. **`js/packages/llm-service-lite/` 已 tracked**：`lib/index.js`、`locale/en.json`、`package.json` 三件在版本控制内（`git ls-files` 实测），`git check-ignore` 对三件无输出（exit=1，无忽略规则命中）。⇒ t8 原「未跟踪处置」项**已定档**：无需处置，这三件就是仓内正式内容。
2. **根 `.gitignore` 76 行，`out/` 出现两次（L14 与 L71）**：L14 在「# Generated files」组（`bin/`、`gen/`、`out/`），L71 在「# DSH Mobile」组（`engine/prebuilts/`、`engine/stage/`、`engine/web-dist/`、`out/`、`node_modules/`、`spike/evidence/*.mp4`…、`toolchains/`）。**判定：冗余，非有意**——gitignore 规则按模式匹配、不分作用域组，两处 `out/` 对同一路径集合生效（L71 并未限定 `engine/out/` 之类子目录）。保留 L71 一行即可，L14 可删（删除属卫生卡，本卡只登记）。
3. `engine/.gitignore:3` = `prebuilts/`（真忽略规则，L1–L2 为注释）；`git ls-files engine/prebuilts` = 0；磁盘 `engine/prebuilts` 194 文件（check-ignore 实测命中）。

## 4. 产物可得性登记（声称口径缺陷，只登记不改写）

`c9f9772`（t2 提交）提交语写「x86_64 产物 140,568,104B/b497c3cc **入 prebuilts** + SHA256SUMS(66 files, elf_alignment 3×16384)」。**逐字核与实况的偏差**：「入 prebuilts」按字面是「写进 prebuilts 目录」（磁盘放置，属实——194 文件在盘），但**易被读作「已提交入库」**；实测 `git ls-files engine/prebuilts` = 0、`SHA256SUMS.json` 全仓 tracked = 0。⇒ 登记为**声称口径缺陷**（他线提交语只登记不改写）：产物与校验和均**不在版本控制内**，CI/后续任务取用依赖构建机磁盘或按脚本重建（`engine/.gitignore:1-2` 注释本意即此）。看板/docs 若有按「已入库产物」口径写的句子，由队长改（本卡未发现此类句子，§五 t2 行现文为「产物已落仓 c9f9772」——「落仓」一词同样易误读，建议队长按本条口径斟酌改为「产物落盘（gitignored）」）。
