$ErrorActionPreference = 'Continue'
$adb = 'C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe'
$sock = 'webview_devtools_remote_29176'
& $adb -s d25353bb forward --remove tcp:9222 2>$null | Out-Null
& $adb -s d25353bb forward tcp:9222 localabstract:$sock 2>&1 | Out-Null
$targets = (Invoke-WebRequest -Uri 'http://127.0.0.1:9222/json/list' -UseBasicParsing -TimeoutSec 10).Content | ConvertFrom-Json
$page = $targets | Where-Object { $_.type -eq 'page' } | Select-Object -First 1
$expr = @'
(async () => {
  const out = {};
  out.winKeys = Object.keys(window).filter(k => /DSH|connection|rpc|typert|bridge/i.test(k));
  try {
    const r = await fetch('/api/hello', { credentials: 'include' });
    const t = await r.text();
    out.apiHello = r.status + ' len=' + t.length + ' head=' + t.slice(0, 80).replace(/\n/g, ' ');
    out.apiContentType = r.headers.get('content-type');
  } catch (e) { out.apiHello = 'ERR ' + e.message; }
  try {
    const res = await fetch('/api/session/list', { credentials: 'include' });
    out.apiSessions = res.status + ' len=' + (await res.text()).length;
  } catch (e) { out.apiSessions = 'ERR ' + e.message; }
  try {
    const e2 = await fetch('/plugins/@deepseek-ai/dsh-api-gateway/client.js').then(r => r.status);
    out.gatewayClientJs = e2;
  } catch (e) { out.gatewayClientJs = 'ERR ' + e.message; }
  return JSON.stringify(out);
})()
'@
$payload = @{ id = 1; method = 'Runtime.evaluate'; params = @{ expression = $expr; returnByValue = $true; awaitPromise = $true } } | ConvertTo-Json -Compress -Depth 5
$ws = New-Object System.Net.WebSockets.ClientWebSocket
$cts = New-Object System.Threading.CancellationTokenSource(15000)
$ws.ConnectAsync([Uri]$page.webSocketDebuggerUrl, $cts.Token).Wait()
$bytes = [Text.Encoding]::UTF8.GetBytes($payload)
$ws.SendAsync([System.ArraySegment[byte]]::new($bytes, 0, $bytes.Length), [System.Net.WebSockets.WebSocketMessageType]::Text, $true, $cts.Token).Wait()
$buf = New-Object byte[] 1048576
$res = $ws.ReceiveAsync([System.ArraySegment[byte]]::new($buf, 0, $buf.Length), $cts.Token).Result
$text = [Text.Encoding]::UTF8.GetString($buf, 0, $res.Count)
$obj = $text | ConvertFrom-Json
Write-Output ("CDP RESULT: " + $obj.result.result.value)
try { $ws.Dispose() } catch {}
