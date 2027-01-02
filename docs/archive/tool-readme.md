# tools/dsh-upgrade-ledger.mjs

把"上游 dsh 又发 rc 了"从一次赌局变成一条 CI 门禁。对应 PRD §4.4 / 开发计划 §3.2 第 6 步、`.github/workflows/engine-ledger.yml`。

它做三件事，全部**只做判定、不改代码**：

| 检查 | 内容 | 失败含义 |
|---|---|---|
| 补丁可应用性 | 从 npm 取候选版本下每个补丁的目标包（含 scoped、`@snnh/*`、`sharp`、addon 等独立版本线），**按文件序号串行** dry-run + 应用，统计 `FAILED / offset / fuzz / 缺目标文件` | `BROKEN` = 需要重锚；`known-broken` = 台账里已登记（`--allow-known` 才放行）；`retired` = 本项目主动弃用，不计失败 |
| 上游指南判定 | 从 `@deepseek-ai/dsh` 包内的 `docs/upgrade-guide/README.md` 解析全部条目，取 `(base, candidate]` 区间，逐条要求 `js/ledger/dsh-ledger.config.json → guides` 里有 `disposition + note` | 无判定 → FAIL；`not-applicable` 却不写原因 → 记为 `vague` 同样 FAIL |
| 供应链核对 | tarball 的 `sha512` integrity 必须与 registry 一致，否则取样直接抛错 | 取样被篡改 / 镜像不一致 |

## 用法

```bash
# 常规：看候选版本能不能上
node tools/dsh-upgrade-ledger.mjs --candidate 0.3.0-rc.4 --base 0.2.2-rc.5 --write-report

# 第一次面对一大堆新指南：先生成台账骨架，再逐条判定
node tools/dsh-upgrade-ledger.mjs --candidate 0.3.0-rc.4 --scaffold js/ledger/guides-scaffold.json

# 离线（CI 里用过 cache 之后本地复跑，不联网）
node tools/dsh-upgrade-ledger.mjs --candidate 0.3.0-rc.4 --offline
```

退出码：`0` 通过 / `1` 门禁不通过 / `2` 工具自身错误（缺配置、缺 `patch` 等）。产物：`out/engine-upgrade-report.{md,json}`。

## 为什么"取样"而不是全量 `npm ci`

全量装整棵引擎树要几分钟且吃磁盘，而门禁要回答的只是"这两个文件的上下文还在不在"。取样只拉补丁真正改到的包（十几个），一次跑完约 40 秒。两者判定一致的前提：**只取一个版本、按序打同一批补丁**；因此 `pin` 里必须为版本线不跟 dsh 的包写精确版本，缺版本时工具会直接报错而不是悄悄回退到 latest（回退=假通过）。

## 三个真实踩过的坑（都已在实现里处理）

1. **补丁头有两种路径写法**：`--- a/@scope/pkg/...` 与 `--- a/node_modules/@scope/pkg/...`。必须在 `stage/node_modules` 下执行，并先把 `node_modules/` 前缀归一化掉，否则整批 `can't find file`（假全红）。
2. **串行应用不能只在 dry-run 失败时执行**：上游补丁彼此叠加（如 `14 → 16 → 17 → 18` 同改 `@snnh/dsh-llm-service-lite/lib/index.js`），跳过成功补丁会让后面的补丁全成假失败。
3. **vendored 副本 ≠ 同号 npm 包**：`@snnh/dsh-llm-service-lite@0.2.1` 在仓库里的 vendored `lib/index.js` 与 registry 上同号 tarball 已经**字节不同**（同号包被重发）。必须用仓库里那份打补丁（`config.vendored`），否则报出一串假失败。

## 0.3.0-rc.4 上的当前结论（本次实测）

```
补丁：13 可用 · 1 小漂移 · 4 待重锚（04 / 05 / 13 / 19）· 5 弃用（07 + SDK 的 10/11/21/25）
指南：区间 83 条 → 已判定 23 条 · 待判定 60 条 → 门禁 FAIL（正确行为：台账没填完就不许发）
硬约束：dsh 0.3 要求 Node ≥ 24.22.3 → libnode 必须自建产物线（T001）
```

待重锚的四个补丁的失败原因都是**上下文漂移**：`dsh-bash-local` 的 `execute(spec)` 上方增行、`dsh-attachment-local` 的 `node:fs/promises` import 增加 `stat`、`dsh-tools` 的行号位移 —— 不是 API 删除。**在台账填完之前，stable 引擎通道不应发布**；beta 通道可用 `--allow-known` 演练。
