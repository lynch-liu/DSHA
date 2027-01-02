# T35 — permission-presets 组合层根治：Android 替代组合方案

状态：方案落仓 + JS 侧原型完成（host 5/5 通过）+ 设备冒烟待跑（5556）。
上游问题卡：t32（`android/evidence/t32/payload-missing.md`）把 permission-presets
判为结构性 pending，三重根因。本卡复核结论：**其中一条根因的机制判断是错的**，
组合层其实可以根治。

## 1. t32 三重根因复核

| # | t32 结论 | 复核结果 |
|---|---|---|
| 1 | 组合树无 ShellExecutor 行 | **属实但可修**（见 §2） |
| 2 | 设备 `/system/bin` 无 bash | **属实**：只有 toybox `sh`；方言保持 `bash`（调用契约），可执行体换 `sh` |
| 3 | 激活校验要求带沙箱 executor，Android 无 Landlock/bwrap | **属实且不可绕过**：`ctx.shell.sandboxMode === undefined` 即抛错（payload `dsh-permission-presets/lib/index.js` 构造函数） |

t32 的机制结论（"组合树加不了 shell 行"）**不成立**：`vendor/include/lib/index.js:246-314`
的 insert patch 在**无 id 且无 target** 时走 `data.push(...clone)`（`lib/index.js:148`），
即向组合树**追加新的顶层插件行**。t32 只用带 id 的 insert（要求 target 已存在），
所以误判为不可加。t33 挂 `android-device` 行已走同一通路并在真机验证过。

## 2. 方案（已实现）

### 2.1 executor：`@dsh-android/android-shell`

`repo/js/packages/android-shell/`（新包，build.ps1 拷进 payload
`node_modules/@dsh-android/android-shell`）：

- `AndroidShellExecutor extends LocalBashExecutor`（复用 deadline/超时分类/输出上限/
  spill/终止升级，不重写）；
- `program = { dialect: 'bash', executable: '/system/bin/sh' }`——argv 恒为
  `[sh, -c, command]`；
- `sandboxMode = 'danger-full-access'`——**诚实声明**：Android 没有内核级沙箱
  runner，这就是"不限制"的真实模式值。

### 2.2 preset：`android-app-sandbox`

profile 补丁层（`files/dsh-home/profiles/dsh-mobile/cordis.patch.yml`）用
**id-addressed insert** 合并进 dsh-base 既有的 `permission` 行
（`dsh-base/cordis.patch.yml:284`，applyJournal 对已存在 id 走
`applyChanges(flat.options, record.changes)` 合并语义），向 preset 表追加：

- `sandbox: danger-full-access` + `approval: ask` → 组合名 `android-app-sandbox`。

整表四档重写（read-only / workspace-write / danger-full-access /
android-app-sandbox），merge 语义无论深合还是整替都不会丢既有 preset。不动
payload、不新增补丁文件——桌面组合（不经 dsh-mobile profile）不受影响。

这**不是**贴标签：激活校验匹配的是"组合后的 (sandboxMode, approval)"，命中即派生
preset `custom`（与既有 `danger-full-access(never)` 并存，互不覆盖）。真正的边界 =
**应用沙箱（进程/SELinux）+ 每条命令审批弹窗**，审批策略由 approval=ask 表达。

### 2.3 激活路径（端到端，无校验改动）

```
cordis.patch.yml: id-less insert → id: android-shell, name: '@dsh-android/android-shell'
  → Loader 挂行 → AndroidShellExecutor 挂 ctx.shell（sandboxMode='danger-full-access'）
  → permission-presets 激活校验通过（不再 pending）
  → 派生 preset 'custom'（android-app-sandbox 命中）
  → write/sensitive/dangerous 命令审批 ask
```

**明确不改激活校验**（不把 preset 匹配改成跳过）：那会把"配置错"藏起来；正确做法是
把真实姿态表达成 preset。

### 2.4 被否方案（记录理由）

- **声明 `workspace-write` 去撞既有 preset**：谎称内核强制——Android 上没有任何东西
  强制 workspace-write，校验会基于假声明通过。
- **改 activation check 跳过 preset 匹配**：隐藏错配而非表达真实姿态；且动
  permission-presets 共享语义，波及桌面组合。
- **自写 bash 方言 shim**：方言契约是 bash 形状，工具链命令（git/npm 脚本）按
  bash 语法书写；换可执行体后**命令必须 ash 安全**（见 §3），不需要也不应该做
  语法翻译层。

## 3. 方言约束（ash 安全命令清单）

`sh -c` 是 toybox ash：数组 `arr=(a b)`、`[[ ]]`、`PROMPT_COMMAND`、进程替换
`<(cmd)` **不支持**；`$VAR`、`${VAR:-d}`、test `[ ]`、管道/重定向、`for/while`
全支持。组合树里 bash-local 行的既有命令（tool-bash 那条链已禁用）不受影响；
新走 shell 的命令（未来 M1 的 shell 工具）必须按 ash 安全书写并过 host 单测。

## 4. 验证

- host：`node --test repo/js/packages/android-shell/tests/android-shell.spec.mjs`
  → **5/5 通过**（program 默认+覆盖、sandboxMode 姿态、resolve 默认与上限、
  argv=`[sh,-c,cmd]` 经 fake ctx.subprocess、result() 分类）。
  环境注记：本机 PATH 无 node，用 DSH runtime
  `C:\Users\ishan\AppData\Local\Programs\DSH NEXT\resources\runtime\x64\primary-runtime\dependencies\node\bin\node.exe`。
- 组合补丁 YAML：用 payload 的 `yaml` 包 parseDocument 校验
  `files/dsh-home/profiles/dsh-mobile/cordis.patch.yml` → 3 entries
  （android-device / android-shell insert + permission id-addressed config），
  零解析错误。
- 出包：`repo/android/build.ps1 -CompletePayload` → BUILD OK（shell.apk，
  payload 3276 文件含 `node_modules/@dsh-android/android-shell`）。
- 设备冒烟（真机 d25353bb；本会话 5556 未运行，5554 共用未触碰）：
  **激活根治生效**——修前 t32-boot.log:5 `permission (…): pending (waiting for
  service: shell)`；修后 engine.log.txt 的 "5 entries did not activate" 清单
  （otel / session-telemetry-otel / spill-local / desktop-product-telemetry /
  product-analytics）**不含 permission**，引擎正常启动
  `dsh web: http://127.0.0.1:8788`。证据与附带发现见
  `android/evidence/t35/README.md`。
- 未验：真实 Loader 组合（引擎按 cordis.yml 挂行后 permission-presets 真的激活）、
  审批 ask 的真实弹窗链路——host double 不覆盖，需设备冒烟或 M1 真机。

## 5. 边界

- 不动 Kotlin 壳层；壳层接线（谁挂这行、审批 UI 走哪）另立卡。
- 不引入新依赖（schemastery/dsh-bash-local 均已在 payload）。
- 不 commit。
