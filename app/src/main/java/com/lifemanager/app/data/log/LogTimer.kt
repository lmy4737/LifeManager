package com.lifemanager.app.data.log

/** 有效计时上限（毫秒）：20 分钟 */
const val LOG_MAX_DURATION_MILLIS: Long = LOG_MAX_DURATION_SECONDS * 1000L

/** 计时状态机的阶段 */
enum class LogTimerPhase {
    /** 还没开始 */
    IDLE,

    /** 正在计时 */
    RUNNING,

    /** 临时暂停（如按返回弹出的「本次正在进行中」确认框打开期间），关闭后从暂停处继续 */
    PAUSED,

    /** 计时中点「继续」→ 填写刚结束这一阶段的下数（计时保持暂停） */
    STROKE_INPUT,

    /** 结束表单（主动结束，保持计时暂停；可点「返回」回到计时） */
    END_FORM,

    /** 到了 20 分钟上限强制结束（停在 20:00，结束表单不可返回、不可关闭） */
    FORCED_END,

    /** 已保存 */
    FINISHED,
}

/** 已记录下数的一个阶段：结束于累计有效计时 [endSec] 秒，这一阶段下数 [strokes] */
data class LogRecordedStage(
    val endSec: Int,
    val strokes: Int,
)

/**
 * 纯逻辑的计时状态机（不可变状态，每个操作返回新状态），不依赖 Android / Compose，便于单测。
 *
 * 计时规则（阶段由用户自己说了算，不按固定时间提醒）：
 * - 总上限 20 分钟（1200 秒），从 00:00 开始计；时间一律由调用方传入 `elapsedRealtime`（真实流逝的单调时钟），
 *   状态里只累计「有效计时毫秒」，UI 的每秒刷新只负责驱动重绘，不负责累加时间；
 * - 计时中点「继续」（[requestNextStage]）：当前阶段到此为止，弹出填写框填这一阶段的下数（计时保持暂停，
 *   这段时间不计入）；填完点「继续」（[submitStrokes]）记下这一阶段（结束秒数 = 累计整秒，下数），从此刻开始下一阶段；
 *   填写框点「返回」（[backFromStrokeInput]）则不记录这个阶段，回到计时继续；
 * - 计时中点「结束」（[openEndForm]）或按返回后选「结束本次」：进入结束表单填当前阶段的下数、强度、是否射精
 *   （计时保持暂停）；非强制的结束表单可点「返回」（[backFromEndForm]）回到计时继续当前阶段；
 * - 任何弹窗打开期间调用 [pause] / 进入 STROKE_INPUT / END_FORM，这段时间不计入有效计时；
 * - 到 20:00（[tick]）：强制结束并停在 20:00，进入 [LogTimerPhase.FORCED_END]，当前阶段作最后一个阶段；
 * - 当前阶段至少要满 1 秒才能点「继续」或「结束」（避免 0 秒阶段）；阶段数最多 [LOG_MAX_STAGES] 个。
 */
