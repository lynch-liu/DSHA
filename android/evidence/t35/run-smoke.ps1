# t35 device smoke: rebuild payload (android-shell row + preset table),
# install on emulator-5556, boot engine, verify permission-presets activation.
param([string]$Device = "d25353bb")
$ErrorActionPreference = "Stop"
$Adb    = "C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe"
$Build  = "C:\LOCAL\DSHA\repo\android\build.ps1"
$Evidence = "C:\LOCAL\DSHA\repo\android\evidence\t35"
$Out = "C:\LOCAL\DSHA\repo\out\t35-smoke"
New-Item -ItemType Directory -Force -Path $Evidence, $Out | Out-Null

Write-Output "=== build ==="
$ErrorActionPreference = "Continue"
& powershell -NoProfile -ExecutionPolicy Bypass -File $Build -CompletePayload *> (Join-Path $Out "build.log")
$ErrorActionPreference = "Stop"
if ($LASTEXITCODE -ne 0) { Get-Content (Join-Path $Out "build.log") -Tail 40; throw "build failed" }

Write-Output "=== verify payload contents ==="
$stage = "C:\LOCAL\DSHA\repo\android\build\payload-staging"
$hasShell = Test-Path (Join-Path $stage 'node_modules\@dsh-android\android-shell\index.js')
$preset = Select-String -Path (Join-Path $stage 'files\dsh-home\profiles\dsh-mobile\cordis.patch.yml') -Pattern 'android-app-sandbox' -Quiet
Write-Output ("androidShellInPayload={0} presetInPatch={1}" -f $hasShell, $preset)

Write-Output "=== install ==="
$ApkOut = Get-ChildItem 'C:\LOCAL\DSHA\repo\android\build' -Recurse -Filter '*.apk' -ErrorAction SilentlyContinue | Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (-not $ApkOut) { throw 'no apk produced' }
Write-Output ("apk={0}" -f $ApkOut.FullName)
$null = & $Adb -s $Device install -r $ApkOut.FullName 2>&1
Write-Output ("install rc={0}" -f $LASTEXITCODE)

Write-Output "=== launch ==="
$ErrorActionPreference = "Continue"
& $Adb -s $Device shell am force-stop com.dsh.s1apk 2>&1 | Out-Null
& $Adb -s $Device shell run-as com.dsh.s1apk rm -f files/engine/engine.log 2>&1 | Out-Null
$null = & $Adb -s $Device shell am start -n com.dsh.s1apk/.MainActivity 2>&1
$ErrorActionPreference = "Stop"

Write-Output "=== poll engine.log (240s) ==="
$ready = $false
$deadline = (Get-Date).AddSeconds(240)
while ((Get-Date) -lt $deadline) {
    Start-Sleep -Seconds 5
    $probe = & $Adb -s $Device shell "run-as com.dsh.s1apk test -f files/engine/engine.log && run-as com.dsh.s1apk cat files/engine/engine.log" 2>$null | Out-String
    if ($probe -match 'engine did not become ready|engine start failed|fatal uncaught exception') { break }
    if ($probe -match 'dsh web: http://127\.0\.0\.1:8788') { $ready = $true; break }
}
Write-Output ("engineReady={0}" -f $ready)

$EngineLog = (& $Adb -s $Device shell run-as com.dsh.s1apk cat files/engine/engine.log 2>&1 | Out-String)
$EngineLog | Out-File (Join-Path $Evidence "engine.log.txt") -Encoding utf8

Write-Output "=== activation markers ==="
if ($EngineLog -match 'pending \(waiting for service: shell\)') { Write-Output "STILL_PENDING=shell" } else { Write-Output "STILL_PENDING=shell: no" }
if ($EngineLog -match 'android-shell') { Write-Output "ANDROID_SHELL_ROW=yes" } else { Write-Output "ANDROID_SHELL_ROW=no" }
if ($EngineLog -match 'android-app-sandbox') { Write-Output "PRESET_TABLE=yes" } else { Write-Output "PRESET_TABLE=no" }
if ($EngineLog -match 'permission: the mounted bash executor does not confine') { Write-Output "ACTIVATION_THROW=yes" } else { Write-Output "ACTIVATION_THROW=no" }
$permLines = @($EngineLog -split "`n" | Where-Object { $_ -match 'permission|preset' })
$permLines | Select-Object -First 12 | ForEach-Object { Write-Output "PERM: $_" }
Write-Output "SMOKE_DONE"
