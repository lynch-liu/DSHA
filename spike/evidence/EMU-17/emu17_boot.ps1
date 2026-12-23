#Requires -Version 5.1
<#
  EMU-17: cold-boot verification of the Android 17 (API 37.2) x86_64 emulator.

  Isolation rules baked into this script (the API 35 AVD dsh_x86_64 / emulator-5554
  belongs to other teammates and MUST NOT be disturbed):
    * AVD home is pinned to -AvdHome (C:\LOCAL\DSHA\tools\avd17), never ~/.android/avd.
    * Only the new serial (default emulator-5556) is ever addressed with adb -s.
    * This script NEVER calls `adb kill-server` / `adb kill-server` or `emu kill` for
      any serial other than -Serial.

  WHAT IT DOES (raw logs are written next to this script)
    1. emulator -accel-check                          -> accel-check.txt
    2. cold boot: emulator -avd dsh_api37 -port 5556  -> emulator-boot.log / .err.log
       (headless, -gpu auto, -no-snapshot -wipe-data: fresh data, no snapshot load/save)
    3. poll adb state + sys.boot_completed, timed     -> boot-timing.txt
    4. device facts: adb devices -l, getprop, native-bridge props, getenforce,
       dumpsys webviewupdate, wm size/density, runtime GPU hints, screenshot
                                                      -> device-info.txt + raw files + screen.png

  USAGE
    powershell -NoProfile -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\evidence\EMU-17\emu17_boot.ps1" -BootTimeoutSec 600
    & "...\emu17_boot.ps1" -SkipStart         # only re-collect info from the running emulator
    & "...\emu17_boot.ps1" -Shutdown          # stop ONLY the emulator started here (emulator-5556)
#>
[CmdletBinding()]
param(
    [string]$SdkRoot       = 'C:\LOCAL\DSHA\tools\asdk',
    [string]$AvdHome       = 'C:\LOCAL\DSHA\tools\avd17',
    [string]$AvdName       = 'dsh_api37',
    [ValidateSet('auto','host','swiftshader_indirect','guest','off')]
    [string]$Gpu           = 'auto',
    [int]$BootTimeoutSec   = 600,
    [int]$PollSec          = 5,
    [string]$Serial        = 'emulator-5556',
    [int]$Port             = 5556,
    [switch]$SkipStart,
    [switch]$Shutdown
)

$ErrorActionPreference = 'Continue'
$ProgressPreference    = 'SilentlyContinue'

# Windows PowerShell 5.1 builds the child environment for Start-Process in a
# case-insensitive dictionary; DSH injects both NO_PROXY and no_proxy. Drop only
# the lowercase duplicates from this process (uppercase values are kept). Never
# touches persistent / user environment variables.
$envVars  = [Environment]::GetEnvironmentVariables('Process')
$envNames = @($envVars.Keys)
foreach ($n in $envNames) {
    if (($n -cne $n.ToUpperInvariant()) -and ($envNames -ccontains $n.ToUpperInvariant())) {
        [Environment]::SetEnvironmentVariable($n, $null, 'Process')
    }
}

$OutDir  = Split-Path -Parent $MyInvocation.MyCommand.Path
$started = Get-Date

# Process-local only (never persisted).
$env:ANDROID_SDK_ROOT = $SdkRoot
$env:ANDROID_HOME     = $SdkRoot
$env:ANDROID_AVD_HOME = $AvdHome
$env:JAVA_HOME        = 'C:\LOCAL\DSHA\tools\jdk21'

function Log([string]$m) { Write-Host ("[{0:HH:mm:ss}] {1}" -f (Get-Date), $m) }

$emu = Join-Path $SdkRoot 'emulator\emulator.exe'
$adb = Join-Path $SdkRoot 'platform-tools\adb.exe'
if (-not (Test-Path $emu)) { Log "FATAL: emulator.exe not found at $emu"; exit 2 }
if (-not (Test-Path $adb)) { Log "FATAL: adb.exe not found at $adb"; exit 2 }

