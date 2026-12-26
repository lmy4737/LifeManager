package com.lifemanager.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * 回归测试：开始自慰 → 计时超过 1 秒 → 点「结束本次」→ 结束表单的「刺激强度 / 下数 / 是否射精」
 * 必须全部显示并可填写，点「完成」能保存并回到开始页。
 *
 * 之前 v0.5.0 给公共 GlassDialog 外层加了 verticalScroll，而结束表单内部又用了 weight 的滚动列，
 * 导致中间表单区被压成 0 高度不可见，只能卡在计时页无法结束。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LogTimerEndFlowTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun endButton_showsAllEndFormFields_andSavesRecord() {
        // 等开屏动画播完再点击，避免被开屏层拦截
        composeRule.mainClock.advanceTimeBy(2500)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("记录").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("开始自慰").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("继续").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("00:00").assertExists()

        // 推进 2 秒，让「结束本次」跨过本阶段满 1 秒的启用门槛，并触发每秒刷新
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        composeRule.mainClock.advanceTimeBy(2_000)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("结束本次").assertIsEnabled().performClick()
        composeRule.waitForIdle()

        // 结束表单三个部分都必须真正显示在屏幕上（修复前中间整块高度为 0，只看到标题/按钮）
        composeRule.onNodeWithText("外界刺激强度").assertIsDisplayed()
        composeRule.onNodeWithText("低").assertIsDisplayed()
        composeRule.onNodeWithText("中").assertIsDisplayed()
        composeRule.onNodeWithText("高").assertIsDisplayed()
        composeRule.onNode(hasSetTextAction()).assertIsDisplayed()
        composeRule.onNodeWithText("本次是否射精").assertIsDisplayed()
        composeRule.onNodeWithText("射了").assertIsDisplayed()
        composeRule.onNodeWithText("没射").assertIsDisplayed()
        composeRule.onNodeWithText("完成").assertIsDisplayed()

        // 填完三项后「完成」可点，保存成功回到开始页
        composeRule.onNodeWithText("中").performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput("12")
        composeRule.onNodeWithText("没射").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("完成").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        // 保存走 IO 线程写 SQLite，等它完成并回到开始页（失败会显示「保存失败：...」）
        composeRule.waitUntil(timeoutMillis = 5_000) {
            ShadowLooper.idleMainLooper()
            composeRule.onAllNodesWithText("开始自慰").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("开始自慰").assertExists()
    }
}