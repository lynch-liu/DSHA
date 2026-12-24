$ErrorActionPreference = 'Continue'
$node = 'C:\Users\ishan\AppData\Local\Programs\DSH NEXT\resources\runtime\x64\primary-runtime\dependencies\node\bin\node.exe'
$staging = 'C:\LOCAL\DSHA\repo\android\build\payload-staging'
$ev = 'C:\LOCAL\DSHA\repo\spike\evidence\T69-CONNECT\raw'
$env:DSH_HOME = Join-Path $staging 'files\dsh-home'
Remove-Item Env:NO_PROXY -ErrorAction SilentlyContinue
Remove-Item Env:no_proxy -ErrorAction SilentlyContinue
Set-Location $staging
Write-Output "DSH_HOME=$env:DSH_HOME cwd=$(Get-Location)"
$job = Start-Job -ScriptBlock {
    param($node, $staging)
    Set-Location $staging
    & $node 'bin\dsh.mjs' --profile dsh-mobile --host 127.0.0.1 --port 0 --no-open *> 'C:\LOCAL\DSHA\repo\spike\evidence\T69-CONNECT\raw\host-boot.log'
} -ArgumentList $node, $staging
Start-Sleep -Seconds 50
if ($job.State -eq 'Running') { Write-Output 'still running after 50s — stopping job'; Stop-Job $job; Remove-Job $job -Force } else { Write-Output "job state: $($job.State)"; Receive-Job $job; Remove-Job $job }
Write-Output '--- boot log tail ---'
Get-Content 'C:\LOCAL\DSHA\repo\spike\evidence\T69-CONNECT\raw\host-boot.log' -Tail 50
