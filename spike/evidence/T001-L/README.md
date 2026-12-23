# T001-L · libnode 链接期修复（-llog / DT_NEEDED liblog.so）+ 插件强制 -lnode + strip 与压缩实测

> **判定：Go（链接期修复成立）**。arm64 `libnode.so` 重链加 `-llog` 后，`DT_NEEDED` 含
> `liblog.so`；在 `emulator-5554`（x86_64 Android 15，ndk_translation 执行 arm64）用
> **不带 liblogshim** 的 runner 复跑 R4 两档冒烟全绿：`v24.22.3` rc=0、
> `ADDON_LOADED {"hello":"world","version":"napi 10"}` rc=0。**T001 原验收哈希已被
> T001-L 取代**（产物内容因链接依赖变更而变，基线已冻结留存）。
> 边界：仅模拟器翻译层口径；真机解析归 S-2；未 commit。

## 1. 链接期修复：`-llog` → DT_NEEDED liblog.so

### 改动
- `repo/engine/tools/libnode_exec.py` `do_shlink`：链接 argv 默认追加 `-llog`，
  环境变量 `LIBNODE_LINK_LOG=0` 可复现旧链接（CI 对照口径）。
- `repo/engine/build-libnode.sh`：usage 与流程打印 `LIBNODE_LINK_LOG`（默认 1）；
  新增 `LIBNODE_STRIP=1`（stage 后用 `llvm-objcopy --strip-all` 产
  `prebuilts/<abi>/libnode.so.stripped`，staged `libnode.so` 本身保持未 strip）。
- **NDK 目标 API 保持 26**（`ANDROID_API` 与打包层 `APK_MIN_SDK=31` 依旧分离，
  未动）。

### 新产物（arm64-v8a）

| 项 | 值 |
|---|---|
| 未 strip `libnode.so` | 138,701,472 B，SHA256 `4673235487491a431ddc42dbd9f98503c16c50b14983194b0df944d2f47bfb5f` |
| strip 后 `libnode.so.stripped` | 112,194,968 B，SHA256 `43c228f9ca3aadb79100aacb3aeaea2dbfd1dceef7a871be84f38b05020513c1` |
| 基线（已冻结） | `prebuilts/arm64-v8a/baseline/libnode.so.baseline-0cde2414`，138,701,472 B，SHA256 `0cde2414d82e53822e93db7ed3f48f81797a4ae80d2039479294a786dd30519c` |

**`readelf -d` 关键行**（`raw` 与 `libnode.readelf-d.txt` 为完整输出）：

```
  0x0000000000000001 (NEEDED)       Shared library: [liblog.so]      ← 新增
  0x0000000000000001 (NEEDED)       Shared library: [libc++_shared.so]
  0x0000000000000001 (NEEDED)       Shared library: [libm.so]
  0x0000000000000001 (NEEDED)       Shared library: [libdl.so]
  0x0000000000000001 (NEEDED)       Shared library: [libc.so]
  0x000000000000000e (SONAME)       Library soname: [libnode.so]
```

**导出表仍在**（`llvm-nm -gD`）：

```
0000000003c2829c T _ZN4node5StartEiPPc
0000000003c0a3a0 T napi_create_function
0000000003c0dedc T napi_create_string_utf8
0000000003c15300 T napi_get_version
0000000003c0c024 T napi_set_named_property
0000000003c31dc0 T node_module_register
```

TOC 与 `SHA256SUMS.json` 已由 `stage_libnode.py` 随新产物重新生成
（abi v24.22.3 / commit e63cab040c09d43ceef8cb35508c40044614e906）。

## 2. 设备侧复验（emulator-5554，不用 logshim）

载体：`repo/spike/tools/t001-l-verify.ps1`。编译一个 shim-free 的
`node-runner-l`（DT_NEEDED 仅 `libnode.so` + `libc++_shared.so`），带
`DT_RUNPATH`（R4-PROBE 结论：ndk_translation 加载器不认 `LD_LIBRARY_PATH`，
须 RUNPATH 或与 runner 同目录）。推到 `/data/local/tmp/t001-l/engine/` 运行，
全程未 push、未使用任何 `liblogshim.so`。

原始输出（`raw/01`、`raw/02`）：

```
$ cd /data/local/tmp/t001-l/engine && LD_LIBRARY_PATH=... ./runtime/arm64-v8a/node-runner-l -e 'console.log(process.version)'; echo __RC=$?
node-runner: entering node::Start argc=3
v24.22.3
node-runner: node::Start returned rc=0
__RC=0

$ cd /data/local/tmp/t001-l/engine && LD_LIBRARY_PATH=... ./runtime/arm64-v8a/node-runner-l checks/addon.js; echo __RC=$?
node-runner: entering node::Start argc=2
ADDON_LOADED {"path":"/data/local/tmp/t001-l/engine/native/arm64-v8a/hello-addon.node","arch":"arm64","keys":["hello","version"],"called":{"hello":"world","version":"napi 10"}}
node-runner: node::Start returned rc=0
__RC=0
```

