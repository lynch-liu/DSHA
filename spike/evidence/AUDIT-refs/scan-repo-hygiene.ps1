# scan-repo-hygiene.ps1 - repo-wide tracked-byte-hygiene scanner (t33 acceptance 3b)
# Read-only: takes no arguments, writes nothing, touches no file.
# Scans TRACKED *.md / *.ps1 under spike/ and docs/ for C0 control chars,
# DEL and U+FFFD (t32 seventh vector, widened from the three audit dirs).
# Prints one "relative-path=count" line per file, ends with TOTAL=<n>;
# TOTAL>0 exits 1 so verify gates fail loudly. Scan set is pinned to
# `git ls-files` (t33: untracked in-flight files must not pollute counts).
# Run from repo/:  powershell -NoProfile -ExecutionPolicy Bypass -File spike/evidence/AUDIT-refs/scan-repo-hygiene.ps1
# ASCII-only source (PS 5.1 reads BOM-less UTF-8 as ANSI); written via
# apply_patch, never through a double-quoted string (t32 writing discipline).

$ErrorActionPreference = 'Stop'
$ROOT = Split-Path (Split-Path (Split-Path $PSScriptRoot -Parent) -Parent) -Parent  # repo/

$pattern = '[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F\uFFFD]'

$tracked = New-Object System.Collections.Generic.HashSet[string]
foreach ($t in (git -C $ROOT ls-files)) { [void]$tracked.Add(($t.Trim() -replace '\\', '/')) }

$total = 0
$files = New-Object System.Collections.Generic.List[string]
foreach ($t in $tracked) {
  if ($t -match '^(spike/|docs/)' -and $t -match '\.(md|ps1)$') { $files.Add($t) }
}
$files.Sort()
foreach ($rel in $files) {
  $count = ([regex]::Matches([System.IO.File]::ReadAllText((Join-Path $ROOT ($rel -replace '/', '\'))), $pattern)).Count
  $total += $count
  Write-Output ("{0}={1}" -f $rel, $count)
}
Write-Output ("TOTAL={0}" -f $total)
if ($total -gt 0) { exit 1 } else { exit 0 }
