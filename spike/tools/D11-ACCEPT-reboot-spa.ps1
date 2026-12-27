# Reboot device, start app, wait for engine ready, dismiss notice, verify composer
$ErrorActionPreference = "Continue"
$serial = "adb-d25353bb-79Eu9K._adb-tls-connect._tcp"
$cdp = { param($m, $e) powershell -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\tools\D11-ACCEPT-cdp2.ps1" -Method $m -Expression $e }
$mouse = { param($x, $y) powershell -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\tools\D11-ACCEPT-cdpmouse.ps1" -X $x -Y $y }
& adb -s $serial reboot | Out-Null
Start-Sleep -Seconds 55
& adb -s $serial shell "am start -n com.dsh.shell/.MainActivity" | Out-Null
$ok = $false
for ($i = 0; $i -lt 30; $i++) {
  Start-Sleep -Seconds 6
  $sock = (& adb -s $serial shell "cat /proc/net/unix | grep webview_devtools_remote" | Select-String -Pattern "webview_devtools_remote_(\d+)" | ForEach-Object { $_.Matches[0].Groups[1].Value } | Select-Object -First 1)
  if ($sock) { & adb -s $serial forward --remove tcp:9222 2>$null | Out-Null; & adb -s $serial forward tcp:9222 localabstract:webview_devtools_remote_$sock | Out-Null }
  $st = & $cdp Runtime.evaluate "document.readyState + '|' + document.querySelectorAll('div.OZObZq_dialog').length + '|' + (document.querySelector('button.pE-hgG_primary') ? document.querySelector('button.pE-hgG_primary').disabled : 'nobtn')"
  if ($st -match "complete\|1\|false") {
    & $mouse 205 658 | Out-Null
    Start-Sleep -Seconds 4
    $aft = & $cdp Runtime.evaluate "document.querySelectorAll('div.OZObZq_dialog').length + '|' + document.body.innerText.length"
    if ($aft -match "^0\|") { $ok = $true; break }
  }
  if ($st -match "complete\|0\|") { $ok = $true; break }
}
Write-Output "ok=$ok"
if ($ok) {
  $v = & $cdp Runtime.evaluate "(document.querySelector('div.GArQ0q_input') ? 'composer-yes' : 'composer-no')"
  Write-Output $v
}
