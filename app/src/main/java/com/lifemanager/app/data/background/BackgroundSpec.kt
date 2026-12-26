package com.lifemanager.app.data.background

import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 自定义背景的纯逻辑（不依赖 Android 框架，方便单元测试）：
 * - 窗口尺寸 [WindowSize]（由 WindowManager.currentWindowMetrics 等方式取得，见 BackgroundRepository.currentWindowSize）
 * - 选图校验：长宽比偏差 ≤ ±35%、短边 ≥ 屏幕短边 50%，否则拒绝并给出可读提示
 * - 归一化方案：居中裁剪到屏幕比例 → 缩到屏幕分辨率 → 最长边 ≤ 4096、总像素 ≤ 8MP
 * - 采样解码倍率：只按 2 的幂次采样，解码后的图不会超过目标尺寸的约 4 倍像素，避免超大原图整张进内存
 */
data class WindowSize(val widthPx: Int, val heightPx: Int) {
    val shortSidePx: Int get() = min(widthPx, heightPx)
    val longSidePx: Int get() = max(widthPx, heightPx)
    val isValid: Boolean get() = widthPx > 0 && heightPx > 0
}

/** 居中裁剪矩形（像素坐标） */
data class CropRect(val left: Int, val top: Int, val width: Int, val height: Int)

/** 归一化方案：从原图哪块裁剪、输出多大、解码时采样多少 */
data class NormalizePlan(
    val crop: CropRect,
    val outWidth: Int,
    val outHeight: Int,
    val inSampleSize: Int,
)

enum class BackgroundRejectReason {
    /** 读不出图片尺寸（不是图片或文件损坏） */
    INVALID_IMAGE,

    /** 长宽比与当前屏幕偏差超过 ±35% */
    ASPECT_MISMATCH,

    /** 短边低于当前屏幕短边的 50% */
    TOO_LOW_RESOLUTION,
}

sealed interface BackgroundValidation {
    data class Accepted(val plan: NormalizePlan) : BackgroundValidation
    data class Rejected(val reason: BackgroundRejectReason) : BackgroundValidation
}

object BackgroundSpec {
    /** 长宽比允许的最大相对偏差（±35%） */
    const val MAX_ASPECT_DEVIATION = 0.35

    /** 图片短边至少为屏幕短边的 50% */
    const val MIN_SHORT_SIDE_RATIO = 0.5

    /** 归一化后最长边上限（像素） */
    const val MAX_LONG_SIDE_PX = 4096

    /** 归一化后总像素上限（8MP） */
    const val MAX_TOTAL_PIXELS = 8_000_000L

    /** 归一化 JPEG 质量 */
    const val JPEG_QUALITY = 90

    /** 备份里背景图字节数上限（归一化后 8MP JPEG 通常远小于此值，防止异常大包拖垮内存） */
    const val MAX_BACKGROUND_BYTES = 12 * 1024 * 1024

    /** 图片长宽比相对当前屏幕长宽比的偏差（按长边/短边比较，横竖屏自动等价） */
    fun aspectDeviation(imageWidth: Int, imageHeight: Int, window: WindowSize): Double {
        if (!window.isValid || imageWidth <= 0 || imageHeight <= 0) return Double.POSITIVE_INFINITY
        val screenRatio = window.longSidePx.toDouble() / window.shortSidePx
        val imageRatio = max(imageWidth, imageHeight).toDouble() / min(imageWidth, imageHeight)
        return abs(imageRatio - screenRatio) / screenRatio
    }

    /** 当前设备允许的最小短边像素（屏幕短边的 50%） */
    fun minShortSidePx(window: WindowSize): Int {
        if (!window.isValid) return 0
        return (window.shortSidePx * MIN_SHORT_SIDE_RATIO).roundToInt()
    }

    /** 纯逻辑校验入口：通过返回 Accepted(归一化方案)，否则返回拒绝原因 */
    fun validate(imageWidth: Int, imageHeight: Int, window: WindowSize): BackgroundValidation {
        if (!window.isValid || imageWidth <= 0 || imageHeight <= 0) {
            return BackgroundValidation.Rejected(BackgroundRejectReason.INVALID_IMAGE)
        }
        if (aspectDeviation(imageWidth, imageHeight, window) > MAX_ASPECT_DEVIATION + 1e-9) {
            return BackgroundValidation.Rejected(BackgroundRejectReason.ASPECT_MISMATCH)
        }
        val shortSide = min(imageWidth, imageHeight).toDouble()
        if (shortSide < window.shortSidePx * MIN_SHORT_SIDE_RATIO - 1e-9) {
            return BackgroundValidation.Rejected(BackgroundRejectReason.TOO_LOW_RESOLUTION)
        }
        return BackgroundValidation.Accepted(planNormalization(imageWidth, imageHeight, window))
    }

    /** 把原图居中裁剪成屏幕比例（按当前窗口方向），不拉伸不变形 */
    fun centerCropRect(imageWidth: Int, imageHeight: Int, targetWidth: Int, targetHeight: Int): CropRect {
        require(imageWidth > 0 && imageHeight > 0 && targetWidth > 0 && targetHeight > 0)
        val targetAspect = targetWidth.toDouble() / targetHeight
        val imageAspect = imageWidth.toDouble() / imageHeight
        val cropWidth: Int
        val cropHeight: Int
        if (imageAspect > targetAspect) {
            cropHeight = imageHeight
            cropWidth = (imageHeight * targetAspect).roundToInt().coerceIn(1, imageWidth)
        } else {
            cropWidth = imageWidth
            cropHeight = (imageWidth / targetAspect).roundToInt().coerceIn(1, imageHeight)
        }
        return CropRect(
            left = (imageWidth - cropWidth) / 2,
            top = (imageHeight - cropHeight) / 2,
            width = cropWidth,
            height = cropHeight,
        )
    }

