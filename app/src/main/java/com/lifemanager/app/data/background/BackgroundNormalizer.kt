package com.lifemanager.app.data.background

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * 把用户选的原图归一化成背景文件（全部在调用方的后台线程里执行）：
 * 1. 只读图片头拿原图尺寸（inJustDecodeBounds），用 [BackgroundSpec.validate] 做纯逻辑校验；
 * 2. 按方案里的 inSampleSize 采样解码，超大原图不会整张读进内存；
 * 3. 在采样后的图上居中等比裁剪到屏幕比例，再缩到目标分辨率（不拉伸）；
 * 4. 压缩成 JPEG（质量约 90）返回字节。
 *
 * 任何解码失败 / OOM 都转成 [Result.Rejected] 的明确中文提示，不抛异常。
 */
object BackgroundNormalizer {

    sealed interface Result {
        data class Success(val jpegBytes: ByteArray, val width: Int, val height: Int) : Result
        data class Rejected(val message: String) : Result
    }

    /**
     * @param openInput 每次调用都打开一份新的原图输入流（读图片头一次、解码一次，共两次），失败返回 null
     */
    fun normalize(openInput: () -> InputStream?, window: WindowSize): Result {
        if (!window.isValid) {
            return Result.Rejected("无法获取当前屏幕尺寸，请重试。")
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsOpened = runCatching {
            openInput()?.use { input ->
                BitmapFactory.decodeStream(input, null, bounds)
                true
            } ?: false
        }.getOrDefault(false)
        if (!boundsOpened || bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return Result.Rejected(
                BackgroundSpec.rejectionMessage(BackgroundRejectReason.INVALID_IMAGE, window)
            )
        }

        val plan = when (val validation = BackgroundSpec.validate(bounds.outWidth, bounds.outHeight, window)) {
            is BackgroundValidation.Rejected -> return Result.Rejected(
                BackgroundSpec.rejectionMessage(
                    reason = validation.reason,
                    window = window,
                    imageWidth = bounds.outWidth,
                    imageHeight = bounds.outHeight,
                )
            )
            is BackgroundValidation.Accepted -> validation.plan
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = plan.inSampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = try {
            runCatching {
                openInput()?.use { input -> BitmapFactory.decodeStream(input, null, decodeOptions) }
            }.getOrNull()
        } catch (e: OutOfMemoryError) {
            null
        } ?: return Result.Rejected("图片太大或已损坏，处理失败，请换一张图片试试。")

        var cropped: Bitmap? = null
        var scaled: Bitmap? = null
        try {
            // 采样后的图仍按目标长宽比居中裁剪（比例和目标一致，只是像素尺寸不同）
            val sampledCrop = BackgroundSpec.centerCropRect(
                decoded.width,
                decoded.height,
                plan.outWidth,
                plan.outHeight,
            )
            cropped = if (
                sampledCrop.left == 0 && sampledCrop.top == 0 &&
                sampledCrop.width == decoded.width && sampledCrop.height == decoded.height
            ) {
                decoded
            } else {
                Bitmap.createBitmap(
                    decoded,
                    sampledCrop.left,
                    sampledCrop.top,
                    sampledCrop.width,
                    sampledCrop.height,
                )
            }
            scaled = if (cropped.width == plan.outWidth && cropped.height == plan.outHeight) {
                cropped
            } else {
                Bitmap.createScaledBitmap(cropped, plan.outWidth, plan.outHeight, true)
            }
            val output = ByteArrayOutputStream()
            val compressed = scaled.compress(Bitmap.CompressFormat.JPEG, BackgroundSpec.JPEG_QUALITY, output)
            val bytes = output.toByteArray()
            if (!compressed || bytes.isEmpty()) {
                return Result.Rejected("图片压缩失败，请换一张图片试试。")
            }
            return Result.Success(jpegBytes = bytes, width = scaled.width, height = scaled.height)
        } catch (e: OutOfMemoryError) {
            return Result.Rejected("图片太大，内存不足，处理失败，请换一张图片试试。")
        } catch (e: Exception) {
            return Result.Rejected("图片处理失败，请换一张图片试试。")
        } finally {
            if (scaled != null && scaled !== cropped && !scaled.isRecycled) scaled.recycle()
            if (cropped != null && cropped !== decoded && !cropped.isRecycled) cropped.recycle()
            if (!decoded.isRecycled) decoded.recycle()
        }
    }
}