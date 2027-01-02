package com.dsh.shell

import android.util.Log
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * D-11 ② 局域网模式下的「App 内回环入口」：127.0.0.1:<port> 的纯 TCP 中继。
 *
 * 背景：LAN 开启时引擎按 D-11 只绑所选局域网 IP（--host <LAN IP>，固定端口 8787）。
 * App 内 WebView 若直接加载该地址，页面 origin 变成 http://<LAN IP>:8787 —— 上游账号
 * 登录（deepseek-account，OAuth PKCE 回环回调）只接受 http://127.0.0.1:<port> 形态的
 * callbackOrigin，起步即抛协议错误，界面表现就是「Could not sign in」；同时壳的 CSP 注入与
 * 插件资源兼容层也只对回环主帧生效。
 *
 * 做法：壳在 127.0.0.1:<port> 起一个不回看内容的 TCP 中继，把 App 内流量原样打到引擎的
 * LAN 监听；WebView 加载改写后的回环入口 URL（token 不变），页面 origin 回到
 * http://127.0.0.1:<port>，登录、CSP 注入、插件资源兼容层全部按回环路径工作。
 * PC 侧仍直连引擎的 LAN 监听，不经此中继；中继只监听回环地址，不新增对外暴露面。
 *
 * 生命周期：引擎 listen 成功后 start(lanHost, port)；引擎重启/死亡/服务销毁时 stop()。
 */
object LanLoopbackRelay {
    private const val TAG = "LanLoopbackRelay"
    private const val LOOPBACK = "127.0.0.1"
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val BUFFER_BYTES = 16 * 1024

    @Volatile private var server: ServerSocket? = null
    @Volatile private var targetHost: String = ""
    @Volatile private var targetPort: Int = 0
    @Volatile private var boundListenPort: Int = 0
    @Volatile private var running: Boolean = false
    private var pool: ExecutorService? = null
    private val sockets: MutableSet<Socket> = ConcurrentHashMap.newKeySet()
    private val connSeq = AtomicInteger(0)

    /** 中继是否在跑。 */
    fun isRunning(): Boolean = running

    /**
     * 在 127.0.0.1:[listenPort]（默认等于 [port]）起监听并转发到 host:port。同目标重复调用为幂等；
     * 换目标先停旧。绑定失败（端口被占等）返回 false，调用方应回退到其他端口或原 LAN 入口。
     */
    @JvmOverloads
    @Synchronized
    fun start(host: String, port: Int, listenPort: Int = port): Boolean {
        if (running) {
            if (targetHost == host && targetPort == port && boundListenPort == listenPort) return true
            stop()
        }
        if (port <= 0 || listenPort <= 0 || host.isBlank()) return false
        return try {
            val ss = ServerSocket()
            ss.reuseAddress = true
            ss.bind(InetSocketAddress(InetAddress.getByName(LOOPBACK), listenPort), 64)
            targetHost = host
            targetPort = port
            boundListenPort = listenPort
            server = ss
            pool = Executors.newCachedThreadPool { r -> Thread(r, "lan-relay").apply { isDaemon = true } }
            running = true
            Thread({ acceptLoop(ss) }, "lan-relay-accept").apply { isDaemon = true }.start()
            Log.i(TAG, "loopback relay up: $LOOPBACK:$listenPort -> $host:$port")
            true
        } catch (e: Exception) {
            Log.w(TAG, "loopback relay start FAILED: ${e.javaClass.name}: ${e.message}")
            runCatching { server?.close() }
            server = null
            boundListenPort = 0
            running = false
            false
        }
    }

    /** 停中继：关监听与全部在途连接（两端 socket 都关，泵线程随即退出）。幂等。 */
    @Synchronized
    fun stop() {
        val wasRunning = running
        running = false
        runCatching { server?.close() }
        server = null
        boundListenPort = 0
        for (s in sockets) runCatching { s.close() }
        sockets.clear()
        pool?.shutdownNow()
        pool = null
        if (wasRunning) Log.i(TAG, "loopback relay stopped")
    }

    /**
     * 把引擎给出的 LAN 入口 URL（http://<LAN IP>:<port>/?token=…）改写成回环形态
     * http://127.0.0.1:<port>/?token=…（scheme/host/port 换掉，path/query 原样保留）。
     */
    fun loopbackEntryUrl(entryUrl: String, port: Int): String =
        entryUrl.replaceFirst(Regex("^https?://[^/]+"), "http://$LOOPBACK:$port")

    private fun acceptLoop(ss: ServerSocket) {
        while (running) {
            val client = try {
                ss.accept()
            } catch (e: Exception) {
                if (running) Log.w(TAG, "accept failed: ${e.message}")
                break
            }
            val p = pool
            if (p == null) {
                runCatching { client.close() }
                break
            }
            try {
                p.execute { bridge(client) }
            } catch (e: Exception) {
                runCatching { client.close() }
            }
        }
    }

    /** 一条连接：连上游，起两条泵线程双向搬运；任一方向结束即两端都关。 */
    private fun bridge(client: Socket) {
        val id = connSeq.incrementAndGet()
        val upstream = Socket()
        try {
            client.tcpNoDelay = true
            upstream.tcpNoDelay = true
            upstream.connect(InetSocketAddress(targetHost, targetPort), CONNECT_TIMEOUT_MS)
        } catch (e: Exception) {
            Log.w(TAG, "relay#$id upstream connect to $targetHost:$targetPort failed: ${e.message}")
            runCatching { client.close() }
            runCatching { upstream.close() }
            return
        }
        sockets += client
        sockets += upstream
        val closeBoth = {
            runCatching { client.close() }
            runCatching { upstream.close() }
            sockets -= client
            sockets -= upstream
        }
        Thread({ pump(client, upstream, closeBoth) }, "lan-relay-$id-c2u").apply { isDaemon = true }.start()
        Thread({ pump(upstream, client, closeBoth) }, "lan-relay-$id-u2c").apply { isDaemon = true }.start()
    }

    private fun pump(src: Socket, dst: Socket, onDone: () -> Unit) {
        try {
            val input = src.getInputStream()
            val output = dst.getOutputStream()
            val buf = ByteArray(BUFFER_BYTES)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (n == 0) continue
                output.write(buf, 0, n)
                output.flush()
            }
        } catch (_: Exception) {
            // 任一端关闭/复位即视为连接结束，由 finally 关闭两端让另一条泵也退出。
        } finally {
            onDone()
        }
    }
}
