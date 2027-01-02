package com.dsh.shell

import org.json.JSONObject
import java.io.File
import java.security.KeyFactory
import java.security.PublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * M3 引擎升级 · 受信发布密钥（Ed25519）。
 *
 * 清单验签的公钥不写死在壳里：构建/发布流程把受信密钥（keyId -> base64
 * SubjectPublicKeyInfo）落到 files/engine-trusted-keys.json，清单校验时按
 * sig.keyId 取钥。文件缺失或 keyId 无匹配 → KEY_UNKNOWN（拒绝，绝不放宽）。
 */
object EngineKeys {
    const val FILE_NAME = "engine-trusted-keys.json"

    /** 读取受信密钥表；文件缺失/损坏返回空表（调用方按 KEY_UNKNOWN 拒绝）。 */
    fun load(filesDir: File): Map<String, PublicKey> = runCatching {
        val f = File(filesDir, FILE_NAME)
        if (!f.isFile) return@runCatching emptyMap()
        val o = JSONObject(f.readText())
        val keys = mutableMapOf<String, PublicKey>()
        val ids = o.optJSONArray("keys") ?: return@runCatching emptyMap()
        for (i in 0 until ids.length()) {
            val e = ids.getJSONObject(i)
            val keyId = e.optString("keyId").takeIf { it.isNotEmpty() } ?: continue
            val b64 = e.optString("publicKey").takeIf { it.isNotEmpty() } ?: continue
            runCatching {
                val spec = X509EncodedKeySpec(Base64.getDecoder().decode(b64))
                val key = KeyFactory.getInstance("Ed25519").generatePublic(spec)
                keys[keyId] = key
            }.onFailure { /* 单钥坏跳过，不影响其余钥 */ }
        }
        keys
    }.getOrDefault(emptyMap())

    /** 便捷：当前受信 keyId 集合（诊断用）。 */
    fun keyIds(filesDir: File): Set<String> = load(filesDir).keys
}
