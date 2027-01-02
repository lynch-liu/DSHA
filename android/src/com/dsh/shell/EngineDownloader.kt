package com.dsh.shell

import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * M3 引擎升级 · 多源下载器（PRD §7.3 多源下载）。
 *
 * 策略（沿用 DSH-Android UpdateFetch 口径）：清单 urls 顺序即优先级
 * （GitHub Release -> raw.githubusercontent -> jsDelivr）；
 * 单源停滞 [SOURCE_POLL_MS] 即切下一个源；全局 [GLOBAL_TIMEOUT_MS] 上限；
 * 断点续传：部分文件保留，切源后按已写字节 Range 续传。
 *
 * 传输层抽象成 [Fetcher]：HttpFetcher 为设备实现；fixture 单测注入假实现。
 * 纯逻辑（竞速/续传/超时）全部在本类，可脱离 Android 运行。
 */
object EngineDownloader {
    private const val TAG = "EngineDownloader"

    /** 单源停滞判定：读超时 3s，与「3 秒轮询下一个源」同口径。 */
    const val SOURCE_POLL_MS = 3_000
    /** 全局超时：无论多少源，累计 60s 未下完即失败。 */
    const val GLOBAL_TIMEOUT_MS = 60_000
    private const val BUFFER = 64 * 1024
    const val ERR_NETWORK_TIMEOUT = "NETWORK_TIMEOUT"
    const val ERR_NETWORK_ERROR = "NETWORK_ERROR"
    const val ERR_HTTP_SIZE = "HTTP_SIZE"
    const val ERR_SHA256_MISMATCH = "SHA256_MISMATCH"

    open class Result {
        data class Ok(val file: File, val bytes: Long) : Result()
        data class Failed(val code: String) : Result()
    }

    /** 传输层：[resumeFrom] 起的尾部写入 dest，返回本次写入字节数；硬失败抛异常。 */
    fun interface Fetcher {
        fun fetch(url: String, dest: File, resumeFrom: Long): Long
    }

    /** 设备实现：HttpURLConnection + Range 续传。 */
    class HttpFetcher(
        private val connectTimeoutMs: Int = 10_000,
        private val readTimeoutMs: Int = SOURCE_POLL_MS,
    ) : Fetcher {
        override fun fetch(url: String, dest: File, resumeFrom: Long): Long {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("User-Agent", "DSHA-Android/1.0")
                setRequestProperty("Accept", "*/*")
                instanceFollowRedirects = true
                if (resumeFrom > 0) setRequestProperty("Range", "bytes=$resumeFrom-")
            }
            try {
                val code = conn.responseCode
                // 续传要求 206；不支持 Range 的源回 200 全量——也接受（写入前清文件）
                if (code !in 200..299) throw IOException("http $code")
                var written = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(dest, resumeFrom > 0 && code == 206).use { fos ->
                        val buf = ByteArray(BUFFER)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            fos.write(buf, 0, n)
                            written += n
                        }
                    }
                }
                return written
            } finally {
                conn.disconnect()
            }
        }
    }

    /**
     * 多源竞速下载。dest 已存在的部分字节视为断点保留（切源续传）。
     * 任何失败返回 [Result.Failed]，绝不返回半截文件冒充成功。
     */
    fun download(
        urls: List<String>,
        expectedSha256: String,
        expectedSize: Long,
        dest: File,
        fetcher: Fetcher,
        onProgress: (Long) -> Unit = {},
        pollMs: Long = SOURCE_POLL_MS.toLong(),
        timeoutMs: Long = GLOBAL_TIMEOUT_MS.toLong(),
    ): Result {
        if (urls.isEmpty()) return Result.Failed(ERR_NETWORK_ERROR)
        dest.parentFile?.mkdirs()
        val deadline = System.currentTimeMillis() + timeoutMs
        var written = if (dest.exists()) dest.length() else 0L
        if (written > expectedSize) { dest.delete(); written = 0 } // 残片比整包还大：重来
        var idx = 0
        var stallsInARow = 0
        var lastLog = 0L
        while (written < expectedSize) {
            if (System.currentTimeMillis() > deadline) {
                Log.e(TAG, "download timeout after ${timeoutMs}ms written=$written")
                return Result.Failed(ERR_NETWORK_TIMEOUT)
            }
            val before = written
            val url = urls[idx % urls.size]
            try {
                fetcher.fetch(url, dest, before)
            } catch (e: Exception) {
                Log.i(TAG, "source failed: $url -> ${e.message}; switching")
            }
            written = if (dest.exists()) dest.length() else 0L
            if (written > expectedSize) {
                Log.e(TAG, "size overshoot: got=$written expected=$expectedSize")
                dest.delete()
                return Result.Failed("HTTP_SIZE")
            }
            if (written > before) {
                stallsInARow = 0
            } else {
                stallsInARow++
                idx = (idx + 1) % urls.size // 停滞/失败：轮询下一个源
            }
            if (stallsInARow >= urls.size) {
                Log.e(TAG, "all ${urls.size} sources stalled at $written bytes")
                return Result.Failed(ERR_NETWORK_ERROR)
            }
            onProgress(written)
            val now = System.currentTimeMillis()
            if (now - lastLog > 5_000) {
                Log.i(TAG, "download progress $written/${expectedSize} from $url")
                lastLog = now
            }
            Thread.sleep(pollMs)
        }
        if (written != expectedSize) {
            Log.e(TAG, "size mismatch: got=$written expected=$expectedSize")
            return Result.Failed("HTTP_SIZE")
        }
        val digest = sha256OfFile(dest)
        if (!digest.equals(expectedSha256, ignoreCase = true)) {
            Log.e(TAG, "sha256 mismatch: got=$digest expected=$expectedSha256")
            return Result.Failed("SHA256_MISMATCH")
        }
        return Result.Ok(dest, written)
    }

    internal fun sha256OfFile(file: File): String {
        // 流式摘要：engine.zip 可达 360 MB+，readBytes 会直接 OOM
        // （真机 t6 验收：Failed to allocate a 361425784 byte allocation … OOM）。
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
