package com.dsh.shell

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * App 经验记忆 v2 的存储（壳 UI 2.1 · 移植 DSH-Android AppNotes 口径）。
 *
 * 文件：filesDir/app-notes.json（应用私有目录 MODE_PRIVATE，无外部可达面）。
 * 端点：ControlChannel 暴露的 GET/PUT /app-notes 与 PUT /app-notes/item
 * （回环 HTTP，token 门禁）。
 *
 * JSON 契约 v2（信封 + 条目列表，对齐 DSH-Android AppNotes）：
 *   {
 *     "nextId": 13,
 *     "notes": [
 *       { "id": "n12", "pkg": "com.tencent.mm", "appVersion": "8.0.40 (3045)",
 *         "text": "聊天页右上角\"+\"打开更多入口", "kind": "entry",
 *         "createdAt": 1767000000000, "lastConfirmedAt": 1767086400000, "uses": 3 }
 *     ]
 *   }
 *  - id = "n<nextId>" 自增，全局唯一（引用/定位键）；
 *  - kind ∈ entry/trap/fact/route（route 只由自动经验层写，v1 UI 不产生）；
 *  - 顶层旧格式（{pkg:{note,updatedAt}} map）只在首次读取时一次性迁移成信封。
 *
 * 四个真机 bug 的根修（v1 map 契约所致）：
 *  ① getNote(pkg) 返回该包**当前 text**（绝不再返回整条 JSON 串）；
 *  ② putItem 只定位 id+pkg 替换单条，其余条目不动——协议层杜绝整文件重写清库；
 *  ③ UI 预填与行闭包由 t71 按 GET 快照重建（本层只保证读取口径正确）；
 *  ④ 原子写（.tmp+rename），损坏文件按空记忆处理并告警，绝不 throw。
 *
 * 落盘口径：synchronized 单锁串行读-改-写；先更新内存再原子落盘。
 * 主机单测（AppNotesStoreTest）走 File 直调，不依赖 Android 运行时。
 */
object AppNotesStore {
    private const val TAG = "AppNotesStore"

    const val NOTES_FILE = "app-notes.json"

    // ---- 容量与长度（照搬 DSH-Android AppNotes.kt 常量）----
    const val MAX_LEN = 200
    const val MAX_PER_APP = 30
    const val MAX_TOTAL = 2000
    const val MAX_NOTICE = 12

    /** kind 全集（v1 UI 只产 entry/trap/fact；route 留给二期经验层）。 */
    const val KIND_ENTRY = "entry"
    const val KIND_TRAP = "trap"
    const val KIND_FACT = "fact"
    const val KIND_ROUTE = "route"
    val KINDS = listOf(KIND_ENTRY, KIND_TRAP, KIND_FACT, KIND_ROUTE)

    /** 一条笔记的对外快照（列表行数据；updatedAt = lastConfirmedAt）。 */
    data class NoteItem(
        val id: String,
        val pkg: String,
        val text: String,
        val kind: String,
        val updatedAtMs: Long?,
    )

    /** 落盘完整条目（服务端内部记录）。 */
    data class StoredNote(
        val id: String,
        val pkg: String,
        val appVersion: String,
        val text: String,
        val kind: String,
        val createdAt: Long,
        val lastConfirmedAt: Long,
        val uses: Int,
    ) {
        fun toNoteItem() = NoteItem(id, pkg, text, kind, lastConfirmedAt)
    }

    /** 信封。 */
    data class Envelope(val nextId: Int, val notes: List<StoredNote>)

    /** 单条写结果（Outcome 与 DSH 的 Saved/Duplicate/Rejected 一一对应 + NotFound）。 */
    sealed interface PutOutcome {
        data class Saved(val note: NoteItem) : PutOutcome
        /** 同 pkg 内已存在（近似）重复条目（不落库）。 */
        data class Duplicate(val note: NoteItem) : PutOutcome
        data class Rejected(val message: String) : PutOutcome
        data class NotFound(val id: String) : PutOutcome
    }

    private val lock = Any()

    // ================= 纯函数（校验四件套，桌面 JVM 可跑回归） =================

