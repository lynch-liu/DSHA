package com.dsh.shell

import java.io.File

/**
 * allow-version shell switch (t34): writes the version exemption into the profile
 * compatibility.json so the engine side (HostRuntimeModules.readProfileCompatibility)
 * exempts the engines.dsh gate by exact key.
 *
 * Key format matches the engine side: `<pkg>@<installedVersion>` -> runtime version
 * array (exact match, no range parsing). Writes atomically (temp file + rename).
 * Hand-rolled minimal JSON: the harness org.json is a Stub and JSONArray throws.
 */
object EngineVersionExemption {
    private const val REL = "dsh-home/profiles/dsh-mobile/compatibility.json"

    /** Exemption table file (profile config dir, next to cordis.yml). */
    fun file(filesDir: File): File = File(filesDir, REL)

    /** Exemption key: `@dsh-android/plugin-device@0.1.0` (pkg@installed version). */
    fun key(pkg: String, version: String): String = "$pkg@$version"

    private val ENTRY = Regex("\"((?:[^\"\\\\]|\\\\.)*)\"\\s*:\\s*\\[([^\\]]*)]")
    private val STRING = Regex("\"((?:[^\"\\\\]|\\\\.)*)\"")

    /** Read the exemption table; missing/corrupt -> empty map (never throws). */
    fun exemptions(filesDir: File): Map<String, List<String>> = runCatching {
        val f = file(filesDir)
        if (!f.isFile) return@runCatching emptyMap()
        buildMap {
            for (m in ENTRY.findAll(f.readText())) {
                val k = unquote(m.groupValues[1])
                val versions = STRING.findAll(m.groupValues[2]).map { unquote(it.groupValues[1]) }.toList()
                if (versions.isNotEmpty()) put(k, versions)
            }
        }
    }.getOrDefault(emptyMap())

    /** (pkg, version) exempt for runtimeVersion (exact). */
    fun isExempt(filesDir: File, pkg: String, version: String, runtimeVersion: String): Boolean =
        exemptions(filesDir)[key(pkg, version)]?.contains(runtimeVersion) == true

    /** Grant exemption (runtimeVersion joins the key array; idempotent). Returns changed? */
    fun grant(filesDir: File, pkg: String, version: String, runtimeVersion: String): Boolean =
        mutate(filesDir, key(pkg, version), runtimeVersion, add = true)

    /** Revoke exemption; empty array removes the key. Returns changed? */
    fun revoke(filesDir: File, pkg: String, version: String, runtimeVersion: String): Boolean =
        mutate(filesDir, key(pkg, version), runtimeVersion, add = false)

    private fun mutate(filesDir: File, key: String, runtimeVersion: String, add: Boolean): Boolean {
        val table = exemptions(filesDir).toMutableMap()
        val old = table[key] ?: emptyList()
        val list = old.toMutableList()
        val changed = when {
            add && runtimeVersion in list -> false         // idempotent grant
            add -> list.add(runtimeVersion)
            else -> list.remove(runtimeVersion)
        }
        if (!changed) return false
        if (list.isEmpty()) table.remove(key) else table[key] = list
        write(filesDir, table)
        return true
    }

    private fun write(filesDir: File, table: Map<String, List<String>>) {
        val sb = StringBuilder("{")
        table.entries.forEachIndexed { i, (k, versions) ->
            if (i > 0) sb.append(',')
            sb.append(quote(k)).append(':').append('[')
                .append(versions.joinToString(",") { quote(it) }).append(']')
        }
        sb.append('}')
        val target = file(filesDir)
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(sb.toString())
        if (!tmp.renameTo(target)) {
            // rename failed (cross-device etc.): overwrite-write fallback.
            target.writeText(sb.toString())
            tmp.delete()
        }
    }

    private fun quote(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun unquote(s: String): String = s.replace("\\\"", "\"").replace("\\\\", "\\")
}