Log "emulator : $emu"
Log "adb      : $adb"
Log "avd      : $AvdName @ $AvdHome   serial: $Serial   port: $Port   gpu: $Gpu   timeout: ${BootTimeoutSec}s"
Log "out dir  : $OutDir"

$avdDir  = Join-Path $AvdHome "$AvdName.avd"
$avdIni  = Join-Path $AvdHome "$AvdName.ini"
if (-not (Test-Path (Join-Path $avdDir 'config.ini'))) {
    Log "FATAL: AVD '$AvdName' not found under $AvdHome (missing $avdDir\config.ini). Create it first with avdmanager."
    exit 3
}
Log "AVD config: $avdDir\config.ini"

if ($Shutdown) {
    Log "step: shutting down ONLY $Serial"
    & $adb -s $Serial emu kill 2>&1 | ForEach-Object { Write-Host "  $_" }
    exit 0
}

# --- 1. accel-check -----------------------------------------------------------
$accelFile = Join-Path $OutDir 'accel-check.txt'
Log 'step 1/4: emulator -accel-check'
& $emu -accel-check 2>&1 | Tee-Object -FilePath $accelFile | ForEach-Object { Write-Host "  $_" }
$accelExit = $LASTEXITCODE
Log "accel-check exit=$accelExit"

