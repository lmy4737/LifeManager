package com.lifemanager.app.data.log

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * 私密时长记录模块的本地 SQLite 库（log.db），只用 Android 自带的 SQLiteOpenHelper，不引入新依赖。
 *
 * 两张表（外键开启 ON DELETE CASCADE：删除一条记录会自动清掉它的全部阶段）：
 * - sessions：记录主体（开始/结束时间、有效计时秒数、刺激类型与强度、是否射精、结束方式、阶段数、总下数）
 * - stages：每个阶段的下数（stage_index 1..4、end_sec 300/600/900/1200、strokes ≥ 0），
 *   UNIQUE(session_id, stage_index) 保证同一记录里阶段序号不重复
 *
 * 版本历史：v1（初版两张表）。
 */
class LogOpenHelper(
    context: Context,
    dbName: String = LogRepository.DB_NAME,
) : SQLiteOpenHelper(context, dbName, null, DATABASE_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_SESSIONS (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_STARTED_AT INTEGER NOT NULL,
                $COL_ENDED_AT INTEGER NOT NULL,
                $COL_DURATION_SEC INTEGER NOT NULL,
                $COL_STIMULATION_TYPE TEXT NOT NULL,
                $COL_STIMULATION_LEVEL TEXT NOT NULL,
                $COL_EJACULATED INTEGER NOT NULL,
                $COL_END_REASON TEXT NOT NULL,
                $COL_STAGE_COUNT INTEGER NOT NULL,
                $COL_TOTAL_STROKES INTEGER NOT NULL,
                $COL_CREATED_AT INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE $TABLE_STAGES (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_SESSION_ID INTEGER NOT NULL REFERENCES $TABLE_SESSIONS($COL_ID) ON DELETE CASCADE,
                $COL_STAGE_INDEX INTEGER NOT NULL,
                $COL_END_SEC INTEGER NOT NULL,
                $COL_STROKES INTEGER NOT NULL,
                UNIQUE($COL_SESSION_ID, $COL_STAGE_INDEX)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX idx_log_stages_session ON $TABLE_STAGES ($COL_SESSION_ID)"
        )
        db.execSQL(
            "CREATE INDEX idx_log_sessions_started ON $TABLE_SESSIONS ($COL_STARTED_AT)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // 目前只有 v1，没有需要迁移的旧版本
    }

    companion object {
        const val DATABASE_VERSION = 1
        const val TABLE_SESSIONS = "sessions"
        const val TABLE_STAGES = "stages"

        const val COL_ID = "id"
        const val COL_STARTED_AT = "started_at"
        const val COL_ENDED_AT = "ended_at"
        const val COL_DURATION_SEC = "duration_sec"
        const val COL_STIMULATION_TYPE = "stimulation_type"
        const val COL_STIMULATION_LEVEL = "stimulation_level"
        const val COL_EJACULATED = "ejaculated"
        const val COL_END_REASON = "end_reason"
        const val COL_STAGE_COUNT = "stage_count"
        const val COL_TOTAL_STROKES = "total_strokes"
        const val COL_CREATED_AT = "created_at"

        const val COL_SESSION_ID = "session_id"
        const val COL_STAGE_INDEX = "stage_index"
        const val COL_END_SEC = "end_sec"
        const val COL_STROKES = "strokes"
    }
}