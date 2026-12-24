package com.lifemanager.app.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.lifemanager.app.ui.components.Footnote
import com.lifemanager.app.ui.components.PageContainer
import com.lifemanager.app.ui.components.PageHeader
import com.lifemanager.app.ui.components.SectionCard
import com.lifemanager.app.ui.components.ToggleRow

/** 设置页里一个可开关的导航模块 */
data class NavToggleItem(
    val id: String,
    val label: String,
    val visible: Boolean,
)

@Composable
fun SettingsScreen(
    items: List<NavToggleItem>,
    onVisibleChange: (id: String, visible: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    PageContainer(modifier = modifier) {
        PageHeader(
            title = "模块显示",
            subtitle = "底部导航栏里显示哪些模块，由你决定。",
        )
        SectionCard(title = "底部导航栏") {
            items.forEach { item ->
                ToggleRow(
                    label = item.label,
                    checked = item.visible,
                    onCheckedChange = { checked -> onVisibleChange(item.id, checked) },
                )
            }
        }
        Footnote("关掉的模块只是隐藏入口，已有记录不会被删除，随时可以再打开。")
    }
}