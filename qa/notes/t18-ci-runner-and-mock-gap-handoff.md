# QA-T18 交接：CI runner 注册尝试 + mock 全量词面评审（test-architect）

- 任务：t21 [qa-t21]，attempt f4a7363e-f1db-4695-97d7-fc01209aa6d4
- 日期：2026-12-30 23:17（用户睡眠窗口，D-QA-11 满负荷授权）
- 交付：① CI runner 注册尝试结论（blocked + 用户醒后步骤）② mock-gap-report.md（全量词面评审，已落盘本目录）

## 一、CI runner 注册尝试 → BLOCKED

### 1. 现状证据

| 检查项 | 结果 |
|---|---|
| git remote | origin = https://github.com/lynch-liu/DSHA.git（fetch+push）；另有 gitcode 远端 https://gitcode.com/lynch_liu/DSH.git |
| GitHub token | GH_TOKEN / GITHUB_TOKEN 环境变量（Process/User/Machine 级）均**空**；gh CLI 未安装；无 actions-runner 目录 |
| 凭据文件 | ~/.git-credentials 存在 github.com 与 gitcode.com 条目（credential.helper=store；条目掩码，token 本身不可见；gitcode 有专门 provider 配置，github.com 走通用条目） |
| 网络可达性 | `git ls-remote origin HEAD` → `RPC failed; curl 28 Connection timed out after 300043 ms`——**github.com 网络不可达**（300s 超时） |
| CI 约定 | repo/.github/workflows/ci.yml：runs-on [self-hosted, windows, adb]（runner 须打齐三标签）；emulator/real job 默认 skip，仅 workflow_dispatch 且 vars.QA_DEVICE_JOBS=='true' 时跑，serial 取 QA_EMULATOR_SERIAL / QA_REAL_SERIAL |

### 2. blocked 判定（无 token + 无 gh + 网络不可达，三重阻断，均非本任务可自愈）

### 3. 用户醒后步骤清单（按顺序）

1. **提供 PAT**：GitHub → Settings → Developer settings → Personal access tokens（classic，scope: repo）或 fine-grained（仓库 lynch-liu/DSHA，Actions: read/write + Administration: read/write）；写入环境变量 `GH_TOKEN`（或 GITHUB_TOKEN）。
2. **网络放行**：确认本机可出 github.com（git ls-remote origin HEAD 应秒回；当前 300s 超时疑似代理/防火墙拦截——用户醒后先 `git ls-remote origin HEAD` 验证）。
3. **安装 runner**（Windows，PowerShell）：
   - 下载 actions-runner-win-x64 zip（GitHub 官方 releases 页），解压到固定目录（如 `C:\actions-runner`）
   - `./config.cmd --url https://github.com/lynch-liu/DSHA --token <PAT> --labels self-hosted,windows,adb`
   - `./run.cmd`（前台）或 `./svc.cmd install` + `./svc.cmd start`（后台服务，推荐）
4. **仓库级配置**（在仓库 Settings）：Actions → Variables 添加 `QA_DEVICE_JOBS=true`、`QA_EMULATOR_SERIAL=<emulator serial>`、`QA_REAL_SERIAL=<真机 serial>`（serial 用 `adb devices` 取）。
5. **验收**：workflow_dispatch 手动触发 emulator job → gate 全绿 + emulator job 通过；real job 待真机接入后同款验证。
6. **回滚安全**：runner token 泄露时到 Settings → Actions → Runners 移除重注册。

### 4. 备注

- gitcode 远端凭据存在且可用，但 actions runner 是 GitHub 侧设施，gitcode 凭据不适用于 runner 注册。
- ci.yml 当前结构已按 D-QA-10 注释固化（gate=audit-matrix+example-001 mock+onb-assets-001 host-engine），runner 注册成功后无需改 ci.yml。

## 二、mock 全量词面评审（详见 mock-gap-report.md）

摘要：48 个 spec 文件（47 真实 + example-001 样例；KANBAN §3 记 45 条，差异报队长核对矩阵登记口径）。

- **A mock 可跑（1）**：example-001（mock 设计样例，全断言可满足）
- **B 部分可跑（12）**：ui-settings/ui-web/entry-web/entry-native/automgt/diagdoctor/shk-card/shk-guide/shkinstall/permautostart/permcopy/perm-zone/permdeep/permdev——sections/webview 键重合，但包名全红（mock com.dsh.app vs 用例 com.dsh.shell）+ 设备专属键无 mock 来源
- **C 必须 emulator（14）**：eng-plugins/capbg/capaccess/capcard/capvia/capworkdir/compatscan/compatalias/diaglog/diagmgmt/autoalarm/autonotify/autonative/upgadv
- **D 必须 real（6）**：onb-first/autoagent/autocharge/shkadb/upgcheck/upgcompat
- **E host-engine（7）**：onb-assets/upgsign/upgindep 已实跑；upgroll/upgjournal/upgcache 主机侧词面缺口；compatguard surface 标注（engine vs WebView 请求面）建议队长核对
- **F host JVM/桥域（4）**：autotrig/autosteps/capbridge/captools

词面差异 W-1..W-5：包名命名空间/host 状态覆盖/action 词面缺口（~20 个 action 词面 mock 不识别）/断言键词面/example-001 与真实用例 expect 键重合度仅 3 键。

CI gate ② 口径建议：现状（仅 example-001）正确且避免设备键误红；建议分「mock 可跑集」+「词面修补后 mock 可绿集」（B 类，修补 W-1/W-2 后纳入）；E/F 类属 gate ③ 扩展方向。

## 三、遗留事项（报队长）

1. KANBAN §3「45 条用例」vs 文件口径 47 条真实用例——核对矩阵登记口径（矩阵 JSON 不动，队长域）。
2. compatguard-001 surface=engine 但词面为 WebView 请求面（host-engine 不可跑）——spec 侧口径核对（R9 不动矩阵）。
3. runner 注册待用户 PAT + 网络放行（步骤清单见 §一.3）。
