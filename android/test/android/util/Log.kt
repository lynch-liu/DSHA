package android.util

/** JVM 自检用 android.util.Log 存根：android.jar 的实现在 JVM 上抛
 * RuntimeException("Stub!")，EngineInstaller 的同步路径全程打日志，
 * 不打桩则 HomeSyncCheck 无法运行。仅 test sourceset 使用。
 */
object Log {
    @JvmStatic
    fun i(tag: String, msg: String): Int {
        println("I/$tag: $msg")
        return 0
    }

    @JvmStatic
    fun e(tag: String, msg: String): Int {
        System.err.println("E/$tag: $msg")
        return 0
    }

    @JvmStatic
    fun w(tag: String, msg: String): Int {
        println("W/$tag: $msg")
        return 0
    }

    @JvmStatic
    fun d(tag: String, msg: String): Int {
        println("D/$tag: $msg")
        return 0
    }

    // t7：src 侧代码普遍使用三参重载（Log.w(TAG, msg, throwable)），
    // 存根补齐对应重载，否则 src+test 同批编译报「too many arguments」。
    @JvmStatic
    fun i(tag: String, msg: String, t: Throwable): Int {
        println("I/$tag: $msg")
        t.printStackTrace(System.err)
        return 0
    }

    @JvmStatic
    fun e(tag: String, msg: String, t: Throwable): Int {
        System.err.println("E/$tag: $msg")
        t.printStackTrace(System.err)
        return 0
    }

    @JvmStatic
    fun w(tag: String, msg: String, t: Throwable): Int {
        println("W/$tag: $msg")
        t.printStackTrace(System.err)
        return 0
    }

    @JvmStatic
    fun d(tag: String, msg: String, t: Throwable): Int {
        println("D/$tag: $msg")
        t.printStackTrace(System.err)
        return 0
    }
}