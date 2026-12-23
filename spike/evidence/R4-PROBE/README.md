# R4 探针：x86_64 模拟器的 arm64-v8a 翻译运行期是否真可用

**任务**：t5（看板 R4 / 「模拟器 abilist 含 arm64-v8a」真伪核验）  **设备**：emulator-5554（AVD `dsh_x86_64`，Android 15 / API 35，`sdk_gphone64_x86_64`，`emu64xa`）
**判定**：**B（部分可用）** — 翻译层可运行 arm64 的 libnode.so 并跑通 Node + N-API（功能口径），但**性能口径不成立**、且本探针全部在 **shell 域**执行，**不等于 APK 应用进程内的 linker namespace 语义**。R4 不因此关闭。

## 一、设备事实（原文见 `raw/01-device-facts.txt`）
```
[ro.product.cpu.abilist]: [x86_64,arm64-v8a]
[ro.dalvik.vm.native.bridge]: [libndk_translation.so]
[ro.dalvik.vm.isa.arm64]: [x86_64]
[ro.ndk_translation.version]: [0.2.3]
[ro.enable.native.bridge.exec]: [1]
[ro.build.version.release]: 15   [ro.build.version.sdk]: 35
[ro.zygote]: [zygote64]  getenforce: Enforcing  uname: 6.6.50-android15-8-g8adecb593e9b
```
结论：abilist 里的 `arm64-v8a` **不是空声明**，翻译桥（NDK translation 0.2.3）已启用且实测可执行 arm64 机器码。

## 二、执行矩阵（原始输出 `raw/02-elf-metadata.txt`、`raw/03-runtime-elf-probes.txt`、`raw/04-node-runtime.txt`、`raw/05-addon-original-fail.txt`、`raw/06-addon-linked-success.txt`）

| # | 载荷 | 结果 | 关键证据 |
|---|---|---|---|
| A/B | arm64 **静态** hello | **失败 exit 139 SIGSEGV** | 直连 adb 与经 sh 两种路径都 139 |
| C/D | arm64 **动态 PIE** hello | **成功** | 远端 stdout/stderr 均捕获；`machine=x86_64`（uname 暴露宿主 ISA，非翻译 bug）；`argc` 传参正确 |
| E | probe-dlopen 负例（路径不存在） | 预期失败 | `dlopen failed: library ... not found`，exit 3 |
| F | 直接 dlopen **未修改的 libnode.so** | **失败** | `cannot locate symbol "__android_log_print" referenced by ".../libnode.so"` |
| G | 预加载 `/system/lib64/liblog.so`(RTLD_GLOBAL) 后再 dlopen | **仍失败** | `dlsym(RTLD_DEFAULT)` 已能看到符号 `addr=0x742be56cd710`，但重定位仍报同一错 |
| H | 预加载自建 `liblogshim.so` 后再 dlopen | **仍失败** | 同上（符号可见但重定位失败）→ 判定为 shell 域 namespace 语义，不是符号缺失 |
| I | 依赖闭合的自建 DSO | **成功** | 靠 DT_NEEDED 闭包供给符号即可 dlopen+dlsym |
| J | 自建 `libnode_loader.so`（DT_NEEDED libnode/liblogshim/libc++_shared） | **成功** | `libnode-loader: constructor reached (dependencies initialized)`，`napi_create_string_utf8 addr=0x7c6fe747cedc` |
| K | **node-runner 跑真 Node** | **成功** | `v24.22.3`，env 报 `arch=arm64 / platform=android / osArch=arm64 / uname=x86_64`，`modulesAbi=137`，`napi=10`，`v8=13.6.233.17-node.63`，`REMOTE_EXIT:0` |
| L | require T001 **原始** hello-addon.so | **失败** | `Error: dlopen failed: cannot locate symbol "napi_create_function" referenced by ".../hello-addon.node"`，`code: ERR_DLOPEN_FAILED` |
| M | 同源重编、显式 `-lnode`（DT_NEEDED libnode.so）的 `.node` | **成功** | `{"hello":"world","version":"napi 10","arch":"arm64","sample":"1,2,3"}`，`REMOTE_EXIT:0` |

## 三、对本项目的三条硬结论

1. **模拟器可以当作 arm64 的「功能」测试台**（新能力，直接影响 S-2/S-3 排期）：真 libnode.so + 真 Node 运行时 + N-API 调用链在 arm64 翻译下端到端跑通。此前「arm64 必须等真机」的假设**在功能验证维度被部分推翻**。
   - **仍然不可替代真机的部分**：性能与功耗（翻译执行，且本机 GPU 为 SwiftShader 软件渲染，见 `../EMU-1/`）、真机 ROM 保活/权限差异、以及 **APK 应用进程内的 linker namespace 行为**（本探针全部以 uid=2000 `shell` 域运行）。
2. **T001 产物存在两处必须在 T102 前处理的链接期缺陷**（证据 `raw/02`、`raw/05`）：
   - `libnode.so` 的 `DT_NEEDED` 只有 `libc++_shared.so / libm.so / libdl.so / libc.so`，**没有 `liblog.so`**，但存在未定义符号 `__android_log_print`（`R_AARCH64_JUMP_SLOT`）。当前靠外挂 shim 才跑起来，不是可交付形态。
   - T001 的 `hello-addon.so`（sha256 `486ceda94beaa0b3d5c0ff853f106e2d251afeed134506006fe1f006edc9142a`，7056 B）**未声明 `DT_NEEDED libnode.so`**，在 Android linker 下 dlopen 直接失败；同源加 `-lnode` 重编即可成功。→ 所有原生插件（含 M1 的 SQLite addon）都必须显式链 `-lnode`，这条要写进插件构建规范。
3. **静态 PIE arm64 二进制在本翻译层下崩溃（139）**：动态 PIE 正常。任何需要静态可执行物的方案要先排雷。

## 四、待验证（已开卡，非本探针结论）
- APK 应用进程内 dlopen `libnode.so` 是否仍需 shim：若 app namespace 能解析 `liblog`，则问题只出现在 shell 域，正式方案改为链接期 `-llog`（或随包 `liblog.so` 的合规做法）；**未验证前不得声称 T001 产物可直接上线**。
- 翻译层的吞吐/延迟基线（Node 启动耗时、V8 跑分）与真机差距：留待真机（R4 硬件缺口）到位后对照，**不得用模拟器数据代替性能验收**。

## 五、口径备注
- `engine/prebuilts/arm64-v8a/` 目录实际只含 `libnode.so / libnode.so.TOC / SHA256SUMS.json / include/`，**不含 hello-addon**；可用副本在 `engine/tools/hello-addon/hello-addon.so`（与本探针所用哈希一致）。
- 本探针的 arm64 交叉编译工具链：`C:/Android/ndk/android-ndk-r30`（llvm-readelf / clang）。所有 scratch 二进制在 `repo/out/r4-probe/`（未入库），设备侧落 `/data/local/tmp/r4-probe/`。
- 全部命令与输出以 raw 文件为准，本文不做改写。