package com.lifemanager.app.ui.docs

import android.widget.TextView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import com.lifemanager.app.data.docs.DOC_EXT
import com.lifemanager.app.data.docs.DocsRepository
import com.lifemanager.app.ui.components.AppButton
import com.lifemanager.app.ui.components.ContentWidthContainer
import com.lifemanager.app.ui.components.EmptyState
import com.lifemanager.app.ui.components.Footnote
import com.lifemanager.app.ui.components.LocalCustomBackgroundLuma
import com.lifemanager.app.ui.components.PageContainer
import com.lifemanager.app.ui.components.PageHeader
import com.lifemanager.app.ui.components.SectionCard
import com.lifemanager.app.ui.components.SubPageScaffold
import com.lifemanager.app.ui.components.glassBackdropIfCustomBackground
import com.lifemanager.app.ui.theme.Dimens
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.Markwon
import io.noties.markwon.core.MarkwonTheme
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.ext.tables.TableTheme
import io.noties.markwon.ext.tasklist.TaskListPlugin
import kotlinx.coroutines.launch

/**
 * 阅读页：整页包在 SubPageScaffold 里（左上角返回由脚手架统一提供，返回列表），
 * 内容用 Markwon 渲染（标题、段落、粗体斜体、删除线、无序/有序列表、任务列表、引用、行内代码、
 * 代码块、表格、链接文字），配色全部取自 MaterialTheme.colorScheme。
 */
@Composable
internal fun DocsReadPage(
    repository: DocsRepository,
    docId: String,
    fileName: String,
    updatedAt: Long?,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var content by remember(docId) { mutableStateOf<String?>(null) }
    var loaded by remember(docId) { mutableStateOf(false) }
    LaunchedEffect(repository, docId) {
        content = repository.read(docId)
        loaded = true
    }

    SubPageScaffold(title = fileName, onBack = onBack, modifier = modifier) { inner ->
        PageContainer(modifier = Modifier.padding(inner)) {
            PageHeader(
                title = fileName.removeSuffix(DOC_EXT),
                subtitle = updatedAt?.let { "更新于 ${formatUpdatedAt(it)}" },
            )

            AppButton(text = "编辑", onClick = onEdit)

            when {
                !loaded -> Unit
                content == null -> SectionCard {
                    Text(
                        text = "文档不存在或已被删除。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                content.orEmpty().isEmpty() -> SectionCard {
                    EmptyState(
                        icon = Icons.Filled.Edit,
                        title = "空文档",
                        hint = "点上面的「编辑」，开始写下第一篇内容。",
                    )
                }
                else -> SectionCard {
                    MarkdownBody(text = content.orEmpty())
                }
            }

            Footnote("内容读取自本地 .md 文件；文中的 <font color> / <span style> 颜色标签按原色显示，图片暂不加载，只显示替代文字（alt）。")
        }
    }
}

/**
 * 编辑页：整页包在 SubPageScaffold 里（标题「编辑：文件名」，左上角返回由脚手架统一提供）。
 * 多行输入框显示原始 Markdown；点「保存」写回文档并回到阅读态；
 * 有未保存修改时离开先弹确认框。
 */
@Composable
internal fun DocsEditPage(
    repository: DocsRepository,
    docId: String,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var original by remember(docId) { mutableStateOf<String?>(null) }
    var draft by rememberSaveable(docId) { mutableStateOf("") }
    var initialized by rememberSaveable(docId) { mutableStateOf(false) }
    var saving by remember(docId) { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }

    LaunchedEffect(repository, docId) {
        val text = repository.read(docId).orEmpty()
        original = text
        if (!initialized) {
            draft = text
            initialized = true
        }
    }

    val dirty = original != null && draft != original
    val requestLeave: () -> Unit = {
        if (dirty) showDiscardDialog = true else onBack()
    }

    val onCustomBackground = LocalCustomBackgroundLuma.current != null
    SubPageScaffold(title = "编辑：$docId", onBack = requestLeave, modifier = modifier) { inner ->
        // 平板上与其它页面的内容列同宽居中，手机保持全宽
        ContentWidthContainer(modifier = Modifier.padding(inner)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = Dimens.screenHorizontal, vertical = Dimens.screenVertical),
                verticalArrangement = Arrangement.spacedBy(Dimens.gapMd),
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .glassBackdropIfCustomBackground(MaterialTheme.shapes.medium),
                    enabled = original != null,
                    textStyle = MaterialTheme.typography.bodyLarge,
                    shape = MaterialTheme.shapes.medium,
                    placeholder = {
                        Text(
                            text = "在这里写 Markdown 原文……",
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (onCustomBackground) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.outline
                            },
                        )
                    },
                    colors = docsFieldColors(),
                )
                AppButton(
                    text = if (saving) "保存中…" else "保存",
                    enabled = !saving && original != null,
                    onClick = {
                        if (!saving && original != null) {
                            saving = true
                            scope.launch {
                                runCatching { repository.save(docId, draft) }
                                    .onSuccess { onSaved() }
                                    .onFailure { saving = false }
                            }
                        }
                    },
                )
                Footnote("点「保存」写回文档并回到阅读页查看渲染效果；未保存就离开时会先确认是否放弃修改。")
            }
        }
    }

    if (showDiscardDialog) {
        DocsGlassDialog(onDismissRequest = { showDiscardDialog = false }) {
            Text(text = "放弃修改？", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "当前修改还没有保存，离开后这些修改会丢失。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            DocsGlassDialogActions(
                confirmText = "放弃修改",
                confirmEnabled = true,
                onDismiss = { showDiscardDialog = false },
                onConfirm = {
                    showDiscardDialog = false
                    onBack()
                },
            )
        }
    }
}

