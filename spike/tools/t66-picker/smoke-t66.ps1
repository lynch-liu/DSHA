# t66 end-to-end picker acceptance: cold start -> SPA first screen -> dump UI -> screenshot.
# Modeled on smoke-t72.ps1 (wake/unlock/cold start/entryUrl parse/forward); adds UI layer capture.
# Usage: powershell -NoProfile -ExecutionPolicy Bypass -File smoke-t66.ps1 [-Device d25353bb] [-FwdPort 18430]
param(
    [string]$Device = 'd25353bb',
    [int]$FwdPort = 18430
)
$ErrorActionPreference = 'Continue'
$OutputEncoding = [Text.Encoding]::UTF8
$adb = @('C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe','C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe') | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $adb) { Write-Output 'FAIL: adb not found'; exit 1 }
$Ev = 'C:\LOCAL\DSHA\repo\spike\evidence\T66-PICKER\raw'
New-Item -ItemType Directory -Force -Path $Ev | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$log = Join-Path $Ev ('smoke-t66-' + $stamp + '.log')
function Say($m) { Write-Output $m; Add-Content -Path $log -Value $m }

Say ('=== t66 smoke ' + $stamp + ' device=' + $Device + ' fwd=' + $FwdPort + ' ===')
Say '--- stage 0: wake + unlock + cold start ---'
& $adb -s $Device shell input keyevent 26 2>$null | Out-Null
Start-Sleep -Milliseconds 600
& $adb -s $Device shell input keyevent 26 2>$null | Out-Null
& $adb -s $Device shell svc power stayon true 2>$null | Out-Null
Start-Sleep -Milliseconds 600
& $adb -s $Device shell wm dismiss-keyguard 2>$null | Out-Null
& $adb -s $Device shell input touchscreen swipe 540 1800 540 700 300 2>$null | Out-Null
& $adb -s $Device logcat -c 2>$null | Out-Null
& $adb -s $Device shell am force-stop com.dsh.shell 2>$null | Out-Null
Start-Sleep -Seconds 2
& $adb -s $Device shell am start -n com.dsh.shell/.MainActivity 2>&1 | ForEach-Object { Say ('am start: ' + $_) }

Say '--- stage 1: poll entryUrl from logcat ---'
$port = $null; $token = $null
for ($i = 0; $i -lt 60; $i++) {
    Start-Sleep -Seconds 2
    $lines = @(& $adb -s $Device logcat -d 2>$null | Select-String 'entryUrl')
    if ($lines) {
        $entryLine = ($lines | Select-Object -Last 1).Line
        if ($entryLine -match '127\.0\.0\.1:(\d+)/\?token=([A-Za-z0-9_-]+)') {
            $port = $matches[1]; $token = $matches[2]
            Say ('logcat: ' + $entryLine.Trim())
            Say ('parsed port=' + $port + ' token=' + $token)
            break
        }
    }
}
if (-not $port) {
    Say 'FAIL: no entryUrl; recent shell lines:'
    & $adb -s $Device logcat -d -t 800 2>$null | Select-String -Pattern 'ShellActivity|EngineService|Background start' | Select-Object -Last 8 | ForEach-Object { Say ('  ' + $_.Line.Trim()) }
    Say 'RESULT: FAIL (no entryUrl)'
    exit 1
}

Say '--- stage 2: forward + entry redirect + auth cookie ---'
& $adb -s $Device forward --remove ('tcp:' + $FwdPort) 2>$null | Out-Null
& $adb -s $Device forward ('tcp:' + $FwdPort) ('tcp:' + $port) 2>&1 | ForEach-Object { Say ('forward: ' + $_) }
$base = 'http://127.0.0.1:' + $FwdPort
$resp = @(curl.exe -s -i ($base + '/?token=' + $token))
$resp | Set-Content -Path (Join-Path $Ev ('smoke-t66-' + $stamp + '-entry.txt')) -Encoding ascii
$ck = ($resp | Select-String -Pattern '^set-cookie:\s*([^;]+)' | ForEach-Object { $_.Matches[0].Groups[1].Value }) -join '; '
if (-not $ck) { Say 'FAIL: no set-cookie'; Say 'RESULT: FAIL (auth)'; exit 1 }
Say ('cookie captured: ' + $ck.Substring(0, [Math]::Min(60, $ck.Length)) + '...')

Say '--- stage 3: wait for SPA first screen (engine boot + webview load) ---'
Start-Sleep -Seconds 25
& $adb -s $Device shell uiautomator dump /data/local/tmp/t66-ui.xml 2>&1 | ForEach-Object { Say ('dump cmd: ' + $_) }
$xml = & $adb -s $Device exec-out cat /data/local/tmp/t66-ui.xml 2>$null
$uiFile = Join-Path $Ev ('t66-ui-' + $stamp + '.xml')
[IO.File]::WriteAllText($uiFile, $xml, (New-Object Text.UTF8Encoding($false)))
Say ('ui xml saved: ' + $uiFile + ' len=' + $xml.Length)
Say ('has WebView node: ' + ($xml -match 'webkit'))
$clickables = [regex]::Matches($xml, '<node[^>]*clickable="true"[^>]*>') | ForEach-Object { $_.Value }
Say ('clickable nodes: ' + $clickables.Count)
$clickables | Select-Object -First 15 | ForEach-Object { Say ('  CLICK: ' + $_.Substring(0, [Math]::Min(300, $_.Length))) }
$texts = [regex]::Matches($xml, 'text="([^"]+)"') | ForEach-Object { $_.Groups[1].Value } | Where-Object { $_ -ne '' }
Say ('texts: ' + ($texts -join ' | '))

Say '--- stage 4: screenshot ---'
& $adb -s $Device shell screencap -p /sdcard/t66-screen.png 2>$null | Out-Null
$png = Join-Path $Ev ('t66-screen-' + $stamp + '.png')
& $adb -s $Device pull /sdcard/t66-screen.png $png 2>&1 | ForEach-Object { Say ('pull: ' + $_) }
& $adb -s $Device shell rm /sdcard/t66-screen.png 2>$null | Out-Null
if (Test-Path $png) { Say ('screenshot bytes: ' + (Get-Item $png).Length) }

Say '--- stage 5: shell activity logcat excerpt ---'
& $adb -s $Device logcat -d 2>$null | Select-String -Pattern 'ShellActivity|EngineService|engine listening|CSP intercept|console ' | Select-Object -Last 30 | ForEach-Object { Say ('  LC: ' + $_.Line.Substring(0, [Math]::Min(230, $_.Line.Length))) }
Say ('=== t66 smoke done port=' + $port + ' ===')