# device-kit —— 真机接入预演 kit（t46）

`collect.ps1` 是 [`DEVICE-CHECKLIST`](../../evidence/DEVICE-CHECKLIST/README.md) 22 项真机核验点的**一键采集脚本**：
真机未到位前只做主机侧 dry-run（依赖自检 + `adb devices` 探测 + 只能真机项清单），**不采任何真机值、不伪造数据**；
真机到位后同一条命令加 `-Serial <serial>` 直接续跑，按 §4 执行序逐条采集并落盘原始输出。

## 依赖（文件头同步声明；只依赖本机已验证存在的工具）

| 依赖 | 必需性 | 本机实测（2026-12-23） |
| --- | --- | --- |
| Windows PowerShell 5.1+（`powershell.exe`） | 必需 | ✅ 5.1.22621.436（本机无 `pwsh.exe`，脚本按 powershell.exe 编写并实测） |
| `adb.exe` | 必需 | ✅ 不在 PATH，解析到 `%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe`（1.0.41） |
| `node` | 可选（仅 #4/#5/#16 主机侧 dump-config 预检） | ❌ 不在 PATH → 如实报「需主机环境」，不静默跳过 |
| Git Bash | 不需要 | 本机 PATH 上的 `bash.exe` 是坏掉的 WSL bash，kit 不使用 bash |

**不假设 `engine/prebuilts/` 产物存在**：两 ABI 逐件检测，缺失时明确报「需重建（build-libnode.sh）或带外取得」。
产物目录被 `engine/.gitignore` 忽略（`git ls-files engine/prebuilts` = 0），新克隆机器拿不到 libnode.so——kit 把这一事实写进每次运行记录。

## 用法

```powershell
# dry-run（真机未到位 / 不想占用设备）：干净退出码 2，清单落盘
powershell -NoProfile -ExecutionPolicy Bypass -File spike/tools/device-kit/collect.ps1 -OutDir <raw-output-dir>

# 真机采集（-Serial 命中 DEVICE-CHECKLIST §4 执行序；模拟器不作真机口径）
powershell -NoProfile -ExecutionPolicy Bypass -File spike/tools/device-kit/collect.ps1 -OutDir <raw-output-dir> -Serial <serial>
```

| 退出码 | 含义 |
| --- | --- |
| 0 | 采集完成（`item-NN.txt` × 22 + `99-summary.txt`） |
| 2 | 无可采集设备（干净退出：中文提示 + 只能真机项清单 + 原始件落盘） |
| 3 | 必需工具缺失（adb 找不到） |
| 4 | 参数错误 |

模拟器在场但未指定 `-Serial` 时**只跑 `adb devices` 本身**，不占用模拟器做任何采集（native1 t30 在飞纪律）。

## 22 项映射（DEVICE-CHECKLIST §2 → kit 项号）

