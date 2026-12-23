#Requires -Version 5.1
# check-cites.ps1 - DEVICE-CHECKLIST citation self-check (t28)
# Parses every citation in spike/evidence/DEVICE-CHECKLIST/README.md and verifies:
#   (a) target file exists   (b) line number within file   (c) line non-empty
#   (d) line contains an item keyword
# Chapter-level refs ("board section 3 S-1 row" style) go to UNVERIFIED - never PASS.
# ASCII-only source; run: pwsh -NoProfile -File check-cites.ps1

$ErrorActionPreference = 'Stop'
$SelfDir   = Split-Path -Parent $MyInvocation.MyCommand.Path
$Readme    = Join-Path $SelfDir 'README.md'
$RepoRoot  = (Resolve-Path (Join-Path $SelfDir '..\..\..')).Path
$Report    = Join-Path $SelfDir 'cite-report.md'

if (-not (Test-Path $Readme)) { throw "README not found: $Readme" }

# item number -> keywords that the cited source line must contain
$Keywords = @{
  1   = @('process.platform', 'process.arch')
  2   = @('dump-config', 'telemetry')
  3   = @('session-log-deepseek', 'llm-deepseek')
  4   = @('disabled', 'override')
  5   = @('cuaEnabled')
  6   = @('node-pty', 'IOSurface', 'bwrap')
  7   = @('directory-picker', 'canExecute')
  8   = @('ui-file-actions', 'download')
  9   = @('subprocess', 'exec')
  10  = @('sandbox', 'fail-closed')
  11  = @('dsh', 'profile', 'WebView')
  12  = @('tool-bash', 'schedule', 'document')
  13  = @('mcp-manager')
  14  = @('SELinux', 'symlink')
  15  = @('extractNativeLibs')
  16  = @('dsh.bundle.platforms', 'platforms')
  17  = @('migrateCuaBundle', 'normalizeShippedProfile')
  18  = @('meminfo', 'RSS')
  19  = @('RUNBOOK', 'vendor', 'permission')
  20  = @('node-pty', 'sharp', 'sqlite')
  21  = @('U-2', 'device')
  22  = @('DT_NEEDED', 'libnode')
}

function Resolve-File {
  param([string]$Name)
  $alias = @{ 'D-3-engine-delivery.md' = 'docs\decisions\D-3-engine-delivery.md'; 'U-3-decision' = 'T103-size-accounting\U-3-decision.md'; 'U-3-decision.md' = 'T103-size-accounting\U-3-decision.md' }
  if ($alias.ContainsKey($Name)) { $Name = $alias[$Name] }
  $cands = @(
    (Join-Path $RepoRoot $Name),
    (Join-Path (Join-Path $RepoRoot 'spike\evidence') (Join-Path $Name 'README.md')),
    (Join-Path (Join-Path $RepoRoot 'spike\evidence') $Name),
    (Join-Path (Join-Path $RepoRoot 'docs') $Name)
  )
  foreach ($p in $cands) { if (Test-Path $p -PathType Leaf) { return $p } }
  return $null
}

$lines   = [System.IO.File]::ReadAllLines($Readme)
$pass = New-Object System.Collections.Generic.List[object]
$fail = New-Object System.Collections.Generic.List[object]
$unv  = New-Object System.Collections.Generic.List[object]
$hashRows = New-Object System.Collections.Generic.List[object]
$chapPass = New-Object System.Collections.Generic.List[object]
$chapFail = New-Object System.Collections.Generic.List[object]

# citation forms: A "path.md:12" / "path.md:12-14" ; B "Name L12" ; C "Name section N" (chapter) ; D hex hash
$reA = '([A-Za-z0-9_./\\-]+\.md):(\d+)(?:[\u2013\-](\d+))?'
$reB = '([A-Za-z0-9_./\\-]+) (L(\d+)(?:[\u2013\-](\d+))?)'
$reC = '([A-Za-z0-9_./\\-]+) [\u00A7](\d+)'
$reD = '\b([0-9a-f]{7,40})\b'

