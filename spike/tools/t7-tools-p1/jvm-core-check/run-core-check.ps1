# t7 tools-p1 — desktop JVM core check for CapabilityFileTools.kt (zero Android deps)
# usage: powershell -File run-core-check.ps1 [-Sandbox <dir>]
param(
    [string]$Sandbox = "C:\LOCAL\DSHA\work\t7\corecheck-sandbox"
)
$ErrorActionPreference = "Stop"
$Repo = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$Jdk   = "C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2"
$Kotlinc = "C:\Users\ishan\tools\kotlinc\kotlinc\bin\kotlinc.bat"
$Stdlib = "C:\Users\ishan\tools\kotlinc\kotlinc\lib\kotlin-stdlib.jar"
$Out = Join-Path ([System.IO.Path]::GetTempPath()) "t7-core-check-out"
$env:JAVA_HOME = $Jdk
$env:PATH = "$Jdk\bin;$env:PATH"
$env:JAVA_TOOL_OPTIONS = "-Dfile.encoding=UTF-8"
New-Item -ItemType Directory -Force -Path $Out | Out-Null
& $Kotlinc -jvm-target 17 -d $Out
    (Join-Path $Repo "android\src\com\dsh\shell\CapabilityFileTools.kt")
    (Join-Path $PSScriptRoot "CoreCheck.kt")
if ($LASTEXITCODE -ne 0) { throw "kotlinc failed" }
& java "-Dfile.encoding=UTF-8" -cp "$Out;$Stdlib" com.dsh.shell.CoreCheckKt $Sandbox
if ($LASTEXITCODE -ne 0) { throw "core check failed" }