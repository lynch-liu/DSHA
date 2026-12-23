# t43 matrix runner: 2x2 bisect on emulator-5554
# A: t103-test.apk (t30) + t30 engine.zip            (baseline, expect PASS)
# B: t103-test.apk (t30) + t30 engine.zip + closure-extra extracted into engine dir
# C: split-x86_64.apk (t43 APK, -SkipClosure payload) (in APK assets)
# D: split-x86_64.apk (t43 APK, t43 payload)          (known crash)
param([string]$Cell = 'C')
$ErrorActionPreference = "Continue"   # adb stderr must not terminate the script
$adb = "C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe"
$dev = "emulator-5554"
$raw = "C:\LOCAL\DSHA\repo\out\t43-bisect\matrix-$Cell.txt"
New-Item -ItemType Directory -Force -Path (Split-Path $raw) | Out-Null
"" | Set-Content -Path $raw -Encoding UTF8

function Log($msg) { Write-Output $msg; Add-Content -Path $raw -Value $msg -Encoding UTF8 }

& $adb -s $dev shell am force-stop com.dsh.s1apk 2>&1 | Out-Null
& $adb -s $dev shell am force-stop com.dsh.t103 2>&1 | Out-Null
& $adb -s $dev uninstall com.dsh.s1apk 2>&1 | Out-Null
& $adb -s $dev uninstall com.dsh.t103 2>&1 | Out-Null

$apk = $null
$pkg = $null
$activity = $null
$preStart = $false

switch ($Cell) {
    'A' {
        $apk = "C:\LOCAL\DSHA\repo\spike\tools\t103-install\build\t103-test.apk"
        Log "CELL A: t103-test.apk + t30 engine.zip via install flow (no closure)"
        & $adb -s $dev install -r $apk 2>&1 | ForEach-Object { Log $_ }
        $pkg = "com.dsh.t103"; $activity = "com.dsh.t103.MainActivity"; $preStart = $true
        $installArgs = "--es mode install --es sha 22ada28d0f500f2b"
    }
    'B' {
        $apk = "C:\LOCAL\DSHA\repo\spike\tools\t103-install\build\t103-test.apk"
        Log "CELL B: t103-test.apk + t30 engine.zip + closure-extra extracted"
        & $adb -s $dev install -r $apk 2>&1 | ForEach-Object { Log $_ }
        & $adb -s $dev push "C:\LOCAL\DSHA\repo\spike\tools\t103-split\build\apk\assets\engine\closure-extra.zip" /data/local/tmp/closure-extra.zip 2>&1 | ForEach-Object { Log $_ }
        $pkg = "com.dsh.t103"; $activity = "com.dsh.t103.MainActivity"; $preStart = $true
        $installArgs = "--es mode install --es sha 22ada28d0f500f2b"
    }
    'C' {
        $apk = "C:\LOCAL\DSHA\repo\out\t43-bisect\split-x86_64-stub.apk"
        Log "CELL C: split-x86_64-stub.apk (t43 APK, empty closure-extra stub) - APK-side variable"
        & $adb -s $dev install -r $apk 2>&1 | ForEach-Object { Log $_ }
        $pkg = "com.dsh.s1apk"; $activity = "com.dsh.s1apk.MainActivity"
    }
    'D' {
        $apk = "C:\LOCAL\DSHA\repo\spike\evidence\T103-split\split-x86_64.apk"
        Log "CELL D: split-x86_64.apk (with closure-extra, current bridge) - known crash"
        & $adb -s $dev install -r $apk 2>&1 | ForEach-Object { Log $_ }
        $pkg = "com.dsh.s1apk"; $activity = "com.dsh.s1apk.MainActivity"
    }
}

