package com.lifemanager.app.ui.fitness

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.lifemanager.app.ui.components.PlaceholderScreen

@Composable
fun FitnessScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PlaceholderScreen(
        headline = "健身记录",
        summary = "今天练了什么、用什么重量，按动作留档。",
        plannedItems = listOf(
            "动作库：自定义动作名称与部位",
            "录入每组训练：重量(kg) × 次数 × 组数",
            "查看每个动作的上次成绩与历史最佳",
            "按日期回顾训练记录",
        ),
        onBack = onBack,
        modifier = modifier,
    )
}