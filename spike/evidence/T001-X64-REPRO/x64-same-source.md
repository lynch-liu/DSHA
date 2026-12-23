# t55 · x64 同源二次干净构建补测（预期与 2f47aa12 逐位一致）

> 卡号：t55（承接 t52/t54 口径的最后一块）。证据目录：`repo/spike/evidence/T001-X64-REPRO/`。
> 边界声明：本卡只做 x86_64 同源二次构建 + 逐位对账；ABI 扩展（`c9f9772`）与身份复核（t17 `9f3173c`）不重做；t52 已定案的「两版差异=源码漂移 730e8dc」不重复劳动，本卡验证的是**当前源码状态下 x64 构建的确定性**。

## 1. 目的

t52 定案：今早基准件 b497c3cc（09:27）与昨晚重建件 2f47aa12（22:27）哈希不同，根因是两次构建之间落了 `730e8dc`（默认 `-llog` → DT_NEEDED 多 liblog.so），**非构建不确定性**。队长据此采纳口径：U-3/M1 交付线可写「prebuilt = 当前源码状态的确定性函数」——arm64 侧已由 t54 双路径（全量 3421.4s / 增量 109.6s）背书，**x64 侧尚缺同源二次构建正证**。本卡补上：在**当前源码状态**（含 730e8dc）下对 x86_64 做一次全新干净构建，预期与 operative 产物 2f47aa12… 逐位一致。

基准件处置（队长定夺，commit `e64ed0a`）：b497c3cc **不删除不换锚**，决策档已注记其为 -llog 修复前陈旧产物（历史对账锚保留）；**operative 产物 = 2f47aa12**（修复后正确产物）。本卡对账基准即 operative 件。

## 2. 环境

与 t52 重建时同机同环境（详见 `variance-sourcing.md` §2，此处只列关键项）：

- 主机：Windows，PowerShell 5.1；bash = `C:\Program Files\Git\bin\bash.exe`（GNU bash 5.3.20(1)-release x86_64-pc-cygwin）
- NDK：`C:/Android/ndk/android-ndk-r30`；MinGW gcc 14.2.0（`C:/LOCAL/DSHA/.build/mingw64/bin`）；ninja 1.13.2（`ninja-new`，含 jobserver-pipe fork）；python 3.12.10
- node 源码 commit：`e63cab040c09d43ceef8cb35508c40044614e906`（engine/ 当前状态，含 730e8dc 的 `-llog` 默认链接）
- 工作目录：`C:/LOCAL/DSHA/.build-x86_64`（显式 `T001_WORK_DIR`，与 arm64 的 `.build` 按 ABI 分离）
- 构建命令：`bash engine/build-libnode.sh x86_64 --clean`（在 `C:\LOCAL\DSHA\repo` 下执行）

## 3. 命令（本卡实际执行）

```powershell
cd C:\LOCAL\DSHA\repo
$env:T001_WORK_DIR='C:/LOCAL/DSHA/.build-x86_64'
& 'C:\Program Files\Git\bin\bash.exe' -c 'cd /c/LOCAL/DSHA/repo && engine/build-libnode.sh x86_64 --clean'
# 原始输出重定向至 repo/out/build-raw-t55-x64.log（repo/out 为 gitignore 区）
```

对账命令（构建完成后）：

```powershell
Get-FileHash repo/engine/prebuilts/x86_64/libnode.so -Algorithm SHA256
# 实测：2f47aa129452e5e387d6d2e0f18e47d03531221555555cc9a70104ec1219005e（140,568,104 B）
```

## 4. 原始输出（摘自 `repo/out/build-raw-t55-x64.log`，64,916 B / 447 行）

环境头与 prepare（节选）：

