# T103 · engine.zip 运行时安装矩阵（t30，2026-12-23）

## 目的

在**应用进程**（非 shell 域）里实测「engine.zip 运行时解包安装 + current 指针切换 + 崩溃半态恢复」四类时序，产出 T103 落地口径：指针文件位置与格式、原子切换机制、symlink 选型、残留处理、半态恢复判定。设备：两台模拟器（emulator-5554 / emulator-5556，均为 x86_64 应用进程；arm64-via-translation 的引擎加载属 S-2-EMU 范围，本卡不测）。

## 环境

- 宿主：Windows 11，i7-10700KF；模拟器 x86_64（VT-x 软件回退档，见 EMU-1 证据）
- NDK r30（JDK 21，build-tools 37.0.0，platform android-37.2）
- 引擎产物：**真件** `repo/out/t10/zip/engine.zip`（24,108,644 B，SHA256
  `22ADA28D0F500F2BBDB7F81A462261839DB5469AB8941E4E1D8F1C802F8800BB`，3260 文件）；
  libnode 取 `repo/engine/prebuilts/x86_64/libnode.so`（140,568,104 B，与 zip 内同源）
- APK：`spike/tools/t103-install/build.ps1` 产出（debuggable，`com.dsh.t103`，
  仅含 `libt103inst.so`，libnode/libc++ **不内嵌**——解包侧原型，走 preload 通道，见下）

## current 指针口径（本卡定稿）

| 项 | 口径 |
|---|---|
| 位置 | `files/engine-current`（app 私有目录，app_data_file 域） |
| 内容 | engine.zip SHA256 前 16 个 hex 字符（如 `22ada28d0f500f2b`），无换行容忍（读时 trim） |
| 原子写 | tmp 文件 + write + fsync + rename 覆盖 + 目录 fsync（write_current，无 rename 语义歧义） |
| 加载路径 | `files/engine` → **symlink** → `files/engine-<sha16>`（D2 兄弟目录布局） |
| 安装序列 | staging=`files/engine-staging/<sha16>` → 解包全部文件 → rename 到 `files/engine-<sha16>` → 写 `.installed` → native finishInstall（write_current → repoint symlink → GC） |
| GC | 保留 current + previous，删其余 `engine-*`；staging 残留每次安装前清 |

## symlink 选型（候选 A，理由）

D-3 §9 实测结论：runner DT_RUNPATH 固定绝对路径，`$ORIGIN` 展开不通用，三候选里只有
**A（symlink 版本指针）**能保住「engineDir 带版本 hash + 原子切换」。本卡两处补证：
1. app 沙盒 SELinux Enforcing 下 symlink 可加载（t26/t29 证据链，app_data_file 域
   symlink PASS、ls -Z 同标签无断裂）；
2. 本卡 symlink 漂移自愈实测：`BOOT: symlink drift (->engine-nope), healing ->
   engine-22ada28d0f500f2b`（H2 注入后下一启动自动修复）。

## 四类时序实测（两台模拟器同矩阵，APK SHA256 `92D6B24A…`）

| # | 场景 | 5554 | 5556 | 关键日志（原文见 raw/t30-*.txt） |
|---|---|---|---|---|
| 1 | 首启解包 v1（3260 文件） | PASS | PASS | `install: engine.zip sha256=22ada28d… sha16=22ada28d0f500f2b` → renamed → current → symlink consistent |
| 2 | boot v1（dlopen 校验） | PASS* | PASS* | `BOOT: current=22ada28d0f500f2b dir exists` + `symlink consistent` + VERIFY（见下方根因链） |
| 3 | 切换 v1→v2 | PASS | PASS | `SWITCH: current+symlink -> 9ac34ed42c9998ff (prev=22ada28d0f500f2b)` |
| 4 | 回滚 v2→v1 | PASS | PASS | `SWITCH: current+symlink -> 22ada28d0f500f2b (prev=9ac34ed42c9998ff)` |
| 5 | 崩溃半态：mid_unpack SIGKILL | PASS | PASS | `install: KILLPOINT mid_unpack reached (3 files written) -> SIGKILL`；残留仅 staging 部分目录 + 旧版本目录，current/symlink 未动；**注意 ActivityManager 会自动重启被 kill 的安装进程（kill 风暴，每 ~150ms 一轮，直到安装窗口结束）——生产实现需 boot 时检测「安装中」标记并中止/续传** |
| 6 | 崩溃半态：H1 current 指向不存在目录 | PASS（正确判死） | PASS | `BOOT: current sha=deadbeefdeadbeef -> engine dir missing: DETERMINISTIC FAILURE`（原型无 assets 回退，生产按 D-3 走内置兜底） |
| 7 | 崩溃半态：H2 symlink 悬空 | PASS（自愈） | PASS | `BOOT: symlink drift (->engine-nope), healing -> engine-22ada28d0f500f2b` |
| 8 | 崩溃半态：after_current（current 已写、symlink 未 repoint） | PASS（自愈） | PASS | 残留：current=v2、symlink→v1；下一启动 repoint 到 current 指向的 v2 |
| 9 | 恢复重装 v2 + boot | PASS | PASS | 重装后 current/symlink/VERIFY 全绿；`ls -Z`：`u:object_r:app_data_file:s0:c213,c256,c512,c768 files/engine-current` |

