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
**产物可得性三条通路代价账（重建 / 带外发布 / stripped+xz 入库，实测数字 + 提请推荐）**
在 [`spike/evidence/T001-X64-REPRO/README.md`](../spike/evidence/T001-X64-REPRO/README.md) §7（t56提请，结论归队长与用户）。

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
- `--incremental`（t61）：**真实 mtime 增量**——只重编「源（含头，dep 文件感知）比
  对应 `.o` 新」的任务，随后照常重跑归档/链接/生成。产物与全量构建**逐位一致**
  （确定性管线，回归断言见 `spike/evidence/T001-INCREMENTAL/`）。**开关默认关闭**：
  不加该参数时，维持既有的「状态制 no-op 重跑」（产物齐全即全跳过，与源 mtime 无关）。
  需要已完整构建过的工作目录；`--clean` 场景下该参数无意义（本就全量重建）。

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

## T001-X64 · 第二 ABI x86_64-linux-android

同一棵 Node v24.22.3 源码树（commit `e63cab040c09d43ceef8cb35508c40044614e906`）的第二
ABI 产物。`build-libnode.sh` 已 ABI 参数化，arm64 默认行为不变（单跑仍绿）。

### 一条命令重跑（第二 ABI）

```bash
./build-libnode.sh --abi x86_64          # 证据落 spike/evidence/T001-X64/
```

### ABI 差异表

| 维度 | arm64-v8a（T001） | x86_64（T001-X64） |
| --- | --- | --- |
| target triple | `aarch64-linux-android` | `x86_64-linux-android` |
| gyp target_arch / v8_target_arch | `arm64` | `x64` |
| 构建目录 | `.build`（`T001_WORK_DIR`） | `.build-x86_64`（`T001-X64_WORK_DIR`） |
| 证据目录 | `spike/evidence/T001/` | `spike/evidence/T001-X64/` |
| addon 产物 | `hello-addon.so` | `hello-addon-x86_64.so` |
| configure 差异 | — | 额外 `--cross-compiling`（x86_64 Android 与 Windows x64 主机同名
  CPU，不加会被 configure 误判为本地编译） |
| addon ELF machine | `AArch64` | `Advanced Micro Devices X86-64` |
| NDK 目标 API | `ENGINE_NDK_API=26`（不变） | 同左；APK 层 `APK_MIN_SDK=34` 是清单约束，
  与 native API 分离，绝不因 minSdk 抬高 NDK API |

### 发布口径（U-1，用户已拍板）

**arm64 与 x86_64 双 ABI 同为发布产物，同进首发 APK**（此前“x86_64 默认不入首发”的
口径作废）。两枚产物均已 staged：`engine/prebuilts/arm64-v8a/` 与
`engine/prebuilts/x86_64/`（均 gitignore），各自带 `SHA256SUMS.json`（94 文件口径 +
`elf_alignment` 自检：x86_64 三段 PT_LOAD `p_align` 全 16384，16 KiB 页对齐成立，
原始解析见 [`spike/evidence/T001-X64/runtime/x64-elf-alignment.txt`](../spike/evidence/T001-X64/runtime/x64-elf-alignment.txt)）。

### 设备侧实测（emulator-5554，x86_64 Android 15 原生执行）

x86_64 产物在 x86_64 guest 上是**原生执行，无 ndk_translation**，比 arm64 走翻译层的
链路干净。已实测（原始输出
[`spike/evidence/T001-X64/runtime/x64-addon-probe.out.txt`](../spike/evidence/T001-X64/runtime/x64-addon-probe.out.txt)）：

- `libc++_shared.so` + `libnode.so` dlopen（RTLD_NOW|GLOBAL）OK；
- `node::Start(argc=3)` 启动真实 node：`v24.22.3` / arch `x64` / platform `android` /
  modulesAbi `137` / napi `10`；
- addon `process.dlopen` OK，`exportKeys ["hello","version"]`，`hello()==world`，
  `version()=="napi 10"`，node::Start rc=0。

**范围与边界（如实）**：

1. `__android_log_print` 是 libnode.so 的唯一未定义符号且未版本化；模拟器 liblog.so
   只导出默认版本符号，dlopen 需 executable 级导出（`-rdynamic` + logshim）或
   `LD_PRELOAD` shim 才能加载——与 EMU-1 的翻译层坑同源，真机按 bionic 规则绑定，
   属模拟器口径。修复归 t9。
