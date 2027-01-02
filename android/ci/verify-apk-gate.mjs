#!/usr/bin/env node
// verify-apk-gate.mjs — APK 产物级硬门禁（出包后、装机前必跑）
// Usage: node android/ci/verify-apk-gate.mjs <path-to-apk>
import fs from 'node:fs'
import path from 'node:path'
import { execFileSync } from 'node:child_process'

const apkPath = process.argv[2]
if (!apkPath || !fs.existsSync(apkPath)) {
  console.error(`Usage: node android/ci/verify-apk-gate.mjs <apk-path>\nMissing APK: ${apkPath ?? '(none)'}`)
  process.exit(2)
}

const EXPECTED_PROOT_SHA = '897ab31c6e0339c44a7126315745a067b15c31fd34a7bf6b96b076b2f82cd2e8'
const EXPECTED_TALLOC_SHA = '731d7dfea891ea02c48bb3fe837e95990f0038af59c0e3aacc96bcda9c35feef'

// 用 PowerShell + .NET ZipFile 做流式只读检查（零临时解压、支持 Zip64、Windows 原生零依赖）
const psScript = `
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$apkPath = $env:DSHA_GATE_APK
$expectedProot = '${EXPECTED_PROOT_SHA}'
$expectedTalloc = '${EXPECTED_TALLOC_SHA}'

$results = New-Object System.Collections.Generic.List[object]
function Add-Check($id, $ok, $detail) {
    $results.Add([ordered]@{ id = $id; ok = [bool]$ok; detail = [string]$detail }) | Out-Null
}
function Read-EntryBytes($entry) {
    $s = $entry.Open()
    $ms = New-Object System.IO.MemoryStream
    try { $s.CopyTo($ms); return $ms.ToArray() } finally { $s.Dispose(); $ms.Dispose() }
}
function Read-EntryText($entry) {
    $s = $entry.Open()
    $sr = New-Object System.IO.StreamReader($s, [System.Text.Encoding]::UTF8)
    try { return $sr.ReadToEnd() } finally { $sr.Dispose(); $s.Dispose() }
}
function Sha256-Bytes($bytes) {
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try { return ([System.BitConverter]::ToString($sha.ComputeHash($bytes))).Replace('-', '').ToLower() } finally { $sha.Dispose() }
}

$zip = [System.IO.Compression.ZipFile]::OpenRead($apkPath)
try {
    $byName = @{}
    foreach ($e in $zip.Entries) { $byName[$e.FullName] = $e }

    # 1) Native libs (t43 libdsh_flock.so + ELF e_machine check across ALL lib/*/*.so)
    foreach ($lib in @('libdshshell.so','libnode.so','libc++_shared.so','libdsh_flock.so','libbili_node.so')) {
        $k = "lib/arm64-v8a/$lib"
        Add-Check "LIB-$lib" ($byName.ContainsKey($k) -and $byName[$k].Length -gt 0) $(if ($byName.ContainsKey($k)) { "$($byName[$k].Length)B" } else { 'missing' })
    }
    $soEntries = @($zip.Entries | Where-Object { $_.FullName -like 'lib/*/*.so' })
    foreach ($se in $soEntries) {
        $parts = $se.FullName.Split('/')
        if ($parts.Length -lt 3) { continue }
        $abi = $parts[1]
        $expected = if ($abi -eq 'arm64-v8a') { 0x00B7 } elseif ($abi -eq 'x86_64') { 0x003E } else { $null }
        if ($null -eq $expected) { continue }
        $s = $se.Open()
        try {
            $hdr = New-Object byte[] 20
            $n = $s.Read($hdr, 0, 20)
            $isElf = $n -ge 20 -and $hdr[0] -eq 0x7F -and $hdr[1] -eq 0x45 -and $hdr[2] -eq 0x4C -and $hdr[3] -eq 0x46
            $machine = if ($isElf) { [BitConverter]::ToUInt16($hdr, 18) } else { -1 }
            Add-Check "ELF-$($se.FullName)" ($isElf -and $machine -eq $expected) ("e_machine=0x{0:X4} expected=0x{1:X4}" -f $machine, $expected)
        } finally { $s.Dispose() }
    }

    # 2) classes.dex 关键类与接线标记
    $dexEntry = $byName['classes.dex']
    if ($dexEntry) {
        $dexText = [System.Text.Encoding]::GetEncoding('iso-8859-1').GetString((Read-EntryBytes $dexEntry))
        foreach ($cls in @(
            'Lcom/dsh/shell/PluginAssetCompat;',
            'Lcom/dsh/shell/LanLoopbackRelay;',
            'Lcom/dsh/shell/LoopbackPort;',
            'Lcom/dsh/shell/ProfilePatchMerge;',
            'Lcom/dsh/shell/DeepLink;',
            'Lcom/dsh/shell/SettingsActivity;',
            'Lcom/dsh/shell/ConfigViewerActivity;',
            'Lcom/dsh/shell/FloatingBallService;',
            'Lcom/dsh/shell/DshWidgetProvider;',
            'Lcom/dsh/shell/Shortcuts;',
            'Lcom/dsh/shell/EngineUpdater;',
            'Lcom/dsh/shell/AppNotesStore;',
            'Lcom/dsh/shell/ProotRuntime;',
            'Lcom/dsh/shell/trigger/TriggerHub;'
        )) {
            $name = ($cls -replace '^.*/|;$','')
            Add-Check "DEX-$name" $dexText.Contains($cls) $cls
        }
        Add-Check 'DEX-T83-CSP' $dexText.Contains("img-src 'self' data: blob: https:") 'img-src allows https:'
        Add-Check 'DEX-T83-COMPAT' $dexText.Contains('account-stream unwrap') 'interceptBundle marker'
        Add-Check 'DEX-T4-BR' $dexText.Contains('Content-Encoding') '.br Content-Encoding marker'
    } else {
        Add-Check 'DEX-EXISTS' $false 'classes.dex missing'
    }

    # 3) proot assets sha256 (严禁坏件 297800B 混入)
    $prootE = $byName['assets/engine/proot/proot_dynamic']
    if ($prootE) {
        $h = Sha256-Bytes (Read-EntryBytes $prootE)
        Add-Check 'PROOT-BIN-SHA' ($h -eq $expectedProot) "len=$($prootE.Length) sha256=$h"
    } else { Add-Check 'PROOT-BIN-SHA' $false 'missing' }

    $tallocE = $byName['assets/engine/proot/libtalloc.so']
    if ($tallocE) {
        $h = Sha256-Bytes (Read-EntryBytes $tallocE)
        Add-Check 'PROOT-TALLOC-SHA' ($h -eq $expectedTalloc) "len=$($tallocE.Length) sha256=$h"
    } else { Add-Check 'PROOT-TALLOC-SHA' $false 'missing' }

    $rootfsE = $byName['assets/engine/proot/rootfs.zip']
    Add-Check 'PROOT-ROOTFS' ($rootfsE -and $rootfsE.Length -gt 1000000) $(if ($rootfsE) { "$($rootfsE.Length)B" } else { 'missing' })

    # 4) trusted keys & shizuku
    $keysE = $byName['assets/engine/engine-trusted-keys.json']
    if ($keysE) {
        $kj = (Read-EntryText $keysE) | ConvertFrom-Json
        Add-Check 'TRUSTED-KEYS' (@($kj.keys).Count -ge 1) "keys=$(@($kj.keys).Count)"
    } else { Add-Check 'TRUSTED-KEYS' $false 'missing' }
    Add-Check 'SHIZUKU-APK' ($byName.ContainsKey('assets/shizuku/shizuku.apk') -and $byName['assets/shizuku/shizuku.apk'].Length -gt 1000000) 'assets/shizuku/shizuku.apk'

    # 5) engine.zip 内核硬校验（t84 / t6 / t17 / M4.3 / dsh-claude-style / 版本）
    $engE = $byName['assets/engine/engine.zip']
    $engineVer = ''
    if (-not $engE -or $engE.Length -lt 200000000) {
        Add-Check 'ENGINE-ZIP-SIZE' $false $(if ($engE) { "$($engE.Length)B (<200MB)" } else { 'missing' })
    } else {
        Add-Check 'ENGINE-ZIP-SIZE' $true "$($engE.Length)B"
        $tmpEng = [System.IO.Path]::Combine([System.IO.Path]::GetTempPath(), "dsha-gate-eng-$([guid]::NewGuid().ToString('N')).zip")
        try {
            [System.IO.Compression.ZipFileExtensions]::ExtractToFile($engE, $tmpEng, $true)
            $ez = [System.IO.Compression.ZipFile]::OpenRead($tmpEng)
            try {
                $eb = @{}
                foreach ($e in $ez.Entries) { $eb[$e.FullName] = $e }

                $webPkg = $eb['node_modules/@deepseek-ai/dsh-web-app/package.json']
                if ($webPkg) { $engineVer = ((Read-EntryText $webPkg) | ConvertFrom-Json).version }
                Add-Check 'ENGINE-VERSION' ([bool]$engineVer) $engineVer

                foreach ($pair in @(
                    @('T84-JSONL-INDEX','node_modules/@deepseek-ai/dsh-session-persistence-jsonl/lib/index.js'),
                    @('T84-JSONL-WORKER','node_modules/@deepseek-ai/dsh-session-persistence-jsonl/lib/worker.cjs'),
                    @('T84-SQLITE-INDEX','node_modules/@deepseek-ai/dsh-session-persistence-sqlite/lib/index.js')
                )) {
                    $te = $eb[$pair[1]]
                    $ok = $te -and (Read-EntryText $te).Contains('linkOrAndroidPublish')
                    Add-Check $pair[0] $ok $pair[1]
                }

                $wsE = $eb['files/dsh-home/profiles/dsh-mobile/pnpm-workspace.yaml']
                Add-Check 'T6-MINAGE-0' ($wsE -and ((Read-EntryText $wsE) -match 'minimumReleaseAge:\\s*0')) 'minimumReleaseAge: 0'

                $cpE = $eb['files/dsh-home/profiles/dsh-mobile/cordis.patch.yml']
                Add-Check 'T17-CORDIS-SETTINGS' ($cpE -and (Read-EntryText $cpE).Contains('@dsh-android/plugin-android-settings')) 'cordis.patch.yml'

                $envE = $eb['bin/android-env.cjs']
                $envTxt = if ($envE) { Read-EntryText $envE } else { '' }
                Add-Check 'M43-ANDROID-ENV' ($envTxt.Contains('PROOT_SPIKE_FORCE_INTERP')) 'bin/android-env.cjs'
                Add-Check 'ENV-LINK-FALLBACK' ($envTxt.Contains('LINK_FALLBACK_CODES') -and $envTxt.Contains('fallbackLinkAsync')) 'bin/android-env.cjs fs.link fallback'
                Add-Check 'ENV-OPEN-FILE' ($envTxt.Contains('__dshaOpenNativePath')) 'bin/android-env.cjs open_file hook'

                $ncE = $eb['node_modules/@deepseek-ai/dsh-native-command/lib/index.js']
                $ncTxt = if ($ncE) { Read-EntryText $ncE } else { '' }
                Add-Check 'NATIVE-CMD-OPEN-FILE' ($ncTxt.Contains('__dshaOpenNativePath')) 'dsh-native-command Android opener hook'

                $hasClaude = $eb.Keys | Where-Object { $_ -like 'files/dsh-home/profiles/dsh-mobile/node_modules/dsh-claude-style/*' } | Select-Object -First 1
                Add-Check 'PROFILE-CLAUDE-STYLE' ([bool]$hasClaude) 'dsh-claude-style preinstalled'
            } finally { $ez.Dispose() }
        } finally {
            if (Test-Path $tmpEng) { Remove-Item $tmpEng -Force }
        }
    }

    # 6) bundled-android-plugins.zip (t85)
    $bpE = $byName['assets/engine/bundled-android-plugins.zip']
    if (-not $bpE) {
        Add-Check 'T85-BUNDLED-ZIP' $false 'missing'
    } else {
        $tmpBp = [System.IO.Path]::Combine([System.IO.Path]::GetTempPath(), "dsha-gate-bp-$([guid]::NewGuid().ToString('N')).zip")
        try {
            [System.IO.Compression.ZipFileExtensions]::ExtractToFile($bpE, $tmpBp, $true)
            $bz = [System.IO.Compression.ZipFile]::OpenRead($tmpBp)
            try {
                $bb = @{}
                foreach ($e in $bz.Entries) { $bb[$e.FullName] = $e }
                foreach ($p in @('android-shell','plugin-device','plugin-android-settings')) {
                    $pj = $bb["$p/package.json"]
                    if (-not $pj) { Add-Check "T85-$p" $false 'missing in bundled zip'; continue }
                    $ed = ((Read-EntryText $pj) | ConvertFrom-Json).engines.dsh
                    Add-Check "T85-$p" ($engineVer -and $ed -eq $engineVer) "engines.dsh=$ed vs engine=$engineVer"
                }
            } finally { $bz.Dispose() }
        } finally {
            if (Test-Path $tmpBp) { Remove-Item $tmpBp -Force }
        }
    }
} finally {
    $zip.Dispose()
}

ConvertTo-Json -InputObject $results -Depth 4
`

const raw = execFileSync('powershell', ['-NoProfile', '-Command', psScript], {
  env: { ...process.env, DSHA_GATE_APK: path.resolve(apkPath) },
  encoding: 'utf8',
  maxBuffer: 10 * 1024 * 1024,
})
const results = JSON.parse(raw)
const fails = results.filter((r) => !r.ok)
console.log(`verify-apk-gate (${path.basename(apkPath)}): ${results.length - fails.length}/${results.length} PASS`)
for (const r of fails) console.error(`[FAIL] ${r.id}: ${r.detail}`)
if (fails.length > 0) process.exit(1)
