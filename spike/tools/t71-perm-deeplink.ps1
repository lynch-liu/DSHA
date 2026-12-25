# t71: 14-item permission page deep-link verification (device d25353bb).
# Mechanism per t36 (settled): am start --activity-clear-top --es item
# auto-requests on load: RUNTIME items show system dialog (tap Allow/Deny),
# SETTINGS items open system settings page directly (BACK loop returns).
# Machine-log contract (PermissionActivity): request <id> -> granted|denied|
# opened-settings|<detail>; resume tick: <id>=<status> (14 items);
# auto-continue <id> -> granted|idle. ASCII comments only.
param(
  [string]$Device = 'd25353bb',
  [string]$Pkg = 'com.dsh.shell',
  [string]$Evidence = 'C:\LOCAL\DSHA\repo\spike\evidence\S-5\t71-14item',
  [Parameter(Mandatory=$true)][string]$BatchList
)
$Batch = $BatchList -split ','
$ErrorActionPreference = 'Continue'
$Adb = 'C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe'
$ItemsDir = Join-Path $Evidence 'items'
New-Item -ItemType Directory -Force -Path $ItemsDir | Out-Null
function Adb-Shell([string[]]$a) { return (& $Adb -s $Device shell @a 2>&1 | Out-String) }

# 0. wait for device (state flaps after host-side kills)
$deadline = (Get-Date).AddSeconds(150)
while ((Get-Date) -lt $deadline) {
  $d = (& $Adb devices 2>&1 | Out-String)
  if ($d -match "$Device\s+device") { break }
  Start-Sleep -Seconds 3
}
$d = (& $Adb devices 2>&1 | Out-String)
if ($d -notmatch "$Device\s+device") { throw "device $Device not in state device" }
Write-Output '== device ready =='

function Get-Buttons {
  $xml = ''
  for ($i = 0; $i -lt 4; $i++) {
    $null = Adb-Shell @('uiautomator','dump','/sdcard/t71-ui.xml')
    $xml = Adb-Shell @('cat','/sdcard/t71-ui.xml')
    if ($xml.Length -gt 200) { break }
    Start-Sleep -Seconds 4
  }
  $out = @()
  if ($xml.Length -gt 200) {
    try {
      $doc = [xml]$xml
      foreach ($n in $doc.SelectNodes('//node')) {
        $rid = $n.'resource-id'
        if ($rid -match 'permission_(allow|deny)') {
          $b = [regex]::Match($n.bounds,'\[(\d+),(\d+)\]\[(\d+),(\d+)\]')
          if ($b.Success) {
            $out += [ordered]@{ id=$rid; x=[int](([int]$b.Groups[1].Value+[int]$b.Groups[3].Value)/2); y=[int](([int]$b.Groups[2].Value+[int]$b.Groups[4].Value)/2) }
          }
        }
      }
    } catch { Write-Output ('   xml parse failed: ' + $_.Exception.Message) }
  }
  return $out
}
function Get-ResumedActivity {
  $d = Adb-Shell @('dumpsys','activity','activities')
  $m = [regex]::Match($d,'(?m)^\s*(topResumedActivity|ResumedActivity):\s*(.+)$')
  if ($m.Success) { return $m.Groups[2].Value.Trim() } else { return '(not parsed)' }
}

$DialogItems = @('location','bg_location','bluetooth','comms')
$SettingsItems = @('battery','files','accessibility','notif_access','exact_alarm','termux','overlay')
$summary = @()

foreach ($id in $Batch) {
  Write-Output ('== item {0} ==' -f $id)
  $null = Adb-Shell @('logcat','-c')
  $null = Adb-Shell @('am','start','--activity-clear-top','-n',("$Pkg/.PermissionActivity"),'--es','item',$id)
  Start-Sleep -Seconds 5
  $action = 'none'
  if ($DialogItems -contains $id) {
    $btns = Get-Buttons
    $allow = @($btns | Where-Object { $_.id -match 'allow' })
    $deny = @($btns | Where-Object { $_.id -match 'deny' -and $_.id -notmatch 'dont_ask' })
    if ($id -eq 'bg_location') {
      if ($deny.Count -gt 0) { $action = 'tap-deny'; $null = Adb-Shell @('input','tap',[string]$deny[0].x,[string]$deny[0].y); Start-Sleep -Seconds 3 }
      elseif ($allow.Count -gt 0) { $action = 'tap-allow'; $null = Adb-Shell @('input','tap',[string]$allow[0].x,[string]$allow[0].y); Start-Sleep -Seconds 3 }
      else { $action = 'no-dialog-buttons' }
    } else {
      if ($allow.Count -gt 0) { $action = 'tap-allow'; $null = Adb-Shell @('input','tap',[string]$allow[0].x,[string]$allow[0].y); Start-Sleep -Seconds 3 }
      elseif ($deny.Count -gt 0) { $action = 'tap-deny'; $null = Adb-Shell @('input','tap',[string]$deny[0].x,[string]$deny[0].y); Start-Sleep -Seconds 3 }
      else { $action = 'no-dialog-buttons' }
    }
    Write-Output ('   buttons: ' + (($btns | ForEach-Object { $_.id }) -join ','))
    Write-Output ('   action: ' + $action)
  } elseif ($SettingsItems -contains $id) {
    $act1 = Get-ResumedActivity
    $layers = 0
    for ($i = 0; $i -lt 6; $i++) {
      $act = Get-ResumedActivity
      if ($act -match [regex]::Escape($Pkg)) { break }
      $null = Adb-Shell @('input','keyevent','KEYCODE_BACK')
      Start-Sleep -Seconds 2
      $layers++
    }
    $finalAct = Get-ResumedActivity
    $action = ('opened-settings then BACK layers={0} final={1}' -f $layers,$finalAct)
    Write-Output ('   ' + $action)
  } else {
    $action = 'plain-item'
  }
  Start-Sleep -Seconds 2
  $log = Adb-Shell @('logcat','-t','200','-d')
  $log | Out-File (Join-Path $ItemsDir "$id.log") -Encoding utf8
  $reqLine = @($log -split "`r?`n" | Where-Object { $_ -match "request $id ->" } | Select-Object -First 6)
  $tickLine = @($log -split "`r?`n" | Where-Object { $_ -match 'resume tick:' } | Select-Object -Last 1)
  $summary += [ordered]@{ item=$id; action=$action; requestLines=$reqLine; tickLine=$tickLine }
  $reqLine | ForEach-Object { Write-Output ('   ' + $_) }
}
$json = $summary | ConvertTo-Json -Depth 4
[IO.File]::WriteAllText((Join-Path $Evidence 'summary.json'), $json, (New-Object System.Text.UTF8Encoding($false)))
Write-Output '== BATCH DONE =='