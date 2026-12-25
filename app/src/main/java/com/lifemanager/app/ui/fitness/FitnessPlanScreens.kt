package com.lifemanager.app.ui.fitness

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import com.lifemanager.app.data.fitness.Exercise
import com.lifemanager.app.data.fitness.FitnessRepository
import com.lifemanager.app.data.fitness.Plan
import com.lifemanager.app.data.fitness.PlanExercise
import com.lifemanager.app.ui.components.AppButton
import com.lifemanager.app.ui.components.EmptyState
import com.lifemanager.app.ui.components.Footnote
import com.lifemanager.app.ui.components.PageContainer
import com.lifemanager.app.ui.components.PageHeader
import com.lifemanager.app.ui.components.SectionCard
import com.lifemanager.app.ui.components.SubPageScaffold
import com.lifemanager.app.ui.components.ToggleRow
import com.lifemanager.app.ui.theme.Dimens
import kotlinx.coroutines.launch

/**
 * 计划详情：顶部横向可滚动的天数胶囊（第 1 天 … 第 N 天）+ 当天动作条目列表 +
 * 底部「＋ 添加动作到第 X 天」按钮。整页包在 SubPageScaffold 里，左上角返回由脚手架统一提供。
 *
 * 性能约定：列表行是扁平内容（缩略图 + 文字 + 小操作按钮，不再逐行叠液态玻璃），
 * 整页只由外层 SectionCard 画一张玻璃；每行用条目 id 做 key。
 */
@Composable
internal fun PlanDetailPage(
    repository: FitnessRepository,
    plan: Plan,
    exercises: List<Exercise>,
    dayIndex: Int,
    onSelectDay: (Int) -> Unit,
    onBack: () -> Unit,
    onAddExercise: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var entries by remember(plan.id, dayIndex) { mutableStateOf(emptyList<PlanExercise>()) }
    LaunchedEffect(repository, plan.id, dayIndex) {
        repository.setsFor(plan.id, dayIndex).collect { list -> entries = list }
    }
    val exerciseById = remember(exercises) { exercises.associateBy { it.id } }
    var editingEntryId by rememberSaveable { mutableStateOf(NO_ID) }
    var removingEntryId by rememberSaveable { mutableStateOf(NO_ID) }

    SubPageScaffold(title = plan.name, onBack = onBack, modifier = modifier) { inner ->
        PageContainer(modifier = Modifier.padding(inner)) {
            PageHeader(
                title = plan.name,
                subtitle = "循环 ${plan.cycleDays} 天 · 第 $dayIndex 天 · ${entries.size} 个动作",
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
            ) {
                for (day in 1..plan.cycleDays) {
                    key(day) {
                        DayChip(
                            dayIndex = day,
                            selected = day == dayIndex,
                            onClick = { onSelectDay(day) },
                        )
                    }
                }
            }

            if (entries.isEmpty()) {
                EmptyState(
                    icon = Icons.Filled.Favorite,
                    title = "第 $dayIndex 天还没有动作",
                    hint = "点下面的「＋ 添加动作到第 $dayIndex 天」，从动作库里选一个。",
                )
            } else {
                SectionCard(title = "第 $dayIndex 天 · ${entries.size} 个动作") {
                    entries.forEachIndexed { index, entry ->
                        key(entry.id) {
                            PlanEntryRow(
                                repository = repository,
                                entry = entry,
                                exercise = exerciseById[entry.exerciseId],
                                onEdit = { editingEntryId = entry.id },
                                onRemove = { removingEntryId = entry.id },
                            )
                        }
                        if (index != entries.lastIndex) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                thickness = Dimens.glassBorderWidth,
                            )
                        }
                    }
                }
            }

            AppButton(
                text = "＋ 添加动作到第 $dayIndex 天",
                onClick = onAddExercise,
            )
            Footnote("同一天里同一个动作只能放一次，不同天可以重复安排；编辑某天数值并开启「同时设为默认」时，动作默认值和其他天里跟随默认值的同一动作会一起更新，单独改过的天不受影响。")
        }
    }

    val editingEntry = entries.firstOrNull { it.id == editingEntryId }
    if (editingEntry != null) {
        EditPlanEntryDialog(
            entry = editingEntry,
            exerciseName = exerciseById[editingEntry.exerciseId]?.name ?: "已删除的动作",
            dayIndex = dayIndex,
            onDismiss = { editingEntryId = NO_ID },
            onConfirm = { weightKg, sets, reps, applyToDefault ->
                editingEntryId = NO_ID
                scope.launch {
                    repository.updatePlanExercise(
                        id = editingEntry.id,
                        weightKg = weightKg,
                        sets = sets,
                        reps = reps,
                        applyToDefault = applyToDefault,
                    )
                }
            },
        )
    }

    val removingEntry = entries.firstOrNull { it.id == removingEntryId }
    if (removingEntry != null) {
        val exerciseName = exerciseById[removingEntry.exerciseId]?.name ?: "已删除的动作"
        FitnessGlassDialog(onDismissRequest = { removingEntryId = NO_ID }) {
            Text(text = "移除动作", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "确定把「$exerciseName」从第 $dayIndex 天的安排里移除吗？只移除这一天的安排，动作库里的动作不受影响。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FitnessGlassDialogActions(
                confirmText = "移除",
                confirmEnabled = true,
                onDismiss = { removingEntryId = NO_ID },
                onConfirm = {
                    val target = removingEntry
                    removingEntryId = NO_ID
                    scope.launch { repository.removePlanExercise(target.id) }
                },
            )
        }
    }
}