**结论：`-llog` 彻底消除了 shim 依赖**——`__android_log_print` 由系统
`liblog.so`（DT_NEEDED）解析，shell 域加载成功，无需外挂 shim。TODO 边界：
这是模拟器翻译层口径；APK app 进程域的 namespace 语义仍以 R4 探针结论为准
（native 库须落 `lib/<abi>/`，由 D-3/t14 装载布局卡承接）。

## 3. 插件构建规范：强制 `-lnode`

`repo/engine/tools/hello-addon/build-addon.ps1` 编译 argv 新增
`-L<Prebuilts> -lnode`，并把 `DT_NEEDED libnode.so` 断言固化（缺失即构建失败）。
arm64 与 x86_64 同一代码路径，两 ABI 均实测：

```
hello-addon (arm64-v8a): 10600 bytes, sha256 18b2348c23d80f3882348a00edd635a0bc8d03f144f2a1cbb1c483e479de75a7
ELF AArch64: True; DT_SONAME hello-addon.so: True
DT_NEEDED libnode.so: True
export napi_register_module_v1: True
undefined imported N-API symbols: 4; missing from libnode.so exports: 0

hello-addon (x86_64): 9784 bytes, sha256 3ab8e5e7348d6bd96c2033a69981e84d1763226344772c98179ab34ab76c6a30
ELF Advanced Micro Devices X86-64: True; DT_SONAME hello-addon.so: True
DT_NEEDED libnode.so: True
export napi_register_module_v1: True
undefined imported N-API symbols: 4; missing from libnode.so exports: 0
```

- 4 个 N-API 导入（`napi_create_function` / `napi_create_string_utf8` /
  `napi_get_version` / `napi_set_named_property`）全部在 libnode.so 导出表命中。
- **设备侧 addon 也已实测**：上面 tier-2 的 `hello-addon.node` 就是本卡
  `-lnode` 产物，dlopen + `hello()="world"` / `version()="napi 10"` rc=0
  （R4 探针「标准形态 addon 在模拟器 dlopen 失败」的 DT_NEEDED 变体复验通过）。
- `engine/README.md` 已加「Android linker 下原生插件必须声明 libnode 依赖」
  一节，引用 R4 失败原文 `cannot locate symbol "napi_create_function"`，
  M1 的 SQLite 等原生插件同受此约束。

## 4. strip 与压缩实测（体积账）

| 形态 | 字节 | SHA256（前 16） |
|---|---|---|
| 原始未 strip（新 -llog 产物） | 138,701,472 | 4673235487491a43 |
| strip 后（`llvm-objcopy --strip-all`） | 112,194,968 | 43c228f9ca3aadb7 |
| strip 后 xz -9e | 24,372,908 | 8e68655f880eff08 |
| strip 后 xz -9 | 24,372,512 | fc8645434087bb9f |
| 未 strip xz -9e | 26,970,052 | 9061937d4cda3452 |
| strip 后 zip deflate -9 | 38,806,718 | 95700ff602950196 |
| 未 strip zip deflate -9 | 42,813,039 | fcc356f7919d9eb7 |

- strip 后 4 个 N-API 导入符号仍全部命中导出表（missing=0，见 §3）；
  `DT_NEEDED liblog.so` 在 strip 后保留。
- 未 strip 原件保留用于崩溃栈解析（`prebuilts/arm64-v8a/libnode.so`），
  strip 版独立存放（`libnode.so.stripped` + `.xz`）。
- 给 t14/D-3 的口径：**lib/ 下 .so 默认 store 不压缩**，APK 内嵌体积按
  未压缩 strip 后 112,194,968 B 计；assets/ 路径可用 xz -9e（24.4 MB）。

## 5. 边界与遗留

- 未碰 `dsh-src/`、未改 dist 载荷、未动 AVD 配置；模拟器全程未 kill、
  未 `adb kill-server`，所有 adb 带 `-s emulator-5554`。
- `repo/spike/tools/r4-runner/stage.ps1` 的基线校验已改指
  `prebuilts/arm64-v8a/baseline/libnode.so.baseline-0cde2414`（live 目录已是
  新产物，避免误标 baseline）。
- `scripts/node-runner.sh` 头注的 STATUS 仍按旧口径写（shim 路径）；t17/后续
  可在 t9 结论下更新该注记，本卡不改它（避免与 t17 资产冲突）。
- 未 commit，等队长集成。
