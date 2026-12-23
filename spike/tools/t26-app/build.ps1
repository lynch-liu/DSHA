# Build the t26 RUNPATH-in-app-dir test APK without Gradle (t26).
#
# Probes (dep.so + RUNPATH variants) are compiled per-ABI with DT_RUNPATH
# baked to /data/data/com.dsh.t26/files/engine - the app's private files dir
# (app_data_file SELinux domain). libt26run.so extracts them at runtime and
# dlopens them as the app uid.
#
# Usage:
#   powershell -NoProfile -ExecutionPolicy Bypass -File build.ps1
param(
    [string]$JdkHome = 'C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2',
    [string]$AndroidSdk = (Join-Path $env:LOCALAPPDATA 'Android\Sdk'),
    [string]$BuildToolsVersion = '37.0.0',
    [string]$Platform = 'android-37.2',
    [string]$NdkHome = 'C:\Android\ndk\android-ndk-r30',
    [string]$NativeApi = '26',
    [string]$Package = 'com.dsh.t26'
)
$ErrorActionPreference = 'Continue'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$build = Join-Path $here 'build'
$apkRoot = Join-Path $build 'apk'
$classes = Join-Path $build 'classes'
$dex = Join-Path $build 'dex'
$androidJar = Join-Path $AndroidSdk "platforms\$Platform\android.jar"
$bt = Join-Path $AndroidSdk "build-tools\$BuildToolsVersion"
$javac = Join-Path $JdkHome 'bin\javac.exe'
$java = Join-Path $JdkHome 'bin\java.exe'
$keytool = Join-Path $JdkHome 'bin\keytool.exe'
$clang = Join-Path $NdkHome 'toolchains\llvm\prebuilt\windows-x86_64\bin\clang.exe'
$env:JAVA_HOME = $JdkHome

$runpath = "/data/data/$Package/files/engine"
# t29: true direct control - RUNPATH points at the REAL version dir, no symlink
# (previous build baked $runpath/engine-<sha> = double-nested non-existent path,
#  whose FAIL proved nothing; see spike/evidence/T001-RUNPATH-APP/raw/06)
$engineDir = "/data/data/$Package/files/engine-a1b2c3d4e5f6a7b8"
foreach ($p in @($javac, $java, $keytool, $clang, $androidJar,
        (Join-Path $bt 'lib\d8.jar'), (Join-Path $bt 'aapt2.exe'),
        (Join-Path $bt 'zipalign.exe'), (Join-Path $bt 'apksigner.bat'))) {
    if (-not (Test-Path -LiteralPath $p)) { throw "missing build input: $p" }
}

