# RUNLOG 模板 —— DEVICE-CHECKLIST 真机核验运行日志（t46）

真机到位后按本模板逐字段回填；每次运行（dry-run 或真机采集）先原样贴入 kit 原始输出，再写判定。
**禁止以模拟器数字代答 U-2 五组；禁止补写未发生过的采集。**

## 0. 运行元数据

| 字段 | 值 |
| --- | --- |
| 运行时间 | <yyyy-MM-dd HH:mm:ss> |
| 主机 / 用户 | <host> / <user> |
| PowerShell | <version> |
| adb | <path>（version <ver>） |
| 设备 serial | <serial 或「无真机（dry-run）」> |
| 模式 | dry-run / 真机采集 |
| kit 退出码 | 0=采集完成 / 2=无可采集设备（干净退出） / 3=工具缺失 / 4=参数错误 |

## 1. 主机环境自检（kit 原始输出，原样贴入）

```text
<paste 00-*.txt 或 item-*.txt 原始内容，勿改写>
```

## 2. 22 项结果表（真机采集后逐行回填）

| # | 项 | 结果 | 原始输出文件 | 判定（Go/NoGo/受阻+原因） |
| --- | --- | --- | --- | --- |
| 1 | process.platform/arch 真机值 | | | |
| 2 | 四遥测进程树 | | | |
| 3 | 禁 session-log-deepseek 语义化 | | | |
| 4 | profile 补丁覆盖 preset（主机） | | | |
| 5 | cuaEnabled:false 无门行（主机） | | | |
| 6 | 原生宿主缺失语义化 | | | |
| 7 | directory-picker SAF 回退 | | | |
| 8 | WebView 下载/上传 | | | |
| 9 | subprocess bionic fork/exec | | | |
| 10 | sandbox fail-closed SELinux | | | |
| 11 | bionic+libnode 端到端 + WebView 首屏 | | | |
| 12 | 工具面无五宿主工具泄漏 | | | |
| 13 | mcp-manager 空态（模拟器可先收窄） | | | |
| 14 | 沙盒 symlink SELinux | | | |
| 15 | extractNativeLibs 两档 | | | |
| 16 | dsh.bundle.platforms 补 android（主机） | | | |
| 17 | 首启改写私有目录 profile | | | |
| 18 | S-2/S-6 三档 RSS/首屏/功耗 | | | |
| 19 | S-5 五厂权限/保活/深链 | | | |
| 20 | R7 node-pty/sharp/node:sqlite 真机 bionic | | | |
| 21 | R4/U-2 设备登记 | | | |
| 22 | R5 DT_NEEDED 插件加载全链路 | | | |

## 3. U-2 五组（真机约 8 小时后到位；不得以模拟器代答）

| 组 | 覆盖项 | 结果 | 备注 |
| --- | --- | --- | --- |
| arm64 原生 bionic 性能/功耗/内存 | #18 | 待真机 | 模拟器翻译层+SwiftShader 数字不得写入性能验收 |
| S-5 深链与国产 ROM 五厂清单 | #19 | 待真机 | |
| S-6 多档体积内存 | #15/#18 | 待真机 | |
| G1 30 s 首启与 14 条工具真机跑通 | #11/#2–#10 | 待真机 | RUNBOOK-device 执行序 |
| M5 矩阵 | 同 RUNBOOK-device 执行序 | 待真机 | |

## 4. 遗留 / 受阻

- <只写真发生的事；NoGo 写原因与解除条件>

---

## §0 实例：2026-12-23 14:08:05 dry-run（kit 首次全绿运行，退出码 2）

命令：`powershell -NoProfile -ExecutionPolicy Bypass -File spike/tools/device-kit/collect.ps1 -OutDir spike/evidence/DEVICE-CHECKLIST/runs`
（模拟器 emulator-5554/5556 在场但未指定 -Serial → 只跑 adb devices，不占用模拟器。）

