# Soak loop only: app is up, dialog dismissed, composer ready. Usage: D11-ACCEPT-soakloop.ps1 -Minutes 4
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
  powershell -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\tools\D11-ACCEPT-cdpmouse2.ps1" -X $x -Y $y 2>$null
}

$end = (Get-Date).AddMinutes($Minutes)
$iter = [int](Select-String -Path $log -Pattern '^(\d\d:\d\d:\d\d) iter=' | Measure-Object).Count
$iter = [Math]::Max(1, $iter)
$prompts = @("Write a short poem about the sea","Explain recursion with a daily-life example","Summarize Romeo and Juliet in one sentence","What is light refraction?","Describe autumn in a few sentences","Explain TCP three-way handshake","What is a closure? Give an example","Describe a heavy rain","Why do databases use indexes?","Write a micro-fiction about a cat","What is the difference between process and thread?","Describe a city at dusk","Explain HTTP vs HTTPS","What is object-oriented programming?","Describe a quiet library")
while ((Get-Date) -lt $end) {
  $iter++
  $p = $prompts[($iter - 1) % $prompts.Length]
  $r = CdpEval "var d=document.querySelector('div.GArQ0q_input'); d?Math.round(d.getBoundingClientRect().x+d.clientWidth/2)+'|'+Math.round(d.getBoundingClientRect().y+d.clientHeight/2):'none'"
  if ($r -match "^\d+\|\d+$") {
    $xy = ($r -split '\|')
    CdpMouse $xy[0] $xy[1] | Out-Null
    Start-Sleep -Milliseconds 600
  }
  powershell -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\tools\D11-ACCEPT-cdp2.ps1" -Method Input.insertText -Text $p 2>$null | Out-Null
  Start-Sleep -Milliseconds 500
  powershell -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\tools\D11-ACCEPT-cdp2.ps1" -Method Input.dispatchKeyEvent -Key 13 -KeyType "rawKeyDown" 2>$null | Out-Null
  powershell -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\tools\D11-ACCEPT-cdp2.ps1" -Method Input.dispatchKeyEvent -Key 13 -KeyType "keyUp" 2>$null | Out-Null
  Start-Sleep -Seconds 20
  $mi = AdbShell "dumpsys meminfo com.dsh.shell"
  $pss = ($mi -split "`n" | Select-String "TOTAL PSS" | Select-Object -First 1) -replace '.*TOTAL PSS:?\s*','' -replace '\s*kB',''
  $rss = ($mi -split "`n" | Select-String "TOTAL RSS" | Select-Object -First 1) -replace '.*TOTAL RSS:?\s*','' -replace '\s*kB',''
  $ts = (Get-Date).ToString("HH:mm:ss")
  Add-Content -Path $log -Value "$ts iter=$iter pssKB=$pss rssKB=$rss prompt=$p"
  Write-Output "$ts iter=$iter pssKB=$pss rssKB=$rss"
  Start-Sleep -Seconds 40
}
Write-Output "soak-done iters=$iter"