    /**
     * clean 文本：零宽字符直接删除；非空白控制符按空格处理（避免粘字）→ trim →
     * 连续空白折叠为单空格。（DSH 口径 = trim+折叠；我们额外去零宽/控制符，真机验收要求。）
     */
    fun cleanText(text: String): String {
        val sb = StringBuilder()
        for (c in text) when {
            isZeroWidth(c) -> {}
            isControlNonWs(c) -> sb.append(' ')
            else -> sb.append(c)
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun isZeroWidth(c: Char): Boolean =
        c in '\u200B'..'\u200F' || c == '\u2060' || c == '\uFEFF' || c == '\u00AD' || c == '\u2028' || c == '\u2029'

    private fun isControlNonWs(c: Char): Boolean =
        !c.isWhitespace() && (c.code < 0x20 || c.code == 0x7F || (c.code in 0x80..0x9F)) // C0/C1 控制符 + DEL

    /** 隐私正则（照搬 DSH + 密码/token/api-key 类）：命中返回明确 message，否则 null。 */
    fun validateText(text: String): String? = when {
        text.isEmpty() -> "The note is empty."
        text.length > MAX_LEN ->
            "The note is ${text.length} characters; keep it to one sentence of at most $MAX_LEN."
        SECRET_HINT.containsMatchIn(text) ->
            "Not stored: the note looks like it contains a password, token or API key. " +
                "Notes are UI facts only; never store credentials or secrets."
        EMAIL.containsMatchIn(text) || RUN_OF_DIGITS.containsMatchIn(text) || PHONE.containsMatchIn(text) ->
            "Not stored: the note looks like it contains personal data (an email address, " +
                "phone number or long number). Notes are UI facts only."
        else -> null
    }

    private val SECRET_HINT = Regex(
        "(?i)(?:password|passwd|pwd|secret|token|api[_-]?key|access[_-]?key|private[_-]?key|client[_-]?secret)" +
            "(?:\\s*[:=]?\\s*|\\s+is\\s+|\\s+equals\\s+)(\\S{4,})",
    )
    private val RUN_OF_DIGITS = Regex("\\d{6,}")
    private val PHONE = Regex("\\+?\\d(?:[ -]?\\d){6,}")
    private val EMAIL = Regex("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+")

    /** 去重归一化：只留字母数字并小写（"点 右上角「+」" = "点右上角+"）。 */
    fun normalizeForDedup(text: String): String = text.lowercase().filter { it.isLetterOrDigit() }

    /** 字符二元组集合（normalize 后口径）。 */
    fun bigrams(s: String): Set<String> =
        (0 until s.length - 1).map { s.substring(it, it + 2) }.toSet()

    /**
     * 同 pkg 去重：归一化精确匹配，或 bigram Jaccard ≥ 0.8 视为重复。
     * 调用方负责过滤候选（排除自身 id、排除 route 条目）。
     */
    fun duplicateOf(text: String, notes: List<StoredNote>): StoredNote? {
        val n = normalizeForDedup(text)
        notes.firstOrNull { normalizeForDedup(it.text) == n }?.let { return it }
        val a = bigrams(n).takeIf { it.size >= 4 } ?: return null
        return notes.firstOrNull { o ->
            val b = bigrams(normalizeForDedup(o.text))
            b.isNotEmpty() && (a intersect b).size.toDouble() / (a union b).size >= 0.8
        }
    }

    // ================= 文件层（File 直调，测试友好） =================

    /** 记忆文件（filesDir/app-notes.json）。 */
    fun file(context: Context): File = File(context.filesDir, NOTES_FILE)

    /**
     * 读取信封；文件缺失/损坏 → 空记忆（告警，不抛）。
     * 顶层为旧格式 map（{pkg:{note,updatedAt}}）→ 一次性迁移成信封并落盘。
     */
    fun load(file: File): Envelope {
        if (!file.exists()) return Envelope(1, emptyList())
        val raw = runCatching { file.readText() }.getOrNull()
            ?: return warnEmpty(file, "unreadable notes file (read failed)")
        val root = runCatching { JSONObject(raw) }.getOrNull()
            ?: return warnEmpty(file, "unreadable notes file (invalid JSON)")
        return runCatching {
            if (root.has("notes") && root.get("notes") is JSONArray) parseEnvelope(root)
            else migrateLegacy(root, file)
        }.getOrElse { warnEmpty(file, "unreadable notes file: ${it.message}") }
    }

    private fun warnEmpty(file: File, why: String): Envelope {
        Log.w(TAG, "app-notes.json $why, starting from empty")
        return Envelope(1, emptyList())
    }

    /** 旧 map → 信封迁移并立即落盘（一次性；之后文件恒为信封格式）。 */
    private fun migrateLegacy(root: JSONObject, file: File): Envelope {
        val notes = ArrayList<StoredNote>()
        var next = 1
        for (key in root.keys()) {
            val value = root.get(key)
            if (value !is JSONObject) continue
            val note = value.getStringOrNull("note") ?: continue
            val ts = value.longOrNull("updatedAt") ?: System.currentTimeMillis()
            notes.add(StoredNote("n$next", key, "", note, KIND_ENTRY, ts, ts, 0))
            next++
        }
        val env = Envelope(next, notes)
        save(file, env)
        Log.i(TAG, "migrated legacy app-notes map (${notes.size} entries) to envelope format")
        return env
    }

    private fun parseEnvelope(root: JSONObject): Envelope {
        val arr = root.getJSONArray("notes")
        val notes = ArrayList<StoredNote>()
        var maxNext = root.optInt("nextId", 1)
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id", "")
            val numeric = id.removePrefix("n").toIntOrNull()
            if (numeric != null) maxNext = maxOf(maxNext, numeric + 1)
            notes.add(
                StoredNote(
                    id.ifBlank { "n$maxNext" },
                    o.optString("pkg", ""),
                    o.optString("appVersion", ""),
                    o.optString("text", ""),
                    o.optString("kind", KIND_ENTRY).ifBlank { KIND_ENTRY }.coerceIn(KINDS),
                    o.optLong("createdAt", System.currentTimeMillis()),
                    o.optLong("lastConfirmedAt", o.optLong("createdAt", System.currentTimeMillis())),
                    o.optInt("uses", 0),
                ),
            )
        }
        return Envelope(maxNext, notes)
    }

    /** 原子写：.tmp + rename（rename 失败退回复写直文件）。 */
    fun save(file: File, env: Envelope) {
        val root = JSONObject()
        root.put("nextId", env.nextId)
        val arr = JSONArray()
        for (n in env.notes) {
            val o = JSONObject()
            o.put("id", n.id)
            o.put("pkg", n.pkg)
            o.put("appVersion", n.appVersion)
            o.put("text", n.text)
            o.put("kind", n.kind)
            o.put("createdAt", n.createdAt)
            o.put("lastConfirmedAt", n.lastConfirmedAt)
            o.put("uses", n.uses)
            arr.put(o)
        }
        root.put("notes", arr)
        writeAtomic(file, root.toString())
    }

    private fun writeAtomic(target: File, text: String) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        try {
            FileOutputStream(tmp).use { it.write(text.toByteArray(Charsets.UTF_8)) }
            if (!tmp.renameTo(target)) {
                FileOutputStream(target).use { it.write(text.toByteArray(Charsets.UTF_8)) }
                tmp.delete()
            }
        } catch (e: Exception) {
            Log.e(TAG, "app-notes write failed: ${e.message}")
        }
    }

