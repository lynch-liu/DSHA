# t103 install-chain test runner (t30). Drives the prototype on a device/emulator:
#   install v1 -> stage libnode -> boot verify -> install v2 -> switch/rollback
#   -> half-state kills (mid_unpack / after_unpack / before_current / after_current)
#      each followed by boot adjudication.
# Raw T103 logcat lines are written to spike/evidence/T103-INSTALL/raw/.
#
# Usage:
#   powershell -NoProfile -ExecutionPolicy Bypass -File run.ps1 -Device emulator-5554 -Abi arm64
#   powershell -NoProfile -ExecutionPolicy Bypass -File run.ps1 -Device emulator-5556 -Abi x64
param(
    [Parameter(Mandatory)][string]$Device,
    [Parameter(Mandatory)][ValidateSet('arm64','x64')][string]$Abi,
    [string]$Adb = (Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'),
    [string]$EngineZip = 'C:\LOCAL\DSHA\repo\out\t10\zip\engine.zip',
    [string]$Apk = 'C:\LOCAL\DSHA\repo\spike\tools\t103-install\build\t103-test.apk',
    [string]$RawDir = 'C:\LOCAL\DSHA\repo\spike\evidence\T103-INSTALL\raw'
)
# engine.zip carries the JS closure only (3260 entries, all under node_modules);
# libnode.so/libc++_shared.so are NOT in the zip — they ride the APK lib/ side
# (D-3: native libs in APK, JS closure in engine.zip) and are staged per
# version dir per device ABI. arm64 = production ABI (translated on this
# x86_64 emulator); x64 = emulator-native for fast iteration.
$Libnode = 'C:\LOCAL\DSHA\repo\engine\prebuilts\arm64-v8a\libnode.so'
$CxxShared = 'C:\Android\ndk\android-ndk-r30\toolchains\llvm\prebuilt\windows-x86_64\sysroot\usr\lib\aarch64-linux-android\libc++_shared.so'
$ErrorActionPreference = 'Continue'
New-Item -ItemType Directory -Force -Path $RawDir | Out-Null
$pkg = 'com.dsh.t103'
$tag = "$($Device -replace 'emulator-','')"
$RawFile = Join-Path $RawDir "t30-$tag.txt"
$NeedsStage = $true
if ($Abi -eq 'x64') {
    $Libnode = 'C:\LOCAL\DSHA\repo\engine\prebuilts\x86_64\libnode.so'
    $CxxShared = 'C:\Android\ndk\android-ndk-r30\toolchains\llvm\prebuilt\windows-x86_64\sysroot\usr\lib\x86_64-linux-android\libc++_shared.so'
}

function Log([string]$m) { Add-Content -LiteralPath $RawFile -Value $m }

function Start-Mode([string]$mode, [string]$extra = '', [string]$sha = '') {
    & $Adb -s $Device logcat -c | Out-Null
    & $Adb -s $Device shell "am force-stop $pkg" | Out-Null
    $amArgs = @('am','start','-W','-n',"$pkg/.MainActivity",'-e','mode',$mode)
    if ($extra -eq 'sha') { $amArgs += @('-e','sha',$sha) }
    if ($extra -eq 'kill') { $amArgs += @('-e','killpoint',$sha) }
    & $Adb -s $Device shell @amArgs | Out-Null
    # arm64-translated unpack of 3260 files with per-file fsync needs >30s
    $sleep = if ($mode -eq 'install') { 90 } else { 30 }
    Start-Sleep -Seconds $sleep
    $lines = & $Adb -s $Device logcat -d 2>$null | Select-String -CaseSensitive ' I T103| E T103' | ForEach-Object { $_.Line }
    foreach ($l in $lines) { Log $l }
    return ($lines -join "`n")
}

Log "=== t30 $tag run: device=$Device abi=$Abi ==="
Log "--- env ---"
$enf = (& $Adb -s $Device shell 'getenforce').Trim()
Log "getenforce = $enf"
foreach ($p in @('ro.dalvik.vm.native.bridge','ro.dalvik.vm.isa.arm64','ro.product.cpu.abi')) {
    $v = (& $Adb -s $Device shell "getprop $p").Trim()
    Log "$p = $v"
}

Log "`n--- [0] install APK + reset app state ---"
(& $Adb -s $Device install -r $Apk) | ForEach-Object { Log $_ }
# full reset: drop any leftover state incl. a wrongly-created real files/engine dir
& $Adb -s $Device shell "run-as $pkg sh -c 'if [ -e files/engine ] && [ ! -L files/engine ]; then rm -rf files/engine; fi; rm -rf files/engine-* files/engine-current files/engine-staging files/engine.zip'" 2>&1 | ForEach-Object { Log "reset: $_" }
& $Adb -s $Device push $EngineZip /data/local/tmp/engine.zip | Out-Null
$cpOut = (& $Adb -s $Device shell "run-as $pkg cp /data/local/tmp/engine.zip files/engine.zip; run-as $pkg ls -l files/engine.zip") 2>&1
$cpOut | ForEach-Object { Log "run-as cp: $_" }

Log "`n--- [1] install v1 ---"
$r = Start-Mode install
$v1 = ([regex]::Match($r, 'sha16=([0-9a-f]{16})')).Groups[1].Value
Log "v1 sha16 = $v1"

Log "`n--- [2] boot verify v1 ---"
if ($NeedsStage) {
    & $Adb -s $Device push $Libnode /data/local/tmp/libnode.so | Out-Null
    & $Adb -s $Device push $CxxShared /data/local/tmp/libc++_shared.so | Out-Null
    & $Adb -s $Device shell "cp /system/lib64/liblog.so /data/local/tmp/liblog.so" | Out-Null
    & $Adb -s $Device shell "run-as $pkg mkdir -p files/engine-$v1" | Out-Null
    & $Adb -s $Device shell "run-as $pkg cp /data/local/tmp/libnode.so files/engine-$v1/libnode.so" | Out-Null
    & $Adb -s $Device shell "run-as $pkg cp /data/local/tmp/libc++_shared.so files/engine-$v1/libc++_shared.so; run-as $pkg cp /data/local/tmp/liblog.so files/engine-$v1/liblog.so" | Out-Null
}
$r = Start-Mode boot
Log "boot v1 result: $(($r -split "`n" | Select-String 'VERIFY|BOOT:') -join ' | ')"

Log "`n--- [3] build v2 zip (copy + marker) + install v2 ---"
$v2Zip = Join-Path $env:TEMP 'engine-v2.zip'
Copy-Item $EngineZip $v2Zip -Force
Add-Type -AssemblyName System.IO.Compression.FileSystem
$z = [System.IO.Compression.ZipFile]::Open($v2Zip, 'Update')
$e = $z.CreateEntry('VERSION-MARKER-v2.txt')
$o = $e.Open(); $b = [Text.Encoding]::UTF8.GetBytes('v2'); $o.Write($b,0,$b.Length); $o.Dispose()
$z.Dispose()
& $Adb -s $Device push $v2Zip /data/local/tmp/engine-v2.zip | Out-Null
& $Adb -s $Device shell "run-as $pkg cp /data/local/tmp/engine-v2.zip files/engine.zip" | Out-Null
$r = Start-Mode install
$v2 = ([regex]::Match($r, 'sha16=([0-9a-f]{16})')).Groups[1].Value
Log "v2 sha16 = $v2"
if ($NeedsStage) {
    & $Adb -s $Device shell "run-as $pkg mkdir -p files/engine-$v2" | Out-Null
    & $Adb -s $Device shell "run-as $pkg cp /data/local/tmp/libnode.so files/engine-$v2/libnode.so" | Out-Null
    & $Adb -s $Device shell "run-as $pkg cp /data/local/tmp/libc++_shared.so files/engine-$v2/libc++_shared.so; run-as $pkg cp /data/local/tmp/liblog.so files/engine-$v2/liblog.so" | Out-Null
}

Log "`n--- [4] switch v1 -> v2 (new process resolves v2) ---"
$r = Start-Mode switch sha $v2
Log "switch result: $(($r -split "`n" | Select-String 'SWITCH|VERIFY') -join ' | ')"
$r = Start-Mode boot
Log "boot after switch: $(($r -split "`n" | Select-String 'VERIFY|BOOT: current') -join ' | ')"

Log "`n--- [5] rollback v2 -> v1 ---"
$r = Start-Mode switch sha $v1
Log "rollback result: $(($r -split "`n" | Select-String 'SWITCH|VERIFY|GC') -join ' | ')"
$r = Start-Mode boot
Log "boot after rollback: $(($r -split "`n" | Select-String 'VERIFY|BOOT: current') -join ' | ')"

Log "`n--- [6] build v3 zip (marker v3) + half-state: mid_unpack (SIGKILL during unpack) ---"
$v3Zip = Join-Path $env:TEMP 'engine-v3.zip'
Copy-Item $EngineZip $v3Zip -Force
$z = [System.IO.Compression.ZipFile]::Open($v3Zip, 'Update')
$e = $z.CreateEntry('VERSION-MARKER-v3.txt')
$o = $e.Open(); $b = [Text.Encoding]::UTF8.GetBytes('v3'); $o.Write($b,0,$b.Length); $o.Dispose()
$z.Dispose()
& $Adb -s $Device push $v3Zip /data/local/tmp/engine-v3.zip | Out-Null
& $Adb -s $Device shell "run-as $pkg cp /data/local/tmp/engine-v3.zip files/engine.zip" | Out-Null
$r = Start-Mode install kill mid_unpack
Log "mid_unpack killpoint + auto-restart evidence above"
& $Adb -s $Device shell "am force-stop $pkg" | Out-Null
& $Adb -s $Device shell "run-as $pkg ls -la files/engine-staging/ 2>&1; run-as $pkg ls files/engine-staging/*/ 2>&1 | head -5; run-as $pkg cat files/engine-current 2>&1" | ForEach-Object { Log "residue: $_" }
$r = Start-Mode boot
Log "boot after mid_unpack kill: $(($r -split "`n" | Select-String 'BOOT|VERIFY|heal') -join ' | ')"

Log "`n--- [7] half-state H1: current points to nonexistent dir (manual injection) ---"
& $Adb -s $Device shell "run-as $pkg sh -c 'echo deadbeefdeadbeef > files/engine-current; cat files/engine-current'" | ForEach-Object { Log "inject H1: $_" }
$r = Start-Mode boot
Log "boot H1 (current bogus): $(($r -split "`n" | Select-String 'BOOT|VERIFY|heal|rollback') -join ' | ')"

Log "`n--- [8] half-state H2: symlink dangles (target missing) (manual injection) ---"
& $Adb -s $Device shell "run-as $pkg sh -c 'echo $v1 > files/engine-current; ln -sfn engine-nope files/engine; readlink files/engine; cat files/engine-current'" | ForEach-Object { Log "inject H2: $_" }
& $Adb -s $Device shell "run-as $pkg cat files/engine-current" | ForEach-Object { Log "current still: $_" }
$r = Start-Mode boot
Log "boot H2 (dangling symlink): $(($r -split "`n" | Select-String 'BOOT|VERIFY|heal|symlink') -join ' | ')"

Log "`n--- [9] half-state: after_current via killpoint (SIGKILL after current, before symlink) ---"
& $Adb -s $Device shell "run-as $pkg sh -c 'echo $v1 > files/engine-current; ln -sfn engine-$v1 files/engine'" | Out-Null
& $Adb -s $Device shell "run-as $pkg cp /data/local/tmp/engine-v2.zip files/engine.zip" | Out-Null
$r = Start-Mode install kill after_current
& $Adb -s $Device shell "am force-stop $pkg" | Out-Null
& $Adb -s $Device shell "run-as $pkg ls -l files/engine; run-as $pkg readlink files/engine; run-as $pkg cat files/engine-current" | ForEach-Object { Log "residue: $_" }
if ($NeedsStage) {
    & $Adb -s $Device shell "run-as $pkg mkdir -p files/engine-$v2; run-as $pkg cp /data/local/tmp/libnode.so files/engine-$v2/libnode.so; run-as $pkg cp /data/local/tmp/libc++_shared.so files/engine-$v2/libc++_shared.so; run-as $pkg cp /data/local/tmp/liblog.so files/engine-$v2/liblog.so" | Out-Null
}
$r = Start-Mode boot
Log "boot after after_current kill (self-heal?): $(($r -split "`n" | Select-String 'BOOT|VERIFY|heal') -join ' | ')"

Log "`n--- [10] recover: clean reinstall v2 + boot + ls -Z ---"
& $Adb -s $Device shell "run-as $pkg cp /data/local/tmp/engine-v2.zip files/engine.zip" | Out-Null
$r = Start-Mode install
if ($NeedsStage) {
    & $Adb -s $Device shell "run-as $pkg mkdir -p files/engine-$v2; run-as $pkg cp /data/local/tmp/libnode.so files/engine-$v2/libnode.so; run-as $pkg cp /data/local/tmp/libc++_shared.so files/engine-$v2/libc++_shared.so; run-as $pkg cp /data/local/tmp/liblog.so files/engine-$v2/liblog.so" | Out-Null
}
$r = Start-Mode boot
Log "recovery boot: $(($r -split "`n" | Select-String 'VERIFY|BOOT:') -join ' | ')"
& $Adb -s $Device shell "run-as $pkg ls -l files/engine; run-as $pkg readlink files/engine; run-as $pkg cat files/engine-current; run-as $pkg ls -Z files/engine-current" | ForEach-Object { Log $_ }
Log "=== run done $tag ==="
