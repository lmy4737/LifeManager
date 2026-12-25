package com.lifemanager.app.ui.fitness

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.text.style.TextOverflow
import com.lifemanager.app.data.fitness.FitnessImageStore
import com.lifemanager.app.data.fitness.FitnessRepository
import com.lifemanager.app.ui.components.frostedGlass
import com.lifemanager.app.ui.theme.Dimens

/** 缩略图解码的目标最长边（像素）：够 56dp 缩略图在 3x 屏上清晰，又不会把整张 1080 大图读进内存 */
private const val THUMB_DECODE_EDGE_PX = 256

/** 编辑页图片方格解码的目标最长边（像素）：方格约 100dp，中等采样兼顾清晰与内存 */
internal const val FITNESS_TILE_DECODE_EDGE_PX = 512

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
 * 动作缩略图（封面图）：有图时用 Dimens.thumbSize + clip(medium) + ContentScale.Crop 显示，
 * 没图（或图片丢失/损坏）时显示一个 Dimens.iconSize 的占位图标，保持行内对齐。
 * [moreCount] 大于 0 时在右下角叠一个「＋N」小角标，表示这个动作还有几张图片（点开可看全部）。
 */
@Composable
internal fun ExerciseThumb(
    repository: FitnessRepository,
    fileName: String?,
    modifier: Modifier = Modifier,
    moreCount: Int = 0,
) {
    val bitmap = rememberFitnessImage(
        repository = repository,
        fileName = fileName,
        maxEdgePx = THUMB_DECODE_EDGE_PX,
    ).bitmap
    Box(modifier = modifier.size(Dimens.thumbSize)) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(MaterialTheme.shapes.medium),
            )
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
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
        if (moreCount > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .frostedGlass(MaterialTheme.shapes.small)
                    .padding(horizontal = Dimens.gapXs),
            ) {
                Text(
                    text = "＋$moreCount",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 动作图片全屏查看浮层（液态玻璃铺满整屏）：
 * 顶部标题 + 「关闭」小按钮，中间横向滑动逐张查看全屏大图（ContentScale.Fit 完整显示、不裁剪），
 * 多张时底部显示「当前 / 总数」页码；点「关闭」或系统返回键退出。
 * 动作库卡片、计划当天条目行的缩略图点开查看该动作全部图片；编辑页点某张图从这张开始全屏查看。
 */
@Composable
internal fun ExerciseImageViewerDialog(
    repository: FitnessRepository,
    title: String,
    files: List<String>,
    initialPage: Int = 0,
    onDismiss: () -> Unit,
) {
    if (files.isEmpty()) return
    FitnessFullscreenGlassDialog(onDismissRequest = onDismiss) {
        val pagerState = rememberPagerState(
            initialPage = initialPage.coerceIn(0, files.lastIndex),
            pageCount = { files.size },
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = Dimens.gapMd, vertical = Dimens.gapSm),
            verticalArrangement = Arrangement.spacedBy(Dimens.gapSm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                SmallGlassButton(text = "关闭", onClick = onDismiss)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    val fileName = files[page]
                    val state = rememberFitnessImage(
                        repository = repository,
                        fileName = fileName,
                        maxEdgePx = FITNESS_PREVIEW_DECODE_EDGE_PX,
                    )
                    val bitmap = state.bitmap
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = "动作图片",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (state.loading) "正在读取图片…" else "图片无法显示",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (files.size > 1) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = Dimens.gapSm)
                            .frostedGlass(MaterialTheme.shapes.medium)
                            .padding(horizontal = Dimens.gapMd, vertical = Dimens.gapXs),
                    ) {
                        Text(
                            text = "${pagerState.currentPage + 1} / ${files.size}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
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