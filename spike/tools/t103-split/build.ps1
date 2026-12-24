# t103-split build: per-ABI split APKs (U-3=C, AAB per-abi split, stored).
#
# Each split carries ONLY its own ABI's lib/ (libnode.so stored + 16 KB aligned,
# libnode-runner-bridge.so in-process host bridge, liblogshim.so, libc++_shared.so)
# plus the ABI-independent assets/engine payload (engine.zip with the arm64 twin
# shim already injected by t10, bin/dsh.mjs, closure-extra.zip carrying the 23
# missing @deepseek-ai packages from the t17 runner tree + the x86_64 twin shim).
#
# Usage:
#   powershell -NoProfile -ExecutionPolicy Bypass -File build.ps1 -Abi arm64-v8a
#   powershell -NoProfile -ExecutionPolicy Bypass -File build.ps1 -Abi x86_64
# t37 (additive, defaults keep t43/t53/t63 behavior):
#   -LibnodeDir <dir>   override libnode.so source (CI passes stripped prebuilt)
#   -ClosureTree <dir>  override closure-extra copy source (CI passes t10 staging)
#   -Out <dir>          override output dir (CI writes android/ci/out, keeps evidence dir intact)
# Output: <Out>/split-<abi>.apk (+ accounting json)
param(
    [Parameter(Mandatory)][ValidateSet('arm64-v8a','x86_64')][string]$Abi,
    [string]$RepoRoot = 'C:\LOCAL\DSHA\repo',
    [string]$LibnodeDir = '',      # t37: optional override for libnode.so source (stripped prebuilt); default keeps t10's lib/ payload
    [string]$ClosureTree = '',     # t37: optional override for closure-extra copy source (node_modules root); default keeps r4-runner dist tree
    [string]$Out = 'spike\evidence\T103-split',   # t37: output dir override; default keeps t43/t53/t63 evidence dir
    [switch]$SkipClosure,   # matrix cell C: payload without closure-extra.zip (t30 口径)
    [switch]$StubClosure    # matrix cell C-stub: empty closure-extra.zip asset (isolate APK-side var)
)
$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"   # Compress-Archive fires Write-Progress; console buffer read fails under the harness

$Tool     = Join-Path $RepoRoot "spike\tools\t103-split"
$Evidence = Join-Path $RepoRoot "spike\evidence\T103-split"
$Build    = Join-Path $Tool "build"
$Out      = if ($Out) { $Out } else { $Evidence }
New-Item -ItemType Directory -Force -Path $Build, $Out | Out-Null

# --- toolchain (same env as s1-apk-form build.ps1) --------------------------
$JdkHome     = "C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2"
$AndroidSdk  = Join-Path $env:LOCALAPPDATA "Android\Sdk"
$BuildTools  = Join-Path $AndroidSdk "build-tools\37.0.0"
$Platform    = Join-Path $AndroidSdk "platforms\android-37.2\android.jar"
$NdkHome     = "C:\Android\ndk\android-ndk-r30"
$KeyTool     = Join-Path $JdkHome "bin\keytool.exe"
$ZipAlign    = Join-Path $BuildTools "zipalign.exe"
$Py          = "C:\Users\ishan\AppData\Local\Programs\Python\Python312\python.exe"
$ApkSigner   = Join-Path $BuildTools "apksigner.bat"
$Aapt2       = Join-Path $BuildTools "aapt2.exe"
$Java        = Join-Path $JdkHome "bin\java.exe"
$Javac       = Join-Path $JdkHome "bin\javac.exe"
$Clang       = Join-Path $NdkHome "toolchains\llvm\prebuilt\windows-x86_64\bin\clang.exe"
$AndroidJar  = $Platform

# --- inputs -----------------------------------------------------------------
$T10       = Join-Path $RepoRoot "out\t10"
$EngineZip = Join-Path $T10 "apk-embed-dual\assets\engine\engine.zip"
$Manifest  = Join-Path $T10 "apk-embed-dual\apk-embed-manifest.json"
$LibDir    = Join-Path $T10 "apk-embed-dual\lib\$Abi"
$EngineTree = Join-Path $T10 "inputs\engine-tree"
$R4Tree    = Join-Path $RepoRoot "out\r4-runner\dist\engine"
foreach ($p in @($EngineZip, $Manifest, $LibDir, $EngineTree, $R4Tree,
    (Join-Path $Tool "native\engine-bridge.c"),
    (Join-Path $RepoRoot "spike\tools\r4-runner\src\logshim.c"),
    (Join-Path $Tool "AndroidManifest.xml"),
    (Join-Path $Tool "src\com\dsh\s1apk\MainActivity.java"))) {
    if (-not (Test-Path $p)) { throw "missing input: $p" }
}

