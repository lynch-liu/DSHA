# DEVICE-CHECKLIST — t49 真机复测（2026-12-23 21:10 起，OnePlus 7T Pro）

## 目的
把 S-1 APK-form 线从模拟器（emulator-5556，Android 15）搬到真机复测：
① extractNativeLibs=true 在真机上是否真的解 lib（对照模拟器 Android 15 的不提取行为）；
② libnode.so 在真机 CPU 上执行是否触发 SIGILL（模拟器上从未触发，真机是未知项）；
③ am start / CDP / 冷启动时序在真机上的基线数据。

## 环境
- 设备：OnePlus 7T Pro（HD1913， OxygenOS Android 12 / SDK 31，fingerprint `OnePlus/OnePlus7TPro/OnePlus7TPro:12/SKQ1.211113.001/Q.202303230254:user/release-keys`），序列号 d25353bb
- SELinux：Enforcing；abi：arm64-v8a（abilist arm64-v8a,armeabi-v7a,armeabi）
- WebView：com.google.android.webview **159.0.8154.107**（versionCode 815410703，minSdk 29 targetSdk 37）+ TrichromeLibrary 103.0.5060.129；targetSdk 36
- 电池：level 100 / status 5（充满）；/data 余量 180G/213G（16% 已用）
- 主机：Windows，adb 1.0.41 37.0.3-16887417（Git Bash 与 PowerShell 双通道实测），build-tools 37.0.0（llvm-readelf LLVM 21.0.0 / NDK r30），node v24.22.3（dsh-runtimes）
- APK：`repo/spike/tools/s1-apk-form/build/`（aligned.apk 491,600,866 B / sha256 6d76655e…；**注意 aligned.apk 是 zipalign 后的未签名中间件**，按 build.ps1 流程补 `apksigner sign --ks debug.keystore --alias dsh` 得 s1apk-form.apk，v3 签名，sha256 a495476d…，再安装）
- 授权：21:10 首次 adb 调用遇 `device unauthorized`（RSA 对话框），21:36 队长确认已点掉授权

## 命令（段序同 RUN-ORDER，runs/ 内逐文件留原始输出）
- §1 基线：B1–B8 → `runs/01-model.txt … 08-battery.txt`
- 段A 安装：`adb -s d25353bb install -r -t s1apk-form.apk` → `runs/segA-install.txt`
- 段B 安装验证：`pm list packages` / `pm path` / `ls -l <pkg>/lib/arm64/libnode.so` / `sha256sum` / `stat -c %s` / `pm clear` / `dumpsys package` → `runs/segB-*.txt`
- 段C 启动与日志：`logcat -c; am start -W -n com.dsh.s1apk/.MainActivity; sleep 10/30; logcat -d -v threadtime` → `runs/segC-logcat.txt`、`runs/segC-extended.txt`
- 段D CDP：`cat /proc/net/unix | grep webview_devtools_remote` → `adb forward tcp:9222 localabstract:<sock>` → `node cdp.mjs list/capture … --eval=1+1` → `runs/segD-*.txt`（含 probe.json、cdp-events.jsonl、screencap.png）
- 段E SIGILL：引擎运行窗口内 `logcat -d | grep -E "SIGILL|Fatal signal|SIGSEGV|UnsatisfiedLink|AndroidRuntime"` → `runs/segE-sigill.txt`（含 engine.log 全文）
- 段F WebView 固化：`dumpsys package com.google.android.webview` → `runs/segF-webview.txt`
- 段G 三次冷启动：`[force-stop; am start -W] ×3` → `runs/segG-coldstarts.txt`
- 段H 性能组：主数（无竞争，21:47）已跑 `[force-stop; am start -W] ×3` → `runs/segH-coldstarts-main.txt`（476/450/490 ms）；contended（22:28，x64 重建 job 进行中）→ `runs/segH-coldstarts-contended.txt`（491/457/467 ms）

