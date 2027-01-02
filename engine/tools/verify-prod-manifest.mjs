// t11 收尾验证：未认证下载的发布清单用生产公钥按壳口径验签（一次性，不入库）
import { createPublicKey, verify } from 'node:crypto'
import fs from 'node:fs'

const keyFile = process.argv[2]
const manifestFile = process.argv[3]

const quote = (s) => JSON.stringify(s)
const canon = (v) => {
  if (v === null || v === undefined) return 'null'
  if (Array.isArray(v)) return '[' + v.map(canon).join(',') + ']'
  if (typeof v === 'object') {
    return '{' + Object.keys(v).sort((a, b) => (a < b ? -1 : a > b ? 1 : 0))
      .map((k) => `${quote(k)}:${canon(v[k])}`).join(',') + '}'
  }
  if (typeof v === 'string') return quote(v)
  return String(v)
}
const strip = (v) => {
  if (v === null || v === undefined) return undefined
  if (typeof v === 'string' && v.length === 0) return undefined
  if (Array.isArray(v)) return v.map(strip).filter((x) => x !== undefined)
  if (typeof v === 'object') {
    const out = {}
    for (const k of Object.keys(v)) {
      const s = strip(v[k])
      if (s !== undefined) out[k] = s
    }
    return out
  }
  return v
}
const canonicalWithoutSig = (doc) => {
  const rest = strip(doc)
  delete rest.sig
  return canon(rest)
}

const keyDoc = JSON.parse(fs.readFileSync(keyFile, 'utf8'))
const key = keyDoc.keys.find((k) => k.keyId === 'dsh-prod-20261228')
if (!key) { console.error('production key not found'); process.exit(1) }
const pub = createPublicKey(`-----BEGIN PUBLIC KEY-----\n${key.publicKey.match(/.{1,64}/g).join('\n')}\n-----END PUBLIC KEY-----\n`)

const raw = fs.readFileSync(manifestFile, 'utf8')
const doc = JSON.parse(raw)
const canonical = canonicalWithoutSig(doc)
const sigOk = verify(null, Buffer.from(canonical, 'utf8'), pub, Buffer.from(doc.sig.value, 'base64'))
console.log('shell-style production-key verify:', sigOk)
console.log('sig.keyId:', doc.sig.keyId, '| algo:', doc.sig.algo)
console.log('zip:', doc.zip.name, doc.zip.size)
if (!sigOk) process.exit(1)
console.log('PASS：发布清单已换生产签名并可按生产公钥验签')
