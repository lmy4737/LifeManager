package com.lifemanager.app.log

import com.lifemanager.app.data.log.EndReason
import com.lifemanager.app.data.log.LOG_MAX_DURATION_SECONDS
import com.lifemanager.app.data.log.LOG_MAX_STAGES
import com.lifemanager.app.data.log.LogRecordedStage
import com.lifemanager.app.data.log.LogStageDraft
import com.lifemanager.app.data.log.LogTimerPhase
import com.lifemanager.app.data.log.LogTimerState
import com.lifemanager.app.data.log.StimulusLevel
import com.lifemanager.app.data.log.formatTimerText
import com.lifemanager.app.data.log.validateLogDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 计时状态机（纯逻辑，不按固定 5 分钟提醒）：
 * 从 00:00 开始；点「继续」才结束当前阶段并填这一阶段下数（阶段长短任意，按整秒累计），
 * 填写和弹窗期间不计时；填完从此刻开始下一阶段；当前阶段不足 1 秒不能切阶段/结束；
 * 点「结束」进入结束表单（可返回继续）；20 分钟到点强制结束停在 20:00 不可返回；
 * 保存草稿组装（1..20 个阶段、时长 = 最后阶段结束秒数、TIME_LIMIT 要求 1200 秒）。
 */
class LogTimerTest {

    private val base = 100_000L
    private val startWall = 1_800_000_000_000L

    private fun started(): LogTimerState = LogTimerState().start(elapsedNow = base, wallNow = startWall)

    /** base 之后的第 [offsetMillis] 毫秒（elapsedRealtime 绝对值） */
    private fun at(offsetMillis: Long): Long = base + offsetMillis

    @Test
    fun start_runsFromZeroAtStageOne() {
        val idle = LogTimerState()
        assertEquals(LogTimerPhase.IDLE, idle.phase)
        assertSame(idle, idle.tick(at(999_999L)))
        assertEquals(LogTimerPhase.FINISHED, idle.finish().phase)

        val s = started()
        assertEquals(LogTimerPhase.RUNNING, s.phase)
        assertEquals(0L, s.activeMillis)
        assertEquals(startWall, s.startedAtWall)
        assertEquals(1, s.currentStage)
        assertEquals(0, s.lastRecordedEndSec)
        assertTrue(s.canContinueToNextStage)
        assertEquals(0L, s.elapsedMillisAt(at(0L)))
        assertEquals("00:00", formatTimerText(s.elapsedSecondsAt(at(0L))))
        assertEquals(5_000L, s.elapsedMillisAt(at(5_000L)))
        assertEquals(4, s.elapsedSecondsAt(at(4_999L)))
        assertEquals(5, s.elapsedSecondsAt(at(5_000L)))
        assertEquals(1_199, s.elapsedSecondsAt(at(1_199_999L)))
    }

    @Test
    fun tick_beforeTwentyMinutes_keepsRunningAndSameInstance() {
        val s = started()
        assertSame(s, s.tick(at(0L)))
        assertSame(s, s.tick(at(120_000L)))
        assertSame(s, s.tick(at(1_199_999L)))
        assertEquals(1, s.currentStage)
    }

    @Test
    fun tick_atTwentyMinutes_forcesTimeLimitEnd() {
        val forced = started().tick(at(1_200_000L))
        assertEquals(LogTimerPhase.FORCED_END, forced.phase)
        assertEquals(1_200_000L, forced.activeMillis)
        assertEquals(-1L, forced.runStartRealtime)
        assertEquals(EndReason.TIME_LIMIT, forced.endReason)
        assertEquals("20:00", formatTimerText(forced.elapsedSecondsAt(at(9_000_000L))))
        assertEquals(1_200_000L, forced.elapsedMillisAt(at(9_000_000L)))

        // 强制结束后不可继续、不可返回、不可暂停、不可再点按钮
        assertSame(forced, forced.tick(at(9_000_000L)))
        assertSame(forced, forced.pause(at(9_000_000L)))
        assertSame(forced, forced.requestNextStage(at(9_000_000L)))
        assertSame(forced, forced.openEndForm(at(9_000_000L)))
        assertSame(forced, forced.backFromEndForm(at(9_000_000L)))
        assertSame(forced, forced.resume(at(9_000_000L)))
        assertSame(forced, forced.backFromStrokeInput(at(9_000_000L)))
    }