# Pin the expected engine.zip sha256 into MainActivity before compiling.
$ZipSha = (Get-FileHash $EngineZip -Algorithm SHA256).Hash.ToLower()
$MaPath = Join-Path $Tool "src\com\dsh\s1apk\MainActivity.java"
$MaRaw = Get-Content $MaPath -Raw
$MaRaw = $MaRaw -replace 'static final String ENGINE_SHA256 = "[0-9a-f]+"', "static final String ENGINE_SHA256 = `"$ZipSha`""
[System.IO.File]::WriteAllText($MaPath, $MaRaw, (New-Object System.Text.UTF8Encoding($false)))
Write-Output ("engine.zip sha256 = {0}" -f $ZipSha)

# --- staging ----------------------------------------------------------------
$Staging = Join-Path $Build "apk"
if (Test-Path $Staging) { Remove-Item $Staging -Recurse -Force }
New-Item -ItemType Directory -Force -Path $Staging | Out-Null
Copy-Item (Join-Path $Tool "AndroidManifest.xml") $Staging
New-Item -ItemType Directory -Force -Path "$Staging\assets\engine" | Out-Null
Copy-Item $EngineZip "$Staging\assets\engine\engine.zip" -Force
New-Item -ItemType Directory -Force -Path "$Staging\assets\engine\bin" | Out-Null
Copy-Item (Join-Path $EngineTree "bin\dsh.mjs") "$Staging\assets\engine\bin\dsh.mjs" -Force

# closure-extra: file-level delta vs t10's engine.zip closure (23 @deepseek-ai
# packages + broken subtrees like yaml/dist/compose), sourced from the t17
# runner staging tree; platform payloads pruned. The x86_64 twin shim is
# written here (the arm64 twin already rides engine.zip from t10's D1 inject).
$ExtraZip = Join-Path $Staging "assets\engine\closure-extra.zip"
if ($SkipClosure -or $StubClosure) {
    # t63: a split APK with NO assets/engine/ entry at all failed device-side
    # cert collection on emulator-5554 (INSTALL_PARSE_FAILED_NO_CERTIFICATES
    # "Attempt to get length of null array") while the t43-era arm64 split
    # (closure-extra.zip present, written before classes.dex) installs cleanly.
    # Keep the asset present (stub payload) so the zip shape matches the known-
    # good layout; -SkipClosure only swaps the payload, never the shape.
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zxEmpty = [System.IO.Compression.ZipFile]::Open($ExtraZip, 'Create')
    try {
        $zxEmpty.CreateEntry('closure-stub.txt', [System.IO.Compression.CompressionLevel]::NoCompression) | Out-Null
    } finally { $zxEmpty.Dispose() }
    if ($SkipClosure) { Write-Output "closure-extra STUBBED (-SkipClosure): stub-entry zip, t30 口径 payload" }
    else { Write-Output "closure-extra STUBBED (-StubClosure): stub-entry zip" }
} else {
$Extra = Join-Path $Build "closure-extra"
New-Item -ItemType Directory -Force -Path $Extra | Out-Null
$T10Modules = Join-Path $EngineTree "node_modules"
$Prune = @(
    'node_modules\libreoffice-kit-win32-x64',
    'node_modules\node-addon-system-darwin-arm64',
    'node_modules\node-addon-system-darwin-x64',
    'node_modules\node-addon-system-linux-arm64',
    'node_modules\node-addon-system-linux-x64',
    'node_modules\node-addon-require-builtin-win32-x64-msvc',
    'node_modules\sherpa-onnx-win-x64'
)
$Have = New-Object 'System.Collections.Generic.HashSet[string]'
Get-ChildItem -LiteralPath $T10Modules -Recurse -File | ForEach-Object {
    [void]$Have.Add($_.FullName.Substring($T10Modules.Length))
}
$Copied = 0
# t37: -ClosureTree override (t10's curated delta staging) wins; default keeps r4-runner dist tree.
$ClosureSrc = if ($ClosureTree) { $ClosureTree } else { Join-Path $R4Tree "node_modules" }
Get-ChildItem -LiteralPath $ClosureSrc -Recurse -File | ForEach-Object {
    $rel = $_.FullName.Substring($ClosureSrc.Length)
    if ($Have.Contains($rel)) { return }
    if ($Prune | Where-Object { $rel.StartsWith($_) }) { return }
    $dst = Join-Path $Extra "node_modules$rel"
    New-Item -ItemType Directory -Force -Path (Split-Path $dst) | Out-Null
    Copy-Item -LiteralPath $_.FullName -Destination $dst -Force
    $Copied++
}
Write-Output ("closure-extra files copied: {0}" -f $Copied)

$Shim = Join-Path $Extra "node_modules\node-addon-require-builtin-android-$($Abi -replace 'x86_64','x64' -replace 'arm64-v8a','arm64')"
New-Item -ItemType Directory -Force -Path $Shim | Out-Null
# Write both shim files as single strings: Set-Content on a concatenated array
# element corrupted the x64 package.json mid-string (literal newline inside
# the JSON string -> ERR_INVALID_PACKAGE_CONFIG on device); WriteAllText is
# deterministic and keeps LF-only output.
$abiSuffix = if ($Abi -eq 'arm64-v8a') { 'arm64' } else { 'x64' }
$shimName = "node-addon-require-builtin-android-$abiSuffix"
# Single-quoted here-string: backticks stay literal (the double-quoted form
# escaped the template literal -> `abi: \node-v,` syntax-broke the shim and
# the loader rejected it as "No usable native binding found" on device).
# Content mirrors t10's proven shim verbatim (assemble-engine-flat.py L168-201).
$indexCjs = @'
const { createRequire } = require("node:module");
const nodeRequire = createRequire(__filename);
exports.requireBuiltin = function requireBuiltin(id) {
  if (process.execArgv.includes("--expose-internals")) return nodeRequire(id);
  throw new Error(`internal module ${id} requires --expose-internals`);
};
exports.isAllowedInternalId = function isAllowedInternalId(id) {
  return typeof id === "string" && id.startsWith("internal/");
};
exports.getNativeBindingInfo = function getNativeBindingInfo() {
  return {
    mode: "33188",
    product: "require-builtin",
    backend: "nodeabi",
    abi: `node-v${process.versions.modules}`,
  };
};
'@
$pkgJson = "{`n  `"name`": `"$shimName`",`n  `"version`": `"0.0.0-spike-shim`",`n  `"main`": `"./index.cjs`"`n}`n"
[IO.File]::WriteAllText((Join-Path $Shim "index.cjs"), $indexCjs)
[IO.File]::WriteAllText((Join-Path $Shim "package.json"), $pkgJson)

$ExtraZip = Join-Path $Staging "assets\engine\closure-extra.zip"
Compress-Archive -Path (Join-Path $Extra "node_modules") -DestinationPath $ExtraZip -Force
# Compress-Archive writes backslash entry names on Windows; rewrite forward
# slashes (S-1/apk-form README 结论 4 的反斜杠坑).
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zx = [System.IO.Compression.ZipFile]::Open($ExtraZip, 'Update')
$badEntries = @($zx.Entries | Where-Object { $_.FullName -match '\\' } | ForEach-Object FullName)
foreach ($bad in $badEntries) {
    $e = $zx.GetEntry($bad)
    $good = $bad -replace '\\', '/'
    $ms = New-Object System.IO.MemoryStream
    $s = $e.Open(); $s.CopyTo($ms); $s.Close()
    $e.Delete()
    $ne = $zx.CreateEntry($good, [System.IO.Compression.CompressionLevel]::Optimal)
    $ns = $ne.Open(); $ms.Position = 0; $ms.CopyTo($ns); $ns.Close()
}
$zx.Dispose()
Write-Output ("closure-extra staged: {0:N1} MB" -f ((Get-Item $ExtraZip).Length / 1MB))
}

# --- in-process bridge for this split's ABI only ------------------------------
$Triple = if ($Abi -eq 'arm64-v8a') { 'aarch64-linux-android21' } else { 'x86_64-linux-android21' }
$JniDir = Join-Path $Build "jni\$Abi"
New-Item -ItemType Directory -Force -Path $JniDir | Out-Null
# t63: soname the shim "liblog.so" so a dlopen'd copy registers under the
# SONAME libnode.so declares in DT_NEEDED; its relocations then bind to the
# shim's __android_log_print instead of hunting a system liblog that the
# x86_64 translation namespace does not expose to app-data dlopens.
& $Clang --target=$Triple -shared -fPIC '-Wl,-soname,liblog.so' -o (Join-Path $JniDir "liblogshim.so") `
    (Join-Path $RepoRoot "spike\tools\r4-runner\src\logshim.c")
