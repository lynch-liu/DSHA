# t39 / T001-X64-REPRO - guard: the arm64-v8a tree (baseline 0cde2414 lineage) must not
# have been touched by this card. Compares engine/prebuilts/arm64-v8a against the
# pre-run inventory 00-pre-arm64-v8a.txt (name/bytes/sha256). mtime drift alone is
# reported as TOUCHED_MTIME, not as a content change.
# ASCII-only (PS 5.1 ANSI-decoding trap).
# Run: powershell -NoProfile -ExecutionPolicy Bypass -File tools\check-arm64.ps1
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$root = Split-Path -Parent $here
$invFile = Join-Path $root '00-pre-arm64-v8a.txt'
$tree = 'C:\LOCAL\DSHA\repo\engine\prebuilts\arm64-v8a'
$out = Join-Path $root '31-arm64-unchanged.txt'

$L = @()
$L += '# t39 arm64-v8a immutability guard (engine/prebuilts/arm64-v8a vs pre-run inventory)'
$L += ('# generated=' + (Get-Date).ToString('yyyy-MM-dd HH:mm:ss'))
$ok = 0; $bad = 0; $miss = 0; $extra = 0
$now = @{}
$rootFull = (Resolve-Path -LiteralPath $tree).Path.TrimEnd('\') + '\'
foreach ($f in Get-ChildItem -Recurse -File -LiteralPath $tree) {
  $rel = $f.FullName.Substring($rootFull.Length).Replace('\', '/').ToLowerInvariant()
  $now[$rel] = [pscustomobject]@{ bytes = $f.Length; sha = (Get-FileHash -LiteralPath $f.FullName -Algorithm SHA256).Hash.ToLower(); mtime = $f.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss'); rel = $rel }
}
foreach ($line in Get-Content -LiteralPath $invFile) {
  if ($line -like '#*' -or -not $line.Contains('|')) { continue }
  $c = $line.Split('|')
  if ($c.Count -lt 4) { continue }
  $k = $c[0].ToLowerInvariant()
  if (-not $now.ContainsKey($k)) { $miss += 1; $L += ('MISSING  ' + $k + '  pre_bytes=' + $c[1] + ' pre_sha=' + $c[2]); continue }
  $n = $now[$k]
  if ($n.sha -ne $c[2]) { $bad += 1; $L += ('SHA_CHANGE  ' + $n.rel + '  pre=' + $c[2] + '  now=' + $n.sha + '  bytes ' + $c[1] + '->' + $n.bytes) }
  elseif ($n.mtime -ne $c[3]) { $ok += 1; $L += ('TOUCHED_MTIME  ' + $n.rel + '  pre=' + $c[3] + '  now=' + $n.mtime) }
  else { $ok += 1 }
}
foreach ($k in $now.Keys) { if (-not ($k | Where-Object { $_ })) { } }
$preKeys = @()
foreach ($line in Get-Content -LiteralPath $invFile) { if ($line.Contains('|')) { $preKeys += ($line.Split('|')[0]).ToLowerInvariant() } }
foreach ($k in ($now.Keys | Sort-Object)) { if ($preKeys -notcontains $k) { $extra += 1; $L += ('NEW_FILE  ' + $now[$k].rel + '  bytes=' + $now[$k].bytes + '  mtime=' + $now[$k].mtime) } }
$L += ''
$L += ('# unchanged_or_identical=' + $ok + ' sha_changed=' + $bad + ' missing=' + $miss + ' new_files=' + $extra)
if ($bad -eq 0 -and $miss -eq 0 -and $extra -eq 0) { $L += '# VERDICT: PASS - arm64-v8a content bit-identical to the pre-run inventory (0cde2414 lineage intact)' }
else { $L += '# VERDICT: FAIL - arm64-v8a tree was modified by this run' }
Set-Content -LiteralPath $out -Value $L -Encoding ASCII
Write-Output ('wrote ' + $out)
$L | Select-Object -Last 4
