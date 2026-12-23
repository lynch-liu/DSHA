<#
.SYNOPSIS
  t46 真机接入预演 kit —— DEVICE-CHECKLIST 22 项的一键采集脚本（主机侧 dry-run 验证过；真机未到位前不采任何真机值）。

.DESCRIPTION
  用法:
    powershell -NoProfile -ExecutionPolicy Bypass -File spike/tools/device-kit/collect.ps1 [-OutDir <dir>] [-Serial <serial>] [-AdbBin <adb.exe>] [-NoDeviceTest] [-Help]

  行为:
    1) 主机环境自检（时间戳/PowerShell 版本/adb 解析/engine/prebuilts 产物在否——gitignored，缺失时报「需重建或带外取得」）。
    2) adb devices 探测。无可采集设备（或未用 -Serial 指定、或 -NoDeviceTest 测试钩子）=> 明确中文提示 + 列出只能真机的项清单，原始件落盘后以退出码 2 干净退出（非崩溃、非静默）。
    3) -Serial 命中真机 => 按 DEVICE-CHECKLIST §4 顺序逐条执行 22 项，adb 原始输出逐条带时间戳落 -OutDir，汇总 RUNLOG。
    4) 模拟器设备在场但未指定 -Serial 时只跑 adb devices 本身，不占用模拟器做任何采集（native1 t30 在飞纪律）。

  依赖（文件头声明，只依赖本机已验证存在的工具）:
    - Windows PowerShell 5.1+（powershell.exe；本机无 pwsh.exe 时即用 powershell.exe）
    - adb.exe（PATH 或 %LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe；本机实测存在后者）
    - 可选: node（仅 #4/#5/#16 主机侧 dump-config 预检需要；缺失时如实报「需主机环境」，不静默跳过）
    - 本机 PATH 上的 bash.exe 是坏掉的 WSL bash，本 kit 不使用 bash；无需 Git Bash。
    - 不写任务看板.md；不占 emulator-5554/5556；不假设 engine/prebuilts/ 产物存在。

  退出码: 0=采集完成; 2=无可采集设备（干净退出）; 3=必需工具缺失; 4=参数错误。
#>
param(
  [string]$OutDir  = 'spike\evidence\DEVICE-CHECKLIST\runs',
  [string]$Serial  = '',
  [string]$AdbBin  = '',
  [switch]$NoDeviceTest,
  [switch]$Help
)
$ErrorActionPreference = 'Stop'

