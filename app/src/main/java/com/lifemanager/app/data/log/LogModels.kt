package com.lifemanager.app.data.log

/**
 * 私密时长记录（log）模块的数据模型与校验规则。
 * 纯 Kotlin，不依赖 Android / Compose，便于单元测试。
 *
 * 记录结构：一条 [LogSession] 对应 1..4 个 [LogStage]（每 5 分钟一个阶段，0–5 / 5–10 / 10–15 / 15–20 分钟）。
 * 时长按阶段计：有效计时秒数只能是 300 / 600 / 900 / 1200（5 / 10 / 15 / 20 分钟），
 * 阶段结束秒数 = 阶段序号 × 300，记录时长 = 最后一个阶段的结束秒数，总下数 = 各阶段下数之和。
 */

/** 单个阶段的时长（秒）：5 分钟 */
const val LOG_STAGE_SECONDS = 300

/** 最多 4 个阶段（总上限 20 分钟） */
const val LOG_MAX_STAGES = 4

/** 有效计时上限（秒） */
const val LOG_MAX_DURATION_SECONDS = LOG_STAGE_SECONDS * LOG_MAX_STAGES

/** 下数最多 5 位数字 */
const val LOG_MAX_STROKES_DIGITS = 5

/** 单阶段下数上限（5 位数最大值） */
const val LOG_MAX_STROKES = 99_999

/** 外界刺激类型（单选）：视觉刺激 / 心理刺激 */
enum class StimulusType(val label: String) {
    VISUAL("视觉刺激"),
    PSYCHOLOGICAL("心理刺激"),
}

/** 外界刺激强度（单选）：低 / 中 / 高 */
enum class StimulusLevel(val label: String) {
    LOW("低"),
    MEDIUM("中"),
    HIGH("高"),
}

/** 结束方式：主动结束 / 到 20 分钟强制结束 */
enum class EndReason {
    NORMAL,
    TIME_LIMIT,
}

/**
 * 一次记录（sessions 表的一行，不含阶段明细）。
 * - [startedAt]：开始时间（墙钟毫秒，统计时按它归属本地自然日）
 * - [endedAt]：结束时间（墙钟毫秒，点「完成」保存时的时间）
 * - [durationSec]：有效计时秒数（300 / 600 / 900 / 1200）
 * - [ejaculated]：本次是否射精（射了 / 没射）
 * - [stageCount]：阶段数（1..4）
 * - [totalStrokes]：各阶段下数之和
 */
data class LogSession(
    val id: Long,
    val startedAt: Long,
    val endedAt: Long,
    val durationSec: Int,
    val stimulationType: StimulusType,
    val stimulationLevel: StimulusLevel,
    val ejaculated: Boolean,
    val endReason: EndReason,
    val stageCount: Int,
    val totalStrokes: Int,
    val createdAt: Long,
)

/**
 * 某个阶段的下数（stages 表的一行）。
 * - [stageIndex]：阶段序号 1..4
 * - [endSec]：该阶段结束秒数 = 阶段序号 × 300（300 / 600 / 900 / 1200）
 * - [strokes]：该阶段下数（≥ 0）
 */
data class LogStage(
    val id: Long,
    val sessionId: Long,
    val stageIndex: Int,
    val endSec: Int,
    val strokes: Int,
)

/** 一条完整记录：记录主体 + 按阶段序号升序排列的阶段明细 */
data class LogRecord(
    val session: LogSession,
    val stages: List<LogStage>,
) {
    val id: Long get() = session.id
    val startedAt: Long get() = session.startedAt
    val endedAt: Long get() = session.endedAt
    val durationSec: Int get() = session.durationSec
    val stimulationType: StimulusType get() = session.stimulationType
    val stimulationLevel: StimulusLevel get() = session.stimulationLevel
    val ejaculated: Boolean get() = session.ejaculated
    val endReason: EndReason get() = session.endReason
    val stageCount: Int get() = session.stageCount
    val totalStrokes: Int get() = session.totalStrokes
    val createdAt: Long get() = session.createdAt

    /** 下数最高的阶段的下数（画图时算纵轴上限用）；没有阶段时为 0 */
    val maxStageStrokes: Int get() = stages.maxOfOrNull { it.strokes } ?: 0
}