\* VERIFY 的 dlopen 校验在**根因链修复后**全绿（见下）；修复前的失败现场已留档
`raw/01-libcpp-not-found-before-fix.txt`。

## dlopen 根因链（本卡最有价值的实测）

libnode.so（`repo/out/t10/apk-embed-dual/lib/x86_64/libnode.so`，与解包件同字节）的
DT_NEEDED = `libc++_shared.so, libm.so, libdl.so, libc.so`（llvm-readelf，无 RUNPATH）。

**第一层失败**（修复前，两台×多场景）：`library "libc++_shared.so" not found:
needed by …/engine-22ada28d0f500f2b/libnode.so in namespace clns-7`。
- 区分性证据 1（nativeLibraryDir 侧）：`ls /data/app/~~*/com.dsh.t103-*/lib/` =
  **只有 libt103inst.so** —— 本原型 APK 按设计不内嵌 libc++_shared.so/libnode.so
  （解包侧原型），所以「APK 内嵌缺失」不是本用例的成因；
- 区分性证据 2（解包侧）：`ls files/engine-22ada28d0f500f2b/` 实证 libc++_shared.so
  9,091,400 B 在位；
- 结论：**preload 通道成立但作用域不对** —— dlopen-by-path 注册的库落在 clns-*
  命名空间可见，但默认 RTLD_LOCAL 使符号不进全局作用域，libnode 的 DT_NEEDED 解析
  看不到它。修复 = preload 改 `RTLD_GLOBAL|RTLD_NOW`（`raw/02-fix-channels.txt`）。

**第二层失败**（第一层修复后）：`cannot locate symbol "__android_log_print"
referenced by …/engine-22ada28d0f500f2b/libnode.so`。
- 根因：t10 构建的 libnode.so **没有 DT_NEEDED liblog.so**（t15/t9 的构建有，
  见 docs/RUNBOOK-device.md:L682）——引擎构建侧回归，应用进程 DT_NEEDED 解析
  拿不到 `__android_log_print`；
- 原型 workaround：preload `/system/lib64/liblog.so`（进程内已映射，幂等）+
  RTLD_GLOBAL；
- **生产修复在引擎构建侧（link -llog），已回报队长**——这条不是 spike 侧能关的。

与 docs/RUNBOOK-device.md:L685 的关系：本用例**印证**了既有打包断言（APK 内嵌
libc++_shared.so 的生产通道），并**新增**一条 spike 侧约束——解包侧 preload 必须
`RTLD_GLOBAL`（否则同一句报文）。RUNBOOK 的 L685 断言不变（生产走内嵌通道，
不需要 preload）。

## U-3（不预设）

解包通道对 stored/deflated 条目一视同仁（ZipInputStream 直解），不依赖
AAB per-abi split（U-3 候选 C）或 stored 单 ABI（候选 A）的装配结论；两条通道
产出的 zip 都能被本矩阵消费。

## 遗留

1. ActivityManager 自动重启 kill 掉的安装进程（kill 风暴）——生产安装器需要
   「安装中」持久标记 + 启动时检测（本卡以 30s 窗口规避，未实现标记）；
2. t10 libnode 缺 DT_NEEDED liblog.so——引擎构建侧待修（见上）；
3. 本卡全部在 x86_64 应用进程；arm64-via-translation 的引擎加载（真 libnode
   经 libndk_translation）属 S-2-EMU，本卡不覆盖；
4. GC 保留 previous 一版；多版本回滚窗口生产按 D-3 调。

## 命令

```
powershell.exe -NoProfile -ExecutionPolicy Bypass -File build.ps1     # 产 APK
powershell.exe -NoProfile -ExecutionPolicy Bypass -File run.ps1 -Device emulator-5554 -Abi x64 -RawDir <raw>
# 同款对 emulator-5556
```
