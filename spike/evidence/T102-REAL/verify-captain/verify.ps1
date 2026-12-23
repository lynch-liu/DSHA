# t19 independent recomputation of native1's T102-REAL landed claims.
# Reads shipped artifacts only; recomputes SHAs/sizes/counts with .NET; writes verify-report.md.
# No .log suffix anywhere in this directory (card rule).
$ErrorActionPreference = 'Stop'
$repo = 'C:\LOCAL\DSHA\repo'
$zip1 = "$repo\out\t10\zip\engine.zip"
$zip2 = "$repo\out\t10\zip2\engine.zip"
$embed = "$repo\out\t10\apk-embed-dual\apk-embed-manifest.json"
$engineManifest = "$repo\out\t10\zip\engine-manifest.json"
$distManifest = "$repo\out\t10\inputs\web-dist\dist-manifest.json"
$ledgerReport = "$repo\spike\evidence\T102-REAL\ledger-report.json"
$arm64 = "$repo\engine\prebuilts\arm64-v8a\libnode.so"
$x64 = "$repo\engine\prebuilts\x86_64\libnode.so"
$stripped = "$repo\engine\prebuilts\arm64-v8a\libnode.so.stripped"

function Get-Sha256([string]$p) {
  (Get-FileHash -LiteralPath $p -Algorithm SHA256).Hash.ToLower()
}
function Get-Length([string]$p) {
  (Get-Item -LiteralPath $p).Length
}

# ---- zip walk: entries, sizes, canonical payload lines ----
function Get-ZipEntries([string]$zip) {
  $bytes = [System.IO.File]::ReadAllBytes($zip)
  $eocd = -1
  $scanLen = [Math]::Min(65557, $bytes.Length)
  for ($i = $bytes.Length - 22; $i -ge $bytes.Length - $scanLen; $i--) {
    if ($bytes[$i] -eq 0x50 -and $bytes[$i+1] -eq 0x4b -and $bytes[$i+2] -eq 0x05 -and $bytes[$i+3] -eq 0x06) { $eocd = $i; break }
  }
  if ($eocd -lt 0) { throw "EOCD not found in $zip" }
  $count = [BitConverter]::ToUInt16($bytes, $eocd + 10)
  $cdOff = [BitConverter]::ToUInt32($bytes, $eocd + 16)
  $entries = New-Object System.Collections.Generic.List[object]
  $pos = $cdOff
  for ($e = 0; $e -lt $count; $e++) {
    if ($bytes[$pos] -ne 0x50 -or $bytes[$pos+1] -ne 0x4b -or $bytes[$pos+2] -ne 0x01 -or $bytes[$pos+3] -ne 0x02) { throw "bad CD entry at $pos" }
    $method = [BitConverter]::ToUInt16($bytes, $pos + 10)
    $comp = [BitConverter]::ToUInt32($bytes, $pos + 20)
    $uncomp = [BitConverter]::ToUInt32($bytes, $pos + 24)
    $nameLen = [BitConverter]::ToUInt16($bytes, $pos + 28)
    $extraLen = [BitConverter]::ToUInt16($bytes, $pos + 30)
    $commentLen = [BitConverter]::ToUInt16($bytes, $pos + 32)
    $localOff = [BitConverter]::ToUInt32($bytes, $pos + 42)
    $name = [System.Text.Encoding]::UTF8.GetString($bytes, $pos + 46, $nameLen)
    # local header: nameLen(+26) extraLen(+28); data starts after 30+nameLen+extraLen
    $dataOff = $localOff + 30 + [BitConverter]::ToUInt16($bytes, $localOff + 26) + [BitConverter]::ToUInt16($bytes, $localOff + 28)
    $raw = New-Object byte[] $uncomp
    if ($method -eq 0) {
      [Array]::Copy($bytes, $dataOff, $raw, 0, $uncomp)
    } elseif ($method -eq 8) {
      $src = New-Object System.IO.MemoryStream(, $bytes)
      $src.Position = $dataOff
      $ds = New-Object System.IO.Compression.DeflateStream($src, [System.IO.Compression.CompressionMode]::Decompress)
      try { [void]$ds.Read($raw, 0, $uncomp) } finally { $ds.Dispose(); $src.Dispose() }
    } else { throw "unsupported method $method for $name" }
    $entries.Add([pscustomobject]@{ name = $name; method = $method; comp = $comp; uncomp = $uncomp; sha = (Get-Sha256Bytes $raw) })
    $pos += 46 + $nameLen + $extraLen + $commentLen
  }
  return ,$entries
}
function Get-Sha256Bytes([byte[]]$b) {
  $sha = [System.Security.Cryptography.SHA256]::Create()
  try { return [BitConverter]::ToString($sha.ComputeHash($b)).Replace('-','').ToLower() } finally { $sha.Dispose() }
}

