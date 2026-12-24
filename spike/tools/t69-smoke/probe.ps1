$ErrorActionPreference = 'Continue'
$adb = 'C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe'
$port = '40099'
$token = 'Or9IA7r1O-5K9M-cqJuiNLOvVx3SEFCNxFJQYPb_flA'
& $adb -s d25353bb forward --remove tcp:18427 2>$null | Out-Null
& $adb -s d25353bb forward tcp:18427 tcp:$port | Out-Null
$base = "http://127.0.0.1:18427"
$s = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$r = Invoke-WebRequest -Uri "$base/?token=$token" -WebSession $s -UseBasicParsing -TimeoutSec 15
Write-Output "home status=$($r.StatusCode) len=$($r.RawContentLength)"
Write-Output "cookies on session: $($s.Cookies.GetCookies($base) | ForEach-Object { $_.Name + '=' + $_.Value })"
foreach ($h in $r.Headers.All) { Write-Output "H: $h" }
foreach ($api in @('/api/hello', '/api/session/list', '/api/models/catalog', '/api/workspace/list', '/api/capability')) {
    try {
        $a = Invoke-WebRequest -Uri "$base$api" -WebSession $s -UseBasicParsing -TimeoutSec 15
        $b = $a.Content; if ($b.Length -gt 200) { $b = $b.Substring(0,200) + '...' }
        Write-Output "GET $api -> $($a.StatusCode) ($($a.RawContentLength) B) $b"
    } catch {
        $code = $_.Exception.Response.StatusCode.value__
        Write-Output "GET $api -> ERR $code"
    }
}
Write-Output '--- WS probe ---'
try {
    $ws = New-Object System.Net.WebSockets.ClientWebSocket
    $cts = New-Object System.Threading.CancellationTokenSource(8000)
    $uri = "ws://127.0.0.1:18427/api/remote.mux"
    Write-Output "connecting $uri"
    $t = $ws.ConnectAsync([Uri]$uri, $cts.Token)
    $t.Wait()
    Write-Output "state=$($ws.State)"
    if ($ws.State -eq [System.Net.WebSockets.WebSocketState]::Open) {
        $buf = New-Object byte[] 65536
        $seg = [System.ArraySegment[byte]]::new($buf,0,$buf.Length)
        $cts2 = New-Object System.Threading.CancellationTokenSource(5000)
        $res = $ws.ReceiveAsync($seg, $cts2.Token).Result
        Write-Output "frame type=$($res.MessageType) count=$($res.Count)"
        Write-Output ([Text.Encoding]::UTF8.GetString($buf,0,[Math]::Min($res.Count,300)))
    }
} catch {
    Write-Output "WS ERR: $($_.Exception.Message)"
    if ($_.Exception.InnerException) { Write-Output "WS INNER: $($_.Exception.InnerException.Message)" }
}
