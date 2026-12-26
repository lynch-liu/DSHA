# t72 connection-layer smoke (CORRECTED probe).
#
# Why t69/t70 were wrong: the /api RPC host answers ONLY POST carrying a client-request
# envelope; any other method returns 404 "not found" BY DESIGN
# (node_modules/@deepseek-ai/dsh-client-connection/lib/types/rpc-host.js:169-176:
#   if (request.method !== 'POST' || endpoint === undefined) return new Response('not found', {status:404})).
# t69/t70 probed /api/* with GET (Invoke-WebRequest default) plus invented names
# (/api/hello, /api/health, /api/capability), so "all 404" was a probe artifact, not an engine defect.
# Endpoints are <service>/<method> (exactly two segments, e.g. session/list).
# Envelope: {"type":"client-request","rpcId":"r1","method":"<service>/<method>","payload":{"args":{...}}}
# (payload must be exactly {args:{...}} - dsh-api-gateway/lib/index.js:1500-1505).
# t10 wiring: skills/list and job/list take a NESTED request {sessionId} (boundary-strict
# codec); seed sessionId from session/list's first item (see t69-retest.ps1 for rationale).
# Device cold start also needs the screen awake + unlocked: Android 8+ rejects startService while
# the app is in background ("Background start not allowed ... app is in background").
# Usage: powershell -NoProfile -ExecutionPolicy Bypass -File smoke-t72.ps1 [-Device d25353bb] [-FwdPort 18428] [-SkipLaunch]
param(
    [string]$Device = 'd25353bb',
    [int]$FwdPort = 18428,
    [switch]$SkipLaunch
)
$ErrorActionPreference = 'Continue'
$OutputEncoding = [Text.Encoding]::UTF8
$adb = @('C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe','C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe') | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $adb) { Write-Output 'FAIL: adb not found'; exit 1 }
$Ev = 'C:\LOCAL\DSHA\repo\spike\evidence\T69-CONNECT\raw'
New-Item -ItemType Directory -Force -Path $Ev | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$log = Join-Path $Ev ('smoke-t72-' + $stamp + '.log')
function Say($m) { Write-Output $m; Add-Content -Path $log -Value $m }

Say ('=== t72 smoke ' + $stamp + ' device=' + $Device + ' fwd=' + $FwdPort + ' ===')
$port = $null
$token = $null
$lines = @()
if ($SkipLaunch) {
    Say '--- stage 0: SkipLaunch, reading current entryUrl ---'
    $lines = @(& $adb -s $Device logcat -d 2>$null | Select-String 'entryUrl')
} else {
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

Say '--- stage 1: entry redirect + auth cookie (curl.exe, multi-value safe) ---'
$resp = @(curl.exe -s -i ($base + '/?token=' + $token))
$resp | Set-Content -Path (Join-Path $Ev ('smoke-t72-' + $stamp + '-entry.txt')) -Encoding ascii
Say ('GET /?token= -> ' + ($resp | Select-Object -First 1))
$ck = ($resp | Select-String -Pattern '^set-cookie:\s*([^;]+)' | ForEach-Object { $_.Matches[0].Groups[1].Value }) -join '; '
if (-not $ck) { Say 'FAIL: no set-cookie captured'; Say 'RESULT: FAIL (auth)'; exit 1 }
Say ('cookie: ' + $ck.Substring(0, [Math]::Min(70, $ck.Length)) + '...')

Say '--- stage 2: SPA shell ---'
$spa = curl.exe -s -o NUL -w '%{http_code}/%{size_download}' -H ('Cookie: ' + $ck) ($base + '/')
Say ('GET / -> ' + $spa)

Say '--- stage 3: GET on /api (old口径 regression marker: 404 here is BY DESIGN) ---'
foreach ($ep in @('models/catalog','session/list')) {
    $g = curl.exe -s -o NUL -w '%{http_code}' -H ('Cookie: ' + $ck) ($base + '/api/' + $ep)
    Say ('GET /api/' + $ep + ' -> ' + $g)
}

Say '--- stage 4: POST /api/<service>/<method> with client-request envelope ---'
$endpoints = @('models/catalog','settings/describe','session/list','account/getState','skills/list','job/list')
$okCount = 0
$claimCount = 0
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
        $st = [regex]::Match($out, 'HTTPSTATUS:(\d+)').Groups[1].Value
        $body = $out -replace 'HTTPSTATUS:\d+', ''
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
}

Say '--- stage 5: WS mux upgrade with auth cookie ---'
$ws = @(curl.exe -s -i -m 5 -H ('Cookie: ' + $ck) -H 'Connection: Upgrade' -H 'Upgrade: websocket' -H 'Sec-WebSocket-Version: 13' -H 'Sec-WebSocket-Key: x3JJHMbDL1EzLkh9GBhXDw==' ($base + '/api/remote.mux'))
$wsline = ($ws | Select-Object -First 1)
Say ('WS /api/remote.mux -> ' + $wsline)
$wsOk = [bool]($wsline -match '101')

Say '--- stage 6: in-engine probe log on device (only in shell-t71 payload) ---'
$probe = @(& $adb -s $Device shell 'run-as com.dsh.shell tail -c 600 files/dsh-home/engine-probe.log 2>/dev/null')
if (($probe -join '').Trim()) { Say 'engine-probe.log tail:'; $probe | Select-Object -Last 8 | ForEach-Object { Say ('  ' + $_) } } else { Say 'no engine-probe.log (payload without probe)' }

Say ('summary: claimed=' + $claimCount + ' ok-true=' + $okCount + ' ws101=' + $wsOk)
if ($okCount -ge 2 -and $wsOk) { Say 'RESULT: PASS (REST RPC ok:true + WS mux 101) - api layer live' }
elseif ($okCount -ge 1) { Say 'RESULT: PARTIAL (REST ok:true but WS or second endpoint missing)' }
elseif ($claimCount -ge 1) { Say 'RESULT: PARTIAL (gateway claims and dispatches, no ok:true)' }
else { Say 'RESULT: FAIL (no endpoint claimed)' }
Say '=== smoke-t72 done ==='
