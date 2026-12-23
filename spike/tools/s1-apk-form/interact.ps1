# s1-apk-form interaction: fresh launch, then drive the live WebView WITHOUT
# re-navigating (cdp.mjs re-navigates on every capture, which tears down the
# control stream). Evidence -> S-1/apk-form/10-apkform-interact*.
$ErrorActionPreference = "Stop"
$Device = "emulator-5556"
$Adb    = "C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe"
$Tool   = "C:\LOCAL\DSHA\repo\spike\tools\s1-apk-form"
$Evidence = "C:\LOCAL\DSHA\repo\spike\evidence\S-1\apk-form"
$Out     = "C:\LOCAL\DSHA\repo\out\s1-apk-form"
$Node = "C:\Users\ishan\.dsh\dsh-runtimes\dsh-next-primary-runtime\dependencies\node\bin\node.exe"
$Peeks = Join-Path $Out "peek.mjs"
New-Item -ItemType Directory -Force -Path $Evidence, $Out | Out-Null

Write-Output "=== launch ==="
$ErrorActionPreference = "Continue"
& $Adb -s $Device shell am force-stop com.dsh.s1apk 2>&1 | Out-Null
& $Adb -s $Device shell run-as com.dsh.s1apk rm -f files/engine/engine.log 2>&1 | Out-Null
& $Adb -s $Device shell am start -n com.dsh.s1apk/.MainActivity 2>&1 | Out-Null
$ErrorActionPreference = "Stop"

Write-Output "=== wait for engine ==="
$ready = $false
$deadline = (Get-Date).AddSeconds(240)
$Url = $null
while ((Get-Date) -lt $deadline) {
    Start-Sleep -Seconds 5
    $probe = & $Adb -s $Device shell "run-as com.dsh.s1apk test -f files/engine/engine.log && run-as com.dsh.s1apk cat files/engine/engine.log" 2>$null | Out-String
    if ($probe -match 'engine did not become ready|engine start failed|fatal uncaught exception') { break }
    if ($probe -match "(http://127\.0\.0\.1:8788/\?token=[A-Za-z0-9_-]+)") { $Url = $Matches[1]; $ready = $true; break }
}
Write-Output ("engineReady={0} url={1}" -f $ready, $Url)
if (-not $ready) { throw "engine did not become ready" }

