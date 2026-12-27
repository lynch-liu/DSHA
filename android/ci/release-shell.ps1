# D-7 release driver: build shell.apk -> apksigner verify gate -> sha256 sidecar
# + release notes -> GitCode Releases upload (Gitee-compatible API v5).
#
# Chain (D-7 = GitCode Releases, user decision 2026-12-28; supersedes the
# GitHub variant - the repository lives on gitcode.com):
#   android/build.ps1        -> android/build/shell.apk (apksigner-signed, debug ks)
#   apksigner verify         -> signature gate (fail = no release, no upload)
#   Get-FileHash SHA256      -> <asset>.sha256 sidecar + version-notes body
#   GitCode API v5           -> create release(tag) + upload APK + upload sidecar
#
# Safety: DryRun defaults to $true (plan only, nothing leaves the machine).
# Real upload requires ALL preconditions; any missing -> explicit failure,
# never a fake success:
#   - a GitCode repo (-Repo owner/name, or parsed from a gitcode.com remote)
#   - a token with write access ($env:GITCODE_TOKEN / $env:GITCODE_PAT / -Token)
#   - the tag already pushed to that repo (this script never creates tags)
#
# NOTE: ASCII-only comments on purpose (PowerShell 5.1 reads BOM-less .ps1 as
# ANSI; CJK comment bytes can break parsing - same rule as build-split.ps1).
# Chinese release notes live in the UTF-8 template file, not in this script.
#
# Usage:
#   powershell -NoProfile -ExecutionPolicy Bypass -File android\ci\release-shell.ps1
#       -Tag v0.1.0 -Apk android\build\shell.apk            # dry-run plan
#       -Tag v0.1.0 -Apk android\build\shell.apk -Upload     # real upload
#       -Tag v0.1.0 -DualAbi                                # build then plan
param(
    [string]$Tag,                      # release tag, e.g. v0.1.0
    [string]$RepoRoot = 'C:\LOCAL\DSHA\repo',
    [string]$Repo,                     # GitCode owner/name (default: gitcode remote)
    [string]$Token,                    # default: $env:GITCODE_TOKEN / $env:GITCODE_PAT
    [string]$NotesFile,                # extra markdown appended to the notes body
    [string]$Apk,                      # prebuilt APK to release (skips build)
    [switch]$SkipBuild,                # explicit: do not invoke build.ps1
    [switch]$DualAbi,                  # build arm64-v8a + x86_64
    [switch]$Arm64Only,                # build arm64-v8a only (build.ps1 default)
    [string]$AssetName,                # default: DSHA-shell-<tag>.apk
    [string]$OutDir,                   # default: android\ci\out (gitignored)
    [switch]$DryRun,                   # default is dry-run; kept for readability
    [switch]$Upload,                   # real upload (implies DryRun=$false)
    [switch]$Prerelease,               # mark the release as prerelease
    [string]$ApiBase = 'https://gitcode.com/api/v5'
)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

$dry = -not $Upload
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
if (-not $OutDir) { $OutDir = Join-Path $ScriptDir 'out' }
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

function Fail([string]$msg) { Write-Host "::error title=release-shell::$msg"; exit 1 }
function Info([string]$msg) { Write-Host $msg }

# git helper: PS 5.1 turns native stderr into a terminating error under
# ErrorActionPreference=Stop; run git with Continue, capture stdout+code.
function GitOut([string[]]$GitArgs) {
    $old = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $out = (& git @GitArgs 2>$null | Out-String).Trim()
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $old
    }
    if ($code -ne 0) { return $null }
    return $out
}

# ---- 0. toolchain paths (same as build.ps1 / verify-split-apk.ps1) ----
$JdkHome    = 'C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2'
$BuildTools = Join-Path $env:LOCALAPPDATA 'Android\Sdk\build-tools\37.0.0'
$ApkSigner  = Join-Path $BuildTools 'apksigner.bat'
$env:JAVA_HOME = $JdkHome
$env:PATH = "$JdkHome\bin;$env:PATH"

