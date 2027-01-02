package com.dsh.shell

import android.util.Log
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.security.SecureRandom

/**
 * BUG-PERSIST-2 根治：单机固定（每次安装随机一次）的引擎回环端口。
 *
 * 旧口径非 LAN 模式 `--port 0`：每次引擎重启换端口 → WebView origin http://127.0.0.1:<port>
 * 随之变化，按 origin 隔离的 localStorage / IndexedDB 全部「丢失」（一加实测
 * app_webview/Default/IndexedDB 下每次启动多一个孤儿 http_127.0.0.1_<port>.indexeddb.leveldb），
 * dsh-claude-style.lastAppearance、缓存用户名、布局宽度、快捷键、dshmarket 偏好等前端状态
 * 每次重启归零。
 *
 * 新口径：首启用 SecureRandom 在 [PORT_MIN, PORT_MAX] 取一个端口写入 app 私有
 * files/engine-loopback-port，此后每次启动复用 → origin 恒定。区间避开 Linux/Android
 * 临时端口段（32768–60999）与 LAN 固定端口 8787，降低与系统分配端口撞车的概率。
 * 安全性不依赖端口保密（引擎仍有 256-bit token + Host/Origin 校验），随机化只防硬编码探测。
 * 端口被占（极少见）时本次回退 0（OS 分配），下次启动再试固定端口，不阻塞引擎启动。
 */
object LoopbackPort {
    private const val TAG = "LoopbackPort"
    const val FILE_NAME = "engine-loopback-port"
    const val PORT_MIN = 20000
    const val PORT_MAX = 32000
    const val LAN_PORT = 8787

    fun isValid(port: Int): Boolean = port in PORT_MIN..PORT_MAX && port != LAN_PORT

    /** 纯函数：已存值合法即复用，否则由 [random] 取新值（测试可注入）。 */
    fun choose(stored: String?, random: () -> Int): Pair<Int, Boolean> {
        stored?.trim()?.toIntOrNull()?.let { if (isValid(it)) return it to false }
        var p: Int
        do { p = random() } while (!isValid(p))
        return p to true
    }

    private val rng = SecureRandom()

    /** 读取/首次生成固定端口（不检查可用性）。写失败只记日志，本次仍返回该端口。 */
    fun stablePort(filesDir: File): Int {
        val f = File(filesDir, FILE_NAME)
        val stored = runCatching { f.takeIf { it.isFile }?.readText() }.getOrNull()
        val (port, fresh) = choose(stored) { PORT_MIN + rng.nextInt(PORT_MAX - PORT_MIN + 1) }
        if (fresh) {
            runCatching {
                val tmp = File(filesDir, "$FILE_NAME.tmp")
                tmp.writeText(port.toString())
                java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                Log.i(TAG, "loopback port assigned: $port")
            }.onFailure { Log.e(TAG, "persist loopback port FAILED: ${it.message}") }
        }
        return port
    }

    fun isFree(port: Int): Boolean = runCatching {
        ServerSocket().use { ss ->
            ss.reuseAddress = true
            ss.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port))
        }
        true
    }.getOrDefault(false)

    /**
     * 引擎启动用端口：固定端口可用即返回；被占则短暂重试（上个进程 socket 尚在释放），
     * 仍被占返回 0（本次 OS 分配，origin 仅本次漂移）。
     */
    fun forEngine(filesDir: File, isFree: (Int) -> Boolean = ::isFree, retries: Int = 6, sleepMs: Long = 500): Int {
        val port = stablePort(filesDir)
        repeat(retries) { i ->
            if (isFree(port)) return port
            Log.w(TAG, "loopback port $port busy (try ${i + 1}/$retries)")
            if (sleepMs > 0) Thread.sleep(sleepMs)
        }
        Log.e(TAG, "loopback port $port still busy; falling back to OS-assigned port for this boot")
        return 0
    }

    /** WebView 中 http://127.0.0.1:<port> 形态 origin 的端口；非回环 origin 返回 null。 */
    fun loopbackOriginPort(origin: String): Int? =
        Regex("""^https?://127\.0\.0\.1:(\d+)/?$""").matchEntire(origin.trim())?.groupValues?.get(1)?.toIntOrNull()

    /** 需清理的孤儿 origin：回环、且既非当前端口也非 LAN 固定端口（旧随机端口遗留）。 */
    fun orphanOrigins(origins: Collection<String>, currentPort: Int): List<String> = origins.filter { o ->
        val p = loopbackOriginPort(o) ?: return@filter false
        p != currentPort && p != LAN_PORT
    }
}
