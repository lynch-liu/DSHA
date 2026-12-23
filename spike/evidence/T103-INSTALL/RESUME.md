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
- 5556 的全部数据：14:43 起的最终矩阵只跑了 5554（job pwsh-e0d78a3f6ff242d4 结果未知，
  很可能被重启截断），**5556 整个矩阵没跑**。

## 下一步第一条命令（重启后 captain 复现）

```
# 模拟器同 EMU-1 启动（emu1_boot.ps1），起来后：
powershell.exe -NoProfile -ExecutionPolicy Bypass -File repo/spike/tools/t103-install/build.ps1 -Arm64Only
powershell.exe -NoProfile -ExecutionPolicy Bypass -File repo/spike/tools/t103-install/run.ps1 -Device emulator-5554 -Abi arm64
# 同款对 emulator-5556；跑前自证负载干净（Get-Process bash,ninja 空、.build-x86_64 无新写入）
```

- 最终 arm64-only APK SHA256=`3590780F4CCEA1CDC1BE5368E7EC9975751DD964D60BEBAFAFE140B1FF05376F`
- 引擎 zip 实测在位：`repo/out/t10/zip/engine.zip`（24,108,644 B，SHA256 22ADA28D0F500F2B…，v1 sha16=22ada28d0f500f2b）；
  arm64 libnode=`repo/engine/prebuilts/arm64-v8a/libnode.so`（DT_NEEDED 含 liblog.so，与 t10 x64 版不同）
- README.md 现为 x64 口径旧版（设备行/根因链部分过时），续做时按本文件口径重写后再提交。

## 队长口径并入（README 收口时写）

- `exec` 在 app 域被 SELinux 拒、`dlopen` 可用——装载布局两者分开写（证据
  spike/evidence/S-1/apk-form/README.md 结论 1，commit 70d7728）；
- 装载对象=engine.zip + closure-extra.zip 两件套（单件闭包不完整，缺 23 个 @deepseek-ai 包）；
- U-3 不预设：解包通道 stored/deflated 一视同仁（ZipInputStream 直解）。