| kit 项 | DEVICE-CHECKLIST §2 | 标题（摘要） | 模式 | 只能真机 | kit 采集命令（真机分支） | 源 |
| --- | --- | --- | --- | --- | --- | --- |
| #01 | #1 | process.platform/arch 真机值 | device | ✅ | `run-as <pkg> node -e "console.log(process.platform, process.arch)"` | S-3-prep L140 |
| #02 | #2 | 四遥测行运行期进程树不出现 | device | ✅ | `ps -A \| grep -E "context-printer\|session-log"` | S-3-prep L141 |
| #03 | #3 | 禁 session-log-deepseek 后 llm-deepseek 请求链语义化 | device | ✅ | `run-as <pkg> node -e "…ctx…"`（语义化输出） | S-3-prep L142 |
| #04 | #4 | profile 补丁覆盖 preset 内嵌 disabled（dump-config 35/35） | host | ❌ | 主机侧 dump-config（需 node；缺失报「需主机环境」） | S-3-prep L143 |
| #05 | #5 | cuaEnabled:false 工具表无门行 | host | ❌ | 同上（需 node） | S-3-prep L144 |
| #06 | #6 | 原生宿主缺失语义化错误（node-pty/bionic libutil 判定） | device | ✅ | `run-as <pkg> node -e "try{require('node:pty')}catch(e){console.log(e.code)}"` | S-3-prep L145 |
| #07 | #7 | directory-picker-auto SAF 回退 browse（真机厂商权限流） | device | ✅ | UI 流（kit 记 run-as 侧探测 + 人工 UI 步骤） | S-3-prep L146 |
| #08 | #8 | WebView 下载/上传语义（T104 桥接实测） | device | ✅ | WebView 侧（kit 记桥接探测 + 人工步骤） | S-3-prep L147 |
| #09 | #9 | subprocess/ptc-runtime bionic fork/exec 子 node | device | ✅ | `run-as <pkg> node -e "…child_process…"` | S-3-prep L148 |
| #10 | #10 | sandbox/fs-sandbox 保留行 fail-closed（真机 SELinux） | device | ✅ | `run-as <pkg> node -e "…fs.sandbox…"` + `getprop ro.build.version.release` | S-3-prep L148 |
| #11 | #11 | bionic+libnode 端到端起进程 + WebView 首屏（真机 arm64） | device | ✅ | 引擎起进程 + 首屏（需 prebuilts arm64 在场） | T101-prep L102 |
| #12 | #12 | 模型工具面无五宿主工具泄漏 | device | ✅ | `run-as <pkg> node -e "console.log(ctx.tools.list().…)"` | T101-prep L103 |
| #13 | #13 | mcp-manager 空态 | emu | ❌（模拟器可先收窄，真机复核仍须销号） | 模拟器侧探测 | DEVICE-CHECKLIST §2 |
| #14 | #14 | 真实应用沙盒 symlink SELinux 放行（app_data_file search） | device | ✅ | `run-as <pkg> node -e "fs.symlink…"`（真机 SELinux 判定） | T001-RUNPATH L68 |
| #15 | #15 | extractNativeLibs 两档设备实测（stored vs legacy deflate） | device | ✅ | 装档两档实测（体积/首启） | U-3-decision L29 |
| #16 | #16 | dsh.bundle.platforms 补 android | host | ❌ | 主机侧（需 node） | DEVICE-CHECKLIST §2 |
| #17 | #17 | 首启改写 app 私有目录 profile（真机沙盒权限/原子性） | device | ✅ | 首启后 profile 落盘核验 | T101-prep L109 |
| #18 | #18 | S-2/S-6 三档：内存 RSS/首屏延迟/功耗 | device | ✅ | 三档实测（需真机 arm64；模拟器翻译层+SwiftShader 数字不得写入性能验收） | 看板 §三 S-2/S-6 |
| #19 | #19 | S-5 五厂权限/保活/深链/3 秒恢复 | device | ✅ | 五厂清单实测 | 看板 §三 S-5 |
| #20 | #20 | R7 真机复核：node-pty/sharp/node:sqlite 在真机 bionic | device | ✅ | 三模块真机加载 | 看板 §六 R7 |
| #21 | #21 | R4/U-2 设备登记（serial/型号/Android 版本/国产 ROM） | device | ✅ | `adb -s <serial> shell getprop`（ro.product.device / ro.build.version.release 等） | 看板 §七 U-2 |
| #22 | #22 | R5：DT_NEEDED libnode.so 真机插件加载全链路 | device | ✅ | 插件加载全链路 | 看板 §六 R5 |

只能真机组 = 18 条（#01–#03、#06–#12、#14–#15、#17–#22）；主机可先做 = #04/#05/#16（需 node）；
模拟器可先收窄 = #13。**U-2 五组**（arm64 原生性能/功耗/内存、S-5 深链与国产 ROM、S-6 多档体积内存、G1 30 s 首启与 14 条工具真机跑通、M5 矩阵）真机约 8 小时后到位，均不得以模拟器代答。

## 纪律（写死在脚本行为里）

- 不写 `任务看板.md`（唯一写入者=队长）；不占 emulator-5554/5556（native1 t30 在飞）；
- `engine/prebuilts/` 产物 gitignored，缺失报「需重建或带外取得」，绝不静默跳过、绝不伪造；
- dry-run 退出码 2 是**预期行为**（非崩溃、非静默），清单与原始输出同轮落盘。
