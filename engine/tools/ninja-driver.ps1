#Requires -Version 5.1
# ninja-driver.ps1 — T001 构建执行器（Windows 构建机专用）
#
# 为什么不用 ninja 直接跑：CMake 自带 ninja 1.10.2 与 ninja 1.13.2 在本机构建
# 机上对 gyp 生成的 ACTION/cc 命令存在子进程挂起（CreateProcess 后永久等待，
# 已用最小 ninja 文件复现：cmd /c echo 规则同样挂起；同一命令行经 cmd /c
# 直接执行正常）。故构建脚本改为：ninja -t commands 导出全部命令，逐条经
# PowerShell 进程外执行（等价语义：同样的 argv、同样的工作目录与 PATH）。
#
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File ninja-driver.ps1
# 环境变量：
#   CMD_FILE  ninja -t commands 导出文件（必需）
#   BUILD_DIR 构建根目录（out/Release 的上级，即 node-src；必需）
#   LOG       驱动日志（默认 <脚本目录>/ninja-driver.log）
#   MAX_FAIL  连续失败上限（默认 50，达到即中止，避免坏命令雪崩）
param(
  [string]$CmdFile = $env:CMD_FILE,
  [string]$BuildDir = $env:BUILD_DIR,
  [string]$Log = $env:LOG
)
$ErrorActionPreference = 'Continue'
if (-not $CmdFile -or -not $BuildDir) { Write-Error 'CMD_FILE and BUILD_DIR required (env or params)'; exit 2 }
if (-not $Log) { $Log = Join-Path $PSScriptRoot 'ninja-driver.log' }

# PATH：MinGW 主机工具（c++/gcc/ar）+ Git usr/bin（sh）+ NDK bin（readelf/nm）
# 注意：Git usr/bin 的 cygwin 工具（touch/rm/cp）在本机构建机上信号管道被拒
# （Win32 error 5），故 touch 由本脚本处理、rm/cp 改写为 cmd 等价命令。
$env:PATH = 'C:\LOCAL\DSHA\.build\mingw64\bin;C:\Program Files\Git\usr\bin;C:\Android\ndk\android-ndk-r30\toolchains\llvm\prebuilt\windows-x86_64\bin;' + $env:PATH
$env:SHIM_CLANG_REAL = 'C:\Android\ndk\android-ndk-r30\toolchains\llvm\prebuilt\windows-x86_64\bin\clang.exe'
$env:SHIM_CLANGXX_REAL = 'C:\Android\ndk\android-ndk-r30\toolchains\llvm\prebuilt\windows-x86_64\bin\clang++.exe'

$build = Join-Path $BuildDir 'out\Release'
Set-Location $build

function Parse-Args([string]$s) {
  $list = @(); $cur = ''; $inQ = $false; $inS = $false
  for ($i = 0; $i -lt $s.Length; $i++) {
    $c = $s[$i]
    if ($inQ) { if ($c -eq '"') { $inQ = $false } else { $cur += $c } }
    elseif ($inS) { if ($c -eq "'") { $inS = $false } else { $cur += $c } }
    elseif ($c -eq '"') { $inQ = $true }
    elseif ($c -eq "'") { $inS = $true }
    elseif ($c -eq ' ') { if ($cur -ne '') { $list += $cur; $cur = '' } }
    else { $cur += $c }
  }
  if ($cur -ne '') { $list += $cur }
  return $list
}

