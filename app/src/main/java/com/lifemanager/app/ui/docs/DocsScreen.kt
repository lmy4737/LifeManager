package com.lifemanager.app.ui.docs

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import com.lifemanager.app.data.docs.DOC_FALLBACK_NAME
import com.lifemanager.app.data.docs.DocMeta
import com.lifemanager.app.data.docs.DocsRepository
import com.lifemanager.app.data.docs.normalizeDocName
import com.lifemanager.app.data.docs.validateDocName
import com.lifemanager.app.ui.components.AppButton
import com.lifemanager.app.ui.components.EmptyState
import com.lifemanager.app.ui.components.Footnote
import com.lifemanager.app.ui.components.PageContainer
import com.lifemanager.app.ui.components.PageHeader
import com.lifemanager.app.ui.components.SectionCard
import com.lifemanager.app.ui.components.SubPageScaffold
import com.lifemanager.app.ui.theme.Dimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** DocsScreen 内部三种状态：列表 / 阅读 / 编辑（不新增路由，即时切换） */
private const val MODE_LIST = 0
private const val MODE_READ = 1
private const val MODE_EDIT = 2

private val UPDATED_AT_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/**
 * 文档（Markdown 仓库）模块入口，签名与路由由母会话的 LifeManagerApp 接通。
 *
 * 三种状态都在本 composable 内用状态切换：
 * - 列表页（默认）：导入 / 新建 / 搜索 / 重命名 / 删除
 * - 阅读页：Markwon 渲染 Markdown，提供「编辑」入口
 * - 编辑页：多行输入原始 Markdown，保存写回并回到阅读页，未保存离开先确认
 */
@Composable
fun DocsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val repository = remember(context) { DocsRepository.shared(context) }

    var docs by remember { mutableStateOf(emptyList<DocMeta>()) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(repository) {
        repository.docs.collect { list ->
            docs = list
            loaded = true
        }
    }

    var mode by rememberSaveable { mutableStateOf(MODE_LIST) }
    var activeId by rememberSaveable { mutableStateOf("") }
    // 搜索词提到这一层：进阅读/编辑再回来时不会被清空
    var query by rememberSaveable { mutableStateOf("") }

    when (mode) {
        MODE_READ -> {
            val meta = docs.firstOrNull { it.id == activeId }
            DocsReadPage(
                repository = repository,
                docId = activeId,
                fileName = meta?.fileName ?: activeId,
                updatedAt = meta?.updatedAt,
                onBack = { mode = MODE_LIST },
                onEdit = { mode = MODE_EDIT },
                modifier = modifier,
            )
        }

        MODE_EDIT -> DocsEditPage(
            repository = repository,
            docId = activeId,
            onBack = { mode = MODE_READ },
            onSaved = { mode = MODE_READ },
            modifier = modifier,
        )

        else -> DocsListPage(
            repository = repository,
            docs = docs,
            loaded = loaded,
            query = query,
            onQueryChange = { query = it },
            onBack = onBack,
            onOpenDoc = { id ->
                activeId = id
                mode = MODE_READ
            },
            onCreated = { id ->
                activeId = id
                mode = MODE_EDIT
            },
            modifier = modifier,
        )
    }
}

/**
 * 文档仓库列表页：顶部 PageHeader + 搜索框 + 导入/新建 + 列表（按最近更新时间倒序）。
 */
