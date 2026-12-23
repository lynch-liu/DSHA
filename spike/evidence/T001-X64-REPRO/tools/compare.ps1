# t39 / T001-X64-REPRO - bit-level reconcile: pre-run inventory vs freshly staged tree.
# ASCII-only on purpose: Windows PowerShell 5.1 decodes BOM-less UTF-8 .ps1 as ANSI and
# multi-byte CJK comments can swallow the following quote and break parsing.
# Two trees are compared by relative path, byte length and sha256; mtime is reported but
# is NOT part of the equality verdict (a rebuild always re-stamps mtime).
# Run: powershell -NoProfile -ExecutionPolicy Bypass -File tools\compare.ps1
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$invFile = Join-Path (Split-Path -Parent $here) '00-pre-x86_64.txt'
$newRoot = 'C:\LOCAL\DSHA\repo\out\T001-X64-REPRO\prebuilts\x86_64'
$out = Join-Path (Split-Path -Parent $here) '30-reconcile.txt'

function Read-Inv($p) {
  $d = @{}
  foreach ($line in Get-Content -LiteralPath $p) {
    if ($line -like '#*' -or -not $line.Contains('|')) { continue }
    $c = $line.Split('|')
    if ($c.Count -lt 3) { continue }
    if ($c[0].StartsWith('!')) { continue }
    $d[$c[0].ToLowerInvariant()] = [pscustomobject]@{ bytes = [int64]$c[1]; sha = $c[2]; mtime = $c[3] }
  }
  return $d
}

$old = Read-Inv $invFile
$new = @{}
if (Test-Path -LiteralPath $newRoot) {
  $rootFull = (Resolve-Path -LiteralPath $newRoot).Path.TrimEnd('\') + '\'
  foreach ($f in Get-ChildItem -Recurse -File -LiteralPath $newRoot) {
    $rel = $f.FullName.Substring($rootFull.Length).Replace('\', '/')
    $h = (Get-FileHash -LiteralPath $f.FullName -Algorithm SHA256).Hash.ToLower()
    $new[$rel.ToLowerInvariant()] = [pscustomobject]@{ bytes = $f.Length; sha = $h; mtime = $f.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss'); rel = $rel }
  }
}

$L = @()
$L += '# t39 reconcile: engine/prebuilts/x86_64 (pre-run inventory 00-pre-x86_64.txt)'
$L += '#                  vs  out/T001-X64-REPRO/prebuilts/x86_64 (fresh clean rebuild)'
$L += ('# generated=' + (Get-Date).ToString('yyyy-MM-dd HH:mm:ss'))
$L += ('# baseline_inventory_files=' + $old.Count + '  rebuild_files=' + $new.Count)
$L += ('# baseline_tree=' + (Resolve-Path -LiteralPath 'C:\LOCAL\DSHA\repo\engine\prebuilts\x86_64').Path)
$L += ('# rebuild_tree=' + $newRoot)
$L += ''
$L += 'STATUS  RELPATH  BASE_BYTES  NEW_BYTES  BYTE_DELTA  BASE_SHA256  NEW_SHA256  BASE_MTIME  NEW_MTIME'
$L += '------  -------  ----------  ---------  ----------  -----------  ----------  ----------  ---------'

$same = 0; $diff = 0; $onlyNew = 0; $missing = 0; $byteDeltaTotal = [int64]0
foreach ($k in ($old.Keys | Sort-Object)) {
  if (-not $new.ContainsKey($k)) {
    $missing += 1
    $L += ('MISSING  ' + $k + '  ' + $old[$k].bytes + '  -  -  ' + $old[$k].sha + '  -  ' + $old[$k].mtime + '  -')
    continue
  }
  $n = $new[$k]
  if ($n.sha -eq $old[$k].sha) {
    $same += 1
    $L += ('SAME     ' + $n.rel + '  ' + $old[$k].bytes + '  ' + $n.bytes + '  0  ' + $old[$k].sha + '  ' + $n.sha + '  ' + $old[$k].mtime + '  ' + $n.mtime)
  } else {
    $diff += 1
    $d = $n.bytes - $old[$k].bytes
    $byteDeltaTotal += [math]::Abs($d)
    $L += ('DIFF     ' + $n.rel + '  ' + $old[$k].bytes + '  ' + $n.bytes + '  ' + $d + '  ' + $old[$k].sha + '  ' + $n.sha + '  ' + $old[$k].mtime + '  ' + $n.mtime)
  }
}
foreach ($k in ($new.Keys | Sort-Object)) {
  if (-not $old.ContainsKey($k)) {
    $onlyNew += 1
    $L += ('ONLYNEW  ' + $new[$k].rel + '  -  ' + $new[$k].bytes + '  -  -  ' + $new[$k].sha + '  -  ' + $new[$k].mtime)
  }
}
$L += ''
$L += ('# verdict_files_identical=' + $same + ' files_differ=' + $diff + ' files_missing_in_rebuild=' + $missing + ' files_only_in_rebuild=' + $onlyNew)
$L += ('# total_abs_byte_delta=' + $byteDeltaTotal)
if ($diff -eq 0 -and $missing -eq 0 -and $onlyNew -eq 0) { $L += '# VERDICT: reproducible = bit-for-bit identical (rebuild tree == baseline tree)' }
else { $L += '# VERDICT: NOT bit-for-bit identical - see DIFF/MISSING/ONLYNEW rows above' }
Set-Content -LiteralPath $out -Value $L -Encoding ASCII
Write-Output ('wrote ' + $out + ' lines=' + $L.Count)
$L | Select-Object -Last 6
