<#
.SYNOPSIS
  Collect real-device acceptance evidence for DSH Mobile.

.DESCRIPTION
  Windows PowerShell 5.1 compatible. Read-only by default. The script first
  verifies that the selected adb device is a physical arm64-v8a Android device;
  emulators are recorded and refused before any app operation.

  Modes:
    Preflight   connection, ABI, qemu flags, API, WebView, renderer, display,
                SELinux, memory/storage, battery, clock, page size. No app mutation.
    Launch      optional apk install, then cold/warm `am start -W` timings,
                screenshots and raw gfxinfo. TotalTime is an activity-launch
                proxy, NOT time-to-interactive of the product UI.
    Memory      force-stop + start, then RSS/VmHWM/PSS/CPU snapshots at return,
                after settle, and after the requested idle interval.
    Background  send HOME (default) or HOME+SLEEP, then sample at checkpoints.
    Soak        same collector as Background, default checkpoints 5/15/360 min.
    All         Preflight + Launch + Memory + Background in one invocation.

  Output: one new evidence directory, raw command outputs, summary.json,
  run-status.json and manifest.sha256. The collector does not decide Go/No-Go.

.EXAMPLE
  powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\spike\tools\device-bench.ps1 -Mode Preflight
  powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\spike\tools\device-bench.ps1 -Mode All `
    -Serial '<real-device-serial>' -Package '<applicationId>' -Activity '<LauncherActivity>' `
    -EngineProcess '<applicationId>:engine' -Apk '<absolute-path-to-candidate.apk>' -InstallApk
  Run from the repo root. With no -OutputDir, evidence goes to a new
  repo/out/device-bench/<UTC timestamp>/ directory. Package/activity values
  above are placeholders: the shell APK is not built yet.
#>
[CmdletBinding()]
param(
  [ValidateSet('Preflight','Launch','Memory','Background','Soak','All')]
  [string]$Mode = 'Preflight',
  [string]$Serial = '',
  [string]$Adb = '',
  [string]$Package = '',
  [string]$Activity = '',
  [string]$EngineProcess = '',
  [string]$Apk = '',
  [switch]$InstallApk,
  [string]$OutputDir = '',
  [string]$RepoRoot = '',
  [int]$ColdRuns = 3,
  [int]$WarmRuns = 1,
  [int]$SettleSeconds = 5,
  [double]$IdleMinutes = 10,
  [double]$CpuSampleSeconds = 2,
  [object]$CheckMinutes = $null,
  [ValidateSet('home','sleep')]
  [string]$BackgroundScenario = 'home'
)

$ErrorActionPreference = 'Stop'
$script:Utf8 = New-Object System.Text.UTF8Encoding($false)
try {
  $OutputEncoding = $script:Utf8
  [Console]::OutputEncoding = $script:Utf8
} catch { }

if ([string]::IsNullOrEmpty($RepoRoot)) {
  $RepoRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..'))
}
if ([string]::IsNullOrEmpty($EngineProcess) -and -not [string]::IsNullOrEmpty($Package)) {
  $EngineProcess = "${Package}:engine"
}
if ($ColdRuns -lt 0 -or $WarmRuns -lt 0 -or $SettleSeconds -lt 0 -or $IdleMinutes -lt 0 -or $CpuSampleSeconds -lt 0) {
  Write-Host 'ERROR: run counts, settle, idle and CPU sample seconds must be non-negative.'
  exit 2
}
if ($Mode -eq 'Memory' -and $IdleMinutes -eq 10 -and $PSBoundParameters.ContainsKey('IdleMinutes') -eq $false) {
  Write-Host 'NOTE: Memory default includes a 600 s idle wait. Use -IdleMinutes 0 for a quick collector self-test.'
}
if ($InstallApk -and [string]::IsNullOrEmpty($Apk)) {
  Write-Host 'ERROR: -InstallApk requires -Apk.'
  exit 2
}
if ($Mode -in @('Launch','Memory','Background','Soak','All')) {
  if ([string]::IsNullOrEmpty($Package)) {
    Write-Host 'ERROR: this mode requires -Package.'
    exit 2
  }
  if ($Package -notmatch '^[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+$') {
    Write-Host 'ERROR: -Package is not a dotted Android package name.'
    exit 2
  }
}
if ($Mode -in @('Launch','Memory','All')) {
  if ([string]::IsNullOrEmpty($Activity)) {
    Write-Host 'ERROR: this mode requires -Activity (relative .MainActivity or fully qualified class).'
    exit 2
  }
  if ($Activity -notmatch '^[A-Za-z0-9_.$]+$') {
    Write-Host 'ERROR: -Activity contains unsupported characters.'
    exit 2
  }
  if ($ColdRuns + $WarmRuns -le 0) {
    Write-Host 'ERROR: set at least one cold or warm run.'
    exit 2
  }
}

