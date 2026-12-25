package com.lifemanager.app.backup

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.lifemanager.app.data.backup.BackupManager
import com.lifemanager.app.data.docs.DocsRepository
import com.lifemanager.app.data.fitness.FitnessRepository
import com.lifemanager.app.data.log.EndReason
import com.lifemanager.app.data.log.LogRecordDraft
import com.lifemanager.app.data.log.LogRepository
import com.lifemanager.app.data.log.LogStageDraft
import com.lifemanager.app.data.log.StimulusLevel
import com.lifemanager.app.data.settings.SettingsRepository
import com.lifemanager.app.data.today.TodayRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** 全局备份（schemaVersion = 3）：四个模块全量导出 → 换机导入一致、v1/v2 兼容、坏文件不污染 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackupManagerTest {

    private lateinit var context: Context
    private lateinit var settings: SettingsRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        settings = SettingsRepository(context)
    }

    @After
    fun tearDown() = runBlocking {
        // 恢复默认设置，避免影响同进程里的其他测试
        settings.applySettings(
            JSONObject()
                .put("hiddenTabs", JSONArray())
                .put("themeMode", SettingsRepository.THEME_LIGHT)
                .put("timeFormat24h", true)
                .put("glassOpacity", SettingsRepository.DEFAULT_GLASS_OPACITY.toDouble())
        )
        Unit
    }

    private fun todayRepo(tag: String) = TodayRepository(context, dbName = "today_bk_$tag.db")

    private fun docsRepo(tag: String) = DocsRepository(
        context,
        dbName = "docs_bk_$tag.db",
        dirName = "docs_bk_$tag",
    )

    private fun fitnessRepo(tag: String) = FitnessRepository(
        context,
        dbName = "fitness_bk_$tag.db",
        dirName = "fitness_images_bk_$tag",
    )

    private fun logRepo(tag: String) = LogRepository(context, dbName = "log_bk_$tag.db")

    @Test
    fun fullBackup_restoresEveryModuleIdenticallyOnAnotherPhone() = runBlocking {
        val todayA = todayRepo("a")
        val docsA = docsRepo("a")
        val fitnessA = fitnessRepo("a")
        val day = LocalDate.of(2026, 12, 25)

        // 设置：深色、12 小时制、玻璃 0.75、隐藏记录 tab
        settings.applySettings(
            JSONObject()
                .put("hiddenTabs", JSONArray(listOf("log")))
                .put("themeMode", SettingsRepository.THEME_DARK)
                .put("timeFormat24h", false)
                .put("glassOpacity", 0.75)
        )

        // 今日待办：一条未完成、一条已完成
        todayA.addTask("买水", note = "2L", date = day)
        val doneId = todayA.addTask("跑步", date = day)
        todayA.setDone(doneId, true)

        // 文档：两篇（含不同大小写后缀）
        docsA.importDoc("攻略.md", "# 标题\n\n- 列表\n\n正文")
        docsA.importDoc("菜谱.MD", "西红柿炒蛋")

        // 健身：两个动作（一个带图片）、一个 3 天循环计划、各天安排（含单独设置）
        val imagesDirA = File(context.filesDir, "fitness_images_bk_a").apply { mkdirs() }
        File(imagesDirA, "pic1.jpg").writeBytes(byteArrayOf(1, 2, 3, 4, 5))
        val benchId = fitnessA.addExercise(
            name = "卧推",
            note = "胸",
            imageFiles = listOf("pic1.jpg"),
            defaultWeightKg = 60.0,
            defaultSets = 4,
            defaultReps = 8,
        )
        val planId = fitnessA.addPlan("三分化", 3)
        val entryId = fitnessA.addExerciseToDay(planId, 1, benchId)
        fitnessA.updatePlanExercise(entryId, weightKg = 62.5, sets = 5, reps = 6, applyToDefault = false)
        val squatId = fitnessA.addExercise("深蹲")
        fitnessA.addExerciseToDay(planId, 2, squatId)

        // 私密记录：两条（一条主动结束 2 阶段未射，一条 20 分钟到点强制结束 4 阶段射了）
        val logA = logRepo("a")
        val rec1Start = 1_766_000_000_000L
        logA.saveRecord(
            LogRecordDraft(
                startedAt = rec1Start,
                endedAt = rec1Start + 95_000L,
                stimulationLevel = StimulusLevel.LOW,
                ejaculated = false,
                endReason = EndReason.NORMAL,
                stages = listOf(LogStageDraft(1, 37, 20), LogStageDraft(2, 95, 28)),
            )
        )
        val rec2Start = rec1Start + 86_400_000L
        logA.saveRecord(
            LogRecordDraft(
                startedAt = rec2Start,
                endedAt = rec2Start + 1_200_000L,
                stimulationLevel = StimulusLevel.HIGH,
                ejaculated = true,
                endReason = EndReason.TIME_LIMIT,
                stages = listOf(
                    LogStageDraft(1, 300, 40),
                    LogStageDraft(2, 600, 55),
                    LogStageDraft(3, 900, 60),
                    LogStageDraft(4, 1200, 70),
                ),
            )
        )

        // 导出（手机 A）
        val backupJson = BackupManager(settings, todayA, docsA, fitnessA, logA).buildBackupJson()
        assertTrue(backupJson.contains("\"schemaVersion\": 3"))
        assertTrue(backupJson.contains("\"modules\""))
        assertTrue(backupJson.contains("\"today\""))
        assertTrue(backupJson.contains("\"docs\""))
        assertTrue(backupJson.contains("\"fitness\""))
        assertTrue(backupJson.contains("\"log\""))
        assertTrue(backupJson.contains("\"records\""))

        // 手机 B：全新的空仓库 + 不同的当前设置
        val todayB = todayRepo("b")
        val docsB = docsRepo("b")
        val fitnessB = fitnessRepo("b")
        val logB = logRepo("b")
        settings.applySettings(
            JSONObject()
                .put("hiddenTabs", JSONArray())
                .put("themeMode", SettingsRepository.THEME_LIGHT)
                .put("timeFormat24h", true)
                .put("glassOpacity", 0.3)
        )

        assertTrue(BackupManager(settings, todayB, docsB, fitnessB, logB).restoreBackupJson(backupJson))

        // 设置一致
        assertEquals(SettingsRepository.THEME_DARK, settings.themeMode.first())
        assertFalse(settings.timeFormat24h.first())
        assertEquals(0.75f, settings.glassOpacity.first(), 0.001f)
        assertEquals(setOf("log"), settings.hiddenTabIds.first())

        // 今日待办一致
        val tasksB = todayB.tasksOf(day).first()
        assertEquals(2, tasksB.size)
        assertTrue(tasksB.any { it.title == "买水" && it.note == "2L" && !it.done && it.completedAt == null })
        assertTrue(tasksB.any { it.title == "跑步" && it.done && it.completedAt != null })

        // 文档一致
        val docsBList = docsB.docs.first()
        assertEquals(setOf("攻略.md", "菜谱.md"), docsBList.map { it.fileName }.toSet())
        assertEquals("# 标题\n\n- 列表\n\n正文", docsB.read("攻略.md"))
        assertEquals("西红柿炒蛋", docsB.read("菜谱.md"))

        // 健身一致：动作、默认值、图片字节、计划、条目数值与跟随标记
        val exercisesB = fitnessB.exercises.first()
        assertEquals(setOf("卧推", "深蹲"), exercisesB.map { it.name }.toSet())
        val benchB = exercisesB.first { it.name == "卧推" }
        assertEquals("胸", benchB.note)
        assertEquals(listOf("pic1.jpg"), benchB.imageFiles)
        assertEquals(60.0, benchB.defaultWeightKg!!, 0.0)
        assertEquals(4, benchB.defaultSets)
        assertEquals(8, benchB.defaultReps)
        val imageFileB = fitnessB.imageFile("pic1.jpg")
        assertNotNull(imageFileB)
        assertTrue(imageFileB!!.isFile)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5), imageFileB.readBytes())

        val plansB = fitnessB.plans.first()
        assertEquals(1, plansB.size)
        assertEquals("三分化", plansB.first().name)
        assertEquals(3, plansB.first().cycleDays)
        val restoredPlanId = plansB.first().id
        val day1 = fitnessB.setsFor(restoredPlanId, 1).first()
        assertEquals(1, day1.size)
        assertEquals(62.5, day1.first().weightKg!!, 0.0)
        assertEquals(5, day1.first().sets)
        assertEquals(6, day1.first().reps)
        assertFalse(day1.first().followDefault)
        val day2 = fitnessB.setsFor(restoredPlanId, 2).first()
        assertEquals(1, day2.size)
        assertEquals(squatId, day2.first().exerciseId)
        assertTrue(day2.first().followDefault)
        assertTrue(fitnessB.setsFor(restoredPlanId, 3).first().isEmpty())

        // 私密记录一致：两条记录（按开始时间倒序）、时长/强度/是否射精/结束方式/各阶段秒数与下数
        val recordsB = logB.sessions.first()
        assertEquals(2, recordsB.size)
        val newest = recordsB[0]
        assertEquals(rec2Start, newest.startedAt)
        assertEquals(1200, newest.durationSec)
        assertEquals(StimulusLevel.HIGH, newest.stimulationLevel)
        assertTrue(newest.ejaculated)
        assertEquals(EndReason.TIME_LIMIT, newest.endReason)
        assertEquals(4, newest.stageCount)
        assertEquals(225, newest.totalStrokes)
        assertEquals(listOf(1, 2, 3, 4), newest.stages.map { it.stageIndex })
        assertEquals(
            listOf(300 to 40, 600 to 55, 900 to 60, 1200 to 70),
            newest.stages.map { it.endSec to it.strokes },
        )
        val older = recordsB[1]
        assertEquals(rec1Start, older.startedAt)
        assertEquals(95, older.durationSec)
        assertEquals(StimulusLevel.LOW, older.stimulationLevel)
        assertFalse(older.ejaculated)
        assertEquals(EndReason.NORMAL, older.endReason)
        assertEquals(2, older.stageCount)
        assertEquals(48, older.totalStrokes)
        assertEquals(
            listOf(37 to 20, 95 to 28),
            older.stages.map { it.endSec to it.strokes },
        )

        // 两个手机原来的仓库互不影响：A 的图片还在
        assertTrue(File(imagesDirA, "pic1.jpg").isFile)
    }

    @Test
    fun legacyV1Backup_restoresOnlySettings_andKeepsModuleData() = runBlocking {
        settings.setThemeMode(SettingsRepository.THEME_DARK)
        val settingsOnlyV1 = settings.buildBackupJson()
        assertTrue(settingsOnlyV1.contains("\"schemaVersion\": 1"))

        val todayA = todayRepo("v1")
        val docsA = docsRepo("v1")
        val fitnessA = fitnessRepo("v1")
        val logA = logRepo("v1")
        todayA.addTask("本机保留的待办")
        docsA.importDoc("本机保留.md", "内容")
        fitnessA.addExercise("本机保留的动作")
        logA.saveRecord(
            LogRecordDraft(
                startedAt = 1_700_000_000_000L,
                endedAt = 1_700_000_060_000L,
                stimulationLevel = StimulusLevel.MEDIUM,
                ejaculated = true,
                endReason = EndReason.NORMAL,
                stages = listOf(LogStageDraft(1, 60, 15)),
            )
        )

        // 改掉当前设置，再用 v1 备份恢复
        settings.setThemeMode(SettingsRepository.THEME_LIGHT)
        assertTrue(BackupManager(settings, todayA, docsA, fitnessA, logA).restoreBackupJson(settingsOnlyV1))

        assertEquals(SettingsRepository.THEME_DARK, settings.themeMode.first())
        assertEquals(1, todayA.tasksOf(LocalDate.now()).first().size)
        assertEquals("本机保留.md", docsA.docs.first().single().fileName)
        assertEquals("本机保留的动作", fitnessA.exercises.first().single().name)
        assertEquals(1, logA.sessions.first().size)
    }

    @Test
    fun legacyV2Backup_withoutLog_restoresOtherModules_andKeepsLocalLog() = runBlocking {
        // 手机 A 用当前版本导出，再改造成 v2 备份（去掉 modules.log、schemaVersion = 2）
        val todayA = todayRepo("v2a")
        val docsA = docsRepo("v2a")
        val fitnessA = fitnessRepo("v2a")
        val logA = logRepo("v2a")
        todayA.addTask("备份里的待办")
        docsA.importDoc("备份.md", "备份内容")
        fitnessA.addExercise("备份动作")
        logA.saveRecord(
            LogRecordDraft(
                startedAt = 1_700_000_000_000L,
                endedAt = 1_700_000_060_000L,
                stimulationLevel = StimulusLevel.LOW,
                ejaculated = false,
                endReason = EndReason.NORMAL,
                stages = listOf(LogStageDraft(1, 60, 12)),
            )
        )
        val root = JSONObject(BackupManager(settings, todayA, docsA, fitnessA, logA).buildBackupJson())
        assertEquals(3, root.getInt("schemaVersion"))
        root.put("schemaVersion", 2)
        root.getJSONObject("modules").remove("log")
        val v2Json = root.toString()

        // 手机 B 原本有自己的私密记录
        val todayB = todayRepo("v2b")
        val docsB = docsRepo("v2b")
        val fitnessB = fitnessRepo("v2b")
        val logB = logRepo("v2b")
        logB.saveRecord(
            LogRecordDraft(
                startedAt = 1_750_000_000_000L,
                endedAt = 1_750_000_120_000L,
                stimulationLevel = StimulusLevel.HIGH,
                ejaculated = true,
                endReason = EndReason.NORMAL,
                stages = listOf(LogStageDraft(1, 120, 33)),
            )
        )

        assertTrue(BackupManager(settings, todayB, docsB, fitnessB, logB).restoreBackupJson(v2Json))

        // v2 里的三块照常恢复
        assertEquals(listOf("备份里的待办"), todayB.tasksOf(LocalDate.now()).first().map { it.title })
        assertEquals("备份.md", docsB.docs.first().single().fileName)
        assertEquals("备份动作", fitnessB.exercises.first().single().name)
        // 本机的私密记录原封不动（v2 备份里没有 log）
        val kept = logB.sessions.first()
        assertEquals(1, kept.size)
        assertEquals(1_750_000_000_000L, kept.single().startedAt)
        assertEquals(StimulusLevel.HIGH, kept.single().stimulationLevel)
        assertEquals(listOf(120 to 33), kept.single().stages.map { it.endSec to it.strokes })
    }

    @Test
    fun invalidOrTamperedBackup_isRejected_andLeavesEverythingUntouched() = runBlocking {
        val todayA = todayRepo("bad")
        val docsA = docsRepo("bad")
        val fitnessA = fitnessRepo("bad")
        val logA = logRepo("bad")
        todayA.addTask("原有待办")
        docsA.importDoc("原有.md", "原有内容")
        val badExerciseId = fitnessA.addExercise("原有动作")
        val badPlanId = fitnessA.addPlan("原有计划", 3)
        fitnessA.addExerciseToDay(badPlanId, 1, badExerciseId)
        logA.saveRecord(
            LogRecordDraft(
                startedAt = 1_710_000_000_000L,
                endedAt = 1_710_000_080_000L,
                stimulationLevel = StimulusLevel.LOW,
                ejaculated = false,
                endReason = EndReason.NORMAL,
                stages = listOf(LogStageDraft(1, 80, 21)),
            )
        )
        val manager = BackupManager(settings, todayA, docsA, fitnessA, logA)
        val validJson = manager.buildBackupJson()

        // 不是备份 / 版本不支持 / 非法 JSON
        assertFalse(manager.restoreBackupJson("not json at all"))
        assertFalse(manager.restoreBackupJson("{\"app\":\"other\",\"schemaVersion\":3,\"settings\":{}}"))
        assertFalse(manager.restoreBackupJson("{\"app\":\"life-manager\",\"schemaVersion\":4,\"settings\":{}}"))
        assertFalse(manager.restoreBackupJson("{\"app\":\"life-manager\",\"schemaVersion\":3,\"settings\":{}}"))

        // 被篡改：文档文件名带路径穿越 → 整体拒绝，设置和四个模块都不动
        settings.setThemeMode(SettingsRepository.THEME_LIGHT)
        val tampered = validJson.replace("\"原有.md\"", "\"../evil.md\"")
        assertTrue(tampered != validJson)
        assertFalse(manager.restoreBackupJson(tampered))
        assertEquals(SettingsRepository.THEME_LIGHT, settings.themeMode.first())
        assertEquals(listOf("原有待办"), todayA.tasksOf(LocalDate.now()).first().map { it.title })
        assertEquals(listOf("原有.md"), docsA.docs.first().map { it.fileName })
        assertEquals(listOf("原有动作"), fitnessA.exercises.first().map { it.name })
        assertEquals(1, logA.sessions.first().size)

        // 被篡改：私密记录阶段 endSec = 0 → 整体拒绝，本机私密记录不动
        val badStageSec = JSONObject(validJson)
        badStageSec.getJSONObject("modules").getJSONObject("log").getJSONArray("records")
            .getJSONObject(0).getJSONArray("stages").getJSONObject(0).put("endSec", 0)
        assertFalse(manager.restoreBackupJson(badStageSec.toString()))
        assertEquals(listOf(80 to 21), logA.sessions.first().single().stages.map { it.endSec to it.strokes })

        // 被篡改：私密记录刺激强度不是合法枚举 → 整体拒绝
        val badLevel = JSONObject(validJson)
        badLevel.getJSONObject("modules").getJSONObject("log").getJSONArray("records")
            .getJSONObject(0).put("stimulationLevel", "EXTREME")
        assertFalse(manager.restoreBackupJson(badLevel.toString()))
        assertEquals(StimulusLevel.LOW, logA.sessions.first().single().stimulationLevel)

        // 被篡改：私密记录总下数与阶段之和不一致 → 整体拒绝
        val badTotal = JSONObject(validJson)
        badTotal.getJSONObject("modules").getJSONObject("log").getJSONArray("records")
            .getJSONObject(0).put("totalStrokes", 999)
        assertFalse(manager.restoreBackupJson(badTotal.toString()))
        assertEquals(21, logA.sessions.first().single().totalStrokes)

        // 被篡改：健身安排的 dayIndex 超出循环天数 → 整体拒绝
        val badDay = JSONObject(validJson)
        badDay.getJSONObject("modules").getJSONObject("fitness").getJSONArray("planExercises")
            .getJSONObject(0).put("dayIndex", 9)
        assertFalse(manager.restoreBackupJson(badDay.toString()))
        assertEquals(listOf("原有动作"), fitnessA.exercises.first().map { it.name })
    }
}