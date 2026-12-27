param (
    [string]$Method = "Runtime.evaluate",
    [string]$Expression = "",
    [string]$Text = "",
    [int]$Key = 0,
    [string]$KeyType = "rawKeyDown"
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
$id = 1
$params = @{}
switch ($Method) {
    "Runtime.evaluate" { $params = @{ expression = $Expression; returnByValue = $true } }
    "Input.insertText" { $params = @{ text = $Text } }
    "Input.dispatchKeyEvent" { $params = @{ type = $KeyType; windowsVirtualKeyCode = $Key; key = "Enter"; code = "Enter"; nativeVirtualKeyCode = $Key } }
}
$msg = @{ id = $id; method = $Method; params = $params } | ConvertTo-Json -Depth 5 -Compress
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
