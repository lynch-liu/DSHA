$old = @"
| x `fcb9d5b` y `board-x` z `0` w `tools` v
"@
$new = @'
| x `fcb9d5b` y `board-x` z `0` w `tools` v
'@
$pat = '[\u0000-\u0008\u000B\u000C\u000E-\u001F]'
"OLD (double-quoted here-string, backtick = escape): ctrl=$(([regex]::Matches($old, $pat)).Count) len=$($old.Length)"
"  first 40 chars: " + (($old.ToCharArray() | Select-Object -First 40 | ForEach-Object { [int]$_ }) -join ',')
"NEW (single-quoted here-string, backtick literal): ctrl=$(([regex]::Matches($new, $pat)).Count) len=$($new.Length)"
"  readable: $new"
