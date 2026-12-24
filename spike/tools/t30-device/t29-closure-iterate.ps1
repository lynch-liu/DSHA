# t29 closure iterate: push missing packages into the LIVE engine dir, rerun wrapper.
# Usage: t29-closure-iterate.ps1 <package-dir-under-node_modules> e.g. @deepseek-ai/cordis-plugin-group
$ErrorActionPreference = 'Continue'
$adb = 'C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe'
$dev = 'd25353bb'
$pkg = 'com.dsh.shell'
$base = "/data/data/$pkg/files/t30-matrix"
$eng = "/data/data/$pkg/files/engine-f53f57659169b139"
$out = 'C:\LOCAL\DSHA\repo\spike\evidence\S-2\real-device-rerun2'
$Missing = $args[0]
if (-not $Missing) { throw 'usage: t29-closure-iterate.ps1 <missing-package-path-under-node_modules>' }

$src = "C:\LOCAL\DSHA\repo\out\t10\inputs\closure-extra\node_modules\$($Missing -replace '/', '\')"
if (-not (Test-Path $src)) { throw "missing local: $src" }
$MissingFwd = $Missing -replace '\\', '/'
$tar = "$env:TEMP\t29-pkg.tgz"
if (Test-Path $tar) { Remove-Item $tar -Force }
& tar.exe -czf $tar -C (Split-Path $src -Parent) (Split-Path $src -Leaf)
& $adb -s $dev push $tar '/data/local/tmp/pkg.tgz' | Out-Null
$remoteDir = "$eng/node_modules/$(Split-Path $MissingFwd -Parent)"
$remote = "$eng/node_modules/$MissingFwd"
& $adb -s $dev shell "run-as $pkg mkdir -p $remoteDir" | Out-Null
& $adb -s $dev shell "run-as $pkg tar -xzf /data/local/tmp/pkg.tgz -C $remoteDir" | Out-Null
& $adb -s $dev shell "run-as $pkg ls $remote" | Select-Object -First 3 | ForEach-Object { Write-Host "added: $_" }

$inner = "cd $eng; DSH_HOME=/data/data/$pkg/files/dsh-home; DSH_BRIDGE_FD=3; exec 3<>/dev/null; DLOPEN_LIBCPP=$base/libc++_shared.so DLOPEN_LIBNODE=$base/libnode.so timeout 30 $base/dlopen_runner /data/local/tmp/dsh-wrapper.mjs"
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
[System.IO.File]::WriteAllText((Join-Path $out '09-closure-iterate.txt'), $text)
# surface only the missing-package line
$text -split "`n" | Where-Object { $_ -match 'Cannot find package|ERR_MODULE_NOT_FOUND|CAUGHT|RUNCLI RESOLVED|listen' } | ForEach-Object { Write-Host $_ }
