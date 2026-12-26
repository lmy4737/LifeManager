package com.lifemanager.app

import android.content.Context
import android.graphics.drawable.ColorDrawable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.lifemanager.app.data.settings.SettingsRepository
import com.lifemanager.app.ui.components.AppTestTags
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 开屏冒烟测试（浅色主题）：纯白底 + 正中一行「管理你的人生」，
 * 播完淡入/停留/淡出后开屏层消失、露出母界面。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SplashScreenTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Test
    fun lightTheme_showsWhiteSplashWithCenterText_thenRevealsHome() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        runBlocking { SettingsRepository(context).setThemeMode(SettingsRepository.THEME_LIGHT) }

        val scenario = ActivityScenario.launch(MainActivity::class.java)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(AppTestTags.APP_SPLASH).assertExists()
        composeRule.onNodeWithText("管理你的人生").assertIsDisplayed()

        // 窗口底色是白色（开屏层用同一主题底色铺满全屏）
        scenario.onActivity { activity ->
            val bg = activity.window.decorView.background
            assertEquals(android.graphics.Color.WHITE, (bg as ColorDrawable).color)
        }

        // 播完动画后开屏消失，母界面底栏可用
        composeRule.mainClock.advanceTimeBy(2500)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(AppTestTags.APP_SPLASH).assertDoesNotExist()
        composeRule.onNodeWithText("今日待办").assertExists()
        scenario.close()
    }
}

/**
 * 开屏跟随用户选择的主题：数据里保存的是黑主题时，冷启动第一帧就是纯黑底 + 居中文字，不闪白。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SplashDarkThemeTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Test
    fun darkTheme_coldStartShowsBlackSplashWithCenterText() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        runBlocking { SettingsRepository(context).setThemeMode(SettingsRepository.THEME_DARK) }

        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(AppTestTags.APP_SPLASH).assertExists()
            composeRule.onNodeWithText("管理你的人生").assertIsDisplayed()

            // 深色主题冷启动：窗口底色直接就是纯黑（说明在绘制前已按用户主题初始化）
            scenario.onActivity { activity ->
                val bg = activity.window.decorView.background
                assertEquals(android.graphics.Color.BLACK, (bg as ColorDrawable).color)
            }

            composeRule.mainClock.advanceTimeBy(2500)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(AppTestTags.APP_SPLASH).assertDoesNotExist()
            composeRule.onNodeWithText("今日待办").assertExists()
        } finally {
            // 还原为默认浅色，避免同一 JVM 里后续测试受 DataStore 单例状态影响
            runBlocking { SettingsRepository(context).setThemeMode(SettingsRepository.THEME_LIGHT) }
            scenario.close()
        }
    }
}