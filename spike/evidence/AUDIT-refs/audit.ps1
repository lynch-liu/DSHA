# audit.ps1 - repo in-repo path-reference integrity & "landed-claim" resolvability audit (t16)
# Run from repo/:  powershell -ExecutionPolicy Bypass -File spike/evidence/AUDIT-refs/audit.ps1
# Outputs: README.md (full audit table) + audit-refs.json (machine readable) in this directory.
# Read-only scan; modifies no audited file.
# Types: A = artifact not built yet / B = landed but wrong path / C = hash claim unresolvable.
# Priorities: P1 blocks T101/T103 or user decision / P2 readability only / P3 ignorable.
# Resolution ladder for every ref: referrer dir -> repo root -> dsh-src root (cross-tree pointer).
# Runtime/device pseudo-paths (adb paths, APK assets) are informational, not repo claims.
# NOTE: ASCII-only file (PS 5.1 reads BOM-less UTF-8 as ANSI).

$ErrorActionPreference = 'Stop'
$ROOT = Split-Path (Split-Path (Split-Path $PSScriptRoot -Parent) -Parent) -Parent  # repo/
$DSH_ROOT = 'C:\LOCAL\DSHA\dsh-src'
$OUT_DIR = $PSScriptRoot
$EXCLUDE_DIRS = @('.git', 'node_modules', 'toolchains', 'out', 'spike/evidence/AUDIT-refs')
$DOC_EXT = '(?:md|mjs|json|yml|yaml|sh|py|ps1|txt|js|cjs)'
$KNOWN_TOP = '^(engine|spike|docs|files|tools|knowledge-base|repo|apps|packages|vendor|python|native|benchmarks|scripts|website)/'
# device / APK / runtime pseudo-path prefixes: not repo claims
$PSEUDO_PREFIX = '^(data/|app/|assets/|background/|automated/|user/|cache/|sdcard/|tmp/|memory/|preview/|checks/|fixture/|raw/|dist\.|engine\.zip|deepseek-ai/|node_modules/)'
# unqualified dsh-src package paths (B-type when unresolved from non-dsh-src referrers)
$UNQUALIFIED = '^(base/|presets/|host/|bash-sandbox/|pwsh-sandbox/|subprocess-local/|native/|bin/|scripts/|dsh-[a-z][a-z-]*/)'
# repo-root alias prefixes used in prose
$REPO_ALIAS = '^repo/'
$DSH_ALIAS = '^dsh-src/'

function Test-DocFace($rel) {
  if ($rel -match '^(docs/|spike/|knowledge-base/|files/)') { return $true }
  if ($rel -notmatch '/') { return $true }
  return $false
}

