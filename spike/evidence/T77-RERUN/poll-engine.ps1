
$adb = "adb -s d25353bb"
& $adb shell am force-stop com.dsh.shell
& $adb shell am start -n com.dsh.shell/.ShellActivity | Out-Null
$t0 = Get-Date
$last = ""
for ($i = 0; $i -lt 14; $i++) {
  Start-Sleep -Seconds 5
  $port = (& $adb shell "logcat -d -s EngineService:* | grep 'engine listening' | tail -1 | grep -oE '127.0.0.1:[0-9]+' | cut -d: -f2").Trim()
  $code = "noport"
  if ($port) { $code = (& $adb shell "run-as com.dsh.shell curl -s -o /dev/null -w %{http_code} --max-time 2 http://127.0.0.1:$port/").Trim() }
  $line = "t+$([int]((Get-Date) - $t0).TotalSeconds)s port=$port http=$code"
  if ($line -ne $last) { Write-Output $line; $last = $line }
}
