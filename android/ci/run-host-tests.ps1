# run-host-tests.ps1 — 编译并运行全部纯 JVM Kotlin 主机侧单测
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File android/ci/run-host-tests.ps1
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$repoRoot = Split-Path -Parent $root
$sharedAssets = if ($env:DSHA_SHARED_ASSETS) { $env:DSHA_SHARED_ASSETS } else { 'C:\LOCAL\DSHA\repo' }

$JdkHome = if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\java.exe")) { $env:JAVA_HOME } else { 'C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2' }
$Kotlinc = 'C:\Users\ishan\tools\kotlinc\kotlinc\bin\kotlinc.bat'
$Platform = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platforms\android-37.2\android.jar'
$JsonJar = Join-Path $sharedAssets 'android\build\t82-test-libs\json-20250517.jar'
$ShizukuJar = Join-Path $root 'libs\shizuku\shizuku-api-13.1.5.jar'
$KotlinStdlib = 'C:\Users\ishan\tools\kotlinc\kotlinc\lib\kotlin-stdlib.jar'

$build = Join-Path $root 'build'
$out = Join-Path $build 'host-tests'
if (Test-Path $out) { Remove-Item $out -Recurse -Force }
New-Item -ItemType Directory -Force -Path $out | Out-Null

$aidlCls = "$build\aidl-classes"
$cpParts = @($JsonJar, $Platform, $ShizukuJar, $KotlinStdlib)
if (Test-Path $aidlCls) { $cpParts += $aidlCls }
$cp = $cpParts -join ';'

$srcFiles = (Get-ChildItem "$root\src" -Recurse -Filter '*.kt' | ForEach-Object { $_.FullName })
$testFiles = (Get-ChildItem "$root\test" -Recurse -Filter '*.kt' | ForEach-Object { $_.FullName })
$argsFile = Join-Path $out 'kotlinc-args.txt'
[System.IO.File]::WriteAllLines($argsFile, [string[]]($srcFiles + $testFiles), [System.Text.UTF8Encoding]::new($false))

$env:JAVA_HOME = $JdkHome
$env:PATH = "$JdkHome\bin;$env:PATH"
Write-Host "host-tests: compiling $($srcFiles.Count) src + $($testFiles.Count) test Kotlin files..."
cmd /c "`"$Kotlinc`" -jvm-target 17 -cp `"$cp`" -d `"$out`" `"@$argsFile`""
if ($LASTEXITCODE -ne 0) { throw "kotlinc failed ($LASTEXITCODE)" }

$runCpParts = @($out, $JsonJar, $KotlinStdlib, $Platform, $ShizukuJar)
if (Test-Path $aidlCls) { $runCpParts += $aidlCls }
$runCp = $runCpParts -join ';'
$suites = @(
    @{ name = 'AppNotesStoreTest'; main = 'com.dsh.shell.AppNotesStoreTest' },
    @{ name = 'CapabilityGateTest'; main = 'com.dsh.shell.CapabilityGateTest' },
    @{ name = 'EngineUiCheck'; main = 'com.dsh.shell.EngineUiCheckKt' },
    @{ name = 'EngineUpdateCheck'; main = 'com.dsh.shell.EngineUpdateCheck' },
    @{ name = 'CallRegistryTest'; main = 'com.dsh.shell.CallRegistryTest' },
    @{ name = 'HomeSyncCheck'; main = 'com.dsh.shell.HomeSyncCheck' },
    @{ name = 'PersistenceAndUpgradeCheck'; main = 'com.dsh.shell.PersistenceAndUpgradeCheck' },
    @{ name = 'BackgroundScreenTest'; main = 'com.dsh.shell.BackgroundScreenTest' },
    @{ name = 'AudioMuterCheck'; main = 'com.dsh.shell.AudioMuterCheck' },
    @{ name = 'DisplayCheck'; main = 'com.dsh.shell.DisplayCheck' },
    @{ name = 'FrshCheck'; main = 'com.dsh.shell.FrshCheck' },
    @{ name = 'M4FrAutoTest'; main = 'com.dsh.shell.trigger.M4FrAutoTest' },
    @{ name = 'PermissionMatchTest'; main = 'com.dsh.shell.PermissionMatchTest' }
)

Push-Location $repoRoot
$pass = 0; $fail = 0
try {
    foreach ($s in $suites) {
        $prevEap = $ErrorActionPreference
        $ErrorActionPreference = 'Continue'
        $txt = & "$JdkHome\bin\java.exe" -cp $runCp $s.main 2>&1
        $rc = $LASTEXITCODE
        $ErrorActionPreference = $prevEap
        $tail = ($txt | Select-Object -Last 1)
        if ($rc -eq 0) {
            $pass++
            Write-Host "[PASS] $($s.name) :: $tail"
        } else {
            $fail++
            Write-Host "[FAIL] $($s.name) (rc=$rc) :: $tail"
        }
    }
} finally {
    Pop-Location
}
Write-Host "host-tests summary: pass=$pass fail=$fail (M4SettingsEntryCheck/EntryCheck require Android Uri stub)"
if ($fail -gt 0) { exit 1 }
