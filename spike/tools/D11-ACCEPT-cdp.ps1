param (
    [string]$Expr
)
$ws = New-Object System.Net.WebSockets.ClientWebSocket
$ct = [System.Threading.CancellationToken]::None
$uri = [Uri]"ws://127.0.0.1:9222/devtools/page/D7D29F03610CF46093D7C208ECEC3783"
$connect = $ws.ConnectAsync($uri, $ct)
while (-not $connect.IsCompleted) { Start-Sleep -Milliseconds 100 }
if ($ws.State -ne [System.Net.WebSockets.WebSocketState]::Open) { Write-Output "WS not open"; exit 1 }
$id = 1
$msg = @{ id = $id; method = "Runtime.evaluate"; params = @{ expression = $Expr; returnByValue = $true } } | ConvertTo-Json -Depth 5 -Compress
$bytes = [System.Text.Encoding]::UTF8.GetBytes($msg)
$seg = [System.ArraySegment[byte]]::new($bytes)
$ws.SendAsync($seg, [System.Net.WebSockets.WebSocketMessageType]::Text, $true, $ct) | Out-Null
$buf = New-Object byte[] 65536
$sb = New-Object System.Text.StringBuilder
do {
    $seg2 = [System.ArraySegment[byte]]::new($buf)
    $res = $ws.ReceiveAsync($seg2, $ct).GetAwaiter().GetResult()
    $sb.Append([System.Text.Encoding]::UTF8.GetString($buf, 0, $res.Count)) | Out-Null
} while (-not $res.EndOfMessage)
Write-Output $sb.ToString()
$ws.Dispose()
