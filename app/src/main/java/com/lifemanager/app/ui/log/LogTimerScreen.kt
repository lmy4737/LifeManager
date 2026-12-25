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
import androidx.compose.runtime.getValue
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
import com.lifemanager.app.data.log.LOG_MAX_STAGES
import com.lifemanager.app.data.log.LOG_MAX_STROKES_DIGITS
import com.lifemanager.app.data.log.LOG_STAGE_SECONDS
import com.lifemanager.app.data.log.LogRepository
import com.lifemanager.app.data.log.LogTimerPhase
import com.lifemanager.app.data.log.LogTimerState
import com.lifemanager.app.data.log.StimulusLevel
import com.lifemanager.app.data.log.StimulusType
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

/** 计时页全部弹窗之外的界面状态在页面销毁重建（如旋转屏幕）时的保存器 */
private val LogTimerStateSaver = listSaver<LogTimerState, Any>(
    save = { state ->
        listOf(
            state.phase.name,
            state.activeMillis,
            state.runStartRealtime,
            state.startedAtWall,
            state.recordedStrokes.joinToString(","),
        )
    },
    restore = { saved ->
        val strokesText = saved[4] as String
        LogTimerState(
            phase = LogTimerPhase.valueOf(saved[0] as String),
            activeMillis = saved[1] as Long,
            runStartRealtime = saved[2] as Long,
            startedAtWall = saved[3] as Long,
            recordedStrokes = if (strokesText.isEmpty()) {
                emptyList()
            } else {
                strokesText.split(",").map { it.toInt() }
            },
        )
    },
)

