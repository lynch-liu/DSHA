package com.dsh.shell

/**
 * DSH 0.4 用户补丁层无损合并（BUG-PERSIST-1 根治）。
 *
 * DSH 0.4 起 profiles/dsh-mobile/cordis.yml 只是静态 `[]`（"Edit cordis.patch.yml, not this
 * file."），ConfigEditor 把**全部**用户设置——深浅色（ui-theme）、dsh-claude-style 品牌/配色、
 * 语言、默认模型、自定义模型供应商、插件管理开关——写进 profiles/dsh-mobile/cordis.patch.yml
 * （@deepseek-ai/dsh-settings README §12、dsh-config-editor documentPath=patchPath）。
 *
 * 旧口径把该文件当「壳层拥有」每次启动整份覆盖 → 每次重启设置全部回出厂（Find N3 / 一加实测：
 * deepseek 主题 + 深色 → claude + 浅色）。新口径：
 *  - 目标文件不存在 → 模板原样落盘（首装）。
 *  - 目标文件存在 → 只把模板里「用户文件没有、且从未补过」的顶层条目追加到末尾；
 *    用户已有条目（同 id / 同 insert 行）一字不改；用户主动删掉的已补条目不再回灌
 *    （已补条目键记在 DSH_HOME/.cordis-patch-seeded）。
 *  - 用户文件结构无法识别 → 一字不动（宁可缺新条目也不毁用户配置）。
 *
 * 只按顶层 YAML 序列切块（列 0 的 `- `），不引入 YAML 依赖；条目键：
 *  `id:<id>`（id 定向补丁）、`insert:<id,...>`（无 id insert 行）、`raw:<规范化正文>`（其他）。
 */
object ProfilePatchMerge {
    /** 已补模板条目键清单（DSH_HOME 根 dotfile，壳层所有，引擎不读）。 */
    const val SEEDED_MANIFEST = ".cordis-patch-seeded"

    class Entry(val key: String, val preface: List<String>, val body: List<String>)

    class Parsed(
        val header: List<String>,
        val entries: List<Entry>,
        val trailer: List<String>,
        val flowEmpty: Boolean,
        val parseable: Boolean,
    )

    /**
     * @param text 合并后文本；null 表示目标文件无需改写。
     * @param ok false 表示结构无法识别、未做任何处理（调用方不得更新已补清单）。
     */
    class Result(val text: String?, val templateKeys: List<String>, val appended: List<String>, val ok: Boolean)

    private val ID_LINE = Regex("""^\s*(?:-\s+)?id:\s*(.+?)\s*$""")

    private fun isEntryStart(line: String) = line == "-" || line.startsWith("- ")

    private fun scalar(raw: String): String {
        var v = raw
        val hash = Regex("""\s+#""").find(v)
        if (hash != null) v = v.substring(0, hash.range.first)
        v = v.trim()
        if (v.length >= 2 && ((v.startsWith('"') && v.endsWith('"')) || (v.startsWith('\'') && v.endsWith('\'')))) {
            v = v.substring(1, v.length - 1)
        }
        return v
    }

    private fun indentOf(line: String) = line.length - line.trimStart().length

    private fun meaningful(line: String) = line.isNotBlank() && !line.trimStart().startsWith("#")

