package com.lifemanager.app.background

import com.lifemanager.app.data.background.BackgroundRejectReason
import com.lifemanager.app.data.background.BackgroundSpec
import com.lifemanager.app.data.background.BackgroundValidation
import com.lifemanager.app.data.background.WindowSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 自定义背景纯逻辑：长宽比校验（±35%）、短边校验（≥50%）、居中裁剪/缩放/上限/采样倍率、比例文字、JPEG 字节校验 */
class BackgroundSpecTest {

    private val phone = WindowSize(1080, 2400) // 短边 1080，长宽比 9:20 ≈ 2.222

    @Test
    fun aspectDeviation_isSymmetricForPortraitAndLandscape() {
        assertEquals(0.10, BackgroundSpec.aspectDeviation(2000, 4000, phone), 1e-6)
        assertEquals(0.10, BackgroundSpec.aspectDeviation(4000, 2000, phone), 1e-6)
        // 与屏幕长宽比完全一致（横过来也一样）
        assertEquals(0.0, BackgroundSpec.aspectDeviation(1080, 2400, phone), 1e-6)
        assertEquals(0.0, BackgroundSpec.aspectDeviation(2400, 1080, phone), 1e-6)
    }

    @Test
    fun validate_acceptsWithinAspectBoundary_andRejectsBeyondIt() {
        // 3:1 相对 9:20 正好偏差 35%，属于「不超过 ±35%」，通过
        val boundary = BackgroundSpec.validate(1000, 3000, phone)
        assertTrue(boundary is BackgroundValidation.Accepted)

        // 3.1:1 偏差约 39.5% > 35%，拒绝并提示适合的比例
        val tooWide = BackgroundSpec.validate(1000, 3100, phone)
        assertTrue(tooWide is BackgroundValidation.Rejected)
        assertEquals(BackgroundRejectReason.ASPECT_MISMATCH, (tooWide as BackgroundValidation.Rejected).reason)
        val message = BackgroundSpec.rejectionMessage(tooWide.reason, phone, 1000, 3100)
        assertTrue(message.contains("35%"))
        assertTrue(message.contains("9:20"))
        assertTrue(message.contains("1080×2400"))

        // 方图偏差约 55%，同样按比例拒绝（短边 1000 够大，不是因为分辨率）
        val square = BackgroundSpec.validate(1000, 1000, phone)
        assertTrue(square is BackgroundValidation.Rejected)
        assertEquals(BackgroundRejectReason.ASPECT_MISMATCH, (square as BackgroundValidation.Rejected).reason)
    }

    @Test
    fun validate_rejectsTooLowResolution_shortSideBelowHalfScreen() {
        // 500×1111 比例完全正常，但短边 500 < 540（1080 的 50%）
        val low = BackgroundSpec.validate(500, 1111, phone)
        assertTrue(low is BackgroundValidation.Rejected)
        assertEquals(BackgroundRejectReason.TOO_LOW_RESOLUTION, (low as BackgroundValidation.Rejected).reason)
        val message = BackgroundSpec.rejectionMessage(low.reason, phone, 500, 1111)
        assertTrue(message.contains("分辨率太低"))
        assertTrue(message.contains("540"))
        assertEquals(540, BackgroundSpec.minShortSidePx(phone))

        // 短边正好 540（50%）通过
        val exact = BackgroundSpec.validate(540, 1200, phone)
        assertTrue(exact is BackgroundValidation.Accepted)

        // 无效尺寸/窗口
        assertEquals(
            BackgroundRejectReason.INVALID_IMAGE,
            (BackgroundSpec.validate(0, 100, phone) as BackgroundValidation.Rejected).reason,
        )
        assertTrue(BackgroundSpec.validate(1000, 2000, WindowSize(0, 0)) is BackgroundValidation.Rejected)
    }

    @Test
    fun planNormalization_centerCropsToScreenAspect_thenScalesDown() {
        // 竖屏手机：2000×4000 居中裁剪成 9:20 → 1800×4000（左右各裁 100），再缩到 1080×2400
        val portrait = BackgroundSpec.planNormalization(2000, 4000, phone)
        assertEquals(100, portrait.crop.left)
        assertEquals(0, portrait.crop.top)
        assertEquals(1800, portrait.crop.width)
        assertEquals(4000, portrait.crop.height)
        assertEquals(1080, portrait.outWidth)
        assertEquals(2400, portrait.outHeight)
        assertEquals(1, portrait.inSampleSize)

        // 横屏平板：4000×2000 居中裁剪成 20:9 → 4000×1800（上下各裁 100），再缩到 2400×1080
        val tabletLandscape = WindowSize(2400, 1080)
        val landscape = BackgroundSpec.planNormalization(4000, 2000, tabletLandscape)
        assertEquals(0, landscape.crop.left)
        assertEquals(100, landscape.crop.top)
        assertEquals(4000, landscape.crop.width)
        assertEquals(1800, landscape.crop.height)
        assertEquals(2400, landscape.outWidth)
        assertEquals(1080, landscape.outHeight)
    }