data class LogTimerState(
    val phase: LogTimerPhase = LogTimerPhase.IDLE,
    /** 已累计的有效计时毫秒（不含正在进行的这一段的流逝；暂停/填写/表单时就是当前值） */
    val activeMillis: Long = 0L,
    /** 正在计时时：本段开始时的 elapsedRealtime；不在计时时为 -1 */
    val runStartRealtime: Long = -1L,
    /** 本次开始时的墙钟毫秒（写进记录的 started_at） */
    val startedAtWall: Long = 0L,
    /** 已记录下数的阶段（按阶段 1、2、3… 顺序） */
    val recordedStages: List<LogRecordedStage> = emptyList(),
) {
    /** 当前阶段序号（1 起）= 已记录阶段数 + 1 */
    val currentStage: Int get() = recordedStages.size + 1

    /** 上一阶段结束的累计秒数（还没有已记录阶段时为 0） */
    val lastRecordedEndSec: Int get() = recordedStages.lastOrNull()?.endSec ?: 0

    /** 还能不能再进入下一阶段（已记录阶段数 + 1 个已到上限时只能结束） */
    val canContinueToNextStage: Boolean get() = recordedStages.size + 1 < LOG_MAX_STAGES

    /** 主动结束 = NORMAL；到 20:00 强制结束 = TIME_LIMIT */
    val endReason: EndReason
        get() = if (phase == LogTimerPhase.FORCED_END) EndReason.TIME_LIMIT else EndReason.NORMAL

    /** 到 [elapsedNow]（elapsedRealtime）为止的有效计时毫秒，封顶 20 分钟 */
    fun elapsedMillisAt(elapsedNow: Long): Long {
        val raw = when (phase) {
            LogTimerPhase.RUNNING -> activeMillis + (elapsedNow - runStartRealtime).coerceAtLeast(0L)
            else -> activeMillis
        }
        return raw.coerceIn(0L, LOG_MAX_DURATION_MILLIS)
    }

    /** 到 [elapsedNow] 为止已计的整秒数（封顶 20 分钟） */
    fun elapsedSecondsAt(elapsedNow: Long): Int = (elapsedMillisAt(elapsedNow) / 1000L).toInt()

    /** 开始计时：从 00:00 开始第 1 阶段，[wallNow] 记为本次开始时间 */
    fun start(elapsedNow: Long, wallNow: Long): LogTimerState = LogTimerState(
        phase = LogTimerPhase.RUNNING,
        activeMillis = 0L,
        runStartRealtime = elapsedNow,
        startedAtWall = wallNow,
        recordedStages = emptyList(),
    )

    /**
     * 用真实流逝时间校正（每秒调用一次；回到前台时也调用一次）。
     * - 没到 20 分钟：原样返回（同一个实例）
     * - 到了 20 分钟：暂停并停在 20:00，进入 [LogTimerPhase.FORCED_END]
     */
    fun tick(elapsedNow: Long): LogTimerState {
        if (phase != LogTimerPhase.RUNNING) return this
        if (elapsedMillisAt(elapsedNow) < LOG_MAX_DURATION_MILLIS) return this
        return copy(
            phase = LogTimerPhase.FORCED_END,
            activeMillis = LOG_MAX_DURATION_MILLIS,
            runStartRealtime = -1L,
        )
    }

    /** 打开弹窗等临时暂停：这段时间不计入有效计时；如果此刻刚好到 20 分钟，直接进入强制结束 */
    fun pause(elapsedNow: Long): LogTimerState {
        if (phase != LogTimerPhase.RUNNING) return this
        val ticked = tick(elapsedNow)
        if (ticked.phase != LogTimerPhase.RUNNING) return ticked
        return ticked.copy(
            phase = LogTimerPhase.PAUSED,
            activeMillis = ticked.elapsedMillisAt(elapsedNow),
            runStartRealtime = -1L,
        )
    }

    /** 从临时暂停处继续计时 */
    fun resume(elapsedNow: Long): LogTimerState {
        if (phase != LogTimerPhase.PAUSED) return this
        return copy(phase = LogTimerPhase.RUNNING, runStartRealtime = elapsedNow)
    }

    /**
     * 计时中点「继续」：当前阶段结束，弹出填写框填这一阶段的下数（计时保持暂停）。
     * 当前阶段不足 1 秒时忽略（返回原状态）；如果此刻刚好到 20 分钟，直接进入强制结束。
     */
    fun requestNextStage(elapsedNow: Long): LogTimerState {
        if (phase != LogTimerPhase.RUNNING) return this
        val ticked = tick(elapsedNow)
        if (ticked.phase != LogTimerPhase.RUNNING) return ticked
        if (!ticked.canContinueToNextStage) return ticked
        val endSec = ticked.elapsedSecondsAt(elapsedNow)
        if (endSec <= ticked.lastRecordedEndSec) return ticked
        return ticked.copy(
            phase = LogTimerPhase.STROKE_INPUT,
            activeMillis = endSec * 1000L,
            runStartRealtime = -1L,
        )
    }

    /** 填写框点「返回」：不记录这个阶段，回到计时（从当前整秒处继续计） */
    fun backFromStrokeInput(elapsedNow: Long): LogTimerState {
        if (phase != LogTimerPhase.STROKE_INPUT) return this
        return copy(phase = LogTimerPhase.RUNNING, runStartRealtime = elapsedNow)
    }

    /**
     * 填写框点「继续」：记录这一阶段（结束秒数 = 进入填写框时的累计整秒，下数 [strokes]），
     * 从 [elapsedNow]（点「继续」这一刻的 elapsedRealtime）开始下一阶段计时。
     */
    fun submitStrokes(strokes: Int, elapsedNow: Long): LogTimerState {
        if (phase != LogTimerPhase.STROKE_INPUT) return this
        require(strokes >= 0) { "下数不能为负数" }
        require(strokes <= LOG_MAX_STROKES) { "下数最多 $LOG_MAX_STROKES_DIGITS 位" }
        val endSec = (activeMillis / 1000L).toInt()
        return copy(
            phase = LogTimerPhase.RUNNING,
            runStartRealtime = elapsedNow,
            recordedStages = recordedStages + LogRecordedStage(endSec = endSec, strokes = strokes),
        )
    }

    /**
     * 点「结束」（计时中或临时暂停中）：进入结束表单填当前阶段下数（计时保持暂停）。
     * 当前阶段不足 1 秒时忽略（返回原状态）；如果此刻刚好到 20 分钟，直接进入强制结束。
     */
    fun openEndForm(elapsedNow: Long): LogTimerState {
        if (phase != LogTimerPhase.RUNNING && phase != LogTimerPhase.PAUSED) return this
        val stoppedBase = if (phase == LogTimerPhase.RUNNING) {
            val ticked = tick(elapsedNow)
            if (ticked.phase != LogTimerPhase.RUNNING) return ticked
            ticked.copy(activeMillis = ticked.elapsedMillisAt(elapsedNow), runStartRealtime = -1L)
        } else {
            this
        }
        val endSec = (stoppedBase.activeMillis / 1000L).toInt()
        if (endSec <= stoppedBase.lastRecordedEndSec) return this
        return stoppedBase.copy(phase = LogTimerPhase.END_FORM)
    }

    /** 非强制结束表单点「返回」：回到计时继续当前阶段（20 分钟强制结束不可返回） */
    fun backFromEndForm(elapsedNow: Long): LogTimerState {
        if (phase != LogTimerPhase.END_FORM) return this
        return copy(phase = LogTimerPhase.RUNNING, runStartRealtime = elapsedNow)
    }

    /** 保存成功 */
    fun finish(): LogTimerState = copy(phase = LogTimerPhase.FINISHED, runStartRealtime = -1L)

    /**
     * 组装待保存草稿：前面已记录下数的阶段按顺序带上各自的结束秒数与下数；
     * 当前阶段（或 20 分钟强制结束时的最后一个阶段）用结束表单里填的 [finalStageStrokes]，
     * 结束秒数 = 当前累计有效整秒（强制结束 = 1200）。
     */
    fun toRecordDraft(
        stimulationLevel: StimulusLevel,
        ejaculated: Boolean,
        finalStageStrokes: Int,
        endedAtWall: Long,
    ): LogRecordDraft {
        val finalEndSec = if (phase == LogTimerPhase.FORCED_END) {
            LOG_MAX_DURATION_SECONDS
        } else {
            (activeMillis / 1000L).toInt()
        }
        val stages = recordedStages.mapIndexed { index, stage ->
            LogStageDraft(stageIndex = index + 1, endSec = stage.endSec, strokes = stage.strokes)
        } + LogStageDraft(
            stageIndex = recordedStages.size + 1,
            endSec = finalEndSec,
            strokes = finalStageStrokes,
        )
        return LogRecordDraft(
            startedAt = startedAtWall,
            endedAt = endedAtWall.coerceAtLeast(startedAtWall),
            stimulationLevel = stimulationLevel,
            ejaculated = ejaculated,
            endReason = endReason,
            stages = stages,
        )
    }
}