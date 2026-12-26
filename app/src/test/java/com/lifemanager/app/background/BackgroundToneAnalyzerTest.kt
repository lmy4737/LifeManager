package com.lifemanager.app.background

import android.graphics.Bitmap
import android.graphics.Color
import com.lifemanager.app.data.background.BackgroundToneAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 位图亮度采样：32×32 缩略采样后走纯逻辑平均；全黑/全白/半黑半白 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BackgroundToneAnalyzerTest {

    @Test
    fun blackAndWhiteBitmaps_returnLowAndHighMeanLuma() {
        val black = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
        val white = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        try {
            assertTrue(BackgroundToneAnalyzer.meanLumaOf(black) < 0.02f)
            assertTrue(BackgroundToneAnalyzer.meanLumaOf(white) > 0.98f)
        } finally {
            black.recycle()
            white.recycle()
        }
    }

    @Test
    fun halfBlackHalfWhiteBitmap_returnsMidLuma() {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        try {
            for (y in 0 until 64) {
                for (x in 0 until 64) {
                    bitmap.setPixel(x, y, if (x < 32) Color.BLACK else Color.WHITE)
                }
            }
            assertEquals(0.5f, BackgroundToneAnalyzer.meanLumaOf(bitmap), 0.03f)
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun centerBandLuma_followsGreetingAreaInsteadOfWholeImage() {
        // 上 1/3 深色、下 2/3 纯白：整图偏亮到 0.67 左右，但屏幕中央问候语落点是纯白，应接近 1
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        try {
            for (y in 0 until 64) {
                for (x in 0 until 64) {
                    bitmap.setPixel(x, y, if (y < 20) Color.BLACK else Color.WHITE)
                }
            }
            val sample = BackgroundToneAnalyzer.analyze(bitmap)
            assertTrue(sample.centerLuma > 0.95f)
            assertTrue(sample.centerLuma - sample.meanLuma > 0.2f)
            assertEquals(sample.centerLuma, BackgroundToneAnalyzer.centerLumaOf(bitmap), 1e-4f)
        } finally {
            bitmap.recycle()
        }
    }
}