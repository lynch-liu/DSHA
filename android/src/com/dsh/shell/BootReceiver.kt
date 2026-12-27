package com.dsh.shell

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

/**
 * FR-AUTO-1（D-11）：开机自启。
 *
 * BOOT_COMPLETED → 读 BootAccess 开关：开则拉起 EngineService（其 onStartCommand
 * 走全量初始化路径：ensure 引擎载荷 + socketpair + JNI startEngine）；
 * 关（默认）→ 不自启，引擎保持 open-to-start 口径。
 *
 * Android 14（API 34）口径：BOOT_COMPLETED 属系统广播豁免清单，manifest 声明
 * exported=true 是合法且必需的（系统投递不受隐式广播限制影响）。接收器只启动
 * 本应用自己的服务，不携带任何外部输入，不扩大攻击面。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!BootAccess.isEnabled(context)) {
            Log.i(TAG, "boot: autostart disabled, engine stays closed")
            return
        }
        Log.i(TAG, "boot: autostart enabled, starting engine service")
        val svc = Intent(context, EngineService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(svc)
        } else {
            context.startService(svc)
        }
    }

    companion object {
        private const val TAG = "BootReceiver"
    }
}
