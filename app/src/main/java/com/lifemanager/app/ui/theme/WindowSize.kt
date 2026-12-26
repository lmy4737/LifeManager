package com.lifemanager.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration

/**
 * 窗口宽度档位（按 LocalConfiguration.screenWidthDp，不引入额外依赖）：
 * - Compact  < 600dp：手机竖屏，保持全宽布局；
 * - Medium   600–839dp：小平板 / 手机横屏 / 分屏，内容列限制最大宽度并居中；
 * - Expanded ≥ 840dp：大平板，内容列限制最大宽度并居中。
 */
enum class WindowWidthClass {
    Compact,
    Medium,
    Expanded,
}

const val WINDOW_MEDIUM_MIN_DP = 600
const val WINDOW_EXPANDED_MIN_DP = 840

/** 纯函数：窗口宽度（dp）→ 档位（可单测） */
fun windowWidthClassFor(widthDp: Int): WindowWidthClass = when {
    widthDp < WINDOW_MEDIUM_MIN_DP -> WindowWidthClass.Compact
    widthDp < WINDOW_EXPANDED_MIN_DP -> WindowWidthClass.Medium
    else -> WindowWidthClass.Expanded
}

@Composable
fun rememberWindowWidthClass(): WindowWidthClass {
    val widthDp = LocalConfiguration.current.screenWidthDp
    return windowWidthClassFor(widthDp)
}