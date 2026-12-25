package com.lifemanager.app.log

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.lifemanager.app.data.log.EndReason
import com.lifemanager.app.data.log.LOG_MAX_STAGES
import com.lifemanager.app.data.log.LogOpenHelper
import com.lifemanager.app.data.log.LogRecordDraft
import com.lifemanager.app.data.log.LogRepository
import com.lifemanager.app.data.log.LogSnapshot
import com.lifemanager.app.data.log.LogStageDraft
import com.lifemanager.app.data.log.StimulusLevel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

/**
 * 私密时长记录仓库（log.db v2：sessions + stages）测试：
 * 保存记录 + 阶段并倒序查询（阶段结束秒数任意递增，不要求 5 分钟节点）；非法数据拒绝且库不动；
 * exportSnapshot / restoreSnapshot 往返一致、覆盖还原、非法快照被拒且本机不动；
 * v1 → v2 升级迁移保留旧记录；外键级联删除；关闭重开数据仍在。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LogRepositoryTest {

    private lateinit var context: Context
    private lateinit var dbName: String
    private lateinit var clock: MutableClock
    private lateinit var repo: LogRepository
    private val extraDbNames = mutableListOf<String>()
    private val extraRepos = mutableListOf<LogRepository>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbName = randomDbName()
        clock = MutableClock(Instant.parse("2026-12-26T02:00:00Z"))
        repo = LogRepository(context, clock = clock, dbName = dbName)
    }

    @After
    fun tearDown() {
        repo.close()
        extraRepos.forEach { it.close() }
        context.deleteDatabase(dbName)
        extraDbNames.forEach { context.deleteDatabase(it) }
    }

    private fun randomDbName(): String = "log_${UUID.randomUUID().toString().take(8)}.db"

    /** 新建一个独立仓库（测试结束后统一关闭、删除库文件） */
    private fun newRepo(name: String = randomDbName()): LogRepository {
        extraDbNames += name
        return LogRepository(context, clock = clock, dbName = name).also { extraRepos += it }
    }

    /**
     * 按阶段下数自动生成合法草稿：默认每阶段 1 分钟（结束秒数 = 序号 × 60，最多 20 段刚好 1200 秒）；
     * 需要任意阶段时长或 20 分钟到点结束时用 [endSecs] 显式指定每个阶段的累计结束秒数。
     */
    private fun draft(
        strokes: List<Int> = listOf(12),
        startedAt: Long = 1_000_000L,
        endedAt: Long? = null,
        endSecs: List<Int>? = null,
        level: StimulusLevel = StimulusLevel.MEDIUM,
        ejaculated: Boolean = false,
        endReason: EndReason = EndReason.NORMAL,
    ): LogRecordDraft {
        val ends = endSecs ?: strokes.indices.map { (it + 1) * 60 }
        require(ends.size == strokes.size) { "endSecs 与 strokes 数量必须一致" }
        return LogRecordDraft(
            startedAt = startedAt,
            endedAt = endedAt ?: (startedAt + ends.last() * 1000L),
            stimulationLevel = level,
            ejaculated = ejaculated,
            endReason = endReason,
            stages = strokes.mapIndexed { index, value ->
                LogStageDraft(stageIndex = index + 1, endSec = ends[index], strokes = value)
            },
        )
    }

    /** 原始草稿：阶段明细完全由调用方给定（用于构造非法数据） */
    private fun rawDraft(
        stages: List<LogStageDraft>,
        startedAt: Long = 1_000_000L,
        endedAt: Long = startedAt + 1_200_000L,
        endReason: EndReason = EndReason.NORMAL,
    ): LogRecordDraft = LogRecordDraft(
        startedAt = startedAt,
        endedAt = endedAt,
        stimulationLevel = StimulusLevel.MEDIUM,
        ejaculated = false,
        endReason = endReason,
        stages = stages,
    )

    private suspend fun expectIllegalArgument(block: suspend () -> Unit): String? {
        try {
            block()
        } catch (e: IllegalArgumentException) {
            return e.message
        }
        fail("应该抛出 IllegalArgumentException")
        return null
    }

    // ---------- 保存 + 查询 ----------

    @Test
    fun saveAndQuery_ordersByStartedAtDesc_andPersistsStages() = runBlocking {
        val t0 = clock.millis()
        val aId = repo.saveRecord(
            draft(strokes = listOf(12), startedAt = 1_000_000L, level = StimulusLevel.MEDIUM),
        )
        clock.advanceMillis(1_000)
        val bId = repo.saveRecord(
            draft(
                strokes = listOf(5, 15, 25),
                startedAt = 2_000_000L,
                level = StimulusLevel.HIGH,
                ejaculated = true,
            ),
        )
        clock.advanceMillis(1_000)
        val cId = repo.saveRecord(
            draft(
                strokes = listOf(1, 2, 3, 4),
                startedAt = 500_000L,
                endSecs = listOf(300, 600, 900, 1200),
                ejaculated = true,
                endReason = EndReason.TIME_LIMIT,
            ),
        )
        clock.advanceMillis(1_000)
        val dId = repo.saveRecord(
            draft(strokes = listOf(3, 4), startedAt = 1_000_000L, level = StimulusLevel.LOW),
        )
        assertTrue(aId > 0 && bId > aId && cId > bId && dId > cId)

        val list = repo.sessions.first()
        // 按开始时间倒序；开始时间相同的（A 与 D）按 id 倒序（后保存的 D 在前）
        assertEquals(listOf(bId, dId, aId, cId), list.map { it.id })

        // B：3 个阶段（60 / 120 / 180 秒），总下数 45，强度高，射了
        val b = list[0]
        assertEquals(2_000_000L, b.session.startedAt)
        assertEquals(2_180_000L, b.session.endedAt)
        assertEquals(180, b.session.durationSec)
        assertEquals(StimulusLevel.HIGH, b.session.stimulationLevel)
        assertTrue(b.session.ejaculated)
        assertEquals(EndReason.NORMAL, b.session.endReason)
        assertEquals(3, b.session.stageCount)
        assertEquals(45, b.session.totalStrokes)
        assertEquals(t0 + 1_000, b.session.createdAt)
        assertEquals(listOf(1, 2, 3), b.stages.map { it.stageIndex })
        assertEquals(listOf(60, 120, 180), b.stages.map { it.endSec })
        assertEquals(listOf(5, 15, 25), b.stages.map { it.strokes })
        assertTrue(b.stages.all { it.sessionId == bId && it.id > 0 })
        assertEquals(3, b.stages.map { it.id }.distinct().size)

        // D：2 个阶段，120 秒，总下数 7，强度低
        val d = list[1]
        assertEquals(1_000_000L, d.session.startedAt)
        assertEquals(1_120_000L, d.session.endedAt)
        assertEquals(120, d.session.durationSec)
        assertEquals(StimulusLevel.LOW, d.session.stimulationLevel)
        assertEquals(EndReason.NORMAL, d.session.endReason)
        assertEquals(2, d.session.stageCount)
        assertEquals(7, d.session.totalStrokes)
        assertEquals(t0 + 3_000, d.session.createdAt)
        assertEquals(listOf(60, 120), d.stages.map { it.endSec })
        assertEquals(listOf(3, 4), d.stages.map { it.strokes })

        // A：1 个阶段，60 秒，总下数 12，没射
        val a = list[2]
        assertEquals(aId, a.id)
        assertEquals(60, a.session.durationSec)
        assertEquals(1, a.session.stageCount)
        assertEquals(12, a.session.totalStrokes)
        assertEquals(StimulusLevel.MEDIUM, a.session.stimulationLevel)
        assertEquals(false, a.session.ejaculated)
        assertEquals(EndReason.NORMAL, a.session.endReason)
        assertEquals(t0, a.session.createdAt)
        val aStage = a.stages.single()
        assertEquals(1, aStage.stageIndex)
        assertEquals(60, aStage.endSec)
        assertEquals(12, aStage.strokes)
        assertEquals(aId, aStage.sessionId)
        assertTrue(aStage.id > 0)

        // C：到点强制结束，4 个阶段，1200 秒，总下数 10
        val c = list[3]
        assertEquals(cId, c.id)
        assertEquals(500_000L, c.session.startedAt)
        assertEquals(1_700_000L, c.session.endedAt)
        assertEquals(1200, c.session.durationSec)
        assertEquals(EndReason.TIME_LIMIT, c.session.endReason)
        assertEquals(4, c.session.stageCount)
        assertEquals(10, c.session.totalStrokes)
        assertTrue(c.session.ejaculated)
        assertEquals(listOf(1, 2, 3, 4), c.stages.map { it.stageIndex })
        assertEquals(listOf(300, 600, 900, 1200), c.stages.map { it.endSec })
        assertEquals(listOf(1, 2, 3, 4), c.stages.map { it.strokes })
        assertEquals(t0 + 2_000, c.session.createdAt)
    }

    @Test
    fun saveRecord_acceptsArbitraryStageTimes_andMoreThanFourStages() = runBlocking {
        // 阶段长短按体感：37 / 95 / 130 / 201 / 260 / 333 秒，共 6 个阶段（超过原来的 4 段），都不是 5 分钟节点
        val endSecs = listOf(37, 95, 130, 201, 260, 333)
        val strokes = listOf(1, 2, 3, 4, 5, 6)
        val id = repo.saveRecord(
            draft(
                strokes = strokes,
                startedAt = 3_000_000L,
                endSecs = endSecs,
                level = StimulusLevel.MEDIUM,
                ejaculated = false,
            ),
        )
        val record = repo.sessions.first().single()
        assertEquals(id, record.id)
        assertEquals(6, record.session.stageCount)
        assertEquals(333, record.session.durationSec)
        assertEquals(21, record.session.totalStrokes)
        assertEquals(EndReason.NORMAL, record.session.endReason)
        assertEquals(endSecs, record.stages.map { it.endSec })
        assertEquals(strokes, record.stages.map { it.strokes })
        assertEquals(listOf(1, 2, 3, 4, 5, 6), record.stages.map { it.stageIndex })

        // TIME_LIMIT 不要求 4 个阶段：只要最后一个阶段结束秒数正好是 1200 秒就合法
        val timeLimitId = repo.saveRecord(
            draft(
                strokes = listOf(8, 9),
                startedAt = 4_000_000L,
                endSecs = listOf(60, 1200),
                ejaculated = true,
                endReason = EndReason.TIME_LIMIT,
            ),
        )
        val timeLimit = repo.sessions.first().first { it.id == timeLimitId }
        assertEquals(2, timeLimit.session.stageCount)
        assertEquals(1200, timeLimit.session.durationSec)
        assertEquals(EndReason.TIME_LIMIT, timeLimit.session.endReason)
        assertEquals(listOf(60, 1200), timeLimit.stages.map { it.endSec })
        assertEquals(17, timeLimit.session.totalStrokes)

        // 满额阶段数 LOG_MAX_STAGES 也合法
        val maxStages = LOG_MAX_STAGES
        val maxStagesId = repo.saveRecord(
            rawDraft(
                stages = (1..maxStages).map { LogStageDraft(it, it * 60, 1) },
                endedAt = 1_000_000L,
            ),
        )
        val maxRecord = repo.sessions.first().first { it.id == maxStagesId }
        assertEquals(maxStages, maxRecord.session.stageCount)
        assertEquals(maxStages, maxRecord.session.totalStrokes)
    }

    // ---------- 非法草稿拒绝 ----------

    @Test
    fun saveRecord_rejectsInvalidDrafts_andLeavesDbUnchanged() = runBlocking {
        val validId = repo.saveRecord(draft(strokes = listOf(12)))

        // 负下数
        assertEquals(
            "下数不能为负数",
            expectIllegalArgument { repo.saveRecord(rawDraft(listOf(LogStageDraft(1, 60, -1)))) },
        )
        // 空阶段
        assertEquals(
            "阶段数需要在 1 到 $LOG_MAX_STAGES 之间",
            expectIllegalArgument { repo.saveRecord(rawDraft(emptyList())) },
        )
        // 超过阶段数上限
        assertEquals(
            "阶段数需要在 1 到 $LOG_MAX_STAGES 之间",
            expectIllegalArgument {
                repo.saveRecord(rawDraft((1..(LOG_MAX_STAGES + 1)).map { LogStageDraft(it, it * 50, 1) }))
            },
        )
        // 阶段序号不是从 1 开始
        assertEquals(
            "阶段序号必须从 1 连续",
            expectIllegalArgument { repo.saveRecord(rawDraft(listOf(LogStageDraft(2, 60, 1)))) },
        )
        // 阶段序号不连续（1、3）
        assertEquals(
            "阶段序号必须从 1 连续",
            expectIllegalArgument {
                repo.saveRecord(
                    rawDraft(listOf(LogStageDraft(1, 60, 1), LogStageDraft(3, 120, 2))),
                )
            },
        )
        // 阶段序号重复（1、1）
        assertEquals(
            "阶段序号必须从 1 连续",
            expectIllegalArgument {
                repo.saveRecord(
                    rawDraft(listOf(LogStageDraft(1, 60, 1), LogStageDraft(1, 120, 2))),
                )
            },
        )
        // 阶段结束秒数为 0 / 超过 20 分钟
        assertEquals(
            "阶段结束时间必须在 1 秒到 20 分钟之间",
            expectIllegalArgument { repo.saveRecord(rawDraft(listOf(LogStageDraft(1, 0, 1)))) },
        )
        assertEquals(
            "阶段结束时间必须在 1 秒到 20 分钟之间",
            expectIllegalArgument { repo.saveRecord(rawDraft(listOf(LogStageDraft(1, 1201, 1)))) },
        )
        // 阶段结束时间没有严格递增（等于上一阶段 / 早于上一阶段）
        assertEquals(
            "阶段结束时间必须晚于上一阶段",
            expectIllegalArgument {
                repo.saveRecord(
                    rawDraft(listOf(LogStageDraft(1, 60, 1), LogStageDraft(2, 60, 2))),
                )
            },
        )
        assertEquals(
            "阶段结束时间必须晚于上一阶段",
            expectIllegalArgument {
                repo.saveRecord(
                    rawDraft(listOf(LogStageDraft(1, 120, 1), LogStageDraft(2, 60, 2))),
                )
            },
        )
        // 下数超过 5 位
        assertEquals(
            "下数最多 5 位",
            expectIllegalArgument { repo.saveRecord(rawDraft(listOf(LogStageDraft(1, 60, 100_000)))) },
        )
        // 到点自动结束的最后一个阶段必须是 1200 秒
        assertEquals(
            "到点自动结束的时长必须是 20 分钟",
            expectIllegalArgument {
                repo.saveRecord(
                    rawDraft(
                        stages = listOf(LogStageDraft(1, 60, 1), LogStageDraft(2, 120, 2)),
                        endReason = EndReason.TIME_LIMIT,
                    ),
                )
            },
        )
        // 结束时间早于开始时间
        assertEquals(
            "结束时间不能早于开始时间",
            expectIllegalArgument {
                repo.saveRecord(
                    rawDraft(
                        stages = listOf(LogStageDraft(1, 60, 1)),
                        startedAt = 1_000_000L,
                        endedAt = 999_999L,
                    ),
                )
            },
        )

        // 全部被拒后库里仍只有最初那一条、阶段也没多
        val afterRejects = repo.sessions.first()
        assertEquals(listOf(validId), afterRejects.map { it.id })
        assertEquals(listOf(12), afterRejects.single().stages.map { it.strokes })

        // 合法边界：4 个阶段、每阶段 99999 下（5 位上限）可以保存
        val maxId = repo.saveRecord(
            draft(
                strokes = listOf(99_999, 99_999, 99_999, 99_999),
                startedAt = 2_000_000L,
                endSecs = listOf(300, 600, 900, 1200),
                endReason = EndReason.TIME_LIMIT,
            ),
        )
        val maxRecord = repo.sessions.first().first { it.id == maxId }
        assertEquals(4, maxRecord.session.stageCount)
        assertEquals(1200, maxRecord.session.durationSec)
        assertEquals(399_996, maxRecord.session.totalStrokes)
        assertEquals(listOf(99_999, 99_999, 99_999, 99_999), maxRecord.stages.map { it.strokes })

        // 下数为 0 也合法
        val zeroId = repo.saveRecord(draft(strokes = listOf(0), startedAt = 3_000_000L))
        assertEquals(0, repo.sessions.first().first { it.id == zeroId }.session.totalStrokes)
    }

    // ---------- 快照导出 / 还原 ----------

    @Test
    fun exportAndRestoreSnapshot_roundTripsAcrossDatabases_overwritesAndSurvivesReopen() = runBlocking {
        repo.saveRecord(draft(strokes = listOf(12), startedAt = 1_000_000L))
        clock.advanceMillis(5_000)
        repo.saveRecord(
            draft(
                strokes = listOf(3, 0, 9, 4),
                startedAt = 2_000_000L,
                endSecs = listOf(300, 600, 900, 1200),
                level = StimulusLevel.HIGH,
                ejaculated = true,
                endReason = EndReason.TIME_LIMIT,
            ),
        )
        val snapshot = repo.exportSnapshot()
        assertEquals(2, snapshot.records.size)
        assertEquals(listOf(2_000_000L, 1_000_000L), snapshot.records.map { it.session.startedAt })

        // 还原到一个全新库：内容完全一致（含记录 id、阶段 id 与关联关系）
        val targetName = randomDbName()
        val target = newRepo(targetName)
        target.restoreSnapshot(snapshot)
        assertEquals(snapshot.records, target.exportSnapshot().records)
        val restored = target.sessions.first()
        assertEquals(snapshot.records.map { it.session }, restored.map { it.session })
        assertEquals(snapshot.records.flatMap { it.stages }, restored.flatMap { it.stages })
        assertEquals(listOf(2_000_000L, 1_000_000L), restored.map { it.session.startedAt })

        // 覆盖还原：目标库先多写一条，再还原回快照 → 只剩快照内容
        target.saveRecord(draft(strokes = listOf(99), startedAt = 9_000_000L))
        assertEquals(3, target.exportSnapshot().records.size)
        target.restoreSnapshot(snapshot)
        assertEquals(snapshot.records, target.exportSnapshot().records)

        // 空快照：整库清空
        target.restoreSnapshot(LogSnapshot(records = emptyList()))
        assertTrue(target.exportSnapshot().records.isEmpty())

        // 再还原回快照并重开数据库：数据仍在且一致
        target.restoreSnapshot(snapshot)
        val reopened = newRepo(targetName)
        assertEquals(snapshot.records, reopened.exportSnapshot().records)
        assertEquals(snapshot.records, target.exportSnapshot().records)
    }

    @Test
    fun restoreSnapshot_rejectsInvalidSnapshots_withoutTouchingLocalData() = runBlocking {
        val id1 = repo.saveRecord(draft(strokes = listOf(12), startedAt = 1_000_000L))
        clock.advanceMillis(1_000)
        val id2 = repo.saveRecord(draft(strokes = listOf(7, 8), startedAt = 2_000_000L))
        val before = repo.exportSnapshot()
        val r1 = before.records.first { it.id == id1 }
        val r2 = before.records.first { it.id == id2 }
        assertEquals(listOf(id2, id1), before.records.map { it.id })
        assertEquals(listOf(60), r1.stages.map { it.endSec })
        assertEquals(listOf(60, 120), r2.stages.map { it.endSec })

        suspend fun expectRejected(snapshot: LogSnapshot, expectedMessage: String) {
            assertEquals(expectedMessage, expectIllegalArgument { repo.restoreSnapshot(snapshot) })
            // 被拒后本机数据分毫未动
            assertEquals(before.records, repo.exportSnapshot().records)
        }

        // 总下数不等于各阶段之和
        expectRejected(
            LogSnapshot(listOf(r1.copy(session = r1.session.copy(totalStrokes = r1.session.totalStrokes + 1)))),
            "总下数必须等于各阶段下数之和",
        )
        // 时长不等于最后阶段结束时间
        expectRejected(
            LogSnapshot(listOf(r1.copy(session = r1.session.copy(durationSec = 600)))),
            "时长必须等于最后阶段结束时间",
        )
        // 负下数
        expectRejected(
            LogSnapshot(
                listOf(
                    r1.copy(
                        session = r1.session.copy(totalStrokes = -5),
                        stages = listOf(r1.stages.single().copy(strokes = -5)),
                    ),
                ),
            ),
            "下数不能为负数",
        )
        // 阶段不属于这条记录
        expectRejected(
            LogSnapshot(listOf(r1.copy(stages = listOf(r1.stages.single().copy(sessionId = id2 + 100))))),
            "阶段不属于这条记录",
        )
        // 阶段序号不连续（1、3）；阶段数 / 时长 / 总下数都凑到一致，确保命中序号校验
        val brokenIndex = r2.copy(
            session = r2.session.copy(durationSec = 180),
            stages = listOf(
                r2.stages[0],
                r2.stages[1].copy(stageIndex = 3, endSec = 180),
            ),
        )
        expectRejected(LogSnapshot(listOf(brokenIndex)), "阶段序号必须从 1 连续")
        // 阶段数不一致
        expectRejected(
            LogSnapshot(listOf(r2.copy(session = r2.session.copy(stageCount = 3)))),
            "阶段数量与记录不一致",
        )
        // 阶段结束秒数没有严格递增（两个阶段都是 60 秒），时长 / 总下数保持一致
        val notIncreasing = r2.copy(
            session = r2.session.copy(durationSec = 60),
            stages = listOf(r2.stages[0], r2.stages[1].copy(endSec = 60)),
        )
        expectRejected(LogSnapshot(listOf(notIncreasing)), "阶段结束时间必须晚于上一阶段")
        // 阶段结束秒数超过 20 分钟
        val tooLong = r1.copy(
            session = r1.session.copy(durationSec = 1201),
            stages = listOf(r1.stages.single().copy(endSec = 1201)),
        )
        expectRejected(LogSnapshot(listOf(tooLong)), "阶段结束时间必须在 1 秒到 20 分钟之间")
        // 到点自动结束的时长不是 20 分钟
        expectRejected(
            LogSnapshot(listOf(r1.copy(session = r1.session.copy(endReason = EndReason.TIME_LIMIT)))),
            "到点自动结束的时长必须是 20 分钟",
        )
        // 记录 id 重复
        expectRejected(LogSnapshot(listOf(r1, r1)), "记录 id 重复")
        // 阶段 id 重复（两条各自合法，但共用同一个阶段 id）
        val duplicatedStageRecord = r1.copy(
            session = r1.session.copy(id = 9999),
            stages = listOf(r1.stages.single().copy(sessionId = 9999)),
        )
        expectRejected(LogSnapshot(listOf(r1, duplicatedStageRecord)), "阶段 id 重复")
        // 记录 id 非法
        expectRejected(
            LogSnapshot(listOf(r1.copy(session = r1.session.copy(id = 0)))),
            "记录 id 不合法",
        )
        // 阶段 id 非法
        expectRejected(
            LogSnapshot(listOf(r1.copy(stages = listOf(r1.stages.single().copy(id = 0))))),
            "阶段 id 不合法",
        )
        // 结束时间早于开始时间
        expectRejected(
            LogSnapshot(listOf(r1.copy(session = r1.session.copy(endedAt = r1.session.startedAt - 1)))),
            "结束时间不能早于开始时间",
        )

        // 所有非法快照都被拒后，本机数据仍是原样
        assertEquals(before.records, repo.exportSnapshot().records)
        assertEquals(listOf(id2, id1), repo.sessions.first().map { it.id })
    }

    // ---------- 数据库行为 ----------

    @Test
    fun upgradeFromV1_migratesRecordsWithoutStimulationTypeAndKeepsStages() = runBlocking {
        val name = randomDbName()
        extraDbNames += name
        val dbFile = context.getDatabasePath(name)
        dbFile.parentFile?.mkdirs()
        // 手工按 v1 结构建库并写入一条「3 阶段 / 600 秒 / 视觉刺激 · 高」的旧记录（id 固定为 7）
        val raw = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            raw.execSQL(
                "CREATE TABLE sessions (id INTEGER PRIMARY KEY AUTOINCREMENT, started_at INTEGER NOT NULL, " +
                    "ended_at INTEGER NOT NULL, duration_sec INTEGER NOT NULL, stimulation_type TEXT NOT NULL, " +
                    "stimulation_level TEXT NOT NULL, ejaculated INTEGER NOT NULL, end_reason TEXT NOT NULL, " +
                    "stage_count INTEGER NOT NULL, total_strokes INTEGER NOT NULL, created_at INTEGER NOT NULL)",
            )
            raw.execSQL(
                "CREATE TABLE stages (id INTEGER PRIMARY KEY AUTOINCREMENT, session_id INTEGER NOT NULL " +
                    "REFERENCES sessions(id) ON DELETE CASCADE, stage_index INTEGER NOT NULL, " +
                    "end_sec INTEGER NOT NULL, strokes INTEGER NOT NULL, UNIQUE(session_id, stage_index))",
            )
            raw.execSQL("CREATE INDEX idx_log_stages_session ON stages (session_id)")
            raw.execSQL("CREATE INDEX idx_log_sessions_started ON sessions (started_at)")
            raw.execSQL(
                "INSERT INTO sessions (id, started_at, ended_at, duration_sec, stimulation_type, stimulation_level, " +
                    "ejaculated, end_reason, stage_count, total_strokes, created_at) " +
                    "VALUES (7, 1000, 601000, 600, 'VISUAL', 'HIGH', 1, 'NORMAL', 2, 30, 7777)",
            )
            raw.execSQL("INSERT INTO stages (id, session_id, stage_index, end_sec, strokes) VALUES (3, 7, 1, 300, 10)")
            raw.execSQL("INSERT INTO stages (id, session_id, stage_index, end_sec, strokes) VALUES (4, 7, 2, 600, 20)")
            raw.version = 1
        } finally {
            raw.close()
        }

        // 用当前仓库打开：触发 v1 → v2 升级，旧记录保留、stimulation_type 列被去掉
        val migrated = newRepo(name)
        val records = migrated.sessions.first()
        assertEquals(1, records.size)
        val record = records.single()
        assertEquals(7L, record.id)
        assertEquals(1000L, record.session.startedAt)
        assertEquals(601000L, record.session.endedAt)
        assertEquals(600, record.durationSec)
        assertEquals(StimulusLevel.HIGH, record.stimulationLevel)
        assertTrue(record.ejaculated)
        assertEquals(EndReason.NORMAL, record.endReason)
        assertEquals(2, record.stageCount)
        assertEquals(30, record.totalStrokes)
        assertEquals(7777L, record.createdAt)
        assertEquals(listOf(3L, 4L), record.stages.map { it.id })
        assertEquals(listOf(1, 2), record.stages.map { it.stageIndex })
        assertEquals(listOf(300, 600), record.stages.map { it.endSec })
        assertEquals(listOf(10, 20), record.stages.map { it.strokes })

        // 迁移后的库可以继续正常写入（新表没有 stimulation_type 列）
        val newId = migrated.saveRecord(draft(strokes = listOf(5), startedAt = 2_000_000L))
        assertEquals(2, migrated.sessions.first().size)
        assertTrue(migrated.sessions.first().any { it.id == newId })

        // 迁移后的整库快照可导出并还原到全新库
        val snap = migrated.exportSnapshot()
        val target = newRepo()
        target.restoreSnapshot(snap)
        assertEquals(snap.records, target.exportSnapshot().records)
    }

    @Test
    fun foreignKeys_cascadeDeleteStages() = runBlocking {
        val name = randomDbName()
        val other = newRepo(name)
        val id = other.saveRecord(draft(strokes = listOf(4, 5), startedAt = 1_000_000L))
        other.close()

        val helper = LogOpenHelper(context, name)
        try {
            val db = helper.writableDatabase
            val stagesBefore = db.rawQuery(
                "SELECT COUNT(*) FROM ${LogOpenHelper.TABLE_STAGES} WHERE ${LogOpenHelper.COL_SESSION_ID} = ?",
                arrayOf(id.toString()),
            ).use { cursor ->
                cursor.moveToFirst()
                cursor.getInt(0)
            }
            assertEquals(2, stagesBefore)

            val deleted = db.delete(LogOpenHelper.TABLE_SESSIONS, "${LogOpenHelper.COL_ID} = ?", arrayOf(id.toString()))
            assertEquals(1, deleted)
            val stagesAfter = db.rawQuery("SELECT COUNT(*) FROM ${LogOpenHelper.TABLE_STAGES}", null).use { cursor ->
                cursor.moveToFirst()
                cursor.getInt(0)
            }
            assertEquals(0, stagesAfter)
        } finally {
            helper.close()
        }
    }

    @Test
    fun closeAndReopen_keepsSavedRecords() = runBlocking {
        val name = randomDbName()
        val first = newRepo(name)
        val id = first.saveRecord(draft(strokes = listOf(4, 5), startedAt = 1_000_000L))
        val expected = first.exportSnapshot().records
        first.close()

        val second = newRepo(name)
        assertEquals(expected, second.exportSnapshot().records)
        assertEquals(id, second.sessions.first().single().id)
        assertEquals(9, second.sessions.first().single().totalStrokes)
    }

    @Test
    fun closeAndReopen_emptyDbHasNoRecords() = runBlocking {
        val name = randomDbName()
        val first = newRepo(name)
        assertTrue(first.sessions.first().isEmpty())
        first.close()
        assertTrue(newRepo(name).sessions.first().isEmpty())
    }
}

/** 可手动推进的测试时钟 */
private class MutableClock(private var instant: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this

    override fun instant(): Instant = instant

    fun advanceMillis(millis: Long) {
        instant = instant.plusMillis(millis)
    }
}