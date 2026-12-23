# T001-RUNPATH-APP · app 私有目录（app_data_file 域）内 symlink × SELinux Enforcing 实测（t26）

## 1. 目的

t25 在 `/data/local/tmp`（tmpfs/shell 域）实测 symlink 候选 A Go，但真实 D-3 布局落在
`/data/data/<pkg>/files/engine/`（**`app_data_file` 域**）——SELinux 对应用私有目录内
symlink 的 `search` 权限由类型策略另定，tmpfs 结论不能直接迁移。本卡用最小 debuggable
APK（`com.dsh.t26`，`run-as` 可入）把 t25 的探针矩阵在**应用 uid + app_data_file 标签**
下重跑一遍，并同时定案 host2「`$ORIGIN` 不展开」与 t25 raw/05 的冲突（同一域内）。

## 2. 环境与产物

| 项 | 值 |
|---|---|
| APK | `spike/tools/t26-app/build/t26-test.apk`（99,876 B；sha256 `876BBC077BD1CFFE3F5681575A5E82E155744721C570845F92C9E1D899005DDB`；debuggable，双 ABI `libt26run.so` + `assets/probes/{arm64,x64}/`） |
| 设备 1 | `emulator-5554`（API 35，arm64 探针经 `libndk_translation` 译制执行） |
| 设备 2 | `emulator-5556`（x86_64 原生） |
| 环境三行（原样） | `getenforce` → `Enforcing`；`getprop ro.dalvik.vm.native.bridge` → `libndk_translation.so`；`getprop ro.dalvik.vm.isa.arm64` → `x86_64`（两机同） |
| 布局 | `/data/data/com.dsh.t26/files/engine` → symlink → `engine-a1b2c3d4e5f6a7b8/`（模拟 `<sha16>`），探针 `DT_RUNPATH=/data/data/com.dsh.t26/files/engine`（候选 A） |

## 3. 执行命令（节选；完整原文见 raw/）

```sh
adb -s <dev> install -r build/t26-test.apk
adb -s <dev> logcat -c
adb -s <dev> shell am start -W -n com.dsh.t26/.MainActivity   # onCreate: Java 侧提取探针 → native 建 symlink → dlopen 矩阵 → finish()
adb -s <dev> logcat -d | grep -E 'I T26|E T26'
adb -s <dev> shell 'run-as com.dsh.t26 ls -Z /data/data/com.dsh.t26/files/ ...'
adb -s <dev> logcat -b all -d | grep -i 'avc:.*denied'
```

## 4. 实测结果（两台 × SELinux Enforcing）

| 用例 | 5554（arm64 译制） | 5556（x86_64 原生） | 判定 |
|---|---|---|---|
| `symlink()` 创建 | `symlink created: …/engine -> engine-a1b2c3d4e5f6a7b8` | 同左 | ✅ |
| **RUNPATH 经 symlink（候选 A）** | `[test_symlink.so] PASS test_value=43` | 同左 | ✅ **app 域内跟随** |
| RUNPATH symlink＋尾斜杠 | `[test_symlink_slash.so] PASS test_value=43` | 同左 | ✅ |
| RUNPATH=`$ORIGIN/../engine` | `[test_origin.so] PASS test_value=43` | 同左 | ✅ **`$ORIGIN` 在 app 域同样展开**（与 host2「不展开」冲突定案：见 §6） |
| RUNPATH 直接版本目录（真对照，t29 补跑） | `[test_direct.so] PASS test_value=43`（两台，raw/06） | 同左 | ✅ **不经 symlink、直接指向真实版本目录同样可解析**——可加载性不依赖 symlink（见 §6） |
| RUNPATH 不存在目录（对照） | `[test_missing.so] FAIL dlopen failed: library "libdep.so" not found: needed by /data/data/com.dsh.t26/files/engine-a1b2c3d4e5f6a7b8/test_missing.so in namespace clns-7` | 同左 | ✅ 失败报文原文（`namespace clns-*` 为 app 链接器命名空间，与 tmpfs 的 `(default)` 不同） |

## 5. SELinux 现场

