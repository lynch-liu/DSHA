# T76-HOSTRUN · execHosts 组合层补 host-runner 行——主机 run 验证（5 家族 ACTIVE）

- 日期：2026-12-25 · 执行：pack2 · 任务：t7（t76）
- 判定：**PASS** —— dsh-mobile profile 组合层补 exec-host insert 行后，主机 run 探针口径下
  execHosts 5 家族（tool-fs / tool-fs-search / skill-filesystem / agent-instructions /
  LocalFileReferenceService）纤维全部 ACTIVE，MISSING=[execHosts] 归零。

## 1. 背景（t71 follow-up，39c7989）

- t71 真机探针终态 {"ACTIVE":345,"PENDING":19}：17 条纤维 PENDING MISSING=[execHosts]，
  属 profile 组合问题而非 Android——同一 dsh-mobile profile 主机 run 同样挂 17 条。
- api-catalog 已在 dsh-cordis-host-runner lib/api-catalog.js:3241，但组合树无 host-runner 行：
  dsh-base / dsh-web-app / dsh-mobile 的 cordis.patch.yml 均无 exec-host insert。

## 2. 组合层改动（落仓）

files/dsh-home/profiles/dsh-mobile/cordis.patch.yml 按 t33/t35 先例补无 id 的 insert 只补
provider 一行（ExecHostRegistry Config 全默认）：

```yaml
- insert:
  - id: exec-host
    name: '@deepseek-ai/dsh-exec-host'
```

- 未注册任何 host 时无连接、无守护进程；本地文件路径（exec.host 省略 → localFiles(ctx.fs)）
  不触碰 registry——17 条工具的本地行为不变，只是 PENDING→ACTIVE。
- exec-host-ssh-config / exec-host-policy / client-ui-exec-host 行不引入（experimental 组合面，
  移动端不需要且扩大入口面）。
- 组合结果复核：--dump-config 组合树含 exec-host 行（raw/t76-dump-config-composed.yml:1406）。

## 3. 主机 run 验证（t72-probe 同款探针口径）

口径同 t71 §9.2：cwd=repo/android/build/payload-staging，
`node bin/dsh.mjs --profile dsh-mobile --host 127.0.0.1 --port 0 --no-open`，
DSH_HOME=payload files/dsh-home（t71 探针注入：probe-t71 插件 + 入口替身），
engine-probe.log 按 DUMP_AT=[2s,8s,20s,45s] 落全纤维态。

**结果（raw/t76-host-engine-probe.log）**：

| 家族 | 修复前 | 修复后（t+2s / t+8s dump） |
|---|---|---|
| tool-fs | PENDING MISSING=[execHosts] | **ACTIVE** ×11（#309-312, #340-347） |
| tool-fs-search | PENDING MISSING=[execHosts] | **ACTIVE** ×9（#285-287, #298-303） |
| skill-filesystem | PENDING MISSING=[execHosts] | **ACTIVE** ×6（#313-315, #348-350） |
| agent-instructions | PENDING MISSING=[execHosts] | **ACTIVE**（#279-281 等） |
| LocalFileReferenceService | PENDING MISSING=[execHosts] | **ACTIVE**（#187, #236） |

- 全纤维终态：states={"ACTIVE":370,"PENDING":2,"FAILED":1}（t+8s）。
- MISSING=[execHosts] 全日志 0 行（修复前 17 条纤维均带该 MISSING）。
- 剩余 2 PENDING / 1 FAILED 与 execHosts 无关（host-only 依赖缺口，同 t71 §9.2 口径）。

## 4. 证据清单（raw/）

- t76-host-engine-probe.log — 探针全纤维态（5 家族 ACTIVE + MISSING 归零）
- t76-host-boot-err.txt — 入口/探针 boot 头（ARGV、probe installed、android-device 无 DSH_BRIDGE_FD 提示属主机预期）
- t76-host-boot-out.txt — 引擎 stdout（entryUrl 通道）
- t76-dump-config-composed.yml — --dump-config 组合树（exec-host 行 :1406）
- dsh-mobile-cordis.patch.yml — 落仓补丁全文（exec-host insert + 判据注释）

## 5. 复现命令

```powershell
# 1) 探针注入（复刻 build.ps1 载荷口径 + 装 probe-t71 + home 层补丁 + 入口替身）
powershell -NoProfile -ExecutionPolicy Bypass -File repo\spike\tools\t71-probe\inject-probe.ps1
# 2) 主机 run（探针自动落 engine-probe.log）
$env:DSH_HOME = "repo\android\build\payload-staging\files\dsh-home"
node bin\dsh.mjs --profile dsh-mobile --host 127.0.0.1 --port 0 --no-open   # cwd=payload-staging
# 3) 判定：grep 'MISSING=\[execHosts\]' engine-probe.log → 0 行；5 家族 fiber ACTIVE
# 4) 还原载荷树
powershell -NoProfile -ExecutionPolicy Bypass -File repo\spike\tools\t71-probe\inject-probe.ps1 -Revert
```

## 6. 探针工具链（spike/tools/t76/verify/）

- boot.cjs — t71 口径 boot 轮询器（spawn dsh.mjs，轮询 engine-probe.log 出现 states= 即收，120s 兜底）
- boot-a.ps1 — 同口径 PowerShell 启动器（scratch-A/B 前期探针用）
- scratch-A/B/ — 前期探针工作目录（scratch-A=修复前 patch，scratch-B=修复后 patch；探针未达 states= 收口，故以本目录 D 轮为准）
