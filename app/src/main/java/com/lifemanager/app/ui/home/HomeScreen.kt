package com.lifemanager.app.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.lifemanager.app.ui.components.TimeGreeting
import com.lifemanager.app.ui.theme.Dimens

/**
 * 母界面（打开 App 的默认页面）：整页只有居中的一句问候语。
 * 点这句话进入「今日待办」子界面。
 */
@Composable
fun HomeScreen(
    timeFormat24h: Boolean,
    onOpenToday: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .clickable(onClick = onOpenToday),
        contentAlignment = Alignment.Center,
    ) {
        TimeGreeting(
            timeFormat24h = timeFormat24h,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = Dimens.gapXl),
        )
    }
}