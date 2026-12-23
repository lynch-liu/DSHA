#Requires -Version 5.1
<#
  Cross-compile hello-addon.c against the STAGED Node v24.22.3 headers.
  The addon is an Android shared object for the selected ABI (arm64-v8a by
  default, or x86_64).  Its N-API imports must
  resolve against exports of the libnode.so built from the same source tree.
  This is a link-time ABI check.  A real dlopen/hello call needs an Android
  runtime (device/emulator) and is reported separately, never simulated here.
#>
param(
  [string]$RepoRoot = '',
  [string]$NdkBin = '',
  [string]$Prebuilts = '',
  [string]$Output = '',
  [string]$EvidenceDir = '',
  [ValidateSet('arm64-v8a', 'x86_64')]
  [string]$ABI = 'arm64-v8a',
  # Native engine target API (Android NDK/bionic symbol level), NOT the APK's
  # minSdk.  The application-layer minSdk is a manifest/packaging constraint
  # and is deliberately not accepted here: it must never silently raise the
  # native API and change libnode.so (whose API 26 binaries remain compatible
  # with Android 12+/API 31+).
  [ValidatePattern('^\d+$')]
  [string]$EngineNdkApi = '26'
)
$ErrorActionPreference = 'Stop'
$Here = $PSScriptRoot
switch ($ABI) {
  'arm64-v8a' { $TargetTriple = 'aarch64-linux-android'; $MachineLabel = 'AArch64'; $MachinePattern = 'Machine:\s+AArch64'; $Suffix = '' }
  'x86_64'    { $TargetTriple = 'x86_64-linux-android'; $MachineLabel = 'Advanced Micro Devices X86-64'; $MachinePattern = 'Machine:\s+Advanced Micro Devices X86-64'; $Suffix = '-x86_64' }
}
if (-not $RepoRoot) { $RepoRoot = (Resolve-Path (Join-Path $Here '..\..\..')).Path }
if (-not $NdkBin) {
  if ($env:ANDROID_NDK_ROOT) { $NdkBin = Join-Path $env:ANDROID_NDK_ROOT 'toolchains\llvm\prebuilt\windows-x86_64\bin' }
  else { $NdkBin = 'C:\Android\ndk\android-ndk-r30\toolchains\llvm\prebuilt\windows-x86_64\bin' }
}
if (-not $Prebuilts) { $Prebuilts = Join-Path $RepoRoot "engine\prebuilts\$ABI" }
if (-not $Output) { $Output = Join-Path $Here "hello-addon$Suffix.so" }
$Api = $EngineNdkApi
$Nm = Join-Path $NdkBin 'llvm-nm.exe'
$ReadElf = Join-Path $NdkBin 'llvm-readelf.exe'
$Src = Join-Path $Here 'hello-addon.c'
$Inc = Join-Path $Prebuilts 'include\node'
$Lib = Join-Path $Prebuilts 'libnode.so'
foreach ($f in @($Src, (Join-Path $Prebuilts 'SHA256SUMS.json'), $Lib, (Join-Path $Inc 'node_api.h'), (Join-Path $Inc 'node_version.h'))) {
  if (-not (Test-Path -LiteralPath $f -PathType Leaf)) { Write-Error "missing prerequisite: $f"; exit 2 }
}

# Native-tool arguments are splatted from arrays: PowerShell would otherwise
# parse comma-bearing flags such as -Wl,-soname,hello-addon.so as switch
# names and fail with "Missing argument in parameter list".
$Clang = Join-Path $NdkBin 'clang.exe'
& $Clang @(
  "--target=$TargetTriple$Api",
  '-O2', '-fPIC', '-shared',
  '-Wl,-soname,hello-addon.so',
  "-I$Inc",
  # T001-L: native plugins must declare their libnode dependency.  The
  # Android linker does not search the app's nativeLibraryDir for undefined
  # napi_* symbols on its own; without -lnode the addon ships with undefined
  # imports and fails dlopen on device with
  #   cannot locate symbol "napi_create_function" (R4 probe, repo@1e0e26a).
  "-L$Prebuilts", '-lnode',
  '-o', $Output, $Src
)
if ($LASTEXITCODE -ne 0) { Write-Error "hello-addon compile failed rc=$LASTEXITCODE"; exit 1 }