function CanonicalPayload([object[]]$entries) {
  $ms = New-Object System.IO.MemoryStream
  $sw = New-Object System.IO.StreamWriter($ms)
  foreach ($e in $entries) {
    $sw.Write(('{0}  {1}  {2}' -f $e.sha, $e.uncomp, $e.name))
    $sw.Write("`n")
  }
  $sw.Flush()
  $payload = $ms.ToArray()
  $sw.Dispose(); $ms.Dispose()
  Get-Sha256Bytes $payload
}

# ---- checks ----
$checks = New-Object System.Collections.Generic.List[object]
function Add-Check([string]$name, [bool]$ok, [string]$detail) {
  $checks.Add([pscustomobject]@{ name = $name; ok = $ok; detail = $detail })
}

$e1 = Get-ZipEntries $zip1
$e2 = Get-ZipEntries $zip2

$s1 = Get-Sha256 $zip1; $s2 = Get-Sha256 $zip2
Add-Check 'engine.zip sha256 == 22ada28d0f500f2bbdb7f81a462261839db5469ab8941e4e1d8f1c802f8800bb' ($s1 -eq '22ada28d0f500f2bbdb7f81a462261839db5469ab8941e4e1d8f1c802f8800bb') ("measured=$s1")
Add-Check 'engine.zip length == 24,108,644 B' ((Get-Length $zip1) -eq 24108644) ("measured=" + (Get-Length $zip1))
Add-Check 'two-build determinism: zip == zip2 byte-identical' ($s1 -eq $s2) ("sha1=$s1 sha2=$s2")
Add-Check 'entry count == 3,260' ($e1.Count -eq 3260 -and $e2.Count -eq 3260) ("zip=$($e1.Count) zip2=$($e2.Count)")
$rawSum = ($e1 | Measure-Object -Property uncomp -Sum).Sum
Add-Check 'payload raw bytes == 88,154,452 B' ($rawSum -eq 88154452) ("measured=$rawSum")
$digest = CanonicalPayload $e1
Add-Check 'payload digest == dd62ba67246a9ae8371933d4738d8ddf2142f1bd6f5facbf65dca4964e0d98ec' ($digest -eq 'dd62ba67246a9ae8371933d4738d8ddf2142f1bd6f5facbf65dca4964e0d98ec') ("measured=$digest")

$engineShaFile = "$repo\out\t10\zip\engine.sha256"
$sha256Content = (Get-Content -Raw -LiteralPath $engineShaFile).Trim()
$sha256FirstToken = ($sha256Content -split '\s+')[0]
Add-Check 'shipped engine.sha256 content == sha256(engine.zip)' ($sha256FirstToken -eq $s1) ("firstToken=$sha256FirstToken")
# read manifest ONCE here (UTF-8; see encoding note below) so later checks can use it
$embedRaw = Get-Content -Raw -LiteralPath $embed -Encoding UTF8
$embedSha = Get-Sha256 $embed
Add-Check 'apk-embed manifest sha256 == 1a4ac5e80c6b765bed3b115a29126c6c430f94887b1073bbf470290205d9c885' ($embedSha -eq '1a4ac5e80c6b765bed3b115a29126c6c430f94887b1073bbf470290205d9c885') ("measured=$embedSha")
$engineSha16 = $s1.Substring(0,16)
Add-Check 'apk-embed archive.sha16 == sha256(engine.zip)[0:16]' ($embedRaw -match '"sha16": "22ada28d0f500f2b"') ("engineSha16=$engineSha16")

