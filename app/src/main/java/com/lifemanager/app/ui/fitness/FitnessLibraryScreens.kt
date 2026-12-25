package com.lifemanager.app.ui.fitness

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import com.lifemanager.app.data.fitness.Exercise
import com.lifemanager.app.data.fitness.FitnessRepository
import com.lifemanager.app.data.fitness.exerciseNameKey
import com.lifemanager.app.ui.components.AppButton
import com.lifemanager.app.ui.components.EmptyState
import com.lifemanager.app.ui.components.Footnote
import com.lifemanager.app.ui.components.PageContainer
import com.lifemanager.app.ui.components.PageHeader
import com.lifemanager.app.ui.components.SectionCard
import com.lifemanager.app.ui.components.SubPageScaffold
import com.lifemanager.app.ui.components.frostedGlass
import com.lifemanager.app.ui.theme.Dimens
import kotlinx.coroutines.launch

/**
 * 动作库：列出所有动作卡片（图片、名字、备注，最多 2 行省略），每张卡片带「编辑」「删除」入口，
 * 底部「＋ 添加动作」。动作卡片上不显示重量 / 次数 / 组数（它们只是动作的默认值，存在动作里，
 * 添加到计划某天时自动带入）。删除动作的确认弹窗会说明「会同时把它从所有计划的安排里移除」。
 */
@Composable
internal fun ExerciseLibraryPage(
    repository: FitnessRepository,
    exercises: List<Exercise>,
    loaded: Boolean,
    onBack: () -> Unit,
    onAddExercise: () -> Unit,
    onEditExercise: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var deleteId by rememberSaveable { mutableStateOf(NO_ID) }

    SubPageScaffold(title = "动作库", onBack = onBack, modifier = modifier) { inner ->
        PageContainer(modifier = Modifier.padding(inner)) {
            PageHeader(
                title = "动作库",
                subtitle = "把常练的动作收在这里；图片和备注帮你认动作，默认数值在添加到计划某天时会自动带入。",
            )

            when {
                !loaded -> Unit
                exercises.isEmpty() -> EmptyState(
                    icon = Icons.Filled.Favorite,
                    title = "动作库还是空的",
                    hint = "点下面的「＋ 添加动作」，把常练的动作记下来。",
                )
                else -> {
                    exercises.forEach { exercise ->
                        key(exercise.id) {
                            ExerciseCard(
                                repository = repository,
                                exercise = exercise,
                                onEdit = { onEditExercise(exercise.id) },
                                onDelete = { deleteId = exercise.id },
                            )
                        }
                    }
                    Footnote("点「编辑」可以改名字、图片、备注和默认数值；删除动作会同时把它从所有计划的安排里移除。")
                }
            }

            AppButton(text = "＋ 添加动作", onClick = onAddExercise)
        }
    }

    val deleting = exercises.firstOrNull { it.id == deleteId }
    if (deleting != null) {
        FitnessGlassDialog(onDismissRequest = { deleteId = NO_ID }) {
            Text(text = "删除动作", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "确定删除「${deleting.name}」吗？会同时把它从所有计划的安排里移除，删除后无法恢复。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FitnessGlassDialogActions(
                confirmText = "删除",
                confirmEnabled = true,
                onDismiss = { deleteId = NO_ID },
                onConfirm = {
                    val target = deleting
                    deleteId = NO_ID
                    scope.launch { repository.deleteExercise(target.id) }
                },
            )
        }
    }
}