$lines = Get-Content $CmdFile
$total = $lines.Count
$ran = 0; $skipped = 0; $failed = 0; $consec = 0
$FailFile = "$Log.failed"
Set-Content -Path $FailFile -Value "" -Encoding Ascii
Set-Content -Path $Log -Value "ninja-driver: $total commands (cmd file: $CmdFile)"
$sw = [Diagnostics.Stopwatch]::StartNew()
for ($i = 0; $i -lt $total; $i++) {
  $oline = $lines[$i].TrimEnd()
  # 剥掉导出文件里混入的 BOM/乱码前缀（UTF-16 导出残留）
  $oline = $oline -replace '^[^\x20-\x7e]+', ''
  if (-not $oline) { continue }
  # MinGW host 编译命令补 -DUNICODE -D_UNICODE：winnt.h 无 UNICODE 时把
  # GetModuleHandle 映射为 GetModuleHandleA（LPCSTR），V8 platform-win32.cc
  # 传宽字符字面量编不过（命令层补丁，源码不动）。
  if ($oline -match 'obj\.host' -and $oline -match 'mingw64\\bin\\(c|c\+\+)\.exe' -and $oline -notmatch 'UNICODE') {
    $oline = $oline -replace '(\.build\\mingw64\\bin\\(?:c|c\+\+)\.exe) (-MMD)', '$1 -DUNICODE -D_UNICODE $2'
  }
  $cmd = $oline -replace '\\\\', '\'
  # MinGW ar 不认 thin archive 的 T 标志（静默忽略 → 空归档），换成普通归档
  $cmd = $cmd -replace 'ar rcsT ', 'ar rcs '
  $outf = $null
  if ($oline -match ' -> ') { $outf = ($oline -split ' -> ')[-1].Trim() }
  if ($outf -and (Test-Path (Join-Path $build $outf))) { $skipped++; $consec = 0; continue }
  # 编译命令：-o 产物已存在则跳过（ninja 语义）
  if ($cmd -match '(?:^|\s)-o (\S+)$') {
    $out2 = $Matches[1]
    if (Test-Path (Join-Path $build $out2)) { $skipped++; $consec = 0; continue }
  }
  $handled = $false
  if ($cmd -match '^touch (.+)$') {
    $tf = $Matches[1].Trim()
    if (Test-Path $tf) { (Get-Item $tf).LastWriteTime = Get-Date } else { New-Item -ItemType File -Path $tf -Force | Out-Null }
    $handled = $true
  }
  if (-not $handled -and $cmd -match '^sh -c "') {
    # solink_module：gyp 的 [ ]/cmp/mv POSIX 语法 cmd 无法解析；提取链接
    # 命令直接执行，TOC（SONAME + 动态符号）由本脚本用 NDK readelf/nm 生成。
    $inner = $cmd.Substring(7).TrimEnd('"')
    $link = $null
    if ($inner -match 'then (.+?) -shared') { $link = $Matches[1].Trim() }
    elseif ($inner -match '^(.+?) -shared') { $link = $Matches[1].Trim() }
    if ($link) {
      $linkArgs = ($inner -replace [regex]::Escape($link), '').Trim()
      $argv = @(Parse-Args ($link + $linkArgs))
      $outStr = (& $argv[0] @($argv | Select-Object -Skip 1) 2>&1 | Out-String)
      $rc = $LASTEXITCODE
      if ($rc -ne 0) {
        $failed++; $consec++
        Add-Content $Log "FAIL[$i] link rc=$rc : $(@($argv | Select-Object -Skip 1 | Select-Object -First 5) -join ' ')"
        Add-Content $Log $outStr
      } else {
        $readelf = 'C:\Android\ndk\android-ndk-r30\toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe'
        $nm = 'C:\Android\ndk\android-ndk-r30\toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-nm.exe'
        $tocLines = @()
        $tocLines += (& $readelf -d 'lib\libnode.so' | Select-String 'SONAME').Line
        $tocLines += (& $nm -gD -f p 'lib\libnode.so' | ForEach-Object { ($_ -split ' ', 2)[0..1] -join ' ' })
        Set-Content -Path 'lib\libnode.so.TOC' -Value ($tocLines -join "`r`n") -Encoding Ascii
        Add-Content $Log "OK[$i] linked libnode.so + TOC"
      }
      $ran++; $consec = 0
      continue
    }
  }
  if ($handled) { $ran++; $consec = 0; continue }
  if (-not $handled -and $cmd -match '(?:^|\s)-MF (\S+\.o\.d)') {
    # ninja 隐式建目录；驱动逐条执行时需显式创建 .o/.d 所在目录
    $depDir = Split-Path $Matches[1] -Parent
    if ($depDir -and -not (Test-Path $depDir)) { New-Item -ItemType Directory -Path $depDir -Force | Out-Null }
  }
  if ($cmd -notmatch '[&|;]') {
    $argv = @(Parse-Args $cmd)
    if ($argv.Count -gt 0 -and $argv[0] -match '\.exe$') {
      $outStr = (& $argv[0] @($argv | Select-Object -Skip 1) 2>&1 | Out-String)
      $rc = $LASTEXITCODE
      if ($rc -ne 0) {
        $failed++; $consec++
        Add-Content $Log "FAIL[$i] rc=$rc : $($cmd.Substring(0, [Math]::Min(180, $cmd.Length)))"
        Add-Content $Log $outStr
        Add-Content $FailFile $oline
      } else { $consec = 0 }
      $ran++
      continue
    }
  }
  # 兜底：cmd /c（rm -f / cp 改写为 cmd 等价；Git cygwin 工具信号管道被拒）
  $cmd = $cmd -replace 'rm -f (\S+)', 'if exist $1 del /q $1'
  $cmd = $cmd -replace '(^| )cp ', '$1copy /y '
  $bat = Join-Path $env:TEMP 'dsh-ninja-cmd.bat'
  Set-Content -Path $bat -Value $cmd -Encoding Ascii
  cmd /c "`"$bat`"" 2>&1 | Out-Null
  $rc = $LASTEXITCODE
  if ($rc -ne 0) {
    $failed++; $consec++
    Add-Content $Log "FAIL[$i] bat rc=$rc : $($cmd.Substring(0, [Math]::Min(180, $cmd.Length)))"
    Add-Content $FailFile $oline
  } else { $consec = 0 }
  $ran++
  if (($i + 1) % 200 -eq 0) {
    Add-Content $Log "progress $($i+1)/$total ran=$ran skip=$skipped fail=$failed elapsed=$([int]$sw.Elapsed.TotalSeconds)s"
  }
  $maxFail = 200
  if ($env:MAX_FAIL) { $maxFail = [int]$env:MAX_FAIL }
  if ($consec -ge $maxFail) {
    Add-Content $Log "ABORT: $consec consecutive failures (last index $i)"
    Write-Output "ABORT: $consec consecutive failures"
    exit 1
  }
}
Add-Content $Log "DONE total=$total ran=$ran skipped=$skipped failed=$failed elapsed=$([int]$sw.Elapsed.TotalSeconds)s"
Write-Output "DONE total=$total ran=$ran skipped=$skipped failed=$failed elapsed=$([int]$sw.Elapsed.TotalSeconds)s"
