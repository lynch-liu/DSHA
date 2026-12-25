# t69 connection-layer smoke: REST /api/* + WS /api/remote.mux on the full-combo payload.
# Reference: repo/docs/t65-connection-diag.md §6 (port/token rotate per boot — always
# read the CURRENT entryUrl from logcat).
# Usage: powershell -File smoke.ps1 [-Device d25353bb] [-FwdPort 18427]
param(
    [string]$Device = 'd25353bb',
    [int]$FwdPort = 18427
)
$ErrorActionPreference = 'Continue'
$adb = 'C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe'
$Ev = 'C:\LOCAL\DSHA\repo\spike\evidence\T69-CONNECT\raw'
New-Item -ItemType Directory -Force -Path $Ev | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$log = Join-Path $Ev "smoke-$stamp.log"
function Say($m) { Write-Output $m; Add-Content -Path $log -Value $m }

Say "=== t69 smoke $stamp device=$Device ==="

# ---- 0) launch + wait for engine entryUrl ----
Say '--- stage 0: launch + entryUrl ---'
& $adb -s $Device shell am start -n com.dsh.shell/.MainActivity 2>&1 | ForEach-Object { Say "am start: $_" }
$entryUrl = $null
$seenEntry = $false
for ($i = 0; $i -lt 45; $i++) {
    Start-Sleep -Seconds 2
    $lines = @(& $adb -s $Device logcat -d 2>$null | Select-String 'entryUrl')
    if ($lines) {
        $entryLine = ($lines | Select-Object -Last 1).Line
        if (-not $seenEntry) { Say "logcat entryUrl line: $entryLine"; $seenEntry = $true }
        if ($entryLine -match 'entryUrl=https?://[^/]+:(\d+)/\?token=([A-Za-z0-9_-]+)') {
            $port = $matches[1]; $token = $matches[2]
            $entryUrl = "http://127.0.0.1:$port/?token=$token"
            Say "parsed entryUrl=$entryUrl"
            break
        }
        if ($entryLine -match '127\.0\.0\.1:(\d+)/\?token=([A-Za-z0-9_-]+)') {
            $port = $matches[1]; $token = $matches[2]
            $entryUrl = "http://127.0.0.1:$port/?token=$token"
            Say "parsed entryUrl=$entryUrl"
            break
        }
    }
}
if (-not $entryUrl) { Say 'FAIL: no entryUrl within 120s'; Say 'RESULT: FAIL (no entryUrl)'; exit 1 }
Say "token=$token"

# ---- 1) REST: /?token= -> cookie -> POST /api/<service>/<method> (client-request envelope) ----
# t72 口径修正（spike/evidence/T72-LOCALIZE/README.md）：/api 是 POST-only RPC 通道，
# GET /api/* 一律 404 "not found" 属设计行为；旧版 GET /api/hello|/api/health|/api/capability
# (编造名) 的 "all 404" 是探针口径产物，不是引擎缺陷。
Say '--- stage 1: POST /api/* (client-request envelope) ---'
& $adb -s $Device forward --remove tcp:$FwdPort 2>$null | Out-Null
& $adb -s $Device forward tcp:$FwdPort tcp:$port 2>&1 | ForEach-Object { Say "forward: $_" }
$base = "http://127.0.0.1:$FwdPort"
try {
    $homeResp = Invoke-WebRequest -Uri "$base/?token=$token" -UseBasicParsing -TimeoutSec 15
    Say "GET /?token= -> $($homeResp.StatusCode) ($($homeResp.RawContentLength) B)"
    $cookie = ($homeResp.Headers['Set-Cookie'] | Select-Object -First 1)
    Say "Set-Cookie: $cookie"
    $h = @{ Cookie = $cookie }
    foreach ($ep in @('models/catalog', 'settings/describe', 'account/getState', 'session/list')) {
        $env = '{"type":"client-request","rpcId":"r0","method":"' + $ep + '","payload":{"args":{}}}'
        try {
            $r = Invoke-WebRequest -Uri "$base/api/$ep" -Method POST -Headers $h -ContentType 'application/json' -Body $env -UseBasicParsing -TimeoutSec 15
            $body = $r.Content
            if ($body.Length -gt 220) { $body = $body.Substring(0, 220) + '...' }
            Say "POST /api/$ep -> $($r.StatusCode) ($($r.RawContentLength) B) body=$body"
        } catch {
            $code = $_.Exception.Response.StatusCode.value__
            Say "POST /api/$ep -> ERR code=$code $($_.Exception.Message)"
        }
    }
} catch {
    Say "REST home failed: $($_.Exception.Message)"
}

# ---- 2) WS /api/remote.mux handshake ----
Say '--- stage 2: WS /api/remote.mux ---'
try {
    $ws = New-Object System.Net.WebSockets.ClientWebSocket
    $cts = New-Object System.Threading.CancellationTokenSource(10000)
    $wsuri = "ws://127.0.0.1:$FwdPort/api/remote.mux?token=$token"
    Say "connecting $wsuri"
    $connect = $ws.ConnectAsync([Uri]$wsuri, $cts.Token)
    $connect.Wait()
    Say "WS state after connect: $($ws.State) (Open=$($ws.State -eq [System.Net.WebSockets.WebSocketState]::Open))"
    if ($ws.State -eq [System.Net.WebSockets.WebSocketState]::Open) {
        # read a few frames to prove the mux actually speaks
        $buf = New-Object byte[] 262144
        $seg = [System.ArraySegment[byte]]::new($buf, 0, $buf.Length)
        $total = 0
        for ($i = 0; $i -lt 4; $i++) {
            $cts2 = New-Object System.Threading.CancellationTokenSource(4000)
            try {
                $res = $ws.ReceiveAsync($seg, $cts2.Token).Result
                if ($res.MessageType -eq [System.Net.WebSockets.WebSocketMessageType]::Close) { Say "WS:Close frame received"; break }
                $txt = [Text.Encoding]::UTF8.GetString($buf, 0, $res.Count)
                if ($txt.Length -gt 300) { $txt = $txt.Substring(0, 300) + '...' }
                Say "WS frame $i ($($res.Count) B): $txt"
                $total += $res.Count
            } catch {
                Say "WS read $i : timeout/err (frames read so far: $total B)"
                break
            }
        }
        if ($total -gt 0) { Say "RESULT: WS PASS (handshake open + $total B frames)" } else { Say 'RESULT: WS PARTIAL (open but no frames in 4s)' }
    } else {
        Say 'RESULT: WS FAIL (not open)'
    }
    try { $ws.Dispose() } catch {}
} catch {
    Say "WS connect exception: $($_.Exception.Message)"
    Say 'RESULT: WS FAIL'
}

Say '=== smoke done ==='
