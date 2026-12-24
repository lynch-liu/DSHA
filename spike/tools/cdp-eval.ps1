$ErrorActionPreference='Stop'
$adb='C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe'
$s='d25353bb'
$expr=[string](Get-Content -Raw 'C:\LOCAL\DSHA\repo\spike\tools\cdp-expr.txt')
$payload='{"id":1,"method":"Runtime.evaluate","params":{"expression":'+($expr|ConvertTo-Json -Compress -Depth 5)+',"returnByValue":true,"awaitPromise":true}}'
$ws=New-Object System.Net.WebSockets.ClientWebSocket
$cts=New-Object System.Threading.CancellationTokenSource(15000)
$ws.ConnectAsync([Uri]"ws://127.0.0.1:9223/devtools/page/1D3A7BCBB9F1F135D1068A2BAA3E584F",$cts.Token).Wait()
$bytes=[Text.Encoding]::UTF8.GetBytes($payload)
$seg=[System.ArraySegment[byte]]::new($bytes,0,$bytes.Length)
$ws.SendAsync($seg,[System.Net.WebSockets.WebSocketMessageType]::Text,$true,$cts.Token).Wait()
$buf=New-Object byte[] 1048576
$seg2=[System.ArraySegment[byte]]::new($buf,0,$buf.Length)
$res=$ws.ReceiveAsync($seg2,$cts.Token).Result
$text=[Text.Encoding]::UTF8.GetString($buf,0,$res.Count)
$obj=$text|ConvertFrom-Json
$obj.result.result.value
try { $ws.Dispose() } catch {}
