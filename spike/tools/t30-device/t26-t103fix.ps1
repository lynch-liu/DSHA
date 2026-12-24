# t26 fix-up: t103 install->boot re-run with corrected logcat grep (the
# -E " I T103| E T103" quoting broke through adb shell; single-pattern grep works).
$ErrorActionPreference = 'Continue'
$adb = 'C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe'
$dev = 'd25353bb'
$out = 'C:\LOCAL\DSHA\repo\spike\evidence\S-2\real-device'
$pkg = 'com.dsh.t103'
$t103 = @()
function Dev([string]$c) { & $adb -s $dev shell $c 2>&1 }

# state from the failed attempt: engine.zip already in files/, install may have run.
# check current state first
$t103 += '--- state check ---'
$t103 += (Dev "run-as $pkg ls -la files/ | head -20" | Out-String).Trim()
$t103 += (Dev "run-as $pkg cat files/engine-current 2>&1" | Out-String).Trim()

& $adb -s $dev logcat -c | Out-Null
& $adb -s $dev shell "am force-stop $pkg" | Out-Null
& $adb -s $dev shell am start -W -n "$pkg/.MainActivity" -e mode install | ForEach-Object { $t103 += $_ }
Start-Sleep -Seconds 90
$v1 = (Dev 'logcat -d | grep T103' | Out-String).Trim()
$t103 += $v1
$v1sha = ([regex]::Match($v1, 'sha16=([0-9a-f]{16})')).Groups[1].Value
$t103 += "v1 sha16 = $v1sha"
if ($v1sha) {
    Dev "run-as $pkg mkdir -p files/engine-$v1sha" | Out-Null
    Dev "run-as $pkg cp /data/local/tmp/libnode.so files/engine-$v1sha/libnode.so" | Out-Null
    Dev "run-as $pkg cp /data/local/tmp/libc++_shared.so files/engine-$v1sha/libc++_shared.so; run-as $pkg cp /data/local/tmp/liblog.so files/engine-$v1sha/liblog.so" | Out-Null
    & $adb -s $dev logcat -c | Out-Null
    & $adb -s $dev shell "am force-stop $pkg" | Out-Null
    & $adb -s $dev shell am start -W -n "$pkg/.MainActivity" -e mode boot | ForEach-Object { $t103 += $_ }
    Start-Sleep -Seconds 30
    $t103 += (Dev 'logcat -d | grep T103' | Out-String).Trim()
}
$t103 | Set-Content -LiteralPath (Join-Path $out '06-t103-install-boot.txt') -Encoding UTF8
Get-Content (Join-Path $out '06-t103-install-boot.txt') | Select-String 'VERIFY|BOOT:|sha16|Status|v1 sha' | Select-Object -First 15