# 1) probes per ABI (dep.so + RUNPATH variants) -> assets/probes/<abi>/
foreach ($abi in @('arm64', 'x64')) {
    $triple = if ($abi -eq 'arm64') { 'aarch64-linux-android' } else { 'x86_64-linux-android' }
    $probeDir = Join-Path $apkRoot "assets\probes\$abi"
    New-Item -ItemType Directory -Force -Path $probeDir | Out-Null
    & $clang --target=$triple$NativeApi -shared -fPIC (Join-Path $here 'jni\dep.c') -o (Join-Path $probeDir 'libdep.so')
    if ($LASTEXITCODE -ne 0) { throw "clang dep ($abi) failed" }
    $variants = @{
        'test_symlink.so'       = $runpath
        'test_symlink_slash.so' = "$runpath/"
        'test_direct.so'        = $engineDir
        'test_missing.so'       = "$runpath/engine-nope"
        'test_origin.so'        = '$ORIGIN/../engine'
    }
    foreach ($k in $variants.Keys) {
        & $clang --target=$triple$NativeApi -shared -fPIC (Join-Path $here 'jni\test.c') `
            -o (Join-Path $probeDir $k) -L $probeDir -ldep "-Wl,-rpath,$($variants[$k])"
        if ($LASTEXITCODE -ne 0) { throw "clang probe $k ($abi) failed" }
    }
}

# 2) libt26run.so per ABI -> lib/<abi>/
foreach ($abi in @('arm64', 'x64')) {
    $triple = if ($abi -eq 'arm64') { 'aarch64-linux-android' } else { 'x86_64-linux-android' }
    $libDir = Join-Path $apkRoot "lib\$(if ($abi -eq 'arm64') { 'arm64-v8a' } else { 'x86_64' })"
    New-Item -ItemType Directory -Force -Path $libDir | Out-Null
    & $clang --target=$triple$NativeApi -shared -fPIC -O2 -g0 `
        -o (Join-Path $libDir 'libt26run.so') `
        (Join-Path $here 'jni\t26-native.c') -ldl -llog
    if ($LASTEXITCODE -ne 0) { throw "clang t26run ($abi) failed" }
}

# 3) javac + d8
New-Item -ItemType Directory -Force -Path $classes, $dex | Out-Null
$sources = @(Get-ChildItem -Path (Join-Path $here 'src') -Recurse -Filter *.java | ForEach-Object { $_.FullName })
& $javac -nowarn -encoding UTF-8 -source 11 -target 11 -classpath $androidJar -d $classes $sources
if ($LASTEXITCODE -ne 0) { throw "javac failed ($LASTEXITCODE)" }
$classFiles = @(Get-ChildItem -Path $classes -Recurse -Filter *.class | ForEach-Object { $_.FullName })
& $java -cp (Join-Path $bt 'lib\d8.jar') com.android.tools.r8.D8 --release --min-api 31 --output $dex $classFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed ($LASTEXITCODE)" }
Copy-Item -LiteralPath (Join-Path $dex 'classes.dex') -Destination (Join-Path $apkRoot 'classes.dex') -Force

# 4) aapt2 link + inject
$baseApk = Join-Path $build 'base.apk'
$alignedApk = Join-Path $build 'aligned.apk'
$finalApk = Join-Path $build 't26-test.apk'
if (Test-Path -LiteralPath $baseApk) { Remove-Item -Force -LiteralPath $baseApk }
& (Join-Path $bt 'aapt2.exe') link -o $baseApk -I $androidJar --manifest (Join-Path $here 'AndroidManifest.xml') --min-sdk-version 31 --target-sdk-version 36
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed ($LASTEXITCODE)" }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open($baseApk, 'Update')
function Add-ZipEntry($zip, $entryName, $filePath, [bool]$store) {
    $level = if ($store) { [System.IO.Compression.CompressionLevel]::NoCompression } else { [System.IO.Compression.CompressionLevel]::Optimal }
    $entry = $zip.CreateEntry($entryName, $level)
    $in = [System.IO.File]::OpenRead($filePath)
    $out = $entry.Open()
    try { $in.CopyTo($out) } finally { $out.Dispose(); $in.Dispose() }
}
try {
    Add-ZipEntry $zip 'classes.dex' (Join-Path $apkRoot 'classes.dex') $false
    foreach ($abi in @('arm64', 'x64')) {
        $libName = if ($abi -eq 'arm64') { 'arm64-v8a' } else { 'x86_64' }
        Add-ZipEntry $zip "lib/$libName/libt26run.so" (Join-Path $apkRoot "lib\$libName\libt26run.so") $true
        $probeDir = Join-Path $apkRoot "assets\probes\$abi"
        Get-ChildItem $probeDir -Filter *.so | ForEach-Object {
            Add-ZipEntry $zip "assets/probes/$abi/$($_.Name)" $_.FullName $true
        }
    }
} finally { $zip.Dispose() }

# 5) zipalign + apksigner
if (Test-Path -LiteralPath $alignedApk) { Remove-Item -Force -LiteralPath $alignedApk }
if (Test-Path -LiteralPath $finalApk) { Remove-Item -Force -LiteralPath $finalApk }
& (Join-Path $bt 'zipalign.exe') -p -f 4 $baseApk $alignedApk
if ($LASTEXITCODE -ne 0) { throw "zipalign failed ($LASTEXITCODE)" }
$ks = Join-Path $build 'debug.keystore'
if (-not (Test-Path -LiteralPath $ks)) {
    & $keytool -genkeypair -keystore $ks -storepass android -keypass android -alias androiddebugkey -dname 'CN=T26 Debug,O=DSH,C=CN' -keyalg RSA -validity 10000
    if ($LASTEXITCODE -ne 0) { throw "keytool failed ($LASTEXITCODE)" }
}
& (Join-Path $bt 'apksigner.bat') sign --ks $ks --ks-pass pass:android --key-pass pass:android --ks-key-alias androiddebugkey --out $finalApk $alignedApk
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed ($LASTEXITCODE)" }
& (Join-Path $bt 'apksigner.bat') verify --verbose --print-certs $finalApk
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed ($LASTEXITCODE)" }

Write-Host 'built:'
Get-Item -LiteralPath $finalApk | ForEach-Object { "{0}  {1} bytes" -f $_.FullName, $_.Length }
"APK_SHA256=" + (Get-FileHash -Algorithm SHA256 -LiteralPath $finalApk).Hash
