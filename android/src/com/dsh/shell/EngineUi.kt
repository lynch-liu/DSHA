package com.dsh.shell

import org.json.JSONObject
import java.io.File

/**
 * M3 引擎升级 · 原生「引擎」管理页 · 纯逻辑核心（t6 / PRD §7.4）。
 *
 * 本文件刻意不 import 任何 android.* —— 状态机口径、通道切换串行化、
 * 双确认令牌、风险判定、设置落盘全部可脱离 Android 在 JVM fixture 单测。
 * Android 视图层见 EngineManagementScreen.kt。
 *
 * 口径来源：PRD §7.4（状态卡/更新卡/高级区/风险提示）、§7.5 硬规则
 * （下载+安装双确认，两次确认版本号必须一致否则作废）。
 */

/** 更新通道（§7.4②：stable / beta，默认 stable；beta 变更需二次确认）。 */
enum class EngineChannel(val id: String) {
    STABLE("stable"),
    BETA("beta");

    companion object {
        fun of(id: String?): EngineChannel =
            entries.firstOrNull { it.id == id } ?: STABLE
    }
}

/** 通道默认清单地址（自定义源可整体覆盖）。 */
object EngineChannels {
    const val STABLE_MANIFEST_URL = "https://releases.dsh.example/manifest-stable.json"
    const val BETA_MANIFEST_URL = "https://releases.dsh.example/manifest-beta.json"

    fun manifestUrl(channel: EngineChannel, customSource: String): String =
        customSource.trim().takeIf { it.isNotEmpty() } ?: when (channel) {
            EngineChannel.STABLE -> STABLE_MANIFEST_URL
            EngineChannel.BETA -> BETA_MANIFEST_URL
        }

    /** beta 通道的额外风险标签（§7.4②：选 beta 需二次确认）。 */
    fun betaNeedsAck(channel: EngineChannel): Boolean = channel == EngineChannel.BETA
}

/** 通道切换的串行步骤（§7.4②「通道选择变更时，串行执行：存档设置→取消进行中操作→清旧缓存→重查」）。 */
enum class FlowStep {
    SAVE_SETTINGS,
    CANCEL_INFLIGHT,
    CLEAR_CACHE,
    RECHECK,
}

/**
 * 通道切换串行化器：任意时刻最多一个切换在执行；并发提交时排队，
 * 绝不交错（验收：通道切换串行化不并发）。步骤顺序固定：
 * SAVE_SETTINGS → CANCEL_INFLIGHT → CLEAR_CACHE → RECHECK。
 */
class ChannelSwitchSerializer(private val runner: (FlowStep) -> Unit) {
    private val lock = Any()
    private var busy = false
    private val queue = ArrayDeque<List<FlowStep>>()

    /** 最近一次提交的切换目标通道（SAVE_SETTINGS 步骤读取落盘）。 */
    @Volatile var targetChannel: EngineChannel = EngineChannel.STABLE

    /** 提交一次切换；busy 时返回 queued=true，步骤在本轮 drive 后执行。 */
    fun submit(steps: List<FlowStep>): Boolean {
        synchronized(lock) {
            val wasBusy = busy
            queue.addLast(steps)
            if (wasBusy) return true
            busy = true
            return false
        }
    }

    /**
     * 驱动入口：执行当前批次全部步骤（顺序 runner），批次结束放行队列。
     * 单线程执行器调用本方法一次即可（内部循环到队列清空）。
     */
    fun drive() {
        while (true) {
            val steps: List<FlowStep>
            synchronized(lock) {
                if (queue.isNotEmpty()) {
                    steps = queue.removeFirst()
                } else if (busy) {
                    steps = emptyList()
                    busy = false
                } else {
                    return
                }
            }
            if (steps.isEmpty()) continue
            for (step in steps) runner(step)
        }
    }

    /** 便捷提交：一次通道切换的标准四步（顺序：存档→取消进行中→清缓存→重查）。 */
    fun submitChannelSwitch(channel: EngineChannel): Boolean {
        targetChannel = channel
        return submit(listOf(FlowStep.SAVE_SETTINGS, FlowStep.CANCEL_INFLIGHT, FlowStep.CLEAR_CACHE, FlowStep.RECHECK))
    }

    fun pendingCount(): Int = synchronized(lock) { queue.size }
}

/**
 * 双确认令牌（§7.5 硬规则 2：下载+安装双确认；两次确认版本号必须一致否则作废）。
 * 下载确认签发令牌（绑定目标版本+大小+通道）；安装确认必须出示令牌且
 * 版本号与暂存版本一致，否则作废重来。
 */
class EngineConfirmToken internal constructor(
    val version: String,
    val size: Long,
    val channel: String,
    val issuedAt: Long,
    private val ttlMs: Long,
) {
    fun expired(now: Long = System.currentTimeMillis()): Boolean = now - issuedAt > ttlMs

    /** 安装确认：版本号与暂存版本一致 + 未过期才放行。 */
    fun installAllowed(stagedVersion: String, now: Long = System.currentTimeMillis()): Boolean =
        !expired(now) && version == stagedVersion
}