# --- 2. cold boot -------------------------------------------------------------
$bootLog = Join-Path $OutDir 'emulator-boot.log'
$errLog  = Join-Path $OutDir 'emulator-boot.err.log'
$proc    = $null
if (-not $SkipStart) {
    Log 'step 2/4: starting emulator (headless, cold, -no-snapshot -wipe-data, -gpu auto)'
    $emuArgs = @('-avd', $AvdName, '-no-window', '-no-audio', '-no-boot-anim',
                 '-no-snapshot', '-wipe-data', '-gpu', $Gpu, '-verbose', '-port', "$Port")
    Log ("  cmd: `"$emu`" " + ($emuArgs -join ' '))
    $started = Get-Date
    $proc = Start-Process -FilePath $emu -ArgumentList $emuArgs `
                          -WorkingDirectory (Split-Path -Parent $emu) `
                          -RedirectStandardOutput $bootLog `
                          -RedirectStandardError  $errLog `
                          -PassThru -WindowStyle Hidden
    Log "  started=$($started.ToString('yyyy-MM-dd HH:mm:ss.fff')) pid=$($proc.Id)   stdout -> $bootLog"
    Start-Sleep -Seconds 8
    if ($proc.HasExited) { Log "FATAL: emulator exited immediately (code $($proc.ExitCode)). See $bootLog / $errLog"; exit 4 }
} else {
    Log 'step 2/4: skipped (-SkipStart), collecting from an already running emulator'
}

# --- 3. poll device state + boot_completed ------------------------------------
$timing = Join-Path $OutDir 'boot-timing.txt'
"emu17_boot.ps1 started: $($started.ToString('yyyy-MM-dd HH:mm:ss.fff'))" | Set-Content -Path $timing -Encoding ASCII
"avd=$AvdName avdhome=$AvdHome gpu=$Gpu serial=$Serial port=$Port emulator=$emu" | Add-Content -Path $timing -Encoding ASCII
if ($proc) { "emulator pid=$($proc.Id) launched at $($started.ToString('yyyy-MM-dd HH:mm:ss.fff'))" | Add-Content -Path $timing -Encoding ASCII }
"poll every ${PollSec}s; elapsed measured from emulator launch (started timestamp above)" | Add-Content -Path $timing -Encoding ASCII

$booted      = $false
$deviceAt    = $null
$deadline    = $started.AddSeconds($BootTimeoutSec)
while ((Get-Date) -lt $deadline) {
    # Route through cmd.exe so adb's stderr ("not found" / "offline" while the guest is
    # still coming up) comes back as plain text instead of a PowerShell NativeCommandError.
    $state = (& cmd.exe /c "`"$adb`" -s $Serial get-state 2>&1" | Out-String).Trim()
    if ($state -match 'error:') { $state = ($state -split "`r?`n")[0].Trim() }
    $v = ''
    if ($state -eq 'device') {
        if (-not $deviceAt) { $deviceAt = Get-Date; "adb -s $Serial get-state first returned 'device' at $($deviceAt.ToString('HH:mm:ss.fff')) (+$([math]::Round(($deviceAt - $started).TotalSeconds,1))s)" | Add-Content -Path $timing -Encoding ASCII }
        $v = (& $adb -s $Serial shell getprop sys.boot_completed 2>&1 | Out-String).Trim()
    }
    $line = ("{0:HH:mm:ss.fff}  +{1,5:n1}s  state='{2}'  sys.boot_completed='{3}'" -f (Get-Date), ((Get-Date) - $started).TotalSeconds, $state, $v)
    $line | Add-Content -Path $timing -Encoding ASCII
    Log "  $line"
    if ($v -match '^1') { $booted = $true; break }
    if (-not $SkipStart -and $proc -and $proc.HasExited) {
        "emulator process exited at $(Get-Date) code=$($proc.ExitCode)" | Add-Content -Path $timing -Encoding ASCII
        Log "FATAL: emulator process died (code $($proc.ExitCode)). See $bootLog / $errLog"; break
    }
    Start-Sleep -Seconds $PollSec
}
$bootedAt = Get-Date
$bootSec  = [math]::Round(($bootedAt - $started).TotalSeconds, 1)
"RESULT sys.boot_completed reached: $booted   elapsed=${bootSec}s (first observed at $($bootedAt.ToString('HH:mm:ss.fff')))" | Add-Content -Path $timing -Encoding ASCII
Log "step 3/4 done: booted=$booted elapsed=${bootSec}s  (log: $timing)"

function Save([string]$name, [string]$text) {
    $p = Join-Path $OutDir $name
    [System.IO.File]::WriteAllText($p, $text, (New-Object System.Text.ASCIIEncoding))
    return $p
}

# --- 4. device facts ----------------------------------------------------------
$info = Join-Path $OutDir 'device-info.txt'
"" | Set-Content -Path $info -Encoding ASCII

'===== adb devices -l =====' | Add-Content $info -Encoding ASCII
$devices = (& $adb devices -l 2>&1 | Out-String)
$devices | Add-Content $info -Encoding ASCII
Save 'adb-devices.txt' $devices

if ($booted) {
    # Let the launcher draw its first frame before the screenshot.
    Start-Sleep -Seconds 5

    $props = 'ro.build.version.release','ro.build.version.sdk','ro.build.version.release_or_codename','ro.build.version.codename',
             'ro.build.version.incremental','ro.build.version.security_patch','ro.build.id','ro.build.display.id','ro.build.fingerprint',
             'ro.build.type','ro.build.tags','ro.product.name','ro.product.device','ro.product.model','ro.product.board',
             'ro.product.cpu.abi','ro.product.cpu.abilist','ro.product.cpu.abilist32','ro.product.cpu.abilist64','ro.zygote',
             'ro.product.first_api_level','ro.vndk.version','ro.hardware','ro.board.platform','ro.kernel.qemu','ro.kernel.qemu.gles',
             'ro.debuggable','ro.secure','ro.adb.secure','sys.boot_completed','dev.bootcomplete','init.svc.zygote','init.svc.surfaceflinger','init.svc.bootanim',
             'dalvik.vm.heapsize','dalvik.vm.isa.x86_64.features','ro.sf.lcd_density',
             'ro.dalvik.vm.native.bridge','persist.sys.nativebridge','ro.enable.native.bridge.exec','ro.enable.native.bridge.exec64',
             'ro.dalvik.vm.isa.arm','ro.dalvik.vm.isa.arm64','ro.vendor.enable.native.bridge.exec','ro.ndk_translation.enable','ro.houdini.enable',
             'ro.hardware.egl','ro.hardware.vulkan','ro.opengles.version','ro.gfx.driver.0'
    '===== getprop (selected keys; empty value means property unset) =====' | Add-Content $info -Encoding ASCII
    $propLines = New-Object System.Collections.Generic.List[string]
    foreach ($p in $props) {
        $val = (& $adb -s $Serial shell getprop $p 2>&1 | Out-String).Trim()
        $propLines.Add(("{0} = {1}" -f $p, $val))
    }
    $propText = ($propLines -join "`r`n") + "`r`n"
    $propText | Add-Content $info -Encoding ASCII -NoNewline
    Save 'getprop-selected.txt' $propText

    '===== full getprop =====' | Add-Content $info -Encoding ASCII
    $fullProps = (& $adb -s $Serial shell getprop 2>&1 | Out-String)
    Save 'getprop-full.txt' $fullProps
    $native = (& $adb -s $Serial shell getprop 2>&1 | Select-String -Pattern 'bridge|abilist|ro\.product\.cpu\.abi|ro\.zygote|ndk_translation|houdini|ro\.dalvik\.vm\.isa' | ForEach-Object { $_.Line }) -join "`r`n"
    '===== native bridge / ABI related getprop lines (from full getprop) =====' | Add-Content $info -Encoding ASCII
    ($native + "`r`n") | Add-Content $info -Encoding ASCII -NoNewline
    Save 'getprop-native-bridge.txt' ($native + "`r`n")

    '===== getenforce =====' | Add-Content $info -Encoding ASCII
    $enforce = (& $adb -s $Serial shell getenforce 2>&1 | Out-String)
    $enforce | Add-Content $info -Encoding ASCII
    Save 'getenforce.txt' $enforce

    '===== webviewupdate (dumpsys webviewupdate, full) =====' | Add-Content $info -Encoding ASCII
    $wvFull = (& $adb -s $Serial shell dumpsys webviewupdate 2>&1 | Out-String)
    Save 'webviewupdate.txt' $wvFull
    (& $adb -s $Serial shell dumpsys webviewupdate 2>&1 | Select-String -Pattern 'Current WebView package|versionName|package name|Fallback|Valid package' | Out-String) | Add-Content $info -Encoding ASCII

    '===== webview / chrome packages =====' | Add-Content $info -Encoding ASCII
    $pk = (& $adb -s $Serial shell pm list packages 2>&1 | Select-String -Pattern 'webview|chrome' | Out-String)
    $pk | Add-Content $info -Encoding ASCII
    Save 'packages-webview-chrome.txt' $pk

    '===== wm size =====' | Add-Content $info -Encoding ASCII
    $wmsize = (& $adb -s $Serial shell wm size 2>&1 | Out-String)
    $wmsize | Add-Content $info -Encoding ASCII
    '===== wm density =====' | Add-Content $info -Encoding ASCII
    $wmdens = (& $adb -s $Serial shell wm density 2>&1 | Out-String)
    $wmdens | Add-Content $info -Encoding ASCII
    Save 'wm-size-density.txt' (($wmsize + $wmdens) -replace "`r`n", "`n")

    '===== runtime graphics props / SurfaceFlinger renderer hints =====' | Add-Content $info -Encoding ASCII
    $gpuRt = ''
    foreach ($p in 'ro.hardware.egl','ro.hardware.vulkan','ro.opengles.version','ro.kernel.qemu.gles','ro.gfx.driver.0') {
        $gpuRt += ("{0} = {1}`r`n" -f $p, (& $adb -s $Serial shell getprop $p 2>&1 | Out-String).Trim())
    }
    $sf = (& $adb -s $Serial shell "dumpsys SurfaceFlinger 2>/dev/null | grep -iE 'GLES|OpenGL|Vulkan|SwiftShader|Lavapipe|RenderEngine|GPU'" 2>&1 | Out-String)
    $gpuRt += "--- dumpsys SurfaceFlinger (filtered) ---`r`n$sf"
    $gpuRt | Add-Content $info -Encoding ASCII -NoNewline
    Save 'gpu-runtime.txt' $gpuRt

    '===== focused window / resumed activity =====' | Add-Content $info -Encoding ASCII
    $focus = (& $adb -s $Serial shell "dumpsys window 2>/dev/null | grep -E 'mCurrentFocus|mFocusedApp' | head -5; dumpsys activity activities 2>/dev/null | grep -E 'ResumedActivity' | head -3" 2>&1 | Out-String)
    $focus | Add-Content $info -Encoding ASCII
    Save 'ui-focus.txt' $focus

    '===== emulator log: version / GPU / renderer / WHPX =====' | Add-Content $info -Encoding ASCII
    $blog = Get-Content $bootLog -ErrorAction SilentlyContinue | Select-String -Pattern 'Android emulator version|gpu found|emuglConfig_init|setCurrentRenderer|Graphics Adapter|Graphics API Version|swiftshader|lavapipe|WHPX|Windows Hypervisor Platform|Hypervisor|qemu-system.*-cpu|enable-whpx' | Select-Object -First 60 | ForEach-Object { $_.Line }
    ($blog -join "`r`n") | Add-Content $info -Encoding ASCII -NoNewline

    '===== screencap =====' | Add-Content $info -Encoding ASCII
    # Binary-safe: capture on the guest, pull the file; never redirect native stdout in PowerShell 5.1.
    $screenOut = Join-Path $OutDir 'screen.png'
    $screenTmp = '/sdcard/emu17-screen.png'
    & $adb -s $Serial shell screencap -p $screenTmp 2>$null | Out-Null
    & $adb -s $Serial pull $screenTmp $screenOut 2>$null | Out-Null
    & $adb -s $Serial shell rm $screenTmp 2>$null | Out-Null
    $pngLen = (Get-Item $screenOut -ErrorAction SilentlyContinue).Length
    Log ("  screen.png bytes = {0}" -f $pngLen)
    ("screen.png bytes = {0}" -f $pngLen) | Add-Content $info -Encoding ASCII
}
Log "step 4/4 done: $info"

# --- verdict -----------------------------------------------------------------
Log '==================== VERDICT ===================='
$accelOk = (Get-Content $accelFile -ErrorAction SilentlyContinue | Out-String) -match '(?i)(Hyper-V|WHPX|hardware acceleration is (available|enabled)|is installed and usable)'
$blogText = Get-Content $bootLog -Raw -ErrorAction SilentlyContinue
$softGpu  = $blogText -match '(?im)(gles_mode_selected\s*:\s*swiftshader|setCurrentRenderer:\s*swiftshader|OpenGL ES Translator \(Google SwiftShader\))'
if ($booted -and $accelOk -and $softGpu) {
    Log 'Go (functional) : cold boot OK within timeout. CPU acceleration via WHPX/Hyper-V; GPU is SOFTWARE rendering (SwiftShader/Lavapipe). OK for functional checks, NOT for hardware-GPU or performance/size claims.'
}
elseif ($booted -and $accelOk) { Log 'Go : accelerated cold boot OK within timeout; confirm the actual renderer in device-info.txt.' }
elseif ($booted)                { Log 'Go (check accel): booted, but accel-check output not recognised - read accel-check.txt.' }
elseif ($accelOk)               { Log 'NoGo (boot): acceleration available but boot_completed not reached in timeout - read emulator-boot.log / boot-timing.txt.' }
else                            { Log 'NoGo (accel): hypervisor/WHPX not usable.' }
Log ("total wall time {0:n0}s" -f ((Get-Date) - $started).TotalSeconds)
