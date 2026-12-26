# M2a Shizuku 卡点收尾：真机经 Shizuku 执行 shell

日期：2026-12-27 01:05（Asia/Shanghai）
设备：OnePlus 7T Pro（`d25353bb`，LineageOS 24 / API 37）
Shizuku：app `13.6.0.r1086.2650830c`，server API 13，server pid 14765
APK：`repo/android/build/shell.apk`，336,573,866 B，SHA-256 `0C515EE735CEA8EE24E7872F75CB77943CC65085D1F6FE0DD1996FCC02A48A3F`

## 结论

**打通。** DSHA 引擎通过真实会话调用 `shizuku_status`、`adb_shell`；后者经
Shizuku user-service 在手机内以 `uid=2000(shell)` 执行，结果明确标记
`via=Shizuku`。成功调用期间没有给 DSHA 建立 ADB 配对，也没有经 PC ADB
代执行该工具调用。PC 上的 `adb` 只用于安装被测包、启动 app 和读取证据。

最终工具结果（原文在 [events.json](events.json)）：

```text
CALL [shizuku_status] {}
Shizuku: Shizuku is ready; app 13.6.0.r1086.2650830c; server API 13 (needs 11+); next: nothing to do
channel: Shizuku
adb: not paired yet
installer: idle

CALL [adb_shell] {"command":"id"}
via=Shizuku
exit=0
uid=2000(shell) gid=2000(shell) groups=2000(shell),1004(input),1007(log),1011(adb),1015(sdcard_rw),1028(sdcard_r),1078(ext_data_rw),1079(ext_obb_rw),3001(net_bt_admin),3002(net_bt),3003(inet),3006(net_bw_stats),3009(readproc),3011(uhid),3012(readtracefs) context=u:r:shell:s0
```

## 根因与修复

这次卡点实际是五段链路依次断开；只修前两段时，后面的错误才会露出来。

1. **服务端 AIDL 存根不在 APK**：官方 `shizuku-api-13.1.5.jar` 只有客户端类，
   缺 `moe.shizuku.server.*` 的生成存根。`android/libs/shizuku/aidl/` 收存
   RikkaApps/Shizuku-API 的 AIDL，`build.ps1` 用 `aidl.exe` + `javac` 生成并入 dex。
2. **没有收 binder 的入口**：把去 AndroidX 依赖的官方 `ShizukuProvider.java`、
   `BinderContainer.java` 放入 `android/libs/shizuku/java/` 编译进 dex，并在
   `AndroidManifest.xml` 恢复 provider（authority `com.dsh.shell.shizuku`）。
3. **送达白名单与 provider 保护权限不是同一个东西**：server 的 `BinderSender`
   只向 `requestedPermissions` 含 `moe.shizuku.manager.permission.API_V23` 的包投递；
   仅写 provider 的 `android:permission` 不会进该列表。因此 app 显式声明
   `<uses-permission android:name="moe.shizuku.manager.permission.API_V23" />`。
   真正来调 provider 的是 shell uid，它持有 `INTERACT_ACROSS_USERS_FULL` 而没有
   Shizuku 的 API_V23；所以 provider 的保护权限用前者。修复后 logcat 出现
   `ShizukuProvider: binder received`、`ShizukuApplication: attachApplication`。
4. **授权弹窗存在启动竞态**：`EngineService.onCreate` 只查一次状态，binder 后到时
   已错过弹窗。改为 `ShellAccess.observe`，收到首个 `RunningNoPermission` 才
   请求一次并 `handler.post`；拒绝后不循环弹窗，销毁服务时退订。
5. **user-service 类型与打包都有错**：Shizuku 在 `uid=2000` 的新进程里实例化
   `ShellUserService`，并要求实例本身是 `IBinder`。它是
   `class ShellUserService : IShellService.Stub()`，不是 Android `Service`，
   不能写成 `Service + onBind`（旧写法在改对 superclass 前曾抛
   `ClassCastException: ShellUserService cannot be cast to android.os.IBinder`）。
   同时 `build.ps1` 的 D8 参数漏了本项目 `com.dsh.aidl` 的生成类，导致
   `NoClassDefFoundError: Failed resolution of: Lcom/dsh/aidl/IShellService$Stub;`；
   现在把 `$AidlClasses` 也加入 `@d8-args.txt`，APK dex 中确认存在
   `IShellService`、`IShellService$Stub`、`IShellService$Stub$Proxy`、`IShellService$Default`。

用户已在 Shizuku 授权窗中授权 `com.dsh.shell`；`install -r` 重启 app 后授权保留，
服务状态为 `Ready`。最终 APK 重新安装、app 冷启动后，手机侧日志依次给出：

```text
01:04:18.687 ShizukuProvider: binder received
01:04:18.690 ShizukuApplication: attachApplication
01:05:01.779 CapabilityTools: invoke shizuku_status -> ok=true
01:05:01.861 UserServiceManager: New service record com.dsh.shell:com.dsh.shell.ShellUserService
01:05:02.098 ShizukuServiceStarter: starting service com.dsh.shell/com.dsh.shell.ShellUserService...
01:05:02.177 UserServiceManager: Received binder for service record ...
01:05:02.180 ShizukuServiceStarter: send binder to moe.shizuku.privileged.api in user 0
01:05:02.340 CapabilityTools: invoke adb_shell -> ok=true
```

完整筛选日志见 [logcat-binder-to-shell.txt](logcat-binder-to-shell.txt)（临时引擎 token 已脱敏）。

## 验证边界

- 本次是真实 DSHA 引擎 + 真实 Android bridge + 真实 Shizuku server/user-service；
  只有 LLM 用本机确定性测试替身（固定发出 `shizuku_status`、`adb_shell{"command":"id"}`、
  `screen_read`），不是模型能力验证。已从 `session/events` 读到三条真实工具结果，
  `adb_shell` 的审批为 `allowed-once`，工具本身 `isError=False`。
- `screen_read` 同一轮返回 `accessibility service not enabled`，是另一个开关的无障碍
  路径，本次未改无障碍设置，也不把它算作 Shizuku 成功证据。
- 既有 `FrshCheck` 纯逻辑自检 13 项全部 PASS；本次未重跑 t77/t73 的完整设备冒烟。
  改动限制在 Shizuku 依赖/身份/授权触发及构建打包；引擎启动和工具注册已由本轮实测覆盖。

## 复现入口

- 构建（`repo/android`）：`powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1 -DualAbi -CompletePayload`
- 关键源文件：`android/AndroidManifest.xml`、`android/build.ps1`、
  `android/src/com/dsh/shell/EngineService.kt`、`android/src/com/dsh/shell/ShizukuShell.kt`、
  `android/src/com/dsh/shell/ShellUserService.kt`。
- 设备：`adb -s d25353bb install -r repo/android/build/shell.apk`，启动
  `com.dsh.shell/.MainActivity`，从 logcat `EngineService: engine listening` 取当次端口/token。
- 用户侧授权入口仍是 Shizuku 应用列表/DSH 首次启动时的授权窗；授权状态保留在
  Shizuku manager，重装 APK（`-r`）不需要重新授权。重启手机后 Shizuku server
  仍需用户按官方方式启动，这是 Shizuku 自身的限制。
