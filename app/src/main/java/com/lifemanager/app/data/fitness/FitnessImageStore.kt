package com.lifemanager.app.data.fitness

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * 动作图片的本地存取：只用系统 BitmapFactory，不引入图片库、不申请存储权限。
 *
 * - 存图：先用 inJustDecodeBounds 拿尺寸，按最长边不超过 [MAX_EDGE_PX] 计算 inSampleSize 二次解码，
 *   压缩成 JPEG（质量 [JPEG_QUALITY]）写到 App 私有目录 fitness_images/<唯一文件名>.jpg，避免大图 OOM。
 * - 读图：同样按目标边长采样解码（缩略图 / 预览各取所需），文件丢失或解码失败返回 null，由界面优雅降级。
 */
object FitnessImageStore {
    /** App 私有目录 filesDir 下的图片子目录名 */
    const val DIR_NAME = "fitness_images"

    /** 存图时最长边上限（像素） */
    const val MAX_EDGE_PX = 1080

    /** JPEG 压缩质量 */
    const val JPEG_QUALITY = 85

    /** 按最长边不超过 [maxEdgePx] 计算 2 的幂次 inSampleSize */
    fun computeInSampleSize(width: Int, height: Int, maxEdgePx: Int): Int {
        if (width <= 0 || height <= 0 || maxEdgePx <= 0) return 1
        var sample = 1
        while (maxOf(width, height) / sample > maxEdgePx) {
            sample *= 2
        }
        return sample
    }

    /**
     * 把系统选择器返回的图片 uri 复制压缩进 [imageDir]，返回落盘后的唯一文件名；
     * 打开失败、不是图片、解码失败或写盘失败统一返回 null（不抛异常）。
     */
    suspend fun saveFromUri(resolver: ContentResolver, imageDir: File, uri: Uri): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { input ->
                    BitmapFactory.decodeStream(input, null, bounds)
                }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                val options = BitmapFactory.Options().apply {
                    inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, MAX_EDGE_PX)
                }
                val bitmap = resolver.openInputStream(uri)?.use { input ->
                    BitmapFactory.decodeStream(input, null, options)
                } ?: return@runCatching null
                try {
                    if (!imageDir.exists()) imageDir.mkdirs()
                    val fileName = "img_${UUID.randomUUID()}.jpg"
                    val target = File(imageDir, fileName)
                    val compressed = FileOutputStream(target).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                    }
                    if (compressed) {
                        fileName
                    } else {
                        target.delete()
                        null
                    }
                } finally {
                    bitmap.recycle()
                }
            }.getOrNull()
        }

    /** 按最长边不超过 [maxEdgePx] 采样解码本地图片文件；文件缺失或解码失败返回 null */
    suspend fun decodeFile(file: File, maxEdgePx: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (!file.isFile) return@withContext null
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            val options = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx)
            }
            BitmapFactory.decodeFile(file.absolutePath, options)
        }.getOrNull()
    }
}