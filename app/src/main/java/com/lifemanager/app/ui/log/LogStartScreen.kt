package com.lifemanager.app.ui.log

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import com.lifemanager.app.ui.components.AppButton
import com.lifemanager.app.ui.components.ContentWidthContainer
import com.lifemanager.app.ui.components.GlassDialog
import com.lifemanager.app.ui.components.SubPageScaffold
import com.lifemanager.app.ui.components.liquidGlass
import com.lifemanager.app.ui.theme.Dimens

/**
 * 「记录」模块入口页（极简）：整页 SubPageScaffold，视觉中心只有一个大圆形液态玻璃按钮「开始自慰」，
 * 右上角一个小胶囊入口「自慰记录」进入记录列表。按用户要求不放 PageHeader、不加别的按钮。
 *
 * 点「开始自慰」先弹「开始记录」说明弹窗：左「结束」= 放弃本次（不保存、留在主页）；
 * 右「继续」= 立刻开始第 1 阶段计时（进入计时页，显示 00:00）；阶段由用户在计时页手动点「继续」划分。
 */
@Composable
internal fun LogStartPage(
    onBack: () -> Unit,
    onOpenRecords: () -> Unit,
    onStartTimer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showStartDialog by rememberSaveable { mutableStateOf(false) }

    SubPageScaffold(title = "记录", onBack = onBack, modifier = modifier) { inner ->
        // 平板上与其它页面的内容列同宽居中（ContentWidthContainer），手机保持全宽
        ContentWidthContainer(modifier = Modifier.padding(inner)) {
            LogSmallButton(
                text = "自慰记录",
                onClick = onOpenRecords,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(horizontal = Dimens.screenHorizontal, vertical = Dimens.screenVertical),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(Dimens.imagePreviewHeight + Dimens.gapXl)
                    .clip(CircleShape)
                    .liquidGlass(CircleShape)
                    .clickable { showStartDialog = true },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "开始自慰",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }

    if (showStartDialog) {
        GlassDialog(onDismissRequest = { showStartDialog = false }) {
            Text(
                text = "开始记录",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "最长 20 分钟；填写数据时计时暂停",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
            ) {
                AppButton(
                    text = "结束",
                    onClick = { showStartDialog = false },
                    modifier = Modifier.weight(1f),
                )
                AppButton(
                    text = "继续",
                    onClick = {
                        showStartDialog = false
                        onStartTimer()
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}