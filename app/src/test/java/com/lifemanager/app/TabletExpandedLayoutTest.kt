package com.lifemanager.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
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
 * 平板 expanded 档位（w900dp-h1280dp）冒烟测试：
 * 首页底栏、子页面内容列、顶栏都与内容同宽居中（≤720dp），液态玻璃弹窗限宽居中（≤520dp），
 * 四个模块 + 设置 + 教程都能打开返回、弹窗不崩、无横向溢出。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w900dp-h1280dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TabletExpandedLayoutTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val density: Float get() = composeRule.density.density

    /** 等开屏动画播完，避免开屏层拦截点击 */
    private fun finishSplash() {
        composeRule.mainClock.advanceTimeBy(2500)
        composeRule.waitForIdle()
    }

    private fun dpToPx(value: Int): Float = value * density

    /** 在主界面 root 还只有一个时取屏幕尺寸（打开 Dialog 后会有主窗口 + 弹窗两个 root，不能再用 onRoot） */
    private fun screenSize(): Pair<Float, Float> {
        val bounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        return bounds.width to bounds.height
    }

    private fun assertCenteredAndWithin(
        boundsLeft: Float,
        boundsRight: Float,
        maxWidthDp: Int,
        label: String,
        rootWidthPx: Float,
    ) {
        val width = boundsRight - boundsLeft
        assertTrue("$label 宽度 $width 超过 ${maxWidthDp}dp（${dpToPx(maxWidthDp)}px）", width <= dpToPx(maxWidthDp) + 1.5f)
        assertEquals("$label 应水平居中", rootWidthPx / 2f, (boundsLeft + boundsRight) / 2f, 2f)
        assertTrue("$label 不应横向溢出", boundsLeft >= -0.5f && boundsRight <= rootWidthPx + 0.5f)
    }

    @Test
    fun expandedWidth_usesMediumClassAndConstrainsHomeNav() {
        finishSplash()
        val screenWidthDp = composeRule.activity.resources.configuration.screenWidthDp
        assertEquals(WindowWidthClass.Expanded, windowWidthClassFor(screenWidthDp))
        val rootWidthPx = screenSize().first
        val nav = composeRule.onNodeWithTag(AppTestTags.HOME_BOTTOM_NAV).fetchSemanticsNode().boundsInRoot
        assertCenteredAndWithin(nav.left, nav.right, 720, "母界面底部导航栏", rootWidthPx)
        // 导航栏没有横向拉满：两侧各留 ≥ (900-720)/2 = 90dp
        assertTrue(nav.left >= dpToPx(89))
        assertTrue(rootWidthPx - nav.right >= dpToPx(89))
    }

    @Test
    fun allModulesOpenNavigateAndDialogsFitOnExpandedTablet() {
        finishSplash()
        val (rootWidthPx, rootHeightPx) = screenSize()
        // 今日待办：内容列与顶栏限宽居中 + 添加弹窗限宽居中
        composeRule.onNodeWithText("今日待办").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("返回").assertExists()
        val page = composeRule.onNodeWithTag(AppTestTags.PAGE_CONTENT).fetchSemanticsNode().boundsInRoot
        assertCenteredAndWithin(page.left, page.right, 720, "今日待办内容列", rootWidthPx)
        val topBar = composeRule.onNodeWithTag(AppTestTags.SUBPAGE_TOP_BAR).fetchSemanticsNode().boundsInRoot
        assertCenteredAndWithin(topBar.left, topBar.right, 720, "子页面顶栏", rootWidthPx)

        composeRule.onNodeWithText("＋ 添加待办").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("添加待办").assertExists()
        val dialog = composeRule.onNodeWithTag(AppTestTags.GLASS_DIALOG).fetchSemanticsNode().boundsInRoot
        assertCenteredAndWithin(dialog.left, dialog.right, 520, "添加待办弹窗", rootWidthPx)
        composeRule.onNodeWithText("取消").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("添加待办").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForIdle()

        // 健身：打开 → 返回
        composeRule.onNodeWithText("健身").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("返回").assertExists()
        composeRule.onNodeWithTag(AppTestTags.PAGE_CONTENT).assertExists()
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForIdle()

        // 文档：打开 → 返回
        composeRule.onNodeWithText("文档").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("返回").assertExists()
        composeRule.onNodeWithTag(AppTestTags.PAGE_CONTENT).assertExists()
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForIdle()

        // 记录：打开 → 开始弹窗（限宽居中）→ 关闭 → 返回
        composeRule.onNodeWithText("记录").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("返回").assertExists()
        composeRule.onNodeWithText("开始自慰").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("开始记录").assertExists()
        val logDialog = composeRule.onNodeWithTag(AppTestTags.GLASS_DIALOG).fetchSemanticsNode().boundsInRoot
        assertCenteredAndWithin(logDialog.left, logDialog.right, 520, "记录开始弹窗", rootWidthPx)
        composeRule.onNodeWithText("结束").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForIdle()

        // 设置：背景区块存在，内容列居中；开源许可长弹窗限宽居中且可滚动
        composeRule.onNodeWithText("设置").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("背景").performScrollTo().assertExists()
        composeRule.onNodeWithText("默认背景", substring = true).performScrollTo().assertExists()
        composeRule.onNodeWithText("选择图片").performScrollTo().assertExists()
        val settingsPage = composeRule.onNodeWithTag(AppTestTags.PAGE_CONTENT).fetchSemanticsNode().boundsInRoot
        assertCenteredAndWithin(settingsPage.left, settingsPage.right, 720, "设置内容列", rootWidthPx)

        composeRule.onNodeWithText("查看开源许可").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("开源许可").assertIsDisplayed()
        val licenseDialog = composeRule.onNodeWithTag(AppTestTags.GLASS_DIALOG).fetchSemanticsNode().boundsInRoot
        assertCenteredAndWithin(licenseDialog.left, licenseDialog.right, 520, "开源许可弹窗", rootWidthPx)
        assertTrue("长弹窗高度不应超过屏幕", licenseDialog.height <= rootHeightPx + 0.5f)
        composeRule.onNodeWithText("关闭").performClick()
        composeRule.waitForIdle()

        // 教程二级页面：打开 → 返回设置
        composeRule.onNodeWithText("导出 / 导入教程").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("三、要知道的几点").performScrollTo().assertExists()
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("玻璃不透明度").assertExists()
    }
}