package com.lifemanager.app.data.today

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * 今日待办的本地 SQLite 库（today.db），只用 Android 自带的 SQLiteOpenHelper，不引入任何三方依赖。
 * 第一版只有一张 tasks 表，date 列建索引以加速按天查询与跨天清理。
 */
class TodayOpenHelper(
    context: Context,
    dbName: String = TodayRepository.DB_NAME,
) : SQLiteOpenHelper(context, dbName, null, DATABASE_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_TASKS (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_TITLE TEXT NOT NULL,
                $COL_NOTE TEXT,
                $COL_DATE TEXT NOT NULL,
                $COL_DONE INTEGER NOT NULL DEFAULT 0,
                $COL_CREATED_AT INTEGER NOT NULL,
                $COL_COMPLETED_AT INTEGER
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_tasks_date ON $TABLE_TASKS ($COL_DATE)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // 第一版：暂无历史版本需要迁移
    }

    companion object {
        const val DATABASE_VERSION = 1
        const val TABLE_TASKS = "tasks"
        const val COL_ID = "id"
        const val COL_TITLE = "title"
        const val COL_NOTE = "note"
        const val COL_DATE = "date"
        const val COL_DONE = "done"
        const val COL_CREATED_AT = "created_at"
        const val COL_COMPLETED_AT = "completed_at"
    }
}