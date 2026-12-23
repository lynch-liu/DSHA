# t39 / T001-X64-REPRO - read-only inventory tool (writes only the -Out evidence file)
# Usage:
#   powershell -NoProfile -ExecutionPolicy Bypass -File tools\inventory.ps1 `
#     -Base <dir> -Label <label> -Out <txt> [-Append] [-Exclude <glob>,...]
# Emits one line per file: relpath|bytes|sha256-lowercase|LastWriteTime
# Exits 2 if -Base does not exist (never emits a silently-empty table).
# ASCII-only on purpose: Windows PowerShell 5.1 reads BOM-less UTF-8 as ANSI and
# a multi-byte char can swallow a following quote and break parsing.
param(
  [Parameter(Mandatory=$true)][string]$Base,
  [Parameter(Mandatory=$true)][string]$Label,
  [Parameter(Mandatory=$true)][string]$Out,
  [string[]]$Exclude = @(),
  [switch]$Append
)
$ErrorActionPreference = 'Stop'
if (-not (Test-Path -LiteralPath $Base)) { Write-Error "BASE NOT FOUND: $Base"; exit 2 }
$baseFull = (Resolve-Path -LiteralPath $Base).Path.TrimEnd('\')
$lines = @()
$lines += "# label=$Label"
$lines += "# base=$baseFull"
$lines += "# generated=" + (Get-Date).ToString('yyyy-MM-dd HH:mm:ss')
$total = 0; $count = 0
$files = Get-ChildItem -LiteralPath $baseFull -Recurse -File | Sort-Object FullName
foreach ($f in $files) {
  $rel = $f.FullName.Substring($baseFull.Length + 1).Replace('\','/')
  $skip = $false
  foreach ($e in $Exclude) { if ($rel -like $e) { $skip = $true; break } }
  if ($skip) { $lines += "! skipped $rel"; continue }
  $h = (Get-FileHash -LiteralPath $f.FullName -Algorithm SHA256).Hash.ToLower()
  $lines += ("{0}|{1}|{2}|{3}" -f $rel, $f.Length, $h, $f.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss'))
  $total += $f.Length; $count += 1
}
$lines += ("# files={0} bytes={1}" -f $count, $total)
if ($Append -and (Test-Path -LiteralPath $Out)) {
  Add-Content -LiteralPath $Out -Value $lines -Encoding ASCII
} else {
  Set-Content -LiteralPath $Out -Value $lines -Encoding ASCII
}
Write-Output ("INVENTORY {0}: files={1} bytes={2} -> {3}" -f $Label, $count, $total, $Out)