    @Test
    fun planNormalization_doesNotUpscaleSmallImages_andPicksPowerOfTwoSampling() {
        // 540×1200 已比屏幕小：不放大，直接作为输出尺寸，采样倍率 1
        val small = BackgroundSpec.planNormalization(540, 1200, phone)
        assertEquals(540, small.outWidth)
        assertEquals(1200, small.outHeight)
        assertEquals(1, small.inSampleSize)

        // 4000×8000：裁剪 3600×8000 → 缩到 1080×2400；裁剪区/输出 ≈ 3.33 → 采样倍率取 2（2 的幂次，不超）
        val large = BackgroundSpec.planNormalization(4000, 8000, phone)
        assertEquals(3600, large.crop.width)
        assertEquals(8000, large.crop.height)
        assertEquals(1080, large.outWidth)
        assertEquals(2400, large.outHeight)
        assertEquals(2, large.inSampleSize)

        // 8000×16000 超大图：同样输出 1080×2400，采样倍率 4，解码后约 2000×4000 而不是整张 1.28 亿像素
        val huge = BackgroundSpec.planNormalization(8000, 16000, phone)
        assertEquals(1080, huge.outWidth)
        assertEquals(2400, huge.outHeight)
        assertEquals(4, huge.inSampleSize)

        // 小屏平板 540×1200 + 1600×3200：裁剪 1440×3200 → 输出 540×1200，采样 2
        val smallWindow = WindowSize(540, 1200)
        val sampled = BackgroundSpec.planNormalization(1600, 3200, smallWindow)
        assertEquals(540, sampled.outWidth)
        assertEquals(1200, sampled.outHeight)
        assertEquals(2, sampled.inSampleSize)
    }

    @Test
    fun planNormalization_enforcesLongSideAndPixelCaps() {
        // 9:1 的假想超长屏：窗口 9000×1000 → 输出最长边必须 ≤ 4096
        val tallWindow = WindowSize(9000, 1000)
        val longCapped = BackgroundSpec.planNormalization(9000, 1000, tallWindow)
        assertEquals(4096, maxOf(longCapped.outWidth, longCapped.outHeight))
        assertTrue(longCapped.outWidth.toLong() * longCapped.outHeight <= BackgroundSpec.MAX_TOTAL_PIXELS)

        // 5000×3000 的 15MP 窗口：缩到屏幕分辨率后会超过 8MP，必须再压到 ≤ 8MP 且最长边 ≤ 4096
        val bigWindow = WindowSize(5000, 3000)
        val pixelCapped = BackgroundSpec.planNormalization(5000, 3000, bigWindow)
        assertTrue(maxOf(pixelCapped.outWidth, pixelCapped.outHeight) <= 4096)
        assertTrue(pixelCapped.outWidth.toLong() * pixelCapped.outHeight <= 8_000_000L)
        // 仍然保持屏幕长宽比（不拉伸）
        val ratio = pixelCapped.outWidth.toDouble() / pixelCapped.outHeight
        assertEquals(5000.0 / 3000.0, ratio, 0.003)
    }

    @Test
    fun aspectRatioLabel_formatsCommonAndIrrationalRatios() {
        assertEquals("9:20", BackgroundSpec.aspectRatioLabel(1080, 2400))
        assertEquals("20:9", BackgroundSpec.aspectRatioLabel(2400, 1080))
        assertEquals("5:8", BackgroundSpec.aspectRatioLabel(1600, 2560))
        assertEquals("16:9", BackgroundSpec.aspectRatioLabel(1920, 1080))
        assertEquals("1:2.22", BackgroundSpec.aspectRatioLabel(1081, 2401))
        assertEquals("2.22:1", BackgroundSpec.aspectRatioLabel(2401, 1081))
        assertEquals("9:20", BackgroundSpec.screenAspectLabel(phone))
        assertEquals("20:9", BackgroundSpec.screenAspectLabel(WindowSize(2400, 1080)))
    }

    @Test
    fun normalizedCapsAndJpegBytesChecks() {
        assertTrue(BackgroundSpec.isWithinNormalizedCaps(4096, 1953)) // 7,999,488 ≤ 8MP
        assertFalse(BackgroundSpec.isWithinNormalizedCaps(4096, 1954)) // 8,003,584 > 8MP
        assertFalse(BackgroundSpec.isWithinNormalizedCaps(4097, 100))
        assertFalse(BackgroundSpec.isWithinNormalizedCaps(0, 100))
        assertTrue(BackgroundSpec.isWithinNormalizedCaps(4000, 2000)) // 正好 8,000,000

        val validJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0xFF.toByte(), 0xD9.toByte())
        assertTrue(BackgroundSpec.isCompleteJpeg(validJpeg))
        assertFalse(BackgroundSpec.isCompleteJpeg(ByteArray(0)))
        assertFalse(BackgroundSpec.isCompleteJpeg(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())))
        assertFalse(BackgroundSpec.isCompleteJpeg("hello world".toByteArray())) // 不是 JPEG
        // 缺少结尾 EOI 的截断文件
        assertFalse(
            BackgroundSpec.isCompleteJpeg(
                byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x01)
            )
        )
        // 超过字节上限
        val oversized = ByteArray(BackgroundSpec.MAX_BACKGROUND_BYTES + 1)
        oversized[0] = 0xFF.toByte()
        oversized[1] = 0xD8.toByte()
        oversized[2] = 0xFF.toByte()
        oversized[oversized.size - 2] = 0xFF.toByte()
        oversized[oversized.size - 1] = 0xD9.toByte()
        assertFalse(BackgroundSpec.isCompleteJpeg(oversized))
    }
}