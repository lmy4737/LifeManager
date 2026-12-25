package com.lifemanager.app.log

import com.lifemanager.app.data.log.EndReason
import com.lifemanager.app.data.log.LogRecord
import com.lifemanager.app.data.log.LogSession
import com.lifemanager.app.data.log.LogStage
import com.lifemanager.app.data.log.StimulusLevel
import com.lifemanager.app.data.log.StimulusType
import com.lifemanager.app.data.log.computeLogStats
import com.lifemanager.app.data.log.countLogStatsInRange
import com.lifemanager.app.data.log.localDateOf
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 统计纯函数：
 * - 按本机时区自然日、含今天；按记录 startedAt 归属日期
 * - 近一周 = 今天及之前 6 天；近一月 = 今天及之前 29 天；近一年 = 今天及之前 364 天
 * - 边界：today-6 计入周、today-7 不计入周但计入月；today-29 计入月、today-30 不计入月但计入年；
 *   today-364 计入年、today-365 不计入；未来日期不计入；射精次数只统计「射了」
 */
class LogStatsTest {

    private val shanghai: ZoneId = ZoneId.of("Asia/Shanghai")
    private val today: LocalDate = LocalDate.of(2026, 12, 26)

    private fun epochAt(date: LocalDate, hour: Int = 12, minute: Int = 0, second: Int = 0, zone: ZoneId = shanghai): Long =
        date.atTime(hour, minute, second).atZone(zone).toInstant().toEpochMilli()

    private fun record(startedAt: Long, ejaculated: Boolean, id: Long): LogRecord = LogRecord(
        session = LogSession(
            id = id,
            startedAt = startedAt,
            endedAt = startedAt + 300_000L,
            durationSec = 300,
            stimulationType = StimulusType.VISUAL,
            stimulationLevel = StimulusLevel.MEDIUM,
            ejaculated = ejaculated,
            endReason = EndReason.NORMAL,
            stageCount = 1,
            totalStrokes = 1,
            createdAt = startedAt + 300_000L,
        ),
        stages = listOf(LogStage(id = id, sessionId = id, stageIndex = 1, endSec = 300, strokes = 1)),
    )

    @Test
    fun emptyRecords_allRangesAreZero() {
        val stats = computeLogStats(emptyList(), today = today, zone = shanghai)
        assertEquals(0, stats.week.count)
        assertEquals(0, stats.week.ejaculatedCount)
        assertEquals(0, stats.month.count)
        assertEquals(0, stats.month.ejaculatedCount)
        assertEquals(0, stats.year.count)
        assertEquals(0, stats.year.ejaculatedCount)
    }

    @Test
    fun boundaries_weekMonthYear_includeAndExcludeCorrectDays() {
        val records = listOf(
            // 今天 00:00:00 与 23:59:59 都算今天
            record(epochAt(today, 0, 0, 0), ejaculated = true, id = 1),
            record(epochAt(today, 23, 59, 59), ejaculated = false, id = 2),
            // today-6：周内最早一天（计入周 / 月 / 年）
            record(epochAt(today.minusDays(6), 23, 59, 59), ejaculated = true, id = 3),
            // today-7：不计入周，但计入月 / 年
            record(epochAt(today.minusDays(7), 0, 0, 0), ejaculated = true, id = 4),
            // today-29：月内最早一天（计入月 / 年）
            record(epochAt(today.minusDays(29)), ejaculated = false, id = 5),
            // today-30：不计入月，但计入年
            record(epochAt(today.minusDays(30)), ejaculated = true, id = 6),
            // today-364：年内最早一天（计入年）
            record(epochAt(today.minusDays(364)), ejaculated = false, id = 7),
            // today-365：三个范围都不计入
            record(epochAt(today.minusDays(365)), ejaculated = true, id = 8),
            // 未来一天：不计入
            record(epochAt(today.plusDays(1)), ejaculated = true, id = 9),
        )

        val stats = computeLogStats(records, today = today, zone = shanghai)

        // 近一周：1、2、3 → 3 次，其中射了 1、3 → 2 次
        assertEquals(3, stats.week.count)
        assertEquals(2, stats.week.ejaculatedCount)
        // 近一月：1、2、3、4、5 → 5 次，其中射了 1、3、4 → 3 次
        assertEquals(5, stats.month.count)
        assertEquals(3, stats.month.ejaculatedCount)
        // 近一年：1、2、3、4、5、6、7 → 7 次，其中射了 1、3、4、6 → 4 次
        assertEquals(7, stats.year.count)
        assertEquals(4, stats.year.ejaculatedCount)
    }

