package com.lifemanager.app.data.background

import android.graphics.Bitmap

/** 背景图亮度取样结果：[meanLuma] 整图平均亮度（管遮罩与玻璃下限），[centerLuma] 屏幕中心带亮度（管母界面问候语字色） */
data class BackgroundToneSample(
    val meanLuma: Float,
    val centerLuma: Float,
)

/**
 * 从已解码的背景位图估算亮度：缩到 32×32 小样本再取像素（几十 KB，几乎不耗时），
 * 纯计算委托给 [BackgroundTone]，只在背景文件变化时调用一次（由根布局的 produceState 缓存）。
 * - meanLuma：全部 32×32 像素的平均亮度；
 * - centerLuma：中央横带（宽 75%、高约 19%，对应母界面居中的问候语落点）的平均亮度，
 *   用于给无框问候语挑选对比度更高的黑/白字色。
 */
object BackgroundToneAnalyzer {
    private const val SAMPLE_SIZE = 32

    // 32×32 采样网格上的中央横带：列 4..27（24 列，75%），行 13..18（6 行，约 19%）
    private const val CENTER_LEFT = 4
    private const val CENTER_RIGHT = 28
    private const val CENTER_TOP = 13
    private const val CENTER_BOTTOM = 19

    fun analyze(bitmap: Bitmap): BackgroundToneSample {
        return runCatching {
            val sample = Bitmap.createScaledBitmap(bitmap, SAMPLE_SIZE, SAMPLE_SIZE, true)
            try {
                val pixels = IntArray(SAMPLE_SIZE * SAMPLE_SIZE)
                sample.getPixels(pixels, 0, SAMPLE_SIZE, 0, 0, SAMPLE_SIZE, SAMPLE_SIZE)
                val centerPixels = IntArray(
                    (CENTER_RIGHT - CENTER_LEFT) * (CENTER_BOTTOM - CENTER_TOP)
                )
                var index = 0
                for (y in CENTER_TOP until CENTER_BOTTOM) {
                    for (x in CENTER_LEFT until CENTER_RIGHT) {
                        centerPixels[index++] = pixels[y * SAMPLE_SIZE + x]
                    }
                }
                BackgroundToneSample(
                    meanLuma = BackgroundTone.meanLuma(pixels),
                    centerLuma = BackgroundTone.meanLuma(centerPixels),
                )
            } finally {
                if (sample !== bitmap) sample.recycle()
            }
        }.getOrDefault(
            BackgroundToneSample(
                meanLuma = BackgroundTone.DEFAULT_MEAN_LUMA,
                centerLuma = BackgroundTone.DEFAULT_MEAN_LUMA,
            )
        )
    }

    fun meanLumaOf(bitmap: Bitmap): Float = analyze(bitmap).meanLuma

    fun centerLumaOf(bitmap: Bitmap): Float = analyze(bitmap).centerLuma
}