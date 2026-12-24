package com.lifemanager.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.lifemanager.app.ui.theme.Dimens
import com.lifemanager.app.ui.theme.LocalGlassTokens
import com.skydoves.cloudy.Sky
import com.skydoves.cloudy.cloudy

/**
 * 圆角液态玻璃：背景模糊 + 半透明染色 + 玻璃边缘高光。
 * 底层用 skydoves/Cloudy（Apache-2.0）：Android 12+ 走 GPU RenderEffect，
 * 更低的系统自动降级为染色玻璃，不会崩、不会卡。
 */

/** 当前页面的背景采样源，由 LifeManagerApp 注入；为 null 时玻璃退化为纯半透明色 */
val LocalSky = staticCompositionLocalOf<Sky?> { null }

/** 玻璃不透明度（0~1），由设置里的滑杆控制，所有玻璃组件共用 */
val LocalGlassAlpha = compositionLocalOf { 0.55f }

/**
 * 液态玻璃表面：模糊背后的内容 + 按不透明度染色 + 渐变高光描边。
 * 用于「浮在背景上」的一级表面：卡片、顶栏、底部导航栏。
 */
@Composable
fun Modifier.liquidGlass(
    shape: Shape,
    alphaScale: Float = 1f,
    blur: Dp = Dimens.glassBlur,
): Modifier {
    val sky = LocalSky.current
    val tokens = LocalGlassTokens.current
    val density = LocalDensity.current
    val alpha = (LocalGlassAlpha.current * alphaScale).coerceIn(0f, 1f)
    val tint = tokens.tint.copy(alpha = alpha)
    val rim = Brush.linearGradient(listOf(tokens.rimStart, tokens.rimEnd))

    val clipped = this.clip(shape)
    val backdrop = if (sky != null) {
        clipped.cloudy(
            sky = sky,
            radius = with(density) { blur.roundToPx() },
            tint = tint,
            shape = shape,
        )
    } else {
        clipped.background(tint, shape)
    }
    return backdrop.border(Dimens.glassBorderWidth, rim, shape)
}

/**
 * 轻量玻璃：不做背景模糊，只给半透明染色 + 高光描边。
 * 用于叠在玻璃卡片内部的小件（按钮等），避免一层套一层的重复模糊。
 */
@Composable
fun Modifier.frostedGlass(
    shape: Shape,
    alphaScale: Float = 1.4f,
): Modifier {
    val tokens = LocalGlassTokens.current
    val alpha = (LocalGlassAlpha.current * alphaScale).coerceIn(0f, 1f)
    val rim = Brush.linearGradient(listOf(tokens.rimStart, tokens.rimEnd))
    return this
        .clip(shape)
        .background(tokens.tint.copy(alpha = alpha), shape)
        .border(Dimens.glassBorderWidth, rim, shape)
}

/**
 * 全局背景：纯白 / 纯黑底 + 几团柔和灰阶光斑 + 斜向高光。
 * 光斑是液态玻璃「有东西可折射」的前提；只使用黑白灰，保持纯黑白主题。
 */
@Composable
fun AppBackground(modifier: Modifier = Modifier) {
    val tokens = LocalGlassTokens.current
    val baseColor = MaterialTheme.colorScheme.background
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        drawRect(color = baseColor)

        val radiusA = w * 0.9f
        val centerA = Offset(w * 0.05f, h * 0.08f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(tokens.ambientA, Color.Transparent),
                center = centerA,
                radius = radiusA,
            ),
            radius = radiusA,
            center = centerA,
        )

        val radiusB = w * 0.8f
        val centerB = Offset(w * 0.95f, h * 0.55f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(tokens.ambientB, Color.Transparent),
                center = centerB,
                radius = radiusB,
            ),
            radius = radiusB,
            center = centerB,
        )

        val radiusC = w * 0.9f
        val centerC = Offset(w * 0.25f, h * 0.98f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(tokens.ambientC, Color.Transparent),
                center = centerC,
                radius = radiusC,
            ),
            radius = radiusC,
            center = centerC,
        )

        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(Color.Transparent, tokens.sheen, Color.Transparent),
                start = Offset(0f, h * 0.1f),
                end = Offset(w, h * 0.9f),
            ),
        )
    }
}