/**
 * 计时页（开始自慰）：大号 mm:ss 每秒跳动 + 「第 N / 4 阶段」提示。
 *
 * 计时规则全部在纯逻辑状态机 [LogTimerState] 里：时间只认 SystemClock.elapsedRealtime() 的真实流逝，
 * 本页每秒只负责刷新显示，不累加时间。页面按状态机阶段弹出液态玻璃弹窗：
 * - 5 / 10 / 15 分钟自动暂停 → 选择弹窗（结束 / 继续）→ 继续则填「第 N 阶段插的下数」
 * - 20 分钟强制结束 → 结束表单（不可返回、不可关闭，只能填完保存）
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
    // 只用于驱动显示刷新：每次读取的是 elapsedRealtime 快照
    var tickNow by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    var showExitDialog by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }

    // 计时期间保持屏幕常亮；离开本页时恢复进入前的状态（不改 Manifest、不申请任何权限）
    DisposableEffect(view) {
        val previous = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }

    // 每秒刷新一次显示，并用真实流逝时间校正阶段节点（不靠 delay 累加时间）
    LaunchedEffect(timerState.phase) {
        if (timerState.phase != LogTimerPhase.RUNNING) return@LaunchedEffect
        while (true) {
            val now = SystemClock.elapsedRealtime()
            tickNow = now
            val ticked = timerState.tick(now)
            if (ticked !== timerState) timerState = ticked
            if (ticked.phase != LogTimerPhase.RUNNING) break
            val elapsed = ticked.elapsedMillisAt(now)
            // 对齐到下一个整秒，显示每秒跳一次；下限避免极端情况下空转
            delay((1000L - elapsed % 1000L).coerceIn(16L, 1000L))
        }
    }

    // 回到前台：按真实流逝时间校正到最近的 5 分钟节点（或 20 分钟上限）
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val now = SystemClock.elapsedRealtime()
                tickNow = now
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
        tickNow = now
        val paused = timerState.pause(now)
        timerState = paused
        // 如果按下返回时刚好到节点：pause() 会直接切到 AT_NODE / FORCED_END，对应弹窗直接出现；
        // 真正停在中途（PAUSED）才弹「本次正在进行中」确认框
        if (paused.phase == LogTimerPhase.PAUSED) {
            showExitDialog = true
        }
    }

    fun submitEndForm(
        type: StimulusType,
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
                stimulationType = type,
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

    val elapsedMillis = timerState.elapsedMillisAt(tickNow)
    val elapsedSeconds = (elapsedMillis / 1000L).toInt()
    val stage = timerState.currentStage

    SubPageScaffold(
        title = "计时",
        onBack = { interceptBack() },
        modifier = modifier,
    ) { inner ->
        PageContainer(modifier = Modifier.padding(inner)) {
            PageHeader(
                title = "计时",
                subtitle = "最长 20 分钟，每 5 分钟提醒一次；填写数据时计时暂停。",
            )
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
                        text = "第 $stage / $LOG_MAX_STAGES 阶段",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Footnote("到 5 / 10 / 15 分钟会自动暂停并弹出提醒；满 20 分钟直接强制结束。弹窗打开和填写数据期间计时暂停，不计入时长。")
        }
    }

    when {
        showExitDialog && timerState.phase == LogTimerPhase.PAUSED -> ExitConfirmDialog(
            onContinue = {
                showExitDialog = false
                val now = SystemClock.elapsedRealtime()
                tickNow = now
                timerState = timerState.resume(now)
            },
            onEnd = {
                showExitDialog = false
                timerState = timerState.endFromPause()
            },
            onDismissRequest = {
                // 点弹窗外 / 系统返回等同于继续计时，不误结束本次
                showExitDialog = false
                val now = SystemClock.elapsedRealtime()
                tickNow = now
                timerState = timerState.resume(now)
            },
        )

        timerState.phase == LogTimerPhase.AT_NODE -> NodeChoiceDialog(
            stage = timerState.currentStage,
            onEnd = { timerState = timerState.endFromNode() },
            onContinue = { timerState = timerState.continueFromNode() },
        )

        timerState.phase == LogTimerPhase.STROKE_INPUT -> StageStrokesDialog(
            stage = timerState.currentStage,
            onBack = { timerState = timerState.backToNodeChoice() },
            onConfirm = { strokes ->
                val now = SystemClock.elapsedRealtime()
                tickNow = now
                timerState = timerState.submitStrokes(strokes, now)
            },
        )

        timerState.phase == LogTimerPhase.END_FORM || timerState.phase == LogTimerPhase.FORCED_END -> {
            val forced = timerState.phase == LogTimerPhase.FORCED_END
            val canGoBack = timerState.phase == LogTimerPhase.END_FORM && timerState.isAtNodeEnd
            EndFormDialog(
                forced = forced,
                stage = timerState.endStage,
                busy = saving,
                errorMessage = saveError,
                showBack = canGoBack,
                onBack = { if (!saving) timerState = timerState.backFromEndForm() },
                onDismissRequest = {
                    // 20 分钟强制结束 / 中途结束：不可关闭，必须填完保存；节点上点「结束」进来的才允许返回选择弹窗
                    if (!saving && canGoBack) timerState = timerState.backFromEndForm()
                },
                onSubmit = { type, level, ejaculated, strokes ->
                    submitEndForm(type, level, ejaculated, strokes)
                },
            )
        }

        else -> Unit
    }
}

/** 计时中按返回：「本次正在进行中」（左「继续计时」/ 右「结束本次」） */
@Composable
private fun ExitConfirmDialog(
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
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** 到 5 / 10 / 15 分钟节点：自动暂停并选择「结束」或「继续」 */
@Composable
private fun NodeChoiceDialog(
    stage: Int,
    onEnd: () -> Unit,
    onContinue: () -> Unit,
) {
    GlassDialog(onDismissRequest = { /* 节点选择必须二选一，点外面 / 返回不关闭 */ }) {
        Text(
            text = "已到 ${formatTimerText(stage * LOG_STAGE_SECONDS)}",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = "第 $stage 阶段结束，计时已暂停。要结束本次，还是填写下数后继续下一阶段？",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
        ) {
            AppButton(
                text = "结束",
                onClick = onEnd,
                modifier = Modifier.weight(1f),
            )
            AppButton(
                text = "继续",
                onClick = onContinue,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** 节点上点「继续」：填写刚结束阶段的下数（必填，0 及以上的整数，最多 5 位） */
@Composable
private fun StageStrokesDialog(
    stage: Int,
    onBack: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var input by rememberSaveable(stage) { mutableStateOf("") }
    val strokes = parseStrokes(input)
    val stageMinutes = LOG_STAGE_SECONDS / 60
    val startMinute = (stage - 1) * stageMinutes
    val endMinute = stage * stageMinutes

    GlassDialog(onDismissRequest = onBack) {
        Text(
            text = "第 $stage 阶段插的下数",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = "填写刚刚结束的 $startMinute–$endMinute 分钟（累计 ${formatTimerText(stage * LOG_STAGE_SECONDS)}）这一阶段插的下数；计时保持暂停。",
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
 * 1) 本次外界刺激类型（视觉刺激 / 心理刺激）
 * 2) 外界刺激强度（低 / 中 / 高）
 * 3) 本阶段插的下数（必填）
 * 4) 本次是否射精（射了 / 没射）
 * 全部填完才能点「完成」；20 分钟强制结束时只有「完成」，5 / 10 / 15 分钟主动结束时有左下「返回」。
 */
@Composable
private fun EndFormDialog(
    forced: Boolean,
    stage: Int,
    busy: Boolean,
    errorMessage: String?,
    showBack: Boolean,
    onBack: () -> Unit,
    onDismissRequest: () -> Unit,
    onSubmit: (StimulusType, StimulusLevel, Boolean, Int) -> Unit,
) {
    var typeIndex by rememberSaveable { mutableStateOf(-1) }
    var levelIndex by rememberSaveable { mutableStateOf(-1) }
    var strokesInput by rememberSaveable { mutableStateOf("") }
    var ejaculatedIndex by rememberSaveable { mutableStateOf(-1) }
    val strokes = parseStrokes(strokesInput)
    val canSubmit = !busy && typeIndex >= 0 && levelIndex >= 0 && ejaculatedIndex >= 0 && strokes != null

    GlassDialog(onDismissRequest = onDismissRequest) {
        Text(
            text = if (forced) "已到 20 分钟上限" else "结束本次",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = if (forced) {
                "计时已停在 20:00。填完下面的数据并点「完成」保存本次记录。"
            } else {
                "计时已暂停，第 $stage 阶段的下数填在下面。全部填完后点「完成」保存本次记录。"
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
                title = "本次外界刺激类型",
                options = StimulusType.entries.map { it.label },
                selectedIndex = typeIndex.takeIf { it >= 0 },
                onSelect = { typeIndex = it },
            )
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
                    val type = StimulusType.entries.getOrNull(typeIndex)
                    val level = StimulusLevel.entries.getOrNull(levelIndex)
                    val ejaculated = when (ejaculatedIndex) {
                        0 -> true
                        1 -> false
                        else -> null
                    }
                    val finalStrokes = strokes
                    if (type != null && level != null && ejaculated != null && finalStrokes != null) {
                        onSubmit(type, level, ejaculated, finalStrokes)
                    }
                },
                enabled = canSubmit,
                modifier = Modifier.weight(1f),
            )
        }
    }
}