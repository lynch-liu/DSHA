# cross-check-run.ps1 - tenth vector machine proof: cross-piece run consistency + t36 STALE-ROW + t37 STALE-HEAD
# Read-only, zero writes, no parameters required (run: powershell -NoProfile -ExecutionPolicy Bypass -File cross-check-run.ps1)
# t35: asserts the BOARD-CHECK run-registry latest row equals the AUDIT-refs report header,
# item by item (files / refs / hex / PASS / FAIL / nonRepo / negative).
# t36 fix (captain-found staleness): the "latest row" selector was unanchored - a round
# that forgets to add a registry row silently compares against the PREVIOUS round.
# Now additionally asserts the latest row's tool-version marker == the report header's
# tool marker; mismatch = STALE-ROW (a second, distinct failure mode from mismatch).
# t37: STALE-HEAD - the latest row's audited-HEAD column must equal the report
# header's audited HEAD (the audited HEAD is a PRE-CHORE snapshot by definition,
# so the live git HEAD is printed for context but NOT compared - comparing to the
# live tree would fire on every chore commit).
# ASCII-only source (PS 5.1 parses BOM-less UTF-8 as ANSI); written via write, never
# through a double-quoted string (t32/t37 writing discipline).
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
  if ($l -match '^\|\s*\*\*[0-9a-f]{7,40}') { $latest = $l }
}
if (-not $latest) { Write-Error 'no t-row found in BOARD-CHECK run registry'; exit 2 }

# t38 fix (selector robustness): the previous selector (^\|\s*\*\*hex) silently
# FELL BACK to the previous row when the latest row was malformed (a swapped
# row stops matching the hex pattern) - the t36 "latest selector" hazard again.
# Selector now accepts any bold-first-cell data row or the legacy placeholder,
# so a malformed latest row is VALIDATED, never skipped. $cols is computed AFTER
# the final selector (computing it earlier validated the STALE row - caught by
# TEST1: a swapped row printed as latest while the checks ran on the previous row).
# Codepoint escapes keep this script ASCII-only (PS 5.1 parses BOM-less UTF-8
# as ANSI; a Chinese literal broke the regex quote earlier).
$latest = $null
foreach ($l in $boardLines) {
  if ($l -match '^\|\s*(\*\*|[\u672A\u767B\u8BB0])') { $latest = $l }
}
if (-not $latest) { Write-Error 'no data row found in BOARD-CHECK run registry'; exit 2 }
$cols = ($latest.Trim().Trim('|') -split '\|' | ForEach-Object { $_.Trim() })

# t38: column-order assertion (fourth failure mode). The registry table's column
# semantics are machine-checked now: column count must equal the header's, column 1
# must be a 7-40 hex hash or the legacy placeholder, column 2 must be a run label
# (tN ...), never a mode string. Without this, a swapped-cell row silently
# miscompares (t37 shipped one such row).
$headerColCount = 0
# anchor on the registry SEPARATOR row (all dashes), not on any line containing
# the word HEAD - the section-5 table rows also contain HEAD and would give 6
$separatorColCount = 0
foreach ($sl in $boardLines) {
  if ($sl -match '^\|(-{2,}\|)+$') { $separatorColCount = ($sl.Trim().Trim('|') -split '\|').Count }
}
$headerColCount = $separatorColCount
$c0 = ($cols[0] -replace '\*','')
$c1 = ($cols[1] -replace '\*','')
if ($headerColCount -eq 0 -or $cols.Count -ne $headerColCount) {
  Write-Host 'MALFORMED-ROW'
  Write-Host "registry latest row column count: $($cols.Count) ; header column count: $headerColCount"
  Write-Host '  (column count mismatch - the row was written with a different layout; see AUDIT-refs README section 8, t38)'
  exit 1
}
if ($c0 -notmatch '^[0-9a-f]{7,40}$' -and $c0 -notmatch '[\u672A\u767B\u8BB0]') {
  Write-Host 'MALFORMED-ROW'
  Write-Host "registry latest row column 1 is neither a hash nor the legacy placeholder: '$c0'"
  Write-Host '  (the HEAD cell holds something else - a run label leaked in? - see AUDIT-refs README section 8, t38)'
  exit 1
}
if ($c1 -notmatch '^t\d+') {
  Write-Host 'MALFORMED-ROW'
  Write-Host "registry latest row column 2 is not a run label (a mode string leaked into the HEAD cell?): '$c1'"
  Write-Host '  (column 2 must start with tN; see AUDIT-refs README section 8, t38)'
  exit 1
}

$auditText = [System.IO.File]::ReadAllText($auditReadme)
$toolMarker = ''
if ($auditText -match 'Tool version: `t(\d+)`') { $toolMarker = 't' + $Matches[1] }
if (-not $toolMarker) { Write-Error 'no tool version marker in AUDIT-refs report header'; exit 2 }
$rowVersion = $cols[$cols.Count - 1]
if ($rowVersion -match '(t\d+)') { $rowVersion = $Matches[1] }
if ($rowVersion -notmatch '^t\d+') { Write-Error "registry row version column is not a tool marker: '$rowVersion'"; exit 2 }

# t36: version anchoring first - a stale row is a different failure from a mismatch
if ($rowVersion -ne $toolMarker) {
  Write-Host 'STALE-ROW'
  Write-Host "registry latest row tool version: $rowVersion ; current tool marker: $toolMarker"
  Write-Host '  (the registry row lags the tool; add a new row on every regenerate - see AUDIT-refs README section 8, t36)'
  exit 1
}

# t37: HEAD anchoring - three-way equality (registry row / report header / live tree)
$rowHead = ''
if ($cols[0] -match '([0-9a-f]{7,40})') { $rowHead = $Matches[1] }
$reportHead = ''
if ($auditText -match '> Audited HEAD: `([0-9a-f]+)`') { $reportHead = $Matches[1] }
$gitHead = ''
try { $gitHead = (git -C $repoRoot rev-parse HEAD 2>&1 | Select-Object -First 1).ToString().Trim() } catch {}
if (-not $reportHead) { Write-Error 'no audited HEAD marker in report header'; exit 2 }
$rowHeadS = $rowHead.Substring(0, [Math]::Min(7, $rowHead.Length))
$reportHeadS = $reportHead.Substring(0, [Math]::Min(7, $reportHead.Length))
$gitHeadS = $gitHead.Substring(0, [Math]::Min(7, $gitHead.Length))
if ($rowHead -notmatch '^[0-9a-f]{7,40}$') {
  Write-Host 'STALE-HEAD'
  Write-Host "registry latest row audited HEAD: $rowHead (pre-t37 row, no HEAD registered); report header: $reportHead ; live git HEAD: $gitHead"
  Write-Host '  (historical rows predate the t37 column; a NEW row must carry the audited HEAD - see AUDIT-refs README section 8, t37)'
  exit 1
}
if ($rowHeadS -ne $reportHeadS) {
  Write-Host 'STALE-HEAD'
  Write-Host "registry latest row audited HEAD: $rowHeadS ; report header: $reportHeadS ; live git HEAD (context only): $gitHeadS"
  Write-Host '  (the registry row HEAD lags the report; regenerate + add a row - see AUDIT-refs README section 8, t37)'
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
Write-Host "  audited HEAD: row=$rowHead report=$reportHead git=$gitHead (anchored)"
Write-Host "  tool version: row=$rowVersion marker=$toolMarker (anchored)"
exit 0
