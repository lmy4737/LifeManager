package com.lifemanager.app.ui.log

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.lifemanager.app.data.log.LogRecord
import com.lifemanager.app.data.log.formatEjaculated
import com.lifemanager.app.data.log.formatStageCount
import com.lifemanager.app.data.log.formatStartedAtTime
import com.lifemanager.app.data.log.formatStimulusText
import com.lifemanager.app.data.log.formatTotalStrokes
import com.lifemanager.app.ui.components.Footnote
import com.lifemanager.app.ui.components.PageContainer
import com.lifemanager.app.ui.components.PageHeader
import com.lifemanager.app.ui.components.SectionCard
import com.lifemanager.app.ui.components.SubPageScaffold
import com.lifemanager.app.ui.theme.Dimens

/**
 * 对比页（SubPageScaffold 标题「对比」，返回回记录列表）：
 * 把选中的 2–4 条记录画在同一张折线图上（纵轴 = 下数，横轴 = 时间（分钟），每条记录一条线，点是它各阶段）。
 * 纯黑白灰不能用彩色：不同记录用「不同灰度 + 不同线型（实线 / 虚线 / 点线 / 点划线）+ 不同点形（圆 / 方 / 三角 / 菱形）」区分，
 * 图例与线型点形一一对应，图例主标题写清「开始日期时间 · 视觉刺激 · 中」，副标题带总下数等。
 * 各记录阶段数可以不同，按各自有的点画。
 */
@Composable
internal fun LogComparePage(
    records: List<LogRecord>,
    timeFormat24h: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val baseColor = MaterialTheme.colorScheme.onSurface

    SubPageScaffold(title = "对比", onBack = onBack, modifier = modifier) { inner ->
        PageContainer(modifier = Modifier.padding(inner)) {
            PageHeader(
                title = "对比",
                subtitle = if (records.isEmpty()) {
                    "没有可对比的记录。"
                } else {
                    "已选 ${records.size} 条记录画在同一张图上：纵轴是下数，横轴是时间（分钟）。"
                },
            )

            if (records.isEmpty()) {
                SectionCard {
                    Text(
                        text = "请返回列表重新勾选 2–4 条记录。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                return@PageContainer
            }

            SectionCard(title = "折线图") {
                LogLineChart(
                    seriesList = records.mapIndexed { index, record ->
                        val style = COMPARE_SERIES_STYLES[index % COMPARE_SERIES_STYLES.size]
                        LogChartSeries(
                            points = record.stages.map { ChartPoint(minute = it.endSec / 60, strokes = it.strokes) },
                            color = baseColor.copy(alpha = style.alpha),
                            pattern = style.pattern,
                            marker = style.marker,
                        )
                    },
                    showPointValues = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(Dimens.imagePreviewHeight + Dimens.gapXl),
                )
                Footnote("纵轴为下数，横轴为时间（分钟，刻度 5 / 10 / 15 / 20）；每条线是一条记录，阶段数不同时按各自有的点画。")
            }

            SectionCard(title = "图例（灰度 · 线型 · 点形）") {
                records.forEachIndexed { index, record ->
                    val style = COMPARE_SERIES_STYLES[index % COMPARE_SERIES_STYLES.size]
                    val session = record.session
                    LogLegendRow(
                        color = baseColor.copy(alpha = style.alpha),
                        pattern = style.pattern,
                        marker = style.marker,
                        label = "${formatStartedAtTime(session.startedAt, timeFormat24h)} · " +
                            formatStimulusText(session.stimulationType, session.stimulationLevel),
                        detail = "${formatTotalStrokes(session.totalStrokes)} · ${formatStageCount(session.stageCount)} · " +
                            formatEjaculated(session.ejaculated),
                    )
                }
            }
        }
    }
}