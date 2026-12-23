# t39 / T001-X64-REPRO - whole-line clean rebuild runner (host side only, no adb)
# Deliberate deviations from the bare card command, both recorded in README.md:
#   1. LIBNODE_PREBUILTS -> repo/out/T001-X64-REPRO/prebuilts  (staging writes to a
#      gitignored scratch tree so engine/prebuilts/{x86_64,arm64-v8a} cannot be
#      overwritten; the reconcile compares scratch against the pre-run inventory).
#   2. --skip-hello on the scripted line, because build-libnode.sh hardcodes step
#      [4/4] EvidenceDir to spike/evidence/T001-X64/hello-addon (another card's
#      committed evidence). Step [4/4] is then run separately with the same
#      arguments pointed at this card's evidence dir.
# Run: powershell -NoProfile -ExecutionPolicy Bypass -File tools\run-repro.ps1
$ErrorActionPreference = 'Stop'
$Bash = 'C:\Program Files\Git\bin\bash.exe'
$Repo = 'C:\LOCAL\DSHA\repo'
$Scratch = Join-Path $Repo 'out\T001-X64-REPRO'
$Raw = Join-Path $Scratch 'build-raw.txt'
$Pre = Join-Path $Scratch 'prebuilts'
New-Item -ItemType Directory -Force -Path $Scratch | Out-Null
New-Item -ItemType Directory -Force -Path $Pre | Out-Null
Set-Location $Repo
$env:LIBNODE_PREBUILTS = $Pre
$started = Get-Date
$hdr = @(
  '# t39 whole-line clean rebuild - raw stdout+stderr',
  ('# started_local=' + $started.ToString('yyyy-MM-dd HH:mm:ss')),
  ('# bash=' + $Bash),
  ('# cwd=' + $Repo),
  '# command=bash engine/build-libnode.sh x86_64 --clean --skip-hello',
  ('# env LIBNODE_PREBUILTS=' + $Pre),
  '# env T001_WORK_DIR=(unset; script default C:/LOCAL/DSHA/.build-x86_64)',
  '# env T001_JOBS=(unset; script default 14)',
  '# ------------------------------------------------------------------------'
)
Set-Content -LiteralPath $Raw -Value $hdr -Encoding ASCII
$prevEAP = $ErrorActionPreference
& $Bash 'engine/build-libnode.sh' 'x86_64' '--clean' '--skip-hello' *>> $Raw
$rc = $LASTEXITCODE
$ErrorActionPreference = $prevEAP
$footer = @(
  '# ------------------------------------------------------------------------',
  ('# exit_code=' + $rc),
  ('# ended_local=' + (Get-Date).ToString('yyyy-MM-dd HH:mm:ss')),
  ('# wall_seconds=' + [int]((Get-Date) - $started).TotalSeconds)
)
Add-Content -LiteralPath $Raw -Value $footer -Encoding ASCII
Write-Output ('BUILD_DONE rc=' + $rc + ' raw=' + $Raw)
exit $rc
