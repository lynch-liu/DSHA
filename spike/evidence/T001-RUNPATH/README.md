# T001-RUNPATH · DT_RUNPATH × engineDir hash 后缀冲突：symlink 跟随性设备实测（t25）

## 1. 目的

D-3 已拍板首发引擎内嵌 APK；定稿 D2 要求 `files/engine/<sha16>/` 整树原子切换/回滚。而 runner（`node-runner`）的 `DT_RUNPATH` 只能写**固定绝对路径**、且 host2 实测 `$ORIGIN` 在 ndk_translation 下不展开——若 engineDir 带版本 hash 后缀，RUNPATH 与原子切换直接相冲。本卡用**可控最小实验**在模拟器上真跑 symlink 跟随性（含 SELinux 两态、native bridge、原子切换演示、失败报文原文），判定三候选（A symlink / B 每版重编 runner / C `LD_LIBRARY_PATH`+unsafe-dlopen）哪个保住原子性。**不许纸面拍**——全部结论来自下表实测。

## 2. 环境

| 项 | 值 |
|---|---|
| 设备 1 | `emulator-5554`（Android API 35，x86_64 宿主跑 arm64 翻译） |
| 设备 2 | `emulator-5556`（同镜像，x86_64 原生） |
| `ro.dalvik.vm.native.bridge` | `libndk_translation.so`（两机同） |
| `ro.dalvik.vm.isa.arm64` | `x86_64`（arm64 代码翻译执行） |
| SELinux | `Enforcing`（对照 `Permissive`） |
| 工具链 | NDK r30 clang（`--target=aarch64-linux-android26` / `x86_64-linux-android26`） |
| 探针 | `dep.so`（`dep_value()=42`）＋ 四个 `test_*.so`（`DT_NEEDED libdep.so`，RUNPATH 各不同）＋ `rp_runner`（dlopen+dlsym+调用，打印 PASS/FAIL 与 `dlerror()` 原文） |

RUNPATH 原始串（`llvm-readelf -d`，`raw/06`）：

```
0x000000000000001d (RUNPATH)  Library runpath: [/data/local/tmp/rp_test/engine]        ← symlink 候选 A
0x000000000000001d (RUNPATH)  Library runpath: [/data/local/tmp/rp_test/engine/]       ← 尾斜杠变体
0x000000000000001d (RUNPATH)  Library runpath: [/data/local/tmp/rp_test/engine-a1b2c3d4e5f6a7b8] ← 直接对照
0x000000000000001d (RUNPATH)  Library runpath: [$ORIGIN/../engine]                    ← $ORIGIN 变体
```

## 3. 执行命令（节选；完整输出见 raw/）

```sh
# 设备侧布置（两台各做一次）
mkdir -p /data/local/tmp/rp_test/engine-a1b2c3d4e5f6a7b8     # 版本化目录（模拟 <sha16>）
tar -xf t25-arm64.tar -C /data/local/tmp/rp_test/engine-a1b2c3d4e5f6a7b8
ln -s engine-a1b2c3d4e5f6a7b8 /data/local/tmp/rp_test/engine   # 候选 A：engine → <sha16>
chmod 755 rp_runner *.so   # adb push/tar 不保留 exec 位，必须补

# 矩阵
cd /data/local/tmp/rp_test/engine-a1b2c3d4e5f6a7b8 && ./rp_runner ./test_direct.so
cd /data/local/tmp/rp_test/engine-a1b2c3d4e5f6a7b8 && ./rp_runner ./test_symlink.so
setenforce 0 / setenforce 1 后重跑 symlink 用例
ln -sfn engine-e5f6a7b8c9d0e1f2 /data/local/tmp/rp_test/engine   # 原子切换演示
```

## 4. 实测结果（两台 × 多用例）

