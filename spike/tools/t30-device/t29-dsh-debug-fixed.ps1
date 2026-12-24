# t29 fix verify: push fixed bin/dsh.mjs into the LIVE engine dir and rerun the debug start.
$ErrorActionPreference = 'Continue'
$adb = 'C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe'
$dev = 'd25353bb'
$pkg = 'com.dsh.shell'
$base = "/data/data/$pkg/files/t30-matrix"
$eng = "/data/data/$pkg/files/engine-f53f57659169b139"
$out = 'C:\LOCAL\DSHA\repo\spike\evidence\S-2\real-device-rerun2'
New-Item -ItemType Directory -Force -Path $out | Out-Null

& $adb -s $dev push 'C:\LOCAL\DSHA\repo\out\t27\inputs\engine-tree\bin\dsh.mjs' '/data/local/tmp/dsh.mjs.fixed' | Out-Null
& $adb -s $dev shell "run-as $pkg cp /data/local/tmp/dsh.mjs.fixed $eng/bin/dsh.mjs" | Out-Null
& $adb -s $dev shell "run-as $pkg head -3 $eng/bin/dsh.mjs" | ForEach-Object { Write-Host "pushed: $_" }

$inner = "cd $eng; DSH_HOME=/data/data/$pkg/files/dsh-home; DSH_BRIDGE_FD=3; exec 3<>/dev/null; DLOPEN_LIBCPP=$base/libc++_shared.so DLOPEN_LIBNODE=$base/libnode.so timeout 30 $base/dlopen_runner $eng/bin/dsh.mjs --expose-internals --profile DSHA --host 127.0.0.1 --port 0 --no-open > /data/data/$pkg/files/t30-matrix/dsh-debug.log 2>&1; echo EXIT=`$?; wc -c < /data/data/$pkg/files/t30-matrix/dsh-debug.log; tail -c 3000 /data/data/$pkg/files/t30-matrix/dsh-debug.log"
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
[System.IO.File]::WriteAllText((Join-Path $out '07-dsh-debug-fixed.txt'), $text)
Write-Host $text
