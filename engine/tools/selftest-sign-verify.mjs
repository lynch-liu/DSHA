// throwaway selftest：模拟壳侧 android/src/com/dsh/shell/EngineManifest.kt 的
// canonicalWithoutSig + verifyEd25519，独立验 publish-engine.mjs sign 的产物（一次性，不入库）。
// 壳口径：去 sig 对象；键名字典序（UTF-16 码元）；紧凑分隔符；数组保序；字符串标准 JSON 转义；
// null/空串键整键剔除（publishedAt/revertTo/dshVersion/nodeVersion/notes 的 takeIf 语义）。
import { generateKeyPairSync, createPublicKey, createPrivateKey, verify } from 'node:crypto'
import fs from 'node:fs'
import path from 'node:path'
import { spawnSync } from 'node:child_process'

const dir = process.argv[2]
const tool = process.argv[3]

const quote = (s) => JSON.stringify(s) // 等价 org.json JSONObject.quote（本清单字符集内）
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

// 1) 临时密钥对（仅 selftest 用，绝不用于真实发布）
const kp = generateKeyPairSync('ed25519')
fs.writeFileSync(path.join(dir, 'ed25519-priv.pem'), kp.privateKey.export({ type: 'pkcs8', format: 'pem' }))
fs.writeFileSync(path.join(dir, 'ed25519-pub.pem'), kp.publicKey.export({ type: 'spki', format: 'pem' }))

// 2) 复制未签名清单，调用工具 sign（私钥经环境变量传入）
fs.copyFileSync(path.join(dir, 'engine-latest.json'), path.join(dir, 'signed.json'))
const r = spawnSync('node', [tool, 'sign', '--manifest', path.join(dir, 'signed.json'), '--key-id', 'selftest'], {
  env: { ...process.env, ENGINE_SIGN_KEY_FILE: path.join(dir, 'ed25519-priv.pem') },
  stdio: 'inherit',
})
if (r.status !== 0) { console.error('tool sign 失败'); process.exit(1) }

// 3) 独立验签：读回落盘字节 → 壳口径规范化 → Ed25519 验签
const raw = fs.readFileSync(path.join(dir, 'signed.json'), 'utf8')
const doc = JSON.parse(raw)
const canonical = canonicalWithoutSig(doc)
const pub = createPublicKey(fs.readFileSync(path.join(dir, 'ed25519-pub.pem')))
const sigOk = verify(null, Buffer.from(canonical, 'utf8'), pub, Buffer.from(doc.sig.value, 'base64'))
console.log('shell-style independent verify:', sigOk)
console.log('canonical:', canonical.slice(0, 160) + '…')
if (!sigOk) process.exit(1)
console.log('PASS：publisher 签名产物可被壳口径独立验签')
