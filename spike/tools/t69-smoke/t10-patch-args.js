import { readFileSync, writeFileSync } from 'node:fs';
const p = 'C:/LOCAL/DSHA/repo/spike/tools/t69-smoke/t10-host-retest.ps1';
const lines = readFileSync(p, 'utf8').split(/\r?\n/);
lines[54] = 'if ($ep -eq \'session/list\') { $argJson = \'_request\":{}\' } elseif (($ep -eq \'skills/list\' -or $ep -eq \'job/list\') -and $probeSessionId) {';
lines[55] = '            $argJson = \'"request\":{\"sessionId\":\"' + $probeSessionId + '\"}' ';
writeFileSync(p, lines.join('\r\n'), 'utf8');
console.log('L55:', lines[54]);
console.log('L56:', lines[55]);