    @Test
    fun continueButton_cutsStageAtArbitraryTime_notFixedFiveMinutes() {
        val s = started()

        // 计到 42 秒点「继续」：进入填写框，计时暂停在 42 秒
        val input1 = s.requestNextStage(at(42_000L))
        assertEquals(LogTimerPhase.STROKE_INPUT, input1.phase)
        assertEquals(42_000L, input1.activeMillis)
        assertEquals(-1L, input1.runStartRealtime)
        assertEquals(1, input1.currentStage)
        // 填写期间再过 15 分钟也不计时
        assertEquals(42_000L, input1.elapsedMillisAt(at(900_000L)))
        assertSame(input1, input1.tick(at(900_000L)))

        // 填写框点「返回」：不记录这个阶段，回到计时继续（从 42 秒整处接着走）
        val back = input1.backFromStrokeInput(at(200_000L))
        assertEquals(LogTimerPhase.RUNNING, back.phase)
        assertEquals(at(200_000L), back.runStartRealtime)
        assertEquals(42_000L, back.activeMillis)
        assertTrue(back.recordedStages.isEmpty())
        assertEquals(42_000L, back.elapsedMillisAt(at(200_000L)))
        assertEquals(55_000L, back.elapsedMillisAt(at(213_000L)))

        // 再计到 55 秒点「继续」→ 填 12 → 点「继续」：记下第 1 阶段（结束秒数 55），从此刻开始第 2 阶段
        val input2 = back.requestNextStage(at(213_000L))
        assertEquals(LogTimerPhase.STROKE_INPUT, input2.phase)
        assertEquals(55_000L, input2.activeMillis)
        val run2 = input2.submitStrokes(12, elapsedNow = at(500_000L))
        assertEquals(LogTimerPhase.RUNNING, run2.phase)
        assertEquals(listOf(LogRecordedStage(endSec = 55, strokes = 12)), run2.recordedStages)
        assertEquals(55_000L, run2.activeMillis)
        assertEquals(at(500_000L), run2.runStartRealtime)
        assertEquals(2, run2.currentStage)
        assertEquals(55, run2.lastRecordedEndSec)
        assertEquals(55_000L, run2.elapsedMillisAt(at(500_000L)))
        assertEquals(67_000L, run2.elapsedMillisAt(at(512_000L)))

        // 第 2 阶段再计 20 秒（累计 75 秒）点「继续」→ 填 3 → 第 3 阶段
        val input3 = run2.requestNextStage(at(520_000L))
        assertEquals(LogTimerPhase.STROKE_INPUT, input3.phase)
        assertEquals(75_000L, input3.activeMillis)
        val run3 = input3.submitStrokes(3, elapsedNow = at(600_000L))
        assertEquals(
            listOf(LogRecordedStage(55, 12), LogRecordedStage(75, 3)),
            run3.recordedStages,
        )
        assertEquals(3, run3.currentStage)
        assertEquals(75, run3.lastRecordedEndSec)
        assertEquals(75_000L, run3.elapsedMillisAt(at(600_000L)))
        assertEquals(105_000L, run3.elapsedMillisAt(at(630_000L)))

        // 阶段结束秒数由用户自己决定，不是 5 分钟节点（55、75 秒都不是 300 的倍数）
        assertEquals(listOf(55, 75), run3.recordedStages.map { it.endSec })
    }

    @Test
    fun continueButton_allowsMoreThanFourStages() {
        var s = started()
        // 连续切 6 个阶段（每段 10 秒），不再有「最多 4 个阶段」的限制
        var cursor = at(0L)
        for (index in 1..6) {
            cursor += 10_000L
            s = s.requestNextStage(cursor).submitStrokes(index, cursor)
        }
        assertEquals(LogTimerPhase.RUNNING, s.phase)
        assertEquals(6, s.recordedStages.size)
        assertEquals(7, s.currentStage)
        assertEquals(listOf(10, 20, 30, 40, 50, 60), s.recordedStages.map { it.endSec })
        assertEquals(listOf(1, 2, 3, 4, 5, 6), s.recordedStages.map { it.strokes })
        assertEquals(60_000L, s.activeMillis)
    }

    @Test
    fun stage_requiresAtLeastOneSecondBeforeContinueOrEnd() {
        val s = started()
        // 0.5 秒 / 0.999 秒时点「继续」：不足 1 秒，忽略
        assertSame(s, s.requestNextStage(at(500L)))
        assertSame(s, s.requestNextStage(at(999L)))
        assertEquals(LogTimerPhase.RUNNING, s.requestNextStage(at(999L)).phase)

        // 满 1 秒后可以切阶段
        val input = s.requestNextStage(at(1_000L))
        assertEquals(LogTimerPhase.STROKE_INPUT, input.phase)
        assertEquals(1_000L, input.activeMillis)

        // 第 2 阶段刚开始（累计仍是 1 秒）：点「继续」/「结束」都被忽略
        val run2 = input.submitStrokes(5, elapsedNow = at(50_000L))
        assertSame(run2, run2.requestNextStage(at(50_500L)))
        assertSame(run2, run2.openEndForm(at(50_999L)))
        assertEquals(LogTimerPhase.RUNNING, run2.openEndForm(at(50_999L)).phase)

        // 第 2 阶段满 1 秒（累计 2 秒）后可以结束
        val form = run2.openEndForm(at(51_000L))
        assertEquals(LogTimerPhase.END_FORM, form.phase)
        assertEquals(2_000L, form.activeMillis)
    }

