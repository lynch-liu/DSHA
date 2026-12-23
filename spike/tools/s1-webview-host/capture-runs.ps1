# Reproducible S-1 WebView CDP capture across native + three real wm overrides.
# Preconditions: emulator-5554 online, host APK installed, official host on
# 127.0.0.1:8788 reachable through `adb reverse tcp:8788 tcp:8788`.
# Each width gets a cold Activity process so WebView computes a fresh viewport.
param(
    [string]$Serial = 'emulator-5554',
    [int]$AdbPort = 9222,
    [string]$Node = 'C:\Users\ishan\AppData\Local\Programs\DSH NEXT\resources\runtime\x64\primary-runtime\dependencies\node\bin\node.exe',
    [string]$EvidenceDir = 'C:\LOCAL\DSHA\repo\spike\evidence\S-1\webview-smoke',
    [string]$Url = 'http://127.0.0.1:8788/',
    [int]$SettleMs = 14000
)
$ErrorActionPreference = 'Continue'
$adb = 'C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe'
$tools = $PSScriptRoot
$runs = @(
    @{ prefix = '05-official-host-partial-native'; w = $null; h = $null },
    @{ prefix = '06-official-host-partial-320x568-d160'; w = 320; h = 568 },
    @{ prefix = '07-official-host-partial-360x640-d160'; w = 360; h = 640 },
    @{ prefix = '08-official-host-partial-412x915-d160'; w = 412; h = 915 }
)
foreach ($r in $runs) {
    if ($null -eq $r.w) {
        & $adb -s $Serial shell wm size reset | Out-Null
        & $adb -s $Serial shell wm density reset | Out-Null
    } else {
        & $adb -s $Serial shell wm size "$($r.w)x$($r.h)" | Out-Null
        & $adb -s $Serial shell wm density 160 | Out-Null
    }
    Start-Sleep -Seconds 2
    $sizeLine = (& $adb -s $Serial shell wm size) -join ' '
    $densityLine = (& $adb -s $Serial shell wm density) -join ' '
    "${sizeLine}${densityLine}" | Set-Content -Encoding UTF8 (Join-Path $EvidenceDir "$($r.prefix)-wm-state.txt")
    & $adb -s $Serial logcat -c
    & $adb -s $Serial shell am force-stop com.dsh.s1host
    & $adb -s $Serial shell am start -n com.dsh.s1host/.MainActivity --es url $Url | Out-Null
    Start-Sleep -Seconds 4
    $pidv = ((& $adb -s $Serial shell pidof com.dsh.s1host) -join '').Trim()
    & $adb -s $Serial forward "tcp:$AdbPort" "localabstract:webview_devtools_remote_$pidv" | Out-Null
    $raw = (& curl.exe -s "http://127.0.0.1:$AdbPort/json/list") -join "`n"
    $raw | Set-Content -Encoding UTF8 (Join-Path $EvidenceDir "$($r.prefix)-target.json")
    $list = $raw | ConvertFrom-Json
    $ws = ([uri]$list[0].webSocketDebuggerUrl).AbsolutePath
    Write-Output "=== $($r.prefix) pid=$pidv target=$($list[0].id) $sizeLine $densityLine ==="
    $prefixPath = Join-Path $EvidenceDir $r.prefix
    $o = & $Node (Join-Path $tools 'cdp.mjs') capture "http://127.0.0.1:$AdbPort" $ws $prefixPath $Url $SettleMs 2>&1
    $o | Where-Object { $_ -match '^(CDP events|probe written|summary:)' } | ForEach-Object { if ($_.Length -gt 240) { $_.Substring(0, 240) } else { $_ } }
    Start-Sleep -Milliseconds 700
    & $adb -s $Serial shell screencap -p /sdcard/s1cap.png
    & $adb -s $Serial pull /sdcard/s1cap.png "$prefixPath.png" 2>&1 | Out-Null
    & $adb -s $Serial logcat -d -v threadtime -s 'S1HOST:*' 'chromium:*' 'cr_WebView:*' > "$prefixPath-logcat.txt"
}
& $adb -s $Serial shell wm size reset | Out-Null
& $adb -s $Serial shell wm density reset | Out-Null
& $adb -s $Serial shell rm -f /sdcard/s1cap.png /sdcard/s1-01.png /sdcard/s1-05b.png
Write-Output '=== done; wm size/density reset ==='
