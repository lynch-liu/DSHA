#Requires -Version 5.1
# t2-verify.ps1 - M2b-plus t2 real-device verification: cold start -> virtual display launch
# -> per-app muting (appops PLAY_AUDIO ignore) -> 10-min idle release -> unmute restore.
# Usage: powershell -NoProfile -ExecutionPolicy Bypass -File t2-verify.ps1 [-Step all|cold|rpc|verify|wait]
param([string]$Step = 'all')
$ErrorActionPreference = 'Continue'
$adb = @('C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe','C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe') | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $adb) { Write-Output 'FAIL: adb not found'; exit 1 }
$Device = 'd25353bb'
$Raw = 'C:\LOCAL\DSHA\repo\spike\evidence\M2B-PLUS\raw'
New-Item -ItemType Directory -Force -Path $Raw | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$log = Join-Path $Raw ('t2-' + $stamp + '.log')
function Say($m) { Write-Output $m; Add-Content -Path $log -Value $m }
function Dev($cmd) { return (& $adb -s $Device shell $cmd 2>&1) }
function Post-Rpc([string]$method, [hashtable]$req) {
  $body = @{ type = 'client-request'; rpcId = 'c' + (Get-Random); method = $method; payload = @{ args = $req } } | ConvertTo-Json -Depth 8 -Compress
  $tmp = New-TemporaryFile
  [IO.File]::WriteAllText($tmp.FullName, $body, (New-Object Text.UTF8Encoding($false)))
  $out = @(curl.exe -s -X POST -H ('Cookie: ' + $script:cookie) -H 'Content-Type: application/json' --data-binary ('@' + $tmp.FullName) ('http://127.0.0.1:' + $script:fwd + '/api/' + $method))
  Remove-Item $tmp.FullName -Force -ErrorAction SilentlyContinue
  try { return ($out -join [char]10 | ConvertFrom-Json) } catch { return @{ error = $_.Exception.Message } }
}

Say ('=== t2 verify ' + $stamp + ' device=' + $Device + ' ===')

if ($Step -eq 'all' -or $Step -eq 'cold') {
  Say '--- stage 0: wake + unlock + cold start ---'
  & $adb -s $Device shell input keyevent 26 2>$null | Out-Null
  Start-Sleep -Milliseconds 600
  & $adb -s $Device shell input keyevent 26 2>$null | Out-Null
  & $adb -s $Device shell svc power stayon true 2>$null | Out-Null
  Start-Sleep -Milliseconds 600
  & $adb -s $Device shell wm dismiss-keyguard 2>$null | Out-Null
  & $adb -s $Device shell input touchscreen swipe 540 1800 540 700 300 2>$null | Out-Null
  & $adb -s $Device logcat -c 2>$null | Out-Null
  & $adb -s $Device shell am force-stop com.dsh.shell 2>$null | Out-Null
  Start-Sleep -Seconds 2
  & $adb -s $Device shell am start -n com.dsh.shell/.MainActivity 2>&1 | ForEach-Object { Say ('am start: ' + $_) }

  Say '--- stage 0b: confirm process survives ---'
  $pidAlive = $false
  for ($i = 0; $i -lt 15; $i++) {
    Start-Sleep -Seconds 1
    $p = @(& $adb -s $Device shell pidof com.dsh.shell 2>$null)
    if ($p -and $p[0]) { $pidAlive = $true; Say ('pidof: ' + $p[0]); break }
  }
  if (-not $pidAlive) {
    Say 'FAIL: process died within 15s'
    & $adb -s $Device logcat -d -t 80 2>$null | Select-String 'dsh|Engine|YAML|Error' | Select-Object -Last 15 | ForEach-Object { Say ('LC: ' + $_.Line.Trim()) }
    exit 1
  }

  Say '--- stage 1: poll entryUrl ---'
  $port = $null; $token = $null
  for ($i = 0; $i -lt 60; $i++) {
    Start-Sleep -Seconds 2
    $lines = @(& $adb -s $Device logcat -d 2>$null | Select-String 'entryUrl')
    if ($lines) {
      $entryLine = ($lines | Select-Object -Last 1).Line
      if ($entryLine -match '127\.0\.0\.1:(\d+)/\?token=([A-Za-z0-9_-]+)') {
        $port = $matches[1]; $token = $matches[2]
        Say ('logcat: ' + $entryLine.Trim())
        break
      }
    }
  }
  if (-not $port) { Say 'FAIL: no entryUrl'; exit 1 }
  $port | Set-Content -Path (Join-Path $Raw 't2-port.txt') -NoNewline
  $token | Set-Content -Path (Join-Path $Raw 't2-token.txt') -NoNewline

  Say '--- stage 2: forward + entry redirect + auth cookie ---'
  $script:fwd = 18431
  & $adb -s $Device forward --remove ('tcp:' + $script:fwd) 2>$null | Out-Null
  & $adb -s $Device forward ('tcp:' + $script:fwd) ('tcp:' + $port) 2>&1 | ForEach-Object { Say ('forward: ' + $_) }
  $resp = @(curl.exe -s -i ('http://127.0.0.1:' + $script:fwd + '/?token=' + $token))
  $resp | Set-Content -Path (Join-Path $Raw ('t2-' + $stamp + '-entry.txt')) -Encoding ascii
  $script:cookie = ($resp | Select-String -Pattern '^set-cookie:\s*([^;]+)' | ForEach-Object { $_.Matches[0].Groups[1].Value }) -join '; '
  if (-not $script:cookie) { Say 'FAIL: no set-cookie'; exit 1 }
  Say ('cookie captured: ' + $script:cookie.Substring(0, [Math]::Min(60, $script:cookie.Length)) + '...')
  $script:cookie | Set-Content -Path (Join-Path $Raw 't2-cookie.txt') -NoNewline
}

