package com.dsh.shell.trigger

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log

/**
 * M4 FR-AUTO：规则持久化（Framework SQLite，repo/android 无 Gradle/Room）。
 *
 * 与上游 Room 库 `core/data/Database.kt` 同构：`rules`（规则本体，specJson 入库口径与
 * 上游 specJson 列一致）+ `rule_runs`（执行流水，漏跑可见原因的数据源）。迁移走
 * [MIGRATIONS] 原地数组（只加表/列，不改不删旧列——与上游 Migrations.ALL 同构，
 * 升级路径不破坏存量数据；本库随本卡首建，v1 无存量）。
 */
class RuleStore(context: Context) {
    private val helper = object : SQLiteOpenHelper(
        context.applicationContext, RuleSchema.DB_NAME, null, RuleSchema.DB_VERSION,
    ) {
        override fun onCreate(db: SQLiteDatabase) {
            RuleSchema.MIGRATIONS.forEach { it(db) }
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // 原地迁移：从 oldVersion 起逐版应用（未来 v2+ 在数组尾部追加）。
            for (v in oldVersion until newVersion) {
                RuleSchema.MIGRATIONS.getOrElse(v - 1) { null }?.invoke(db)
            }
        }
    }

    fun all(): List<RuleRecord> = query(null)

    fun get(id: Long): RuleRecord? = query(listOf(id)).firstOrNull()

    fun insert(spec: RuleSpec, enabled: Boolean = true): Long {
        val db = helper.writableDatabase
        val now = System.currentTimeMillis()
        return db.insertOrThrow(RuleSchema.TABLE_RULES, null, android.content.ContentValues().apply {
            put("spec", spec.toSpecJson())
            put("enabled", if (enabled) 1 else 0)
            put("created_at", now)
        }).also { id ->
            // 一次性时间规则：创建即把锚点写进 last_fired_at（上游同口径：周期锚定 createdAt）
            if (spec.trigger is TriggerSpec.Time && spec.trigger.everyMinutes != null) {
                db.update(RuleSchema.TABLE_RULES, android.content.ContentValues().apply {
                    put("last_fired_at", now)
                }, "id = ?", arrayOf(id.toString()))
            }
        }
    }

    fun update(id: Long, spec: RuleSpec, enabled: Boolean) {
        helper.writableDatabase.update(
            RuleSchema.TABLE_RULES,
            android.content.ContentValues().apply {
                put("spec", spec.toSpecJson())
                put("enabled", if (enabled) 1 else 0)
            },
            "id = ?",
            arrayOf(id.toString()),
        )
    }

    fun setEnabled(id: Long, enabled: Boolean) {
        helper.writableDatabase.update(
            RuleSchema.TABLE_RULES,
            android.content.ContentValues().apply { put("enabled", if (enabled) 1 else 0) },
            "id = ?",
            arrayOf(id.toString()),
        )
    }

    fun delete(id: Long) {
        helper.writableDatabase.delete(RuleSchema.TABLE_RULES, "id = ?", arrayOf(id.toString()))
        helper.writableDatabase.delete(RuleSchema.TABLE_RUNS, "rule_id = ?", arrayOf(id.toString()))
    }

