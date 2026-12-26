// t12-dump-llm: captures the full /v1/messages request body (tool registry)
import http from 'node:http';
import fs from 'node:fs';

const PORT = Number(process.argv[2] || 8787);
const OUT = process.argv[3] || 'C:\\LOCAL\\DSHA\\repo\\spike\\tools\\t12-dump-body.json';

const server = http.createServer((req, res) => {
  let body = '';
  req.on('data', (c) => { body += c; });
  req.on('end', () => {
    fs.writeFileSync(OUT, body);
    res.writeHead(200, { 'content-type': 'text/event-stream' });
    res.end('event: message_stop\ndata: {}\n\n');
  });
});
server.listen(PORT, '0.0.0.0', () => console.log(`t12-dump listening on ${PORT}`));