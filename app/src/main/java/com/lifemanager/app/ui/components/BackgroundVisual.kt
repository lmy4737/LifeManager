package com.lifemanager.app.ui.components

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.lifemanager.app.data.background.BackgroundRepository
import com.lifemanager.app.data.background.BackgroundToneAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 已解码的自定义背景：位图 + 整图平均亮度 + 屏幕中央带亮度。
 * [toneLuma] 用于背景遮罩/液态玻璃可读性下限；[centerLuma] 用于母界面无框问候语的黑白字色选择。
 * 根布局与设置页预览共用在后台线程加载的结果，只在背景文件变化时加载一次。
 */
data class BackgroundVisual(
    val bitmap: ImageBitmap,
    val toneLuma: Float,
    val centerLuma: Float,
)

/**
 * 在后台线程解码背景位图并估算亮度：不阻塞主线程，页面切换（route 变化）不会重复调用。
 * 解码失败返回 null（界面回退到默认灰阶光斑背景）。
 */
suspend fun loadBackgroundVisual(repository: BackgroundRepository, file: File): BackgroundVisual? =
    withContext(Dispatchers.Default) {
        val bitmap = repository.decodeImage(file) ?: return@withContext null
        val sample = BackgroundToneAnalyzer.analyze(bitmap)
        BackgroundVisual(
            bitmap = bitmap.asImageBitmap(),
            toneLuma = sample.meanLuma,
            centerLuma = sample.centerLuma,
        )
    }