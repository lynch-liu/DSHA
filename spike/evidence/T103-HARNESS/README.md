# T103-HARNESS · CI lint 配置 + T103′ 引擎 HTTP 硬断言骨架（t62）

日期：2026-12-24 · 执行：native2（队内 t62，attempt 2a70eae7）· 分支 main

## 1. 目的

承接 `engine/dist-payload-plan.md` §7「探针补强（对 T305/T103 的硬要求）」的两条交付：

1. **CI lint 落仓且被 runner 实际执行**：仓库脚本（`*.sh` / `*.py` / `*.mjs` / workflows yml）入库前有机器门禁，
   且「本机绿 ⇒ CI 绿」由同一份 runner 命令保证（不是两份口径）。
2. **T103′ 硬断言骨架**：dist 挂载证明必须是**对真实引擎的 HTTP 断言**（token 鉴权链 + index 内容标记 +
   `./assets/…` 资源引用），**不得用静态文件服务器冒烟冒充**——静态服务器给不出「303 + set-cookie」这条链，
   所以鉴权链断言本身就是「引擎挂载而非静态服务器」的判别器。骨架带正负例夹具，负例证明断言非空转。

## 2. 环境

| 项 | 值 |
|---|---|
| 主机 | Windows 11 · Git Bash `GNU bash, version 5.3.20(1)-release (x86_64-pc-cygwin)`（`C:\Program Files\Git\bin\bash.exe`） |
| Python | `C:\Users\ishan\AppData\Local\Programs\Python\Python312\python.exe`（3.12；本机 PyYAML 6.0.5 为本卡临时补装，CI runner 自带） |
| node | **本机无 node.exe** → CI lint 的 `node --check` 在本机记 SKIP（37 项），在 ubuntu runner 全开；不冒充通过 |
| 设备 | emulator-5554（x86_64 google_apis + ndk_translation，root）· 引擎树 `/data/local/tmp/s2engine/engine`（**真 dist，非 R4 夹具**） |
| 引擎启动 | `cd /data/local/tmp/s2engine/engine && DSH_HOME=/data/local/tmp/s2home ./node-runner.sh --expose-internals bin/dsh.mjs --profile dsh-mobile --no-open --host 127.0.0.1 --port 0`（前台 adb shell 持住；两次独立实例：43429 与 34573） |
| 踩坑 | ① `adb shell "cmd &"` 后台化进程随 shell 退出被杀 → 改前台持住；② DSH_HOME 属主是 root（t10 以 root 跑过）→ `adb root` + chown 后 shell 用户可读；③ WindowsApps 的 `python` 是 stub（静默 exit 1）→ runner 显式解析可用解释器 |

## 3. 命令

```bash
# CI lint（本机与 runner 同一份命令）
bash engine/tools/ci-lint.sh                 # 全量 lint
bash engine/tools/ci-lint.sh --demo-fail     # 负例自检（坏 shell/python/yaml 必须被逮 + 好件对照不得误红）

# CI 配置（runner 实际执行）
#   .github/workflows/ci-lint.yml：on push/pull_request/workflow_dispatch，
#   lint job 跑同一 runner；负例自检 job if:always() 跟跑。

# T103′ 硬断言（对真实引擎；token 取引擎启动行）
python engine/tools/t103-assert.py --base-url http://127.0.0.1:18080 --token <tok> --mode positive
python engine/tools/t103-assert.py --base-url http://127.0.0.1:18080 --token <tok> --mode negative
#   前置：adb -s emulator-5554 forward tcp:18080 tcp:<engine-port>
```

## 4. 原始输出

- `raw/ci-lint-run.txt`：全量 lint —— `lint summary: pass=25 fail=0 skip=37`（skip 全为本机无 node 的 `node --check`），exit 0。
- `raw/ci-lint-demo-fail.txt`：负例自检 —— bash -n / ast.parse / yaml.safe_load 三条各逮一个坏件 + 好件对照通过，`ALL OK`。
- `raw/positive-result.json`：**对真实引擎正例全过**（实例 34573）：
  - `auth-chain: GET /?token -> 303 + set-cookie` ok（status=303 location='./' cookie=yes）
  - `auth-chain: GET ./ (cookie) -> 200` ok
  - `index contains '<div id="root">'` ok（body_len=44025）
  - `index contains '<base href="./">'` ok
  - `index references >= 1 ./assets/ URL` ok（found=2：`./assets/index-C_bn-9UN.js`、`./assets/index-kOaPdgKf.css`）
  - `GET ./assets/index-C_bn-9UN.js -> 200 non-empty` ok（bytes=459464）
  - `GET ./assets/index-kOaPdgKf.css -> 200 non-empty` ok（bytes=4119）
  - `passed: true`，exit 0（第一次实例 43429 同口径，修复 urljoin/redirect 两 bug 后复跑）
- `raw/negative-result.json`：负例全「按预期红」：
  - `NEG no-token GET / must NOT be 200` ok（status=401）
  - `NEG missing ./assets/ URL must be 404` ok（status=404）
  - `NEG wrong-marker expectation must go red` ok（red=2/6，fixture 依赖断言 2/2 全红）
  - `NEG direct GET / (no token) must not satisfy 303-chain` ok（status=401）
  - `passed: true`，exit 0
- `raw/engine-url.txt`：引擎实例与 token 记录。
- 现场红/绿演示（未入库，命令留档）：临时破坏 tracked `scripts/node-runner.sh` → `fail=1` exit 1；恢复后 diff 空、exit 0。

## 5. 判定

- **CI lint：PASS**。runner 落仓（`.github/workflows/ci-lint.yml`），与本机同一命令；入库面 25 项检查全绿，
  负例自检证明每条检查真的会红（无 node 的 SKIP 已在 README/runner 头注写明，CI runner 上不 SKIP）。
- **T103′ 硬断言：PASS（对真实引擎双模式）**。正例＝dist-payload-plan §7 探针补强 1+2 的可执行断言；
  负例＝四条「该红必须红」，证明骨架不是空转（喂错误期望集内容断言逐条红、无 token 401、缺资源 404）。
  鉴权链断言（303+set-cookie）使本骨架天然排除静态文件服务器冒充——静态服务器无 token 门、无 303。
- **文档同步：完成**。`engine/dist-payload-plan.md` §7 探针补强新增第 4 条，指向 `engine/tools/t103-assert.py`
  与本证据目录，声明「骨架不含静态文件服务器替身」。
- **未冒充项**：本卡没有也不声称「引擎在 APK/发布链路上已挂载」——只交付**可重放断言骨架 + 对其真实引擎实例的实测**；
  挂载进 APK 安装/探针流程仍属 T103/T305 实现面。

## 6. 遗留

1. `node --check` 本机 SKIP（37 项）——CI runner 开全；本机要全绿需装 node（提请队长环境口径，非本卡阻塞）。
2. PyYAML 本机为临时补装（`pip install pyyaml`）——runner 自带；runner 上 yaml 检查全开。
3. 骨架对**单实例**引擎实测两次（43429/34573）；多实例并发、引擎重启后 token 轮换未测——T305 集成时补。
4. `t103-assert.py` 负例 c) 依赖正例断言函数复用（错误期望集注入）；若未来正例断言重构，负例口径需同步（fixtures 已外置）。
5. CI workflow 未在真实 GitHub runner 上跑过（本机无 gh/auth）——yml 结构经 yaml.safe_load + 与既有 workflow 同款语法；
   首次 push 后需以 runner 实跑结果为准（提请队长/用户知悉）。
