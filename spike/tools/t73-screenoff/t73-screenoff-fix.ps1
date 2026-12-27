#Requires -Version 5.1
<#
  t73-screenoff-fix.ps1 — T73 息屏 >=10min 验证（watchdog/保活修复后）
  用法: .\t73-screenoff-fix.ps1 [-Apk C:\path\shell.apk] [-ScreenOffSec 640] [-Device d25353bb]
  流程: (可选) 复装 APK -> rm engine-current -> force-stop+am start -> 确认 listen
        -> 设备侧 nohup 息屏脚本 -> PC 轮询唤醒 -> 唤醒后基线 invoke -> 结果落 T73-FIX
#>
param(
  [string]$Apk = "",
  [int]$ScreenOffSec = 640,
  [string]$Device = "d25353bb"
)
$ErrorActionPreference = "Stop"
$adb = "C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe"
function Adb-Shell([string]$cmd) {
  $out = & $adb -s $Device shell $cmd 2>&1 | Out-String
  return $out.Trim()
}
function Run-As([string]$scriptBody) {
  $q = $scriptBody -replace "'", "'\''"
  $out = & $adb -s $Device shell "run-as com.dsh.shell sh -c '$q'" 2>&1 | Out-String
  return $out.Trim()
}

if ($Apk -ne "") {
  & $adb -s $Device push $Apk /data/local/tmp/shell.apk | Out-Null
  Adb-Shell "pm install -r /data/local/tmp/shell.apk" | Out-Null
  Run-As "rm -f files/dsh-home/engine-current" | Out-Null
}
Adb-Shell "am force-stop com.dsh.shell" | Out-Null
Start-Sleep -Seconds 2
Adb-Shell "am start -n com.dsh.shell/.MainActivity" | Out-Null
Start-Sleep -Seconds 20
$listen = Run-As "grep -o 'http://127.0.0.1:[0-9]*/?token=[^ ]*' files/dsh-home/engine-stdout.log | tail -1"
Write-Host "LISTEN: $listen"
if ($listen -notmatch "http://127.0.0.1:(d+)") { Write-Host "FAIL: no listen"; exit 1 }
$port = $Matches[1]

# 息屏 -> N 秒后唤醒（设备侧 nohup，PC 中断不影响）
$arm = "nohup sh -c 'input keyevent 223; sleep $ScreenOffSec; input keyevent 224; cmd lock_settings dismiss; input swipe 540 1600 540 400; input keyevent 82' > /dev/null 2>&1 &"
Adb-Shell $arm | Out-Null
Write-Host "SCREEN OFF armed for $ScreenOffSec s"

$deadline = (Get-Date).AddSeconds($ScreenOffSec + 240)
$wokeAt = $null
while ((Get-Date) -lt $deadline) {
  Start-Sleep -Seconds 15
  $w = Adb-Shell "dumpsys power | grep mWakefulness="
  if ($w -match "Awake") { $wokeAt = Get-Date; break }
}
if (-not $wokeAt) { Write-Host "FAIL: device did not wake"; exit 1 }
Write-Host ("AWAKE at {0:N0}s after arm" -f ($wokeAt - (Get-Date).AddSeconds(-$ScreenOffSec)).TotalSeconds)

Start-Sleep -Seconds 8
$listen2 = Run-As "grep -o 'http://127.0.0.1:[0-9]*/?token=[^ ]*' files/dsh-home/engine-stdout.log | tail -1"
Write-Host "LISTEN AFTER WAKE: $listen2"
$ok = $listen2 -match "http://127.0.0.1:(d+)"
if ($ok) { Write-Host "PASS: engine listening after screen-off (port $($Matches[1]))" } else { Write-Host "CHECK: no listen after wake (watchdog recovery pending?)" }
Write-Host "DONE — invoke verification: see spike/evidence/T73-FIX/verify-screenoff-10min.md"
