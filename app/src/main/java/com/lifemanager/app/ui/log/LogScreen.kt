package com.lifemanager.app.ui.log

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.lifemanager.app.ui.components.PlaceholderScreen

@Composable
fun LogScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PlaceholderScreen(
        headline = "私密记录",
        summary = "只存在这台手机上的个人时长记录，不联网、不上传。",
        plannedItems = listOf(
            "一键开始 / 停止计时，或手动补录时长",
            "可加备注，按日期查看历史",
            "月度统计与日历回顾",
            "进入页面的密码 / 指纹锁（可选加）",
        ),
        onBack = onBack,
        modifier = modifier,
    )
}