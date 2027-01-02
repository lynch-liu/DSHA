package com.dsh.shell

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

/**
 * T7 (tools-p1) · 14 条工具的真实现入口（t77 起全部转真）。
 *
 * - files 三条（file_read / file_list / file_write）落在零 Android 依赖的 CapabilityFileTools.kt，
 *   可在桌面 JVM 直接回归；本文件负责注入沙箱根 + 需要 Context 的三条
 *   （device_status / setting_get / clipboard_get）。
 * - screen / notification 三条落在 CapabilityScreenTools.kt / CapabilityNotificationTools.kt，
 *   需要系统启用对应 service，未启用时回 unavailable + 设置提示；
 *   app / contacts 三条落在 CapabilityDeviceTools.kt（app_list 免权限，app_launch 需可启动
 *   activity，contacts_search 需 READ_CONTACTS 运行时授权）。
 * - 权限/能力缺失一律 ok:false + 明确 code，绝不重演 CapabilityHub.kt:91-100
 *   那种「无条件 put(ok,true)」的假通过。
 * - 出参口径 = docs/ENGINE-CONTRACT.md §3 / plugin-device/index.js:226-234：
 *   ToolResult {ok:true, content:[{type:text,text:…}]} 或 {ok:false, error:{code,message}, content:[…]}。
 *
 * 沙箱根 = getExternalFilesDir(null)（真机 /storage/emulated/0/Android/data/com.dsh.shell/files），
 * 回退 filesDir；根目录在首次调用时 mkdirs()，因为安装后该目录尚未创建（20:40 实测）。
 */
object CapabilityTools {
    private const val TAG = "CapabilityTools"

    /** 已转真的工具（t77 14 条 + FR-SHK 的 4 条）。 */
    private val IMPLEMENTED = setOf(
        "file_read", "file_list", "file_write", "device_status", "setting_get", "clipboard_get",
        "screen_read", "screen_tap", "notification_list", "notification_dismiss", "notification_reply",
        "app_list", "app_launch", "contacts_search",
        "adb_shell", "shizuku_status", "shizuku_install", "adb_pair",
    )

    /** 解析后的沙箱根；同一进程内只解析一次。 */
    @Volatile
    private var cachedRoot: File? = null

    fun toolRoot(context: Context): File {
        cachedRoot?.let { return it }
        val picked = try {
            context.getExternalFilesDir(null) ?: context.filesDir
        } catch (e: Exception) {
            Log.w(TAG, "getExternalFilesDir failed: " + e.message + "; using filesDir")
            context.filesDir
        }
        if (!picked.exists() && !picked.mkdirs()) Log.w(TAG, "cannot create tool root " + picked.absolutePath)
        cachedRoot = picked
        return picked
    }

