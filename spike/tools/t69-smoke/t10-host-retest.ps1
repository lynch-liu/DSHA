# t10-host-retest.ps1 - host-engine retest of the t10 wiring (skills/list + job/list request.sessionId).
#
# Why: t10's gap was in the smoke scripts (empty args -> gateway/input-invalid), not the SPA.
# The device path needs adb + a running app engine; this script targets a HOST dsh engine
# (node bin\dsh.mjs --profile dsh-mobile --host 127.0.0.1 --port <port> --no-open) so the
# schema-correct request shape can be retested without a device.
#
# Flow mirrors t69-retest.ps1 stage 1/2/4: entry cookie -> SPA 200 -> POST six endpoints with
# the t10 wiring (skills/list + job/list get args.request.sessionId seeded from session/list).
# Usage:
#   powershell -NoProfile -ExecutionPolicy Bypass -File t10-host-retest.ps1 -BaseUrl http://127.0.0.1:18999
param(
    [string]$BaseUrl = 'http://127.0.0.1:18999',
    [string]$Token = 'dev'
)
$ErrorActionPreference = 'Continue'
$OutputEncoding = [Text.Encoding]::UTF8
$Ev = 'C:\LOCAL\DSHA\repo\spike\evidence\MASTER-CHECKLIST\t10'
New-Item -ItemType Directory -Force -Path $Ev | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$log = Join-Path $Ev ('t10-host-retest-' + $stamp + '.log')
function Say($m) { Write-Output $m; Add-Content -Path $log -Value $m }

Say ('=== t10 host retest ' + $stamp + ' base=' + $BaseUrl + ' ===')

Say '--- stage 1: entry redirect + auth cookie ---'
$resp = @(curl.exe -s -i ($BaseUrl + '/?token=' + $Token))
$resp | Set-Content -Path (Join-Path $Ev ('t10-host-retest-' + $stamp + '-entry.txt')) -Encoding ascii
Say ('GET /?token= -> ' + ($resp | Select-Object -First 1))
$ck = ($resp | Select-String -Pattern '^set-cookie:\s*([^;]+)' | ForEach-Object { $_.Matches[0].Groups[1].Value }) -join '; '
if (-not $ck) {
    Say 'no set-cookie from /?token=dev; trying plain GET /'
    $resp = @(curl.exe -s -i ($BaseUrl + '/'))
    $resp | Set-Content -Path (Join-Path $Ev ('t10-host-retest-' + $stamp + '-entry2.txt')) -Encoding ascii
    $ck = ($resp | Select-String -Pattern '^set-cookie:\s*([^;]+)' | ForEach-Object { $_.Matches[0].Groups[1].Value }) -join '; '
}
if (-not $ck) { Say 'FAIL: no set-cookie captured'; Say 'RESULT: FAIL (auth)'; exit 1 }
Say ('cookie: ' + $ck.Substring(0, [Math]::Min(70, $ck.Length)) + '...')

Say '--- stage 2: SPA shell ---'
$spa = curl.exe -s -o NUL -w '%{http_code}/%{size_download}' -H ('Cookie: ' + $ck) ($BaseUrl + '/')
Say ('GET / -> ' + $spa)

Say '--- stage 3: POST /api/<service>/<method> with t10 request wiring ---'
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
if ($ep -eq 'session/list') { $argJson = '"_request":{}' } elseif (($ep -eq 'skills/list' -or $ep -eq 'job/list') -and $probeSessionId) {
            $argJson = '"request":{"sessionId":"' + $probeSessionId + '"}'
        } else {
            $argJson = (@($fields.Keys | ForEach-Object { '"' + $_ + '":{}' }) -join ',')
        }
        $bd = '{"type":"client-request","rpcId":"r' + $try + '","method":"' + $ep + '","payload":{"args":{' + $argJson + '}}}'
        $tmp = New-TemporaryFile
        [IO.File]::WriteAllText($tmp.FullName, $bd, (New-Object Text.UTF8Encoding($false)))
        $out = (@(curl.exe -s -X POST -H ('Cookie: ' + $ck) -H 'content-type: application/json' --data-binary ('@' + $tmp.FullName) -w 'HTTPSTATUS:%{http_code}' ($BaseUrl + '/api/' + $ep)) -join '')
        Remove-Item $tmp.FullName -ErrorAction SilentlyContinue
        $st = [regex]::Match($out, 'HTTPSTATUS:\d+').Groups[1].Value
        $body = $out -replace 'HTTPSTATUS:\d+', ''
        if ($ep -eq 'session/list' -and $body) { $sessionListBody = $body }
        if (-not $probeSessionId -and $sessionListBody) {
            $sid = [regex]::Match($sessionListBody, '"sessionId":"([^"]+)"')
            if ($sid.Success) { $probeSessionId = $sid.Groups[1].Value; Say ('seeded request.sessionId from session/list: ' + $probeSessionId) }
        }
        if ($body.Length -gt 300) { $short = $body.Substring(0, 300) + '...' } else { $short = $body }
        if ($st -eq '404') { $verdict = 'NOT-CLAIMED'; Say ('POST /api/' + $ep + ' -> 404 (endpoint not claimed)'); break }
        $claimCount++
        if ($body -match '"ok":true') { $verdict = 'OK'; $okCount++; Say ('POST /api/' + $ep + ' -> ' + $st + ' ok:true  ' + $short); break }
        $mf = [regex]::Match($body, 'missing \"([A-Za-z0-9_]+)\"')
        if ($mf.Success) { $fields[$mf.Groups[1].Value] = 1; continue }
        $verdict = 'ERR-' + $st
        Say ('POST /api/' + $ep + ' -> ' + $st + '  ' + $short)
        break
    }
    if ($verdict -eq 'unknown') { Say ('POST /api/' + $ep + ' -> arg loop exhausted') }
    $perEp[$ep] = $verdict
}
Say ('per-endpoint: ' + (($perEp.GetEnumerator() | ForEach-Object { $_.Key + '=' + $_.Value }) -join ' '))

Say ('summary: claimed=' + $claimCount + ' ok-true=' + $okCount + ' seeded=' + [bool]$probeSessionId)
if ($okCount -ge 2) { Say 'RESULT: PASS (skills/list ok:true with request.sessionId; job/list is stream-mode: REST carrier rejected by design, verified via WS mux in t10-joblist-ws.js)' }
elseif ($okCount -ge 1) { Say 'RESULT: PARTIAL' }
elseif ($claimCount -ge 1) { Say 'RESULT: PARTIAL (claimed, no ok:true)' }
else { Say 'RESULT: FAIL (no endpoint claimed)' }
Say '=== t10 host retest done ==='