object EngineConfirm {
    /** 下载确认令牌有效期：10 分钟（人工确认窗口）。 */
    const val TOKEN_TTL_MS = 10 * 60 * 1000L

    fun issue(version: String, size: Long, channel: String, now: Long = System.currentTimeMillis()): EngineConfirmToken =
        EngineConfirmToken(version, size, channel, now, TOKEN_TTL_MS)
}

/** 引擎启动参数白名单（§7.4③：仅白名单内开关，逐项校验）。 */
object EngineArgs {
    const val FILE_NAME = "engine-args.json"
    private const val KEY_COMPAT_MODE = "compatMode"
    private const val KEY_JIT = "jit"

    data class Args(val compatMode: Boolean, val jit: Boolean)

    /** 白名单校验：未知键丢弃，类型错误归默认值（绝不透传自由文本给引擎）。 */
    fun sanitize(raw: Map<String, Any?>): Args = Args(
        compatMode = raw[KEY_COMPAT_MODE] == java.lang.Boolean.TRUE,
        jit = raw[KEY_JIT] != java.lang.Boolean.FALSE,
    )

    fun parse(json: String): Args = runCatching {
        sanitize(JSONObject(json).keys().asSequence().associateWith { key -> JSONObject(json).opt(key) })
    }.getOrDefault(Args(compatMode = false, jit = true))

    fun ofFile(dir: File): Args = runCatching {
        val f = File(dir, FILE_NAME)
        if (!f.isFile) return@runCatching Args(compatMode = false, jit = true)
        parse(f.readText())
    }.getOrDefault(Args(compatMode = false, jit = true))

    fun save(dir: File, args: Args) {
        runCatching {
            val o = JSONObject()
            o.put(KEY_COMPAT_MODE, args.compatMode)
            o.put(KEY_JIT, args.jit)
            File(dir, FILE_NAME).writeText(o.toString())
        }
    }
}

/** 管理页设置（§7.4②③：通道/自动检查/自定义源/常驻开关/引擎参数）。 */
data class EngineUiSettings(
    val channel: String = EngineChannel.STABLE.id,
    val autoCheck: Boolean = true,          // §7.4②：默认开
    val customSource: String = "",
    val resident: Boolean = false,          // §7.4③：常驻开关默认关
    val compatMode: Boolean = false,
    val jit: Boolean = true,
) {
    companion object {
        const val FILE_NAME = "engine-ui-settings.json"

        fun ofFile(dir: File): EngineUiSettings = runCatching {
            val f = File(dir, FILE_NAME)
            if (!f.isFile) return@runCatching EngineUiSettings()
            val o = JSONObject(f.readText())
            EngineUiSettings(
                channel = o.optString("channel").takeIf { it.isNotEmpty() } ?: EngineChannel.STABLE.id,
                autoCheck = o.optBoolean("autoCheck", true),
                customSource = o.optString("customSource"),
                resident = o.optBoolean("resident", false),
                compatMode = o.optBoolean("compatMode", false),
                jit = o.optBoolean("jit", true),
            )
        }.getOrDefault(EngineUiSettings())

        fun save(dir: File, s: EngineUiSettings) {
            runCatching {
                val o = JSONObject()
                o.put("channel", s.channel)
                o.put("autoCheck", s.autoCheck)
                o.put("customSource", s.customSource)
                o.put("resident", s.resident)
                o.put("compatMode", s.compatMode)
                o.put("jit", s.jit)
                File(dir, FILE_NAME).writeText(o.toString())
            }
        }
    }
}

/** 状态卡快照（§7.4①：dsh 版本·Node 版本·dist 版本·协议版本·进程状态·占用空间）。 */
data class EngineStatusInfo(
    val dshVersion: String?,
    val nodeVersion: String?,
    val distVersion: String?,
    val protocolVersion: String?,
    val processState: String,   // 就绪 / 启动中 / 停止 / 失败
    val sizeBytes: Long,
)

/** 风险判定（§7.4④：breaking 变更 Danger 标签 + 不兼容插件列表）。 */
object EngineRisk {
    /** 说明文本含 breaking 标记，或清单要求的最低壳版本高于当前壳 → Danger。 */
    fun breaking(manifest: EngineManifest.Manifest, currentShellCode: Int): Boolean {
        val notes = listOfNotNull(manifest.notes.zh, manifest.notes.en)
            .any { it.contains("breaking", ignoreCase = true) }
        val shellTooHigh = manifest.compat?.minShellVersionCode?.let { it > currentShellCode } ?: false
        return notes || shellTooHigh
    }