    /** JSON-RPC args 对象 -> Map（值保留原始标量，交给各工具自己解释）。 */
    fun toArgMap(args: JSONObject?): Map<String, Any?> {
        if (args == null) return emptyMap()
        val map = LinkedHashMap<String, Any?>()
        val keys = args.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = args.opt(key)
            map[key] = if (value === JSONObject.NULL) null else value
        }
        return map
    }

    fun implemented(tool: String): Boolean = IMPLEMENTED.contains(tool)

    /** 统一派发。任何异常都转成 ok:false，绝不上抛打断 bridge 线程。 */
    fun dispatch(context: Context, tool: String, args: JSONObject?, call: CallContext? = null): CapabilityFileTools.Outcome {
        // 壳 UI 2.0 门禁：手机能力五组开关（默认全开）。组关 → capability_disabled，
        // message 明确指出哪个组关着、去哪开（设置页「手机能力」）。五组外的工具
        //（clipboard_get / contacts_* / adb_shell / shizuku_* / adb_pair）不受门禁。
        val group = CapabilityStore.groupOf(tool)
        if (group != null && !CapabilityStore.isEnabled(context, group)) {
            return CapabilityFileTools.Outcome.err(
                "capability_disabled",
                "tool '$tool' needs the '$group' capability group " +
                    "(${CapabilityStore.GROUP_DISPLAY.getValue(group)}), which is currently " +
                    "turned off in Settings → Phone capabilities. Turn it on and retry.",
            )
        }
        val root = toolRoot(context)
        val map = toArgMap(args)
        val outcome = try {
            when (tool) {
                "file_read" -> CapabilityFileTools.read(root, map)
                "file_list" -> CapabilityFileTools.list(root, map)
                "file_write" -> CapabilityFileTools.write(root, map, call)
                "device_status" -> deviceStatus(context, root)
                "setting_get" -> settingGet(context, map)
                "clipboard_get" -> clipboardGet(context, map)
                "screen_read" -> CapabilityScreenTools.screenRead(map)
                "screen_tap" -> CapabilityScreenTools.screenTap(map, call)
                "notification_list" -> CapabilityNotificationTools.list(map)
                "notification_dismiss" -> CapabilityNotificationTools.dismiss(map)
                "notification_reply" -> CapabilityNotificationTools.reply(map, call)
                "app_list" -> CapabilityDeviceTools.appList(context, map)
                "app_launch" -> CapabilityDeviceTools.appLaunch(context, map, call)
                "contacts_search" -> CapabilityDeviceTools.contactsSearch(context, map)
                "adb_shell" -> adbShell(map, call)
                "shizuku_status" -> shizukuStatus()
                "shizuku_install" -> shizukuInstall()
                "adb_pair" -> adbPair()
                else -> CapabilityFileTools.Outcome.err(
                    "not_implemented",
                    "tool " + tool + " is not registered; implemented covers " + IMPLEMENTED.joinToString(),
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "tool " + tool + " threw " + e.javaClass.simpleName + ": " + e.message)
            CapabilityFileTools.Outcome.err("internal_error", tool + " failed: " + e.javaClass.simpleName + ": " + e.message)
        }
        Log.i(TAG, "invoke " + tool + " -> ok=" + outcome.ok + (outcome.code?.let { " code=" + it } ?: ""))
        return outcome
    }

    // ---- device_status（system 组 · read） ----

    /** 与 adb 侧对齐的锚点全部落在这里：battery* 对 dumpsys battery，storage 对 df，memory 对 dumpsys meminfo/proc。 */
    private fun deviceStatus(context: Context, root: File): CapabilityFileTools.Outcome {
        val json = JSONObject()
        val build = JSONObject()
        build.put("model", Build.MODEL).put("brand", Build.BRAND)
            .put("manufacturer", Build.MANUFACTURER).put("device", Build.DEVICE)
            .put("product", Build.PRODUCT).put("board", Build.BOARD)
            .put("hardware", Build.HARDWARE).put("cpuAbi", Build.SUPPORTED_ABIS?.firstOrNull() ?: "")
            .put("release", Build.VERSION.RELEASE).put("sdk", Build.VERSION.SDK_INT)
            .put("incremental", Build.VERSION.INCREMENTAL)
            .put("fingerprint", Build.FINGERPRINT)
        json.put("build", build)

        val battery = JSONObject()
        val sticky = try {
            // null receiver：ACTION_BATTERY_CHANGED 是 sticky 广播，这里只读不注册接收器。
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (e: Exception) {
            Log.w(TAG, "battery broadcast failed: " + e.message)
            null
        }
        if (sticky == null) {
            battery.put("available", false)
        } else {
            battery.put("available", true)
                .put("level", sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1))
                .put("scale", sticky.getIntExtra(BatteryManager.EXTRA_SCALE, -1))
                .put("percent", sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1))
                .put("status", batteryStatusName(sticky.getIntExtra(BatteryManager.EXTRA_STATUS, -1)))
                .put("statusCode", sticky.getIntExtra(BatteryManager.EXTRA_STATUS, -1))
                .put("plugged", batteryPluggedName(sticky.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)))
                .put("pluggedCode", sticky.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0))
                .put("health", sticky.getIntExtra(BatteryManager.EXTRA_HEALTH, -1))
                .put("present", sticky.getBooleanExtra(BatteryManager.EXTRA_PRESENT, false))
                .put("voltageMv", sticky.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1))
                .put("temperatureTenthC", sticky.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1))
                .put("technology", sticky.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY) ?: "")
        }
        json.put("battery", battery)

        val power = JSONObject()
        try {
            val pm = context.getSystemService(PowerManager::class.java)
            power.put("interactive", pm != null && pm.isInteractive)
                .put("powerSaveMode", pm != null && pm.isPowerSaveMode)
        } catch (e: Exception) {
            power.put("available", false).put("error", e.javaClass.simpleName)
        }
        power.put("uptimeSec", SystemClock.uptimeMillis() / 1000)
            .put("elapsedRealtimeSec", SystemClock.elapsedRealtime() / 1000)
        json.put("power", power)

        val network = JSONObject()
        try {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val active = cm?.activeNetwork
            val caps = if (active == null) null else cm?.getNetworkCapabilities(active)
            network.put("available", true)
                .put("connected", caps != null)
                .put("validated", caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
            val transports = JSONArray()
            if (caps != null) {
                for (pair in TRANSPORT_NAMES) if (caps.hasTransport(pair.first)) transports.put(pair.second)
            }
            network.put("transports", transports)
        } catch (e: SecurityException) {
            network.put("available", false).put("error", "missing ACCESS_NETWORK_STATE: " + e.message)
        } catch (e: Exception) {
            network.put("available", false).put("error", e.javaClass.simpleName)
        }
        json.put("network", network)

        val storage = JSONObject()
        try {
            val stat = StatFs(root.absolutePath)
            storage.put("root", root.absolutePath)
                .put("totalBytes", stat.totalBytes)
                .put("availableBytes", stat.availableBytes)
                .put("usedBytes", stat.totalBytes - stat.availableBytes)
        } catch (e: Exception) {
            storage.put("available", false).put("root", root.absolutePath).put("error", e.javaClass.simpleName)
        }
        try {
            val internal = StatFs(context.filesDir.absolutePath)
            storage.put("internalTotalBytes", internal.totalBytes).put("internalAvailableBytes", internal.availableBytes)
        } catch (_: Exception) {
            // 内部存储统计失败不影响设备状态主体
        }
        json.put("storage", storage)

        val memory = JSONObject()
        try {
            val am = context.getSystemService(ActivityManager::class.java)
            val info = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(info)
            memory.put("totalBytes", info.totalMem)
                .put("availableBytes", info.availMem)
                .put("lowMemory", info.lowMemory)
        } catch (e: Exception) {
            memory.put("available", false).put("error", e.javaClass.simpleName)
        }
        val runtime = Runtime.getRuntime()
        memory.put("vmMaxBytes", runtime.maxMemory())
            .put("vmTotalBytes", runtime.totalMemory())
            .put("vmFreeBytes", runtime.freeMemory())
        json.put("memory", memory)

        val system = JSONObject()
        val bootCompleted = try {
            Settings.Global.getInt(context.contentResolver, "boot_completed", 0)
        } catch (e: Exception) {
            -1
        }
        system.put("bootCompleted", bootCompleted)
        system.put("pid", android.system.Os.getpid())
        system.put("locale", Locale.getDefault().toString())
        system.put("timeZone", TimeZone.getDefault().id)
        system.put("batteryPct", battery.optInt("percent", -1))
        json.put("system", system)

        return CapabilityFileTools.Outcome.ok(json.toString(2))
    }

    private val TRANSPORT_NAMES = listOf(
        Pair(NetworkCapabilities.TRANSPORT_WIFI, "wifi"),
        Pair(NetworkCapabilities.TRANSPORT_CELLULAR, "cellular"),
        Pair(NetworkCapabilities.TRANSPORT_ETHERNET, "ethernet"),
        Pair(NetworkCapabilities.TRANSPORT_BLUETOOTH, "bluetooth"),
        Pair(NetworkCapabilities.TRANSPORT_VPN, "vpn"),
        Pair(NetworkCapabilities.TRANSPORT_USB, "usb"),
    )

    private fun batteryStatusName(status: Int): String = when (status) {
        BatteryManager.BATTERY_STATUS_CHARGING -> "charging"
        BatteryManager.BATTERY_STATUS_DISCHARGING -> "discharging"
        BatteryManager.BATTERY_STATUS_FULL -> "full"
        BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "not-charging"
        else -> "unknown"
    }

    private fun batteryPluggedName(plugged: Int): String {
        val names = mutableListOf<String>()
        if (plugged and BatteryManager.BATTERY_PLUGGED_AC != 0) names.add("ac")
        if (plugged and BatteryManager.BATTERY_PLUGGED_USB != 0) names.add("usb")
        if (plugged and BatteryManager.BATTERY_PLUGGED_WIRELESS != 0) names.add("wireless")
        return if (names.isEmpty()) "none" else names.joinToString("+")
    }

    // ---- setting_get（system 组 · read） ----

    private val SETTING_KEY = Regex("^[A-Za-z0-9_.:/+-]{1,64}$")

    private fun settingGet(context: Context, args: Map<String, Any?>): CapabilityFileTools.Outcome {
        val key = (args["key"] as? String)?.trim()
        if (key.isNullOrEmpty()) return CapabilityFileTools.Outcome.err("bad_args", "setting_get needs a non-empty string argument key")
        if (!SETTING_KEY.matches(key)) return CapabilityFileTools.Outcome.err("bad_args", "unsupported setting key " + key)
        val namespace = ((args["namespace"] as? String) ?: "system").trim().lowercase(Locale.US)
        val resolver = context.contentResolver
        val raw = try {
            when (namespace) {
                "system" -> Settings.System.getString(resolver, key)
                "secure" -> Settings.Secure.getString(resolver, key)
                "global" -> Settings.Global.getString(resolver, key)
                else -> return CapabilityFileTools.Outcome.err(
                    "bad_args",
                    "setting_get namespace must be system|secure|global, got " + namespace,
                )
            }
        } catch (e: SecurityException) {
            return CapabilityFileTools.Outcome.err("permission_denied", "cannot read " + namespace + "/" + key + ": " + e.message)
        } catch (e: Exception) {
            return CapabilityFileTools.Outcome.err("read_failed", e.javaClass.simpleName + ": " + e.message)
        }
        if (raw == null) {
            return CapabilityFileTools.Outcome.ok(
                namespace + "/" + key + " = null (not set)\n" +
                    "readWith: Settings." + namespace.substring(0, 1).uppercase(Locale.US) + namespace.substring(1) + ".getString\n" +
                    "hint: adb shell settings get " + namespace + " " + key,
            )
        }
        val asInt = raw.trim().toIntOrNull()
        val asFloat = raw.trim().toFloatOrNull()
        val report = StringBuilder()
        report.append(namespace).append("/").append(key).append(" = ").append(raw).append("\n")
        report.append("type=").append(if (asInt != null) "int" else if (asFloat != null) "float" else "string")
        if (asInt != null) report.append("  asInt=").append(asInt)
        if (asFloat != null && asInt == null) report.append("  asFloat=").append(asFloat)
        report.append("\n").append("readWith: Settings.")
            .append(namespace.substring(0, 1).uppercase(Locale.US)).append(namespace.substring(1)).append(".getString")
        return CapabilityFileTools.Outcome.ok(report.toString())
    }

    // ---- clipboard_get（clipboard 组 · sensitive） ----

    private const val CLIPBOARD_TEXT_CAP = 4000

    /**
     * Android 10+ 只允许持有输入焦点的 App 读剪贴板：后台服务里 getPrimaryClip() 会拿到 null。
     * 因此这里用 hasPrimaryClip() 区分「剪贴板本来就是空的」与「有内容但本进程没焦点读不到」，
     * 并把可执行的补救口径写进错误文本（WebUI 里触发工具时壳窗口有焦点，正是能读到的场景）。
     */
    private fun clipboardGet(context: Context, args: Map<String, Any?>): CapabilityFileTools.Outcome {
        val wantMax = (args["maxChars"] as? Number)?.toInt() ?: CLIPBOARD_TEXT_CAP
        val cap = wantMax.coerceIn(1, 20_000)
        val manager = context.getSystemService(ClipboardManager::class.java)
            ?: return CapabilityFileTools.Outcome.err("unavailable", "no clipboard service on this device")
        val clip: ClipData? = try {
            manager.primaryClip
        } catch (e: Exception) {
            return CapabilityFileTools.Outcome.err("read_failed", e.javaClass.simpleName + ": " + e.message)
        }
        val hasAny = try {
            manager.hasPrimaryClip()
        } catch (e: Exception) {
            false
        }
        if (clip == null || clip.itemCount == 0) {
            val code: String
            val message: String
            if (hasAny) {
                code = "clipboard_not_readable"
                message = "the clipboard has content but this process may not read it: Android 10+ only lets the app with "
                    "input focus read the clipboard. Trigger the tool while the DSHA shell window (WebUI) is "
                    "in the foreground and retry."
            } else {
                code = "clipboard_empty"
                message = "the clipboard has no content"
            }
            return CapabilityFileTools.Outcome.err(code, message)
        }
        val item = clip.getItemAt(0)
        val text = (item.text ?: item.coerceToText(context))?.toString() ?: ""
        val description = clip.description
        val mimeTypes = mimeTypesOf(description)
        val label = description?.label?.toString() ?: ""
        val sha = try {
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).toHex16()
        } catch (e: Exception) {
            "unavailable"
        }
        val shown = if (text.length > cap) text.substring(0, cap) else text
        val report = StringBuilder()
        report.append("clipboard items=").append(clip.itemCount)
            .append("  chars=").append(text.length)
            .append("  sha256=").append(sha).append("\n")
        report.append("mimeTypes=").append(if (mimeTypes.isEmpty()) "(none)" else mimeTypes)
        appendField(report, "label", label)
        report.append("\n--- text (").append(if (text.length > cap) cap.toString() + " of " + text.length else "all").append(" chars) ---\n")
        report.append(shown)
        if (text.length > cap) report.append("\n... [clipped; ").append(text.length - cap).append(" chars not shown]")
        return CapabilityFileTools.Outcome.ok(report.toString())
    }

    /** ClipDescription 只给 getMimeTypeCount()/getMimeType(i)（本仓 android.jar 无 getMimeTypes()），自己拼。 */
    private fun mimeTypesOf(description: ClipDescription?): String {
        if (description == null) return ""
        val names = mutableListOf<String>()
        val count = try {
            description.mimeTypeCount
        } catch (e: Exception) {
            0
        }
        for (i in 0 until count) {
            val name = try {
                description.getMimeType(i)
            } catch (e: Exception) {
                null
            }
            if (name != null) names.add(name)
        }
        return names.joinToString(",")
    }

    private fun appendField(builder: StringBuilder, name: String, value: String) {
        if (value.isNotEmpty()) builder.append("  ").append(name).append("=").append(value)
    }

    private fun ByteArray.toHex16(): String {
        val full = StringBuilder(size * 2)
        for (b in this) {
            val v = b.toInt() and 0xFF
            full.append("0123456789abcdef".substring(v ushr 4, (v ushr 4) + 1))
                .append("0123456789abcdef".substring(v and 0x0F, (v and 0x0F) + 1))
        }
        return full.substring(0, 16)
    }
    // ---- FR-SHK（PRD 6.6）：adb_shell / shizuku_status / shizuku_install / adb_pair ----

    /**
     * FR-SHK-4/5 · 统一 shell 入口：Shizuku 优先，否则自连 ADB；结果带 via= 标签。
     * 双通道不可用时回 ok:false + code=shizuku_not_ready —— FR-SHK-5 卡片 seam（与
     * FR-CAP-2 permission_missing 同一机制，plugin-device 侧按 code 渲染 Shizuku 卡，
     * 就绪后自动重试原调用）。
     */
    private fun adbShell(map: Map<String, Any?>, call: CallContext?): CapabilityFileTools.Outcome {
        val command = map["command"]?.toString().orEmpty()
        if (command.isBlank()) {
            return CapabilityFileTools.Outcome.err("invalid_args", "command is required")
        }
        val timeoutMs = (map["timeoutMs"] as? Number)?.toLong()?.coerceIn(1_000L, 120_000L) ?: 30_000L
        return try {
            val result = DeviceShell.exec(command, timeoutMs)
            val text = if (result.output.isEmpty()) "exit=" + result.code
                else "exit=" + result.code + "\n" + result.output
            CapabilityFileTools.Outcome.ok("via=" + result.via + "\n" + text)
        } catch (e: ShellUnavailableException) {
            val state = e.state
            val display = state.reason + "\n" + state.hint +
                "\nactions: shizuku_install (one-tap install), adb_pair (wireless pairing)"
            CapabilityFileTools.Outcome.err("shizuku_not_ready", DeviceShell.reason(), display)
        } catch (e: Exception) {
            Log.w(TAG, "adb_shell failed: " + e.javaClass.simpleName + ": " + e.message)
            CapabilityFileTools.Outcome.err("shell_failed", e.javaClass.simpleName + ": " + e.message)
        }
    }

    /** FR-SHK-1/5 · 双通道状态（Shizuku + 自连 ADB + 安装器）。 */
    private fun shizukuStatus(): CapabilityFileTools.Outcome {
        val sb = StringBuilder()
        sb.append("Shizuku: ").append(ShellAccess.describe()).append('\n')
        sb.append("channel: ").append(DeviceShell.channel() ?: "none").append('\n')
        val adb = LocalAdb.state()
        sb.append("adb: ").append(adb.label)
        if (adb is LocalAdb.LocalAdbState.Unreachable) {
            sb.append(" (").append((adb as LocalAdb.LocalAdbState.Unreachable).detail ?: "").append(")")
        }
        sb.append('\n')
        sb.append("installer: ").append(ShizukuInstaller.state().label).append('\n')
        return CapabilityFileTools.Outcome.ok(sb.toString())
    }

    /** FR-SHK-1 · 一键安装 Shizuku（内置 APK，PackageInstaller，hash+签名校验）。 */
    private fun shizukuInstall(): CapabilityFileTools.Outcome {
        return try {
            ShizukuInstaller.install(null)
            CapabilityFileTools.Outcome.ok(
                "install state: " + ShizukuInstaller.state().label + "\n" +
                    "note: the PackageInstaller confirm dialog needs an Activity window; " +
                    "trigger install from the WebUI panel (MainActivity) to get the confirm flow."
            )
        } catch (e: SecurityException) {
            CapabilityFileTools.Outcome.err("install_not_allowed", e.message ?: "cannot install packages")
        } catch (e: Exception) {
            CapabilityFileTools.Outcome.err("install_failed", e.javaClass.simpleName + ": " + e.message)
        }
    }

    /** FR-SHK-2/3 · 开始无线调试配对（mDNS 发现配对端口 + 通知栏 RemoteInput 输码）。 */
    private fun adbPair(): CapabilityFileTools.Outcome {
        return try {
            LocalAdb.startPairing()
            CapabilityFileTools.Outcome.ok(
                "pairing started: enter the 6-digit code in the notification " +
                    "(or next to the wireless-debugging port in Developer options)."
            )
        } catch (e: Exception) {
            CapabilityFileTools.Outcome.err("pairing_failed", e.javaClass.simpleName + ": " + e.message)
        }
    }

}
