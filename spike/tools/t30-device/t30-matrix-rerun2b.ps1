# t30 VERIFY rerun2b: correct PROBES path (engine dir through symlink) + clean capture.
$ErrorActionPreference = 'Continue'
$adb = 'C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe'
$dev = 'd25353bb'
$stage = '/data/local/tmp/t30-device'
$out = 'C:\LOCAL\DSHA\repo\spike\evidence\S-2\real-device-rerun2'
$cur = 'f53f57659169b139'
$nm = "/data/data/com.dsh.shell/files/engine-$cur/node_modules"

function Run-Capture([string]$label, [string]$cmd) {
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $adb
    $psi.Arguments = "-s $dev shell $cmd"
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $psi.UseShellExecute = $false
    $p = [System.Diagnostics.Process]::Start($psi)
    $stdout = $p.StandardOutput.ReadToEnd()
    $stderr = $p.StandardError.ReadToEnd()
    $p.WaitForExit()
    $text = ($stdout + ($stderr -split "`r?`n" | Where-Object { $_ -notmatch '^\s*$' }) -join "`n")
    [System.IO.File]::WriteAllText((Join-Path $out $label), $text)
    Write-Host "=== $label ==="
    Write-Host ($text -split "`n" | Select-Object -First 30) -join "`n"
}

Run-Capture '03-native-matrix.txt' "cd $stage; DLOPEN_LIBCPP=$stage/libc++_shared.so DLOPEN_LIBNODE=$stage/libnode.so PROBES=$nm ./dlopen_runner native-matrix.js"
Run-Capture '04-prebuild-err.txt' "cd $stage; DLOPEN_LIBCPP=$stage/libc++_shared.so DLOPEN_LIBNODE=$stage/libnode.so ./dlopen_runner prebuild-probe.js"
