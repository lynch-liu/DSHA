# DSH Mobile Shell（repo/android）

M1 壳层工程（T103 引擎服务 / T107 WebView 壳 / T110 引导流 / T111 崩溃恢复口径 / T112 前台服务通知）。
**dev 冒烟口径**：无 Gradle 管线（`build.ps1`：kotlinc → d8 → aapt2 → 手写 zip → zipalign → apksigner），
正式构建链与正式签名件待壳层 keystore/CI 就绪（T102 出包线对齐）。

## 结构

| 路径 | 职责 |
|---|---|
| `AndroidManifest.xml` | D-4：minSdk 31 / targetSdk 36；`:engine` 前台服务（specialUse，T112）；回环明文仅 NSC 最小域 |
| `res/xml/network_security_config.xml` | SECURITY.md 受控最小范围：仅 127.0.0.1/localhost 明文（引擎 webserver 随机端口） |
| `jni/dshshell.c` | 进程内引擎宿主：dlopen libnode（先 RTLD_GLOBAL 预加载 libc++_shared）→ 守护线程 `node::Start(--expose-internals, --profile dsh-mobile --host 127.0.0.1 --port 0 --no-open)`；控制 write 端 dup2 到 fd 2；socketpair 以 `DSH_BRIDGE_FD` 交给引擎 |
| `src/.../EngineInstaller.kt` | T103 首启装载状态机（定稿 D2，t29 修订）：assets `engine/engine.zip` → staging（无逐文件 fsync，见 §设备实测）→ `.installed` 最后写 → 整树 rename → current 指针（tmp+rename）→ symlink（NOFOLLOW 判断）→ GC 留 current+previous |
| `src/.../EngineService.kt` | `:engine` 前台服务：ensure → 建 socketpair/pipe → JNI 拉起 → 控制通道回报 `android/host/listen` → 广播喂 WebView；START_STICKY（T111 退化口径） |
| `src/.../ControlChannel.kt` | 控制副通道读端：换行分隔 JSON，`android/host/listen {port, protocol, entryUrl}` |
| `src/.../CapabilityHub.kt` | T105 dev 桥：app 端 JSON-RPC，`capability/list` 返 T104 14 条描述符；`capability/invoke` dev stub（真实现 T105/T104） |
| `src/.../MainActivity.kt` | T110 引导（首启装载进度）+ T107 WebView 壳（listen 后 loadUrl 真实产品首屏） |

## t29 设备实测修订（2026-12-24，真机 OnePlus 7T Pro / Android 12 / arm64）

1. **逐文件 fsync 风暴卡死**：16598 条目每文件 `force(true)` 在本机 f2fs 上 ~28 files/s，
   进程在 ~5k 条目处整进程 D 态卡死（磁盘空间正常、dd 写 64M 仅 0.5s）。已删逐文件 fsync，
   原子性改由 `.installed` 最后写 + rename 保证（不一致即重装自愈）。实测 unpack 16598 条目 21.9s 无卡死。
2. **`files/engine` 悬空 symlink**：`File.exists()` 跟随链接返回 false 漏删 → `createSymbolicLink` 撞已存在。
   `repointSymlink` 改 `NOFOLLOW_LINKS` 判断 + `deleteIfExists`。
3. **spill-local 安卓适配**：`mkdtempSync(join(tmpdir(), …))` 在设备 ENOENT（Node `os.tmpdir()` 不看
   TMPDIR env，实测 setenv 无效）。`privateRoot()` 加 try/catch 回落 `mkdirSync(cwd/spill-tmp)+mkdtempSync`，
   且 import 须含 `mkdirSync`（首版漏 import → ReferenceError）。修复后未激活条目 2 → 1（仅剩 permission-presets 等服务型）。
4. **argv 顺序**：`--expose-internals` 必须在脚本路径之前（Node 只把脚本前选项进 `process.execArgv`）。
5. **listen 兜底**：t30 能力桥落地前，ControlChannel 解析 stdout `dsh web: http://…` 行喂 WebView。
   实测全链：launch → engine listening ~4-5s → webview loadUrl → page finished ~3.5s。
6. **20 轮启停（T111 退化口径）**：force-stop 后须唤醒+解 keyguard 才拿得到前台态，
   否则服务启动被拒（测试脚本环境噪声，非产品缺陷）。

## 构建

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File repo\android\build.ps1          # arm64（真机冒烟）
powershell -NoProfile -ExecutionPolicy Bypass -File repo\android\build.ps1 -DualAbi  # arm64 + x86_64
```

输入产物（不重编）：`spike/evidence/T102/artifacts/engine.zip`（sha256 22ada28d0f500f2b…）、
`engine/prebuilts/arm64-v8a/libnode.so.stripped`（112,194,968 B，t14 strip 口径）、NDK libc++_shared.so。
**t29 载荷闭包补全**：`build.ps1 -CompletePayload` 用 t27 工程树 + r4-runner dist 的
engine/node_modules（16570 条）+ t10 closure-extra 补缺 → 16598 文件（292.6 MB）；
dsh-host-apiproxy 与 sherpa-onnx 两个包在任何参考源都不存在（闭包上限，未装，如实记录）。

## 冒烟（真机 arm64）

```
adb install -r build/shell.apk
adb shell am start -n com.dsh.shell/.MainActivity
adb logcat -s DSHSHELL EngineService EngineInstaller ControlChannel CapabilityHub ShellActivity android-device
```

判定点：engine ensure（assets→files/engine/<sha16>）→ node::Start → `android/host/listen` →
WebView 加载真实产品首屏 → `[android-device] device tools: 14 registered`（capability/list 注册冒烟）。

## 状态

- 2026-12-23：工程落地 + arm64 dev 冒烟构建（本卡 t29）。
- 真 CapabilityHub（权限瀑布 + 真 invoke）、T111 退避/熔断/安全模式、T110 完整引导文案：后续卡。
- 设备验收口径：真机（arm64）为主；x86_64 仅模拟器开发/CI（U-1 首发 ABI 待用户确认）。
