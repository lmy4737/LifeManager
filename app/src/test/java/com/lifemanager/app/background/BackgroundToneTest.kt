package com.lifemanager.app.background

import com.lifemanager.app.data.background.BackgroundTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 自定义背景明暗适配纯逻辑：平均亮度、自适应遮罩 alpha、玻璃可读性下限 */
class BackgroundToneTest {

    @Test
    fun lumaOf_usesPerceivedChannelWeights() {
        assertEquals(0f, BackgroundTone.lumaOf(0xFF000000.toInt()), 1e-4f)
        assertEquals(1f, BackgroundTone.lumaOf(0xFFFFFFFF.toInt()), 1e-4f)
        assertEquals(0.2126f, BackgroundTone.lumaOf(0xFFFF0000.toInt()), 1e-4f)
        assertEquals(0.7152f, BackgroundTone.lumaOf(0xFF00FF00.toInt()), 1e-4f)
        assertEquals(0.0722f, BackgroundTone.lumaOf(0xFF0000FF.toInt()), 1e-4f)
    }

    @Test
    fun meanLuma_averagesPixels_andDefaultsForEmpty() {
        assertEquals(
            0.5f,
            BackgroundTone.meanLuma(intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt())),
            1e-4f,
        )
        assertEquals(BackgroundTone.DEFAULT_MEAN_LUMA, BackgroundTone.meanLuma(intArrayOf()), 1e-4f)
    }

    @Test
    fun scrimAlpha_staysNearlyClearWhenWallpaperOpposesTheme() {
        // 深色壁纸 + 白主题（之前会蒙 65% 白雾）：现在几乎不盖
        val darkWallpaperLightTheme = BackgroundTone.scrimAlpha(0.05f, darkTheme = false)
        // 浅色壁纸 + 黑主题（之前会蒙 65% 黑雾）：现在几乎不盖
        val brightWallpaperDarkTheme = BackgroundTone.scrimAlpha(0.95f, darkTheme = true)
        assertEquals(BackgroundTone.MIN_SCRIM_ALPHA, darkWallpaperLightTheme, 0.001f)
        assertEquals(BackgroundTone.MIN_SCRIM_ALPHA, brightWallpaperDarkTheme, 0.001f)
        assertTrue(darkWallpaperLightTheme <= 0.03f)
        assertTrue(brightWallpaperDarkTheme <= 0.03f)
    }

    @Test
    fun scrimAlpha_addsGentleVeilOnlyWhenWallpaperMatchesTheme() {
        assertEquals(BackgroundTone.MAX_SCRIM_ALPHA, BackgroundTone.scrimAlpha(0.95f, darkTheme = false), 1e-4f)
        assertEquals(BackgroundTone.MAX_SCRIM_ALPHA, BackgroundTone.scrimAlpha(0.05f, darkTheme = true), 1e-4f)
        val mid = BackgroundTone.scrimAlpha(0.55f, darkTheme = false)
        assertTrue(mid in BackgroundTone.MIN_SCRIM_ALPHA..BackgroundTone.MAX_SCRIM_ALPHA)
        assertTrue(mid >= BackgroundTone.scrimAlpha(0.35f, darkTheme = false))
    }

    @Test
    fun scrimAlpha_isBoundedAndNeverAHeavyVeil() {
        for (mean in listOf(0f, 0.1f, 0.25f, 0.5f, 0.75f, 0.9f, 1f)) {
            for (dark in listOf(false, true)) {
                val alpha = BackgroundTone.scrimAlpha(mean, dark)
                assertTrue(alpha >= BackgroundTone.MIN_SCRIM_ALPHA && alpha <= BackgroundTone.MAX_SCRIM_ALPHA)
                assertTrue("旧版 0.65 固定遮罩的雾感应消失", alpha < 0.2f)
            }
        }
    }

    @Test
    fun glassFloor_isZeroWhenWallpaperMatchesTheme() {
        assertEquals(0f, BackgroundTone.glassFloorAlpha(0.95f, darkTheme = false), 1e-4f)
        assertEquals(0f, BackgroundTone.glassFloorAlpha(0.05f, darkTheme = true), 1e-4f)
    }

    @Test
    fun glassFloor_liftsGlassWhenWallpaperOpposesTheme() {
        val lightOnDark = BackgroundTone.glassFloorAlpha(0.05f, darkTheme = false)
        val darkOnLight = BackgroundTone.glassFloorAlpha(0.95f, darkTheme = true)
        assertTrue(lightOnDark > 0.8f)
        assertTrue(darkOnLight > 0.8f)
        val lightOnMid = BackgroundTone.glassFloorAlpha(0.2f, darkTheme = false)
        assertTrue(lightOnMid in 0.4f..0.75f)
        assertTrue(BackgroundTone.glassFloorAlpha(0.05f, false) >= BackgroundTone.glassFloorAlpha(0.2f, false))
        assertTrue(BackgroundTone.glassFloorAlpha(0.95f, true) >= BackgroundTone.glassFloorAlpha(0.7f, true))
    }

    @Test
    fun glassFloor_neverExceedsThemeCap() {
        for (mean in listOf(0f, 0.1f, 0.3f, 0.5f, 0.7f, 0.9f, 1f)) {
            val light = BackgroundTone.glassFloorAlpha(mean, darkTheme = false)
            val dark = BackgroundTone.glassFloorAlpha(mean, darkTheme = true)
            assertTrue(light >= 0f && light <= BackgroundTone.MAX_GLASS_FLOOR_LIGHT)
            assertTrue(dark >= 0f && dark <= BackgroundTone.MAX_GLASS_FLOOR_DARK)
        }
    }

    @Test
    fun prefersLightText_switchesAtContrastCrossover() {
        // 深色底用白字、浅色底用黑字；阈值本身归深色字（对比度略高的一侧）
        assertTrue(BackgroundTone.prefersLightText(0.05f))
        assertTrue(BackgroundTone.prefersLightText(BackgroundTone.TEXT_LIGHT_THRESHOLD - 0.001f))
        assertTrue(!BackgroundTone.prefersLightText(BackgroundTone.TEXT_LIGHT_THRESHOLD))
        assertTrue(!BackgroundTone.prefersLightText(0.95f))
        // 越界输入按 0..1 处理
        assertTrue(BackgroundTone.prefersLightText(-1f))
        assertTrue(!BackgroundTone.prefersLightText(2f))
    }
}