    // ================= 对外 API（Context 快捷重载 → File 直调） =================

    /** 该包当前笔记 text（最新一条；无 → null）。绝不再返回整条 JSON。 */
    fun getNote(context: Context, pkg: String): String? = getNote(file(context), pkg)

    fun getNote(file: File, pkg: String): String? =
        load(file).notes.filter { it.pkg == pkg }.maxByOrNull { it.lastConfirmedAt }?.text

    /** 列表快照（id/pkg/text/kind/updatedAt），存储序。 */
    fun listNotes(context: Context): List<NoteItem> = listNotes(file(context))

    fun listNotes(file: File): List<NoteItem> = load(file).notes.map { it.toNoteItem() }

    /**
     * 单条合并保存（核心修复）：只定位 id+pkg 替换该条，其余条目原样不动。
     * 校验失败 → Rejected(message)；id 不存在 → NotFound；重复 → Duplicate。
     */
    fun putItem(context: Context, item: NoteItem): PutOutcome = putItem(file(context), item)

    fun putItem(file: File, item: NoteItem): PutOutcome = synchronized(lock) {
        val clean = cleanText(item.text)
        validateText(clean)?.let { return@synchronized PutOutcome.Rejected(it) }
        val env = load(file)
        val idx = env.notes.indexOfFirst { it.id == item.id && it.pkg == item.pkg }
        if (idx < 0) return@synchronized PutOutcome.NotFound(item.id)
        val dup = duplicateOf(
            clean,
            env.notes.filter { it.pkg == item.pkg && it.id != item.id && it.kind != KIND_ROUTE },
        )
        dup?.let { return@synchronized PutOutcome.Duplicate(it.toNoteItem()) }
        val old = env.notes[idx]
        val kind = item.kind.ifBlank { old.kind }.coerceIn(KINDS)
        val updated = old.copy(
            text = clean,
            kind = kind,
            lastConfirmedAt = System.currentTimeMillis(),
        )
        val notes = env.notes.toMutableList().also { it[idx] = updated }
        save(file, Envelope(env.nextId, notes))
        PutOutcome.Saved(updated.toNoteItem())
    }

