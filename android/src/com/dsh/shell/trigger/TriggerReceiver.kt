package com.dsh.shell.trigger

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

/**
 * M4 FR-AUTO：触发事件总入口（移植上游 TriggerReceiver 口径）。
 *
 * - ACTION_TIME：AlarmManager 闹钟（周期/一次性时间触发）。
 * - ACTION_GEOFENCE：LocationManager 围栏进出（addProximityAlert 广播）。
 * - ACTION_POWER：ACTION_BATTERY_CHANGED 动态注册（充电插入/拔出触发）。
 *
 * 进程冷启动（广播唤醒）时先 init TriggerHub（端口取 EngineService 当前值，未起引擎为 0），
 * 再把事件交给 [TriggerHub.onEvent] 路由。
 */
class TriggerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        TriggerHub.initIfNeeded(context)
        when (intent.action) {
            ACTION_TIME -> {
                val ruleId = intent.getLongExtra(EXTRA_RULE_ID, -1)
                if (ruleId > 0) TriggerHub.onEvent(DeviceEvent.Time(ruleId))
            }
            ACTION_GEOFENCE -> {
                val ruleId = intent.getLongExtra(EXTRA_RULE_ID, -1)
                if (ruleId > 0) {
                    val entering = intent.getBooleanExtra(EXTRA_ENTERING, true)
                    TriggerHub.onEvent(DeviceEvent.Geofence(ruleId, entering))
                }
            }
            // t46：系统电池广播（registerPowerReceiver 动态注册的 ACTION_BATTERY_CHANGED）。
            // 旧实现 when() 只认自定义 ACTION_POWER，系统广播到达即静默丢弃——充电规则死代码。
            Intent.ACTION_BATTERY_CHANGED, ACTION_POWER -> {
                // plugged 判定：EXTRA_PLUGGED != 0（AC/USB/无线任一插入即真）。
                // 弃 EXTRA_STATUS：满电状态拔线后 status 仍可能报 FULL/CHARGING，误判插入。
                val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
                TriggerHub.onEvent(DeviceEvent.Charging(plugged))
            }
        }
    }

    companion object {
        const val ACTION_TIME = "com.dsh.shell.trigger.TIME"
        const val ACTION_GEOFENCE = "com.dsh.shell.trigger.GEOFENCE"
        const val ACTION_POWER = "com.dsh.shell.trigger.POWER"
        const val EXTRA_RULE_ID = "rule_id"
        const val EXTRA_ENTERING = "entering"

        /** 电池广播需动态注册（manifest 注册 ACTION_BATTERY_CHANGED 无效）。 */
        fun registerPowerReceiver(context: Context) {
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            filter.priority = 0
            context.registerReceiver(TriggerReceiver(), filter)
        }
    }
}
