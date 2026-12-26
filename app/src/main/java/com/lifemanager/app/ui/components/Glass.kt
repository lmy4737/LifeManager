package com.lifemanager.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import com.lifemanager.app.data.background.BackgroundTone
import com.lifemanager.app.ui.theme.Dimens
import com.lifemanager.app.ui.theme.LocalGlassTokens

/**
 * 圆角液态玻璃（纯 Compose 绘制，不依赖任何第三方模糊库、不使用 RenderEffect/GraphicsLayer）：
 * 半透明渐变染色 + 玻璃边缘高光描边。背景是柔和的灰阶光斑，所以无需实时模糊也能显出通透的层次，
 * 并且在任何 Android 版本 / 模拟器 / 真机上都不会因 GPU 模糊路径闪退。
 *
 * 性能：所有渐变/描边都在 drawWithCache 里构建一次（只在尺寸或透明度变化时重建），
 * 一层玻璃只有一次绘制记录（填充 + 高光 + 描边合并为同一层），避免每帧重复分配 Brush/Path。
 */

/** 玻璃不透明度（0~1），由设置里的滑杆控制，所有玻璃组件共用 */
val LocalGlassAlpha = compositionLocalOf { 0.55f }

/**
 * 当前自定义背景图的平均亮度（0..1）；null 表示正在用默认灰阶光斑背景。
 * 非 null 时：玻璃按「壁纸明暗 vs 主题明暗」自动抬到可读性下限（见 BackgroundTone.glassFloorAlpha），
 * 直接放在背景上的文字/输入框也会自动垫一块轻玻璃底板；默认背景下两者都不生效，保持原样。
 */
val LocalCustomBackgroundLuma = compositionLocalOf<Float?> { null }

/**
 * 当前自定义背景图在屏幕中央带（母界面问候语落点）的平均亮度（0..1）；null 表示默认背景。
 * 非 null 时，母界面问候语不套玻璃框，而是按该亮度自动切换黑/白字并加柔和阴影（见 TimeGreeting）。
 */
val LocalCustomBackgroundCenterLuma = compositionLocalOf<Float?> { null }

/** 当前内容是否已经在一块玻璃表面上（SectionCard / GlassDialog）；已是玻璃面时不再重复垫文字底板 */
val LocalInsideGlassCard = compositionLocalOf { false }

/**
 * 直接放在自定义背景图上的文字底板：仅在自定义背景且不在玻璃卡片内时套一层液态玻璃 + 内边距；
 * 默认背景 / 已在玻璃卡片内时原样返回，不改动原布局。
 */
@Composable
fun Modifier.glassPlateIfCustomBackground(
    shape: Shape,
    horizontalPadding: Dp,
    verticalPadding: Dp,
): Modifier {
    val active = LocalCustomBackgroundLuma.current != null && !LocalInsideGlassCard.current
    return if (active) {
        this.liquidGlass(shape).padding(horizontal = horizontalPadding, vertical = verticalPadding)
    } else {
        this
    }
}

/** 直接放在自定义背景图上的输入框底板：仅在自定义背景且不在玻璃卡片内时在背后画一层液态玻璃（不加内边距） */
@Composable
fun Modifier.glassBackdropIfCustomBackground(shape: Shape): Modifier {
    val active = LocalCustomBackgroundLuma.current != null && !LocalInsideGlassCard.current
    return if (active) this.liquidGlass(shape) else this
}

/**
 * 液态玻璃表面：半透明渐变填充 + 渐变高光描边。
 * 用于「浮在背景上」的一级表面：卡片、顶栏、底部导航栏。
 */
@Composable
fun Modifier.liquidGlass(
    shape: Shape,
    alphaScale: Float = 1f,
): Modifier {
    val tokens = LocalGlassTokens.current
    val requested = LocalGlassAlpha.current
    val floor = LocalCustomBackgroundLuma.current?.let {
        BackgroundTone.glassFloorAlpha(it, tokens.isDark)
    } ?: 0f
    // 自定义背景与主题明暗冲突时自动抬到可读性下限；否则完全按滑杆
    val alpha = (maxOf(requested, floor).coerceIn(0f, 1f) * alphaScale).coerceIn(0f, 1f)
    // 不在这里套 Modifier.clip(shape)：那会给每块玻璃都创建一个 graphicsLayer（设置页滚动时会有二十多个离屏层）。
    // 直接用缓存好的圆角 Path 填充渐变 + 描边，视觉一致，滚动时合成层数量大幅减少；
    // 需要裁剪点击水波纹/子内容的少数入口（底栏、顶栏、可点击卡片/按钮）由调用方自己加 clip。
    return this
        .drawWithCache {
            val fill = Brush.verticalGradient(
                colors = listOf(
                    tokens.tint.copy(alpha = (alpha * 1.1f).coerceAtMost(1f)),
                    tokens.tint.copy(alpha = alpha),
                    tokens.tint.copy(alpha = (alpha * 0.86f).coerceAtLeast(0f)),
                ),
            )
            val sheen = Brush.linearGradient(
                colors = listOf(tokens.glassSheen, Color.Transparent, Color.Transparent),
            )
            val rim = Brush.linearGradient(listOf(tokens.rimStart, tokens.rimEnd))
            val outline = shape.createOutline(size, layoutDirection, this).toPath()
            val stroke = Stroke(width = Dimens.glassBorderWidth.toPx())
            onDrawBehind {
                drawPath(path = outline, brush = fill)
                drawPath(path = outline, brush = sheen)
                drawPath(path = outline, brush = rim, style = stroke)
            }
        }
}

