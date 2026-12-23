$adb = 'C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe'
$out = 'C:\LOCAL\DSHA\repo\spike\evidence\T103-BRIDGE-FIX\logcat-t63.txt'
& $adb -s emulator-5554 logcat -c 2>&1 | Out-Null
& $adb -s emulator-5554 shell am force-stop com.dsh.s1apk 2>&1 | Out-Null
$j = Start-Job -ScriptBlock {
    param($adb, $out)
    & $adb -s emulator-5554 logcat -v threadtime *>&1 | Out-File -FilePath $out -Encoding utf8
} -ArgumentList $adb, $out
Start-Sleep -Seconds 2
& $adb -s emulator-5554 shell am start -n com.dsh.s1apk/.MainActivity 2>&1 | Out-String
Start-Sleep -Seconds 25
Stop-Job $j -ErrorAction SilentlyContinue
Remove-Job $j -Force -ErrorAction SilentlyContinue
Select-String -Path $out -Pattern 'S1BRIDGE|ensureLibnode|engine thread|FORTIFY|FATAL' | ForEach-Object { $_.Line }
