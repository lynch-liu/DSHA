#Requires -Version 5.1
<#
  EMU-1 follow-up: cold-boot verification of the x86_64 Android emulator.

  WHY THIS SCRIPT EXISTS
    The first EMU-1 attempt was blocked by the DSH "workspace-write" file sandbox while
    preparing the emulator temporary directory. The rebuilt workspace SDK, official
    emulator and AVD are now in place; run this script from a non-sandboxed PowerShell
    (no admin needed) to reproduce the real cold-boot measurements in README.md.

  WHAT IT DOES (raw logs are written next to this script)
    1. emulator -accel-check                 -> accel-check.txt
    2. cold boot: emulator -avd <name> ...   -> emulator-boot.log
    3. poll sys.boot_completed, timed        -> boot-timing.txt
    4. adb devices -l / getprop / webview / screencap -> device-info.txt, screen.png

  USAGE
    powershell -NoProfile -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\evidence\EMU-1\emu1_boot.ps1"
    (this machine's effective execution policy is Restricted - the -ExecutionPolicy
     Bypass flag is REQUIRED; and pwsh.exe/PS7 is not on PATH, use powershell.exe)
    & "...\emu1_boot.ps1" -Gpu swiftshader_indirect -BootTimeoutSec 420
    & "...\emu1_boot.ps1" -SkipStart          # only re-collect info from a running emulator
    & "...\emu1_boot.ps1" -Shutdown           # stop the emulator started earlier

  VERDICT RULES (fill README.md section 5.2 from the output, do not guess)
    Go         : accel-check reports WHPX/Hyper-V usable AND sys.boot_completed=1
                 AND "emulator-5554" shows in adb devices AND boot took <= 300 s.
                 For functional checks only; the verdict also reports the actual GLES
                 renderer from the emulator log. SwiftShader/Lavapipe means software GPU.
    NoGo       : accel-check says no hypervisor, or boot never completes / process dies
#>
[CmdletBinding()]
param(
    [string]$SdkRoot       = 'C:\LOCAL\DSHA\tools\asdk',
    [string]$ExtraSdkRoot  = "$env:LOCALAPPDATA\Android\Sdk",
    [string]$AvdName       = 'dsh_x86_64',
    [ValidateSet('auto','host','swiftshader_indirect','guest','off')]
    [string]$Gpu           = 'auto',
    [int]$BootTimeoutSec   = 300,
    [int]$PollSec          = 5,
    [string]$Serial        = 'emulator-5554',
    [switch]$SkipStart,
    [switch]$Shutdown
)

$ErrorActionPreference = 'Continue'
$ProgressPreference    = 'SilentlyContinue'

# Windows PowerShell 5.1 collects the child environment for Start-Process in a
# case-insensitive dictionary. DSH injects both NO_PROXY and no_proxy (likewise
# for http(s)_proxy), which makes Start-Process throw "Item has already been
# added" before the emulator can launch. Drop only the lowercase duplicates from
# this process; the uppercase values are kept and inherited by the emulator.
if ($PSVersionTable.PSVersion.Major -lt 6) {
    $envVars = [Environment]::GetEnvironmentVariables('Process')
    $envNames = @($envVars.Keys)
    foreach ($n in $envNames) {
        if (($n -cne $n.ToUpperInvariant()) -and ($envNames -ccontains $n.ToUpperInvariant())) {
            [Environment]::SetEnvironmentVariable($n, $null, 'Process')
        }
    }
}

$OutDir  = Split-Path -Parent $MyInvocation.MyCommand.Path
$started = Get-Date

# The workspace SDK root holds emulator/ and system-images/ but not platform-tools/,
# so emulator.exe cannot infer it from its own path. Pin the SDK roots explicitly
# to the root this script measured; adb is still resolved separately above.
$env:ANDROID_SDK_ROOT = $SdkRoot
$env:ANDROID_HOME     = $SdkRoot

function Log([string]$m) { Write-Host ("[{0:HH:mm:ss}] {1}" -f (Get-Date), $m) }

