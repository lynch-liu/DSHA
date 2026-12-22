# engine/ · 引擎侧

## T001 · Node v24.22.3 自建 libnode（arm64-v8a）

路线 A（Node 官方源码交叉编译），不依赖 nodejs-mobile 移植线。

| 项 | 固定值 |
| --- | --- |
| 源码 | `nodejs/node` tag `v24.22.3`，commit `e63cab040c09d43ceef8cb35508c40044614e906` |
| 目标 | Android / arm64-v8a（AArch64 ELF），API 26 |
| 目标编译器 | Android NDK r30 `30.0.16248370`，LLVM clang 21.0.0 |
| 构建主机 | Windows x64；MinGW-w64 GCC 16.2.0 编译并运行 host 生成器 |
| 辅助工具 | Python 3.12.10；Ninja 1.13.2（Python wheel）只用于 `-t commands` 导出图 |
| configure | `--dest-os=android --dest-cpu=arm64 --ninja --shared --without-node-snapshot --openssl-no-asm` |

产物在 `engine/prebuilts/arm64-v8a/`（**gitignore，不入库**）：

- `libnode.so`：共享库本体；`libnode.so.TOC` 为链接器导出的符号顺序表；
- `include/node/`：由产出该 `.so` 的同一源码树装配的 Node/V8/uv 公有头；
- `SHA256SUMS.json`：ABI、Node 版本/commit 及逐个文件的字节数与 SHA-256。

`prebuilts/` 供后续 Android 集成与 CI 取用。构建记录、工具链版本与 hello-addon
对照证据在 [`spike/evidence/T001/`](../spike/evidence/T001/README.md)。

### 一条命令重跑

在 Git Bash 中执行（仓库根目录）：

```bash
bash repo/engine/build-libnode.sh
```

脚本依次执行：克隆/校验固定 commit → 给 Node 应用两份可审计的 Windows-host
兼容补丁（MinGW ABI + Windows 路径标识符）→ `configure.py` → 去重 Ninja 规则并
导出 5968 条显式命令 → 编译、归档、链接 → 装配 `prebuilts` 与校验清单 → 用
**staged headers** 交叉编译 hello-addon 并检查 N-API 符号。

- 默认工作目录为仓库上级的 `.build/`；产物目标固定在 `repo/engine/prebuilts/`。
- 缺少 MinGW/Ninja 时，`bootstrap_host_tools.py` 从固定 URL 下载并校验 SHA-256，
  解压到工作目录；也可用 `T001_TOOL_CACHE` 指定已有下载缓存。Python、Git、
  PowerShell 用系统安装；NDK 路径由 `ANDROID_NDK_ROOT` 覆盖。
- `T001_WORK_DIR` 可指向独立空目录（例如 `C:/LOCAL/DSHA/.build-repro`）以不碰
  既有构建；`T001_JOBS` 默认 14。脚本可续跑，已有目标产物会跳过。
- `--reconfigure` 重新生成图；`--clean` 清掉工作目录的 `out/Release` 与导出状态后
  全量重建；`--skip-hello` 仅供排障，不算产物验证通过。

所有依赖和脚本在仓库中；没有“先手工改某台机器的 Ninja/GYP 输出再继续”的步骤。
新目录冷启动的从零 clone→configure→命令导出验证记录见 evidence；正式产物与
hello-addon 的最终哈希也以 evidence 为准。

### 已知坑与处理（脚本内已固化）

1. **gyp 在 Windows 主机生成重复规则**：`fixup-ninja-dups.py` 统一去重；本机
   Ninja 对 gyp 的 jobserver/内建 action 会挂起，因此 `libnode_exec.py` 直接按
   导出的 argv 执行编译器/归档器/链接器，不把编译交给 Ninja 的进程池。
2. **host 与 target 是两套工具集**：生成器（Torque/mksnapshot 等）是 x64 Windows
   PE，用 MinGW GCC 编译和运行；`obj.host` 中 V8 仍是 **ARM64 目标定义 + V8
   arm64 simulator**，不能把编译宏改成 `V8_TARGET_ARCH_X64`，否则 arm64 的
   Maglev 等源码会配到 x64 头而失败。`CC_host/CXX_host` 由准备脚本改回 MinGW，
   target 始终走 NDK clang。目标文件参数的 `-MMD` 等不再外包给 shell，避免
   Windows 路径/引号破坏。
