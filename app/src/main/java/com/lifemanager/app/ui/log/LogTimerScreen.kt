package com.lifemanager.app.ui.log

import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lifemanager.app.data.log.LOG_MAX_STROKES_DIGITS
import com.lifemanager.app.data.log.LogRecordedStage
import com.lifemanager.app.data.log.LogRepository
import com.lifemanager.app.data.log.LogTimerPhase
import com.lifemanager.app.data.log.LogTimerState
import com.lifemanager.app.data.log.StimulusLevel
import com.lifemanager.app.data.log.formatTimerText
import com.lifemanager.app.data.log.parseStrokes
import com.lifemanager.app.data.log.sanitizeStrokesInput
import com.lifemanager.app.ui.components.AppButton
import com.lifemanager.app.ui.components.Footnote
import com.lifemanager.app.ui.components.GlassDialog
import com.lifemanager.app.ui.components.PageContainer
import com.lifemanager.app.ui.components.PageHeader
import com.lifemanager.app.ui.components.SectionCard
import com.lifemanager.app.ui.components.SubPageScaffold
import com.lifemanager.app.ui.theme.Dimens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 计时页状态在页面销毁重建（如旋转屏幕）时的保存器；用「endSec:strokes」逗号串保存已记录阶段 */
private val LogTimerStateSaver = listSaver<LogTimerState, Any>(
    save = { state ->
        listOf(
            state.phase.name,
            state.activeMillis,
            state.runStartRealtime,
            state.startedAtWall,
            state.recordedStages.joinToString(",") { "${it.endSec}:${it.strokes}" },
        )
    },
    restore = { saved ->
        val stagesText = saved[4] as String
        val stages = if (stagesText.isEmpty()) {
            emptyList()
        } else {
            stagesText.split(",").map { item ->
                val parts = item.split(":")
                LogRecordedStage(endSec = parts[0].toInt(), strokes = parts[1].toInt())
            }
        }
        LogTimerState(
            phase = LogTimerPhase.valueOf(saved[0] as String),
            activeMillis = saved[1] as Long,
            runStartRealtime = saved[2] as Long,
            startedAtWall = saved[3] as Long,
            recordedStages = stages,
        )
    },
)

/**
 * 计时页（开始自慰）：大号 mm:ss 每秒跳动 + 「第 N 阶段」提示（下面再小字显示本阶段已计时长）。
 *
 * 计时规则（纯逻辑状态机 [LogTimerState]，时间只认 SystemClock.elapsedRealtime() 的真实流逝，不累加）：
 * - 不按固定时间提醒：阶段由用户按体感自己划分。想进入下一阶段时点「继续」→ 弹液态玻璃弹窗填写
 *   「第 N 阶段插的下数」（计时暂停）→ 点「继续」记下这一阶段（结束秒数 = 累计整秒）并立刻开始下一阶段；
 *   填写框点「返回」不记录、回到计时继续
 * - 点「结束本次」→ 结束表单（外界刺激强度 低/中/高、本阶段下数、是否射精 射了/没射），
 *   填全才能点「完成」；非强制的结束表单可点「返回」回到计时
 * - 到 20:00 直接强制结束：停在 20:00，进入结束表单（不可返回、不可关闭，只能填完保存）
 * - 计时中按返回（左上角箭头 / 系统返回键）→「本次正在进行中」（继续计时 / 结束本次）
 * - 所有弹窗打开期间计时暂停，关闭后从暂停处继续；离开页面时恢复屏幕常亮设置
 * - 只在点「完成」保存成功时才写库并回到主页；保存失败会提示并留在表单，不丢数据
 */