- **标签（`run-as ls -Z`，两机同形）**：`files/`、`engine`（symlink）、`engine-a1b2c3d4e5f6a7b8/`、全部探针
  均为 `u:object_r:app_data_file:s0:c212,c256,c512,c768`（5554）/ `:c240,…`（5556）——
  **symlink 与目标目录同标签、同 MLS 类别组**，无标签断裂。
- **AVC（`logcat -b all`）**：T26 窗口内 `avc: granted { execute } for
  path="/data/data/com.dsh.t26/files/engine-a1b2c3d4e5f6a7b8/test_symlink.so"
  scontext=u:r:untrusted_app:s0:c212,… tcontext=u:object_r:app_data_file:s0:c212,… tclass=file`
  （granted，含 `search`/`open`/`execute` 全链放行，无 denied）。
- **denied 检索**：两台 `avc:.*denied` 全为系统无关噪音（init 的 property/write、netd sysfs、
  system_server unix_socket getopt）——**零条涉及 untrusted_app×app_data_file×file 的 denied**；
  即 symlink 的 `search`/`read`/`open` 在 app 域未被拦。

## 6. 判定与遗留

- **候选 A 在 app 私有目录实测 Go**（两台、SELinux Enforcing、AVC granted、零 denied）——
  t25 §6 的未测面闭合，emulator 可验面内 D-3 装载布局（symlink + RUNPATH）不再有悬念。
  **但注意语义分层（t29 补跑真对照后校准）**：不经 symlink、直接指向真实版本目录
  （`test_direct.so`，raw/06）**同样 PASS**——**libnode 的可加载性不依赖 symlink**；
  symlink 的角色是**版本指针/切换回滚机制**（D2 整树切换时重指 `engine`），不是可加载性的
  必要条件。「bionic 跟随 symlink」的正证是三者合取：`test_symlink*.so` PASS ＋ raw/01
  `symlink created`（RUNPATH 物理上指向 symlink 路径）＋ `test_missing.so` FAIL
  （RUNPATH 解析失败时报 not found 且点名 needed-by 探针本体）。
- **`$ORIGIN` 冲突定案**：app 域内 `$ORIGIN/../engine` 同样 PASS——host2「`$ORIGIN` 不展开、
  只能固定绝对路径」**不适用于本探针的编译参数/此 bionic 版本**；runner 是否可用 `$ORIGIN`
  取决于 runner 自身构建（`DT_RUNPATH` 写入时的展开语义由 bionic 链接器在 dlopen 时完成，
  与域无关）。两条路径（固定绝对 RUNPATH + symlink / `$ORIGIN`）在 app 域均实测可用。
- **真机尚需验证的一条**：本卡全部证据来自**模拟器**（API 35，SELinux 策略集与真机同源
  但非同一；真机厂商补丁可能收紧 `app_data_file` 的 symlink `search`，也可能收紧直接目录
  的解析——两处都随真机复跑同一 APK 一并验证）。**真机上复跑同一 APK（`adb install` +
  `am start`）即闭合**——探针与 APK 已在仓内，真机一到即可执行，无需新开发。此条不预填 Go。
- **t29 自纠（一行）**：t26 的 `build.ps1:L50` 把 direct 变体拼成 `$runpath/engine-<sha>`
  （多套一层的不存在路径），其 FAIL 被错标为「证明经 symlink 走」——错因是把「变量名直译」
  当成「语义正确」，未回读 `build.ps1` 的拼接结果；t29 已改正构建（`$engineDir` 直指真实
  版本目录）并重跑两台（raw/06），旧 raw/01 保持历史原样。
- 未测项（诚实清单）：symlink 指向**跨 MLS 类别**目录（真机 app 迁移/备份恢复后标签漂移）、
  `current` 记录文件与 symlink 同目录的原子替换时序（属 T103 实现面）。

## 7. 归档

- 探针与 APK 构建：`spike/tools/t26-app/`（`build.ps1` 一键复现；JDK `C:\Users\ishan\tools\jdk21\…`、
  build-tools 37.0.0、platform android-37.2、NDK r30）
- raw：`raw/01`–`raw/05`（两台 T26 原文 / ls -Z / AVC denied 检索 / granted 样本 / 环境三行，
  历史原样不改）；`raw/06`（t29 真对照补跑：direct 变体 RUNPATH 改正后两台 PASS 原文）
- 结论入文：`docs/decisions/D-3-engine-delivery.md` §9.4