if ($LASTEXITCODE -ne 0) { throw "logshim build failed: $LASTEXITCODE" }
$BridgeSo = Join-Path $JniDir "libnode-runner-bridge.so"
# t63: the bridge no longer DT_NEEDEDs libnode.so / libc++_shared.so.
# With extractNativeLibs=false the linker would map libnode straight out of
# base.apk, and t53's matrix proved x86_64 ndk_translation x that APK-mmap
# combination fatal (FORTIFY destroyed-mutex abort). libnode.so +
# libc++_shared.so still ride this split's lib/ so the Java side can extract
# them out of the APK zip; ensureLibnode() then dlopens the extracted files.
& $Clang --target=$Triple -shared -fPIC -DNODE_ABI=$Abi -o $BridgeSo `
    (Join-Path $Tool "native\engine-bridge.c") `
    '-Wl,-soname,libnode-runner-bridge.so' `
    "-L$JniDir"
if ($LASTEXITCODE -ne 0) { throw "bridge build failed: $LASTEXITCODE" }
New-Item -ItemType Directory -Force -Path "$Staging\lib\$Abi" | Out-Null
# t37: -LibnodeDir override (stripped prebuilt) wins; default keeps t10's lib/ payload.
$LibnodeSrc = if ($LibnodeDir) { Join-Path $LibnodeDir 'libnode.so' } else { "$LibDir\libnode.so" }
if (-not (Test-Path $LibnodeSrc)) { throw "missing libnode source: $LibnodeSrc" }
Copy-Item $LibnodeSrc "$Staging\lib\$Abi\libnode.so" -Force
Copy-Item "$LibDir\libc++_shared.so" "$Staging\lib\$Abi\libc++_shared.so" -Force
# bridge + logshim ride along in the lib dir so zip_stored.py walks them too
Copy-Item $BridgeSo "$Staging\lib\$Abi\libnode-runner-bridge.so" -Force
Copy-Item (Join-Path $JniDir "liblogshim.so") "$Staging\lib\$Abi\liblogshim.so" -Force

# --- classes.dex -------------------------------------------------------------
$SrcRoot = Join-Path $Tool "src"
New-Item -ItemType Directory -Force -Path (Join-Path $Build "classes"), (Join-Path $Build "dex") | Out-Null
& $Javac -nowarn -encoding UTF-8 -source 11 -target 11 -classpath $AndroidJar `
    -d (Join-Path $Build "classes") (Get-ChildItem $SrcRoot -Recurse -Filter *.java | ForEach-Object FullName)
