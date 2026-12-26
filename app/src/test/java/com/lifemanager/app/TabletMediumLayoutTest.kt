package com.lifemanager.app

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.lifemanager.app.ui.components.AppTestTags
import com.lifemanager.app.ui.theme.WindowWidthClass
import com.lifemanager.app.ui.theme.windowWidthClassFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 中屏 medium 档位（w600dp-h960dp，小平板 / 折叠屏外屏等）冒烟测试：
 * 各模块打开、返回、弹窗不崩，页面不横向溢出；600dp 小于 720dp 内容上限，内容列仍占满可用宽度。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w600dp-h960dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TabletMediumLayoutTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val density: Float get() = composeRule.density.density

    @Test
    fun mediumWidth_smokeNavigateAllModulesAndDialogs() {
        // 等开屏动画播完，避免开屏层拦截点击
        composeRule.mainClock.advanceTimeBy(2500)
        composeRule.waitForIdle()
        val screenWidthDp = composeRule.activity.resources.configuration.screenWidthDp
        assertEquals(WindowWidthClass.Medium, windowWidthClassFor(screenWidthDp))
        val rootWidthPx = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width

        // 首页导航栏不溢出、不拉满全屏宽（720dp 上限不生效但保持在屏内）
        val nav = composeRule.onNodeWithTag(AppTestTags.HOME_BOTTOM_NAV).fetchSemanticsNode().boundsInRoot
        assertTrue(nav.left >= -0.5f && nav.right <= rootWidthPx + 0.5f)
        assertEquals(rootWidthPx / 2f, (nav.left + nav.right) / 2f, 2f)

        // 今日待办：内容列不溢出，弹窗居中且不超 520dp
        composeRule.onNodeWithText("今日待办").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("返回").assertExists()
        val page = composeRule.onNodeWithTag(AppTestTags.PAGE_CONTENT).fetchSemanticsNode().boundsInRoot
        assertTrue(page.left >= -0.5f && page.right <= rootWidthPx + 0.5f)
        assertTrue(page.width <= rootWidthPx + 0.5f)

        composeRule.onNodeWithText("＋ 添加待办").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("添加待办").assertExists()
        val dialog = composeRule.onNodeWithTag(AppTestTags.GLASS_DIALOG).fetchSemanticsNode().boundsInRoot
        assertTrue(dialog.width <= 520f * density + 1.5f)
        assertEquals(rootWidthPx / 2f, (dialog.left + dialog.right) / 2f, 2f)
        assertTrue(dialog.left >= -0.5f && dialog.right <= rootWidthPx + 0.5f)
        composeRule.onNodeWithText("取消").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForIdle()

        // 其余模块：打开 → 返回
        for (label in listOf("健身", "文档", "记录", "设置")) {
            composeRule.onNodeWithText(label).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("返回").assertExists()
            composeRule.onNodeWithContentDescription("返回").performClick()
            composeRule.waitForIdle()
        }
    }
}