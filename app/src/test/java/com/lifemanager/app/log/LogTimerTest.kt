package com.lifemanager.app.log

import com.lifemanager.app.data.log.EndReason
import com.lifemanager.app.data.log.LOG_MAX_DURATION_SECONDS
import com.lifemanager.app.data.log.LOG_STAGE_SECONDS
import com.lifemanager.app.data.log.LogStageDraft
import com.lifemanager.app.data.log.LogTimerPhase
import com.lifemanager.app.data.log.LogTimerState
import com.lifemanager.app.data.log.StimulusLevel
import com.lifemanager.app.data.log.StimulusType
import com.lifemanager.app.data.log.formatTimerText
import com.lifemanager.app.data.log.validateLogDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 计时状态机（纯逻辑）：
 * 开始 00:00、5/10/15 分钟到节点自动暂停、填写下数期间保持暂停（不计入有效时长）、
 * 恢复后从节点继续、20 分钟强制结束（停 20:00、不可返回）、
 * 临时暂停（弹窗）不计时、回到前台越过多个节点时停在最早未记录的节点、草稿组装。
 */
class LogTimerTest {

    private val baseElapsed = 100_000L
    private val startedWall = 1_800_000_000_000L

    private fun started(): LogTimerState =
        LogTimerState().start(elapsedNow = baseElapsed, wallNow = startedWall)

    private fun LogTimerState.at(offsetMillis: Long): Long = baseElapsed + offsetMillis

    @Test
    fun start_runsFromZeroAtStageOne() {
        val idle = LogTimerState()
        assertEquals(LogTimerPhase.IDLE, idle.phase)
        assertSame(idle, idle.tick(baseElapsed + 999_999L))

        val s = started()
        assertEquals(LogTimerPhase.RUNNING, s.phase)
        assertEquals(0L, s.activeMillis)
        assertEquals(startedWall, s.startedAtWall)
        assertEquals(1, s.currentStage)
        assertEquals(0L, s.elapsedMillisAt(s.at(0L)))
        assertEquals("00:00", formatTimerText((s.elapsedMillisAt(s.at(0L)) / 1000L).toInt()))
        assertEquals(5_000L, s.elapsedMillisAt(s.at(5_000L)))
        assertEquals(299_999L, s.elapsedMillisAt(s.at(299_999L)))
    }

    @Test
    fun tick_beforeFiveMinutes_keepsRunningAndSameInstance() {
        val s = started()
        val ticked = s.tick(s.at(299_999L))
        assertSame(s, s.tick(s.at(120_000L)))
        assertEquals(LogTimerPhase.RUNNING, ticked.phase)
        assertEquals(299_999L, ticked.elapsedMillisAt(s.at(299_999L)))
        assertEquals(1, ticked.currentStage)
    }

    @Test
    fun tick_atFiveMinutes_pausesAtNode_andContinueFlow() {
        val node = started().tick(started().at(300_000L))
        assertEquals(LogTimerPhase.AT_NODE, node.phase)
        assertEquals(300_000L, node.activeMillis)
        assertEquals(-1L, node.runStartRealtime)
        assertEquals(1, node.currentStage)
        assertEquals(300_000L, node.elapsedMillisAt(node.at(9_000_000L))) // 停在节点，再久也不变

        // 停在节点上再 tick / pause 都不动
        assertSame(node, node.tick(node.at(999_999L)))
        assertSame(node, node.pause(node.at(999_999L)))
        assertEquals("05:00", formatTimerText((node.elapsedMillisAt(node.at(999_999L)) / 1000L).toInt()))

        // 点「继续」→ 进入填写框，计时保持暂停（这段时间不计入）
        val input = node.continueFromNode()
        assertEquals(LogTimerPhase.STROKE_INPUT, input.phase)
        assertEquals(300_000L, input.elapsedMillisAt(input.at(900_000L)))
        // 填写框点「返回」→ 回选择弹窗，仍暂停
        val back = input.backToNodeChoice()
        assertEquals(LogTimerPhase.AT_NODE, back.phase)
        assertEquals(300_000L, back.elapsedMillisAt(back.at(900_000L)))

        // 再次继续并提交下数：记录第 1 阶段下数，从点「继续」这一刻（elapsed=base+900_000）开始第 2 阶段
        val running2 = back.continueFromNode().submitStrokes(12, back.at(900_000L))
        assertEquals(LogTimerPhase.RUNNING, running2.phase)
        assertEquals(listOf(12), running2.recordedStrokes)
        assertEquals(300_000L, running2.activeMillis)
        assertEquals(2, running2.currentStage)
        assertEquals(300_000L, running2.elapsedMillisAt(running2.at(900_000L)))
        assertEquals(300_000L + 100_000L, running2.elapsedMillisAt(running2.at(1_000_000L)))

        // 第 2 阶段：再过 5 分钟到 600 秒节点
        assertEquals(LogTimerPhase.RUNNING, running2.tick(running2.at(1_199_999L)).phase)
        val node2 = running2.tick(running2.at(1_200_000L))
        assertEquals(LogTimerPhase.AT_NODE, node2.phase)
        assertEquals(600_000L, node2.activeMillis)
        assertEquals(2, node2.currentStage)
        assertEquals(2, node2.endStage)
    }