function Get-DynamicSymbols([string]$Path, [string]$Filter) {
  $Nm = Join-Path $NdkBin 'llvm-nm.exe'
  $raw = & $Nm @('-D', $Filter, $Path)
  if ($LASTEXITCODE -ne 0) { throw "llvm-nm failed for $Path" }
  $result = @()
  foreach ($line in $raw) {
    if ($line -match '^\s*[0-9A-Fa-f]*\s*([A-Za-z])\s+(\S+)$') {
      $name = $Matches[2] -replace '@@.*$', ''
      $result += [pscustomobject]@{ Type = $Matches[1]; Name = $name }
    }
  }
  return $result
}
$undef = @(Get-DynamicSymbols $Output '--undefined-only' | Where-Object { $_.Type -eq 'U' -and $_.Name -match '^_?(node_api_|napi_)' })
$definedAddon = @(Get-DynamicSymbols $Output '--defined-only')
$definedLib = @(Get-DynamicSymbols $Lib '--defined-only' | Where-Object { $_.Name -match '^_?(node_api_|napi_)' })
$libNames = @{}
foreach ($s in $definedLib) { $libNames[$s.Name -replace '^_', ''] = $true }
$missing = @($undef | Where-Object { -not $libNames.ContainsKey(($_.Name -replace '^_', '')) })
$reg = @($definedAddon | Where-Object { $_.Name -eq 'napi_register_module_v1' })

$ReadElf = Join-Path $NdkBin 'llvm-readelf.exe'
$readelfOut = & $ReadElf '-h' '-d' $Output
if ($LASTEXITCODE -ne 0) { Write-Error 'llvm-readelf failed'; exit 1 }
$elfText = $readelfOut -join "`n"
$isTargetAbi = $elfText -match $MachinePattern
$hasSoname = $elfText -match 'SONAME.*\[hello-addon\.so\]'
# T001-L: the produced addon must carry DT_NEEDED libnode.so so the Android
# linker resolves napi_* imports from the engine's libnode at load time.
$hasLibnodeNeeded = $elfText -match 'NEEDED.*\[libnode\.so\]'

Write-Host ("hello-addon ({0}): {1} bytes, sha256 {2}" -f $ABI, (Get-Item $Output).Length, (Get-FileHash $Output -Algorithm SHA256).Hash.ToLower())
Write-Host ("ELF {0}: {1}; DT_SONAME hello-addon.so: {2}" -f $MachineLabel, $isTargetAbi, $hasSoname)
Write-Host ("DT_NEEDED libnode.so: {0}" -f $hasLibnodeNeeded)
Write-Host ("export napi_register_module_v1: {0}" -f ($reg.Count -ge 1))
Write-Host ("undefined imported N-API symbols: {0}; missing from libnode.so exports: {1}" -f $undef.Count, $missing.Count)
$undef | ForEach-Object { Write-Host ("  U {0} -> {1}" -f $_.Name, $(if ($libNames.ContainsKey(($_.Name -replace '^_',''))) { 'libnode.so' } else { 'MISSING' })) }
if ($EvidenceDir) {
  New-Item -ItemType Directory -Force -Path $EvidenceDir | Out-Null
  Copy-Item -LiteralPath $Output -Destination (Join-Path $EvidenceDir "hello-addon$Suffix.so") -Force
  $evUndef = & $Nm '-D' '--undefined-only' $Output
  $evReadelf = & $ReadElf '-h' '-d' $Output
  $evUndef | Set-Content -Encoding ASCII (Join-Path $EvidenceDir 'hello-addon.undefined.txt')
  $evReadelf | Set-Content -Encoding ASCII (Join-Path $EvidenceDir 'hello-addon.readelf.txt')
  $undef | ForEach-Object { "U {0} <- libnode.so:{1}" -f $_.Name, ($libNames.ContainsKey(($_.Name -replace '^_',''))) } | Set-Content -Encoding ASCII (Join-Path $EvidenceDir 'napi-symbol-resolution.txt')
  "libnode.so sha256: " + (Get-FileHash $Lib -Algorithm SHA256).Hash.ToLower() | Add-Content -Encoding ASCII (Join-Path $EvidenceDir 'napi-symbol-resolution.txt')
}
if (-not $isTargetAbi -or -not $hasSoname -or -not $hasLibnodeNeeded -or $reg.Count -lt 1 -or $undef.Count -lt 3 -or $missing.Count -ne 0) {
  Write-Error 'hello-addon link-time ABI verification FAILED'
  exit 1
}
Write-Host "hello-addon OK: $ABI N-API addon compiled against staged headers and linked -lnode (DT_NEEDED libnode.so); every imported node_api_* symbol is exported by libnode.so"
Write-Host "runtime note: dlopen/hello execution requires an Android $ABI runtime; this script does not claim to run it on Windows"