# Resolve the intended adb; no PATH, JDK or system-environment mutation.
if (-not [string]::IsNullOrEmpty($Adb)) {
  $AdbPath = $Adb
} else {
  $cmd = Get-Command adb -ErrorAction SilentlyContinue
  if ($null -ne $cmd) { $AdbPath = $cmd.Source } else { $AdbPath = '' }
}
if ([string]::IsNullOrEmpty($AdbPath) -or -not (Test-Path -LiteralPath $AdbPath -PathType Leaf)) {
  $candidates = @()
  if (-not [string]::IsNullOrEmpty($RepoRoot)) { $candidates += (Join-Path $RepoRoot '..\tools\asdk\platform-tools\adb.exe') }
  if (-not [string]::IsNullOrEmpty($env:ANDROID_HOME)) { $candidates += (Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe') }
  if (-not [string]::IsNullOrEmpty($env:ANDROID_SDK_ROOT)) { $candidates += (Join-Path $env:ANDROID_SDK_ROOT 'platform-tools\adb.exe') }
  foreach ($c in $candidates) {
    if (-not [string]::IsNullOrEmpty($c) -and (Test-Path -LiteralPath $c -PathType Leaf)) {
      $AdbPath = [IO.Path]::GetFullPath($c)
      break
    }
  }
}
if ([string]::IsNullOrEmpty($AdbPath) -or -not (Test-Path -LiteralPath $AdbPath -PathType Leaf)) {
  Write-Host 'ERROR: adb not found. Pass -Adb <absolute path to adb.exe>. No evidence directory was created.'
  exit 2
}
$AdbPath = [IO.Path]::GetFullPath($AdbPath)

$script:StartedAt = [DateTimeOffset]::Now
$script:StartStamp = [DateTimeOffset]::UtcNow.ToString('yyyyMMdd-HHmmssZ')
if ([string]::IsNullOrEmpty($OutputDir)) {
  $runDir = Join-Path $RepoRoot ("out\device-bench\" + $script:StartStamp)
} else {
  $runDir = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputDir)
}
if (Test-Path -LiteralPath $runDir) {
  if (@(Get-ChildItem -LiteralPath $runDir -Force).Count -gt 0) {
    Write-Host "ERROR: output directory already exists and is not empty: $runDir"
    exit 2
  }
} else {
  [void](New-Item -ItemType Directory -Force -Path $runDir)
}
$script:RunDir = [IO.Path]::GetFullPath($runDir)
# NOTE: do not initialize $script:Serial here; the -Serial parameter lives in
# script scope, so `$script:Serial = ''` would clobber the bound value before
# Invoke-Preflight resolves it. Invoke-Adb tolerates an unresolved serial.
$script:CommandLog = New-Object System.Collections.ArrayList
$script:Warnings = New-Object System.Collections.ArrayList
$script:Environment = $null
$script:Artifact = $null
$script:LaunchRecords = New-Object System.Collections.ArrayList
$script:MemorySamples = New-Object System.Collections.ArrayList
$script:MemoryIndex = 0
$script:Background = $null
$script:ClockTicks = 100
$script:ClockTicksAssumed = $true
$script:Props = @{}
$script:IntegrityFailed = $false
$script:Eligible = $false
$script:ExitCode = 0
$script:RuntimeError = ''
$script:CheckList = $null
if ($null -ne $CheckMinutes) {
  $parsedChecks = New-Object System.Collections.ArrayList
  foreach ($piece in @($CheckMinutes)) {
    foreach ($token in ([string]$piece -split '[,;\s]+')) {
      if ($token -eq '') { continue }
      $num = 0.0
      if (-not [double]::TryParse($token, [Globalization.NumberStyles]::Float, [Globalization.CultureInfo]::InvariantCulture, [ref]$num) -or $num -le 0) {
        Write-Host "ERROR: -CheckMinutes contains a non-positive or invalid value: $token"
        exit 2
      }
      [void]$parsedChecks.Add($num)
    }
  }
  $script:CheckList = @($parsedChecks)
}

function Now-Iso { return [DateTimeOffset]::Now.ToString('yyyy-MM-ddTHH:mm:ss.fffzzz') }
function Write-RawText {
  param([string]$Name,[string]$Text)
  $path = Join-Path $script:RunDir $Name
  $parent = Split-Path -Parent $path
  if (-not (Test-Path -LiteralPath $parent)) { [void](New-Item -ItemType Directory -Force -Path $parent) }
  [IO.File]::WriteAllText($path, $Text, $script:Utf8)
}
function Write-JsonFile {
  param([string]$Name,[object]$Value)
  Write-RawText $Name ($Value | ConvertTo-Json -Depth 16)
}
function Add-Warning {
  param([string]$Message)
  [void]$script:Warnings.Add($Message)
  Write-Host "WARN: $Message"
}

# All adb calls go through this one transcript point. Native stderr is kept in
# the returned text; exit codes are recorded in commands.log.
function Invoke-Adb {
  param([string[]]$Arguments)
  $all = New-Object System.Collections.ArrayList
  if (-not [string]::IsNullOrEmpty($script:Serial)) {
    [void]$all.Add('-s'); [void]$all.Add($script:Serial)
  }
  foreach ($a in $Arguments) { [void]$all.Add($a) }
  $sw = [Diagnostics.Stopwatch]::StartNew()
  $old = $ErrorActionPreference
  $ErrorActionPreference = 'Continue'
  try {
    $argArray = $all.ToArray()
    $out = & $AdbPath @argArray 2>&1
    $code = $LASTEXITCODE
  } finally {
    $ErrorActionPreference = $old
    $sw.Stop()
  }
  $lines = @()
  foreach ($item in $out) { $lines += [string]$item }
  $text = ($lines -join "`n")
  if ($lines.Count -gt 0) { $text += "`n" }
  $display = 'adb ' + (($all.ToArray() | ForEach-Object { [string]$_ }) -join ' ')
  [void]$script:CommandLog.Add(("{0}  exit={1}  {2} ms  {3}" -f (Now-Iso), $code, $sw.ElapsedMilliseconds, $display))
  return [PSCustomObject]@{ ExitCode = $code; Text = $text; Lines = $lines; Milliseconds = $sw.ElapsedMilliseconds }
}
function Invoke-Raw {
  param([string[]]$Arguments,[string]$Name='',[switch]$AllowFailure)
  $r = Invoke-Adb -Arguments $Arguments
  if (-not [string]::IsNullOrEmpty($Name)) { Write-RawText $Name $r.Text }
  if (-not $AllowFailure -and $r.ExitCode -ne 0) {
    throw ("adb command failed (exit {0}): {1}" -f $r.ExitCode, ($Arguments -join ' '))
  }
  return $r
}
function Invoke-Shell {
  param([string[]]$ShellArgs,[string]$Name='',[switch]$AllowFailure)
  $a = @('shell') + $ShellArgs
  return Invoke-Raw -Arguments $a -Name $Name -AllowFailure:$AllowFailure
}
function Parse-Props {
  param([string]$Text)
  $h = @{}
  foreach ($line in ($Text -split "`r?`n")) {
    if ($line -match '^\[([^\]]+)\]:\s*\[(.*)\]\s*$') { $h[$Matches[1]] = $Matches[2] }
  }
  return $h
}
function Save-Screenshot {
  param([string]$Name)
  $stamp = [DateTimeOffset]::UtcNow.ToString('yyyyMMddTHHmmssfffZ')
  $remote = "/data/local/tmp/dsh-device-bench-$stamp.png"
  $rel = "screens/$Name.png"
  $local = Join-Path $script:RunDir $rel
  $parent = Split-Path -Parent $local
  if (-not (Test-Path -LiteralPath $parent)) { [void](New-Item -ItemType Directory -Force -Path $parent) }
  $cap = Invoke-Shell @('screencap','-p',$remote) -AllowFailure
  $r = Invoke-Adb -Arguments @('pull',$remote,$local)
  Write-RawText ("screens/$Name-pull.txt") $r.Text
  [void](Invoke-Adb -Arguments @('shell','rm','-f',$remote))
  $ok = $false
  if ($cap.ExitCode -eq 0 -and $r.ExitCode -eq 0 -and (Test-Path -LiteralPath $local)) {
    $bytes = [IO.File]::ReadAllBytes($local)
    $ok = ($bytes.Length -ge 8 -and $bytes[0] -eq 0x89 -and $bytes[1] -eq 0x50 -and $bytes[2] -eq 0x4e -and $bytes[3] -eq 0x47)
  }
  if (-not $ok) {
    $script:IntegrityFailed = $true
    Add-Warning "screenshot failed or is not PNG: $rel"
    return $null
  }
  return [ordered]@{ file = $rel; bytes = ([IO.FileInfo]$local).Length; sha256 = (Get-FileHash -Algorithm SHA256 -LiteralPath $local).Hash.ToLowerInvariant() }
}
function Get-ProcTree {
  param([string]$BaseName)
  $pidof = Invoke-Shell @('pidof',$EngineProcess) -Name "$BaseName-pidof.txt" -AllowFailure
  $ps = Invoke-Shell @('ps','-A','-o','PID,PPID,NAME') -Name "$BaseName-ps.txt" -AllowFailure
  $procs = @()
  foreach ($line in ($ps.Text -split "`r?`n")) {
    if ($line -match '^\s*(\d+)\s+(\d+)\s+(\S+)') {
      $procs += [PSCustomObject]@{ pid = [int]$Matches[1]; ppid = [int]$Matches[2]; name = [string]$Matches[3] }
    }
  }
  $rootIds = New-Object System.Collections.ArrayList
  if ($pidof.ExitCode -eq 0) {
    foreach ($tok in ($pidof.Text.Trim() -split '\s+')) {
      if ($tok -match '^\d+$' -and -not ($rootIds -contains [int]$tok)) { [void]$rootIds.Add([int]$tok) }
    }
  }
  foreach ($p in $procs) {
    if ($p.name -eq $EngineProcess -and -not ($rootIds -contains $p.pid)) { [void]$rootIds.Add($p.pid) }
  }
  $selected = New-Object System.Collections.ArrayList
  foreach ($id in $rootIds) {
    foreach ($p in $procs) { if ($p.pid -eq $id) { [void]$selected.Add($p) } }
    if (-not (@($procs | Where-Object { $_.pid -eq $id }).Count)) {
      [void]$selected.Add([PSCustomObject]@{ pid = [int]$id; ppid = 0; name = $EngineProcess })
    }
  }
  $changed = $true
  while ($changed) {
    $changed = $false
    foreach ($p in $procs) {
      $already = $false
      foreach ($s in $selected) { if ($s.pid -eq $p.pid) { $already = $true; break } }
      if ($already) { continue }
      foreach ($s in @($selected)) { if ($s.pid -eq $p.ppid) { [void]$selected.Add($p); $changed = $true; break } }
    }
  }
  return [PSCustomObject]@{ Roots = @($rootIds); Processes = @($selected); PidofExit = $pidof.ExitCode; PsExit = $ps.ExitCode }
}
function Read-ProcText {
  param([int]$ProcessId,[string]$What,[string]$Name)
  if ($What -eq 'status' -or $What -eq 'stat') {
    $r = Invoke-Shell @('cat',("/proc/$ProcessId/$What")) -Name $Name -AllowFailure
  } else {
    $r = Invoke-Shell @('dumpsys','meminfo',[string]$ProcessId) -Name $Name -AllowFailure
  }
  return $r
}
function Get-IntervalCpu {
  # Delta of utime+stime for tree PIDs alive at both ends with the same starttime.
  param([object]$StartTree,[object]$EndTree,[hashtable]$StartStats,[double]$Seconds,[string]$BaseName)
  $sumTicks = 0
  $matched = 0
  $excluded = @()
  foreach ($sp in @($EndTree.Processes)) {
    $key = [string]$sp.pid
    if (-not $StartStats.ContainsKey($key)) { $excluded += $sp.pid; continue }
    $endRaw = Read-ProcText -ProcessId $sp.pid -What 'stat' -Name ("$BaseName-end-stat-$($sp.pid).txt")
    if ($endRaw.ExitCode -ne 0) { $excluded += $sp.pid; continue }
    $m = [regex]::Match($endRaw.Text, '^\s*\d+\s+\((.+)\)\s+(.*)$')
    if (-not $m.Success) { $excluded += $sp.pid; continue }
    $f = @($m.Groups[2].Value.Trim() -split '\s+')
    if ($f.Count -lt 20) { $excluded += $sp.pid; continue }
    $endTicks = [int64]$f[11] + [int64]$f[12]
    $endStart = [int64]$f[19]
    $st = $StartStats[$key]
    if ($endStart -ne $st.starttime) { $excluded += $sp.pid; continue }
    $d = $endTicks - $st.ticks
    if ($d -ge 0) { $sumTicks += $d; $matched++ }
  }
  $pct = $null
  if ($Seconds -gt 0) { $pct = [Math]::Round(([double]$sumTicks / ([double]$script:ClockTicks * $Seconds) * 100.0), 3) }
  return [ordered]@{
    matched_pid_count = $matched
    exited_or_new_pids_excluded = @($excluded)
    delta_ticks_surviving_pids = $sumTicks
    clock_ticks_per_sec = $script:ClockTicks
    clock_ticks_assumed = $script:ClockTicksAssumed
    interval_seconds = [Math]::Round($Seconds, 3)
    one_core_percent_surviving_pids = $pct
    scope = 'Engine roots and descendants only; exited children CPU is not included. Not a whole-device CPU figure.'
  }
}
function Take-MemorySample {
  param([string]$Phase,[double]$CpuSeconds=0)
  $script:MemoryIndex++
  $idx = $script:MemoryIndex
  $stamp = [DateTimeOffset]::UtcNow.ToString('yyyyMMddTHHmmssfffZ')
  $safe = $Phase -replace '[^A-Za-z0-9_.-]','-'
  $base = ("memory-{0:D2}-{1}-{2}" -f $idx,$safe,$stamp)
  $taken = Now-Iso
  $tree = Get-ProcTree -BaseName $base
  $rec = [ordered]@{
    index = $idx; phase = $Phase; taken_at = $taken; engine_process = $EngineProcess
    engine_alive = (@($tree.Roots).Count -gt 0); root_pids = @($tree.Roots)
    process_count = @($tree.Processes).Count; rss_kb = $null; rss_mb = $null
    vmhwm_sum_kb = $null; vmhwm_sum_mb = $null; vmpeak_sum_kb = $null
    pss_sum_dumpsys_kb = $null; dumpsys_rss_sum_kb = $null; idle_wait_actual_seconds = $null
    processes = @(); cpu = $null
    notes = @('VmRSS and VmHWM are read from /proc/PID/status for the engine roots and descendants. Summed VmHWM is an additive per-process upper bound, not a simultaneous-RSS measurement.')
  }
  if (-not $rec.engine_alive) { [void]$script:MemorySamples.Add($rec); return $rec }
  $rssSum = [int64]0; $hwmSum = [int64]0; $peakSum = [int64]0; $pssSum = [int64]0; $dRssSum = [int64]0; $pssSeen = 0; $dRssSeen = 0
  $startStats = @{}
  foreach ($p in @($tree.Processes)) {
    $st = Read-ProcText -ProcessId $p.pid -What 'status' -Name "$base-proc-$($p.pid)-status.txt"
    $mi = Read-ProcText -ProcessId $p.pid -What 'meminfo' -Name "$base-pid-$($p.pid)-meminfo.txt"
    $pr = [ordered]@{ pid = $p.pid; ppid = $p.ppid; name = $p.name; status_exit = $st.ExitCode; meminfo_exit = $mi.ExitCode }
    if ($st.ExitCode -eq 0) {
      $m = [regex]::Match($st.Text, '(?m)^VmRSS:\s+(\d+)\s+kB'); if ($m.Success) { $pr.vm_rss_kb = [int64]$m.Groups[1].Value; $rssSum += [int64]$m.Groups[1].Value }
      $m = [regex]::Match($st.Text, '(?m)^VmHWM:\s+(\d+)\s+kB'); if ($m.Success) { $pr.vm_hwm_kb = [int64]$m.Groups[1].Value; $hwmSum += [int64]$m.Groups[1].Value }
      $m = [regex]::Match($st.Text, '(?m)^VmPeak:\s+(\d+)\s+kB'); if ($m.Success) { $pr.vm_peak_kb = [int64]$m.Groups[1].Value; $peakSum += [int64]$m.Groups[1].Value }
      $m = [regex]::Match($st.Text, '(?m)^Threads:\s+(\d+)'); if ($m.Success) { $pr.threads = [int]$m.Groups[1].Value }
    }
    if ($mi.ExitCode -eq 0) {
      $m = [regex]::Match($mi.Text, '(?m)^\s*TOTAL PSS:\s*(\d+)')
      if (-not $m.Success) { $m = [regex]::Match($mi.Text, '(?m)^\s*TOTAL\s+(\d+)\s+\d+\s+\d+\s+\d+\s+(\d+)\b') }
      if ($m.Success) {
        $pr.dumpsys_total_pss_kb = [int64]$m.Groups[1].Value; $pssSum += [int64]$m.Groups[1].Value; $pssSeen++
        if ($m.Groups.Count -gt 2 -and $m.Groups[2].Success) { $pr.dumpsys_total_rss_kb = [int64]$m.Groups[2].Value; $dRssSum += [int64]$m.Groups[2].Value; $dRssSeen++ }
      }
    }
    if ($CpuSeconds -gt 0) {
      $stt = Invoke-Shell @('cat',("/proc/$($p.pid)/stat")) -Name "$base-start-stat-$($p.pid).txt" -AllowFailure
      if ($stt.ExitCode -eq 0) {
        $sm = [regex]::Match($stt.Text, '^\s*(\d+)\s+\((.+)\)\s+(.*)$')
        if ($sm.Success) {
          $fields = @($sm.Groups[3].Value.Trim() -split '\s+')
          if ($fields.Count -ge 20) {
            $startStats[[string]$p.pid] = @{ ticks = ([int64]$fields[11] + [int64]$fields[12]); starttime = [int64]$fields[19] }
          }
        }
      }
    }
    $rec.processes += $pr
  }
  $rec.rss_kb = $rssSum; $rec.rss_mb = [Math]::Round($rssSum / 1024.0, 2)
  $rec.vmhwm_sum_kb = $hwmSum; $rec.vmhwm_sum_mb = [Math]::Round($hwmSum / 1024.0, 2)
  $rec.vmpeak_sum_kb = $peakSum
  if ($pssSeen -eq @($tree.Processes).Count) { $rec.pss_sum_dumpsys_kb = $pssSum }
  if ($dRssSeen -eq @($tree.Processes).Count -and $dRssSeen -gt 0) { $rec.dumpsys_rss_sum_kb = $dRssSum }
  if ($CpuSeconds -gt 0) {
    $cs = [Diagnostics.Stopwatch]::StartNew()
    Start-Sleep -Milliseconds ([int]($CpuSeconds * 1000))
    $cs.Stop()
    $endTree = Get-ProcTree -BaseName "$base-cpu-end"
    $rec.cpu = Get-IntervalCpu -StartTree $tree -EndTree $endTree -StartStats $startStats -Seconds $cs.Elapsed.TotalSeconds -BaseName "$base-cpu"
    # The end tree is a second ps snapshot; record only aggregate, not a second memory sample.
  }
  [void]$script:MemorySamples.Add($rec)
  return $rec
}

function Invoke-Preflight {
  Write-Host '== Preflight: selecting an authorized physical arm64 device =='
  $ver = Invoke-Raw -Arguments @('version') -Name '00-host-adb-version.txt'
  $dev = Invoke-Raw -Arguments @('devices','-l') -Name '00-adb-devices-l.txt'
  if ($dev.ExitCode -ne 0) { throw 'adb devices -l failed.' }
  if (-not [string]::IsNullOrEmpty($Serial)) {
    $script:Serial = $Serial
  } else {
    $avail = @()
    foreach ($line in ($dev.Lines | Select-Object -Skip 1)) {
      if ($line -match '^(\S+)\s+device(?:\s|$)') { $avail += $Matches[1] }
    }
    if ($avail.Count -eq 0) { throw 'No authorized adb device in state "device". Unlock the phone and accept the USB debugging prompt.' }
    if ($avail.Count -gt 1) { throw ("Multiple adb devices ({0}); pass -Serial explicitly. No device was touched." -f ($avail -join ', ')) }
    $script:Serial = $avail[0]
  }
  # get-state is an adb CLIENT command (host side), not a shell command; run it
  # without "shell" or it fails on every device with "inaccessible or not found".
  $state = Invoke-Raw -Arguments @('get-state') -Name '01-adb-state.txt'
  $stateVal = $state.Text.Trim()
  $propRaw = Invoke-Shell @('getprop') -Name '02-getprop.txt' -AllowFailure
  $script:Props = Parse-Props $propRaw.Text
  $P = $script:Props
  $uname = Invoke-Shell @('uname','-m') -Name '03-uname-m.txt' -AllowFailure
  $unameVal = $uname.Text.Trim().ToLowerInvariant()
  $enforce = Invoke-Shell @('getenforce') -Name '04-getenforce.txt' -AllowFailure
  $wmSize = Invoke-Shell @('wm','size') -Name '05-wm-size.txt' -AllowFailure
  $wmDensity = Invoke-Shell @('wm','density') -Name '05-wm-density.txt' -AllowFailure
  $wv = Invoke-Shell @('dumpsys','webviewupdate') -Name '06-dumpsys-webviewupdate.txt' -AllowFailure
  $sf = Invoke-Shell @('dumpsys','SurfaceFlinger') -Name '07-dumpsys-SurfaceFlinger.txt' -AllowFailure
  $mem = Invoke-Shell @('cat','/proc/meminfo') -Name '08-proc-meminfo.txt' -AllowFailure
  $df = Invoke-Shell @('df','-h','/data') -Name '08-df-data.txt' -AllowFailure
  $bat = Invoke-Shell @('dumpsys','battery') -Name '09-dumpsys-battery.txt' -AllowFailure
  $date = Invoke-Shell @('date',"'+%Y-%m-%dT%H:%M:%S%z'") -Name '10-device-date.txt' -AllowFailure
  $clk = Invoke-Shell @('getconf','CLK_TCK') -Name '11-clock-ticks.txt' -AllowFailure
  $page = Invoke-Shell @('getconf','PAGESIZE') -Name '12-getconf-pagesize.txt' -AllowFailure

  $abi = [string]$P['ro.product.cpu.abi']
  $abilist = [string]$P['ro.product.cpu.abilist']
  $abilistArr = @($abilist -split ',' | ForEach-Object { $_.Trim() } | Where-Object { $_ -ne '' })
  $sdkText = [string]$P['ro.build.version.sdk']
  $sdk = 0; $sdkNum = [int]::TryParse($sdkText, [ref]$sdk)
  $qemuValues = [ordered]@{}
  foreach ($k in @('ro.kernel.qemu','ro.boot.qemu','ro.boot.qemu.avd_name','ro.kernel.qemu.avd_name','ro.hardware','ro.product.board','ro.hardware.egl','ro.hardware.vulkan')) { $qemuValues[$k] = [string]$P[$k] }
  $emuSignals = @()
  foreach ($k in @('ro.kernel.qemu','ro.boot.qemu')) { if ([string]$P[$k] -eq '1') { $emuSignals += "$k=1" } }
  foreach ($k in @('ro.boot.qemu.avd_name','ro.kernel.qemu.avd_name')) { if (-not [string]::IsNullOrEmpty([string]$P[$k])) { $emuSignals += "$k is set" } }
  if (([string]$P['ro.hardware']).ToLowerInvariant() -in @('ranchu','goldfish')) { $emuSignals += 'ro.hardware=' + $P['ro.hardware'] }
  if (([string]$P['ro.product.board']).ToLowerInvariant() -eq 'goldfish') { $emuSignals += 'ro.product.board=goldfish' }

  $wvName = ''; $wvVersion = ''; $wvMajor = $null
  $wm = [regex]::Match($wv.Text, 'Current WebView package[^:\r\n]*:\s*\(?([^,\)\s]+)\s*,\s*([^\)\r\n]+)\)?')
  if ($wm.Success) {
    $wvName = $wm.Groups[1].Value.Trim(); $wvVersion = $wm.Groups[2].Value.Trim()
    $vm = [regex]::Match($wvVersion, '^(\d+)'); if ($vm.Success) { $wvMajor = [int]$vm.Groups[1].Value }
  }
  $gpuText = ''
  foreach ($k in @('ro.hardware.egl','ro.hardware.vulkan','ro.board.platform','ro.soc.manufacturer','ro.soc.model','ro.hardware')) { $gpuText += "$k=" + [string]$P[$k] + "`n" }
  $gpuText += "`n" + $sf.Text
  Write-RawText '07-gpu-signal-source.txt' $gpuText
  $glesLine = ''
  $gm = [regex]::Match($sf.Text, '(?im)^\s*GLES:\s*(.+)$'); if ($gm.Success) { $glesLine = $gm.Groups[1].Value.Trim() }
  $softTokens = @('swiftshader','lavapipe','llvmpipe','softpipe','software renderer','android emulator opengl es translator')
  $softHits = @()
  foreach ($tok in $softTokens) { if ($gpuText.ToLowerInvariant().Contains($tok)) { $softHits += $tok } }
  if ($emuSignals.Count -gt 0) { $gpuState = 'not_assessed_emulator' }
  elseif ($softHits.Count -gt 0) { $gpuState = 'software_renderer_detected' }
  elseif ($glesLine -ne '' -or -not [string]::IsNullOrEmpty([string]$P['ro.hardware.egl'])) { $gpuState = 'hardware_candidate_requires_human_review' }
  else { $gpuState = 'unknown_requires_human_review' }
  $gpu = [ordered]@{ state = $gpuState; gles_line = $glesLine; software_tokens_found = @($softHits); props = [ordered]@{ hardware_egl = [string]$P['ro.hardware.egl']; hardware_vulkan = [string]$P['ro.hardware.vulkan']; board_platform = [string]$P['ro.board.platform']; soc_manufacturer = [string]$P['ro.soc.manufacturer']; soc_model = [string]$P['ro.soc.model'] }; note = 'Collector never auto-certifies hardware GPU. Human confirms the GLES/renderer line is a real SoC driver; emulator/software evidence is not performance evidence.' }

  if ($clk.ExitCode -eq 0 -and $clk.Text.Trim() -match '^\d+$' -and [int]$clk.Text.Trim() -gt 0) {
    $script:ClockTicks = [int]$clk.Text.Trim(); $script:ClockTicksAssumed = $false
  } else {
    $script:ClockTicks = 100; $script:ClockTicksAssumed = $true
  }

  $reasons = @()
  if ($stateVal -ne 'device') { $reasons += "adb get-state is '$stateVal', not 'device'" }
  if ($abi -ne 'arm64-v8a') { $reasons += "ro.product.cpu.abi='$abi' (requires arm64-v8a)" }
  if (-not ($abilistArr -contains 'arm64-v8a')) { $reasons += "ro.product.cpu.abilist='$abilist' lacks arm64-v8a" }
  if ($unameVal -ne 'aarch64') { $reasons += "uname -m='$unameVal' (requires aarch64)" }
  if ($emuSignals.Count -gt 0) { $reasons += ('emulator signal(s): ' + ($emuSignals -join '; ')) }
  if (-not $sdkNum -or $sdk -lt 31) { $reasons += "API level '$sdkText' is not numeric >= 31" }
  $warnings = @()
  if ($sdkNum -and $sdk -gt 36) { $warnings += "API $sdk is above the declared targetSdk 36; record it separately, do not silently map to API 36." }
  if ($wvVersion -eq '') { $warnings += 'Current WebView package/version was not parsed from dumpsys webviewupdate; inspect raw 06-dumpsys-webviewupdate.txt.' }
  elseif ($null -ne $wvMajor -and $wvMajor -lt 120) { $warnings += "WebView major $wvMajor is below PRD baseline 120." }
  if ($gpuState -eq 'software_renderer_detected') { $warnings += 'Software renderer token detected; do not report performance.' }
  if ($unameVal -eq 'aarch64' -and $emuSignals.Count -eq 0 -and $gpuState -eq 'unknown_requires_human_review') { $warnings += 'GPU renderer could not be identified from raw output; inspect 07-dumpsys-SurfaceFlinger.txt.' }
  $eligible = ($reasons.Count -eq 0)
  $script:Eligible = $eligible
  foreach ($w in $warnings) { Add-Warning $w }
  $pageSizeText = ''
  if ($page.ExitCode -eq 0 -and -not [string]::IsNullOrWhiteSpace($page.Text)) { $pageSizeText = $page.Text.Trim() }
  $env = [ordered]@{
    adb_version_line = (@($ver.Lines) | Select-Object -First 1); serial = $script:Serial; adb_state = $stateVal
    eligible_for_collection = $eligible; rejection_reasons = @($reasons)
    manufacturer = [string]$P['ro.product.manufacturer']; brand = [string]$P['ro.product.brand']; model = [string]$P['ro.product.model']
    android_release = [string]$P['ro.build.version.release']; sdk = $sdk; sdk_text = $sdkText; sdk_numeric = ($sdkNum -and $sdk -ge 31); target_max = 36
    security_patch = [string]$P['ro.build.version.security_patch']; build_fingerprint = [string]$P['ro.build.fingerprint']; build_id = [string]$P['ro.build.id']; build_display = [string]$P['ro.build.display.id']
    ro_product_cpu_abi = $abi; ro_product_cpu_abilist = $abilist; abilist_array = @($abilistArr); abilist64 = [string]$P['ro.product.cpu.abilist64']; uname_m = $unameVal
    qemu_and_board_props = $qemuValues; emulator_signals = @($emuSignals)
    selinux = $enforce.Text.Trim()
    webview = [ordered]@{ name = $wvName; version = $wvVersion; major = $wvMajor; raw_file = '06-dumpsys-webviewupdate.txt' }
    gpu = $gpu
    wm_size = ($wmSize.Text.Trim() -replace "`r?`n",' | '); wm_density = ($wmDensity.Text.Trim() -replace "`r?`n",' | ')
    clock_ticks_per_sec = $script:ClockTicks; clock_ticks_assumed = $script:ClockTicksAssumed
    page_size_bytes = $pageSizeText; page_size_max_prop = [string]$P['ro.product.cpu.pagesize.max']; page_size_recorded = ($page.ExitCode -eq 0 -and $pageSizeText -ne '')
    raw_files = [ordered]@{ getprop='02-getprop.txt'; surfaceflinger='07-dumpsys-SurfaceFlinger.txt'; meminfo='08-proc-meminfo.txt'; storage='08-df-data.txt'; battery='09-dumpsys-battery.txt'; device_date='10-device-date.txt'; pagesize='12-getconf-pagesize.txt' }
    note = 'eligible_for_collection only means the minimum physical-arm64/adb/API gate parsed. It is not an acceptance verdict, hardware GPU certification or performance result.'
  }
  Write-Host ("   serial={0} state={1} device={2} {3} API={4} abi={5} emuSignals={6}" -f $script:Serial,$stateVal,$env.manufacturer,$env.model,$sdkText,$abi,$emuSignals.Count)
  Write-Host ("   WebView={0} {1}; GPU={2}; eligible={3}" -f $wvName,$wvVersion,$gpuState,$eligible)
  return $env
}

function Get-PackageInfo {
  $pkgDump = Invoke-Shell @('dumpsys','package',$Package) -Name 'app/dumpsys-package.txt' -AllowFailure
  $pmPath = Invoke-Shell @('pm','path',$Package) -Name 'app/pm-path.txt' -AllowFailure
  $paths = @()
  foreach ($line in ($pmPath.Text -split "`r?`n")) { if ($line -match '^package:(.+)$') { $paths += $Matches[1].Trim() } }
  $installed = ($pmPath.ExitCode -eq 0 -and $paths.Count -gt 0 -and $pkgDump.Text -notmatch 'Unable to find package')
  $info = [ordered]@{
    package = $Package; installed_at_check = $installed; pm_paths = @($paths)
    version_name = ''; version_code = ''; primary_cpu_abi = ''; last_update_time = ''
    installed_base_sha256 = $null; sha256_command_exit = $null; artifact = $null
  }
  if ($installed) {
    $m = [regex]::Match($pkgDump.Text, '(?m)^\s*versionName=(.+)$'); if ($m.Success) { $info.version_name = $m.Groups[1].Value.Trim() }
    $m = [regex]::Match($pkgDump.Text, '(?m)^\s*versionCode=(\d+)'); if ($m.Success) { $info.version_code = $m.Groups[1].Value }
    $m = [regex]::Match($pkgDump.Text, '(?m)^\s*primaryCpuAbi=(.+)$'); if ($m.Success) { $info.primary_cpu_abi = $m.Groups[1].Value.Trim() }
    $m = [regex]::Match($pkgDump.Text, '(?m)^\s*lastUpdateTime=(.+)$'); if ($m.Success) { $info.last_update_time = $m.Groups[1].Value.Trim() }
    $base = $paths[0]
    $hashRaw = Invoke-Shell @('sha256sum',$base) -Name 'app/installed-base.sha256.txt' -AllowFailure
    $info.sha256_command_exit = $hashRaw.ExitCode
    $hm = [regex]::Match($hashRaw.Text, '(?m)^([0-9a-fA-F]{64})\s+')
    if ($hm.Success) { $info.installed_base_sha256 = $hm.Groups[1].Value.ToLowerInvariant() }
    if (-not [string]::IsNullOrEmpty($Apk)) {
      $want = (Get-FileHash -Algorithm SHA256 -LiteralPath $Apk).Hash.ToLowerInvariant()
      $info.artifact = [ordered]@{
        host_path = [IO.Path]::GetFullPath($Apk); bytes = ([IO.FileInfo]$Apk).Length; sha256 = $want
        installed_base_path = $base; installed_base_sha256 = $info.installed_base_sha256
        installed_sha256_matches_artifact = $(if ($null -eq $info.installed_base_sha256) { $null } else { $info.installed_base_sha256 -eq $want })
        note = 'Comparison is against the base APK only. Split APKs, if any, are listed in pm_paths and are not hashed here.'
      }
      if ($info.artifact.installed_sha256_matches_artifact -eq $false) {
        Add-Warning 'Installed base APK sha256 differs from -Apk. Evidence refers to the installed artifact at its measured hash, not the supplied file.'
        $script:IntegrityFailed = $true
      }
    }
  }
  $script:Artifact = $info
  return $info
}

function Invoke-LaunchSuite {
  Write-Host "== Launch suite: $ColdRuns cold + $WarmRuns warm; am start -W is a proxy, not product TTI =="
  for ($i = 1; $i -le $ColdRuns; $i++) {
    $label = ('cold-{0:D2}' -f $i)
    [void](Invoke-Shell @('am','force-stop',$Package) -Name "launch/$label-force-stop.txt")
    Start-Sleep -Milliseconds 1200
    [void](Invoke-Shell @('dumpsys','gfxinfo',$Package,'reset') -Name "launch/$label-gfxinfo-reset.txt" -AllowFailure)
    $sw = [Diagnostics.Stopwatch]::StartNew()
    $r = Invoke-Shell @('am','start','-W','-n',"$Package/$Activity") -Name "launch/$label-am-start.txt" -AllowFailure
    $sw.Stop()
    $mTotal = [regex]::Match($r.Text, '(?m)^\s*TotalTime:\s*(\d+)'); $mWait = [regex]::Match($r.Text, '(?m)^\s*WaitTime:\s*(\d+)')
    $ok = ($r.ExitCode -eq 0 -and $r.Text -match '(?m)^\s*Status:\s*ok\s*$')
    if (-not $mTotal.Success) { Add-Warning "am start -W on this device reported no TotalTime line (API 31 OnePlus ROM); WaitTime is used as the launch latency metric." }
    if (-not $ok) { $script:IntegrityFailed = $true }
    $rec = [ordered]@{
      label = $label; kind = 'cold'; started_at = Now-Iso; status_ok = $ok; raw_file = "launch/$label-am-start.txt"
      host_roundtrip_ms = $sw.ElapsedMilliseconds; total_time_ms = $(if ($mTotal.Success) { [int]$mTotal.Groups[1].Value } else { $null }); wait_time_ms = $(if ($mWait.Success) { [int]$mWait.Groups[1].Value } else { $null })
      metric_scope = 'am start -W activity launch proxy reported by Android; host_roundtrip includes adb overhead. Neither is WebUI interactive, first token, or first message latency.'
      screenshot = $null; gfxinfo = "launch/$label-gfxinfo.txt"
    }
    Start-Sleep -Seconds $SettleSeconds
    $rec.screenshot = Save-Screenshot -Name $label
    [void](Invoke-Shell @('dumpsys','gfxinfo',$Package) -Name "launch/$label-gfxinfo.txt" -AllowFailure)
    [void](Invoke-Shell @('dumpsys','activity','activities') -Name "launch/$label-activities.txt" -AllowFailure)
    [void]$script:LaunchRecords.Add($rec)
    Write-Host ("   {0}: Status ok={1}, TotalTime={2} ms, host roundtrip={3} ms" -f $label,$ok,$rec.total_time_ms,$rec.host_roundtrip_ms)
    Start-Sleep -Milliseconds 800
  }
  for ($i = 1; $i -le $WarmRuns; $i++) {
    $label = ('warm-{0:D2}' -f $i)
    [void](Invoke-Shell @('dumpsys','gfxinfo',$Package,'reset') -Name "launch/$label-gfxinfo-reset.txt" -AllowFailure)
    $sw = [Diagnostics.Stopwatch]::StartNew()
    $r = Invoke-Shell @('am','start','-W','-n',"$Package/$Activity") -Name "launch/$label-am-start.txt" -AllowFailure
    $sw.Stop()
    $mTotal = [regex]::Match($r.Text, '(?m)^\s*TotalTime:\s*(\d+)'); $mWait = [regex]::Match($r.Text, '(?m)^\s*WaitTime:\s*(\d+)')
    $ok = ($r.ExitCode -eq 0 -and $r.Text -match '(?m)^\s*Status:\s*ok\s*$')
    if (-not $mTotal.Success) { Add-Warning "am start -W on this device reported no TotalTime line (API 31 OnePlus ROM); WaitTime is used as the launch latency metric." }
    if (-not $ok) { $script:IntegrityFailed = $true }
    $rec = [ordered]@{
      label = $label; kind = 'warm'; started_at = Now-Iso; status_ok = $ok; raw_file = "launch/$label-am-start.txt"
      host_roundtrip_ms = $sw.ElapsedMilliseconds; total_time_ms = $(if ($mTotal.Success) { [int]$mTotal.Groups[1].Value } else { $null }); wait_time_ms = $(if ($mWait.Success) { [int]$mWait.Groups[1].Value } else { $null })
      metric_scope = 'Warm am start -W proxy only; not cold start and not interactive latency.'
      screenshot = $null; gfxinfo = "launch/$label-gfxinfo.txt"
    }
    Start-Sleep -Seconds $SettleSeconds
    $rec.screenshot = Save-Screenshot -Name $label
    [void](Invoke-Shell @('dumpsys','gfxinfo',$Package) -Name "launch/$label-gfxinfo.txt" -AllowFailure)
    [void]$script:LaunchRecords.Add($rec)
    Write-Host ("   {0}: Status ok={1}, TotalTime={2} ms, host roundtrip={3} ms" -f $label,$ok,$rec.total_time_ms,$rec.host_roundtrip_ms)
  }
}

function Invoke-MemorySuite {
  Write-Host ("== Memory suite: engine tree '{0}', idle={1} min, CPU interval={2}s ==" -f $EngineProcess,$IdleMinutes,$CpuSampleSeconds)
  [void](Invoke-Shell @('am','force-stop',$Package) -Name 'memory/force-stop.txt')
  Start-Sleep -Milliseconds 1200
  $sw = [Diagnostics.Stopwatch]::StartNew()
  $start = Invoke-Shell @('am','start','-W','-n',"$Package/$Activity") -Name 'memory/am-start.txt' -AllowFailure
  $sw.Stop()
  $ok = ($start.ExitCode -eq 0 -and $start.Text -match '(?m)^\s*Status:\s*ok\s*$')
  if (-not $ok) { $script:IntegrityFailed = $true }
  $script:MemoryStart = [ordered]@{ started_at = Now-Iso; status_ok = $ok; host_roundtrip_ms = $sw.ElapsedMilliseconds; raw_file = 'memory/am-start.txt' }
  $cold = Take-MemorySample -Phase 'cold-am-return' -CpuSeconds $CpuSampleSeconds
  Write-Host ("   memory-{0:D2} cold-am-return: alive={1}, RSS={2} MB, sum VmHWM={3} MB" -f $cold.index,$cold.engine_alive,$cold.rss_mb,$cold.vmhwm_sum_mb)
  Start-Sleep -Seconds $SettleSeconds
  $settled = Take-MemorySample -Phase ("settled-plus-{0}s" -f $SettleSeconds) -CpuSeconds $CpuSampleSeconds
  Write-Host ("   memory-{0:D2} settled: alive={1}, RSS={2} MB, sum VmHWM={3} MB" -f $settled.index,$settled.engine_alive,$settled.rss_mb,$settled.vmhwm_sum_mb)
  if ($IdleMinutes -gt 0) {
    $target = [double]$IdleMinutes * 60.0
    $idleSw = [Diagnostics.Stopwatch]::StartNew()
    while ($idleSw.Elapsed.TotalSeconds -lt $target) {
      $remainMs = [int][Math]::Ceiling(($target - $idleSw.Elapsed.TotalSeconds) * 1000.0)
      if ($remainMs -gt 0) { Start-Sleep -Milliseconds ([Math]::Min($remainMs, 30000)) }
    }
    $idleSw.Stop()
    $label = $IdleMinutes.ToString('0.###',[Globalization.CultureInfo]::InvariantCulture)
    $idle = Take-MemorySample -Phase ("idle-{0}min" -f $label) -CpuSeconds $CpuSampleSeconds
    $idle.idle_wait_actual_seconds = [Math]::Round($idleSw.Elapsed.TotalSeconds, 3)
    Write-Host ("   memory-{0:D2} idle-{1}min: alive={2}, RSS={3} MB, sum VmHWM={4} MB (actual wait {5}s)" -f $idle.index,$label,$idle.engine_alive,$idle.rss_mb,$idle.vmhwm_sum_mb,$idle.idle_wait_actual_seconds)
  } else {
    Add-Warning 'IdleMinutes=0: no idle snapshot was taken; this run does not evidence the 10-minute idle criterion.'
  }
}

function Invoke-BackgroundSuite {
  param([double[]]$Checkpoints)
  Write-Host ("== Background suite: scenario={0}, checkpoints={1} min ==" -f $BackgroundScenario,($Checkpoints -join ', '))
  $sorted = @($Checkpoints | Sort-Object -Unique)
  foreach ($m in $sorted) { if ($m -le 0) { throw 'Checkpoints must be positive minutes.' } }
  $baseline = Take-MemorySample -Phase 'background-baseline' -CpuSeconds $CpuSampleSeconds
  if (-not $baseline.engine_alive) {
    $script:IntegrityFailed = $true
    Add-Warning "Engine process '$EngineProcess' is not running before background setup. Start the app or use -Mode All; background survival was not measured."
    return
  }
  $baselineRoots = @($baseline.root_pids | Sort-Object)
  [void](Invoke-Shell @('input','keyevent','KEYCODE_HOME') -Name 'background/send-home.txt')
  if ($BackgroundScenario -eq 'sleep') {
    Start-Sleep -Milliseconds 500
    [void](Invoke-Shell @('input','keyevent','KEYCODE_SLEEP') -Name 'background/send-sleep.txt')
  }
  $bgSw = [Diagnostics.Stopwatch]::StartNew()
  $records = New-Object System.Collections.ArrayList
  foreach ($m in $sorted) {
    $target = [double]$m * 60.0
    while ($bgSw.Elapsed.TotalSeconds -lt $target) {
      $remainMs = [int][Math]::Ceiling(($target - $bgSw.Elapsed.TotalSeconds) * 1000.0)
      if ($remainMs -gt 0) { Start-Sleep -Milliseconds ([Math]::Min($remainMs, 30000)) }
    }
    $elapsed = $bgSw.Elapsed.TotalSeconds
    $label = $m.ToString('0.###',[Globalization.CultureInfo]::InvariantCulture)
    $phase = "background-${label}min"
    [void](Invoke-Shell @('dumpsys','deviceidle','whitelist') -Name "background/checkpoint-${label}min-whitelist.txt" -AllowFailure)
    [void](Invoke-Shell @('dumpsys','deviceidle') -Name "background/checkpoint-${label}min-deviceidle.txt" -AllowFailure)
    [void](Invoke-Shell @('dumpsys','activity','processes') -Name "background/checkpoint-${label}min-activities.txt" -AllowFailure)
    $mem = Take-MemorySample -Phase $phase -CpuSeconds $CpuSampleSeconds
    $currentRoots = @($mem.root_pids | Sort-Object)
    $same = (($baselineRoots -join ',') -eq ($currentRoots -join ','))
    $rec = [ordered]@{
      checkpoint_minutes = $m; target_seconds = $target; actual_elapsed_seconds_at_start_of_sample = [Math]::Round($elapsed, 3)
      sampled_at = $mem.taken_at; memory_sample_index = $mem.index; scenario = $BackgroundScenario
      baseline_root_pids = @($baselineRoots); current_root_pids = @($currentRoots)
      engine_alive = $mem.engine_alive; same_root_pid_set = $same
      survived_without_root_pid_change = ($mem.engine_alive -and $same)
      rss_mb = $mem.rss_mb; vmhwm_sum_mb = $mem.vmhwm_sum_mb; pss_sum_dumpsys_kb = $mem.pss_sum_dumpsys_kb
      note = 'Raw survival signal only. same_root_pid_set compares the :engine pidof set; a restarted engine with a new pid is not counted as uninterrupted survival.'
    }
    [void]$records.Add($rec)
    Write-Host ("   {0} min (actual {1}s): engine_alive={2}, same_root_pid_set={3}, RSS={4} MB" -f $m,[Math]::Round($elapsed,2),$mem.engine_alive,$same,$mem.rss_mb)
  }
  $bgSw.Stop()
  $wake = $null
  if ($BackgroundScenario -eq 'sleep') {
    $wake = Invoke-Shell @('input','keyevent','KEYCODE_WAKEUP') -Name 'background/send-wakeup.txt' -AllowFailure
  }
  $script:Background = [ordered]@{
    scenario = $BackgroundScenario; sent_home_at = (Now-Iso); baseline_taken_before_home = $true
    baseline_root_pids = @($baselineRoots); checkpoints = @($records)
    wakeup_exit = $(if ($null -ne $wake) { $wake.ExitCode } else { $null }); wakeup_note = $(if ($BackgroundScenario -eq 'sleep') { 'KEYCODE_WAKEUP was sent; the device may still be on a lock screen and was not unlocked by this script.' } else { '' })
    qualification_note = 'Screen-on HOME is a weaker scenario than screen-off. This collector does not apply OEM power whitelist, does not adjudicate formal keepalive acceptance, and does not substitute for documented OEM whitelist steps.'
  }
}

function Write-FinalEvidence {
  $finished = [DateTimeOffset]::Now
  $script:CommandLog | ForEach-Object { } | Out-Null
  $logText = ($script:CommandLog -join "`n") + "`n"
  [IO.File]::WriteAllText((Join-Path $script:RunDir 'commands.log'), $logText, $script:Utf8)
  $status = [ordered]@{
    schema = 'dsh.device-bench.status/v1'; mode = $Mode; exit_code = $script:ExitCode
    started_at = $script:StartedAt.ToString('o'); finished_at = $finished.ToString('o'); duration_seconds = [Math]::Round(($finished - $script:StartedAt).TotalSeconds,3)
    serial = $script:Serial; adb = $AdbPath; output_dir = $script:RunDir; error = $script:RuntimeError; integrity_failed = $script:IntegrityFailed; warnings = @($script:Warnings)
  }
  Write-JsonFile 'run-status.json' $status
  $summary = [ordered]@{
    schema = 'dsh.device-bench.summary/v1'; status = $status
    parameters = [ordered]@{ mode = $Mode; serial = $script:Serial; package = $Package; activity = $Activity; engine_process = $EngineProcess; install_apk = [bool]$InstallApk; cold_runs = $ColdRuns; warm_runs = $WarmRuns; settle_seconds = $SettleSeconds; idle_minutes = $IdleMinutes; cpu_sample_seconds = $CpuSampleSeconds; check_minutes = $(if ($null -ne $script:CheckList) { @($script:CheckList) } else { $null }); background_scenario = $BackgroundScenario }
    environment = $script:Environment; artifact = $script:Artifact
    memory_start = $(if ($null -ne $script:MemoryStart) { $script:MemoryStart } else { $null })
    launch = @($script:LaunchRecords); memory_samples = @($script:MemorySamples); background = $script:Background
    metric_boundaries = @(
      'am start -W TotalTime/WaitTime describe activity launch only and are not WebUI interactive or first-message latency.',
      'Memory figures cover only the configured engine process and its descendants in ps. UI/WebView renderer processes are not included unless they are descendants of that root.',
      'Summed VmHWM is an additive per-process peak bound. PSS is parsed from raw dumpsys meminfo and is only reported when every tree process supplied a value.',
      'CPU is a short /proc/PID/stat delta for surviving tree PIDs; exited children are excluded. It is not a full-device or startup-ramp profile.',
      'No network shaping, install-from-store, OEM whitelist change, thermal chamber or user-interaction automation is performed by this collector.'
    )
  }
  Write-JsonFile 'summary.json' $summary
  $files = Get-ChildItem -LiteralPath $script:RunDir -Recurse -File | Where-Object { $_.Name -ne 'manifest.sha256' } | Sort-Object FullName
  $lines = @()
  foreach ($f in $files) {
    $rel = $f.FullName.Substring($script:RunDir.Length + 1).Replace('\','/')
    $hash = (Get-FileHash -Algorithm SHA256 -LiteralPath $f.FullName).Hash.ToLowerInvariant()
    $lines += "$hash  $rel"
  }
  [IO.File]::WriteAllText((Join-Path $script:RunDir 'manifest.sha256'), (($lines -join "`n") + "`n"), $script:Utf8)
  $script:Finalized = $true
}

$script:Finalized = $false
$script:MemoryStart = $null
try {
  $envObj = Invoke-Preflight
  $script:Environment = $envObj
  if (-not $script:Eligible) {
    if ($Mode -eq 'Preflight') {
      Write-Host 'REJECTED for collection. Raw evidence retained; this device cannot qualify as a physical arm64 acceptance sample.'
      $script:ExitCode = 3
    } else {
      Add-Warning "Mode $Mode was not run because preflight rejected the device."
      $script:ExitCode = 3
    }
  } else {
    if ($Mode -ne 'Preflight') {
      if ($InstallApk) {
        if (-not (Test-Path -LiteralPath $Apk -PathType Leaf)) { throw "APK not found: $Apk" }
        Write-Host '== Installing supplied APK with adb install -r =='
        $inst = Invoke-Raw -Arguments @('install','-r',$Apk) -Name 'app/adb-install.txt' -AllowFailure
        if ($inst.ExitCode -ne 0 -or $inst.Text -notmatch '(?m)^Success\s*$') { $script:IntegrityFailed = $true; throw 'adb install -r did not report Success.' }
      }
      $info = Get-PackageInfo
      if (-not $info.installed_at_check) { throw "Package '$Package' is not installed on the device." }
      Write-Host ("   package={0} versionName={1} versionCode={2} installedBaseSha256={3}" -f $Package,$info.version_name,$info.version_code,$info.installed_base_sha256)
      if ($Mode -in @('Launch','All')) { Invoke-LaunchSuite }
      if ($Mode -in @('Memory','All')) { Invoke-MemorySuite }
      if ($Mode -in @('Background','Soak','All')) {
        $checks = $script:CheckList
        if ($null -eq $checks) { if ($Mode -eq 'Soak') { $checks = @(5,15,360) } else { $checks = @(5,15) } }
        Invoke-BackgroundSuite -Checkpoints $checks
      }
    }
    if ($script:IntegrityFailed) { $script:ExitCode = 4 }
  }
} catch {
  $script:RuntimeError = $_.Exception.Message
  if ($script:Finalized -eq $false -and ($script:ExitCode -eq 0 -or $script:ExitCode -eq 4)) { $script:ExitCode = 1 }
  Write-Host ("ERROR: " + $script:RuntimeError)
} finally {
  try { Write-FinalEvidence } catch { Write-Host ("ERROR writing evidence manifest: " + $_.Exception.Message); if ($script:ExitCode -eq 0) { $script:ExitCode = 1 } }
}
Write-Host ("Evidence directory: " + $script:RunDir)
Write-Host ("Exit code: " + $script:ExitCode)
exit $script:ExitCode
