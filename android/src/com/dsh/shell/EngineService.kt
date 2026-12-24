package com.dsh.shell

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.util.Log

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
    }

    private var engineStarted = false
    // 保活 socketpair/pipe 的 PFD：GC 回收即关 fd。
    private val bridgeRefs = mutableListOf<ParcelFileDescriptor>()
    private val ctrlPipeRefs = mutableListOf<ParcelFileDescriptor>()

    override fun onCreate() {
        super.onCreate()
        // t29：后台态经 startService 回退启动时，startForeground 也可能被拒——
        // 吞掉，服务照跑；Activity 恢复前台后可再触发前台化（冒烟口径保命优先）。
        try {
            startForegroundNotification()
        } catch (e: Exception) {
            Log.w(TAG, "startForeground denied: ${e.message}")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (engineStarted) return START_STICKY
        engineStarted = true
        Thread({
            try {
                val engineDir = EngineInstaller.ensure(this) ?: run {
                    Log.e(TAG, "engine ensure FAILED")
                    stopSelf()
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

                val rc = EngineNative.startEngine(
                    applicationInfo.nativeLibraryDir,
                    engineDir.absolutePath,
                    EngineInstaller.homeDir(filesDir).absolutePath,
                    engineFd,
                    ctrlPipe[1].fd,
                )
                bridgeRefs += bridgePair
                ctrlPipeRefs += ctrlPipe
                if (rc != 0) {
                    Log.e(TAG, "startEngine rc=$rc")
                    stopSelf()
                    return@Thread
                }

                CapabilityHub.start(appFd)
                // t70：引擎 stdout（含 stderr，native dup2 到管道）tee 到
                // logcat（DSH-ENGINE）+ dsh-home/engine-stdout.log，运行期激活
                // 错误可见；不动 ControlChannel 协议解析。
                ControlChannel.setTeeLogFile(
                    java.io.File(filesDir, "dsh-home/engine-stdout.log"),
                )
                ControlChannel.start(ctrlRead) { port, protocol, entryUrl ->
                    Log.i(TAG, "engine listening $protocol://127.0.0.1:$port entryUrl=$entryUrl")
                    sendBroadcast(Intent(ACTION_LISTEN).putExtra(EXTRA_ENTRY_URL, entryUrl))
                }
            } catch (e: Exception) {
                Log.e(TAG, "engine thread FAILED: ${e.message}", e)
                stopSelf()
            }
        }, "engine-start").apply { isDaemon = true; start() }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundNotification() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("engine", "DSH Engine", NotificationManager.IMPORTANCE_LOW),
        )
        val notif = Notification.Builder(this, "engine")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("DSH Engine")
            .setContentText("engine host starting")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notif)
        }
    }
}