/** 待保存的阶段草稿（由计时状态机生成，保存前统一校验） */
data class LogStageDraft(
    val stageIndex: Int,
    val endSec: Int,
    val strokes: Int,
)

/**
 * 待保存的一条记录草稿：一次计时只在点「完成」时用它一次性写入（记录 + 全部阶段），
 * 不留半成品记录。时长与总下数由阶段推导，不单独传入。
 */
data class LogRecordDraft(
    val startedAt: Long,
    val endedAt: Long,
    val stimulationType: StimulusType,
    val stimulationLevel: StimulusLevel,
    val ejaculated: Boolean,
    val endReason: EndReason,
    val stages: List<LogStageDraft>,
)

/** 整库备份快照：所有记录（每条记录自带按阶段序号升序的阶段明细） */
data class LogSnapshot(
    val records: List<LogRecord>,
)

/**
 * 校验阶段草稿（saveRecord 用）：
 * - 阶段数 1..4，阶段序号必须从 1 连续（1、2、3……）
 * - 阶段结束秒数必须 = 序号 × 300（落在 5 分钟节点上）
 * - 下数必须是 0..99999 的整数
 */
fun validateLogStageDrafts(stages: List<LogStageDraft>) {
    require(stages.size in 1..LOG_MAX_STAGES) { "阶段数需要在 1 到 $LOG_MAX_STAGES 之间" }
    stages.forEachIndexed { index, stage ->
        val expectedIndex = index + 1
        require(stage.stageIndex == expectedIndex) { "阶段序号必须从 1 连续" }
        require(stage.endSec == expectedIndex * LOG_STAGE_SECONDS) { "阶段结束时间必须是 5 分钟节点" }
        require(stage.strokes >= 0) { "下数不能为负数" }
        require(stage.strokes <= LOG_MAX_STROKES) { "下数最多 $LOG_MAX_STROKES_DIGITS 位" }
    }
}

/**
 * 校验一条待保存草稿：
 * 结束时间不能早于开始时间；阶段规则见 [validateLogStageDrafts]；
 * 到点自动结束（[EndReason.TIME_LIMIT]）只允许 4 个阶段、共 20 分钟（1200 秒）。
 */
fun validateLogDraft(draft: LogRecordDraft) {
    require(draft.endedAt >= draft.startedAt) { "结束时间不能早于开始时间" }
    validateLogStageDrafts(draft.stages)
    if (draft.endReason == EndReason.TIME_LIMIT) {
        require(draft.stages.size == LOG_MAX_STAGES && draft.stages.last().endSec == LOG_MAX_DURATION_SECONDS) {
            "到点自动结束只允许 4 个阶段、20 分钟"
        }
    }
}

/**
 * 校验一条完整记录（备份还原用）：
 * 在 [validateLogStageDrafts] 基础上，还要求阶段数、时长、总下数与阶段明细一致，
 * 阶段必须属于这条记录、id 合法正数。
 */
fun validateLogRecord(record: LogRecord) {
    val session = record.session
    val stages = record.stages
    require(session.id > 0) { "记录 id 不合法" }
    require(session.endedAt >= session.startedAt) { "结束时间不能早于开始时间" }
    require(session.stageCount in 1..LOG_MAX_STAGES) { "阶段数需要在 1 到 $LOG_MAX_STAGES 之间" }
    require(stages.size == session.stageCount) { "阶段数量与记录不一致" }
    stages.forEach { stage ->
        require(stage.id > 0) { "阶段 id 不合法" }
        require(stage.sessionId == session.id) { "阶段不属于这条记录" }
    }
    validateLogStageDrafts(stages.map { LogStageDraft(it.stageIndex, it.endSec, it.strokes) })
    val lastEndSec = stages.last().endSec
    require(session.durationSec == lastEndSec) { "时长必须等于最后阶段结束时间" }
    val total = stages.sumOf { it.strokes }
    require(session.totalStrokes == total) { "总下数必须等于各阶段下数之和" }
    if (session.endReason == EndReason.TIME_LIMIT) {
        require(session.stageCount == LOG_MAX_STAGES && session.durationSec == LOG_MAX_DURATION_SECONDS) {
            "到点自动结束只允许 4 个阶段、20 分钟"
        }
    }
}