/** 当天的一条动作安排：封面缩略图（带「＋N」多图角标，点开可看全部图片）+ 动作名 + 数值摘要 + 「编辑」「移除」小按钮（扁平内容，不单独叠玻璃） */
@Composable
private fun PlanEntryRow(
    repository: FitnessRepository,
    entry: PlanExercise,
    exercise: Exercise?,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    var showImages by rememberSaveable(entry.id) { mutableStateOf(false) }
    val images = exercise?.imageFiles.orEmpty()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Dimens.gapXs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.gapMd),
    ) {
        ExerciseThumb(
            repository = repository,
            fileName = exercise?.coverImageFile,
            moreCount = (images.size - 1).coerceAtLeast(0),
            modifier = if (images.isNotEmpty()) {
                Modifier.clickable { showImages = true }
            } else {
                Modifier
            },
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(Dimens.gapXs),
        ) {
            Text(
                text = exercise?.name ?: "已删除的动作",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val summary = formatEntrySummary(entry.weightKg, entry.reps, entry.sets)
            Text(
                text = if (entry.followDefault) summary else "$summary · 单独设置",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm)) {
                SmallGlassButton(text = "编辑", onClick = onEdit)
                SmallGlassButton(
                    text = "移除",
                    onClick = onRemove,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (showImages && images.isNotEmpty()) {
        ExerciseImagesDialog(
            repository = repository,
            title = "「${exercise?.name.orEmpty()}」的图片（${images.size} 张）",
            files = images,
            onDismiss = { showImages = false },
        )
    }
}

/**
 * 编辑某天条目数值的液态玻璃弹窗：重量 kg（可小数）/ 次数 / 组数 三个输入框（都可留空）+
 * 「同时设为该动作的默认值」开关（每次打开默认开启）。
 * 保存时：开启 → 同时写回动作默认值；关闭 → 只改这一天，动作默认值与其他天不变。
 */
@Composable
private fun EditPlanEntryDialog(
    entry: PlanExercise,
    exerciseName: String,
    dayIndex: Int,
    onDismiss: () -> Unit,
    onConfirm: (weightKg: Double?, sets: Int?, reps: Int?, applyToDefault: Boolean) -> Unit,
) {
    var weightText by rememberSaveable(entry.id) {
        mutableStateOf(entry.weightKg?.let(::formatWeightKg) ?: "")
    }
    var repsText by rememberSaveable(entry.id) { mutableStateOf(entry.reps?.toString() ?: "") }
    var setsText by rememberSaveable(entry.id) { mutableStateOf(entry.sets?.toString() ?: "") }
    // 跟随默认值的条目默认开启；之前关闭开关单独设置过的条目默认关闭，避免一打开就把别的天也改掉
    var applyToDefault by rememberSaveable(entry.id) { mutableStateOf(entry.followDefault) }

    val weightValid = isWeightInputValid(weightText)
    val repsValid = isPositiveIntInputValid(repsText)
    val setsValid = isPositiveIntInputValid(setsText)
    val allValid = weightValid && repsValid && setsValid

    FitnessGlassDialog(onDismissRequest = onDismiss) {
        Text(
            text = "编辑「$exerciseName」",
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "第 $dayIndex 天的数值（都可留空，重量单位 kg）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
        ) {
            OutlinedTextField(
                value = weightText,
                onValueChange = { weightText = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                isError = !weightValid,
                textStyle = MaterialTheme.typography.bodyLarge,
                label = { Text("重量", maxLines = 1) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                colors = fitnessFieldColors(),
            )
            OutlinedTextField(
                value = repsText,
                onValueChange = { repsText = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                isError = !repsValid,
                textStyle = MaterialTheme.typography.bodyLarge,
                label = { Text("次数", maxLines = 1) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = fitnessFieldColors(),
            )
            OutlinedTextField(
                value = setsText,
                onValueChange = { setsText = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                isError = !setsValid,
                textStyle = MaterialTheme.typography.bodyLarge,
                label = { Text("组数", maxLines = 1) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = fitnessFieldColors(),
            )
        }
        if (!allValid) {
            Text(
                text = "请输入有效数字：重量 ≥ 0（可小数），次数和组数为正整数。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        ToggleRow(
            label = "同时设为该动作的默认值",
            checked = applyToDefault,
            onCheckedChange = { applyToDefault = it },
        )
        Footnote("开启：这组数值会写回动作默认值，并同步更新该动作所有跟随默认值的已有安排（跨天、跨计划）；关闭：只改第 $dayIndex 天并标为「单独设置」，动作默认值和其他天都不变。")
        FitnessGlassDialogActions(
            confirmText = "保存",
            confirmEnabled = allValid,
            onDismiss = onDismiss,
            onConfirm = {
                onConfirm(
                    parseWeightKg(weightText),
                    parsePositiveInt(setsText),
                    parsePositiveInt(repsText),
                    applyToDefault,
                )
            },
        )
    }
}

/**
 * 动作选择器：展示动作库里的全部动作卡片（图片、名字、备注）。
 * 点卡片就把该动作加到 [dayIndex] 并回调 [onPicked] 返回计划详情当天（数值由仓库自动带入默认值）；
 * 如果该动作已经在当天，Toast 提示「这个动作已经在第 X 天了」且不重复添加。
 */
@Composable
internal fun ExercisePickerPage(
    repository: FitnessRepository,
    plan: Plan,
    dayIndex: Int,
    exercises: List<Exercise>,
    onBack: () -> Unit,
    onPicked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var dayEntries by remember(plan.id, dayIndex) { mutableStateOf(emptyList<PlanExercise>()) }
    LaunchedEffect(repository, plan.id, dayIndex) {
        repository.setsFor(plan.id, dayIndex).collect { list -> dayEntries = list }
    }
    val takenIds = remember(dayEntries) { dayEntries.mapTo(HashSet()) { it.exerciseId } }

    val pick: (Exercise) -> Unit = { exercise ->
        if (!busy) {
            if (exercise.id in takenIds) {
                Toast.makeText(context, "这个动作已经在第 $dayIndex 天了", Toast.LENGTH_SHORT).show()
            } else {
                busy = true
                scope.launch {
                    val result = runCatching { repository.addExerciseToDay(plan.id, dayIndex, exercise.id) }
                    busy = false
                    result.fold(
                        onSuccess = { onPicked() },
                        onFailure = { failure ->
                            Toast.makeText(
                                context,
                                failure.message ?: "添加失败，请重试",
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                    )
                }
            }
        }
    }

    SubPageScaffold(title = "选择动作", onBack = onBack, modifier = modifier) { inner ->
        PageContainer(modifier = Modifier.padding(inner)) {
            PageHeader(
                title = "选择动作",
                subtitle = "点一下动作，就把它加到「${plan.name}」第 $dayIndex 天，并自动带入它的默认数值。",
            )

            if (exercises.isEmpty()) {
                EmptyState(
                    icon = Icons.Filled.Favorite,
                    title = "动作库还是空的",
                    hint = "先去动作库添加动作：返回健身首页，点「动作库」把动作加进去，再回来安排到这一天。",
                )
            } else {
                exercises.forEach { exercise ->
                    key(exercise.id) {
                        PickerExerciseCard(
                            repository = repository,
                            exercise = exercise,
                            alreadyAdded = exercise.id in takenIds,
                            dayIndex = dayIndex,
                            onClick = { pick(exercise) },
                        )
                    }
                }
                Footnote("已经在第 $dayIndex 天的动作会标上「已安排」，再点不会重复添加；不同天可以添加同一个动作。")
            }
        }
    }
}

/** 选择器里的一张动作卡片：缩略图 + 名字 + 备注（最多 2 行）+ 已安排标记，整块内容可点 */
@Composable
private fun PickerExerciseCard(
    repository: FitnessRepository,
    exercise: Exercise,
    alreadyAdded: Boolean,
    dayIndex: Int,
    onClick: () -> Unit,
) {
    SectionCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = Dimens.gapXs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.gapMd),
        ) {
            ExerciseThumb(
                repository = repository,
                fileName = exercise.coverImageFile,
                moreCount = (exercise.imageFiles.size - 1).coerceAtLeast(0),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(Dimens.gapXs),
            ) {
                Text(
                    text = exercise.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!exercise.note.isNullOrBlank()) {
                    Text(
                        text = exercise.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (alreadyAdded) {
                    Text(
                        text = "已在第 $dayIndex 天",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
            }
        }
    }
}