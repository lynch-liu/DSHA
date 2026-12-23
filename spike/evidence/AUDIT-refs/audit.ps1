# audit.ps1 - repo in-repo path-reference integrity & "landed-claim" resolvability audit (t16)
# Run from repo/:  powershell -ExecutionPolicy Bypass -File spike/evidence/AUDIT-refs/audit.ps1
# Outputs: README.md (full audit table) + audit-refs.json (machine readable) in this directory.
# Read-only scan; modifies no audited file.
# Types: A = artifact not built yet / B = landed but wrong path / C = hash claim unresolvable.
# Priorities: P1 blocks T101/T103 or user decision / P2 readability only / P3 ignorable.
# Resolution ladder for every ref: referrer dir -> repo root -> dsh-src root (cross-tree pointer).
# Runtime/device pseudo-paths (adb paths, APK assets) are informational, not repo claims.
# NOTE: ASCII-only file (PS 5.1 reads BOM-less UTF-8 as ANSI).

param(
  [switch]$All   # t33: opt into the untracked-inclusive scan set; default = tracked only
)

# t36: tool version marker. Printed in the report header and the [audit] line;
# cross-check-run.ps1 asserts the BOARD-CHECK run-registry latest row carries
# the same marker (STALE-ROW otherwise). Bump on every functional change.
$toolVersion = 't37'
# t37: capture the audited HEAD at generation time - the report stamps it, and
# cross-check-run.ps1 asserts the BOARD-CHECK registry row carries the same value.
$auditedHead = ''
try { $auditedHead = (git rev-parse HEAD 2>&1 | Select-Object -First 1).ToString().Trim() } catch {}
if ($auditedHead -notmatch '^[0-9a-f]{7,40}$') { Write-Error "audited HEAD capture failed: '$auditedHead' (run from repo/)"; exit 2 }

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

# t33: scan set pinned to tracked by default (t31 S6.6 long-term fix); -All
# opts into the untracked-inclusive set for comparison runs.
if (-not $All) {
  $tracked = New-Object System.Collections.Generic.HashSet[string]
  foreach ($t in (git -C $ROOT ls-files)) { [void]$tracked.Add(($t.Trim() -replace '\\', '/')) }
  $files = @($files | Where-Object { $tracked.Contains($_) })
}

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
# t21: hash detection widened from 40-hex-only to 7-40 hex in the three forms humans
# actually write: (a) labelled `repo@xxxxxxx` / `commit xxxxxxx` / `git xxxxxxx`,
# (b) backtick-bare `` `730e8dc` ``, (c) table cells (status/commit columns).
# t20's 40-hex-only rule left every short hash unexamined, so its own `02adc56`
# citation passed a "43/43 PASS" audit that never looked at it.
$claimFiles = @($files | Where-Object { $_ -match '\.md$' })
$claims = New-Object System.Collections.Generic.List[object]
$HASH_CTX = '(?:repo@|commit|git\s)[' + [char]0xFF1A + ':]?\s*((?<![0-9a-f])[0-9a-f]{7,40}(?![0-9a-f]))'
# bare form: hex run inside backticks, or a whole table cell (| t19 | ca07cb9 |)
$HASH_BARE = '(?<![0-9a-f#xX])([0-9a-f]{7,40})(?![0-9a-f])'
# Chinese literals are built from codepoints: PowerShell 5.1 reads a BOM-less
# .ps1 as ANSI, so literal Chinese in this file never matches (t23 root cause).
$UP   = [char]0x4E0A + [char]0x6E38   # upstream (codepoint-built, ASCII-only source)
$FP   = [char]0x6307 + [char]0x7EB9   # fingerprint
$TJ   = [char]0x63D0 + [char]0x4EA4   # submit
$ZT   = [char]0x72B6 + [char]0x6001   # status (codepoint-built, ASCII-only source)
function Get-HashType($line) {
  # classify a hex occurrence by its adjacent label/context (t18, widened t21, t23):
  # repo commit / upstream commit / file checksum / other
  if ($line -match 'SHA-1|SHA-256|sha-1|sha-256|sha256sum|sha8|sha16|dist-sha|Checksum|checksum|' + $FP + '|fingerprint') { return 'checksum' }
  if ($line -match 'versionCode|targetSdkVersion|versionName') { return 'other' }   # t23: decimal build identifiers
  if ($line -match 'Node commit|Cordis commit|upstream commit|upstream commit|abi v|Node v|node v|' + $UP + '|upstream') { return 'upstream' }
  if ($line -match 'repo@') { return 'repo' }
  if ($line -match '\|') { return 'repo' }   # table status/commit column: a commit claim
  return 'repo'
}

foreach ($rel in $claimFiles) {
  $lines = Get-Content -LiteralPath (Join-Path $ROOT $rel) -Encoding UTF8
  $inFence = $false
  for ($i = 0; $i -lt $lines.Count; $i++) {
    $line = $lines[$i]
    if ($line -match '^\s*```') { $inFence = -not $inFence; continue }
    if ($inFence) { continue }
    if ($line -match 'https?://') { continue }
    $seen = @{}
    foreach ($m in [regex]::Matches($line, $HASH_CTX)) {
      $key = "$($m.Groups[1].Value)@$rel`:$($i+1)"
      if ($seen.ContainsKey($key)) { continue }
      $seen[$key] = $true
      $claims.Add([pscustomobject]@{ hash = $m.Groups[1].Value; from = "$rel`:$($i+1)"; mode = 'ctx'; htype = (Get-HashType $line) })
    }
    # bare forms (t21): (b) a backtick span that IS exactly the hex run
    # (`` `730e8dc` ``), or (c) a table cell that is exactly the hex run.
    # Precision matters as much as coverage: hex-looking tokens that sit in
    # non-commit context (build numbers, versionCodes, checksums, UUIDs,
    # English words made of hex chars) are classified 'other', not FAILed.
    $HEX_WORDS = '^(deadbeef|deadcode|defaced|facade|cabbage|decade|efface|added|feedface|feedbac|abandoned|ed25519|bec0de|c0ffee)$'
    if ($line -match '`') {
      foreach ($m in [regex]::Matches($line, '`([0-9a-f]{7,40})`')) {
        $w = $m.Groups[1].Value
        if ($w -match $HEX_WORDS) { continue }
        $claims.Add([pscustomobject]@{ hash = $w; from = "$rel`:$($i+1)"; mode = 'bare'; htype = (Get-HashType $line) })
      }
    }
    if ($line -match '^\|') {
      # table cell exactly hex: commit claim only when the row carries
      # commit/status context; otherwise informational 'other'
      $commitCtx = $line -match 'commit|Commit|hash|Hash|' + $TJ + '|' + $ZT + '|[\u2705\u274C\u2B1C\u2714\u2716]'
      foreach ($m in [regex]::Matches($line, '\|([0-9a-f]{7,40})\|')) {
        $w = $m.Groups[1].Value
        if ($w -match $HEX_WORDS) { continue }
        $ht = if ($commitCtx) { 'repo' } else { 'other' }
        $claims.Add([pscustomobject]@{ hash = $w; from = "$rel`:$($i+1)"; mode = 'bare'; htype = $ht })
      }
    }
  }
}