function Find-Cmd([string]$name, [string[]]$roots) {
    foreach ($r in $roots) {
        if (-not $r) { continue }
        $p = Join-Path (Join-Path $r 'emulator') $name
        if (Test-Path $p) { return (Resolve-Path $p).Path }
        $p2 = Join-Path (Join-Path $r 'platform-tools') $name
        if (Test-Path $p2) { return (Resolve-Path $p2).Path }
    }
    $c = Get-Command $name -ErrorAction SilentlyContinue
    if ($c) { return $c.Source }
    return $null
}

$emu = Find-Cmd 'emulator.exe' @($SdkRoot, $ExtraSdkRoot, $env:ANDROID_HOME, $env:ANDROID_SDK_ROOT)
$adb = Find-Cmd 'adb.exe'      @($ExtraSdkRoot, $SdkRoot, $env:ANDROID_HOME, $env:ANDROID_SDK_ROOT)

if (-not $emu) { Log "FATAL: emulator.exe not found under $SdkRoot / $ExtraSdkRoot. See README.md 2.3 for the install path."; exit 2 }
if (-not $adb) { Log "FATAL: adb.exe not found. Install platform-tools (already present per README.md 2.3).";      exit 2 }

$emuDir = Split-Path -Parent $emu
Log "emulator : $emu"
Log "adb      : $adb"
Log "avd      : $AvdName   gpu: $Gpu   boot timeout: ${BootTimeoutSec}s"
Log "out dir  : $OutDir"

# --- AVD presence check -------------------------------------------------------
$avdHome = if ($env:ANDROID_AVD_HOME) { $env:ANDROID_AVD_HOME } else { Join-Path $env:USERPROFILE '.android\avd' }
$avdIni  = Join-Path $avdHome "$AvdName.ini"
$avdDir  = Join-Path $avdHome "$AvdName.avd"
if (-not (Test-Path $avdIni) -and -not (Test-Path (Join-Path $avdDir 'config.ini'))) {
    Log "AVD '$AvdName' not found in $avdHome. Create it first (JAVA_HOME is required):"
    Log '  $env:JAVA_HOME="C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2"; $env:Path="$env:JAVA_HOME\bin;"+$env:Path'
    Log '  & "$env:LOCALAPPDATA\Android\Sdk\cmdline-tools\latest\bin\avdmanager.bat" create avd -n dsh_x86_64 -k "system-images;android-35;google_apis;x86_64" -d pixel_6 -c 80M -p 512M --force'
    Log '  (or: & "C:\LOCAL\DSHA\tools\asdk\cmdline-tools\latest\bin\avdmanager.bat" ... if you use the workspace copy)'
    exit 3
}
Log "AVD config: $avdDir\config.ini"

# --- 1. accel-check -----------------------------------------------------------
$accelFile = Join-Path $OutDir 'accel-check.txt'
Log 'step 1/4: emulator -accel-check'
& $emu -accel-check 2>&1 | Tee-Object -FilePath $accelFile | ForEach-Object { Write-Host "  $_" }
$accelExit = $LASTEXITCODE
Log "accel-check exit=$accelExit"

if ($Shutdown) {
    Log "step: shutting down $Serial"
    & $adb -s $Serial emu kill 2>&1 | ForEach-Object { Write-Host "  $_" }
    exit 0
}

