<#
.SYNOPSIS
  Assemble the ignored R4 runner proof payload under repo/out/r4-runner/.

.DESCRIPTION
  This does NOT publish an engine and does NOT copy anything to a device.
  The staged dist/engine is a scratch, self-contained layout for the baseline
  libnode.so (original T001 hash) plus the experiment-only liblogshim.so.
  Tracked inputs live in repo/scripts and repo/spike/tools/r4-runner;
  binary inputs are the already-proven R4-PROBE scratch artifacts in
  repo/out/r4-probe/bin. T001 prebuilt libnode.so is copied read-only from
  repo/engine/prebuilts/arm64-v8a (its bytes are never modified).
#>
[CmdletBinding()]
param(
  [string]$RepoRoot = '',
  [string]$ExpectedBaselineSha256 = '0cde2414d82e53822e93db7ed3f48f81797a4ae80d2039479294a786dd30519c'
)
$ErrorActionPreference = 'Stop'
if ([string]::IsNullOrEmpty($RepoRoot)) {
  $RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..\..')).Path
}

$src = Join-Path $RepoRoot 'out\r4-probe\bin'
# T001-L moved the baseline libnode.so out of the live prebuilts dir (the new
# -llog-linked artifact replaced hash 0cde2414); keep staging the frozen
# baseline from its preserved location.
$baseline = Join-Path $RepoRoot 'engine\prebuilts\arm64-v8a\baseline\libnode.so.baseline-0cde2414'
$tool = $PSScriptRoot
$scratch = Join-Path $RepoRoot 'out\r4-runner'
$engine = Join-Path $scratch 'dist\engine'

$actualBaseline = (Get-FileHash -Algorithm SHA256 -LiteralPath $baseline).Hash.ToLowerInvariant()
if ($actualBaseline -ne $ExpectedBaselineSha256) {
  throw "T001 libnode.so changed: expected baseline $ExpectedBaselineSha256 but found $actualBaseline. Refusing to label this run as baseline."
}

if (Test-Path -LiteralPath $engine) {
  $resolved = (Resolve-Path -LiteralPath $engine).Path
  if ($resolved -ne $engine) { throw "unexpected staging path: $resolved" }
  Remove-Item -LiteralPath $engine -Recurse -Force
}

$dirs = @(
  'bin', 'checks', 'native\arm64-v8a', 'prebuilts\arm64-v8a',
  'runtime\arm64-v8a'
)
foreach ($d in $dirs) { New-Item -ItemType Directory -Force -Path (Join-Path $engine $d) | Out-Null }

$copies = @(
  @((Join-Path $RepoRoot 'scripts\node-runner.sh'), 'node-runner.sh'),
  @((Join-Path $tool 'fixture\bin\dsh.js'), 'bin\dsh.js'),
  @((Join-Path $tool 'checks\addon.js'), 'checks\addon.js'),
  @((Join-Path $tool 'checks\env.js'), 'checks\env.js'),
  @((Join-Path $tool 'checks\sqlite.js'), 'checks\sqlite.js'),
  @((Join-Path $tool 'checks\node-pty.js'), 'checks\node-pty.js'),
  @((Join-Path $tool 'checks\sharp.js'), 'checks\sharp.js'),
  @((Join-Path $src 'node-runner'), 'runtime\arm64-v8a\node-runner'),
  @((Join-Path $src 'liblogshim.so'), 'runtime\arm64-v8a\liblogshim.so'),
  @((Join-Path $src 'libc++_shared.so'), 'runtime\arm64-v8a\libc++_shared.so'),
  @((Join-Path $src 'hello-addon-linked.node'), 'native\arm64-v8a\hello-addon.node'),
  @($baseline, 'prebuilts\arm64-v8a\libnode.so')
)
foreach ($c in $copies) {
  $from = $c[0]
  $to = Join-Path $engine $c[1]
  if (-not (Test-Path -LiteralPath $from -PathType Leaf)) { throw "missing staging input: $from" }
  Copy-Item -LiteralPath $from -Destination $to
}

$files = Get-ChildItem -LiteralPath $engine -Recurse -File | Sort-Object FullName
$lines = foreach ($f in $files) {
  $rel = $f.FullName.Substring($engine.Length + 1).Replace('\', '/')
  $hash = (Get-FileHash -Algorithm SHA256 -LiteralPath $f.FullName).Hash.ToLowerInvariant()
  "$hash  $rel"
}
$manifest = Join-Path $scratch 'SHA256SUMS.txt'
Set-Content -LiteralPath $manifest -Value $lines -Encoding ascii
Write-Host "Staged $($files.Count) files at $engine"
$lines | ForEach-Object { Write-Host $_ }
