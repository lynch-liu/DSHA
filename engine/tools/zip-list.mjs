import fs from 'node:fs';
import path from 'node:path';
import { createInflateRaw } from 'node:zlib';

// Minimal central-directory reader: lists entries without inflating.
const zipPath = process.argv[2];
const buf = fs.readFileSync(zipPath);
const entries = [];
let p = buf.length - 22;
while (p >= 0 && buf.readUInt32LE(p) !== 0x06054b50) p -= 1;
if (p < 0) { console.error('EOCD not found'); process.exit(1); }
let cdCount = buf.readUInt16LE(p + 10);
let cdOffset = buf.readUInt32LE(p + 16);
if (cdCount === 0xffff || cdOffset === 0xffffffff) {
  const loc = p - 20;
  const rec = Number(buf.readBigUInt64LE(Number(loc) + 8));
  cdCount = Number(buf.readBigUInt64LE(rec + 32));
  cdOffset = Number(buf.readBigUInt64LE(rec + 48));
}
let q = cdOffset;
for (let i = 0; i < cdCount; i += 1) {
  if (buf.readUInt32LE(q) !== 0x02014b50) { console.error('bad central sig at ' + q); process.exit(1); }
  const method = buf.readUInt16LE(q + 10);
  const compSize = buf.readUInt32LE(q + 20);
  const nameLen = buf.readUInt16LE(q + 28);
  const extraLen = buf.readUInt16LE(q + 30);
  const commentLen = buf.readUInt16LE(q + 32);
  const localOff = buf.readUInt32LE(q + 42);
  const name = buf.toString('utf8', q + 46, q + 46 + nameLen);
  entries.push({ name, method, compSize, localOff });
  q += 46 + nameLen + extraLen + commentLen;
}
const filter = process.argv[3] ? new RegExp(process.argv[3]) : null;
const matches = filter ? entries.filter((e) => filter.test(e.name)) : entries;
for (const e of matches.slice(0, 20)) console.log(`${e.name}  comp=${e.compSize}`);
console.log(`total entries=${entries.length} shown=${matches.length}`);
