# T103 · t30 断电续做点（2026-12-23 21:08，用户要重启电脑）

## 已做完什么（结构层 PASS，重启后不用重做）

- **current 指针口径定稿**：`files/engine-current`，内容=engine.zip SHA256 前 16 hex；
  原子写=tmp+write+fsync+rename+目录 fsync；加载路径 `files/engine`→symlink→`files/engine-<sha16>`（D2 兄弟目录）。
- **安装/切换/回滚时序结构实测 PASS**（14:22–14:24 跑次，raw/t30-5554.txt）：
  install v1（3260 文件解包→renamed→current→symlink consistent）、install v2、
  `SWITCH: current+symlink -> 9ac34ed42c9998ff (prev=…)`、回滚 v2→v1、
  H1（current 指向不存在目录→DETERMINISTIC FAILURE）、H2（symlink 悬空→drift healing 自愈）、
  read_current DEBUG len=16 raw hex 正常。
- **engine.zip 内容事实**：3260 条目全是 node_modules（JS 闭包），**native libs 不在 zip 内**，
  走 APK lib/ 侧按版本目录按 ABI stage（run.ps1 已修正 `$NeedsStage=$true`）。

## 废数（重启后必须重跑，别引用）

- raw/t30-*.txt 里 **所有 VERIFY dlopen 判定**：14:22–14:43 窗口的跑次要么缺 stage
  （staging-gate 反向 bug），要么 ABI 不匹配（`EM_AARCH64 (183) instead of EM_X86_64 (62)`，
  因最后一次 build.ps1 忘了 `-Arm64Only`）。两类都是**我方脚本 bug，不是技术 NoGo**。
- 5556 的全部数据：**双实例同 avd 两次起失败（21:37、22:01，疑似 avd 数据盘锁），矩阵单实例跑 5554**（详见下方 5556 段）。

## 口径勘误（22:02，build.ps1 param bug 实锤）

此前「arm64-only APK SHA256=3590780F…」**是错的**：build.ps1 的 param 块从未声明
`$Arm64Only`（L46 引用了未声明变量，ErrorActionPreference=Continue 下静默为 $null）⇒
`-Arm64Only` 开关一直是空操作，APK 实为双 ABI（arm64+x86_64 都在 lib/），模拟器按
x86_64 加载 libt103inst.so → **应用进程是 x86_64** → dlopen arm64 libnode 必报
`EM_AARCH64 (183) instead of EM_X86_64 (62)`。这就是 14:41–14:43 窗口 VERIFY 全挂的
真根因（不是「忘了传 -Arm64Only」，是传了也没用）。已修：param 块补
`[switch]$Arm64Only` + apkRoot 清掉残留 x86_64 lib 目录。**真 arm64-only APK
SHA256=`E15699845F202024E866B68DA19C110A17ADA876BCD9CB67CE44CD70F37F1997`**
（lib/ 仅 arm64-v8a 两条，实测 zip 表）。

## 5556 双实例起失败（21:37–22:01，队长两次同 avd 重起均止于 backend argv 行、进程消失）

⇒ 矩阵按队长授权口径**单实例跑 5554**，证据注明「5556 双实例同 avd 二次起失败
（疑似 avd 数据盘锁），矩阵为单实例」。

## 下一步第一条命令（续做）

```
powershell.exe -NoProfile -ExecutionPolicy Bypass -File repo/spike/tools/t103-install/build.ps1 -Arm64Only
powershell.exe -NoProfile -ExecutionPolicy Bypass -File repo/spike/tools/t103-install/run.ps1 -Device emulator-5554 -Abi arm64
# 跑前自证负载干净（Get-Process bash,ninja 空、.build-x86_64 无新写入）
# 外层勿套 Tee-Object（与 run.ps1 的 Add-Content 抢 raw 文件锁，IOException 刷屏）
```

- 引擎 zip 实测在位：`repo/out/t10/zip/engine.zip`（24,108,644 B，SHA256 22ADA28D0F500F2B…，v1 sha16=22ada28d0f500f2b）；
  arm64 libnode=`repo/engine/prebuilts/arm64-v8a/libnode.so`（DT_NEEDED 含 liblog.so，与 t10 x64 版不同）
- README.md 现为 x64 口径旧版（设备行/根因链部分过时），续做时按本文件口径重写后再提交。

## 队长口径并入（README 收口时写）

- `exec` 在 app 域被 SELinux 拒、`dlopen` 可用——装载布局两者分开写（证据
  spike/evidence/S-1/apk-form/README.md 结论 1，commit 70d7728）；
- 装载对象=engine.zip + closure-extra.zip 两件套（单件闭包不完整，缺 23 个 @deepseek-ai 包）；
- U-3 不预设：解包通道 stored/deflated 一视同仁（ZipInputStream 直解）。

## 真机矩阵（待立卡，队长裁定 21:11）

真机 serial **d25353bb**（OnePlus HD1913，arm64-v8a，SDK 31）已授权连 adb——**队长裁定归
native2 的 U-2 独占**（B1–B8 基线要在任何装机/重启/发热前采）。t30 不碰它。真机
dlopen 矩阵（生产 ABI 无翻译层，比模拟器翻译档更代表生产）待 U-2 跑完后另立卡，
用例草案：同本卡四类时序 + VERIFY dlopen，证据目录 spike/evidence/T103-INSTALL-DEVICE/。

## 模拟器楔死教训（21:10–21:22）

emu1_boot.ps1 起模拟器时我在 21:11:13 执行了 `adb kill-server`（为查真机授权状态），
把脚本 boot 半途的 adb 连接掐断 → 模拟器 adb socket 死锁（`protobuf.lock error:5`
风暴、`device 'emulator-5554' not found`），进程僵住。已杀进程清场，21:22 干净重启
（job pwsh-7efabe44fb4d4d96）。**纪律：模拟器 boot 窗口内禁 kill-server。**
