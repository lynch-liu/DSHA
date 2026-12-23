# T101-PREP · dsh-mobile profile 主机侧装载验证（重放脚本）
# 在 Windows 主机上重建 test-home 并跑 dsh --dump-config + verify-dump.mjs。
# 前提：C:\LOCAL\DSHA\dsh-src 已 pnpm install 且 apps/cli/lib/bin.js 已构建（S-1a 产物）。
# 注意：这是主机侧静态组合验证，不是安卓实测。
# 用法：./run-dump.ps1 [-Tag <suffix>]；带 Tag 时产物写 dump-config.<Tag>.out 等，
# 不覆盖 t7 归档的 无后缀原件（证据纪律：复跑写新文件名）。
# 实现注：命令行先拼成变量再 `cmd /c $cmd`（内联长插值在 PS5 脚本文件里偶发
# LASTEXITCODE 丢失，实测该形态稳定；cmd 重定向保 UTF-8 原始字节，PowerShell
# 5 的 `>` 会写成 UTF-16）。
param([string]$Tag = '')
$ErrorActionPreference = 'Stop'
$suffix = if ($Tag) { ".$Tag" } else { '' }
$node = 'C:\Users\ishan\.dsh\dsh-runtimes\dsh-next-primary-runtime\dependencies\node\bin\node.exe'  # v24.22.3
$repo = 'C:\LOCAL\DSHA\repo'
$d    = "$repo\spike\evidence\T101-prep"

# 1) 重建测试 home（migrateCuaBundle 可能改写 profile manifest，故用副本不碰仓库原件）
Remove-Item "$d\test-home" -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path "$d\test-home\profiles" | Out-Null
Copy-Item "$repo\files\dsh-home\profiles\dsh-mobile" "$d\test-home\profiles\dsh-mobile" -Recurse
New-Item -ItemType Directory -Force -Path "$d\test-home\profiles\dsh-mobile\node_modules\@deepseek-ai" | Out-Null
New-Item -ItemType Junction -Path "$d\test-home\profiles\dsh-mobile\node_modules\@deepseek-ai\dsh-mobile" `
  -Target "$repo\files\bundles\dsh-mobile" | Out-Null

# 2) 装载 + dump
$dumpCmd = "set DSH_HOME=$d\test-home&& $node C:\LOCAL\DSHA\dsh-src\apps\cli\lib\bin.js --profile dsh-mobile --dump-config > $d\dump-config$suffix.out 2> $d\dump-config$suffix.err"
cmd /c $dumpCmd
if ($LASTEXITCODE -ne 0) { throw "dump-config exit=$LASTEXITCODE" }

# 3) 断言 overlay 目标行终态 + preset GAP 断言（node 路径无空格，不加引号）
$verifyCmd = "$node $d\verify-dump.mjs $d\dump-config$suffix.out > $d\verify-dump$suffix.out 2>&1"
cmd /c $verifyCmd
Get-Content "$d\verify-dump$suffix.out" | Select-String 'RESULT|BAD|MISSING'
exit $LASTEXITCODE