# ---- 1. tag (must already exist; release-shell never creates tags) ----
if (-not $Tag) {
    $Tag = [string](GitOut @('-C', $RepoRoot, 'describe', '--tags', '--abbrev=0'))
    if (-not $Tag) { Fail 'no -Tag given and HEAD has no tags; pass -Tag <name> (e.g. v0.1.0)' }
}
$commit = [string](GitOut @('-C', $RepoRoot, 'rev-parse', "$Tag^{commit}"))
if (-not $commit) { Fail "tag '$Tag' not found in $RepoRoot (create/push the tag first)" }
$short = [string](GitOut @('-C', $RepoRoot, 'rev-parse', '--short', "$Tag^{commit}"))
if (-not $short) { Fail "cannot resolve short commit for '$Tag'" }

# changelog since the previous tag (or last 15 commits for the first tag)
$prevTags = [string](GitOut @('-C', $RepoRoot, 'tag', '--sort=-creatordate', '--merged', "$commit^"))
$prev = ($prevTags -split "`n" | Where-Object { $_.Trim() } | Select-Object -First 1)
if ($prev) {
    $changelog = [string](GitOut @('-C', $RepoRoot, 'log', '--format=%h %s', "$prev..$commit"))
} else {
    $changelog = [string](GitOut @('-C', $RepoRoot, 'log', '--format=%h %s', '-15', $commit))
}
if (-not $changelog) { $changelog = '(no commits)' }

# ---- 2. GitCode repo resolution ----
if (-not $Repo) {
    $origin = [string](GitOut @('-C', $RepoRoot, 'remote', 'get-url', 'origin'))
    if ($origin -match 'gitcode\.com[/:]([^/]+)/([^/]+?)(?:\.git)?$') {
        $Repo = "$($Matches[1])/$($Matches[2])"
    }
}
if ($Repo -and ($Repo -notmatch '^[^/\s]+/[^/\s]+$')) { Fail "invalid -Repo '$Repo' (expect owner/name)" }
if (-not $Repo) {
    if ($dry) {
        Info '[dry-run] no GitCode repo resolved (no -Repo, no gitcode.com remote); plan targets REPO=OWNER/REPO'
    } else {
        Fail 'no GitCode repo: pass -Repo owner/name or configure a gitcode.com remote (current remote is not GitCode)'
    }
}

# ---- 3. token resolution (never echoed) ----
if (-not $Token) { $Token = $env:GITCODE_TOKEN }
if (-not $Token) { $Token = $env:GITCODE_PAT }
$hasToken = -not [string]::IsNullOrEmpty($Token)
if (-not $hasToken) {
    if ($dry) { Info '[dry-run] no token found (GITCODE_TOKEN/GITCODE_PAT/-Token); real upload would fail here' }
    else { Fail 'no GitCode token: set GITCODE_TOKEN (or GITCODE_PAT) or pass -Token (never echoed)' }
}

# ---- 4. build (unless releasing a prebuilt APK) ----
if (-not $SkipBuild -and -not $Apk) {
    $builder = Join-Path $RepoRoot 'android\build.ps1'
    if (-not (Test-Path $builder)) { Fail "missing builder: $builder" }
    $abis = if ($DualAbi) { 'arm64-v8a+x86_64' } else { 'arm64-v8a' }
    Info "[build] android\build.ps1 -> android\build\shell.apk (abis: $abis)"
    $buildArgs = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', $builder, '-Out', 'shell.apk')
    if ($DualAbi) { $buildArgs += '-DualAbi' }
    if ($Arm64Only) { $buildArgs += '-Arm64Only' }
    & powershell @buildArgs
    if ($LASTEXITCODE -ne 0) { Fail "build.ps1 failed (exit $LASTEXITCODE)" }
    $Apk = Join-Path $RepoRoot 'android\build\shell.apk'
}
if (-not $Apk) { Fail 'no APK: pass -Apk <path> or let the script build (-SkipBuild requires -Apk)' }
if (-not (Test-Path -LiteralPath $Apk)) { Fail "APK not found: $Apk" }

if (-not $AssetName) { $AssetName = "DSHA-shell-$Tag.apk" }

# ---- 5. signature gate (build.ps1 signs; release re-verifies before upload) ----
Info "[gate] apksigner verify $Apk"
$sigRaw = & $ApkSigner verify --verbose --print-certs $Apk 2>&1 | Out-String
if ($LASTEXITCODE -ne 0) { Fail "signature gate FAILED:`n$($sigRaw.Trim())" }

