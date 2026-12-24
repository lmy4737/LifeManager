package com.lifemanager.app.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lifemanager.app.data.settings.SettingsRepository
import com.lifemanager.app.data.today.TodayRepository
import com.lifemanager.app.data.today.TodoTask
import com.lifemanager.app.ui.components.AppButton
import com.lifemanager.app.ui.components.EmptyState
import com.lifemanager.app.ui.components.Footnote
import com.lifemanager.app.ui.components.LocalGlassAlpha
import com.lifemanager.app.ui.components.PageContainer
import com.lifemanager.app.ui.components.PageHeader
import com.lifemanager.app.ui.components.SectionCard
import com.lifemanager.app.ui.components.SubPageScaffold
import com.lifemanager.app.ui.components.liquidGlass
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
 *
 * 性能约定：列表行是扁平内容（不再逐行叠玻璃层），只由外层 SectionCard 画一张液态玻璃，
 * 行用 id 做 key、回调保持稳定引用，勾选/删除/开关弹窗时未变化的行直接跳过重组。
 */
@Composable
fun TodayScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val repository = remember(context) { TodayRepository.shared(context) }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    var today by remember { mutableStateOf(LocalDate.now()) }
    var tasks by remember { mutableStateOf(emptyList<TodoTask>()) }
    var loaded by remember { mutableStateOf(false) }
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var pendingDeleteId by rememberSaveable { mutableStateOf(NO_TASK) }

    // 稳定回调：不随每次重组新建，配合 key(task.id) 让未变化的行可被 Compose 跳过
    val toggleDone: (Long, Boolean) -> Unit = remember(repository, scope) {
        { id, done ->
            // 先改本地列表让勾选立刻有视觉反馈，再异步落库；
            // 数据库回流后的列表与本地一致时 State 按结构相等去重，不会再触发一次重组
            val now = System.currentTimeMillis()
            tasks = tasks
                .map { task ->
                    if (task.id != id) {
                        task
                    } else {
                        task.copy(
                            done = done,
                            completedAt = if (done) task.completedAt ?: now else null,
                        )
                    }
                }
                .sortedForDisplay()
            scope.launch { repository.setDone(id, done) }
            Unit
        }
    }
    val requestDelete = remember { { id: Long -> pendingDeleteId = id; Unit } }
    val dismissAddDialog = remember { { showAddDialog = false; Unit } }
    val confirmAddTask: (String, String?) -> Unit = remember(repository, scope, today) {
        { title, note ->
            showAddDialog = false
            scope.launch { repository.addTask(title = title, note = note, date = today) }
            Unit
        }
    }
    val clearPendingDelete = remember { { pendingDeleteId = NO_TASK; Unit } }

    // 切日期时先物理清理更早的记录，再让列表流切到新的一天（日期没变时 State 不触发重组）
    suspend fun refreshToday() {
        val now = LocalDate.now()
        repository.purgeBefore(now)
        if (now != today) {
            tasks = emptyList()
            loaded = false
            today = now
        }
    }

    // 收集今天列表：新增/勾选/删除/跨天清理后自动重新发射
    LaunchedEffect(repository, today) {
        repository.tasksOf(today).collect { list ->
            tasks = list
            loaded = true
        }
    }

    // 每次进入页面：重取本地日期并清理昨天及更早的记录
    LaunchedEffect(repository) {
        refreshToday()
    }

    // 从后台切回前台：重取本地日期并清理。
    // 首次挂载时 Lifecycle 会同步补发一次 ON_RESUME，已由上面的 LaunchedEffect 处理，这里跳过以免进页做两次清理。
    val skipFirstResume = remember { booleanArrayOf(true) }
    DisposableEffect(lifecycleOwner, repository) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (skipFirstResume[0]) {
                    skipFirstResume[0] = false
                } else {
                    scope.launch { refreshToday() }
                }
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
                tasks = emptyList()
                loaded = false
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

            if (!loaded) {
                // 首次读库期间先留白，避免「空状态」闪一下再跳到列表、进入转场中多一次布局
            } else if (tasks.isEmpty()) {
                EmptyState(
                    icon = Icons.Filled.CheckCircle,
                    title = "今天还没有待办",
                    hint = "点上面的「＋ 添加待办」，记下今天第一件要做的事。",
                )
            } else {
                val unfinished = tasks.count { !it.done }
                SectionCard(title = "今天 · $unfinished 项未完成 / 共 ${tasks.size} 项") {
                    tasks.forEachIndexed { index, task ->
                        key(task.id) {
                            TodoRow(
                                task = task,
                                onCheckedChange = toggleDone,
                                onDeleteClick = requestDelete,
                            )
                        }
                        if (index != tasks.lastIndex) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                thickness = Dimens.glassBorderWidth,
                            )
                        }
                    }
                }
                Footnote("未完成在上、已完成在下；到了第二天零点，前一天的任务会被自动清空。")
            }
        }
    }

    if (showAddDialog) {
        AddTaskDialog(
            onDismiss = dismissAddDialog,
            onConfirm = confirmAddTask,
        )
    }

    val deletingTask = tasks.firstOrNull { it.id == pendingDeleteId }
    if (deletingTask != null) {
        DeleteTaskDialog(
            title = deletingTask.title,
            onDismiss = clearPendingDelete,
            onConfirm = {
                clearPendingDelete()
                // 先本地移除让列表立刻消失，再异步物理删除
                tasks = tasks.filterNot { it.id == deletingTask.id }
                scope.launch { repository.deleteTask(deletingTask.id) }
            },
        )
    }
}

