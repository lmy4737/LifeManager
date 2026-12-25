package com.lifemanager.app.data.fitness

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * 健身模块的本地 SQLite 库（fitness.db），只用 Android 自带的 SQLiteOpenHelper，不引入新依赖。
 *
 * 四张表：
 * - exercises：动作（名称唯一，name_key 存小写形式保证同名判断不区分大小写；默认重量/次数/组数可空；
 *   image_file 是 v1/v2 的单图旧列，v3 起不再读写，仅保留兼容）
 * - plans：训练计划（循环天数 1..14）
 * - plan_exercises：计划里某一天的动作条目（数值可空）
 * - exercise_images：动作的图片（每个动作最多 3 张，position 从 1 开始表示展示顺序）
 *
 * 外键开启 ON DELETE CASCADE：删除动作时数据库自动清掉它在所有计划里的条目和它的图片记录；
 * 删除计划时自动清掉该计划的全部条目（图片文件由仓库在删除动作 / 替换图片时同步清理）。
 *
 * 版本历史：
 * - v1：初版三张表
 * - v2：plan_exercises 增加 follow_default（是否跟随动作默认值，默认 1），老数据升级后默认全部跟随
 * - v3：新增 exercise_images 表支持一个动作多张图片（最多 3 张）；旧 exercises.image_file 里的单图
 *   自动迁移成该动作的第 1 张图片，老数据不丢
 */
class FitnessOpenHelper(
    context: Context,
    dbName: String = FitnessRepository.DB_NAME,
) : SQLiteOpenHelper(context, dbName, null, DATABASE_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_EXERCISES (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_NAME TEXT NOT NULL,
                $COL_NAME_KEY TEXT NOT NULL UNIQUE,
                $COL_NOTE TEXT,
                $COL_IMAGE_FILE TEXT,
                $COL_DEFAULT_WEIGHT_KG REAL,
                $COL_DEFAULT_SETS INTEGER,
                $COL_DEFAULT_REPS INTEGER,
                $COL_CREATED_AT INTEGER NOT NULL,
                $COL_UPDATED_AT INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE $TABLE_PLANS (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_NAME TEXT NOT NULL,
                $COL_CYCLE_DAYS INTEGER NOT NULL,
                $COL_CREATED_AT INTEGER NOT NULL,
                $COL_UPDATED_AT INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE $TABLE_PLAN_EXERCISES (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_PLAN_ID INTEGER NOT NULL REFERENCES $TABLE_PLANS($COL_ID) ON DELETE CASCADE,
                $COL_DAY_INDEX INTEGER NOT NULL,
                $COL_EXERCISE_ID INTEGER NOT NULL REFERENCES $TABLE_EXERCISES($COL_ID) ON DELETE CASCADE,
                $COL_WEIGHT_KG REAL,
                $COL_SETS INTEGER,
                $COL_REPS INTEGER,
                $COL_POSITION INTEGER NOT NULL,
                $COL_CREATED_AT INTEGER NOT NULL,
                $COL_FOLLOW_DEFAULT INTEGER NOT NULL DEFAULT 1,
                UNIQUE($COL_PLAN_ID, $COL_DAY_INDEX, $COL_EXERCISE_ID)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX idx_plan_exercises_plan_day ON $TABLE_PLAN_EXERCISES ($COL_PLAN_ID, $COL_DAY_INDEX)"
        )
        db.execSQL(
            "CREATE INDEX idx_plan_exercises_exercise ON $TABLE_PLAN_EXERCISES ($COL_EXERCISE_ID)"
        )
        createExerciseImagesTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            // v1 → v2：老条目默认全部跟随动作默认值（用户升级后改默认值即可自动同步已添加的天）
            db.execSQL(
                "ALTER TABLE $TABLE_PLAN_EXERCISES ADD COLUMN $COL_FOLLOW_DEFAULT INTEGER NOT NULL DEFAULT 1"
            )
        }
        if (oldVersion < 3) {
            // v2 → v3：多图表 + 把旧的单张 image_file 迁成该动作的第 1 张图片
            createExerciseImagesTable(db)
            db.execSQL(
                "INSERT INTO $TABLE_EXERCISE_IMAGES ($COL_EXERCISE_ID, $COL_FILE_NAME, $COL_POSITION) " +
                    "SELECT $COL_ID, $COL_IMAGE_FILE, 1 FROM $TABLE_EXERCISES " +
                    "WHERE $COL_IMAGE_FILE IS NOT NULL AND $COL_IMAGE_FILE != ''"
            )
        }
    }

    private fun createExerciseImagesTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_EXERCISE_IMAGES (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_EXERCISE_ID INTEGER NOT NULL REFERENCES $TABLE_EXERCISES($COL_ID) ON DELETE CASCADE,
                $COL_FILE_NAME TEXT NOT NULL,
                $COL_POSITION INTEGER NOT NULL,
                UNIQUE($COL_EXERCISE_ID, $COL_POSITION)
            )
            """.trimIndent()
        )
    }

    companion object {
        const val DATABASE_VERSION = 3
        const val TABLE_EXERCISES = "exercises"
        const val TABLE_PLANS = "plans"
        const val TABLE_PLAN_EXERCISES = "plan_exercises"
        const val TABLE_EXERCISE_IMAGES = "exercise_images"

        const val COL_ID = "id"
        const val COL_NAME = "name"
        const val COL_NAME_KEY = "name_key"
        const val COL_NOTE = "note"
        const val COL_IMAGE_FILE = "image_file"
        const val COL_FILE_NAME = "file_name"
        const val COL_DEFAULT_WEIGHT_KG = "default_weight_kg"
        const val COL_DEFAULT_SETS = "default_sets"
        const val COL_DEFAULT_REPS = "default_reps"
        const val COL_CREATED_AT = "created_at"
        const val COL_UPDATED_AT = "updated_at"

        const val COL_CYCLE_DAYS = "cycle_days"

        const val COL_PLAN_ID = "plan_id"
        const val COL_DAY_INDEX = "day_index"
        const val COL_EXERCISE_ID = "exercise_id"
        const val COL_WEIGHT_KG = "weight_kg"
        const val COL_SETS = "sets"
        const val COL_REPS = "reps"
        const val COL_POSITION = "position"
        const val COL_FOLLOW_DEFAULT = "follow_default"
    }
}