# cross-check-run.ps1 — 跨件跑次一致性检查器（t35，第九向量）
#
# 背景：工具链此前八个向量（哈希可解析 / file:line 可反查 / 控制字符 / 声称类型 /
# 缩写哈希 / 反引号转义 / 扫描集钉 tracked / negative 显式豁免）各自只查一面，
# **没有一个检查「两份入库件互相矛盾」**。t34 就是栽在这：BOARD-CHECK  run-registry  跑次表
# 写 506/4、等式断言 532，而同轮 AUDIT-refs 报告头是 535/508/5——报告与跑次表
# 来自不同时刻的自引用扫描集，矛盾静默入库。
#
# 本脚本（只读、无写入、无参数即可跑）断言：BOARD-CHECK/README.md  run-registry  **最新一行**
# 数据行 与 AUDIT-refs/README.md 头部计数逐项相等：
#   files / refs / hex / PASS / FAIL / nonRepo / negative
# 全部相等 → 打印 CROSSCHECK=OK，exit 0；任一项不等 → 逐行列出两侧值，exit 1。
#
# 用法：powershell.exe -NoProfile -ExecutionPolicy Bypass -File cross-check-run.ps1
#       加 -SelfTest 在内存里翻转一个数（证明 mismatch 路径），不写任何文件。

param([switch]$SelfTest)

$ErrorActionPreference = 'Stop'
$repoRoot = [System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..\..'))
$boardReadme = Join-Path $repoRoot 'spike/evidence/BOARD-CHECK/README.md'
$auditReadme = Join-Path $repoRoot 'spike/evidence/AUDIT-refs/README.md'

if (-not (Test-Path $boardReadme)) { Write-Error "missing $boardReadme"; exit 2 }
if (-not (Test-Path $auditReadme)) { Write-Error "missing $auditReadme"; exit 2 }

# --- 侧 A：BOARD-CHECK  run-registry  最新数据行（形如 | **tXX ... | tracked ... | 321 | 480 | 535 | 508 | 0 | 22 | 5 | ... |）---
$boardLines = [System.IO.File]::ReadAllLines($boardReadme)
$dataRows = @($boardLines | Where-Object { $_ -match '^\|\s*\*\*' })
if ($dataRows.Count -eq 0) { Write-Error 'BOARD-CHECK: no data row found in run registry'; exit 2 }
$latest = $dataRows[-1]
$cols = ($latest -split '\|') | ForEach-Object { $_.Trim() }
$expect = [ordered]@{
  files    = [int]($cols[3] -replace '\*','')
  refs     = [int]($cols[4] -replace '\*','')
  hex      = [int]($cols[5] -replace '\*','')
  PASS     = [int]($cols[6] -replace '\*','')
  FAIL     = [int]($cols[7] -replace '\*','')
  nonRepo  = [int]($cols[8] -replace '\*','')
  negative = [int]($cols[9] -replace '\*','')
}
$boardHead = "BOARD-CHECK  run-registry  latest row: $latest"

# --- 侧 B：AUDIT-refs 报告头（Scanned files: N; path refs: M; hex claims: H = PASS P / FAIL F + non-repo: X + negative: Y）---
$auditText = [System.IO.File]::ReadAllText($auditReadme)
$actual = [ordered]@{}
if ($auditText -match 'Scanned files:\s*(\d+);\s*path refs:\s*(\d+)') {
  $actual['files'] = [int]$Matches[1]; $actual['refs'] = [int]$Matches[2]
} else { Write-Error 'AUDIT-refs: header "Scanned files/path refs" not found'; exit 2 }
if ($auditText -match 'hex claims 7-40:\s*(\d+)\s*=\s*PASS\s*(\d+)\s*/\s*FAIL\s*(\d+)') {
  $actual['hex'] = [int]$Matches[1]; $actual['PASS'] = [int]$Matches[2]; $actual['FAIL'] = [int]$Matches[3]
} else { Write-Error 'AUDIT-refs: header hex claims line not found'; exit 2 }
if ($auditText -match 'non-repo claims[^:]*:\s*(\d+)') { $actual['nonRepo'] = [int]$Matches[1] }
else { Write-Error 'AUDIT-refs: non-repo claims count not found'; exit 2 }
if ($auditText -match 'negative \(registered historical warning\):\s*(\d+)') { $actual['negative'] = [int]$Matches[1] }
else { Write-Error 'AUDIT-refs: negative count not found'; exit 2 }

# --- SelfTest：内存翻转 hex，证明 mismatch 路径可达 ---
if ($SelfTest) {
  $actual['hex'] = $actual['hex'] + 1   # 只改内存，不落盘
  Write-Host "SelfTest: flipped hex $($expect['hex']) -> $($actual['hex']) (in memory only)"
}

# --- 比对 ---
$mismatches = @()
foreach ($key in $expect.Keys) {
  if ($actual.Contains($key) -and $actual[$key] -ne $expect[$key]) {
    $mismatches += "$key : board=$($expect[$key]) audit=$($actual[$key])"
  }
}
if ($mismatches.Count -gt 0) {
  Write-Host "CROSSCHECK=FAIL"
  Write-Host $boardHead
  foreach ($m in $mismatches) { Write-Host "  mismatch  $m" }
  Write-Host '  (board side = BOARD-CHECK  run-registry  latest row; audit side = AUDIT-refs report header)'
  exit 1
}
Write-Host 'CROSSCHECK=OK'
Write-Host $boardHead
foreach ($key in $expect.Keys) { Write-Host "  $key = $($expect[$key])" }
exit 0
