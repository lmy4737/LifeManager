package com.lifemanager.app.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 雏形阶段的占位页：说明这一模块将来会做什么，等对应小对话再落实功能。
 * 整页包在 SubPageScaffold 里（左上角返回箭头 + 无底部导航），符合分支契约。
 * 全部使用 ui/components 的基础组件拼装，不写任何硬编码颜色/字号/间距。
 */
@Composable
fun PlaceholderScreen(
    headline: String,
    summary: String,
    plannedItems: List<String>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SubPageScaffold(title = headline, onBack = onBack, modifier = modifier) { innerPadding ->
        PageContainer(modifier = Modifier.padding(innerPadding)) {
            PageHeader(title = headline, subtitle = summary)
            SectionCard(title = "下一轮对话计划实现") {
                plannedItems.forEach { item ->
                    BulletItem(item)
                }
            }
            Footnote("当前为雏形骨架：页面入口已打通，功能尚未实现。")
        }
    }
}