# t30 VERIFY rerun (2026-12-23, real device d25353bb OnePlus 7T Pro).
# Re-runs the S-2 real-device dlopen matrix against the CURRENT production
# payload unpacked inside the app (files/engine-<sha>/node_modules from the
# t103 shell APK payload f53f57659169b139), per captain request. Fresh
# evidence dir (original S-2/real-device/ untouched, append-only).
$ErrorActionPreference = 'Continue'
$adb = 'C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe'
$dev = 'd25353bb'
$stage = '/data/local/tmp/t30-device'
$out = 'C:\LOCAL\DSHA\repo\spike\evidence\S-2\real-device-rerun2'
New-Item -ItemType Directory -Force -Path $out | Out-Null
$pkg = 'com.dsh.shell'
$engineDir = '/data/data/com.dsh.shell/files/engine'

function Dev([string]$c) { & $adb -s $dev shell $c 2>&1 }
function Save([string]$name, [string]$text) {
    [System.IO.File]::WriteAllText((Join-Path $out $name), $text)
}

# --- 0. env raw ---
$envLines = @(
    '=== t30 VERIFY rerun2 (2026-12-23) on real device ===',
    'adb devices -l: ' + (& $adb devices -l | Out-String).Trim(),
    'getenforce = ' + (Dev 'getenforce').Trim()
)
foreach ($p in @('ro.product.model','ro.product.manufacturer','ro.build.version.release','ro.build.version.sdk',
    'ro.build.version.security_patch','ro.product.cpu.abi','ro.product.cpu.abilist',
    'ro.dalvik.vm.native.bridge','ro.hardware','init.svc.adbd')) {
    $envLines += "$p = " + (Dev "getprop $p").Trim()
}
Save 'env-raw.txt' ($envLines -join "`n")

# engine dir currently installed by the t103 shell APK
$cur = (Dev "run-as $pkg cat files/engine-current").Trim()
Save 'engine-current.txt' "engine-current -> $cur`nengineDir = $engineDir/$cur`nnode_modules = $engineDir/$cur/node_modules"

# --- 1. dlopen libnode + node::Start (hello) ---
Save '01-dlopen-node-start.txt' ((Dev "cd $stage; DLOPEN_LIBCPP=$stage/libc++_shared.so DLOPEN_LIBNODE=$stage/libnode.so ./dlopen_runner hello.js" | Out-String))

# --- 2. node:sqlite ---
Save '02-sqlite.txt' ((Dev "cd $stage; DLOPEN_LIBCPP=$stage/libc++_shared.so DLOPEN_LIBNODE=$stage/libnode.so ./dlopen_runner sqlite-check.js" | Out-String))

# --- 3. native module matrix (stock require, LIVE app payload node_modules) ---
$nm = "$engineDir/$cur/node_modules"
Save '03-native-matrix.txt' ((Dev "cd $stage; DLOPEN_LIBCPP=$stage/libc++_shared.so DLOPEN_LIBNODE=$stage/libnode.so PROBES=$nm ./dlopen_runner native-matrix.js" | Out-String))

# --- 4. published prebuild direct dlopen (ERR_DLOPEN_FAILED re-verify) ---
Save '04-prebuild-err.txt' ((Dev "cd $stage; DLOPEN_LIBCPP=$stage/libc++_shared.so DLOPEN_LIBNODE=$stage/libnode.so ./dlopen_runner prebuild-probe.js" | Out-String))

# --- 5. hello-addon N-API dlopen (liblogshim preloaded) ---
Save '05-addon-napi.txt' ((Dev "cd $stage; DLOPEN_LIBCPP=$stage/libc++_shared.so DLOPEN_LIBNODE=$stage/libnode.so DLOPEN_PRELOAD=$stage/liblogshim.so ./dlopen_runner addon-smoke.js" | Out-String))

'--- 01 ---'; Get-Content (Join-Path $out '01-dlopen-node-start.txt') | Select-Object -First 4
'--- 02 ---'; Get-Content (Join-Path $out '02-sqlite.txt') | Select-Object -First 4
'--- 03 ---'; Get-Content (Join-Path $out '03-native-matrix.txt') | Select-String 'label|loaded|ERR_DLOPEN|MODULE_NOT_FOUND' | Select-Object -First 14
'--- 04 ---'; Get-Content (Join-Path $out '04-prebuild-err.txt') | Select-Object -First 4
'--- 05 ---'; Get-Content (Join-Path $out '05-addon-napi.txt') | Select-Object -First 4
