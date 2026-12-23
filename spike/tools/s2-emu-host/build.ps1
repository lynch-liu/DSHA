# Build the minimal S-2-EMU host APK without Gradle (t15).
#
# Chain: NDK clang (s2emu-native.c + std addon) -> javac -> d8 ->
#        aapt2 link -> add classes.dex + lib/arm64-v8a/*.so + assets ->
#        zipalign (-p: page-align uncompressed .so) -> apksigner.
#
# The linked addon (DT_NEEDED libnode.so) is t9's canonical product-shaped
# artifact from spike/evidence/T001-L/hello-addon-arm64.so; the standard-form
# contrast addon is compiled here from engine/tools/hello-addon/hello-addon.c
# WITHOUT -lnode, reproducing the R4 original.
#
# Usage:
#   powershell -NoProfile -ExecutionPolicy Bypass -File build.ps1
param(
    [string]$JdkHome = 'C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2',
    [string]$AndroidSdk = (Join-Path $env:LOCALAPPDATA 'Android\Sdk'),
    [string]$BuildToolsVersion = '37.0.0',
    [string]$Platform = 'android-37.2',
    [string]$NdkHome = 'C:\Android\ndk\android-ndk-r30',
    [string]$NativeApi = '26'
)
$ErrorActionPreference = 'Continue'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = Split-Path -Parent (Split-Path -Parent (Split-Path -Parent $here))
$src = Join-Path $here 'src'
$jni = Join-Path $here 'jni'
$build = Join-Path $here 'build'
$classes = Join-Path $build 'classes'
$dex = Join-Path $build 'dex'
$apkRoot = Join-Path $build 'apk'
$androidJar = Join-Path $AndroidSdk "platforms\$Platform\android.jar"
$bt = Join-Path $AndroidSdk "build-tools\$BuildToolsVersion"
$javac = Join-Path $JdkHome 'bin\javac.exe'
$java = Join-Path $JdkHome 'bin\java.exe'
$keytool = Join-Path $JdkHome 'bin\keytool.exe'
$clang = Join-Path $NdkHome 'toolchains\llvm\prebuilt\windows-x86_64\bin\clang.exe'
$env:JAVA_HOME = $JdkHome
# t9's canonical linked addon (DT_NEEDED libnode.so), relative to the repo root.
$linkedAddon = Join-Path $repoRoot 'spike\evidence\T001-L\hello-addon-arm64.so'
$nodeHeaders = Join-Path $repoRoot 'engine\prebuilts\arm64-v8a\include\node'
$libnode = Join-Path $repoRoot 'engine\prebuilts\arm64-v8a\libnode.so'
# libnode.so's DT_NEEDED pulls in libc++_shared.so; the app linker namespace
# (clns-*) cannot resolve it from the system apex, so the APK must bundle it
# (this run is what proved that - see evidence 02-loadlibrary-logcat.txt).
$libcpp = Join-Path $NdkHome 'toolchains\llvm\prebuilt\windows-x86_64\sysroot\usr\lib\aarch64-linux-android\libc++_shared.so'

foreach ($p in @($javac, $java, $keytool, $clang, $androidJar,
        (Join-Path $bt 'lib\d8.jar'), (Join-Path $bt 'aapt2.exe'),
        (Join-Path $bt 'zipalign.exe'), (Join-Path $bt 'apksigner.bat'),
        $linkedAddon, $nodeHeaders, $libnode, $libcpp)) {
    if (-not (Test-Path -LiteralPath $p)) { throw "missing build input: $p" }
}

foreach ($d in @($classes, $dex, $apkRoot,
        (Join-Path $apkRoot 'classes'), (Join-Path $apkRoot 'lib\arm64-v8a'),
        (Join-Path $apkRoot 'assets'), (Join-Path $apkRoot 'assets\addons'))) {
    New-Item -ItemType Directory -Force -Path $d | Out-Null
}

Write-Host '[1/7] NDK clang: s2emu-native.c -> libs2emu.so'
& $clang --target=aarch64-linux-android$NativeApi -shared -fPIC -O2 -g0 `
    -I (Join-Path $NdkHome 'sysroot\usr\include') `
    -o (Join-Path $apkRoot 'lib\arm64-v8a\libs2emu.so') `
    (Join-Path $jni 's2emu-native.c') -llog -ldl
if ($LASTEXITCODE -ne 0) { throw "clang s2emu-native failed ($LASTEXITCODE)" }

Write-Host '[2/7] NDK clang: hello-addon.c (standard form, NO -lnode)'
& $clang --target=aarch64-linux-android$NativeApi -shared -fPIC -O2 -g0 `
    -I $nodeHeaders `
    -o (Join-Path $apkRoot 'assets\addons\hello-addon-std.node') `
    (Join-Path $repoRoot 'engine\tools\hello-addon\hello-addon.c')
if ($LASTEXITCODE -ne 0) { throw "clang std addon failed ($LASTEXITCODE)" }

Write-Host '[3/7] stage linked addon + libnode + libc++_shared into the APK staging tree'
Copy-Item -LiteralPath $linkedAddon -Destination (Join-Path $apkRoot 'assets\addons\hello-addon-linked.node') -Force
Copy-Item -LiteralPath $libnode -Destination (Join-Path $apkRoot 'lib\arm64-v8a\libnode.so') -Force
Copy-Item -LiteralPath $libcpp -Destination (Join-Path $apkRoot 'lib\arm64-v8a\libc++_shared.so') -Force

