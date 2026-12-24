# t29 debug2: run fixed dsh.mjs WITHOUT file redirect (raw adb capture),
# plus a try/catch wrapper to surface silent failures.
$ErrorActionPreference = 'Continue'
$adb = 'C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe'
$dev = 'd25353bb'
$pkg = 'com.dsh.shell'
$base = "/data/data/$pkg/files/t30-matrix"
$eng = "/data/data/$pkg/files/engine-f53f57659169b139"
$out = 'C:\LOCAL\DSHA\repo\spike\evidence\S-2\real-device-rerun2'
New-Item -ItemType Directory -Force -Path $out | Out-Null

# wrapper: catches anything runCli throws/rejects
$wrapper = @'
#!/usr/bin/env node
process.on('uncaughtException', (e) => { console.error('UNCAUGHT:', e && e.stack || e); process.exit(9); });
process.on('unhandledRejection', (e) => { console.error('UNHANDLED:', e && e.stack || e); process.exit(8); });
try {
  const { runCli } = await import('/data/data/com.dsh.shell/files/engine-f53f57659169b139/node_modules/@deepseek-ai/dsh/lib/bin.js');
  await runCli();
  console.error('RUNCLI RESOLVED');
} catch (e) {
  console.error('CAUGHT:', e && e.stack || e);
  process.exit(7);
}
'@
[System.IO.File]::WriteAllText('C:\LOCAL\DSHA\repo\spike\tools\t30-device\dsh-wrapper.mjs', $wrapper)
& $adb -s $dev push 'C:\LOCAL\DSHA\repo\spike\tools\t30-device\dsh-wrapper.mjs' '/data/local/tmp/dsh-wrapper.mjs' | Out-Null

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
[System.IO.File]::WriteAllText((Join-Path $out '08-dsh-wrapper.txt'), $text)
Write-Host $text
