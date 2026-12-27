Get-CimInstance Win32_Process -Filter "Name='node.exe'" | Where-Object { $_.CommandLine -like '*fake-llm*' } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force; Write-Output ("killed " + $_.ProcessId) }
Start-Sleep -Seconds 1
$node = (Get-Command node -ErrorAction SilentlyContinue).Source
Start-Process -FilePath $node -ArgumentList @('C:\LOCAL\DSHA\repo\spike\tools\t77-smoke\fake-llm.js','8787','C:\LOCAL\DSHA\repo\spike\tools\t77-smoke\fake-llm.log') -WindowStyle Hidden -RedirectStandardError 'C:\LOCAL\DSHA\repo\spike\tools\t77-smoke\fake-llm.err.log'
Start-Sleep -Seconds 2
Get-Content 'C:\LOCAL\DSHA\repo\spike\tools\t77-smoke\fake-llm.err.log' -ErrorAction SilentlyContinue | Select-Object -First 5