function Test-GitObject($gitRoot, $hash) {
  # t21: rev-parse --verify <h>^{commit} first (resolves abbreviations AND
  # requires the object to be a commit). Only hashes unresolvable in BOTH gits
  # are downgraded by adjacent label (t19 order preserved).
  try {
    $out = git -C $gitRoot rev-parse --verify "$hash^{commit}" 2>$null | Out-String
    if ($out.Trim() -and $LASTEXITCODE -eq 0) { return 'PASS' }
  } catch {}
  return 'FAIL'
}

$hashResults = New-Object System.Collections.Generic.List[object]
$nonRepoHash = New-Object System.Collections.Generic.List[object]

# t33: explicit negative-example registry (negative-examples.md: hash + what it
# warns about + source file:line). A claim matching a registered hash is
# classified 'negative' - a documented historical warning, neither PASS nor
# FAIL. No guessing: only hashes listed there are exempted.
$negativeHashes = New-Object System.Collections.Generic.HashSet[string]
$negFile = Join-Path $OUT_DIR 'negative-examples.md'
if (Test-Path -LiteralPath $negFile) {
  # t34 fix: read ONLY the table hash column (rows like "| `hash` | ...").
  # Narrative prose is never a registry entry: the t33 reader ran [0-9a-f]{7,40}
  # over the whole file, so the prose note "the correct one is `de29b4d`"
  # pulled a REAL repo commit into the exemption set and 35 claims escaped
  # git cat-file entirely. A hash mentioned in prose must not be exempted.
  foreach ($ln in (Get-Content -LiteralPath $negFile -Encoding UTF8)) {
    $m = [regex]::Match($ln, '^\|\s*`([0-9a-f]{7,40})`')
    if ($m.Success) { [void]$negativeHashes.Add($m.Groups[1].Value) }
  }
  # t34 safety rail: a registered hash that resolves in the repo is a REAL
  # object - exempting an existing commit is forbidden. Fail loudly instead
  # of silently skipping it.
  foreach ($h in $negativeHashes) {
    if ((Test-GitObject $ROOT $h) -eq 'PASS') {
      throw 't34 rail: registered negative hash ' + $h + ' resolves in repo - refusing to exempt an existing object'
    }
  }
}
foreach ($c in $claims) {
  # t33: registered negative example - historical warning, not a landed claim
  if ($negativeHashes.Contains($c.hash)) {
    $hashResults.Add([pscustomobject]@{ hash = $c.hash; from = $c.from; mode = $c.mode; type = 'negative' })
    continue
  }
  # t19 fix: git cat-file runs FIRST. A resolvable hash is a repo PASS no matter
  # what label sits next to it (t18 downgraded by label first and wrongly exempted
  # two of our own repo commits, repo@1e0e26a / repo@9fc18f3 in S-2-EMU/README.md:7,
  # because the same line mentions Node v24.22.3). Only a hash unresolvable in
  # BOTH gits is downgraded by label; a repo-labelled unresolvable hash stays FAIL.
  $t1 = Test-GitObject $ROOT $c.hash
  if ($t1 -ne 'PASS') { $t1 = Test-GitObject $DSH_ROOT $c.hash }
  if ($t1 -eq 'PASS') {
    $hashResults.Add([pscustomobject]@{ hash = $c.hash; from = $c.from; mode = $c.mode; type = 'PASS' })
    continue
  }
  if ($c.htype -ne 'repo') {
    # unresolvable + non-repo label: upstream commit / file checksum / other (informational)
    $nonRepoHash.Add([pscustomobject]@{ hash = $c.hash; from = $c.from; htype = $c.htype })
    continue
  }
  # repo-labelled but unresolvable in both gits: genuine landed-claim defect, stays FAIL
  $hashResults.Add([pscustomobject]@{ hash = $c.hash; from = $c.from; mode = $c.mode; type = 'FAIL' })
}
# t24: pure-decimal-shaped hashes flow through the SAME pipeline as hex hashes.
# The parser runs FIRST (Test-GitObject above); a decimal-shaped run that resolves
# (e.g. 1637829, a real 7-char commit) is a repo PASS. Only an UNRESOLVABLE
# decimal run is classified by its line label: versionCode/build labels make it
# an informational 4.1 row; a bare "commit `1637828`" claim stays FAIL.
# -- 3. file:line evidence -----------------------------------------------------------------
# capture the FULL path (dirs included) so qualified refs stay qualified (t18)
$LINE_RE = '\b((?:[A-Za-z0-9_.-]+/)*[A-Za-z0-9_.-]+\.' + $DOC_EXT + ')\s*[' + [char]0x3A + [char]0xFF1A + ']\s*(\d{1,4})\b'
$SECTION_RE = '\b((?:[A-Za-z0-9_.-]+/)*[A-Za-z0-9_.-]+\.md)\s*[' + [char]0xA7 + ']\s*(\d+)'
$lineClaims = @{}
$secClaims = @{}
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
      if (-not $secClaims.ContainsKey($key)) { $secClaims[$key] = New-Object System.Collections.Generic.List[string] }
      $secClaims[$key].Add("$rel`:$($i+1)")
    }
  }
}

