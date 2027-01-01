# proroot 组 · 驱动待补键清单（T-M43-1 → T-M43-3 交接说明）

> spec-writer 交付（T-M43-1，spec 先行）；framework-engineer 按本清单回填驱动（T-M43-3，参照 M4.1 execwall 增量先例：只增不改）；队长汇总后回填。
> 配套 spec：`specs/proroot/proot-runtime-001.yml`（PROOT-RUNTIME-001）、`specs/proroot/proot-rootfs-001.yml`（PROOT-ROOTFS-001）。

## 一、可复用现有键（无需改动）

| 键 | 落点 | 说明 |
|---|---|---|
| `pm_clear_then_launch` | real.mjs:408 | R7 门控冷启，两用例 s1 |
| `wait_for: engine_listening` | emulator.mjs:723 | 两用例 s2（spec 口径兼容写法） |
| `exit_code` | real.mjs L5_KEYS:266 | RUNTIME-001 s6（复用；语义=proot rc 透传 guest exit，期望 42） |
| `logcat_no_eacces` / `logcat_no_permission_denied` | real.mjs L5_KEYS:254/260 | 两用例 FORCE_INTERP 路线证据（grep 无匹配语义） |

## 二、待补 action 键

### `proot_launch`（两用例共用；DeviceShell.prootLaunch 的驱动词面）

params：
- `action: proot_launch`
- `binary: proot_dynamic` — 动态形态 proot（DT_NEEDED=libc.so+libtalloc.so，走 /system/bin/linker64；FORCE_INTERP 启动：execve 真实 linker64，argv=[interp, guest argv...]；PROVENANCE 沿用 spike 口径：termux/proot v5.1.107.99 + talloc 2.3.1 + NDK r30 android-26）
- `guest_cmd` — rootfs 内 guest 命令（如 /bin/argvprinter、/bin/dash）
- `args[]` — guest argv 透传（argv[0] 保真；额外解释器侧参数 one-slot shift 由壳层处理）
- `env{}` — 可选，透传给 guest 的环境变量（ROOTFS-001 s7 用）
- `rootfs_dir` — rootfs 落点（默认 `files/dsh-home/rootfs`；build-engineer 解压路径须与此一致）
- `timeout_ms`

返回 data：`{ exit_code, argv_line, guest_output }`（guest_output 供 guest_output/env_passthrough 断言读取）。

### `proot_rootfs_extract`（ROOTFS-001 s3）

params：
- `action: proot_rootfs_extract`
- `rootfs_dir` — 解压目标（应用私有目录）
- `timeout_ms`

幂等口径：首次解压；二次运行为校验在位 no-op（`first_run` 标志供报告区分）。
返回 data：`{ extracted, first_run }`。

## 三、待补 assert 键（real 驱动 L5_KEYS 需注册；emulator 基座同键）

| 键 | 用例/步骤 | 语义 |
|---|---|---|
| `guest_argv_complete` | RUNTIME-001 s4 | guest argv 完整：argc=3、argv[0]=/bin/argvprinter、argv[1]=one argv[2]=two（expect 附 `argc`/`argv0` 结构化值） |
| `rootfs_ready` | ROOTFS-001 s4 | rootfs 就位：`rootfs_bin_dash`（/bin/dash 在位）+ `rootfs_etc_skeleton`（/etc 骨架在位） |
| `guest_output` | ROOTFS-001 s6 | guest stdout 含期望串（dash echo 透出，expect 值 `proot-rootfs-ok`） |
| `env_passthrough` | ROOTFS-001 s8 | env 透传：`env_var`=MYGUESTVAR、`env_value`=proot-env-ok，guest 可见 |

## 四、driver 落点清单

- emulator.mjs `applyAction`：新增 `proot_launch` / `proot_rootfs_extract` 派发（run-as 调 DeviceShell.prootLaunch，参照 execwall 动作词面 emulator.mjs:720–721）
- real.mjs：L5_KEYS 注册 `guest_argv_complete` / `rootfs_ready` / `guest_output` / `env_passthrough`；action 结果落 state（参照 state.l5Exec 口径 real.mjs:414）
- mock.mjs：两 action 状态桩（参照 execwall 桩 mock.mjs:241；mock 口径：exit_code=42、guest_argv_complete=true、rootfs_ready=true、env_passthrough=true、guest_output 命中）

## 五、口径与边界

- FR-PROOT-1（RUNTIME-001）/ FR-PROOT-2（ROOTFS-001）矩阵登记由队长完成（R9）；spec 已引用，audit-matrix 在矩阵登记前报 broken_ref 属预期顺序（R9：登记在 spec 落地后）
- 边界维持 D-QA-23：真 debootstrap rootfs（apt-stub 代真 apt）、真 app-uid ptrace（shell uid 验证）不在本组覆盖
- 判定全部走结构化 expect 键（R3）；shot 仅证据
- 两用例 layer=L4/surface=device，device 列 real 在前（R12：真机优先，模拟器结果不得顶替真机判定）
