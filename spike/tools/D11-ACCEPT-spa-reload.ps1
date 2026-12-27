# Clean-slate SPA load: restart app, wait for Continue enabled, click it via CDP mouse, verify SPA loads
$ErrorActionPreference = "Continue"
$serial = "adb-d25353bb-79Eu9K._adb-tls-connect._tcp"
$cdp = { param($m, $e) powershell -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\tools\D11-ACCEPT-cdp2.ps1" -Method $m -Expression $e }
$mouse = { param($x, $y) powershell -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\tools\D11-ACCEPT-cdpmouse.ps1" -X $x -Y $y }
& adb -s $serial shell "am force-stop com.dsh.shell" | Out-Null
Start-Sleep -Seconds 3
& adb -s $serial shell "am start -n com.dsh.shell/.MainActivity" | Out-Null
$loaded = $false
for ($i = 0; $i -lt 40; $i++) {
  Start-Sleep -Seconds 5
  $state = & $cdp Runtime.evaluate "document.readyState + '|' + document.querySelectorAll('div.OZObZq_dialog').length + '|' + (document.querySelector('button.pE-hgG_primary') ? document.querySelector('button.pE-hgG_primary').disabled : 'nobtn') + '|' + document.body.innerText.length"
  Write-Output "poll $i => $state"
  if ($state -match "complete\|1\|false\|") {
    & $mouse 205 658 | Out-Null
    Start-Sleep -Seconds 3
    $after = & $cdp Runtime.evaluate "document.querySelectorAll('div.OZObZq_dialog').length + '|' + document.body.innerText.length"
    Write-Output "after click => $after"
    if ($after -match "^0\|") { $loaded = $true; break }
  }
  if ($state -match "complete\|0\|") { $loaded = $true; break }
}
$sock = (& adb -s $serial shell "cat /proc/net/unix | grep webview_devtools_remote" | Select-String -Pattern "webview_devtools_remote_(\d+)" | ForEach-Object { $_.Matches[0].Groups[1].Value } | Select-Object -First 1)
if ($sock) { & adb -s $serial forward tcp:9222 localabstract:webview_devtools_remote_$sock | Out-Null }
Write-Output "loaded=$loaded webviewPid=$sock"
