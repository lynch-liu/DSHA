# t69-retest.ps1 - t69 connection-layer RETEST script (corrected kou-jing, per t70 localization).
#
# Provenance: t69/t70 both reported /api/* 404 + WS fail. t70 localization (t72) proved
# this was a SMOKE-SCRIPT口径 error, not an engine defect:
#   * /api is a POST-only RPC channel (rpc-host.js:169-176: any non-POST or unclaimed
#     endpoint -> 404 'not found' BY DESIGN).
#   * Endpoints are two-segment <service>/<method> (e.g. models/catalog, session/list).
#   * Envelope: {"type":"client-request","rpcId":"r1","method":"<svc>/<method>",
#     "payload":{"args":{...}}} - payload must be exactly one plain args object.
#   * WS /api/remote.mux needs the AUTH COOKIE, not a ?token= query string.
#   * Device cold start needs screen awake + unlocked (Android 8+ rejects startService
#     from background: 'Background start not allowed' - t73).
#
# This script is the reusable retest entry: full sequence, per-stage evidence logged to
# the evidence dir, arg auto-fill loop (engine answers 'missing "x"' -> add field, retry).
# smoke-t72.ps1 is the historical run that PASSed twice; this file is the maintained retest.
#
# t10 wiring: skills/list and job/list take a NESTED request {sessionId} (boundary-strict codec,
# api-catalog: parameters[0].name='request', jsonSchema {sessionId} required). The auto-fill loop
# cannot discover it: empty args -> gateway/input-invalid, not 'missing "request"'. Seed sessionId
# from session/list's first item (the real SPA sends exactly this shape; S-1 evidence:
# payload.args.request.sessionId -> 200 OK).
# Usage:
#   powershell -NoProfile -ExecutionPolicy Bypass -File t69-retest.ps1 [-Device d25353bb]
#       [-FwdPort 18429] [-EvidenceDir <abs>] [-Payload current] [-SkipLaunch] [-Strict]
param(
    [string]$Device = 'd25353bb',
    [int]$FwdPort = 18429,
    [string]$EvidenceDir = 'C:\LOCAL\DSHA\repo\spike\evidence\T69-CONNECT\raw',
    [ValidateSet('t69','t70','t71','t72','current')]
    [string]$Payload = 'current',
    [switch]$SkipLaunch,
    [switch]$Strict
)
$ErrorActionPreference = 'Continue'
$OutputEncoding = [Text.Encoding]::UTF8
$adb = @('C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe','C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe') | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $adb) { Write-Output 'FAIL: adb not found'; exit 1 }
New-Item -ItemType Directory -Force -Path $EvidenceDir | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$log = Join-Path $EvidenceDir ('t69-retest-' + $stamp + '.log')
function Say($m) { Write-Output $m; Add-Content -Path $log -Value $m }

Say ('=== t69-retest ' + $stamp + ' device=' + $Device + ' payload=' + $Payload + ' fwd=' + $FwdPort + ' ===')
$port = $null
$token = $null
$lines = @()
if ($SkipLaunch) {
    Say '--- stage 0: SkipLaunch, reading current entryUrl ---'
    $lines = @(& $adb -s $Device logcat -d 2>$null | Select-String 'entryUrl')
} else {
    Say '--- stage 0: wake + unlock + cold start (t73 lesson: screen must be awake) ---'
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
    for ($i = 0; $i -lt 60; $i++) {
        Start-Sleep -Seconds 2
        $lines = @(& $adb -s $Device logcat -d 2>$null | Select-String 'entryUrl')
        if ($lines) {
            $entryLine = ($lines | Select-Object -Last 1).Line
            if ($entryLine -match '127\.0\.0\.1:(\d+)/\?token=([A-Za-z0-9_-]+)') {
                $port = $matches[1]
                $token = $matches[2]
                Say ('logcat: ' + $entryLine.Trim())
                Say ('parsed port=' + $port + ' token=' + $token)
                break
            }
        }
    }
}
if (-not $port -and $lines) {
    $entryLine = ($lines | Select-Object -Last 1).Line
    if ($entryLine -match '127\.0\.0\.1:(\d+)/\?token=([A-Za-z0-9_-]+)') {
        $port = $matches[1]
        $token = $matches[2]
        Say ('parsed port=' + $port + ' token=' + $token)
    }
}
if (-not $port) {
    Say 'FAIL: no entryUrl; recent shell lines:'
    & $adb -s $Device logcat -d -t 800 2>$null | Select-String -Pattern 'ShellActivity|EngineService|Background start' | Select-Object -Last 8 | ForEach-Object { Say ('  ' + $_.Line.Trim()) }
    Say 'RESULT: FAIL (no entryUrl - screen locked or engine not started)'
    exit 1
}
& $adb -s $Device forward --remove ('tcp:' + $FwdPort) 2>$null | Out-Null
& $adb -s $Device forward ('tcp:' + $FwdPort) ('tcp:' + $port) 2>&1 | ForEach-Object { Say ('forward: ' + $_) }
$base = 'http://127.0.0.1:' + $FwdPort