/** 动作库里的一张动作卡片：缩略图 + 名字 + 备注（最多 2 行）+ 编辑 / 删除入口 */
@Composable
private fun ExerciseCard(
    repository: FitnessRepository,
    exercise: Exercise,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    SectionCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = Dimens.gapXs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.gapMd),
        ) {
            ExerciseThumb(repository = repository, fileName = exercise.imageFile)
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
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
        ) {
            SmallGlassButton(text = "编辑", onClick = onEdit)
            SmallGlassButton(
                text = "删除",
                onClick = onDelete,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 添加 / 编辑动作页（[exercise] 为 null 表示新增）：
 * 名称（必填、不能同名）、图片（选择 / 更换 + 预览 + 移除）、文字备注（多行）、
 * 默认数值（重量 kg / 次数 / 组数，都可留空）、底部「保存」。
 *
 * 图片选择后立刻压缩复制到 App 私有目录并预览；保存时随动作一起入库；
 * 没保存就返回会顺手删掉这次刚复制进来、还没入库的新图片（原图不动）。
 */
@Composable
internal fun ExerciseEditPage(
    repository: FitnessRepository,
    exercise: Exercise?,
    takenNameKeys: Set<String>,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isNew = exercise == null

    var name by rememberSaveable(exercise?.id) { mutableStateOf(exercise?.name ?: "") }
    var note by rememberSaveable(exercise?.id) { mutableStateOf(exercise?.note ?: "") }
    var weightText by rememberSaveable(exercise?.id) {
        mutableStateOf(exercise?.defaultWeightKg?.let(::formatWeightKg) ?: "")
    }
    var repsText by rememberSaveable(exercise?.id) {
        mutableStateOf(exercise?.defaultReps?.toString() ?: "")
    }
    var setsText by rememberSaveable(exercise?.id) {
        mutableStateOf(exercise?.defaultSets?.toString() ?: "")
    }
    // 空串表示「这次还没选新图」；选图成功后存新图片文件名
    var pickedImage by rememberSaveable(exercise?.id) { mutableStateOf("") }
    var removedImage by rememberSaveable(exercise?.id) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val savedFlag = remember(exercise?.id) { booleanArrayOf(false) }

    val originalImage = exercise?.imageFile
    val displayedImage = pickedImage.takeIf { it.isNotEmpty() }
        ?: if (removedImage) null else originalImage

    val trimmedName = name.trim()
    val duplicateName = trimmedName.isNotEmpty() &&
        exerciseNameKey(trimmedName) in takenNameKeys
    val weightValid = isWeightInputValid(weightText)
    val repsValid = isPositiveIntInputValid(repsText)
    val setsValid = isPositiveIntInputValid(setsText)
    val canSave = trimmedName.isNotEmpty() && !duplicateName &&
        weightValid && repsValid && setsValid && !saving

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val imported = repository.importImage(uri)
                if (imported == null) {
                    Toast.makeText(context, "图片读取失败，请换一张试试", Toast.LENGTH_SHORT).show()
                } else {
                    val previous = pickedImage
                    pickedImage = imported
                    removedImage = false
                    if (previous.isNotEmpty() && previous != imported) {
                        repository.discardImage(previous)
                    }
                }
            }
        }
    }

    val removeImage: () -> Unit = {
        val previous = pickedImage
        pickedImage = ""
        if (previous.isNotEmpty()) {
            scope.launch { repository.discardImage(previous) }
        }
        if (originalImage != null) removedImage = true
    }

    // 返回：保存中先忽略；没保存就离开时，删掉本次刚复制进来还没入库的新图片
    val handleBack: () -> Unit = {
        if (!saving) {
            val pending = pickedImage
            if (pending.isNotEmpty() && !savedFlag[0]) {
                repository.discardImageNow(pending)
            }
            onBack()
        }
    }

    val save: () -> Unit = {
        if (canSave) {
            saving = true
            val target = exercise
            val cleanNote = note.trim().takeIf { it.isNotEmpty() }
            val weight = parseWeightKg(weightText)
            val reps = parsePositiveInt(repsText)
            val sets = parsePositiveInt(setsText)
            val picked = pickedImage.takeIf { it.isNotEmpty() }
            val shouldRemove = removedImage
            scope.launch {
                val result = runCatching {
                    if (target == null) {
                        repository.addExercise(
                            name = trimmedName,
                            note = cleanNote,
                            imageFile = picked,
                            defaultWeightKg = weight,
                            defaultSets = sets,
                            defaultReps = reps,
                        )
                    } else {
                        repository.updateExercise(
                            id = target.id,
                            name = trimmedName,
                            note = cleanNote,
                            defaultWeightKg = weight,
                            defaultSets = sets,
                            defaultReps = reps,
                        )
                        if (picked != null) {
                            repository.setExerciseImage(target.id, picked)
                        } else if (shouldRemove) {
                            repository.removeExerciseImage(target.id)
                        }
                    }
                    Unit
                }
                if (result.isSuccess) {
                    savedFlag[0] = true
                    saving = false
                    onSaved()
                } else {
                    saving = false
                    Toast.makeText(
                        context,
                        result.exceptionOrNull()?.message ?: "保存失败，请重试",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    SubPageScaffold(
        title = if (isNew) "添加动作" else "编辑动作",
        onBack = handleBack,
        modifier = modifier,
    ) { inner ->
        PageContainer(modifier = Modifier.padding(inner)) {
            PageHeader(
                title = if (isNew) "添加动作" else "编辑动作",
                subtitle = "名称必填；图片、备注和默认数值都可以先留空，之后随时再改。",
            )

            Column(verticalArrangement = Arrangement.spacedBy(Dimens.gapXs)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = duplicateName,
                    textStyle = MaterialTheme.typography.bodyLarge,
                    label = { Text("名称（必填）") },
                    placeholder = { Text("例如：杠铃卧推", style = MaterialTheme.typography.bodyLarge) },
                    colors = fitnessFieldColors(),
                )
                if (duplicateName) {
                    Text(
                        text = "已存在同名动作",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            Text(
                text = "图片（可选）",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val preview = rememberFitnessImage(
                repository = repository,
                fileName = displayedImage,
                maxEdgePx = FITNESS_PREVIEW_DECODE_EDGE_PX,
            )
            if (preview.bitmap != null) {
                Image(
                    bitmap = preview.bitmap,
                    contentDescription = "动作图片预览",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(Dimens.imagePreviewHeight)
                        .clip(MaterialTheme.shapes.medium),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(Dimens.imagePreviewHeight)
                        .frostedGlass(MaterialTheme.shapes.medium),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when {
                            displayedImage == null -> "还没有图片"
                            preview.loading -> "正在读取图片…"
                            else -> "图片无法显示，请重新选择"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
            ) {
                AppButton(
                    text = if (displayedImage != null) "更换图片" else "选择图片",
                    onClick = { imagePicker.launch(arrayOf("image/*")) },
                    enabled = !saving,
                    modifier = Modifier.weight(1f),
                )
                if (displayedImage != null) {
                    AppButton(
                        text = "移除图片",
                        onClick = removeImage,
                        enabled = !saving,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                enabled = !saving,
                textStyle = MaterialTheme.typography.bodyLarge,
                label = { Text("文字备注（可选）") },
                colors = fitnessFieldColors(),
            )

            Text(
                text = "默认数值（可留空，重量单位 kg）",
                style = MaterialTheme.typography.labelLarge,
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
                    enabled = !saving,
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
                    enabled = !saving,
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
                    enabled = !saving,
                    isError = !setsValid,
                    textStyle = MaterialTheme.typography.bodyLarge,
                    label = { Text("组数", maxLines = 1) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = fitnessFieldColors(),
                )
            }
            if (!weightValid || !repsValid || !setsValid) {
                Text(
                    text = "请输入有效数字：重量 ≥ 0（可小数），次数和组数为正整数。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            AppButton(
                text = if (saving) "保存中…" else "保存",
                enabled = canSave,
                onClick = save,
            )
            Footnote("默认数值不会显示在动作卡片上；把动作加到计划某天时会自动带入，修改这里也会同步更新各天里跟随默认值的安排（单独改过的天不受影响）。")
        }
    }
}

/** 收集除某个动作之外的所有动作名称归一化键，供编辑页做「同名动作」实时提示 */
internal fun takenExerciseNameKeys(exercises: List<Exercise>, excludeId: Long): Set<String> =
    exercises.asSequence()
        .filter { it.id != excludeId }
        .map { exerciseNameKey(it.name) }
        .toCollection(HashSet())