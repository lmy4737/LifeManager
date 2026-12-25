package com.lifemanager.app.ui.log

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.lifemanager.app.data.log.EndReason
import com.lifemanager.app.data.log.LogRecord
import com.lifemanager.app.data.log.LogStage
import com.lifemanager.app.data.log.formatDurationText
import com.lifemanager.app.data.log.formatEjaculated
import com.lifemanager.app.data.log.formatStageCount
import com.lifemanager.app.data.log.formatStageRangeText
import com.lifemanager.app.data.log.formatStartedAtTime
import com.lifemanager.app.data.log.formatStimulusLevel
import com.lifemanager.app.ui.components.Footnote
import com.lifemanager.app.ui.components.PageContainer
import com.lifemanager.app.ui.components.PageHeader
import com.lifemanager.app.ui.components.SectionCard
import com.lifemanager.app.ui.components.SubPageScaffold
import com.lifemanager.app.ui.theme.Dimens

/**
 * 记录详情页（SubPageScaffold 标题「记录详情」，返回回记录列表）：
 * - 内容区左上角标题先醒目标出本次刺激强度（如「刺激强度 · 中」），副标题是开始时间
 * - 概览卡片：开始时间、时长、阶段数、是否射精、总下数（以及结束方式）
 * - 折线图：纵轴 = 下数，横轴 = 时间（分钟），每个阶段在其结束时（累计秒数）一个点并按顺序连线，
 *   每个点标出下数值；只有一个阶段时只画一个点；下数全 0 时画基线不崩
 * - 图下方逐个阶段列出：第 N 阶段、累计时间与本阶段用时、下数
 */
@Composable
internal fun LogDetailPage(
    record: LogRecord?,
    timeFormat24h: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SubPageScaffold(title = "记录详情", onBack = onBack, modifier = modifier) { inner ->
        PageContainer(modifier = Modifier.padding(inner)) {
            if (record == null) {
                PageHeader(title = "记录详情", subtitle = "没有找到这条记录。")
                SectionCard {
                    Text(
                        text = "这条记录可能不存在或已被移走，请返回列表重新选择。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                return@PageContainer
            }

            val session = record.session
            val levelText = formatStimulusLevel(session.stimulationLevel)
            val startedText = formatStartedAtTime(session.startedAt, timeFormat24h)

            PageHeader(
                title = levelText,
                subtitle = startedText,
            )

            SectionCard(title = "本次概览") {
                LogInfoRow(label = "开始时间", value = startedText)
                LogInfoRow(label = "时长", value = formatDurationText(session.durationSec))
                LogInfoRow(label = "阶段数", value = formatStageCount(session.stageCount))
                LogInfoRow(label = "是否射精", value = formatEjaculated(session.ejaculated))
                LogInfoRow(label = "总下数", value = "${session.totalStrokes} 下")
                LogInfoRow(
                    label = "结束方式",
                    value = if (session.endReason == EndReason.TIME_LIMIT) "20 分钟到点自动结束" else "主动结束",
                )
            }

            SectionCard(title = "阶段下数折线图") {
                LogLineChart(
                    seriesList = listOf(
                        LogChartSeries(
                            points = record.stages.map { ChartPoint(timeSec = it.endSec, strokes = it.strokes) },
                            color = MaterialTheme.colorScheme.primary,
                            pattern = ChartLinePattern.SOLID,
                            marker = ChartMarker.CIRCLE,
                        ),
                    ),
                    showPointValues = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(Dimens.imagePreviewHeight + Dimens.gapXl),
                )
                Footnote("纵轴为下数，横轴为时间（分钟）；每个点是该阶段结束时的累计时间与这一阶段的下数，点上方标出下数值。")
            }

            SectionCard(title = "各阶段") {
                record.stages.forEachIndexed { index, stage ->
                    StageRow(
                        stage = stage,
                        startSec = if (index == 0) 0 else record.stages[index - 1].endSec,
                    )
                    if (index != record.stages.lastIndex) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            thickness = Dimens.glassBorderWidth,
                        )
                    }
                }
            }
        }
    }
}

/** 单个阶段一行：第 N 阶段 + 「累计 05:00 · 本阶段 5 分钟」 + 下数 */
@Composable
private fun StageRow(stage: LogStage, startSec: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Dimens.gapXs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(Dimens.gapXs),
        ) {
            Text(
                text = "第 ${stage.stageIndex} 阶段",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = formatStageRangeText(startSec, stage.endSec),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = "${stage.strokes} 下",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}