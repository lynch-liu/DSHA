# Soak driver: start app, dismiss notice, run real conversations for $Minutes minutes, sample meminfo.
# Usage: D11-ACCEPT-soak2.ps1 -Minutes 4
param([int]$Minutes = 4)
$ErrorActionPreference = "Continue"
$serial = "adb-d25353bb-79Eu9K._adb-tls-connect._tcp"
$adb = "C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe"
$adbArgs = @("-s", $serial)
$log = "C:\LOCAL\DSHA\repo\spike\evidence\D11-ACCEPT-soak2-log.txt"

function AdbShell($cmd) { & $adb @adbArgs shell $cmd 2>&1 | Out-String }
function CdpEval($expr) {
  powershell -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\tools\D11-ACCEPT-cdp2.ps1" -Method Runtime.evaluate -Expression $expr 2>$null
}
function CdpMouse($x, $y) {
  powershell -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\tools\D11-ACCEPT-cdpmouse.ps1" -X $x -Y $y 2>$null
}

# 1. start app
AdbShell "am start -n com.dsh.shell/.MainActivity" | Out-Null
Start-Sleep -Seconds 8

# 2. find + forward webview socket
$sock = $null
for ($i = 0; $i -lt 20; $i++) {
  $line = AdbShell "cat /proc/net/unix | grep webview_devtools_remote" | Select-String -Pattern "webview_devtools_remote_(\d+)" | Select-Object -First 1
  if ($line) { $sock = $line.Matches[0].Groups[1].Value; break }
  Start-Sleep -Seconds 3
}
if (-not $sock) { Write-Output "ERR: no webview socket"; exit 1 }
& $adb @adbArgs forward --remove tcp:9222 2>$null | Out-Null
& $adb @adbArgs forward tcp:9222 "localabstract:webview_devtools_remote_$sock" | Out-Null
Write-Output "sock=$sock"

# 3. wait for page ready + dismiss notice dialog
$ready = $false
for ($i = 0; $i -lt 25; $i++) {
  $st = CdpEval "document.readyState + '|' + document.querySelectorAll('div.OZObZq_dialog').length + '|' + (document.querySelector('button.pE-hgG_primary') ? document.querySelector('button.pE-hgG_primary').disabled : 'nobtn')"
  if ($st -match "complete") {
    if ($st -match "complete\|1\|false") {
      CdpMouse 205 658 | Out-Null
      Start-Sleep -Seconds 4
      $aft = CdpEval "document.querySelectorAll('div.OZObZq_dialog').length + '|' + (document.querySelector('div.GArQ0q_input') ? 'composer-yes' : 'composer-no')"
      Write-Output "after-click: $aft"
      if ($aft -match "^0\|composer-yes") { $ready = $true; break }
    } elseif ($st -match "complete\|0\|") {
      $c = CdpEval "(document.querySelector('div.GArQ0q_input') ? 'composer-yes' : 'composer-no')"
      Write-Output "no-dialog: $c"
      if ($c -match "composer-yes") { $ready = $true; break }
    }
  }
  Start-Sleep -Seconds 3
}
if (-not $ready) { Write-Output "ERR: SPA not ready"; exit 1 }
Write-Output "ready=true"

# 4. soak loop
$end = (Get-Date).AddMinutes($Minutes)
$iter = 0
$prompts = @("Write a short poem about the sea","Explain recursion with a daily-life example","Summarize Romeo and Juliet in one sentence","What is light refraction?","Describe autumn in a few sentences","Explain TCP three-way handshake","What is a closure? Give an example","Describe a heavy rain","Why do databases use indexes?","Write a micro-fiction about a cat","What is the difference between process and thread?","Describe a city at dusk","Explain HTTP vs HTTPS","What is object-oriented programming?","Describe a quiet library")
while ((Get-Date) -lt $end) {
  $iter++
  $p = $prompts[($iter - 1) % $prompts.Length]
  # focus composer via CDP mouse click at its center
  $r = CdpEval "var d=document.querySelector('div.GArQ0q_input'); d?Math.round(d.getBoundingClientRect().x+d.clientWidth/2)+'|'+Math.round(d.getBoundingClientRect().y+d.clientHeight/2):'none'"
  if ($r -match "^\d+\|\d+$") {
    $xy = $r -split '\|'
    CdpMouse $xy[0] $xy[1] | Out-Null
    Start-Sleep -Milliseconds 500
  }
  powershell -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\tools\D11-ACCEPT-cdp2.ps1" -Method Runtime.evaluate -Expression "document.querySelector('div.GArQ0q_input')?1:0" 2>$null | Out-Null
  # type via Input.insertText
  powershell -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\tools\D11-ACCEPT-cdp2.ps1" -Method Input.insertText -Expression $p 2>$null | Out-Null
  Start-Sleep -Milliseconds 400
  # press Enter
  powershell -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\tools\D11-ACCEPT-cdp2.ps1" -Method Input.dispatchKeyEvent -Expression '{"type":"keyDown","key":"Enter","code":"Enter","windowsVirtualKeyCode":13,"nativeVirtualKeyCode":13}' 2>$null | Out-Null
  powershell -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\tools\D11-ACCEPT-cdp2.ps1" -Method Input.dispatchKeyEvent -Expression '{"type":"keyUp","key":"Enter","code":"Enter","windowsVirtualKeyCode":13,"nativeVirtualKeyCode":13}' 2>$null | Out-Null
  # sample meminfo
  $mi = AdbShell "dumpsys meminfo com.bili.dsh"
  $pss = ($mi -split "`n" | Select-String "TOTAL PSS" | Select-Object -First 1) -replace '.*TOTAL PSS:?\s*','' -replace '\s*kB',''
  $rss = ($mi -split "`n" | Select-String "TOTAL RSS" | Select-Object -First 1) -replace '.*TOTAL RSS:?\s*','' -replace '\s*kB',''
  $ts = (Get-Date).ToString("HH:mm:ss")
  Add-Content -Path $log -Value "$ts iter=$iter pssKB=$pss rssKB=$rss prompt=$p"
  Write-Output "$ts iter=$iter pssKB=$pss rssKB=$rss"
  Start-Sleep -Seconds 60
}
Write-Output "soak-done iters=$iter"