    /**
     * v1 UI 便捷 upsert（按 pkg：存在则替换该包首条，不存在则新增）。
     * 与 putItem 同口径；整文件重写清库在协议层不可能发生。
     */
    fun putNoteForPkg(context: Context, pkg: String, text: String, kind: String = KIND_ENTRY): PutOutcome =
        putNoteForPkg(file(context), pkg, text, kind)

    fun putNoteForPkg(file: File, pkg: String, text: String, kind: String = KIND_ENTRY): PutOutcome =
        synchronized(lock) {
            val clean = cleanText(text)
            validateText(clean)?.let { return@synchronized PutOutcome.Rejected(it) }
            val env = load(file)
            val existing = env.notes.firstOrNull { it.pkg == pkg }
            if (existing != null) {
                // 替换路径：重复判定含该包现有条目（同文重存 = Duplicate，DSH put 口径）。
                val dup = duplicateOf(clean, env.notes.filter { it.pkg == pkg && it.kind != KIND_ROUTE })
                dup?.let { return@synchronized PutOutcome.Duplicate(it.toNoteItem()) }
                val outcome = putItemLocked(file, env, NoteItem(existing.id, pkg, clean, kind, null))
                return@synchronized outcome
            }
            // 新增：容量上限（v1 只做上限拒绝，淘汰列二期）。
            val perApp = env.notes.count { it.pkg == pkg }
            if (perApp >= MAX_PER_APP) {
                return@synchronized PutOutcome.Rejected(
                    "This app already has $MAX_PER_APP notes; remove some before adding.",
                )
            }
            if (env.notes.size >= MAX_TOTAL) {
                return@synchronized PutOutcome.Rejected(
                    "The note store is full ($MAX_TOTAL notes); remove some before adding.",
                )
            }
            val now = System.currentTimeMillis()
            val note = StoredNote("n${env.nextId}", pkg, "", clean, kind.coerceIn(KINDS), now, now, 0)
            val dup = duplicateOf(clean, env.notes.filter { it.kind != KIND_ROUTE })
            dup?.let { return@synchronized PutOutcome.Duplicate(it.toNoteItem()) }
            save(file, Envelope(env.nextId + 1, env.notes + note))
            PutOutcome.Saved(note.toNoteItem())
        }

    /** putItem 的锁内实现（putNoteForPkg 已持锁）。 */
    private fun putItemLocked(file: File, env: Envelope, item: NoteItem): PutOutcome {
        val idx = env.notes.indexOfFirst { it.id == item.id && it.pkg == item.pkg }
        if (idx < 0) return PutOutcome.NotFound(item.id)
        val dup = duplicateOf(
            item.text,
            env.notes.filter { it.pkg == item.pkg && it.id != item.id && it.kind != KIND_ROUTE },
        )
        dup?.let { return PutOutcome.Duplicate(it.toNoteItem()) }
        val old = env.notes[idx]
        val kind = item.kind.ifBlank { old.kind }.coerceIn(KINDS)
        val updated = old.copy(text = item.text, kind = kind, lastConfirmedAt = System.currentTimeMillis())
        val notes = env.notes.toMutableList().also { it[idx] = updated }
        save(file, Envelope(env.nextId, notes))
        return PutOutcome.Saved(updated.toNoteItem())
    }

