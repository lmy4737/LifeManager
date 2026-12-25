package com.lifemanager.app.ui.log

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import com.lifemanager.app.data.log.LOG_MAX_DURATION_SECONDS
import com.lifemanager.app.ui.theme.Dimens

/**
 * 模块内的折线图（纯 Compose Canvas + TextMeasurer 绘制，不引入新依赖、不用彩色）。
 *
 * 坐标约定：纵轴 = 下数；横轴 = 时间（分钟），固定 0–20 分钟（总时长上限 20 分钟），刻度 5 / 10 / 15 / 20。
 * 每个点按「该阶段结束时的累计有效秒数」定位（阶段长短由用户体感决定，可以落在任意秒数，所以横轴按秒换算），
 * 按顺序连线；只有一个点时只画点不连线；下数全为 0 时纵轴上限按 1 处理，正常画基线不会崩。
 *
 * 对比多条记录时用「不同灰度（[ChartSeriesStyle.alpha] 叠在主题色上）+ 不同线型 + 不同点形」区分，
 * 图例里的线段示例用同一个 [LogLegendSample] 绘制，保证图例与图上线型、点形一一对应。
 */

/** 折线线型：实线 / 虚线 / 点线 / 点划线 */
internal enum class ChartLinePattern { SOLID, DASHED, DOTTED, DASH_DOT }

/** 数据点形状：圆 / 方 / 三角 / 菱形 */
internal enum class ChartMarker { CIRCLE, SQUARE, TRIANGLE, DIAMOND }

/** 图上的一个数据点：横轴 [timeSec]（该阶段结束时的累计有效秒数），纵轴 [strokes]（该阶段下数） */
internal data class ChartPoint(
    val timeSec: Int,
    val strokes: Int,
)

/** 一条折线：数据点 + 颜色 + 线型 + 点形 */
internal data class LogChartSeries(
    val points: List<ChartPoint>,
    val color: Color,
    val pattern: ChartLinePattern,
    val marker: ChartMarker,
)

/** 对比页里第 i 条记录的样式：灰度透明度 + 线型 + 点形 */
internal data class ChartSeriesStyle(
    val alpha: Float,
    val pattern: ChartLinePattern,
    val marker: ChartMarker,
)

/** 对比页最多 4 条记录，对应 4 套「不同灰度 + 不同线型 + 不同点形」 */
internal val COMPARE_SERIES_STYLES: List<ChartSeriesStyle> = listOf(
    ChartSeriesStyle(alpha = 1f, pattern = ChartLinePattern.SOLID, marker = ChartMarker.CIRCLE),
    ChartSeriesStyle(alpha = 0.72f, pattern = ChartLinePattern.DASHED, marker = ChartMarker.SQUARE),
    ChartSeriesStyle(alpha = 0.52f, pattern = ChartLinePattern.DOTTED, marker = ChartMarker.TRIANGLE),
    ChartSeriesStyle(alpha = 0.4f, pattern = ChartLinePattern.DASH_DOT, marker = ChartMarker.DIAMOND),
)

/** 横轴固定 0–20 分钟（横轴按秒定位，上限 = 20 分钟 = [LOG_MAX_DURATION_SECONDS] 秒），刻度 5 / 10 / 15 / 20 分钟 */
private val CHART_X_TICK_MINUTES = listOf(5, 10, 15, 20)

/** 纵轴上限取整：把最大下数向上取整到 1 / 2 / 5 × 10^n，避免折线贴顶；全 0 时返回 1 */
internal fun niceChartAxisMax(maxValue: Int): Int {
    if (maxValue <= 0) return 1
    var magnitude = 1
    while (magnitude < 100_000_000 && maxValue / (magnitude * 10) >= 1) {
        magnitude *= 10
    }
    val normalized = maxValue.toDouble() / magnitude
    val nice = when {
        normalized <= 1.0 -> 1
        normalized <= 2.0 -> 2
        normalized <= 5.0 -> 5
        else -> 10
    }
    return nice * magnitude
}

/**
 * 折线图主体。
 * [showPointValues] 为 true 时在每个点上方标出下数值（详情页用）；对比页点多，不标数值，靠图例区分。
 */