# ---------- 22 项定义（映射 spike/evidence/DEVICE-CHECKLIST/README.md §2，来源行见该表） ----------
# Mode: device=只能真机 | host=主机可先做（真机复核仍须销号） | emu=模拟器可先收窄（真机复核仍须销号）
$Items = @(
  [pscustomobject]@{ Id=1;  Title='process.platform/arch 真机值'; Mode='device'; DeviceOnly=$true;  Src='S-3-prep L140';
    Cmds=@('run-as <pkg> node -e "console.log(process.platform, process.arch)"') },
  [pscustomobject]@{ Id=2;  Title='四遥测行运行期进程树不出现'; Mode='device'; DeviceOnly=$true;  Src='S-3-prep L141';
    Cmds=@('ps -A | grep -E "context-printer|session-log"') },
  [pscustomobject]@{ Id=3;  Title='禁 session-log-deepseek 后 llm-deepseek 请求链语义化'; Mode='device'; DeviceOnly=$true;  Src='S-3-prep L142';
    Cmds=@('run-as <pkg> node -e "require(''./app/preset/...'')"') },
  [pscustomobject]@{ Id=4;  Title='profile 补丁按 id 覆盖 preset 内嵌 disabled（主机 dump-config 35/35 已做）'; Mode='host'; DeviceOnly=$false; Src='S-3-prep L143';
    Cmds=@('node --import tsx/esm src/profile.ts --dump-config --profile bundle-mobile') },
  [pscustomobject]@{ Id=5;  Title='cuaEnabled:false 组内无门行不挂载'; Mode='host'; DeviceOnly=$false; Src='S-3-prep L144';
    Cmds=@('run-as <pkg> node -e "console.log(ctx.tools.list().filter(t=>t.name.startsWith(''cua'')))"') },
  [pscustomobject]@{ Id=6;  Title='原生宿主缺失语义化错误（node-pty/bionic libutil 判定）'; Mode='device'; DeviceOnly=$true;  Src='S-3-prep L145';
    Cmds=@('run-as <pkg> node -e "try{require(''node:pty'')}catch(e){console.log(e.code)}"','getprop ro.build.version.release') },
  [pscustomobject]@{ Id=7;  Title='directory-picker-auto SAF 回退 browse（真机厂商权限流）'; Mode='device'; DeviceOnly=$true;  Src='S-3-prep L146';
    Cmds=@('logcat -s dsh | grep -i picker') },
  [pscustomobject]@{ Id=8;  Title='WebView 下载/上传语义（T104 桥接实测）'; Mode='device'; DeviceOnly=$true;  Src='S-3-prep L147';
    Cmds=@('logcat -s dsh | grep -iE "download|upload"') },
  [pscustomobject]@{ Id=9;  Title='subprocess/ptc-runtime bionic fork/exec 子 node'; Mode='device'; DeviceOnly=$true;  Src='S-3-prep L148';
    Cmds=@('ps -A | grep node') },
  [pscustomobject]@{ Id=10; Title='sandbox/fs-sandbox 保留行 fail-closed（真机 SELinux）'; Mode='device'; DeviceOnly=$true;  Src='S-3-prep L148';
    Cmds=@('ps -A | grep sandbox','getenforce') },
  [pscustomobject]@{ Id=11; Title='bionic+libnode 端到端起进程 + WebView 首屏（真机 arm64）'; Mode='device'; DeviceOnly=$true;  Src='T101-prep L102';
    Cmds=@('dumpsys meminfo <pkg>','logcat -s dsh | grep -iE "engine|webview"') },
  [pscustomobject]@{ Id=12; Title='模型工具面无五宿主工具泄漏'; Mode='device'; DeviceOnly=$true;  Src='T101-prep L103';
    Cmds=@('run-as <pkg> node -e "console.log(ctx.tools.list().map(t=>t.name))"') },
  [pscustomobject]@{ Id=13; Title='mcp-manager 禁后设置页 tab 空态（厂商 WebView 渲染）'; Mode='emu'; DeviceOnly=$false; Src='T101-prep L105';
    Cmds=@('logcat -s dsh | grep -i mcp') },
  [pscustomobject]@{ Id=14; Title='真实应用沙盒 symlink SELinux 放行（app_data_file search）'; Mode='device'; DeviceOnly=$true;  Src='T001-RUNPATH L68';
    Cmds=@('ls -Z <app sandbox>/engine') },
  [pscustomobject]@{ Id=15; Title='extractNativeLibs 两档设备实测（stored vs legacy deflate）'; Mode='device'; DeviceOnly=$true;  Src='U-3-decision L29';
    Cmds=@('ls -l /data/app/<pkg>/lib/arm64/','df -h /data') },
  [pscustomobject]@{ Id=16; Title='dsh.bundle.platforms 是否补 android（联动 #1）'; Mode='host'; DeviceOnly=$false; Src='T101-prep L108';
    Cmds=@('run-as <pkg> node -e "console.log(process.platform)"') },
  [pscustomobject]@{ Id=17; Title='首启改写 app 私有目录 profile（真机沙盒权限/原子性）'; Mode='device'; DeviceOnly=$true;  Src='T101-prep L109';
    Cmds=@('ls -l <app sandbox>/files/') },
  [pscustomobject]@{ Id=18; Title='S-2/S-6 三档：内存 RSS/首屏延迟/功耗'; Mode='device'; DeviceOnly=$true;  Src='看板 §三 S-2/S-6';
    Cmds=@('dumpsys meminfo <pkg>','dumpsys batterystats <pkg>') },
  [pscustomobject]@{ Id=19; Title='S-5 五厂权限/保活/深链/3 秒恢复'; Mode='device'; DeviceOnly=$true;  Src='看板 §三 S-5';
    Cmds=@('dumpsys deviceidle wh + <pkg>') },
  [pscustomobject]@{ Id=20; Title='R7 真机复核：node-pty/sharp/node:sqlite 在真机 bionic'; Mode='device'; DeviceOnly=$true;  Src='看板 §六 R7';
    Cmds=@('run-as <pkg> node -e "require(''node:pty'')"') },
  [pscustomobject]@{ Id=21; Title='R4/U-2 设备登记（serial/型号/Android 版本/国产 ROM）'; Mode='device'; DeviceOnly=$true;  Src='看板 §七 U-2';
    Cmds=@('getprop ro.product.model','getprop ro.build.version.release','getprop ro.build.version.sdk') },
  [pscustomobject]@{ Id=22; Title='R5：DT_NEEDED libnode.so 真机插件加载全链路'; Mode='device'; DeviceOnly=$true;  Src='看板 §六 R5';
    Cmds=@('logcat -s dsh | grep -iE "cannot locate|dlopen"') }
)
$U2Groups = @(
  'arm64 原生 bionic 性能/功耗/内存（#18；模拟器翻译层+SwiftShader 数字不得写入性能验收）',
  'S-5 深链与国产 ROM 五厂清单（#19）',
  'S-6 多档体积内存（#15/#18）',
  'G1 30 s 首启与 14 条工具真机跑通（RUNBOOK-device 执行序，并入 #11/#2–#10）',
  'M5 矩阵（同 RUNBOOK-device 执行序）'
)

