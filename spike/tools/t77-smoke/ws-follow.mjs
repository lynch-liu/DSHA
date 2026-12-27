// t77 WS mux client: opens session/follow (activate) on the engine's
// /api/remote.mux carrier and relays every frame to a log file.
import fs from 'node:fs';
import WebSocket from 'file:///C:/LOCAL/DSHA/repo/android/build/payload-staging/node_modules/ws/index.js';

const COOKIE = process.argv[2];
const SESSION = process.argv[3];
const LOG = process.argv[4] || 'C:/LOCAL/DSHA/repo/spike/tools/t77-smoke/ws-mux.log';
const DURATION_MS = Number(process.argv[5] || 150000);
function log(line) { fs.appendFileSync(LOG, line + '\n'); }
const ws = new WebSocket(`ws://127.0.0.1:${process.env.WS_PORT || 41445}/api/remote.mux`, { headers: { Cookie: COOKIE } });
ws.on('open', () => {
  log('WS open');
  ws.send(JSON.stringify({ type: 'open', streamId: 'follow-1', endpoint: 'session/follow', payload: { args: { request: { address: { kind: 'session', sessionId: SESSION }, activate: true } } } }));
  log('sent open session/follow activate');
});
ws.on('message', (data) => {
  const text = data.toString();
  log('FRAME ' + text.slice(0, 1500));
});
ws.on('error', (e) => log('WS ERROR ' + e.message));
ws.on('close', () => log('WS close'));
setTimeout(() => { ws.close(); }, DURATION_MS);
setTimeout(() => process.exit(0), DURATION_MS + 3000);