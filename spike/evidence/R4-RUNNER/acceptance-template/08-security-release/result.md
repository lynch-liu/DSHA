# 08 · 权限、安全与包体 — result

**状态：原始已采；权限矩阵/深链/安全审阅/Go 签署待人工**

- 包信息：`minSdk=31 targetSdk=36`（与平台矩阵一致）；`pkgFlags=[ DEBUGGABLE HAS_CODE ALLOW_CLEAR_USER_DATA ALLOW_BACKUP ]`——测试构建 debuggable 如实记录；`installPermissionsFixed=true`；runtime permissions 列表见原始（多为 OPPO/oplus 系统组件，测试壳未申请敏感运行时权限）。
- 崩溃：`logcat -b crash -t 2000`（187 行）中 **无 com.dsh.t103 崩溃记录**（FATAL 条目属 init/com.oplus.uxdesign 等无关进程，原样保留）。
- 包体：base APK 24,167,154 B（sha256 3590780f…，见 02）；T7 对照 ≤180MB 目标满足（测试壳口径，成品 APK 另测）。
- 未覆盖：S-5 权限逐项授权/拒绝/深链回跳、组件导出/权限保护/WebView file access 安全审阅、200MB 空间阻止升级、发布 Go 签署（负责人）。

**证据**：`20261223T131700Z/`（08-package-permissions.txt、02-crash-log.txt）；`../05-startup-latency/20261223T131600Z/app/dumpsys-package.txt`。
