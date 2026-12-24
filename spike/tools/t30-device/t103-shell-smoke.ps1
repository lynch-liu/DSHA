# T103-SHELL 真机端到端冒烟：install -> 首启装载 -> 引擎 listen -> WebView loadUrl。
# 用法：powershell -File t103-shell-smoke.ps1 [-Apk path] [-Serial d25353bb]
param(
    [string]$Apk = 'C:\LOCAL\DSHA\repo\android\build\shell.apk',
    [string]$Serial = 'd25353bb',
    [int]$WaitSec = 120
)
$ErrorActionPreference = 'Stop'
$adbExe = 'C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe'
$adbArgs = @('-s', $Serial)
function Invoke-Adb { & $adbExe @adbArgs @args }
$pkg = 'com.dsh.shell'
$ev = 'C:\LOCAL\DSHA\repo\spike\evidence\T103-SHELL'
New-Item -ItemType Directory -Force -Path $ev | Out-Null

function Step($name) { Write-Host "`n=== $name ==="; "$(Get-Date -Format o) $name" | Tee-Object -FilePath (Join-Path $ev 'smoke-timeline.txt') -Append }

Step 'uninstall (avoid stale engine tree from previous build)'
Invoke-Adb uninstall $pkg | Out-Null

Step 'install'
Invoke-Adb install -r $Apk
if ($LASTEXITCODE -ne 0) { throw "install failed" }

Step 'clear logcat'
Invoke-Adb logcat -c

Step 'am start'
Invoke-Adb shell am start -n "$pkg/.MainActivity" | Out-Null
if ($LASTEXITCODE -ne 0) { throw "am start failed" }

Step "wait $WaitSec s for engine boot"
Start-Sleep -Seconds $WaitSec

Step 'logcat capture'
Invoke-Adb logcat -d -s DSHSHELL EngineService EngineInstaller ShellActivity AndroidRuntime | Tee-Object -FilePath (Join-Path $ev 'logcat.txt')
Invoke-Adb shell "ps -A | grep $pkg" | Tee-Object -FilePath (Join-Path $ev 'ps.txt')

Step 'run-as files inventory'
Invoke-Adb shell "run-as $pkg ls -l files" | Tee-Object -FilePath (Join-Path $ev 'files-ls.txt')
Invoke-Adb shell "run-as $pkg find files -maxdepth 3 -name 'dsh.mjs' -o -maxdepth 3 -name 'cordis.yml'" | Tee-Object -FilePath (Join-Path $ev 'profile-check.txt')

Step 'apk hash on device'
Invoke-Adb shell "pm path $pkg" | ForEach-Object { $path = ($_ -replace 'package: ',''); Invoke-Adb shell "md5sum $path" } | Tee-Object -FilePath (Join-Path $ev 'apk-hash.txt')
Write-Host "`nDONE -> $ev"