Write-Output "=== attach CDP ==="
$DevToolsSock = (& $Adb -s $Device shell "cat /proc/net/unix | grep -o 'webview_devtools_remote_[0-9]*' | head -1" 2>$null | Out-String).Trim()
if (-not $DevToolsSock) { throw "no webview devtools socket" }
& $Adb -s $Device forward --remove tcp:9222 2>&1 | Out-Null
$null = & $Adb -s $Device forward tcp:9222 "localabstract:$DevToolsSock" 2>&1
$Targets = (& $Node (Join-Path $Tool "cdp.mjs") list http://127.0.0.1:9222 | Out-String)
$Targets | Out-File (Join-Path $Evidence "10-interact-targets.txt") -Encoding utf8
$WsPath = if ($Targets -match '"webSocketDebuggerUrl":\s*"ws://127\.0\.0\.1:9222([^"]+)"') { $Matches[1] } else { throw "no cdp target" }
Write-Output ("wsPath={0}" -f $WsPath)

$Prefix = Join-Path $Evidence "10-apkform-interact"

Write-Output "=== find drawer toggle ==="
$ToggleEval = "(()=>{const btns=[...document.querySelectorAll('button[class*=iconButton]')];const info=btns.map(b=>{const r=b.getBoundingClientRect();return {x:Math.round(r.x+r.width/2),y:Math.round(r.y+r.height/2),label:(b.getAttribute('aria-label')||b.className||'').slice(0,30)}});return info})()"
& $Node $Peeks $WsPath "$Prefix-toggleinfo" --eval=$ToggleEval *> (Join-Path $Evidence "10-toggleinfo-stdout.txt")
Get-Content (Join-Path $Evidence "10-toggleinfo-stdout.txt") | Select-Object -First 2

Write-Output "=== open drawer via hamburger ==="
& $Node $Peeks $WsPath "$Prefix-drawer" `
    --eval="(()=>{const cands=[...document.querySelectorAll('button[class*=iconButton]')].filter(e=>(e.getAttribute('aria-label')||'').match(/sidebar|menu/i)&&e.getBoundingClientRect().x>=0);if(!cands.length)return 'no-toggle';const b=cands[0];b.click();return 'clicked '+(b.getAttribute('aria-label')||b.className).slice(0,40)})()" `
    *> (Join-Path $Evidence "10-drawer-stdout.txt")
Start-Sleep -Seconds 3

Write-Output "=== read drawer + New Session ==="
& $Node $Peeks $WsPath "$Prefix-newbtn" `
    --eval="(()=>{const root=document.getElementById('root');const b=[...document.querySelectorAll('button')].find(e=>/New Session/i.test(e.textContent||''));return {readyState:document.readyState,hasNewSession:!!b,btn:b?{x:Math.round(b.getBoundingClientRect().x+b.getBoundingClientRect().width/2),y:Math.round(b.getBoundingClientRect().y+b.getBoundingClientRect().height/2)}:null,rootText:root?root.innerText.slice(0,400):null}})()" `
    *> (Join-Path $Evidence "10-newbtn-stdout.txt")
Get-Content (Join-Path $Evidence "10-newbtn-stdout.txt") | Select-Object -First 3

Write-Output "=== click New Session ==="
& $Node $Peeks $WsPath "$Prefix-click" `
    --eval="(()=>{const b=[...document.querySelectorAll('button')].find(e=>/New Session/i.test(e.textContent||''));if(!b)return 'no-btn';b.click();return 'clicked New Session'})()" `
    *> (Join-Path $Evidence "10-click-stdout.txt")
Start-Sleep -Seconds 3

Write-Output "=== choose workspace ==="
& $Node $Peeks $WsPath "$Prefix-workspace" `
    --eval="(()=>{const rows=[...document.querySelectorAll('button,div[role=button],a,[role=treeitem]')].filter(e=>/Into the Unknown/i.test(e.textContent||'')&&e.getBoundingClientRect().width>40);if(!rows.length)return 'no-row';rows[0].click();return 'clicked workspace row'})()" `
    *> (Join-Path $Evidence "10-workspace-stdout.txt")
Start-Sleep -Seconds 3

Write-Output "=== native picker check ==="
$TopActivity = (& $Adb -s $Device shell "dumpsys activity activities | grep topResumedActivity" 2>$null | Out-String).Trim()
Write-Output ("topActivity={0}" -f $TopActivity)
if ($TopActivity -match 'photopicker|photo_picker') {
    Write-Output "photo picker open -> press back"
    & $Adb -s $Device shell input keyevent KEYCODE_BACK 2>&1 | Out-Null
    Start-Sleep -Seconds 2
}

Write-Output "=== read session view ==="
& $Node $Peeks $WsPath "$Prefix-session" `
    --eval="(()=>{const root=document.getElementById('root');return {readyState:document.readyState,rootText:root?root.innerText.slice(0,600):null}})()" `
    *> (Join-Path $Evidence "10-session-stdout.txt")
Get-Content (Join-Path $Evidence "10-session-stdout.txt") | Select-Object -First 3

Write-Output "=== events ==="
$events = Get-Content (Join-Path $Evidence "10-apkform-interact-session-cdp-events.jsonl") -ErrorAction SilentlyContinue
if ($events) {
    $objs = $events | ForEach-Object { $_ | ConvertFrom-Json }
    $errs = @($objs | Where-Object { $_.method -eq 'Runtime.consoleAPICalled' -and $_.params.type -eq 'error' })
    $excs = @($objs | Where-Object { $_.method -eq 'Runtime.exceptionThrown' })
    Write-Output ("consoleErrors={0} exceptions={1}" -f $errs.Count, $excs.Count)
    foreach ($e in $errs) { $parts = @(); foreach ($a in $e.params.args) { if ($null -ne $a.value) { $parts += $a.value } elseif ($null -ne $a.description) { $parts += $a.description } }; Write-Output ("consoleError: " + ($parts -join ' ').Substring(0, 200)) }
}

Write-Output "=== screenshot ==="
& $Adb -s $Device shell screencap -p /sdcard/s1apkform.png *> $null
& $Adb -s $Device pull /sdcard/s1apkform.png (Join-Path $Evidence "10-apkform-interact-screencap.png") *> $null
& $Adb -s $Device shell rm /sdcard/s1apkform.png *> $null
Write-Output "done"