Say '--- stage 1: entry redirect + auth cookie (curl.exe, multi-value Set-Cookie safe) ---'
$resp = @(curl.exe -s -i ($base + '/?token=' + $token))
$resp | Set-Content -Path (Join-Path $EvidenceDir ('t69-retest-' + $stamp + '-entry.txt')) -Encoding ascii
Say ('GET /?token= -> ' + ($resp | Select-Object -First 1))
$ck = ($resp | Select-String -Pattern '^set-cookie:\s*([^;]+)' | ForEach-Object { $_.Matches[0].Groups[1].Value }) -join '; '
if (-not $ck) { Say 'FAIL: no set-cookie captured'; Say 'RESULT: FAIL (auth)'; exit 1 }
Say ('cookie: ' + $ck.Substring(0, [Math]::Min(70, $ck.Length)) + '...')

Say '--- stage 2: SPA shell ---'
$spa = curl.exe -s -o NUL -w '%{http_code}/%{size_download}' -H ('Cookie: ' + $ck) ($base + '/')
Say ('GET / -> ' + $spa)

Say '--- stage 3: GET on /api (old kou-jing regression marker: 404 here is BY DESIGN, not a failure) ---'
foreach ($ep in @('models/catalog','session/list')) {
    $g = curl.exe -s -o NUL -w '%{http_code}' -H ('Cookie: ' + $ck) ($base + '/api/' + $ep)
    Say ('GET /api/' + $ep + ' -> ' + $g)
}