function Test-LineClaim {
  param([string]$File, [int]$L1, [int]$L2, [string[]]$Kw, [string]$ItemLabel)
  $flines = [System.IO.File]::ReadAllLines($File)
  $ok = $true; $why = ''
  if ($L1 -lt 1 -or $L2 -gt $flines.Length) { $ok = $false; $why = "line $L1-$L2 outside file ($($flines.Length) lines)" }
  else {
    $seg = $flines[($L1-1)..($L2-1)] -join ' '
    if (-not $seg.Trim()) { $ok = $false; $why = 'cited line(s) empty' }
    elseif ($Kw) {
      $hit = $false
      foreach ($k in $Kw) { if ($seg -match [regex]::Escape($k)) { $hit = $true; break } }
      if (-not $hit) { $ok = $false; $why = "no keyword of $ItemLabel on cited line(s)" }
    }
  }
  return [pscustomobject]@{ok=$ok; why=$why; lines="$L1-$L2"}
}

function Scan-BareChapters {
  param([string]$Text, [string]$ItemLabel)
  # chapter refs without a resolvable file name (e.g. board "board section 3 S-1 row") -> UNVERIFIED.
  # a named ref ("Name section N") is handled by reC; only flag a section marker whose
  # preceding 30 chars contain no "name + space" pattern. heading lines are not citations.
  if ($Text -match '^#') { return }
  foreach ($m in [regex]::Matches($Text, '[\u00A7](\d+)')) {
    $start = [Math]::Max(0, $m.Index - 30)
    $pre = $Text.Substring($start, $m.Index - $start)
    if ($pre -match '[A-Za-z0-9_./\\-]\s$') { continue }  # named chapter ref - handled by reC
    $script:unv.Add([pscustomobject]@{cite=('section ' + $m.Groups[1].Value); item=$ItemLabel; why='chapter reference without a resolvable file name (e.g. board sections) - needs human/section check'})
  }
  # CJK-numeral sections (board style "board section three S-1 row") are never resolvable here
  foreach ($m in [regex]::Matches($Text, '[\u00A7]([\u4E00-\u9FFF])')) {
    $script:unv.Add([pscustomobject]@{cite=('section ' + $m.Groups[1].Value); item=$ItemLabel; why='CJK-numeral chapter reference (board style) - needs human/section check'})
  }
}