/**
 * 轻量玻璃：比 [liquidGlass] 更实一点的渐变染色 + 高光描边。
 * 用于叠在玻璃卡片内部的小件（按钮等）。
 */
@Composable
fun Modifier.frostedGlass(
    shape: Shape,
    alphaScale: Float = 1.4f,
): Modifier {
    val tokens = LocalGlassTokens.current
    val requested = LocalGlassAlpha.current
    val floor = LocalCustomBackgroundLuma.current?.let {
        BackgroundTone.glassFloorAlpha(it, tokens.isDark)
    } ?: 0f
    val alpha = maxOf((requested * alphaScale).coerceIn(0f, 1f), floor).coerceIn(0f, 1f)
    return this
        .clip(shape)
        .drawWithCache {
            val fill = Brush.verticalGradient(
                colors = listOf(
                    tokens.tint.copy(alpha = (alpha * 1.08f).coerceAtMost(1f)),
                    tokens.tint.copy(alpha = (alpha * 0.9f).coerceAtLeast(0f)),
                ),
            )
            val rim = Brush.linearGradient(listOf(tokens.rimStart, tokens.rimEnd))
            val outline = shape.createOutline(size, layoutDirection, this).toPath()
            val stroke = Stroke(width = Dimens.glassBorderWidth.toPx())
            onDrawBehind {
                drawRect(brush = fill)
                drawPath(path = outline, brush = rim, style = stroke)
            }
        }
}

/**
 * 全局背景（只放在 LifeManagerApp 最外层 root 处一份，母界面 / 所有模块子界面 / 二级页面共用）：
 * - 没有自定义背景（[background] == null）：保持原来的纯白 / 纯黑底 + 三团柔和灰阶光斑 + 斜向高光，
 *   只在 drawWithCache 里缓存渐变，页面切换不重绘；
 * - 有自定义背景图：整窗铺满、ContentScale.Crop 居中裁剪（旋转 / 改窗口尺寸只重新居中裁剪，不拉伸不变形）；
 *   图片之上叠一层跟随当前主题的遮罩 [GlassTokens.backgroundScrim]，但 alpha 由 [BackgroundTone.scrimAlpha]
 *   按壁纸平均亮度 [toneLuma] 自适应计算（约 0.025~0.15，不再固定 0.65）：壁纸与主题明暗相反时几乎不盖，
 *   保留壁纸原色和通透感；壁纸与主题同向时只加一点同色调空气感。可读性交给玻璃底板与可读性下限。
 *   切换黑白主题只换遮罩色与玻璃底色，背景图不变。
 */
@Composable
fun AppBackground(
    modifier: Modifier = Modifier,
    background: ImageBitmap? = null,
    toneLuma: Float? = null,
) {
    if (background != null) {
        val tokens = LocalGlassTokens.current
        val scrim = tokens.backgroundScrim.copy(
            alpha = BackgroundTone.scrimAlpha(
                toneLuma ?: BackgroundTone.DEFAULT_MEAN_LUMA,
                darkTheme = tokens.isDark,
            ),
        )
        Box(modifier = modifier.fillMaxSize()) {
            Image(
                bitmap = background,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrim),
            )
        }
        return
    }
    val tokens = LocalGlassTokens.current
    val baseColor = MaterialTheme.colorScheme.background
    Spacer(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val w = size.width
                val h = size.height

                val radiusA = w * 0.9f
                val centerA = Offset(w * 0.05f, h * 0.08f)
                val brushA = Brush.radialGradient(
                    colors = listOf(tokens.ambientA, Color.Transparent),
                    center = centerA,
                    radius = radiusA,
                )

                val radiusB = w * 0.8f
                val centerB = Offset(w * 0.95f, h * 0.55f)
                val brushB = Brush.radialGradient(
                    colors = listOf(tokens.ambientB, Color.Transparent),
                    center = centerB,
                    radius = radiusB,
                )

                val radiusC = w * 0.9f
                val centerC = Offset(w * 0.25f, h * 0.98f)
                val brushC = Brush.radialGradient(
                    colors = listOf(tokens.ambientC, Color.Transparent),
                    center = centerC,
                    radius = radiusC,
                )

                val sheenBrush = Brush.linearGradient(
                    colors = listOf(Color.Transparent, tokens.sheen, Color.Transparent),
                    start = Offset(0f, h * 0.1f),
                    end = Offset(w, h * 0.9f),
                )

                onDrawBehind {
                    drawRect(color = baseColor)
                    drawCircle(brush = brushA, radius = radiusA, center = centerA)
                    drawCircle(brush = brushB, radius = radiusB, center = centerB)
                    drawCircle(brush = brushC, radius = radiusC, center = centerC)
                    drawRect(brush = sheenBrush)
                }
            },
    )
}
/** Outline -> Path：缓存一次，用来一次性画完玻璃的填充与描边 */
private fun Outline.toPath(): Path = when (this) {
    is Outline.Rounded -> Path().apply { addRoundRect(roundRect) }
    is Outline.Rectangle -> Path().apply { addRect(rect) }
    is Outline.Generic -> path
}