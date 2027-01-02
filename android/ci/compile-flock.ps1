# t43 helper: compile libdsh_flock.so (node-addon-system flock addon) for one ABI.
# ASCII-only on purpose: the parent build script is UTF-8 with Chinese comments,
# and a native-command arg array inlined there proved unreliable under
# `powershell -File` parsing. Keep this one pure ASCII.
param(
    [string]$Abi = 'arm64-v8a',
    [string]$BuildRoot = '',
    [string]$SharedAssets = 'C:\LOCAL\DSHA\repo'
)
$ErrorActionPreference = 'Stop'
$NdkHome = 'C:\Android\ndk\android-ndk-r30'
$Clang = Join-Path $NdkHome 'toolchains\llvm\prebuilt\windows-x86_64\bin\clang.exe'
$Src = Join-Path $SharedAssets 'out\in\engine-tree\node_modules\@deepseek-ai\node-addon-system\src\flock.c'
$NodeInc = Join-Path $SharedAssets 'engine\prebuilts\arm64-v8a\include\node'
$Pre = Join-Path $SharedAssets 'engine\prebuilts\arm64-v8a'
if ($Abi -eq 'x86_64') {
    $NodeInc = Join-Path $SharedAssets 'engine\prebuilts\x86_64\include\node'
    $Pre = Join-Path $SharedAssets 'engine\prebuilts\x86_64'
}
if (-not $BuildRoot) {
    $BuildRoot = Join-Path (Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)) 'build'
}
$OutDir = Join-Path (Join-Path $BuildRoot 'obj') $Abi
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
$Out = Join-Path $OutDir 'libdsh_flock.so'
$Triple = if ($Abi -eq 'x86_64') { 'x86_64-linux-android26' } else { 'aarch64-linux-android26' }
$CArgs = @(
    "--target=$Triple",
    '-shared', '-fPIC', '-O2', '-g0',
    "-I$NodeInc",
    '-o', $Out,
    $Src,
    '-L', $Pre,
    '-Wl,-rpath,$ORIGIN',
    '-lnode'
)
& $Clang @CArgs
if ($LASTEXITCODE -ne 0) { throw "clang failed for flock ($Abi)" }
if (-not (Test-Path $Out)) { throw "clang produced no output ($Abi)" }
Write-Host "flock ok: $Abi ($((Get-Item $Out).Length) bytes)"