Write-Host '[4/7] javac + d8'
if (Test-Path -LiteralPath $classes) { Remove-Item -Recurse -Force -LiteralPath $classes }
if (Test-Path -LiteralPath $dex) { Remove-Item -Recurse -Force -LiteralPath $dex }
New-Item -ItemType Directory -Force -Path $classes, $dex | Out-Null
$sources = @(Get-ChildItem -Path $src -Recurse -Filter *.java | ForEach-Object { $_.FullName })
& $javac -nowarn -encoding UTF-8 -source 11 -target 11 -classpath $androidJar -d $classes $sources
if ($LASTEXITCODE -ne 0) { throw "javac failed ($LASTEXITCODE)" }
$classFiles = @(Get-ChildItem -Path $classes -Recurse -Filter *.class | ForEach-Object { $_.FullName })
& $java -cp (Join-Path $bt 'lib\d8.jar') com.android.tools.r8.D8 --release --min-api 31 --output $dex $classFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed ($LASTEXITCODE)" }
Copy-Item -LiteralPath (Join-Path $dex 'classes.dex') -Destination (Join-Path $apkRoot 'classes.dex') -Force

Write-Host '[5/7] hash-named page asset + index.html'
$page = Get-Content -Raw -Encoding UTF8 (Join-Path $here 'assets\index.html')
$js = Get-Content -Raw -Encoding UTF8 (Join-Path $here 'assets\s2-page.js')
$hash = (Get-FileHash -Algorithm SHA256 -InputStream ([System.IO.MemoryStream]::new([System.Text.Encoding]::UTF8.GetBytes($js)))).Hash.ToLower()
$hashedName = "assets\$hash.js"
Copy-Item -LiteralPath (Join-Path $here 'assets\s2-page.js') -Destination (Join-Path $apkRoot $hashedName) -Force
Copy-Item -LiteralPath (Join-Path $here 'assets\s2-page.js') -Destination (Join-Path $here $hashedName) -Force
$page = $page -replace '\./PLACEHOLDER\.js', "./$hash.js"
# Write the patched page back to the source assets dir as well: run.ps1's
# serve.py serves from there, so the served tree must match the APK.
[System.IO.File]::WriteAllText((Join-Path $here 'assets\index.html'), $page, [System.Text.UTF8Encoding]::new($false))
[System.IO.File]::WriteAllText((Join-Path $apkRoot 'assets\index.html'), $page, [System.Text.UTF8Encoding]::new($false))

Write-Host '[6/7] aapt2 link -> base.apk, then inject dex + libs + assets'
$baseApk = Join-Path $build 'base.apk'
$alignedApk = Join-Path $build 'aligned.apk'
$finalApk = Join-Path $build 's2emu-test.apk'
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
    Add-ZipEntry $zip 'lib/arm64-v8a/libs2emu.so' (Join-Path $apkRoot 'lib\arm64-v8a\libs2emu.so') $true
    Add-ZipEntry $zip 'lib/arm64-v8a/libnode.so' (Join-Path $apkRoot 'lib\arm64-v8a\libnode.so') $true
    Add-ZipEntry $zip 'lib/arm64-v8a/libc++_shared.so' (Join-Path $apkRoot 'lib\arm64-v8a\libc++_shared.so') $true
    Add-ZipEntry $zip 'assets/index.html' (Join-Path $apkRoot 'assets\index.html') $false
    Add-ZipEntry $zip $hashedName (Join-Path $apkRoot $hashedName) $false
    Add-ZipEntry $zip 'assets/addons/hello-addon-linked.node' (Join-Path $apkRoot 'assets\addons\hello-addon-linked.node') $true
    Add-ZipEntry $zip 'assets/addons/hello-addon-std.node' (Join-Path $apkRoot 'assets\addons\hello-addon-std.node') $true
} finally { $zip.Dispose() }

Write-Host '[7/7] zipalign -p (page-align .so) + apksigner'
if (Test-Path -LiteralPath $alignedApk) { Remove-Item -Force -LiteralPath $alignedApk }
if (Test-Path -LiteralPath $finalApk) { Remove-Item -Force -LiteralPath $finalApk }
& (Join-Path $bt 'zipalign.exe') -p -f 4 $baseApk $alignedApk
if ($LASTEXITCODE -ne 0) { throw "zipalign failed ($LASTEXITCODE)" }
$ks = Join-Path $build 'debug.keystore'
if (-not (Test-Path -LiteralPath $ks)) {
    & $keytool -genkeypair -keystore $ks -storepass android -keypass android -alias androiddebugkey -dname 'CN=S2 Debug,O=DSH,C=CN' -keyalg RSA -validity 10000
    if ($LASTEXITCODE -ne 0) { throw "keytool failed ($LASTEXITCODE)" }
}
& (Join-Path $bt 'apksigner.bat') sign --ks $ks --ks-pass pass:android --key-pass pass:android --ks-key-alias androiddebugkey --out $finalApk $alignedApk
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed ($LASTEXITCODE)" }
& (Join-Path $bt 'apksigner.bat') verify --verbose --print-certs $finalApk
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed ($LASTEXITCODE)" }

Write-Host 'built:'
Get-Item -LiteralPath $finalApk | ForEach-Object { "{0}  {1} bytes" -f $_.FullName, $_.Length }
"APK_SHA256=" + (Get-FileHash -Algorithm SHA256 -LiteralPath $finalApk).Hash
"PAGE_ASSET=assets/$hash.js"
