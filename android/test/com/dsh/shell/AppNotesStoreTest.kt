package com.dsh.shell

import org.json.JSONObject
import java.io.File

/**
 * 壳 UI 2.1 · t70 AppNotesStore 信封契约主机单测（纯 JVM，File 直调，不依赖 Android 运行时）。
 *
 * 覆盖（t70 验收口径）：
 *  1. 信封读写：save/load 往返保真（id/pkg/kind/uses/时间戳）。
 *  2. 单条合并：putItem 只动定位 id+pkg 的条目，其余应用条目原样保留（真机 bug② 根修）。
 *  3. 旧格式迁移：{pkg:{note,updatedAt}} map → 一次性迁移成信封。
 *  4. 校验四件套：clean 文本、≤200、隐私正则、去重（Jaccard≥0.8）。
 *  5. 损坏文件兜底：坏 JSON → 空记忆，不抛。
 * 另：getNote 返回 text 非 JSON；deleteItem；updateUses；NotFound；putNoteForPkg upsert；putNoteMap。
 *
 * 运行：
 *   kotlinc -jvm-target 17 -cp <classpath-combined.jar> -d out <src...> <test>
 *   java -cp out;<json-real.jar>;<classpath-combined.jar>;<kotlin-stdlib.jar> com.dsh.shell.AppNotesStoreTest
 */
object AppNotesStoreTest {
    private var failures = 0

    private fun check(name: String, condition: Boolean, detail: () -> String = { "" }) {
        if (condition) println("PASS " + name)
        else {
            failures += 1
            println("FAIL " + name + " :: " + detail())
        }
    }

    private fun tmp(): File = File(System.getProperty("java.io.tmpdir"), "app-notes-test-${System.nanoTime()}.json")