Say '--- stage 4: POST /api/<service>/<method> with client-request envelope (arg auto-fill) ---'
$endpoints = @('models/catalog','settings/describe','session/list','account/getState','skills/list','job/list')
$okCount = 0
$claimCount = 0
$perEp = @{}
$probeSessionId = $null
$sessionListBody = ''
foreach ($ep in $endpoints) {
    $fields = @{}
    $verdict = 'unknown'
    for ($try = 0; $try -lt 5; $try++) {
        # t10: skills/list + job/list need args.request.sessionId per boundary schema;
        # seed it from session/list's first item instead of letting auto-fill guess.
        if (($ep -eq 'skills/list' -or $ep -eq 'job/list') -and $probeSessionId) {
            $argJson = '{"request":{"sessionId":"' + $probeSessionId + '"}}'
        } else {
            $argJson = (@($fields.Keys | ForEach-Object { '"' + $_ + '":{}' }) -join ',')
        }
        $bd = '{"type":"client-request","rpcId":"r' + $try + '","method":"' + $ep + '","payload":{"args":{' + $argJson + '}}}'
        $tmp = New-TemporaryFile
        [IO.File]::WriteAllText($tmp.FullName, $bd, (New-Object Text.UTF8Encoding($false)))
        $out = (@(curl.exe -s -X POST -H ('Cookie: ' + $ck) -H 'content-type: application/json' --data-binary ('@' + $tmp.FullName) -w 'HTTPSTATUS:%{http_code}' ($base + '/api/' + $ep)) -join '')
        Remove-Item $tmp.FullName -ErrorAction SilentlyContinue
        $st = [regex]::Match($out, 'HTTPSTATUS:(\\d+)').Groups[1].Value
        $body = $out -replace 'HTTPSTATUS:\\d+', ''
        if ($ep -eq 'session/list' -and $body) { $sessionListBody = $body }
        if (-not $probeSessionId -and $sessionListBody) {
            $sid = [regex]::Match($sessionListBody, '"sessionId":"([^"]+)"')
            if ($sid.Success) { $probeSessionId = $sid.Groups[1].Value; Say ('seeded request.sessionId from session/list: ' + $probeSessionId) }
        }
        if ($body.Length -gt 260) { $short = $body.Substring(0, 260) + '...' } else { $short = $body }
        if ($st -eq '404') { $verdict = 'NOT-CLAIMED'; Say ('POST /api/' + $ep + ' -> 404 (endpoint not claimed)'); break }
        $claimCount++
        if ($body -match '"ok":true') { $verdict = 'OK'; $okCount++; Say ('POST /api/' + $ep + ' -> ' + $st + ' ok:true  ' + $short); break }
        $mf = [regex]::Match($body, 'missing \\"([A-Za-z0-9_]+)\\"')
        if ($mf.Success) { $fields[$mf.Groups[1].Value] = 1; continue }
        $verdict = 'ERR-' + $st
        Say ('POST /api/' + $ep + ' -> ' + $st + '  ' + $short)
        break
    }
    if ($verdict -eq 'unknown') { Say ('POST /api/' + $ep + ' -> arg loop exhausted') }
    $perEp[$ep] = $verdict
}
Say ('per-endpoint: ' + (($perEp.GetEnumerator() | ForEach-Object { $_.Key + '=' + $_.Value }) -join ' '))

Say '--- stage 5: WS mux upgrade with AUTH COOKIE (not ?token=) ---'
$ws = @(curl.exe -s -i -m 5 -H ('Cookie: ' + $ck) -H 'Connection: Upgrade' -H 'Upgrade: websocket' -H 'Sec-WebSocket-Version: 13' -H 'Sec-WebSocket-Key: x3JJHMbDL1EzLkh9GBhXDw==' ($base + '/api/remote.mux'))
$wsline = ($ws | Select-Object -First 1)
Say ('WS /api/remote.mux -> ' + $wsline)
$wsOk = [bool]($wsline -match '101')

Say '--- stage 6: in-engine probe log on device (probe payloads only) ---'
$probe = @(& $adb -s $Device shell 'run-as com.dsh.shell tail -c 600 files/dsh-home/engine-probe.log 2>/dev/null')
if (($probe -join '').Trim()) { Say 'engine-probe.log tail:'; $probe | Select-Object -Last 8 | ForEach-Object { Say ('  ' + $_) } } else { Say 'no engine-probe.log (payload without probe)' }

Say ('summary: claimed=' + $claimCount + ' ok-true=' + $okCount + ' ws101=' + $wsOk)
if ($Strict) {
    if ($okCount -ge 4 -and $wsOk -and $spa -match '^200') { Say 'RESULT: PASS (strict: 4+ ok:true + WS 101 + SPA 200) - api layer live' }
    else { Say 'RESULT: FAIL (strict criteria not met)'; exit 1 }
} elseif ($okCount -ge 2 -and $wsOk) {
    Say 'RESULT: PASS (REST RPC ok:true + WS mux 101) - api layer live'
} elseif ($okCount -ge 1) {
    Say 'RESULT: PARTIAL (REST ok:true but WS or second endpoint missing)'
} elseif ($claimCount -ge 1) {
    Say 'RESULT: PARTIAL (gateway claims and dispatches, no ok:true)'
} else {
    Say 'RESULT: FAIL (no endpoint claimed)'
}
Say '=== t69-retest done ==='