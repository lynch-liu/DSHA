# s1-apk-form build: APK shell + t10 apk-embed payload (dual-ABI .so, engine.zip in assets).
# Output: build/s1apk-form.apk (zipalign 4 + apksigner v3).
$ErrorActionPreference = "Stop"

$RepoRoot = "C:\LOCAL\DSHA\repo"
$Tool     = Join-Path $RepoRoot "spike\tools\s1-apk-form"
$Build    = Join-Path $Tool "build"
$Out      = "C:\LOCAL\DSHA\repo\out\s1-apk-form"
New-Item -ItemType Directory -Force -Path $Build, $Out | Out-Null

# --- toolchain (same env as s2-emu-host build.ps1) -------------------------
$JdkHome    = "C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2"
$AndroidSdk  = Join-Path $env:LOCALAPPDATA "Android\Sdk"
$BuildTools = Join-Path $AndroidSdk "build-tools\37.0.0"
$Platform   = Join-Path $AndroidSdk "platforms\android-37.2\android.jar"
$NdkHome    = "C:\Android\ndk\android-ndk-r30"
$Adb        = "C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe"
$KeyTool    = Join-Path $JdkHome "bin\keytool.exe"
$ZipAlign   = Join-Path $BuildTools "zipalign.exe"
$ApkSigner  = Join-Path $BuildTools "apksigner.bat"
$Aapt2      = Join-Path $BuildTools "aapt2.exe"
$Java       = Join-Path $JdkHome "bin\java.exe"
$Javac      = Join-Path $JdkHome "bin\javac.exe"
$D8         = Join-Path $BuildTools "d8.bat"
$AndroidJar = $Platform

