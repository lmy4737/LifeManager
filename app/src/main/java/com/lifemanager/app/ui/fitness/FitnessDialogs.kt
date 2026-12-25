package com.lifemanager.app.ui.fitness

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lifemanager.app.data.settings.SettingsRepository
import com.lifemanager.app.ui.components.AppButton
import com.lifemanager.app.ui.components.LocalGlassAlpha
import com.lifemanager.app.ui.components.liquidGlass
import com.lifemanager.app.ui.theme.Dimens

/**
 * 健身模块的液态玻璃弹窗外壳：与今日待办 TodayScreen.kt 里的 glassDialogSurface / GlassDialog /
 * GlassDialogActions 保持一模一样（同一套结构、同一套参数），本模块所有弹窗
 * （新建/编辑计划、删除计划、删除动作、移除当天动作、编辑当天数值、减少循环天数确认）都必须走这里。
 *
 * 为什么不能直接用半透明玻璃或 Material3 默认的实心弹窗：
 * - 弹窗背后是带文字的页面，纯半透明玻璃会把下层文字透上来导致看不清；
 * - Material3 默认弹窗的实心 surface 又不是全站的液态玻璃风格。
 * 所以先用一层随 LocalGlassAlpha 同步的可读性底板挡住下层文字，再叠全站同款的 Modifier.liquidGlass。
 *
 * 公共层目前没有抽成公共组件（TodayScreen.kt 里的这三个函数是 private），分支不能改公共层，
 * 先在模块内原样保留；等母会话把弹窗外壳上移到 ui/components 后各模块再统一切换。
 */
@Composable
private fun Modifier.fitnessGlassDialogSurface(shape: Shape): Modifier {
    val glassAlpha = LocalGlassAlpha.current
    val progress = ((glassAlpha - SettingsRepository.GLASS_OPACITY_MIN) /
        (SettingsRepository.GLASS_OPACITY_MAX - SettingsRepository.GLASS_OPACITY_MIN)).coerceIn(0f, 1f)
    val floorAlpha = lerp(0.82f, 0.94f, progress)
    return this
        .background(MaterialTheme.colorScheme.surface.copy(alpha = floorAlpha), shape)
        .liquidGlass(shape)
}

/**
 * 液态玻璃弹窗外壳：默认 Dialog 动画 + 透明窗口，
 * 玻璃由 Modifier.liquidGlass 绘制，自动读取 LocalGlassAlpha，和卡片/顶栏随设置里的不透明度滑杆严格同步。
 */
@Composable
internal fun FitnessGlassDialog(
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Dimens.gapXl, vertical = Dimens.gapXl)
                .fitnessGlassDialogSurface(MaterialTheme.shapes.large)
                .padding(Dimens.cardPadding),
            verticalArrangement = Arrangement.spacedBy(Dimens.gapMd),
            content = content,
        )
    }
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
                .fitnessGlassDialogSurface(RectangleShape),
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