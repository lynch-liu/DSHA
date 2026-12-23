# Build the s1-real-host APK (NSC-based cleartext, loopback-only) without Gradle.
# Chain: javac -> d8 -> aapt2 link -> add classes.dex -> zipalign -> apksigner.
# Usage:
#   powershell -NoProfile -ExecutionPolicy Bypass -File build.ps1
param(
    [string]$JdkHome = 'C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2',
    [string]$AndroidSdk = (Join-Path $env:LOCALAPPDATA 'Android\Sdk'),
    [string]$BuildToolsVersion = '37.0.0',
    [string]$Platform = 'android-37.2'
)
$ErrorActionPreference = 'Continue'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$src = Join-Path $here 'src'
$res = Join-Path $here 'res'
$build = Join-Path $here 'build'
$classes = Join-Path $build 'classes'
$dex = Join-Path $build 'dex'
$androidJar = Join-Path $AndroidSdk "platforms\$Platform\android.jar"
$bt = Join-Path $AndroidSdk "build-tools\$BuildToolsVersion"
$javac = Join-Path $JdkHome 'bin\javac.exe'
$java = Join-Path $JdkHome 'bin\java.exe'
$keytool = Join-Path $JdkHome 'bin\keytool.exe'
$env:JAVA_HOME = $JdkHome

foreach ($p in @($javac, $java, $keytool, $androidJar, (Join-Path $bt 'lib\d8.jar'), (Join-Path $bt 'aapt2.exe'), (Join-Path $bt 'zipalign.exe'), (Join-Path $bt 'apksigner.bat'))) {
    if (-not (Test-Path -LiteralPath $p)) { throw "missing build tool: $p" }
}
if (Test-Path -LiteralPath $classes) { Remove-Item -Recurse -Force -LiteralPath $classes }
if (Test-Path -LiteralPath $dex) { Remove-Item -Recurse -Force -LiteralPath $dex }
New-Item -ItemType Directory -Force -Path $classes, $dex | Out-Null

$sources = @(Get-ChildItem -Path $src -Recurse -Filter *.java | ForEach-Object { $_.FullName })
Write-Host "[1/6] javac $($sources.Count) source file(s)"
& $javac -nowarn -encoding UTF-8 -source 11 -target 11 -classpath $androidJar -d $classes $sources
if ($LASTEXITCODE -ne 0) { throw "javac failed ($LASTEXITCODE)" }

Write-Host '[2/6] d8 -> classes.dex'
$classFiles = @(Get-ChildItem -Path $classes -Recurse -Filter *.class | ForEach-Object { $_.FullName })
& $java -cp (Join-Path $bt 'lib\d8.jar') com.android.tools.r8.D8 --release --min-api 31 --output $dex $classFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed ($LASTEXITCODE)" }
if (-not (Test-Path -LiteralPath (Join-Path $dex 'classes.dex'))) { throw 'd8 produced no classes.dex' }

Write-Host '[3/6] aapt2 compile + link -> base.apk'
$baseApk = Join-Path $build 'base.apk'
$alignedApk = Join-Path $build 'aligned.apk'
$finalApk = Join-Path $build 's1-real-host.apk'
$resZip = Join-Path $build 'resources.zip'
if (Test-Path -LiteralPath $resZip) { Remove-Item -Force -LiteralPath $resZip }
& (Join-Path $bt 'aapt2.exe') compile --dir $res -o $resZip
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed ($LASTEXITCODE)" }
& (Join-Path $bt 'aapt2.exe') link -o $baseApk -I $androidJar --manifest (Join-Path $here 'AndroidManifest.xml') $resZip --min-sdk-version 31 --target-sdk-version 37
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed ($LASTEXITCODE)" }

Write-Host '[4/6] add classes.dex'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open($baseApk, 'Update')
try {
    $entry = $zip.CreateEntry('classes.dex', [System.IO.Compression.CompressionLevel]::Optimal)
    $in = [System.IO.File]::OpenRead((Join-Path $dex 'classes.dex'))
    $out = $entry.Open()
    try { $in.CopyTo($out) } finally { $out.Dispose(); $in.Dispose() }
} finally { $zip.Dispose() }

Write-Host '[5/6] zipalign + apksigner'
if (Test-Path -LiteralPath $alignedApk) { Remove-Item -Force -LiteralPath $alignedApk }
if (Test-Path -LiteralPath $finalApk) { Remove-Item -Force -LiteralPath $finalApk }
& (Join-Path $bt 'zipalign.exe') -f 4 $baseApk $alignedApk
if ($LASTEXITCODE -ne 0) { throw "zipalign failed ($LASTEXITCODE)" }
$ks = Join-Path $build 'debug.keystore'
if (-not (Test-Path -LiteralPath $ks)) {
    & $keytool -genkeypair -keystore $ks -storepass android -keypass android -alias androiddebugkey -dname 'CN=S1 Debug,O=DSH,C=CN' -keyalg RSA -validity 10000
    if ($LASTEXITCODE -ne 0) { throw "keytool failed ($LASTEXITCODE)" }
}
& (Join-Path $bt 'apksigner.bat') sign --ks $ks --ks-pass pass:android --key-pass pass:android --ks-key-alias androiddebugkey --out $finalApk $alignedApk
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed ($LASTEXITCODE)" }
& (Join-Path $bt 'apksigner.bat') verify --verbose --print-certs $finalApk
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed ($LASTEXITCODE)" }

Write-Host '[6/6] built:'
Get-Item -LiteralPath $finalApk | ForEach-Object { "{0}  {1} bytes" -f $_.FullName, $_.Length }
(Get-FileHash -Algorithm SHA256 -LiteralPath $finalApk).Hash
