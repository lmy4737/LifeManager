package com.lifemanager.app.ui.fitness

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lifemanager.app.data.settings.SettingsRepository
import com.lifemanager.app.ui.components.GlassDialog
import com.lifemanager.app.ui.components.GlassDialogActions
import com.lifemanager.app.ui.components.LocalGlassAlpha
import com.lifemanager.app.ui.components.liquidGlass

/**
 * 健身模块的液态玻璃弹窗外壳：
 * - 普通弹窗 [FitnessGlassDialog] 直接复用公共层 GlassDialog（可读性底板 + liquidGlass，平板上最大宽度限制并居中、
 *   内容多时可滚动），本模块的新建/编辑计划、删除确认、编辑当天数值等弹窗全部走它；
 * - 全屏图片查看浮层 [FitnessFullscreenGlassDialog] 保持铺满整屏，仍用同一套「可读性底板 + liquidGlass」参数。
 */
@Composable
internal fun FitnessGlassDialog(
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    GlassDialog(onDismissRequest = onDismissRequest, content = content)
}

@Composable
private fun Modifier.fitnessFullscreenGlassSurface(shape: Shape): Modifier {
    val glassAlpha = LocalGlassAlpha.current
    val progress = ((glassAlpha - SettingsRepository.GLASS_OPACITY_MIN) /
        (SettingsRepository.GLASS_OPACITY_MAX - SettingsRepository.GLASS_OPACITY_MIN)).coerceIn(0f, 1f)
    val floorAlpha = lerp(0.82f, 0.94f, progress)
    return this
        .background(MaterialTheme.colorScheme.surface.copy(alpha = floorAlpha), shape)
        .liquidGlass(shape)
}

/**
 * 全屏液态玻璃浮层（全屏图片查看用）：同样「可读性底板 + Modifier.liquidGlass」，只是形状为铺满整屏的矩形、
 * 不套外边距，内容区拿到 BoxScope 自行摆放（顶部标题与关闭、中间全屏大图、底部页码）。
 */
@Composable
internal fun FitnessFullscreenGlassDialog(
    onDismissRequest: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .fitnessFullscreenGlassSurface(RectangleShape),
            content = content,
        )
    }
}

/** 弹窗底部一对胶囊按钮：取消 / 确认（确认可禁用） */
@Composable
internal fun FitnessGlassDialogActions(
    confirmText: String,
    confirmEnabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    GlassDialogActions(
        confirmText = confirmText,
        confirmEnabled = confirmEnabled,
        onDismiss = onDismiss,
        onConfirm = onConfirm,
    )
}