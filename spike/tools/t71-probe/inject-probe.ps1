# t71 探针注入器（唯一注入入口；android/build.ps1 -ProbeT71 也调它）。
# 口径：
#   - 只动载荷树（build 产物），不动 js/patches/、不动仓库载荷层源文件；
#   - 默认先复刻 build.ps1 的「先删后拷」repo 载荷层，使主机复跑树 == 出包树；
#   - -Revert 精确还原（入口从 .orig-t71 备份还原、探针包删除、home 补丁只剥离注入块）。
param(
    [string]$PayloadDir = (Join-Path (Split-Path -Parent (Split-Path -Parent (Split-Path -Parent $PSScriptRoot))) "android\build\payload-staging"),
    [switch]$Revert,
    [switch]$NoSync
)
$ErrorActionPreference = "Stop"
$here = $PSScriptRoot
$repo = Split-Path -Parent (Split-Path -Parent (Split-Path -Parent $here))
$marker = Join-Path $PayloadDir ".probe-t71.json"
$probePkgDst = Join-Path $PayloadDir "node_modules\@dsh-android\probe-t71"
$entryDst = Join-Path $PayloadDir "bin\dsh.mjs"
$entryBak = "$entryDst.orig-t71"
$homePatch = Join-Path $PayloadDir "files\dsh-home\cordis.patch.yml"
$beginMark = "# >>> t71-probe inject (inject-probe.ps1) >>>"
$endMark = "# <<< t71-probe inject <<<"

function Log($m) { Write-Host "[t71-inject] $m" }

if (-not (Test-Path -LiteralPath $PayloadDir)) { throw "payload dir missing: $PayloadDir" }

if ($Revert) {
    if (Test-Path -LiteralPath $entryBak) {
        Move-Item -LiteralPath $entryBak $entryDst -Force
        Log "restored entry from backup"
    } else { Log "no entry backup (entry was untouched)" }
    if (Test-Path -LiteralPath $probePkgDst) {
        Remove-Item -LiteralPath $probePkgDst -Recurse -Force
        Log "removed probe package"
    }
    if (Test-Path -LiteralPath $homePatch) {
        # 显式 UTF8 读、无 BOM 写：PS5.1 的 Get-Content 默认按 ANSI 解码无 BOM 的 UTF-8，
        # 中文注释的尾字节会吞掉换行符（实测把 "- insert:" 并进注释行 → 补丁被当成 patch）。
        $lines = @(([System.IO.File]::ReadAllText($homePatch, [System.Text.Encoding]::UTF8)) -split "`r?`n" | Where-Object { $_ -ne "" })
        $kept = @()
        $skip = $false
        foreach ($l in $lines) {
            if ($l -eq $beginMark) { $skip = $true; continue }
            if ($l -eq $endMark) { $skip = $false; continue }
            if (-not $skip) { $kept += $l }
        }
        $real = @($kept | Where-Object { $_.Trim() -ne "" -and -not $_.Trim().StartsWith("#") })
        if ($real.Count -eq 0) {
            Remove-Item -LiteralPath $homePatch -Force
            Log "removed home patch layer (contained only the injected block)"
        } else {
            [System.IO.File]::WriteAllText($homePatch, (($kept -join "`r`n") + "`r`n"), (New-Object System.Text.UTF8Encoding($false)))
            Log "stripped injected block, kept $($real.Count) original rows"
        }
    }
    if (Test-Path -LiteralPath $marker) { Remove-Item -LiteralPath $marker -Force }
    Log "revert done"
    return
}

# 1) 复刻 build.ps1 的载荷层口径（先删后拷），保证主机复跑树与出包树一致
if (-not $NoSync) {
    foreach ($rel in @("files\bundles\dsh-mobile", "files\dsh-home")) {
        $src = Join-Path $repo $rel
        $dst = Join-Path $PayloadDir $rel
        if (-not (Test-Path -LiteralPath $src)) { throw "missing repo layer: $src" }
        if (Test-Path -LiteralPath $dst) { Remove-Item -LiteralPath $dst -Recurse -Force }
        Copy-Item -LiteralPath $src -Destination $dst -Recurse -Force
        Log "synced layer $rel"
    }
}

# 2) 探针插件包（node_modules 下的载荷内插件，与 plugin-device 同层）
$probePkgSrc = Join-Path $here "probe-t71"
if (-not (Test-Path -LiteralPath $probePkgSrc)) { throw "missing probe package: $probePkgSrc" }
if (Test-Path -LiteralPath $probePkgDst) { Remove-Item -LiteralPath $probePkgDst -Recurse -Force }
New-Item -ItemType Directory -Force -Path (Split-Path -Parent $probePkgDst) | Out-Null
Copy-Item -LiteralPath $probePkgSrc -Destination $probePkgDst -Recurse -Force
Log "installed probe package -> $probePkgDst"

# 3) home 补丁层（$DSH_HOME/cordis.patch.yml，组合序最高层；只 insert 观察件）
$srcPatch = Join-Path $here "home-cordis.patch.yml"
# 同上：显式按 UTF-8 读模板，避免 ANSI 解码把中文注释与换行搅在一起。
$block = @($beginMark) + @(([System.IO.File]::ReadAllText($srcPatch, [System.Text.Encoding]::UTF8)) -split "`r?`n" | Where-Object { $_ -ne "" }) + @($endMark)
$existed = Test-Path -LiteralPath $homePatch
$lines = @()
if ($existed) { $lines = @(([System.IO.File]::ReadAllText($homePatch, [System.Text.Encoding]::UTF8)) -split "`r?`n" | Where-Object { $_ -ne $beginMark -and $_ -ne $endMark -and $_ -ne "" }) }
[System.IO.File]::WriteAllText($homePatch, (($lines + $block -join "`r`n") + "`r`n"), (New-Object System.Text.UTF8Encoding($false)))
Log "home patch layer: $homePatch (preexisting=$existed, injected $($block.Count) lines)"

# 4) 入口替身（保留 ARGV 行口径，另加 try/catch + 进程级 handler + 第二通道落盘）
if (-not (Test-Path -LiteralPath $entryDst)) { throw "missing entry: $entryDst" }
if (-not (Test-Path -LiteralPath $entryBak)) {
    Copy-Item -LiteralPath $entryDst $entryBak -Force
    Log "backed up entry -> $entryBak"
}
Copy-Item -LiteralPath (Join-Path $here "dsh-entry.t71.mjs") $entryDst -Force
Log "installed probe entry (sha $((Get-FileHash $entryDst -Algorithm SHA256).Hash.Substring(0,16)))"

$head = (& git -C $repo rev-parse --short HEAD) -join ""
[pscustomobject]@{
    task = "t71"
    injectedAt = (Get-Date).ToString("o")
    payloadDir = $PayloadDir
    repoHead = $head
    entryBackupSha256 = (Get-FileHash $entryBak -Algorithm SHA256).Hash.ToLower()
    probePackageSha256 = (Get-FileHash (Join-Path $probePkgDst "index.js") -Algorithm SHA256).Hash.ToLower()
    homePatchCreated = -not $existed
} | ConvertTo-Json | Set-Content -LiteralPath $marker -Encoding utf8
Log "marker -> $marker"
Log "inject done"
