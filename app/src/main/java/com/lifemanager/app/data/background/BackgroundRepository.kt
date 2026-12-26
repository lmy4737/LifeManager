package com.lifemanager.app.data.background

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** 当前背景状态：默认背景为 file = null；自定义背景为私有目录里的归一化 JPEG 文件 */
data class BackgroundState(
    val file: File?,
    val revision: Long,
) {
    val hasCustomBackground: Boolean get() = file != null
}

sealed interface BackgroundImportResult {
    data class Success(val width: Int, val height: Int) : BackgroundImportResult
    data class Failure(val message: String) : BackgroundImportResult
}

/**
 * 自定义背景仓库（独立于 SettingsRepository / 主题设置，单独一个 StateFlow 通知界面）：
 * - 文件固定落盘在 filesDir/backgrounds/background.jpg（先写临时文件再替换，避免半截文件）；
 * - 选图导入走系统 OpenDocument 返回的 uri：后台线程采样解码 → 校验 → 居中裁剪 → 缩放 → JPEG(90) → 落盘；
 * - 不申请存储权限、不联网，也不读写 theme_mode 等其他设置；
 * - [state] 变化时根布局 AppBackground 重新取图，页面切换不重复解码。
 */
class BackgroundRepository(
    context: Context,
    dirName: String = DIR_NAME,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val appContext = context.applicationContext
    private val dir = File(appContext.filesDir, dirName)
    private val file = File(dir, FILE_NAME)
    private val writeMutex = Mutex()
    private var revisionCounter = 0L

    private val _state = MutableStateFlow(
        BackgroundState(
            file = file.takeIf { it.isFile && it.length() > 0L },
            revision = 0L,
        )
    )

    /** 当前背景状态（默认 / 自定义文件 + 版本号），任何落盘成功后自动更新 */
    val state: StateFlow<BackgroundState> = _state.asStateFlow()

    /** 当前自定义背景文件；没有自定义背景时为 null */
    fun currentFile(): File? = _state.value.file

    /** 背景文件固定路径（不一定存在） */
    fun backgroundFile(): File = file

    /**
     * 从系统选图 uri 导入背景：校验失败返回明确提示且不动原来的背景；
     * 成功则把归一化后的 JPEG 写到私有目录并更新 [state]。
     */
    suspend fun importFromUri(uri: Uri, window: WindowSize): BackgroundImportResult = withContext(ioDispatcher) {
        val normalized = BackgroundNormalizer.normalize(
            openInput = { appContext.contentResolver.openInputStream(uri) },
            window = window,
        )
        when (normalized) {
            is BackgroundNormalizer.Result.Rejected -> BackgroundImportResult.Failure(normalized.message)
            is BackgroundNormalizer.Result.Success -> {
                val saved = runCatching {
                    writeMutex.withLock { writeBytesLocked(normalized.jpegBytes) }
                }.isSuccess
                if (!saved) {
                    BackgroundImportResult.Failure("背景保存失败，请检查存储空间后重试。")
                } else {
                    publish()
                    BackgroundImportResult.Success(normalized.width, normalized.height)
                }
            }
        }
    }

    /** 恢复默认背景：删掉自定义背景文件并更新 [state] */
    suspend fun clear() = withContext(ioDispatcher) {
        writeMutex.withLock {
            runCatching { deleteBackgroundFilesLocked() }
            publish()
        }
    }

    /** 读取归一化背景图字节（备份导出用）；没有自定义背景返回 null */
    suspend fun readImageBytes(): ByteArray? = withContext(ioDispatcher) {
        writeMutex.withLock {
            runCatching { if (file.isFile && file.length() > 0L) file.readBytes() else null }.getOrNull()
        }
    }

    /**
     * 备份导入用：bytes 为 null 表示备份里没有自定义背景，清掉本机背景；
     * 否则原样写入（备份里的背景图已在解析阶段完整校验过）。返回是否写入成功。
     */
    suspend fun replaceFromBackup(bytes: ByteArray?): Boolean = withContext(ioDispatcher) {
        writeMutex.withLock {
            runCatching {
                if (bytes == null) {
                    deleteBackgroundFilesLocked()
                } else {
                    writeBytesLocked(bytes)
                }
                publish()
                true
            }.getOrDefault(false)
        }
    }

    /** 在 IO 线程把背景文件解码成 Bitmap（根布局与设置页预览共用，只在背景变化时调用一次） */
    suspend fun decodeImage(target: File): Bitmap? = withContext(ioDispatcher) {
        runCatching {
            if (target.isFile && target.length() > 0L) BitmapFactory.decodeFile(target.absolutePath) else null
        }.getOrNull()
    }

    private fun deleteBackgroundFilesLocked() {
        File(dir, TMP_FILE_NAME).delete()
        if (file.exists() && !file.delete()) {
            // 极少数文件系统上文件被占用删不掉时至少截断成空文件；空文件在 state 里等同于没有自定义背景
            runCatching { FileOutputStream(file, false).use { } }
        }
    }

    private fun writeBytesLocked(bytes: ByteArray) {
        if (!dir.exists()) dir.mkdirs()
        val tmp = File(dir, TMP_FILE_NAME)
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.flush()
        }
        if (!tmp.renameTo(file)) {
            file.delete()
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }
    }

    private fun publish() {
        revisionCounter += 1L
        _state.value = BackgroundState(
            file = file.takeIf { it.isFile && it.length() > 0L },
            revision = revisionCounter,
        )
    }

    companion object {
        const val DIR_NAME = "backgrounds"
        const val FILE_NAME = "background.jpg"
        private const val TMP_FILE_NAME = "background.jpg.tmp"

        @Volatile
        private var sharedInstance: BackgroundRepository? = null

        fun shared(context: Context): BackgroundRepository {
            return sharedInstance ?: synchronized(this) {
                sharedInstance ?: BackgroundRepository(context.applicationContext).also {
                    sharedInstance = it
                }
            }
        }
    }
}

/**
 * 当前设备实际窗口的像素尺寸：API 30+ 用 WindowManager.currentWindowMetrics（含系统栏的整窗 bounds，
 * 手机/平板/横竖屏都按当前窗口算）；旧系统退回 Display.getRealMetrics；异常时用资源里的 DisplayMetrics 兜底。
 */
fun currentWindowSize(context: Context): WindowSize {
    val measured = runCatching {
        val windowManager = context.getSystemService(WindowManager::class.java)
            ?: return@runCatching null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            WindowSize(bounds.width(), bounds.height())
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            WindowSize(metrics.widthPixels, metrics.heightPixels)
        }
    }.getOrNull()
    if (measured != null && measured.isValid) return measured
    val fallback = context.resources.displayMetrics
    return WindowSize(fallback.widthPixels, fallback.heightPixels)
}