# t63 attempt-3 continuation capture: install swap-final2-signed.apk on emulator-5554,
# launch, capture logcat + bridge-diag + engine.log evidence.
$ErrorActionPreference = 'Continue'
$adb = 'C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe'
$pkg = 'com.dsh.s1apk'
$apk = 'C:\LOCAL\DSHA\.tmp-t63-apks\swap-final2-signed.apk'
$ev = 'C:\LOCAL\DSHA\repo\spike\evidence\T103-BRIDGE-FIX'

& $adb -s emulator-5554 uninstall $pkg 2>&1 | Out-String | Write-Host
$install = & $adb -s emulator-5554 install -r $apk 2>&1 | Out-String
$install | Write-Host
$start = & $adb -s emulator-5554 shell am start -W -n "$pkg/.MainActivity" 2>&1 | Out-String
$start | Write-Host

Start-Sleep -Seconds 30

$log = & $adb -s emulator-5554 logcat -d -t 600 *>&1 | Out-String
$log | Out-File -FilePath (Join-Path $ev 'raw-10-lazy-logcat.txt') -Encoding utf8

$diag = & $adb -s emulator-5554 shell "run-as $pkg cat files/bridge-diag.txt" 2>&1 | Out-String
$diag | Out-File -FilePath (Join-Path $ev 'raw-11-lazy-bridge-diag.txt') -Encoding utf8

$eng = & $adb -s emulator-5554 shell "run-as $pkg tail -c 4000 files/engine.log" 2>&1 | Out-String
$eng | Out-File -FilePath (Join-Path $ev 'raw-12-lazy-engine-log.txt') -Encoding utf8

$alive = & $adb -s emulator-5554 shell "run-as $pkg cat files/java-marker.txt" 2>&1 | Out-String
$alive | Out-File -FilePath (Join-Path $ev 'raw-13-lazy-java-marker.txt') -Encoding utf8

Write-Host '--- diag ---'; $diag
Write-Host '--- engine.log tail ---'; $eng
Write-Host '--- marker ---'; $alive