    /** 自 sinceMs 起的执行次数（日限拦截口径：since = now - 24h）。 */
    fun runsSince(ruleId: Long, sinceMs: Long): Int {
        val db = helper.readableDatabase
        return db.rawQuery(
            "SELECT COUNT(*) FROM ${RuleSchema.TABLE_RUNS} WHERE rule_id = ? AND fired_at >= ?",
            arrayOf(ruleId.toString(), sinceMs.toString()),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    /** 记录最近触发时刻（周期锚点 / 日限统计口径）。 */
    fun setLastFired(id: Long, firedAt: Long) {
        helper.writableDatabase.update(
            RuleSchema.TABLE_RULES,
            android.content.ContentValues().apply { put("last_fired_at", firedAt) },
            "id = ?",
            arrayOf(id.toString()),
        )
    }

    fun insertRun(ruleId: Long, firedAt: Long, sessionId: String?, outcome: String) {
        helper.writableDatabase.insertOrThrow(
            RuleSchema.TABLE_RUNS,
            null,
            android.content.ContentValues().apply {
                put("rule_id", ruleId)
                put("fired_at", firedAt)
                put("session_id", sessionId)
                put("outcome", outcome)
            },
        )
    }

    /** 最近执行流水（规则详情页可见，漏跑可见原因）。 */
    fun runs(ruleId: Long, limit: Int = 20): List<RuleRunRecord> {
        val db = helper.readableDatabase
        return db.rawQuery(
            "SELECT id, rule_id, fired_at, session_id, outcome FROM ${RuleSchema.TABLE_RUNS} " +
                "WHERE rule_id = ? ORDER BY fired_at DESC LIMIT ?",
            arrayOf(ruleId.toString(), limit.toString()),
        ).use { c ->
            (0 until c.count).map {
                c.moveToPosition(it)
                RuleRunRecord(
                    id = c.getLong(0),
                    ruleId = c.getLong(1),
                    firedAt = c.getLong(2),
                    sessionId = c.getString(3),
                    outcome = c.getString(4),
                )
            }
        }
    }

    private fun query(ids: List<Long>?): List<RuleRecord> {
        val db = helper.readableDatabase
        val rows = if (ids == null) {
            db.rawQuery("SELECT id, spec, enabled, created_at, last_fired_at FROM ${RuleSchema.TABLE_RULES} ORDER BY id", null)
        } else {
            db.rawQuery(
                "SELECT id, spec, enabled, created_at, last_fired_at FROM ${RuleSchema.TABLE_RULES} WHERE id IN (${ids.joinToString(",") { it.toString() }})",
                null,
            )
        }
        return rows.use { c ->
            // t45 坏规则隔离：单条规则 spec 解析失败（历史脏数据/手工 DB 插入的非法值）
            // 不得阻断启动——跳过 + Log.w，其余规则照常加载。
            (0 until c.count).mapNotNull {
                c.moveToPosition(it)
                try {
                    RuleRecord(
                        id = c.getLong(0),
                        spec = RuleSpec.fromSpecJson(c.getString(1)),
                        enabled = c.getInt(2) != 0,
                        createdAt = c.getLong(3),
                        lastFiredAt = if (c.isNull(4)) null else c.getLong(4),
                    )
                } catch (e: Exception) {
                    // 隔离而非崩溃：坏行跳过，其余规则与启动流程不受影响。
                    Log.w("RuleStore", "rule id=${c.getLong(0)}: spec 解析失败，已隔离跳过：${e.message}")
                    null
                }
            }
        }
    }
}

data class RuleRecord(
    val id: Long,
    val spec: RuleSpec,
    val enabled: Boolean,
    val createdAt: Long,
    val lastFiredAt: Long?,
)

data class RuleRunRecord(
    val id: Long,
    val ruleId: Long,
    val firedAt: Long,
    val sessionId: String?,
    val outcome: String,
)

object RuleSchema {
    const val DB_NAME = "dsh-rules.db"
    const val DB_VERSION = 1
    const val TABLE_RULES = "rules"
    const val TABLE_RUNS = "rule_runs"

    private const val CREATE_RULES =
        "CREATE TABLE IF NOT EXISTS $TABLE_RULES (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
            "spec TEXT NOT NULL, " +
            "enabled INTEGER NOT NULL DEFAULT 1, " +
            "created_at INTEGER NOT NULL, " +
            "last_fired_at INTEGER)"
    private const val CREATE_RUNS =
        "CREATE TABLE IF NOT EXISTS $TABLE_RUNS (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
            "rule_id INTEGER NOT NULL, " +
            "fired_at INTEGER NOT NULL, " +
            "session_id TEXT, " +
            "outcome TEXT NOT NULL)"

    /** v1 迁移集（原地：只建表；未来版本在尾部追加，绝不改旧表旧列）。 */
    val MIGRATIONS: Array<(SQLiteDatabase) -> Unit> = arrayOf(
        { db -> db.execSQL(CREATE_RULES) },
        { db -> db.execSQL(CREATE_RUNS) },
    )
}