2. **addon 链接形态差异**：标准 Node addon（不 DT_NEEDED libnode.so，符号查找靠
   node 运行时全局作用域）在本模拟器镜像上 dlopen 失败（`cannot locate symbol
   "napi_create_function"`，尽管该符号在 libnode.so 动态表里是 GLOBAL DEFAULT），
   DT_NEEDED 形态 addon 全绿。真实 x86_64 设备上标准形态能否解析**未验证**，归
   S-2 真机项；证据见
   [`runtime/standard-addon-dlopen-scope.txt`](../spike/evidence/T001-X64/runtime/standard-addon-dlopen-scope.txt)。
3. 直接链接（DT_NEEDED libnode.so）的 runner 在模拟器上 main 前静默 segfault，
   归 t9 链接期修复。
4. **体积与耗时结论不写在本 README**：体积账与出包耗时由 t14/pack2（真实出包）
   统一出，本节只留指针，避免两处口径漂移。

arm64 基线回归（同镜像 ndk_translation 链路）复跑全绿：`hello()=world` /
`version()=napi 10` / rc=0（`runtime/arm64-addon-regression.out.txt`），基线
`libnode.so` SHA256 `0cde2414…30519c` 逐位未动。

## T001-L · 链接期修复：libnode 加 `-llog`、插件强制 `-lnode`、strip 实测

- **`-llog`（T001-L）**：基线 `libnode.so` 的 `DT_NEEDED` 只有
  `libc++_shared.so / libm.so / libdl.so / libc.so`，但 `__android_log_print`
  是未定义的 `R_AARCH64_JUMP_SLOT`，设备加载必须外挂 `liblogshim.so`。
  `libnode_exec.py` 的 `do_shlink` 现在默认追加 `-llog`（`LIBNODE_LINK_LOG=0`
  可复现旧链接做 CI 对照），链接后 `DT_NEEDED` 含 `liblog.so`，设备侧无需
  shim。**NDK 目标 API 保持 26**（`ANDROID_API` 与打包层 `APK_MIN_SDK=34`（D-11）
  依旧分离）。
- **新哈希走新目录**：重编产物不再等于 T001 原验收哈希 `0cde2414…30519c`。
  基线三件套已移入 `prebuilts/arm64-v8a/baseline/`（`libnode.so.baseline-0cde2414`
  等），新产物落 `prebuilts/arm64-v8a/` 并重新生成 TOC 与 SHA256SUMS.json。
  **T001 原验收哈希已被 T001-L 取代**（修复链接依赖属产物内容变更）。
- **strip 实测**：`LIBNODE_STRIP=1` 在 stage 后产出
  `prebuilts/<abi>/libnode.so.stripped`（`llvm-objcopy --strip-all`）用于体积
  账；staged `libnode.so` 本身保持未 strip，供崩溃栈解析。

### Android linker 下原生插件必须声明 libnode 依赖（给后来人）

原生 N-API 插件（hello-addon、M1 的 SQLite 等）链接时必须显式
`-L<engine prebuilts dir> -lnode`，产出后 `readelf -d` 必须含
`DT_NEEDED libnode.so`。否则插件带着未定义的 `napi_*` 导入出厂，设备侧
dlopen 失败，R4 探针（repo@1e0e26a）原文：

```
cannot locate symbol "napi_create_function"
```

`build-addon.ps1` 已把 `-lnode` 与 `DT_NEEDED libnode.so` 断言固化进构建，
x86_64 分支同样适用。

## 兼容边界与升级（PRD 参考）

- 升级目录结构（PRD §4.1）：`files/engine/<sha16>/`（`.installed` 最后写）+
  `<previous>` 保留 1 份 + `current` 指针 + `engine-staging` 原子移动；profile 与
  plugin-sources 不受升级影响。
- 升级流程 9 步与边界条件见 PRD §4.2；有任务不切换、低电 <15% / 存储 <200MB
  阻断、App 被杀幂等恢复。

## T102-PREP · 引擎出包脚本草案

> **状态：草案，只打通了“确定性打包器”和本机干跑。** 本机没有产出真实
> `engine.zip`；当前干跑件是合成引擎树 + S-1a 参考前端载荷，`releaseEligible=false`，
> 不可发布，也不可作为真机验收件。正式出包与发布的前置步骤见下面“执行边界”。

