package com.dsh.shell

import android.content.Context

/**
 * t15：no-Gradle 构建无 R 类——原生页（SettingsActivity / AutomationActivity /
 * EngineManagementScreen 等）按名取 string 资源（同 DshWidgetProvider.getIdentifier 口径）。
 *
 * - [strKey]：取已本地化文本；资源缺失时回退键名（values/ 基线齐全时不发生）。
 * - [strKeyFmt]：带 %1$s/%1$d 占位符的格式化取用（ru 语序差异靠占位符保持）。
 */
internal fun Context.resId(key: String): Int =
    runCatching { resources.getIdentifier(key, "string", packageName) }.getOrDefault(0)

internal fun Context.strKey(key: String): String =
    if (resId(key) == 0) key else runCatching { getString(resId(key)) }.getOrDefault(key)

internal fun Context.strKeyFmt(key: String, vararg args: Any?): String =
    if (resId(key) == 0) key
    else runCatching { String.format(getString(resId(key)), *args) }.getOrDefault(key)
