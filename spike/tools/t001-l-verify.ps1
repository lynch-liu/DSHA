<#
.SYNOPSIS
  T001-L device-side re-verification on emulator-5554 (no liblogshim).

.DESCRIPTION
  Compiles a shim-free node-runner against the T001-L relinked libnode.so
  (DT_NEEDED liblog.so), stages a minimal engine payload, pushes it to the
  running emulator and re-runs the R4 tier-1/tier-2 smoke without any
  liblogshim.so on the device.  Proves (or honestly records) that -llog
  removed the shim dependency in the shell domain.

  This script never kills the emulator or adb; it only pushes to
  /data/local/tmp/t001-l/ and runs from there.
#>
[CmdletBinding()]
param(
  [string]$RepoRoot = '',
  [string]$NdkRoot = 'C:\Android\ndk\android-ndk-r30'
)
$ErrorActionPreference = 'Stop'
if ([string]::IsNullOrEmpty($RepoRoot)) {
  $RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
}
$NdkBin = Join-Path $NdkRoot 'toolchains\llvm\prebuilt\windows-x86_64\bin'
$Adb = 'C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe'
$Prebuilts = Join-Path $RepoRoot 'engine\prebuilts\arm64-v8a'
$Src = Join-Path $RepoRoot 'spike\tools\r4-runner\src\node_runner.c'
$Scratch = Join-Path $RepoRoot 'out\t001-l'
$Engine = Join-Path $Scratch 'dist\engine'
$DeviceRoot = '/data/local/tmp/t001-l'

# 1. shim-free runner: links ONLY libnode.so + libc++_shared.so (no shim).
# DT_RUNPATH is mandatory for the ndk_translation loader (R4-PROBE finding:
# LD_LIBRARY_PATH is not honored for translated arm64 binaries).
$Runner = Join-Path $Scratch 'node-runner-l'
New-Item -ItemType Directory -Force -Path $Scratch | Out-Null
& (Join-Path $NdkBin 'clang.exe') @(
  '--target=aarch64-linux-android26', '-O2', '-fPIE', '-pie',
  '-o', $Runner, $Src,
  "-L$Prebuilts", '-lnode',
  ('-Wl,-rpath,' + ($DeviceRoot + '/engine/runtime/arm64-v8a')),
  (Join-Path $RepoRoot 'out\r4-probe\bin\libc++_shared.so')
)
if ($LASTEXITCODE -ne 0) { Write-Error "node-runner-l compile failed rc=$LASTEXITCODE"; exit 1 }

# 2. DT_NEEDED assertions on the runner itself
$readelf = & (Join-Path $NdkBin 'llvm-readelf.exe') '-d' $Runner
$needed = @($readelf | Where-Object { $_ -match 'NEEDED' })
$hasLibnode = @($needed | Where-Object { $_ -match 'libnode\.so' }).Count -ge 1
$hasShim = @($needed | Where-Object { $_ -match 'liblogshim' }).Count -ge 1
$readelf | Out-File -Encoding ascii (Join-Path $Scratch 'node-runner-l.readelf.txt')
Write-Host ("node-runner-l DT_NEEDED: libnode={0} shim={1}" -f $hasLibnode, $hasShim)
if (-not $hasLibnode -or $hasShim) { Write-Error 'runner link assertion failed'; exit 1 }

# 3. stage minimal payload
foreach ($d in @('runtime\arm64-v8a', 'prebuilts\arm64-v8a', 'native\arm64-v8a', 'checks', 'bin')) {
  New-Item -ItemType Directory -Force -Path (Join-Path $Engine $d) | Out-Null
}
Copy-Item -LiteralPath $Runner -Destination (Join-Path $Engine 'runtime\arm64-v8a\node-runner-l')
Copy-Item -LiteralPath (Join-Path $RepoRoot 'out\r4-probe\bin\libc++_shared.so') -Destination (Join-Path $Engine 'runtime\arm64-v8a\libc++_shared.so')
# The ndk_translation loader does not honor LD_LIBRARY_PATH for translated
# arm64 binaries (R4-PROBE co-located every library with the runner); keep
# libnode.so next to the runner as well.
Copy-Item -LiteralPath (Join-Path $Prebuilts 'libnode.so') -Destination (Join-Path $Engine 'runtime\arm64-v8a\libnode.so')
Copy-Item -LiteralPath (Join-Path $Prebuilts 'libnode.so') -Destination (Join-Path $Engine 'prebuilts\arm64-v8a\libnode.so')
$addon = Get-ChildItem (Join-Path $RepoRoot 'engine\tools\hello-addon') -Filter 'hello-addon*.so' | Sort-Object LastWriteTime -Descending | Select-Object -First 1
Copy-Item -LiteralPath $addon.FullName -Destination (Join-Path $Engine 'native\arm64-v8a\hello-addon.node')
foreach ($f in @('env.js', 'addon.js')) {
  Copy-Item -LiteralPath (Join-Path $RepoRoot "spike\tools\r4-runner\checks\$f") -Destination (Join-Path $Engine "checks\$f")
}
Copy-Item -LiteralPath (Join-Path $RepoRoot 'spike\tools\r4-runner\fixture\bin\dsh.js') -Destination (Join-Path $Engine 'bin\dsh.js')

# 4. push + run (adb always -s emulator-5554; never kill-server)
New-Item -ItemType Directory -Force -Path (Join-Path $Scratch 'dist') | Out-Null
& $Adb -s emulator-5554 shell "rm -rf $DeviceRoot" | Out-Null
& $Adb -s emulator-5554 push "$Engine" "$DeviceRoot/engine" | Out-Host
& $Adb -s emulator-5554 shell "chmod 755 $DeviceRoot/engine/runtime/arm64-v8a/node-runner-l" | Out-Null
$out1 = & $Adb -s emulator-5554 shell "cd $DeviceRoot/engine && LD_LIBRARY_PATH=runtime/arm64-v8a:prebuilts/arm64-v8a:native/arm64-v8a ./runtime/arm64-v8a/node-runner-l -e 'console.log(process.version)'; echo __RC=`$?"
$out1 | Out-File -Encoding ascii (Join-Path $Scratch 'device-tier1-version.txt')
$out1 | Write-Host
$out2 = & $Adb -s emulator-5554 shell "cd $DeviceRoot/engine && LD_LIBRARY_PATH=runtime/arm64-v8a:prebuilts/arm64-v8a:native/arm64-v8a ./runtime/arm64-v8a/node-runner-l checks/addon.js; echo __RC=`$?"
$out2 | Out-File -Encoding ascii (Join-Path $Scratch 'device-tier2-addon.txt')
$out2 | Write-Host
Write-Host "t001-l-verify done; outputs in $Scratch"
