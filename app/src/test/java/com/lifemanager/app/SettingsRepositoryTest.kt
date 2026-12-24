package com.lifemanager.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.lifemanager.app.data.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 设置仓库：默认值、液态玻璃不透明度持久化、备份导出/导入往返 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsRepositoryTest {

    private lateinit var repo: SettingsRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        repo = SettingsRepository(context)
    }

    @Test
    fun glassOpacity_roundTripInBackup() = runBlocking {
        assertEquals(SettingsRepository.DEFAULT_GLASS_OPACITY, repo.glassOpacity.first(), 0.001f)

        repo.setGlassOpacity(0.8f)
        assertEquals(0.8f, repo.glassOpacity.first(), 0.001f)

        val backup = repo.buildBackupJson()
        assertTrue(backup.contains("\"glassOpacity\""))

        repo.setGlassOpacity(0.3f)
        assertTrue(repo.restoreBackupJson(backup))
        assertEquals(0.8f, repo.glassOpacity.first(), 0.001f)
    }

    @Test
    fun invalidBackup_isRejected_andDoesNotChangeSettings() = runBlocking {
        repo.setThemeMode(SettingsRepository.THEME_DARK)
        assertFalse(repo.restoreBackupJson("{\"app\":\"other\"}"))
        assertFalse(repo.restoreBackupJson("not json at all"))
        assertEquals(SettingsRepository.THEME_DARK, repo.themeMode.first())
    }
}