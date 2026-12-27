# D-11 soak chunk: run $Minutes minutes of real conversation, sample memory each minute, append to shared log
param([int]$Minutes = 8)
$ErrorActionPreference = "Continue"
$serial = "adb-d25353bb-79Eu9K._adb-tls-connect._tcp"
$cdp = { param($m, $e) powershell -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\tools\D11-ACCEPT-cdp2.ps1" -Method $m -Expression $e }
$mouse = { param($x, $y) powershell -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\tools\D11-ACCEPT-cdpmouse.ps1" -X $x -Y $y }
$log = "C:\LOCAL\DSHA\repo\spike\evidence\D11-ACCEPT-soak-loop.log"
$prompts = @(
  "Continue the essay with a second paragraph about the sounds of the street at 2 AM.",
  "Rewrite the essay in first person with a colder tone.",
  "List five metaphors in the text and explain what each one does.",
  "Now switch the theme to a late-night convenience store and write 200 words.",
  "Rewrite the convenience-store paragraph in second person.",
  "Give five alternative titles for the essay, leaning suspense.",
  "Open the essay with a line of dialogue.",
  "Expand the description of streetlights and shadows to 400 words.",
  "Compress the whole essay to 150 words, keep the core imagery.",
  "Write a 50-word author note about this essay.",
  "Rewrite the ending in Hemingway-style short sentences.",
  "Explain the deeper meaning of the metaphor about a city without makeup.",
  "Move the scene to a winter night walk and write 250 words.",
  "Write the convenience-store scene in a plain, unhurried prose style.",
  "Finally, write a short summary of what night walks mean to city people.",
  "Add a paragraph about rain starting halfway through the night walk.",
  "Describe one stranger the narrator passes, in three sentences.",
  "Turn the essay into a poem of exactly 12 lines.",
  "Write the same scene as a screenplay fragment with two shots.",
  "End with a question the reader cannot answer."
)
function Get-Mem {
  $out = & adb -s $serial shell dumpsys meminfo com.dsh.shell 2>$null
  $pss = ($out | Select-String "TOTAL PSS" | Select-Object -First 1).ToString()
  $rss = ($out | Select-String "TOTAL RSS" | Select-Object -First 1).ToString()
  return "$pss || $rss"
}
function Send-Prompt {
  param([string]$text)
  & $mouse 190 713 | Out-Null
  Start-Sleep -Milliseconds 400
  & $cdp Input.insertText $text | Out-Null
  Start-Sleep -Milliseconds 500
  & $cdp Input.dispatchKeyEvent 13 keyDown | Out-Null
  & $cdp Input.dispatchKeyEvent 13 keyUp | Out-Null
}
$iter = (Select-String -Path $log -Pattern "^  sent prompt #(\d+)" | ForEach-Object { [int]$_.Matches[0].Groups[1].Value } | Measure-Object -Maximum).Maximum
if ($iter -lt 1) { $iter = 0 }
$sw = [System.Diagnostics.Stopwatch]::StartNew()
while ($sw.Elapsed.TotalMinutes -lt $Minutes) {
  $iter++
  $ts = Get-Date -Format "HH:mm:ss"
  $mem = Get-Mem
  Add-Content -Path $log -Value "[$ts] iter=$iter chunkMem: $mem"
  $pi = ($iter - 1) % $prompts.Count
  Send-Prompt $prompts[$pi]
  Add-Content -Path $log -Value "  sent prompt #$iter"
  Start-Sleep -Seconds 50
}