    @Test
    fun pause_duringDialog_isNotCounted_resumeContinuesFromPausePoint() {
        val s = started()
        // 计了 120 秒后暂停（例如按返回弹「本次正在进行中」）
        val paused = s.pause(s.at(120_000L))
        assertEquals(LogTimerPhase.PAUSED, paused.phase)
        assertEquals(120_000L, paused.activeMillis)
        assertEquals(-1L, paused.runStartRealtime)
        // 弹窗停留 10 分钟：不计时
        assertEquals(120_000L, paused.elapsedMillisAt(paused.at(720_000L)))
        assertSame(paused, paused.tick(paused.at(900_000L)))
        assertEquals("02:00", formatTimerText((paused.elapsedMillisAt(paused.at(900_000L)) / 1000L).toInt()))

        // 恢复：从暂停处继续。只有再计 180 秒才到 5 分钟节点
        val resumed = paused.resume(paused.at(720_000L))
        assertEquals(LogTimerPhase.RUNNING, resumed.phase)
        assertEquals(120_000L, resumed.elapsedMillisAt(resumed.at(720_000L)))
        assertEquals(LogTimerPhase.RUNNING, resumed.tick(resumed.at(720_000L + 179_999L)).phase)
        val node = resumed.tick(resumed.at(720_000L + 180_000L))
        assertEquals(LogTimerPhase.AT_NODE, node.phase)
        assertEquals(300_000L, node.activeMillis)
        assertEquals(1, node.currentStage)
    }

    @Test
    fun pause_whenNodeAlreadyPassed_goesStraightToNode() {
        val s = started()
        // 8 分钟时才按返回：先按真实流逝校正到 5 分钟节点，进入 AT_NODE 而不是 PAUSED
        val p = s.pause(s.at(480_000L))
        assertEquals(LogTimerPhase.AT_NODE, p.phase)
        assertEquals(300_000L, p.activeMillis)
        assertEquals(1, p.currentStage)

        // 到 20 分钟前（已记录 3 阶段）按返回同理：直接强制结束
        var r = s.tick(s.at(300_000L)).continueFromNode().submitStrokes(1, s.at(310_000L))
        r = r.tick(s.at(610_000L))
        assertEquals(LogTimerPhase.AT_NODE, r.phase)
        r = r.continueFromNode().submitStrokes(2, s.at(620_000L))
        r = r.tick(s.at(920_000L))
        assertEquals(LogTimerPhase.AT_NODE, r.phase)
        r = r.continueFromNode().submitStrokes(3, s.at(930_000L))
        val forced = r.pause(s.at(1_230_000L))
        assertEquals(LogTimerPhase.FORCED_END, forced.phase)
        assertEquals(1_200_000L, forced.activeMillis)
    }

    @Test
    fun resume_andPause_onlyWorkInExpectedPhases() {
        val s = started()
        assertSame(s, s.resume(s.at(1_000L))) // RUNNING 不能 resume
        val node = s.tick(s.at(300_000L))
        assertSame(node, node.resume(node.at(1_000L)))
        assertSame(node, node.pause(node.at(1_000L)))
        assertSame(s, s.continueFromNode()) // RUNNING 不能进填写
        assertSame(s, s.submitStrokes(1, s.at(1_000L)))
        assertSame(s, s.endFromNode())
        assertSame(s, s.backFromEndForm())
        assertSame(s, s.endFromPause())
        assertSame(s, s.backToNodeChoice())
    }

    @Test
    fun endFromNode_entersEndForm_allowsBackToChoice() {
        val node = started().tick(started().at(300_000L))
        val form = node.endFromNode()
        assertEquals(LogTimerPhase.END_FORM, form.phase)
        assertTrue(form.isAtNodeEnd)
        assertEquals(EndReason.NORMAL, form.endReason)
        assertEquals(1, form.endStage)
        // 结束表单期间计时一直暂停
        assertEquals(300_000L, form.elapsedMillisAt(form.at(3_000_000L)))
        assertSame(form, form.pause(form.at(3_000_000L)))
        assertSame(form, form.tick(form.at(3_000_000L)))
        // 5/10/15 分钟主动结束进入的表单可以「返回」回选择弹窗
        val back = form.backFromEndForm()
        assertEquals(LogTimerPhase.AT_NODE, back.phase)
        assertEquals(300_000L, back.activeMillis)
    }