    @Test
    fun pause_duringExitDialog_isNotCounted_resumeContinuesFromPausePoint() {
        val s = started()
        // 计了 120 秒后按返回，弹「本次正在进行中」期间暂停
        val paused = s.pause(at(120_000L))
        assertEquals(LogTimerPhase.PAUSED, paused.phase)
        assertEquals(120_000L, paused.activeMillis)
        assertEquals(-1L, paused.runStartRealtime)
        // 弹窗停留 10 分钟：不计时
        assertEquals(120_000L, paused.elapsedMillisAt(at(720_000L)))
        assertSame(paused, paused.tick(at(900_000L)))

        // 点「继续计时」：从暂停处继续。再计 30 秒才累计到 150 秒（2:30），不是 5 分钟节点
        val resumed = paused.resume(at(720_000L))
        assertEquals(LogTimerPhase.RUNNING, resumed.phase)
        assertEquals(120_000L, resumed.elapsedMillisAt(at(720_000L)))
        assertEquals(150_000L, resumed.elapsedMillisAt(at(750_000L)))
        assertEquals(LogTimerPhase.RUNNING, resumed.tick(at(750_000L)).phase)

        // 150 秒点「继续」：进入填写框停在 150 秒
        val input = resumed.requestNextStage(at(750_000L))
        assertEquals(LogTimerPhase.STROKE_INPUT, input.phase)
        assertEquals(150_000L, input.activeMillis)
    }

    @Test
    fun pause_whenTwentyMinutesReached_goesStraightToForcedEnd() {
        val s = started()
        val p = s.pause(at(1_300_000L))
        assertEquals(LogTimerPhase.FORCED_END, p.phase)
        assertEquals(1_200_000L, p.activeMillis)
        assertEquals(EndReason.TIME_LIMIT, p.endReason)
    }

    @Test
    fun openEndForm_fromRunning_pausesAtActualTime_andBackResumes() {
        val s = started()
        // 计到 65.7 秒点「结束本次」：进入结束表单，计时保持暂停
        val form = s.openEndForm(at(65_700L))
        assertEquals(LogTimerPhase.END_FORM, form.phase)
        assertEquals(65_700L, form.activeMillis)
        assertEquals(-1L, form.runStartRealtime)
        assertEquals(EndReason.NORMAL, form.endReason)
        assertEquals(1, form.currentStage)
        assertEquals(65_700L, form.elapsedMillisAt(at(999_999L)))
        assertSame(form, form.openEndForm(at(999_999L)))
        assertSame(form, form.pause(at(999_999L)))
        assertSame(form, form.tick(at(999_999L)))

        val draft = form.toRecordDraft(
            stimulationLevel = StimulusLevel.MEDIUM,
            ejaculated = true,
            finalStageStrokes = 8,
            endedAtWall = startWall + 65_700L,
        )
        assertEquals(startWall, draft.startedAt)
        assertEquals(startWall + 65_700L, draft.endedAt)
        assertEquals(StimulusLevel.MEDIUM, draft.stimulationLevel)
        assertTrue(draft.ejaculated)
        assertEquals(EndReason.NORMAL, draft.endReason)
        // 结束秒数取整秒 65（65.7 秒 → 65 秒）
        assertEquals(listOf(LogStageDraft(stageIndex = 1, endSec = 65, strokes = 8)), draft.stages)
        validateLogDraft(draft)

        // 点「返回」：回到计时继续当前阶段（从 65.7 秒接着计）
        val back = form.backFromEndForm(at(900_000L))
        assertEquals(LogTimerPhase.RUNNING, back.phase)
        assertEquals(at(900_000L), back.runStartRealtime)
        assertEquals(65_700L, back.activeMillis)
        assertEquals(65_700L, back.elapsedMillisAt(at(900_000L)))
        assertEquals(70_000L, back.elapsedMillisAt(at(904_300L)))
        // 4.3 秒后累计到 70 秒整，点「继续」停在 70 秒
        val input = back.requestNextStage(at(904_300L))
        assertEquals(LogTimerPhase.STROKE_INPUT, input.phase)
        assertEquals(70_000L, input.activeMillis)
    }

