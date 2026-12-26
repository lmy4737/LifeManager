package com.lifemanager.app

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 启动冒烟测试：在 JVM 里用 Robolectric 拉起 MainActivity，验证
 * 母界面渲染 → 进子界面 → 返回 → 进设置 → 进教程子页 → 返回设置 整条链路不崩。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppStartupTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun launchesToHome_andNavigatesIntoSubPages() {
        // 先让开屏动画播完（约 1.36 秒），否则开屏层会拦截点击
        composeRule.mainClock.advanceTimeBy(2500)
        composeRule.waitForIdle()

        // 母界面底栏：模块入口都在
        composeRule.onNodeWithText("今日待办").assertExists()
        composeRule.onNodeWithText("健身").assertExists()
        composeRule.onNodeWithText("文档").assertExists()
        composeRule.onNodeWithText("记录").assertExists()
        composeRule.onNodeWithText("设置").assertExists()

        // 点「今日待办」→ 进子界面（出现返回箭头）
        composeRule.onNodeWithText("今日待办").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("返回").assertExists()

        // 返回母界面
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("返回").assertDoesNotExist()
        composeRule.onNodeWithText("设置").assertExists()

        // 点「设置」→ 子界面，液态玻璃滑杆存在
        composeRule.onNodeWithText("设置").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("液态玻璃").assertExists()
        composeRule.onNodeWithText("玻璃不透明度").assertExists()

        // 进教程子页再返回设置
        composeRule.onNodeWithText("导出 / 导入教程").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("三、要知道的几点").assertExists()
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("液态玻璃").assertExists()
    }
}