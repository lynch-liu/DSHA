$ErrorActionPreference = 'Continue'
$adb = 'C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe'
$stage = 'C:\LOCAL\DSHA\repo\android\build\payload-staging'
$work = 'C:\LOCAL\DSHA\repo\spike\tools\t69-smoke\patchwork'
New-Item -ItemType Directory -Force -Path $work | Out-Null

# --- gateway marker patch ---
$g = Join-Path $stage 'node_modules\@deepseek-ai\dsh-api-gateway\lib\index.js'
$gt = Join-Path $work 'gateway.index.js'
$src = Get-Content $g -Raw
$markerImport = "import { appendFileSync } from 'node:fs';`nconst __mk = '/data/user/0/com.dsh.shell/files/dsh-home/gw-boot.marker';`nappendFileSync(__mk, 'gateway-module-eval\n');`n"
$src2 = $src -replace '(?m)^import \{ randomUUID \} from "node:crypto";', ("import { randomUUID } from `"node:crypto`";`n" + $markerImport)
$src2 = $src2 -replace 'constructor\(ctx, config\) \{', "constructor(ctx, config) { try{appendFileSync(__mk,'gateway-constructed\n')}catch{}"
Set-Content -Path $gt -Value $src2 -NoNewline -Encoding UTF8
Write-Output ("gateway patched: " + ((Select-String -Path $gt -Pattern 'gateway-module-eval').Count) + " markers, constructor hooked: " + ((Select-String -Path $gt -Pattern 'gateway-constructed').Count))

# --- connection marker patch ---
$c = Join-Path $stage 'node_modules\@deepseek-ai\dsh-client-connection\lib\index.js'
$ct = Join-Path $work 'connection.index.js'
$srcC = Get-Content $c -Raw
$markerC = "import { appendFileSync as __af } from 'node:fs';`nconst __mkC = '/data/user/0/com.dsh.shell/files/dsh-home/conn-boot.marker';`n__af(__mkC, 'connection-module-eval\n');`n"
$srcC2 = $srcC -replace '(?m)^import z from "@deepseek-ai/schemastery";', ("import z from `"@deepseek-ai/schemastery`";`n" + $markerC)
$srcC2 = $srcC2 -replace 'function apply\(ctx, config\) \{', "function apply(ctx, config) { try{__af(__mkC,'connection-apply\n')}catch{}"
Set-Content -Path $ct -Value $srcC2 -NoNewline -Encoding UTF8
Write-Output ("connection patched: eval=" + ((Select-String -Path $ct -Pattern 'connection-module-eval').Count) + " apply=" + ((Select-String -Path $ct -Pattern 'connection-apply').Count))

# --- push: staging -> device tmp -> run-as copy into engine dir ---
$eng = 'files/engine-51b747de106ad463'
& $adb -s d25353bb push $gt /data/local/tmp/gw.js 2>&1 | Select-Object -Last 1
& $adb -s d25353bb push $ct /data/local/tmp/conn.js 2>&1 | Select-Object -Last 1
& $adb -s d25353bb shell "run-as com.dsh.shell sh -c 'cp /data/local/tmp/gw.js $eng/node_modules/@deepseek-ai/dsh-api-gateway/lib/index.js && cp /data/local/tmp/conn.js $eng/node_modules/@deepseek-ai/dsh-client-connection/lib/index.js && chmod 644 $eng/node_modules/@deepseek-ai/dsh-api-gateway/lib/index.js $eng/node_modules/@deepseek-ai/dsh-client-connection/lib/index.js && echo COPIED'" 2>&1