    /** 删除单条（按 id）；true = 已删。 */
    fun deleteItem(context: Context, id: String): Boolean = deleteItem(file(context), id)

    fun deleteItem(file: File, id: String): Boolean = synchronized(lock) {
        val env = load(file)
        val note = env.notes.firstOrNull { it.id == id } ?: return@synchronized false
        save(file, Envelope(env.nextId, env.notes.filter { it.id != note.id }))
        true
    }

    /** 确认一次使用：uses+1、lastConfirmedAt=now；返回更新后快照（不存在 → null）。 */
    fun updateUses(context: Context, id: String): NoteItem? = updateUses(file(context), id)

    fun updateUses(file: File, id: String): NoteItem? = synchronized(lock) {
        val env = load(file)
        val idx = env.notes.indexOfFirst { it.id == id }
        if (idx < 0) return@synchronized null
        val updated = env.notes[idx].copy(
            uses = env.notes[idx].uses + 1,
            lastConfirmedAt = System.currentTimeMillis(),
        )
        val notes = env.notes.toMutableList().also { it[idx] = updated }
        save(file, Envelope(env.nextId, notes))
        updated.toNoteItem()
    }

    /**
     * GET /app-notes 响应体：信封 + 旧格式镜像（pkg → {note, updatedAt}）。
     * 旧 web-app（t5 经验记忆页）按 {pkg:{note,updatedAt}} 读法继续可用；
     * 新客户端读 notes 数组。pkg 键不会与 nextId/notes 冲突。
     */
    fun envelopeJson(context: Context): JSONObject = envelopeJson(file(context))

    fun envelopeJson(file: File): JSONObject {
        val env = load(file)
        val root = JSONObject()
        root.put("nextId", env.nextId)
        val arr = JSONArray()
        for (n in env.notes) {
            val o = JSONObject()
            o.put("id", n.id)
            o.put("pkg", n.pkg)
            o.put("text", n.text)
            o.put("kind", n.kind)
            o.put("updatedAt", n.lastConfirmedAt)
            o.put("appVersion", n.appVersion)
            o.put("uses", n.uses)
            o.put("lastConfirmedAt", n.lastConfirmedAt)
            arr.put(o)
        }
        root.put("notes", arr)
        // 旧格式镜像：v1 web-app 读 data[pkg].note 不破。
        for (n in env.notes) {
            val legacy = JSONObject()
            legacy.put("note", n.text)
            legacy.put("updatedAt", n.lastConfirmedAt)
            root.put(n.pkg, legacy)
        }
        return root
    }

    /**
     * PUT /app-notes（旧契约整文件写）改口径为**逐 pkg upsert**：
     * body {pkg:{note,updatedAt}} 逐条合并进信封，绝不整文件重写清库。
     * 返回 null=成功，message=失败（400 用）。
     */
    fun putNoteMap(context: Context, body: String): String? = putNoteMap(file(context), body)

    fun putNoteMap(file: File, body: String): String? {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return "body is empty"
        val root = try {
            JSONObject(trimmed)
        } catch (e: JSONException) {
            return "body is not valid JSON: ${e.message}"
        }
        if (root.has("notes")) return "send single items via PUT /app-notes/item instead"
        for (key in root.keys()) {
            val value = root.get(key)
            if (value !is JSONObject) return "entry '$key' must be a JSON object"
            val note = value.getStringOrNull("note") ?: return "entry '$key' is missing the string field 'note'"
            val kind = value.getStringOrNull("kind")?.coerceIn(KINDS) ?: KIND_ENTRY
            when (val r = putNoteForPkg(file, key, note, kind)) {
                is PutOutcome.Rejected -> return r.message
                is PutOutcome.Duplicate -> return "duplicate of ${r.note.id}: ${r.note.text}"
                else -> {}
            }
        }
        return null
    }

    private fun JSONObject.getStringOrNull(key: String): String? = try {
        getString(key)
    } catch (e: Exception) {
        null
    }

    private fun JSONObject.longOrNull(key: String): Long? = try {
        if (has(key) && !isNull(key)) getLong(key) else null
    } catch (e: Exception) {
        null
    }

    private fun String.coerceIn(allowed: List<String>): String = if (this in allowed) this else allowed.first()
}
