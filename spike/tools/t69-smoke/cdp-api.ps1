$ErrorActionPreference = 'Continue'
$adb = 'C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe'
$sock = 'webview_devtools_remote_29176'
& $adb -s d25353bb forward --remove tcp:9222 2>$null | Out-Null
& $adb -s d25353bb forward tcp:9222 localabstract:$sock 2>&1 | ForEach-Object { Write-Output "forward: $_" }
$list = Invoke-WebRequest -Uri 'http://127.0.0.1:9222/json/list' -UseBasicParsing -TimeoutSec 10
$targets = $list.Content | ConvertFrom-Json
$page = $targets | Where-Object { $_.type -eq 'page' } | Select-Object -First 1
Write-Output ("page target: " + $page.webSocketDebuggerUrl)
$expr = @'
(async () => {
  const out = {};
  out.title = document.title;
  out.href = location.href;
  try {
    const r = await fetch('/api/hello', { credentials: 'include' });
    out.apiHello = r.status + ' ' + (await r.text()).slice(0, 120);
  } catch (e) { out.apiHello = 'ERR ' + e.message; }
  try {
    const r2 = await fetch('/api/session/list', { credentials: 'include' });
    out.apiSessions = r2.status + ' ' + (await r2.text()).slice(0, 120);
  } catch (e) { out.apiSessions = 'ERR ' + e.message; }
  try {
    const r3 = await fetch('/api/models/catalog', { credentials: 'include' });
    out.apiModels = r3.status + ' ' + (await r3.text()).slice(0, 120);
  } catch (e) { out.apiModels = 'ERR ' + e.message; }
  out.globals = Object.keys(window).filter(k => /dsh|DSH|typert|bridge|engine/i.test(k)).slice(0, 30);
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
