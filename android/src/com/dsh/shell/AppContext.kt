package com.dsh.shell

import android.content.Context

/** 进程级 Context 持有（通知/安装器等无 DI 组件用）。MainActivity/EngineService 启动时 set。 */
object AppContext {
    @Volatile private var ctx: Context? = null
    fun set(c: Context) { if (ctx == null) ctx = c.applicationContext }
    fun get(): Context? = ctx
}