    @JvmStatic
    fun main(args: Array<String>) {
        // ---- 1. 信封读写 ----
        val f = tmp()
        val env = AppNotesStore.Envelope(
            3,
            listOf(
                AppNotesStore.StoredNote("n1", "com.a", "1.0", "聊天页右上角「+」", AppNotesStore.KIND_ENTRY, 100L, 200L, 2),
                AppNotesStore.StoredNote("n2", "com.b", "2.0", "相册页长按多选", AppNotesStore.KIND_TRAP, 300L, 400L, 0),
            ),
        )
        AppNotesStore.save(f, env)
        val loaded = AppNotesStore.load(f)
        check("envelope roundtrip count", loaded.notes.size == 2)
        check("envelope roundtrip id", loaded.notes[0].id == "n1")
        check("envelope roundtrip pkg", loaded.notes[1].pkg == "com.b")
        check("envelope roundtrip kind", loaded.notes[1].kind == AppNotesStore.KIND_TRAP)
        check("envelope roundtrip uses", loaded.notes[0].uses == 2)
        check("envelope roundtrip timestamps", loaded.notes[0].createdAt == 100L && loaded.notes[0].lastConfirmedAt == 200L)
        check("envelope nextId preserved", loaded.nextId == 3)
        // 新增条目后 nextId 自增。
        AppNotesStore.putNoteForPkg(f, "com.c", "相机页双指缩放")
        check("nextId increments on add", AppNotesStore.load(f).nextId == 4)
        f.delete()

        // ---- 2. 单条合并不丢其它应用（真机 bug②）----
        val f2 = tmp()
        AppNotesStore.save(f2, AppNotesStore.Envelope(2, listOf(
            AppNotesStore.StoredNote("n1", "com.a", "", "笔记甲", AppNotesStore.KIND_ENTRY, 1L, 1L, 0),
            AppNotesStore.StoredNote("n2", "com.b", "", "笔记乙", AppNotesStore.KIND_ENTRY, 2L, 2L, 0),
            AppNotesStore.StoredNote("n3", "com.c", "", "笔记丙", AppNotesStore.KIND_ENTRY, 3L, 3L, 0),
        )))
        val r = AppNotesStore.putItem(f2, AppNotesStore.NoteItem("n2", "com.b", "笔记乙改", AppNotesStore.KIND_TRAP, null))
        check("putItem saved", r is AppNotesStore.PutOutcome.Saved)
        val after = AppNotesStore.load(f2)
        check("merge keeps other apps (a)", after.notes.any { it.id == "n1" && it.pkg == "com.a" && it.text == "笔记甲" })
        check("merge keeps other apps (c)", after.notes.any { it.id == "n3" && it.pkg == "com.c" && it.text == "笔记丙" })
        check("merge replaced target", after.notes.single { it.id == "n2" }.text == "笔记乙改")
        check("merge kind updated", after.notes.single { it.id == "n2" }.kind == AppNotesStore.KIND_TRAP)
        f2.delete()

        // ---- 3. 旧格式迁移 ----
        val f3 = tmp()
        f3.writeText(
            """{"com.a": {"note": "旧笔记甲", "updatedAt": 1735000000000}, "com.b": {"note": "旧笔记乙"}}""",
            Charsets.UTF_8,
        )
        val migrated = AppNotesStore.load(f3)
        check("legacy migrated count", migrated.notes.size == 2)
        check("legacy migrated pkg set", migrated.notes.map { it.pkg }.toSet() == setOf("com.a", "com.b"))
        check("legacy migrated text a", migrated.notes.first { it.pkg == "com.a" }.text == "旧笔记甲")
        check("legacy migrated text b", migrated.notes.first { it.pkg == "com.b" }.text == "旧笔记乙")
        check("legacy migrated ts", migrated.notes.first { it.pkg == "com.a" }.lastConfirmedAt == 1735000000000L)
        // 迁移后文件已是信封格式（再次读取不再走 map 分支）。
        val again = AppNotesStore.load(f3)
        check("legacy file is envelope now", again.notes.size == 2)
        // 迁移后 GET 契约：信封 + 旧镜像。
        val json = AppNotesStore.envelopeJson(f3)
        check("envelope json has notes array", json.has("notes") && json.get("notes") is org.json.JSONArray)
        check("envelope json has legacy mirror", json.getJSONObject("com.a").getString("note") == "旧笔记甲")
        f3.delete()

        // ---- 4. 校验四件套 ----
        check("clean: zero-width", AppNotesStore.cleanText("点\u200B右上角\u2060「+」") == "点右上角「+」")
        check("clean: controls", AppNotesStore.cleanText("a\u0001b\u0007c") == "a b c")
        check("clean: whitespace", AppNotesStore.cleanText("  需要  横屏 ") == "需要 横屏")
        check("validate: empty", AppNotesStore.validateText("") != null)
        check("validate: 201 chars", AppNotesStore.validateText("x".repeat(201)) != null)
        check("validate: 200 ok", AppNotesStore.validateText("x".repeat(200)) == null)
        check("validate: password", AppNotesStore.validateText("my password is hunter2") != null)
        check("validate: token", AppNotesStore.validateText("refresh token: abc12345") != null)
        check("validate: api-key", AppNotesStore.validateText("api_key: 0123456789") != null)
        check("validate: email", AppNotesStore.validateText("mail me at a@b.com") != null)
        check("validate: long digits", AppNotesStore.validateText("order 1234567890") != null)
        check("validate: plain ok", AppNotesStore.validateText("聊天页右上角「+」打开更多入口") == null)
        val stored4 = listOf(AppNotesStore.StoredNote("n1", "p", "", "聊天页右上角「+」打开更多入口", AppNotesStore.KIND_ENTRY, 1L, 1L, 0))
        check("dedup: exact", AppNotesStore.duplicateOf("聊天页右上角「+」打开更多入口", stored4) != null)
        check("dedup: paraphrase", AppNotesStore.duplicateOf("聊天页右上角「+」打开更多入口列表", stored4) != null)
        check("dedup: distinct", AppNotesStore.duplicateOf("相册页长按多选", stored4) == null)

        // putItem 校验失败不落盘。
        val f4 = tmp()
        AppNotesStore.save(f4, AppNotesStore.Envelope(1, listOf(
            AppNotesStore.StoredNote("n1", "com.a", "", "笔记甲", AppNotesStore.KIND_ENTRY, 1L, 1L, 0),
        )))
        val rej = AppNotesStore.putItem(f4, AppNotesStore.NoteItem("n1", "com.a", "password: hunter2", AppNotesStore.KIND_ENTRY, null))
        check("putItem rejects secret", rej is AppNotesStore.PutOutcome.Rejected)
        check("putItem rejection message clear", (rej as AppNotesStore.PutOutcome.Rejected).message.contains("password"))
        check("putItem rejection no write", AppNotesStore.load(f4).notes.single().text == "笔记甲")
        // putItem 未知 id → NotFound。
        val nf = AppNotesStore.putItem(f4, AppNotesStore.NoteItem("n999", "com.a", "x", AppNotesStore.KIND_ENTRY, null))
        check("putItem unknown id 404", nf is AppNotesStore.PutOutcome.NotFound)
        // putItem 去重 → Duplicate（同包两条，以 n2 提交与 n1 相同的文本）。
        AppNotesStore.save(f4, AppNotesStore.Envelope(2, listOf(
            AppNotesStore.StoredNote("n1", "com.a", "", "笔记甲", AppNotesStore.KIND_ENTRY, 1L, 1L, 0),
            AppNotesStore.StoredNote("n2", "com.a", "", "笔记乙", AppNotesStore.KIND_ENTRY, 2L, 2L, 0),
        )))
        val dup = AppNotesStore.putItem(f4, AppNotesStore.NoteItem("n2", "com.a", "笔记甲", AppNotesStore.KIND_ENTRY, null))
        check("putItem duplicate rejected", dup is AppNotesStore.PutOutcome.Duplicate)
        f4.delete()

        // ---- 5. 损坏文件兜底 ----
        val f5 = tmp()
        f5.writeText("{oops not json", Charsets.UTF_8)
        val corrupt = AppNotesStore.load(f5)
        check("corrupt file → empty memory", corrupt.notes.isEmpty())
        // 损坏后仍可写（按空记忆续写）。
        AppNotesStore.putNoteForPkg(f5, "com.a", "恢复后的笔记")
        check("write after corrupt ok", AppNotesStore.getNote(f5, "com.a") == "恢复后的笔记")
        f5.delete()
        // 空文件同样兜底。
        val f5b = tmp()
        f5b.writeText("", Charsets.UTF_8)
        check("empty file → empty memory", AppNotesStore.load(f5b).notes.isEmpty())
        f5b.delete()

        // ---- 6. getNote / deleteItem / updateUses / putNoteForPkg / putNoteMap ----
        val f6 = tmp()
        check("getNote missing → null", AppNotesStore.getNote(f6, "com.a") == null)
        AppNotesStore.putNoteForPkg(f6, "com.a", "需要横屏启动")
        AppNotesStore.putNoteForPkg(f6, "com.b", "笔记乙")
        check("getNote returns text only", AppNotesStore.getNote(f6, "com.a") == "需要横屏启动")
        check("getNote not whole JSON", !AppNotesStore.getNote(f6, "com.a")!!.startsWith("{"))
        check("listNotes snapshot", AppNotesStore.listNotes(f6).map { it.pkg } == listOf("com.a", "com.b"))
        check("listNoteItem has id", AppNotesStore.listNotes(f6).first().id.startsWith("n"))
        val first = AppNotesStore.listNotes(f6).first()
        AppNotesStore.updateUses(f6, first.id)
        check("updateUses bumps uses", AppNotesStore.load(f6).notes.first().uses == 1)
        check("updateUses returns snapshot", AppNotesStore.updateUses(f6, first.id)?.updatedAtMs != null)
        check("updateUses unknown → null", AppNotesStore.updateUses(f6, "n999") == null)
        check("deleteItem true", AppNotesStore.deleteItem(f6, first.id))
        check("deleteItem gone", AppNotesStore.getNote(f6, "com.a") == null)
        check("deleteItem unknown false", !AppNotesStore.deleteItem(f6, "n999"))
        check("other app survives delete", AppNotesStore.getNote(f6, "com.b") == "笔记乙")

        // putNoteForPkg upsert（同包更新不新增条目）。
        val beforeCount = AppNotesStore.load(f6).notes.size
        AppNotesStore.putNoteForPkg(f6, "com.b", "笔记乙改")
        val afterCount = AppNotesStore.load(f6).notes.size
        check("upsert no new entry", afterCount == beforeCount)
        check("upsert text updated", AppNotesStore.getNote(f6, "com.b") == "笔记乙改")
        // putNoteForPkg 去重（同包近似重复）。
        val dup2 = AppNotesStore.putNoteForPkg(f6, "com.b", "笔记乙改")
        check("putNoteForPkg duplicate", dup2 is AppNotesStore.PutOutcome.Duplicate)

        // putNoteMap（PUT /app-notes 旧契约）：逐 pkg 合并，不清库。
        val f7 = tmp()
        AppNotesStore.save(f7, AppNotesStore.Envelope(1, listOf(
            AppNotesStore.StoredNote("n1", "com.a", "", "笔记甲", AppNotesStore.KIND_ENTRY, 1L, 1L, 0),
        )))
        val mapErr = AppNotesStore.putNoteMap(f7, """{"com.b": {"note": "笔记乙"}}""")
        check("putNoteMap ok", mapErr == null)
        check("putNoteMap merge keeps others", AppNotesStore.load(f7).notes.any { it.pkg == "com.a" && it.text == "笔记甲" })
        check("putNoteMap adds new", AppNotesStore.getNote(f7, "com.b") == "笔记乙")
        check("putNoteMap bad json", AppNotesStore.putNoteMap(f7, "{oops") != null)
        check("putNoteMap envelope body rejected", AppNotesStore.putNoteMap(f7, """{"notes": []}""") != null)
        val dup3 = AppNotesStore.putNoteMap(f7, """{"com.b": {"note": "笔记乙"}}""")
        check("putNoteMap duplicate rejected", dup3 != null)
        f6.delete()
        f7.delete()

        println(if (failures == 0) "ALL PASS" else failures.toString() + " FAILURE(S)")
        if (failures > 0) System.exit(1)
    }
}
