package com.lifemanager.app.backup

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.lifemanager.app.data.background.BackgroundRepository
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
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate

/**
 * 全局备份（schemaVersion = 4）：四个模块 + 自定义背景全量导出 → 换机导入一致、
 * v1/v2/v3 兼容且保留本机自定义背景、损坏/非法背景图整份拒绝且本机不动。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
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

    private fun backgroundRepo(tag: String): BackgroundRepository {
        val dir = File(context.filesDir, "backgrounds_bk_$tag")
        dir.deleteRecursively()
        return BackgroundRepository(context, dirName = "backgrounds_bk_$tag")
    }

    /** 生成一张真实可解码的 JPEG（归一化后的背景图同样必须能通过完整解码校验） */
    private fun makeJpeg(width: Int, height: Int, color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        val out = ByteArrayOutputStream()
        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out))
        bitmap.recycle()
        return out.toByteArray()
    }

    @Test
    fun fullBackup_restoresEveryModuleAndBackgroundIdenticallyOnAnotherPhone() = runBlocking {
        val todayA = todayRepo("a")
        val docsA = docsRepo("a")
        val fitnessA = fitnessRepo("a")
        val logA = logRepo("a")
        val backgroundA = backgroundRepo("a")
        val day = LocalDate.of(2026, 12, 25)

        // 设置：深色、12 小时制、玻璃 0.75、隐藏记录 tab
        settings.applySettings(
            JSONObject()
                .put("hiddenTabs", JSONArray(listOf("log")))
                .put("themeMode", SettingsRepository.THEME_DARK)
                .put("timeFormat24h", false)
                .put("glassOpacity", 0.75)
        )

        // 自定义背景（归一化后的 JPEG 字节）
        val backgroundBytesA = makeJpeg(600, 1200, Color.rgb(24, 96, 168))
        assertTrue(backgroundA.replaceFromBackup(backgroundBytesA))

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
        val backupJson = BackupManager(settings, todayA, docsA, fitnessA, logA, backgroundA).buildBackupJson()
        assertTrue(backupJson.contains("\"schemaVersion\": 4"))
        assertTrue(backupJson.contains("\"modules\""))
        assertTrue(backupJson.contains("\"today\""))
        assertTrue(backupJson.contains("\"docs\""))
        assertTrue(backupJson.contains("\"fitness\""))
        assertTrue(backupJson.contains("\"log\""))
        assertTrue(backupJson.contains("\"records\""))
        assertTrue(backupJson.contains("\"background\""))
        val exportedBackground = JSONObject(backupJson).getJSONObject("background")
        assertEquals("jpeg", exportedBackground.getString("format"))
        assertTrue(exportedBackground.getString("data").isNotEmpty())

        // 手机 B：全新的空仓库 + 不同的当前设置 + 本机原有另一张自定义背景
        val todayB = todayRepo("b")
        val docsB = docsRepo("b")
        val fitnessB = fitnessRepo("b")
        val logB = logRepo("b")
        val backgroundB = backgroundRepo("b")
        val oldBackgroundB = makeJpeg(600, 1200, Color.rgb(200, 30, 30))
        assertTrue(backgroundB.replaceFromBackup(oldBackgroundB))
        settings.applySettings(
            JSONObject()
                .put("hiddenTabs", JSONArray())
                .put("themeMode", SettingsRepository.THEME_LIGHT)
                .put("timeFormat24h", true)
                .put("glassOpacity", 0.3)
        )

        assertTrue(BackupManager(settings, todayB, docsB, fitnessB, logB, backgroundB).restoreBackupJson(backupJson))

        // 设置一致
        assertEquals(SettingsRepository.THEME_DARK, settings.themeMode.first())
        assertFalse(settings.timeFormat24h.first())
        assertEquals(0.75f, settings.glassOpacity.first(), 0.001f)
        assertEquals(setOf("log"), settings.hiddenTabIds.first())

        // 自定义背景一致：B 的本机背景被替换为 A 的归一化背景图字节，文件落在 B 的私有目录
        assertTrue(backgroundB.state.value.hasCustomBackground)
        assertArrayEquals(backgroundBytesA, backgroundB.readImageBytes())
        assertTrue(File(context.filesDir, "backgrounds_bk_b/background.jpg").isFile)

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
    fun v4BackupWithoutCustomBackground_clearsLocalBackgroundOnRestore() = runBlocking {
        val todayA = todayRepo("v4empty-a")
        val docsA = docsRepo("v4empty-a")
        val fitnessA = fitnessRepo("v4empty-a")
        val logA = logRepo("v4empty-a")
        val backgroundA = backgroundRepo("v4empty-a")

        val root = JSONObject(BackupManager(settings, todayA, docsA, fitnessA, logA, backgroundA).buildBackupJson())
        assertEquals(4, root.getInt("schemaVersion"))
        assertTrue(root.isNull("background"))
        val backupJson = root.toString()

        // 手机 B 原本有自定义背景
        val todayB = todayRepo("v4empty-b")
        val docsB = docsRepo("v4empty-b")
        val fitnessB = fitnessRepo("v4empty-b")
        val logB = logRepo("v4empty-b")
        val backgroundB = backgroundRepo("v4empty-b")
        assertTrue(backgroundB.replaceFromBackup(makeJpeg(600, 1200, Color.rgb(90, 90, 90))))
        assertTrue(backgroundB.state.value.hasCustomBackground)

        assertTrue(BackupManager(settings, todayB, docsB, fitnessB, logB, backgroundB).restoreBackupJson(backupJson))
        // v4 是整机覆盖：备份里没有自定义背景 → 本机恢复默认背景
        assertFalse(backgroundB.state.value.hasCustomBackground)
        assertEquals(null, backgroundB.readImageBytes())
    }

    @Test
    fun legacyV1Backup_restoresOnlySettings_andKeepsModuleDataAndLocalBackground() = runBlocking {
        settings.setThemeMode(SettingsRepository.THEME_DARK)
        val settingsOnlyV1 = settings.buildBackupJson()
        assertTrue(settingsOnlyV1.contains("\"schemaVersion\": 1"))

        val todayA = todayRepo("v1")
        val docsA = docsRepo("v1")
        val fitnessA = fitnessRepo("v1")
        val logA = logRepo("v1")
        val backgroundA = backgroundRepo("v1")
        val localBackground = makeJpeg(600, 1200, Color.rgb(15, 80, 50))
        assertTrue(backgroundA.replaceFromBackup(localBackground))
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
        assertTrue(
            BackupManager(settings, todayA, docsA, fitnessA, logA, backgroundA).restoreBackupJson(settingsOnlyV1)
        )

        assertEquals(SettingsRepository.THEME_DARK, settings.themeMode.first())
        assertEquals(1, todayA.tasksOf(LocalDate.now()).first().size)
        assertEquals("本机保留.md", docsA.docs.first().single().fileName)
        assertEquals("本机保留的动作", fitnessA.exercises.first().single().name)
        assertEquals(1, logA.sessions.first().size)
        // v1 旧备份不动本机自定义背景
        assertArrayEquals(localBackground, backgroundA.readImageBytes())
    }

    @Test
    fun legacyV2Backup_withoutLog_restoresOtherModules_andKeepsLocalLogAndBackground() = runBlocking {
        // 手机 A 用当前版本导出，再改造成 v2 备份（去掉 modules.log 与 background、schemaVersion = 2）
        val todayA = todayRepo("v2a")
        val docsA = docsRepo("v2a")
        val fitnessA = fitnessRepo("v2a")
        val logA = logRepo("v2a")
        val backgroundA = backgroundRepo("v2a")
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
        val root = JSONObject(BackupManager(settings, todayA, docsA, fitnessA, logA, backgroundA).buildBackupJson())
        assertEquals(4, root.getInt("schemaVersion"))
        root.put("schemaVersion", 2)
        root.getJSONObject("modules").remove("log")
        root.remove("background")
        val v2Json = root.toString()

        // 手机 B 原本有自己的私密记录与自定义背景
        val todayB = todayRepo("v2b")
        val docsB = docsRepo("v2b")
        val fitnessB = fitnessRepo("v2b")
        val logB = logRepo("v2b")
        val backgroundB = backgroundRepo("v2b")
        val localBackground = makeJpeg(600, 1200, Color.rgb(180, 40, 120))
        assertTrue(backgroundB.replaceFromBackup(localBackground))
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

        assertTrue(BackupManager(settings, todayB, docsB, fitnessB, logB, backgroundB).restoreBackupJson(v2Json))

        // v2 里的三块照常恢复
        assertEquals(listOf("备份里的待办"), todayB.tasksOf(LocalDate.now()).first().map { it.title })
        assertEquals("备份.md", docsB.docs.first().single().fileName)
        assertEquals("备份动作", fitnessB.exercises.first().single().name)
        // 本机的私密记录与自定义背景原封不动（v2 备份里没有这两块）
        val kept = logB.sessions.first()
        assertEquals(1, kept.size)
        assertEquals(1_750_000_000_000L, kept.single().startedAt)
        assertEquals(StimulusLevel.HIGH, kept.single().stimulationLevel)
        assertEquals(listOf(120 to 33), kept.single().stages.map { it.endSec to it.strokes })
        assertArrayEquals(localBackground, backgroundB.readImageBytes())
    }

    @Test
    fun legacyV3Backup_withoutBackground_restoresFourModules_andKeepsLocalBackground() = runBlocking {
        val todayA = todayRepo("v3a")
        val docsA = docsRepo("v3a")
        val fitnessA = fitnessRepo("v3a")
        val logA = logRepo("v3a")
        val backgroundA = backgroundRepo("v3a")
        todayA.addTask("v3待办")
        logA.saveRecord(
            LogRecordDraft(
                startedAt = 1_720_000_000_000L,
                endedAt = 1_720_000_090_000L,
                stimulationLevel = StimulusLevel.MEDIUM,
                ejaculated = false,
                endReason = EndReason.NORMAL,
                stages = listOf(LogStageDraft(1, 90, 19)),
            )
        )
        // A 导出 v4（含背景），改造成 v3：schemaVersion = 3、去掉 background 字段
        assertTrue(backgroundA.replaceFromBackup(makeJpeg(600, 1200, Color.rgb(0, 120, 90))))
        val root = JSONObject(BackupManager(settings, todayA, docsA, fitnessA, logA, backgroundA).buildBackupJson())
        root.put("schemaVersion", 3)
        root.remove("background")
        val v3Json = root.toString()

        val todayB = todayRepo("v3b")
        val docsB = docsRepo("v3b")
        val fitnessB = fitnessRepo("v3b")
        val logB = logRepo("v3b")
        val backgroundB = backgroundRepo("v3b")
        val localBackground = makeJpeg(600, 1200, Color.rgb(33, 66, 99))
        assertTrue(backgroundB.replaceFromBackup(localBackground))

        assertTrue(BackupManager(settings, todayB, docsB, fitnessB, logB, backgroundB).restoreBackupJson(v3Json))
        // v3 包含 log：私密记录照常恢复
        assertEquals(listOf("v3待办"), todayB.tasksOf(LocalDate.now()).first().map { it.title })
        val recordsB = logB.sessions.first()
        assertEquals(1, recordsB.size)
        assertEquals(StimulusLevel.MEDIUM, recordsB.single().stimulationLevel)
        assertEquals(listOf(90 to 19), recordsB.single().stages.map { it.endSec to it.strokes })
        // 但 v3 没有 background → 保留本机自定义背景
        assertArrayEquals(localBackground, backgroundB.readImageBytes())
    }

    @Test
    fun invalidOrTamperedBackup_isRejected_andLeavesEverythingUntouched() = runBlocking {
        val todayA = todayRepo("bad")
        val docsA = docsRepo("bad")
        val fitnessA = fitnessRepo("bad")
        val logA = logRepo("bad")
        val backgroundA = backgroundRepo("bad")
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
        assertTrue(backgroundA.replaceFromBackup(makeJpeg(600, 1200, Color.rgb(70, 100, 130))))
        val manager = BackupManager(settings, todayA, docsA, fitnessA, logA, backgroundA)
        val validJson = manager.buildBackupJson()

        // 不是备份 / 版本不支持（v5 超出范围）/ 缺 modules
        assertFalse(manager.restoreBackupJson("not json at all"))
        assertFalse(manager.restoreBackupJson("{\"app\":\"other\",\"schemaVersion\":4,\"settings\":{}}"))
        assertFalse(manager.restoreBackupJson("{\"app\":\"life-manager\",\"schemaVersion\":5,\"settings\":{}}"))
        assertFalse(manager.restoreBackupJson("{\"app\":\"life-manager\",\"schemaVersion\":4,\"settings\":{}}"))

        // 被篡改：文档文件名带路径穿越 → 整体拒绝，设置和四个模块都不动
        settings.setThemeMode(SettingsRepository.THEME_LIGHT)
        val localBackground = makeJpeg(600, 1200, Color.rgb(5, 5, 5))
        assertTrue(backgroundA.replaceFromBackup(localBackground))
        val tampered = validJson.replace("\"原有.md\"", "\"../evil.md\"")
        assertTrue(tampered != validJson)
        assertFalse(manager.restoreBackupJson(tampered))
        assertEquals(SettingsRepository.THEME_LIGHT, settings.themeMode.first())
        assertEquals(listOf("原有待办"), todayA.tasksOf(LocalDate.now()).first().map { it.title })
        assertEquals(listOf("原有.md"), docsA.docs.first().map { it.fileName })
        assertEquals(listOf("原有动作"), fitnessA.exercises.first().map { it.name })
        assertEquals(1, logA.sessions.first().size)
        assertArrayEquals(localBackground, backgroundA.readImageBytes())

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

        // 损坏/非法背景图：base64 非法 → 整份备份拒绝，本机全部数据（含背景）不动
        val badBase64 = JSONObject(validJson)
        badBase64.put("background", JSONObject().put("data", "@@@not-base64@@@"))
        assertFalse(manager.restoreBackupJson(badBase64.toString()))
        assertEquals(SettingsRepository.THEME_LIGHT, settings.themeMode.first())
        assertEquals(listOf("原有待办"), todayA.tasksOf(LocalDate.now()).first().map { it.title })
        assertEquals(listOf("原有.md"), docsA.docs.first().map { it.fileName })
        assertArrayEquals(localBackground, backgroundA.readImageBytes())

        // 非法背景图：不是图片字节 → 拒绝
        val notImage = JSONObject(validJson)
        notImage.put(
            "background",
            JSONObject().put("data", Base64.encodeToString("hello world".toByteArray(), Base64.NO_WRAP)),
        )
        assertFalse(manager.restoreBackupJson(notImage.toString()))
        assertArrayEquals(localBackground, backgroundA.readImageBytes())

        // 非法背景图：只有 JPEG 头尾、内容损坏无法解码 → 拒绝
        val fakeJpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
            0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00,
            0xFF.toByte(), 0xD9.toByte(),
        )
        val corrupt = JSONObject(validJson)
        corrupt.put(
            "background",
            JSONObject().put("data", Base64.encodeToString(fakeJpeg, Base64.NO_WRAP)),
        )
        assertFalse(manager.restoreBackupJson(corrupt.toString()))
        assertArrayEquals(localBackground, backgroundA.readImageBytes())

        // 非法背景图：尺寸超过归一化上限（长边 4200 > 4096）→ 拒绝
        val oversized = JSONObject(validJson)
        oversized.put(
            "background",
            JSONObject().put("data", Base64.encodeToString(makeJpeg(4200, 1000, Color.GRAY), Base64.NO_WRAP)),
        )
        assertFalse(manager.restoreBackupJson(oversized.toString()))
        assertArrayEquals(localBackground, backgroundA.readImageBytes())

        // 非法背景图字段类型（不是对象也不是 null）→ 拒绝
        val badType = JSONObject(validJson).put("background", "oops")
        assertFalse(manager.restoreBackupJson(badType.toString()))
        assertArrayEquals(localBackground, backgroundA.readImageBytes())
    }
}