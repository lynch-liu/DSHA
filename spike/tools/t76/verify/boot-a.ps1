$ErrorActionPreference = "Continue"
$node = "C:\Users\ishan\AppData\Local\Programs\DSH NEXT\resources\runtime\x64\primary-runtime\dependencies\node\bin\node.exe"
$stage = "C:\LOCAL\DSHA\repo\android\build\payload-staging"
$verify = "C:\LOCAL\DSHA\repo\spike\tools\t76\verify"
function Invoke-Boot($homeDir, $tag) {
  $env:DSH_HOME = $homeDir
  Remove-Item (Join-Path $homeDir "engine-probe.log") -ErrorAction SilentlyContinue
  $p = Start-Process -FilePath $node -ArgumentList "bin\dsh.mjs","--profile","dsh-mobile","--host","127.0.0.1","--port","0","--no-open" -WorkingDirectory $stage -RedirectStandardOutput (Join-Path $verify "boot-$tag.out") -RedirectStandardError (Join-Path $verify "boot-$tag.err") -PassThru -WindowStyle Hidden
  $found = $null
  for ($i=0; $i -lt 60; $i++) {
    Start-Sleep -Milliseconds 2000
    $log = Join-Path $homeDir "engine-probe.log"
    if (Test-Path $log) {
      $c = Get-Content $log -Raw -ErrorAction SilentlyContinue
      if ($c -match "states=") { $found = $c; break }
    }
    if ($p.HasExited) { break }
  }
  if (-not $p.HasExited) { Stop-Process -Id $p.Id -Force -ErrorAction SilentlyContinue }
  $exit = $p.ExitCode
  if ($found) {
    Copy-Item $log (Join-Path $verify "engine-probe-$tag.log") -Force
    $states = ([regex]::Match($found, "states={[^}]*}")).Value
    "BOOT-$tag OK states=$states exit=$exit"
  } else {
    $err = Get-Content (Join-Path $verify "boot-$tag.err") -Raw -ErrorAction SilentlyContinue
    "BOOT-$tag FAIL exit=$exit errTail=" + ($err -split "`n" | Select-Object -Last 3) -join " | "
  }
}
Invoke-Boot (Join-Path $verify "scratch-A\home") "A"