依据 [`dist-payload-plan.md`](dist-payload-plan.md) v1.0（D1/D2/D3），本轮新增：

| 文件 | 职责 |
| --- | --- |
| `engine/build-engine.sh` | 出包入口（Bash 包装 `engine-pack.mjs`）；`--dry-run-fixture` 本机试跑，`--release` 正式路径 |
| `engine/tools/dist-payload.mjs` | D1：把上游 `dist` 筛选成发布载荷（14 文件，排除 `.map`/预览等），计算 `dist-digest` / `dist-sha8` / artifact name，写 `dist-manifest.json` |
| `engine/tools/engine-pack.mjs` | 注入锚点包 → 校验台账/版本/prebuilts/dist → 确定性 ZIP → 自检 → manifest / 体积报告 |
| `engine/tools/make-dryrun-fixture.mjs` | 在 `out/engine-dryrun/` 生成合成引擎树、参考 dist bundle 与台账报告拷贝；只写 gitignore 的 `out/`，不碰 `engine/prebuilts`、`js/patches` |
| `.github/workflows/release-engine.yml` | `ledger` / `build-dsh-web-dist` / `build-engine` / `publish` 四个 job 的骨架；未实现的两处用故意失败的 TODO 占位 |
| [`spike/evidence/T102-PREP/`](../spike/evidence/T102-PREP/README.md) | 本机干跑、独立校验、负例与未执行边界的记录 |

### 设计与产物

- **D1（零补丁注入）**：出包时把筛选后的真实前端 `dist/**` 写入一次性引擎树的
  `node_modules/@deepseek-ai/dsh-web-frontend/dist/`，同时生成只含元数据的
  `package.json`（版本、`exports` 含 `./package.json` 与 `./dist/*`）。
  `js/patches` 不改一字。写入前做 `realpath` 越界检查；锚点已存在且内容不同就
  拒绝覆盖（不覆盖上游可能自带的包）；重复运行同内容则幂等跳过。
- **D2 边界**：本脚本只产出可校验的整树归档与摘要，是安装器的输入。
  `files/engine-staging` → `files/engine/<sha16>` 的整树一次 `ATOMIC_MOVE`、
  `.installed` 最后落盘、`current` 切换、`<previous>` 保留都发生在 Android
  安装侧，**不在本脚本内，也未在本机验证**。
- **D3**：见下面工作流。出包 job 只消费上游 dist job 的 outputs/artifact，
  不再做前端构建。
- 成功产出 5 个文件：`engine.zip`、`engine-manifest.json`、`engine.sha256`、
  `engine-size-report.json`、`engine-size-report.md`。它们均无时间戳和绝对路径。

**确定性口径**（同一 Node/zlib 实现内；跨 zlib 版本未作承诺）：

- 条目按 ZIP 内路径的 UTF-8 字节序升序，不含目录条目；路径重复即失败。
- 固定 `mtime=1980-01-01 00:00:00`（DOS `0x0021/0x0000`）、Unix create system、
  权限 `0100644`、UTF-8 flag `0x0800`、无 extra/comment、ZIP32（不支持 ZIP64）。
- 每条先以 zlib level 9 / memLevel 8 / windowBits 15 尝试 deflate；压缩后不更小
  则 store。CRC32 自行计算，封包后立即用内置解析器逐条回读校验。
- `engine-manifest.json` 记录：引擎版本、dsh 候选版本、Node 版本/commit、ABI、
  `nodeAbiTag`（`<abi>-<nodeVersion>` native 产物标签，plan.html:326）、`format`
  （`engine-zip-1`）、`keyId`（T501 签名密钥 id；release 模式必须由
  `ENGINE_SIGN_KEY_ID` 注入、缺失即失败，干跑固定 null）、
  `engineSha256`/`engineSha16`（prebuilts 清单规范行 + 注入后的 dist 文件清单
  规范行的 SHA-256，取前 16 位作目录指纹草案）、台账结论、`dist` 的 sha256/
  sha8/artifact/upstreamCommit/文件清单、`libnode.so` 的 sha256/字节数与 TOC
  摘要、`SHA256SUMS.json` 清单聚合摘要、payload 规范清单摘要、归档哈希与体积。