    /**
     * 计算归一化方案：
     * 1. 居中裁剪到当前窗口长宽比；
     * 2. 缩小到不超过窗口分辨率（小图不放大）；
     * 3. 套用上限：最长边 ≤ 4096、总像素 ≤ 8MP；
     * 4. 采样解码倍率取不超过「裁剪区/输出」比例的最大 2 的幂次。
     */
    fun planNormalization(imageWidth: Int, imageHeight: Int, window: WindowSize): NormalizePlan {
        require(imageWidth > 0 && imageHeight > 0 && window.isValid)
        val crop = centerCropRect(imageWidth, imageHeight, window.widthPx, window.heightPx)

        var scale = min(
            1.0,
            min(
                window.widthPx.toDouble() / crop.width,
                window.heightPx.toDouble() / crop.height,
            ),
        )
        val longSideAtScale = max(crop.width * scale, crop.height * scale)
        if (longSideAtScale > MAX_LONG_SIDE_PX) {
            scale *= MAX_LONG_SIDE_PX / longSideAtScale
        }
        val pixelsAtScale = (crop.width * scale) * (crop.height * scale)
        if (pixelsAtScale > MAX_TOTAL_PIXELS) {
            scale *= sqrt(MAX_TOTAL_PIXELS / pixelsAtScale)
        }

        var outWidth = max(1, (crop.width * scale).roundToInt())
        var outHeight = max(1, (crop.height * scale).roundToInt())
        // 四舍五入后可能刚好越过上限，此时改用向下取整保证严格不超
        if (max(outWidth, outHeight) > MAX_LONG_SIDE_PX || outWidth.toLong() * outHeight > MAX_TOTAL_PIXELS) {
            outWidth = max(1, floor(crop.width * scale).toInt())
            outHeight = max(1, floor(crop.height * scale).toInt())
        }

        val sampleBound = min(
            crop.width.toDouble() / outWidth,
            crop.height.toDouble() / outHeight,
        )
        var inSampleSize = 1
        while (inSampleSize * 2 <= sampleBound) {
            inSampleSize *= 2
        }
        return NormalizePlan(
            crop = crop,
            outWidth = outWidth,
            outHeight = outHeight,
            inSampleSize = inSampleSize,
        )
    }

    /** 比例文字：能约成小整数就用「9:20」，否则保留两位小数（如「1:2.22」） */
    fun aspectRatioLabel(width: Int, height: Int): String {
        if (width <= 0 || height <= 0) return "?"
        val divisor = gcd(width, height)
        val reducedW = width / divisor
        val reducedH = height / divisor
        if (reducedW <= 40 && reducedH <= 40) return "$reducedW:$reducedH"
        val longRatio = max(width, height).toDouble() / min(width, height)
        val text = String.format(Locale.ROOT, "%.2f", longRatio)
        return if (width >= height) "$text:1" else "1:$text"
    }

    /** 当前设备（窗口）适合的比例文字 */
    fun screenAspectLabel(window: WindowSize): String = aspectRatioLabel(window.widthPx, window.heightPx)

    /** 把拒绝原因转成用户能看懂的中文提示 */
    fun rejectionMessage(
        reason: BackgroundRejectReason,
        window: WindowSize,
        imageWidth: Int = 0,
        imageHeight: Int = 0,
    ): String = when (reason) {
        BackgroundRejectReason.INVALID_IMAGE ->
            "无法读取这张图片，请换一张图片试试。"
        BackgroundRejectReason.ASPECT_MISMATCH -> {
            val percent = (aspectDeviation(imageWidth, imageHeight, window) * 100).roundToInt()
            "图片比例与当前设备屏幕偏差 $percent%（超过 35%）。" +
                "当前设备适合的比例约为 ${screenAspectLabel(window)}（${window.widthPx}×${window.heightPx}），" +
                "请换一张接近这个比例的图片。"
        }
        BackgroundRejectReason.TOO_LOW_RESOLUTION -> {
            val imageShort = min(imageWidth, imageHeight)
            "图片分辨率太低：短边 ${imageShort}px，低于当前屏幕短边的 50%（至少需要 ${minShortSidePx(window)}px），请换一张更清晰的图片。"
        }
    }

    /** 归一化背景图是否在尺寸上限内（备份校验用，纯逻辑） */
    fun isWithinNormalizedCaps(width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        if (max(width, height) > MAX_LONG_SIDE_PX) return false
        return width.toLong() * height <= MAX_TOTAL_PIXELS
    }

    /** 完整 JPEG 字节的纯逻辑检查：非空、不超过字节上限、SOI(FF D8 FF) 开头、EOI(FF D9) 结尾；用于识别损坏/非图片数据 */
    fun isCompleteJpeg(bytes: ByteArray): Boolean {
        if (bytes.size < 4 || bytes.size > MAX_BACKGROUND_BYTES) return false
        val soi = bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()
        val eoi = bytes[bytes.size - 2] == 0xFF.toByte() && bytes[bytes.size - 1] == 0xD9.toByte()
        return soi && eoi
    }

    private fun gcd(a: Int, b: Int): Int {
        var x = abs(a)
        var y = abs(b)
        while (y != 0) {
            val t = x % y
            x = y
            y = t
        }
        return if (x == 0) 1 else x
    }
}