    @Test
    fun openEndForm_fromPaused_works_andZeroSecondIsRejected() {
        // 刚开始 0.5 秒就按返回：暂停在 0.5 秒
        val pausedTooEarly = started().pause(at(500L))
        assertEquals(LogTimerPhase.PAUSED, pausedTooEarly.phase)
        assertEquals(500L, pausedTooEarly.activeMillis)
        // 不足 1 秒不能进入结束表单，保持暂停原样
        assertSame(pausedTooEarly, pausedTooEarly.openEndForm(at(50_000L)))
        assertEquals(LogTimerPhase.PAUSED, pausedTooEarly.openEndForm(at(50_000L)).phase)

        // 恢复后再计 0.5 秒满 1 秒，就可以结束（累计 1 秒）
        val resumed = pausedTooEarly.resume(at(50_000L))
        assertEquals(LogTimerPhase.RUNNING, resumed.openEndForm(at(50_000L)).phase) // 此刻仍是 0.5 秒
        val form = resumed.openEndForm(at(50_500L))
        assertEquals(LogTimerPhase.END_FORM, form.phase)
        assertEquals(1_000L, form.activeMillis)

        // 暂停在 45 秒时也可以直接点「结束本次」
        val paused = started().pause(at(45_000L))
        val formFromPause = paused.openEndForm(at(60_000L))
        assertEquals(LogTimerPhase.END_FORM, formFromPause.phase)
        assertEquals(45_000L, formFromPause.activeMillis)
        assertEquals(EndReason.NORMAL, formFromPause.endReason)

        // 结束时间早于开始时间时会被抬到开始时间
        val draft = formFromPause.toRecordDraft(
            stimulationLevel = StimulusLevel.LOW,
            ejaculated = false,
            finalStageStrokes = 0,
            endedAtWall = startWall - 10_000L,
        )
        assertEquals(startWall, draft.endedAt)
        assertEquals(listOf(LogStageDraft(1, 45, 0)), draft.stages)
        validateLogDraft(draft)
    }

    @Test
    fun manualStages_thenForcedEndAtTwentyMinutes_buildsTimeLimitDraft() {
        // 阶段 1：计到 37 秒点「继续」，填 4，点「继续」时刻 elapsed = 40 秒
        var s = started().requestNextStage(at(37_000L)).submitStrokes(4, at(40_000L))
        assertEquals(listOf(LogRecordedStage(37, 4)), s.recordedStages)
        assertEquals(37_000L, s.activeMillis)

        // 阶段 2：从 40 秒处继续计 500 秒（累计 537 秒）点「继续」，填 11，elapsed = 540 秒
        s = s.requestNextStage(at(540_000L))
        assertEquals(LogTimerPhase.STROKE_INPUT, s.phase)
        assertEquals(537_000L, s.activeMillis)
        s = s.submitStrokes(11, at(540_000L))
        assertEquals(listOf(LogRecordedStage(37, 4), LogRecordedStage(537, 11)), s.recordedStages)
        assertEquals(3, s.currentStage)

        // 阶段 3 从 540 秒处继续，还差 663 秒到 20:00
        assertEquals(LogTimerPhase.RUNNING, s.tick(at(1_202_999L)).phase)
        val forced = s.tick(at(1_203_000L))
        assertEquals(LogTimerPhase.FORCED_END, forced.phase)
        assertEquals(1_200_000L, forced.activeMillis)
        assertEquals(EndReason.TIME_LIMIT, forced.endReason)
        assertEquals(3, forced.currentStage)
        assertEquals("20:00", formatTimerText(forced.elapsedSecondsAt(at(2_000_000L))))

        // 第 3 阶段（最后一个阶段）填 9
        val draft = forced.toRecordDraft(
            stimulationLevel = StimulusLevel.HIGH,
            ejaculated = false,
            finalStageStrokes = 9,
            endedAtWall = startWall + 1_300_000L,
        )
        assertEquals(EndReason.TIME_LIMIT, draft.endReason)
        assertEquals(StimulusLevel.HIGH, draft.stimulationLevel)
        assertFalse(draft.ejaculated)
        assertEquals(3, draft.stages.size)
        assertEquals(listOf(1, 2, 3), draft.stages.map { it.stageIndex })
        assertEquals(listOf(37, 537, LOG_MAX_DURATION_SECONDS), draft.stages.map { it.endSec })
        assertEquals(listOf(4, 11, 9), draft.stages.map { it.strokes })
        validateLogDraft(draft)
    }

