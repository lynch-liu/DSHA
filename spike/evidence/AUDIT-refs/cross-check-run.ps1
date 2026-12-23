# cross-check-run.ps1 - ninth vector machine proof: cross-piece run consistency + t36 STALE-ROW
# Read-only, zero writes, no parameters required (run: powershell -NoProfile -ExecutionPolicy Bypass -File cross-check-run.ps1)
# t35: asserts the BOARD-CHECK run-registry latest row equals the AUDIT-refs report header,
# item by item (files / refs / hex / PASS / FAIL / nonRepo / negative).
# t36 fix (captain-found staleness): the "latest row" selector was unanchored - a round
# that forgets to add a registry row silently compares against the PREVIOUS round.
# Now additionally asserts the latest row's tool-version marker == the report header's
# tool marker; mismatch = STALE-ROW (a second, distinct failure mode from mismatch).
# -SelfTest: flips one in-memory number => mismatch/exit 1; restore => OK.
# ASCII-only file: PowerShell 5.1 parses BOM-less UTF-8 as ANSI; CJK in source breaks parsing.
param([switch]$SelfTest)
$ErrorActionPreference = 'Stop'
$repoRoot = [System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..\..'))
$boardReadme = Join-Path $repoRoot 'spike\evidence\BOARD-CHECK\README.md'
$auditReadme = Join-Path $PSScriptRoot 'README.md'
if (-not (Test-Path $boardReadme)) { Write-Error "missing $boardReadme"; exit 2 }
if (-not (Test-Path $auditReadme)) { Write-Error "missing $auditReadme"; exit 2 }

$boardLines = [System.IO.File]::ReadAllLines($boardReadme)
$latest = $null
foreach ($l in $boardLines) {
  if ($l -match '^\|\s*\*\*t\d+') { $latest = $l }
}
if (-not $latest) { Write-Error 'no t-row found in BOARD-CHECK run registry'; exit 2 }
$cols = ($latest.Trim().Trim('|') -split '\|' | ForEach-Object { $_.Trim() })
# registry layout: HEAD | mode | files | refs | hex | PASS | FAIL | nonRepo | negative | lineClaims | ctrl | tool
if ($cols.Count -lt 12) { Write-Error "registry row has $($cols.Count) cells, expected 12"; exit 2 }

$auditText = [System.IO.File]::ReadAllText($auditReadme)
$toolMarker = ''
if ($auditText -match 'Tool version: `t(\d+)') { $toolMarker = 't' + $Matches[1] }
if (-not $toolMarker) { Write-Error 'no tool version marker in AUDIT-refs report header'; exit 2 }
# tool cell looks like "audit.ps1 t36 (dual-face ...)" - pull the t-marker out of it
$rowVersion = ''
if ($latest -match 'audit\.ps1 t(\d+)') { $rowVersion = 't' + $Matches[1] }
if (-not $rowVersion) { Write-Error "registry row version marker not found in tool cell"; exit 2 }

# t36: version anchoring first - a stale row is a different failure from a mismatch
if ($rowVersion -ne $toolMarker) {
  Write-Host 'STALE-ROW'
  Write-Host "registry latest row tool version: $rowVersion ; current tool marker: $toolMarker"
  Write-Host '  (the registry row lags the tool; add a new row on every regenerate - see AUDIT-refs README section 8, t36)'
  exit 1
}

$expect = [ordered]@{
  files    = [int]($cols[2] -replace '\*','')
  refs     = [int]($cols[3] -replace '\*','')
  hex      = [int]($cols[4] -replace '\*','')
  PASS     = [int]($cols[5] -replace '\*','')
  FAIL     = [int]($cols[6] -replace '\*','')
  nonRepo  = [int]($cols[7] -replace '\*','')
  negative = [int]($cols[8] -replace '\*','')
}
$boardHead = "BOARD-CHECK run-registry latest row: $latest"

if ($SelfTest) {
  Write-Host 'SelfTest: flipped hex in memory only'
  $expect['hex'] = $expect['hex'] + 1
}

$act = [ordered]@{}
if ($auditText -match 'Scanned files: (\d+) \(external') { $act['files'] = [int]$Matches[1] }
if ($auditText -match 'path refs: (\d+) \(external') { $act['refs'] = [int]$Matches[1] }
if ($auditText -match 'hex claims 7-40: (\d+) = PASS (\d+) / FAIL (\d+) \+ nonRepo (\d+) \+ negative (\d+)') {
  $act['hex'] = [int]$Matches[1]; $act['PASS'] = [int]$Matches[2]; $act['FAIL'] = [int]$Matches[3]
  $act['nonRepo'] = [int]$Matches[4]; $act['negative'] = [int]$Matches[5]
}

$mismatches = @()
foreach ($k in $expect.Keys) {
  if (-not $act.Contains($k)) { $mismatches += "missing key $k in report header"; continue }
  if ($act[$k] -ne $expect[$k]) { $mismatches += "mismatch  $k : board=$($expect[$k]) audit=$($act[$k])" }
}
if ($mismatches.Count -gt 0) {
  Write-Host 'CROSSCHECK=FAIL'
  Write-Host $boardHead
  $mismatches | ForEach-Object { Write-Host "  $_" }
  Write-Host '  (board side = BOARD-CHECK run-registry latest row; audit side = AUDIT-refs report header)'
  exit 1
}
Write-Host 'CROSSCHECK=OK'
Write-Host $boardHead
$expect.Keys | ForEach-Object { Write-Host "  $_ = $($expect[$_])" }
Write-Host "  tool version: row=$rowVersion marker=$toolMarker (anchored)"
exit 0
