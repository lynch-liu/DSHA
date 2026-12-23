# T001-X64 · 第二 ABI x86_64-linux-android 证据

任务 t2（T001-X64）收口证据。产物与脚本改动见
[`engine/README.md`](../../../engine/README.md) 的「T001-X64」节（ABI 差异表、双 ABI
发布口径 U-1、设备侧实测与边界）。

## 结论（诚实口径）

- **构建**：x86_64 `libnode.so` 已就位并复用（未重编）——140,568,104 B，
  SHA256 `b497c3cc5e40ce914098db5fc10df5a40c89ea77e1ecd7d4d3a6975269b897d6`，
  与 `engine/prebuilts/x86_64/SHA256SUMS.json` 记录一致；`elf_alignment` 自检
  （三段 PT_LOAD p_align 全 16384）原始解析见
  [runtime/x64-elf-alignment.txt](runtime/x64-elf-alignment.txt)。
- **链接期 ABI（构建机侧）**：hello-addon x86_64 交叉编译 OK——ELF machine
  `Advanced Micro Devices X86-64`、SONAME `hello-addon.so`、导出
  `napi_register_module_v1`、4 个未定义 `napi_*` 导入全部可在 libnode.so 导出表
  解析（missing=0）。证据 `hello-addon/`。
- **设备侧实测（emulator-5554，x86_64 Android 15 原生执行，无翻译层）**：
  dlopen libnode OK → `node::Start` 启动真实 node
  （v24.22.3 / arch x64 / platform android / modulesAbi 137 / napi 10）→
  addon `process.dlopen` OK → `hello()=="world"`、`version()=="napi 10"`、
  rc=0。原始输出 [runtime/x64-addon-probe.out.txt](runtime/x64-addon-probe.out.txt)。
- **arm64 回归**：同镜像复跑全绿（`runtime/arm64-addon-regression.out.txt`），
  基线 SHA256 `0cde2414d82e53822e93db7ed3f48f81797a4ae80d2039479294a786dd30519c`
  逐位未动（硬验收，多次复核）。
- **范围边界**：标准形态 addon（无 DT_NEEDED libnode.so）在本模拟器镜像上 dlopen
  失败、DT_NEEDED 形态全绿（`runtime/standard-addon-dlopen-scope.txt`）——真机
  解析归 S-2；直接链接 runner main 前 segfault 与 `__android_log_print` 加载坑
  均归 t9 链接期修复。**体积与耗时结论不在本卡**（指针 t14/pack2）。

## 工具与版本

- LLVM/NDK r30 `30.0.16248370`（clang/llvm-readelf/llvm-nm 21.0.0），
  MinGW-w64 GCC 16.2.0（host），Python 3.12.10，Ninja 1.13.2（仅 -t）。
- 设备：emulator-5554（sdk_gphone64_x86_64, Android 15/API 35, WHPX,
  swiftshader 软件渲染），adb 一律 `-s emulator-5554`。

## 原始产物索引

| 文件 | 内容 |
| --- | --- |
| `hello-addon/hello-addon-x86_64.so` | 标准形态 addon（6536 B，无 DT_NEEDED libnode.so）；DT_NEEDED 探针变体 `hello-addon-x86_64-dtneeded.so`（9784 B，设备侧实测全绿的那一版） |
| `hello-addon/hello-addon.readelf.txt` / `.undefined.txt` / `napi-symbol-resolution.txt` | 链接期 ELF/符号证据（llvm-readelf 21.0.0 / llvm-nm） |
| `runtime/x64-addon-probe.out.txt` | **x64 实测主证据**（dlopen → node::Start → addon 全绿） |
| `runtime/arm64-addon-regression.out.txt` | arm64 回归复跑证据 |
| `runtime/x64-elf-alignment.txt` | elf_alignment 原始解析 |
| `runtime/standard-addon-dlopen-scope.txt` | 标准形态 addon dlopen 范围发现 |
| `runtime/run_x64.c` / `check-addon.js` | 实测 runner 与探针 JS（可复跑） |
| `runtime/node_runner_x64.c` / `dlopen_test_x64.c` / `addon_load_x64.c` | 诊断用探针（直接链接 runner、dlopen-only、addon 隔离加载） |
