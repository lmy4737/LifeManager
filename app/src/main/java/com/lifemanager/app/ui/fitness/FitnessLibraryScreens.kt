package com.lifemanager.app.ui.fitness

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.saveable.listSaver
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
                subtitle = "把常练的动作收在这里；每个动作最多 ${FitnessRepository.MAX_EXERCISE_IMAGES} 张图片，搭配备注帮你认动作，默认数值在添加到计划某天时会自动带入。",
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
                    Footnote("点「编辑」可以改名字、图片、备注和默认数值；点动作缩略图可以查看它的全部图片；删除动作会同时把它从所有计划的安排里移除。")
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

/** 动作库里的一张动作卡片：封面缩略图（带「＋N」多图角标，点开可看全部图片）+ 名字 + 备注（最多 2 行）+ 编辑 / 删除入口 */
@Composable
private fun ExerciseCard(
    repository: FitnessRepository,
    exercise: Exercise,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var showImages by rememberSaveable { mutableStateOf(false) }
    val images = exercise.imageFiles
    SectionCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = Dimens.gapXs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.gapMd),
        ) {
            ExerciseThumb(
                repository = repository,
                fileName = exercise.coverImageFile,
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
    if (showImages && images.isNotEmpty()) {
        ExerciseImageViewerDialog(
            repository = repository,
            title = "「${exercise.name}」的图片",
            files = images,
            onDismiss = { showImages = false },
        )
    }
}

/**
 * 添加 / 编辑动作页（[exercise] 为 null 表示新增）：
 * 名称（必填、不能同名）、图片（最多 [FitnessRepository.MAX_EXERCISE_IMAGES] 张：方格缩略图 +「＋ 添加图片」、
 * 点图放大预览、单张可移除）、文字备注（多行）、默认数值（重量 kg / 次数 / 组数，都可留空）、底部「保存」。
 *
 * 图片选择后立刻压缩复制到 App 私有目录并进入预览列表；保存时随动作一起入库（编辑时按最终列表重写图片记录，
 * 已移除的旧图文件由仓库在保存成功后删除）；
 * 没保存就返回会顺手删掉这次刚复制进来、还没入库的新图片（原图不动）；编辑途中移除已入库的旧图但最后没保存，
 * 旧图文件原样保留、数据库记录也不变。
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
    val originalImages = exercise?.imageFiles ?: emptyList()
    // 当前编辑中的图片列表（已入库的旧图 + 本次新选的图，按展示顺序）
    var images by rememberSaveable(
        exercise?.id,
        stateSaver = listSaver<List<String>, String>(
            save = { it.toList() },
            restore = { it.toList() },
        ),
    ) { mutableStateOf(originalImages) }
    // 正在放大预览的图片文件名（空串表示没有打开预览）
    var previewFile by rememberSaveable(exercise?.id) { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    // 正在把相册里选中的多张图片压缩导入（导入期间禁用保存 / 返回 / 再选图）
    var importing by remember { mutableStateOf(false) }
    val savedFlag = remember(exercise?.id) { booleanArrayOf(false) }
    // 本次刚复制进来、还没入库的新图片：保存失败或没保存就返回时要清掉
    val pendingImages = images.filter { it !in originalImages }

    val trimmedName = name.trim()
    val duplicateName = trimmedName.isNotEmpty() &&
        exerciseNameKey(trimmedName) in takenNameKeys
    val weightValid = isWeightInputValid(weightText)
    val repsValid = isPositiveIntInputValid(repsText)
    val setsValid = isPositiveIntInputValid(setsText)
    val canSave = trimmedName.isNotEmpty() && !duplicateName &&
        weightValid && repsValid && setsValid && !saving && !importing

    // 系统相册多选：一次最多选 MAX 张（剩余位置不足时只保留先选的几张，多余的提示并忽略）
    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(FitnessRepository.MAX_EXERCISE_IMAGES)
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                importing = true
                try {
                    val remaining = (FitnessRepository.MAX_EXERCISE_IMAGES - images.size).coerceAtLeast(0)
                    val picked = uris.take(remaining)
                    val imported = ArrayList<String>(picked.size)
                    var failed = 0
                    for (uri in picked) {
                        val name = repository.importImage(uri)
                        if (name == null) failed++ else imported += name
                    }
                    if (imported.isNotEmpty()) {
                        images = images + imported
                    }
                    val skipped = uris.size - picked.size
                    when {
                        picked.isEmpty() -> Toast.makeText(
                            context,
                            "最多添加 ${FitnessRepository.MAX_EXERCISE_IMAGES} 张图片",
                            Toast.LENGTH_SHORT,
                        ).show()
                        failed == 0 && skipped == 0 -> Unit
                        skipped > 0 && failed == 0 -> Toast.makeText(
                            context,
                            "最多 ${FitnessRepository.MAX_EXERCISE_IMAGES} 张图片，已保留先选的 ${imported.size} 张",
                            Toast.LENGTH_SHORT,
                        ).show()
                        imported.isEmpty() -> Toast.makeText(
                            context,
                            "图片读取失败，请换一张试试",
                            Toast.LENGTH_SHORT,
                        ).show()
                        skipped > 0 -> Toast.makeText(
                            context,
                            "有 $failed 张读取失败、$skipped 张超出上限，已添加 ${imported.size} 张",
                            Toast.LENGTH_SHORT,
                        ).show()
                        else -> Toast.makeText(
                            context,
                            "有 $failed 张图片读取失败，已添加 ${imported.size} 张",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                } finally {
                    importing = false
                }
            }
        }
    }
    val launchImagePicker: () -> Unit = {
        imagePicker.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    val removeImage: (String) -> Unit = { file ->
        if (!saving && !importing) {
            images = images.filterNot { it == file }
            if (previewFile == file) previewFile = ""
            // 本次刚选的新图还没入库，移除时直接删掉；已入库的旧图等保存成功后再由仓库删
            if (file !in originalImages) {
                scope.launch { repository.discardImage(file) }
            }
        }
    }

    // 返回：保存或导入图片中先忽略；没保存就离开时，删掉本次刚复制进来还没入库的新图片
    val handleBack: () -> Unit = {
        if (!saving && !importing) {
            if (!savedFlag[0]) {
                pendingImages.forEach { repository.discardImageNow(it) }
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
            val finalImages = images
            scope.launch {
                val result = runCatching {
                    if (target == null) {
                        repository.addExercise(
                            name = trimmedName,
                            note = cleanNote,
                            imageFiles = finalImages,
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
                        if (finalImages != originalImages) {
                            repository.setExerciseImages(target.id, finalImages)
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
                subtitle = "名称必填；图片（最多 ${FitnessRepository.MAX_EXERCISE_IMAGES} 张）、备注和默认数值都可以先留空，之后随时再改。",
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
                text = "图片（可选，最多 ${FitnessRepository.MAX_EXERCISE_IMAGES} 张，可一次多选，点图片全屏查看）",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val imageActionEnabled = !saving && !importing
            if (images.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(Dimens.imagePreviewHeight)
                        .frostedGlass(MaterialTheme.shapes.medium)
                        .clickable(enabled = imageActionEnabled, onClick = launchImagePicker),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (importing) "正在导入图片…" else "＋ 添加图片",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
                ) {
                    images.forEach { file ->
                        key(file) {
                            ExerciseImageEditTile(
                                repository = repository,
                                fileName = file,
                                enabled = imageActionEnabled,
                                onPreview = { previewFile = file },
                                onRemove = { removeImage(file) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (images.size < FitnessRepository.MAX_EXERCISE_IMAGES) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .frostedGlass(MaterialTheme.shapes.medium)
                                .clickable(enabled = imageActionEnabled, onClick = launchImagePicker),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (importing) "导入中…" else "＋ 添加图片",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                            )
                        }
                    }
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

    val previewIndex = images.indexOf(previewFile)
    if (previewFile.isNotEmpty() && previewIndex >= 0) {
        ExerciseImageViewerDialog(
            repository = repository,
            title = "动作图片",
            files = images,
            initialPage = previewIndex,
            onDismiss = { previewFile = "" },
        )
    }
}

/**
 * 编辑页里的一张已选图片方格：正方形（随所在 Row 的 weight 等比），缩略图裁切填满、点图放大预览；
 * 右下角叠一个「移除」小按钮；读取中或图片损坏时显示占位文案。
 */
@Composable
private fun ExerciseImageEditTile(
    repository: FitnessRepository,
    fileName: String,
    enabled: Boolean,
    onPreview: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val preview = rememberFitnessImage(
        repository = repository,
        fileName = fileName,
        maxEdgePx = FITNESS_TILE_DECODE_EDGE_PX,
    )
    Box(modifier = modifier.aspectRatio(1f)) {
        if (preview.bitmap != null) {
            Image(
                bitmap = preview.bitmap,
                contentDescription = "动作图片",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(enabled = enabled, onClick = onPreview),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .frostedGlass(MaterialTheme.shapes.medium)
                    .clickable(enabled = enabled, onClick = onPreview),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (preview.loading) "读取中…" else "无法显示",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        SmallGlassButton(
            text = "移除",
            onClick = onRemove,
            enabled = enabled,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(Dimens.gapXs),
        )
    }
}

/** 收集除某个动作之外的所有动作名称归一化键，供编辑页做「同名动作」实时提示 */
internal fun takenExerciseNameKeys(exercises: List<Exercise>, excludeId: Long): Set<String> =
    exercises.asSequence()
        .filter { it.id != excludeId }
        .map { exerciseNameKey(it.name) }
        .toCollection(HashSet())