/**
 * Markwon 渲染的 Markdown 正文。
 * 用 AndroidView 包 TextView（Markwon 原生输出 Spanned，表格 / 任务列表等 Span 在 TextView 里完整生效），
 * 所有界面配色（正文、链接、引用、行内代码、代码块、表格边框与底色）都从 MaterialTheme.colorScheme 取；
 * 文档内容自带的文字颜色（<font color> / <span style="color:...">）由 [HtmlColorPlugin] 按原色渲染。
 * 正文基础字号沿用系统默认（随系统字体缩放），标题/代码的相对字号由 Markwon 主题控制，页面里不写死字号数值。
 * 未注册图片加载插件：图片一律不联网加载，由 Markwon 默认渲染为 alt 文本（无 alt 时显示占位符）。
 */
@Composable
private fun MarkdownBody(text: String) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val density = LocalDensity.current

    val markwon = remember(context, colorScheme, density) {
        Markwon.builder(context)
            .usePlugin(HtmlColorPlugin.create())
            .usePlugin(object : AbstractMarkwonPlugin() {
                override fun configureTheme(builder: MarkwonTheme.Builder) {
                    builder
                        .linkColor(colorScheme.primary.toArgb())
                        .isLinkUnderlined(true)
                        .blockQuoteColor(colorScheme.outline.toArgb())
                        .listItemColor(colorScheme.onSurfaceVariant.toArgb())
                        .codeTextColor(colorScheme.onSurface.toArgb())
                        .codeBackgroundColor(colorScheme.surfaceVariant.toArgb())
                        .codeBlockTextColor(colorScheme.onSurface.toArgb())
                        .codeBlockBackgroundColor(colorScheme.surfaceVariant.toArgb())
                        .thematicBreakColor(colorScheme.outlineVariant.toArgb())
                }
            })
            .usePlugin(StrikethroughPlugin.create())
            .usePlugin(TaskListPlugin.create(context))
            .usePlugin(
                TablePlugin.create(
                    TableTheme.buildWithDefaults(context)
                        .tableBorderColor(colorScheme.outlineVariant.toArgb())
                        .tableBorderWidth(with(density) { Dimens.glassBorderWidth.roundToPx() })
                        .tableCellPadding(with(density) { Dimens.gapSm.roundToPx() })
                        .tableHeaderRowBackgroundColor(colorScheme.surfaceVariant.toArgb())
                        .tableOddRowBackgroundColor(colorScheme.surfaceVariant.toArgb())
                        .tableEvenRowBackgroundColor(colorScheme.surface.copy(alpha = 0f).toArgb())
                        .build()
                )
            )
            .build()
    }

    val rendered = remember(text, markwon) { markwon.toMarkdown(text) }
    val textColor = colorScheme.onSurface.toArgb()
    val linkColor = colorScheme.primary.toArgb()

    AndroidView(
        modifier = Modifier.fillMaxWidth(),
        factory = { ctx ->
            TextView(ctx).apply {
                setLineSpacing(0f, 1.25f)
            }
        },
        update = { view ->
            view.setTextColor(textColor)
            view.setLinkTextColor(linkColor)
            markwon.setParsedMarkdown(view, rendered)
        },
    )
}