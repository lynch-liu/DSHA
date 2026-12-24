# t26 formal re-run on real device (OnePlus 7T Pro). Captures raw evidence
# into repo/spike/evidence/S-2/real-device/ (distinct from S-2-EMU).
$ErrorActionPreference = 'Continue'
$adb = 'C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe'
$dev = 'd25353bb'
$stage = '/data/local/tmp/t30-device'
$out = 'C:\LOCAL\DSHA\repo\spike\evidence\S-2\real-device'
New-Item -ItemType Directory -Force -Path $out | Out-Null

function Dev([string]$c) { & $adb -s $dev shell $c 2>&1 }
function Pull([string]$remote, [string]$local) {
    & $adb -s $dev pull $remote (Join-Path $out $local) | Out-Null
}

# --- 0. env raw ---
$envLines = @(
    '=== t26 S-2 real-device re-run ===',
    'adb devices -l: ' + (& $adb devices -l | Out-String).Trim(),
    'getenforce = ' + (Dev 'getenforce').Trim()
)
foreach ($p in @('ro.product.model','ro.product.manufacturer','ro.build.version.release','ro.build.version.sdk',
    'ro.build.version.security_patch','ro.product.cpu.abi','ro.product.cpu.abilist','ro.build.fingerprint',
    'ro.dalvik.vm.native.bridge','ro.dalvik.vm.isa.arm64','ro.hardware','init.svc.adbd')) {
    $envLines += "$p = " + (Dev "getprop $p").Trim()
}
$envLines += 'dumpsys webviewupdate (tail): ' + (Dev 'dumpsys webviewupdate | tail -6' | Out-String).Trim()
$envLines | Set-Content -LiteralPath (Join-Path $out 'env-raw.txt') -Encoding UTF8

# --- 1. dlopen libnode + node::Start (hello) ---
Dev "cd $stage; DLOPEN_LIBCPP=$stage/libc++_shared.so DLOPEN_LIBNODE=$stage/libnode.so ./dlopen_runner hello.js > /data/local/tmp/t30-device/r01.txt 2>&1; cat /data/local/tmp/t30-device/r01.txt" | Out-String | Set-Content -LiteralPath (Join-Path $out '01-dlopen-node-start.txt') -Encoding UTF8

# --- 2. node:sqlite ---
Dev "cd $stage; DLOPEN_LIBCPP=$stage/libc++_shared.so DLOPEN_LIBNODE=$stage/libnode.so ./dlopen_runner sqlite-check.js > /data/local/tmp/t30-device/r02.txt 2>&1; cat /data/local/tmp/t30-device/r02.txt" | Out-String | Set-Content -LiteralPath (Join-Path $out '02-sqlite.txt') -Encoding UTF8

# --- 3. native module matrix (stock require, production payload) ---
Dev "cd $stage; DLOPEN_LIBCPP=$stage/libc++_shared.so DLOPEN_LIBNODE=$stage/libnode.so PROBES=$stage/probes ./dlopen_runner native-matrix.js > /data/local/tmp/t30-device/r03.txt 2>&1; cat /data/local/tmp/t30-device/r03.txt" | Out-String | Set-Content -LiteralPath (Join-Path $out '03-native-matrix.txt') -Encoding UTF8

# --- 4. published prebuild direct dlopen (ERR_DLOPEN_FAILED re-verify) ---
Dev "cd $stage; DLOPEN_LIBCPP=$stage/libc++_shared.so DLOPEN_LIBNODE=$stage/libnode.so ./dlopen_runner prebuild-probe.js > /data/local/tmp/t30-device/r04.txt 2>&1; cat /data/local/tmp/t30-device/r04.txt" | Out-String | Set-Content -LiteralPath (Join-Path $out '04-prebuild-err.txt') -Encoding UTF8

# --- 5. hello-addon N-API dlopen (liblogshim preloaded) ---
Dev "cd $stage; DLOPEN_LIBCPP=$stage/libc++_shared.so DLOPEN_LIBNODE=$stage/libnode.so DLOPEN_PRELOAD=$stage/liblogshim.so ./dlopen_runner addon-smoke.js > /data/local/tmp/t30-device/r05.txt 2>&1; cat /data/local/tmp/t30-device/r05.txt" | Out-String | Set-Content -LiteralPath (Join-Path $out '05-addon-napi.txt') -Encoding UTF8

