#Requires -Version 5.1
<#
  02-restore-emulator.ps1 — (re)create the two project AVDs and fix known corruption.

  AVDs used by this project:
    dsh_x86_64  : android-35  google_apis x86_64  (Pixel 6 profile, 1080x2400@420)
    dsh_api37   : android-37.2 google_apis x86_64 (SDK 37 / Android 17)

  Pitfalls baked in (from the real recovery):
    * AVD dir missing config.ini -> rebuilt from avd-templates\*.config.ini.
    * 0-byte userdata-qemu.img.qcow2 / encryptionkey.img.qcow2 make qemu-img probe the
      image as raw and crash the emulator -> deleted before first boot.
    * dsh_api37.ini must be registered in <AvdDir> (its .avd dir may live elsewhere).

  Usage:
    powershell -ExecutionPolicy Bypass -File scripts\02-restore-emulator.ps1
    powershell -ExecutionPolicy Bypass -File scripts\02-restore-emulator.ps1 -Boot
#>

param(
  [string]$SdkRoot  = (Join-Path $env:LOCALAPPDATA 'Android\Sdk'),
  [string]$AvdDir  = (Join-Path $env:USERPROFILE '.android\avd'),
  [string]$Api37AvdDir = 'C:\LOCAL\DSHA\tools\avd17',
  [switch]$Boot
)

$ErrorActionPreference = 'Stop'
$templates = Join-Path $PSScriptRoot '..\avd-templates'
$emulator  = Join-Path $SdkRoot 'emulator\emulator.exe'

function Repair-Avd($Name, $Target, $AvdHome, $IniHome) {
  $avdDir = Join-Path $AvdHome ($Name + '.avd')
  $iniFile = Join-Path $IniHome ($Name + '.ini')
  New-Item -ItemType Directory -Force -Path $avdDir, $IniHome | Out-Null

  # register / refresh the .ini pointer
  $ini = "avd.ini.encoding=UTF-8`npath=$avdDir`npath.rel=avd\$Name.avd`ntarget=$Target"
  Set-Content -Path $iniFile -Value $ini -Encoding ASCII

  # config.ini from template if missing or target mismatch
  $cfg = Join-Path $avdDir 'config.ini'
  $tpl = Join-Path $templates ($Name + '.config.ini')
  if (-not (Test-Path $cfg) -or -not (Select-String -Path $cfg -Pattern "target=$Target" -Quiet)) {
    Write-Host "  $Name : writing config.ini from template ($Target)"
    Copy-Item $tpl $cfg -Force
  }

  # drop corrupt 0-byte qcow2 images (qemu-img probes them as raw -> emulator crash)
  Get-ChildItem $avdDir -Filter '*.qcow2' -ErrorAction SilentlyContinue | Where-Object { $_.Length -eq 0 } | ForEach-Object {
    Write-Host "  $Name : deleting corrupt 0-byte $($_.Name)"
    Remove-Item $_.FullName -Force
  }
  Write-Host "  $Name : ready ($Target)"
}

Write-Host "[1/2] repairing AVDs ..."
Repair-Avd 'dsh_x86_64' 'android-35'    $AvdDir $AvdDir
Repair-Avd 'dsh_api37'  'android-37.2'  $Api37AvdDir $AvdDir

if ($Boot) {
  Write-Host "[2/2] cold-booting AVDs (2-3 min each) ..."
  foreach ($name in @('dsh_x86_64','dsh_api37')) {
    $log = Join-Path $env:TEMP ($name + '-boot.log')
    Start-Process -FilePath $emulator -ArgumentList "-avd",$name,'-no-snapshot','-no-boot-anim' -RedirectStandardOutput $log -WindowStyle Hidden
    $adb = Join-Path $SdkRoot 'platform-tools\adb.exe'
    $deadline = (Get-Date).AddMinutes(8)
    while ((Get-Date) -lt $deadline) {
      Start-Sleep -Seconds 10
      $serial = (& $adb devices | Select-String 'emulator-\d+').ToString().Split()[0]
      $bc = (& $adb -s $serial shell getprop sys.boot_completed 2>$null)
      if ("$bc".Trim() -eq '1') { Write-Host "  $name : boot_completed"; break }
    }
    & $adb -s $serial emu kill | Out-Null
  }
}
Write-Host "[done] AVD restore finished. Verify with scripts\03-verify-environment.ps1"