package com.dsh.shell

import org.json.JSONArray
import org.json.JSONObject
import java.security.PublicKey
import java.util.Base64

/**
 * M3 引擎升级 · 更新清单（engine-latest.json，PRD §7.3）模型 + 校验。
 *
 * 清单结构（format 1）：
 * {
 *   "format": 1, "channel": "stable",
 *   "engine": {"version": "0.4.0", "dshVersion": "...", "nodeVersion": "..."},
 *   "zip": {"name": "engine-0.4.0.zip", "size": 123, "sha256": "...", "urls": ["..."]},
 *   "sig": {"algo": "ed25519", "value": "<base64>", "keyId": "key-2026-01"},
 *   "compat": {"minShellVersionCode": 100, "bridgeProtocol": 1, "abi": ["arm64-v8a"], "minSdk": 34},
 *   "notes": {"zh": "...", "en": "..."}, "publishedAt": 1766000000000, "revertTo": "0.3.0"
 * }
 *
 * 校验固定顺序（PRD §7.3，不可重排）：format -> abi/minSdk -> minShellVersionCode
 * -> keyId -> 签名。sha256 在下载后、解压路径越界在解压时、探针在切换后——
 * 任何一步失败都不得切换 current。
 *
 * 纯逻辑模块：无 Android 依赖，fixture 单测可直接跑（android.jar 为编译期 stub）。
 */
object EngineManifest {
    const val FORMAT = 1
    const val ALGO_ED25519 = "ed25519"

    data class EngineInfo(val version: String, val dshVersion: String?, val nodeVersion: String?)
    data class ZipInfo(val name: String, val size: Long, val sha256: String, val urls: List<String>)
    data class Compat(val minShellVersionCode: Int, val bridgeProtocol: Int, val abis: List<String>, val minSdk: Int)
    data class SigInfo(val algo: String, val value: String, val keyId: String)
    data class Notes(val zh: String?, val en: String?)
    data class Manifest(
        val format: Int,
        val channel: String,
        val engine: EngineInfo,
        val zip: ZipInfo,
        val sig: SigInfo,
        val compat: Compat,
        val notes: Notes,
        val publishedAt: Long?,
        val revertTo: String?,
    )

    open class CheckResult {
        data class Ok(val manifest: Manifest) : CheckResult()
        data class Rejected(val code: String, val detail: String) : CheckResult()
    }

    /** 解析原始 JSON；结构错误返回 null（由调用方记 MANIFEST_FORMAT）。 */
    fun parse(raw: String): Manifest? = runCatching {
        val root = JSONObject(raw)
        val engine = root.getJSONObject("engine")
        val zip = root.getJSONObject("zip")
        val sig = root.getJSONObject("sig")
        val compat = root.getJSONObject("compat")
        val notes = root.optJSONObject("notes")
        Manifest(
            format = root.getInt("format"),
            channel = root.getString("channel"),
            engine = EngineInfo(
                version = engine.getString("version"),
                dshVersion = engine.optString("dshVersion").takeIf { it.isNotEmpty() },
                nodeVersion = engine.optString("nodeVersion").takeIf { it.isNotEmpty() },
            ),
            zip = ZipInfo(
                name = zip.getString("name"),
                size = zip.getLong("size"),
                sha256 = zip.getString("sha256"),
                urls = zip.optJSONArray("urls")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
            ),
            sig = SigInfo(
                algo = sig.getString("algo"),
                value = sig.getString("value"),
                keyId = sig.getString("keyId"),
            ),
            compat = Compat(
                minShellVersionCode = compat.getInt("minShellVersionCode"),
                bridgeProtocol = compat.optInt("bridgeProtocol", 0),
                abis = compat.optJSONArray("abi")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
                minSdk = compat.getInt("minSdk"),
            ),
            notes = Notes(
                zh = notes?.optString("zh")?.takeIf { it.isNotEmpty() },
                en = notes?.optString("en")?.takeIf { it.isNotEmpty() },
            ),
            publishedAt = root.optLong("publishedAt", 0L).takeIf { it > 0 },
            revertTo = root.optString("revertTo").takeIf { it.isNotEmpty() },
        )
    }.getOrNull()