- payload 规范行：`<文件 sha256>  <字节数>  <node_modules/… 路径>\n`，汇总后
  再取 SHA-256 即 `payload.digest`。体积报告按前端 dist 增量 / 其余载荷切片，
  并按 npm 包聚合并按写入归档的 record 字节降序给出明细。

### 本机已实测：干跑与门禁

环境：Windows x64、Node v24.22.3（`NODE` 指向便携 node.exe）、Git Bash 5.3.20。
在仓库根目录执行（路径按本机调整）：

```bash
export NODE="/c/.../node/bin/node.exe"
"$NODE" engine/tools/make-dryrun-fixture.mjs --out out/engine-dryrun-fresh
bash engine/build-engine.sh --dry-run-fixture --allow-reference-dist \
  --engine-tree out/engine-dryrun-fresh/engine-tree \
  --dist-bundle out/engine-dryrun-fresh/inputs/web-dist \
  --ledger-report out/engine-dryrun-fresh/inputs/engine-upgrade-report.json \
  --expected-dsh-version 0.3.0-rc.4 --engine-version 0.0.0-dryrun \
  --expect-dist-digest 287aa4e571de298d2e14e14025e1fb4d9df9bee874c61d47edefae2789cbf5c2 \
  --expect-artifact-name web-dist-0.3.0-rc.4-287aa4e5 \
  --out out/engine-dryrun-fresh/result
```

（夹具只读拷贝本机已有的 `repo/out/engine-upgrade-report.json`；干净检出需先用
台账工具 `--write-report` 生成该报告，否则夹具报缺报告。`--out` 必须位于仓库
`out/` 下。全新目录从零生成夹具再打包，与已有目录的归档哈希逐字节相同；直接调用
`node engine/tools/engine-pack.mjs` 与经 `build-engine.sh` 两种入口结果也相同。）

以下均为**合成夹具**实测值，不是实际引擎体积预估。唯一真实的是注入的
前端参考 dist 切片（由 `repo/engine/web-dist` 只读筛选）与 libnode 预编译产物
的清单复核（93 个文件 / 140,930,456 B，逐文件通过；`libnode.so` 只读校验）。

| 产物 / 指标 | 实测 |
| --- | --- |
| `engine.zip` | **511,321 B**，sha256 `967efffcc920aedb47e2805409e74d6362414f21c724cd7bfbb1be9b71f85def`（`sha256sum -c engine.sha256` OK） |
| `engine-manifest.json` | 4,997 B，sha256 `2da6f2a3e29cb634195292ba3fe6e594ee0fe5bdfe6f6f1cd2b525d4ed245d33` |
| `engine-size-report.json` / `.md` | sha256 `626f2879…f57fd50` / `151d4929…96877f`（完整值见证据） |
| manifest 身份字段 | `profile=dry-run-fixture`、`releaseEligible=false`、engine `0.0.0-dryrun`、dsh `0.3.0-rc.4`、Node `v24.22.3`、ABI `arm64-v8a`；`engineSha16=9d95e038f53a9bbf` |
| dist（真实 S-1a 参考载荷） | 14 文件 / 857,748 B / sha256 `287aa4e5…9cbf5c2` / sha8 `287aa4e5`；artifact `web-dist-0.3.0-rc.4-287aa4e5`；upstreamCommit `s1a-worktree-dirty-287aa4e5` |
| libnode.so（真实预编译产物，只读） | 138,701,472 B，sha256 `0cde2414d82e53822e93db7ed3f48f81797a4ae80d2039479294a786dd30519c`；TOC sha256 `4c25d5d5…d44788a7` |
| payload 清单 | 31 文件 / 940,027 B；规范清单摘要 `fe36a81f2402f97dfd56ec966d16c049fa5d18332e485e6c4f74f357a9fd394c` |
| 体积 | 原始 940,027 B → 归档 511,321 B，节省 45.61%，归档/原始 0.5439；deflate 25 条、store 6 条；local 508,073 B + central 3,226 B + EOCD 22 B |
| 前端 dist 切片 | 原始 857,748 B → 压缩流 498,990 B → 写入归档的 record 500,419 B；其余 17 个合成/载荷文件仅占 7,654 B |
| artifact 命名 | `engine-dryrun-fixture-9d95e038f53a9bbf`（干跑专用前缀，避免被误当成发布件） |

