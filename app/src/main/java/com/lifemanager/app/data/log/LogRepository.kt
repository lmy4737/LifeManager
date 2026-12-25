package com.lifemanager.app.data.log

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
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

/**
 * 私密时长记录模块的本地仓库（SQLiteOpenHelper 实现，库文件 log.db，纯本地、不联网、无权限）。
 *
 * 对外能力：
 * - [sessions]：全部记录（每条带按阶段序号升序的阶段明细），按开始时间倒序；任何写操作成功后自动重新发射
 * - [saveRecord]：一次事务写入一条记录 + 它的全部阶段，写入前完整校验（见 [validateLogDraft]）
 * - [exportSnapshot] / [restoreSnapshot]：整库导出 / 覆盖还原（供母会话后续接备份用），
 *   还原前先校验整个快照，任何不合法直接抛异常、不动本机数据；写入在同一个事务里完成
 *
 * 所有读写都在 IO 调度器上执行；写操作串行化，成功后递增版本号。
 */
class LogRepository(
    context: Context,
    private val clock: Clock = Clock.systemDefaultZone(),
    dbName: String = DB_NAME,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val appContext = context.applicationContext
    private val helper = LogOpenHelper(appContext, dbName)
    private val writeMutex = Mutex()

    /** 数据版本号：每次写操作成功后 +1，[sessions] 以它为触发器重新查询 */
    private val versions = MutableStateFlow(0L)

    /** 全部记录（含阶段明细），按开始时间倒序（同一时间按 id 倒序） */
    val sessions: Flow<List<LogRecord>> = versions
        .map { queryRecords() }
        .flowOn(ioDispatcher)

    /**
     * 保存一次完整的计时记录（一条记录 + 它的全部阶段），返回新记录 id。
     * 先校验草稿（非法直接抛 [IllegalArgumentException]，不写库）；插入在同一个事务里完成，
     * 要么整条成功、要么什么都不留下，不会出现半成品记录。
     */
    suspend fun saveRecord(draft: LogRecordDraft): Long = write { db ->
        validateLogDraft(draft)
        val durationSec = draft.stages.last().endSec
        val totalStrokes = draft.stages.sumOf { it.strokes }
        db.inTransaction {
            val values = ContentValues().apply {
                put(LogOpenHelper.COL_STARTED_AT, draft.startedAt)
                put(LogOpenHelper.COL_ENDED_AT, draft.endedAt)
                put(LogOpenHelper.COL_DURATION_SEC, durationSec)
                put(LogOpenHelper.COL_STIMULATION_TYPE, draft.stimulationType.name)
                put(LogOpenHelper.COL_STIMULATION_LEVEL, draft.stimulationLevel.name)
                put(LogOpenHelper.COL_EJACULATED, if (draft.ejaculated) 1 else 0)
                put(LogOpenHelper.COL_END_REASON, draft.endReason.name)
                put(LogOpenHelper.COL_STAGE_COUNT, draft.stages.size)
                put(LogOpenHelper.COL_TOTAL_STROKES, totalStrokes)
                put(LogOpenHelper.COL_CREATED_AT, clock.millis())
            }
            val sessionId = db.insertOrThrow(LogOpenHelper.TABLE_SESSIONS, null, values)
            draft.stages.forEach { stage ->
                db.insertOrThrow(
                    LogOpenHelper.TABLE_STAGES,
                    null,
                    ContentValues().apply {
                        put(LogOpenHelper.COL_SESSION_ID, sessionId)
                        put(LogOpenHelper.COL_STAGE_INDEX, stage.stageIndex)
                        put(LogOpenHelper.COL_END_SEC, stage.endSec)
                        put(LogOpenHelper.COL_STROKES, stage.strokes)
                    },
                )
            }
            sessionId
        }
    }

    /** 导出整库快照（备份用）：全部记录及各阶段，按开始时间倒序 */
    suspend fun exportSnapshot(): LogSnapshot = withContext(ioDispatcher) {
        LogSnapshot(records = queryRecords())
    }

    /**
     * 用快照整库覆盖本机数据（先清空两张表，再按快照写回，保留原记录 id、阶段 id 与关联关系）。
     * 任意一条记录不合法、id 重复都会在动库前抛 [IllegalArgumentException]，本机数据保持原样；
     * 写回过程在同一个事务里完成，失败自动回滚。
     */
    suspend fun restoreSnapshot(snapshot: LogSnapshot) = write { db ->
        validateSnapshot(snapshot)
        db.inTransaction {
            db.delete(LogOpenHelper.TABLE_STAGES, null, null)
            db.delete(LogOpenHelper.TABLE_SESSIONS, null, null)
            snapshot.records.forEach { record ->
                val session = record.session
                db.insertOrThrow(
                    LogOpenHelper.TABLE_SESSIONS,
                    null,
                    ContentValues().apply {
                        put(LogOpenHelper.COL_ID, session.id)
                        put(LogOpenHelper.COL_STARTED_AT, session.startedAt)
                        put(LogOpenHelper.COL_ENDED_AT, session.endedAt)
                        put(LogOpenHelper.COL_DURATION_SEC, session.durationSec)
                        put(LogOpenHelper.COL_STIMULATION_TYPE, session.stimulationType.name)
                        put(LogOpenHelper.COL_STIMULATION_LEVEL, session.stimulationLevel.name)
                        put(LogOpenHelper.COL_EJACULATED, if (session.ejaculated) 1 else 0)
                        put(LogOpenHelper.COL_END_REASON, session.endReason.name)
                        put(LogOpenHelper.COL_STAGE_COUNT, session.stageCount)
                        put(LogOpenHelper.COL_TOTAL_STROKES, session.totalStrokes)
                        put(LogOpenHelper.COL_CREATED_AT, session.createdAt)
                    },
                )
                record.stages.forEach { stage ->
                    db.insertOrThrow(
                        LogOpenHelper.TABLE_STAGES,
                        null,
                        ContentValues().apply {
                            put(LogOpenHelper.COL_ID, stage.id)
                            put(LogOpenHelper.COL_SESSION_ID, stage.sessionId)
                            put(LogOpenHelper.COL_STAGE_INDEX, stage.stageIndex)
                            put(LogOpenHelper.COL_END_SEC, stage.endSec)
                            put(LogOpenHelper.COL_STROKES, stage.strokes)
                        },
                    )
                }
            }
        }
    }

    /** 关闭数据库连接（测试里模拟重开数据库时用；App 运行期间不需要调用） */
    fun close() {
        helper.close()
    }

    // ---------- 内部实现 ----------

    private suspend fun <T> write(block: (SQLiteDatabase) -> T): T = writeMutex.withLock {
        withContext(ioDispatcher) {
            val result = block(helper.writableDatabase)
            versions.value = versions.value + 1
            result
        }
    }

    /** 还原前先完整校验快照：记录 id 不重复、阶段 id 不重复、每条记录自身合法 */
    private fun validateSnapshot(snapshot: LogSnapshot) {
        val sessionIds = snapshot.records.map { it.session.id }
        require(sessionIds.distinct().size == sessionIds.size) { "记录 id 重复" }
        snapshot.records.forEach { record -> validateLogRecord(record) }
        val stageIds = snapshot.records.flatMap { it.stages }.map { it.id }
        require(stageIds.distinct().size == stageIds.size) { "阶段 id 重复" }
    }

    private fun queryRecords(): List<LogRecord> {
        val db = helper.readableDatabase
        val stagesBySession = queryAllStages(db)
        val cursor = db.rawQuery(
            "SELECT $SESSION_COLUMNS FROM ${LogOpenHelper.TABLE_SESSIONS} " +
                "ORDER BY ${LogOpenHelper.COL_STARTED_AT} DESC, ${LogOpenHelper.COL_ID} DESC",
            null,
        )
        cursor.use { c ->
            val result = ArrayList<LogRecord>(c.count)
            while (c.moveToNext()) {
                val session = c.toSession()
                result += LogRecord(session = session, stages = stagesBySession[session.id].orEmpty())
            }
            return result
        }
    }

    /** 所有阶段，按 session_id、stage_index 升序分组 */
    private fun queryAllStages(db: SQLiteDatabase): Map<Long, List<LogStage>> {
        val cursor = db.rawQuery(
            "SELECT $STAGE_COLUMNS FROM ${LogOpenHelper.TABLE_STAGES} " +
                "ORDER BY ${LogOpenHelper.COL_SESSION_ID} ASC, ${LogOpenHelper.COL_STAGE_INDEX} ASC, ${LogOpenHelper.COL_ID} ASC",
            null,
        )
        cursor.use { c ->
            val result = HashMap<Long, MutableList<LogStage>>()
            while (c.moveToNext()) {
                val stage = c.toStage()
                result.getOrPut(stage.sessionId) { ArrayList() } += stage
            }
            return result
        }
    }

    private fun Cursor.toSession(): LogSession = LogSession(
        id = getLong(getColumnIndexOrThrow(LogOpenHelper.COL_ID)),
        startedAt = getLong(getColumnIndexOrThrow(LogOpenHelper.COL_STARTED_AT)),
        endedAt = getLong(getColumnIndexOrThrow(LogOpenHelper.COL_ENDED_AT)),
        durationSec = getInt(getColumnIndexOrThrow(LogOpenHelper.COL_DURATION_SEC)),
        stimulationType = StimulusType.valueOf(getString(getColumnIndexOrThrow(LogOpenHelper.COL_STIMULATION_TYPE))),
        stimulationLevel = StimulusLevel.valueOf(getString(getColumnIndexOrThrow(LogOpenHelper.COL_STIMULATION_LEVEL))),
        ejaculated = getInt(getColumnIndexOrThrow(LogOpenHelper.COL_EJACULATED)) != 0,
        endReason = EndReason.valueOf(getString(getColumnIndexOrThrow(LogOpenHelper.COL_END_REASON))),
        stageCount = getInt(getColumnIndexOrThrow(LogOpenHelper.COL_STAGE_COUNT)),
        totalStrokes = getInt(getColumnIndexOrThrow(LogOpenHelper.COL_TOTAL_STROKES)),
        createdAt = getLong(getColumnIndexOrThrow(LogOpenHelper.COL_CREATED_AT)),
    )

    private fun Cursor.toStage(): LogStage = LogStage(
        id = getLong(getColumnIndexOrThrow(LogOpenHelper.COL_ID)),
        sessionId = getLong(getColumnIndexOrThrow(LogOpenHelper.COL_SESSION_ID)),
        stageIndex = getInt(getColumnIndexOrThrow(LogOpenHelper.COL_STAGE_INDEX)),
        endSec = getInt(getColumnIndexOrThrow(LogOpenHelper.COL_END_SEC)),
        strokes = getInt(getColumnIndexOrThrow(LogOpenHelper.COL_STROKES)),
    )

    companion object {
        /** 库文件名（存在 App 私有目录 databases/log.db） */
        const val DB_NAME = "log.db"

        private const val SESSION_COLUMNS =
            "${LogOpenHelper.COL_ID}, ${LogOpenHelper.COL_STARTED_AT}, ${LogOpenHelper.COL_ENDED_AT}, " +
                "${LogOpenHelper.COL_DURATION_SEC}, ${LogOpenHelper.COL_STIMULATION_TYPE}, " +
                "${LogOpenHelper.COL_STIMULATION_LEVEL}, ${LogOpenHelper.COL_EJACULATED}, " +
                "${LogOpenHelper.COL_END_REASON}, ${LogOpenHelper.COL_STAGE_COUNT}, " +
                "${LogOpenHelper.COL_TOTAL_STROKES}, ${LogOpenHelper.COL_CREATED_AT}"

        private const val STAGE_COLUMNS =
            "${LogOpenHelper.COL_ID}, ${LogOpenHelper.COL_SESSION_ID}, ${LogOpenHelper.COL_STAGE_INDEX}, " +
                "${LogOpenHelper.COL_END_SEC}, ${LogOpenHelper.COL_STROKES}"

        @Volatile
        private var sharedInstance: LogRepository? = null

        /** 进程内共享实例：页面反复进出时复用同一个数据库连接 */
        fun shared(context: Context): LogRepository {
            return sharedInstance ?: synchronized(this) {
                sharedInstance ?: LogRepository(context.applicationContext).also {
                    sharedInstance = it
                }
            }
        }
    }
}

/** 在一条 SQLite 事务里执行多步写操作：全部成功才提交，抛异常自动回滚 */
private inline fun <T> SQLiteDatabase.inTransaction(block: () -> T): T {
    beginTransaction()
    try {
        val result = block()
        setTransactionSuccessful()
        return result
    } finally {
        endTransaction()
    }
}