package com.lifemanager.app.ui.log

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.lifemanager.app.data.log.LogCountStat
import com.lifemanager.app.data.log.LogRecord
import com.lifemanager.app.data.log.computeLogStats
import com.lifemanager.app.ui.components.Footnote
import com.lifemanager.app.ui.components.PageContainer
import com.lifemanager.app.ui.components.PageHeader
import com.lifemanager.app.ui.components.SectionCard
import com.lifemanager.app.ui.components.SubPageScaffold
import com.lifemanager.app.ui.components.frostedGlass
import com.lifemanager.app.ui.theme.Dimens

/**
 * 统计页（SubPageScaffold 标题「统计」，返回回记录列表）：
 * 显示近一周 / 近一月 / 近一年三个范围各自的自慰次数、射精次数（射了次数）。
 * 口径见 [computeLogStats]：按本机时区自然日计算、含今天，按记录 startedAt 归属日期；无数据显示 0。
 */
@Composable
internal fun LogStatsPage(
    records: List<LogRecord>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val stats = remember(records) { computeLogStats(records) }

    SubPageScaffold(title = "统计", onBack = onBack, modifier = modifier) { inner ->
        PageContainer(modifier = Modifier.padding(inner)) {
            PageHeader(
                title = "统计",
                subtitle = "按本机时区的自然日计算，包含今天；按每次记录的开始时间归属日期。",
            )
            StatRangeCard(
                title = "近一周",
                rangeHint = "今天及之前 6 天（共 7 天）",
                stat = stats.week,
            )
            StatRangeCard(
                title = "近一月",
                rangeHint = "今天及之前 29 天（共 30 天）",
                stat = stats.month,
            )
            StatRangeCard(
                title = "近一年",
                rangeHint = "今天及之前 364 天（共 365 天）",
                stat = stats.year,
            )
            Footnote("自慰次数 = 范围内开始的记录条数；射精次数 = 其中「射了」的条数。没有记录时显示 0。")
        }
    }
}

/** 一个统计范围：自慰次数 + 射精次数两格数字 */
@Composable
private fun StatRangeCard(
    title: String,
    rangeHint: String,
    stat: LogCountStat,
) {
    SectionCard(title = title) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
        ) {
            StatNumberCell(
                label = "自慰次数",
                value = "${stat.count} 次",
                modifier = Modifier.weight(1f),
            )
            StatNumberCell(
                label = "射精次数",
                value = "${stat.ejaculatedCount} 次",
                modifier = Modifier.weight(1f),
            )
        }
        Footnote(rangeHint)
    }
}

/** 统计数字格：大号数字 + 说明标签（轻玻璃小格） */
@Composable
private fun StatNumberCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .frostedGlass(MaterialTheme.shapes.medium)
            .padding(horizontal = Dimens.gapSm, vertical = Dimens.gapLg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.gapXs),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.outline,
            maxLines = 1,
        )
    }
}