package com.lifemanager.app.ui.components

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.lifemanager.app.data.background.BackgroundRepository
import com.lifemanager.app.data.background.BackgroundToneAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 已解码的自定义背景：位图 + 平均亮度（0..1），根布局与设置页预览共用；只在背景文件变化时加载一次 */
data class BackgroundVisual(
    val bitmap: ImageBitmap,
    val toneLuma: Float,
)

/**
 * 在后台线程解码背景位图并估算亮度：不阻塞主线程，页面切换（route 变化）不会重复调用。
 * 解码失败返回 null（界面回退到默认灰阶光斑背景）。
 */
suspend fun loadBackgroundVisual(repository: BackgroundRepository, file: File): BackgroundVisual? =
    withContext(Dispatchers.Default) {
        val bitmap = repository.decodeImage(file) ?: return@withContext null
        BackgroundVisual(
            bitmap = bitmap.asImageBitmap(),
            toneLuma = BackgroundToneAnalyzer.meanLumaOf(bitmap),
        )
    }