package com.lifemanager.app.background

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.lifemanager.app.data.background.BackgroundNormalizer
import com.lifemanager.app.data.background.BackgroundSpec
import com.lifemanager.app.data.background.WindowSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** 背景归一化真实管线（Robolectric 原生图形）：采样解码 → 居中裁剪 → 缩到屏幕分辨率 → JPEG(90) */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BackgroundNormalizerTest {

    private fun makeJpeg(width: Int, height: Int, color: Int = Color.rgb(40, 110, 180)): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        val out = ByteArrayOutputStream()
        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out))
        bitmap.recycle()
        return out.toByteArray()
    }

    private fun decodeBounds(bytes: ByteArray): Pair<Int, Int> {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        return opts.outWidth to opts.outHeight
    }

    @Test
    fun normalize_cropsScalesAndSavesJpegAtScreenResolution() {
        val window = WindowSize(540, 1200) // 9:20
        // 源图 1200×2400（长宽比 1:2 与屏幕偏差约 10%）：居中裁剪为 1080×2400 → 缩到 540×1200
        val source = makeJpeg(1200, 2400)
        val result = BackgroundNormalizer.normalize({ ByteArrayInputStream(source) }, window)
        assertTrue(result is BackgroundNormalizer.Result.Success)
        result as BackgroundNormalizer.Result.Success
        assertEquals(540, result.width)
        assertEquals(1200, result.height)
        assertTrue(BackgroundSpec.isCompleteJpeg(result.jpegBytes))
        assertEquals(540 to 1200, decodeBounds(result.jpegBytes))
        assertTrue(result.jpegBytes.size < source.size)
    }

    @Test
    fun normalize_samplesLargeImageInsteadOfDecodingFullSize() {
        val window = WindowSize(540, 1200)
        // 1600×3200：方案里采样倍率 2，解码 800×1600 → 裁 720×1600 → 缩到 540×1200
        val plan = BackgroundSpec.planNormalization(1600, 3200, window)
        assertEquals(2, plan.inSampleSize)
        val source = makeJpeg(1600, 3200)
        val result = BackgroundNormalizer.normalize({ ByteArrayInputStream(source) }, window)
        assertTrue(result is BackgroundNormalizer.Result.Success)
        result as BackgroundNormalizer.Result.Success
        assertEquals(540, result.width)
        assertEquals(1200, result.height)
        assertEquals(540 to 1200, decodeBounds(result.jpegBytes))
    }

    @Test
    fun normalize_rejectsAspectMismatch_withSuitableRatioHint() {
        val window = WindowSize(540, 1200) // 9:20
        val square = makeJpeg(800, 800)
        val result = BackgroundNormalizer.normalize({ ByteArrayInputStream(square) }, window)
        assertTrue(result is BackgroundNormalizer.Result.Rejected)
        val message = (result as BackgroundNormalizer.Result.Rejected).message
        assertTrue(message.contains("比例"))
        assertTrue(message.contains("9:20"))
        assertTrue(message.contains("540×1200"))
    }

    @Test
    fun normalize_rejectsTooLowResolution() {
        val window = WindowSize(1080, 2400)
        // 500×1111 比例正确但短边 500 < 540
        val tiny = makeJpeg(500, 1111)
        val result = BackgroundNormalizer.normalize({ ByteArrayInputStream(tiny) }, window)
        assertTrue(result is BackgroundNormalizer.Result.Rejected)
        val message = (result as BackgroundNormalizer.Result.Rejected).message
        assertTrue(message.contains("分辨率太低"))
        assertTrue(message.contains("540"))
    }

    @Test
    fun normalize_rejectsUnreadableOrMissingInput() {
        val window = WindowSize(540, 1200)
        val missing = BackgroundNormalizer.normalize({ null }, window)
        assertTrue(missing is BackgroundNormalizer.Result.Rejected)
        assertTrue((missing as BackgroundNormalizer.Result.Rejected).message.contains("无法读取"))

        val garbage = "definitely not an image".toByteArray()
        val invalid = BackgroundNormalizer.normalize({ ByteArrayInputStream(garbage) }, window)
        assertTrue(invalid is BackgroundNormalizer.Result.Rejected)
        assertTrue((invalid as BackgroundNormalizer.Result.Rejected).message.contains("无法读取"))
    }
}