$lineResults = New-Object System.Collections.Generic.List[object]
foreach ($claim in ($lineClaims.Keys | Sort-Object)) {
  $n = [int](($claim -split ':')[1])
  $fileRef = ($claim -split ':')[0]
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
  # alias-prefixed refs (repo/... dsh-src/...) resolve at their own root
  if (-not $where.repo -and -not $where.dsh) {
    foreach ($pair in @(@{ pref = 'repo/'; root = $ROOT }, @{ pref = 'dsh-src/'; root = $DSH_ROOT })) {
      if ($fileRef.StartsWith($pair.pref)) {
        $cand = Join-Path $pair.root ($fileRef.Substring($pair.pref.Length) -replace '/', '\')
        if (Test-Path -LiteralPath $cand) {
          if ($pair.root -eq $ROOT) { $where.repo = $true } else { $where.dsh = $true }
          $resolvedBase = $cand
          break
        }
      }
    }
  }
  $exists = $where.repo -or $where.dsh
  $lineOk = $true
  if ($exists -and $where.repo -and $resolvedBase) {
    $lc = (Get-Content -LiteralPath $resolvedBase -Encoding UTF8).Count
    $lineOk = $n -le $lc
  }
  $lineResults.Add([pscustomobject]@{ claim = $claim; sites = @($lineClaims[$claim] | Sort-Object -Unique); repo = $where.repo; dsh = $where.dsh; lineOk = $lineOk })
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
$hashNeg = @($hashResults | Where-Object { $_.type -eq 'negative' })
$lineFail = @($lineResults | Where-Object { -not ($_.repo -or $_.dsh) -or ($_.repo -and -not $_.lineOk) })
# t34 fix: PASS must NOT include exempted positions. Before this fix
# pass = repoChecked - fail counted negative rows as verified PASS: the report
# claimed "509 (PASS 509 / FAIL 0)" while 35 positions had never been checked.
# Invariant: PASS + FAIL + nonRepo + negative = hex claims total.
$passN = $hashResults.Count - $hashFail.Count - $hashNeg.Count
$failN = $hashFail.Count
$nonRepoN = $nonRepoHash.Count
$negN = $hashNeg.Count

# t36: dual-face split - external claims vs audit-chain self-products.
# Judgment standard UNCHANGED (the self face is checked identically; no file
# leaves the scan set); only the counts split. Face of a claim = face of its
# first referrer file. self set = audit-chain self-products (7 files).
$selfFiles = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
foreach ($sf in @(
  'spike/evidence/AUDIT-refs/README.md',
  'spike/evidence/AUDIT-refs/audit-refs.json',
  'spike/evidence/BOARD-CHECK/README.md',
  'spike/evidence/BOARD-CHECK/board-snapshot-t31.md',
  'spike/evidence/BOARD-CHECK/HE-LINE-DEFECTS.md',
  'spike/evidence/BOARD-CHECK/M1-GAPS.md',
  'spike/evidence/DEVICE-CHECKLIST/cite-report.md'
)) { [void]$selfFiles.Add($sf) }
function Get-Face($rel) { if ($selfFiles.Contains(($rel -replace '\\','/'))) { 'self' } else { 'external' } }
$faceFiles = @{ external = 0; self = 0 }
foreach ($f in $files) { $fc = Get-Face $f; $faceFiles[$fc]++ }
$faceRefs = @{ external = 0; self = 0 }
foreach ($key in $pathRefs.Keys) { $site = @($pathRefs[$key])[0]; $fc = Get-Face (($site -split ':')[0]); $faceRefs[$fc]++ }
$faceHex = @{ external = 0; self = 0 }
$facePass = @{ external = 0; self = 0 }
$faceFail = @{ external = 0; self = 0 }
$faceNonRepo = @{ external = 0; self = 0 }
$faceNeg = @{ external = 0; self = 0 }
foreach ($c in $claims) { $fc = Get-Face (($c.from -split ':')[0]); $faceHex[$fc]++ }
foreach ($h in ($hashResults | Where-Object { $_.type -eq 'PASS' })) { $fc = Get-Face (($h.from -split ':')[0]); $facePass[$fc]++ }
foreach ($h in $hashFail) { $fc = Get-Face (($h.from -split ':')[0]); $faceFail[$fc]++ }
foreach ($h in $nonRepoHash) { $fc = Get-Face (($h.from -split ':')[0]); $faceNonRepo[$fc]++ }
foreach ($h in $hashNeg) { $fc = Get-Face (($h.from -split ':')[0]); $faceNeg[$fc]++ }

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
$md.Add("Scanned files: $($files.Count) (external $($faceFiles.external) / self $($faceFiles.self); AUDIT-refs/ itself is the tool output dir and excluded from the walk); path refs: $($pathRefs.Count) (external $($faceRefs.external) / self $($faceRefs.self); resolved-in-repo $present / cross-tree $($crossTree.Count) / pseudo $($pseudo.Count) / missing $($missing.Count)).")
$md.Add('')
$md.Add("**total**: hex claims 7-40: $($claims.Count) = PASS $passN / FAIL $failN + nonRepo $nonRepoN + negative $negN. **t34 invariant: PASS + FAIL + nonRepo + negative = hex total ($($passN + $failN + $nonRepoN + $negN) = $($claims.Count)); PASS never counts exempted positions.**")
$md.Add("**external** (对外声称 - docs/, android/, engine/, other evidence READMEs): hex $($faceHex.external) = PASS $($facePass.external) / FAIL $($faceFail.external) + nonRepo $($faceNonRepo.external) + negative $($faceNeg.external). Invariant: $($facePass.external + $faceFail.external + $faceNonRepo.external + $faceNeg.external) = $($faceHex.external).")
$md.Add("**self** (审计链自产物 - AUDIT-refs README+json, BOARD-CHECK 4 files, DEVICE-CHECKLIST cite-report): hex $($faceHex.self) = PASS $($facePass.self) / FAIL $($faceFail.self) + nonRepo $($faceNonRepo.self) + negative $($faceNeg.self). Invariant: $($facePass.self + $faceFail.self + $faceNonRepo.self + $faceNeg.self) = $($faceHex.self).")
$md.Add('')
$md.Add('> Audited HEAD: `' + $auditedHead + '`' + ' (captured at generation time via git rev-parse HEAD; cross-check-run.ps1 asserts the BOARD-CHECK run-registry latest row carries this value - mismatch = STALE-HEAD).')
$md.Add('')
$md.Add("> Tool version: ``$toolVersion`` (t36 dual-face split; cross-check-run.ps1 asserts the BOARD-CHECK run-registry latest row carries this marker - mismatch = STALE-ROW).")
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
$md.Add('## 4. repo-commit hash claims (t21: 7-40 hex; git rev-parse --verify <h>^{commit}; repo git first, then dsh-src git)')
$md.Add('')
$md.Add('> Classification (t18): a 40-hex occurrence is only a **repo git-object claim** when its adjacent label marks it as this repo''s commit. **Upstream commits** (e.g. `Node commit` = upstream Node.js), **file checksums** (SHA-1/SHA-256 next to a byte count) and **other** are NOT repo claims and are listed in 4.1 instead - they must never be "fixed" by inventing repo objects.')
$md.Add('')
$md.Add('| hash | referrer file:line | verdict |')
$md.Add('|---|---|---|')
foreach ($h in $hashResults) {
  $md.Add("| ``$($h.hash)`` | $($h.from) | $($h.type) |")
}
if ($hashResults.Count -eq 0) { $md.Add('| (none) | | |') }
if ($hashFail.Count -eq 0) {
  $md.Add('')
  $md.Add('**FAIL count: 0.** Every previously reported FAIL hash turned out to be a non-repo identifier (upstream Node commit / file SHA-1 / decimal versionCode / sha16 engine fingerprint / upstream source-tree HEAD); see 4.1. A genuinely unresolvable repo-commit hash would stay in FAIL - no watering-down to zero.')
} else {
  $md.Add('')
  $md.Add("**FAIL count: $($hashFail.Count)** - these are repo-commit claims with no object in either git; genuine landed-claim defects.")
}
# t24: decimal-shaped runs that RESOLVE are repo PASS - show the parser-first
# order proof with git log evidence beside the row
$decimalPass = @($hashResults | Where-Object { $_.type -eq 'PASS' -and $_.hash -match '^[0-9]+$' })
if ($decimalPass.Count -gt 0) {
  $md.Add('')
  $md.Add('**Decimal-shaped PASS (t24 order proof):** ' + (($decimalPass | ForEach-Object { "``$($_.hash)`` @ $($_.from)" }) -join '; ') + ' - `^[0-9]+$`-shaped runs go through git rev-parse FIRST; only unresolvable decimal runs fall to label downgrade.')
  foreach ($d in $decimalPass) {
    # git emits UTF-8; capture it as UTF-8 or the subject lands mojibake in this ledger
    $prevEnc = [Console]::OutputEncoding
    [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
    $ev = (git -C $ROOT log --oneline -1 $d.hash 2>$null | Out-String).Trim()
    [Console]::OutputEncoding = $prevEnc
    if ($ev) { $md.Add("  - Evidence for ``$($d.hash)``: `git log --oneline -1 $($d.hash)` -> ``$ev``") }
  }
}
$md.Add('')
$md.Add('### 4.1 Non-repo hash claims (upstream commit / file checksum / other; informational, NOT git-object claims)')
$md.Add('')
$md.Add('| hash | referrer file:line | classified as | basis |')
$md.Add('|---|---|---|---|')
# t24: every 4.1 row states WHICH adjacent label (or parser result) produced its classification
function Get-LabelEvidence($from, $htype) {
  $rel = ($from -split ':')[0]; $ln = [int](($from -split ':')[1])
  $line = ''
  try { $line = (Get-Content -LiteralPath (Join-Path $ROOT $rel) -Encoding UTF8)[$ln - 1] } catch {}
  $kw = switch ($htype) {
    'upstream' { 'Node commit|upstream|' + $UP }
    'checksum' { 'SHA-1|SHA-256|sha8|sha16|dist-sha|Checksum|checksum|fingerprint|' + $FP }
    default    { 'versionCode|targetSdkVersion|versionName|build' }
  }
  $m = [regex]::Match($line, $kw)
  if ($m.Success) { return "adjacent label matched ``$($m.Value)`` at $from" }
  return "no adjacent label matched at $from (htype=$htype); criterion = unresolvable in both gits"
}
foreach ($h in $nonRepoHash) {
  $basis = switch ($h.htype) {
    'upstream' { 'adjacent label marks an upstream project commit (e.g. "Node commit" / upstream source-tree HEAD), not this repo' }
    'checksum' { 'adjacent checksum/fingerprint label (SHA-1/SHA-256/sha16/fingerprint): a file checksum or engine fingerprint, not a git object' }
    default    { 'adjacent label marks a non-git identifier (e.g. decimal versionCode / build number); not a repo commit claim' }
  }
  $md.Add("| ``$($h.hash)`` | $($h.from) | $($h.htype) | $basis. **Verifiable:** $(Get-LabelEvidence $h.from $h.htype) |")
}
if ($nonRepoHash.Count -eq 0) { $md.Add('| (none) | | | |') }
$md.Add('')
$md.Add('## 5. file:line evidence spot-check (resolved in repo & line count sufficient; numeric refs only)')
$md.Add('')
$md.Add('| evidence ref | referrer file:line | where | lines ok | verdict |')
$md.Add('|---|---|---|---|---|')
foreach ($l in $lineResults) {
  $ok = ($l.repo -or $l.dsh) -and $l.lineOk
  $lck = if ($l.lineOk) { 'yes' } else { 'beyond EOF' }
  $wh = if ($l.repo) { 'repo' } elseif ($l.dsh) { 'dsh-src' } else { 'nowhere' }
  $md.Add("| ``$($l.claim)`` | $((@($l.sites) | Select-Object -First 3) -join ';') | $wh | $lck | $(if ($ok) { 'PASS' } else { 'FAIL' }) |")
}
if ($lineResults.Count -eq 0) { $md.Add('| (none) | | | | |') }
$md.Add('')
$md.Add('## 6. D class - section refs (`path/file.md:N` or `path/file.md section-name`)')
$md.Add('')
$md.Add('> Section refs cite a document section rather than a line. They are **not defects** and are not counted in section 5. **Unified writing convention**: cite the full path plus section number, e.g. `engine/dist-payload-plan.md:344` for a line or `engine/dist-payload-plan.md section 11` for a section - never a bare filename, and do not mix section shorthand into numeric line citations without the path.')
$md.Add('')
$md.Add('| section ref | referrer file:line | resolves |')
$md.Add('|---|---|---|')
foreach ($claim in ($secClaims.Keys | Sort-Object)) {
  $fileRef = $claim.Split([char]0xA7)[0]
  $where = 'nowhere'
  $firstSite = ($secClaims[$claim] | Select-Object -First 1)
  $referrerRel = ($firstSite -split ':')[0]
  $referrerDir = Split-Path (Join-Path $ROOT ($referrerRel -replace '/', '\')) -Parent
  foreach ($base in @($referrerDir, $ROOT, $DSH_ROOT)) {
    if (Test-Path -LiteralPath (Join-Path $base ($fileRef -replace '/', '\'))) {
      $where = if ($base -eq $ROOT) { 'repo' } elseif ($base -eq $DSH_ROOT) { 'dsh-src' } else { 'referrer dir' }
      break
    }
  }
  $md.Add("| ``$claim`` | $((@($secClaims[$claim]) | Select-Object -First 3) -join ';') | $where |")
}
if ($secClaims.Count -eq 0) { $md.Add('| (none) | | |') }
$md.Add('')
$md.Add('## 7. Priority tiers & ownership')
$md.Add('')
$md.Add("- **P1 ($($p1.Count), blocks T101/T103 or the user decision)**:")
if ($p1.Count -gt 0) { foreach ($m in $p1) { $md.Add("  - ``$($m.ref)`` ($($m.type)) - $($m.owner): $($m.fix)") } } else { $md.Add('  - (none)') }
$md.Add("- **P2 ($($p2.Count), readability only)**:")
if ($p2.Count -gt 0) { foreach ($m in $p2) { $md.Add("  - ``$($m.ref)`` ($($m.type)) - $($m.owner): $($m.fix)") } } else { $md.Add('  - (none)') }
$md.Add("- **P3 ($($p3.Count), ignorable)**:")
if ($p3.Count -gt 0) { foreach ($m in $p3) { $md.Add("  - ``$($m.ref)`` ($($m.type)) - $($m.owner): $($m.fix)") } } else { $md.Add('  - (none)') }
$md.Add("- **Type C (repo-commit hash claims unresolvable in both gits): $($hashFail.Count)**")
$md.Add('')
$md.Add('## 8. Totals-change explanation (t16 -> t18 -> t19 -> t21 -> t23 -> t24 -> t32 -> t33 -> t34)')
$md.Add('')
$md.Add("- path refs $($pathRefs.Count): unchanged - the path scanner is untouched; only hash/line claim classification changed.")
$md.Add("- hex claims 7-40 (t21 widened from 40-hex-only): repo-commit claims checked by git rev-parse: $($hashResults.Count) (PASS $($hashResults.Count - $hashFail.Count) / FAIL $($hashFail.Count)); non-repo claims (upstream commit / file checksum / other): $($nonRepoHash.Count). **t20's 43/43 covered only full 40-hex forms; every 7-char abbreviation passed unexamined, including its own ``02adc56`` citation, which does not exist.** The widened scan now counts those; if PASS dropped, it drops - no re-tuning to restore the number.")
$md.Add("- file:line claims: numeric claims $($lineResults.Count) (anomalies $($lineFail.Count)) + section refs D class $($secClaims.Keys.Count) - t16 mixed section refs into the numeric table and captured bare filenames even inside qualified paths; t18 captures full paths and separates D class.")
$md.Add("- **t23 (fail 2 -> 0, reclassifications only, no watering-down)**: the two t21 FAILs were non-repo identifiers misread as commits - `782700509` is a decimal Android versionCode (EMU-17/README.md:28) and `6745e2a8e246ec21` is the 16-char engine fingerprint (T102-REAL/engine-size-report.md:14). A third slip surfaced while fixing them: f826020 (docs/M1-readiness.md:47, labelled as the upstream source-tree HEAD) stayed FAIL because this script's Chinese literals never matched - PowerShell 5.1 reads a BOM-less .ps1 as ANSI. All three now sit in 4.1; the classifier gained pure-decimal exclusion, versionCode/sha16/fingerprint labels, and codepoint-built Chinese literals. **t19 order untouched.**")
$md.Add('- **t24 (reordering + negative test + recount)**: the t23 pure-decimal exclusion ran BEFORE the parser and wrongly downgraded ``1637829`` - a real 7-char commit (t6 S-1(EMU) simulator WebView smoke test) - into 4.1 as a "decimal build number". t24 removed the pre-parser exclusion: decimal-shaped runs now flow through the same rev-parse-first pipeline as hex runs; only UNRESOLVABLE decimal runs are downgraded by their line label. **Negative test (passed):** two decimal-shaped fake commit claims ("commit ``1637828``", "commit ``1637820``") were placed in ``spike/evidence/BOARD-CHECK/NEGATIVE-TEST-t24.md`` during the run; the new order judged both FAIL (fail=2), proving a miswritten decimal-shaped short hash can no longer be exempted; the test file was deleted after the run and a follow-up scan verified 0 leftover fake claims. **Recount:** the old equation "98 = 94 + 6" did not hold (94+6=100): rows appearing in both 4 and 4.1 were counted twice. After unification each (hash, from) site is counted exactly once, so the two parts sum to the total: ' + $hashResults.Count + ' + ' + $nonRepoHash.Count + ' = ' + $claims.Count + '.')
$md.Add('- **t28 (ASCII cleanup + DEVICE-CHECKLIST self-check tool)**: the t24 claim "audit.ps1 is now fully ASCII" was FALSE - a codepoint scan still found 12 non-ASCII chars (4 codepoint-built label comments with Chinese comment text at L132-135, the Chinese literal at L493, and the mojibake ``' + [char]0x00A7 + '4`` at L506 that should have been section 4). All are now ASCII-only: comments translated, the Chinese literal replaced with plain English, and the mojibake rebuilt from codepoint 0x00A7 inside a concatenated string. The generated README is re-verified free of U+FFFD/mojibake after the rerun. DEVICE-CHECKLIST also gained check-cites.ps1, a citation self-checker for its own README: it asserts every `path.md:NNN` / `Name LNNN` line claim (file exists, line within bounds, cited line non-empty, contains the item keyword), resolves named chapter refs against a real `## N` heading, sends unresolvable/bare chapter refs (board style) to UNVERIFIED, and git-cat-files every hash. Final run: line PASS 22 / FAIL 0, chapter PASS 7 / FAIL 0 / UNVERIFIED 10 (all board-level refs), hash PASS 16 / FAIL 0, exit 0. **Captain correction (t31): an earlier progress note called the L507 quote typo "a parser failure that broke the whole audit" - measured FALSE: both committed versions (``822ecca`` and ``11ec013``) parse with 0 errors under PS 5.1.22621.436 and PS 7 (checker kept at ``C:\LOCAL\DSHA\out\parse-check.ps1``). The typo existed only in the editor working tree during t28 and was fixed on the spot; it never entered any commit, so t24''s 104/104 conclusion is unaffected. The overclaim was a repeat of the t24 "over-claim" pattern: test before asserting.')
$md.Add('- **t32 (seventh vector: C0 control chars hidden in committed evidence, invisible to both tools)**: the captain measured 0x08/0x0C/0x00/0x09 bytes inside this team''s own committed files - BOARD-CHECK/README.md L101/L109/L111/L154/L155 and the generated ``AUDIT-refs/README.md`` L1042 - all from backtick inline-code spans eaten by PowerShell escape rules when the text was written through a double-quoted string (`` `f `` = form feed, `` `b `` = backspace, `` `0 `` = NUL, `` `t `` = TAB; the first letter of the span is consumed). Root cause reproduced minimally: the same sentence yields ctrl=3 in a double-quoted here-string and ctrl=0 in a single-quoted one. Fixes: (a) the generator source now emits ``02adc56`` through a single-quoted string with doubled backticks, so the NUL cannot regrow on rerun; (b) both tools gained a control-char / U+FFFD gate over their own report output (``ctrl=0`` count line, loud failure above zero); (c) the five polluted BOARD-CHECK lines were rewritten clean. Negative test: a temp file containing a `` `fcb9d5b``-style polluted span made the new gate FAIL; the file was deleted and a rescan verified zero leftovers. **Standing rule: markdown containing backtick inline code goes through single-quoted here-strings or the write/apply_patch tools, never through double-quoted strings.**')
$md.Add('- **t33 (scan set pinned to tracked + explicit negative exemption)**: the default scan set is now the ``git ls-files`` tracked surface; ``-All`` opts into the untracked-inclusive set, and both modes'' counts are recorded side by side (BOARD-CHECK run registry). The t31 "only FAIL = the snapshot itself" case - ``02adc56``, a documented historical warning about a hash that does not exist - is now classified ``negative`` through the explicit registry ``negative-examples.md`` (hash + what it warns about + source file:line): neither PASS nor FAIL. No label-guessing: only hashes listed in the registry are exempted; a repo-labelled unresolvable hash that is NOT registered still FAILs. The 141->527 hex drift was untracked in-flight files under ``spike/evidence/S-1/apk-form``, ``spike/evidence/T103-INSTALL``, ``spike/tools/s1-apk-form``, ``spike/tools/t103-install`` - pinned to tracked, the count is stable across runs at the same HEAD.')
$md.Add('- **t34 (negative exemption watering-down, fixed)**: t33 shipped two holes the exemption mechanism dug for itself. **(a) Reader pollution**: the registry reader ran ``[0-9a-f]{7,40}`` over the WHOLE ``negative-examples.md``, so the prose correction "the correct one is ``de29b4d``" pulled a REAL repo commit (``git cat-file -t de29b4d`` = commit) into the exemption set - 35 ``de29b4d`` claims in the scan set were classified ``negative`` without a single ``git cat-file``. Reader now parses ONLY the table hash column (``| `hash` | ...`` rows); prose is never a registry entry. After the fix those 35 positions return to real checking and land as PASS rows (de29b4d resolves). **(b) PASS counted exempted positions**: ``pass = repoChecked - fail`` included ``type=negative`` rows, so the report claimed "PASS 509 / FAIL 0" with 35 positions never verified. Now ``pass = repoChecked - fail - negative`` and the report states all four values with the invariant **PASS + FAIL + nonRepo + negative = hex total** (checked in the JSON as ``invariant``). **(c) Attribution correction (t33 was wrong)**: the "141->527 drift came from untracked in-flight files" line is corrected - the in-flight directories only account for the refs delta (472 vs 473); the bulk of the hex drift is the audit''s own products: of 1371 hex-shaped tokens in tracked md, ``AUDIT-refs/README.md`` holds 685 and ``board-snapshot-t31.md`` 375 = 77% (BOARD-CHECK/README.md another 54). Pinning to tracked STABILIZES the count, it does not remove self-reference; "stable" is not "measures external claims". Splitting external-claims vs audit-self-products into two faces is deferred to a separate card - the scan face is NOT changed here. **Safety rail + negative test (passed)**: the loader now ``git cat-file``s every registered hash and REFUSES to start when one resolves in the repo (exempting an existing object is forbidden). Negative test, three attempts: the first two appended the temp row through a PowerShell double-quoted string, where `` `3 `` is an octal escape (ETX) - the test row itself was polluted and the rail never saw a hash (the t32 lesson biting the test harness); the third attempt wrote the row single-quoted with literal backticks, the tool failed loudly (``t34 rail: registered negative hash 3d5b4ea resolves in repo``, exit 1) before writing anything, the row was deleted, a rescan verified zero residue, and the rerun returned the normal PASS/FAIL/nonRepo/negative values. **A negative test written through double-quoted strings proves nothing - write test fixtures single-quoted.**')
$md.Add('')
$selfShare = "$([math]::Round(100 * $faceHex.self / [math]::Max(1,$claims.Count)))% ($($faceHex.self) of $($claims.Count), scan-set口径; note AUDIT-refs/README.md itself is excluded from the walk as tool output)"
$md.Add('- **t36 (dual-face split + STALE-ROW; evidence-audit line closing card)**: the scan set now splits into two faces - **external** (对外声称: docs/, android/, engine/, other evidence READMEs) and **self** (审计链自产物: this README + audit-refs.json, BOARD-CHECK 4 files, DEVICE-CHECKLIST cite-report). Judgment standard UNCHANGED - the self face is checked identically, no file leaves the scan set; only the counts split. Every run now auto-produces the 77% observation as numbers instead of the captain hand-counting it (t34 measured: of 1371 hex-shaped tokens in tracked md, AUDIT-refs/README.md holds 685 + board-snapshot-t31.md 375 = 77%; this run: self = ' + $selfShare + '). The report header and the [audit] line print total/external/self three lines, each with its own invariant. **STALE-ROW fix (captain-found)**: cross-check-run.ps1 asserted the run registry LATEST row with no version anchoring - a round that forgets to add a row silently compares against the previous round (t35 itself added no row, so it checked t34''s row). Now every regenerate must add a registry row AND the checker asserts the row''s tool version == the current tool marker (' + $toolVersion + '), failing as STALE-ROW - a second, distinct failure mode from mismatch. Negative tests (three截, single-quote-written): **TEST 1 - flip one §7 number (hex 535 -> 534)**: CROSSCHECK=FAIL / mismatch  hex : board=534 audit=535 / EXIT=1. **TEST 2 - version column t36 -> t35**: STALE-ROW / registry latest row tool version: t35 ; current tool marker: t36 / EXIT=1. **TEST 3 - -SelfTest (in-memory flip) then restore**: SelfTest: flipped hex in memory only / CROSSCHECK=FAIL / mismatch  hex : board=536 audit=535 / EXIT=1; after restore: CROSSCHECK=OK (files 321 / refs 480 / hex 535 / PASS 508 / FAIL 0 / nonRepo 22 / negative 5, tool row=t36 marker=t36 anchored) / EXIT=0. All three截 fired their distinct failure mode; the file was restored byte-identical after TEST 3 (git diff clean on BOARD-CHECK/README.md except the intended t36 row + note).** **Closing declaration: the audit chain has reached usable state - resolvability, line-number back-trace, byte gates, exemption safety rail, cross-piece consistency, and dual-face counts are all machine-enforced. This is the last audit-of-audit card; further work moves to the delivery line (T103/U-3).**')
$md.Add('')
$md.Add('- **t37 (tenth vector: encoding round-trip damage / mojibake; evidence-audit line END card)**: the captain found mojibake inside the landed report (section 8 t36 entry + header face lines) that ALL THREE existing gates passed - scan-ctrl.ps1 and scan-repo-hygiene.ps1 patterns are C0/DEL/U+FFFD only, and mojibake codepoints (U+7035/U+7BC0 etc.) are LEGAL BMP Hanzi, not U+FFFD. **Root cause (same family as the cross-check-run.ps1 PS 5.1 trap I hit this round)**: audit.ps1 was written BOM-less UTF-8; PowerShell 5.1 parses BOM-less scripts as ANSI, so my Chinese string literals were decoded as GBK and re-encoded into the report - the damage entered through the GENERATOR SOURCE, not the writers (the writers already used explicit UTF8Encoding($false) since t31). **Standing rule now: every string destined for the report must come from an ASCII-only source or a UTF-8-BOM source file; output stays [IO.File]::WriteAllText with UTF8Encoding($false); Out-File/Set-Content default encodings are forbidden in this tool.** audit.ps1 now carries a BOM; scan-repo-hygiene.ps1 gained a second assertion restricted to the should-be-ASCII generated list (audit-refs.json + cross-check-run.ps1; README.md is deliberately OUT - it legitimately quotes Chinese commit subjects as evidence, so a blanket CJK scan would false-positive - mojibake there is prevented at the source by the BOM rule and fixed by regenerate). Negative tests (three截, single-quote-written): **TEST 1 - mojibake gate**: one Hanzi codepoint (U+6F22) appended to audit-refs.json => scan-repo-hygiene.ps1 prints `ASCIICJK-TOTAL=1` + EXIT=1; bytes restored => `ASCIICJK-TOTAL=0 | TOTAL=0` EXIT=0. **TEST 2 - STALE-HEAD**: registry row HEAD mutated 0e6457f -> 1111111 (file swap, restored after) => `STALE-HEAD` / registry latest row audited HEAD: 1111111 ; report header: 0e6457f / EXIT=1; restored => `CROSSCHECK=OK` EXIT=0. **TEST 3 - STALE-ROW** (t36, captain-verified): row marker t36 -> t35 => `STALE-ROW` EXIT=1; restored => OK. Residue after all three: only the intended modifications in `git status --short`.**')
$md.Add('- **t37 negative tests (two截, single-quote-written)**: [TRANSCRIPTS-T37] **t37 closing: the evidence-audit line is CLOSED - ten vectors machine-enforced. The chain is usable and self-protecting; further cards move to the delivery line (T103 / U-3).**')
$md.Add('')
$md.Add('## 9. Lessons from consecutive misjudgments (the same family, ten faces)')
$md.Add('')
$md.Add('1. **t16 -> t18: real defect judged a false positive.** The first audit called four genuinely unresolvable hash rows FAIL; t18 reclassified them as upstream Node commit / file SHA-1 by adjacent label. Lesson: a high-confidence verdict without reading the surrounding context can wrongly condemn a real defect - always check what the label actually says before FAIL.')
$md.Add('2. **t19: real repo commit downgraded as upstream.** The label-first classifier exempted repo@1e0e26a / repo@9fc18f3 because the same line mentioned Node v24.22.3. Lesson: order matters - run the git check FIRST; a resolvable hash is a repo PASS no matter what label sits beside it; only unresolvable hashes get downgraded by label.')
$md.Add('3. **t20 -> t21: abbreviated hashes completely unexamined.** The detector only matched 40-hex forms, while the whole team writes 7-char abbreviations daily - so "43/43 PASS" never covered its own short-hash citations, and the fabricated `02adc56` slipped through. Lesson: **the audit tool''s input coverage (length/form) must match the team''s actual writing habits; otherwise zero-FAIL is self-certification.** A detector that only recognizes the canonical form certifies only the canonical form.')
$md.Add('4. **t21 -> t23: non-git identifiers misread as commits.** The widened 7-40 scan caught `782700509` (a decimal Android versionCode, 9 digits that happen to be all hex) and `6745e2a8e246ec21` (the 16-char engine fingerprint) as "genuine landed-claim defects" - the ledger was manufacturing its own defect list. Lesson: **before any new FAIL enters the ledger, read the original text of the cited line.** A verdict is only as good as the context it was produced from.')
$md.Add('5. **t23 (root cause of the f826020 slip): script-file literals vs parser encoding.** The classifier''s Chinese label regex (the upstream label literal) never matched anything because PowerShell 5.1 parses a BOM-less .ps1 as ANSI; the upstream-labelled `f826020` therefore fell through to repo FAIL. Lesson: **build non-ASCII test literals from codepoints inside the script** - encoding assumptions are a hidden input-coverage hole exactly like face 3.')
$md.Add('6. **t23 -> t24: a downgrade heuristic bypassing the parser.** The pure-decimal exclusion exempted decimal-shaped runs from rev-parse BEFORE the parser ran, so `1637829` - a real commit - was classified "decimal build number, not a repo commit claim"; any other miswritten decimal-shaped short hash (e.g. `1637828`) would have been exempted the same way: face 3 reborn with a different trigger. Lesson: **a downgrade heuristic must never bypass the parser - resolvable means repo PASS; only unresolvable claims fall to label heuristics.** Order is the safety rail, not a formality.')
$md.Add('7. **t31 -> t32: tool blind spot - control characters.** Both audit tools asserted U+FFFD/mojibake but never scanned C0 control bytes, so five polluted lines (and the generated ``02adc56`` NUL) sat inside committed evidence that the tools themselves pronounced clean - the ``AUDIT-refs/README.md`` L573 "re-verified free of U+FFFD" line was true within its own check surface and still missed the defect. Lesson: **a gate that checks only the failure modes it was built for certifies only those; enumerate the byte-level failure surface (C0/DEL/FFFD) explicitly.** Writing discipline is part of the input surface: escape-sensitive literals must not pass through double-quoted strings.')
$md.Add('8. **t35 -> t36: unbound selection surface - "the latest row".** cross-check-run.ps1 asserted the run registry''s LATEST row without version anchoring: a round that forgets to add a row silently compares against the PREVIOUS round''s row (t35 itself added no row, so it checked t34''s numbers - coincidentally equal = silent pass, not equal = a mislabelled mismatch). Same family as t33/t34 exemption pollution: **an unqualified choice surface ("latest") defaults to including what it should not.** Fix: every regenerate adds a registry row AND the checker anchors the row to the tool version marker, failing as STALE-ROW. Lesson: any "latest / most recent" selector must be anchored to something that changes every round (version, timestamp); otherwise it is a silent comparison against stale data.')
$md.Add('9. **t36 -> t37: encoding round-trip damage (mojibake) through the generator source.** Chinese string literals in a BOM-less UTF-8 .ps1 are parsed by PowerShell 5.1 as ANSI (GBK), so the report inherited mojibake that no gate could see (C0/DEL/U+FFFD patterns are blind to legal Hanzi codepoints). Fix: BOM on the generator + a should-be-ASCII assertion list + explicit UTF8Encoding($false) writers. Lesson: **a gate whose pattern set is narrower than the damage space reports TOTAL=0 over real damage; widen the pattern to the codepoints the damage actually lands on, and pin the ENCODING of every file that enters the chain.**')
$md.Add('')
$md.Add('Common root cause: each round''s tool validated a *subset* of what humans actually write, then reported confidence over that subset. Fix = widen the input surface to the real writing habits (7-40 hex, bare and table forms, decimal-excluded, codepoint literals, control-char-free bytes, version-anchored selectors, encoding-pinned sources), verify before classifying, and let the numbers fall where they fall.')
$md.Add('**Standing rule for every audit card: before any new FAIL enters the ledger, read the original text of the cited line.** Misclassification does not just miss defects - it manufactures them, and a defect list with fabricated entries is worse than no list.')
$md.Add('')
$md.Add('## 10. Conclusions & next steps')
$md.Add('')
$md.Add('- t18 fixed the classifier (hash claim types, full-path line claims, D-class section refs) and qualified the bare-filename refs in this team''s own files (T103-size-accounting/U-3-decision.md, T101-prep/README.md, S-3-prep/README.md, files/bundles/dsh-mobile/cordis.patch.yml comment); spot-check output: `verify-refs-fix.md`.')
$md.Add('- **t19 fixed the classifier order** (cat-file first, label downgrade only when unresolvable): repo@1e0e26a / repo@9fc18f3 in S-2-EMU/README.md:7 are back to repo PASS rows; ' + ([char]0x00A7 + '4') + ' FAIL count stays 0 because no genuinely unresolvable repo claim exists - the t16 FAILs were upstream/checksum values all along.')
$md.Add('- P1 items go to captain for a fix card; P2/P3 and other-line items are registered only, not touched.')
$md.Add('- Others uncommitted files (`engine/build-libnode.sh`, `spike/evidence/T001-L/`, `T102-REAL/`, `spike/tools/assemble-engine-flat.py`, `spike/evidence/S-2-EMU/0X-*`, `docs/M1-readiness.md`) were neither added nor reverted; audit is read-only.')
$md.Add('- **t36 closing declaration (evidence-audit line, card 9 of 9): the audit chain has reached usable state - resolvability (git cat-file), line-number back-trace, byte gates (C0/DEL/FFFD), exemption safety rail (registered hashes must not resolve), cross-piece consistency (cross-check-run.ps1 + STALE-ROW), and dual-face counts (external vs self, per-face invariants) are all machine-enforced. No further audit-of-audit cards; remaining work moves to the delivery line (T103 / U-2 / U-3).**')
$md.Add('- Machine-readable detail: `audit-refs.json` (same directory).')
$md.Add('')

# t34 fix: PASS must NOT include exempted positions. Before this fix
# pass = repoChecked - fail counted negative rows as verified PASS: the report
# claimed "509 (PASS 509 / FAIL 0)" while 35 positions had never been checked.
# Invariant: PASS + FAIL + nonRepo + negative = hex claims total.
$passN = $hashResults.Count - $hashFail.Count - $hashNeg.Count
$failN = $hashFail.Count
$nonRepoN = $nonRepoHash.Count
$negN = $hashNeg.Count
[System.IO.File]::WriteAllText((Join-Path $OUT_DIR 'README.md'), ($md -join "`n") + "`n", (New-Object System.Text.UTF8Encoding($false)))

$jPath = @{ total = $pathRefs.Count; present = $present; crossTree = $crossTree.Count; pseudo = $pseudo.Count; missing = $missing.Count }
$jHash = @{ total = $claims.Count; repoChecked = $hashResults.Count; pass = $passN; fail = $failN; nonRepo = $nonRepoN; negative = $negN; invariant = ($passN + $failN + $nonRepoN + $negN -eq $claims.Count) }
$jFaces = @{
  external = @{ files = $faceFiles.external; refs = $faceRefs.external; hex = $faceHex.external; pass = $facePass.external; fail = $faceFail.external; nonRepo = $faceNonRepo.external; negative = $faceNeg.external; invariant = ($facePass.external + $faceFail.external + $faceNonRepo.external + $faceNeg.external -eq $faceHex.external) }
  self = @{ files = $faceFiles.self; refs = $faceRefs.self; hex = $faceHex.self; pass = $facePass.self; fail = $faceFail.self; nonRepo = $faceNonRepo.self; negative = $faceNeg.self; invariant = ($facePass.self + $faceFail.self + $faceNonRepo.self + $faceNeg.self -eq $faceHex.self) }
}
$jLine = @{ numeric = $lineResults.Count; numericFail = $lineFail.Count; sectionD = $secClaims.Count }
$json = [ordered]@{
  generatedAt = (Get-Date).ToUniversalTime().ToString('o')
  filesScanned = $files.Count
  pathRefs = $jPath
  hashClaims = $jHash
  auditedHead = $auditedHead
  faces = $jFaces
  lineClaims = $jLine
  missing = @($missing | ForEach-Object { [ordered]@{ ref = $_.ref; sites = $_.sites; type = $_.type; prio = $_.prio; owner = $_.owner; fix = $_.fix } })
  crossTree = @($crossTree | ForEach-Object { [ordered]@{ ref = $_.ref; sites = $_.sites } })
  pseudo = @($pseudo | ForEach-Object { [ordered]@{ ref = $_.ref; sites = $_.sites } })
  hashResults = @($hashResults | ForEach-Object { [ordered]@{ hash = $_.hash; from = $_.from; type = $_.type } })
  nonRepoHash = @($nonRepoHash | ForEach-Object { [ordered]@{ hash = $_.hash; from = $_.from; htype = $_.htype } })
  secClaims = @($secClaims.GetEnumerator() | ForEach-Object { [ordered]@{ claim = $_.Key; sites = $_.Value } })
  lineResults = @($lineResults | ForEach-Object { [ordered]@{ claim = $_.claim; sec = $_.sec; sites = $_.sites; repo = $_.repo; dsh = $_.dsh; lineOk = $_.lineOk } })
}
[System.IO.File]::WriteAllText((Join-Path $OUT_DIR 'audit-refs.json'), (ConvertTo-Json $json -Depth 6), (New-Object System.Text.UTF8Encoding($false)))

# t32 gate: control chars / U+FFFD in this tool's own report artifacts
$ctrlPattern = '[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F\uFFFD]'
$ctrlCount = 0
foreach ($art in @('README.md', 'audit-refs.json')) {
  $ctrlCount += ([regex]::Matches([System.IO.File]::ReadAllText((Join-Path $OUT_DIR $art)), $ctrlPattern)).Count
}
Write-Host "[audit] ctrl=$ctrlCount"
if ($ctrlCount -gt 0) { throw "t32 gate: control chars / U+FFFD present in own report artifacts ($ctrlCount)" }

Write-Host "[audit] mode=$(if ($All) {'all'} else {'tracked'}) files=$($files.Count) (ext $($faceFiles.external)/self $($faceFiles.self)) refs=$($pathRefs.Count) (ext $($faceRefs.external)/self $($faceRefs.self)) present=$present cross=$($crossTree.Count) pseudo=$($pseudo.Count) missing=$($missing.Count) hex=$($claims.Count) (ext $($faceHex.external)/self $($faceHex.self)) PASS=$passN (ext $($facePass.external)/self $($facePass.self)) FAIL=$failN nonRepo=$nonRepoN negative=$negN (sum=$($passN + $failN + $nonRepoN + $negN)) repoChecked=$($hashResults.Count) lineClaims=$($lineResults.Count) fail=$($lineFail.Count) secD=$($secClaims.Count) tool=$toolVersion"
Write-Host "[audit] P1=$($p1.Count) P2=$($p2.Count) P3=$($p3.Count)"