| # | 用例 | 5554（arm64 翻译） | 判定 |
|---|---|---|---|
| 1 | RUNPATH=直接版本目录（对照） | `PASS test_value=43` rc=0 | ✅ 基线成立 |
| 2 | **RUNPATH=经 symlink 的 `engine`（候选 A）** | `PASS test_value=43` rc=0 | ✅ **symlink 跟随** |
| 3 | RUNPATH=symlink+尾斜杠 | `PASS test_value=43` rc=0 | ✅ |
| 4 | RUNPATH=不存在目录（失败报文） | `FAIL dlopen: dlopen failed: library "libdep.so" not found: needed by /data/local/tmp/rp_test/engine-a1b2c3d4e5f6a7b8/test_missing.so in namespace (default)` rc=1 | ✅ 报文原文留档（命名空间 default，链接器错误可解析） |
| 5 | SELinux=Permissive 重跑 #2 | `PASS test_value=43` rc=0 | ✅ |
| 6 | SELinux=Enforcing 重跑 #2 | `PASS test_value=43` rc=0 | ✅ **两态一致，SELinux 不挡 symlink RUNPATH** |
| 7 | **原子切换演示**：symlink v1→v2 后新进程重跑 #2 | `PASS first=44 second=44`（v2 的 dep 返回 43→44） | ✅ **新解析跟随切换**；同进程双 dlopen `same_handle=yes`（引用计数语义，已驻留不受切换影响） |
| 8 | RUNPATH=`$ORIGIN/../engine` | `PASS test_value=43` rc=0 | ✅ 本机 bionic（API 35，翻译开启）下 `$ORIGIN` **正常展开**——host2「不展开」结论不适用于此布局/此 build，runner 编译参数决定 |
| 9 | 5556 x86_64 原生重跑 #2 | `PASS test_value=43` rc=0 | ✅ 原生（非翻译）同样跟随 symlink |

## 5. 判定

- **候选 A（`files/engine/engine` → `files/engine/<sha16>` symlink + runner DT_RUNPATH 指 symlink 路径）：Go。** symlink 在 DT_RUNPATH 中被跟随（两 ABI、SELinux 两态、翻译/原生四种组合全 PASS）；原子切换后新 dlopen 立即解析到新版本目录，同进程已驻留库不受影响——**原子性语义保住**，与 D2 整树切换兼容。
- **候选 B（每发布重编 runner）：不需要。** A 已实测等价且零重编成本；B 只在 RUNPATH 无法含 symlink 时才必要，本环境不成立。
- **候选 C（`LD_LIBRARY_PATH` + unsafe-dlopen）：不采纳。** 无需 unsafe dlopen 即可达成；且引入进程级环境变量状态，违背「壳不传新环境变量」的 D1 边界。
- **附带发现**：`$ORIGIN` 在本机（API 35 + libndk_translation）实测**可用**。若最终布局让 runner 与 libnode 同目录（都在 `<sha16>/` 内），`DT_RUNPATH=$ORIGIN` 直接免 symlink；若 runner 固定在 `files/engine/node-runner`，则 `$ORIGIN/../engine` + symlink 同样实测通过。**布局二选一，实测都通**——T103/T301 落地时按壳的目录设计定其一即可，约束是 runner 与 engine 目录的相对位置固定。

## 6. 遗留

- 本实验用最小 `dep.so` 而非真 `libnode.so`（116MB）——DT_RUNPATH 搜索语义与库大小无关，结论可迁移；真 runner×真 libnode 的端到端复证留 S-2/t10 既有链（已绿）。
- SELinux 类型策略（`apk_data_file`/`app_data_file` 对 symlink 的 `search` 权限）未在真实应用沙盒目录复测——`/data/local/tmp` 是 `tmpfs` 域。**真机/app 沙盒内 symlink 的 SELinux 放行需 T103 落地时实测**（本卡不冒充已测）。
- 失败报文原文：`dlopen failed: library "libdep.so" not found: needed by … in namespace (default)`——T103 诊断文案可直接引用此格式。

## 7. 归档

- 探针源码与构建：`repo/out/t25-runpath/`（gitignore scratch；dep.c/test.c/runner.c/runner2.c + 编译命令在 README §3）
- raw：`raw/01`–`raw/06`（矩阵与报文原文）
- 结论入文：`docs/decisions/D-3-engine-delivery.md` §9；D1 口径入 `engine/dist-payload-plan.md` §3
