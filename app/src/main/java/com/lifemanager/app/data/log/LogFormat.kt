package com.lifemanager.app.data.log

import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * 私密时长记录模块的格式化工具（纯函数，不依赖 Compose，便于单测）。
 */

/** 计时显示：mm:ss（如 00:00、05:00、20:00）；超过 99 分钟不截断，按实际分钟数显示 */
fun formatTimerText(totalSeconds: Int): String {
    val seconds = totalSeconds.coerceAtLeast(0)
    val minutes = seconds / 60
    val rest = seconds % 60
    return String.format(Locale.ROOT, "%02d:%02d", minutes, rest)
}

/** 时长显示：如「15 分钟」（有效计时秒数按 5 分钟一个阶段计，300/600/900/1200） */
fun formatDurationMinutes(durationSec: Int): String = "${durationSec / 60} 分钟"

/** 刺激强度显示：如「视觉刺激 · 中」 */
fun formatStimulusText(type: StimulusType, level: StimulusLevel): String = "${type.label} · ${level.label}"

/** 阶段数显示：如「3 个阶段」 */
fun formatStageCount(stageCount: Int): String = "$stageCount 个阶段"

/** 是否射精显示：「射了」/「没射」 */
fun formatEjaculated(ejaculated: Boolean): String = if (ejaculated) "射了" else "没射"

/** 总下数显示：如「总下数 128」 */
fun formatTotalStrokes(totalStrokes: Int): String = "总下数 $totalStrokes"

/** 某阶段的累计时间描述：如「0–5 分钟 · 累计 5:00」（累计分钟不补零，秒补足两位） */
fun formatStageRangeText(stageIndex: Int, endSec: Int): String {
    val startMinutes = (stageIndex - 1) * (LOG_STAGE_SECONDS / 60)
    val endMinutes = endSec / 60
    val restSeconds = String.format(Locale.ROOT, "%02d", endSec % 60)
    return "$startMinutes–$endMinutes 分钟 · 累计 $endMinutes:$restSeconds"
}

/**
 * 开始时间显示（跟随设置里的 12/24 小时制）：
 * - 24 小时制：「2026年12月26日 14:05」
 * - 12 小时制：「2026年12月26日 下午 2:05」（上午 / 下午 + 12 小时数字，与母界面问候语一致）
 */
fun formatStartedAtTime(
    epochMillis: Long,
    timeFormat24h: Boolean,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    val local = Instant.ofEpochMilli(epochMillis).atZone(zone)
    val date = "${local.year}年${local.monthValue}月${local.dayOfMonth}日"
    val minute = String.format(Locale.ROOT, "%02d", local.minute)
    return if (timeFormat24h) {
        val hour = String.format(Locale.ROOT, "%02d", local.hour)
        "$date $hour:$minute"
    } else {
        val ampm = if (local.hour < 12) "上午" else "下午"
        val hour12 = if (local.hour % 12 == 0) 12 else local.hour % 12
        "$date $ampm $hour12:$minute"
    }
}