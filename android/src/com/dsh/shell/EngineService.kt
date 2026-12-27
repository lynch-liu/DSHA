package com.dsh.shell

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * T103 :engine 前台服务（FR-ENG-3：node 每进程一次，引擎独占本服务，退出即杀）。
 *
 * 启动序列：ensure() 首启装载（assets engine.zip -> files/engine/<sha16>/）->
 * socketpair（能力桥）+ pipe（控制通道）-> JNI 进程内托管 libnode ->
 * node::Start(--profile dsh-mobile --host 127.0.0.1 --port 0 --no-open) ->
 * 控制通道回报 android/host/listen -> 广播给 ShellActivity 喂 WebView。
 *
 * T111 崩溃恢复口径：START_STICKY + 指数退避由 T111 落地；dev 冒烟先保活一次。
 */
class EngineService : Service() {
    companion object {
        private const val TAG = "EngineService"
        const val ACTION_LISTEN = "com.dsh.shell.ENGINE_LISTEN"
        const val EXTRA_ENTRY_URL = "entryUrl"
        // m2a-keepalive：引擎死亡广播（UI 一键重启 + 原因可见的通道）
        const val ACTION_DIED = "com.dsh.shell.ENGINE_DIED"
        const val EXTRA_LAST_FAILURE = "lastFailure"
        private const val LAST_FAILURE_FILE = "engine-last-failure.txt"
        // T73-FIX watchdog：引擎 listen 成功后每 60s HTTP 探活（GET /，2s 超时）。
        // 引擎与壳同进程（libnode in-process），进程死即引擎死；START_STICKY 只保
        // 服务记录、不保进程（cached 态可被 ROM 回收）——息屏长时无人重启即缺口。
        // 探死（去抖复探确认）后走进程级重启：stopSelf + 短保活闹钟拉起新进程。
        private const val WATCHDOG_INTERVAL_MS = 60_000L
        private const val WATCHDOG_PROBE_TIMEOUT_MS = 2_000
        private const val WATCHDOG_CONFIRM_DELAY_MS = 5_000L
        // 引擎死亡后的进程级重启延迟：AlarmManager 拉起新进程走全量初始化。
        private const val KEEPALIVE_RESTART_DELAY_MS = 15_000L
        // T73-FIX 进程级保活：进程被杀后 START_STICKY 未必立即重建（cached 态可被 ROM
        // 回收）。while-idle 闹钟（9min 最小周期）周期性唤醒设备并拉起服务，走
        // onStartCommand 的全量初始化路径。listen 成功即重排，终态/销毁即取消。
        const val ACTION_KEEPALIVE = "com.dsh.shell.ENGINE_KEEPALIVE"
        private const val KEEPALIVE_INTERVAL_MS = 9 * 60 * 1000L
        private const val WAKE_LOCK_TAG = "dsh:engine-restart"
        // 重试窗口内持 PARTIAL_WAKE_LOCK：息屏重启 burst 期间防 CPU 回睡打断退避。
        private const val RETRY_BUDGET_MS = 75_000L
        // RestartPolicy：有界重试（5/15/45s），终态才 stopSelf + 落盘原因
        private const val MAX_ENGINE_RETRIES = 3
        private val RETRY_DELAYS_MS = longArrayOf(5_000L, 15_000L, 45_000L)
        // t79：最近一次 listen 的 entryUrl（进程级缓存）。kill -9 重建进程后自然清空，
        // 不影响首次冷启；同进程内 Activity 重建/重开时服务已在跑，原 ACTION_LISTEN
        // 广播发出时进程里还没有 Activity 的 receiver —— 由 onStartCommand 重发补链。
        @Volatile var lastEntryUrl: String? = null
        // t80：API 37 真机实证，同进程动态 RECEIVER_NOT_EXPORTED receiver 收不到
        // 隐式 action 自广播（dumpsys：enq 后 terminalCount=0、dispatchClockTime=1970
        // 永不派发），t79「重发广播补链」无效。改为进程内直接回调（壳 Activity 与
        // EngineService 同进程同 UID），广播仅作兼容兜底并 setPackage 显式化。
        private val uiObservers = java.util.concurrent.CopyOnWriteArrayList<(String, String?) -> Unit>()
        fun addUiObserver(o: (String, String?) -> Unit) { if (!uiObservers.contains(o)) uiObservers.add(o) }
        fun removeUiObserver(o: (String, String?) -> Unit) { uiObservers.remove(o) }
    }

