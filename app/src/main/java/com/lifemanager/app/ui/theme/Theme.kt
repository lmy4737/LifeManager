package com.lifemanager.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// ===== 色板（唯一来源：改颜色只改这里） =====
private val LightColors = lightColorScheme(
    primary = Color(0xFF2E7D6B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB2DFD2),
    onPrimaryContainer = Color(0xFF00201A),
    secondary = Color(0xFF4C6358),
    background = Color(0xFFF7FAF8),
    surface = Color(0xFFF7FAF8),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7FD4BE),
    onPrimary = Color(0xFF00382E),
    primaryContainer = Color(0xFF14513F),
    onPrimaryContainer = Color(0xFFB2DFD2),
    secondary = Color(0xFFB2CCBE),
)

// ===== 形状（圆角唯一来源） =====
private val AppShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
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
        content = content,
    )
}