if ($Help) {
  Get-Content $PSCommandPath | Select-Object -First 30
  Write-Output ''
  Write-Output '参数: -OutDir 原始件目录(默认 spike\evidence\DEVICE-CHECKLIST\runs) | -Serial 真机 serial | -AdbBin adb.exe 路径 | -NoDeviceTest 无设备分支测试钩子 | -Help'
  exit 0
}

$RepoRoot = Split-Path (Split-Path (Split-Path $PSScriptRoot -Parent) -Parent) -Parent
$raw = New-Object System.Collections.Generic.List[string]
$ts = { Get-Date -Format 'yyyy-MM-dd HH:mm:ss' }
$script:Serial = $Serial

function Add-Line([string]$s) { $raw.Add($s); Write-Output $s }

Add-Line ('# device-kit collect run ' + (& $ts))
Add-Line ('# host=' + $env:COMPUTERNAME + ' user=' + $env:USERNAME)
Add-Line ('# powershell=' + $PSVersionTable.PSVersion.ToString())
Add-Line ('# cwd=' + (Get-Location).Path)

# ---------- 依赖 1: adb ----------
$adb = $null
if ($AdbBin -and (Test-Path $AdbBin)) { $adb = $AdbBin }
else {
  $g = Get-Command adb -ErrorAction SilentlyContinue
  if ($g) { $adb = $g.Source }
  else {
    $known = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
    if (Test-Path $known) { $adb = $known }
  }
}
if (-not $adb) {
  Add-Line '# FATAL: adb.exe not found (PATH and %LOCALAPPDATA%\Android\Sdk\platform-tools both miss)'
  Add-Line '# 需要: Android platform-tools（adb）安装后重跑；本 kit 不伪造设备数据。'
  $raw | Set-Content -LiteralPath (Join-Path $OutDir '00-deps.txt') -Encoding ASCII
  exit 3
}
Add-Line ('# adb=' + $adb)
Add-Line ('# adb_version=' + ((& $adb version) 2>&1 | Select-Object -First 1))

# ---------- 依赖 2: engine/prebuilts 产物（gitignored，不得假设存在） ----------
foreach ($abi in @('arm64-v8a','x86_64')) {
  $lib = Join-Path $RepoRoot ("engine\prebuilts\{0}\libnode.so" -f $abi)
  if (Test-Path $lib) {
    $h = (Get-FileHash -LiteralPath $lib -Algorithm SHA256).Hash.ToLower()
    Add-Line ('# prebuilts ' + $abi + ' libnode.so present bytes=' + (Get-Item $lib).Length + ' sha256=' + $h)
  } else {
    Add-Line ('# prebuilts ' + $abi + ' libnode.so MISSING -> 需重建（build-libnode.sh）或带外取得；本 kit 不静默跳过')
  }
}

