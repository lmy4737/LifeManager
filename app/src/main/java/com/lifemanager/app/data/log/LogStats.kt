package com.lifemanager.app.data.log

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 统计计算（纯函数，可传入 today / zone 便于单测）。
 *
 * 口径：
 * - 按本机时区的自然日统计，包含今天；按记录的 startedAt（开始时间）归属日期；
 * - 近一周 = 今天及之前 6 天（共 7 天）
 * - 近一月 = 今天及之前 29 天（共 30 天）
 * - 近一年 = 今天及之前 364 天（共 365 天）
 * - 没有数据显示 0。
 */

/** 某个范围内的统计：自慰次数 + 射精次数（射了次数） */
data class LogCountStat(
    val count: Int,
    val ejaculatedCount: Int,
)

/** 近一周 / 近一月 / 近一年三个范围的统计 */
data class LogStats(
    val week: LogCountStat,
    val month: LogCountStat,
    val year: LogCountStat,
)

/** 近一周包含的天数（含今天） */
const val LOG_WEEK_DAYS = 7

/** 近一月包含的天数（含今天） */
const val LOG_MONTH_DAYS = 30

/** 近一年包含的天数（含今天） */
const val LOG_YEAR_DAYS = 365

/**
 * 计算全部记录的近一周 / 近一月 / 近一年统计。
 * [today] 默认为 [LocalDate.now]（本机时区），[zone] 默认为本机时区。
 */
fun computeLogStats(
    records: List<LogRecord>,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
): LogStats = LogStats(
    week = countLogStatsInRange(records, today.minusDays((LOG_WEEK_DAYS - 1).toLong()), today, zone),
    month = countLogStatsInRange(records, today.minusDays((LOG_MONTH_DAYS - 1).toLong()), today, zone),
    year = countLogStatsInRange(records, today.minusDays((LOG_YEAR_DAYS - 1).toLong()), today, zone),
)

/**
 * 统计 startedAt 落在 [startDate]..[endDate]（含两端，本地自然日）内的记录数与射精次数。
 */
fun countLogStatsInRange(
    records: List<LogRecord>,
    startDate: LocalDate,
    endDate: LocalDate,
    zone: ZoneId,
): LogCountStat {
    var count = 0
    var ejaculated = 0
    records.forEach { record ->
        val day = localDateOf(record.session.startedAt, zone)
        if (!day.isBefore(startDate) && !day.isAfter(endDate)) {
            count += 1
            if (record.session.ejaculated) ejaculated += 1
        }
    }
    return LogCountStat(count = count, ejaculatedCount = ejaculated)
}

/** 墙钟毫秒 → 指定时区的本地自然日 */
fun localDateOf(epochMillis: Long, zone: ZoneId): LocalDate =
    Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()