#Requires -Version 5.1
<#
  coordinator.ps1 - parallel build coordinator for build-libnode.sh step [9/10].
  Runs ninja-driver.ps1 workers over the sliced command files, then retry
  barrier passes: slices whose driver wrote .failed files get another pass
  (commands are dependency-ordered, so a later pass resolves generators
  that live in another slice). Exits nonzero if any slice still fails after
  MaxPasses passes or any worker job dies.
#>
param(
  [string]$Driver = 'C:\LOCAL\DSHA\repo\engine\tools\ninja-driver.ps1',
  [string]$SliceDir = 'C:\LOCAL\DSHA\.build\libnode-cmds2',
  [int]$Workers = 4,
  [int]$MaxPasses = 8
)
$ErrorActionPreference = 'Stop'
$BuildDir = 'C:\LOCAL\DSHA\.build\node-src'
$sliceFiles = @()
for ($w = 0; $w -lt $Workers; $w++) {
  $sliceFiles += (Join-Path $SliceDir "libnode-cmds-$w.txt")
}

for ($pass = 1; $pass -le $MaxPasses; $pass++) {
  Write-Host ("== pass {0}/{1} ==" -f $pass, $MaxPasses)
  $jobs = @()
  for ($w = 0; $w -lt $Workers; $w++) {
    $slice = $sliceFiles[$w]
    if (-not (Test-Path $slice)) { continue }
    $log = Join-Path $SliceDir "driver-w$w.log"
    # Start-Job binds -ArgumentList positionally: driver params are
    # (CmdFile, BuildDir, Log) in that order.
    $jobs += Start-Job -FilePath $Driver -ArgumentList @($slice, $BuildDir, $log) -Name "w$w"
  }
  $jobs | Wait-Job | Out-Null
  $dead = @()
  foreach ($j in $jobs) {
    if ($j.State -ne 'Completed') { $dead += $j.Name }
    $err = Receive-Job $j -Keep 2>$null
    if ($err) { Write-Host ("job {0} stderr: {1}" -f $j.Name, ($err -join ' | ')) }
  }
  $jobs | Remove-Job -Force

  foreach ($d in $dead) {
    $w = [int]($d -replace '\D')
    $f = Join-Path $SliceDir "driver-w$w.log.failed"
    Set-Content -Path $f -Value "worker job $d did not complete" -Encoding ASCII
  }

  $failed = @()
  for ($w = 0; $w -lt $Workers; $w++) {
    $f = Join-Path $SliceDir "driver-w$w.log.failed"
    if (Test-Path $f) {
      $lines = @(Get-Content $f)
      if ($lines.Count -gt 0) { $failed += $w }
    }
  }
  if ($failed.Count -eq 0) {
    Write-Host '== all slices clean =='
    exit 0
  }
  Write-Host ("== slices with failures: {0}; retrying failed lines only ==" -f ($failed -join ','))
  for ($w = 0; $w -lt $Workers; $w++) {
    $retry = Join-Path $SliceDir "libnode-cmds-$w.retry.txt"
    $orig = Join-Path $SliceDir "libnode-cmds-$w.txt"
    if (Test-Path $retry) { $orig = $retry }
    $sliceFiles[$w] = $orig
  }
}
Write-Host '== max passes reached with failures remaining =='
exit 1
