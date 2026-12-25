package com.lifemanager.app.log

import com.lifemanager.app.data.log.StimulusLevel
import com.lifemanager.app.data.log.StimulusType
import com.lifemanager.app.data.log.formatDurationMinutes
import com.lifemanager.app.data.log.formatEjaculated
import com.lifemanager.app.data.log.formatStageCount
import com.lifemanager.app.data.log.formatStageRangeText
import com.lifemanager.app.data.log.formatStartedAtTime
import com.lifemanager.app.data.log.formatStimulusText
import com.lifemanager.app.data.log.formatTimerText
import com.lifemanager.app.data.log.formatTotalStrokes
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** 时间与文案格式化纯函数测试 */
class LogFormatTest {

    private val shanghai: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun millisAt(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, shanghai).toInstant().toEpochMilli()

    @Test
    fun formatTimerText_mmss() {
        assertEquals("00:00", formatTimerText(0))
        assertEquals("00:05", formatTimerText(5))
        assertEquals("00:59", formatTimerText(59))
        assertEquals("01:00", formatTimerText(60))
        assertEquals("05:00", formatTimerText(300))
        assertEquals("10:00", formatTimerText(600))
        assertEquals("15:00", formatTimerText(900))
        assertEquals("20:00", formatTimerText(1200))
        assertEquals("59:59", formatTimerText(3599))
        assertEquals("00:00", formatTimerText(-5)) // 负数兜底按 0 显示
    }

    @Test
    fun formatDurationMinutes_stageBased() {
        assertEquals("5 分钟", formatDurationMinutes(300))
        assertEquals("10 分钟", formatDurationMinutes(600))
        assertEquals("15 分钟", formatDurationMinutes(900))
        assertEquals("20 分钟", formatDurationMinutes(1200))
    }

    @Test
    fun formatStimulusText_typeAndLevel() {
        assertEquals("视觉刺激 · 中", formatStimulusText(StimulusType.VISUAL, StimulusLevel.MEDIUM))
        assertEquals("心理刺激 · 低", formatStimulusText(StimulusType.PSYCHOLOGICAL, StimulusLevel.LOW))
        assertEquals("视觉刺激 · 高", formatStimulusText(StimulusType.VISUAL, StimulusLevel.HIGH))
        assertEquals("心理刺激 · 中", formatStimulusText(StimulusType.PSYCHOLOGICAL, StimulusLevel.MEDIUM))
    }

    @Test
    fun formatStageCount_ejaculated_totalStrokes() {
        assertEquals("1 个阶段", formatStageCount(1))
        assertEquals("3 个阶段", formatStageCount(3))
        assertEquals("4 个阶段", formatStageCount(4))
        assertEquals("射了", formatEjaculated(true))
        assertEquals("没射", formatEjaculated(false))
        assertEquals("总下数 0", formatTotalStrokes(0))
        assertEquals("总下数 128", formatTotalStrokes(128))
    }

    @Test
    fun formatStageRangeText_stageCumulativeTime() {
        assertEquals("0–5 分钟 · 累计 5:00", formatStageRangeText(1, 300))
        assertEquals("5–10 分钟 · 累计 10:00", formatStageRangeText(2, 600))
        assertEquals("10–15 分钟 · 累计 15:00", formatStageRangeText(3, 900))
        assertEquals("15–20 分钟 · 累计 20:00", formatStageRangeText(4, 1200))
    }

    @Test
    fun formatStartedAtTime_24Hour() {
        assertEquals(
            "2026年12月26日 14:05",
            formatStartedAtTime(millisAt(2026, 12, 26, 14, 5), timeFormat24h = true, zone = shanghai),
        )
        assertEquals(
            "2026年12月26日 00:05",
            formatStartedAtTime(millisAt(2026, 12, 26, 0, 5), timeFormat24h = true, zone = shanghai),
        )
        assertEquals(
            "2026年1月2日 09:07",
            formatStartedAtTime(millisAt(2026, 1, 2, 9, 7), timeFormat24h = true, zone = shanghai),
        )
    }

    @Test
    fun formatStartedAtTime_12Hour() {
        // 下午 2:05
        assertEquals(
            "2026年12月26日 下午 2:05",
            formatStartedAtTime(millisAt(2026, 12, 26, 14, 5), timeFormat24h = false, zone = shanghai),
        )
        // 午夜 00:05 → 上午 12:05
        assertEquals(
            "2026年12月26日 上午 12:05",
            formatStartedAtTime(millisAt(2026, 12, 26, 0, 5), timeFormat24h = false, zone = shanghai),
        )
        // 中午 12:30 → 下午 12:30
        assertEquals(
            "2026年12月26日 下午 12:30",
            formatStartedAtTime(millisAt(2026, 12, 26, 12, 30), timeFormat24h = false, zone = shanghai),
        )
        // 上午 9:07
        assertEquals(
            "2026年12月26日 上午 9:07",
            formatStartedAtTime(millisAt(2026, 12, 26, 9, 7), timeFormat24h = false, zone = shanghai),
        )
    }
}