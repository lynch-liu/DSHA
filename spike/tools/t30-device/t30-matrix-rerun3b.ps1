# t30 VERIFY rerun3b: clean re-capture of steps 01/02 (app-uid runner dir).
$ErrorActionPreference = 'Continue'
$adb = 'C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe'
$dev = 'd25353bb'
$out = 'C:\LOCAL\DSHA\repo\spike\evidence\S-2\real-device-rerun2'
$pkg = 'com.dsh.shell'
$base = "/data/data/$pkg/files/t30-matrix"
& $adb -s $dev shell "run-as $pkg cp /data/local/tmp/t30-device/hello.js $base/hello.js" | Out-Null
& $adb -s $dev shell "run-as $pkg cp /data/local/tmp/t30-device/sqlite-check.js $base/sqlite-check.js" | Out-Null

function Run-Capture([string]$label, [string]$inner) {
    $cmd = "run-as $pkg sh -c '$inner'"
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $adb
    $psi.Arguments = "-s $dev shell `"$cmd`""
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $psi.UseShellExecute = $false
    $p = [System.Diagnostics.Process]::Start($psi)
    $so = $p.StandardOutput.ReadToEnd()
    $se = $p.StandardError.ReadToEnd()
    $p.WaitForExit()
    $text = ($so + ($se -split "`r?`n" | Where-Object { $_ -notmatch '^\s*$' })) -join "`n"
    [System.IO.File]::WriteAllText((Join-Path $out $label), $text)
    Write-Host "=== $label ==="
    Write-Host ($text -split "`n" | Select-Object -First 12) -join "`n"
}

Run-Capture '01-dlopen-node-start.txt' "cd $base; DLOPEN_LIBCPP=$base/libc++_shared.so DLOPEN_LIBNODE=$base/libnode.so ./dlopen_runner hello.js"
Run-Capture '02-sqlite.txt' "cd $base; DLOPEN_LIBCPP=$base/libc++_shared.so DLOPEN_LIBNODE=$base/libnode.so ./dlopen_runner sqlite-check.js"
Write-Host 'DONE rerun3b'
