# T001 · libnode 24.22.3 自建产物线（arm64-v8a 首发）

路线 A（Node 官方源码交叉编译）执行记录，未切路线 B。产物：`engine/prebuilts/arm64-v8a/`（gitignore，CI 取用）。

## 来源

| 项 | 值 |
| --- | --- |
| Node 版本 | v24.22.3（pin，与台账硬约束一致） |
| Node commit | `e63cab040c09d43ceef8cb35508c40044614e906` |
| NDK | android-ndk-r30（`C:\Android\ndk\android-ndk-r30`），clang 21.0.0 |
| 主机 | Windows 构建机，MinGW-w64 GCC 16.2.0 编译并运行 host 生成器 |
| API level | 26（`aarch64-linux-android26`） |
| OpenSSL | 3.5.9（随 Node 源码，configure 探测） |

## 最终产物（2026-12-22 构建成功）

| 产物 | 路径 | 字节 | sha256 |
| --- | --- | --- | --- |
| libnode.so（arm64-v8a） | `engine/prebuilts/arm64-v8a/libnode.so` | 138,701,472 | `0cde2414d82e53822e93db7ed3f48f81797a4ae80d2039479294a786dd30519c` |
| hello-addon.so（arm64-v8a） | `engine/tools/hello-addon/hello-addon.so` 与 `spike/evidence/T001/hello-addon/hello-addon.so` | 7,056 | `486ceda94beaa0b3d5c0ff853f106e2d251afeed134506006fe1f006edc9142a` |
| 公有头（92 个） | `engine/prebuilts/arm64-v8a/include/node/` | — | 见 `engine/prebuilts/arm64-v8a/SHA256SUMS.json` |

- `libnode.so.TOC`：链接器导出符号顺序表；`SHA256SUMS.json` 含 ABI、Node 版本/commit 与逐文件字节数+SHA-256。
- hello-addon 交叉编译用 staged headers（`include/node`），与产出 `libnode.so` 的同一源码树装配。

## 构建步骤（`engine/build-libnode.sh` 一条命令，零人工步骤）

1. `git clone https://github.com/nodejs/node` → `git checkout v24.22.3`（pin commit 校验）。
2. 应用两份可审计补丁：`node-v24.22.3-mingw-host.patch`（MinGW ABI + V8 host 汇编适配）、`node-v24.22.3-win-path-identifiers.patch`（Windows 路径标识符）。
3. configure（Windows 无 MSVC → Node 24 强制 `--ninja` 生成器）：
   ```
   CC=<shim>/aarch64-linux-android26-clang.exe     # 正斜杠路径，见坑 8
   CXX=<shim>/aarch64-linux-android26-clang++.exe
   python configure.py --dest-os=android --dest-cpu=arm64 --ninja \
       --shared --without-node-snapshot --openssl-no-asm
   ```
   `--without-node-snapshot`：交叉编译时 node_use_node_snapshot=false，禁用快照（快照无法在 win32 主机为 arm64 目标生成）。