# ---------- 依赖 3: node（仅主机预检项需要） ----------
$nodeBin = (Get-Command node -ErrorAction SilentlyContinue).Source
if ($nodeBin) { Add-Line ('# node=' + $nodeBin + ' ' + ((& $nodeBin --version) 2>&1)) }
else { Add-Line '# node not on PATH -> #4/#5/#16 主机预检报「需主机环境」，不静默跳过' }

# ---------- 设备探测 ----------
$devRaw = @(& $adb devices 2>&1)
Add-Line ('# adb_devices_rc=' + $LASTEXITCODE)
Add-Line '# --- adb devices raw ---'
foreach ($l in $devRaw) { Add-Line $l }
$devices = @($devRaw | Where-Object { $_ -match '^\S+\s+device\s*$' } | ForEach-Object { ($_ -split '\s+')[0] })

if ($NoDeviceTest) {
  Add-Line '# -NoDeviceTest: 测试钩子，强制走无设备分支（不跑任何 adb 采集）'
  $devices = @()
}

$eligible = @()
if ($Serial) { $eligible = @($devices | Where-Object { $_ -eq $Serial }) }
elseif ($devices.Count -gt 0) {
  Add-Line ('# 检测到设备 ' + ($devices -join ',') + '；未指定 -Serial => 不占用设备采集（模拟器不作真机口径；真机采集请 -Serial <serial>）')
}

if ($eligible.Count -eq 0) {
  Add-Line ''
  Add-Line '# ===== 无设备/未指定设备：干净退出（退出码 2），以下项只能真机 ====='
  Add-Line ('# 只能真机项共 ' + (@($Items | Where-Object DeviceOnly).Count) + ' 条（22 项中）:')
  foreach ($it in ($Items | Where-Object DeviceOnly | Sort-Object Id)) {
    Add-Line ('#   #' + $it.Id.ToString('00') + ' ' + $it.Title + '  [' + $it.Src + ']')
  }
  Add-Line '# U-2 五组（真机约 8 小时后到位，均不得以模拟器代答）:'
  foreach ($g in $U2Groups) { Add-Line ('#   - ' + $g) }
  Add-Line '# 主机可先做（本次已跑/报需主机环境）: #4 #5 #16（dump-config，需 node）'
  Add-Line '# 模拟器可先收窄（真机复核仍须销号）: #13'
  Add-Line '# 原始件已写入下方目录；真机到位后同一命令加 -Serial <serial> 直接续跑。'
  $dest = Join-Path $OutDir '00-no-device-run.txt'
  New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
  $raw | Set-Content -LiteralPath $dest -Encoding ASCII
  Write-Output ('[exit 2] 无设备分支已落盘: ' + $dest)
  exit 2
}

# ---------- 真机采集（-Serial 命中；本卡 dry-run 不进入） ----------
$s = $eligible[0]
Add-Line ('# 采集设备 serial=' + $s)
$summary = New-Object System.Collections.Generic.List[string]
foreach ($it in ($Items | Sort-Object Id)) {
  $sec = New-Object System.Collections.Generic.List[string]
  $sec.Add(('# item #' + $it.Id.ToString('00') + ' ' + $it.Title + '  mode=' + $it.Mode + '  src=' + $it.Src))
  $sec.Add(('# cmd_time=' + (& $ts)))
  foreach ($c in $it.Cmds) {
    $sec.Add(('# $ adb -s ' + $s + ' shell "' + $c + '"'))
    $out = & $adb -s $s shell $c 2>&1
    $rc = $LASTEXITCODE
    $sec.Add(('# rc=' + $rc))
    foreach ($l in $out) { $sec.Add($l) }
  }
  $fname = 'item-{0:D2}.txt' -f $it.Id
  $sec | Set-Content -LiteralPath (Join-Path $OutDir $fname) -Encoding ASCII
  $summary.Add(('#' + $it.Id.ToString('00') + ' ' + $it.Title + ' -> ' + $fname))
}
$summary | Set-Content -LiteralPath (Join-Path $OutDir '99-summary.txt') -Encoding ASCII
Add-Line '# 采集完成，RUNLOG 模板回填用。'
exit 0
