# T34 · 真机内存治理建议（给 docs4 的 PRD 修订动议）

> 状态：**建议草案**（证据见 `spike/evidence/S-6/t34-retest/`；上游实测 t60 bfc8bc8、t31 283f026）。未拍板、未改 PRD；本文件是动议，不是决策。

## 1. 实测事实（真机 d25353bb / OnePlus 7T Pro / 8 GB RAM）

| 档 | 样本 | PSS | RSS | VmHWM | 来源 |
|---|---|---|---|---|---|
| S1apk 冷启+12s | t60 | 398 MB | 429 MB | 461 MB | bfc8bc8 |
| S1apk 空闲 10min | t60 | 230 MB | 352 MB | — | bfc8bc8 |
| S1apk 会话等效 | t60 | 236 MB | 361 MB | — | bfc8bc8 |
| 壳 APK 冷启+12s | t34 | 404 MB | 448 MB | 520 MB | t34-retest |
| 壳 APK 稳态 60s | t34 | 408 MB | 539 MB | 532 MB | t34-retest |
| 壳 APK 冷启（t31 带首装解压） | t31 | 578 MB | 728 MB | — | 283f026 |
| 壳 APK 稳态（t31） | t31 | 324 MB | 481 MB | 396 MB | 283f026 |

- 真机 RSS 全部 > 350 MB（手册初版冷启红线），全部 < 1.2 GB（PRD `docs/PRD-DSH-WebUI-Android.md:582` 峰值红线）。
- 后台 5/15 min：t31 存活，RSS 479→413 MB（无 OOM）。

## 2. 阈值口径冲突（修订动议的直接依据）

| 出处 | 原文 | 问题 |
|---|---|---|
| `docs/PRD-DSH-WebUI-Android.md:582` | 堆上限 `--max-old-space-size=768`；RSS 峰值（含 pnpm 子进程）≤ 1.2 GB | 现行唯一有出处的红线；「含 pnpm 子进程」口径与实际壳 APK 进程口径不一致 |
| `spike/S-6-size-memory.md:6` | 手册初版冷启 ≤ 350 MB | 真机全部超线（398–728 MB）；按现状不可达 |
| `spike/evidence/R4-RUNNER/acceptance-checklist.md:77` | 两套数字不得混写 | 已承认冲突，但未裁决 |
| `spike/evidence/R4-RUNNER/acceptance-checklist.md:84–90` | §1.1 候选「稳态 RSS ≤ 300 MB」 | 无正式出处，只报原值不判过 |
| `docs/DECISIONS.md` D-9（af8ec65） | A=功能优先；内存专项进 M2 backlog | 已拍板方向，但红线数字未同步修订 |

**动议 1**：PRD 修订时把「冷启 RSS ≤ 350 MB」从验收红线改为**观测基线**（真机 398–728 MB 已证不可达），验收红线统一采用 PRD:582 的 ≤1.2 GB 峰值口径，并明确「单进程 RSS」vs「RSS 峰值含子进程」两种口径的适用范围。

**动议 2**：新增「稳态 RSS 观测基线 ≈ 350–550 MB（真机）」作为 M2 内存专项的对照基线，替代无出处的 300 MB 候选值；300 MB 若保留须给出出处或删除。

## 3. 驱动项归因（t34-retest，按 PSS/RSS 实测）

| 驱动项 | 实测量级（稳态 60s） | 证据 | 可控性 |
|---|---|---|---|
| Unknown/Private Other（含匿名映射） | Pss 159 MB / Rss 159 MB | `04/07-cold/steady-meminfo.txt` | 中：多为 Node/V8 堆外与页缓存；需 smaps 归因细分 |
| Graphics（EGL mtrack 72 MB + Gfx dev 3.7 MB） | 76.5 MB | 同上 | 低：WebView 渲染面，Android 12 常驻 |
| Native Heap（libnode malloc） | Pss 65 MB / Heap Alloc 70 MB | 同上 | 中：Node 堆上限 768 MB 的实际占用远低于上限 |
| Code/.so mmap（RSS 204 MB） | 含 libnode、WebView 库、Zygote 共享 | 同上 | 低：共享页为主，Pss 73 MB |
| WebView 沙箱进程 | 待 t34 phase C | `16-webview-sandbox-meminfo.txt` | 中：独立进程，计入系统而非本进程 RSS |
| 首次安装解压（仅首启） | +~300 MB RSS（t31 728 vs t34 448） | t31 vs t34 | 高：后续启动无此开销 |

## 4. 治理建议（按优先级）

1. **口径统一（零代码）**：验收与 PRD 均改用「单进程 RSS 峰值 ≤1.2 GB（PRD:582）」+「稳态 RSS 观测基线 350–550 MB」双指标；删除/降级 350 MB 冷启红线。风险：真实长会话/工具负载峰值未测（见 §5），1.2 GB 上限仍可能被长会话顶到。
2. **进程拆分（若 M2 立项）**：引擎与 WebView UI 分进程或限制单进程堆，牺牲首启时延换 RSS 可控性；需重测冷启时延。
3. **堆上限下调实验**：768 MB → 512 MB 试测对功能无影响则下调；当前稳态 Heap Alloc 仅 ~70 MB，短期收益小。
4. **不推荐**：为压 350 MB 做激进裁剪——三大件（Graphics 76 + Unknown 159 + Native 65）多为平台与 V8 固有，裁剪会伤功能，与 D-9「功能优先」冲突。

## 5. 最小验证轮建议（docs4 拍板后执行）

- 长会话负载（≥30 min 真实对话/工具调用）峰值 RSS：当前最大缺口，直接决定 1.2 GB 红线是否安全。
- 8 GB → 6 GB/4 GB 档位模拟（`am` 不可用时用 `dumpsys meminfo` 全局 + `adb shell cmd ActivityManager set-max-memory`? 需真机档多机）。
- 16 KB 页设备加载（真机未测，见 real-device-only 清单）。
- 复测脚本：`spike/tools/device-bench.ps1 -Mode All`（t18 口径），本卡复测直接命令见 `t34-retest/00-engine-dir-size.txt` 同目录 README。