4. **gyp 重复规则修复**（`engine/tools/fixup-ninja-dups.py`）：gyp 在目标/主机双工具集下对同一输出生成重复 build 语句（run_torque 1245 条、v8_inspector_headers 19 条等）；ninja 1.13.2 对重复 build 语句硬报错，构建脚本在 configure 后统一去重（主机侧语句胜出，产物边保留）。
5. **主机工具集补丁**：gyp 在 win32 上把 CC 复制给 cc_host（交叉编译时 obj.host/* 的 torque/mksnapshot/bytecode 生成器会误用 arm64 clang），构建脚本把 build.ninja 的 cc_host/cxx_host 改回 MinGW gcc/g++，readelf_host 指向 NDK llvm-readelf。
6. **clang shim**（`engine/tools/host-clang-shim/shim.c`）：NDK 的 `aarch64-linux-android{API}-clang` 是无扩展名 bash 包装脚本，Windows CreateProcess 无法直接执行；用 MinGW gcc 编译出的 Windows 原生 shim 转发到真实 clang.exe 并补 `--target`（目标工具链仍是 NDK clang，交叉验证产物为 ELF64 AArch64）。
7. `ninja -t commands lib/libnode.so` 导出 5968 条显式命令 → `libnode_exec.py` 按 argv 语义直接驱动编译器/归档器/链接器（本机 Ninja 对 gyp 的 jobserver/内建 action 会挂起）。
8. **NDK cpufeatures**：zlib 的 Android CPU 探针调用 `android_getCpuFeatures`，gyp 只给头不给库；准备阶段用目标 NDK clang 编译 NDK 自带 `cpu-features.c` 成静态库，链接时以响应文件注入（`--whole-archive`），未改 Node 的 zlib 源码。
9. **最终链接**：解析 `obj/libnode.ninja` 的 solink 边显式输入，生成 `lib/libnode.so.rsp`（正斜杠路径，见坑 9），NDK clang++ `-shared -rdynamic -fPIC -Wl,-soname=libnode.so` 链接出 `libnode.so`；TOC 由 `llvm-readelf -d` + `llvm-nm -gD` 生成。
10. **staging**：`stage_libnode.py` 把 libnode.so + 公有头（config.gypi/common.gypi、node.h、node_api.h、js_native_api*.h、node_buffer.h、node_object_wrap.h、node_version.h、zlib.h/zconf.h、V8 include/*.h、uv include 树）装配进 `engine/prebuilts/arm64-v8a/include/node`，写 `SHA256SUMS.json`。
11. **hello-addon 验证**：`build-addon.ps1` 用 staged headers + NDK clang 交叉编译 `hello-addon.c`，检查 ELF AArch64、SONAME、`napi_register_module_v1` 导出、每个未定义 `node_api_*`/`napi_*` 导入在 `libnode.so` 动态导出表中有定义（见 `hello-addon/`）。

## 验证（构建机侧，2026-12-22）

- `llvm-readelf -h libnode.so`：ELF64 / AArch64 / Android 动态库（NEEDED libc.so、libdl.so）。
- hello-addon：`ELF AArch64: True; DT_SONAME hello-addon.so: True; export napi_register_module_v1: True`。
- 未定义 N-API 符号 4 个（`napi_create_function`、`napi_create_string_utf8`、`napi_get_version`、`napi_set_named_property`），**全部**在 libnode.so 导出表命中，missing=0。
- 原始证据：`hello-addon/hello-addon.undefined.txt`、`hello-addon/hello-addon.readelf.txt`、`hello-addon/napi-symbol-resolution.txt`。
- **边界**：构建机不能 dlopen Android arm64 ELF；设备侧运行时验证（adb push、dlopen、实际调用 `hello()`/`version()`）归 S-1/S-2 真机或模拟器 spike，本记录不写成已运行。

## 构建排障记录（全部已固化进脚本）

1. gyp Windows 主机重复规则 → `fixup-ninja-dups.py` 去重。
2. host/target 双工具集：obj.host 仍用 ARM64 目标定义 + V8 arm64 simulator，不能改 X64 宏。
3. MinGW GCC × V8 HeapEntry ABI（48 字节）→ host 补丁纳入 MinGW ABI 分支。
4. zlib cpufeatures 缺库 → NDK cpu-features.c 编静态库注入。
5. gyp Windows-host 输出细节：UNICODE 宏、ar rcsT、响应文件路径、.S/Python/ar/solink 分发。
6. V8 arm64 simulator host 汇编在 MinGW 下不可用 → host 补丁提供 x64 SysV→Win64 适配（已入库，不是对 .o 的手工修改）。
7. 冷 out/ 生成器目录预建（check_protocol_compatibility.py --stamp、code_generator.py 输出目录）。
8. configure.py 的 `CC` 反斜杠路径破坏 OpenSSL 版本探测（shlex 吃转义 → openssl_version=0 → ncrypto engine 分支误判 legacy）；准备脚本返回正斜杠 shim 路径，configure 探测到 OpenSSL 3.5.9 并生成 `ncrypto_engine` 目标（5967→5968 条命令）。
9. **最终链接响应文件**：clang 读 rsp 时把 `\` 当转义符，`obj\src\foo.o` 被拼成 `objsrcfoo.o`；rsp 条目与 `@` 路径统一正斜杠。
10. `llvm-nm -f p` 在 NDK r30 无效（合法值 bsd/posix/sysv/darwin/just-symbols，且默认 gnu 输出即可解析）；TOC 生成去掉 `-f p`。
11. `build-addon.ps1` 两处 PowerShell 陷阱：逗号参数（`-Wl,-soname,hello-addon.so`）必须数组 splat；`$readelf`/`$ReadElf` 大小写不敏感视为同一变量，赋值覆盖了可执行路径——改名 `$readelfOut`。
12. hello-addon.c 脱离 node-gyp 独立交叉编译：`NAPI_CALL`/`NODE_GYP_MODULE_NAME` 未定义、`napi_get_napi_version` 应为 `napi_get_version`（js_native_api.h）、C 语言用 `NULL` 而非 `nullptr`。

## 复现

```
engine/build-libnode.sh            # 零人工步骤（含 shim 编译、去重、主机补丁）
engine/build-libnode.sh arm64-v8a  # ABI 参数（首发仅 arm64-v8a）
```

- 默认工作目录 `.build/`；`T001_WORK_DIR` 可指向独立空目录做干净重跑；`T001_JOBS` 默认 14；已有产物自动跳过（本次续跑 28s 完成增量）。
- 冷启动从零 clone→configure→命令导出验证记录：`.build/configure.log`、`.build/extract-commands.log`、`.build/t001_exec.log`（5968 条命令全量执行，failed=0）。
