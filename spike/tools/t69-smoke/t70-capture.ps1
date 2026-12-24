# t70: connect-layer locating capture on real device (full logcat + REST/WS re-test).
# Usage: powershell -NoProfile -ExecutionPolicy Bypass -File t70-capture.ps1 [-Device d25353bb] [-ApkPath <path>]
param([string]$Device = 'd25353bb', [string]$ApkPath = '')
$ErrorActionPreference = 'Stop'
$adb = 'C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe'
$Ev = 'C:\LOCAL\DSHA\repo\spike\evidence\T69-CONNECT\raw'
New-Item -ItemType Directory -Force -Path $Ev | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$log = Join-Path $Ev "t70-capture-$stamp.log"
function Say($m) { Write-Output $m; Add-Content -Path $log -Value $m }

# 1. install if apk path given
if ($ApkPath -and (Test-Path $ApkPath)) {
    Say "install: $ApkPath"
    & $adb -s $Device install -r $ApkPath 2>&1 | ForEach-Object { Say $_ }
}

# 2. cold boot with clean logcat
Say 'force-stop + logcat clear'
& $adb -s $Device shell am force-stop com.dsh.shell 2>&1 | Out-Null
& $adb -s $Device logcat -c 2>&1 | Out-Null
Say 'am start'
& $adb -s $Device shell am start -n com.dsh.shell/.MainActivity 2>&1 | ForEach-Object { Say $_ }
Start-Sleep -Seconds 30

# 3. full logcat capture
$lcFile = Join-Path $Ev "t70-boot-logcat-$stamp.txt"
& $adb -s $Device logcat -d 2>&1 | Out-File -Encoding utf8 $lcFile
$lc = Get-Content $lcFile
Say "logcat lines: $($lc.Count)"

# 4. extract entryUrl (port/token)
$entry = ($lc | Select-String -Pattern 'entryUrl=http://127\.0\.0\.1:(\d+)/\?token=([A-Za-z0-9_-]+)' | Select-Object -Last 1)
if (-not $entry) { Say 'ERROR: no entryUrl found'; exit 1 }
$port = $entry.Matches[0].Groups[1].Value
$token = $entry.Matches[0].Groups[2].Value
Say "port=$port token=$token"

# 5. forward + REST (curl.exe cookie capture)
& $adb -s $Device forward tcp:18427 "tcp:$port" 2>&1 | ForEach-Object { Say "forward: $_" }
$sc = curl.exe -s -i --max-time 15 "http://127.0.0.1:18427/?token=$token" 2>$null
$sc | Select-String -Pattern 'HTTP/|set-cookie' | ForEach-Object { Say $_.Line }
$ck = ($sc | Where-Object { $_ -match '^set-cookie:' }) -replace '^set-cookie: ', ''
if (-not $ck) { Say 'ERROR: no set-cookie'; exit 1 }
foreach ($p in @('/api/hello','/api/session/list','/api/models/catalog','/api/workspace/list','/api/capability','/api/health')) {
    $body = curl.exe -s --max-time 15 -H "Cookie: $ck" "http://127.0.0.1:18427$p" 2>$null
    $code = curl.exe -s -o NUL -w '%{http_code}' --max-time 15 -H "Cookie: $ck" "http://127.0.0.1:18427$p"
    Say "REST $p -> $code $($body.Substring(0, [Math]::Min(120, $body.Length)))"
}

# 6. WS mux handshake (raw socket via .NET ClientWebSocket to forwarded port)
try {
    $ws = New-Object System.Net.WebSockets.ClientWebSocket
    $ct = [Threading.CancellationToken]::None
    $ws.ConnectAsync([Uri]"ws://127.0.0.1:18427/api/remote.mux?token=$token", $ct).GetAwaiter().GetResult() | Out-Null
    Say "WS state: $($ws.State)"
    $ping = @{ id=1; method='ping' } | ConvertTo-Json -Compress
    $b = [Text.Encoding]::UTF8.GetBytes($ping)
    $ws.SendAsync([ArraySegment[byte]]::new($b), [System.Net.WebSockets.WebSocketMessageType]::Text, $true, $ct).GetAwaiter().GetResult() | Out-Null
    $buf = New-Object byte[] 65536
    $sb = New-Object Text.StringBuilder
    $dl = [DateTime]::UtcNow.AddMilliseconds(8000)
    while ([DateTime]::UtcNow -lt $dl) {
        $t = $ws.ReceiveAsync([ArraySegment[byte]]::new($buf), $ct)
        if (-not $t.IsCompleted) { [Threading.Thread]::Sleep(100); continue }
        [void]$sb.Append([Text.Encoding]::UTF8.GetString($buf, 0, $t.Result.Count))
        if ($t.Result.EndOfMessage) { break }
    }
    Say "WS frames: $($sb.ToString().Substring(0, [Math]::Min(300, $sb.Length)))"
    $ws.Dispose()
} catch {
    Say "WS err: $($_.Exception.Message)"
}

# 7. activation error lines (the t70 target)
Say '--- activation grep ---'
$hits = $lc | Select-String -Pattern 'api-gateway|remote-access|typert|activation|activate|cordis|ControlChannel|EngineInstaller|CapabilityHub|DSHSHELL|EngineService'
Say "activation hits: $($hits.Count)"
$hits | Select-Object -First 60 | ForEach-Object { Say $_.Line }

Say '=== done ==='
