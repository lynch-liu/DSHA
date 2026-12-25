#Requires -Version 5.1
<#
  01-restore-android-sdk.ps1 - restore the Android SDK working set from the local backup.

  Context: this machine lost C:\Users\ishan (dev environment wiped). The SDK working set was
  recovered earlier from C:\LOCAL\DSHA\tools\asdk (a full offline backup). This script
  automates that restore so it can be re-run on any future machine / re-wipe:

    1. Copy platforms / system-images / emulator / platform-tools / licenses / cmdline-tools
       from the backup into <SdkRoot>.
    2. Install build-tools;37.0.0 online (NOT in the backup - must be fetched).
    3. Accept SDK licenses.
    4. Ensure a WORKING classic cmdline-tools 12.0 sits at <SdkRoot>\cmdline-tools\12.0.
       Pitfall: the current cmdline-tools 24.0 ships an android.exe that fails with
       LoadLibraryExW(os error 193) on this machine; classic 12.0 is the known-good one.

  Usage:
    powershell -ExecutionPolicy Bypass -File scripts\01-restore-android-sdk.ps1
    powershell -ExecutionPolicy Bypass -File scripts\01-restore-android-sdk.ps1 -SdkBackup D:\asdk -SdkRoot C:\Users\me\AppData\Local\Android\Sdk
#>

param(
  [string]$SdkBackup = (Join-Path $env:LOCALAPPDATA '..\..\..\LOCAL\DSHA\tools\asdk'),
  [string]$SdkRoot   = (Join-Path $env:LOCALAPPDATA 'Android\Sdk')
)

$ErrorActionPreference = 'Stop'

function Test-Dir($p) { return (Test-Path $p -PathType Container) }

if (-not (Test-Dir $SdkBackup)) { throw "SDK backup not found: $SdkBackup" }
Write-Host "[1/4] SDK backup : $SdkBackup"
Write-Host "[1/4] SDK target  : $SdkRoot"

New-Item -ItemType Directory -Force -Path $SdkRoot | Out-Null

# ---- 1. copy the offline components -------------------------------------------------
$parts = @('platforms','system-images','emulator','platform-tools','licenses','cmdline-tools')
foreach ($part in $parts) {
  $src = Join-Path $SdkBackup $part
  if (-not (Test-Dir $src)) { Write-Host "  skip (not in backup): $part"; continue }
  $dst = Join-Path $SdkRoot $part
  Write-Host "  copy $part ..."
  Copy-Item $src $dst -Recurse -Force
}

# ---- 2. classic cmdline-tools 12.0 (known-good; 24.0's android.exe is broken here) -----
$classic = Join-Path $SdkRoot 'cmdline-tools\12.0'
if (-not (Test-Dir $classic)) {
  Write-Host "  cmdline-tools 12.0 missing -> downloading commandlinetools-win-11076708_latest.zip"
  $zip = Join-Path $env:TEMP 'commandlinetools-win-11076708_latest.zip'
  Invoke-WebRequest -Uri 'https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip' -OutFile $zip
  $tmp = Join-Path $env:TEMP 'cmdline-extract'
  Expand-Archive -Path $zip -DestinationPath $tmp -Force
  # zip layout is cmdline-tools\cmdline-tools\... ; we need <Sdk>\cmdline-tools\12.0
  New-Item -ItemType Directory -Force -Path (Split-Path $classic) | Out-Null
  Move-Item (Join-Path $tmp 'cmdline-tools\cmdline-tools') $classic -Force
  Remove-Item $tmp -Recurse -Force -ErrorAction SilentlyContinue
}
Write-Host "  cmdline-tools 12.0 in place: $(Test-Dir $classic)"

# ---- 3. build-tools;37.0.0 (online; not part of the backup) --------------------------
$sdkmanager = Join-Path $SdkRoot 'cmdline-tools\latest\bin\sdkmanager.bat'
if (-not (Test-Path $sdkmanager)) { $sdkmanager = Join-Path $classic 'bin\sdkmanager.bat' }
if (-not (Test-Path (Join-Path $SdkRoot 'build-tools\37.0.0'))) {
  Write-Host "  installing build-tools;37.0.0 (online) ..."
  & $sdkmanager --sdk_root=$SdkRoot 'build-tools;37.0.0' | Out-Host
} else { Write-Host "  build-tools\37.0.0 already present" }

# ---- 4. accept licenses -------------------------------------------------------------
Write-Host "  accepting licenses ..."
Get-ChildItem (Join-Path $SdkRoot 'licenses') -Filter 'android-sdk-license*' -ErrorAction SilentlyContinue | Out-Null
if (-not (Test-Path (Join-Path $SdkRoot 'licenses\android-sdk-license'))) {
  '8933bad161af4178b1185d1a37fbf41ea5269c55\nd\r\r' | Set-Content (Join-Path $SdkRoot 'licenses\android-sdk-license') -NoNewline
  'd56f5187479451eabf01fb78c0d63ed31aa5a021\n\r\r' | Set-Content (Join-Path $SdkRoot 'licenses\android-sdk-preview-license') -NoNewline
}

Write-Host "[done] Android SDK restore finished. Verify with scripts\03-verify-environment.ps1"