**独立校验与负例**：生成用 `packZip` 之外的 Python 标准库 `zipfile` 重新打开
归档，31 条 `testzip()=None`、CRC 全对、顺序/时间/权限/flag 全符合上述口径、
无 `.bin`、无 `.map`/`preview`；输出 `EXTERNAL VERIFY PASS`。负例全部以退出码 1
失败且不留下 `engine.zip`：期望 dist 摘要不符、artifact 名不符、upstream
commit 不符、`--release` 与 `--allow-reference-dist` 混用、台账候选与期望版本
不符、篡改 dist 某文件、锚点已有不同内容（sentinel 原样保留、无注入临时目录
残留）、引擎树含 `.bin` shim。详见证据记录。

**台账门禁仍通过**：本机在无外网时用已缓存的 tarball 复跑

```powershell
$env:PATH += ';C:\Program Files\Git\usr\bin'   # 仅补 GNU patch；tar 用 Windows 自带 bsdtar
node tools/dsh-upgrade-ledger.mjs --candidate 0.3.0-rc.4 --base 0.2.2-rc.5 --offline
```

退出码 **0**：`PASS candidate=0.3.0-rc.4 applies=16 drift=0 broken=[] known=[]
retired=7 指南缺判定=0`。不带 `--write-report`，不改台账、指南判定、补丁、
`docs/`；`git status -- js tools` 无改动。注意在 Git Bash 里把 `/usr/bin`
放在 `tar` 前面会因路径被当远程主机而取样失败（假 BROKEN），这是本机验证
口径的环境问题；CI 在线跑时按现有台账工作流执行。

### `release-engine.yml` 骨架

| job | needs | 输入 → 输出 | 状态 |
| --- | --- | --- | --- |
| `ledger` | — | 严格台账（无 `--allow-known`）→ artifact `ledger-report`、output `target-version` | 复用现有台账工具；本机离线已验证等价门禁 |
| `build-dsh-web-dist` | — | 锁定 commit 构建上游 → artifact `web-dist-<ver>-<sha8>`、outputs `artifact-name` / `dist-digest` / `dist-sha8` | 命令取自 S-1a 实测顺序；**未在 Linux runner 实跑** |
| `build-engine` | `ledger`, `build-dsh-web-dist` | 按上游 outputs 下载 dist/报告 → `--release` → artifact `engine-<ver>-<sha16>` 与 `engine-sha256` / `engine-sha16` / `engine-version` / `dist-digest` | 已接线（t2）：T001 预编译清单门禁 + T102 真实装配实跑通过，本机产出真实 engine.zip（177,886,961 B，sha256 `a879cd3c…3ea43b`） |
| `publish` | `ledger`, `build-dsh-web-dist`, `build-engine` | 仅 `inputs.publish == true` 时进入；下载两个 artifact | 已接线（t3，`engine/tools/publish-engine.mjs`）：持久归档（engine 证据文件 + dist tar.gz 保留最近 4 版）→ `engine-latest.json`（PRD §7.3）→ Ed25519 签名（壳口径：去 sig 规范化 JSON + epoch 毫秒 publishedAt）→ GitHub Releases 上传（zip / 清单 / sha256 sidecar / dist tar.gz，tag 必须已存在，大资产走 curl）。**2026-12-28 演练**：throwaway 密钥签名 + 真实上传 release `engine-v0.3.0-rc.4`（id=500609650）四资产 state=uploaded，上传后清单按壳口径独立验签 PASS；仓库已按用户拍板转 public（未认证下载 URL 302→200，release 页面 200，D-7 分发口径成立）。生产私钥托管待用户拍板（Q-3） |

job 之间只传 artifact 名、摘要和版本，避免把 `dist` 再打包一层或重复构建。
`build-engine` 通过 `--expect-dist-digest` / `--expect-artifact-name` /
`--expect-upstream-commit` 对下载所得重新计算并核对；`--release` 拒绝 dirty
commit、`--allow-reference-dist`、缺失或格式非法的显式引擎版本以及不匹配的
Node/ABI。工作流已用 js-yaml 做结构解析（jobs、needs、outputs 引用无悬挂），
尚未在 GitHub Actions 实跑，也未跑 actionlint。S-1a 的 Windows 实测脚本
`build-web-runner.mjs` 未入仓，工作流按上游标准 `pnpm run build:web` 写骨架；
若 Linux 干净 runner 有差异，属正式 T102-CI 的适配项，不能用 S-1a dirty
产物冒充 CI 构建。

