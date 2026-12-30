import fs from 'node:fs'
const out = []
const rd = (p) => { const b = fs.readFileSync(p); return (b[0] === 0xff && b[1] === 0xfe) ? b.toString('utf16le').replace(/^\uFEFF/, '') : b.toString('utf8').replace(/^\uFEFF/, '') }
const acts = rd('C:/LOCAL/DSHA/repo/qa/reports/_gap-actions.txt')
const keys = rd('C:/LOCAL/DSHA/repo/qa/reports/_gap-keys.txt')
const digest = rd('C:/LOCAL/DSHA/repo/qa/reports/_specs-digest.txt')
out.push('=== ACTIONS ===\n' + acts + '\n=== KEYS ===\n' + keys + '\n=== DIGEST ===\n' + digest)
fs.writeFileSync('C:/LOCAL/DSHA/repo/qa/reports/_gaps-utf8.txt', out.join('\n'), 'utf8')
console.log('written', out.join('\n').length)
