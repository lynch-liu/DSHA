# Build the t103 T103-INSTALL prototype APK without Gradle (t30).
#
# The app (com.dsh.t103) drives the full install chain on-device:
#   engine.zip (assets) -> sha256 sha16 -> unpack staging -> .installed
#   -> rename to files/engine/<sha16>/ -> write current (tmp+fsync+rename)
#   -> repoint symlink -> GC -> dlopen verify.  Modes via am start -e mode.
#
# libnode.so is NOT in the APK (production: native libs ride APK lib/);
# it is pushed per-device into the version dir after install (see run.ps1).
#
# Usage:
#   powershell -NoProfile -ExecutionPolicy Bypass -File build.ps1 [-EngineZip path]
param(
    [string]$JdkHome = 'C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2',
    [string]$AndroidSdk = (Join-Path $env:LOCALAPPDATA 'Android\Sdk'),
    [string]$BuildToolsVersion = '37.0.0',
    [string]$Platform = 'android-37.2',
    [string]$NdkHome = 'C:\Android\ndk\android-ndk-r30',
    [string]$NativeApi = '26',
    [string]$Package = 'com.dsh.t103',
    [switch]$Arm64Only,
    [string]$EngineZip = (Join-Path $PSScriptRoot '..\..\..\out\t10\zip\engine.zip')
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

foreach ($p in @($javac, $java, $keytool, $clang, $androidJar,
        (Join-Path $bt 'lib\d8.jar'), (Join-Path $bt 'aapt2.exe'),
        (Join-Path $bt 'zipalign.exe'), (Join-Path $bt 'apksigner.bat'), $EngineZip)) {
    if (-not (Test-Path -LiteralPath $p)) { throw "missing build input: $p" }
}

# 1) libt103inst.so per ABI -> lib/<abi>/
# -Arm64Only: single-ABI APK so the app process itself runs arm64 (translated
# on this x86_64 emulator); dlopen-by-path then accepts the arm64 libnode.
$Abis = if ($Arm64Only) { @('arm64') } else { @('arm64', 'x64') }
foreach ($abi in $Abis) {
    $triple = if ($abi -eq 'arm64') { 'aarch64-linux-android' } else { 'x86_64-linux-android' }
    $libDir = Join-Path $apkRoot "lib\$(if ($abi -eq 'arm64') { 'arm64-v8a' } else { 'x86_64' })"
    New-Item -ItemType Directory -Force -Path $libDir | Out-Null
    & $clang --target=$triple$NativeApi -shared -fPIC -O2 -g0 `
        -I (Join-Path $NdkHome 'sysroot\usr\include') `
        -o (Join-Path $libDir 'libt103inst.so') `
        (Join-Path $here 'jni\t103-native.c') -ldl -llog
    if ($LASTEXITCODE -ne 0) { throw "clang t103inst ($abi) failed" }
    # libt103log.so: __android_log_print forwarding shim (see t103log-shim.c)
    & $clang --target=$triple$NativeApi -shared -fPIC -O2 -g0 `
        -I (Join-Path $NdkHome 'sysroot\usr\include') `
        -o (Join-Path $libDir 'libt103log.so') `
        (Join-Path $here 'jni\t103log-shim.c') -llog
    if ($LASTEXITCODE -ne 0) { throw "clang t103log ($abi) failed" }
}

# 2) javac + d8
New-Item -ItemType Directory -Force -Path $classes, $dex | Out-Null
$sources = @(Get-ChildItem -Path (Join-Path $here 'src') -Recurse -Filter *.java | ForEach-Object { $_.FullName })
& $javac -nowarn -encoding UTF-8 -source 11 -target 11 -classpath $androidJar -d $classes $sources
if ($LASTEXITCODE -ne 0) { throw "javac failed ($LASTEXITCODE)" }
$classFiles = @(Get-ChildItem -Path $classes -Recurse -Filter *.class | ForEach-Object { $_.FullName })
& $java -cp (Join-Path $bt 'lib\d8.jar') com.android.tools.r8.D8 --release --min-api 31 --output $dex $classFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed ($LASTEXITCODE)" }
Copy-Item -LiteralPath (Join-Path $dex 'classes.dex') -Destination (Join-Path $apkRoot 'classes.dex') -Force

# 3) aapt2 link + inject engine.zip (STORED - it is already compressed)
$baseApk = Join-Path $build 'base.apk'
$alignedApk = Join-Path $build 'aligned.apk'
$finalApk = Join-Path $build 't103-test.apk'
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
    Add-ZipEntry $zip 'assets/engine.zip' $EngineZip $true
    foreach ($abi in $Abis) {
        $libName = if ($abi -eq 'arm64') { 'arm64-v8a' } else { 'x86_64' }
        Add-ZipEntry $zip "lib/$libName/libt103inst.so" (Join-Path $apkRoot "lib\$libName\libt103inst.so") $true
        Add-ZipEntry $zip "lib/$libName/libt103log.so" (Join-Path $apkRoot "lib\$libName\libt103log.so") $true
    }
} finally { $zip.Dispose() }

# 4) zipalign + apksigner
if (Test-Path -LiteralPath $alignedApk) { Remove-Item -Force -LiteralPath $alignedApk }
if (Test-Path -LiteralPath $finalApk) { Remove-Item -Force -LiteralPath $finalApk }
& (Join-Path $bt 'zipalign.exe') -p -f 4 $baseApk $alignedApk
if ($LASTEXITCODE -ne 0) { throw "zipalign failed ($LASTEXITCODE)" }
$ks = Join-Path $build 'debug.keystore'
if (-not (Test-Path -LiteralPath $ks)) {
    & $keytool -genkeypair -keystore $ks -storepass android -keypass android -alias androiddebugkey -dname 'CN=T103 Debug,O=DSH,C=CN' -keyalg RSA -validity 10000
    if ($LASTEXITCODE -ne 0) { throw "keytool failed ($LASTEXITCODE)" }
}
& (Join-Path $bt 'apksigner.bat') sign --ks $ks --ks-pass pass:android --key-pass pass:android --ks-key-alias androiddebugkey --out $finalApk $alignedApk
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed ($LASTEXITCODE)" }
& (Join-Path $bt 'apksigner.bat') verify --verbose --print-certs $finalApk
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed ($LASTEXITCODE)" }

Write-Host 'built:'
Get-Item -LiteralPath $finalApk | ForEach-Object { "{0}  {1} bytes" -f $_.FullName, $_.Length }
"APK_SHA256=" + (Get-FileHash -Algorithm SHA256 -LiteralPath $finalApk).Hash
