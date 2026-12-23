# t39 / T001-X64-REPRO - step [4/4] run separately, byte-for-byte the same argument set as
# engine/build-libnode.sh line 211-214, with ONLY -EvidenceDir and -Output re-pointed into
# this card (the scripted defaults would write into spike/evidence/T001-X64/hello-addon and
# engine/tools/hello-addon/hello-addon-x86_64.so, i.e. another card's committed/in-flight
# artifacts). ASCII-only (PS 5.1 ANSI-decoding trap).
# Run: powershell -NoProfile -ExecutionPolicy Bypass -File tools\run-addon-step.ps1
$ErrorActionPreference = 'Stop'
$Repo = 'C:\LOCAL\DSHA\repo'
$Pre = 'C:\LOCAL\DSHA\repo\out\T001-X64-REPRO\prebuilts\x86_64'
$Ndk = 'C:\Android\ndk\android-ndk-r30'
$Scr = 'C:\LOCAL\DSHA\repo\out\T001-X64-REPRO'
$Out = Join-Path $Scr 'hello-addon-x86_64.repro.so'
$Ev = Join-Path $Repo 'spike\evidence\T001-X64-REPRO\hello-addon'
$SoStdout = Join-Path $Scr 'addon-stdout.txt'
$SoStderr = Join-Path $Scr 'addon-stderr.txt'
New-Item -ItemType Directory -Force -Path $Ev | Out-Null
$lines = @()
$lines += '# t39 step [4/4] hello-addon, replayed against the freshly rebuilt staged tree'
$lines += ('# started=' + (Get-Date).ToString('yyyy-MM-dd HH:mm:ss'))
$lines += '# command=powershell -NoProfile -ExecutionPolicy Bypass -File engine/tools/hello-addon/build-addon.ps1 -RepoRoot ... -Prebuilts out/T001-X64-REPRO/prebuilts/x86_64 -ABI x86_64 -Output out/T001-X64-REPRO/hello-addon-x86_64.repro.so -NdkBin C:\Android\ndk\android-ndk-r30\toolchains\llvm\prebuilt\windows-x86_64\bin -EvidenceDir spike/evidence/T001-X64-REPRO/hello-addon'
Set-Content -LiteralPath $SoStdout -Value $lines -Encoding ASCII
$t0 = Get-Date
Set-Location $Repo
# Start-Process (not `*>>`): PS 5.1 `*>>` writes UTF-16LE and wraps native stderr in
# ErrorRecord text, which would corrupt a raw-evidence file.
$p = Start-Process -FilePath 'C:\WINDOWS\System32\WindowsPowerShell\v1.0\powershell.exe' `
  -ArgumentList @('-NoProfile','-ExecutionPolicy','Bypass','-File',
    "$Repo\engine\tools\hello-addon\build-addon.ps1",
    '-RepoRoot', $Repo, '-Prebuilts', $Pre, '-ABI', 'x86_64', '-Output', $Out,
    '-NdkBin', "$Ndk\toolchains\llvm\prebuilt\windows-x86_64\bin", '-EvidenceDir', $Ev) `
  -NoNewWindow -Wait -PassThru `
  -RedirectStandardOutput $SoStdout -RedirectStandardError $SoStderr
$rc = $p.ExitCode
Add-Content -LiteralPath $SoStdout -Value ('# exit_code=' + $rc + ' wall_seconds=' + [int]((Get-Date) - $t0).TotalSeconds) -Encoding ASCII
Write-Output ('ADDON_DONE rc=' + $rc)
exit $rc
