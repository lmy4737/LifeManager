package com.lifemanager.app.ui.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lifemanager.app.data.today.TodoTask
import com.lifemanager.app.data.today.TodayRepository
import com.lifemanager.app.ui.components.AppButton
import com.lifemanager.app.ui.components.EmptyState
import com.lifemanager.app.ui.components.Footnote
import com.lifemanager.app.ui.components.PageContainer
import com.lifemanager.app.ui.components.PageHeader
import com.lifemanager.app.ui.components.SectionCard
import com.lifemanager.app.ui.components.SubPageScaffold
import com.lifemanager.app.ui.components.frostedGlass
import com.lifemanager.app.ui.theme.Dimens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val HEADER_DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA)
private val COMPLETED_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/**
 * 今日待办：独立子界面（顶部玻璃胶囊栏与转场统一由母会话的 LifeManagerApp + SubPageScaffold 处理，本页不碰路由）。
 *
 * 只展示本地今天（LocalDate.now()）的待办：
 * - 进入页面、从后台回到前台（ON_RESUME）、页面停留跨过本地零点 时，都会重取当前日期并物理删除更早的记录；
 * - 不保留历史、不提供切日期、不自动顺延。
 */
@Composable
fun TodayScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val repository = remember(context) { TodayRepository(context) }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    var today by remember { mutableStateOf(LocalDate.now()) }
    var tasks by remember { mutableStateOf(emptyList<TodoTask>()) }
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var pendingDeleteId by rememberSaveable { mutableStateOf(NO_TASK) }

    // 切日期时先物理清理更早的记录，再让列表流切到新的一天
    suspend fun refreshToday() {
        val now = LocalDate.now()
        repository.purgeBefore(now)
        today = now
    }

    // 收集今天列表：新增/勾选/删除/跨天清理后自动重新发射
    LaunchedEffect(repository, today) {
        repository.tasksOf(today).collect { list -> tasks = list }
    }

    // 每次进入页面：重取本地日期并清理昨天及更早的记录
    LaunchedEffect(repository) {
        refreshToday()
    }

    // 从后台切回前台（含首次进入时 Lifecycle 同步派发的 ON_RESUME）：重取本地日期并清理
    DisposableEffect(lifecycleOwner, repository) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch { refreshToday() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 停留跨过本地 00:00：计算到下一个本地零点的毫秒数并等待，到点后刷新日期并清理，无需重启 App
    LaunchedEffect(repository, today) {
        while (true) {
            val now = LocalDateTime.now()
            val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay()
            val waitMs = Duration.between(now, nextMidnight).toMillis()
            delay(waitMs.coerceAtLeast(1L))
            val newDay = LocalDate.now()
            if (newDay != today) {
                repository.purgeBefore(newDay)
                today = newDay
            }
        }
    }

    SubPageScaffold(title = "今日待办", onBack = onBack, modifier = modifier) { innerPadding ->
        PageContainer(modifier = Modifier.padding(innerPadding)) {
            PageHeader(
                title = "今日待办",
                subtitle = "${today.format(HEADER_DATE_FORMAT)} · 只装今天的事，过零点自动清空。",
            )

            AppButton(text = "＋ 添加待办", onClick = { showAddDialog = true })

            if (tasks.isEmpty()) {
                EmptyState(
                    icon = Icons.Filled.CheckCircle,
                    title = "今天还没有待办",
                    hint = "点上面的「＋ 添加待办」，记下今天第一件要做的事。",
                )
            } else {
                val unfinished = tasks.count { !it.done }
                SectionCard(title = "今天 · $unfinished 项未完成 / 共 ${tasks.size} 项") {
                    tasks.forEach { task ->
                        TodoRow(
                            task = task,
                            onCheckedChange = { checked ->
                                scope.launch { repository.setDone(task.id, checked) }
                            },
                            onDeleteClick = { pendingDeleteId = task.id },
                        )
                    }
                }
                Footnote("未完成在上、已完成在下；到了第二天零点，前一天的任务会被自动清空。")
            }
        }
    }

    if (showAddDialog) {
        AddTaskDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { title, note ->
                showAddDialog = false
                scope.launch { repository.addTask(title = title, note = note, date = today) }
            },
        )
    }

    val deletingTask = tasks.firstOrNull { it.id == pendingDeleteId }
    if (deletingTask != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteId = NO_TASK },
            shape = MaterialTheme.shapes.large,
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(text = "删除待办", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = "确定删除「${deletingTask.title}」吗？删除后无法恢复。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteId = NO_TASK
                        scope.launch { repository.deleteTask(deletingTask.id) }
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = NO_TASK }) { Text("取消") }
            },
        )
    }
}

/** 一条待办：勾选框 + 标题（完成划线置灰、可带备注与完成时间）+ 删除入口 */
@Composable
private fun TodoRow(
    task: TodoTask,
    onCheckedChange: (Boolean) -> Unit,
    onDeleteClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .frostedGlass(MaterialTheme.shapes.medium)
            .padding(horizontal = Dimens.gapXs, vertical = Dimens.gapXs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = task.done,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(
                checkedColor = MaterialTheme.colorScheme.primary,
                uncheckedColor = MaterialTheme.colorScheme.outline,
                checkmarkColor = MaterialTheme.colorScheme.onPrimary,
            ),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = Dimens.gapXs),
            verticalArrangement = Arrangement.spacedBy(Dimens.gapXs),
        ) {
            Text(
                text = task.title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    textDecoration = if (task.done) TextDecoration.LineThrough else null,
                ),
                color = if (task.done) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (!task.note.isNullOrBlank()) {
                Text(
                    text = task.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (task.done && task.completedAt != null) {
                Text(
                    text = "完成于 ${formatCompletedTime(task.completedAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }
        IconButton(onClick = onDeleteClick) {
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = "删除待办",
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(Dimens.iconSize),
            )
        }
    }
}

/** 新增待办弹窗：标题必填、备注可选；只用 AlertDialog，不新增页面与路由 */
@Composable
private fun AddTaskDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String?) -> Unit,
) {
    var title by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    val trimmedTitle = title.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(text = "添加待办", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.gapSm)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("标题（必填）") },
                    singleLine = true,
                    colors = outlinedFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（可选）") },
                    minLines = 2,
                    colors = outlinedFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(trimmedTitle, note.trim().takeIf { it.isNotEmpty() })
                },
                enabled = trimmedTitle.isNotEmpty(),
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun outlinedFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = MaterialTheme.colorScheme.onSurface,
    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
    cursorColor = MaterialTheme.colorScheme.primary,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    focusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** 完成时间（epoch 毫秒）格式化为本地 HH:mm */
private fun formatCompletedTime(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.systemDefault())
        .toLocalTime()
        .format(COMPLETED_TIME_FORMAT)

private const val NO_TASK = -1L