# --- 6. t103 APK install -> boot verify (clean state) ---
$pkg = 'com.dsh.t103'
$apk = 'C:\LOCAL\DSHA\repo\spike\tools\t103-install\build\t103-test.apk'
$engineZip = 'C:\LOCAL\DSHA\repo\out\t10\zip\engine.zip'
$libnode = 'C:\LOCAL\DSHA\repo\engine\prebuilts\arm64-v8a\libnode.so'
$cxx = 'C:\Android\ndk\android-ndk-r30\toolchains\llvm\prebuilt\windows-x86_64\sysroot\usr\lib\aarch64-linux-android\libc++_shared.so'
$t103 = @()
$t103 += '=== t103 install -> boot on real device ==='
(& $adb -s $dev install -r $apk) | ForEach-Object { $t103 += $_ }
Dev "run-as $pkg sh -c 'rm -rf files/engine-* files/engine-current files/engine-staging files/engine.zip'" | ForEach-Object { $t103 += "reset: $_" }
& $adb -s $dev push $engineZip /data/local/tmp/engine.zip | Out-Null
Dev "run-as $pkg cp /data/local/tmp/engine.zip files/engine.zip; run-as $pkg ls -l files/engine.zip" | ForEach-Object { $t103 += $_ }
& $adb -s $dev push $libnode /data/local/tmp/libnode.so | Out-Null
& $adb -s $dev push $cxx /data/local/tmp/libc++_shared.so | Out-Null
Dev 'cp /system/lib64/liblog.so /data/local/tmp/liblog.so' | Out-Null
& $adb -s $dev logcat -c | Out-Null
& $adb -s $dev shell "am force-stop $pkg" | Out-Null
& $adb -s $dev shell am start -W -n "$pkg/.MainActivity" -e mode install | Out-Null
Start-Sleep -Seconds 75
$v1 = (Dev 'logcat -d | grep -E " I T103| E T103"' | Out-String)
$t103 += $v1
$v1sha = ([regex]::Match($v1, 'sha16=([0-9a-f]{16})')).Groups[1].Value
$t103 += "v1 sha16 = $v1sha"
Dev "run-as $pkg mkdir -p files/engine-$v1" | Out-Null
Dev "run-as $pkg cp /data/local/tmp/libnode.so files/engine-$v1/libnode.so" | Out-Null
Dev "run-as $pkg cp /data/local/tmp/libc++_shared.so files/engine-$v1/libc++_shared.so; run-as $pkg cp /data/local/tmp/liblog.so files/engine-$v1/liblog.so" | Out-Null
& $adb -s $dev logcat -c | Out-Null
& $adb -s $dev shell "am force-stop $pkg" | Out-Null
& $adb -s $dev shell am start -W -n "$pkg/.MainActivity" -e mode boot | Out-Null
Start-Sleep -Seconds 30
$t103 += (Dev 'logcat -d | grep -E " I T103| E T103"' | Out-String)
$t103 | Set-Content -LiteralPath (Join-Path $out '06-t103-install-boot.txt') -Encoding UTF8

'--- key lines 01 ---'; Get-Content (Join-Path $out '01-dlopen-node-start.txt') | Select-Object -First 6
'--- key lines 02 ---'; Get-Content (Join-Path $out '02-sqlite.txt') | Select-Object -First 4
'--- key lines 03 ---'; Get-Content (Join-Path $out '03-native-matrix.txt') | Select-String 'loaded' | Select-Object -First 8
'--- key lines 04 ---'; Get-Content (Join-Path $out '04-prebuild-err.txt') | Select-Object -First 4
'--- key lines 05 ---'; Get-Content (Join-Path $out '05-addon-napi.txt') | Select-Object -First 6
'--- key lines 06 ---'; Get-Content (Join-Path $out '06-t103-install-boot.txt') | Select-String 'VERIFY|BOOT:|sha16|install' | Select-Object -First 12