    @Test
    fun startedAtDate_isUsedNotEndedAt() {
        // 开始于 today-7 23:55（计入月、不计入周），结束时间写到 today 00:10 —— 仍按 startedAt 归属 today-7
        val start = epochAt(today.minusDays(7), 23, 55)
        val rec = record(startedAt = start, ejaculated = true, id = 1).let { r ->
            r.copy(session = r.session.copy(endedAt = epochAt(today, 0, 10)))
        }
        val stats = computeLogStats(listOf(rec), today = today, zone = shanghai)
        assertEquals(0, stats.week.count)
        assertEquals(0, stats.week.ejaculatedCount)
        assertEquals(1, stats.month.count)
        assertEquals(1, stats.month.ejaculatedCount)
        assertEquals(1, stats.year.count)
        assertEquals(1, stats.year.ejaculatedCount)
    }

    @Test
    fun timezone_determinesWhichLocalDayARecordBelongsTo() {
        // 2026-12-19T16:30:00Z：上海时间是 2026-12-20 00:30（today-6 → 计入周），UTC 时间是 12-19（today-7 → 不计入周）
        val first = Instant.parse("2026-12-19T16:30:00Z").toEpochMilli()
        // 2026-12-26T16:30:00Z：上海时间已是 2026-12-27 00:30（未来 → 不计入），UTC 时间是 12-26（今天 → 计入周）
        val second = Instant.parse("2026-12-26T16:30:00Z").toEpochMilli()
        val records = listOf(
            record(first, ejaculated = true, id = 1),
            record(second, ejaculated = false, id = 2),
        )

        val shanghaiStats = computeLogStats(records, today = today, zone = shanghai)
        assertEquals(1, shanghaiStats.week.count)
        assertEquals(1, shanghaiStats.week.ejaculatedCount)
        assertEquals(1, shanghaiStats.month.count)
        assertEquals(1, shanghaiStats.year.count)
        assertEquals(LocalDate.of(2026, 12, 20), localDateOf(first, shanghai))
        assertEquals(LocalDate.of(2026, 12, 27), localDateOf(second, shanghai))

        val utc = ZoneId.of("UTC")
        val utcStats = computeLogStats(records, today = today, zone = utc)
        // UTC：第一条是 today-7（不计入周但计入月），第二条是今天（计入周）
        assertEquals(1, utcStats.week.count)
        assertEquals(0, utcStats.week.ejaculatedCount)
        assertEquals(2, utcStats.month.count)
        assertEquals(1, utcStats.month.ejaculatedCount)
        assertEquals(2, utcStats.year.count)
        assertEquals(LocalDate.of(2026, 12, 19), localDateOf(first, utc))
        assertEquals(LocalDate.of(2026, 12, 26), localDateOf(second, utc))
    }

    @Test
    fun countLogStatsInRange_customRange_isInclusiveOnBothEnds() {
        val start = LocalDate.of(2026, 12, 1)
        val end = LocalDate.of(2026, 12, 10)
        val records = listOf(
            record(epochAt(LocalDate.of(2026, 11, 30), 23, 59, 59), true, 1), // 范围前一天
            record(epochAt(LocalDate.of(2026, 12, 1), 0, 0, 0), true, 2), // 起始日
            record(epochAt(LocalDate.of(2026, 12, 10), 23, 59, 59), false, 3), // 结束日
            record(epochAt(LocalDate.of(2026, 12, 11), 0, 0, 0), true, 4), // 范围后一天
        )
        val stat = countLogStatsInRange(records, start, end, shanghai)
        assertEquals(2, stat.count)
        assertEquals(1, stat.ejaculatedCount)
    }

    @Test
    fun singleDayWindow_countsOnlyThatDay() {
        val records = listOf(
            record(epochAt(today, 0, 0, 0), true, 1),
            record(epochAt(today.minusDays(1), 23, 59, 59), true, 2),
        )
        val stat = countLogStatsInRange(records, today, today, shanghai)
        assertEquals(1, stat.count)
        assertEquals(1, stat.ejaculatedCount)
    }
}