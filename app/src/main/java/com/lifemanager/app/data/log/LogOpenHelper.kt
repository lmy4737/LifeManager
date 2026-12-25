package com.lifemanager.app.data.log

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * 私密时长记录模块的本地 SQLite 库（log.db），只用 Android 自带的 SQLiteOpenHelper，不引入新依赖。
 *
 * 两张表（外键开启 ON DELETE CASCADE：删除一条记录会自动清掉它的全部阶段）：
 * - sessions：记录主体（开始/结束时间、有效计时秒数、外界刺激强度、是否射精、结束方式、阶段数、总下数）
 * - stages：每个阶段的下数（stage_index 从 1 连续、end_sec = 该阶段结束时的累计有效秒数 1..1200、strokes ≥ 0），
 *   UNIQUE(session_id, stage_index) 保证同一记录里阶段序号不重复
 *
 * 版本历史：
 * - v1：初版两张表（带 stimulation_type 列、阶段按 5 分钟固定节点）
 * - v2：删掉外界刺激类型列（只保留强度低/中/高）；阶段改由用户手动划分（end_sec 为累计有效秒数）。
 *   v1 → v2 升级时重建 sessions 表并保留全部旧记录与阶段（旧数据 300/600/900/1200 秒的累计时间在新规则下依然合法）。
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
        createSessionsTable(db)
        createStagesTable(db)
        createIndexes(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            migrateV1ToV2(db)
        }
    }

    /** v1 → v2：重建两张表，保留全部记录与阶段明细（丢弃 stimulation_type 列） */
    private fun migrateV1ToV2(db: SQLiteDatabase) {
        db.beginTransaction()
        try {
            db.execSQL("ALTER TABLE $TABLE_SESSIONS RENAME TO $TABLE_SESSIONS_V1")
            db.execSQL("ALTER TABLE $TABLE_STAGES RENAME TO $TABLE_STAGES_V1")
            createSessionsTable(db)
            createStagesTable(db)
            db.execSQL(
                "INSERT INTO $TABLE_SESSIONS ($COL_ID, $COL_STARTED_AT, $COL_ENDED_AT, $COL_DURATION_SEC, " +
                    "$COL_STIMULATION_LEVEL, $COL_EJACULATED, $COL_END_REASON, $COL_STAGE_COUNT, " +
                    "$COL_TOTAL_STROKES, $COL_CREATED_AT) " +
                    "SELECT $COL_ID, $COL_STARTED_AT, $COL_ENDED_AT, $COL_DURATION_SEC, " +
                    "$COL_STIMULATION_LEVEL, $COL_EJACULATED, $COL_END_REASON, $COL_STAGE_COUNT, " +
                    "$COL_TOTAL_STROKES, $COL_CREATED_AT FROM $TABLE_SESSIONS_V1",
            )
            db.execSQL(
                "INSERT INTO $TABLE_STAGES ($COL_ID, $COL_SESSION_ID, $COL_STAGE_INDEX, $COL_END_SEC, $COL_STROKES) " +
                    "SELECT $COL_ID, $COL_SESSION_ID, $COL_STAGE_INDEX, $COL_END_SEC, $COL_STROKES FROM $TABLE_STAGES_V1",
            )
            // 先删旧表（连带旧索引），再建新索引，避免索引重名
            db.execSQL("DROP TABLE $TABLE_STAGES_V1")
            db.execSQL("DROP TABLE $TABLE_SESSIONS_V1")
            createIndexes(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun createSessionsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_SESSIONS (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_STARTED_AT INTEGER NOT NULL,
                $COL_ENDED_AT INTEGER NOT NULL,
                $COL_DURATION_SEC INTEGER NOT NULL,
                $COL_STIMULATION_LEVEL TEXT NOT NULL,
                $COL_EJACULATED INTEGER NOT NULL,
                $COL_END_REASON TEXT NOT NULL,
                $COL_STAGE_COUNT INTEGER NOT NULL,
                $COL_TOTAL_STROKES INTEGER NOT NULL,
                $COL_CREATED_AT INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    private fun createStagesTable(db: SQLiteDatabase) {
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
            """.trimIndent(),
        )
    }

    private fun createIndexes(db: SQLiteDatabase) {
        db.execSQL("CREATE INDEX idx_log_stages_session ON $TABLE_STAGES ($COL_SESSION_ID)")
        db.execSQL("CREATE INDEX idx_log_sessions_started ON $TABLE_SESSIONS ($COL_STARTED_AT)")
    }

    companion object {
        const val DATABASE_VERSION = 2
        const val TABLE_SESSIONS = "sessions"
        const val TABLE_STAGES = "stages"

        private const val TABLE_SESSIONS_V1 = "sessions_v1"
        private const val TABLE_STAGES_V1 = "stages_v1"

        const val COL_ID = "id"
        const val COL_STARTED_AT = "started_at"
        const val COL_ENDED_AT = "ended_at"
        const val COL_DURATION_SEC = "duration_sec"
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