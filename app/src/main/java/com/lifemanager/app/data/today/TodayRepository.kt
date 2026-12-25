package com.lifemanager.app.data.today

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 今日待办的本地仓库（SQLiteOpenHelper 实现，库文件 today.db，纯本地、不联网、无权限）。
 *
 * 对外能力：
 * - [tasksOf]：某一天的任务列表（未完成在上、已完成在下），数据变化后自动重新发射
 * - [addTask] / [setDone] / [deleteTask]：增、改完成状态、物理删除
 * - [purgeBefore]：物理删除所有早于给定日期的任务（跨天自动清空用）
 *
 * 所有读写都在 IO 调度器上执行；写操作串行化，成功后递增版本号，通知所有 [tasksOf] 的收集者刷新。
 */
class TodayRepository(
    context: Context,
    private val clock: Clock = Clock.systemDefaultZone(),
    dbName: String = DB_NAME,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val appContext = context.applicationContext
    private val helper = TodayOpenHelper(appContext, dbName)
    private val writeMutex = Mutex()

    /** 数据版本号：每次写操作成功后 +1，[tasksOf] 以它为触发器重新查询 */
    private val versions = MutableStateFlow(0L)

    /** 某一天的待办列表：未完成在上（新建的在前）、已完成在下（最近完成在前） */
    fun tasksOf(date: LocalDate): Flow<List<TodoTask>> {
        val day = dayKey(date)
        return versions
            .map { queryByDate(day) }
            .flowOn(ioDispatcher)
    }

    /**
     * 新增一条待办，返回新记录的 id。
     * 标题去掉首尾空格后不能为空；备注可空（空白按 null 处理）；日期默认取本地今天。
     */
    suspend fun addTask(
        title: String,
        note: String? = null,
        date: LocalDate = LocalDate.now(clock),
    ): Long {
        val cleanTitle = title.trim()
        require(cleanTitle.isNotEmpty()) { "标题不能为空" }
        val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }
        val values = ContentValues().apply {
            put(TodayOpenHelper.COL_TITLE, cleanTitle)
            if (cleanNote == null) putNull(TodayOpenHelper.COL_NOTE) else put(TodayOpenHelper.COL_NOTE, cleanNote)
            put(TodayOpenHelper.COL_DATE, dayKey(date))
            put(TodayOpenHelper.COL_DONE, 0)
            put(TodayOpenHelper.COL_CREATED_AT, clock.millis())
            putNull(TodayOpenHelper.COL_COMPLETED_AT)
        }
        return write { db ->
            db.insertOrThrow(TodayOpenHelper.TABLE_TASKS, null, values)
        }
    }

    /**
     * 设置完成状态：完成时写入完成时间（已完成的不覆盖原完成时间），取消完成时清空完成时间。
     * 不存在的 id 会被静默忽略。
     */
    suspend fun setDone(id: Long, done: Boolean) {
        write { db ->
            if (done) {
                db.execSQL(
                    "UPDATE ${TodayOpenHelper.TABLE_TASKS} " +
                        "SET ${TodayOpenHelper.COL_DONE} = 1, " +
                        "${TodayOpenHelper.COL_COMPLETED_AT} = COALESCE(${TodayOpenHelper.COL_COMPLETED_AT}, ?) " +
                        "WHERE ${TodayOpenHelper.COL_ID} = ?",
                    arrayOf<Any>(clock.millis(), id),
                )
            } else {
                val values = ContentValues().apply {
                    put(TodayOpenHelper.COL_DONE, 0)
                    putNull(TodayOpenHelper.COL_COMPLETED_AT)
                }
                db.update(
                    TodayOpenHelper.TABLE_TASKS,
                    values,
                    "${TodayOpenHelper.COL_ID} = ?",
                    arrayOf(id.toString()),
                )
            }
        }
    }

    /** 物理删除一条待办 */
    suspend fun deleteTask(id: Long) {
        write { db ->
            db.delete(
                TodayOpenHelper.TABLE_TASKS,
                "${TodayOpenHelper.COL_ID} = ?",
                arrayOf(id.toString()),
            )
        }
    }

    /**
     * 物理删除所有 date < [today] 的记录，返回删除条数。
     * 跨天清空用：不保留历史、不迁移到今天。
     */
    suspend fun purgeBefore(today: LocalDate): Int {
        val day = dayKey(today)
        return writeMutex.withLock {
            withContext(ioDispatcher) {
                val deleted = helper.writableDatabase.delete(
                    TodayOpenHelper.TABLE_TASKS,
                    "${TodayOpenHelper.COL_DATE} < ?",
                    arrayOf(day),
                )
                // 没删到任何行（例如每次进入/回到前台但日期没变）就不递增版本号，避免列表空重查、白刷一帧
                if (deleted > 0) versions.value = versions.value + 1
                deleted
            }
        }
    }

    /** 关闭数据库连接（测试里模拟重开数据库时用；App 运行期间不需要调用） */
    fun close() {
        helper.close()
    }

    /** 导出全部待办（备份用），按 id 升序 */
    suspend fun exportAll(): List<TodoTask> = withContext(ioDispatcher) {
        val db = helper.readableDatabase
        val cursor = db.rawQuery(
            "SELECT ${TodayOpenHelper.COL_ID}, ${TodayOpenHelper.COL_TITLE}, ${TodayOpenHelper.COL_NOTE}, " +
                "${TodayOpenHelper.COL_DATE}, ${TodayOpenHelper.COL_DONE}, ${TodayOpenHelper.COL_CREATED_AT}, " +
                "${TodayOpenHelper.COL_COMPLETED_AT} FROM ${TodayOpenHelper.TABLE_TASKS} " +
                "ORDER BY ${TodayOpenHelper.COL_ID} ASC",
            null,
        )
        cursor.use { c ->
            val result = ArrayList<TodoTask>(c.count)
            while (c.moveToNext()) {
                result += TodoTask(
                    id = c.getLong(0),
                    title = c.getString(1),
                    note = if (c.isNull(2)) null else c.getString(2),
                    date = c.getString(3),
                    done = c.getInt(4) != 0,
                    createdAt = c.getLong(5),
                    completedAt = if (c.isNull(6)) null else c.getLong(6),
                )
            }
            result
        }
    }

    /**
     * 用备份里的数据整表覆盖本机待办（先清空再写入，保留原日期/完成状态/时间戳）。
     * 换机恢复用：恢复后数据与导出时一致。
     */
    suspend fun replaceAll(tasks: List<TodoTask>) = write { db ->
        db.beginTransaction()
        try {
            db.delete(TodayOpenHelper.TABLE_TASKS, null, null)
            tasks.forEach { task ->
                val values = ContentValues().apply {
                    put(TodayOpenHelper.COL_TITLE, task.title)
                    if (task.note == null) putNull(TodayOpenHelper.COL_NOTE) else put(TodayOpenHelper.COL_NOTE, task.note)
                    put(TodayOpenHelper.COL_DATE, task.date)
                    put(TodayOpenHelper.COL_DONE, if (task.done) 1 else 0)
                    put(TodayOpenHelper.COL_CREATED_AT, task.createdAt)
                    if (task.completedAt == null) putNull(TodayOpenHelper.COL_COMPLETED_AT) else put(TodayOpenHelper.COL_COMPLETED_AT, task.completedAt)
                }
                db.insertOrThrow(TodayOpenHelper.TABLE_TASKS, null, values)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** 串行化写操作：在 IO 线程执行，成功后递增版本号触发所有查询流刷新 */
    private suspend fun <T> write(block: (SQLiteDatabase) -> T): T = writeMutex.withLock {
        withContext(ioDispatcher) {
            val result = block(helper.writableDatabase)
            versions.value = versions.value + 1
            result
        }
    }

    private fun queryByDate(day: String): List<TodoTask> {
        val db = helper.readableDatabase
        val sql = "SELECT ${TodayOpenHelper.COL_ID}, ${TodayOpenHelper.COL_TITLE}, ${TodayOpenHelper.COL_NOTE}, " +
            "${TodayOpenHelper.COL_DATE}, ${TodayOpenHelper.COL_DONE}, ${TodayOpenHelper.COL_CREATED_AT}, " +
            "${TodayOpenHelper.COL_COMPLETED_AT} FROM ${TodayOpenHelper.TABLE_TASKS} " +
            "WHERE ${TodayOpenHelper.COL_DATE} = ? " +
            "ORDER BY ${TodayOpenHelper.COL_DONE} ASC, " +
            "CASE WHEN ${TodayOpenHelper.COL_DONE} = 0 THEN ${TodayOpenHelper.COL_CREATED_AT} " +
            "ELSE ${TodayOpenHelper.COL_COMPLETED_AT} END DESC, " +
            "${TodayOpenHelper.COL_ID} DESC"
        val cursor = db.rawQuery(sql, arrayOf(day))
        cursor.use { c ->
            val idIdx = c.getColumnIndexOrThrow(TodayOpenHelper.COL_ID)
            val titleIdx = c.getColumnIndexOrThrow(TodayOpenHelper.COL_TITLE)
            val noteIdx = c.getColumnIndexOrThrow(TodayOpenHelper.COL_NOTE)
            val dateIdx = c.getColumnIndexOrThrow(TodayOpenHelper.COL_DATE)
            val doneIdx = c.getColumnIndexOrThrow(TodayOpenHelper.COL_DONE)
            val createdIdx = c.getColumnIndexOrThrow(TodayOpenHelper.COL_CREATED_AT)
            val completedIdx = c.getColumnIndexOrThrow(TodayOpenHelper.COL_COMPLETED_AT)
            val result = ArrayList<TodoTask>(c.count)
            while (c.moveToNext()) {
                result += TodoTask(
                    id = c.getLong(idIdx),
                    title = c.getString(titleIdx),
                    note = if (c.isNull(noteIdx)) null else c.getString(noteIdx),
                    date = c.getString(dateIdx),
                    done = c.getInt(doneIdx) != 0,
                    createdAt = c.getLong(createdIdx),
                    completedAt = if (c.isNull(completedIdx)) null else c.getLong(completedIdx),
                )
            }
            return result
        }
    }

    private fun dayKey(date: LocalDate): String = date.format(DateTimeFormatter.ISO_LOCAL_DATE)

    companion object {
        /** 库文件名（存在 App 私有目录 databases/today.db） */
        const val DB_NAME = "today.db"

        @Volatile
        private var sharedInstance: TodayRepository? = null

        /**
         * 进程内共享实例：页面反复进出时复用同一个数据库连接，
         * 避免每次打开「今日待办」都重新打开、校验 today.db 造成进入页面时的额外开销。
         */
        fun shared(context: Context): TodayRepository {
            return sharedInstance ?: synchronized(this) {
                sharedInstance ?: TodayRepository(context.applicationContext).also {
                    sharedInstance = it
                }
            }
        }
    }
}