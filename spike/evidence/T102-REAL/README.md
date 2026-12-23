# T102-REAL · build-engine.sh 真载荷实跑（t10）

**任务**：t10（T102 真实出包） **执行**：native2（attempt_id 652c0d40-1439-4708-a4ea-cb79b4a05456）
**边界**：只出包——不建 APK 壳（M1 才有 android/ 工程）、不签名、不验证设备运行（S-2 口径：未 push/adb/dlopen）。产物在 `out/t10/`（gitignore，不入库），本目录只放文档与小体量清单/日志。**未 commit**（队长集成）。

---

## 〇、结论速览

1. **两条 layout 都真跑通了**（真 libnode + 真 dist，非 dry-run fixture）：
   - 默认 zip：`engine.zip` **24,108,644 B**，sha256 `22ada28d0f500f2bbdb7f81a462261839db5469ab8941e4e1d8f1c802f8800bb`，3260 文件 / 88,154,452 B 原始（压缩率 72.65%），`engineSha16=6745e2a8e246ec21`（arm64 口径）。
   - `--layout apk-embed` 双 ABI（`--abis arm64-v8a,x86_64`）：assets/engine/engine.zip 与 zip 口径**逐字节一致**（多 ABI 一致性门禁 PASS）；`lib/{arm64-v8a,x86_64}/{libnode.so,libc++_shared.so}` 四件全部 16 KB 页对齐 PASS；`apk-embed-manifest.json` 8,515 B sha256 `1a4ac5e80c6b765bed3b115a29126c6c430f94887b1073bbf470290205d9c885`，`artifact-name=apk-embed-22ada28d0f500f2b`。
2. **真实体积账 X 落定**：引擎 JS 载荷压缩后 **24.11 MB**（原始 88.15 MB）——比 t14 的规划假设大数倍，t14 已预留此情形。**单 ABI arm64 stored（strip 后）≈ 145.8–148.9 MB**（含壳 1–3 MB 规划值）：软上限 180 内、硬上限 220 内。**双 ABI stored native 就 271.3 MB（arm64 已 strip、x86_64 未 strip），+X ≈ 295 MB——必然爆 220 硬线**，与 t14 结论一致且更严重。**双 ABI 唯一出路仍是 AAB per-abi split**（每包 ≈ 145.9–148.9 MB stored / ≈ 68–70 MB legacy-deflate）。
3. **确定性**：同输入两次出包 engine.zip sha256 逐字节一致（`22ada28d…`）。
4. **台账门**：`node tools/dsh-upgrade-ledger.mjs --candidate 0.3.0-rc.4 --base 0.2.2-rc.5 --offline --write-report` exit 0（applies=16 drift=0 broken=[] retired=7）。
5. **manifest sha16 对账**：`apk-embed-manifest.archive.sha16 = 22ada28d0f500f2b` 与 assets/engine/engine.zip 实际 sha256 前 16 位一致；`abis[].libs[].sha256` 与 lib/ 落盘文件逐一复核一致（首启解包校验依据成立）。
6. **引用版本记录（重要）**：arm64 `libnode.so` 现为 **t9 重链产物 sha256 `4673235487491a431ddc42dbd9f98503c16c50b14983194b0df944d2f47bfb5f`**（138,701,472 B；t2 基线 `0cde2414…` 已由 t9 换下，原件保留在 `engine/prebuilts/arm64-v8a/baseline/`）；x86_64 为 **t2 产物 `b497c3cc5e40ce914098db5fc10df5a40c89ea77e1ecd7d4d3a6975269b897d6`**（140,568,104 B，未变）。本卡**只读引用、未改动 engine/prebuilts 任何文件**（arm64 目录当时处于 t9 写入中，`libnode.so.stripped` 未入其 SHA256SUMS.json；为过 engine-pack 的目录一致性门禁，在 out/t10 副本快照中剔除该件——快照哈希见 §四）。
7. **t19 独立复核（ledger3，不读 native 自述直接算）**：`verify-captain/verify-report.md` **20 项全 PASS**——engine.zip sha256/长度/3260 条目/88,154,452 B 载荷/规范摘要 `dd62ba67…`、两次出包逐字节一致、engine.sha256、apk-embed manifest sha256 与 archive.sha16、arm64/x86_64 libnode sha、t9 stripped 件存在、manifest JSON 合法（UTF-8 无 BOM，须按 UTF-8 读）、4 件 staged lib（apk-embed-dual/lib/）sha+字节与 manifest 一致、dist 14 件逐文件 sha256、dist digest、台账门字段、engine-manifest 三处摘要。**libnode 不在 zip 内得证**：zip 载荷 88,154,452 B < 单件 arm64 libnode 138,701,472 B，native 走 APK lib/ 通道（engine/dist-payload-plan.md:43/:329/:360 的 D1 分工成立）。
8. **`releaseEligible: true` 的语义判定（t19）**：它是**构建门禁在 release profile 下通过的结论，不是「可发布到设备」**。依据：`engine/tools/engine-pack.mjs:843` 把 manifest 的 `releaseEligible` 直接写成 release 旗标值；`:588` 写 size report 同值；`:624` **只在 false 时**渲染警告；`engine/tools/engine-apk-embed.mjs:224` 交叉校验 manifest 真值。⇒ 该字段对「U-2 真机未到 / R4 未关 / S-1 APK 形态未判 / 双 ABI stored 295.4 MB 超线」**不表态**——发布判定仍属 U-3/用户，不因该字段自动成立。

