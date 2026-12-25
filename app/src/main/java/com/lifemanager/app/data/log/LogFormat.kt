package com.lifemanager.app.data.log

/**
 * 私密时长记录模块的格式化工具（纯函数，不依赖 Compose，便于单测）。
 */

/** 计时显示：mm:ss（如 00:00、05:00、20:00）；超过 99 分钟不截断，按实际分钟数显示 */
fun formatTimerText(totalSeconds: Int): String {
    val seconds = totalSeconds.coerceAtLeast(0)
    val minutes = seconds / 60
    val rest = seconds % 60
    return String.format(java.util.Locale.ROOT, "%02d:%02d", minutes, rest)
}

/**
 * 时长显示（按实际有效计时秒数）：
 * 45 秒 → 「45 秒」；300 秒 → 「5 分钟」；65 秒 → 「1 分 5 秒」；1200 秒 → 「20 分钟」。
 */
fun formatDurationText(durationSec: Int): String {
    val total = durationSec.coerceAtLeast(0)
    val minutes = total / 60
    val rest = total % 60
    return when {
        minutes == 0 -> "$total 秒"
        rest == 0 -> "$minutes 分钟"
        else -> "$minutes 分 $rest 秒"
    }
}

/** 外界刺激强度显示：如「刺激强度 · 中」 */
fun formatStimulusLevel(level: StimulusLevel): String = "刺激强度 · ${level.label}"

/** 阶段数显示：如「3 个阶段」 */
fun formatStageCount(stageCount: Int): String = "$stageCount 个阶段"

/** 是否射精显示：「射了」/「没射」 */
fun formatEjaculated(ejaculated: Boolean): String = if (ejaculated) "射了" else "没射"

/** 总下数显示：如「总下数 128」 */
fun formatTotalStrokes(totalStrokes: Int): String = "总下数 $totalStrokes"

/**
 * 某个阶段的起止与用时描述：如「累计 05:00 · 本阶段 5 分钟」。
 * [startSec] 是上一阶段结束的累计秒数（第 1 阶段为 0），[endSec] 是该阶段结束的累计秒数。
 */
fun formatStageRangeText(startSec: Int, endSec: Int): String {
    val stageDuration = (endSec - startSec).coerceAtLeast(0)
    return "累计 ${formatTimerText(endSec)} · 本阶段 ${formatDurationText(stageDuration)}"
}

/**
 * 开始时间显示（跟随设置里的 12/24 小时制）：
 * - 24 小时制：「2026年12月26日 14:05」
 * - 12 小时制：「2026年12月26日 下午 2:05」（上午 / 下午 + 12 小时数字，与母界面问候语一致）
 */
fun formatStartedAtTime(
    epochMillis: Long,
    timeFormat24h: Boolean,
    zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
): String {
    val local = java.time.Instant.ofEpochMilli(epochMillis).atZone(zone)
    val date = "${local.year}年${local.monthValue}月${local.dayOfMonth}日"
    val minute = String.format(java.util.Locale.ROOT, "%02d", local.minute)
    return if (timeFormat24h) {
        val hour = String.format(java.util.Locale.ROOT, "%02d", local.hour)
        "$date $hour:$minute"
    } else {
        val ampm = if (local.hour < 12) "上午" else "下午"
        val hour12 = if (local.hour % 12 == 0) 12 else local.hour % 12
        "$date $ampm $hour12:$minute"
    }
}