@Composable
internal fun LogTimerPage(
    repository: LogRepository,
    onSaved: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var timerState by rememberSaveable(stateSaver = LogTimerStateSaver) {
        mutableStateOf(LogTimerState().start(SystemClock.elapsedRealtime(), System.currentTimeMillis()))
    }
    // 只用于驱动显示刷新：每次读取的是 elapsedRealtime 快照。
    // 用 MutableLongState 避免每秒装箱；只传给小组件读取，父级页面不读它，因此每秒只重组计时读数卡片而不是整页。
    val tickNow = remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var showExitDialog by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }

    // 计时期间保持屏幕常亮；离开本页时恢复进入前的状态（不改 Manifest、不申请任何权限）
    DisposableEffect(view) {
        val previous = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }

    // 每秒刷新一次显示，并用真实流逝时间校正 20 分钟上限（不靠 delay 累加时间）
    LaunchedEffect(timerState.phase) {
        if (timerState.phase != LogTimerPhase.RUNNING) return@LaunchedEffect
        while (true) {
            val now = SystemClock.elapsedRealtime()
            tickNow.longValue = now
            val ticked = timerState.tick(now)
            if (ticked !== timerState) timerState = ticked
            if (ticked.phase != LogTimerPhase.RUNNING) break
            val elapsed = ticked.elapsedMillisAt(now)
            // 对齐到下一个整秒，显示每秒跳一次；下限避免极端情况下空转
            delay((1000L - elapsed % 1000L).coerceIn(16L, 1000L))
        }
    }

    // 回到前台：按真实流逝时间校正（满 20 分钟则进入强制结束）
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val now = SystemClock.elapsedRealtime()
                tickNow.longValue = now
                val ticked = timerState.tick(now)
                if (ticked !== timerState) timerState = ticked
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 计时中按左上角返回箭头 / 系统返回键：不直接退出，先暂停并弹「本次正在进行中」
    fun interceptBack() {
        val now = SystemClock.elapsedRealtime()
        tickNow.longValue = now
        val paused = timerState.pause(now)
        timerState = paused
        // 如果按下返回时刚好满 20 分钟：pause() 会直接切到 FORCED_END，强制结束表单直接出现
        if (paused.phase == LogTimerPhase.PAUSED) {
            showExitDialog = true
        }
    }

    fun submitEndForm(
        level: StimulusLevel,
        ejaculated: Boolean,
        finalStrokes: Int,
    ) {
        if (saving) return
        saving = true
        saveError = null
        val current = timerState
        scope.launch {
            val draft = current.toRecordDraft(
                stimulationLevel = level,
                ejaculated = ejaculated,
                finalStageStrokes = finalStrokes,
                endedAtWall = System.currentTimeMillis(),
            )
            val result = runCatching { repository.saveRecord(draft) }
            saving = false
            result.fold(
                onSuccess = {
                    timerState = current.finish()
                    onSaved()
                },
                onFailure = { failure ->
                    val message = failure.message?.takeIf { it.isNotBlank() } ?: "请稍后重试"
                    saveError = "保存失败：$message"
                    Toast.makeText(context, "保存失败：$message", Toast.LENGTH_LONG).show()
                },
            )
        }
    }

    SubPageScaffold(
        title = "计时",
        onBack = { interceptBack() },
        modifier = modifier,
    ) { inner ->
        PageContainer(modifier = Modifier.padding(inner)) {
            PageHeader(
                title = "计时",
                subtitle = "最长 20 分钟；随时点「继续」进入下一阶段并记录本阶段下数，填写数据时计时暂停。",
            )
            // 每秒刷新的读数只在 LogTimerStatusCard 内读取 tickNow，父级页面不读取，
            // 因此计时跳动时只重组这一张读数卡片，不重组整个计时页。
            LogTimerStatusCard(timerState = timerState, tickNow = tickNow)
            if (timerState.phase == LogTimerPhase.RUNNING) {
                LogTimerActionButtons(
                    timerState = timerState,
                    tickNow = tickNow,
                    onEnd = {
                        val now = SystemClock.elapsedRealtime()
                        tickNow.longValue = now
                        val next = timerState.openEndForm(now)
                        timerState = next
                        if (next.phase == LogTimerPhase.RUNNING) {
                            Toast.makeText(context, "当前阶段还没满 1 秒", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onNextStage = {
                        val now = SystemClock.elapsedRealtime()
                        tickNow.longValue = now
                        val next = timerState.requestNextStage(now)
                        timerState = next
                        if (next.phase == LogTimerPhase.RUNNING) {
                            Toast.makeText(context, "当前阶段还没满 1 秒", Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }
            Footnote("阶段长短由你自己决定：想结束当前阶段时点「继续」，填写这一阶段的下数后立刻开始下一阶段；点「结束本次」可随时结束（按返回会弹窗确认是否结束本次）；满 20 分钟自动强制结束。弹窗打开和填写数据期间计时暂停，不计入时长。")
        }
    }

    when {
        showExitDialog && timerState.phase == LogTimerPhase.PAUSED -> ExitConfirmDialog(
            // 弹窗打开时计时已暂停，activeMillis 固定，直接按暂停时刻判断本阶段是否已满 1 秒
            canEnd = (timerState.activeMillis / 1000L).toInt() > timerState.lastRecordedEndSec,
            onContinue = {
                showExitDialog = false
                val now = SystemClock.elapsedRealtime()
                tickNow.longValue = now
                timerState = timerState.resume(now)
            },
            onEnd = {
                showExitDialog = false
                val now = SystemClock.elapsedRealtime()
                tickNow.longValue = now
                timerState = timerState.openEndForm(now)
            },
            onDismissRequest = {
                // 点弹窗外 / 系统返回等同于继续计时，不误结束本次
                showExitDialog = false
                val now = SystemClock.elapsedRealtime()
                tickNow.longValue = now
                timerState = timerState.resume(now)
            },
        )

        timerState.phase == LogTimerPhase.STROKE_INPUT -> StageStrokesDialog(
            stage = timerState.currentStage,
            endSec = (timerState.activeMillis / 1000L).toInt(),
            onBack = {
                val now = SystemClock.elapsedRealtime()
                tickNow.longValue = now
                timerState = timerState.backFromStrokeInput(now)
            },
            onConfirm = { strokes ->
                val now = SystemClock.elapsedRealtime()
                tickNow.longValue = now
                timerState = timerState.submitStrokes(strokes, now)
            },
        )

        timerState.phase == LogTimerPhase.END_FORM || timerState.phase == LogTimerPhase.FORCED_END -> {
            val forced = timerState.phase == LogTimerPhase.FORCED_END
            EndFormDialog(
                forced = forced,
                busy = saving,
                errorMessage = saveError,
                showBack = !forced,
                onBack = {
                    if (!saving) {
                        val now = SystemClock.elapsedRealtime()
                        tickNow.longValue = now
                        timerState = timerState.backFromEndForm(now)
                    }
                },
                onDismissRequest = {
                    // 20 分钟强制结束不可关闭，必须填完保存；主动点「结束」进来的可返回继续计时
                    if (!saving && !forced) {
                        val now = SystemClock.elapsedRealtime()
                        tickNow.longValue = now
                        timerState = timerState.backFromEndForm(now)
                    }
                },
                onSubmit = { level, ejaculated, strokes ->
                    submitEndForm(level, ejaculated, strokes)
                },
            )
        }

        else -> Unit
    }
}

/** 计时读数卡片：只在这个小组件里读取每秒刷新的 tickNow，计时跳动不会重组整个计时页 */
@Composable
private fun LogTimerStatusCard(
    timerState: LogTimerState,
    tickNow: State<Long>,
) {
    val elapsedSeconds = timerState.elapsedSecondsAt(tickNow.value)
    val stage = timerState.currentStage
    val stageElapsedSeconds = (elapsedSeconds - timerState.lastRecordedEndSec).coerceAtLeast(0)
    SectionCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = Dimens.gapXl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Dimens.gapSm),
        ) {
            Text(
                text = formatTimerText(elapsedSeconds),
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "第 $stage 阶段",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "本阶段 ${formatTimerText(stageElapsedSeconds)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.outline,
            )
        }
    }
}

/** 计时中的两个操作按钮：用 derivedStateOf 只在「本阶段是否满 1 秒」变化时重组，不随每秒读数刷新 */
@Composable
private fun LogTimerActionButtons(
    timerState: LogTimerState,
    tickNow: State<Long>,
    onEnd: () -> Unit,
    onNextStage: () -> Unit,
) {
    val canFinishStage by remember(timerState) {
        derivedStateOf {
            timerState.elapsedSecondsAt(tickNow.value) > timerState.lastRecordedEndSec
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
    ) {
        AppButton(
            text = "结束本次",
            onClick = onEnd,
            enabled = canFinishStage,
            modifier = Modifier.weight(1f),
        )
        AppButton(
            text = "继续",
            onClick = onNextStage,
            enabled = canFinishStage && timerState.canContinueToNextStage,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 计时中按返回：「本次正在进行中」（左「继续计时」/ 右「结束本次」） */
@Composable
private fun ExitConfirmDialog(
    canEnd: Boolean,
    onContinue: () -> Unit,
    onEnd: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    GlassDialog(onDismissRequest = onDismissRequest) {
        Text(
            text = "本次正在进行中",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = "计时已暂停。要继续计时，还是结束本次并填写数据？",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
        ) {
            AppButton(
                text = "继续计时",
                onClick = onContinue,
                modifier = Modifier.weight(1f),
            )
            AppButton(
                text = "结束本次",
                onClick = onEnd,
                enabled = canEnd,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** 点「继续」后：填写刚结束这一阶段的下数（必填，0 及以上的整数，最多 5 位；计时保持暂停） */
@Composable
private fun StageStrokesDialog(
    stage: Int,
    endSec: Int,
    onBack: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var input by rememberSaveable(stage) { mutableStateOf("") }
    val strokes = parseStrokes(input)

    GlassDialog(onDismissRequest = onBack) {
        Text(
            text = "第 $stage 阶段插的下数",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = "计时已暂停在 ${formatTimerText(endSec)}。填写第 $stage 阶段插的下数，点「继续」后从此刻开始下一阶段计时。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = input,
            onValueChange = { input = sanitizeStrokesInput(it) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge,
            label = { Text("下数（必填）") },
            placeholder = { Text("例如：12", style = MaterialTheme.typography.bodyLarge) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            colors = logFieldColors(),
        )
        Text(
            text = "只能填 0 及以上的整数（半角数字，最多 $LOG_MAX_STROKES_DIGITS 位）；「0」也有效。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
        ) {
            AppButton(
                text = "返回",
                onClick = onBack,
                modifier = Modifier.weight(1f),
            )
            AppButton(
                text = "继续",
                onClick = { strokes?.let(onConfirm) },
                enabled = strokes != null,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * 结束表单（液态玻璃弹窗，内容多时可滚动）：
 * 1) 外界刺激强度（低 / 中 / 高）
 * 2) 本阶段插的下数（必填）
 * 3) 本次是否射精（射了 / 没射）
 * 全部填完才能点「完成」；20 分钟强制结束时只有「完成」、不可关闭；
 * 主动结束进入时左下有「返回」，点返回回到计时继续当前阶段。
 */
@Composable
private fun EndFormDialog(
    forced: Boolean,
    busy: Boolean,
    errorMessage: String?,
    showBack: Boolean,
    onBack: () -> Unit,
    onDismissRequest: () -> Unit,
    onSubmit: (StimulusLevel, Boolean, Int) -> Unit,
) {
    var levelIndex by rememberSaveable { mutableStateOf(-1) }
    var strokesInput by rememberSaveable { mutableStateOf("") }
    var ejaculatedIndex by rememberSaveable { mutableStateOf(-1) }
    val strokes = parseStrokes(strokesInput)
    val canSubmit = !busy && levelIndex >= 0 && ejaculatedIndex >= 0 && strokes != null

    // 结束表单自己管理滚动（中间表单区可滚动、标题与底部按钮固定），不能套在 GlassDialog 的外层滚动里
    GlassDialog(onDismissRequest = onDismissRequest, scrollable = false) {
        Text(
            text = if (forced) "已到 20 分钟上限" else "结束本次",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = if (forced) {
                "计时已停在 20:00。填完下面的数据并点「完成」保存本次记录。"
            } else {
                "计时已暂停。填完下面的数据并点「完成」保存本次记录；点「返回」可继续计时。"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Dimens.gapMd),
        ) {
            LogOptionGroup(
                title = "外界刺激强度",
                options = StimulusLevel.entries.map { it.label },
                selectedIndex = levelIndex.takeIf { it >= 0 },
                onSelect = { levelIndex = it },
            )
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.gapSm)) {
                OutlinedTextField(
                    value = strokesInput,
                    onValueChange = { strokesInput = sanitizeStrokesInput(it) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge,
                    label = { Text("本阶段插的下数（必填）") },
                    placeholder = { Text("例如：12", style = MaterialTheme.typography.bodyLarge) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = logFieldColors(),
                )
                Text(
                    text = "只能填 0 及以上的整数（半角数字，最多 $LOG_MAX_STROKES_DIGITS 位）；「0」也有效。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
            LogOptionGroup(
                title = "本次是否射精",
                options = listOf("射了", "没射"),
                selectedIndex = ejaculatedIndex.takeIf { it >= 0 },
                onSelect = { ejaculatedIndex = it },
            )
        }
        if (errorMessage != null) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
        ) {
            if (showBack) {
                AppButton(
                    text = "返回",
                    onClick = onBack,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                )
            }
            AppButton(
                text = "完成",
                onClick = {
                    val level = StimulusLevel.entries.getOrNull(levelIndex)
                    val ejaculated = when (ejaculatedIndex) {
                        0 -> true
                        1 -> false
                        else -> null
                    }
                    val finalStrokes = strokes
                    if (level != null && ejaculated != null && finalStrokes != null) {
                        onSubmit(level, ejaculated, finalStrokes)
                    }
                },
                enabled = canSubmit,
                modifier = Modifier.weight(1f),
            )
        }
    }
}