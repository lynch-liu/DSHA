// throwaway drill：拉取已上传的 engine-latest.json，按壳口径独立验签（一次性，演练后删除）
import { createPublicKey, verify } from 'node:crypto'
import fs from 'node:fs'

const privKeyFile = process.argv[2] // 演练私钥（仅用于派生公钥，用后即删）
const manifestUrl = process.argv[3]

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

// 1) 从演练私钥派生公钥（不导出、不落盘明文公钥文件）
const privPem = fs.readFileSync(privKeyFile, 'utf8')
const pub = createPublicKey(privPem)

// 2) 读取清单（本地文件路径或 http(s) URL）
const isUrl = /^https?:\/\//.test(manifestUrl)
const res = isUrl ? await fetch(manifestUrl) : { ok: true, text: async () => fs.readFileSync(manifestUrl, 'utf8') }
if (!res.ok) { console.error(`load manifest failed: ${res.status || 'local read error'}`); process.exit(1) }
const raw = await res.text()
const doc = JSON.parse(raw)
console.log(`fetched manifest: ${manifestUrl} (${raw.length} bytes)`)

// 3) 壳口径验签
const canonical = canonicalWithoutSig(doc)
const sigOk = verify(null, Buffer.from(canonical, 'utf8'), pub, Buffer.from(doc.sig.value, 'base64'))
console.log('shell-style verify:', sigOk)
console.log('sig.keyId:', doc.sig.keyId, '| publishedAt:', doc.publishedAt, '| channel:', doc.channel)
console.log('zip:', doc.zip.name, doc.zip.size, doc.zip.sha256.slice(0, 16) + '…')
console.log('zip url:', doc.zip.urls[0])
if (!sigOk) process.exit(1)
console.log('PASS：远端清单签名可按壳口径独立验签')
