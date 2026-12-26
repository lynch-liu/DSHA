#Requires -Version 5.1
<#
  t6-verify.ps1 - M2b t6 real-device virtual display verification (PC side).
  Usage: powershell -NoProfile -ExecutionPolicy Bypass -File t6-verify.ps1 [-Step all|launch|poll]
#>
param([string]$Step = 'all')
$ErrorActionPreference = 'Stop'
$raw = 'C:\LOCAL\DSHA\repo\spike\evidence\M2B-BGSCREEN\raw'
$cookie = (Get-Content (Join-Path $raw 't6-cookie.txt') -Raw).Trim()
function Post-Rpc([string]$method, [hashtable]$req) {
  $body = @{ type = 'client-request'; rpcId = 'c' + (Get-Random); method = $method; payload = @{ args = $req } } | ConvertTo-Json -Depth 8 -Compress
  $tmp = New-TemporaryFile
  [IO.File]::WriteAllText($tmp.FullName, $body, (New-Object Text.UTF8Encoding($false)))
  $out = @(curl.exe -s -X POST -H ('Cookie: ' + $cookie) -H 'Content-Type: application/json' --data-binary ('@' + $tmp.FullName) ('http://127.0.0.1:18429/api/' + $method))
  Remove-Item $tmp.FullName -Force -ErrorAction SilentlyContinue
  try { return ($out -join [char]10 | ConvertFrom-Json) } catch { return @{ error = $_.Exception.Message } }
}
function Read-Sid {
  $p = Join-Path $raw 't6-sid.txt'
  if (Test-Path $p) { $v = Get-Content $p -Raw; if ($v) { return $v.Trim() } }
  return ''
}
if ($Step -eq 'all' -or $Step -eq 'launch') {
  $sid = Read-Sid
  if (-not $sid) {
    $create = Post-Rpc 'session/create' @{ request = @{ cwd = '/data/local/tmp' } }
    $sid = $create.result.value.sessionId
    Set-Content -Path (Join-Path $raw 't6-sid.txt') -Value $sid -NoNewline
  }
  Write-Host ('SID=' + $sid)
  $sel = Post-Rpc 'session/selectModel' @{ request = @{ sessionId = $sid; provider = 'deepseek-official'; model = 'fake-deepseek' } }
  Write-Host ('SELECT: ' + ($sel | ConvertTo-Json -Compress -Depth 4))
  $prompt = Post-Rpc 'session/prompt' @{ request = @{ requestId = 'p1'; sessionId = $sid; mode = 'queue'; content = @(@{ type = 'text'; text = 'Use the device tool app_launch with package com.android.settings to launch the Settings app on a background screen. Report the tool result verbatim.' }) } }
  Write-Host ('PROMPT: ' + ($prompt | ConvertTo-Json -Compress -Depth 4))
}
if ($Step -eq 'all' -or $Step -eq 'poll') {
  $sid = Read-Sid
  $end = $null; $tools = @{}; $deadline = (Get-Date).AddSeconds(120)
  while ((Get-Date) -lt $deadline -and -not $end) {
    Start-Sleep -Seconds 5
    $ev = Post-Rpc 'session/events' @{ request = @{ address = @{ kind = 'session'; sessionId = $sid } } }
    $items = @($ev.result.value.records | ForEach-Object { $_.event })
    foreach ($e in $items) {
      if ($e.type -eq 'tool') { $tools[$e.name] = $true }
      if ($e.type -eq 'turn-end') { $end = $e }
    }
    $ev | ConvertTo-Json -Depth 10 | Add-Content -Path (Join-Path $raw 't6-events-raw.txt')
  }
  Write-Host ('TOOLS=' + ($tools.Keys -join ','))
  Write-Host ('END=' + ($end | ConvertTo-Json -Compress -Depth 3))
}