    fun keyOf(body: List<String>): String {
        val first = body.first().removePrefix("-").trim()
        ID_LINE.matchEntire(first)?.let { return "id:" + scalar(it.groupValues[1]) }
        if (first == "insert:" || first.startsWith("insert: #")) {
            val rest = body.drop(1).filter { meaningful(it) }
            val items = rest.filter { it.trimStart().startsWith("- ") }
            if (items.isNotEmpty()) {
                val itemIndent = items.minOf { indentOf(it) }
                val ids = mutableListOf<String>()
                var i = 0
                while (i < rest.size) {
                    val line = rest[i]
                    if (indentOf(line) == itemIndent && line.trimStart().startsWith("- ")) {
                        val head = ID_LINE.matchEntire(line)
                        if (head != null) {
                            ids.add(scalar(head.groupValues[1]))
                        } else {
                            // `- name: x` 后续行 `  id: y`（同一 item 内，缩进 itemIndent+2）
                            var j = i + 1
                            while (j < rest.size && indentOf(rest[j]) > itemIndent) {
                                if (indentOf(rest[j]) == itemIndent + 2) {
                                    ID_LINE.matchEntire(rest[j])?.let { ids.add(scalar(it.groupValues[1])) }
                                }
                                j++
                            }
                        }
                    }
                    i++
                }
                if (ids.isNotEmpty()) return "insert:" + ids.joinToString(",")
            }
        } else {
            // `- name: x` + `  id: y` 形式的 id 定向补丁
            for (line in body.drop(1)) {
                if (indentOf(line) == 2) ID_LINE.matchEntire(line)?.let { return "id:" + scalar(it.groupValues[1]) }
            }
        }
        return "raw:" + body.filter { meaningful(it) }.joinToString("\u0001") { it.trim() }
    }

    fun parse(text: String): Parsed {
        val lines = text.replace("\r", "").split("\n").let { if (it.isNotEmpty() && it.last().isEmpty()) it.dropLast(1) else it }
        val header = mutableListOf<String>()
        val entries = mutableListOf<Entry>()
        var pending = mutableListOf<String>()
        var preface: List<String> = emptyList()
        var body: MutableList<String>? = null
        var flowEmpty = false
        var parseable = true
        fun flush() {
            body?.let { entries.add(Entry(keyOf(it), preface, it.toList())) }
            body = null
        }
        for (line in lines) {
            when {
                isEntryStart(line) -> {
                    if (body == null && entries.isEmpty()) {
                        header.addAll(pending)
                        preface = emptyList()
                    } else {
                        flush()
                        preface = pending.toList()
                    }
                    pending = mutableListOf()
                    body = mutableListOf(line)
                }
                line.isBlank() || line.startsWith("#") -> pending.add(line)
                line.first().isWhitespace() -> {
                    val b = body
                    if (b != null) {
                        b.addAll(pending)
                        pending.clear()
                        b.add(line)
                    } else if (line.trimStart().startsWith("#")) {
                        pending.add(line)
                    } else {
                        parseable = false
                    }
                }
                line.trim() == "[]" && body == null && entries.isEmpty() -> flowEmpty = true
                else -> parseable = false
            }
        }
        if (body == null && entries.isEmpty()) {
            header.addAll(pending)
            pending = mutableListOf()
        }
        flush()
        return Parsed(header, entries, pending, flowEmpty, parseable)
    }

    fun merge(userText: String?, templateText: String, seeded: Set<String>): Result {
        val t = parse(templateText)
        val templateKeys = t.entries.map { it.key }.distinct()
        if (!t.parseable) return Result(null, templateKeys, emptyList(), ok = false)
        if (userText == null) return Result(templateText, templateKeys, templateKeys, ok = true)
        val u = parse(userText)
        if (!u.parseable) return Result(null, templateKeys, emptyList(), ok = false)
        val have = u.entries.map { it.key }.toMutableSet()
        val toAdd = mutableListOf<Entry>()
        for (e in t.entries) {
            if (e.key in have || e.key in seeded) continue
            have.add(e.key)
            toAdd.add(e)
        }
        if (toAdd.isEmpty()) return Result(null, templateKeys, emptyList(), ok = true)
        val out = StringBuilder()
        val userLines = userText.replace("\r", "").split("\n").toMutableList()
        if (u.flowEmpty) userLines.removeAll { it.trim() == "[]" }
        while (userLines.isNotEmpty() && userLines.last().isBlank()) userLines.removeAt(userLines.size - 1)
        userLines.forEach { out.append(it).append('\n') }
        for (e in toAdd) {
            if (out.isNotEmpty()) out.append('\n')
            out.append("# dsha-shell: added by app update (missing shell entry)\n")
            e.preface.dropWhile { it.isBlank() }.forEach { out.append(it).append('\n') }
            e.body.forEach { out.append(it).append('\n') }
        }
        return Result(out.toString(), templateKeys, toAdd.map { it.key }, ok = true)
    }
}
