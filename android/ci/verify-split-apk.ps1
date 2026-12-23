# t37 - split APK artifact verification (CI gate): signature + zip structure +
# payload sha + size accounting.
# Usage: powershell -NoProfile -ExecutionPolicy Bypass -File android\ci\verify-split-apk.ps1 [-Abi arm64-v8a,x86_64]
# Per ABI:
#   G1 apksigner verify --print-certs (exit 0)
#   G2 zip structure audit (zip_audit.py: forward-slash entries, lib/ only own ABI,
#      .so all STORED, libnode.so data offset 16KB aligned, engine.zip/libnode.so
#      entry sha256 == accounting)
#   G3 size accounting vs PRD lines (soft 180MB / trigger 220MB; over soft recorded
#      as soft_exceeded, over trigger as trigger - reported, not blocking build)
# Output android/ci/out/ci-report-<abi>.json + console PASS/FAIL; any gate fail -> exit 1.
# NOTE: ASCII-only comments on purpose (PowerShell 5.1 ANSI read of BOM-less .ps1).
param(
    [string[]]$Abi = @('arm64-v8a', 'x86_64'),
    [string]$RepoRoot = 'C:\LOCAL\DSHA\repo'
)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

$Py        = 'C:\Users\ishan\AppData\Local\Programs\Python\Python312\python.exe'
$BuildTools = Join-Path $env:LOCALAPPDATA 'Android\Sdk\build-tools\37.0.0'
$ApkSigner  = Join-Path $BuildTools 'apksigner.bat'
$OutDir     = Join-Path $RepoRoot 'android\ci\out'
$JdkHome    = 'C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2'
$env:JAVA_HOME = $JdkHome
$env:PATH = "$JdkHome\bin;$env:PATH"

$SOFT_MB  = 180   # PRD soft line (single package <=180MB)
$TRIG_MB  = 220   # PRD trigger line (>220MB triggers size governance)

$overall = 0
foreach ($abi in $Abi) {
    $apk = Join-Path $OutDir "split-$abi.apk"
    $acc = Join-Path $OutDir "split-$abi-accounting.json"
    $report = [ordered]@{ abi = [string]$abi; apk = $null; gates = [ordered]@{} }
    if (-not (Test-Path $apk)) { Write-Host "FAIL $abi : missing apk"; $overall++; continue }
    if (-not (Test-Path $acc)) { Write-Host "FAIL $abi : missing accounting"; $overall++; continue }

    # G1 signature
    $g1 = & $ApkSigner verify --verbose --print-certs $apk 2>&1 | Out-String
    $g1ok = ($LASTEXITCODE -eq 0)
    $report.gates['G1_signature'] = [ordered]@{ passed = $g1ok; detail = ($g1 -split "`n" | Where-Object { $_ -match 'Verified|Signer|SHA-256' } | Select-Object -First 3) -join ' | ' }

    # G2 zip structure + payload sha
    $auditRaw = & $Py (Join-Path $RepoRoot 'android\ci\zip_audit.py') $apk $abi $acc 2>&1 | Out-String
    $audit = $null
    try { $audit = $auditRaw | ConvertFrom-Json } catch {}
    $g2ok = ($LASTEXITCODE -eq 0) -and $null -ne $audit
    $report.gates['G2_zip_structure'] = [ordered]@{
        passed = $g2ok
        entryCount = $audit.entryCount
        storedSo = $audit.storedSoCount
        libnodeAligned16k = $audit.libnodeAligned16k
        engineZipShaMatch = $audit.engineZipShaMatch
        libnodeShaMatch = $audit.libnodeShaMatch
        violations = $audit.violations
    }

    # G3 size accounting
    $bytes = (Get-Item $apk).Length
    $mb = [math]::Round($bytes / 1MB, 1)
    $status = if ($bytes -gt ($TRIG_MB * 1MB)) { 'trigger' } elseif ($bytes -gt ($SOFT_MB * 1MB)) { 'soft_exceeded' } else { 'ok' }
    $report.gates['G3_size'] = [ordered]@{ passed = ($status -eq 'ok'); bytes = $bytes; mb = $mb; softLineMB = $SOFT_MB; triggerMB = $TRIG_MB; status = $status }

    $allPass = $g1ok -and $g2ok -and ($status -eq 'ok')
    $report.verdict = $(if ($allPass) { 'PASS' } else { 'FAIL' })
    $report | ConvertTo-Json -Depth 6 | Set-Content (Join-Path $OutDir "ci-report-$abi.json") -Encoding UTF8

    Write-Host ("[{0}] {1}  {2} MB  entries={3}  storedSo={4}  16kAligned={5}  engineSha={6}  sig={7}" -f `
        $report.verdict, $abi, $mb, $report.gates.G2_zip_structure.entryCount, `
        $report.gates.G2_zip_structure.storedSo, $report.gates.G2_zip_structure.libnodeAligned16k, `
        $report.gates.G2_zip_structure.engineZipShaMatch, $g1ok)
    if (-not $allPass) { $overall++ }
}
Write-Host "=== verify-split-apk done: failures=$overall ==="
if ($overall -gt 0) { exit 1 }
