package com.lifemanager.app.ui.log

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import com.lifemanager.app.data.log.EndReason
import com.lifemanager.app.data.log.LogRecord
import com.lifemanager.app.data.log.formatDurationText
import com.lifemanager.app.data.log.formatEjaculated
import com.lifemanager.app.data.log.formatStageCount
import com.lifemanager.app.data.log.formatStartedAtTime
import com.lifemanager.app.data.log.formatStimulusLevel
import com.lifemanager.app.data.log.formatTotalStrokes
import com.lifemanager.app.ui.components.EmptyState
import com.lifemanager.app.ui.components.Footnote
import com.lifemanager.app.ui.components.PageContainer
import com.lifemanager.app.ui.components.PageHeader
import com.lifemanager.app.ui.components.SubPageScaffold
import com.lifemanager.app.ui.components.frostedGlass
import com.lifemanager.app.ui.components.glassPlateIfCustomBackground
import com.lifemanager.app.ui.components.liquidGlass
import com.lifemanager.app.ui.theme.Dimens

/** 对比功能至少选几条 / 最多选几条 */
internal const val LOG_COMPARE_MIN = 2
internal const val LOG_COMPARE_MAX = 4

/** 多选里的选中记录 id 序列化（逗号分隔，rememberSaveable 用） */
internal fun parseLogIdList(raw: String): List<Long> =
    if (raw.isBlank()) emptyList() else raw.split(",").mapNotNull { it.toLongOrNull() }

/**
 * 自慰记录列表页（SubPageScaffold 标题「自慰记录」，返回回开始页）：
 * - 按开始时间倒序显示全部记录，卡片像游戏战绩卡片：开始时间、时长、刺激强度（低/中/高）、阶段数、射没射、总下数
 * - 紧接 PageHeader 的右对齐一行放「对比」「统计」小胶囊入口（不改 SubPageScaffold）
 * - 点「对比」进入多选模式：每条记录可勾选（选中用高亮边框 + 勾选框区分，纯灰度），
 *   选 2–4 条后点「开始对比」进对比页；超过 4 条弹提示；「取消多选」回普通列表
 * - 普通模式下点卡片进记录详情页
 */
@Composable
internal fun LogRecordsPage(
    records: List<LogRecord>,
    loaded: Boolean,
    timeFormat24h: Boolean,
    onBack: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenDetail: (Long) -> Unit,
    onOpenCompare: (List<Long>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var multiSelect by rememberSaveable { mutableStateOf(false) }
    var selectedKey by rememberSaveable { mutableStateOf("") }
    val selectedIds = remember(selectedKey) { parseLogIdList(selectedKey) }

    fun toggleSelection(id: Long) {
        val current = parseLogIdList(selectedKey)
        selectedKey = when {
            id in current -> current.filterNot { it == id }.joinToString(",")
            current.size >= LOG_COMPARE_MAX -> {
                Toast.makeText(context, "最多只能选 $LOG_COMPARE_MAX 条记录", Toast.LENGTH_SHORT).show()
                return
            }
            else -> (current + id).joinToString(",")
        }
    }

    SubPageScaffold(
        title = "自慰记录",
        onBack = {
            if (multiSelect) {
                multiSelect = false
                selectedKey = ""
            } else {
                onBack()
            }
        },
        modifier = modifier,
    ) { inner ->
        PageContainer(modifier = Modifier.padding(inner)) {
            PageHeader(
                title = "自慰记录",
                subtitle = "按开始时间倒序，最近的在最上面；点卡片看详情和折线图。",
            )

            if (multiSelect) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "已选 ${selectedIds.size} / $LOG_COMPARE_MAX",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.glassPlateIfCustomBackground(
                                shape = MaterialTheme.shapes.medium,
                                horizontalPadding = Dimens.gapMd,
                                verticalPadding = Dimens.gapSm,
                            ),
                        )
                    }
                    LogSmallButton(
                        text = "取消多选",
                        onClick = {
                            multiSelect = false
                            selectedKey = ""
                        },
                    )
                    LogSmallButton(
                        text = "开始对比",
                        enabled = selectedIds.size >= LOG_COMPARE_MIN,
                        onClick = {
                            val ordered = records.filter { it.id in selectedIds }.map { it.id }
                            onOpenCompare(ordered)
                        },
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LogSmallButton(
                        text = "对比",
                        onClick = {
                            multiSelect = true
                            selectedKey = ""
                        },
                    )
                    LogSmallButton(text = "统计", onClick = onOpenStats)
                }
            }

            when {
                !loaded -> Unit
                records.isEmpty() -> EmptyState(
                    icon = Icons.Filled.Lock,
                    title = "还没有记录",
                    hint = "在「记录」首页点「开始自慰」，完成后会保存在这里。",
                )
                else -> {
                    if (multiSelect) {
                        Footnote("点卡片勾选或取消，选够 $LOG_COMPARE_MIN–$LOG_COMPARE_MAX 条后点「开始对比」。")
                    }
                    records.forEach { record ->
                        key(record.id) {
                            LogRecordCard(
                                record = record,
                                timeFormat24h = timeFormat24h,
                                multiSelect = multiSelect,
                                selected = record.id in selectedIds,
                                onClick = {
                                    if (multiSelect) toggleSelection(record.id) else onOpenDetail(record.id)
                                },
                            )
                        }
                    }
                    if (!multiSelect) {
                        Footnote("时长按实际有效计时时间显示；开始时间跟随设置的 12 / 24 小时制。")
                    }
                }
            }
        }
    }
}

/**
 * 一条记录的战绩卡片：纯黑白灰、液态玻璃。
 * 顶部：开始时间 + 刺激强度（低/中/高）胶囊；中间三格：时长 / 阶段数 / 结果；底部：总下数 +（到点自动结束标注）。
 * 多选模式下左侧显示勾选框，选中时卡片外圈加粗高亮边框（纯灰度）。
 */
@Composable
private fun LogRecordCard(
    record: LogRecord,
    timeFormat24h: Boolean,
    multiSelect: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = MaterialTheme.shapes.large
    val session = record.session
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .liquidGlass(shape)
            .then(
                if (selected) {
                    Modifier.border(
                        BorderStroke(Dimens.glassBorderWidth * 2, MaterialTheme.colorScheme.primary),
                        shape,
                    )
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick)
            .padding(Dimens.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Dimens.gapMd),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
        ) {
            if (multiSelect) {
                Checkbox(checked = selected, onCheckedChange = null)
            }
            Text(
                text = formatStartedAtTime(session.startedAt, timeFormat24h),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            StimulusBadge(
                text = formatStimulusLevel(session.stimulationLevel),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
        ) {
            ScoreCell(label = "时长", value = formatDurationText(session.durationSec), modifier = Modifier.weight(1f))
            ScoreCell(label = "阶段数", value = formatStageCount(session.stageCount), modifier = Modifier.weight(1f))
            ScoreCell(label = "结果", value = formatEjaculated(session.ejaculated), modifier = Modifier.weight(1f))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
        ) {
            Text(
                text = formatTotalStrokes(session.totalStrokes),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (session.endReason == EndReason.TIME_LIMIT) {
                Text(
                    text = "20 分钟到点自动结束",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.outline,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** 战绩卡片里的一格数据：上面数值、下面标签（轻玻璃小格） */
@Composable
private fun ScoreCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .frostedGlass(MaterialTheme.shapes.medium)
            .padding(horizontal = Dimens.gapSm, vertical = Dimens.gapMd),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.gapXs),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
            maxLines = 1,
        )
    }
}