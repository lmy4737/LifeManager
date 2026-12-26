package com.lifemanager.app.ui.docs

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import com.lifemanager.app.ui.components.GlassDialog
import com.lifemanager.app.ui.components.GlassDialogActions

/**
 * 文档模块的液态玻璃弹窗外壳：直接复用公共层 ui/components/GlassDialog.kt（可读性底板 + liquidGlass、
 * 平板上最大宽度限制并居中、内容多时可滚动），本模块所有弹窗（重命名、删除确认、放弃修改确认）都走这里。
 */
@Composable
internal fun DocsGlassDialog(
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    GlassDialog(onDismissRequest = onDismissRequest, content = content)
}

/** 弹窗底部一对胶囊按钮：取消 / 确认（确认可禁用） */
@Composable
internal fun DocsGlassDialogActions(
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