    @Test
    fun endFromPause_midStage_formCannotGoBack_draftUsesCurrentStageBoundary() {
        val paused = started().pause(started().at(42_000L))
        assertEquals(LogTimerPhase.PAUSED, paused.phase)
        assertEquals(42_000L, paused.activeMillis)

        val form = paused.endFromPause()
        assertEquals(LogTimerPhase.END_FORM, form.phase)
        assertFalse(form.isAtNodeEnd)
        assertEquals(EndReason.NORMAL, form.endReason)
        assertEquals(1, form.endStage)
        // 中途结束进入的表单不可返回
        assertSame(form, form.backFromEndForm())
        assertEquals(42_000L, form.elapsedMillisAt(form.at(999_999L)))

        val draft = form.toRecordDraft(
            stimulationType = StimulusType.VISUAL,
            stimulationLevel = StimulusLevel.MEDIUM,
            ejaculated = true,
            finalStageStrokes = 8,
            endedAtWall = startedWall + 42_000L,
        )
        assertEquals(startedWall, draft.startedAt)
        assertEquals(startedWall + 42_000L, draft.endedAt)
        assertEquals(StimulusType.VISUAL, draft.stimulationType)
        assertEquals(StimulusLevel.MEDIUM, draft.stimulationLevel)
        assertTrue(draft.ejaculated)
        assertEquals(EndReason.NORMAL, draft.endReason)
        assertEquals(listOf(LogStageDraft(stageIndex = 1, endSec = 300, strokes = 8)), draft.stages)
        validateLogDraft(draft)
    }

    @Test
    fun threeStagesRecorded_thenTwentyMinutesForcesTimeLimitEnd() {
        var s = started()
        // 阶段 1：到 5 分钟 → 填 10
        s = s.tick(s.at(300_000L)).continueFromNode().submitStrokes(10, s.at(400_000L))
        // 阶段 2：到 10 分钟 → 填 20
        s = s.tick(s.at(700_000L)).continueFromNode().submitStrokes(20, s.at(800_000L))
        // 阶段 3：到 15 分钟 → 填 30
        s = s.tick(s.at(1_100_000L)).continueFromNode().submitStrokes(30, s.at(1_200_000L))
        assertEquals(listOf(10, 20, 30), s.recordedStrokes)
        assertEquals(4, s.currentStage)
        assertEquals(900_000L, s.activeMillis)
        assertEquals(LogTimerPhase.RUNNING, s.phase)

        // 第 4 阶段 4:59.999 仍在跑
        assertEquals(LogTimerPhase.RUNNING, s.tick(s.at(1_200_000L + 299_999L)).phase)

        // 到 20:00 → 直接强制结束，停在 20:00
        val forced = s.tick(s.at(1_200_000L + 300_000L))
        assertEquals(LogTimerPhase.FORCED_END, forced.phase)
        assertEquals(1_200_000L, forced.activeMillis)
        assertEquals(EndReason.TIME_LIMIT, forced.endReason)
        assertEquals(4, forced.endStage)
        assertEquals(1_200_000L, forced.elapsedMillisAt(forced.at(9_000_000L)))
        assertEquals("20:00", formatTimerText((forced.elapsedMillisAt(forced.at(9_000_000L)) / 1000L).toInt()))

        // 强制结束不可继续、不可返回、不可暂停
        assertSame(forced, forced.tick(forced.at(9_000_000L)))
        assertSame(forced, forced.backFromEndForm())
        assertSame(forced, forced.pause(forced.at(9_000_000L)))
        assertSame(forced, forced.continueFromNode())
        assertSame(forced, forced.resume(forced.at(9_000_000L)))

        val draft = forced.toRecordDraft(
            stimulationType = StimulusType.PSYCHOLOGICAL,
            stimulationLevel = StimulusLevel.HIGH,
            ejaculated = false,
            finalStageStrokes = 40,
            endedAtWall = startedWall + 1_500_000L,
        )
        assertEquals(EndReason.TIME_LIMIT, draft.endReason)
        assertEquals(4, draft.stages.size)
        assertEquals(listOf(1, 2, 3, 4), draft.stages.map { it.stageIndex })
        assertEquals(listOf(300, 600, 900, 1200), draft.stages.map { it.endSec })
        assertEquals(listOf(10, 20, 30, 40), draft.stages.map { it.strokes })
        assertEquals(LOG_MAX_DURATION_SECONDS, draft.stages.last().endSec)
        assertEquals(StimulusType.PSYCHOLOGICAL, draft.stimulationType)
        assertEquals(StimulusLevel.HIGH, draft.stimulationLevel)
        assertFalse(draft.ejaculated)
        validateLogDraft(draft)
    }

