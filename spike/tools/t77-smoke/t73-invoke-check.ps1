#Requires -Version 5.1
<#
  t73-invoke-check.ps1 — T73 唤醒后基线 invoke 检查（PC 侧）
  用法: .\t73-invoke-check.ps1 [-Device d25353bb] [-PromptText "..."] [-TimeoutSec 90]
  从设备 engine-stdout.log 取 listen 端口+token -> /connect 拿 cookie ->
  session/create -> selectModel(deepseek-official/fake-deepseek) -> prompt -> 轮询 events
#>
param(
  [string]$Device = "d25353bb",
  [string]$PromptText = "call every device tool once",
  [int]$TimeoutSec = 90
)
$ErrorActionPreference = "Stop"
$adb = "C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe"
function Adb-Shell([string]$cmd) { (& $adb -s $Device shell $cmd 2>&1 | Out-String).Trim() }
function Run-As([string]$scriptBody) {
  $q = $scriptBody -replace "'", "'\''"
  (& $adb -s $Device shell "run-as com.dsh.shell sh -c '$q'" 2>&1 | Out-String).Trim()
}
function Post-Rpc([string]$method, [hashtable]$args, [string]$cookie, [string]$sid = "") {
  $body = @{
    type = "client-request"; rpcId = "c" + (Get-Random); method = $method
    payload = @{ args = @{ request = $args } }
  } | ConvertTo-Json -Depth 8 -Compress
  $url = "http://127.0.0.1:$script:Port/api/session/$method"
  try {
    $r = Invoke-RestMethod -Uri $url -Method Post -ContentType "application/json" -Headers @{ Cookie = $cookie } -Body $body -TimeoutSec 15
    return $r
  } catch { return @{ error = $_.Exception.Message } }
}

$listen = Run-As "grep -o 'http://127.0.0.1:[0-9]*/?token=[^ ]*' files/dsh-home/engine-stdout.log | tail -1"
if ($listen -notmatch "http://127.0.0.1:(d+)/\?token=([^ ]*)") { Write-Host "FAIL: no listen"; exit 1 }
$script:Port = $Matches[1]; $token = $Matches[2]
Write-Host "PORT=$Port TOKEN=$($token.Substring(0,8))..."

$conn = Invoke-WebRequest -Uri "http://127.0.0.1:$Port/connect?token=$token" -MaximumRedirection 0 -ErrorAction SilentlyContinue
$cookie = ($conn.Headers["Set-Cookie"] -split ";")[0]
Write-Host "COOKIE=$($cookie.Substring(0,24))..."

$create = Post-Rpc "create" @{ cwd = "/data/local/tmp" } $cookie
$sid = $create.result.request.sessionId
Write-Host "SID=$sid"
if (-not $sid) { Write-Host "FAIL create: $($create | ConvertTo-Json -Compress)"; exit 1 }

$sel = Post-Rpc "selectModel" @{ sessionId = $sid; provider = "deepseek-official"; model = "fake-deepseek" } $cookie
Write-Host "SELECT: $($sel | ConvertTo-Json -Compress -Depth 6)"
if (-not $sel.ok) { Write-Host "FAIL selectModel"; exit 1 }

$prompt = Post-Rpc "prompt" @{ requestId = "p1"; sessionId = $sid; mode = "queue"; content = @(@{ type = "text"; text = $PromptText }) } $cookie
Write-Host "PROMPT: $($prompt | ConvertTo-Json -Compress -Depth 4)"

$tools = @{}; $end = $null; $deadline = (Get-Date).AddSeconds($TimeoutSec)
while ((Get-Date) -lt $deadline -and -not $end) {
  Start-Sleep -Seconds 5
  $ev = Post-Rpc "events" @{ address = @{ kind = "session"; sessionId = $sid } } $cookie
  $items = @($ev.result.request.events)
  foreach ($e in $items) {
    if ($e.type -eq "tool") { $tools[$e.name] = $true }
    if ($e.type -eq "turn-end") { $end = $e.endReason }
  }
}
Write-Host ("TOOLS={0} END={1}" -f $tools.Count, ($end | ConvertTo-Json -Compress))
if ($tools.Count -ge 14 -and $end.kind -eq "tool-calls") { Write-Host "PASS: baseline invoke after wake" } else { Write-Host "FAIL: $($tools.Count) tools, end=$end" }
