package com.lifemanager.app.backup

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.lifemanager.app.data.backup.BackupManager
import com.lifemanager.app.data.docs.DocsRepository
import com.lifemanager.app.data.fitness.FitnessRepository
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

/** 全局备份（schemaVersion = 2）：全模块导出 → 换机导入一致、v1 兼容、坏文件不污染 */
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

        // 导出（手机 A）
        val backupJson = BackupManager(settings, todayA, docsA, fitnessA).buildBackupJson()
        assertTrue(backupJson.contains("\"schemaVersion\": 2"))
        assertTrue(backupJson.contains("\"modules\""))
        assertTrue(backupJson.contains("\"today\""))
        assertTrue(backupJson.contains("\"docs\""))
        assertTrue(backupJson.contains("\"fitness\""))

        // 手机 B：全新的空仓库 + 不同的当前设置
        val todayB = todayRepo("b")
        val docsB = docsRepo("b")
        val fitnessB = fitnessRepo("b")
        settings.applySettings(
            JSONObject()
                .put("hiddenTabs", JSONArray())
                .put("themeMode", SettingsRepository.THEME_LIGHT)
                .put("timeFormat24h", true)
                .put("glassOpacity", 0.3)
        )

        assertTrue(BackupManager(settings, todayB, docsB, fitnessB).restoreBackupJson(backupJson))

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
        todayA.addTask("本机保留的待办")
        docsA.importDoc("本机保留.md", "内容")
        fitnessA.addExercise("本机保留的动作")

        // 改掉当前设置，再用 v1 备份恢复
        settings.setThemeMode(SettingsRepository.THEME_LIGHT)
        assertTrue(BackupManager(settings, todayA, docsA, fitnessA).restoreBackupJson(settingsOnlyV1))

        assertEquals(SettingsRepository.THEME_DARK, settings.themeMode.first())
        assertEquals(1, todayA.tasksOf(LocalDate.now()).first().size)
        assertEquals("本机保留.md", docsA.docs.first().single().fileName)
        assertEquals("本机保留的动作", fitnessA.exercises.first().single().name)
    }

    @Test
    fun invalidOrTamperedBackup_isRejected_andLeavesEverythingUntouched() = runBlocking {
        val todayA = todayRepo("bad")
        val docsA = docsRepo("bad")
        val fitnessA = fitnessRepo("bad")
        todayA.addTask("原有待办")
        docsA.importDoc("原有.md", "原有内容")
        fitnessA.addExercise("原有动作")
        val manager = BackupManager(settings, todayA, docsA, fitnessA)
        val validJson = manager.buildBackupJson()

        // 不是备份 / 版本不支持 / 非法 JSON
        assertFalse(manager.restoreBackupJson("not json at all"))
        assertFalse(manager.restoreBackupJson("{\"app\":\"other\",\"schemaVersion\":2,\"settings\":{}}"))
        assertFalse(manager.restoreBackupJson("{\"app\":\"life-manager\",\"schemaVersion\":3,\"settings\":{}}"))

        // 被篡改：文档文件名带路径穿越 → 整体拒绝，设置和三个模块都不动
        settings.setThemeMode(SettingsRepository.THEME_LIGHT)
        val tampered = validJson.replace("\"原有.md\"", "\"../evil.md\"")
        assertTrue(tampered != validJson)
        assertFalse(manager.restoreBackupJson(tampered))
        assertEquals(SettingsRepository.THEME_LIGHT, settings.themeMode.first())
        assertEquals(listOf("原有待办"), todayA.tasksOf(LocalDate.now()).first().map { it.title })
        assertEquals(listOf("原有.md"), docsA.docs.first().map { it.fileName })
        assertEquals(listOf("原有动作"), fitnessA.exercises.first().map { it.name })

        // 被篡改：健身安排的 dayIndex 超出循环天数 → 整体拒绝
        val badDay = validJson.replace("\"dayIndex\": 1", "\"dayIndex\": 9")
        if (badDay != validJson) {
            assertFalse(manager.restoreBackupJson(badDay))
            assertEquals(listOf("原有动作"), fitnessA.exercises.first().map { it.name })
        }
    }
}