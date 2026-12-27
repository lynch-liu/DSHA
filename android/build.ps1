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
$EngineArtifacts = 'C:\LOCAL\DSHA\repo\spike\evidence\T102\artifacts'
$EngineZip      = Join-Path $EngineArtifacts 'engine.zip'
$Prebuilts      = 'C:\LOCAL\DSHA\repo\engine\prebuilts\arm64-v8a'
$LibnodeStripped = Join-Path $Prebuilts 'libnode.so.stripped'
$Keystore       = Join-Path $root 'build\debug.keystore'
$Build          = Join-Path $root 'build'
$ApkOut         = Join-Path $Build $Out

foreach ($p in @($EngineZip, $LibnodeStripped, $Platform)) {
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
    # billion-context needs a real executable Node for its proxy child. Ship a
    # tiny launcher in nativeLibraryDir beside libnode.so; $ORIGIN makes its
    # DT_NEEDED libraries resolve from that directory.
    if ($abi -eq 'arm64-v8a') {
        # Pass libc++_shared.so by path: adding its directory to -L also exposes
        # the adjacent static libc.a, which the linker would otherwise pull
        # into the PIE and crash before libnode initializes.
        $runnerArgs = @("--target=$triple", '-O2', '-fno-emulated-tls', '-o', (Join-Path $outDir 'libbili_node.so'),
            (Join-Path $root 'jni\node_runner.c'), '-L', $Prebuilts,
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
& $aapt2 compile -o $resZip (Join-Path $root 'res\xml\network_security_config.xml') (Join-Path $root 'res\xml\accessibility_service_config.xml')
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }
& $aapt2 link -o $baseApk -I $Platform --manifest (Join-Path $root 'AndroidManifest.xml') -R $resZip --min-sdk-version 34 --target-sdk-version 36
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }
Write-Host 'aapt2 ok'

# ---- 4) 装配：dex + lib/<abi>/ + assets/engine/（并入 aapt2 基包的 manifest/res）----
foreach ($abi in $abis) {
    $libDir = Join-Path $Build "lib\$abi"
    New-Item -ItemType Directory -Force -Path $libDir | Out-Null
    Copy-Item (Join-Path $Build "obj\$abi\libdshshell.so") $libDir
    Copy-Item $LibnodeStripped (Join-Path $libDir 'libnode.so')
    Copy-Item (Get-LibcppShared $abi) $libDir
    $runnerOut = Join-Path $Build "obj\$abi\libbili_node.so"
    if (Test-Path $runnerOut) { Copy-Item $runnerOut $libDir }
}
$assetDir = Join-Path $Build 'assets\engine'
New-Item -ItemType Directory -Force -Path $assetDir | Out-Null
# T102 engine.zip 原样留档（engine-base.zip + 台账 sidecar），壳装载载荷在其上叠加壳层附加件。
Copy-Item $EngineZip (Join-Path $assetDir 'engine-base.zip') -Force
foreach ($n in @('engine-manifest.json', 'engine.sha256', 'engine-size-report.json', 'engine-size-report.md')) {
    $src = Join-Path $EngineArtifacts $n
    if (Test-Path $src) { Copy-Item $src (Join-Path $assetDir $n) }
}

# ---- 4b) 壳装载载荷 = T102 engine.zip + 壳层附加件 ----
# T102 engine.zip 只收 node_modules/（ENGINE-CONTRACT payload 口径，3260 条已验证）；
# 壳首启还需（S-2-EMU 07 / T101-PREP 装配口径）：
#   bin/dsh.mjs          CLI 入口（委托 node_modules/@deepseek-ai/dsh/lib/bin.js）
#   files/bundles/dsh-mobile/   profile bundle 层（普通目录复制，无 symlink）
#   files/dsh-home/            profile 模板（壳迁到 filesDir/dsh-home 即 DSH_HOME）
$RepoRoot = 'C:\LOCAL\DSHA\repo'
# -CompletePayload：T102 engine-base.zip 的 node_modules 载荷树实测残缺（3260/16570 条，
# 见 build/scan-payload-missing.ps1 与 t29 根因链）——壳层出包用 build/payload-staging
# （t27 tree + r4-runner dist 闭包 + t10 closure 补全，16586 条）替代，保证设备侧可启动。
# t27 出包缺陷另行报队长；该开关不开时保持 T102 原口径（默认行为不变）。
if ($CompletePayload) {
    $PayloadSrc = 'C:\LOCAL\DSHA\repo\android\build\payload-staging'
    if (-not (Test-Path $PayloadSrc)) { throw "missing staging: $PayloadSrc (run build/t29-payload-complete.ps1 first)" }
    Write-Host 'payload: complete staging (t29 -CompletePayload)'
} else {
    $PayloadSrc = Join-Path $Build 'payload-src'
    if (Test-Path $PayloadSrc) { Remove-Item $PayloadSrc -Recurse -Force }
    Expand-Archive -LiteralPath (Join-Path $assetDir 'engine-base.zip') -DestinationPath $PayloadSrc -Force
    New-Item -ItemType Directory -Force -Path (Join-Path $PayloadSrc 'bin') | Out-Null
    Copy-Item (Join-Path $RepoRoot 'out\t27\inputs\engine-tree\bin\dsh.mjs') (Join-Path $PayloadSrc 'bin\dsh.mjs') -Force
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
if ($ClientVersionPatched -eq 0 -and $ClientVersionAlready -eq 0) { throw 'client version placeholder patch: no bundle carried {}.DSH_CLIENT_VERSION and none was already inlined' }
Write-Host "client version placeholder: inlined $ClientVersion into $ClientVersionPatched bundles ($ClientVersionAlready already inlined)"
# t82: resolve npm latest on every build and preinstall the nine default plugins
# into the staged profile itself. The stage starts clean, so no host profile or
# package-manager state is reused. Its node_modules is a real directory that is
# zipped into engine.zip and seeded on first install (or migrated on upgrade).
$PreinstallScript = Join-Path $RepoRoot 'android\ci\preinstall-plugins.mjs'
$PreinstallWork = Join-Path $Build 't82-pnpm'
$PreinstallReport = Join-Path $Build 'preinstalled-plugins.json'
$PnpmCjs = 'C:\LOCAL\DSHA\dsh-src\node_modules\pnpm\bin\pnpm.cjs'
$NodeExe = (Get-Command node -ErrorAction Stop).Source
if (-not (Test-Path $PnpmCjs)) { throw "missing pnpm entrypoint: $PnpmCjs" }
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
if (Test-Path $RuntimePnpmDst) { Remove-Item $RuntimePnpmDst -Recurse -Force }
Copy-Item $PnpmPackage $RuntimePnpmDst -Recurse -Force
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
$stageFiles = @(Get-Item (Join-Path $dexDir 'classes.dex')) + (Get-ChildItem (Join-Path $Build 'lib') -Recurse -File) + (Get-ChildItem $assetDir -File | Where-Object { $_.Name -ne 'engine-base.zip' }) + @(Get-Item (Join-Path $ShizukuAssetDir 'shizuku.apk'))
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
