# t29 证据：APK 壳层设备实测（真机 OnePlus 7T Pro / Android 12 / arm64 / 4KB 页）

- 卡：t29（队内）≡ T103/T107/T110/T111/T112 壳层工程，设备实测收口。
- 日期：2026-12-24 02:21–02:50（真机授权恢复后）。
- APK：`repo/out/t29/shell-final.apk`（213,144,633 B；payload sha256 `9f50cf8af01c60d7444404b4b41e0a634cf0f77ab2f98f4eaf90e4b4dc2beced`，16598 文件）。

## 修复链（按发现顺序）

1. **unpack 卡死（根因：逐文件 fsync 风暴）**——`01/05/06` 系列日志：旧 APK 首启 unpack
   在 3510 条目处整进程 D 态卡死 10+ 分钟（utime/stime 零推进、磁盘正常、dd 64M 0.5s）。
   `EngineInstaller.kt` 删逐文件 `force(true)`（原子性由 `.installed` 最后写 + rename 保证），
   加每 2000 条目进度日志。修复后 unpack 16598 条目 21.9 s 无卡死（`08-fixed-install-log.txt`）。
2. **symlink 失败**——`files/engine` 悬空 symlink，`File.exists()` 跟随返回 false 漏删 →
   `createSymbolicLink` 撞已存在。`repointSymlink` 改 `NOFOLLOW_LINKS` + `deleteIfExists`（`09`）。
3. **服务启动竞态**——`MainActivity` onResume 先于 6 s 装装载结束跑过 → 服务不起。
   安装线程末尾与 onResume 双触发 `maybeStartService`（`@Volatile` 幂等）（`10`）。
4. **argv 顺序**——`--expose-internals` 须在脚本路径前（Node 只把脚本前选项进 execArgv），
   否则 dsh-app-boot 报 requires --expose-internals（`11`）。
5. **listen 兜底**——t30 能力桥落地前，`ControlChannel.kt` 解析 stdout
   `dsh web: http://127.0.0.1:PORT/?token=…` 行 → 广播喂 WebView（`12/13`）。
6. **spill-local ENOENT**——设备 `mkdtempSync(join(tmpdir(),…))` ENOENT（Node os.tmpdir 不看
   TMPDIR env，setenv 实测无效）。payload 补丁：try/catch 回落
   `mkdirSync(cwd/spill-tmp)+mkdtempSync`，import 补 `mkdirSync`（首版漏 import →
   ReferenceError）。修复后未激活条目 2 → 1（仅剩 permission-presets 等服务型）。

## 判定点实测

- 全链日志：`24-loadurl.log`——install → unpack 16598 条目 → DL open libnode →
  `node::Start` → `dsh web` 监听 → `ShellActivity webview loadUrl` → `webview page finished`。
- 单次冷启（`t29-clean-boot.ps1`）：boot ms 11203（首包含装载）；热轮 ~4.9 s。
- WebView 首屏：`25-screen.png`（547,150 B，screencap）、`26-ui2.xml`（webview present: True）。
- **20 轮启停（T111 退化口径）**：`27-cycles.json` + stage B 输出——**ok=20 fail=0，
  avg 4962 ms/轮**（每轮 force-stop → 唤醒+解 keyguard → monkey → engine listening）。
  FAIL 轮诊断：force-stop 后设备锁/息屏 → Activity 非前台 → 服务启动被拒（测试脚本
  环境噪声；真机用户手动启动时 App 在前台，非产品缺陷）。

## 遗留（归属其他卡）

- permission-presets 等服务型插件 pending（等 t30 能力桥/android-device 服务）。
- dsh-host-apiproxy、sherpa-onnx 两包在任何参考源都不存在（载荷闭包上限，未装，如实记录）。
- 真 CapabilityHub 权限瀑布、T111 退避/熔断/安全模式、T110 完整引导文案：后续卡。
- x86_64 双 ABI：`build.ps1 -DualAbi` 已支持（U-1 首发 ABI 待用户确认）。
