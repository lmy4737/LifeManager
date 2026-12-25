package com.lifemanager.app.log

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.lifemanager.app.data.log.EndReason
import com.lifemanager.app.data.log.LogOpenHelper
import com.lifemanager.app.data.log.LogRecordDraft
import com.lifemanager.app.data.log.LogRepository
import com.lifemanager.app.data.log.LogSnapshot
import com.lifemanager.app.data.log.LogStageDraft
import com.lifemanager.app.data.log.StimulusLevel
import com.lifemanager.app.data.log.StimulusType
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
 * 私密时长记录仓库（log.db：sessions + stages）测试：
 * 保存记录 + 阶段并倒序查询；非法数据拒绝且库不动；exportSnapshot / restoreSnapshot 往返一致、覆盖还原、
 * 非法快照被拒且本机不动；外键级联删除；关闭重开数据仍在。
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

    /** 按阶段数自动生成合法草稿：endSec = 序号 × 300，endedAt 默认 = 最后阶段结束时间 */
    private fun draft(
        strokes: List<Int> = listOf(12),
        startedAt: Long = 1_000_000L,
        endedAt: Long? = null,
        type: StimulusType = StimulusType.VISUAL,
        level: StimulusLevel = StimulusLevel.MEDIUM,
        ejaculated: Boolean = false,
        endReason: EndReason = EndReason.NORMAL,
    ): LogRecordDraft = LogRecordDraft(
        startedAt = startedAt,
        endedAt = endedAt ?: (startedAt + strokes.size * 300_000L),
        stimulationType = type,
        stimulationLevel = level,
        ejaculated = ejaculated,
        endReason = endReason,
        stages = strokes.mapIndexed { index, value ->
            LogStageDraft(stageIndex = index + 1, endSec = (index + 1) * 300, strokes = value)
        },
    )

    /** 原始草稿：阶段明细完全由调用方给定（用于构造非法数据） */
    private fun rawDraft(
        stages: List<LogStageDraft>,
        startedAt: Long = 1_000_000L,
        endedAt: Long = startedAt + 1_200_000L,
        endReason: EndReason = EndReason.NORMAL,
    ): LogRecordDraft = LogRecordDraft(
        startedAt = startedAt,
        endedAt = endedAt,
        stimulationType = StimulusType.VISUAL,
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
                type = StimulusType.PSYCHOLOGICAL,
                level = StimulusLevel.HIGH,
                ejaculated = true,
            ),
        )
        clock.advanceMillis(1_000)
        val cId = repo.saveRecord(
            draft(
                strokes = listOf(1, 2, 3, 4),
                startedAt = 500_000L,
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

        // B：3 个阶段，900 秒，总下数 45，心理刺激 · 高，射了
        val b = list[0]
        assertEquals(2_000_000L, b.session.startedAt)
        assertEquals(2_900_000L, b.session.endedAt)
        assertEquals(900, b.session.durationSec)
        assertEquals(StimulusType.PSYCHOLOGICAL, b.session.stimulationType)
        assertEquals(StimulusLevel.HIGH, b.session.stimulationLevel)
        assertTrue(b.session.ejaculated)
        assertEquals(EndReason.NORMAL, b.session.endReason)
        assertEquals(3, b.session.stageCount)
        assertEquals(45, b.session.totalStrokes)
        assertEquals(t0 + 1_000, b.session.createdAt)
        assertEquals(listOf(1, 2, 3), b.stages.map { it.stageIndex })
        assertEquals(listOf(300, 600, 900), b.stages.map { it.endSec })
        assertEquals(listOf(5, 15, 25), b.stages.map { it.strokes })
        assertTrue(b.stages.all { it.sessionId == bId && it.id > 0 })
        assertEquals(3, b.stages.map { it.id }.distinct().size)

        // D：2 个阶段，600 秒，总下数 7，视觉刺激 · 低
        val d = list[1]
        assertEquals(1_000_000L, d.session.startedAt)
        assertEquals(1_600_000L, d.session.endedAt)
        assertEquals(600, d.session.durationSec)
        assertEquals(StimulusLevel.LOW, d.session.stimulationLevel)
        assertEquals(EndReason.NORMAL, d.session.endReason)
        assertEquals(2, d.session.stageCount)
        assertEquals(7, d.session.totalStrokes)
        assertEquals(t0 + 3_000, d.session.createdAt)
        assertEquals(listOf(300, 600), d.stages.map { it.endSec })
        assertEquals(listOf(3, 4), d.stages.map { it.strokes })

        // A：1 个阶段，300 秒，总下数 12，没射
        val a = list[2]
        assertEquals(aId, a.id)
        assertEquals(300, a.session.durationSec)
        assertEquals(1, a.session.stageCount)
        assertEquals(12, a.session.totalStrokes)
        assertEquals(StimulusType.VISUAL, a.session.stimulationType)
        assertEquals(StimulusLevel.MEDIUM, a.session.stimulationLevel)
        assertEquals(false, a.session.ejaculated)
        assertEquals(EndReason.NORMAL, a.session.endReason)
        assertEquals(t0, a.session.createdAt)
        val aStage = a.stages.single()
        assertEquals(1, aStage.stageIndex)
        assertEquals(300, aStage.endSec)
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

    // ---------- 非法草稿拒绝 ----------

    @Test
    fun saveRecord_rejectsInvalidDrafts_andLeavesDbUnchanged() = runBlocking {
        val validId = repo.saveRecord(draft(strokes = listOf(12)))

        // 负下数
        assertEquals(
            "下数不能为负数",
            expectIllegalArgument { repo.saveRecord(rawDraft(listOf(LogStageDraft(1, 300, -1)))) },
        )
        // 空阶段
        assertEquals(
            "阶段数需要在 1 到 4 之间",
            expectIllegalArgument { repo.saveRecord(rawDraft(emptyList())) },
        )
        // 超过 4 个阶段
        assertEquals(
            "阶段数需要在 1 到 4 之间",
            expectIllegalArgument {
                repo.saveRecord(rawDraft((1..5).map { LogStageDraft(it, it * 300, 1) }))
            },
        )
        // 阶段序号不是从 1 开始
        assertEquals(
            "阶段序号必须从 1 连续",
            expectIllegalArgument { repo.saveRecord(rawDraft(listOf(LogStageDraft(2, 600, 1)))) },
        )
        // 阶段序号不连续（1、3）
        assertEquals(
            "阶段序号必须从 1 连续",
            expectIllegalArgument {
                repo.saveRecord(
                    rawDraft(listOf(LogStageDraft(1, 300, 1), LogStageDraft(3, 900, 2))),
                )
            },
        )
        // 阶段序号重复（1、1）
        assertEquals(
            "阶段序号必须从 1 连续",
            expectIllegalArgument {
                repo.saveRecord(
                    rawDraft(listOf(LogStageDraft(1, 300, 1), LogStageDraft(1, 300, 2))),
                )
            },
        )
        // 结束秒数不是 5 分钟节点
        assertEquals(
            "阶段结束时间必须是 5 分钟节点",
            expectIllegalArgument { repo.saveRecord(rawDraft(listOf(LogStageDraft(1, 299, 1)))) },
        )
        assertEquals(
            "阶段结束时间必须是 5 分钟节点",
            expectIllegalArgument {
                repo.saveRecord(
                    rawDraft(listOf(LogStageDraft(1, 300, 1), LogStageDraft(2, 301, 2))),
                )
            },
        )
        assertEquals(
            "阶段结束时间必须是 5 分钟节点",
            expectIllegalArgument {
                repo.saveRecord(
                    rawDraft(listOf(LogStageDraft(1, 300, 1), LogStageDraft(2, 900, 2))),
                )
            },
        )
        // 下数超过 5 位
        assertEquals(
            "下数最多 5 位",
            expectIllegalArgument { repo.saveRecord(rawDraft(listOf(LogStageDraft(1, 300, 100_000)))) },
        )
        // 到点自动结束只允许 4 阶段 / 20 分钟
        assertEquals(
            "到点自动结束只允许 4 个阶段、20 分钟",
            expectIllegalArgument {
                repo.saveRecord(
                    rawDraft(
                        stages = (1..3).map { LogStageDraft(it, it * 300, 1) },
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
                        stages = listOf(LogStageDraft(1, 300, 1)),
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
        val maxId = repo.saveRecord(rawDraft((1..4).map { LogStageDraft(it, it * 300, 99_999) }))
        val maxRecord = repo.sessions.first().first { it.id == maxId }
        assertEquals(4, maxRecord.session.stageCount)
        assertEquals(1200, maxRecord.session.durationSec)
        assertEquals(399_996, maxRecord.session.totalStrokes)
        assertEquals(listOf(99_999, 99_999, 99_999, 99_999), maxRecord.stages.map { it.strokes })

        // 下数为 0 也合法
        val zeroId = repo.saveRecord(draft(strokes = listOf(0), startedAt = 3_000_000L, endedAt = 3_300_000L))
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
                type = StimulusType.PSYCHOLOGICAL,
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
            session = r2.session.copy(durationSec = 900),
            stages = listOf(
                r2.stages[0],
                r2.stages[1].copy(stageIndex = 3, endSec = 900),
            ),
        )
        expectRejected(LogSnapshot(listOf(brokenIndex)), "阶段序号必须从 1 连续")
        // 阶段数不一致
        expectRejected(
            LogSnapshot(listOf(r2.copy(session = r2.session.copy(stageCount = 3)))),
            "阶段数量与记录不一致",
        )
        // 到点自动结束只允许 4 阶段 / 20 分钟
        expectRejected(
            LogSnapshot(listOf(r1.copy(session = r1.session.copy(endReason = EndReason.TIME_LIMIT)))),
            "到点自动结束只允许 4 个阶段、20 分钟",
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
        // 单阶段记录结束秒数不在 5 分钟节点
        expectRejected(
            LogSnapshot(listOf(r1.copy(stages = listOf(r1.stages.single().copy(endSec = 299))))),
            "阶段结束时间必须是 5 分钟节点",
        )

        // 所有非法快照都被拒后，本机数据仍是原样
        assertEquals(before.records, repo.exportSnapshot().records)
        assertEquals(listOf(id2, id1), repo.sessions.first().map { it.id })
    }

    // ---------- 数据库行为 ----------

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