    @Test
    fun backgroundOvershoot_stopsAtEarliestUnrecordedNode() {
        val s = started()
        // 模拟 App 在后台待了 17 分钟，回来只 tick 一次：不要跳过阶段，停在最早的 5 分钟节点
        val t = s.tick(s.at(1_020_000L))
        assertEquals(LogTimerPhase.AT_NODE, t.phase)
        assertEquals(300_000L, t.activeMillis)
        assertEquals(1, t.currentStage)

        // 记录阶段 1 后再 tick 一次（又过了 10 分钟）：停在 10 分钟节点（阶段 2）
        val running2 = t.continueFromNode().submitStrokes(5, t.at(1_020_000L))
        val t2 = running2.tick(running2.at(1_020_000L + 600_000L))
        assertEquals(LogTimerPhase.AT_NODE, t2.phase)
        assertEquals(600_000L, t2.activeMillis)
        assertEquals(2, t2.currentStage)
    }

    @Test
    fun toRecordDraft_clampsEndedAt_andRejectsNegativeStrokes() {
        val node = started().tick(started().at(300_000L))
        val input = node.continueFromNode()
        try {
            input.submitStrokes(-1, input.at(400_000L))
            fail("负下数应该被拒绝")
        } catch (e: IllegalArgumentException) {
            assertEquals("下数不能为负数", e.message)
        }
        // 「0」合法
        val zero = input.submitStrokes(0, input.at(400_000L))
        assertEquals(listOf(0), zero.recordedStrokes)
        assertEquals(LogTimerPhase.RUNNING, zero.phase)

        // 走完 4 个阶段：下数全为 0 时草稿也合法
        val at600 = zero.tick(zero.at(700_000L))
        assertEquals(LogTimerPhase.AT_NODE, at600.phase)
        assertEquals(600_000L, at600.activeMillis)
        val stage2Done = at600.continueFromNode().submitStrokes(0, zero.at(800_000L))
        assertEquals(listOf(0, 0), stage2Done.recordedStrokes)
        assertEquals(600_000L, stage2Done.activeMillis)

        // 第 3 阶段到 15 分钟节点后主动点「结束」：草稿 3 个阶段（前两阶段取已记录的，最后用表单里填的）
        val at900 = stage2Done.tick(zero.at(1_100_000L))
        assertEquals(LogTimerPhase.AT_NODE, at900.phase)
        assertEquals(900_000L, at900.activeMillis)
        val form3 = at900.endFromNode()
        assertEquals(LogTimerPhase.END_FORM, form3.phase)
        assertTrue(form3.isAtNodeEnd)
        assertEquals(3, form3.endStage)
        val draft3 = form3.toRecordDraft(
            StimulusType.VISUAL,
            StimulusLevel.MEDIUM,
            ejaculated = true,
            finalStageStrokes = 11,
            endedAtWall = startedWall + 1_600_000L,
        )
        assertEquals(EndReason.NORMAL, draft3.endReason)
        assertEquals(3, draft3.stages.size)
        assertEquals(listOf(0, 0, 11), draft3.stages.map { it.strokes })
        assertEquals(listOf(300, 600, 900), draft3.stages.map { it.endSec })
        validateLogDraft(draft3)

        // 继续到第 4 阶段填 7，20 分钟强制结束：最后一阶段用表单里填的 0
        val after3 = form3.backFromEndForm().continueFromNode().submitStrokes(7, zero.at(1_200_000L))
        assertEquals(listOf(0, 0, 7), after3.recordedStrokes)
        val forced = after3.tick(zero.at(1_500_000L))
        assertEquals(LogTimerPhase.FORCED_END, forced.phase)
        val draft4 = forced.toRecordDraft(
            stimulationType = StimulusType.VISUAL,
            stimulationLevel = StimulusLevel.LOW,
            ejaculated = false,
            finalStageStrokes = 0,
            endedAtWall = startedWall - 10_000L, // 回到过去也至少等于开始时间
        )
        assertEquals(startedWall, draft4.endedAt)
        assertEquals(EndReason.TIME_LIMIT, draft4.endReason)
        assertEquals(4, draft4.stages.size)
        assertEquals(listOf(0, 0, 7, 0), draft4.stages.map { it.strokes })
        assertEquals(LOG_STAGE_SECONDS, draft4.stages.first().endSec)
        assertEquals(LOG_MAX_DURATION_SECONDS, draft4.stages.last().endSec)
        validateLogDraft(draft4)
    }

    @Test
    fun finish_marksFinished_andStopsTiming() {
        val form = started().tick(started().at(300_000L)).endFromNode()
        val finished = form.finish()
        assertEquals(LogTimerPhase.FINISHED, finished.phase)
        assertEquals(-1L, finished.runStartRealtime)
        assertSame(finished, finished.tick(finished.at(9_000_000L)))
        assertEquals(300_000L, finished.elapsedMillisAt(finished.at(9_000_000L)))
        assertTrue(finished.phase == LogTimerPhase.FINISHED)
    }
}