### 执行边界：现在能做什么、什么只属于真机前/真机

| 阶段 | 步骤 | 现在的事实 |
| --- | --- | --- |
| 本机即可执行 | 生成合成夹具、干跑打包、清单/哈希/体积校验、独立解包校验、负例、离线台账门、YAML 静态结构检查 | **已执行并通过**（上节）；产物只在 `repo/out/`，gitignore，不提交 |
| 真机之前（CI/构建机）必须完成，当前不可执行或未打通 | ① T001 预编译产物受控归档并在干净 runner 取回到 `engine/prebuilts/arm64-v8a`；② 固定上游 commit 的 Linux `build-dsh-web-dist` 实跑并确认 14 文件清单；③ T102 真实装配一次性引擎树（正式依赖安装、补丁、内联、剪掉 `.bin`/符号链接、断言上游未预置前端锚点）；④ 真实 `--release` 打包 + T501 发布签名 | 工作流骨架已留位；①③④ 当前故意失败。**没有真实引擎 zip、没有发布、没有签名密钥**。这些不能拿合成夹具代替 |
| 只有真机/Android 模拟器才可验证 | adb 推送/解压归档、`.installed` 最后写、`engine-staging` 整树 `ATOMIC_MOVE` 到私有 `files/engine/<sha16>`、切换 `current` 与回滚、WebView 冷启动加载、`libnode.so` dlopen 与实际调用 | **均未执行**，不属本打包脚本；本机仅有 host 侧归档/清单校验。libnode 的 Windows host 侧预编译验证仍以 T001 证据为准 |

### 已知限制（草案）

- ZIP32：条目数 >65,535 或偏移/大小超 4 GiB 直接报错，不会悄悄截断；整个载荷
  驻留内存，真实引擎的规模/内存表现未测。当前只实跑 31 文件的合成夹具，不能
  把 511 KB/45.61% 外推为实际压缩率。
- 打包器拒绝任何符号链接/特殊文件与 `.bin` shim；正式装配必须先把 npm 生成
  的 `.bin` 剪掉，不能指望打包器替你清理。
- 跨 Node/libz 版本的 deflate 字节级可复现性未验证；同机全新夹具、直接 Node
  与 `build-engine.sh` 两条路径的 `engine.zip`/manifest/报告哈希一致。
- `SHA256SUMS.json` 仍由 T001 产出；本脚本只读复核并记入 manifest，不改
  prebuilts。真实 `engine.zip` 生成、Linux CI、T501 与真机运行分别由后续任务
  闭合。

## T501-PROD · 发布清单已换生产签名（2026-12-28）

release `engine-v0.3.0-rc.4`（lynch-liu/DSHA，已公开）上的 `engine-latest.json`
资产已从 throwaway 签名件替换为**生产签名件**（keyId `dsh-prod-20261228`，
公钥在 `engine/trusted-keys/dsh-prod-20261228.json`，私钥托管在用户侧）：

- 本地源文件 `repo/out/release/engine-latest.json`（队长用生产密钥重签，壳口径
  规范化自验通过）。
- 替换流程：GET release 找到旧资产 id=957499694 → DELETE → curl PUT 上传新件
  （Content-Type `application/octet-stream`）→ 新资产 id=958515807，size=1012 B。
- 未认证下载回来与本地文件**逐字节一致**（sha256
  `3e506966b0a673b65580d1cd358551686814faa1bd46c92ab2fa5ef783f36d91`，与 GitHub
  上报 digest 一致）。
- 用生产公钥按壳口径（canonicalWithoutSig：去 sig、键名字典序、紧凑、
  null/空串剔除、publishedAt epoch 毫秒）验签 **PASS**。
- zip 与其他资产（sidecar / dist tar.gz）**未动**，只换 manifest。验证脚本：
  `engine/tools/verify-prod-manifest.mjs`。ledger 记录见
  [`spike/evidence/T501-PUBLISH/README.md`](../spike/evidence/T501-PUBLISH/README.md)。
