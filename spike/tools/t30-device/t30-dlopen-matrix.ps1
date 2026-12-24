# t30 VERIFY: device-side arm64 native-module dlopen matrix on real device d25353bb.
# Runs the engine's own node binary (runtime/arm64-v8a/node-runner) via run-as,
# executing matrix.js inside the unpacked engine dir so require() resolves node_modules.
param(
    [string]$MatrixJs = 'C:\LOCAL\DSHA\repo\spike\tools\t30-device\matrix.js',
    [string]$OutDir   = 'C:\LOCAL\DSHA\repo\spike\evidence\T30-DEVICE'
)
$ErrorActionPreference = 'Stop'
$adb = 'C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe'
$pkg = 'com.dsh.shell'
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
function Invoke-Adb([string[]]$Arguments) {
    & $adb -s d25353bb @Arguments
    if ($LASTEXITCODE -ne 0) { Write-Warning "adb $($Arguments -join ' ') exit=$LASTEXITCODE" }
}
function Step([string]$Text) { Write-Host ""; Write-Host "== $Text" -ForegroundColor Cyan }

Step 'push matrix.js'
Invoke-Adb push $MatrixJs '/data/local/tmp/t30-matrix.js'

Step 'engine dir + node binary presence'
$engineDir = '/data/data/com.dsh.shell/files/engine'
Invoke-Adb shell "run-as $pkg sh -c 'cd $engineDir && ls bin/dsh.mjs runtime/arm64-v8a/node-runner native/arm64-v8a/hello-addon.node prebuilts/arm64-v8a/libnode.so'"

Step 'run dlopen matrix (engine node, run-as)'
$cmd = "run-as $pkg sh -c 'cd $engineDir && cp /data/local/tmp/t30-matrix.js t30-matrix.js && ./runtime/arm64-v8a/node-runner t30-matrix.js'"
$output = Invoke-Adb shell $cmd
$output | Tee-Object -FilePath (Join-Path $OutDir 'dlopen-matrix.txt')

Step 'cleanup matrix.js from engine dir'
Invoke-Adb shell "run-as $pkg rm $engineDir/t30-matrix.js"

Write-Host ""
Write-Host "DONE -> $OutDir"