```
[build] repository : C:/LOCAL/DSHA/repo
[build] work dir   : C:/LOCAL/DSHA/.build-x86_64
[build] target     : Node v24.22.3 / Android x86_64 (--dest-cpu=x64) / API 26 (native) / APK_MIN_SDK 31 (manifest only)
[build] python     : /c/Users/ishan/AppData/Local/Programs/Python/Python312/python.exe
[build] ndk        : C:/Android/ndk/android-ndk-r30
[build] mingw      : C:/LOCAL/DSHA/.build/mingw64/bin
[build] ninja      : C:/LOCAL/DSHA/.build/ninja-new/ninja.exe (1.13.2.git.kitware.jobserver-pipe-1)
[build] jobs       : 14
[build] clean: removing out/Release, extracted commands and executor state
== [1/4] prepare: clone/pin, host patches, configure, gyp fixups, command list ==
[prepare] source v24.22.3 @ e63cab040c09d43ceef8cb35508c40044614e906
[prepare] node-v24.22.3-mingw-host.patch already applied
[prepare] node-v24.22.3-win-path-identifiers.patch already applied
[prepare] node-v24.22.3-x64-win-host.patch already applied
[prepare] configure.py --dest-os=android --dest-cpu=x64 --ninja --shared --without-node-snapshot --openssl-no-asm --cross-compiling
[prepare] extracted 5961 ninja commands
[prepare] NDK cpufeatures archive: 5554 bytes
[prepare] OK; build metadata -> C:\LOCAL\DSHA\.build-x86_64\build-meta.json
== [2/4] compile + link via libnode_exec.py (direct argv; Ninja only supplied the graph) ==
    LIBNODE_LINK_LOG=1 (1 = link -llog -> DT_NEEDED liblog.so)
[   +0.0s] executor start root=C:\LOCAL\DSHA\.build-x86_64\node-src\out\Release commands=5961 jobs=14
```

编译 + 链接收尾（节选）：

```
[+3240.8s] ok[5960] sh-link elapsed=0.8s
[+3241.8s] DONE counts={'ran': 5826, 'skipped': 5, 'rebuilt_quoted': 4365, 'failed': 0} elapsed=3241.8s
== [3/4] stage libnode.so + public headers into prebuilts ==
staged C:\LOCAL\DSHA\repo\engine\prebuilts\x86_64: libnode.so 140568104 bytes sha256=2f47aa129452e5e387d6d2e0f18e47d03531221555555cc9a70104ec1219005e; 93 headers
== [4/4] cross-compile N-API hello-addon against staged headers ==
hello-addon (x86_64): 9784 bytes, sha256 3ab8e5e7348d6bd96c2033a69981e84d1763226344772c98179ab34ab76c6a30
ELF Advanced Micro Devices X86-64: True; DT_SONAME hello-addon.so: True
DT_NEEDED libnode.so: True
export napi_register_module_v1: True
undefined imported N-API symbols: 4; missing from libnode.so exports: 0
[build] PASS (host-side): x86_64 libnode.so, staged headers, and hello-addon ABI verified; device dlopen is S-1/S-2
```

（PowerShell 侧另有 `NativeCommandError` 包装噪声与 hello-addon 一条 `-Wunused` 风格警告，均为重定向/告警噪声，与产物内容无关。）

## 5. 判定

**逐位一致 —— x64「prebuilt = 当前源码状态的确定性函数」主张补齐。**

| 项 | operative 基准（t52 重建件） | 本卡二次构建 | 判定 |
| --- | --- | --- | --- |
| `libnode.so` sha256 | `2f47aa129452e5e387d6d2e0f18e47d03531221555555cc9a70104ec1219005e` | `2f47aa129452e5e387d6d2e0f18e47d03531221555555cc9a70104ec1219005e` | **逐位一致** |
| `libnode.so` 字节 | 140,568,104 | 140,568,104 | 一致 |
| executor 计数 | ran=5826 / skipped=5 / failed=0 | ran=5826 / skipped=5 / failed=0 | 一致（同命令图） |
| hello-addon sha256 | `3ab8e5e7348d6bd96c2033a69981e84d1763226344772c98179ab34ab76c6a30` | 同左 | 一致 |

结论：**同一源码状态（含 730e8dc）下，x86_64 干净构建两次逐位一致**——加上 t54 的 arm64 双路径（全量/增量）背书，「prebuilt = 当前源码状态的确定性函数」口径**arm64 + x64 双 ABI 全绿**。t52 的差异系源码漂移（两次构建跨 730e8dc），非构建不确定性，本卡正面复证。

## 6. 遗留

1. ~~**x64 增量路径未测**~~ → **已由 t59 补测（2026-12-24 02:13–02:17）**，结论见 §7：executor 的重跑路径是**状态制 no-op 重跑**（源文件 touch 不触发重编），非 mtime 增量编译。arm64 的 t54「增量」同为此机制（commands=5968 全 ran=0），两 ABI 口径一致。
2. **跨机可复现性未测**：本卡与 t52/t54 均在同一台 Windows 构建机；干净 Linux runner（CI 口径）的逐位可复现性属 T102-CI 范围。
3. **产物可得性三条通路代价账**：本卡实测补齐了重建时长数据（全量干净构建 wall ≈55.5min，其中 executor 3241.8s），落 README 的「产物可得性」小节由 **t56** 承担（本卡不越界）。
4. **基准件处置已落定**（队长 `e64ed0a`）：b497c3cc 保留为历史对账锚，operative = 2f47aa12，本卡与 t52 的证据均按此口径书写。