    /** t80：把服务事件（ACTION_LISTEN / ACTION_DIED）直送同进程 UI 观察者。 */
    private fun notifyUi(action: String, value: String?) {
        val i = Intent(action).setPackage(packageName)
        if (action == ACTION_LISTEN) i.putExtra(EXTRA_ENTRY_URL, value)
        else i.putExtra(EXTRA_LAST_FAILURE, value)
        sendBroadcast(i)
        handler.post { for (o in uiObservers) runCatching { o(action, value) } }
    }

    private var engineStarted = false
    @Volatile private var enginePort = 0
    private val handler = Handler(Looper.getMainLooper())
    // FR-SHK-2：binder 的送达与 EngineService.onCreate 存在竞态。onCreate 只查一次
    // state() 时 binder 可能还没到（ShizukuProvider 随后才 attachApplication），于是
    // 状态从「未运行」直接跳到「运行但未授权」，自动授权窗永远不弹。改为订阅
    // ShellAccess：无论 binder 先到还是后到，首个 RunningNoPermission 都请求一次；
    // 每个服务实例只请求一次，拒绝后不循环弹窗，后续仍由权限页的手动入口兜底。
    private val grantRequested = AtomicBoolean(false)
    private val requestShizukuGrant = Runnable {
        if (ShellAccess.state() is ShellAccess.ShellState.RunningNoPermission) {
            Log.i(TAG, "Shizuku server is running without grant; requesting permission")
            ShellAccess.requestPermission()
        } else {
            // 状态在 post 前已变化（例如 binder 断了）：允许下次到达时再请求。
            grantRequested.set(false)
        }
    }
    private val shizukuAuthObserver: (ShellAccess.ShellState) -> Unit = { state ->
        if (state is ShellAccess.ShellState.RunningNoPermission &&
            grantRequested.compareAndSet(false, true)
        ) {
            handler.post(requestShizukuGrant)
        }
    }
    private var watchdogRunnable: Runnable? = null
    // T77 复跑修复：watchdog 探活禁止主线程（NetworkOnMainThreadException
    // 恒失败 → 假死 → stopSelf+闹钟在同进程内二次 startEngine → node !init_called
    // SIGABRT 循环）。探活与调度全部移到单线程 executor，主线程零网络 I/O。
    private val watchdogExecutor = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "engine-watchdog").apply { isDaemon = true }
    }
    // T77 复跑修复二：探活代际（epoch）。每次引擎启动 +1；watchdog 任务捕获
    // 调度时的 epoch，fire 时不匹配即弃（旧任务不得误杀新引擎）。
    @Volatile private var watchdogEpoch = 0L
    // 当前排队的探活任务（engineDiedProcessRestart 时取消，防旧任务竞态）。
    private var pendingWatchdog: java.util.concurrent.ScheduledFuture<*>? = null
    private var wakeLock: PowerManager.WakeLock? = null
    // 保活 socketpair/pipe 的 PFD：GC 回收即关 fd。
    private val bridgeRefs = mutableListOf<ParcelFileDescriptor>()
    private val ctrlPipeRefs = mutableListOf<ParcelFileDescriptor>()

    override fun onCreate() {
        super.onCreate()
        // FR-SHK（PRD 6.6）：Shizuku/ADB 通道注册（幂等，app 级 context）。CapabilityHub
        // 派发 adb_shell / shizuku_* 时 ShellAccess/LocalAdb 已就绪。
        AppContext.set(applicationContext)
        ShellAccess.install(applicationContext)
        // FR-SHK-2：server 在跑但 DSH 未授权 → 自动弹 Shizuku 授权窗（Shizuku 客户端
        // API 弹窗无需宿主 provider 声明；每进程一次，用户授权后不再弹）。
        // 用 observe 而不是只读 state()：observe 会立刻回调当前状态，后续 binder
        // 到达时也会回调，覆盖 onCreate 时 binder 尚未送达的冷启动路径。
        ShellAccess.observe(shizukuAuthObserver)
        LocalAdb.install(applicationContext)
        // t29：后台态经 startService 回退启动时，startForeground 也可能被拒——
        // 吞掉，服务照跑；Activity 恢复前台后可再触发前台化（冒烟口径保命优先）。
        try {
            startForegroundNotification()
        } catch (e: Exception) {
            Log.w(TAG, "startForeground denied: ${e.message}")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // dev-smoke（T73-FIX 演练）：startService 带 extra debug_kill_engine=true 时
        // 直接演练 watchdog 的引擎死亡恢复路径（关旧桥/控制通道 fd + 有界重试），
        // 供真机演练「进程存活但引擎死」场景；正常运行不触发。
        if (intent?.getBooleanExtra("debug_kill_engine", false) == true && engineStarted && enginePort != 0) {
            Log.w(TAG, "debug drill: simulating engine death -> watchdog process-restart path")
            engineDiedProcessRestart()
            return START_STICKY
        }
        // T73-FIX：保活闹钟到达（息屏长时进程被杀后 AlarmManager 拉起服务）。
        if (intent?.action == ACTION_KEEPALIVE) {
            if (!engineStarted) {
                Log.i(TAG, "keepalive alarm: process revived, starting engine")
                engineStarted = true
                acquireWakeLock()
                startEngineWithRetry(attempt = 1)
            } else {
                scheduleKeepaliveAlarm()
            }
            return START_STICKY
        }
        if (engineStarted) {
            // t79 断链修复：Activity 重建/重开（新任务）时服务已在跑——此前
            // 'engine listening' 广播发出时进程里还没有 Activity 的 receiver，
            // engineUrl 永远 null，UI 卡在 starting engine…。有缓存 entryUrl 就
            // 立即重发 ACTION_LISTEN，让新 Activity 拿到引擎地址。
            val cached = lastEntryUrl
            if (cached != null) {
                Log.i(TAG, "engine already running; re-sending ACTION_LISTEN entryUrl=$cached")
                notifyUi(ACTION_LISTEN, cached)
            }
            return START_STICKY
        }
        engineStarted = true
        // m2a-keepalive RestartPolicy：kill -9 后 START_STICKY 重建本进程即走这条
        // 全量重初始化路径（ensure + socketpair + JNI startEngine）；启动失败不再
        // 一次 stopSelf 终态，改为有界重试（5/15/45s），终态才落盘原因 + 广播。
        startEngineWithRetry(attempt = 1)
        return START_STICKY
    }

    private fun startEngineWithRetry(attempt: Int) {
        Thread({
            try {
                // t80：重启期间旧 entryUrl 失效，先清缓存，避免 UI 拿到过期地址。
                lastEntryUrl = null
                val engineDir = EngineInstaller.ensure(this) ?: run {
                    engineStartFailed("engine ensure FAILED", attempt)
                    return@Thread
                }
                Log.i(TAG, "engine dir=${engineDir.absolutePath}")

                // 能力桥 socketpair：engineFd 交给进程内引擎（DSH_BRIDGE_FD），appFd 留 Kotlin。
                val bridgePair = ParcelFileDescriptor.createSocketPair()
                val appFd = bridgePair[0].fileDescriptor
                val engineFd = bridgePair[1].fd

                // 控制通道 pipe：write 端交给 native（dup2 到 fd 2），read 端留 Kotlin。
                val ctrlPipe = ParcelFileDescriptor.createPipe()
                val ctrlRead = ctrlPipe[0].fileDescriptor

                // D-11 ② 局域网访问：host/trustedHost 启动时读 LAN 设置——开关变化
                // 需重启引擎生效（UI 文案明示；默认关 ⇒ 回环 + 无 --trusted-host）。
                val lanEnabled = LanAccess.isEnabled(this@EngineService)
                val lanHost = if (lanEnabled) LanAccess.getHost(this@EngineService) else "127.0.0.1"
                val rc = EngineNative.startEngine(
                    applicationInfo.nativeLibraryDir,
                    engineDir.absolutePath,
                    EngineInstaller.homeDir(filesDir).absolutePath,
                    engineFd,
                    ctrlPipe[1].fd,
                    host = lanHost,
                    trustedHost = if (lanEnabled) lanHost else null,
                    // t1 验收遗留：设备侧按端口过滤，LAN 开启时固定 8787（PC 侧防火墙规则已存在）
                    enginePort = if (lanEnabled) 8787 else 0,
                )
                bridgeRefs += bridgePair
                ctrlPipeRefs += ctrlPipe
                if (rc != 0) {
                    engineStartFailed("startEngine rc=$rc", attempt)
                    return@Thread
                }

                CapabilityHub.start(appFd, applicationContext)
                // t70：引擎 stdout（含 stderr，native dup2 到管道）tee 到
                // logcat（DSH-ENGINE）+ dsh-home/engine-stdout.log，运行期激活
                // 错误可见；不动 ControlChannel 协议解析。
                ControlChannel.setTeeLogFile(
                    java.io.File(filesDir, "dsh-home/engine-stdout.log"),
                )
                ControlChannel.start(ctrlRead) { port, protocol, entryUrl ->
                    Log.i(TAG, "engine listening $protocol://127.0.0.1:$port entryUrl=$entryUrl")
                    lastEntryUrl = entryUrl
                    // T73-FIX：listen 成功即武装 watchdog + 保活闹钟（进程级保活从
                    // 此刻起算；重启路径走同一回调，重排即可）。
                    enginePort = port
                    startWatchdog()
                    scheduleKeepaliveAlarm()
                    releaseWakeLock()
                    // t79：成功启动即清陈旧失败记录——重建场景里新 Activity
                    // onResume 读到旧失败文件会跳过 maybeStartService，UI 卡死。
                    runCatching { File(filesDir, LAST_FAILURE_FILE).delete() }
                        .onFailure { Log.e(TAG, "clear last failure FAILED: ${it.message}") }
                    notifyUi(ACTION_LISTEN, entryUrl)
                }
            } catch (e: Exception) {
                engineStartFailed("engine thread FAILED: ${e.javaClass.name}: ${e.message}", attempt)
            }
        }, "engine-start").apply { isDaemon = true; start() }
    }

    /**
     * m2a-keepalive RestartPolicy 终态：有界重试耗尽 → 落盘原因 + 广播，UI 侧
     * （MainActivity ACTION_DIED）据此显示「引擎已退出：原因」并给一键重启入口。
     */
    private fun engineStartFailed(reason: String, attempt: Int) {
        Log.e(TAG, "engine start failed (attempt $attempt/$MAX_ENGINE_RETRIES): $reason")
        if (attempt < MAX_ENGINE_RETRIES) {
            val delay = RETRY_DELAYS_MS[attempt - 1]
            Log.w(TAG, "restart policy: retry attempt ${attempt + 1} in ${delay}ms")
            handler.postDelayed({ startEngineWithRetry(attempt + 1) }, delay)
            return
        }
        runCatching { File(filesDir, LAST_FAILURE_FILE).writeText("$reason\n") }
            .onFailure { Log.e(TAG, "write last failure FAILED: ${it.message}") }
        notifyUi(ACTION_DIED, reason)
        cancelKeepaliveAlarm()
        releaseWakeLock()
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ---- T73-FIX watchdog / 保活 ----

    /** listen 后每 60s HTTP 探活；单次探死去抖（5s 后复探），确认死亡才重启。 */
    private fun startWatchdog() {
        watchdogRunnable?.let { handler.removeCallbacks(it) }
        watchdogEpoch++
        val epoch = watchdogEpoch
        val task = object : Runnable {
            override fun run() {
                if (watchdogEpoch != epoch) return  // 旧代际任务：引擎已重启，弃
                if (enginePort == 0) {
                    pendingWatchdog = watchdogExecutor.schedule(this, WATCHDOG_INTERVAL_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
                    return
                }
                if (probeEngine(enginePort)) {
                    Log.i(TAG, "watchdog: engine alive :$enginePort")
                    pendingWatchdog = watchdogExecutor.schedule(this, WATCHDOG_INTERVAL_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
                    return
                }
                Log.w(TAG, "watchdog: probe failed :$enginePort — confirming in " + WATCHDOG_CONFIRM_DELAY_MS + "ms")
                pendingWatchdog = watchdogExecutor.schedule({
                    if (watchdogEpoch != epoch) return@schedule
                    if (enginePort == 0 || probeEngine(enginePort)) {
                        Log.i(TAG, "watchdog: engine alive on confirm :$enginePort")
                        pendingWatchdog = watchdogExecutor.schedule(this, WATCHDOG_INTERVAL_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
                    } else {
                        Log.e(TAG, "watchdog: engine dead on :$enginePort — process-level restart")
                        engineDiedProcessRestart()
                    }
                }, WATCHDOG_CONFIRM_DELAY_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
            }
        }
        watchdogRunnable = task
        pendingWatchdog = watchdogExecutor.schedule(task, WATCHDOG_INTERVAL_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    /** HTTP GET / 探活（2s 超时；拿到 HTTP 状态行才算活；异常即判死并记原因）。 */
    private fun probeEngine(port: Int): Boolean {
        return runCatching {
            val conn = java.net.URL("http://127.0.0.1:$port/").openConnection() as java.net.HttpURLConnection
            conn.apply {
                connectTimeout = WATCHDOG_PROBE_TIMEOUT_MS.toInt()
                readTimeout = WATCHDOG_PROBE_TIMEOUT_MS.toInt()
                requestMethod = "GET"
                useCaches = false
                setRequestProperty("Connection", "close")
            }
            val code = conn.responseCode
            Log.i(TAG, "watchdog probe :$port -> HTTP $code")
            code in 100..599  // 任何 HTTP 状态行（含 401 未授权）都算引擎活着
        }.onFailure { Log.w(TAG, "watchdog probe :$port FAILED: " + it.javaClass.name + ": " + it.message) }
         .getOrDefault(false)
    }

    /**
     * 引擎死亡恢复（进程级）：引擎与壳同进程（libnode in-process），同一进程内
     * 二次 init node 会命中 node !init_called 断言并直接 abort 整个进程——所以
     * 恢复只能走进程级重启：落盘原因 + 广播 UI + stopSelf + 短保活闹钟
     * （AlarmManager 在 KEEPALIVE_RESTART_DELAY_MS 后拉起新进程，走全量初始化）。
     */
    private fun engineDiedProcessRestart() {
        runCatching {
            File(filesDir, LAST_FAILURE_FILE).writeText(
                "engine process restart (watchdog) at " + System.currentTimeMillis() + "\n")
        }.onFailure { Log.e(TAG, "write last failure FAILED: " + it.message) }
        notifyUi(ACTION_DIED, "watchdog: engine process restart")
        watchdogRunnable?.let { handler.removeCallbacks(it) }
        watchdogRunnable = null
        runCatching { pendingWatchdog?.cancel(false) }
        pendingWatchdog = null
        watchdogEpoch++  // 使所有旧代际任务失效
        engineStarted = false
        enginePort = 0
        cancelKeepaliveAlarm()
        scheduleKeepaliveAlarm(KEEPALIVE_RESTART_DELAY_MS)
        acquireWakeLock()
        stopSelf()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java) ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
            setReferenceCounted(false)
            acquire(RETRY_BUDGET_MS)
        }
    }

    private fun releaseWakeLock() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
    }

    /** while-idle 闹钟重排：delayMs=KEEPALIVE_INTERVAL_MS（9min 常规保活）或
     *  KEEPALIVE_RESTART_DELAY_MS（watchdog 判死后 15s 拉起新进程）。 */
    private fun scheduleKeepaliveAlarm(delayMs: Long = KEEPALIVE_INTERVAL_MS) {
        runCatching {
            val pi = PendingIntent.getService(
                this, 0,
                Intent(this, EngineService::class.java).setAction(ACTION_KEEPALIVE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            getSystemService(AlarmManager::class.java)
                .setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + delayMs,
                    pi,
                )
        }.onFailure { Log.w(TAG, "keepalive alarm schedule failed: ${it.message}") }
    }

    private fun cancelKeepaliveAlarm() {
        runCatching {
            val pi = PendingIntent.getService(
                this, 0,
                Intent(this, EngineService::class.java).setAction(ACTION_KEEPALIVE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            getSystemService(AlarmManager::class.java).cancel(pi)
        }.onFailure { Log.w(TAG, "keepalive alarm cancel failed: ${it.message}") }
    }

    override fun onDestroy() {
        super.onDestroy()
        ShellAccess.removeObserver(shizukuAuthObserver)
        handler.removeCallbacks(requestShizukuGrant)
        watchdogRunnable?.let { handler.removeCallbacks(it) }
        watchdogRunnable = null
        runCatching { watchdogExecutor.shutdownNow() }
        cancelKeepaliveAlarm()
        releaseWakeLock()
    }

    private fun startForegroundNotification() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("engine", "DSH Engine", NotificationManager.IMPORTANCE_LOW),
        )
        val notif = Notification.Builder(this, "engine")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("DSH Engine")
            .setContentText("engine host starting")
            .setOngoing(true)
            // T73-FIX 常驻通知唤醒：点按常驻通知拉起 MainActivity（前台可见后
            // t73 挂起-可见重试口径接管，服务侧 ACTION_LISTEN 广播补链）。
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0,
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notif)
        }
    }
}
