package com.dsh.shell

import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileWriter

/**
 * M3 引擎升级 · 白名单 JSONL 日志（PRD §7.5 硬规则 4）。
 *
 * 一行一条 JSON：{schema, seq, ts, engineVersion, stage, targetVersion, ...}
 * 仅白名单字段：stage / targetVersion / fromVersion / channel / progress / bytes /
 * op / errorCode。原始报错文字、URL、请求数据一律不落盘（错误一律映射成固定
 * 错误码，认不出记 UNCLASSIFIED）。文件 engine-update.jsonl，按 seq 单调递增。
 */
object EngineUpdateJournal {
    private const val TAG = "EngineUpdateJournal"
    const val FILE_NAME = "engine-update.jsonl"
    const val SCHEMA = 1

    const val STAGE_CHECK = "check"
    const val STAGE_DOWNLOAD = "download"
    const val STAGE_VERIFY = "verify"
    const val STAGE_INSTALL = "install"
    const val STAGE_PROBE = "probe"
    const val STAGE_ROLLBACK = "rollback"
    const val STAGE_SCHEDULE = "schedule"

    /** 固定错误码清单（白名单）。 */
    const val ERR_UNCLASSIFIED = "UNCLASSIFIED"
    const val ERR_MANIFEST_FORMAT = "MANIFEST_FORMAT"
    const val ERR_MANIFEST_COMPAT = "MANIFEST_COMPAT"
    const val ERR_MANIFEST_SHELL = "MANIFEST_SHELL"
    const val ERR_KEY_UNKNOWN = "KEY_UNKNOWN"
    const val ERR_SIG_VERIFY = "SIG_VERIFY"
    const val ERR_SIG_ALGO = "SIG_ALGO"
    const val ERR_NETWORK_TIMEOUT = "NETWORK_TIMEOUT"
    const val ERR_NETWORK_ERROR = "NETWORK_ERROR"
    const val ERR_HTTP_SIZE = "HTTP_SIZE"
    const val ERR_SHA256_MISMATCH = "SHA256_MISMATCH"
    const val ERR_PATH_TRAVERSAL = "PATH_TRAVERSAL"
    const val ERR_INSTALL = "INSTALL"
    const val ERR_PROBE = "PROBE"
    const val ERR_CANCELLED = "CANCELLED"

    private val WHITELIST = setOf(
        "stage", "targetVersion", "fromVersion", "channel", "progress", "bytes",
        "op", "errorCode", "engineVersion", "revertTo",
    )

    /** 追加一条记录。fields 只取白名单键；未知键丢弃（防日志被塞垃圾）。 */
    fun append(filesDir: File, engineVersion: String, stage: String, fields: Map<String, Any?> = emptyMap()) {
        runCatching {
            val file = File(filesDir, FILE_NAME)
            val seq = if (file.isFile) file.readLines().size + 1 else 1
            val rec = JSONObject()
            rec.put("schema", SCHEMA)
            rec.put("seq", seq)
            rec.put("ts", System.currentTimeMillis())
            rec.put("engineVersion", engineVersion)
            rec.put("stage", stage)
            for ((k, v) in fields) {
                if (k in WHITELIST) {
                    when (v) {
                        is Number -> rec.put(k, v.toLong())
                        is Boolean -> rec.put(k, v)
                        else -> rec.put(k, v?.toString() ?: "null")
                    }
                }
            }
            FileWriter(file, true).use { w -> w.write(rec.toString()); w.write("\n") }
        }.onFailure { Log.e(TAG, "journal append FAILED: ${it.message}") }
    }

    /** 读全部记录（诊断入口用；仍只暴露白名单字段）。 */
    fun readAll(filesDir: File): List<JSONObject> = runCatching {
        File(filesDir, FILE_NAME).takeIf { it.isFile }?.readLines()?.mapNotNull { line ->
            runCatching { JSONObject(line) }.getOrNull()
        } ?: emptyList()
    }.getOrDefault(emptyList())

    /** 错误对象 -> 固定码（未知码归 UNCLASSIFIED，防自由文本入日志）。 */
    fun codeOf(throwable: Throwable?): String = when (throwable) {
        null -> ERR_UNCLASSIFIED
        is java.io.IOException -> ERR_NETWORK_ERROR
        is java.security.SignatureException -> ERR_SIG_VERIFY
        is ZipPathTraversalException -> ERR_PATH_TRAVERSAL
        else -> ERR_UNCLASSIFIED
    }
}