# ---- 6. sha256 sidecar + size ----
$hash = (Get-FileHash -LiteralPath $Apk -Algorithm SHA256).Hash.ToLower()
$bytes = (Get-Item -LiteralPath $Apk).Length
$shaName = "$AssetName.sha256"
$shaPath = Join-Path $OutDir $shaName
[System.IO.File]::WriteAllText($shaPath, "$hash  $AssetName`r`n", [System.Text.UTF8Encoding]::new($false))

# ---- 7. release notes (UTF-8 template; Chinese lives here, not in this script) ----
$tplPath = Join-Path $ScriptDir 'release-notes-template.md'
if (-not (Test-Path $tplPath)) { Fail "missing notes template: $tplPath" }
$tpl = [System.IO.File]::ReadAllText($tplPath)
$extra = ''
if ($NotesFile) {
    if (Test-Path $NotesFile) { $extra = [System.IO.File]::ReadAllText($NotesFile) }
    else { Fail "notes file not found: $NotesFile" }
}
$sizeMB = [math]::Round($bytes / 1MB, 2)
$notes = $tpl.
    Replace('{{TAG}}', $Tag).
    Replace('{{COMMIT}}', $commit).
    Replace('{{COMMIT_SHORT}}', $short).
    Replace('{{SHA256}}', $hash).
    Replace('{{APK_NAME}}', $AssetName).
    Replace('{{BYTES}}', "$bytes").
    Replace('{{SIZE_MB}}', "$sizeMB").
    Replace('{{DATE}}', (Get-Date -Format 'yyyy-MM-dd HH:mm')).
    Replace('{{CHANGELOG}}', $changelog).
    Replace('{{EXTRA_NOTES}}', $extra)
$notesPath = Join-Path $OutDir "release-notes-$Tag.md"
[System.IO.File]::WriteAllText($notesPath, $notes, [System.Text.UTF8Encoding]::new($false))

# ---- 8. local manifest (evidence) ----
$manifest = [ordered]@{
    tag = $Tag
    commit = $commit
    assetName = $AssetName
    sha256 = $hash
    bytes = $bytes
    generatedAt = (Get-Date -Format 'o')
    mode = $(if ($dry) { 'dry-run' } else { 'upload' })
    repo = $Repo
    hasToken = $hasToken
    apkSource = $Apk
    notesFile = $notesPath
    shaSidecar = $shaPath
}
($manifest | ConvertTo-Json -Depth 4) | Set-Content (Join-Path $OutDir "release-manifest-$Tag.json") -Encoding UTF8

# ---- 9. GitCode Releases (Gitee-compatible API v5) ----
$headers = @{
    Authorization = "token $Token"
    Accept        = 'application/json'
}
function Api([string]$method, [string]$url, $body = $null, [string]$ctype = 'application/json', [int]$timeoutSec = 60) {
    $params = @{ Method = $method; Uri = $url; Headers = $headers; TimeoutSec = $timeoutSec }
    if ($ctype) { $params.ContentType = $ctype }
    if ($null -ne $body) {
        if ($body -is [byte[]]) { $params.Body = $body }
        else { $params.Body = ($body | ConvertTo-Json -Depth 6 -Compress) }
    }
    try { return Invoke-RestMethod @params } catch {
        $detail = ''
        if ($_.ErrorDetails.Message) { $detail = $_.ErrorDetails.Message }
        Fail "GitCode API $method $url failed: $($_.Exception.Message) $detail"
    }
}

# multipart/form-data upload (PS 5.1 has no -Form): attachment endpoint
function Upload-Asset([string]$url, [string]$fieldName, [string]$fileName, [byte[]]$data) {
    $boundary = "----DSHBoundary" + [System.Guid]::NewGuid().ToString('N')
    $disp = "form-data; name=`"$fieldName`"; filename=`"$fileName`""
    $head = "--$boundary`r`nContent-Disposition: $disp`r`nContent-Type: application/octet-stream`r`n`r`n"
    $tail = "`r`n--$boundary--`r`n"
    $headBytes = [System.Text.Encoding]::UTF8.GetBytes($head)
    $tailBytes = [System.Text.Encoding]::UTF8.GetBytes($tail)
    $ms = New-Object System.IO.MemoryStream
    $ms.Write($headBytes, 0, $headBytes.Length)
    $ms.Write($data, 0, $data.Length)
    $ms.Write($tailBytes, 0, $tailBytes.Length)
    $bodyBytes = $ms.ToArray()
    $params = @{
        Method = 'POST'; Uri = $url; Headers = $headers; TimeoutSec = 1800
        ContentType = "multipart/form-data; boundary=$boundary"
        Body = $bodyBytes
    }
    try { return Invoke-RestMethod @params } catch {
        $detail = ''
        if ($_.ErrorDetails.Message) { $detail = $_.ErrorDetails.Message }
        Fail "upload failed: $($_.Exception.Message) $detail"
    }
}