@Composable
internal fun LogLineChart(
    seriesList: List<LogChartSeries>,
    showPointValues: Boolean,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val axisTextStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val pointTextStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurface)
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val axisColor = MaterialTheme.colorScheme.outline
    val markerFillColor = MaterialTheme.colorScheme.surface

    Canvas(modifier = modifier) {
        val plotLeft = Dimens.gapXl.toPx() * 2f
        val plotRight = size.width - Dimens.gapMd.toPx()
        val plotTop = Dimens.gapXl.toPx() + Dimens.gapXs.toPx()
        val plotBottom = size.height - Dimens.gapXl.toPx()
        val plotWidth = (plotRight - plotLeft).coerceAtLeast(1f)
        val plotHeight = (plotBottom - plotTop).coerceAtLeast(1f)
        val hairline = Dimens.glassBorderWidth.toPx()
        val lineWidth = (hairline * 2f).coerceAtLeast(2f)
        val markerRadius = Dimens.gapXs.toPx() * 1.15f

        val maxStrokes = seriesList.flatMap { it.points }.maxOfOrNull { it.strokes } ?: 0
        val axisMax = niceChartAxisMax(maxStrokes)

        fun xOf(timeSec: Int): Float =
            plotLeft + plotWidth * (timeSec.coerceIn(0, LOG_MAX_DURATION_SECONDS).toFloat() / LOG_MAX_DURATION_SECONDS.toFloat())
        fun yOf(strokes: Int): Float = plotBottom - plotHeight * (strokes.coerceAtLeast(0).toFloat() / axisMax)

        // 横向网格线 + 纵轴刻度（0 / 中间值 / 最大值）
        val yTicks = buildList {
            add(0)
            val mid = axisMax / 2
            if (mid in 1 until axisMax) add(mid)
            add(axisMax)
        }
        yTicks.forEach { value ->
            val y = yOf(value)
            drawLine(
                color = if (value == 0) axisColor else gridColor,
                start = Offset(plotLeft, y),
                end = Offset(plotRight, y),
                strokeWidth = hairline,
            )
            val layout = textMeasurer.measure(text = value.toString(), style = axisTextStyle)
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(
                    x = plotLeft - Dimens.gapSm.toPx() - layout.size.width,
                    y = y - layout.size.height / 2f,
                ),
            )
        }

        // 纵向网格线 + 横轴刻度 5 / 10 / 15 / 20 分钟（按分钟换算成秒定位）
        CHART_X_TICK_MINUTES.forEach { minute ->
            val x = xOf(minute * 60)
            drawLine(
                color = gridColor,
                start = Offset(x, plotTop),
                end = Offset(x, plotBottom),
                strokeWidth = hairline,
            )
            val layout = textMeasurer.measure(text = minute.toString(), style = axisTextStyle)
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(x = x - layout.size.width / 2f, y = plotBottom + Dimens.gapXs.toPx()),
            )
        }

        // 纵轴线
        drawLine(
            color = axisColor,
            start = Offset(plotLeft, plotTop),
            end = Offset(plotLeft, plotBottom),
            strokeWidth = hairline,
        )

        // 逐条折线：先连线，再画点，再标下数值
        seriesList.forEach { series ->
            val sorted = series.points.sortedBy { it.timeSec }
            if (sorted.size >= 2) {
                val path = Path()
                sorted.forEachIndexed { index, point ->
                    val x = xOf(point.timeSec)
                    val y = yOf(point.strokes)
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = series.color,
                    style = Stroke(
                        width = lineWidth,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                        pathEffect = dashEffectFor(series.pattern),
                    ),
                )
            }
            sorted.forEach { point ->
                val x = xOf(point.timeSec)
                val y = yOf(point.strokes)
                drawMarkerShape(
                    marker = series.marker,
                    color = series.color,
                    center = Offset(x, y),
                    radius = markerRadius,
                    fillColor = markerFillColor,
                    strokeWidth = lineWidth,
                )
                if (showPointValues) {
                    val layout = textMeasurer.measure(text = point.strokes.toString(), style = pointTextStyle)
                    val labelY = (y - markerRadius - Dimens.gapXs.toPx() - layout.size.height).coerceAtLeast(0f)
                    drawText(
                        textLayoutResult = layout,
                        topLeft = Offset(x = x - layout.size.width / 2f, y = labelY),
                    )
                }
            }
        }
    }
}