    /**
     * 清单级校验（固定顺序）。sha256/路径/探针不在本函数——它们发生在
     * 下载后与切换后。detail 仅供调用方排障，永不落盘（PRD §7.5 白名单日志）。
     */
    fun validate(
        m: Manifest,
        trustedKeys: Map<String, PublicKey>,
        deviceAbis: List<String>,
        deviceSdkInt: Int,
        shellVersionCode: Int,
    ): CheckResult {
        // 1) format
        if (m.format != FORMAT) return CheckResult.Rejected("MANIFEST_FORMAT", "format=${m.format}")
        if (m.zip.name.isBlank() || m.zip.sha256.length != 64 || m.zip.urls.isEmpty()) {
            return CheckResult.Rejected("MANIFEST_FORMAT", "zip fields incomplete")
        }
        if (!m.zip.sha256.matches(Regex("^[0-9a-fA-F]{64}$"))) {
            return CheckResult.Rejected("MANIFEST_FORMAT", "sha256 not lowercase hex 64")
        }
        // 2) abi / minSdk
        val abis = m.compat.abis
        if (abis.isEmpty() || abis.any { it.isBlank() }) {
            return CheckResult.Rejected("MANIFEST_COMPAT", "abi list empty")
        }
        if (deviceAbis.isEmpty() || abis.none { it in deviceAbis }) {
            return CheckResult.Rejected("MANIFEST_COMPAT", "abi ${abis.joinToString()} not on device")
        }
        if (m.compat.minSdk > deviceSdkInt) {
            return CheckResult.Rejected("MANIFEST_COMPAT", "minSdk=${m.compat.minSdk} > device=$deviceSdkInt")
        }
        // 3) minShellVersionCode（壳太旧则清单整体不认）
        if (m.compat.minShellVersionCode > shellVersionCode) {
            return CheckResult.Rejected("MANIFEST_SHELL", "minShellVersionCode=${m.compat.minShellVersionCode} > shell=$shellVersionCode")
        }
        // 4) keyId（必须内置且未撤销）
        val key = trustedKeys[m.sig.keyId]
        if (key == null) return CheckResult.Rejected("KEY_UNKNOWN", "keyId=${m.sig.keyId}")
        // 5) 签名（Ed25519 over 去 sig 字段的规范化 JSON）
        if (m.sig.algo != ALGO_ED25519) return CheckResult.Rejected("SIG_ALGO", "algo=${m.sig.algo}")
        val canonical = canonicalWithoutSig(m)
        if (!verifyEd25519(canonical, m.sig.value, key)) {
            return CheckResult.Rejected("SIG_VERIFY", "signature invalid")
        }
        return CheckResult.Ok(m)
    }

    /** 去 sig 字段的规范化 JSON：键名字典序、紧凑分隔符、数组保序。 */
    fun canonicalWithoutSig(m: Manifest): String {
        val root = JSONObject()
        root.put("format", m.format)
        root.put("channel", m.channel)
        val engine = JSONObject()
        engine.put("version", m.engine.version)
        m.engine.dshVersion?.let { engine.put("dshVersion", it) }
        m.engine.nodeVersion?.let { engine.put("nodeVersion", it) }
        root.put("engine", engine)
        val zip = JSONObject()
        zip.put("name", m.zip.name)
        zip.put("size", m.zip.size)
        zip.put("sha256", m.zip.sha256)
        zip.put("urls", JSONArray(m.zip.urls))
        root.put("zip", zip)
        val compat = JSONObject()
        compat.put("minShellVersionCode", m.compat.minShellVersionCode)
        compat.put("bridgeProtocol", m.compat.bridgeProtocol)
        compat.put("abi", JSONArray(m.compat.abis))
        compat.put("minSdk", m.compat.minSdk)
        root.put("compat", compat)
        val notes = JSONObject()
        m.notes.zh?.let { notes.put("zh", it) }
        m.notes.en?.let { notes.put("en", it) }
        root.put("notes", notes)
        m.publishedAt?.let { root.put("publishedAt", it) }
        m.revertTo?.let { root.put("revertTo", it) }
        return canonicalize(root)
    }

    /** 原始 JSON 便捷重载：去掉 sig 键后规范化（签名前算）。 */
    fun canonicalWithoutSig(root: JSONObject): String {
        val out = JSONObject()
        for (key in root.keys()) if (key != "sig") out.put(key, root[key])
        return canonicalize(out)
    }

    private fun canonicalize(v: Any?): String = when (v) {
        is JSONObject -> "{" +
            v.keys().asSequence().sorted().joinToString(",") { "\"$it\":${canonicalize(v[it])}" } +
            "}"
        is JSONArray -> "[" + (0 until v.length()).joinToString(",") { canonicalize(v[it]) } + "]"
        is String -> JSONObject.quote(v)
        null -> "null"
        else -> v.toString()
    }

    fun verifyEd25519(canonical: String, base64Signature: String, key: PublicKey): Boolean = runCatching {
        val sig = java.security.Signature.getInstance("Ed25519")
        sig.initVerify(key)
        sig.update(canonical.toByteArray(Charsets.UTF_8))
        sig.verify(Base64.getDecoder().decode(base64Signature))
    }.getOrDefault(false)

    // ---- semver（只升不降：PRD §7.5 硬规则 1）----

    /** "x.y.z"（可选 -prerelease）比较；无法解析视为最低。 */
    data class Semver(val major: Int, val minor: Int, val patch: Int, val prerelease: String?) {
        companion object {
            fun parse(s: String?): Semver? {
                if (s.isNullOrBlank()) return null
                val core = s.trim().substringBefore('-')
                val parts = core.split('.')
                if (parts.size != 3) return null
                val nums = parts.map { it.toIntOrNull() }
                if (nums.any { it == null }) return null
                return Semver(nums[0]!!, nums[1]!!, nums[2]!!, s.trim().substringAfter('-', "").takeIf { it.isNotEmpty() })
            }
        }
    }

    /** 严格大于（预发布版低于同号正式版）。任一无法解析 → false。 */
    fun strictlyGreater(candidate: String?, current: String?): Boolean {
        val a = Semver.parse(candidate) ?: return false
        val b = Semver.parse(current) ?: return false
        val cmp = compareValuesBy(a, b, { it.major }, { it.minor }, { it.patch })
        if (cmp != 0) return cmp > 0
        // 正式版 > 预发布版；双预发布按字典序
        return when {
            a.prerelease == null && b.prerelease != null -> true
            a.prerelease != null && b.prerelease == null -> false
            a.prerelease != null -> a.prerelease > b.prerelease!!
            else -> false
        }
    }
}