    /**
     * 不兼容插件清单：扫描引擎目录 node_modules/@deepseek-ai 下的各插件 package.json 的
     * engines.dsh 范围，与当前 dsh 版本比对（§7.4④ 错误码 engines.dsh 范围不匹配）。
     */
    fun incompatiblePlugins(engineDir: File, dshVersion: String): List<String> =
        incompatiblePluginData(engineDir, dshVersion).map { "${it.pkg}@range:${it.range}" }

    /** 不兼容插件条目（t34 豁免开关：包名 + engines.dsh 范围 + 安装版本）。 */
    data class IncompatiblePlugin(val pkg: String, val range: String, val installedVersion: String)

    /**
     * 不兼容插件数据（§7.4④ + t34）：扫描引擎目录 node_modules 下所有 @scope 插件
     * package.json，engines.dsh 范围与当前 dsh 版本不匹配的条目（附安装版本，供豁免键用）。
     * 键格式与引擎侧一致：<pkg>@<installedVersion> → 运行版本数组。
     */
    fun incompatiblePluginData(engineDir: File, dshVersion: String): List<IncompatiblePlugin> {
        val nm = File(engineDir, "node_modules")
        if (!nm.isDirectory) return emptyList()
        return nm.listFiles()?.filter { it.isDirectory && it.name.startsWith("@") }?.sortedBy { it.name }.orEmpty()
            .flatMap { scope ->
                scope.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }.orEmpty()
                    .mapNotNull { pkgDir ->
                        val pj = File(pkgDir, "package.json")
                        if (!pj.isFile) return@mapNotNull null
                        runCatching {
                            val o = JSONObject(pj.readText())
                            val engines = o.optJSONObject("engines")
                            val range = engines?.optString("dsh")?.takeIf { s -> s.isNotEmpty() }
                            if (range == null) return@mapNotNull null
                            val name = o.optString("name")
                            // t34：安装版本供豁免键；旧 package.json 无 version 时回退 0.0.0。
                            val version = o.optString("version").ifEmpty { "0.0.0" }
                            if (name.isEmpty()) return@mapNotNull null
                            if (Semver.satisfies(dshVersion, range)) null
                            else IncompatiblePlugin(name, range, version)
                        }.getOrNull()
                    } ?: emptyList()
            } ?: emptyList()
    }

    /** 极简 semver 范围匹配：x.y.z / ^x.y.z / >=x.y.z / >x.y.z / * / 空。 */
    object Semver {
        private val NUM = """(\d+)\.(\d+)\.(\d+)""".toRegex()

        private fun parse(v: String): Triple<Int, Int, Int>? {
            val m = NUM.find(v.removePrefix("v")) ?: return null
            val (maj, min, pat) = m.destructured
            return Triple(maj.toInt(), min.toInt(), pat.toInt())
        }

        fun satisfies(version: String, range: String): Boolean {
            val r = range.trim()
            if (r.isEmpty() || r == "*") return true
            val cur = parse(version) ?: return false
            return when {
                r.startsWith("^") -> {
                    val base = parse(r.removePrefix("^")) ?: return false
                    // npm caret 语义：^1.2.3 锁 major；^0.2.3 锁 minor；^0.0.3 锁 patch。
                    when {
                        base.first > 0 -> cur.first == base.first && compare(cur, base) >= 0
                        base.second > 0 -> cur.first == 0 && cur.second == base.second && cur.third >= base.third
                        else -> cur == base
                    }
                }
                r.startsWith(">=") -> {
                    val base = parse(r.removePrefix(">=")) ?: return false
                    compare(cur, base) >= 0
                }
                r.startsWith(">") -> {
                    val base = parse(r.removePrefix(">")) ?: return false
                    compare(cur, base) > 0
                }
                else -> {
                    val base = parse(r) ?: return false
                    compare(cur, base) == 0
                }
            }
        }

        private fun compare(a: Triple<Int, Int, Int>, b: Triple<Int, Int, Int>): Int =
            a.first.compareTo(b.first).let { if (it != 0) it else a.second.compareTo(b.second) }
                .let { if (it != 0) it else a.third.compareTo(b.third) }    }
}

/** 回滚上一版（§7.4③）：从保留的 engine-<sha16> 目录里选除当前外最新的版本。 */
object EngineRollback {
    /** 纯选择逻辑：候选目录名（engine-<sha16>）列表中选当前之外的最新一个。 */
    fun previousSha16(currentSha16: String, candidates: List<String>): String? =
        candidates.filter { it != "engine-$currentSha16" }
            .maxByOrNull { it.substringAfterLast('-') }  // sha16 十六进制字典序即时间序（无符号）
            ?.removePrefix("engine-")

    /** 枚举引擎目录下保留的版本目录（engine-<sha16> 格式）。 */
    fun keptVersions(filesDir: File): List<String> =
        runCatching {
            val dir = File(filesDir, "engine")
            if (!dir.isDirectory) return@runCatching emptyList()
            dir.listFiles()?.filter { it.isDirectory && it.name.startsWith("engine-") }
                ?.map { it.name }?.sorted() ?: emptyList()
        }.getOrDefault(emptyList())
}