    @Test
    fun submitStrokes_validatesRangeAndAllowsZero() {
        val input = started().requestNextStage(at(10_000L))
        assertEquals(LogTimerPhase.STROKE_INPUT, input.phase)

        try {
            input.submitStrokes(-1, at(20_000L))
            fail("负下数应该被拒绝")
        } catch (e: IllegalArgumentException) {
            assertEquals("下数不能为负数", e.message)
        }
        try {
            input.submitStrokes(100_000, at(20_000L))
            fail("超过 5 位的下数应该被拒绝")
        } catch (e: IllegalArgumentException) {
            assertEquals("下数最多 5 位", e.message)
        }

        // 「0」合法；99999 合法
        val zero = input.submitStrokes(0, at(20_000L))
        assertEquals(listOf(LogRecordedStage(10, 0)), zero.recordedStages)
        assertEquals(LogTimerPhase.RUNNING, zero.phase)

        val max = started().requestNextStage(at(10_000L)).submitStrokes(99_999, at(20_000L))
        assertEquals(listOf(LogRecordedStage(10, 99_999)), max.recordedStages)
    }

    @Test
    fun stageCount_isCappedAtMaxStages() {
        var s = started()
        var cursor = at(0L)
        // 连续记录 LOG_MAX_STAGES - 1 个阶段（每个 1 秒）
        for (index in 1 until LOG_MAX_STAGES) {
            cursor += 1_000L
            s = s.requestNextStage(cursor).submitStrokes(1, cursor)
        }
        assertEquals(LOG_MAX_STAGES - 1, s.recordedStages.size)
        assertEquals(LOG_MAX_STAGES, s.currentStage)
        assertFalse(s.canContinueToNextStage)
        // 已到上限：再点「继续」无效（保持原状态）
        assertSame(s, s.requestNextStage(cursor + 1_000L))

        // 当前是第 LOG_MAX_STAGES 阶段：到 20:00 强制结束，草稿包含满额阶段
        val forced = s.tick(at(1_200_000L))
        assertEquals(LogTimerPhase.FORCED_END, forced.phase)
        assertEquals(LOG_MAX_STAGES, forced.currentStage)
        val draft = forced.toRecordDraft(
            stimulationLevel = StimulusLevel.LOW,
            ejaculated = false,
            finalStageStrokes = 7,
            endedAtWall = startWall + 1_500_000L,
        )
        assertEquals(LOG_MAX_STAGES, draft.stages.size)
        assertEquals(listOf(1, 2, 3), draft.stages.take(3).map { it.endSec })
        assertEquals(LOG_MAX_DURATION_SECONDS, draft.stages.last().endSec)
        assertEquals(7, draft.stages.last().strokes)
        validateLogDraft(draft)
    }

    @Test
    fun phaseGuards_onlyReactInExpectedPhases() {
        val s = started()
        assertSame(s, s.resume(at(1_000L))) // RUNNING 不能 resume
        assertSame(s, s.backFromStrokeInput(at(1_000L)))
        assertSame(s, s.backFromEndForm(at(1_000L)))
        assertSame(s, s.submitStrokes(1, at(1_000L)))

        val paused = s.pause(at(5_000L))
        assertSame(paused, paused.backFromEndForm(at(6_000L)))
        assertSame(paused, paused.requestNextStage(at(6_000L)))
        assertSame(paused, paused.backFromStrokeInput(at(6_000L)))
        assertSame(paused, paused.submitStrokes(1, at(6_000L)))

        val input = s.requestNextStage(at(5_000L))
        assertSame(input, input.resume(at(6_000L)))
        assertSame(input, input.pause(at(6_000L)))
        assertSame(input, input.openEndForm(at(6_000L)))
        assertSame(input, input.backFromEndForm(at(6_000L)))
        assertSame(input, input.requestNextStage(at(6_000L)))

        val form = s.openEndForm(at(5_000L))
        assertSame(form, form.resume(at(6_000L)))
        assertSame(form, form.pause(at(6_000L)))
        assertSame(form, form.requestNextStage(at(6_000L)))
        assertSame(form, form.backFromStrokeInput(at(6_000L)))
        assertSame(form, form.submitStrokes(1, at(6_000L)))
    }

    @Test
    fun finish_marksFinished_andStopsEverything() {
        val form = started().openEndForm(at(65_000L))
        val finished = form.finish()
        assertEquals(LogTimerPhase.FINISHED, finished.phase)
        assertEquals(-1L, finished.runStartRealtime)
        assertSame(finished, finished.tick(at(9_000_000L)))
        assertSame(finished, finished.pause(at(9_000_000L)))
        assertEquals(65_000L, finished.elapsedMillisAt(at(9_000_000L)))
    }
}