```text
# device-kit collect run 2026-12-23 14:08:05
# host=SHANGCANPC user=ishan
# powershell=5.1.22621.436
# cwd=C:\LOCAL\DSHA\repo
# adb=C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe
# adb_version=Android Debug Bridge version 1.0.41
# prebuilts arm64-v8a libnode.so present bytes=138701472 sha256=4673235487491a431ddc42dbd9f98503c16c50b14983194b0df944d2f47bfb5f
# prebuilts x86_64 libnode.so present bytes=140568104 sha256=b497c3cc5e40ce914098db5fc10df5a40c89ea77e1ecd7d4d3a6975269b897d6
# node not on PATH -> #4/#5/#16 主机预检报「需主机环境」，不静默跳过
# adb_devices_rc=0
# --- adb devices raw ---
List of devices attached
emulator-5554	device
emulator-5556	device

# 检测到设备 emulator-5554,emulator-5556；未指定 -Serial => 不占用设备采集（模拟器不作真机口径；真机采集请 -Serial <serial>）

# ===== 无设备/未指定设备：干净退出（退出码 2），以下项只能真机 =====
# 只能真机项共 18 条（22 项中）:
#   #01 process.platform/arch 真机值  [S-3-prep L140]
#   #02 四遥测行运行期进程树不出现  [S-3-prep L141]
#   #03 禁 session-log-deepseek 后 llm-deepseek 请求链语义化  [S-3-prep L142]
#   #06 原生宿主缺失语义化错误（node-pty/bionic libutil 判定）  [S-3-prep L145]
#   #07 directory-picker-auto SAF 回退 browse（真机厂商权限流）  [S-3-prep L146]
#   #08 WebView 下载/上传语义（T104 桥接实测）  [S-3-prep L147]
#   #09 subprocess/ptc-runtime bionic fork/exec 子 node  [S-3-prep L148]
#   #10 sandbox/fs-sandbox 保留行 fail-closed（真机 SELinux）  [S-3-prep L148]
#   #11 bionic+libnode 端到端起进程 + WebView 首屏（真机 arm64）  [T101-prep L102]
#   #12 模型工具面无五宿主工具泄漏  [T101-prep L103]
#   #14 真实应用沙盒 symlink SELinux 放行（app_data_file search）  [T001-RUNPATH L68]
#   #15 extractNativeLibs 两档设备实测（stored vs legacy deflate）  [U-3-decision L29]
#   #17 首启改写 app 私有目录 profile（真机沙盒权限/原子性）  [T101-prep L109]
#   #18 S-2/S-6 三档：内存 RSS/首屏延迟/功耗  [看板 §三 S-2/S-6]
#   #19 S-5 五厂权限/保活/深链/3 秒恢复  [看板 §三 S-5]
#   #20 R7 真机复核：node-pty/sharp/node:sqlite 在真机 bionic  [看板 §六 R7]
#   #21 R4/U-2 设备登记（serial/型号/Android 版本/国产 ROM）  [看板 §七 U-2]
#   #22 R5：DT_NEEDED libnode.so 真机插件加载全链路  [看板 §六 R5]
# U-2 五组（真机约 8 小时后到位，均不得以模拟器代答）:
#   - arm64 原生 bionic 性能/功耗/内存（#18；模拟器翻译层+SwiftShader 数字不得写入性能验收）
#   - S-5 深链与国产 ROM 五厂清单（#19）
#   - S-6 多档体积内存（#15/#18）
#   - G1 30 s 首启与 14 条工具真机跑通（RUNBOOK-device 执行序，并入 #11/#2–#10）
#   - M5 矩阵（同 RUNBOOK-device 执行序）
# 主机可先做（本次已跑/报需主机环境）: #4 #5 #16（dump-config，需 node）
# 模拟器可先收窄（真机复核仍须销号）: #13
# 原始件已写入下方目录；真机到位后同一命令加 -Serial <serial> 直接续跑。
[exit 2] 无设备分支已落盘: spike\evidence\DEVICE-CHECKLIST\runs\00-no-device-run.txt
```

判定：dry-run 通过——kit 在**模拟器在场**时仍干净退出（码 2，非崩溃/非静默），18 条只能真机项 + U-2 五组 + 主机/模拟器项分类齐全并落盘；两个 ABI prebuilts 在场（x86_64 140,568,104 B / `b497c3cc…97d6` 与 t39 盘上基准一致）；node 缺失如实报「需主机环境」。真机采集分支待 `-Serial` 命中后首跑。
