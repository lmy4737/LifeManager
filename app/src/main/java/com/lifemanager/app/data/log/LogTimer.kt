package com.lifemanager.app.data.log

/** 单个阶段的时长（毫秒）：5 分钟 */
const val LOG_STAGE_MILLIS: Long = LOG_STAGE_SECONDS * 1000L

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

    /** 到了 5 / 10 / 15 分钟节点，自动暂停等待选择「结束 / 继续」 */
    AT_NODE,

    /** 在节点上填写刚结束阶段的下数（保持暂停） */
    STROKE_INPUT,

    /** 结束表单（主动结束，保持暂停） */
    END_FORM,

    /** 到了 20 分钟上限强制结束（停在 20:00，结束表单不可返回、不可关闭） */
    FORCED_END,

    /** 已保存 */
    FINISHED,
}

/**
 * 纯逻辑的计时状态机（不可变状态，每个操作返回新状态），不依赖 Android / Compose，便于单测。
 *
 * 计时规则：
 * - 总上限 20 分钟，分成 4 个阶段：0–5、5–10、10–15、15–20 分钟；
 * - 时间一律由调用方传入 `elapsedRealtime`（真实流逝的单调时钟），状态里只累加「有效计时毫秒」，
 *   UI 的每秒刷新只负责驱动重绘，不负责累加时间；
 * - 到达 5 / 10 / 15 分钟节点：自动暂停并停在节点上（[LogTimerPhase.AT_NODE]）；
 * - 到达 20 分钟：暂停并停在 20:00（[LogTimerPhase.FORCED_END]）；
 * - 任何弹窗打开期间调用 [pause]，这段时间不计入有效计时；关闭后 [resume] 从暂停处继续；
 * - 回到前台时调用 [tick]：按真实流逝时间校正到最近的 5 分钟节点（或 20 分钟上限）。
 *
 * 阶段推进只看「已记录下数的阶段数」：当前正在进行的阶段 = recordedStrokes.size + 1，
 * 它的结束节点 = 当前阶段 × 5 分钟。这样即使 App 在后台待了很久、回来时已经越过多个节点，
 * 也会先停在最早那个还没记录下数的节点上，不会跳过阶段导致数据缺失。
 */