---

## 一、真载荷口径（队长要求先声明）

**dist 口径 = dsh-src workspace build（apps/web/dist，S-1a 构建产物），upstreamCommit 用干净 HEAD `9e7a0955611d0ce6ad198b8b750cbb90ee1d120b`。**
- 实测 `dist-payload.mjs filter` 产出 **14 文件 / 857,748 B，digest `287aa4e571de298d2e14e14025e1fb4d9df9bee874c61d47edefae2789cbf5c2`**——与 t6/t17 的 S-1a 参考载荷**逐字节一致**（同一 dist 内容，两种组装来源同源）。
- 引擎树口径 = `repo/out/r4-runner/dist/engine`（assemble-engine-flat.py 产物，d44b089）**副本** + 补齐两处 R4 组装缺口：
  1. `node_modules/@deepseek-ai/dsh-web-app/lib/`（R4 树缺，engine-pack 锚点自检从 dsh-web-app/lib 解析锚点）→ 从 dsh-src `packages/bundle/web-app/lib` 补入；
  2. `dsh-web-app/cua.patch.yml`（L2 补丁挂点）→ 补入；
  3. 已组装树自带的 `dsh-web-frontend` 锚点 package.json 与 engine-pack 期望 stub 逐字节格式不同（组装脚本手写格式）→ 删除后由 engine-pack **走真实注入路径**重建（注入幂等自检通过）。
- 两种口径的含义差异：本口径的体积账 = **CI 装配线的产物形态**（workspace 树 slim 后的 node_modules + dist 增量），即 T102 真实出包应得的数；npm tarball 口径（toolchains/out/dsh-lib-0.3）未采用——它是上游发布形态，非本项目的引擎树形态。

## 二、复跑命令（Windows + PowerShell；Git Bash 在本沙箱不可用，build-engine.sh 为薄包装，直接调其 exec 目标的 .mjs，参数与包装器转发完全一致——t4 已确立此等价口径）

