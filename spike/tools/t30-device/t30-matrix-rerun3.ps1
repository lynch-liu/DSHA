# t30 VERIFY rerun3: stage runner into app-private dir (app uid can exec own files),
# then run the whole matrix as com.dsh.shell against the LIVE engine node_modules.
$ErrorActionPreference = 'Continue'
$adb = 'C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe'
$dev = 'd25353bb'
$stage = '/data/local/tmp/t30-device'
$out = 'C:\LOCAL\DSHA\repo\spike\evidence\S-2\real-device-rerun2'
$cur = 'f53f57659169b139'
$pkg = 'com.dsh.shell'
$adir = "files/t30-matrix"
$nm = "/data/data/$pkg/files/engine-$cur/node_modules"
New-Item -ItemType Directory -Force -Path $out | Out-Null

function Dev([string]$c) { & $adb -s $dev shell $c 2>&1 }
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
    Write-Host ($text -split "`n" | Select-Object -First 24) -join "`n"
}

Write-Host '--- stage runner into app-private dir ---'
Dev "run-as $pkg mkdir -p /data/data/$pkg/$adir" | Out-Null
foreach ($f in @('dlopen_runner','libnode.so','libc++_shared.so','native-matrix.js','prebuild-probe.js','addon-smoke.js')) {
    Dev "run-as $pkg cp $stage/$f /data/data/$pkg/$adir/$f" | Out-Null
}
Dev "run-as $pkg cp $stage/probes/hello-addon.node /data/data/$pkg/$adir/hello-addon.node" | Out-Null
Dev "run-as $pkg cp -r $stage/probes /data/data/$pkg/$adir/probes" | Out-Null
Dev "run-as $pkg cp $stage/liblogshim.so /data/data/$pkg/$adir/liblogshim.so" | Out-Null
Dev "run-as $pkg ls -l /data/data/$pkg/$adir" | ForEach-Object { Write-Host "stage: $_" }

$base = "/data/data/$pkg/$adir"
Run-Capture '03-native-matrix.txt' "cd $base; DLOPEN_LIBCPP=$base/libc++_shared.so DLOPEN_LIBNODE=$base/libnode.so PROBES=$nm ./dlopen_runner native-matrix.js"
Run-Capture '04-prebuild-err.txt' "cd $base; DLOPEN_LIBCPP=$base/libc++_shared.so DLOPEN_LIBNODE=$base/libnode.so ./dlopen_runner prebuild-probe.js"
Run-Capture '05-addon-napi.txt' "cd $base; DLOPEN_LIBCPP=$base/libc++_shared.so DLOPEN_LIBNODE=$base/libnode.so DLOPEN_PRELOAD=$base/liblogshim.so ./dlopen_runner addon-smoke.js"
Write-Host 'DONE rerun3'