if ($Step -eq 'all' -or $Step -eq 'rpc') {
  Say '--- stage 3: session create + selectModel + prompt ---'
  $appopsBeforeLaunch = (Dev 'appops get --user 0 com.android.settings PLAY_AUDIO') -join [char]10
  Say ('appops BEFORE launch: ' + $appopsBeforeLaunch)
  $sidFile = Join-Path $Raw 't2-sid.txt'
  $sid = ''
  if (Test-Path $sidFile) { $sid = (Get-Content $sidFile -Raw).Trim() }
  if (-not $sid) {
    $create = Post-Rpc 'session/create' @{ request = @{ cwd = '/data/local/tmp' } }
    $sid = $create.result.value.sessionId
    Set-Content -Path $sidFile -Value $sid -NoNewline
  }
  Say ('SID=' + $sid)
  $sel = Post-Rpc 'session/selectModel' @{ request = @{ sessionId = $sid; provider = 'deepseek-official'; model = 'fake-deepseek' } }
  Say ('SELECT: ' + ($sel | ConvertTo-Json -Compress -Depth 4))
  $prompt = Post-Rpc 'session/prompt' @{ request = @{ requestId = 'p1'; sessionId = $sid; mode = 'queue'; content = @(@{ type = 'text'; text = 'Use the device tool app_launch with package com.android.settings to launch Settings on a background screen. Report the tool result verbatim.' }) } }
  Say ('PROMPT: ' + ($prompt | ConvertTo-Json -Compress -Depth 4))

  Say '--- stage 4: poll events ---'
  $eventsFile = Join-Path $Raw ('t2-events-' + $stamp + '.txt')
  $end = $null; $tools = @{}; $deadline = (Get-Date).AddSeconds(180)
  while ((Get-Date) -lt $deadline -and -not $end) {
    Start-Sleep -Seconds 5
    $ev = Post-Rpc 'session/events' @{ request = @{ address = @{ kind = 'session'; sessionId = $sid } } }
    $items = @($ev.result.value.records | ForEach-Object { $_.event })
    foreach ($e in $items) {
      if ($e.type -eq 'tool') { $tools[$e.name] = $true }
      if ($e.type -eq 'turn-end') { $end = $e }
    }
    ($items | ForEach-Object { ($_.type + ' seq=' + $_.seq + ' ' + (($_.payload | ConvertTo-Json -Compress -Depth 6) -replace '\\n', '\\n')) }) -join [char]10 |
      Add-Content -Path $eventsFile
  }
  Say ('TOOLS=' + ($tools.Keys -join ','))
  Say ('END=' + ($end | ConvertTo-Json -Compress -Depth 3))
  Say ('events saved: ' + $eventsFile)
}

if ($Step -eq 'all' -or $Step -eq 'verify') {
  Say '--- stage 5: verify muting + display ---'
  $appopsBefore = (Dev 'appops get --user 0 com.android.settings PLAY_AUDIO') -join [char]10
  Say ('appops BEFORE: ' + $appopsBefore)
  $disp = (Dev 'dumpsys display') -join [char]10
  $disp | Set-Content -Path (Join-Path $Raw 't2-disp.txt') -Encoding utf8
  $virtual = ($disp -split [char]10 | Select-String 'DSH background screen')
  Say ('virtual display lines: ' + ($virtual | ForEach-Object { $_.Line.Trim() }))
  Say ('DISPLAY_IDS=' + (($disp -split [char]10 | Select-String 'DisplayViewport' | Measure-Object).Count))
  $act = (Dev 'dumpsys activity activities') -join [char]10
  ($act -split [char]10 | Select-String -Pattern 'com.android.settings|Display #') | Select-Object -First 12 | ForEach-Object { Say ('ACT: ' + $_.Line.Trim()) }
  $act | Set-Content -Path (Join-Path $Raw 't2-act.txt') -Encoding utf8
  $appopsNow = (Dev 'appops get --user 0 com.android.settings PLAY_AUDIO') -join [char]10
  Say ('appops AFTER: ' + $appopsNow)
  $ledger = (& $adb -s $Device shell 'run-as com.dsh.shell cat files/dsh_audio_mute' 2>&1) -join [char]10
  Say ('LEDGER: ' + $ledger)
  $ledger | Set-Content -Path (Join-Path $Raw 't2-ledger.txt') -Encoding utf8
}

if ($Step -eq 'all' -or $Step -eq 'wait') {
  Say '--- stage 6: wait 10 min idle release ---'
  Start-Sleep -Seconds 620
  $disp2 = (Dev 'dumpsys display') -join [char]10
  $disp2 | Set-Content -Path (Join-Path $Raw 't2-disp-after.txt') -Encoding utf8
  Say ('DISPLAY_IDS after=' + (($disp2 -split [char]10 | Select-String 'DisplayViewport' | Measure-Object).Count))
  ($disp2 -split [char]10 | Select-String 'DSH background screen') | ForEach-Object { Say ('STILL: ' + $_.Line.Trim()) }
  $appopsAfter = (Dev 'appops get --user 0 com.android.settings PLAY_AUDIO') -join [char]10
  Say ('appops AFTER release: ' + $appopsAfter)
  $ledger2 = (& $adb -s $Device shell 'run-as com.dsh.shell cat files/dsh_audio_mute' 2>&1) -join [char]10
  Say ('LEDGER after: [' + $ledger2 + ']')
  $logcatMute = (& $adb -s $Device logcat -d 2>$null | Select-String 'BackgroundScreen|background display') | Select-Object -Last 10
  $logcatMute | ForEach-Object { Say ('LC: ' + $_.Line.Trim()) }
  Say ('=== t2 verify done ===')
}
