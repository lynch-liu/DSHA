# DSHA shell · no-Gradle 构建管线（dev 冒烟口径）。
# 链：clang -> kotlinc -> d8 -> aapt2 link -> 手写 zip（lib/<abi>/ + assets/engine/）-> zipalign -> apksigner。
# D-11：minSdk 34 / targetSdk 36（取代 D-4 的 31）；D-3 A：libnode 内嵌 lib/<abi>/，engine.zip 内嵌 assets/engine/。
# 用法：powershell -File build.ps1 [-Arm64Only] [-DualAbi] [-Out name.apk]
param(
    [switch]$Arm64Only,
    [switch]$DualAbi,
    [switch]$CompletePayload,
    [switch]$ProbeT71,
    [string]$Out = 'shell.apk'
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$RepoRoot = Split-Path -Parent $root
# 外部大体积/未入仓共享输入（prebuilts、payload-staging、proot spike 产物），可用 DSHA_SHARED_ASSETS 覆盖；
# 所有受版本控制的源码/配置/插件/密钥表一律取自本工作树 $RepoRoot，严禁跨树混用。
$SharedAssets = if ($env:DSHA_SHARED_ASSETS) { $env:DSHA_SHARED_ASSETS } else { 'C:\LOCAL\DSHA\repo' }

# 版本标识绑定 git commit（避免永远显示 0.1.0-dev / versionCode=1 无法区分批次）
$GitSha = (git -C $RepoRoot rev-parse --short HEAD 2>$null)
if (-not $GitSha) { $GitSha = 'nogit' } else { $GitSha = $GitSha.Trim() }
$GitDirty = if (git -C $RepoRoot status --porcelain -- android/ js/ files/ engine/ 2>$null) { '-dirty' } else { '' }
$GitCount = (git -C $RepoRoot rev-list --count HEAD 2>$null)
$VersionCode = if ($GitCount -and [int]$GitCount -ge 2) { [int]$GitCount } else { 2 }
$VersionName = "0.2.0-$GitSha$GitDirty"
Write-Host "version: $VersionName (versionCode=$VersionCode) repo=$RepoRoot shared=$SharedAssets"

# ---- 环境 ----
$JdkHome    = 'C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2'
$AndroidSdk  = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$BuildTools  = Join-Path $AndroidSdk 'build-tools\37.0.0'
$Platform    = Join-Path $AndroidSdk 'platforms\android-37.2\android.jar'
$NdkHome     = 'C:\Android\ndk\android-ndk-r30'
$Kotlinc     = 'C:\Users\ishan\tools\kotlinc\kotlinc\bin\kotlinc.bat'
$env:JAVA_HOME = $JdkHome
$env:PATH = "$JdkHome\bin;$env:PATH"

# ---- 输入产物（T102/T001 已产出，本卡不重编）----
$EngineArtifacts = Join-Path $SharedAssets 'spike\evidence\T102\artifacts'
$EngineZip      = Join-Path $EngineArtifacts 'engine.zip'
$Keystore       = Join-Path $root 'build\debug.keystore'
$Build          = Join-Path $root 'build'
$ApkOut         = Join-Path $Build $Out

function Get-PrebuiltsDir([string]$abi) {
    $d = Join-Path $SharedAssets "engine\prebuilts\$abi"
    if (-not (Test-Path $d)) { throw "missing prebuilts dir for ${abi}: $d" }
    return $d
}

function Assert-ElfMachine([string]$filePath, [string]$abi) {
    $fs = [System.IO.File]::OpenRead($filePath)
    try {
        $hdr = New-Object byte[] 20
        if ($fs.Read($hdr, 0, 20) -lt 20) { throw "ELF header too short: $filePath" }
        if ($hdr[0] -ne 0x7F -or $hdr[1] -ne 0x45 -or $hdr[2] -ne 0x4C -or $hdr[3] -ne 0x46) {
            throw "not an ELF file: $filePath"
        }
        $machine = [BitConverter]::ToUInt16($hdr, 18)
        $expected = if ($abi -eq 'x86_64') { 0x003E } elseif ($abi -eq 'arm64-v8a') { 0x00B7 } else { throw "unsupported abi: $abi" }
        if ($machine -ne $expected) {
            throw ("ELF e_machine mismatch for {0} ({1}): got 0x{2:X4}, expected 0x{3:X4}" -f $filePath, $abi, $machine, $expected)
        }
    } finally {
        $fs.Dispose()
    }
}

foreach ($p in @($EngineZip, $Platform)) {
    if (-not (Test-Path $p)) { throw "missing input: $p" }
}

function Get-LibcppShared([string]$abi) {
    $libDir = if ($abi -eq 'x86_64') { 'x86_64-linux-android' } elseif ($abi -eq 'arm64-v8a') { 'aarch64-linux-android' } else { 'arm-linux-androideabi' }
    $p = Join-Path $NdkHome "toolchains\llvm\prebuilt\windows-x86_64\sysroot\usr\lib\$libDir\libc++_shared.so"
    if (-not (Test-Path $p)) { throw "missing input: $p" }
    return $p
}

# ---- ABI 集合 ----
$abis = [System.Collections.Generic.List[string]]::new()
if ($DualAbi -or -not $Arm64Only) { $abis.Add('arm64-v8a') }
if ($DualAbi) { $abis.Add('x86_64') }
if ($abis.Count -eq 0) { $abis.Add('arm64-v8a') }
Write-Host "abis: $($abis -join ', ')"

# ---- 1) native：libdshshell.so ----
$Clang = Join-Path $NdkHome 'toolchains\llvm\prebuilt\windows-x86_64\bin\clang.exe'
foreach ($abi in $abis) {
    $triple = if ($abi -eq 'x86_64') { 'x86_64-linux-android26' } else { 'aarch64-linux-android26' }
    $outDir = Join-Path $Build "obj\$abi"
    New-Item -ItemType Directory -Force -Path $outDir | Out-Null
    & $Clang --target=$triple -shared -fPIC -O2 -g0 `
        -I (Join-Path $NdkHome 'sysroot\usr\include') `
        -o (Join-Path $outDir 'libdshshell.so') `
        (Join-Path $root 'jni\dshshell.c') -ldl -llog
    if ($LASTEXITCODE -ne 0) { throw "clang failed for $abi" }
    # t43: 0.4.0-rc.1 的 @deepseek-ai/node-addon-system flock（会话持久化排他锁）在
    # android 需要 DSH_NATIVE_DIR/libdsh_flock.so——NDK 从 addon 源码编 arm64 产物，
    # dshshell.c 把 nativeLibraryDir 注入 DSH_NATIVE_DIR。旧壳从未编过它 → 每个
    # agent turn 都因 ERR_FLOCK_UNSUPPORTED_PLATFORM 直接失败。
    # 编译放独立 ASCII-only 脚本（本文件内联数组参数在 `powershell -File` 解析下会把
    # 整串塞进 --target，clang 报 version '26 -shared ...' invalid——实证两次）。
    & (Join-Path $root 'ci\compile-flock.ps1') -Abi $abi -BuildRoot $Build -SharedAssets $SharedAssets
    # billion-context needs a real executable Node for its proxy child. Ship a
    # tiny launcher in nativeLibraryDir beside libnode.so; $ORIGIN makes its
    # DT_NEEDED libraries resolve from that directory.
    if ($abi -eq 'arm64-v8a') {
        # Pass libc++_shared.so by path: adding its directory to -L also exposes
        # the adjacent static libc.a, which the linker would otherwise pull
        # into the PIE and crash before libnode initializes.
        $abiPrebuilts = Get-PrebuiltsDir $abi
        $runnerArgs = @("--target=$triple", '-O2', '-fno-emulated-tls', '-o', (Join-Path $outDir 'libbili_node.so'),
            (Join-Path $root 'jni\node_runner.c'), '-L', $abiPrebuilts,
            '-Wl,-rpath,$ORIGIN', '-Wl,--enable-new-dtags', '-lnode', (Get-LibcppShared $abi), '-ldl', '-llog')
        & $Clang @runnerArgs
        if ($LASTEXITCODE -ne 0) { throw "node runner link failed for $abi" }
    }
    Write-Host "native ok: $abi"
}

# ---- 2) Kotlin -> classes -> dex ----
$env:JAVA_TOOL_OPTIONS = '-Dfile.encoding=UTF-8'

# ---- 1b) FR-SHK（PRD 6.6）：AIDL stub + Shizuku client jar 并入 classpath ----
# kotlinc.bat 只接受单个 -cp（多 jar 会被当成源文件），所以把 android.jar + aidl
# classes + Shizuku api classes 合成一个 jar 再编译。
$AidlOut = Join-Path $Build 'aidl-gen'
New-Item -ItemType Directory -Force -Path $AidlOut | Out-Null
& (Join-Path $BuildTools 'aidl.exe') -p (Join-Path (Split-Path $Platform -Parent) 'framework.aidl') -o $AidlOut -I (Join-Path $root 'src') (Join-Path $root 'src\com\dsh\aidl\IShellService.aidl')
if ($LASTEXITCODE -ne 0) { throw 'aidl failed' }
$AidlClasses = Join-Path $Build 'aidl-classes'
New-Item -ItemType Directory -Force -Path $AidlClasses | Out-Null
& (Join-Path $JdkHome 'bin\javac.exe') -cp $Platform -d $AidlClasses (Get-ChildItem $AidlOut -Recurse -Filter '*.java' | ForEach-Object { $_.FullName })
if ($LASTEXITCODE -ne 0) { throw 'javac failed for aidl' }
# ---- 1c) Shizuku 服务端 AIDL 存根（moe.shizuku.server.*）：官方 shizuku-api jar 只含 rikka
# 客户端类，rikka 客户端运行时必须解析服务端存根（IShizukuApplication$Stub 等），
# 缺失则 ShellAccess.install 抛 NoClassDefFoundError 打死进程（真机实证）。存根来自
# RikkaApps/Shizuku-API 仓 aidl 模块，与 shizuku-api 版本对齐。
$ShizukuAidlOut = Join-Path $Build 'sz-aidl-gen'
New-Item -ItemType Directory -Force -Path $ShizukuAidlOut | Out-Null
# aidl.exe takes ONE input per call when -o is given -> loop
foreach ($szAidl in (Get-ChildItem (Join-Path $root 'libs\shizuku\aidl') -Recurse -Filter '*.aidl' | ForEach-Object { $_.FullName })) {
    & (Join-Path $BuildTools 'aidl.exe') -p (Join-Path (Split-Path $Platform -Parent) 'framework.aidl') -o $ShizukuAidlOut -I (Join-Path $root 'libs\shizuku\aidl') $szAidl
    if ($LASTEXITCODE -ne 0) { throw "aidl failed for shizuku stub $szAidl" }
}
if (-not (Test-Path (Join-Path $ShizukuAidlOut 'moe\shizuku\server\IShizukuService.java'))) { throw 'shizuku stub generation produced no output' }
$ShizukuAidlClasses = Join-Path $Build 'sz-aidl-classes'
New-Item -ItemType Directory -Force -Path $ShizukuAidlClasses | Out-Null
& (Join-Path $JdkHome 'bin\javac.exe') -cp $Platform -d $ShizukuAidlClasses (Get-ChildItem $ShizukuAidlOut -Recurse -Filter '*.java' | ForEach-Object { $_.FullName })
if ($LASTEXITCODE -ne 0) { throw 'javac failed for shizuku stubs' }
$ShizukuJar = Join-Path $root 'libs\shizuku\shizuku-api-13.1.5.jar'
if (-not (Test-Path $ShizukuJar)) { throw "missing input: $ShizukuJar" }
$ShizukuClasses = Join-Path $Build 'shizuku-classes'
if (Test-Path $ShizukuClasses) { Remove-Item $ShizukuClasses -Recurse -Force }
New-Item -ItemType Directory -Force -Path $ShizukuClasses | Out-Null
Push-Location $ShizukuClasses
try { & (Join-Path $JdkHome 'bin\jar.exe') xf $ShizukuJar } finally { Pop-Location }
if ($LASTEXITCODE -ne 0) { throw 'jar extract failed for shizuku' }
$Combined = Join-Path $Build 'classpath-combined.jar'
Copy-Item $Platform $Combined -Force
& (Join-Path $JdkHome 'bin\jar.exe') uf $Combined -C $AidlClasses .
& (Join-Path $JdkHome 'bin\jar.exe') uf $Combined -C $ShizukuClasses .
if ($LASTEXITCODE -ne 0) { throw 'classpath combine failed' }

# ---- 1d) ShizukuProvider（binder 送达通道）：RikkaApps/Shizuku-API provider 模块，de-androidx ----
# Shizuku server 以 sendBinder 调用 content://<pkg>.shizuku 交付 IShizukuService binder；
# 无此 provider 则 binder 永不送达（alive 永远 false）。依赖 shizuku jar + AIDL 存根。
$ShizukuProviderClasses = Join-Path $Build 'sz-provider-classes'
if (Test-Path $ShizukuProviderClasses) { Remove-Item $ShizukuProviderClasses -Recurse -Force }
New-Item -ItemType Directory -Force -Path $ShizukuProviderClasses | Out-Null
& (Join-Path $JdkHome 'bin\javac.exe') -cp $Combined -d $ShizukuProviderClasses (Get-ChildItem (Join-Path $root 'libs\shizuku\java') -Recurse -Filter '*.java' | ForEach-Object { $_.FullName })
if ($LASTEXITCODE -ne 0) { throw 'javac failed for shizuku provider' }
$classes = Join-Path $Build 'classes'
New-Item -ItemType Directory -Force -Path $classes | Out-Null
& $Kotlinc -jvm-target 17 -cp $Combined -d $classes (Get-ChildItem (Join-Path $root 'src') -Recurse -Filter '*.kt' | ForEach-Object { $_.FullName })
if ($LASTEXITCODE -ne 0) { throw 'kotlinc failed' }
$dexDir = Join-Path $Build 'dex'
New-Item -ItemType Directory -Force -Path $dexDir | Out-Null
# kotlin-stdlib 必须进 dex：d8 不自动打包，缺失会在 EngineInstaller 抛 NoClassDefFoundError: Intrinsics
$KotlinStdlib = 'C:\Users\ishan\tools\kotlinc\kotlinc\lib\kotlin-stdlib.jar'
if (-not (Test-Path $KotlinStdlib)) { throw "missing input: $KotlinStdlib" }
# AIDL 生成的 IShellService.Stub 必须进 dex：app 与 shell-uid 用户服务都靠它跨进程传递。
# d8 command line is too long with 31 classes -> @argfile
$D8Args = Join-Path $Build 'd8-args.txt'
Set-Content -Path $D8Args -Value ((Get-ChildItem $classes -Recurse -Filter '*.class' | ForEach-Object { $_.FullName }) + (Get-ChildItem $AidlClasses -Recurse -Filter '*.class' | ForEach-Object { $_.FullName }) + (Get-ChildItem $ShizukuAidlClasses -Recurse -Filter '*.class' | ForEach-Object { $_.FullName }) + (Get-ChildItem $ShizukuProviderClasses -Recurse -Filter '*.class' | ForEach-Object { $_.FullName }) + @($KotlinStdlib, $ShizukuJar)) -Encoding ascii
& (Join-Path $BuildTools 'd8.bat') --release --min-api 34 --output $dexDir "@$D8Args"
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }
Write-Host 'kotlin ok -> dex (with kotlin-stdlib)'

# ---- 3) aapt2 compile + link：manifest 与 res/xml/network_security_config ----
$aapt2 = Join-Path $BuildTools 'aapt2.exe'
$baseApk = Join-Path $Build 'base.apk'
$resZip = Join-Path $Build 'res.zip'
# M4 品牌素材：values/themes.xml、mipmap 自适应图标、drawable 开屏图随 res 整目录编译
# （aapt2 compile 不吃目录，逐文件传入）
$resFiles = Get-ChildItem (Join-Path $root 'res') -Recurse -File | ForEach-Object { $_.FullName }
& $aapt2 compile -o $resZip $resFiles
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }
# M4：无 -R（overlay 语义会报「resource does not override an existing resource」），
# res.zip 作为普通资源输入直接进 link。
# aapt2 link 在 manifest 已显式声明 android:versionCode / android:versionName 时会忽略 CLI 参数，
# 因此生成构建期副本覆盖版本号（不污染受版本控制的 AndroidManifest.xml）。
$BuildManifest = Join-Path $Build 'AndroidManifest.build.xml'
$ManifestText = [System.IO.File]::ReadAllText((Join-Path $root 'AndroidManifest.xml'), [System.Text.Encoding]::UTF8)
$ManifestText = [regex]::Replace($ManifestText, 'android:versionCode="[^"]+"', "android:versionCode=`"$VersionCode`"")
$ManifestText = [regex]::Replace($ManifestText, 'android:versionName="[^"]+"', "android:versionName=`"$VersionName`"")
[System.IO.File]::WriteAllText($BuildManifest, $ManifestText, [System.Text.UTF8Encoding]::new($false))
& $aapt2 link -o $baseApk -I $Platform --manifest $BuildManifest $resZip --min-sdk-version 34 --target-sdk-version 36
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }
Write-Host 'aapt2 ok'

# ---- 4) 装配：dex + lib/<abi>/ + assets/engine/（并入 aapt2 基包的 manifest/res）----
$LibRoot = Join-Path $Build 'lib'
if (Test-Path $LibRoot) { Remove-Item $LibRoot -Recurse -Force }
foreach ($abi in $abis) {
    $libDir = Join-Path $Build "lib\$abi"
    New-Item -ItemType Directory -Force -Path $libDir | Out-Null
    $abiPrebuilts = Get-PrebuiltsDir $abi
    $abiLibnode = Join-Path $abiPrebuilts 'libnode.so.stripped'
    if (-not (Test-Path $abiLibnode)) { throw "missing libnode.so.stripped for ${abi}: $abiLibnode" }
    Copy-Item (Join-Path $Build "obj\$abi\libdshshell.so") $libDir -Force
    Copy-Item $abiLibnode (Join-Path $libDir 'libnode.so') -Force
    Assert-ElfMachine (Join-Path $libDir 'libnode.so') $abi
    Copy-Item (Get-LibcppShared $abi) $libDir -Force
    Copy-Item (Join-Path $Build "obj\$abi\libdsh_flock.so") (Join-Path $libDir 'libdsh_flock.so') -Force
    $runnerOut = Join-Path $Build "obj\$abi\libbili_node.so"
    if (Test-Path $runnerOut) { Copy-Item $runnerOut $libDir -Force }
}
$assetDir = Join-Path $Build 'assets\engine'
New-Item -ItemType Directory -Force -Path $assetDir | Out-Null
# T102 engine.zip 原样留档（engine-base.zip + 台账 sidecar），壳装载载荷在其上叠加壳层附加件。
Copy-Item $EngineZip (Join-Path $assetDir 'engine-base.zip') -Force
foreach ($n in @('engine-manifest.json', 'engine.sha256', 'engine-size-report.json', 'engine-size-report.md')) {
    $src = Join-Path $EngineArtifacts $n
    if (Test-Path $src) { Copy-Item $src (Join-Path $assetDir $n) }
}
# 受信发布密钥表（公开内容）：聚合为 seedTrustedKeys 读取的固定文件名
# assets/engine/engine-trusted-keys.json（生产密钥 dsh-prod-20261228 的公钥在此进包；
# 私钥在仓库外加密保管，见 private/钥匙交接单.md）。
# 注意：此处在 $RepoRoot 定义之前，直接用字面路径。
$TrustedKeysDir = Join-Path $RepoRoot 'engine\trusted-keys'
$SeenKeyIds = @{}
$AggregatedKeys = New-Object System.Collections.Generic.List[object]
if (Test-Path $TrustedKeysDir) {
    Get-ChildItem $TrustedKeysDir -Filter '*.json' | ForEach-Object {
        $data = Get-Content $_.FullName -Raw -Encoding UTF8 | ConvertFrom-Json
        foreach ($k in @($data.keys)) {
            if ($k.keyId -and -not $SeenKeyIds.ContainsKey($k.keyId)) {
                $SeenKeyIds[$k.keyId] = $true
                $AggregatedKeys.Add($k)
            }
        }
    }
}
if ($AggregatedKeys.Count -gt 0) {
    $trusted = [ordered]@{ schema = 1; keys = $AggregatedKeys }
    ConvertTo-Json -InputObject $trusted -Depth 5 |
        Set-Content (Join-Path $assetDir 'engine-trusted-keys.json') -Encoding UTF8
    Write-Host "trusted keys: aggregated $($AggregatedKeys.Count) key(s) -> assets/engine/engine-trusted-keys.json"
}

# ---- 4b) 壳装载载荷 = T102 engine.zip + 壳层附加件 ----
# T102 engine.zip 只收 node_modules/（ENGINE-CONTRACT payload 口径，3260 条已验证）；
# 壳首启还需（S-2-EMU 07 / T101-PREP 装配口径）：
#   bin/dsh.mjs          CLI 入口（委托 node_modules/@deepseek-ai/dsh/lib/bin.js）
#   files/bundles/dsh-mobile/   profile bundle 层（普通目录复制，无 symlink）
#   files/dsh-home/            profile 模板（壳迁到 filesDir/dsh-home 即 DSH_HOME）
# -CompletePayload：T102 engine-base.zip 的 node_modules 载荷树实测残缺（3260/16570 条，
# 见 build/scan-payload-missing.ps1 与 t29 根因链）——壳层出包用 build/payload-staging
# （t27 tree + r4-runner dist 闭包 + t10 closure 补全，16586 条）替代，保证设备侧可启动。
# t27 出包缺陷另行报队长；该开关不开时保持 T102 原口径（默认行为不变）。
if ($CompletePayload) {
    $PayloadSrc = Join-Path $SharedAssets 'android\build\payload-staging'
    if (-not (Test-Path $PayloadSrc)) { throw "missing staging: $PayloadSrc (run build/t29-payload-complete.ps1 first)" }
    Write-Host 'payload: complete staging (t29 -CompletePayload)'
} else {
    $PayloadSrc = Join-Path $Build 'payload-src'
    if (Test-Path $PayloadSrc) { Remove-Item $PayloadSrc -Recurse -Force }
    Expand-Archive -LiteralPath (Join-Path $assetDir 'engine-base.zip') -DestinationPath $PayloadSrc -Force
    New-Item -ItemType Directory -Force -Path (Join-Path $PayloadSrc 'bin') | Out-Null
    Copy-Item (Join-Path $SharedAssets 'out\t27\inputs\engine-tree\bin\dsh.mjs') (Join-Path $PayloadSrc 'bin\dsh.mjs') -Force
}
# t35 修复：Copy-Item -Recurse -Force 对已存在的同名文件实测不覆盖（staging 里
# files/dsh-home 停留在 t33 旧版，profile 补丁层改动静默不出包）。改为先删后拷，
# 与 plugin-device/android-shell 的 staging 口径一致。
# D-8 回归修复（t71）：56898ee 把这里的目录名一并改成 files\bundles\DSHA，但磁盘上的 bundle
# 层目录始终是 files\bundles\dsh-mobile（D-8 口径：profile/bundle 技术标识符保留 dsh-mobile，
# 只有项目名改 DSHA）；不存在的路径在 ErrorActionPreference='Stop' 下会让构建抛错。
foreach ($pair in @(@('files\bundles\dsh-mobile'), @('files\dsh-home'))) {
    $dst = Join-Path $PayloadSrc $pair[0]
    if (Test-Path $dst) { Remove-Item $dst -Recurse -Force }
    Copy-Item (Join-Path $RepoRoot $pair[0]) $dst -Recurse -Force
}
# t33: capability-bridge plugin into payload (precondition for the device-side
# capability/list 14-tool registration smoke). An id-less insert patch mounts it
# into the profile top-level tree (cordis.patch.yml); the package travels with
# node_modules. Idempotent per build (staging-reuse口径).
$DevicePluginSrc = Join-Path $RepoRoot 'js\packages\plugin-device'
$DevicePluginDst = Join-Path $PayloadSrc 'node_modules\@dsh-android\plugin-device'
if (-not (Test-Path $DevicePluginSrc)) { throw "missing plugin-device source: $DevicePluginSrc" }
if (Test-Path $DevicePluginDst) { Remove-Item $DevicePluginDst -Recurse -Force }
Copy-Item $DevicePluginSrc $DevicePluginDst -Recurse -Force
# t35: android-shell executor package into payload (precondition for the
# permission-presets activation fix: the combination tree gains a ctx.shell row
# with sandboxMode='danger-full-access', so the preset plugin activates instead
# of staying pending (waiting for service: shell)).
$ShellPluginSrc = Join-Path $RepoRoot 'js\packages\android-shell'
$ShellPluginDst = Join-Path $PayloadSrc 'node_modules\@dsh-android\android-shell'
if (-not (Test-Path $ShellPluginSrc)) { throw "missing android-shell source: $ShellPluginSrc" }
if (Test-Path $ShellPluginDst) { Remove-Item $ShellPluginDst -Recurse -Force }
Copy-Item $ShellPluginSrc $ShellPluginDst -Recurse -Force
# t17 (FR-SET-4): android-settings plugin into payload — the seed plugin that
# contributes the "Android device" settings.section entry (browser half via
# __ModuleLoader__ lazy load; host half publishes device facts through
# webserver/index-inject). An id-less insert patch mounts it into the profile
# top-level tree (cordis.patch.yml); disabling the plugin removes the entry.
$SettingsPluginSrc = Join-Path $RepoRoot 'js\packages\plugin-android-settings'
$SettingsPluginDst = Join-Path $PayloadSrc 'node_modules\@dsh-android\plugin-android-settings'
if (-not (Test-Path $SettingsPluginSrc)) { throw "missing plugin-android-settings source: $SettingsPluginSrc" }
if (Test-Path $SettingsPluginDst) { Remove-Item $SettingsPluginDst -Recurse -Force }
Copy-Item $SettingsPluginSrc $SettingsPluginDst -Recurse -Force
# Host-only unit tests must not ship in the payload (they are CI evidence, not runtime).
$SettingsTestDst = Join-Path $SettingsPluginDst 'test'
if (Test-Path $SettingsTestDst) { Remove-Item $SettingsTestDst -Recurse -Force }
# t71：诊断探针注入（spike-only，默认关闭）。开关打开时把 @dsh-android/probe-t71 插件、
# $DSH_HOME/cordis.patch.yml 观察层、bin/dsh.mjs 入口替身打进载荷，其余与正式包同树；
# 注入器自带 -Revert，出正式包前还原。见 spike/tools/t71-probe/README.md。
if ($ProbeT71) {
    & (Join-Path $RepoRoot 'spike\tools\t71-probe\inject-probe.ps1') -PayloadDir $PayloadSrc
    if ($LASTEXITCODE -ne 0) { throw 't71 probe injection failed' }
}
# t81: npm-published client bundles still carry the build-time placeholder
# `{}.DSH_CLIENT_VERSION`. The official web build substitutes it; serving the
# raw lib/client.js leaves it undefined, so the account UI throws
# "account: this client build carries no DSH_CLIENT_VERSION" before any sign-in
# RPC is sent. Inline the real package version into every bundle that still
# carries the placeholder (5 bundles at 0.3.0-rc.4), on the staged payload only,
# so every build is reproducible and no device file is hand-patched.
$ClientVersion = (Get-Content (Join-Path $PayloadSrc 'node_modules\@deepseek-ai\dsh-web-app\package.json') -Raw -Encoding UTF8 | ConvertFrom-Json).version
if (-not $ClientVersion) { throw 'client version placeholder patch: cannot read dsh-web-app version' }
$ClientVersionPatched = 0
$ClientVersionAlready = 0
$ClientVersionLiteral = '"' + $ClientVersion + '"'
Get-ChildItem (Join-Path $PayloadSrc 'node_modules\@deepseek-ai') -Recurse -Filter 'client.js' -File | ForEach-Object {
    $clientText = [System.IO.File]::ReadAllText($_.FullName)
    if ($clientText.Contains('{}.DSH_CLIENT_VERSION')) {
        [System.IO.File]::WriteAllText($_.FullName, $clientText.Replace('{}.DSH_CLIENT_VERSION', $ClientVersionLiteral), [System.Text.UTF8Encoding]::new($false))
        $ClientVersionPatched++
    } elseif ($clientText.Contains($ClientVersionLiteral)) {
        # already inlined by an earlier build on the same staging tree
        $ClientVersionAlready++
    }
}
if ($ClientVersionPatched -eq 0 -and $ClientVersionAlready -eq 0) {
    # 0.4.0-rc.1 上游已把版本在发布时内联进 bundle（`0.4.0-rc.1` 模板字面量，
    # 无 {}.DSH_CLIENT_VERSION 占位符）——占位符口径不再适用。改为校验版本字面量
    # 已存在于 bundle 中；两者皆无才视为真失败。
    $VersionLiteral = $ClientVersion
    $VersionPresent = 0
    Get-ChildItem (Join-Path $PayloadSrc 'node_modules\@deepseek-ai') -Recurse -Filter 'client.js' -File | ForEach-Object {
        if ([System.IO.File]::ReadAllText($_.FullName).Contains($VersionLiteral)) { $script:VersionPresent++ }
    }
    if ($VersionPresent -eq 0) { throw 'client version placeholder patch: no bundle carries {}.DSH_CLIENT_VERSION and the version literal is absent too' }
    $ClientVersionAlready = $VersionPresent
    Write-Host "client version placeholder: 0.4 bundles ship version already inlined upstream ($VersionPresent bundles carry '$ClientVersion')"
}
Write-Host "client version placeholder: inlined $ClientVersion into $ClientVersionPatched bundles ($ClientVersionAlready already inlined)"
# t82: resolve npm latest on every build and preinstall the nine default plugins
# into the staged profile itself. The stage starts clean, so no host profile or
# package-manager state is reused. Its node_modules is a real directory that is
# zipped into engine.zip and seeded on first install (or migrated on upgrade).
$PreinstallScript = Join-Path $RepoRoot 'android\ci\preinstall-plugins.mjs'
$PreinstallWork = Join-Path $Build 't82-pnpm'
$PreinstallReport = Join-Path $Build 'preinstalled-plugins.json'
$PnpmCandidates = @(
    $env:DSHA_PNPM_CJS,
    'C:\LOCAL\DSHA\env\dsh-src\node_modules\pnpm\bin\pnpm.cjs',
    (Get-ChildItem 'C:\LOCAL\DSHA\env\dsh-src\node_modules\.pnpm\pnpm@*\node_modules\pnpm\bin\pnpm.cjs' -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty FullName),
    (Join-Path $PayloadSrc 'node_modules\pnpm\bin\pnpm.cjs')
) | Where-Object { $_ -and (Test-Path $_) }
$PnpmCjs = $PnpmCandidates | Select-Object -First 1
$NodeExe = (Get-Command node -ErrorAction Stop).Source
if (-not $PnpmCjs) { throw "missing pnpm entrypoint (checked DSHA_PNPM_CJS, env\dsh-src, and payload-staging)" }
Write-Host "pnpm entrypoint: $PnpmCjs"
& $NodeExe $PreinstallScript `
    --profile (Join-Path $PayloadSrc 'files\dsh-home\profiles\dsh-mobile') `
    --app-boot (Join-Path $PayloadSrc 'node_modules\@deepseek-ai\dsh-app-boot\lib\index.js') `
    --pnpm $PnpmCjs --work $PreinstallWork --report $PreinstallReport `
    --builtin-source (Join-Path $PayloadSrc 'node_modules\@dsh-android')
if ($LASTEXITCODE -ne 0) { throw "t82 preinstall failed (exit $LASTEXITCODE); see $Build\preinstall-plugins.log" }
# The device has no system pnpm. Ship the same CLI distribution used above in
# the staged engine so plugin operations in the running app can invoke it with
# the embedded Node launcher; preload/android-env.cjs publishes that command.
$PnpmPackage = Split-Path -Parent (Split-Path -Parent $PnpmCjs)
$RuntimePnpmDst = Join-Path $PayloadSrc 'node_modules\pnpm'
if (-not (Test-Path (Join-Path $PnpmPackage 'bin\pnpm.mjs'))) { throw "missing pnpm runtime: $PnpmPackage" }
if ([System.IO.Path]::GetFullPath($PnpmPackage).TrimEnd('\').ToLower() -ne [System.IO.Path]::GetFullPath($RuntimePnpmDst).TrimEnd('\').ToLower()) {
    if (Test-Path $RuntimePnpmDst) { Remove-Item $RuntimePnpmDst -Recurse -Force }
    Copy-Item $PnpmPackage $RuntimePnpmDst -Recurse -Force
}
if (-not (Test-Path (Join-Path $RuntimePnpmDst 'bin\pnpm.mjs'))) { throw "pnpm runtime staging failed: $RuntimePnpmDst" }
# Android engine preload: pins plugin temp paths to the app-private directory
# and publishes the executable Node launcher to plugin host code.
$AndroidPreload = Join-Path $root 'preload\android-env.cjs'
if (-not (Test-Path $AndroidPreload)) { throw "missing Android preload: $AndroidPreload" }
Copy-Item $AndroidPreload (Join-Path $PayloadSrc 'bin\android-env.cjs') -Force
$EntryPath = Join-Path $PayloadSrc 'bin\dsh.mjs'
$EntryText = [System.IO.File]::ReadAllText($EntryPath)
if (-not $EntryText.Contains('import "./android-env.cjs";')) {
    $EntryImport = 'import { runCli } from "../node_modules/@deepseek-ai/dsh/lib/bin.js";'
    if (-not $EntryText.Contains($EntryImport)) { throw "engine entry missing expected bin.js import: $EntryPath" }
    $EntryText = $EntryText.Replace($EntryImport, "import `"./android-env.cjs`";`n$EntryImport")
    [System.IO.File]::WriteAllText($EntryPath, $EntryText, [System.Text.UTF8Encoding]::new($false))
}
# The preloader supplies the Android package-manager executable to the public
# runCli launcher option, so profile plugin operations need no PATH pnpm shim.
$EntryCall = 'await runCli();'
$EntryCallPatched = 'await runCli(globalThis.__dshaAndroidCliOptions);'
if ($EntryText.Contains($EntryCall)) {
    $EntryText = $EntryText.Replace($EntryCall, $EntryCallPatched)
    [System.IO.File]::WriteAllText($EntryPath, $EntryText, [System.Text.UTF8Encoding]::new($false))
} elseif (-not $EntryText.Contains($EntryCallPatched)) {
    throw "engine entry missing expected runCli call: $EntryPath"
}
# dsh-market re-invokes the CLI through process.argv[1] when it ends in
# bin.js, bin.ts or dsh. Stage an extensionless copy of the patched entry so
# child invocations load the same preload and launcher-owned pnpm invocation.
$SelfEntryPath = Join-Path $PayloadSrc 'bin\dsh'
Copy-Item $EntryPath $SelfEntryPath -Force
# Android native path opener hook (27-android-native-path-opener.patch):
# Routes Web UI "open config document" requests to ControlChannel -> ConfigViewerActivity.
$NativeCmdJs = Join-Path $PayloadSrc 'node_modules\@deepseek-ai\dsh-native-command\lib\index.js'
if (Test-Path $NativeCmdJs) {
    $NcText = [System.IO.File]::ReadAllText($NativeCmdJs)
    if (-not $NcText.Contains('__dshaOpenNativePath')) {
        $OpenNeedle = 'throw new Error(`native path opener is unsupported on ${platform}`);'
        $CanOpenNeedle = 'if (platform !== "linux") return false;'
        if (-not $NcText.Contains($OpenNeedle) -or -not $NcText.Contains($CanOpenNeedle)) {
            throw "dsh-native-command patch needles not found in $NativeCmdJs"
        }
        $NcText = $NcText.Replace($OpenNeedle, "if (platform === `"android`" && typeof globalThis.__dshaOpenNativePath === `"function`") { await globalThis.__dshaOpenNativePath(path, intent); return; }`n`t$OpenNeedle")
        $NcText = $NcText.Replace($CanOpenNeedle, "if (platform === `"android`" && typeof globalThis.__dshaOpenNativePath === `"function`") return true;`n`t$CanOpenNeedle")
        [System.IO.File]::WriteAllText($NativeCmdJs, $NcText, [System.Text.UTF8Encoding]::new($false))
    }
}
# ---- 4b-guard) 打包前防回归硬校验（t84 / t85 / t6 / open-file） ----
if (-not (Test-Path $NativeCmdJs) -or -not (Select-String -Path $NativeCmdJs -Pattern '__dshaOpenNativePath' -Quiet)) {
    throw "REGRESSION GUARD (open-file): missing __dshaOpenNativePath hook in $NativeCmdJs"
}
foreach ($rel in @(
    'node_modules\@deepseek-ai\dsh-session-persistence-jsonl\lib\index.js',
    'node_modules\@deepseek-ai\dsh-session-persistence-jsonl\lib\worker.cjs',
    'node_modules\@deepseek-ai\dsh-session-persistence-sqlite\lib\index.js'
)) {
    $fp = Join-Path $PayloadSrc $rel
    if (-not (Test-Path $fp) -or -not (Select-String -Path $fp -Pattern 'linkOrAndroidPublish' -Quiet)) {
        throw "REGRESSION GUARD (t84): missing linkOrAndroidPublish fallback in $fp"
    }
}
foreach ($pkg in @('android-shell', 'plugin-device', 'plugin-android-settings')) {
    $pj = Join-Path $PayloadSrc "node_modules\@dsh-android\$pkg\package.json"
    if (-not (Test-Path $pj)) { throw "REGRESSION GUARD (t85): missing bundled package $pj" }
    $engDsh = (Get-Content $pj -Raw -Encoding UTF8 | ConvertFrom-Json).engines.dsh
    if ($engDsh -ne $ClientVersion) {
        throw "REGRESSION GUARD (t85): @dsh-android/$pkg engines.dsh='$engDsh' != engine '$ClientVersion'"
    }
}
$wsYaml = Join-Path $PayloadSrc 'files\dsh-home\profiles\dsh-mobile\pnpm-workspace.yaml'
if (-not (Test-Path $wsYaml) -or -not (Select-String -Path $wsYaml -Pattern 'minimumReleaseAge:\s*0' -Quiet)) {
    throw "REGRESSION GUARD (t6): missing minimumReleaseAge: 0 in $wsYaml"
}
Write-Host "payload guards ok: t84 linkOrAndroidPublish x3, t85 engines.dsh=$ClientVersion x3, t6 minimumReleaseAge=0"
# Compress-Archive 在 Windows 上写反斜杠条目名（bin\dsh.mjs），设备端 ZipInputStream
# 会按字面文件名落盘 → 全部平铺成反斜杠文件名，node require 全挂。改用 .NET
# ZipFile，条目名强制正斜杠（与 T102 engine.zip 口径一致，deflate）。
$ShellZip = Join-Path $assetDir 'engine.zip'
if (Test-Path $ShellZip) { Remove-Item $ShellZip -Force }
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$ShellZipStream = [System.IO.File]::Open($ShellZip, [System.IO.FileMode]::Create)
$ShellArchive = New-Object System.IO.Compression.ZipArchive($ShellZipStream, [System.IO.Compression.ZipArchiveMode]::Create)
try {
    Get-ChildItem $PayloadSrc -Recurse -File | ForEach-Object {
        $rel = $_.FullName.Substring($PayloadSrc.Length + 1).Replace('\', '/')
        $entry = $ShellArchive.CreateEntry($rel, [System.IO.Compression.CompressionLevel]::Optimal)
        $es = $entry.Open()
        $fs = [System.IO.File]::OpenRead($_.FullName)
        $fs.CopyTo($es)
        $fs.Close()
        $es.Close()
    }
} finally {
    $ShellArchive.Dispose()
    $ShellZipStream.Close()
}
$ShellSha = (Get-FileHash $ShellZip -Algorithm SHA256).Hash.ToLower()
$ShellEntries = @(Get-ChildItem $PayloadSrc -Recurse -File).Count
Write-Host "shell payload: $ShellEntries files, sha256=$ShellSha"

# t85: snapshot of the bundled @dsh-android packages for the profile upgrade path.
# The installed engine tree is immutable and may predate this APK, so on launch
# EngineInstaller refreshes the profile's real node_modules/@dsh-android from this
# small asset instead of from engineDir. Market plugins and user data are untouched.
$BundledPluginsDir = Join-Path $PayloadSrc 'files\dsh-home\profiles\dsh-mobile\node_modules\@dsh-android'
$BundledPluginsZip = Join-Path $assetDir 'bundled-android-plugins.zip'
if (Test-Path $BundledPluginsZip) { Remove-Item $BundledPluginsZip -Force }
$BpStream = [System.IO.File]::Open($BundledPluginsZip, [System.IO.FileMode]::Create)
$BpArchive = New-Object System.IO.Compression.ZipArchive($BpStream, [System.IO.Compression.ZipArchiveMode]::Create)
try {
    Get-ChildItem $BundledPluginsDir -Directory | ForEach-Object {
        $pkg = $_
        Get-ChildItem $pkg.FullName -Recurse -File | ForEach-Object {
            $rel = $pkg.Name + '/' + $_.FullName.Substring($pkg.FullName.Length + 1).Replace('\', '/')
            $entry = $BpArchive.CreateEntry($rel, [System.IO.Compression.CompressionLevel]::Optimal)
            $es = $entry.Open()
            $fs = [System.IO.File]::OpenRead($_.FullName)
            $fs.CopyTo($es)
            $fs.Close()
            $es.Close()
        }
    }
} finally {
    $BpArchive.Dispose()
    $BpStream.Close()
}
Write-Host "bundled android plugins asset: $BundledPluginsZip"

# ---- 4d) M4.3 proot 运行时资产：proot 动态形态 + libtalloc.so + 最小 rootfs.zip ----
# PROVENANCE（沿用 M4.2 spike 口径，repo/spike/proot/build/notes/REPORT.md）：
#   proot: termux/proot v5.1.107.99 (spike build, FORCE_INTERP argv-patch)
#     源: repo/spike/proot/build/src/proot-spike/  NDK r30 clang --target=aarch64-linux-android26
#     sha256=897ab31c6e0339c44a7126315745a067b15c31fd34a7bf6b96b076b2f82cd2e8
#     299048 bytes, DT_NEEDED=libc.so+libtalloc.so（动态形态；静态 9.4MB 不打包）
#   talloc: talloc 2.3.1  libtalloc.so  sha256=731d7dfea891ea02c48bb3fe837e95990f0038af59c0e3aacc96bcda9c35feef
#     44664 bytes
#   rootfs: minimal bionic-native arm64 rootfs
#     bin/{dash,sh,apt-stub,argvprinter,hello}  etc/{passwd,group,resolv.conf}
#     源: repo/spike/proot/build/rootfs-src/
$ProotAssetDir = Join-Path $assetDir 'proot'
New-Item -ItemType Directory -Force -Path $ProotAssetDir | Out-Null
$ProotBinSrc = Join-Path $SharedAssets 'spike\proot\build\bin\arm64-v8a\proot_spike.exe'
$TallocSrc = Join-Path $SharedAssets 'spike\proot\build\talloc-bin\libtalloc.so'
$RootfsSrc = Join-Path $SharedAssets 'spike\proot\build\rootfs'
if (-not (Test-Path $ProotBinSrc)) { throw "missing proot binary: $ProotBinSrc (run build-spike.ps1 first)" }
if (-not (Test-Path $TallocSrc)) { throw "missing libtalloc.so: $TallocSrc" }
if (-not (Test-Path $RootfsSrc)) { throw "missing rootfs: $RootfsSrc" }
$ExpectedProotSha = '897ab31c6e0339c44a7126315745a067b15c31fd34a7bf6b96b076b2f82cd2e8'
$ExpectedTallocSha = '731d7dfea891ea02c48bb3fe837e95990f0038af59c0e3aacc96bcda9c35feef'
$ActualProotSha = (Get-FileHash $ProotBinSrc -Algorithm SHA256).Hash.ToLower()
$ActualTallocSha = (Get-FileHash $TallocSrc -Algorithm SHA256).Hash.ToLower()
if ($ActualProotSha -ne $ExpectedProotSha) {
    throw "REGRESSION GUARD (M4.3): proot_dynamic sha256 mismatch! got=$ActualProotSha expected=$ExpectedProotSha (refusing to package bad binary)"
}
if ($ActualTallocSha -ne $ExpectedTallocSha) {
    throw "REGRESSION GUARD (M4.3): libtalloc.so sha256 mismatch! got=$ActualTallocSha expected=$ExpectedTallocSha"
}
Copy-Item $ProotBinSrc (Join-Path $ProotAssetDir 'proot_dynamic') -Force
Copy-Item $TallocSrc (Join-Path $ProotAssetDir 'libtalloc.so') -Force
# rootfs.zip：正斜杠条目名（设备端 ZipInputStream 口径）
$RootfsZip = Join-Path $ProotAssetDir 'rootfs.zip'
if (Test-Path $RootfsZip) { Remove-Item $RootfsZip -Force }
$RootfsZipStream = [System.IO.File]::Open($RootfsZip, [System.IO.FileMode]::Create)
$RootfsZipArchive = New-Object System.IO.Compression.ZipArchive($RootfsZipStream, [System.IO.Compression.ZipArchiveMode]::Create)
try {
    Get-ChildItem $RootfsSrc -Recurse -File | ForEach-Object {
        $rel = $_.FullName.Substring($RootfsSrc.Length + 1).Replace('\', '/')
        $entry = $RootfsZipArchive.CreateEntry($rel, [System.IO.Compression.CompressionLevel]::Optimal)
        $es = $entry.Open()
        $fs = [System.IO.File]::OpenRead($_.FullName)
        $fs.CopyTo($es)
        $fs.Close()
        $es.Close()
    }
} finally {
    $RootfsZipArchive.Dispose()
    $RootfsZipStream.Close()
}
Write-Host "proot assets: proot_dynamic ($((Get-Item (Join-Path $ProotAssetDir 'proot_dynamic')).Length) bytes) + libtalloc.so + rootfs.zip ($((Get-Item $RootfsZip).Length) bytes)"

# ---- 4c) FR-SHK-1：内置官方 Shizuku APK 入 assets/shizuku/（构建期 hash 校验见 ShizukuInstaller） ----
$ShizukuAssetDir = Join-Path $Build 'assets\shizuku'
New-Item -ItemType Directory -Force -Path $ShizukuAssetDir | Out-Null
Copy-Item (Join-Path $root 'assets\shizuku\shizuku.apk') (Join-Path $ShizukuAssetDir 'shizuku.apk') -Force

# ---- 5) zip：基包(manifest+res) + dex + lib/<abi>/ + assets/engine/ ----
# .so 与 engine.zip STORED（小文件 deflate）
$stageApk = Join-Path $Build 'aligned.apk'
Copy-Item $baseApk $stageApk -Force
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open($stageApk, 'Update')
$stageFiles = @(Get-Item (Join-Path $dexDir 'classes.dex')) + (Get-ChildItem (Join-Path $Build 'lib') -Recurse -File) + (Get-ChildItem $assetDir -Recurse -File | Where-Object { $_.FullName -notmatch '\\engine-base\.zip$' }) + @(Get-Item (Join-Path $ShizukuAssetDir 'shizuku.apk'))
foreach ($f in $stageFiles) {
    if ($f.Name -eq 'classes.dex') { $entry = 'classes.dex' } else {
        $entry = $f.FullName.Substring($Build.Length + 1).Replace('\', '/')
    }
    $level = if ($f.Extension -eq '.so' -or $f.Name -eq 'engine.zip') { [System.IO.Compression.CompressionLevel]::NoCompression } else { [System.IO.Compression.CompressionLevel]::Optimal }
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $f.FullName, $entry, $level) | Out-Null
}
$zip.Dispose()
Write-Host "stage ok: $($stageFiles.Count) files + manifest/res"

# ---- 6) zipalign ----
$zipalign = Join-Path $BuildTools 'zipalign.exe'
$signed = Join-Path $Build 'unsigned.apk'
& $zipalign -p -f 4 $stageApk $signed
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

# ---- 7) 签名（debug keystore；正式签名件待壳层 keystore 就绪）----
$apksigner = Join-Path $BuildTools 'apksigner.bat'
if (-not (Test-Path $Keystore)) {
    & (Join-Path $JdkHome 'bin\keytool.exe') -genkeypair -v -keystore $Keystore -alias dsh -keyalg RSA -keysize 2048 -validity 10000 -storepass android -keypass android -dname 'CN=DSH Dev, OU=Shell, O=DSH, L=NA, ST=NA, C=NA'
    if ($LASTEXITCODE -ne 0) { throw 'keytool failed' }
}
& $apksigner sign --ks $Keystore --ks-key-alias dsh --ks-pass pass:android --out $ApkOut $signed
if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }
Write-Host "BUILD OK -> $ApkOut ($((Get-Item $ApkOut).Length) bytes)"
