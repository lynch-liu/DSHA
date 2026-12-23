# s1-apk-form run: install on emulator-5556, launch, wait for in-device engine,
# CDP-capture the real first screen + core interaction. Evidence -> S-1/apk-form/.
$ErrorActionPreference = "Stop"
$Device = "emulator-5556"
$Adb    = "C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe"
$Tool   = "C:\LOCAL\DSHA\repo\spike\tools\s1-apk-form"
$Evidence = "C:\LOCAL\DSHA\repo\spike\evidence\S-1\apk-form"
$Out     = "C:\LOCAL\DSHA\repo\out\s1-apk-form"
New-Item -ItemType Directory -Force -Path $Evidence, $Out | Out-Null
$Node = "C:\Users\ishan\.dsh\dsh-runtimes\dsh-next-primary-runtime\dependencies\node\bin\node.exe"

Write-Output "=== build ==="
& powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $Tool "build.ps1") *> (Join-Path $Out "build.log")
if ($LASTEXITCODE -ne 0) { Get-Content (Join-Path $Out "build.log") -Tail 30; throw "build failed" }
$Apk = Join-Path $Out "s1apk-form.apk"

Write-Output "=== install ==="
$null = & $Adb -s $Device install -r $Apk 2>&1
Write-Output ("install rc={0}" -f $LASTEXITCODE)

Write-Output "=== launch ==="
$ErrorActionPreference = "Continue"
& $Adb -s $Device shell am force-stop com.dsh.s1apk 2>&1 | Out-Null
& $Adb -s $Device shell run-as com.dsh.s1apk rm -f files/engine/engine.log 2>&1 | Out-Null
$null = & $Adb -s $Device shell am start -n com.dsh.s1apk/.MainActivity 2>&1
$ErrorActionPreference = "Stop"

Write-Output "=== wait for in-device engine (poll engine.log via run-as, 240s) ==="
$ready = $false
$deadline = (Get-Date).AddSeconds(240)
while ((Get-Date) -lt $deadline) {
    Start-Sleep -Seconds 5
    $LogProbe = $null
    try {
        $probe = & $Adb -s $Device shell "run-as com.dsh.s1apk test -f files/engine/engine.log && run-as com.dsh.s1apk cat files/engine/engine.log" 2>$null | Out-String
        # ERR_MODULE_NOT_FOUND for an optional package (otel etc.) is a
        # warning, not a boot failure — only fatal markers stop the poll.
        if ($probe -match 'engine did not become ready|engine start failed|fatal uncaught exception') { break }
        $LogProbe = $probe
    } catch { }
    if ($LogProbe -match "dsh web: http://127\.0\.0\.1:8788") { $ready = $true; break }
    if ($LogProbe -match "engine did not become ready|engine start failed|engine setup failed") { break }
}
Write-Output ("engineReady={0}" -f $ready)

Write-Output "=== pull engine log (run-as, app-private) ==="
$EngineLog = (& $Adb -s $Device shell run-as com.dsh.s1apk cat files/engine/engine.log 2>&1 | Out-String)
$EngineLog | Out-File (Join-Path $Evidence "engine.log.txt") -Encoding utf8
$Url = if ($EngineLog -match "(http://127\.0\.0\.1:8788/\?token=[A-Za-z0-9_-]+)") { $Matches[1] } else { "http://127.0.0.1:8788/" }
Write-Output ("engineUrl={0}" -f $Url)

Write-Output "=== engine process (rss/kb, in-device) ==="
# In-process host: the engine runs inside the app process (SELinux denies
# exec of app_data_file), so report the app process RSS instead of a child.
(& $Adb -s $Device shell "ps -A -o PID,RSS,ETIME,NAME | grep com.dsh.s1apk" 2>&1 | Out-String) | Tee-Object -FilePath (Join-Path $Evidence "engine-proc.txt")

Write-Output "=== CDP capture ==="
$ErrorActionPreference = "Continue"
# The WebView devtools socket is named webview_devtools_remote_<pid>; discover
# it from /proc/net/unix instead of assuming a fixed abstract name.
$DevToolsSock = (& $Adb -s $Device shell "cat /proc/net/unix | grep -o 'webview_devtools_remote_[0-9]*' | head -1" 2>$null | Out-String).Trim()
if (-not $DevToolsSock) { throw "no webview devtools socket found" }
Write-Output ("devtoolsSocket={0}" -f $DevToolsSock)
& $Adb -s $Device forward --remove tcp:9222 2>&1 | Out-Null
$null = & $Adb -s $Device forward tcp:9222 "localabstract:$DevToolsSock" 2>&1
$Target = (& $Node (Join-Path $Tool "cdp.mjs") list http://127.0.0.1:9222 | Out-String)
$Target | Out-File (Join-Path $Evidence "targets.txt") -Encoding utf8
$WsPath = if ($Target -match '"webSocketDebuggerUrl":\s*"ws://127\.0\.0\.1:9222([^"]+)"') { $Matches[1] } else { throw "no cdp target" }
Write-Output ("wsPath={0}" -f $WsPath)

$Prefix = Join-Path $Evidence "01-apkform"
& $Node (Join-Path $Tool "cdp.mjs") capture http://127.0.0.1:9222 $WsPath $Prefix $Url 12000 `
    --eval "fetch('/api/session/list').then(r=>r.text()).then(t=>console.log('SESSION_LIST='+t.slice(0,300)))" `
    --eval "fetch('/api/session/create',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({title:'t23 apk form'})}).then(r=>r.text()).then(t=>console.log('SESSION_CREATE='+t.slice(0,300)))" `
    *> (Join-Path $Evidence "capture-stdout.txt")
Write-Output ("capture rc={0}" -f $LASTEXITCODE)

Write-Output "=== screenshot ==="
& $Adb -s $Device shell screencap -p /sdcard/s1apkform.png *> $null
& $Adb -s $Device pull /sdcard/s1apkform.png (Join-Path $Evidence "01-apkform-screencap.png") *> $null
& $Adb -s $Device shell rm /sdcard/s1apkform.png *> $null

Write-Output "=== summary ==="
$probe = Get-Content (Join-Path $Evidence "01-apkform-probe.json") -Raw | ConvertFrom-Json
Write-Output ("title={0} readyState={1} rootChildren={2}" -f $probe.title, $probe.readyState, $probe.rootChildren)
Write-Output ("ua={0}" -f $probe.ua)
Write-Output ("localKeys={0}" -f ($probe.localKeys -join ','))
$events = Get-Content (Join-Path $Evidence "01-apkform-cdp-events.jsonl") | ForEach-Object { $_ | ConvertFrom-Json }
$consoleErrors = @($events | Where-Object { $_.method -eq 'Runtime.consoleAPICalled' -and $_.params.type -eq 'error' })
$exception = @($events | Where-Object { $_.method -eq 'Runtime.exceptionThrown' })
Write-Output ("consoleErrors={0} exceptions={1}" -f $consoleErrors.Count, $exception.Count)
$netFail = @($events | Where-Object { $_.method -eq 'Network.loadingFailed' })
Write-Output ("loadingFailed={0}" -f $netFail.Count)