if ($dry) {
    $repoDisplay = if ($Repo) { $Repo } else { 'OWNER/REPO' }
    Write-Host ''
    Write-Host '=== DRY-RUN plan (nothing uploaded) ==='
    Write-Host "tag            : $Tag (commit $short)"
    Write-Host "repo           : $repoDisplay"
    Write-Host "token          : $(if ($hasToken) { 'present (never echoed)' } else { 'MISSING - upload would fail here' })"
    Write-Host "release name   : DSHA shell $Tag$(if ($Prerelease) { ' (prerelease)' } else { '' })"
    Write-Host "asset          : $AssetName ($bytes bytes, sha256 $hash)"
    Write-Host "sha sidecar    : $shaName"
    Write-Host "notes          : $notesPath ($($notes.Length) chars)"
    Write-Host "manifest       : release-manifest-$Tag.json"
    Write-Host 'planned calls  :'
    Write-Host "  GET  /repos/$repoDisplay (token access check)"
    Write-Host "  GET  /repos/$repoDisplay/git/refs/tags/$Tag (tag must exist on the remote)"
    Write-Host "  POST /repos/$repoDisplay/releases {tag_name,name,body($($notes.Length) chars),prerelease:$($Prerelease.ToString().ToLower())}"
    Write-Host "  POST /repos/$repoDisplay/releases/{id}/attachments (multipart: $AssetName, $bytes bytes)"
    Write-Host "  POST /repos/$repoDisplay/releases/{id}/attachments (multipart: $shaName, sidecar)"
    Write-Host "  GET  /repos/$repoDisplay/releases/tags/$Tag (verify 2 assets, sizes)"
    Write-Host 'artifacts written under $OutDir'
    Write-Host '=== DRY-RUN done: PASS (plan only) ==='
    exit 0
}

# real upload: precondition checks first
$repoInfo = Api 'GET' "$ApiBase/repos/$Repo"
$null = Api 'GET' "$ApiBase/repos/$Repo/git/refs/tags/$Tag"
$relBody = @{
    tag_name   = $Tag
    name       = "DSHA shell $Tag"
    body       = $notes
    prerelease = [bool]$Prerelease
}
$rel = Api 'POST' "$ApiBase/repos/$Repo/releases" $relBody
$rid = $rel.id
Write-Host "release created: id=$rid"

$apkBytes = [System.IO.File]::ReadAllBytes($Apk)
$up1 = Upload-Asset "$ApiBase/repos/$Repo/releases/$rid/attachments" 'asset' $AssetName $apkBytes
Write-Host "asset uploaded : $($up1.name) size=$($up1.size)"

$shaBytes = [System.Text.Encoding]::UTF8.GetBytes("$hash  $AssetName")
$up2 = Upload-Asset "$ApiBase/repos/$Repo/releases/$rid/attachments" 'asset' $shaName $shaBytes
Write-Host "sidecar uploaded: $($up2.name) size=$($up2.size)"

$final = Api 'GET' "$ApiBase/repos/$Repo/releases/tags/$Tag"
$names = @($final.assets | ForEach-Object { $_.name })
$apkAsset = @($final.assets | Where-Object { $_.name -eq $AssetName })[0]
$shaAsset = @($final.assets | Where-Object { $_.name -eq $shaName })[0]
# GitCode release assets are verified by presence + size (state field differs
# from GitHub's; do not require state == uploaded here).
$okApk = ($null -ne $apkAsset) -and ($apkAsset.size -eq $bytes)
$okSha = ($null -ne $shaAsset) -and ($shaAsset.size -eq $shaBytes.Length)
if (-not ($okApk -and $okSha)) { Fail "post-upload verification failed (assets on release: $($names -join ', '))" }

Write-Host "verified       : 2 assets present, apk size matches ($bytes)"
Write-Host '=== UPLOAD done: PASS ==='
