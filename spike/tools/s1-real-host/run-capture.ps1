# t19 S-1 real-first-screen capture on emulator-5556.
# Dev-bridge path (per captain ruling): the REAL Host runs on the Windows host
# (same dsh-src build as step 1), and adb reverse bridges device 127.0.0.1:8786
# to host 127.0.0.1:8788. The WebView therefore loads the real product first
# screen over the loopback domain that the NSC config exempts for cleartext.
# This is NOT the final APK transport form (that is the on-device engine of the
# t17 contract); it is the legal intermediate step for S-1 UI verification.
param(
    [string]$Serial = 'emulator-5556',
    [int]$AdbPort = 9222,
    [string]$Node = 'C:\Users\ishan\.dsh\dsh-runtimes\dsh-next-primary-runtime\dependencies\node\bin\node.exe',
    [string]$EvidenceDir = 'C:\LOCAL\DSHA\repo\spike\evidence\S-1\real-host',
    [string]$HostUrl = 'http://127.0.0.1:8786/?token=psRKY4nwVQbf5jyha01fKEZUKlWoM-WAt53m57HTMiA',
    [int]$SettleMs = 20000
)
$ErrorActionPreference = 'Continue'
$adb = 'C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe'
$tools = $PSScriptRoot
New-Item -ItemType Directory -Force -Path $EvidenceDir | Out-Null

# Dev bridge: device loopback 8786 -> host loopback 8788 (the real Host).
& $adb -s $Serial reverse --remove tcp:8786 2>$null | Out-Null
& $adb -s $Serial reverse tcp:8786 tcp:8788 | Out-Null
$reverseLine = (& $adb -s $Serial reverse --list) -join "`n"
$reverseLine | Set-Content -Encoding UTF8 (Join-Path $EvidenceDir 'adb-reverse.txt')

& $adb -s $Serial install -r (Join-Path $tools 'build\s1-real-host.apk') 2>&1 | Set-Content -Encoding UTF8 (Join-Path $EvidenceDir 'install.txt')

& $adb -s $Serial logcat -c
& $adb -s $Serial shell am force-stop com.dsh.s1real
& $adb -s $Serial shell am start -n com.dsh.s1real/.MainActivity --es url $HostUrl | Out-Null
Write-Output 'launched; waiting for WebView + CDP socket'
Start-Sleep -Seconds 6
$pidv = ((& $adb -s $Serial shell pidof com.dsh.s1real) -join '').Trim()
Write-Output "app pid=$pidv"
& $adb -s $Serial forward "tcp:$AdbPort" "localabstract:webview_devtools_remote_$pidv" | Out-Null
$raw = (& curl.exe -s "http://127.0.0.1:$AdbPort/json/list") -join "`n"
$raw | Set-Content -Encoding UTF8 (Join-Path $EvidenceDir 'target.json')
$list = $raw | ConvertFrom-Json
$ws = ([uri]$list[0].webSocketDebuggerUrl).AbsolutePath
Write-Output "CDP target=$($list[0].id) wsPath=$ws"

$prefixPath = Join-Path $EvidenceDir '01-devbridge-real-host'
$o = & $Node (Join-Path $tools 'cdp.mjs') capture "http://127.0.0.1:$AdbPort" $ws $prefixPath $HostUrl $SettleMs 2>&1
$o | ForEach-Object { if ($_.Length -gt 300) { $_.Substring(0, 300) } else { $_ } }

Start-Sleep -Milliseconds 700
& $adb -s $Serial shell screencap -p /sdcard/s1cap.png
& $adb -s $Serial pull /sdcard/s1cap.png "$prefixPath.png" 2>&1 | Out-Null
& $adb -s $Serial shell rm -f /sdcard/s1cap.png
& $adb -s $Serial logcat -d -v threadtime -s 'S1REAL:*' 'chromium:*' 'cr_WebView:*' > (Join-Path $EvidenceDir '01-devbridge-logcat.txt')
& $adb -s $Serial reverse --remove tcp:8786 2>$null | Out-Null
Write-Output '=== done; adb reverse removed ==='