@Composable
private fun DocsListPage(
    repository: DocsRepository,
    docs: List<DocMeta>,
    loaded: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onBack: () -> Unit,
    onOpenDoc: (String) -> Unit,
    onCreated: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 实时搜索：搜索词或文档列表变化时重算（文件名 + 正文，不区分大小写）
    var hits by remember { mutableStateOf(emptyList<DocMeta>()) }
    var hitsFor by remember { mutableStateOf("") }
    LaunchedEffect(query, docs) {
        if (query.isBlank()) {
            hits = emptyList()
            hitsFor = ""
        } else {
            hits = repository.search(query)
            hitsFor = query
        }
    }
    val searching = query.isNotBlank()
    val computing = searching && hitsFor != query
    val visibleDocs = if (!searching) {
        docs
    } else {
        val hitIds = hits.mapTo(HashSet()) { it.id }
        docs.filter { it.id in hitIds }
    }

    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var renameId by rememberSaveable { mutableStateOf("") }
    var deleteId by rememberSaveable { mutableStateOf("") }

    // 系统文件选择器导入 .md：不申请任何存储权限，只读取用户选中的那一个文件
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = runCatching {
                    val text = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)
                            ?.bufferedReader(Charsets.UTF_8)
                            ?.use { it.readText() }
                            ?: error("无法读取所选文件")
                    }
                    val displayName = queryDisplayName(context.contentResolver, uri) ?: DOC_FALLBACK_NAME
                    repository.importDoc(displayName, text)
                }
                val message = result.fold(
                    onSuccess = { "已导入「${it.fileName}」" },
                    onFailure = { "导入失败，请重试" },
                )
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    SubPageScaffold(title = "文档", onBack = onBack, modifier = modifier) { inner ->
        PageContainer(modifier = Modifier.padding(inner)) {
            PageHeader(
                title = "文档",
                subtitle = "本地 Markdown 仓库：导入或新建，随时阅读和编辑。",
            )

            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge,
                shape = MaterialTheme.shapes.medium,
                placeholder = { Text("搜索文件名或正文", style = MaterialTheme.typography.bodyLarge) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(Dimens.iconSize),
                    )
                },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "清空搜索",
                                tint = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.size(Dimens.iconSize),
                            )
                        }
                    }
                } else {
                    null
                },
                colors = docsFieldColors(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
            ) {
                AppButton(
                    text = "导入 .md",
                    onClick = { importLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier.weight(1f),
                )
                AppButton(
                    text = "＋ 新建文档",
                    onClick = { showCreateDialog = true },
                    modifier = Modifier.weight(1f),
                )
            }

            when {
                !loaded -> Unit
                docs.isEmpty() -> EmptyState(
                    icon = Icons.AutoMirrored.Filled.List,
                    title = "还没有文档",
                    hint = "点上面的「导入 .md」从手机选文件，或「＋ 新建文档」写一篇。",
                )
                computing -> Unit
                visibleDocs.isEmpty() -> EmptyState(
                    icon = Icons.Filled.Search,
                    title = "没有找到匹配的文档",
                    hint = "换个关键词试试，或清空搜索框查看全部。",
                )
                else -> {
                    SectionCard(
                        title = if (searching) "找到 ${visibleDocs.size} 篇" else "共 ${visibleDocs.size} 篇 · 最近更新在前",
                    ) {
                        visibleDocs.forEachIndexed { index, doc ->
                            key(doc.id) {
                                DocRow(
                                    doc = doc,
                                    onOpen = onOpenDoc,
                                    onRename = { renameId = it },
                                    onDelete = { deleteId = it },
                                )
                            }
                            if (index != visibleDocs.lastIndex) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                    thickness = Dimens.glassBorderWidth,
                                )
                            }
                        }
                    }
                    Footnote("列表按最近更新时间倒序。导入遇到重名会自动改名：名字-1.md、名字-2.md……不会覆盖已有文档。")
                }
            }
        }
    }

    if (showCreateDialog) {
        DocNameDialog(
            title = "新建文档",
            confirmText = "创建",
            initialName = "",
            existingKeys = docs.mapTo(HashSet()) { it.id.lowercase(Locale.ROOT) },
            onDismiss = { showCreateDialog = false },
            onConfirm = { name ->
                scope.launch {
                    val result = runCatching { repository.create(name) }
                    result.onSuccess { meta ->
                        showCreateDialog = false
                        onCreated(meta.id)
                    }.onFailure { error ->
                        Toast.makeText(context, error.message ?: "创建失败，请重试", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    val renamingDoc = docs.firstOrNull { it.id == renameId }
    if (renamingDoc != null) {
        DocNameDialog(
            title = "重命名文档",
            confirmText = "重命名",
            initialName = renamingDoc.title,
            existingKeys = docs.filter { it.id != renamingDoc.id }.mapTo(HashSet()) { it.id.lowercase(Locale.ROOT) },
            onDismiss = { renameId = "" },
            onConfirm = { newName ->
                renameId = ""
                scope.launch {
                    val result = runCatching { repository.rename(renamingDoc.id, newName) }
                    val message = result.fold(
                        onSuccess = { "已重命名为「${it.fileName}」" },
                        onFailure = { it.message ?: "重命名失败，请重试" },
                    )
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    val deletingDoc = docs.firstOrNull { it.id == deleteId }
    if (deletingDoc != null) {
        AlertDialog(
            onDismissRequest = { deleteId = "" },
            shape = MaterialTheme.shapes.large,
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(text = "删除文档", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = "确定删除「${deletingDoc.fileName}」吗？删除后无法恢复。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteId = ""
                    scope.launch { repository.delete(deletingDoc.id) }
                }) {
                    Text("删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteId = "" }) {
                    Text("取消")
                }
            },
        )
    }
}

/** 列表里的一行：标题（去掉 .md）+ 更新时间 + 行内重命名 / 删除小按钮（扁平内容，不单独叠玻璃） */
@Composable
private fun DocRow(
    doc: DocMeta,
    onOpen: (String) -> Unit,
    onRename: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen(doc.id) }
            .padding(vertical = Dimens.gapXs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = Dimens.gapXs),
            verticalArrangement = Arrangement.spacedBy(Dimens.gapXs),
        ) {
            Text(
                text = doc.title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "更新于 ${formatUpdatedAt(doc.updatedAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
            )
        }
        IconButton(onClick = { onRename(doc.id) }) {
            Icon(
                imageVector = Icons.Filled.Edit,
                contentDescription = "重命名 ${doc.title}",
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(Dimens.iconSize),
            )
        }
        IconButton(onClick = { onDelete(doc.id) }) {
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = "删除 ${doc.title}",
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(Dimens.iconSize),
            )
        }
    }
}

/**
 * 新建 / 重命名共用的文件名输入弹窗：
 * 自动补 .md；空名、路径字符、重名（不区分大小写）都会实时提示并禁用确认按钮。
 */
@Composable
private fun DocNameDialog(
    title: String,
    confirmText: String,
    initialName: String,
    existingKeys: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var input by rememberSaveable { mutableStateOf(initialName) }
    val trimmed = input.trim()
    val normalized = normalizeDocName(input)
    val formatError = if (trimmed.isEmpty()) null else validateDocName(input)
    val duplicate = trimmed.isNotEmpty() && formatError == null &&
        normalized.lowercase(Locale.ROOT) in existingKeys
    val error = formatError ?: if (duplicate) "已存在同名文档" else null
    val canConfirm = trimmed.isNotEmpty() && error == null

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(text = title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.gapSm)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = error != null,
                    textStyle = MaterialTheme.typography.bodyLarge,
                    label = { Text("文件名") },
                    placeholder = { Text("例如：读书笔记", style = MaterialTheme.typography.bodyLarge) },
                    colors = docsFieldColors(),
                )
                when {
                    error != null -> Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    trimmed.isNotEmpty() -> Text(
                        text = "将保存为：$normalized",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> Text(
                        text = "不用写 .md，会自动补上；不能包含 / \\ : * ? \" < > | 等符号。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(normalized) }, enabled = canConfirm) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

/** 文档模块输入框配色：全部取自 MaterialTheme.colorScheme */
@Composable
internal fun docsFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = MaterialTheme.colorScheme.onSurface,
    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
    cursorColor = MaterialTheme.colorScheme.primary,
    errorCursorColor = MaterialTheme.colorScheme.error,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    errorBorderColor = MaterialTheme.colorScheme.error,
    focusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    errorLabelColor = MaterialTheme.colorScheme.error,
    focusedPlaceholderColor = MaterialTheme.colorScheme.outline,
    unfocusedPlaceholderColor = MaterialTheme.colorScheme.outline,
)

/** 更新时间（epoch 毫秒）格式化为本地 yyyy-MM-dd HH:mm */
internal fun formatUpdatedAt(epochMillis: Long): String =
    LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), ZoneId.systemDefault())
        .format(UPDATED_AT_FORMAT)

/** 读取系统文件选择器返回的显示名（OpenableColumns.DISPLAY_NAME），取不到返回 null */
private fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? =
    runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }