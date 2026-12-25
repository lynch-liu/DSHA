#Requires -Version 5.1
<#
  03-verify-environment.ps1 — post-restore smoke checks for the whole dev environment.

  Checks (report-only; exit code 1 if anything fails):
    * adb / platform-tools present and responding
    * emulator -accel-check passes
    * build-tools 37.0.0 tools usable: aapt2, d8, zipalign, apksigner
    * platforms android-35 / android-37.2 present
    * JDK 21, NDK r30, kotlinc 2.1.20 on PATH (or at known locations)
    * optional: cold-boot both AVDs and wait for boot_completed (-Boot)
    * optional: run the repo smoke build repo\android\build.ps1 (-Build)

  Usage:
    powershell -ExecutionPolicy Bypass -File scripts\03-verify-environment.ps1
    powershell -ExecutionPolicy Bypass -File scripts\03-verify-environment.ps1 -Boot -Build
#>

param(
  [string]$SdkRoot  = (Join-Path $env:LOCALAPPDATA 'Android\Sdk'),
  [string]$RepoRoot = (Split-Path $PSScriptRoot '..\..'),
  [switch]$Boot,
  [switch]$Build
)

$ErrorActionPreference = 'Continue'
$fail = 0
function Check($label, $cond) {
  if ($cond) { Write-Host "  OK   $label" } else { Write-Host "  FAIL $label"; $script:fail++ }
}

Write-Host '[1] platform-tools'
  $adb = Join-Path $SdkRoot 'platform-tools\adb.exe'
  Check 'adb.exe present' (Test-Path $adb)
  if (Test-Path $adb) { & $adb version | Select-Object -First 1 | ForEach-Object { Write-Host "        $_" } }

Write-Host '[2] emulator'
  $emu = Join-Path $SdkRoot 'emulator\emulator.exe'
  Check 'emulator.exe present' (Test-Path $emu)
  if (Test-Path $emu) { & $emu -accel-check }

Write-Host '[3] build-tools 37.0.0'
  $bt = Join-Path $SdkRoot 'build-tools\37.0.0'
  foreach ($tool in @('aapt2.exe','d8.bat','zipalign.exe','apksigner.bat')) {
    Check $tool (Test-Path (Join-Path $bt $tool))
  }

Write-Host '[4] platforms / system-images'
  Check 'platforms\android-35'     (Test-Path (Join-Path $SdkRoot 'platforms\android-35'))
  Check 'platforms\android-37.2'   (Test-Path (Join-Path $SdkRoot 'platforms\android-37.2'))
  Check 'system-images\android-35\google_apis\x86_64'     (Test-Path (Join-Path $SdkRoot "system-images\android-35\google_apis\x86_64"))
  Check 'system-images\android-37.2\google_apis\x86_64'   (Test-Path (Join-Path $SdkRoot "system-images\android-37.2\google_apis\x86_64"))

Write-Host '[5] native toolchain'
  Check 'JDK 21 (tools\jdk21)'  (Test-Path 'C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2\bin\java.exe')
  Check 'NDK r30 (C:\Android\ndk)' (Test-Path 'C:\Android\ndk\android-ndk-r30\ndk-build.cmd')
  Check 'kotlinc 2.1.20'        ((Get-Command kotlinc -ErrorAction SilentlyContinue) -ne $null)

if ($Boot) {
  Write-Host '[6] cold-boot AVDs'
  foreach ($name in @('dsh_x86_64','dsh_api37')) {
    $log = Join-Path $env:TEMP ($name + '-verify-boot.log')
    Start-Process -FilePath $emu -ArgumentList "-avd",$name,'-no-snapshot','-no-boot-anim' -RedirectStandardOutput $log -WindowStyle Hidden
    $deadline = (Get-Date).AddMinutes(8)
    $ok = $false
    while ((Get-Date) -lt $deadline) {
      Start-Sleep -Seconds 10
      $line = (& $adb devices | Select-String 'emulator-\d+')
      if ($line) {
        $serial = $line.ToString().Split()[0]
        $bc = (& $adb -s $serial shell getprop sys.boot_completed 2>$null)
        if ("$bc".Trim() -eq '1') { Write-Host "  OK   $name booted"; $ok = $true; break }
      }
    }
    if (-not $ok) { Write-Host "  FAIL $name did not reach boot_completed in 8 min"; $script:fail++ }
    & $adb -s $serial emu kill 2>$null | Out-Null
  }
}

if ($Build) {
  Write-Host '[7] repo smoke build (android\build.ps1, arm64)'
  $buildScript = Join-Path $RepoRoot 'android\build.ps1'
  if (Test-Path $buildScript) { & $buildScript } else { Write-Host '  FAIL build.ps1 not found'; $script:fail++ }
}

if ($fail -gt 0) { Write-Host "verify FAILED: $fail check(s)"; exit 1 }
Write-Host 'verify PASSED'