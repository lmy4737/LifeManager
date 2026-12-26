package com.lifemanager.app.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.lifemanager.app.ui.theme.Dimens
import kotlinx.coroutines.delay
import java.time.LocalTime

/**
 * 问候语：严格读取手机本地时间，每 15 秒刷新一次（跨小时/跨天自动更新）。
 * 24 小时制：「15点了，下午才刚刚开始哦」；12 小时制：「下午3点了，下午才刚刚开始哦」。
 * 字体：直接使用手机系统字体，不指定任何自定义字体。
 */
@Composable
fun TimeGreeting(
    timeFormat24h: Boolean,
    modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.Start,
) {
    val now by produceState(initialValue = LocalTime.now()) {
        while (true) {
            delay(15_000)
            // 文案只跟小时有关：只有跨小时才更新状态，平时不触发重组
            val latest = LocalTime.now()
            if (latest.hour != value.hour) value = latest
        }
    }
    val hour = now.hour
    val hourLabel = if (timeFormat24h) {
        "$hour"
    } else {
        val ampm = if (hour < 12) "上午" else "下午"
        val h12 = if (hour % 12 == 0) 12 else hour % 12
        "$ampm$h12"
    }

    Text(
        text = "${hourLabel}点了，${greetingPhrase(hour)}",
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.primary,
        textAlign = textAlign,
        // 自定义背景下问候语直接浮在壁纸上，自动垫一块圆角玻璃保证可读；默认背景保持原样
        modifier = modifier.glassPlateIfCustomBackground(
            shape = MaterialTheme.shapes.large,
            horizontalPadding = Dimens.gapXl,
            verticalPadding = Dimens.gapLg,
        ),
    )
}

/** 按小时（0-23）返回文案后半句。区间为左闭右开。 */
private fun greetingPhrase(hour: Int): String = when (hour) {
    in 6..7 -> "早上才刚刚开始哦"
    in 8..10 -> "还不算晚哦"
    in 11..12 -> "坚持一下到饭点了"
    in 13..14 -> "下午才刚刚开始哦"
    in 15..17 -> "还不算晚哦"
    in 18..19 -> "坚持一下到饭点了"
    in 20..21 -> "晚上才刚刚开始哦"
    22 -> "快睡觉了哦"
    else -> "该睡觉了哦"
}