## 7. t59 · x64 增量路径补测（2026-12-24 02:13–02:17）

> 卡号：t59（补 t55 遗留）。两次跑次均在 `C:/LOCAL/DSHA/.build-x86_64`（不 --clean），原始日志 `repo/out/build-raw-t59-x64-incremental.log`（Run A）与 `build-raw-t59-x64-incremental-touched.log`（Run B）。

### 7.1 Run A · 空跑重跑（紧接 t55 全量构建之后）

```
[build] work dir   : C:/LOCAL/DSHA/.build-x86_64
[prepare] configured command list exists; reusing it
[   +0.0s] executor start root=C:\LOCAL\DSHA\.build-x86_64\node-src\out\Release commands=5961 jobs=14
[  +41.9s] DONE counts={'ran': 0, 'skipped': 5831, 'rebuilt_quoted': 4365, 'failed': 0} elapsed=41.9s
staged C:\LOCAL\DSHA\repo\engine\prebuilts\x86_64: libnode.so 140568104 bytes sha256=2f47aa129452e5e387d6d2e0f18e47d03531221555555cc9a70104ec1219005e; 93 headers
hello-addon (x86_64): 9784 bytes, sha256 3ab8e5e7348d6bd96c2033a69981e84d1763226344772c98179ab34ab76c6a30
[build] PASS (host-side)
```

wall ≈114s（02:13:00→02:14:54），rc=0。产物 sha256 不变（2f47aa12…）。

### 7.2 Run B · touch 源文件后重跑（02:15:10 touch `node_os.cc`，mtime 02:15:11 实测确认生效）

```
[  +31.1s] DONE counts={'ran': 0, 'skipped': 5831, 'rebuilt_quoted': 4365, 'failed': 0} elapsed=31.1s
[  +31.1s] ok[5960] sh-link elapsed=0.3s
staged C:\LOCAL\DSHA\repo\engine\prebuilts\x86_64: libnode.so 140568104 bytes sha256=2f47aa129452e5e387d6d2e0f18e47d03531221555555cc9a70104ec1219005e; 93 headers
```

wall ≈103s（02:15:10→02:16:53），rc=0。**touch 生效但 executor ran=0——被 touch 的 `node_os.cc` 没有触发重编译**。

### 7.3 判定（本卡真正的交付发现）

**executor 的重跑路径是「状态制 no-op 重跑」，不是 mtime 增量编译**：

- 两次跑次 executor `ran=0 / skipped=5831 / failed=0`——重建状态（`out/Release` 产物 + executor 状态文件）完整时，重跑**全部跳过**，无论源文件 mtime 是否更新；
- 源文件 touch（Run B 实测 mtime 02:15:11 生效）后重跑仍 ran=0 ⇒ 增量判定**不看源 mtime**，只看「目标产物 + 状态」是否齐全；只有 `--clean`（清 `out/Release` + 导出状态）或产物缺失才会全量/部分重编；
- 因此「x64 增量路径」的实测口径 = **no-op 重跑**：executor 31.1–41.9s、wall ≈103–114s（大头是 140MB stage 拷贝 + hello-addon 重编 + python 开销），产物 sha256 逐位不变（2f47aa12…），**确定性口径反而更强**（重跑连字节都不动）；
- arm64 的 t54「增量」同为此机制（commands=5968 全 ran=0，109.6s），两 ABI 口径一致——t54 的「增量」表述实为「无改动重跑」，本卡予以澄清；
- 代价：若改源码后想只重编受影响 TU，**当前脚本做不到**（会全 skip 或需 --clean 全量）；「快速迭代」的真实代价是每次全量 ≈55.5min（x64）。这是脚本能力边界，不是构建不确定性。

### 7.4 对 §5 判定的影响

无影响——§5「同源码状态逐位一致」由全量构建（t52/t55）与 no-op 重跑（t59）共同背书；§7 只是把「增量」的真实语义钉死：**状态制 no-op 重跑，产物字节级不变**。

### 7.5 后续（t61 补齐，2026-12-24 03:00–03:20）

§7.3 的「真实增量当前脚本做不到」缺口已由 **t61** 补齐：新增可选开关 `--incremental`（默认行为不变）——touch `node_os.cc` 后增量跑 **ran=1**（只重编受影响 TU）+ 重 ar/link，wall 89.8s，产物 sha256 与全量逐位一致（2f47aa12…）。详证见 **`t61-incremental.md`**（本目录）。