data class LogTimerState(
    val phase: LogTimerPhase = LogTimerPhase.IDLE,
    /** 已累计的有效计时毫秒（不含正在进行的这一段的流逝；暂停/节点/表单时就是最终值） */
    val activeMillis: Long = 0L,
    /** 正在计时时：本段开始时的 elapsedRealtime；不在计时时为 -1 */
    val runStartRealtime: Long = -1L,
    /** 本次开始时的墙钟毫秒（写进记录的 started_at） */
    val startedAtWall: Long = 0L,
    /** 已记录下数的阶段（按阶段 1、2、3… 顺序） */
    val recordedStrokes: List<Int> = emptyList(),
) {
    /** 当前阶段（1..4）：已记录下数的阶段都已完成，下一个就是当前阶段 */
    val currentStage: Int get() = (recordedStrokes.size + 1).coerceIn(1, LOG_MAX_STAGES)

    /** 当前阶段的结束节点（毫秒）= 当前阶段 × 5 分钟 */
    val stageEndMillis: Long get() = currentStage * LOG_STAGE_MILLIS

    /** 结束表单里填下数的阶段（1..4） */
    val endStage: Int get() = currentStage

    /** 主动结束（含节点上结束、中途返回结束本次）= NORMAL；到 20:00 强制结束 = TIME_LIMIT */
    val endReason: EndReason
        get() = if (phase == LogTimerPhase.FORCED_END) EndReason.TIME_LIMIT else EndReason.NORMAL

    /** 结束表单是不是在 5 / 10 / 15 分钟节点上点「结束」进来的（这种才有「返回」回选择弹窗） */
    val isAtNodeEnd: Boolean get() = activeMillis >= stageEndMillis

    /** 到 [elapsedNow]（elapsedRealtime）为止的有效计时毫秒，封顶 20 分钟 */
    fun elapsedMillisAt(elapsedNow: Long): Long {
        val raw = when (phase) {
            LogTimerPhase.RUNNING -> activeMillis + (elapsedNow - runStartRealtime).coerceAtLeast(0L)
            else -> activeMillis
        }
        return raw.coerceIn(0L, LOG_MAX_DURATION_MILLIS)
    }

    /** 开始计时：从 0 开始第 1 阶段，[wallNow] 记为本次开始时间 */
    fun start(elapsedNow: Long, wallNow: Long): LogTimerState = LogTimerState(
        phase = LogTimerPhase.RUNNING,
        activeMillis = 0L,
        runStartRealtime = elapsedNow,
        startedAtWall = wallNow,
        recordedStrokes = emptyList(),
    )

    /**
     * 用真实流逝时间校正（每秒调用一次；回到前台时也调用一次）。
     * - 没到当前阶段节点：原样返回（同一个实例）
     * - 到了 5 / 10 / 15 分钟节点：暂停并停在节点上，进入 [LogTimerPhase.AT_NODE]
     * - 到了 20 分钟：暂停并停在 20:00，进入 [LogTimerPhase.FORCED_END]
     */
    fun tick(elapsedNow: Long): LogTimerState {
        if (phase != LogTimerPhase.RUNNING) return this
        val elapsed = elapsedMillisAt(elapsedNow)
        val boundary = stageEndMillis
        if (elapsed < boundary) return this
        return if (currentStage >= LOG_MAX_STAGES) {
            copy(
                phase = LogTimerPhase.FORCED_END,
                activeMillis = LOG_MAX_DURATION_MILLIS,
                runStartRealtime = -1L,
            )
        } else {
            copy(
                phase = LogTimerPhase.AT_NODE,
                activeMillis = boundary,
                runStartRealtime = -1L,
            )
        }
    }

    /** 打开弹窗等临时暂停：这段时间不计入有效计时；如果此刻刚好到节点，直接进入节点状态 */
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

    /** 节点选择弹窗点「继续」→ 弹出填写框（计时保持暂停） */
    fun continueFromNode(): LogTimerState {
        if (phase != LogTimerPhase.AT_NODE) return this
        return copy(phase = LogTimerPhase.STROKE_INPUT)
    }

    /** 填写框点「返回」→ 回到节点选择弹窗（计时保持暂停） */
    fun backToNodeChoice(): LogTimerState {
        if (phase != LogTimerPhase.STROKE_INPUT) return this
        return copy(phase = LogTimerPhase.AT_NODE)
    }

    /** 节点选择弹窗点「结束」→ 进入结束表单（计时保持暂停） */
    fun endFromNode(): LogTimerState {
        if (phase != LogTimerPhase.AT_NODE) return this
        return copy(phase = LogTimerPhase.END_FORM)
    }

    /** 结束表单点「返回」→ 回到节点继续 / 结束选择弹窗（计时保持暂停；中途结束的没有可回的选择弹窗） */
    fun backFromEndForm(): LogTimerState {
        if (phase != LogTimerPhase.END_FORM) return this
        if (!isAtNodeEnd) return this
        return copy(phase = LogTimerPhase.AT_NODE)
    }

    /**
     * 填写框点「继续」：记录这一阶段的下数，计时从当前节点继续进入下一阶段。
     * [elapsedNow] 是点「继续」这一刻的 elapsedRealtime（下一次计时从此刻起算）。
     */
    fun submitStrokes(strokes: Int, elapsedNow: Long): LogTimerState {
        if (phase != LogTimerPhase.STROKE_INPUT) return this
        require(strokes >= 0) { "下数不能为负数" }
        require(strokes <= LOG_MAX_STROKES) { "下数最多 $LOG_MAX_STROKES_DIGITS 位" }
        val boundary = stageEndMillis
        return copy(
            phase = LogTimerPhase.RUNNING,
            activeMillis = boundary,
            runStartRealtime = elapsedNow,
            recordedStrokes = recordedStrokes + strokes,
        )
    }

    /** 临时暂停（「本次正在进行中」确认框）点「结束本次」→ 进入结束表单（对应正在进行的这个阶段） */
    fun endFromPause(): LogTimerState {
        if (phase != LogTimerPhase.PAUSED) return this
        return copy(phase = LogTimerPhase.END_FORM)
    }

    /** 保存成功 */
    fun finish(): LogTimerState = copy(phase = LogTimerPhase.FINISHED, runStartRealtime = -1L)

    /**
     * 组装待保存草稿：前面已记录下数的阶段用记录的下数，
     * 最后一个阶段（当前阶段 / 强制结束时是第 4 阶段）用结束表单里填的 [finalStageStrokes]。
     */
    fun toRecordDraft(
        stimulationType: StimulusType,
        stimulationLevel: StimulusLevel,
        ejaculated: Boolean,
        finalStageStrokes: Int,
        endedAtWall: Long,
    ): LogRecordDraft {
        val stage = endStage
        val stages = (1..stage).map { index ->
            val strokes = recordedStrokes.getOrNull(index - 1) ?: finalStageStrokes
            LogStageDraft(
                stageIndex = index,
                endSec = index * LOG_STAGE_SECONDS,
                strokes = strokes,
            )
        }
        return LogRecordDraft(
            startedAt = startedAtWall,
            endedAt = endedAtWall.coerceAtLeast(startedAtWall),
            stimulationType = stimulationType,
            stimulationLevel = stimulationLevel,
            ejaculated = ejaculated,
            endReason = endReason,
            stages = stages,
        )
    }
}