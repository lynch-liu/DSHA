# engine.zip 体积报告（T102-PREP 草案）

- profile：`release` · releaseEligible：`true` · 由 `engine/build-engine.sh` 生成（无时间戳，可复现）

## 摘要

| 指标 | 值 |
| --- | --- |
| engine.zip sha256 | `22ada28d0f500f2bbdb7f81a462261839db5469ab8941e4e1d8f1c802f8800bb` |
| engine.zip 字节 | 24,108,644 B（22.99 MiB） |
| 载荷文件 / 原始字节 | 3,260 个 / 88,154,452 B（84.07 MiB） |
| 相对原始字节节省 | 64,045,808 B（72.65%）；归档/原始 = 0.2735 |
| payload 清单摘要 | `dd62ba67246a9ae8371933d4738d8ddf2142f1bd6f5facbf65dca4964e0d98ec` |
| 引擎指纹（sha16 / ABI） | `6745e2a8e246ec21` / `arm64-v8a` |
| 版本（engineVersion / dshVersion / Node） | `0.3.0-rc.4` / `0.3.0-rc.4` / `v24.22.3` |

## 归档布局（字节）

| 部分 | 字节 | 说明 |
| --- | ---: | --- |
| local records | 23,788,701 | 每条 = 30 B local header + 路径名 + 压缩数据 |
| central directory | 319,921 | 每条 = 46 B 固定头 + 路径名 |
| EOCD | 22 | 固定 22 B |
| 合计 engine.zip | 24,108,644 | deflate 3228 条 / store 32 条 |

## 切片

| 切片 | 文件 | 原始字节 | 压缩数据流字节 | 写入 archive 的 record 字节 |
| --- | ---: | ---: | ---: | ---: |
| 前端 dist 增量 | 14 | 857,748 | 498,990 | 500,419 |
| 其余引擎载荷 | 3,246 | 87,296,704 | 23,021,950 | 23,288,282 |

- `compressedBytes` = 纯压缩数据流；`recordBytes` = local header + 路径名 + 压缩数据（含 header 开销，所以切片 record 之和 = local records）。
- 前端 dist 增量指注入到锚点包 `dist/**` 的发布载荷；stub `package.json` 与引擎其余文件归入“其余引擎载荷”。

## 按 npm 包聚合（按写入 archive 的 record 字节降序）

| # | 包 | 文件 | 原始字节 | 压缩数据流字节 | record 字节 |
| ---: | --- | ---: | ---: | ---: | ---: |
| 1 | `@deepseek-ai/dsh-client-ui-sidebar-documentpreview` | 9 | 14,319,184 | 4,908,657 | 4,909,657 |
| 2 | `@deepseek-ai/dsh-client-ui-primitives` | 64 | 4,953,006 | 842,647 | 849,005 |
| 3 | `@deepseek-ai/dsh-experimental-client-ui-forge` | 7 | 3,219,938 | 545,442 | 546,168 |
| 4 | `@deepseek-ai/dsh-web-frontend` | 15 | 857,928 | 499,117 | 500,631 |
| 5 | `web-streams-polyfill` | 18 | 2,736,640 | 452,581 | 454,074 |
| 6 | `fontkit` | 6 | 2,239,635 | 449,967 | 450,361 |
| 7 | `@modelcontextprotocol/client` | 23 | 1,820,814 | 432,442 | 434,568 |
| 8 | `@modelcontextprotocol/server` | 25 | 1,766,276 | 413,417 | 415,729 |
| 9 | `@google/genai` | 5 | 2,587,773 | 349,079 | 349,420 |
| 10 | `@deepseek-ai/dsh-cordis-host-runner` | 6 | 1,543,963 | 300,262 | 300,826 |
| 11 | `@deepseek-ai/dsh-experimental-liveshare` | 9 | 1,268,724 | 284,641 | 285,536 |
| 12 | `@deepseek-ai/dsh-client-ui-conversation` | 5 | 850,576 | 242,450 | 242,923 |
| 13 | `openai` | 69 | 1,055,119 | 227,155 | 231,856 |
| 14 | `@deepseek-ai/dsh-ptc-runtime-node` | 7 | 755,274 | 198,810 | 199,453 |
| 15 | `@deepseek-ai/dsh-session-persistence-jsonl` | 5 | 766,346 | 194,408 | 194,897 |
| 16 | `@deepseek-ai/dsh-cua` | 17 | 737,787 | 191,500 | 192,855 |
| 17 | `@deepseek-ai/dsh-client-ui-schedule` | 5 | 681,890 | 178,123 | 178,576 |
| 18 | `@deepseek-ai/dsh-experimental-inspector` | 10 | 638,270 | 164,201 | 165,180 |
| 19 | `@deepseek-ai/dsh-client-ui-chat` | 5 | 621,394 | 160,206 | 160,639 |
| 20 | `@deepseek-ai/dsh-client-ui-plugin-manager` | 7 | 598,313 | 154,941 | 155,639 |
| … | 其余 605 个包合计 | 2,943 | 44,135,602 | 12,330,894 | 12,570,708 |

完整聚合见同目录 `engine-size-report.json`（共 625 个包）；归档摘要与校验见 `engine-manifest.json` 与 `engine.sha256`。