```powershell
# 0) 台账门（先跑，--write-report 产出 engine-pack 所需的 ledger-report）
$env:PATH = $env:PATH + ';C:\Program Files\Git\usr\bin'   # bsdtar 优先于 Git tar（见 §五 踩坑）
node tools/dsh-upgrade-ledger.mjs --candidate 0.3.0-rc.4 --base 0.2.2-rc.5 --offline --write-report

# 1) dist 载荷（从 dsh-src workspace build 过滤）
node engine/tools/dist-payload.mjs filter --src C:\LOCAL\DSHA\dsh-src\apps\web\dist `
  --out out/t10/inputs/web-dist --dsh-version 0.3.0-rc.4 `
  --upstream-commit 9e7a0955611d0ce6ad198b8b750cbb90ee1d120b

# 2) zip 布局（默认）——真出包
$env:ENGINE_SIGN_KEY_ID='t10-local-test-key'   # 本地测试占位；发布环境换 T501 真 key
node engine/tools/engine-pack.mjs --release `
  --engine-tree out/t10/inputs/engine-tree --dist-bundle out/t10/inputs/web-dist `
  --prebuilts out/t10/inputs/prebuilts/arm64-v8a --expected-abi arm64-v8a `
  --ledger-report out/engine-upgrade-report.json --expected-dsh-version 0.3.0-rc.4 `
  --engine-version 0.3.0-rc.4 --expect-dist-digest 287aa4e571de298d2e14e14025e1fb4d9df9bee874c61d47edefae2789cbf5c2 `
  --expect-artifact-name web-dist-0.3.0-rc.4-287aa4e5 `
  --expect-upstream-commit 9e7a0955611d0ce6ad198b8b750cbb90ee1d120b --out out/t10/zip

# 3) apk-embed 双 ABI（真预编译 + NDK r30 libc++_shared）
node engine/tools/engine-apk-embed.mjs --release `
  --engine-tree out/t10/inputs/engine-tree --dist-bundle out/t10/inputs/web-dist `
  --prebuilts-root out/t10/inputs/prebuilts --runtime-libs out/t14/runtime-libs `
  --abis arm64-v8a,x86_64 --ledger-report out/engine-upgrade-report.json `
  --expected-dsh-version 0.3.0-rc.4 --engine-version 0.3.0-rc.4 `
  --expect-dist-digest 287aa4e571de298d2e14e14025e1fb4d9df9bee874c61d47edefae2789cbf5c2 `
  --expect-artifact-name web-dist-0.3.0-rc.4-287aa4e5 `
  --expect-upstream-commit 9e7a0955611d0ce6ad198b8b750cbb90ee1d120b --out out/t10/apk-embed-dual