if ($preStart) {
    # first start: mode=install extracts engine.zip from APK assets (t30 Start-Mode 口径)
    & $adb -s $dev push "C:\LOCAL\DSHA\repo\spike\tools\t103-split\build\apk\assets\engine\engine.zip" /data/local/tmp/engine.zip 2>&1 | ForEach-Object { Log "push engine.zip: $_" }
    & $adb -s $dev shell "run-as com.dsh.t103 sh -c 'mkdir -p files && cp /data/local/tmp/engine.zip files/engine.zip && ls -l files/engine.zip'" 2>&1 | ForEach-Object { Log "stage engine.zip: $_" }
    & $adb -s $dev logcat -c 2>&1 | Out-Null
    & $adb -s $dev shell am start -W -n "$pkg/.MainActivity" -e mode install -e sha 22ada28d0f500f2b 2>&1 | ForEach-Object { Log "am start #1 (install): $_" }
    # wait for the install flow to finish (unpack of 3260 files exceeds am -W's 10s budget)
    $instDone = $false
    for ($i = 0; $i -lt 30; $i++) {
        Start-Sleep -Seconds 2
        $tail = & $adb -s $dev logcat -d -t 200 2>&1
        if ($tail | Select-String 'finishInstall: DONE' -Quiet) { $instDone = $true; break }
        if ($tail | Select-String 'install: failed|UnsatisfiedLink|FATAL' -Quiet) { break }
    }
    Log "install flow done: $instDone"
    if ($Cell -eq 'B') {
        $shaDir = (& $adb -s $dev shell "run-as com.dsh.t103 ls files" 2>&1) -split "`n" | Where-Object { $_ -match '^engine-[0-9a-f]{16}$' } | Select-Object -First 1
        Log "cell B engine dir: $shaDir"
        if ($shaDir) {
            & $adb -s $dev shell "run-as com.dsh.t103 sh -c 'cp /data/local/tmp/closure-extra.zip files/closure-extra.zip && cd files/$shaDir && unzip -o -q ../closure-extra.zip && echo EXTRACT_OK'" 2>&1 | ForEach-Object { Log $_ }
        }
    }
    & $adb -s $dev shell am force-stop $pkg 2>&1 | Out-Null
    if ($instDone) {
    # stage runtime libs the t103 native preload expects (t30 run.ps1 [2] 口径)
    & $adb -s $dev shell "rm -f /data/local/tmp/libc++_shared.so" 2>&1 | Out-Null
    & $adb -s $dev push "C:\Android\ndk\android-ndk-r30\toolchains\llvm\prebuilt\windows-x86_64\sysroot\usr\lib\x86_64-linux-android\libc++_shared.so" /data/local/tmp/libc++_shared.so 2>&1 | ForEach-Object { Log "push libc++_shared: $_" }
    & $adb -s $dev shell "run-as com.dsh.t103 sh -c 'cp /data/local/tmp/libc++_shared.so files/engine/libc++_shared.so && ls -l files/engine/libc++_shared.so'" 2>&1 | ForEach-Object { Log "stage libc++_shared: $_" }
    & $adb -s $dev push "C:\LOCAL\DSHA\repo\engine\prebuilts\x86_64\libnode.so" /data/local/tmp/libnode.so 2>&1 | ForEach-Object { Log "push libnode: $_" }
    & $adb -s $dev shell "cp /system/lib64/liblog.so /data/local/tmp/liblog.so" 2>&1 | Out-Null
    & $adb -s $dev shell "run-as com.dsh.t103 sh -c 'cp /data/local/tmp/libnode.so files/engine/libnode.so && cp /data/local/tmp/liblog.so files/engine/liblog.so && ls -l files/engine/libnode.so files/engine/liblog.so'" 2>&1 | ForEach-Object { Log "stage libnode+liblog: $_" }
    }
}

& $adb -s $dev shell am start -n "$pkg/$activity" 2>&1 | ForEach-Object { Log "am start: $_" }

# poll pid + maps during engine load (crash ~0.7s after engine start)
$deadline = [datetime]::UtcNow.AddSeconds(8)
while ([datetime]::UtcNow -lt $deadline) {
    $pidOut = & $adb -s $dev shell pidof $pkg 2>&1
    if ($pidOut) {
        $appPid = ($pidOut -split '\s+' | Select-Object -First 1)
        if ($appPid -match '^\d+$') {
            $maps = & $adb -s $dev shell "cat /proc/$appPid/maps" 2>&1
            $hit = $maps | Select-String 'libnode|libc\+\+_shared|engine-bridge|libt103inst' | Select-Object -First 12
            if ($hit) {
                Log "--- pid=$appPid maps($($hit.Count) lib hits) ---"
                $hit | ForEach-Object { Log $_.Line }
            }
        }
    }
    Start-Sleep -Milliseconds 120
}

Start-Sleep -Seconds 2
$lc = & $adb -s $dev logcat -d 2>&1
$keep = $lc | Select-String 'FORTIFY|T103|s1apk|BRIDGE|dsh|nativeloader|ActivityManager.*dsh|liblogshim|VERIFY|BOOT|uncaught|Error:'
Log "--- logcat filtered ($($keep.Count) lines) ---"
$keep | ForEach-Object { Log $_.Line }
$died = $lc | Select-String 'has died'
Log "--- process death ---"
$died | ForEach-Object { Log $_.Line }
Log "--- end CELL $Cell ---"