if ($LASTEXITCODE -ne 0) { throw "javac failed: $LASTEXITCODE" }
& $Java -cp (Join-Path $BuildTools "lib\d8.jar") com.android.tools.r8.D8 --release --min-api 31 --output (Join-Path $Build "dex") `
    (Get-ChildItem (Join-Path $Build "classes") -Recurse -Filter *.class | ForEach-Object FullName)
if ($LASTEXITCODE -ne 0) { throw "d8 failed: $LASTEXITCODE" }

# --- resources + link ---------------------------------------------------------
$ResDir = Join-Path $Tool "res"
$FlatDir = Join-Path $Build "flats"
if (Test-Path $FlatDir) { Remove-Item $FlatDir -Recurse -Force }
New-Item -ItemType Directory -Force -Path $FlatDir | Out-Null
foreach ($f in (Get-ChildItem $ResDir -Recurse -File)) {
    & $Aapt2 compile $f.FullName -o $FlatDir
    if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed: $($f.FullName)" }
}
$BaseApk = Join-Path $Build "base.apk"
& $Aapt2 link -I $AndroidJar --manifest (Join-Path $Staging "AndroidManifest.xml") `
    -A (Join-Path $Staging "assets") --min-sdk-version 31 --target-sdk-version 36 `
    -o $BaseApk (Get-ChildItem $FlatDir -Filter *.flat | ForEach-Object FullName)
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed: $LASTEXITCODE" }

Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open($BaseApk, 'Update')
# aapt2 -A wrote asset entries with backslashes; rewrite forward slashes.
$toFix = @($zip.Entries | Where-Object { $_.FullName -match '\\' } | ForEach-Object FullName)
foreach ($bad in $toFix) {
    $e = $zip.GetEntry($bad)
    $good = $bad -replace '\\', '/'
    $ms = New-Object System.IO.MemoryStream
    $s = $e.Open(); $s.CopyTo($ms); $s.Close()
    $e.Delete()
    $ne = $zip.CreateEntry($good, [System.IO.Compression.CompressionLevel]::Optimal)
    $ns = $ne.Open(); $ms.Position = 0; $ms.CopyTo($ns); $ns.Close()
}
# Final APK assembly is done by python (zip_stored.py): PowerShell's
# CreateEntryFromFile/CreateEntry overload binding silently drops the
# compression level (measured: libnode.so came out DEFLATE instead of
# STORED), so the stored-16KB-alignable .so entries are written there.
$zip.Dispose()
$Aligned = Join-Path $Build "aligned.apk"
& $Py (Join-Path $PSScriptRoot "zip_stored.py") $BaseApk (Join-Path $Build "dex\classes.dex") (Join-Path $Staging "assets\engine") $Abi (Join-Path $Staging "lib\$Abi") $Aligned
if ($LASTEXITCODE -ne 0) { throw "zip_stored.py failed: $LASTEXITCODE" }

# --- align + sign ---------------------------------------------------------------
$env:JAVA_HOME = $JdkHome
& $ZipAlign -f -P 16 4 $Aligned (Join-Path $Build "aligned-final.apk")
if ($LASTEXITCODE -ne 0) { throw "zipalign failed: $LASTEXITCODE" }
Move-Item (Join-Path $Build "aligned-final.apk") $Aligned -Force
$KeyStore = Join-Path $Build "debug.keystore"
if (-not (Test-Path $KeyStore)) {
    & $KeyTool -genkeypair -alias dsh -keyalg RSA -keysize 2048 -validity 10000 `
        -keystore $KeyStore -storepass android -keypass android `
        -dname "CN=DSH T103 Split, OU=Spike, O=DSH, L=NA, ST=NA, C=NA" | Out-Null
}
$FinalApk = Join-Path $Out "split-$Abi.apk"
if (Test-Path $FinalApk) { Remove-Item $FinalApk -Force }
& $ApkSigner sign --ks $KeyStore --ks-key-alias dsh --ks-pass pass:android --key-pass pass:android `
    --out $FinalApk $Aligned
