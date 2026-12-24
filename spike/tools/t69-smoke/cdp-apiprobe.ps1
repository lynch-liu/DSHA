# t69 CDP in-page API probe: verify SPA-side /api/* calls (same-origin, cookies apply).
# Usage: powershell -File cdp-apiprobe.ps1 [-Device d25353bb] [-WebviewPid 31533]
param([string]$Device = 'd25353bb', [int]$WebviewPid = 31533, [int]$Attempts = 4)
$ErrorActionPreference = 'Stop'
$adb = 'C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe'
$Ev = 'C:\LOCAL\DSHA\repo\spike\evidence\T69-CONNECT\raw'
New-Item -ItemType Directory -Force -Path $Ev | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$log = Join-Path $Ev "cdp-apiprobe-$stamp.log"
function Say($m) { Write-Output $m; Add-Content -Path $log -Value $m }

$expr = '(function(){var out=[];out.push("url="+location.href);out.push("cookieLen="+document.cookie.length);var paths=["/api/session/list","/api/models/catalog","/api/workspace/list","/api/capability","/api/health","/api/hello"];for(var i=0;i<paths.length;i++){try{var x=new XMLHttpRequest();x.open("GET",paths[i],false);x.send();out.push(paths[i]+" -> "+x.status+" "+(x.responseText||"").slice(0,150))}catch(e){out.push(paths[i]+" -> ERR "+e.message}}return out.join("\\n")})()'

for ($a = 1; $a -le $Attempts; $a++) {
    Say "--- attempt $a ---"
    try {
        & $adb -s $Device forward --remove tcp:9222 2>$null | Out-Null
        & $adb -s $Device forward tcp:9222 "localabstract:webview_devtools_remote_$WebviewPid" 2>$null | Out-Null
        $list = Invoke-RestMethod 'http://127.0.0.1:9222/json/list' -TimeoutSec 10
        $pageWs = ($list | Where-Object { $_.type -eq 'page' } | Select-Object -First 1).webSocketDebuggerUrl
        if (-not $pageWs) { Say 'no page target'; continue }
        $ws = New-Object System.Net.WebSockets.ClientWebSocket
        $ws.ConnectAsync([Uri]$pageWs, [Threading.CancellationToken]::None).GetAwaiter().GetResult() | Out-Null
        $p = @{ id = 1; method = 'Runtime.evaluate'; params = @{ expression = $expr; returnByValue = $true } }
        $m = $p | ConvertTo-Json -Depth 10 -Compress
        $b = [Text.Encoding]::UTF8.GetBytes($m)
        $ws.SendAsync([ArraySegment[byte]]::new($b), [System.Net.WebSockets.WebSocketMessageType]::Text, $true, [Threading.CancellationToken]::None).GetAwaiter().GetResult() | Out-Null
        $buf = New-Object byte[] 262144
        $sb = New-Object Text.StringBuilder
        $dl = [DateTime]::UtcNow.AddMilliseconds(15000)
        $got = $false
        while ([DateTime]::UtcNow -lt $dl -and -not $got) {
            $task = $ws.ReceiveAsync([ArraySegment[byte]]::new($buf), [Threading.CancellationToken]::None)
            if (-not $task.IsCompleted) { [Threading.Thread]::Sleep(50); continue }
            if ($task.Result.EndOfMessage) { [void]$sb.Append([Text.Encoding]::UTF8.GetString($buf, 0, $task.Result.Count)); $got = $true }
            else { [void]$sb.Append([Text.Encoding]::UTF8.GetString($buf, 0, $task.Result.Count)) }
        }
        $resp = $sb.ToString()
        if ($resp.Length -gt 1600) { $resp = $resp.Substring(0, 1600) + '...' }
        Say "resp: $resp"
        $ws.Dispose()
        if ($resp -match '/api/') { Say 'GOT API RESULT'; break }
    } catch {
        Say "err: $($_.Exception.Message)"
        Start-Sleep -Milliseconds 800
    }
}
Say '=== done ==='