## 原始输出（判定依据，均在 runs/）
| 段 | 关键原始输出 | 判定 |
|---|---|---|
| A | `Performing Streamed Install … Success`（15,333 ms，v3 签名） | PASS |
| B | `extractNativeLibs=true`、`splits=[base]`；`lib/arm64/libnode.so` 138,701,472 B，sha256 **4673235487491a431ddc42dbd9f98503c16c50b14983194b0df944d2f47bfb5f**（与 engine/prebuilts/arm64-v8a 逐位一致）；`pm clear` 回 `SecurityException: PID 8536 does not have permission android.permission.CLEAR_APP_USER_DATA`（真机 adb shell 无此权限，清理改用 uninstall/reinstall） | **提取 PASS（逐位一致）**；pm clear FAIL（如实记录） |
| C | `am start -W` Status ok / COLD / TotalTime 492ms；tag 实为 `s1apkform`（RUN-ORDER 猜的 S1:* 为空）；`engine extracted: …/files/engine`、`engine thread started`、`engine ready, loading http://127.0.0.1:8788/`；WebViewFactory 加载 159.0.8154.107；无 FATAL/AndroidRuntime | PASS |
| D | socket `webview_devtools_remote_<pid>`（按 /proc/net/unix 发现）；CDP attach 成功；**`EVAL 1+1 => 2`**；probe：title「连接到此 Host」readyState=complete viewport 411×836 dpr 3.5 UA `…Chrome/159.0.8154.107…`；CSS `:has`/嵌套/容器查询全部支持；nav responseStatus=401（配对门禁，未配对属预期）；screencap 169,568 B | PASS（1+1 显式求值通过） |
| E | engine.log：`dsh web: http://127.0.0.1:8788/?token=<每次新 token>`（引擎真实起服）；signal_matches=**0**（无 SIGILL/Fatal signal/SIGSEGV/UnsatisfiedLink/AndroidRuntime）；非致命告警：otel/product-telemetry 模块缺可选依赖（ERR_MODULE_NOT_FOUND）、spill-local `/tmp` ENOENT——与模拟器已知非致命告警同型 | **无 SIGILL：libnode.so 在真机执行正常** |
| F | WebView 159.0.8154.107（815410703）固化；targetSdk 36 app 跑在 targetSdk 37 WebView 上 | PASS（版本固化证据） |
| G | 冷启动 TotalTime：488 / 482 / 483 ms（WaitTime 493/493/488） | PASS（数据） |
| H 主数（无竞争） | 冷启动 TotalTime：476 / 450 / 490 ms（WaitTime 486/454/494）；采集时 ninja/clang/node 进程零 | PASS（主数数据） |
| H contended（x64 重建进行中） | 冷启动 TotalTime：491 / 457 / 467 ms（WaitTime 498/464/472）；22:28 采集，实测 clang++×14（ninja 14 jobs）在跑 | PASS（二级证据；与主数同量级，无可辨劣化） |

## 判定（t49 出口）
1. **extractNativeLibs=true 在真机（OnePlus 7T Pro / Android 12）上真实提取**：libnode.so 落盘 `lib/arm64/`（注意：该 ROM 目录名是 `lib/arm64` 而非 `lib/arm64-v8a`，RUN-ORDER 的路径写法按模拟器习惯，真机需按 `pm path` 实际路径取），且**与 prebuilt 逐位一致**（sha256 相同）。
2. **无 SIGILL**：libnode.so 在真机 CPU 上正常执行，DSH 引擎完整 boot 并起 HTTP 服（`dsh web: http://127.0.0.1:8788/?token=…`），运行窗口内零信号崩溃。此前「压缩态 mmap → SIGILL」的担忧在本机不复现。
3. 前端×WebView 冒烟在真机通过：页面渲染（连接/配对 UI）、CDP 求值（1+1=2）、现代 CSS 全支持、截图留证。API 401 系配对门禁（未配对），非缺陷。
4. 真机差异清单（相对模拟器）：① `pm clear` 权限被拒（SecurityException）→ 清理用 uninstall/reinstall；② lib 目录名 `arm64`；③ app tag 是 `s1apkform`；④ WebView 159.0.8154.107（模拟器 5556 用的版本以当时为准）。

## 遗留
- **段H 全部完成**：主数（无竞争，21:47）476/450/490 ms + contended（x64 重建 job pwsh-6612331a0ee04395 进行中，22:28，实测 clang++×14/ninja 14 jobs）491/457/467 ms——两组同量级，无可辨劣化（详见上表与 `runs/segH-coldstarts-{main,contended}.txt`）。
- 真机 d25353bb 已交回 native1（真机矩阵卡）。
- 配对流程（dsh-device-pairing）真机端到端未跑：需要第二台已登录设备配对，超出本卡范围（段D 只到页面渲染 + API 门禁 401）。
- engine.log 的 otel/spill 告警为已知非致命项，如需根治属引擎打包线（可选依赖未打进 APK 的 node_modules）。
- 设备授权对话框是人工步骤（队长点掉），自动化流程需文档化「首次授权」环节。