3. **MinGW GCC × V8 Host 的 ABI 差异**：GCC 下 `HeapEntry` 是 48 字节（MSVC
   也为 48），V8 原断言只允许 MSVC 走 48 分支、其余断言 40。补丁把 MinGW 纳入
   该 ABI 分支（不是放宽任意布局）；V8 的真实 arm64 设备代码仍由 NDK clang 编译。
4. **Android zlib 的 CPU 探针不在 gyp 图中**：NDK 的 `cpufeatures` 头可见但缺
   `android_getCpuFeatures` 提供者。准备阶段用目标 NDK clang 编译 NDK 自带
   `cpu-features.c` 成静态库，执行器链接时以响应文件注入，未改 Node 的 zlib 源码。
5. **gyp 的 Windows-host 输出细节**：GCC 命令需显式 `UNICODE/_UNICODE` 与 Win10
   API 宏；host 归档器不接受 `ar rcsT` 的 Thin 标记；响应文件路径统一为 `/`；
   `.S` 汇编、Python 生成器、`ar`、`solink` 分别按 argv 语义处理，均见
   `engine/tools/libnode_exec.py`。
6. **V8 arm64 simulator 的 host 汇编在 MinGW 下不可直接用**：gyp 给 x64
   simulator host 配了 `heap/base/asm/x64/push_registers_asm.cc`，原文件只在
   MSVC 下启用 MASM 分支，其他 `_WIN64` 直接 `#error`。补丁为 MinGW 提供等价的
   x64 SysV→Win64 适配（保存非易失寄存器与 XMM6–15、对齐栈、`.seh_*` 展开信息）；
   target 的 arm64 汇编不受影响。它已随 host 补丁入库，不是对 `.o` 的手工修改。
7. **冷 `out/` 里的生成器目录**：V8 inspector 的 `check_protocol_compatibility.py`
   写 `--stamp` 时假定父目录已存在，`code_generator.py` 对配置的输出目录只做
   单层 `os.mkdir`。执行器在运行 Python 生成器前只预建它声明的 stamp 父目录及
   inspector 配置对应的输出目录的父目录，其余目录和产物仍由生成器自己写出。
8. **configure.py 的 `CC` 反斜杠路径破坏 OpenSSL 版本探测**：`get_openssl_macros`
   用 `shlex.split(CC)` 拼子进程；Windows 反斜杠路径会被 shlex 当转义吃掉
   （`[WinError 2] 系统找不到指定的文件`），`openssl_version` 落成 0，gyp 因此
   把 ncrypto 的 OpenSSL≥3 引擎分支判成 legacy，`engine.cc` 缺
   `NCRYPTO_ENGINE_COMPAT`/`OPENSSL_SUPPRESS_DEPRECATED` 而编译失败。准备脚本
   返回正斜杠 shim 路径（CreateProcess 同样接受），configure 才能探测到
   OpenSSL 3.5.9 并生成 `ncrypto_engine` 目标。

### 验证边界

host 侧可验证的是：libnode.so 为 AArch64 Android 动态库、含预期 ELF 动态段；
staged headers 能独立编译 N-API addon；addon 的每个未定义 `node_api_*` 导入在
libnode.so 的动态导出表中有定义。**设备侧运行时验证（adb push、dlopen、实际调用
`hello()`/`version()`）不在 Windows 构建机执行，转 S-1/S-2 真机或模拟器 spike**；
不要把 host 侧链接/符号验证写成已运行 addon。

## 兼容边界与升级（PRD 参考）

- 升级目录结构（PRD §4.1）：`files/engine/<sha16>/`（`.installed` 最后写）+
  `<previous>` 保留 1 份 + `current` 指针 + `engine-staging` 原子移动；profile 与
  plugin-sources 不受升级影响。
- 升级流程 9 步与边界条件见 PRD §4.2；有任务不切换、低电 <15% / 存储 <200MB
  阻断、App 被杀幂等恢复。