foreach ($raw in $lines) {
  $line = $raw -replace '^\s*', ''
  if ($line -notmatch '^\|\s*\d+\s*\|') {
    # prose line: A/B line claims (existence + bounds + non-empty), C chapter refs, D hashes
    foreach ($m in [regex]::Matches($line, $reA)) {
      $f = Resolve-File $m.Groups[1].Value
      if (-not $f) { $fail.Add([pscustomobject]@{cite=$m.Value; item='prose'; file=''; lines=''; verdict='FAIL'; why='file not found'}); continue }
      $r = Test-LineClaim $f ([int]$m.Groups[2].Value) $(if ($m.Groups[3].Value) {[int]$m.Groups[3].Value} else {[int]$m.Groups[2].Value}) $null 'prose'
      $r2 = [pscustomobject]@{cite=$m.Value; item='prose'; file=$f.Replace($RepoRoot + '\', ''); lines=$r.lines; verdict=$(if ($r.ok) {'PASS'} else {'FAIL'}); why=$r.why}
      if ($r.ok) { $pass.Add($r2) } else { $fail.Add($r2) }
    }
    foreach ($m in [regex]::Matches($line, $reB)) {
      if ($m.Index -gt 0 -and $line[$m.Index - 1] -match '[\u00A7]') { continue }
      $f = Resolve-File $m.Groups[1].Value
      if (-not $f) { $fail.Add([pscustomobject]@{cite=$m.Value; item='prose'; file=''; lines=''; verdict='FAIL'; why='file not found'}); continue }
      $r = Test-LineClaim $f ([int]$m.Groups[3].Value) $(if ($m.Groups[4].Value) {[int]$m.Groups[4].Value} else {[int]$m.Groups[3].Value}) $null 'prose'
      $r2 = [pscustomobject]@{cite=$m.Value; item='prose'; file=$f.Replace($RepoRoot + '\', ''); lines=$r.lines; verdict=$(if ($r.ok) {'PASS'} else {'FAIL'}); why=$r.why}
      if ($r.ok) { $pass.Add($r2) } else { $fail.Add($r2) }
    }
    foreach ($m in [regex]::Matches($line, $reC)) {
      if ($m.Groups[1].Value -match '^#') { continue }  # this README's own heading - not a citation
      $f = Resolve-File $m.Groups[1].Value
      if (-not $f) { $unv.Add([pscustomobject]@{cite=$m.Value; item='prose'; why='chapter ref to a file outside this repo (needs human/section check)'}); continue }
      $flines = [System.IO.File]::ReadAllLines($f)
      $n = [int]$m.Groups[2].Value
      $pat = '^##\s+' + $n + '\b'
      $found = $false
      foreach ($fl in $flines) { if ($fl -match $pat) { $found = $true; break } }
      if ($found) { $chapPass.Add([pscustomobject]@{cite=$m.Value; item='prose'; file=$f.Replace($RepoRoot + '\', ''); why='chapter heading exists'}) }
      else { $chapFail.Add([pscustomobject]@{cite=$m.Value; item='prose'; file=$f.Replace($RepoRoot + '\', ''); why="no ## $n heading in cited file"}) }
    }
    Scan-BareChapters $line 'prose'
    foreach ($m in [regex]::Matches($line, $reD)) {
      $h = $m.Groups[1].Value
      $t = (& git -C $RepoRoot cat-file -t $h 2>$null)
      if ($LASTEXITCODE -eq 0 -and $t -eq 'commit') { $hashRows.Add([pscustomobject]@{hash=$h; item='prose'; verdict='PASS'; why='git cat-file: commit'}) }
      else { $hashRows.Add([pscustomobject]@{hash=$h; item='prose'; verdict='FAIL'; why='not a resolvable git object'}) }
    }
    continue
  }
  if ($line -notmatch '^\|\s*(\d+)\s*\|') { continue }
  $item = [int]$Matches[1]
  $cells = ($line -split '\|') | Where-Object { $_.Trim() -ne '' }
  $sourceCell = $cells[$cells.Count - 1]
  $sourceCell = $sourceCell -replace ([char]0x00A7 + '9\.4'), 'D-3-engine-delivery.md'  # chapter+line hybrid: pin to the real file

  foreach ($m in [regex]::Matches($sourceCell, $reA)) {
    $f = Resolve-File $m.Groups[1].Value
    $l1 = [int]$m.Groups[2].Value; $l2 = if ($m.Groups[3].Value) { [int]$m.Groups[3].Value } else { $l1 }
    if (-not $f) { $fail.Add([pscustomobject]@{cite=$m.Value; item=$item; why='file not found'}); continue }
    $flines = [System.IO.File]::ReadAllLines($f)
    $kw = $Keywords[$item]
    $ok = $true; $why = ''
    if ($l1 -lt 1 -or $l2 -gt $flines.Length) { $ok = $false; $why = "line $l1-$l2 outside file ($($flines.Length) lines)" }
    else {
      $seg = $flines[($l1-1)..($l2-1)] -join ' '
      if (-not $seg.Trim()) { $ok = $false; $why = 'cited line(s) empty' }
      elseif ($kw) {
        $hit = $false
        foreach ($k in $kw) { if ($seg -match [regex]::Escape($k)) { $hit = $true; break } }
        if (-not $hit) { $ok = $false; $why = "no keyword of item $item on cited line(s)" }
      }
    }
    $r = [pscustomobject]@{cite=$m.Value; item=$item; file=$f.Replace($RepoRoot + '\', ''); lines="$l1-$l2"; verdict=$(if ($ok) {'PASS'} else {'FAIL'}); why=$why}
    if ($ok) { $pass.Add($r) } else { $fail.Add($r) }
  }
  foreach ($m in [regex]::Matches($sourceCell, $reB)) {
    if ($m.Index -gt 0 -and $sourceCell[$m.Index - 1] -match '[\u00A7]') { continue }  # "9.4 L256" part of a chapter ref - handled via alias below
    $f = Resolve-File $m.Groups[1].Value
    $l1 = [int]$m.Groups[3].Value; $l2 = if ($m.Groups[4].Value) { [int]$m.Groups[4].Value } else { $l1 }
    if (-not $f) { $fail.Add([pscustomobject]@{cite=$m.Value; item=$item; why='file not found'}); continue }
    $flines = [System.IO.File]::ReadAllLines($f)
    $kw = $Keywords[$item]
    $ok = $true; $why = ''
    if ($l1 -lt 1 -or $l2 -gt $flines.Length) { $ok = $false; $why = "line $l1-$l2 outside file ($($flines.Length) lines)" }
    else {
      $seg = $flines[($l1-1)..($l2-1)] -join ' '
      if (-not $seg.Trim()) { $ok = $false; $why = 'cited line(s) empty' }
      elseif ($kw) {
        $hit = $false
        foreach ($k in $kw) { if ($seg -match [regex]::Escape($k)) { $hit = $true; break } }
        if (-not $hit) { $ok = $false; $why = "no keyword of item $item on cited line(s)" }
      }
    }
    $r = [pscustomobject]@{cite=$m.Value; item=$item; file=$f.Replace($RepoRoot + '\', ''); lines="$l1-$l2"; verdict=$(if ($ok) {'PASS'} else {'FAIL'}); why=$why}
    if ($ok) { $pass.Add($r) } else { $fail.Add($r) }
  }
  foreach ($m in [regex]::Matches($sourceCell, $reC)) {
    # chapter reference: resolve the file and require a matching "## N." heading
    $f = Resolve-File $m.Groups[1].Value
    if (-not $f) {
      $unv.Add([pscustomobject]@{cite=$m.Value; item=$item; why='chapter reference to a file outside this repo (e.g. the board) - cannot be verified here'})
      continue
    }
    $flines = [System.IO.File]::ReadAllLines($f)
    $n = [int]$m.Groups[2].Value
    $pat = '^##\s+' + $n + '\b'
    $found = $false
    foreach ($fl in $flines) { if ($fl -match $pat) { $found = $true; break } }
    if ($found) {
      $chapPass.Add([pscustomobject]@{cite=$m.Value; item=$item; file=$f.Replace($RepoRoot + '\', ''); why='chapter heading exists'})
    } else {
      $chapFail.Add([pscustomobject]@{cite=$m.Value; item=$item; file=$f.Replace($RepoRoot + '\', ''); why="no ## $n heading in cited file"})
    }
  }
  Scan-BareChapters $sourceCell $item
  foreach ($m in [regex]::Matches($line, $reD)) {
    $h = $m.Groups[1].Value
    $t = (& git -C $RepoRoot cat-file -t $h 2>$null)
    if ($LASTEXITCODE -eq 0 -and $t -eq 'commit') {
      $hashRows.Add([pscustomobject]@{hash=$h; item=$item; verdict='PASS'; why='git cat-file: commit'})
    } else {
      $hashRows.Add([pscustomobject]@{hash=$h; item=$item; verdict='FAIL'; why='not a resolvable git object'})
    }
  }
}

$md = New-Object System.Collections.Generic.List[string]
$md.Add('# CITE-REPORT - DEVICE-CHECKLIST citation self-check (check-cites.ps1)')
$md.Add('')
$md.Add("- generated: $(Get-Date -Format o)")
$md.Add("- README: spike/evidence/DEVICE-CHECKLIST/README.md")
$md.Add("- rules: table rows (a)(b)(c)(d) with item keyword; prose (a)(b)(c); chapter refs file-resolves + heading exists else UNVERIFIED/FAIL; hashes git cat-file")
$md.Add('')
$md.Add('## Line claims')
$md.Add('')
$md.Add('| cite | item | file | lines | verdict | why |')
$md.Add('|---|---|---|---|---|---|')
foreach ($r in ($pass + $fail)) { $md.Add("| ``$($r.cite)`` | $($r.item) | ``$($r.file)`` | $($r.lines) | $($r.verdict) | $($r.why) |") }
$md.Add('')
$md.Add('## Chapter refs')
$md.Add('')
$md.Add('| cite | item | file | verdict | why |')
$md.Add('|---|---|---|---|---|')
foreach ($r in ($chapPass + $chapFail)) { $md.Add("| ``$($r.cite)`` | $($r.item) | ``$($r.file)`` | $($(if ($r.why -eq 'chapter heading exists') {'PASS'} else {'FAIL'})) | $($r.why) |") }
foreach ($r in $unv) { $md.Add("| ``$($r.cite)`` | $($r.item) | - | UNVERIFIED | $($r.why) |") }
$md.Add('')
$md.Add('## Hash claims (git cat-file)')
$md.Add('')
$md.Add('| hash | item | verdict | why |')
$md.Add('|---|---|---|---|')
foreach ($r in $hashRows) { $md.Add("| ``$($r.hash)`` | $($r.item) | $($r.verdict) | $($r.why) |") }
$md.Add('')
$md.Add('## Totals')
$md.Add('')
$md.Add("- line claims: PASS $($pass.Count) / FAIL $($fail.Count)")
$md.Add("- chapter refs: PASS $($chapPass.Count) / FAIL $($chapFail.Count) / UNVERIFIED $($unv.Count)")
$md.Add("- hash claims: PASS $(($hashRows | Where-Object {$_.verdict -eq 'PASS'}).Count) / FAIL $(($hashRows | Where-Object {$_.verdict -eq 'FAIL'}).Count)")
$md.Add('')
if ($fail.Count -gt 0 -or $chapFail.Count -gt 0) { $md.Add('**FAIL is non-zero - fix citations before committing.**') } else { $md.Add('**FAIL = 0.**') }

$md.Add('- t32 gate: control chars / U+FFFD scanned over this report itself (C0 excl CR/LF/TAB + DEL + FFFD); a polluted span fails the run.')
$md.Add('')

[System.IO.File]::WriteAllText($Report, ($md -join "`n") + "`n", (New-Object System.Text.UTF8Encoding($false)))

# t32 gate: control chars / U+FFFD in this tool's own report artifact
$ctrlPattern = '[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F\uFFFD]'
$ctrlCount = ([regex]::Matches([System.IO.File]::ReadAllText($Report), $ctrlPattern)).Count
Write-Output ("[check-cites] ctrl={0}" -f $ctrlCount)
if ($ctrlCount -gt 0) { throw "t32 gate: control chars / U+FFFD present in own report artifact ($ctrlCount)" }

Write-Output ("[check-cites] line PASS={0} FAIL={1} chapPASS={2} chapFAIL={3} UNVERIFIED={4} hashPASS={5} hashFAIL={6}" -f $pass.Count, $fail.Count, $chapPass.Count, $chapFail.Count, $unv.Count, ($hashRows | Where-Object {$_.verdict -eq 'PASS'}).Count, ($hashRows | Where-Object {$_.verdict -eq 'FAIL'}).Count)
if ($fail.Count -gt 0) { foreach ($r in $fail) { Write-Output ("  FAIL: {0} (item {1}) {2}" -f $r.cite, $r.item, $r.why) } }
if ($chapFail.Count -gt 0) { foreach ($r in $chapFail) { Write-Output ("  chapFAIL: {0} (item {1}) {2}" -f $r.cite, $r.item, $r.why) } }
if ($fail.Count -gt 0 -or $chapFail.Count -gt 0) { exit 1 }
exit 0
