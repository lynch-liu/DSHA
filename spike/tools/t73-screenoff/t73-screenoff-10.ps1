# t73 真机取证：息屏/锁屏冷启 10 轮（screen off -> am start -> 被 AMS 拒 -> 唤醒解锁 -> onResume/onWindowFocus 重武装 -> engine listening）
# 注意：不要用 PowerShell function 包 adb（-d 会被当公共参数吞掉）；统一用 scriptblock $A。
param([string]$Serial = 'd25353bb', [int]$Rounds = 10, [int]$MaxWaitSec = 90, [string]$Tag = 'run')
$ErrorActionPreference = 'Continue'
$adb = 'C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe'
$ev = 'C:\LOCAL\DSHA\repo\spike\evidence\T73-SCREENOFF'
$raw = Join-Path $ev ('raw-' + $Tag)
New-Item -ItemType Directory -Force -Path $raw | Out-Null
$summary = Join-Path $ev ('summary-' + $Tag + '.csv')
$A = { & $adb -s $Serial @args 2>&1 }
'round,asleep_wakefulness,denied_while_asleep,deferred_log,listening_while_asleep,listen_ms_after_wake,engine_listening_seen,terminal_never_listened,freeze_lines,pass,note' | Set-Content -Encoding UTF8 $summary
$pass = 0
for ($i = 1; $i -le $Rounds; $i++) {
  $rr = '{0:D2}' -f $i
  & $A shell input keyevent 223 | Out-Null
  Start-Sleep -Milliseconds 1500
  $pw = (& $A shell dumpsys power | Out-String)
  $wk = if ($pw -match 'mWakefulness=(\w+)') { $Matches[1] } else { 'unknown' }
  & $A shell am force-stop com.dsh.shell | Out-Null
  Start-Sleep -Milliseconds 800
  & $A logcat -c | Out-Null
  $t0 = Get-Date
  & $A shell am start -n com.dsh.shell/.MainActivity | Out-Null
  Start-Sleep -Milliseconds 3000
  $pre = (& $A logcat -d -s ShellActivity EngineService | Out-String)
  $denied = if ($pre -match 'background start not allowed|Not allowed to start service|app is in background') { 1 } else { 0 }
  $deferred = if ($pre -match 'deferring until activity is visible') { 1 } else { 0 }
  $listenAsleep = if ($pre -match 'engine listening') { 1 } else { 0 }
  $pidAsleep = (& $A shell pidof com.dsh.shell | Out-String).Trim()
  $tw = Get-Date
  & $A shell input keyevent 224 | Out-Null
  Start-Sleep -Milliseconds 500
  & $A shell wm dismiss-keyguard | Out-Null
  Start-Sleep -Milliseconds 300
  & $A shell input swipe 540 1900 540 600 200 | Out-Null
  $seen = 0; $ms = ''
  $deadline = $tw.AddSeconds($MaxWaitSec)
  while ((Get-Date) -lt $deadline) {
    Start-Sleep -Milliseconds 1000
    $last = (& $A logcat -d -s ShellActivity EngineService | Out-String)
    if ($last -match 'engine listening') { $seen = 1; $ms = [int]((Get-Date) - $tw).TotalMilliseconds; break }
  }
  Start-Sleep -Milliseconds 2500
  $final = (& $A logcat -d | Out-String)
  Set-Content -Encoding UTF8 -Path (Join-Path $raw ('round-' + $rr + '-logcat.txt')) -Value $final
  $wkAfter = ((& $A shell dumpsys power | Out-String) -replace '(?s).*mWakefulness=(\w+).*','$1')
  $terminal = if ($final -match 'engine never listened') { 1 } else { 0 }
  $freeze = ([regex]::Matches($final, 'OplusHansManager.*freeze')).Count
  $pidWake = (& $A shell pidof com.dsh.shell | Out-String).Trim()
  $ok = if ($seen -eq 1 -and $terminal -eq 0 -and $wk -in @('Asleep','Dozing') -and $denied -eq 1 -and $deferred -eq 1) { 1 } else { 0 }
  if ($ok -eq 1) { $pass++ }
  $note = "pid_asleep=$pidAsleep;pid_after=$pidWake;wk_after=$wkAfter"
  "$i,$wk,$denied,$deferred,$listenAsleep,$ms,$seen,$terminal,$freeze,$ok,$note" | Add-Content -Encoding UTF8 $summary
  Write-Host "round $i : wk=$wk denied=$denied deferred=$deferred asleep_listen=$listenAsleep seen=$seen listen_ms_after_wake=$ms terminal=$terminal freeze=$freeze wk_after=$wkAfter PASS=$ok"
  & $A shell am force-stop com.dsh.shell | Out-Null
  Start-Sleep -Milliseconds 800
}
Write-Host "SUMMARY pass=$pass/$Rounds -> $summary"