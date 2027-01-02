# D-12 决策登记：linker64 穿墙（targetSdk 36 下获得 target 28 自由度）

| 项 | 内容 |
|---|---|
| 决定的问题 | ① execwall spike 定案后的落地方式 → **linker64 降级穿墙进 M4.1**；② 是否换回 targetSdk 28 → **不换，维持 36**（用户 2026-12-31 拍板） |
| 决策 | A：维持 targetSdk 36 + 壳层 exec 穿墙（`exec /system/bin/linker64 <私有目录动态二进制> <args>`）；B（换回 28）被证伪——spike 实测 36 下穿墙方案全绿，换回 28 无必要且损失 Play 兼容面与权限新轨道收益 |
| 依据 | [`spike/execwall/REPORT.md`](../../spike/execwall/REPORT.md)（2026-12-31）：模拟器 API35 x86_64 + 真机 OnePlus7TPro API37 arm64 双验证——T1/T4 私有目录直跑动态/静态均 `error=13, Permission denied`（墙确认，静态二进制同样撞墙，墙在 execve 路径本身，audit 无 AVC=dontaudit）；**T2 linker64 降级 OK exit=42、T3/T5 nativeLibraryDir OK exit=42**（两 API 级别、两种 ABI 全绿） |
| 边界 | 不动引擎进程内托管架构（libnode.so dlopen nativeLibraryDir 不变）；不动 nativeLibraryDir 唯一 execve 出口（libbili_node.so）；不动 Shizuku shell 域 OS 操作；`repo/js/patches/` 24 个补丁全部继续有效（治 link/dlopen/tmp 等正交问题）；proot 完整链路不在本里程碑 |
| 影响面 | 壳层 DeviceShell 增 `execViaLinker64()`（~30 行）；`repo/android/preload/android-env.cjs` 增 PATH 透明层；`repo/android/jni/node_runner.c` 生态二进制改经 linker64（runner 侧剥 argv[0] 适配，interpreter 形态拉起时使 node_start 收到等价调用）；QA 新增 `qa/specs/execwall/` 组 |

## 文档落点（已执行）

- PRD v2.3：§8 里程碑表加 M4.1 行 + 版本行
- `docs/M4.1-linker64-plan.md`：任务卡 T-M41-1..6（负责人/写域/依赖/验收）
- `repo/qa/KANBAN.md` §4：决策日志条目（只增不改）
- `repo/qa/matrix/prd-traceability.json`：execwall 组用例登记

## 遗留

- proot 经 linker64 完整链路（sysroot/ld.so 路径伪造）未验 → 后续 spike/里程碑（M4.2 候选），不在 M4.1 范围
