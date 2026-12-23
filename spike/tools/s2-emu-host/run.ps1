# Run the S-2-EMU host end-to-end against emulator-5554 (t15).
#
# Sequence: install APK -> start serve.py -> am start -> collect native
# probes from logcat -> read node result file -> CDP-capture the WebView
# (page + hashed asset + JS bridge fetch of /api/engine-pong) -> manifest.
#
# All evidence lands in repo/spike/evidence/S-2-EMU/ (append-only).
# Device discipline: emulator-5554 only, every adb call carries -s,
# nothing is killed, /data/local/tmp is never cleared.
#
# Usage:
#   powershell -NoProfile -ExecutionPolicy Bypass -File run.ps1 [-Serial emulator-5554]
param([string]$Serial = 'emulator-5554')
$ErrorActionPreference = 'Continue'
$adb = 'C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$node = 'C:\Users\ishan\AppData\Local\Programs\DSH NEXT\resources\runtime\x64\primary-runtime\dependencies\node\bin\node.exe'
$evidence = Join-Path $here '..\..\evidence\S-2-EMU'
New-Item -ItemType Directory -Force -Path $evidence | Out-Null
$apk = Join-Path $here 'build\s2emu-test.apk'
if (-not (Test-Path -LiteralPath $apk)) { throw "run build.ps1 first: $apk" }

function Log($msg) { Write-Host $msg }

Log '[1/7] install APK'
$install = & $adb -s $Serial install -r $apk 2>&1
$install | ForEach-Object { $_ } | Set-Content -Encoding UTF8 (Join-Path $evidence '01-apk-install.txt')
Log ($install -join ' | ')

Log '[2/7] serve.py on 127.0.0.1:8787'
$serve = Start-Job -ScriptBlock {
    Set-Location -LiteralPath $using:here
    C:\Users\ishan\AppData\Local\Programs\Python\Python312\python.exe (Join-Path $using:here 'serve.py') --root (Join-Path $using:here 'assets') --port 8787 --bind 127.0.0.1
}
Start-Sleep -Seconds 2
try { (Invoke-WebRequest -UseBasicParsing 'http://127.0.0.1:8787/api/engine-pong' -TimeoutSec 5).Content } catch { Log "serve check failed: $_" }

Log '[3/7] am start'
& $adb -s $Serial logcat -c 2>&1 | Out-Null
$start = & $adb -s $Serial shell am start -n com.dsh.s2emu/.MainActivity 2>&1
Log ($start -join ' | ')
Start-Sleep -Seconds 25

Log '[4/7] native probes from logcat'
(& $adb -s $Serial logcat -d -v threadtime -s 'S2EMU:*') | Set-Content -Encoding UTF8 (Join-Path $evidence '02-loadlibrary-logcat.txt')
# NODE_RESULT is logged by the app itself (run-as is unavailable: the debug
# APK is not debuggable in this build); 02-loadlibrary-logcat.txt carries it.
$probes = Get-Content (Join-Path $evidence '02-loadlibrary-logcat.txt') | Where-Object { $_ -match 'PROBES_JSON=|LOADLIBRARY_|NODE_RESULT=' }
$probes | Set-Content -Encoding UTF8 (Join-Path $evidence '03-dlopen-probes.txt')
Log (($probes -join "`n").Substring(0, [Math]::Min(1200, ($probes -join "`n").Length)))

Log '[5/7] tombstone check (only if node::Start crashed)'
& $adb -s $Serial shell 'ls -t /data/tombstones 2>/dev/null | head -3' | Set-Content -Encoding UTF8 (Join-Path $evidence '05-tombstones.txt')

Log '[6/7] WebView CDP capture'
$pidv = ((& $adb -s $Serial shell pidof com.dsh.s2emu) -join '').Trim()
Log "pid=$pidv"
& $adb -s $Serial forward "tcp:9222" "localabstract:webview_devtools_remote_$pidv" 2>&1 | Out-Null
$raw = (& curl.exe -s "http://127.0.0.1:9222/json/list") -join "`n"
$raw | Set-Content -Encoding UTF8 (Join-Path $evidence '05b-target.json')
$list = $raw | ConvertFrom-Json
if ($list.Count -gt 0) {
    $ws = ([uri]$list[0].webSocketDebuggerUrl).AbsolutePath
    $prefix = Join-Path $evidence '05-webview'
    & $node (Join-Path $here '..\s1-webview-host\cdp.mjs') capture "http://127.0.0.1:9222" $ws $prefix 'http://10.0.2.2:8787/index.html' 12000 2>&1 | ForEach-Object { Log $_ }
} else { Log 'no CDP target; WebView debugging socket not found' }
(& $adb -s $Serial logcat -d -v threadtime -s 'S2EMU:*' 'chromium:*' 'cr_WebView:*') | Set-Content -Encoding UTF8 (Join-Path $evidence '05c-webview-logcat.txt')

Log '[7/7] manifest'
$lines = @()
$lines += "apk: " + (Get-Item -LiteralPath $apk).Length + " bytes  sha256=" + (Get-FileHash -Algorithm SHA256 -LiteralPath $apk).Hash
$lines += "libc++_shared: " + (Get-Item -LiteralPath (Join-Path $here 'build\apk\lib\arm64-v8a\libc++_shared.so')).Length + " bytes  sha256=" + (Get-FileHash -Algorithm SHA256 -LiteralPath (Join-Path $here 'build\apk\lib\arm64-v8a\libc++_shared.so')).Hash
$lines += "libnode: " + (Get-Item -LiteralPath (Join-Path $here '..\..\..\engine\prebuilts\arm64-v8a\libnode.so')).Length + " bytes  sha256=" + (Get-FileHash -Algorithm SHA256 -LiteralPath (Join-Path $here '..\..\..\engine\prebuilts\arm64-v8a\libnode.so')).Hash
$lines += "linked addon (t9): " + (Get-Item -LiteralPath (Join-Path $here '..\..\evidence\T001-L\hello-addon-arm64.so')).Length + " bytes  sha256=" + (Get-FileHash -Algorithm SHA256 -LiteralPath (Join-Path $here '..\..\evidence\T001-L\hello-addon-arm64.so')).Hash
$lines += "std addon: " + (Get-Item -LiteralPath (Join-Path $here 'build\apk\assets\addons\hello-addon-std.node')).Length + " bytes  sha256=" + (Get-FileHash -Algorithm SHA256 -LiteralPath (Join-Path $here 'build\apk\assets\addons\hello-addon-std.node')).Hash
$pageHash = (Get-ChildItem (Join-Path $here 'build\apk\assets') -Filter *.js | Select-Object -First 1)
$lines += "page asset: assets/" + $pageHash.Name
$lines | Set-Content -Encoding UTF8 (Join-Path $evidence '06-manifest.txt')
$lines | ForEach-Object { Log $_ }

Stop-Job $serve -ErrorAction SilentlyContinue
Remove-Job $serve -Force -ErrorAction SilentlyContinue
Log 'done'