/** 图例左侧的线段 + 点形示例：和图上同一个线型、点形、颜色 */
@Composable
internal fun LogLegendSample(
    color: Color,
    pattern: ChartLinePattern,
    marker: ChartMarker,
    modifier: Modifier = Modifier,
) {
    val fillColor = MaterialTheme.colorScheme.surface
    Canvas(modifier = modifier) {
        val centerY = size.height / 2f
        val lineWidth = (Dimens.glassBorderWidth.toPx() * 2f).coerceAtLeast(2f)
        drawLine(
            color = color,
            start = Offset(size.width * 0.06f, centerY),
            end = Offset(size.width * 0.94f, centerY),
            strokeWidth = lineWidth,
            cap = StrokeCap.Round,
            pathEffect = dashEffectFor(pattern),
        )
        drawMarkerShape(
            marker = marker,
            color = color,
            center = Offset(size.width / 2f, centerY),
            radius = Dimens.gapXs.toPx() * 1.15f,
            fillColor = fillColor,
            strokeWidth = lineWidth,
        )
    }
}

/** 图例行：左侧线段点形示例 + 右侧两行文字（主标题 = 开始日期时间 · 刺激强度；副标题 = 总下数等） */
@Composable
internal fun LogLegendRow(
    color: Color,
    pattern: ChartLinePattern,
    marker: ChartMarker,
    label: String,
    detail: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = Dimens.gapXs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.gapMd),
    ) {
        LogLegendSample(
            color = color,
            pattern = pattern,
            marker = marker,
            modifier = Modifier.size(width = Dimens.thumbSize, height = Dimens.iconSize),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(Dimens.gapXs),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 线型 → 虚线效果（长度单位取 Dimens.gapXs，随屏幕密度缩放） */
private fun DrawScope.dashEffectFor(pattern: ChartLinePattern): PathEffect? {
    val unit = Dimens.gapXs.toPx()
    return when (pattern) {
        ChartLinePattern.SOLID -> null
        ChartLinePattern.DASHED -> PathEffect.dashPathEffect(floatArrayOf(unit * 2f, unit * 1.5f), 0f)
        ChartLinePattern.DOTTED -> PathEffect.dashPathEffect(floatArrayOf(unit * 0.5f, unit * 1.1f), 0f)
        ChartLinePattern.DASH_DOT -> PathEffect.dashPathEffect(
            floatArrayOf(unit * 2.6f, unit * 1f, unit * 0.6f, unit * 1f),
            0f,
        )
    }
}

/** 按点形画数据点：内部用卡片底色填充 + 主题灰度描边，叠线时也能看清 */
private fun DrawScope.drawMarkerShape(
    marker: ChartMarker,
    color: Color,
    center: Offset,
    radius: Float,
    fillColor: Color,
    strokeWidth: Float,
) {
    when (marker) {
        ChartMarker.CIRCLE -> {
            drawCircle(color = fillColor, radius = radius, center = center)
            drawCircle(color = color, radius = radius, center = center, style = Stroke(width = strokeWidth))
        }
        ChartMarker.SQUARE -> {
            val topLeft = Offset(center.x - radius, center.y - radius)
            val side = Size(radius * 2f, radius * 2f)
            drawRect(color = fillColor, topLeft = topLeft, size = side)
            drawRect(color = color, topLeft = topLeft, size = side, style = Stroke(width = strokeWidth))
        }
        ChartMarker.TRIANGLE -> {
            val path = Path().apply {
                moveTo(center.x, center.y - radius * 1.2f)
                lineTo(center.x + radius, center.y + radius * 0.85f)
                lineTo(center.x - radius, center.y + radius * 0.85f)
                close()
            }
            drawPath(path = path, color = fillColor)
            drawPath(path = path, color = color, style = Stroke(width = strokeWidth, join = StrokeJoin.Round))
        }
        ChartMarker.DIAMOND -> {
            val path = Path().apply {
                moveTo(center.x, center.y - radius * 1.25f)
                lineTo(center.x + radius * 1.25f, center.y)
                lineTo(center.x, center.y + radius * 1.25f)
                lineTo(center.x - radius * 1.25f, center.y)
                close()
            }
            drawPath(path = path, color = fillColor)
            drawPath(path = path, color = color, style = Stroke(width = strokeWidth, join = StrokeJoin.Round))
        }
    }
}