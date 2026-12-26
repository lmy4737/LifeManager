package com.lifemanager.app.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lifemanager.app.ui.components.AppTestTags
import com.lifemanager.app.ui.components.TimeGreeting
import com.lifemanager.app.ui.components.liquidGlass
import com.lifemanager.app.ui.theme.Dimens

/** 母界面底部导航栏的一项（今日待办 / 健身 / 文档 / 记录 / 设置） */
data class HomeNavItem(
    val id: String,
    val label: String,
    val icon: ImageVector,
)

/**
 * 母界面：打开 App 的默认页面。
 * 页面中间只有一句问候语；底部是一条液态玻璃导航栏，点进去的模块都是独立子界面（带返回箭头、无底栏）。
 */
@Composable
fun HomeScreen(
    timeFormat24h: Boolean,
    items: List<HomeNavItem>,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            TimeGreeting(
                timeFormat24h = timeFormat24h,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = Dimens.gapXl),
            )
        }

        // 底部导航栏：平板上与内容列同宽居中（最大宽度 contentMaxWidth），不再横向拉满；手机上保持原样
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Row(
                modifier = Modifier
                    .widthIn(max = Dimens.contentMaxWidth)
                    .fillMaxWidth()
                    .testTag(AppTestTags.HOME_BOTTOM_NAV)
                    .padding(horizontal = Dimens.screenHorizontal)
                    .padding(bottom = Dimens.gapLg)
                    .height(Dimens.bottomBarHeight)
                    .clip(MaterialTheme.shapes.large)
                    .liquidGlass(MaterialTheme.shapes.large),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEach { item ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(role = Role.Button) { onOpen(item.id) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(Dimens.iconSize),
                        )
                        Spacer(Modifier.height(Dimens.gapXs))
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}