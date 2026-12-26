package com.lifemanager.app.ui.log

import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.lifemanager.app.data.log.LogRecord
import com.lifemanager.app.data.log.LogRepository
import com.lifemanager.app.data.settings.SettingsRepository

/** LogScreen 内部页面状态（全部页内用 when 切换，不新增路由、不自造转场动画） */
private const val PAGE_START = 0
private const val PAGE_TIMER = 1
private const val PAGE_RECORDS = 2
private const val PAGE_STATS = 3
private const val PAGE_DETAIL = 4
private const val PAGE_COMPARE = 5

/**
 * 私密时长记录（log）模块入口，签名与路由由母会话的 LifeManagerApp 接通（保持 `onBack, modifier` 不变）。
 *
 * 页面层级（除开始页按用户要求极简外，其余页面都是 SubPageScaffold + PageContainer + PageHeader）：
 * - 开始页（极简：大圆按钮「开始自慰」+ 右上角「自慰记录」入口）
 * - 计时页：开始后进入，流程结束保存成功 → 回开始页并提示「已保存」
 * - 自慰记录列表页 → 统计页 / 记录详情页 / 对比页（返回都回列表）
 * - 记录列表页返回 → 开始页；开始页返回 → 母界面
 *
 * 数据流：全部记录（含阶段）在这里一次收集，子页面直接用现成列表；
 * 12/24 小时制只读设置里的 time_format_24h，不改设置。
 */
@Composable
fun LogScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // 保存成功/失败提示统一投递到主线程，避免协程切回线程不确定时 Toast 抛异常
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val repository = remember(context) { LogRepository.shared(context) }
    val settings = remember(context) { SettingsRepository(context) }
    val timeFormat24h by settings.timeFormat24h.collectAsState(initial = true)

    var records by remember { mutableStateOf(emptyList<LogRecord>()) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(repository) {
        repository.sessions.collect { list ->
            records = list
            loaded = true
        }
    }

    var page by rememberSaveable { mutableStateOf(PAGE_START) }
    var activeRecordId by rememberSaveable { mutableStateOf(0L) }
    var compareKey by rememberSaveable { mutableStateOf("") }

    when (page) {
        PAGE_TIMER -> LogTimerPage(
            repository = repository,
            onSaved = {
                page = PAGE_START
                mainHandler.post {
                    Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
                }
            },
            modifier = modifier,
        )

        PAGE_RECORDS -> LogRecordsPage(
            records = records,
            loaded = loaded,
            timeFormat24h = timeFormat24h,
            onBack = { page = PAGE_START },
            onOpenStats = { page = PAGE_STATS },
            onOpenDetail = { id ->
                activeRecordId = id
                page = PAGE_DETAIL
            },
            onOpenCompare = { ids ->
                compareKey = ids.joinToString(",")
                page = PAGE_COMPARE
            },
            modifier = modifier,
        )

        PAGE_STATS -> LogStatsPage(
            records = records,
            onBack = { page = PAGE_RECORDS },
            modifier = modifier,
        )

        PAGE_DETAIL -> {
            val record = records.firstOrNull { it.id == activeRecordId }
            LogDetailPage(
                record = record,
                timeFormat24h = timeFormat24h,
                onBack = { page = PAGE_RECORDS },
                modifier = modifier,
            )
        }

        PAGE_COMPARE -> {
            val ids = remember(compareKey) { parseLogIdList(compareKey) }
            val selected = remember(records, ids) { records.filter { it.id in ids } }
            LogComparePage(
                records = selected,
                timeFormat24h = timeFormat24h,
                onBack = { page = PAGE_RECORDS },
                modifier = modifier,
            )
        }

        else -> LogStartPage(
            onBack = onBack,
            onOpenRecords = { page = PAGE_RECORDS },
            onStartTimer = { page = PAGE_TIMER },
            modifier = modifier,
        )
    }
}