package com.lifemanager.app.data.docs

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * 文档模块的本地 SQLite 库（docs.db），只用 Android 自带的 SQLiteOpenHelper，不引入新依赖。
 * 正文存在 App 私有目录 docs 下的 .md 文件里，这里只存文件名与时间戳。
 * name_key 是文件名的全小写形式（UNIQUE），用来保证「重名按不区分大小写判断」。
 */
class DocsOpenHelper(
    context: Context,
    dbName: String = DocsRepository.DB_NAME,
) : SQLiteOpenHelper(context, dbName, null, DATABASE_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_DOCS (
                $COL_ROW_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_FILE_NAME TEXT NOT NULL,
                $COL_NAME_KEY TEXT NOT NULL UNIQUE,
                $COL_CREATED_AT INTEGER NOT NULL,
                $COL_UPDATED_AT INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_docs_updated_at ON $TABLE_DOCS ($COL_UPDATED_AT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // 第一版：暂无历史版本需要迁移
    }

    companion object {
        const val DATABASE_VERSION = 1
        const val TABLE_DOCS = "docs"
        const val COL_ROW_ID = "row_id"
        const val COL_FILE_NAME = "file_name"
        const val COL_NAME_KEY = "name_key"
        const val COL_CREATED_AT = "created_at"
        const val COL_UPDATED_AT = "updated_at"
    }
}