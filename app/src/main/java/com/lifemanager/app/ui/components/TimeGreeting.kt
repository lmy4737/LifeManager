package com.lifemanager.app.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import com.lifemanager.app.data.background.BackgroundTone
import com.lifemanager.app.ui.theme.Dimens
import com.lifemanager.app.ui.theme.LocalGlassTokens
import kotlinx.coroutines.delay
import java.time.LocalTime

/**
 * 问候语：严格读取手机本地时间，每 15 秒刷新一次（跨小时/跨天自动更新）。
 * 24 小时制：「15点了，下午才刚刚开始哦」；12 小时制：「下午3点了，下午才刚刚开始哦」。
 * 字体：直接使用手机系统字体，不指定任何自定义字体。
 *
 * 自定义背景：问候语是直接浮在壁纸上的纯文字，不套玻璃框/底板；
 * 按壁纸在问候语落点（屏幕中央横带）的平均亮度自动切换深色或浅色字，
 * 并加一层与字色相反的柔和阴影（浅色字配深色影、深色字配浅色晕）：
 * 均匀壁纸上几乎看不出阴影，只在壁纸亮暗混杂/与字色冲突处兜住可读性。默认背景保持原主题色。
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

    val centerLuma = LocalCustomBackgroundCenterLuma.current
    val baseStyle = MaterialTheme.typography.titleLarge
    val textColor: Color
    val textStyle: TextStyle
    if (centerLuma == null) {
        textColor = MaterialTheme.colorScheme.primary
        textStyle = baseStyle
    } else {
        val tokens = LocalGlassTokens.current
        val useLightText = BackgroundTone.prefersLightText(centerLuma)
        textColor = if (useLightText) tokens.imageTextOnDark else tokens.imageTextOnLight
        val shadowColor = if (useLightText) {
            tokens.imageTextShadowForLight
        } else {
            tokens.imageTextShadowForDark
        }
        val shadowBlurPx = with(LocalDensity.current) { Dimens.backdropTextShadowBlur.toPx() }
        textStyle = baseStyle.copy(
            shadow = Shadow(
                color = shadowColor.copy(alpha = 0.60f),
                offset = Offset.Zero,
                blurRadius = shadowBlurPx,
            ),
        )
    }

    Text(
        text = "${hourLabel}点了，${greetingPhrase(hour)}",
        style = textStyle,
        color = textColor,
        textAlign = textAlign,
        modifier = modifier,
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