# --- inputs -----------------------------------------------------------------
$T10       = Join-Path $RepoRoot "out\t10"
$EngineZip = Join-Path $T10 "apk-embed-dual\assets\engine\engine.zip"
$Manifest  = Join-Path $T10 "apk-embed-dual\apk-embed-manifest.json"
$LibArm64  = Join-Path $T10 "apk-embed-dual\lib\arm64-v8a"
$LibX64    = Join-Path $T10 "apk-embed-dual\lib\x86_64"
foreach ($p in @($EngineZip, $Manifest, $LibArm64, $LibX64)) {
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
New-Item -ItemType Directory -Force -Path $Staging | Out-Null
Copy-Item (Join-Path $Tool "AndroidManifest.xml") $Staging
New-Item -ItemType Directory -Force -Path "$Staging\assets\engine" | Out-Null
Copy-Item $EngineZip "$Staging\assets\engine\engine.zip" -Force
# t10's engine.zip is the node_modules closure only; bin/dsh.mjs rides
# alongside it. The exec-style runner scaffolding (runtime ELF, prebuilt
# libnode asset) is NOT needed on the in-process host path — libnode is
# dlopen'd from jniLibs — so it is not packaged (saves ~140MB of APK).
$EngineTree = Join-Path $T10 "inputs\engine-tree"
New-Item -ItemType Directory -Force -Path "$Staging\assets\engine\bin" | Out-Null
Copy-Item (Join-Path $EngineTree "bin\dsh.mjs") "$Staging\assets\engine\bin\dsh.mjs" -Force

# t10's engine.zip closure is missing 23 @deepseek-ai packages the web
# profile needs at import time (e.g. @deepseek-ai/cordis-plugin-group,
# imported by dsh-app-boot). Stage the complete closure delta from the
# t17 runner staging tree as a second asset; MainActivity extracts it
# over the same engine root after engine.zip.
# File-level delta: t10's engine.zip closure is PARTIAL (it is missing 23
# @deepseek-ai packages AND ships broken subtrees like yaml without
# dist/compose). r4's runner staging tree is the known-good closure that
# actually ran on-device in t17, so carry every file it has that t10
# lacks, pruned of platform payloads the device never loads to keep the
# APK sane. A missing module surfaces as a node boot error; add it then.
$Extra = Join-Path $T10 "inputs\closure-extra"
$ExtraZip = Join-Path $Staging "assets\engine\closure-extra.zip"
if (Test-Path $Extra) { Remove-Item $Extra -Recurse -Force }
New-Item -ItemType Directory -Force -Path $Extra | Out-Null
$R4Tree = Join-Path $RepoRoot "out\r4-runner\dist\engine"
$T10Modules = Join-Path $T10 "inputs\engine-tree\node_modules"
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
Get-ChildItem -LiteralPath (Join-Path $R4Tree "node_modules") -Recurse -File | ForEach-Object {
    $rel = $_.FullName.Substring((Join-Path $R4Tree "node_modules").Length)
    if ($Have.Contains($rel)) { return }
    if ($Prune | Where-Object { $rel.StartsWith($_) }) { return }
    $dst = Join-Path $Extra "node_modules$rel"
    New-Item -ItemType Directory -Force -Path (Split-Path $dst) | Out-Null
    Copy-Item -LiteralPath $_.FullName -Destination $dst -Force
    $Copied++
}
Write-Output ("closure-extra files copied: {0}" -f $Copied)

# The loader resolves require-builtin through a per-platform optional package
# (node-addon-require-builtin-<platform>); only darwin/linux/win32 prebuilds
# are published, so the spike carries a JS shim for android (arm64 variant
# proven on emulator-5554 in t17). The x86_64 device needs its own twin.
$Shim = Join-Path $Extra "node_modules\node-addon-require-builtin-android-x64"
New-Item -ItemType Directory -Force -Path $Shim | Out-Null
@(
    'const { createRequire } = require("node:module");',
    'const nodeRequire = createRequire(__filename);',
    '// Desktop parity: the native require-builtin addon is the unrestricted',
    '// variant by design; the JS shim mirrors that exactly (no flag gate).',
    'exports.requireBuiltin = function requireBuiltin(id) {',
    '  return nodeRequire(id);',
    '};',
    'exports.isAllowedInternalId = function isAllowedInternalId(id) {',
    '  return typeof id === "string" && id.startsWith("internal/");',
    '};',
    'exports.getNativeBindingInfo = function getNativeBindingInfo() {',
    '  return {',
    '    mode: "33188",',
    '    product: "require-builtin",',
    '    backend: "nodeabi",',
    '    abi: `node-v${process.versions.modules}`,',
    '  };',
    '};'
) | Set-Content -Path (Join-Path $Shim "index.cjs") -Encoding ascii
@(
    '{',
    '  "name": "node-addon-require-builtin-android-x64",',
    '  "version": "0.0.0-spike-shim",',
    '  "main": "./index.cjs"',
    '}'
) | Set-Content -Path (Join-Path $Shim "package.json") -Encoding ascii

Compress-Archive -Path (Join-Path $Extra "node_modules") -DestinationPath $ExtraZip -Force
# Compress-Archive writes backslash entry names on Windows; ZipInputStream
# on device would extract them as literal filenames. Rewrite to forward
# slashes (same normalization the aapt2 step applies to the APK itself).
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

# In-process Node host bridge: libnode is dlopen'd through the bridge's
# DT_NEEDED from jniLibs (untrusted_app cannot exec app_data_file), and
# node::Start runs inside the app process on a dedicated thread.
# The emulator is x86_64, so the bridge and libnode must be x86_64 (arm64
# jniLibs are ignored by PackageManager on an x86_64 device).
# Its __android_log_print import is unresolved without a shim (liblog is
# not in DT_NEEDED), so build the portable logshim for x86_64 too.
$Clang = "C:\Users\ishan\AppData\Local\Android\Sdk\ndk\android-ndk-r30\toolchains\llvm\prebuilt\windows-x86_64\bin\clang.exe"
$JniDir = Join-Path $Build "jni\x86_64"
New-Item -ItemType Directory -Force -Path $JniDir | Out-Null
& $Clang --target=x86_64-linux-android21 -shared -fPIC -o (Join-Path $JniDir "liblogshim.so") `
    (Join-Path $RepoRoot "spike\tools\r4-runner\src\logshim.c")
if ($LASTEXITCODE -ne 0) { throw "logshim build failed: $LASTEXITCODE" }
$BridgeSo = Join-Path $JniDir "libnode-runner-bridge.so"
& $Clang --target=x86_64-linux-android21 -shared -fPIC -DNODE_ABI=x86_64 -o $BridgeSo `
    (Join-Path $Tool "native\engine-bridge.c") `
    '-Wl,-soname,libnode-runner-bridge.so' `
    "-L$JniDir" "-L$($LibX64)" `
    -llogshim -lnode -lc++_shared
if ($LASTEXITCODE -ne 0) { throw "bridge build failed: $LASTEXITCODE" }
# arm64 variant for real devices: same sources, t9's arm64 prebuilt libnode.
# The arm64 libnode also imports __android_log_print, so build an arm64
# logshim and link it first (DT_NEEDED order matters for symbol binding).
$JniArm = Join-Path $Build "jni\arm64-v8a"
New-Item -ItemType Directory -Force -Path $JniArm | Out-Null
& $Clang --target=aarch64-linux-android21 -shared -fPIC -o (Join-Path $JniArm "liblogshim.so") `
    (Join-Path $RepoRoot "spike\tools\r4-runner\src\logshim.c")
if ($LASTEXITCODE -ne 0) { throw "arm64 logshim build failed: $LASTEXITCODE" }
$BridgeArm = Join-Path $JniArm "libnode-runner-bridge.so"
& $Clang --target=aarch64-linux-android21 -shared -fPIC -DNODE_ABI=arm64-v8a -o $BridgeArm `
    (Join-Path $Tool "native\engine-bridge.c") `
    '-Wl,-soname,libnode-runner-bridge.so' `
    "-L$JniArm" "-L$($LibArm64)" `
    -llogshim -lnode -lc++_shared
if ($LASTEXITCODE -ne 0) { throw "arm64 bridge build failed: $LASTEXITCODE" }
New-Item -ItemType Directory -Force -Path "$Staging\lib\arm64-v8a" | Out-Null
New-Item -ItemType Directory -Force -Path "$Staging\lib\x86_64" | Out-Null
Copy-Item "$LibArm64\libnode.so" "$Staging\lib\arm64-v8a\libnode.so" -Force
Copy-Item "$LibArm64\libc++_shared.so" "$Staging\lib\arm64-v8a\libc++_shared.so" -Force
Copy-Item "$LibX64\libnode.so" "$Staging\lib\x86_64\libnode.so" -Force
Copy-Item "$LibX64\libc++_shared.so" "$Staging\lib\x86_64\libc++_shared.so" -Force

# classes.dex from MainActivity.java
$SrcRoot = Join-Path $Tool "src"
New-Item -ItemType Directory -Force -Path (Join-Path $Build "classes"), (Join-Path $Build "dex") | Out-Null
& $Javac -nowarn -encoding UTF-8 -source 11 -target 11 -classpath $AndroidJar `
    -d (Join-Path $Build "classes") (Get-ChildItem $SrcRoot -Recurse -Filter *.java | ForEach-Object FullName)
if ($LASTEXITCODE -ne 0) { throw "javac failed: $LASTEXITCODE" }
& $Java -cp (Join-Path $BuildTools "lib\d8.jar") com.android.tools.r8.D8 --release --min-api 31 --output (Join-Path $Build "dex") `
    (Get-ChildItem (Join-Path $Build "classes") -Recurse -Filter *.class | ForEach-Object FullName)
if ($LASTEXITCODE -ne 0) { throw "d8 failed: $LASTEXITCODE" }

# --- resources + link --------------------------------------------------------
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
# aapt2 -A wrote asset entries with backslashes; Assets.open needs forward slashes.
$toFix = @($zip.Entries | Where-Object { $_.FullName -match '\\' } | ForEach-Object FullName)
foreach ($bad in $toFix) {
    $e = $zip.GetEntry($bad)
    $good = $bad -replace '\\', '/'
    $ms = New-Object System.IO.MemoryStream
    $s = $e.Open(); $s.CopyTo($ms); $s.Close()
    $e.Delete()
    $comp = if ($bad -match '\.so$|\.zip$') { [System.IO.Compression.CompressionLevel]::NoCompression } else { [System.IO.Compression.CompressionLevel]::Optimal }
    $ne = $zip.CreateEntry($good, $comp)
    $ns = $ne.Open(); $ms.Position = 0; $ms.CopyTo($ns); $ns.Close()
}
function Add-ZipEntry($z, $name, $path, $store) {
    $l = $z.GetEntry($name)
    if ($l) { $l.Delete() }
    $o = if ($store) { [System.IO.Compression.CompressionLevel]::NoCompression } else { [System.IO.Compression.CompressionLevel]::Optimal }
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($z, $path, $name, $o) | Out-Null
}
Add-ZipEntry $zip "classes.dex" (Join-Path $Build "dex\classes.dex") $false
Add-ZipEntry $zip "lib/arm64-v8a/libnode.so" "$Staging\lib\arm64-v8a\libnode.so" $true
Add-ZipEntry $zip "lib/arm64-v8a/libc++_shared.so" "$Staging\lib\arm64-v8a\libc++_shared.so" $true
Add-ZipEntry $zip "lib/arm64-v8a/libnode-runner-bridge.so" $BridgeArm $true
Add-ZipEntry $zip "lib/arm64-v8a/liblogshim.so" (Join-Path $JniArm "liblogshim.so") $true
Add-ZipEntry $zip "lib/x86_64/libnode.so" "$Staging\lib\x86_64\libnode.so" $true
Add-ZipEntry $zip "lib/x86_64/libc++_shared.so" "$Staging\lib\x86_64\libc++_shared.so" $true
Add-ZipEntry $zip "lib/x86_64/libnode-runner-bridge.so" $BridgeSo $true
Add-ZipEntry $zip "lib/x86_64/liblogshim.so" (Join-Path $JniDir "liblogshim.so") $true
$zip.Dispose()

# --- align + sign ------------------------------------------------------------
$env:JAVA_HOME = $JdkHome
$Aligned = Join-Path $Build "aligned.apk"
& $ZipAlign -p -f 4 $BaseApk $Aligned
if ($LASTEXITCODE -ne 0) { throw "zipalign failed: $LASTEXITCODE" }
$KeyStore = Join-Path $Build "debug.keystore"
if (-not (Test-Path $KeyStore)) {
    & $KeyTool -genkeypair -alias dsh -keyalg RSA -keysize 2048 -validity 10000 `
        -keystore $KeyStore -storepass android -keypass android `
        -dname "CN=DSH S1 APK Form, OU=Spike, O=DSH, L=NA, ST=NA, C=NA" | Out-Null
}
$Signed = Join-Path $Out "s1apk-form.apk"
& $ApkSigner sign --ks $KeyStore --ks-key-alias dsh --ks-pass pass:android --key-pass pass:android `
    --out $Signed $Aligned
if ($LASTEXITCODE -ne 0) { throw "apksigner failed: $LASTEXITCODE" }
& $ApkSigner verify --verbose --print-certs $Signed
Write-Output ("APK={0} bytes" -f (Get-Item $Signed).Length)
