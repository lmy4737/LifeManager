package com.lifemanager.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lifemanager.app.data.settings.SettingsRepository
import com.lifemanager.app.ui.theme.Dimens

/**
 * 全站统一的液态玻璃弹窗外壳（Today / Docs / Fitness / Log / Settings 共用同一个实现）：
 * 「可读性底板 + Modifier.liquidGlass」——先用随玻璃不透明度同步的实色底板挡住下层页面文字，
 * 再叠液态玻璃，保证弹窗文字永远清晰，同时和卡片/顶栏/底栏风格一致。
 *
 * 平板适配：弹窗最大宽度 [Dimens.dialogMaxWidth]（约 520dp）并水平居中；手机（屏宽小于上限）仍是全宽减两侧边距。
 * 弹窗内容在有限高度内可上下滚动，长内容（如开源许可）不会超出屏幕。
 *
 * 用法：
 *   GlassDialog(onDismissRequest = { ... }) {
 *       Text("标题", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
 *       Text("说明", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
 *       GlassDialogActions(confirmText = "确定", confirmEnabled = true, onDismiss = { ... }, onConfirm = { ... })
 *   }
 */
@Composable
fun Modifier.glassDialogSurface(shape: Shape): Modifier {
    val glassAlpha = LocalGlassAlpha.current
    val progress = ((glassAlpha - SettingsRepository.GLASS_OPACITY_MIN) /
        (SettingsRepository.GLASS_OPACITY_MAX - SettingsRepository.GLASS_OPACITY_MIN)).coerceIn(0f, 1f)
    val floorAlpha = lerp(0.82f, 0.94f, progress)
    return this
        .background(MaterialTheme.colorScheme.surface.copy(alpha = floorAlpha), shape)
        .liquidGlass(shape)
}

/**
 * 液态玻璃弹窗：默认 Dialog 动画 + 透明窗口，内容区已套好可读性底板与液态玻璃。
 * 外层负责全宽居中，内层限制最大宽度；默认内容超出可视高度时在弹窗内部滚动。
 *
 * [scrollable] = false 时由调用方自己管理内容滚动（如结束表单：标题/按钮固定、中间表单区可滚动，
 * 内部用了 weight，不能套在带 verticalScroll 的父 Column 里，否则 weight 子项会被压成 0 高度而看不见）。
 */
@Composable
fun GlassDialog(
    onDismissRequest: () -> Unit,
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Dimens.gapXl, vertical = Dimens.gapXl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val scrollModifier = if (scrollable) {
                Modifier.verticalScroll(rememberScrollState())
            } else {
                Modifier
            }
            Column(
                modifier = Modifier
                    .widthIn(max = Dimens.dialogMaxWidth)
                    .fillMaxWidth()
                    .glassDialogSurface(MaterialTheme.shapes.large)
                    .testTag(AppTestTags.GLASS_DIALOG)
                    .then(scrollModifier)
                    .padding(Dimens.cardPadding),
                verticalArrangement = Arrangement.spacedBy(Dimens.gapMd),
            ) {
                // 弹窗本身就是一块玻璃：内容里的 Footnote/EmptyState 不再重复垫底板
                val columnScope = this
                CompositionLocalProvider(LocalInsideGlassCard provides true) {
                    columnScope.content()
                }
            }
        }
    }
}

/** 弹窗底部一对胶囊按钮：左「取消」、右确认（确认可禁用） */
@Composable
fun GlassDialogActions(
    confirmText: String,
    confirmEnabled: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
    ) {
        AppButton(
            text = "取消",
            onClick = onDismiss,
            modifier = Modifier.weight(1f),
        )
        AppButton(
            text = confirmText,
            onClick = onConfirm,
            enabled = confirmEnabled,
            modifier = Modifier.weight(1f),
        )
    }
}