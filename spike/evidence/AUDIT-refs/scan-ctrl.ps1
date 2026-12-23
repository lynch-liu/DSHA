$ErrorActionPreference = 'Stop'

# scan-ctrl.ps1 - read-only control-character / U+FFFD scanner for committed evidence.
# No arguments, no interaction, writes nothing: unlike audit.ps1 / check-cites.ps1 it never
# rewrites a tracked report, so it is safe inside verify gates (t32 acceptance 3).
# Scans *.md and *.ps1 under spike/evidence/{BOARD-CHECK,AUDIT-refs,DEVICE-CHECKLIST}/,
# prints one "relative-path=count" line per file, ends with TOTAL=<n>; TOTAL>0 exits 1.
# Written via apply_patch, never through a double-quoted PowerShell string: backtick escapes
# would silently eat the first char of inline-code spans (the t32 seventh vector).
$root = Split-Path -Parent $PSScriptRoot   # spike/evidence
$pattern = '[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F\uFFFD]'
$total = 0
foreach ($dir in @('BOARD-CHECK', 'AUDIT-refs', 'DEVICE-CHECKLIST')) {
  $dirPath = Join-Path $root $dir
  if (-not (Test-Path -LiteralPath $dirPath)) { continue }
  $files = Get-ChildItem -LiteralPath $dirPath -File |
    Where-Object { $_.Extension -eq '.md' -or $_.Extension -eq '.ps1' } |
    Sort-Object Name
  foreach ($file in $files) {
    $count = ([regex]::Matches([System.IO.File]::ReadAllText($file.FullName), $pattern)).Count
    $total += $count
    Write-Output ("{0}/{1}={2}" -f $dir, $file.Name, $count)
  }
}
Write-Output ("TOTAL={0}" -f $total)
if ($total -gt 0) { exit 1 } else { exit 0 }
