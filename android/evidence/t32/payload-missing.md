# t32 ④：载荷闭包上限与缺失件登记（如实标注，不扩大闭包）

口径：repo/android/build/payload-staging（16,598 文件 / 292.6MB），闭包来源 =
T102 engine-base.zip 解包 + r4-runner dist engine/node_modules + t10 closure-extra
补缺。以下缺失件在**任何**参考源（T102 包、r4-runner dist、t10 closure-extra、
本机 SDK/模拟器）均不存在，属闭包上限而非构建遗漏。

## 缺失包（闭包上限）

| 包 | 影响 | 状态 |
|---|---|---|
| @deepseek-ai/dsh-host-apiproxy | host API 代理能力缺失；web 侧 API 调用面受限 | 未收录，M2 前需单独取包并验 bionic 兼容 |
| sherpa-onnx（on-device 语音运行时） | 端侧 speech-to-text / 语音输入不可用 | 未收录；需 NDK 预编译产物随包，属重资产 |

## 已知 pending 服务型条目（② 口径）

设备日志（t29-boot/22-full.log 等）实测的激活状态：

| 条目 | 状态 | 根因 | 处置 |
|---|---|---|---|
| @deepseek-ai/dsh-spill-local | t29 已修 | Node os.tmpdir 不看 TMPDIR，/tmp 不存在 → ENOENT；payload 源码补丁 try/catch 回落 cwd/spill-tmp | 已激活 |
| @deepseek-ai/dsh-permission-presets | **pending（等 `shell` 服务）** | ① 组合树内没有任何 ShellExecutor（bash-local/pwsh-local 均不在树内，且补丁层只能覆盖既有行、不能新增顶层行）；② 设备 /system/bin 无 bash（实测仅有 sh/toybox），bash-local 即便挂上也无法 exec；③ permission-presets 激活校验要求**带沙箱模式**的 executor，Android 无Landlock/bwrap 沙箱可挂 | **t30/组合层前置**：先给组合一个 shell 执行器（建议经能力桥提供设备命令面），permission-presets 才可能激活；在此之前保持 pending 属预期状态，如实登记 |
| （插件侧）@dsh-android/plugin-device | 未挂载 | cordis 补丁机制：顶层行只能按 id 覆盖既有行，`insert` 仅可插入既有 group；dsh-mobile 组合树无活跃顶层 group → 新顶层插件无挂载路径 | t30 负责组合路径（新 bundle 行或 group insert），t32 冒烟以 host 侧 Duplex 直传验证注册面（t32-capability-smoke.mjs 全绿） |

## 组合机制约束（t32 实测）

`@deepseek-ai/cordis-plugin-include/lib/index.js:273-291`（applyPatches）：
- 非 insert 补丁必须命中既有顶层行 id（`patch: entry %C not found` → warn 跳过）；
- insert 补丁要求目标存在且为 group（`patch insert: entry %C is not a group`）；
- name 与目标行不一致直接跳过。
结论：**壳层补丁层无法引入新顶层插件行**——这是 ② permission-presets 无法就地
激活的结构性原因，也是 plugin-device 挂载留给 t30 的原因。

## 结论

- ① CapabilityHub 接线：EngineService 已建 socketpair 并调 CapabilityHub.start(appFd)（HEAD 637cbe8 起）；
  注册冒烟双绿（host 侧动态冒烟 14/14 + Kotlin descriptors 与 manifest 静态逐字段一致）。
- ② permission-presets 等服务型条目：spill-local 已激活；permission-presets 结构性 pending，
  根因与前置已登记如上，**不在壳层可解范围**。
- ③ T110 连接失败文案 + T111 entryUrl 退避：MainActivity 已实现（45s 超时 → 2/4/8/16s
  退避重启 ×5 → 终态「DSH engine unavailable — tap screen to retry」）。