function Resolve-Ref($referrerRel, $tok) {
  # returns @{repo=bool; dsh=bool} after trying referrer dir, repo root (with alias strip), dsh root (with alias strip)
  $r = @{ repo = $false; dsh = $false }
  $referrerDir = Split-Path (Join-Path $ROOT ($referrerRel -replace '/', '\')) -Parent
  $bases = @(@{ base = $referrerDir; root = $null })
  if ($tok -match $REPO_ALIAS) { $bases += @{ base = $ROOT; root = $null } ; $tok = $tok -replace $REPO_ALIAS, '' }
  else { $bases += @{ base = $ROOT; root = $null } }
  if ($tok -match $DSH_ALIAS) { $bases += @{ base = $DSH_ROOT; root = 'dsh' }; $tok = $tok -replace $DSH_ALIAS, '' }
  else { $bases += @{ base = $DSH_ROOT; root = 'dsh' } }
  foreach ($b in $bases) {
    $cand = Join-Path $b.base ($tok -replace '/', '\')
    if (Test-Path -LiteralPath $cand) {
      if ($b.root -eq 'dsh') { $r.dsh = $true } else { $r.repo = $true }
      break
    }
  }
  return $r
}

# -- walk ---------------------------------------------------------------------------------
$files = New-Object System.Collections.Generic.List[string]
function Walk($dir) {
  try { $entries = Get-ChildItem -LiteralPath $dir -Force -ErrorAction Stop } catch { return }
  foreach ($e in $entries) {
    if ($e.Name -like '.*' -and $e.Name -ne '.github') { continue }
    $rel = $e.FullName.Substring($ROOT.Length).TrimStart('\', '/').Replace('\', '/')
    if ($EXCLUDE_DIRS -contains $rel) { continue }
    $top = ($rel -split '/')[0]
    if ($EXCLUDE_DIRS -contains $top) { continue }
    if ($e.PSIsContainer) { Walk $e.FullName; continue }
    if ($e.Name -match "\.($DOC_EXT)$") {
      try { if ($e.Length -le 2MB) { $files.Add($rel) } } catch {}
    }
  }
}
Walk $ROOT
$files = @($files | Where-Object { Test-DocFace $_ })

# -- 1. path references -------------------------------------------------------------------
$PATH_RE = '`?((?:\.\./|[A-Za-z0-9_.-]+/)*[A-Za-z0-9_.-]+\.' + $DOC_EXT + ')`?'
$pathRefs = @{}
foreach ($rel in $files) {
  $lines = Get-Content -LiteralPath (Join-Path $ROOT $rel) -Encoding UTF8
  $inFence = $false
  for ($i = 0; $i -lt $lines.Count; $i++) {
    $line = $lines[$i]
    if ($line -match '^\s*```') { $inFence = -not $inFence; continue }
    if ($inFence) { continue }
    if ($line -match 'https?://') { continue }
    foreach ($m in [regex]::Matches($line, $PATH_RE)) {
      $tok = $m.Groups[1].Value
      if ($tok.Contains(':') -or $tok.Contains('\') -or -not $tok) { continue }
      if ($tok.EndsWith('/')) { continue }  # bare directory mention, not a file claim
      if ($tok -notmatch '/' -and $tok -notmatch $KNOWN_TOP) { continue }
      if (-not $pathRefs.ContainsKey($tok)) { $pathRefs[$tok] = New-Object System.Collections.Generic.List[string] }
      $pathRefs[$tok].Add("$rel`:$($i+1)")
    }
  }
}

$missing = New-Object System.Collections.Generic.List[object]
$crossTree = New-Object System.Collections.Generic.List[object]
$pseudo = New-Object System.Collections.Generic.List[object]
$present = 0
foreach ($tok in ($pathRefs.Keys | Sort-Object)) {
  $sites = @($pathRefs[$tok] | Sort-Object -Unique)
  $anyRepo = $false; $anyDsh = $false; $anyPseudo = $false; $anyUnqual = $false
  foreach ($site in $sites) {
    $referrerRel = ($site -split ':')[0]
    $r = Resolve-Ref $referrerRel $tok
    if ($r.repo) { $anyRepo = $true }
    elseif ($r.dsh) { $anyDsh = $true }
    elseif ($tok -match $PSEUDO_PREFIX -or $referrerRel -match '^spike/evidence/T102-REAL/') { $anyPseudo = $true }
    elseif ($tok -match $UNQUALIFIED -and $referrerRel -notmatch '^dsh-src/') { $anyUnqual = $true }
  }
  if ($anyRepo) { $present++ }
  elseif ($anyDsh) {
    $crossTree.Add([pscustomobject]@{ ref = $tok; sites = $sites; where = 'dsh-src' })
  }
  elseif ($anyPseudo) {
    $pseudo.Add([pscustomobject]@{ ref = $tok; sites = $sites })
  }
  else {
    $missing.Add([pscustomobject]@{ ref = $tok; sites = $sites; unqual = $anyUnqual })
  }
}

# -- 2. git hash claims (doc-face *.md only: evidence .txt/.json are data, not claims) -------
$claimFiles = @($files | Where-Object { $_ -match '\.md$' })
$claims = New-Object System.Collections.Generic.List[object]
$HASH_CTX = '(?:repo@|commit|git\s)[' + [char]0xFF1A + ':]?\s*((?<![0-9a-f])[0-9a-f]{7,40}(?![0-9a-f]))'
$HASH_FULL = '(?<![0-9a-f])([0-9a-f]{40})(?![0-9a-f])'
foreach ($rel in $claimFiles) {
  $lines = Get-Content -LiteralPath (Join-Path $ROOT $rel) -Encoding UTF8
  $inFence = $false
  for ($i = 0; $i -lt $lines.Count; $i++) {
    $line = $lines[$i]
    if ($line -match '^\s*```') { $inFence = -not $inFence; continue }
    if ($inFence) { continue }
    if ($line -match 'sha256|sha-256') { continue }
    foreach ($m in [regex]::Matches($line, $HASH_CTX)) {
      $mode = if ($line -match 'repo@') { 'repo' } else { 'cross' }
      $claims.Add([pscustomobject]@{ hash = $m.Groups[1].Value; from = "$rel`:$($i+1)"; mode = $mode })
    }
    foreach ($m in [regex]::Matches($line, $HASH_FULL)) {
      $claims.Add([pscustomobject]@{ hash = $m.Groups[1].Value; from = "$rel`:$($i+1)"; mode = 'full40' })
    }
  }
}

function Test-GitObject($gitRoot, $hash) {
  try {
    $out = git -C $gitRoot cat-file -t $hash 2>$null | Out-String
    $t = $out.Trim()
    if ($t -in @('commit', 'tree', 'blob', 'tag')) { return 'PASS' }
  } catch {}
  return 'FAIL'
}

$hashResults = New-Object System.Collections.Generic.List[object]
foreach ($c in $claims) {
  # repo-anchored claims verify against repo git only; cross/unanchored try repo then dsh-src
  if ($c.mode -eq 'repo') { $type = Test-GitObject $ROOT $c.hash }
  else {
    $t1 = Test-GitObject $ROOT $c.hash
    if ($t1 -eq 'PASS') { $type = 'PASS' } else { $type = Test-GitObject $DSH_ROOT $c.hash }
  }
  $hashResults.Add([pscustomobject]@{ hash = $c.hash; from = $c.from; mode = $c.mode; type = $type })
}

# -- 3. file:line evidence -----------------------------------------------------------------
$LINE_RE = '\b([A-Za-z0-9_.-]+\.' + $DOC_EXT + ')\s*[' + [char]0x3A + [char]0xFF1A + ']\s*(\d{1,4})\b'
$SECTION_RE = '\b([A-Za-z0-9_.-]+\.md)\s*[' + [char]0xA7 + ']\s*(\d+)'
$lineClaims = @{}
foreach ($rel in $claimFiles) {
  $lines = Get-Content -LiteralPath (Join-Path $ROOT $rel) -Encoding UTF8
  $inFence = $false
  for ($i = 0; $i -lt $lines.Count; $i++) {
    $line = $lines[$i]
    if ($line -match '^\s*```') { $inFence = -not $inFence; continue }
    if ($inFence) { continue }
    foreach ($m in [regex]::Matches($line, $LINE_RE)) {
      $key = "$($m.Groups[1].Value):$($m.Groups[2].Value)"
      if (-not $lineClaims.ContainsKey($key)) { $lineClaims[$key] = New-Object System.Collections.Generic.List[string] }
      $lineClaims[$key].Add("$rel`:$($i+1)")
    }
    foreach ($m in [regex]::Matches($line, $SECTION_RE)) {
      $key = "$($m.Groups[1].Value)$([char]0xA7)$($m.Groups[2].Value)"
      if (-not $lineClaims.ContainsKey($key)) { $lineClaims[$key] = New-Object System.Collections.Generic.List[string] }
      $lineClaims[$key].Add("$rel`:$($i+1)")
    }
  }
}

$lineResults = New-Object System.Collections.Generic.List[object]
foreach ($claim in ($lineClaims.Keys | Sort-Object)) {
  $sec = $claim.Contains([char]0xA7)
  if ($sec) { $fileRef = $claim.Split([char]0xA7)[0] } else { $fileRef = ($claim -split ':')[0] }
  $n = $null
  if (-not $sec) { $n = [int]($claim -split ':')[1] }
  $where = @{ repo = $false; dsh = $false }
  $resolvedBase = ''
  $firstSite = ($lineClaims[$claim] | Select-Object -First 1)
  $referrerRel = ($firstSite -split ':')[0]
  $referrerDir = Split-Path (Join-Path $ROOT ($referrerRel -replace '/', '\')) -Parent
  foreach ($base in @($referrerDir, $ROOT, $DSH_ROOT)) {
    $cand = Join-Path $base ($fileRef -replace '/', '\')
    if (Test-Path -LiteralPath $cand) {
      if ($base -eq $ROOT -or $base -eq $referrerDir) { $where.repo = $true } else { $where.dsh = $true }
      $resolvedBase = $cand
      break
    }
  }
  $exists = $where.repo -or $where.dsh
  $lineOk = $true
  if ($exists -and -not $sec -and $where.repo -and $resolvedBase) {
    $lc = (Get-Content -LiteralPath $resolvedBase -Encoding UTF8).Count
    $lineOk = $n -le $lc
  }
  $lineResults.Add([pscustomobject]@{ claim = $claim; sec = $sec; sites = @($lineClaims[$claim] | Sort-Object -Unique); exists = $exists; repo = $where.repo; dsh = $where.dsh; lineOk = $lineOk })
}

# -- 4. classification ----------------------------------------------------------------------
# curated: type / prio / owner / fix for refs whose meaning is known (ASCII only)
$CURATED = @{
  'bundle-mobile/cordis.patch.yml' = @{ type = 'A'; prio = 'P1'; owner = 'T101 (own deliverable)'; fix = 'T101 lands this file; refs pre-existence are expected' }
  'repo/engine/build-engine.sh'   = @{ type = 'A'; prio = 'P1'; owner = 'T103 (own deliverable)'; fix = 'T103 lands this file; docs refs pre-existence are expected' }
  'engine/engine.sh'              = @{ type = 'A'; prio = 'P2'; owner = 'engine-card (another line)'; fix = 'register; fix refs when artifact lands' }
  'engine/engine-manifest.json'   = @{ type = 'A'; prio = 'P2'; owner = 'engine-card (another line)'; fix = 'register; fix refs when artifact lands' }
  'spike/S-1-result.md'           = @{ type = 'A'; prio = 'P2'; owner = 'another-line (S-1 card)'; fix = 'register; fix refs when artifact lands' }
  'spike/S-2-result.md'           = @{ type = 'A'; prio = 'P2'; owner = 'another-line (S-2 card)'; fix = 'register; fix refs when artifact lands' }
  'spike/S-3-result.md'           = @{ type = 'A'; prio = 'P2'; owner = 'another-line (S-3 card)'; fix = 'register; fix refs when artifact lands' }
  'spike/S-4-result.md'           = @{ type = 'A'; prio = 'P2'; owner = 'another-line (S-4 card)'; fix = 'register; fix refs when artifact lands' }
  'spike/S-5-result.md'           = @{ type = 'A'; prio = 'P2'; owner = 'another-line (S-5 card)'; fix = 'register; fix refs when artifact lands' }
  'spike/S-6-result.md'           = @{ type = 'A'; prio = 'P2'; owner = 'another-line (S-6 card)'; fix = 'register; fix refs when artifact lands' }
  'docs/host-disable-list.md'     = @{ type = 'A'; prio = 'P2'; owner = 'another-line (M1 docs)'; fix = 'register; fix refs when artifact lands' }
  'docs/RELEASE.md'               = @{ type = 'A'; prio = 'P3'; owner = 'TBD'; fix = 'register' }
}
function Get-Class($ref) {
  if ($CURATED.ContainsKey($ref)) { return $CURATED[$ref] }
  if ($ref -match '^(engine/engine\.sh|spike/S-[0-9]-result|docs/host-disable-list)') {
    return @{ type = 'A'; prio = 'P2'; owner = 'another-line'; fix = 'register; fix refs when artifact lands' }
  }
  return @{ type = 'A'; prio = 'P3'; owner = 'TBD'; fix = 'register' }
}
foreach ($m in $missing) {
  if ($m.unqual) {
    $cl = @{ type = 'B'; prio = 'P2'; owner = 'T101/T102 (path qualification)'; fix = 'qualify as dsh-src/... or repo/...; unqualified dsh-src package paths are ambiguous' }
  } else {
    $cl = Get-Class $m.ref
  }
  $m | Add-Member -NotePropertyName type  -NotePropertyValue $cl.type
  $m | Add-Member -NotePropertyName prio  -NotePropertyValue $cl.prio
  $m | Add-Member -NotePropertyName owner -NotePropertyValue $cl.owner
  $m | Add-Member -NotePropertyName fix   -NotePropertyValue $cl.fix
}

# -- 5. README ------------------------------------------------------------------------------
$p1 = @($missing | Where-Object { $_.prio -eq 'P1' })
$p2 = @($missing | Where-Object { $_.prio -eq 'P2' })
$p3 = @($missing | Where-Object { $_.prio -eq 'P3' })
$hashFail = @($hashResults | Where-Object { $_.type -eq 'FAIL' })
$lineFail = @($lineResults | Where-Object { -not $_.repo -and -not $_.dsh -or ($_.repo -and -not $_.sec -and -not $_.lineOk) })

$md = New-Object System.Collections.Generic.List[string]
$md.Add('# AUDIT-refs - repo path-reference integrity & landed-claim resolvability audit (t16)')
$md.Add('')
$md.Add('> Generated by `audit.ps1` (read-only scan of the repo working tree; no audited file modified).')
$md.Add('> Types: **A artifact not built** / **B landed but wrong path** / **C hash claim unresolvable**.')
$md.Add('> Priorities: **P1 blocks T101/T103 or the user decision** / **P2 readability only** / **P3 ignorable**.')
$md.Add('> Resolution ladder per ref: referrer dir -> repo root -> dsh-src root; refs found only under dsh-src are cross-tree pointers (informational, not defects). Device/APK pseudo-paths (data/local/tmp, app/, assets/, ...) are not repo claims.')
$md.Add('> Excluded dirs: `.git` `node_modules` `toolchains` `out` `spike/evidence/AUDIT-refs`; doc face = `docs/` `spike/` `knowledge-base/` `files/` + repo-root files; fenced code blocks skipped.')
$md.Add('> Re-run: `spike/evidence/AUDIT-refs/run-audit.cmd` (or `powershell -NoProfile -ExecutionPolicy Bypass -File spike/evidence/AUDIT-refs/audit.ps1` from repo/)')
$md.Add('')
$md.Add("Scanned files: $($files.Count); path refs: $($pathRefs.Count) (resolved-in-repo $present / cross-tree $($crossTree.Count) / pseudo $($pseudo.Count) / missing $($missing.Count)); git hash claims: $($claims.Count) (PASS $($hashResults.Count - $hashFail.Count) / FAIL $($hashFail.Count)); file:line claims: $($lineResults.Count) (anomalies $($lineFail.Count)).")
$md.Add('')
$md.Add('## 1. Missing-reference table (resolves nowhere: not in repo, not in dsh-src, not a pseudo-path)')
$md.Add('')
$md.Add('| # | referenced path | referrer file:line | type | prio | owner | suggested fix |')
$md.Add('|---|---|---|---|---|---|---|')
$i = 0
foreach ($m in $missing) {
  $i++
  $sites = @($m.sites | Select-Object -First 4)
  $more = ''
  if ($m.sites.Count -gt 4) { $more = "; ...total $($m.sites.Count) sites" }
  $md.Add("| $i | ``$($m.ref)`` | $(($sites -join ';'))$more | $($m.type) | $($m.prio) | $($m.owner) | $($m.fix) |")
}
if ($missing.Count -eq 0) { $md.Add('| (none) | | | | | | |') }
$md.Add('')
$md.Add('## 2. Cross-tree pointers (found only under dsh-src; informational, not defects)')
$md.Add('')
$md.Add('| referenced path | referrer file:line |')
$md.Add('|---|---|')
foreach ($c in $crossTree) {
  $md.Add("| ``$($c.ref)`` | $((@($c.sites) | Select-Object -First 3) -join ';') |")
}
if ($crossTree.Count -eq 0) { $md.Add('| (none) | |') }
$md.Add('')
$md.Add('## 3. Runtime/device pseudo-paths (not repo claims; informational)')
$md.Add('')
$md.Add('| referenced path | referrer file:line |')
$md.Add('|---|---|')
foreach ($p in $pseudo) {
  $md.Add("| ``$($p.ref)`` | $((@($p.sites) | Select-Object -First 3) -join ';') |")
}
if ($pseudo.Count -eq 0) { $md.Add('| (none) | |') }
$md.Add('')
$md.Add('## 4. git hash claims (git cat-file -t; repo git first, then dsh-src git)')
$md.Add('')
$md.Add('| hash | referrer file:line | verdict |')
$md.Add('|---|---|---|')
foreach ($h in $hashResults) {
  $md.Add("| ``$($h.hash)`` | $($h.from) | $($h.type) |")
}
if ($hashResults.Count -eq 0) { $md.Add('| (none) | | |') }
$md.Add('')
$md.Add('## 5. file:line evidence spot-check (resolved in repo & line count sufficient)')
$md.Add('')
$md.Add('| evidence ref | referrer file:line | where | lines ok | verdict |')
$md.Add('|---|---|---|---|---|')
foreach ($l in $lineResults) {
  $ok = $l.repo -and ($l.sec -or $l.lineOk)
  $lck = if ($l.sec) { 'section' } elseif ($l.lineOk) { 'yes' } else { 'beyond EOF' }
  $wh = if ($l.repo) { 'repo' } elseif ($l.dsh) { 'dsh-src' } else { 'nowhere' }
  $md.Add("| ``$($l.claim)`` | $((@($l.sites) | Select-Object -First 3) -join ';') | $wh | $lck | $(if ($ok) { 'PASS' } else { 'FAIL' }) |")
}
if ($lineResults.Count -eq 0) { $md.Add('| (none) | | | | |') }
$md.Add('')
$md.Add('## 6. Priority tiers & ownership')
$md.Add('')
$md.Add("- **P1 ($($p1.Count), blocks T101/T103 or the user decision)**:")
if ($p1.Count -gt 0) { foreach ($m in $p1) { $md.Add("  - ``$($m.ref)`` ($($m.type)) - $($m.owner): $($m.fix)") } } else { $md.Add('  - (none)') }
$md.Add("- **P2 ($($p2.Count), readability only)**:")
if ($p2.Count -gt 0) { foreach ($m in $p2) { $md.Add("  - ``$($m.ref)`` ($($m.type)) - $($m.owner): $($m.fix)") } } else { $md.Add('  - (none)') }
$md.Add("- **P3 ($($p3.Count), ignorable)**:")
if ($p3.Count -gt 0) { foreach ($m in $p3) { $md.Add("  - ``$($m.ref)`` ($($m.type)) - $($m.owner): $($m.fix)") } } else { $md.Add('  - (none)') }
$md.Add("- **Type C (hash claims unresolvable in both gits): $($hashFail.Count)**")
$md.Add('')
$md.Add('## 7. Conclusions & next steps')
$md.Add('')
$md.Add('- This card emits the audit table only; no audited file was modified (`engine/dist-payload-plan.md` ref line fixed by t13).')
$md.Add('- P1 items go to captain for a fix card; P2/P3 and other-line items are registered only, not touched.')
$md.Add('- Others uncommitted files (`engine/build-libnode.sh`, `spike/evidence/T001-L/`, `T102-REAL/`, `spike/tools/assemble-engine-flat.py`, `spike/evidence/S-2-EMU/0X-*`, `docs/M1-readiness.md`) were neither added nor reverted; audit is read-only.')
$md.Add('- Machine-readable detail: `audit-refs.json` (same directory).')
$md.Add('')

[System.IO.File]::WriteAllText((Join-Path $OUT_DIR 'README.md'), ($md -join "`n") + "`n", (New-Object System.Text.UTF8Encoding($false)))

$json = [ordered]@{
  generatedAt = (Get-Date).ToUniversalTime().ToString('o')
  filesScanned = $files.Count
  pathRefs = [ordered]@{ total = $pathRefs.Count; present = $present; crossTree = $crossTree.Count; pseudo = $pseudo.Count; missing = $missing.Count }
  hashClaims = [ordered]@{ total = $claims.Count; pass = $hashResults.Count - $hashFail.Count; fail = $hashFail.Count }
  lineClaims = [ordered]@{ total = $lineResults.Count; fail = $lineFail.Count }
  missing = @($missing | ForEach-Object { [ordered]@{ ref = $_.ref; sites = $_.sites; type = $_.type; prio = $_.prio; owner = $_.owner; fix = $_.fix } })
  crossTree = @($crossTree | ForEach-Object { [ordered]@{ ref = $_.ref; sites = $_.sites } })
  pseudo = @($pseudo | ForEach-Object { [ordered]@{ ref = $_.ref; sites = $_.sites } })
  hashResults = @($hashResults | ForEach-Object { [ordered]@{ hash = $_.hash; from = $_.from; type = $_.type } })
  lineResults = @($lineResults | ForEach-Object { [ordered]@{ claim = $_.claim; sec = $_.sec; sites = $_.sites; repo = $_.repo; dsh = $_.dsh; lineOk = $_.lineOk } })
}
[System.IO.File]::WriteAllText((Join-Path $OUT_DIR 'audit-refs.json'), (ConvertTo-Json $json -Depth 6), (New-Object System.Text.UTF8Encoding($false)))

Write-Host "[audit] files=$($files.Count) refs=$($pathRefs.Count) present=$present cross=$($crossTree.Count) pseudo=$($pseudo.Count) missing=$($missing.Count) hashClaims=$($claims.Count) fail=$($hashFail.Count) lineClaims=$($lineResults.Count) fail=$($lineFail.Count)"
Write-Host "[audit] P1=$($p1.Count) P2=$($p2.Count) P3=$($p3.Count)"
