package com.dsh.shell

/**
 * 壳 UI 2.0 · t1 门禁与 App 经验记忆存储的 JVM 回归（纯逻辑，无 Android 运行时）。
 *
 * 覆盖：
 *  - CapabilityStore.groupOf：五组 12 工具映射 + 五组外工具不受门禁（null）；
 *  - GROUP_ORDER / GROUP_DISPLAY / toolsOf 一致性；
 *  - AppNotesStore 校验四件套（t70 信封契约）：clean 文本、≤200、隐私正则、去重。
 *
 * 运行：
 *   kotlinc -cp <android.jar> -d out <src files> <test file>
 *   java -cp out;<android.jar> com.dsh.shell.CapabilityGateTest
 */
object CapabilityGateTest {
    private var failures = 0

    private fun check(name: String, condition: Boolean, detail: () -> String = { "" }) {
        if (condition) println("PASS " + name)
        else {
            failures += 1
            println("FAIL " + name + " :: " + detail())
        }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        // ---- CapabilityStore：五组映射 ----
        check("files group: file_read", CapabilityStore.groupOf("file_read") == "files")
        check("files group: file_list", CapabilityStore.groupOf("file_list") == "files")
        check("files group: file_write", CapabilityStore.groupOf("file_write") == "files")
        check("apps group: app_list", CapabilityStore.groupOf("app_list") == "apps")
        check("apps group: app_launch", CapabilityStore.groupOf("app_launch") == "apps")
        check("screen group: screen_read", CapabilityStore.groupOf("screen_read") == "screen")
        check("screen group: screen_tap", CapabilityStore.groupOf("screen_tap") == "screen")
        check("system group: device_status", CapabilityStore.groupOf("device_status") == "system")
        check("system group: setting_get", CapabilityStore.groupOf("setting_get") == "system")
        check("notifications group: notification_list", CapabilityStore.groupOf("notification_list") == "notifications")
        check("notifications group: notification_dismiss", CapabilityStore.groupOf("notification_dismiss") == "notifications")
        check("notifications group: notification_reply", CapabilityStore.groupOf("notification_reply") == "notifications")

        // 五组外工具：不受门禁（各自已有权限/配对检查）。
        for (tool in listOf("clipboard_get", "adb_shell", "shizuku_status", "shizuku_install", "adb_pair")) {
            check("ungated tool: $tool", CapabilityStore.groupOf(tool) == null)
        }
        check("unknown tool is ungated", CapabilityStore.groupOf("no_such_tool") == null)

        check("five groups in spec order", CapabilityStore.GROUP_ORDER ==
            listOf("files", "apps", "screen", "system", "notifications"))
        for (g in CapabilityStore.GROUP_ORDER) {
            check("display name for $g", CapabilityStore.GROUP_DISPLAY[g]?.isNotEmpty() == true)
        }
        check("toolsOf matches groupOf", CapabilityStore.ALL_TOOLS.all { t ->
            CapabilityStore.toolsOf(CapabilityStore.groupOf(t)!!).contains(t)
        })
        check("toolsOf covers exactly the gated tools", CapabilityStore.GROUP_ORDER.flatMap { CapabilityStore.toolsOf(it) } ==
            CapabilityStore.ALL_TOOLS)

        // ---- AppNotesStore：校验四件套（t70 信封契约）----
        check("clean strips zero-width", AppNotesStore.cleanText("点\u200B右上角\u2060「+」") == "点右上角「+」")
        check("clean strips control chars", AppNotesStore.cleanText("a\u0001b\tc\nd") == "a b c d")
        check("clean collapses whitespace", AppNotesStore.cleanText("  需要   横屏  ") == "需要 横屏")

        check("empty text rejected", AppNotesStore.validateText("") != null)
        check("over-length rejected", AppNotesStore.validateText("x".repeat(201)) != null)
        check("200 chars allowed", AppNotesStore.validateText("x".repeat(200)) == null)
        check("password hint rejected", AppNotesStore.validateText("my password is hunter2") != null)
        check("token hint rejected", AppNotesStore.validateText("refresh token: abc12345") != null)
        check("api-key hint rejected", AppNotesStore.validateText("api_key: 0123456789") != null)
        check("email rejected", AppNotesStore.validateText("contact me at a@b.com") != null)
        check("6+ digits rejected", AppNotesStore.validateText("code 123456 ok") != null)
        check("plain text allowed", AppNotesStore.validateText("聊天页右上角「+」打开更多入口") == null)
        check("privacy message is clear", (AppNotesStore.validateText("token: abcdef") ?: "").contains("password") || (AppNotesStore.validateText("token: abcdef") ?: "").contains("token"))

        // 去重：归一化精确 + bigram Jaccard ≥ 0.8（同 pkg）。
        val stored = listOf(
            AppNotesStore.StoredNote("n1", "p", "", "聊天页右上角「+」打开更多入口", AppNotesStore.KIND_ENTRY, 1L, 1L, 0),
        )
        check("exact duplicate detected", AppNotesStore.duplicateOf("聊天页右上角「+」打开更多入口", stored) != null)
        check("paraphrase duplicate detected", AppNotesStore.duplicateOf("聊天页右上角「+」打开更多入口列表", stored) != null)
        check("distinct note not duplicate", AppNotesStore.duplicateOf("相册页长按多选", stored) == null)

        println(if (failures == 0) "ALL PASS" else failures.toString() + " FAILURE(S)")
        if (failures > 0) System.exit(1)
    }
}
