# T-M41-5 交接笔记 · framework-engineer · 2027-01-01

任务：驱动补全（exec_via_linker64 / env_transparent_exec / logcat 无匹配键）+ 真机验证（ONB-EXEC-001 / ANDROID-ENV-001）。

## 1. 驱动改动（只增不改既有分支）

### emulator.mjs（真实/模拟器车道共用基座）
- `adb()` 助手返回 `{code, out, err}`——新增代码统一用 `.out/.err`（初版误读 `.stdout/.stderr` 致证据全空，已修）。
- `runAsSh()` 改脚本文件法：本地临时 .sh → `adb push` → `run-as cp files/` → `run-as sh files/` → 删本地脚本。（adb shell 内 `&&`/引号会被 run-as 拆毁；adb push - 不支持。）
- `execViaLinker64Action`（①）：push 二进制 → run-as 部署（cp + chmod 755）→ 脚本 `EXECWALL_OUT=... /system/bin/linker64 /data/user/0/com.dsh.shell/<rel> <args>` + `echo RC=$? > files/testbin.rc` → 采集 exit code + argv 行（testbin append 写，取最后一条 'ran argv'）。
- `envTransparentExecAction`（②）：二进制部署到 `files/dsh-home/bin/testbin`；runner 脚本 push 到 /data/local/tmp；经 `<libbili_node.so> -r <engineBin>/bin/android-env.cjs /data/local/tmp/qa-env-runner.js` 运行（dsh wrapper import android-env.cjs → 透明层随 preload 生效；-r 使 runner 以 node 语义加载 dsh 为主模块）；脚本内 `process.env.EXECWALL_OUT=argvRel` 后 `spawnSync("testbin", args)`（裸名 → PATH 透明层解析）；结果 JSON 落 `files/dsh-home/bin/testbin.result.json`。
- `engineBinDir()`：marker `files/engine-current` 解析 sha；**pm clear 后 marker 竞态缺失时回退** `ls -d files/engine-*/bin/dsh` 取首个（真机实证竞态）。
- `runnerNodePath()`：`pm path` 口径定位 `/data/app/~~hash==/<pkg>-hash==/lib/<abi>/libbili_node.so`（glob `/data/app/*/lib/` 匹配不到该目录名）；已 strip `package:` 前缀（初版 bug）。
- `logcatSnapshot()`：近 300 行快照；`logcat_no_eacces` / `logcat_no_permission_denied` 在基座 evaluateAssert 按 **grep 无匹配语义**（命中=0 才通过；与 logcat_contains 相反）。

### real.mjs（L5 专项）
- `evalL5`：`exit_code` 双来源（l5Exec/l5Transparent）；`args_passthrough`：argc===args.length+1 && argv0 含 testbin && argv0 无 linker64；`caller_unmodified`：l5Transparent.caller_unmodified。
- `applyAction`：execwall 动作结果落 real state（基座写基座 state，分层读）。
- `pmClearThenLaunch` / `engine_listening`：OnePlus 7T Pro API37 logcat 无 'dsh web listening' 行——加 watchdog 行 `engine alive :(\d+)` fallback（端口 38349），entryUrl=http://127.0.0.1:<port>。

### mock.mjs（CI gate ② 可绿集）
- execwall 五键 mock 状态推值（exit_code=42、args_passthrough/caller_unmodified=true、logcat 无匹配=true）。

## 2. 真机验证（d25353bb，API37/arm64，pm clear 已授权 QA_ALLOW_PM_CLEAR=1）

- ONB-EXEC-001：**PASS 6/6**（s1 pm clear 冷启 → s2 listening → s3 linker64 直跑 → s4 exit_code=42 + argc=2 argv0=/data/user/0/com.dsh.shell/files/testbin → s5 logcat EACCES/Permission denied 命中=0 → s6 截图）。
- ANDROID-ENV-001：**PASS 5/5**（s1 listening → s2 child_process 透明运行 → s3 exit_code=42（来源=透明层执行）→ s4 caller_unmodified=true（argv0=二进制本身、argc 匹配）→ s5 logcat 两键命中=0）。最终轮 `20261231-183824-ghqxdd` exit 0。
- mock 回归：onb-exec-001 mock exit 0（real-only 用例全 SKIP，R12 口径）；android-env-001 mock 5/5 exit 0。

## 3. 关键坑（真机实证，供后续任务复用）
- linker64 要求 program 绝对路径（相对报 "error: expected absolute path"）。
- EXECWALL_OUT 必须与命令同行赋值（单独一行不导出）。
- run-as cp 保留源权限，需显式 chmod 755。
- pm path 输出带 `package:` 前缀；APK lib 目录名带 `==` 与 hash，glob 匹配不到。
- OnePlus 7T Pro API37 无 'dsh web listening' logcat 行，watchdog 'engine alive :<port>' 是 listening 证据替代口径。
- 透明层真机调试链（均为驱动侧归因，非产品缺陷）：① spec s2 未传 args → driver 默认注入 `['--execwall-probe']`（testbin 无参 exit=1 且不写 argv）；② `DSH_HOME` 必须传**绝对路径**——相对路径使 `resolveOnPath` 产出相对目标，linker64 按 CWD 解析落空（exit=1、argv 文件缺失），真机实证；③ 部署版 android-env.cjs 与 repo 源逐行一致（UTF-16 拉回解码比对），透明层已在装机 APK 内。

## 4. 产物
- reports/：各轮 result.json + report.html（最终轮以 run 目录时间戳为准）。
- 证据：testbin.execwall-argv（argv0/argc）、testbin.rc（RC=）、testbin.result.json（透明层 exit code）。
