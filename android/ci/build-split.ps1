# t37 - CI rebuild channel driver: split per-abi dual APK build (U-3=C, AAB per-abi split).
#
# Chain: t103-split/build.ps1 (per-ABI split packager, device-verified install path)
#   each ABI once: staging -> bridge/clang -> dex -> aapt2 -> zip_stored.py
#   (.so STORED + 16KB aligned) -> zipalign -P 16 -> apksigner -> accounting json.
#
# vs t43/t53/t63 (all additive; defaults keep original behavior):
#   - libnode from engine/prebuilts/<abi>/libnode.so.stripped (stripped size,
#     PRD <=180MB line) instead of t10 lib payload (unstripped; cause of the
#     190MB t43 package);
#   - closure-extra from t10 curated delta staging
#     (out/t10/inputs/closure-extra/node_modules) instead of r4-runner/dist/engine
#     (that tree's node_modules was cleaned; 13,311-file source invalid);
#   - outputs go to android/ci/out/, evidence dir untouched.
#
# NOTE: ASCII-only comments on purpose - PowerShell 5.1 reads BOM-less .ps1 as
# ANSI and CJK comment bytes can break parsing (t37 first run parser error).
#
# Usage:
#   powershell -NoProfile -ExecutionPolicy Bypass -File android\ci\build-split.ps1
#   powershell -NoProfile -ExecutionPolicy Bypass -File android\ci\build-split.ps1 -Abi arm64-v8a
param(
    [string[]]$Abi = @('arm64-v8a', 'x86_64'),
    [string]$RepoRoot = 'C:\LOCAL\DSHA\repo',
    [string]$OutDir,
    [switch]$SkipClosure,        # t30 payload (matrix cell C)
    [switch]$UnstrippedLibnode   # use t10 lib payload (unstripped) to reproduce t43/t53
)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

if (-not $OutDir) { $OutDir = Join-Path $RepoRoot 'android\ci\out' }
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

$Builder = Join-Path $RepoRoot 'spike\tools\t103-split\build.ps1'
if (-not (Test-Path $Builder)) { throw "missing builder: $Builder" }

# closure-extra source (t10 curated delta, 13,313 files)
$ClosureTree = Join-Path $RepoRoot 'out\t10\inputs\closure-extra\node_modules'
if (-not (Test-Path $ClosureTree)) { throw "missing closure staging: $ClosureTree" }

$failures = 0
foreach ($abi in $Abi) {
    Write-Host "=== split build: $abi ==="
    # libnode source staging: engine/prebuilts/<abi> holds libnode.so.stripped;
    # t103-split expects a plain libnode.so.
    $stageDir = Join-Path $OutDir "stage-lib\$abi"
    New-Item -ItemType Directory -Force -Path $stageDir | Out-Null
    if ($UnstrippedLibnode) {
        $libSrc = Join-Path $RepoRoot "out\t10\apk-embed-dual\lib\$abi\libnode.so"
    } else {
        $libSrc = Join-Path $RepoRoot "engine\prebuilts\$abi\libnode.so.stripped"
    }
    if (-not (Test-Path $libSrc)) { throw "missing libnode: $libSrc" }
    Copy-Item $libSrc (Join-Path $stageDir 'libnode.so') -Force

    & powershell -NoProfile -ExecutionPolicy Bypass -File $Builder `
        -Abi $abi -RepoRoot $RepoRoot `
        -LibnodeDir $stageDir -ClosureTree $ClosureTree -Out $OutDir
    if ($LASTEXITCODE -ne 0) { $failures++; Write-Host "BUILD FAILED: $abi"; continue }

    $acc = Join-Path $OutDir "split-$abi-accounting.json"
    if (-not (Test-Path $acc)) { $failures++; Write-Host "missing accounting: $acc"; continue }
    $ao = Get-Content $acc -Raw | ConvertFrom-Json
    Write-Host ("apk: {0} bytes  libnode(stored): {1}  closure-extra: {2}" -f `
        $ao.apk.bytes, $ao.libnode.storedBytes, $ao.closureExtraZip.bytes)
}

$allAccounts = @()
foreach ($abi in $Abi) {
    $acc = Join-Path $OutDir "split-$abi-accounting.json"
    if (Test-Path $acc) {
        $o = Get-Content $acc -Raw | ConvertFrom-Json
        $allAccounts += [pscustomobject]@{
            abi = $abi
            apkBytes = [int64]$o.apk.bytes
            apkSha256 = $o.apk.sha256
            libnodeStoredBytes = [int64]$o.libnode.storedBytes
            closureExtraBytes = [int64]$o.closureExtraZip.bytes
            engineZipBytes = [int64]$o.engineZip.bytes
        }
    }
}
$allAccounts | ConvertTo-Json -Depth 3 | Set-Content (Join-Path $OutDir 'ci-accounts.json') -Encoding UTF8
Write-Host ("=== build-split done: {0} abi(s), failures={1} ===" -f $Abi.Count, $failures)
if ($failures -gt 0) { exit 1 }
