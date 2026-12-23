import { execSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { readFileSync } from 'node:fs'

const sha = (b) => createHash('sha256').update(b).digest('hex')
const zip = 'C:/LOCAL/DSHA/repo/out/t27/zip/engine.zip'
const list = execSync(`tar -tf "${zip}"`, { encoding: 'utf8' }).split(/\r?\n/).filter(Boolean)
console.log('zip entries:', list.length)
const man = JSON.parse(readFileSync('C:/LOCAL/DSHA/repo/out/t27/zip/engine-manifest.json', 'utf8'))
console.log('manifest: payload.files =', man.payload.files, ' archive.entries =', man.archive.entries, ' dist.fileCount =', man.dist.fileCount, ' archive.sha256 =', man.archive.sha256)

// 1) dist 切片 14 文件全量复核：zip 内 sha 与 engine-manifest.dist.files[].sha256 逐一比对
const distOk = []
for (const f of man.dist.files) {
  const rel = 'node_modules/@deepseek-ai/dsh-web-frontend/dist/' + f.path
  const buf = execSync(`tar -xf "${zip}" -O "${rel}"`, { maxBuffer: 1 << 30 })
  const h = sha(Buffer.from(buf))
  distOk.push(h === f.sha256)
}
console.log('dist 14 文件 zip 内哈希与 manifest.dist.files 全量比对:', distOk.every(Boolean) ? 'ALL MATCH' : 'MISMATCH ' + JSON.stringify(distOk))

// 2) 引擎树关键文件抽验（与 engine-tree 源文件比对）
const tree = 'C:/LOCAL/DSHA/repo/out/t27/inputs/engine-tree/'
const picks = ['package.json', 'dsh.js', 'README.md', 'node_modules/@deepseek-ai/dsh/package.json', 'node_modules/@deepseek-ai/dsh-web-frontend/package.json', 'node_modules/zod/package.json', 'engine-manifest.json']
for (const p of picks) {
  if (list.includes(p)) {
    const inZip = execSync(`tar -xf "${zip}" -O "${p}"`, { maxBuffer: 1 << 30 })
    const src = readFileSync(tree + p)
    const same = sha(inZip) === sha(src)
    console.log(p, 'zip==engine-tree:', same ? 'MATCH' : 'MISMATCH')
  } else console.log(p, 'NOT LISTED')
}
// bin/ 布局抽验（dsh 入口）
{
  const rel = 'bin/dsh.js'
  const inZip = execSync(`tar -xf "${zip}" -O "${rel}"`, { maxBuffer: 1 << 30 })
  const src = readFileSync(tree + rel)
  console.log('bin/dsh.js zip==engine-tree:', sha(inZip) === sha(src) ? 'MATCH' : 'MISMATCH')
}
console.log('engine.sha256 sidecar:', readFileSync('C:/LOCAL/DSHA/repo/out/t27/zip/engine.sha256', 'utf8').trim())
