package com.lifemanager.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 雏形阶段的占位页：说明这一模块将来会做什么，等对应小对话再落实功能。
 * 全部使用 ui/components 的基础组件拼装，不写任何硬编码颜色/字号/间距。
 */
@Composable
fun PlaceholderScreen(
    headline: String,
    summary: String,
    plannedItems: List<String>,
    modifier: Modifier = Modifier,
) {
    PageContainer(modifier = modifier) {
        PageHeader(title = headline, subtitle = summary)
        SectionCard(title = "下一轮对话计划实现") {
            plannedItems.forEach { item ->
                BulletItem(item)
            }
        }
        Footnote("当前为雏形骨架：页面入口已打通，功能尚未实现。")
    }
}