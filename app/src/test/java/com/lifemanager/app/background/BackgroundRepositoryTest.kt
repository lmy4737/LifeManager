package com.lifemanager.app.background

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.lifemanager.app.data.background.BackgroundImportResult
import com.lifemanager.app.data.background.BackgroundRepository
import com.lifemanager.app.data.background.WindowSize
import com.lifemanager.app.data.background.currentWindowSize
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

/** 背景仓库：选图导入落盘到私有目录、失败不动旧背景、恢复默认、备份还原替换、窗口尺寸读取 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BackgroundRepositoryTest {

    private lateinit var context: Context
    private lateinit var repository: BackgroundRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        repository = BackgroundRepository(context, dirName = "backgrounds_test")
        File(context.filesDir, "backgrounds_test").deleteRecursively()
        runBlocking { repository.clear() }
    }

    private fun writeSourceJpeg(name: String, width: Int, height: Int, color: Int): File {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        val file = File(context.cacheDir, name)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bitmap.recycle()
        return file
    }

    @Test
    fun importFromUri_normalizesIntoPrivateDir_andClearRestoresDefault() = runBlocking {
        assertNull(repository.currentFile())
        assertFalse(repository.state.value.hasCustomBackground)

        val source = writeSourceJpeg("bg_src.jpg", 1200, 2400, Color.rgb(20, 90, 160))
        val result = repository.importFromUri(Uri.fromFile(source), WindowSize(540, 1200))
        assertTrue(result is BackgroundImportResult.Success)
        result as BackgroundImportResult.Success
        assertEquals(540, result.width)
        assertEquals(1200, result.height)

        assertTrue(repository.state.value.hasCustomBackground)
        val file = repository.currentFile()
        assertNotNull(file)
        assertEquals(File(context.filesDir, "backgrounds_test"), file!!.parentFile)
        assertEquals("background.jpg", file.name)
        assertTrue(file.isFile)

        val bytes = repository.readImageBytes()
        assertNotNull(bytes)
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes!!.size, opts)
        assertEquals(540, opts.outWidth)
        assertEquals(1200, opts.outHeight)
        // 用字节解码验证图片可读，不调用 decodeImage(file)：
        // Windows 上 Robolectric 的 decodeFile 会 mmap 占用文件导致后续 delete 失败（真机/Linux 无此限制）
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        assertNotNull(decoded)
        assertEquals(540, decoded!!.width)
        assertEquals(1200, decoded.height)
        decoded.recycle()

        val revisionBefore = repository.state.value.revision
        repository.clear()
        assertNull(repository.currentFile())
        assertFalse(repository.state.value.hasCustomBackground)
        assertFalse(file.exists())
        assertTrue(repository.state.value.revision > revisionBefore)
        assertNull(repository.readImageBytes())
    }

    @Test
    fun importFromUri_rejectedImage_keepsExistingBackgroundUntouched() = runBlocking {
        val good = writeSourceJpeg("bg_good.jpg", 1200, 2400, Color.rgb(60, 60, 60))
        assertTrue(repository.importFromUri(Uri.fromFile(good), WindowSize(540, 1200)) is BackgroundImportResult.Success)
        val original = repository.readImageBytes()
        val stateBefore = repository.state.value

        // 方图比例偏差过大 → 拒绝并返回可读提示，不改旧背景
        val square = writeSourceJpeg("bg_square.jpg", 800, 800, Color.RED)
        val rejected = repository.importFromUri(Uri.fromFile(square), WindowSize(540, 1200))
        assertTrue(rejected is BackgroundImportResult.Failure)
        assertTrue((rejected as BackgroundImportResult.Failure).message.contains("比例"))
        assertEquals(stateBefore, repository.state.value)
        assertArrayEquals(original, repository.readImageBytes())
    }

    @Test
    fun replaceFromBackup_writesOrClearsBytes() = runBlocking {
        val source = writeSourceJpeg("bg_bk.jpg", 900, 1800, Color.rgb(10, 10, 10))
        val bytes = source.readBytes()
        assertTrue(repository.replaceFromBackup(bytes))
        assertTrue(repository.state.value.hasCustomBackground)
        val stored = repository.readImageBytes()
        assertNotNull(stored)
        assertArrayEquals(bytes, stored)

        assertTrue(repository.replaceFromBackup(null))
        assertNull(repository.currentFile())
        assertNull(repository.readImageBytes())
    }

    @Test
    fun currentWindowSize_returnsPositiveWindowSize() {
        val size = currentWindowSize(context)
        assertTrue(size.widthPx > 0)
        assertTrue(size.heightPx > 0)
        assertTrue(size.isValid)
    }
}