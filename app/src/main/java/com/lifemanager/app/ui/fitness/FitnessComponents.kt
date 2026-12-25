package com.lifemanager.app.ui.fitness

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import com.lifemanager.app.data.fitness.FitnessImageStore
import com.lifemanager.app.data.fitness.FitnessRepository
import com.lifemanager.app.ui.components.frostedGlass
import com.lifemanager.app.ui.theme.Dimens

/** 缩略图解码的目标最长边（像素）：够 56dp 缩略图在 3x 屏上清晰，又不会把整张 1080 大图读进内存 */
private const val THUMB_DECODE_EDGE_PX = 256

/** 编辑页预览解码的目标最长边（像素） */
internal const val FITNESS_PREVIEW_DECODE_EDGE_PX = FitnessImageStore.MAX_EDGE_PX

/** 健身模块输入框配色：颜色全部取自 MaterialTheme.colorScheme，容器透明以叠在液态玻璃上 */
@Composable
internal fun fitnessFieldColors() = OutlinedTextFieldDefaults.colors(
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
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    disabledContainerColor = Color.Transparent,
)

/** 模块内小操作按钮：轻玻璃胶囊 + 点击（编辑 / 删除 / 步进器的 − ＋ / 天数胶囊未选中态等复用同一套令牌） */
@Composable
internal fun SmallGlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color? = null,
) {
    val textColor = tint ?: MaterialTheme.colorScheme.primary
    Box(
        modifier = modifier
            .frostedGlass(MaterialTheme.shapes.medium)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = Dimens.gapMd, vertical = Dimens.gapXs),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = textColor.copy(alpha = if (enabled) 1f else 0.4f),
            maxLines = 1,
        )
    }
}

/** 图片加载结果：解码完成前 loading 为 true，完成后 bitmap 为解码结果（失败/无图为 null） */
internal data class FitnessImageUiState(
    val loading: Boolean,
    val bitmap: ImageBitmap?,
)

/**
 * 把图片文件名异步解码成 [FitnessImageUiState]（IO 线程按 [maxEdgePx] 采样，避免主线程解码卡顿和大图 OOM）。
 * 文件名为空、文件丢失或解码失败时 bitmap 为 null，由调用方显示占位图标或提示文案。
 */
@Composable
internal fun rememberFitnessImage(
    repository: FitnessRepository,
    fileName: String?,
    maxEdgePx: Int,
): FitnessImageUiState {
    val file = remember(repository, fileName) { repository.imageFile(fileName) }
    val path = file?.absolutePath
    val stamp = if (file != null && file.isFile) file.lastModified() else -1L
    val state = produceState<FitnessImageUiState>(
        initialValue = FitnessImageUiState(loading = fileName != null, bitmap = null),
        path,
        stamp,
        maxEdgePx,
    ) {
        value = FitnessImageUiState(loading = true, bitmap = null)
        val target = file
        val decoded = if (target != null && target.isFile) {
            FitnessImageStore.decodeFile(target, maxEdgePx)?.asImageBitmap()
        } else {
            null
        }
        value = FitnessImageUiState(loading = false, bitmap = decoded)
    }
    return state.value
}

/**
 * 动作缩略图：有图时用 Dimens.thumbSize + clip(medium) + ContentScale.Crop 显示，
 * 没图（或图片丢失/损坏）时显示一个 Dimens.iconSize 的占位图标，保持行内对齐。
 */
@Composable
internal fun ExerciseThumb(
    repository: FitnessRepository,
    fileName: String?,
    modifier: Modifier = Modifier,
) {
    val bitmap = rememberFitnessImage(
        repository = repository,
        fileName = fileName,
        maxEdgePx = THUMB_DECODE_EDGE_PX,
    ).bitmap
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(Dimens.thumbSize)
                .clip(MaterialTheme.shapes.medium),
        )
    } else {
        Box(
            modifier = modifier.size(Dimens.thumbSize),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Favorite,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(Dimens.iconSize),
            )
        }
    }
}

/** 循环天数步进器：− / 「X 天」 / ＋，范围锁在 1..14 天 */
@Composable
internal fun CycleDaysStepper(
    days: Int,
    onDaysChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
    ) {
        SmallGlassButton(
            text = "−",
            enabled = days > FitnessRepository.MIN_CYCLE_DAYS,
            onClick = {
                onDaysChange((days - 1).coerceAtLeast(FitnessRepository.MIN_CYCLE_DAYS))
            },
        )
        Text(
            text = "$days 天",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        SmallGlassButton(
            text = "＋",
            enabled = days < FitnessRepository.MAX_CYCLE_DAYS,
            onClick = {
                onDaysChange((days + 1).coerceAtMost(FitnessRepository.MAX_CYCLE_DAYS))
            },
        )
    }
}

/** 计划详情顶部的天数胶囊：选中态用主色实底 + onPrimary 文字，未选中态用 frostedGlass 胶囊 */
@Composable
internal fun DayChip(
    dayIndex: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = MaterialTheme.shapes.medium
    val chipModifier = if (selected) {
        Modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick)
    } else {
        Modifier
            .frostedGlass(shape)
            .clickable(onClick = onClick)
    }
    Box(
        modifier = chipModifier.padding(horizontal = Dimens.gapMd, vertical = Dimens.gapSm),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "第 $dayIndex 天",
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
        )
    }
}