# 4) 确定性复跑（同命令换 --out out/t10/zip2，engine.zip sha256 须一致）
```

## 三、体积账（decimal MB = 1e6 B；实测 2026-12-23）

### 3.1 engine.zip（JS 载荷 X，真跑）

| 指标 | 值 |
|---|---|
| 原始 | 88,154,452 B（84.07 MiB）/ 3,260 文件 |
| deflate-9 归档 | **24,108,644 B（22.99 MiB）**；归档/原始 = 0.2735 |
| 前端 dist 增量 | 14 文件 / 857,748 B → 写入 500,419 B |
| 其余引擎载荷 | 3,246 文件 / 87,296,704 B → 写入 23,288,282 B |
| deflate 3228 条 / store 32 条 | local records 23,788,701 + central dir 319,921 + EOCD 22 |

**逐文件 top-5（按归档字节）**：

| # | 文件 | 原始 B | 归档 B |
| ---: | --- | ---: | ---: |
| 1 | `dsh-client-ui-sidebar-documentpreview/lib/client.pdf.js` | 6,846,693 | 2,986,230 |
| 2 | `dsh-client-ui-sidebar-documentpreview/lib/client.excel.js` | 5,598,241 | 1,343,584 |
| 3 | `dsh-client-ui-sidebar-documentpreview/lib/client.source-preview.js` | 1,449,959 | 451,543 |
| 4 | `dsh-client-ui-primitives/lib/client.js` | 1,658,387 | 381,831 |
| 5 | `dsh-experimental-client-ui-forge/lib/client.js` | 1,473,603 | 276,553 |

包级 top-3：`sidebar-documentpreview` 14.32 MB 原始 → 4.91 MB 归档（单项占载荷 20%）；`dsh-client-ui-primitives` 4.95 → 0.85 MB；`dsh-experimental-client-ui-forge` 3.22 → 0.55 MB。**优化杠杆首指 documentpreview 三件（合计 13.9 MB 原始 → 4.78 MB 归档）**。

### 3.2 native .so（实测 deflate-9；文件为本次出包实际引用版本）

| 对象 | 原始 B | deflate-9 B | stored B |
| --- | ---: | ---: | ---: |
| arm64 libnode.so（t9 重链，未 strip） | 138,701,472 | 44,452,473 | 138,701,472 |
| arm64 libnode.so（t9 strip-unneeded） | 112,194,968 | 40,443,131 | 112,194,968 |
| x86_64 libnode.so（t2，未 strip） | 140,568,104 | 45,066,809 | 140,568,104 |
| arm64 libc++_shared.so（NDK r30） | 9,485,032 | 2,419,776 | 9,485,032 |
| x86_64 libc++_shared.so（NDK r30） | 9,091,400 | 2,410,365 | 9,091,400 |

### 3.3 APK 体积组合（X = 24.11 MB 实测；壳 S = 1–3 MB 规划值，待 M1 壳实测）

| 组合 | native 原始 | native deflate | APK 估算（stored） | APK 估算（legacy-deflate） |
| --- | ---: | ---: | ---: | ---: |
| 单 ABI arm64（strip 后） | 121.68 MB | 42.86 MB | **145.8–148.9 MB** | **68.0–70.0 MB** |
| 双 ABI（arm64 strip + x86_64 未 strip，实测） | 271.34 MB | 88.48 MB | **295.4 MB** | **112.6 MB** |
| 双 ABI（两 ABI 都 strip，估算） | 242.97 MB | 78.66 MB | **267.1–269.1 MB** | **102.8–104.8 MB** |

**结论（对照 PRD §8 软 180 / 硬 220）**：
- **双 ABI stored 必然爆**（即便两 ABI 全 strip，native 243 MB > 220，与 t14 结论一致；实测口径因 x86_64 尚未 strip 更爆）。
- **单 ABI arm64 stored 可行**：145.8–148.9 MB，软上限内、硬上限余量 ~71 MB。
- **单 ABI legacy-deflate 最省**：68–70 MB，余量最大（代价 extractNativeLibs=true + 安装解包）。
- **双 ABI + 体积兼得 = AAB per-abi split**（每包 = 单 ABI 数）。

### 3.4 与 t14 三档估算对账（差异全部解释，无超 ±3% 未解释项）

| 项 | t14 估算 | t10 实测 | 差异解释 |
| --- | --- | --- | --- |
| 单 ABI stored（strip） | 144.5–146.5 MB | 145.8–148.9 MB | **t14 表明确未含 X**；差值 ≈ X（24.11 MB）− t14 预留的"X≈0"口径；native 121.68 MB 两边一致（t14 测旧构建 112,195,712 B，新构建 112,194,968 B，差 744 B = 0.0007%） |
| 双 ABI stored | 266.2–268.2 MB（2×arm64-strip 代理 + X≈0） | 295.4 MB（arm64 strip + x86_64 未 strip + X） | ① t14 dual 列为 2×arm64 代理值，真实 x86_64 未 strip 多 26.6 MB；② 含 X 24.11 MB；两 ABI 都 strip 的真实双 ABI stored 仍为 267.1–269.1 MB > 220，结论不变 |
| X（引擎 JS 载荷） | 规划假设"小数倍" | 24.11 MB 归档 / 88.15 MB 原始 | t14 §四已预留"即便真实 X 比夹具大数倍……档①③结论不变"——实测证实：单 ABI stored 仍 <150 MB，双 ABI stored 爆得更狠 |

## 四、产物与哈希索引

| 产物 | 位置 | 哈希 |
| --- | --- | --- |
| engine.zip（zip 口径） | `out/t10/zip/engine.zip` | sha256 `22ada28d0f500f2bbdb7f81a462261839db5469ab8941e4e1d8f1c802f8800bb`（24,108,644 B） |
| engine.zip（确定性复跑） | `out/t10/zip2/engine.zip` | 同上（逐字节一致） |
| apk-embed 暂存树 | `out/t10/apk-embed-dual/`（assets/engine/* + lib/<abi>/* + apk-embed-manifest.json + apk-embed.sha256） | manifest sha256 `1a4ac5e80c6b765bed3b115a29126c6c430f94887b1073bbf470290205d9c885` |
| arm64 libnode.so（引用） | `engine/prebuilts/arm64-v8a/libnode.so`（t9） | sha256 `4673235487491a431ddc42dbd9f98503c16c50b14983194b0df944d2f47bfb5f`（138,701,472 B） |
| x86_64 libnode.so（引用） | `engine/prebuilts/x86_64/libnode.so`（t2） | sha256 `b497c3cc5e40ce914098db5fc10df5a40c89ea77e1ecd7d4d3a6975269b897d6`（140,568,104 B） |
| dist 载荷 | `out/t10/inputs/web-dist/` | digest `287aa4e571de298d2e14e14025e1fb4d9df9bee874c61d47edefae2789cbf5c2`（14 文件 / 857,748 B） |
| 输入快照（prebuilts 只读副本） | `out/t10/inputs/prebuilts/{arm64-v8a,x86_64}/` | 与 engine/prebuilts 一致（arm64 剔除 t9 未入清单的 libnode.so.stripped） |

## 五、踩坑与边界（诚实口径）

1. **台账门两次假失败**：① Git usr/bin 在 PATH 前置时 `tar` 解析 npm tarball 报 `Cannot connect to C: resolv`（GNU tar 把盘符当主机名）→ 10 补丁假 BROKEN；把 `C:\WINDOWS\system32\tar.exe`（bsdtar）前置后 PASS（与 T102-PREP README 同一坑复发）。② `patch` 不在 PATH → `spawn patch ENOENT`；补 Git usr/bin 即通。**台账门本体 exit 0**。
2. **ENGINE_SIGN_KEY_ID**：release 模式必填；本地测试用占位 `t10-local-test-key`（**非发布密钥**，发布环境注入 T501 key id）。
3. **t9 与本卡的时序**：出包时 arm64 prebuilt 处于 t9 写入中（libnode.so 已换 4673…、`libnode.so.stripped` 在盘但未入 SHA256SUMS.json）。本卡未动 engine/prebuilts；用 out/t10 只读快照过门禁。**若 t9 最终态再变（arm64 复替或 x86_64 补 strip），体积账需按 §3.3 重跑一轮**（队长已预告此可能）。
4. **dist 口径声明**：本卡用 dsh-src workspace build（digest 与 S-1a 参考逐字节一致）；npm tarball 口径（toolchains/out/dsh-lib-0.3）未采用——两者算出的体积账含义不同：workspace 口径 = CI 装配线产物形态（本表），tarball 口径 = 上游发布形态。
5. **未验证项**：设备侧 dlopen/运行（S-2）；APK 壳（M1）；extractNativeLibs 两档设备实测；16 KB 对齐断言 ≠ 真机 mmap 成功。**本卡只回答"真载荷下能不能出包、包多大、manifest 对不对"——三项全 Yes。**
6. **下游**：host2 t19（S-1 Go）收口后，`spike/tools/s1-real-host/run-capture.ps1` 将以本 apk-embed 产物（HostUrl → 设备内 `:engine` 端口）复跑，闭合 S-1 最终 APK 形态判定——本产物同时是 S-1 终判输入。
