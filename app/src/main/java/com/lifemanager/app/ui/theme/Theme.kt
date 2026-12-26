package com.lifemanager.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// ===== 纯黑白主题（唯一来源：改颜色只改这里） =====
// 白色主题：纯白底 + 纯黑字；黑色主题：纯黑底 + 白字。无任何彩色。
private val LightColors = lightColorScheme(
    primary = Color(0xFF000000),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF2F2F2),
    onPrimaryContainer = Color(0xFF000000),
    secondary = Color(0xFF000000),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE6E6E6),
    onSecondaryContainer = Color(0xFF000000),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF000000),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF000000),
    surfaceVariant = Color(0xFFF2F2F2),
    onSurfaceVariant = Color(0xFF4D4D4D),
    outline = Color(0xFF8A8A8A),
    outlineVariant = Color(0xFFE0E0E0),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFF2F2F2),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFFFFF),
    onPrimary = Color(0xFF000000),
    primaryContainer = Color(0xFF1E1E1E),
    onPrimaryContainer = Color(0xFFEDEDED),
    secondary = Color(0xFFFFFFFF),
    onSecondary = Color(0xFF000000),
    secondaryContainer = Color(0xFF2A2A2A),
    onSecondaryContainer = Color(0xFFEDEDED),
    background = Color(0xFF000000),
    onBackground = Color(0xFFEDEDED),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFEDEDED),
    surfaceVariant = Color(0xFF1E1E1E),
    onSurfaceVariant = Color(0xFFA6A6A6),
    outline = Color(0xFF7A7A7A),
    outlineVariant = Color(0xFF2E2E2E),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF000000),
    surfaceContainer = Color(0xFF000000),
    surfaceContainerHigh = Color(0xFF000000),
    surfaceContainerHighest = Color(0xFF1E1E1E),
)

// ===== 圆角液态玻璃令牌（唯一来源：改玻璃质感只改这里） =====
@Immutable
data class GlassTokens(
    /** 玻璃底色（实际透明度 = 本色的 alpha × 设置里的不透明度） */
    val tint: Color,
    /** 玻璃边缘高光 / 暗边（模拟玻璃厚度） */
    val rimStart: Color,
    val rimEnd: Color,
    /** 背景里的柔和光斑，让玻璃有东西可以折射、模糊 */
    val ambientA: Color,
    val ambientB: Color,
    val ambientC: Color,
    /** 斜向高光 */
    val sheen: Color,
    /** 玻璃表面左上角的液态高光 */
    val glassSheen: Color,
    /** 自定义背景图之上的主题遮罩色（白主题纯白、黑主题纯黑）；实际 alpha 由 BackgroundTone.scrimAlpha 按壁纸亮度自适应计算，只在 0.025~0.15 之间，避免把壁纸盖出雾感 */
    val backgroundScrim: Color,
    /** 当前是否为黑色主题（供背景遮罩 / 玻璃可读性下限判断明暗，避免再从颜色反推） */
    val isDark: Boolean,
    /** 自定义壁纸上的无框文字：深色壁纸用浅色字、浅色壁纸用深色字（按落点附近壁纸亮度自动切换） */
    val imageTextOnDark: Color,
    val imageTextOnLight: Color,
    /** 无框文字背后的柔和阴影：浅色字配深色影、深色字配浅色晕，只在壁纸亮暗混杂处显形 */
    val imageTextShadowForLight: Color,
    val imageTextShadowForDark: Color,
)

private val LightGlassTokens = GlassTokens(
    tint = Color(0xFFFFFFFF),
    rimStart = Color(0xFFFFFFFF),
    rimEnd = Color(0xFFBFBFBF),
    ambientA = Color(0xFFD5D5D5),
    ambientB = Color(0xFFE8E8E8),
    ambientC = Color(0xFFCBCBCB),
    sheen = Color(0x14FFFFFF),
    glassSheen = Color(0x40FFFFFF),
    backgroundScrim = Color(0xFFFFFFFF),
    isDark = false,
    imageTextOnDark = Color(0xFFFFFFFF),
    imageTextOnLight = Color(0xFF000000),
    imageTextShadowForLight = Color(0xFF000000),
    imageTextShadowForDark = Color(0xFFFFFFFF),
)

private val DarkGlassTokens = GlassTokens(
    tint = Color(0xFF1B1B1B),
    rimStart = Color(0x80FFFFFF),
    rimEnd = Color(0x1AFFFFFF),
    ambientA = Color(0xFF343434),
    ambientB = Color(0xFF1F1F1F),
    ambientC = Color(0xFF2B2B2B),
    sheen = Color(0x14FFFFFF),
    glassSheen = Color(0x26FFFFFF),
    backgroundScrim = Color(0xFF000000),
    isDark = true,
    imageTextOnDark = Color(0xFFFFFFFF),
    imageTextOnLight = Color(0xFF000000),
    imageTextShadowForLight = Color(0xFF000000),
    imageTextShadowForDark = Color(0xFFFFFFFF),
)

val LocalGlassTokens = staticCompositionLocalOf { LightGlassTokens }

// ===== 形状（圆角唯一来源：整体偏大圆角，贴合液态玻璃） =====
private val AppShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
)

@Composable
fun LifeManagerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
        shapes = AppShapes,
    ) {
        CompositionLocalProvider(
            LocalGlassTokens provides if (darkTheme) DarkGlassTokens else LightGlassTokens,
            content = content,
        )
    }
}