if ($LASTEXITCODE -ne 0) { throw "apksigner failed: $LASTEXITCODE" }
& $ApkSigner verify --verbose --print-certs $FinalApk

# --- byte accounting -------------------------------------------------------------
$Final = Get-Item $FinalApk
$EntryCount = 0
$z2 = [System.IO.Compression.ZipFile]::OpenRead($FinalApk)
$EntryCount = $z2.Entries.Count
$z2.Dispose()

$closureExtraEntry = if ($SkipClosure) {
        [ordered]@{ skipped = $true; note = 't30 口径 payload (matrix cell C)' }
    } else {
        [ordered]@{ bytes = (Get-Item $ExtraZip).Length; sha256 = (Get-FileHash $ExtraZip -Algorithm SHA256).Hash.ToLower(); filesCopied = $Copied }
    }
$Account = [ordered]@{
    abi = $Abi
    apk = [ordered]@{ path = $(if ($FinalApk.StartsWith($RepoRoot)) { $FinalApk.Substring($RepoRoot.Length).TrimStart('\').Replace('\','/') } else { $FinalApk }); bytes = $Final.Length; sha256 = (Get-FileHash $FinalApk -Algorithm SHA256).Hash.ToLower() }
    libnode = [ordered]@{ storedBytes = (Get-Item "$Staging\lib\$Abi\libnode.so").Length; rawBytes = (Get-Item $LibnodeSrc).Length; sha256 = (Get-FileHash $LibnodeSrc -Algorithm SHA256).Hash.ToLower() }
    bridge = [ordered]@{ bytes = (Get-Item $BridgeSo).Length; sha256 = (Get-FileHash $BridgeSo -Algorithm SHA256).Hash.ToLower() }
    logshim = [ordered]@{ bytes = (Get-Item (Join-Path $JniDir "liblogshim.so")).Length }
    cxxShared = [ordered]@{ bytes = (Get-Item "$Staging\lib\$Abi\libc++_shared.so").Length }
    closureExtraZip = $closureExtraEntry
    engineZip = [ordered]@{ bytes = (Get-Item $EngineZip).Length; sha256 = $ZipSha }
    entryCount = $EntryCount
}
$AccountPath = Join-Path $Out "split-$Abi-accounting.json"
($Account | ConvertTo-Json -Depth 5) | Set-Content -Path $AccountPath -Encoding UTF8
Write-Output ("APK={0} bytes sha256={1}" -f $Final.Length, $Account.apk.sha256)
Write-Output ("accounting: {0}" -f $AccountPath)
