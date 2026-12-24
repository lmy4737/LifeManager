package com.lifemanager.app.ui.today

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.lifemanager.app.ui.components.PlaceholderScreen

@Composable
fun TodayScreen(modifier: Modifier = Modifier) {
    PlaceholderScreen(
        headline = "今日待办",
        summary = "今天要做什么、做了没有，一页看完。",
        plannedItems = listOf(
            "添加 / 删除当天待办事项",
            "勾选完成，记录完成时间",
            "切换到昨天 / 明天查看",
            "数据存本地数据库，关掉 App 也还在",
        ),
        modifier = modifier,
    )
}