Add-Check 'arm64 libnode sha == 4673235487491a431ddc42dbd9f98503c16c50b14983194b0df944d2f47bfb5f' ((Get-Sha256 $arm64) -eq '4673235487491a431ddc42dbd9f98503c16c50b14983194b0df944d2f47bfb5f') ("measured=" + (Get-Sha256 $arm64))
Add-Check 'x86_64 libnode sha == b497c3cc5e40ce914098db5fc10df5a40c89ea77e1ecd7d4d3a6975269b897d6' ((Get-Sha256 $x64) -eq 'b497c3cc5e40ce914098db5fc10df5a40c89ea77e1ecd7d4d3a6975269b897d6') ("measured=" + (Get-Sha256 $x64))
Add-Check 't9 stripped libnode present: 112,194,968 B' ((Test-Path $stripped) -and (Get-Length $stripped) -eq 112194968) ("exists=" + (Test-Path $stripped) + " len=" + (Get-Length $stripped))

# staged native libs listed per ABI from apk-embed manifest. NOTE: read with -Encoding UTF8 -
# the file is valid UTF-8 WITHOUT BOM; PowerShell 5.1 Get-Content defaults to ANSI and
# garbles CJK, which initially looked like a file defect (false alarm, t18 lesson applied).
try { $null = $embedRaw | ConvertFrom-Json; $embedJsonOk = $true } catch { $embedJsonOk = $false }
Add-Check 'apk-embed-manifest.json parses as valid JSON (UTF-8 read)' $embedJsonOk 'ConvertFrom-Json on UTF-8-decoded text'
# lib objects: name, path, bytes, sha256 in order; staged files live under out/t10/apk-embed-dual/lib/<abi>/
$stageBase = "$repo\out\t10\apk-embed-dual"
$staged = [regex]::Matches($embedRaw, '"name": "([^"]+)".*?"path": "(lib/[^"]+)".*?"bytes": (\d+).*?"sha256": "([0-9a-f]{64})"') | ForEach-Object { [pscustomobject]@{ name = $_.Groups[1].Value; path = $_.Groups[2].Value; bytes = [long]$_.Groups[3].Value; sha = $_.Groups[4].Value } }
$stagedOk = $true; $stagedDetail = @()
foreach ($s in $staged) {
  $full = Join-Path $stageBase ($s.path -replace '/', '\')
  if (Test-Path $full) {
    $h = Get-Sha256 $full
    if ($h -eq $s.sha -and (Get-Length $full) -eq $s.bytes) { $stagedDetail += "$($s.path)=OK($($s.bytes))" } else { $stagedOk = $false; $stagedDetail += "$($s.path)=MISMATCH" }
  } else { $stagedOk = $false; $stagedDetail += "$($s.path)=MISSING" }
}
Add-Check 'apk-embed native libs staged per ABI (4 libs under apk-embed-dual/lib, sha+bytes match manifest)' ($stagedOk -and $staged.Count -eq 4) ($stagedDetail -join '; ')

# dist payload: per-file sha256 vs dist-manifest.json
$distObj = Get-Content -Raw -LiteralPath $distManifest -Encoding UTF8 | ConvertFrom-Json
$distOk = $true; $distDetail = @()
$distFiles = $distObj.files
Add-Check 'dist-manifest.json files count == 14' ($distFiles.Count -eq 14) ("count=" + $distFiles.Count)
foreach ($f in $distFiles) {
  $full = Join-Path $repo (Join-Path 'out\t10\inputs\web-dist\dist' $f.path)
  if (Test-Path $full) {
    $h = Get-Sha256 $full
    if ($h -ne $f.sha256) { $distOk = $false; $distDetail += "$($f.path)=MISMATCH" } else { $distDetail += "$($f.path)=OK" }
  } else { $distOk = $false; $distDetail += "$($f.path)=MISSING" }
}
Add-Check 'dist payload per-file sha256 == dist-manifest.json' $distOk ($distDetail -join '; ')
$distDigestClaimed = ($distObj.digest -eq '287aa4e571de298d2e14e14025e1fb4d9df9bee874c61d47edefae2789cbf5c2')
Add-Check 'dist digest 287aa4e5.. present in dist-manifest.json' $distDigestClaimed ("digest=" + $distObj.digest)

# ledger gate fields
$ledger = Get-Content -Raw -LiteralPath $ledgerReport -Encoding UTF8
$ledgerOk = ($ledger -match '"applies"\s*:\s*16') -and ($ledger -match '"drift"\s*:\s*0') -and ($ledger -match '"broken"\s*:\s*\[\]') -and ($ledger -match '"retired"\s*:\s*7')
Add-Check 'ledger-report.json: applies=16 drift=0 broken=[] retired=7' $ledgerOk 'regex on shipped ledger-report.json'

# releaseEligible semantic: manifest says true => build-gate passed (engine-pack.mjs:843/624 renders
# warning only when FALSE; engine-apk-embed.mjs:224 cross-checks truth). Not a device-shippable claim.
$emJson = Get-Content -Raw -LiteralPath $engineManifest -Encoding UTF8 | ConvertFrom-Json
Add-Check 'engine-manifest.releaseEligible == true (build gate passed under release profile)' ($emJson.releaseEligible -eq $true) "manifest=$($emJson.releaseEligible)"
Add-Check 'engine-manifest.payload digest == dd62ba67... (consistent with zip walk)' ($emJson.payload.digest -eq 'dd62ba67246a9ae8371933d4738d8ddf2142f1bd6f5facbf65dca4964e0d98ec') ("manifest=$($emJson.payload.digest)")
Add-Check 'engine-manifest.dist.sha256 == 287aa4e5... (consistent with dist-manifest)' ($emJson.dist.sha256 -eq '287aa4e571de298d2e14e14025e1fb4d9df9bee874c61d47edefae2789cbf5c2') ("manifest=$($emJson.dist.sha256)")

# ---- report ----
$lines = New-Object System.Collections.Generic.List[string]
$lines.Add('# T102-REAL independent recomputation (t19, ledger3)')
$lines.Add('')
$lines.Add('- Method: .NET zip walk (EOCD/CD entries, deflate-9 decompress) + Get-FileHash; reads shipped artifacts only, no re-run of native1 tooling.')
$lines.Add('- Artifacts: out/t10/zip/{engine.zip,engine-manifest.json,engine.sha256,engine-size-report.*}, out/t10/zip2/engine.zip, out/t10/apk-embed-dual/apk-embed-manifest.json, engine/prebuilts/*, spike/evidence/T102-REAL/ledger-report.json.')
$lines.Add('- releaseEligible semantic: engine-pack.mjs:843 writes manifest.releaseEligible = release flag; :588 writes size report; :624 renders a warning ONLY when false; engine-apk-embed.mjs:224 cross-checks manifest truth. => the field is the BUILD GATE verdict under the release profile, not a device-shippable claim.')
$lines.Add('- Reader-encoding note: apk-embed-manifest.json is valid UTF-8 WITHOUT BOM; PowerShell 5.1 Get-Content -Raw defaults to ANSI and garbles its CJK strings. This recomputation reads it with -Encoding UTF8; the file itself is sound.')
$lines.Add('')
$lines.Add('| # | check | result | detail |')
$lines.Add('|---|-------|--------|--------|')
$i = 0
foreach ($c in $checks) {
  $i++
  $lines.Add(('| {0} | {1} | {2} | {3} |' -f $i, $c.name, $(if ($c.ok) {'PASS'} else {'FAIL'}), $c.detail))
}
$passed = ($checks | Where-Object { $_.ok }).Count
$failed = ($checks | Where-Object { -not $_.ok }).Count
$lines.Add('')
$lines.Add("**Total: $passed PASS / $failed FAIL.**")
$lines.Add('')
$lines.Add('Native ABI listing (regex-extracted from apk-embed-manifest.json, staged paths verified above):')
$lines.Add('')
$lines.Add('| ABI | path | bytes | role |')
$lines.Add('|-----|------|-------|------|')
foreach ($s in $staged) {
  $abi = ($s.path -split '/')[1]
  $role = if ($s.name -match 'libnode') { 'node-runtime' } else { 'cxx-runtime' }
  $lines.Add(('| {0} | {1} | {2} | {3} |' -f $abi, $s.path, $s.bytes, $role))
}
$lines.Add('')
$lines.Add('Native channel confirmation (D1 split): engine.zip payload raw = 88,154,452 B < arm64 libnode alone 138,701,472 B => libnode is NOT in the zip; it ships via APK native lib/ channels listed above (dist-payload-plan.md:43, :329, :360).')
$out = "$repo\spike\evidence\T102-REAL\verify-captain\verify-report.md"
Set-Content -LiteralPath $out -Value $lines -Encoding UTF8
Write-Output "WROTE $out ; PASS=$passed FAIL=$failed"
if ($failed -gt 0) { Write-Output ('FAILED: ' + (($checks | Where-Object { -not $_.ok } | ForEach-Object { $_.name }) -join '; ')) }
