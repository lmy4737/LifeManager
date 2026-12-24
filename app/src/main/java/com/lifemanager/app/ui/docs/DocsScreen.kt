package com.lifemanager.app.ui.docs

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.lifemanager.app.ui.components.PlaceholderScreen

@Composable
fun DocsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PlaceholderScreen(
        headline = "我的文档",
        summary = "把自己写的 Markdown 文件带进来，随时翻开看。",
        plannedItems = listOf(
            "从手机里选择 .md 文件导入",
            "文件列表，点开渲染阅读（标题 / 列表 / 代码 / 表格 / 图片）",
            "长按删除已导入的文档",
            "导入后的文件留在 App 私有目录里，不依赖原路径",
        ),
        onBack = onBack,
        modifier = modifier,
    )
}