/**
 * 弹窗玻璃表面：先用一层可读性底板挡住下层页面的文字，再叠全站同款的 Modifier.liquidGlass。
 *
 * 普通卡片背后只有 AppBackground 的柔和灰阶光斑，半透明玻璃就够看；
 * 但弹窗背后是带文字的页面，纯半透明玻璃会把文字透上来导致看不清。
 * 底板不透明度随 LocalGlassAlpha 线性同步（0.82~0.94），液态玻璃层本身仍严格按设置里的玻璃不透明度绘制，
 * 所以拖设置滑杆时弹窗和卡片、顶栏一起变透/变实，同时保证滑杆拉到最低时弹窗里的字也看得清。
 */
@Composable
private fun Modifier.glassDialogSurface(shape: Shape): Modifier {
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
private fun GlassDialog(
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
                .glassDialogSurface(MaterialTheme.shapes.large)
                .padding(Dimens.cardPadding),
            verticalArrangement = Arrangement.spacedBy(Dimens.gapMd),
            content = content,
        )
    }
}

/** 弹窗底部一对胶囊按钮：取消 / 确认（确认可禁用） */
@Composable
private fun GlassDialogActions(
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

/** 一条待办：勾选框 + 标题（完成划线置灰、可带备注与完成时间）+ 删除入口（扁平内容，不单独画玻璃） */
@Composable
private fun TodoRow(
    task: TodoTask,
    onCheckedChange: (Long, Boolean) -> Unit,
    onDeleteClick: (Long) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Dimens.gapXs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = task.done,
            onCheckedChange = { checked -> onCheckedChange(task.id, checked) },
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
            )
            if (!task.note.isNullOrBlank()) {
                Text(
                    text = task.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
        IconButton(onClick = { onDeleteClick(task.id) }) {
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = "删除待办",
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(Dimens.iconSize),
            )
        }
    }
}

/** 新增待办弹窗（液态玻璃）：标题必填、备注可选；只用弹窗，不新增页面与路由 */
@Composable
private fun AddTaskDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String?) -> Unit,
) {
    var title by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    val trimmedTitle = title.trim()

    GlassDialog(onDismissRequest = onDismiss) {
        Text(text = "添加待办", style = MaterialTheme.typography.titleLarge)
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
        GlassDialogActions(
            confirmText = "保存",
            confirmEnabled = trimmedTitle.isNotEmpty(),
            onDismiss = onDismiss,
            onConfirm = { onConfirm(trimmedTitle, note.trim().takeIf { it.isNotEmpty() }) },
        )
    }
}

/** 删除确认弹窗（液态玻璃） */
@Composable
private fun DeleteTaskDialog(
    title: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    GlassDialog(onDismissRequest = onDismiss) {
        Text(text = "删除待办", style = MaterialTheme.typography.titleLarge)
        Text(
            text = "确定删除「$title」吗？删除后无法恢复。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        GlassDialogActions(
            confirmText = "删除",
            confirmEnabled = true,
            onDismiss = onDismiss,
            onConfirm = onConfirm,
        )
    }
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
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    disabledContainerColor = Color.Transparent,
)

/** 与 TodayRepository 的 SQL 排序保持一致：未完成在上（新建在前）、已完成在下（最近完成在前） */
private fun List<TodoTask>.sortedForDisplay(): List<TodoTask> = sortedWith(
    compareBy<TodoTask> { it.done }
        .thenByDescending { if (it.done) (it.completedAt ?: 0L) else it.createdAt }
        .thenByDescending { it.id }
)

/** 完成时间（epoch 毫秒）格式化为本地 HH:mm */
private fun formatCompletedTime(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.systemDefault())
        .toLocalTime()
        .format(COMPLETED_TIME_FORMAT)

private const val NO_TASK = -1L