# --- 2. cold boot -------------------------------------------------------------
$bootLog = Join-Path $OutDir 'emulator-boot.log'
$proc    = $null
if (-not $SkipStart) {
    Log 'step 2/4: starting emulator (headless, cold, no snapshot)'
    # SDK roots are pinned above to the workspace SDK; this is the non-sandboxed run.
    $emuArgs = @('-avd', $AvdName, '-no-window', '-no-audio', '-no-boot-anim',
                 '-no-snapshot-save', '-gpu', $Gpu, '-verbose', '-ports', '5554,5555')
    Log ("  cmd: `"$emu`" " + ($emuArgs -join ' '))
    $proc = Start-Process -FilePath $emu -ArgumentList $emuArgs `
                          -WorkingDirectory $emuDir `
                          -RedirectStandardOutput $bootLog `
                          -RedirectStandardError  (Join-Path $OutDir 'emulator-boot.err.log') `
                          -PassThru -WindowStyle Hidden
    Log "  pid: $($proc.Id)   stdout -> $bootLog"
    Start-Sleep -Seconds 8
    if ($proc.HasExited) { Log "FATAL: emulator exited immediately (code $($proc.ExitCode)). See $bootLog"; exit 4 }
} else {
    Log 'step 2/4: skipped (-SkipStart), assuming an emulator is already running'
}

# --- 3. wait for device + poll boot_completed --------------------------------
& $adb kill-server 2>&1 | Out-Null
& $adb start-server 2>&1 | Out-Null

$timing  = Join-Path $OutDir 'boot-timing.txt'
"emu1_boot.ps1 run started: $started" | Set-Content -Path $timing -Encoding ASCII
"avd=$AvdName gpu=$Gpu emulator=$emu"   | Add-Content -Path $timing -Encoding ASCII

$booted   = $false
$deadline = $started.AddSeconds($BootTimeoutSec + 60)   # +60s grace for adb/device-online
$waitOut  = & $adb wait-for-device 2>&1
$deviceAt = Get-Date
"adb wait-for-device returned at $deviceAt (output: $waitOut)" | Add-Content -Path $timing -Encoding ASCII
Log ("device online after {0:n0}s" -f ($deviceAt - $started).TotalSeconds)

while ((Get-Date) -lt $deadline) {
    $v  = (& $adb -s $Serial shell getprop sys.boot_completed 2>&1 | Out-String).Trim()
    $up = (& $adb -s $Serial shell getprop bootreceiver.boot_progress 2>&1 | Out-String).Trim()
    $line = ("{0:HH:mm:ss}  +{1,4:n0}s  sys.boot_completed='{2}'  boot_progress='{3}'" -f (Get-Date), ((Get-Date) - $started).TotalSeconds, $v, $up)
    $line | Add-Content -Path $timing -Encoding ASCII
    Log "  $line"
    if ($v -match '1') { $booted = $true; break }
    if (-not $SkipStart -and $proc -and $proc.HasExited) {
        "emulator process exited at $(Get-Date) code=$($proc.ExitCode)" | Add-Content -Path $timing -Encoding ASCII
        Log "FATAL: emulator process died (code $($proc.ExitCode)). See $bootLog"; break
    }
    Start-Sleep -Seconds $PollSec
}
$bootSec = [math]::Round(((Get-Date) - $started).TotalSeconds)
"RESULT sys.boot_completed reached: $booted   elapsed=${bootSec}s" | Add-Content -Path $timing -Encoding ASCII
Log "step 3/4 done: booted=$booted elapsed=${bootSec}s  (log: $timing)"

# --- 4. device facts ----------------------------------------------------------
$info = Join-Path $OutDir 'device-info.txt'
"" | Set-Content -Path $info -Encoding ASCII
'===== adb devices -l =====' | Add-Content $info -Encoding ASCII
(& $adb devices -l 2>&1 | Out-String) | Add-Content $info -Encoding ASCII
if ($booted) {
    $props = 'ro.product.cpu.abi','ro.product.cpu.abilist','ro.product.cpu.abilist32','ro.product.cpu.abilist64',
             'ro.build.version.release','ro.build.version.sdk','ro.build.fingerprint','qemu.hw.mainkeys',
             'dalvik.vm.heapsize','ro.kernel.qemu','sys.boot_completed','ro.debuggable','init.svc.surfaceflinger'
    '===== getprop =====' | Add-Content $info -Encoding ASCII
    foreach ($p in $props) {
        $val = (& $adb -s $Serial shell getprop $p 2>&1 | Out-String).Trim()
        ("{0} = {1}" -f $p, $val) | Add-Content $info -Encoding ASCII
    }
    '===== webview provider =====' | Add-Content $info -Encoding ASCII
    (& $adb -s $Serial shell dumpsys webviewupdate 2>&1 | Select-String -Pattern 'Current WebView package|versionName|package name' | Out-String) | Add-Content $info -Encoding ASCII
    '===== chrome / system WebView packages =====' | Add-Content $info -Encoding ASCII
    (& $adb -s $Serial shell pm list packages 2>&1 | Select-String -Pattern 'webview|chrome' | Out-String) | Add-Content $info -Encoding ASCII
    '===== display =====' | Add-Content $info -Encoding ASCII
    (& $adb -s $Serial shell wm size 2>&1 | Out-String)        | Add-Content $info -Encoding ASCII
    (& $adb -s $Serial shell wm density 2>&1 | Out-String)     | Add-Content $info -Encoding ASCII
    '===== gpu / renderer (from emulator log) =====' | Add-Content $info -Encoding ASCII
    (Get-Content $bootLog -ErrorAction SilentlyContinue | Select-String -Pattern 'GPU|gles|swiftshader|emulator: INFO|Android emulator version' | Select-Object -First 40 | Out-String) | Add-Content $info -Encoding ASCII
    '===== screencap =====' | Add-Content $info -Encoding ASCII
    # Do not redirect native stdout in PowerShell 5.1: it decodes the PNG as text and
    # corrupts it. Capture on the guest and pull the binary file instead.
    $screenOut = Join-Path $OutDir 'screen.png'
    $screenTmp = '/sdcard/emu1-screen.png'
    & $adb -s $Serial shell screencap -p $screenTmp 2>$null | Out-Null
    & $adb -s $Serial pull $screenTmp $screenOut 2>$null | Out-Null
    & $adb -s $Serial shell rm $screenTmp 2>$null | Out-Null
    Log ("  screen.png bytes = {0}" -f (Get-Item (Join-Path $OutDir 'screen.png') -ErrorAction SilentlyContinue).Length)
}
Log "step 4/4 done: $info"

# --- verdict -----------------------------------------------------------------
Log '==================== VERDICT ===================='
$accelOk = (Get-Content $accelFile -ErrorAction SilentlyContinue | Out-String) -match '(?i)(Hyper-V|WHPX|hardware acceleration is (available|enabled)|is installed and usable)'
$softOnly = ($Gpu -eq 'swiftshader_indirect')
$blogText = Get-Content $bootLog -Raw -ErrorAction SilentlyContinue
$softGpu  = $blogText -match '(?im)(gles_mode_selected\s*:\s*swiftshader|setCurrentRenderer:\s*swiftshader|OpenGL ES Translator \(Google SwiftShader\))'
if ($booted -and $accelOk -and ($softOnly -or $softGpu)) {
    Log 'Go (functional) : cold boot OK within timeout. CPU acceleration via WHPX/Hyper-V; GPU is SOFTWARE rendering (SwiftShader/Lavapipe). OK for functional checks, NOT for hardware-GPU or S-6 performance/size claims.'
}
elseif ($booted -and $accelOk)                       { Log 'Go              : accelerated cold boot OK within timeout; confirm the actual renderer in device-info.txt.' }
elseif ($booted)                                    { Log 'Go (check accel): booted, but accel-check output not recognised - read accel-check.txt.' }
elseif ($accelOk)                                   { Log 'NoGo (boot)     : acceleration available but boot_completed not reached in ' + $BootTimeoutSec + 's - read emulator-boot.log / boot-timing.txt.' }
else                                                  { Log 'NoGo (accel)    : hypervisor/WHPX not usable - fall back to EMU-1 path 3 (real device / cloud device).' }
Log 'Now fill README.md section 5.2 with these measured values and update board R4. Leave the emulator running for S-1 unless you pass -Shutdown.'
Log ("total wall time {0:n0}s" -f ((Get-Date) - $started).TotalSeconds)
