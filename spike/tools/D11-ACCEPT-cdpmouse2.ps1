param (
    [int]$X = 0,
    [int]$Y = 0
)
$ws = New-Object System.Net.WebSockets.ClientWebSocket
$ct = [System.Threading.CancellationToken]::None
$json = Invoke-WebRequest -Uri "http://127.0.0.1:9222/json" -UseBasicParsing -TimeoutSec 5
$tabs = $json.Content | ConvertFrom-Json
$page = $tabs | Where-Object { $_.type -eq "page" } | Select-Object -First 1
if (-not $page) { Write-Output "no page target"; exit 1 }
$uri = [Uri]$page.webSocketDebuggerUrl
$connect = $ws.ConnectAsync($uri, $ct)
while (-not $connect.IsCompleted) { Start-Sleep -Milliseconds 100 }
if ($ws.State -ne [System.Net.WebSockets.WebSocketState]::Open) { Write-Output "WS not open"; exit 1 }
function Send-Cdp($ws, $ct, $id, $method, $params) {
    $msg = @{ id = $id; method = $method; params = $params } | ConvertTo-Json -Depth 5 -Compress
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
}
Send-Cdp $ws $ct 1 "Input.dispatchMouseEvent" @{ type = "mouseMoved"; x = $X; y = $Y }
Send-Cdp $ws $ct 2 "Input.dispatchMouseEvent" @{ type = "mousePressed"; x = $X; y = $Y; button = "left"; clickCount = 1 }
Send-Cdp $ws $ct 3 "Input.dispatchMouseEvent" @{ type = "mouseReleased"; x = $X; y = $Y; button = "left"; clickCount = 1 }
Start-Sleep -Seconds 2
Send-Cdp $ws $ct 4 "Runtime.evaluate" @{ expression = "document.querySelectorAll('div.OZObZq_dialog').length + '|' + document.body.innerText.length"; returnByValue = $true }
$ws.Dispose()
