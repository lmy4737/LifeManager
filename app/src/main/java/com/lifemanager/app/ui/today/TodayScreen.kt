package com.lifemanager.app.ui.today

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.lifemanager.app.ui.components.BulletItem
import com.lifemanager.app.ui.components.Footnote
import com.lifemanager.app.ui.components.PageContainer
import com.lifemanager.app.ui.components.PageHeader
import com.lifemanager.app.ui.components.SectionCard
import com.lifemanager.app.ui.components.SubPageScaffold

/** 今日待办：独立子界面（左上角返回箭头由 SubPageScaffold 提供） */
@Composable
fun TodayScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SubPageScaffold(title = "今日待办", onBack = onBack, modifier = modifier) { innerPadding ->
        PageContainer(modifier = Modifier.padding(innerPadding)) {
            PageHeader(
                title = "今日待办",
                subtitle = "今天要做什么、做了没有，一页看完。",
            )
            SectionCard(title = "下一轮对话计划实现") {
                BulletItem("添加 / 删除当天待办事项")
                BulletItem("勾选完成，记录完成时间")
                BulletItem("切换到昨天 / 明天查看")
                BulletItem("数据存本地数据库，关掉 App 也还在")
            }
            Footnote("当前为雏形骨架：页面入口已打通，功能尚未实现。")
        }
    }
}