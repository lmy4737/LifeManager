package com.lifemanager.app.data.background

import android.graphics.Bitmap

/**
 * 从已解码的背景位图估算平均亮度：缩到 32×32 小样本再取像素（几十 KB，几乎不耗时），
 * 纯计算委托给 [BackgroundTone]，只在背景文件变化时调用一次（由根布局的 produceState 缓存）。
 */
object BackgroundToneAnalyzer {
    private const val SAMPLE_SIZE = 32

    fun meanLumaOf(bitmap: Bitmap): Float {
        return runCatching {
            val sample = Bitmap.createScaledBitmap(bitmap, SAMPLE_SIZE, SAMPLE_SIZE, true)
            val pixels = IntArray(SAMPLE_SIZE * SAMPLE_SIZE)
            sample.getPixels(pixels, 0, SAMPLE_SIZE, 0, 0, SAMPLE_SIZE, SAMPLE_SIZE)
            if (sample !== bitmap) sample.recycle()
            BackgroundTone.meanLuma(pixels)
        }.getOrDefault(BackgroundTone.DEFAULT_MEAN_LUMA)
    }
}