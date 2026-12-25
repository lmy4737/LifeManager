package com.lifemanager.app.fitness

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.lifemanager.app.data.fitness.FitnessRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

/**
 * 健身仓库（fitness.db + filesDir/fitness_images）测试：
 * 动作增改删 / 同名拒绝 / 计划增改删与循环天数裁剪 / 添加动作到某天自动带入默认值 /
 * 编辑当天数值的「同时设为默认」开关 / 同计划同天去重 / 不同天可重复 / 移除条目不影响动作 / 重开数据仍在。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FitnessRepositoryTest {

    private lateinit var context: Context
    private lateinit var dbName: String
    private lateinit var imageDir: File
    private lateinit var clock: MutableClock
    private lateinit var repo: FitnessRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val token = UUID.randomUUID().toString().take(8)
        dbName = "f$token.db"
        imageDir = File(context.filesDir, "fi$token")
        clock = MutableClock(Instant.parse("2026-12-25T02:00:00Z"))
        repo = FitnessRepository(context, clock = clock, dbName = dbName, imageDir = imageDir)
    }

    @After
    fun tearDown() {
        repo.close()
        context.deleteDatabase(dbName)
        imageDir.deleteRecursively()
    }

    // ---------- 动作：增 / 改 / 删 ----------

    @Test
    fun addExercise_trimsName_storesDefaults_rejectsDuplicate() = runBlocking {
        val id = repo.addExercise(
            name = "  杠铃卧推  ",
            note = "  胸大肌  ",
            imageFiles = listOf("img_a.jpg", "img_b.jpg", "img_c.jpg"),
            defaultWeightKg = 60.0,
            defaultSets = 4,
            defaultReps = 8,
        )
        val exercise = repo.exercises.first().single()
        assertEquals(id, exercise.id)
        assertEquals("杠铃卧推", exercise.name)
        assertEquals("胸大肌", exercise.note)
        assertEquals(listOf("img_a.jpg", "img_b.jpg", "img_c.jpg"), exercise.imageFiles)
        assertEquals("img_a.jpg", exercise.coverImageFile)
        assertEquals(60.0, exercise.defaultWeightKg!!, 0.0)
        assertEquals(4, exercise.defaultSets)
        assertEquals(8, exercise.defaultReps)
        assertEquals(clock.millis(), exercise.createdAt)
        assertEquals(clock.millis(), exercise.updatedAt)

        // 备注空白按 null；默认数值全空照常保存
        val bareId = repo.addExercise(name = "深蹲", note = "   ")
        val bare = repo.exercises.first().first { it.id == bareId }
        assertNull(bare.note)
        assertTrue(bare.imageFiles.isEmpty())
        assertNull(bare.coverImageFile)
        assertNull(bare.defaultWeightKg)
        assertNull(bare.defaultSets)
        assertNull(bare.defaultReps)

        // 同名拒绝：不区分大小写、首尾空格忽略
        repo.addExercise("Bench Press")
        assertEquals("已存在同名动作", expectIllegalArgument { repo.addExercise("Bench Press") })
        assertEquals("已存在同名动作", expectIllegalArgument { repo.addExercise("  BENCH PRESS  ") })
        assertEquals("已存在同名动作", expectIllegalArgument { repo.addExercise("深蹲") })

        // 空名 / 纯空格拒绝
        assertEquals("动作名称不能为空", expectIllegalArgument { repo.addExercise("") })
        assertEquals("动作名称不能为空", expectIllegalArgument { repo.addExercise("   ") })

        // 非法默认数值拒绝
        assertEquals("重量不能为负数", expectIllegalArgument { repo.addExercise("负重量", defaultWeightKg = -1.0) })
        assertEquals("组数必须大于 0", expectIllegalArgument { repo.addExercise("零组数", defaultSets = 0) })
        assertEquals("次数必须大于 0", expectIllegalArgument { repo.addExercise("零次数", defaultReps = -3) })

        // 超过 3 张图片 / 重复图片文件名拒绝
        assertEquals(
            "最多添加 3 张图片",
            expectIllegalArgument {
                repo.addExercise("四图", imageFiles = listOf("a.jpg", "b.jpg", "c.jpg", "d.jpg"))
            },
        )
        assertEquals(
            "图片不能重复",
            expectIllegalArgument { repo.addExercise("重图", imageFiles = listOf("a.jpg", "a.jpg")) },
        )

        // 被拒绝的动作没有入库
        assertEquals(3, repo.exercises.first().size)
    }

    @Test
    fun updateExercise_updatesFields_keepsCreatedAt_rejectsDuplicate() = runBlocking {
        val a = repo.addExercise("卧推", note = "旧备注", defaultWeightKg = 60.0, defaultSets = 4, defaultReps = 8)
        val b = repo.addExercise("Bench Press")
        val before = repo.exercises.first().first { it.id == a }

        clock.advanceMillis(5_000)
        repo.updateExercise(
            id = a,
            name = "  卧推  ",
            note = "  胸  ",
            defaultWeightKg = 62.5,
            defaultSets = 5,
            defaultReps = 10,
        )
        val updated = repo.exercises.first().first { it.id == a }
        assertEquals("卧推", updated.name)
        assertEquals("胸", updated.note)
        assertEquals(62.5, updated.defaultWeightKg!!, 0.0)
        assertEquals(5, updated.defaultSets)
        assertEquals(10, updated.defaultReps)
        assertEquals(before.createdAt, updated.createdAt)
        assertEquals(clock.millis(), updated.updatedAt)

        // 改成和其他动作同名（不区分大小写）被拒绝，原数据不变
        assertEquals("已存在同名动作", expectIllegalArgument { repo.updateExercise(a, "bench press", null, null, null, null) })
        assertEquals("卧推", repo.exercises.first().first { it.id == a }.name)
        assertEquals("动作名称不能为空", expectIllegalArgument { repo.updateExercise(a, "  ", null, null, null, null) })

        // 改成自己原来的名字（含大小写变化）允许；把默认数值全部清空也允许
        repo.updateExercise(b, "BENCH PRESS", null, null, null, null)
        val renamedSelf = repo.exercises.first().first { it.id == b }
        assertEquals("BENCH PRESS", renamedSelf.name)

        repo.updateExercise(a, "卧推", null, null, null, null)
        val cleared = repo.exercises.first().first { it.id == a }
        assertNull(cleared.note)
        assertNull(cleared.defaultWeightKg)
        assertNull(cleared.defaultSets)
        assertNull(cleared.defaultReps)
    }

    @Test
    fun deleteExercise_cascadesEntries_andDeletesImageFiles() = runBlocking {
        val image1 = File(imageDir, "img_move1.jpg").apply { writeText("fake-jpg-1") }
        val image2 = File(imageDir, "img_move2.jpg").apply { writeText("fake-jpg-2") }
        val move = repo.addExercise("卧推", imageFiles = listOf(image1.name, image2.name))
        val squat = repo.addExercise("深蹲")
        val planA = repo.addPlan("三分化")
        val planB = repo.addPlan("五分化")
        val entryA1 = repo.addExerciseToDay(planA, 1, move)
        val entryA2 = repo.addExerciseToDay(planA, 2, move)
        val entrySquat = repo.addExerciseToDay(planA, 1, squat)
        val entryB1 = repo.addExerciseToDay(planB, 1, move)
        assertTrue(image1.isFile && image2.isFile)

        repo.deleteExercise(move)

        // 动作被删、它的全部图片文件都被删
        assertEquals(listOf(squat), repo.exercises.first().map { it.id })
        assertFalse(image1.exists())
        assertFalse(image2.exists())
        // 它在所有计划各天里的条目全部级联消失（两个计划都清干净）
        assertEquals(listOf(entrySquat), repo.setsFor(planA, 1).first().map { it.id })
        assertTrue(repo.setsFor(planA, 2).first().isEmpty())
        assertTrue(repo.setsFor(planB, 1).first().isEmpty())
        assertFalse(entryA1 == 0L && entryA2 == 0L && entryB1 == 0L)
        assertEquals(1, repo.planEntryCounts.first()[planA])
        assertNull(repo.planEntryCounts.first()[planB])
        // 其他动作与计划都还在
        assertEquals(setOf(planA, planB), repo.plans.first().map { it.id }.toSet())

        // 删除不存在的动作静默忽略，不抛异常
        repo.deleteExercise(9999)
        assertEquals(1, repo.exercises.first().size)
    }

    @Test
    fun imageMethods_replaceRemoveDiscard_andGuardAgainstPathTraversal() = runBlocking {
        val old1 = File(imageDir, "old1.jpg").apply { writeText("old1") }
        val old2 = File(imageDir, "old2.jpg").apply { writeText("old2") }
        val id = repo.addExercise("卧推", imageFiles = listOf(old1.name, old2.name))

        // 把两张旧图换成一张新图：新文件保留，两张旧文件都被删
        val new1 = File(imageDir, "new1.jpg").apply { writeText("new1") }
        repo.setExerciseImages(id, listOf(new1.name))
        assertFalse(old1.exists())
        assertFalse(old2.exists())
        assertTrue(new1.exists())
        assertEquals(listOf(new1.name), repo.exercises.first().single().imageFiles)

        // 加到 3 张：顺序按传入顺序保存，文件都保留
        val new2 = File(imageDir, "new2.jpg").apply { writeText("new2") }
        val new3 = File(imageDir, "new3.jpg").apply { writeText("new3") }
        repo.setExerciseImages(id, listOf(new1.name, new2.name, new3.name))
        assertEquals(
            listOf(new1.name, new2.name, new3.name),
            repo.exercises.first().single().imageFiles,
        )
        assertTrue(new1.exists() && new2.exists() && new3.exists())

        // 超过 3 张 / 重复文件名被拒绝，原列表和文件都不变
        val extra = File(imageDir, "extra4.jpg").apply { writeText("extra") }
        assertEquals(
            "最多添加 3 张图片",
            expectIllegalArgument {
                repo.setExerciseImages(id, listOf(new1.name, new2.name, new3.name, extra.name))
            },
        )
        assertEquals(
            "图片不能重复",
            expectIllegalArgument { repo.setExerciseImages(id, listOf(new2.name, new2.name)) },
        )
        assertEquals(3, repo.exercises.first().single().imageFiles.size)
        assertTrue(new1.exists() && new2.exists() && new3.exists())

        // 删掉其中两张：只保留 new2，被移出列表的 new1 / new3 文件被删
        repo.setExerciseImages(id, listOf(new2.name))
        assertEquals(listOf(new2.name), repo.exercises.first().single().imageFiles)
        assertFalse(new1.exists())
        assertFalse(new3.exists())
        assertTrue(new2.exists())

        // 清空全部图片：文件也被删
        repo.setExerciseImages(id, emptyList())
        assertTrue(repo.exercises.first().single().imageFiles.isEmpty())
        assertFalse(new2.exists())

        // 动作不存在：抛异常，不动磁盘
        val orphan = File(imageDir, "orphan.jpg").apply { writeText("orphan") }
        assertEquals("动作不存在", expectIllegalArgument { repo.setExerciseImages(9999, listOf(orphan.name)) })
        assertTrue(orphan.exists())

        // 丢弃未入库的新图
        val discardMe = File(imageDir, "discard.jpg").apply { writeText("x") }
        repo.discardImage(discardMe.name)
        assertFalse(discardMe.exists())
        repo.discardImageNow("not-exists.jpg")

        // 路径穿越的文件名一律拒绝，不会删到图片目录外的文件
        val outside = File(context.filesDir, "fitness-outside-${UUID.randomUUID()}.jpg").apply { writeText("x") }
        try {
            assertNull(repo.imageFile("../${outside.name}"))
            repo.discardImageNow("../${outside.name}")
            assertTrue(outside.exists())
            assertEquals("非法图片文件名", expectIllegalArgument { repo.setExerciseImages(id, listOf("../${outside.name}")) })
            assertEquals("非法图片文件名", expectIllegalArgument { repo.addExercise("非法图", imageFiles = listOf("a/b.jpg")) })
            assertTrue(repo.exercises.first().first { it.id == id }.imageFiles.isEmpty())
        } finally {
            outside.delete()
        }
    }

    // ---------- 计划：增 / 改 / 删 ----------

    @Test
    fun addPlan_defaultsToThreeDays_validatesRangeAndName() = runBlocking {
        val planId = repo.addPlan("  三分化  ")
        val plan = repo.plans.first().single()
        assertEquals(planId, plan.id)
        assertEquals("三分化", plan.name)
        assertEquals(3, plan.cycleDays)
        assertEquals(clock.millis(), plan.createdAt)
        assertEquals(clock.millis(), plan.updatedAt)

        val oneDay = repo.addPlan("全身", 1)
        val fourteen = repo.addPlan("两周循环", 14)
        assertEquals(1, repo.plans.first().first { it.id == oneDay }.cycleDays)
        assertEquals(14, repo.plans.first().first { it.id == fourteen }.cycleDays)

        assertEquals("循环天数需要在 1 到 14 之间", expectIllegalArgument { repo.addPlan("零天", 0) })
        assertEquals("循环天数需要在 1 到 14 之间", expectIllegalArgument { repo.addPlan("十五天", 15) })
        assertEquals("计划名称不能为空", expectIllegalArgument { repo.addPlan("   ") })
        assertEquals(3, repo.plans.first().size)
        assertEquals("计划不存在", expectIllegalArgument { repo.updatePlan(9999, "无", 3) })
        assertEquals("循环天数需要在 1 到 14 之间", expectIllegalArgument { repo.updatePlan(planId, "三分化", 15) })
    }

    @Test
    fun updatePlan_shrinkingCycleDays_trimsOnlyRemovedDays() = runBlocking {
        val plan = repo.addPlan("计划", 4)
        val a = repo.addExercise("卧推")
        val b = repo.addExercise("深蹲")
        val d1 = repo.addExerciseToDay(plan, 1, a)
        val d3 = repo.addExerciseToDay(plan, 3, a)
        val d4a = repo.addExerciseToDay(plan, 4, a)
        val d4b = repo.addExerciseToDay(plan, 4, b)
        assertTrue(d1 > 0 && d3 > 0 && d4a > 0 && d4b > 0)

        // 4 天 → 3 天：只有第 4 天的 2 条被裁掉，第 1、3 天保留
        assertEquals(2, repo.countEntriesBeyond(plan, 3))
        clock.advanceMillis(1_000)
        val removed = repo.updatePlan(plan, "  三分化  ", 3)
        assertEquals(2, removed)
        val updated = repo.plans.first().first { it.id == plan }
        assertEquals("三分化", updated.name)
        assertEquals(3, updated.cycleDays)
        assertEquals(clock.millis(), updated.updatedAt)
        assertEquals(listOf(d1), repo.setsFor(plan, 1).first().map { it.id })
        assertEquals(listOf(d3), repo.setsFor(plan, 3).first().map { it.id })
        assertTrue(repo.setsFor(plan, 4).first().isEmpty())
        assertEquals(2, repo.planEntryCounts.first()[plan])

        // 3 天 → 2 天：第 3 天的 1 条被裁掉
        assertEquals(1, repo.updatePlan(plan, "两分化", 2))
        assertTrue(repo.setsFor(plan, 3).first().isEmpty())
        assertEquals(listOf(d1), repo.setsFor(plan, 1).first().map { it.id })
        assertEquals(1, repo.planEntryCounts.first()[plan])
        assertEquals(0, repo.countEntriesBeyond(plan, 2))

        // 2 天 → 4 天：不删除任何东西，多出来的天从空开始
        assertEquals(0, repo.updatePlan(plan, "四分化", 4))
        assertEquals(1, repo.setsFor(plan, 1).first().size)
        assertTrue(repo.setsFor(plan, 4).first().isEmpty())
        // 改大后第 4 天可以正常加动作
        val newEntry = repo.addExerciseToDay(plan, 4, b)
        assertEquals(listOf(newEntry), repo.setsFor(plan, 4).first().map { it.id })
    }

    @Test
    fun deletePlan_cascadesItsEntries_andKeepsExercisesAndOtherPlans() = runBlocking {
        val a = repo.addExercise("卧推")
        val plan1 = repo.addPlan("计划一")
        val plan2 = repo.addPlan("计划二")
        val entry1 = repo.addExerciseToDay(plan1, 1, a)
        val entry2 = repo.addExerciseToDay(plan2, 2, a)
        assertTrue(entry1 > 0 && entry2 > 0)

        repo.deletePlan(plan1)

        assertEquals(listOf(plan2), repo.plans.first().map { it.id })
        assertTrue(repo.setsFor(plan1, 1).first().isEmpty())
        assertEquals(listOf(entry2), repo.setsFor(plan2, 2).first().map { it.id })
        assertEquals(listOf(a), repo.exercises.first().map { it.id })
        assertEquals(mapOf(plan2 to 1), repo.planEntryCounts.first())

        // 删除不存在的计划静默忽略
        repo.deletePlan(9999)
        assertEquals(listOf(plan2), repo.plans.first().map { it.id })
    }

    // ---------- 计划某天的条目：添加 / 去重 / 默认值带入 ----------

    @Test
    fun addExerciseToDay_copiesCurrentDefaults_evenWhenEmpty() = runBlocking {
        val full = repo.addExercise("卧推", defaultWeightKg = 60.0, defaultSets = 4, defaultReps = 8)
        val partial = repo.addExercise("引体向上", defaultReps = 12)
        val empty = repo.addExercise("平板支撑")
        val plan = repo.addPlan("测试计划")

        val e1 = repo.addExerciseToDay(plan, 1, full)
        val e2 = repo.addExerciseToDay(plan, 1, partial)
        // 三个默认值全空的动作也能直接添加到这一天，条目三个数值全空
        val e3 = repo.addExerciseToDay(plan, 1, empty)

        val day1 = repo.setsFor(plan, 1).first()
        assertEquals(listOf(e1, e2, e3), day1.map { it.id })
        assertEquals(listOf(1, 2, 3), day1.map { it.position })
        assertEquals(plan, day1[0].planId)
        assertEquals(1, day1[0].dayIndex)
        assertEquals(full, day1[0].exerciseId)
        assertEquals(clock.millis(), day1[0].createdAt)

        // 三个都有 → 原样复制
        assertEquals(60.0, day1[0].weightKg!!, 0.0)
        assertEquals(4, day1[0].sets)
        assertEquals(8, day1[0].reps)
        // 部分有 → 哪个字段空，条目对应字段就空
        assertNull(day1[1].weightKg)
        assertNull(day1[1].sets)
        assertEquals(12, day1[1].reps)
        // 全空 → 全空
        assertNull(day1[2].weightKg)
        assertNull(day1[2].sets)
        assertNull(day1[2].reps)

        // 另一天再加全空动作也成功
        val e4 = repo.addExerciseToDay(plan, 2, empty)
        assertEquals(listOf(e4), repo.setsFor(plan, 2).first().map { it.id })
        assertEquals(4, repo.planEntryCounts.first()[plan])

        // 超出循环范围的天 / 不存在的计划 / 不存在的动作都被拒绝
        assertEquals("第 4 天不在这个计划的循环里", expectIllegalArgument { repo.addExerciseToDay(plan, 4, empty) })
        assertEquals("第 0 天不在这个计划的循环里", expectIllegalArgument { repo.addExerciseToDay(plan, 0, empty) })
        assertEquals("计划不存在", expectIllegalArgument { repo.addExerciseToDay(9999, 1, empty) })
        assertEquals("动作不存在", expectIllegalArgument { repo.addExerciseToDay(plan, 1, 9999) })
    }

    @Test
    fun addExerciseToDay_dedupesSameDay_allowsDifferentDays() = runBlocking {
        val a = repo.addExercise("卧推")
        val b = repo.addExercise("深蹲")
        val plan = repo.addPlan("计划")

        val aDay1 = repo.addExerciseToDay(plan, 1, a)
        assertEquals("这个动作已经在第 1 天了", expectIllegalArgument { repo.addExerciseToDay(plan, 1, a) })
        // 同一天可以加别的动作
        val bDay1 = repo.addExerciseToDay(plan, 1, b)
        // 不同天可以加同一个动作
        val aDay2 = repo.addExerciseToDay(plan, 2, a)

        assertEquals(listOf(aDay1, bDay1), repo.setsFor(plan, 1).first().map { it.id })
        assertEquals(listOf(aDay2), repo.setsFor(plan, 2).first().map { it.id })
        assertEquals(3, repo.planEntryCounts.first()[plan])
        // 第二天重复也拒绝
        assertEquals("这个动作已经在第 2 天了", expectIllegalArgument { repo.addExerciseToDay(plan, 2, a) })
    }

    // ---------- 计划某天的条目：编辑数值 + 默认值开关 ----------

    @Test
    fun updatePlanExercise_defaultOff_onlyChangesThatEntry() = runBlocking {
        val a = repo.addExercise("卧推", defaultWeightKg = 60.0, defaultSets = 4, defaultReps = 8)
        val plan = repo.addPlan("计划")
        val d1 = repo.addExerciseToDay(plan, 1, a)
        val d2 = repo.addExerciseToDay(plan, 2, a)

        // 关闭开关：只改第 1 天，动作默认值不变，第 2 天也不变
        repo.updatePlanExercise(d1, weightKg = 70.0, sets = 5, reps = 10, applyToDefault = false)
        val day1Entry = repo.setsFor(plan, 1).first().single()
        assertEquals(70.0, day1Entry.weightKg!!, 0.0)
        assertEquals(5, day1Entry.sets)
        assertEquals(10, day1Entry.reps)
        // 关闭开关后这一天标记为「单独设置」，之后默认值再变也不会动它
        assertFalse(day1Entry.followDefault)
        val day2Entry = repo.setsFor(plan, 2).first().single()
        assertEquals(60.0, day2Entry.weightKg!!, 0.0)
        assertEquals(4, day2Entry.sets)
        assertEquals(8, day2Entry.reps)
        assertTrue(day2Entry.followDefault)
        val exercise = repo.exercises.first().single()
        assertEquals(60.0, exercise.defaultWeightKg!!, 0.0)
        assertEquals(4, exercise.defaultSets)
        assertEquals(8, exercise.defaultReps)

        // 之后第 3 天再加这个动作，拿到的仍是旧默认值
        val d3 = repo.addExerciseToDay(plan, 3, a)
        val day3Entry = repo.setsFor(plan, 3).first().single()
        assertEquals(d3, day3Entry.id)
        assertEquals(60.0, day3Entry.weightKg!!, 0.0)
        assertEquals(4, day3Entry.sets)
        assertEquals(8, day3Entry.reps)

        // 关闭开关时也允许把三个数值全部清空（按空处理），默认值依然不变
        repo.updatePlanExercise(d2, weightKg = null, sets = null, reps = null, applyToDefault = false)
        val cleared = repo.setsFor(plan, 2).first().single()
        assertNull(cleared.weightKg)
        assertNull(cleared.sets)
        assertNull(cleared.reps)
        assertFalse(cleared.followDefault)
        assertEquals(60.0, repo.exercises.first().single().defaultWeightKg!!, 0.0)

        // 非法数值与不存在的条目被拒绝
        assertEquals("重量不能为负数", expectIllegalArgument { repo.updatePlanExercise(d1, -1.0, 4, 8, false) })
        assertEquals("组数必须大于 0", expectIllegalArgument { repo.updatePlanExercise(d1, 60.0, 0, 8, false) })
        assertEquals("次数必须大于 0", expectIllegalArgument { repo.updatePlanExercise(d1, 60.0, 4, 0, false) })
        assertEquals("条目不存在", expectIllegalArgument { repo.updatePlanExercise(9999, 60.0, 4, 8, false) })
    }

    @Test
    fun updatePlanExercise_defaultOn_writesBackForFutureAdds() = runBlocking {
        val a = repo.addExercise("卧推", defaultWeightKg = 60.0, defaultSets = 4, defaultReps = 8)
        val plan = repo.addPlan("计划")
        val d1 = repo.addExerciseToDay(plan, 1, a)

        clock.advanceMillis(1_000)
        // 开启开关：改第 1 天的同时写回动作默认值
        repo.updatePlanExercise(d1, weightKg = 65.5, sets = 5, reps = 6, applyToDefault = true)
        val day1Entry = repo.setsFor(plan, 1).first().single()
        assertEquals(65.5, day1Entry.weightKg!!, 0.0)
        assertEquals(5, day1Entry.sets)
        assertEquals(6, day1Entry.reps)
        val exercise = repo.exercises.first().single()
        assertEquals(65.5, exercise.defaultWeightKg!!, 0.0)
        assertEquals(5, exercise.defaultSets)
        assertEquals(6, exercise.defaultReps)
        assertEquals(clock.millis(), exercise.updatedAt)

        // 之后第 2 天再加这个动作，自动带入新的默认值
        val d2 = repo.addExerciseToDay(plan, 2, a)
        val day2Entry = repo.setsFor(plan, 2).first().single()
        assertEquals(d2, day2Entry.id)
        assertEquals(65.5, day2Entry.weightKg!!, 0.0)
        assertEquals(5, day2Entry.sets)
        assertEquals(6, day2Entry.reps)

        // 开启开关时把数值全部留空 → 默认值也一并清空，之前跟随默认值的第 2 天也同步清空
        repo.updatePlanExercise(d1, weightKg = null, sets = null, reps = null, applyToDefault = true)
        val clearedExercise = repo.exercises.first().single()
        assertNull(clearedExercise.defaultWeightKg)
        assertNull(clearedExercise.defaultSets)
        assertNull(clearedExercise.defaultReps)
        val syncedDay2 = repo.setsFor(plan, 2).first().single()
        assertNull(syncedDay2.weightKg)
        assertNull(syncedDay2.sets)
        assertNull(syncedDay2.reps)
        assertTrue(syncedDay2.followDefault)
        // 之后新加的第 3 天三个数值也都是空
        val d3 = repo.addExerciseToDay(plan, 3, a)
        val day3Entry = repo.setsFor(plan, 3).first().single()
        assertEquals(d3, day3Entry.id)
        assertNull(day3Entry.weightKg)
        assertNull(day3Entry.sets)
        assertNull(day3Entry.reps)
    }

    @Test
    fun updatePlanExercise_defaultOn_syncsExistingFollowEntries_acrossDaysAndPlans() = runBlocking {
        val a = repo.addExercise("卧推", defaultWeightKg = 60.0, defaultSets = 4, defaultReps = 8)
        val b = repo.addExercise("深蹲", defaultWeightKg = 100.0, defaultSets = 5, defaultReps = 5)
        val planA = repo.addPlan("计划A", 3)
        val planB = repo.addPlan("计划B", 2)
        val aDay1 = repo.addExerciseToDay(planA, 1, a)
        val aDay2 = repo.addExerciseToDay(planA, 2, a)
        val aPlanB1 = repo.addExerciseToDay(planB, 1, a)
        val bDay1 = repo.addExerciseToDay(planA, 1, b)
        assertTrue(aDay1 > 0 && aDay2 > 0 && aPlanB1 > 0 && bDay1 > 0)

        // 在第 1 天设默认值（开关开启）：同动作在第 2 天、另一个计划里之前已添加的安排都跟着变；别的动作不动
        repo.updatePlanExercise(aDay1, weightKg = 70.0, sets = 5, reps = 10, applyToDefault = true)
        val syncedEntries = listOf(
            repo.setsFor(planA, 1).first().first { it.id == aDay1 },
            repo.setsFor(planA, 2).first().single(),
            repo.setsFor(planB, 1).first().single(),
        )
        for (entry in syncedEntries) {
            assertEquals(70.0, entry.weightKg!!, 0.0)
            assertEquals(5, entry.sets)
            assertEquals(10, entry.reps)
            assertTrue(entry.followDefault)
        }
        val untouchedB = repo.setsFor(planA, 1).first().first { it.id == bDay1 }
        assertEquals(100.0, untouchedB.weightKg!!, 0.0)
        assertEquals(5, untouchedB.sets)
        assertEquals(5, untouchedB.reps)

        // 第 2 天关闭开关改 65 / 4 / 8：只改第 2 天并标为「单独设置」，默认值和其他天都不变
        repo.updatePlanExercise(aDay2, weightKg = 65.0, sets = 4, reps = 8, applyToDefault = false)
        val detached = repo.setsFor(planA, 2).first().single()
        assertEquals(65.0, detached.weightKg!!, 0.0)
        assertEquals(4, detached.sets)
        assertEquals(8, detached.reps)
        assertFalse(detached.followDefault)
        assertEquals(70.0, repo.exercises.first().first { it.id == a }.defaultWeightKg!!, 0.0)
        assertEquals(70.0, repo.setsFor(planA, 1).first().first { it.id == aDay1 }.weightKg!!, 0.0)
        assertEquals(70.0, repo.setsFor(planB, 1).first().single().weightKg!!, 0.0)

        // 再把默认值改成 75 / 5 / 9：跟随默认值的第 1 天和计划B同步；单独设置的第 2 天保持 65 / 4 / 8 不动
        repo.updatePlanExercise(aDay1, weightKg = 75.0, sets = 5, reps = 9, applyToDefault = true)
        val d1After = repo.setsFor(planA, 1).first().first { it.id == aDay1 }
        assertEquals(75.0, d1After.weightKg!!, 0.0)
        assertEquals(5, d1After.sets)
        assertEquals(9, d1After.reps)
        val planBAfter = repo.setsFor(planB, 1).first().single()
        assertEquals(75.0, planBAfter.weightKg!!, 0.0)
        assertEquals(5, planBAfter.sets)
        assertEquals(9, planBAfter.reps)
        val detachedAfter = repo.setsFor(planA, 2).first().single()
        assertEquals(65.0, detachedAfter.weightKg!!, 0.0)
        assertEquals(4, detachedAfter.sets)
        assertEquals(8, detachedAfter.reps)
        assertFalse(detachedAfter.followDefault)
        assertEquals(75.0, repo.exercises.first().first { it.id == a }.defaultWeightKg!!, 0.0)

        // 在动作编辑页直接改默认值（80 / 6 / 8）：跟随默认值的已有安排一起同步，单独设置的第 2 天仍保持 65
        repo.updateExercise(a, "卧推", null, defaultWeightKg = 80.0, defaultSets = 6, defaultReps = 8)
        val d1AfterEdit = repo.setsFor(planA, 1).first().first { it.id == aDay1 }
        assertEquals(80.0, d1AfterEdit.weightKg!!, 0.0)
        assertEquals(6, d1AfterEdit.sets)
        assertEquals(8, d1AfterEdit.reps)
        val planBAfterEdit = repo.setsFor(planB, 1).first().single()
        assertEquals(80.0, planBAfterEdit.weightKg!!, 0.0)
        assertEquals(6, planBAfterEdit.sets)
        assertEquals(8, planBAfterEdit.reps)
        val detachedAfterEdit = repo.setsFor(planA, 2).first().single()
        assertEquals(65.0, detachedAfterEdit.weightKg!!, 0.0)
        assertEquals(4, detachedAfterEdit.sets)
        assertEquals(8, detachedAfterEdit.reps)
        assertEquals(100.0, repo.setsFor(planA, 1).first().first { it.id == bDay1 }.weightKg!!, 0.0)

        // 单独设置过的第 2 天再打开开关保存（82.5 / 6 / 10）：重新跟随默认值，写回默认值并同步其他跟随默认值的天
        repo.updatePlanExercise(aDay2, weightKg = 82.5, sets = 6, reps = 10, applyToDefault = true)
        val reattached = repo.setsFor(planA, 2).first().single()
        assertEquals(82.5, reattached.weightKg!!, 0.0)
        assertEquals(6, reattached.sets)
        assertEquals(10, reattached.reps)
        assertTrue(reattached.followDefault)
        assertEquals(82.5, repo.setsFor(planA, 1).first().first { it.id == aDay1 }.weightKg!!, 0.0)
        assertEquals(82.5, repo.setsFor(planB, 1).first().single().weightKg!!, 0.0)
        assertEquals(82.5, repo.exercises.first().first { it.id == a }.defaultWeightKg!!, 0.0)

        // 新添加的第 3 天同样带入最新默认值并跟随
        val aDay3 = repo.addExerciseToDay(planA, 3, a)
        val day3 = repo.setsFor(planA, 3).first().single()
        assertEquals(aDay3, day3.id)
        assertEquals(82.5, day3.weightKg!!, 0.0)
        assertEquals(6, day3.sets)
        assertEquals(10, day3.reps)
        assertTrue(day3.followDefault)
    }

    @Test
    fun upgradeFromVersion1_addsFollowDefault_keepsDataAndSyncs() = runBlocking {
        // 手工造一个 v1 结构的 fitness.db（没有 follow_default 列），模拟已经装过旧版 App 的用户
        val legacyDb = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        legacyDb.execSQL(
            "CREATE TABLE exercises (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, " +
                "name_key TEXT NOT NULL UNIQUE, note TEXT, image_file TEXT, default_weight_kg REAL, " +
                "default_sets INTEGER, default_reps INTEGER, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)"
        )
        legacyDb.execSQL(
            "CREATE TABLE plans (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, " +
                "cycle_days INTEGER NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)"
        )
        legacyDb.execSQL(
            "CREATE TABLE plan_exercises (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "plan_id INTEGER NOT NULL REFERENCES plans(id) ON DELETE CASCADE, day_index INTEGER NOT NULL, " +
                "exercise_id INTEGER NOT NULL REFERENCES exercises(id) ON DELETE CASCADE, weight_kg REAL, " +
                "sets INTEGER, reps INTEGER, position INTEGER NOT NULL, created_at INTEGER NOT NULL, " +
                "UNIQUE(plan_id, day_index, exercise_id))"
        )
        legacyDb.execSQL(
            "INSERT INTO exercises (id, name, name_key, default_weight_kg, default_sets, default_reps, created_at, updated_at) " +
                "VALUES (1, '卧推', '卧推', 60.0, 4, 8, 1000, 1000)"
        )
        legacyDb.execSQL(
            "INSERT INTO plans (id, name, cycle_days, created_at, updated_at) VALUES (1, '三分化', 3, 1000, 1000)"
        )
        legacyDb.execSQL(
            "INSERT INTO plan_exercises (id, plan_id, day_index, exercise_id, weight_kg, sets, reps, position, created_at) " +
                "VALUES (1, 1, 1, 1, 60.0, 4, 8, 1, 1000)"
        )
        legacyDb.execSQL(
            "INSERT INTO plan_exercises (id, plan_id, day_index, exercise_id, weight_kg, sets, reps, position, created_at) " +
                "VALUES (2, 1, 2, 1, 60.0, 4, 8, 1, 1000)"
        )
        legacyDb.version = 1
        legacyDb.close()

        repo.close()
        val migrated = FitnessRepository(context, clock = clock, dbName = dbName, imageDir = imageDir)
        try {
            val day1 = migrated.setsFor(1, 1).first().single()
            val day2 = migrated.setsFor(1, 2).first().single()
            // 升级后老条目默认全部跟随默认值，原数据不丢
            assertTrue(day1.followDefault)
            assertTrue(day2.followDefault)
            assertEquals(60.0, day1.weightKg!!, 0.0)
            assertEquals(4, day1.sets)
            assertEquals(8, day1.reps)

            // 升级后在旧数据上改默认值：之前已经添加的第 2 天也跟着更新
            migrated.updatePlanExercise(day1.id, weightKg = 70.0, sets = 5, reps = 10, applyToDefault = true)
            val syncedDay2 = migrated.setsFor(1, 2).first().single()
            assertEquals(70.0, syncedDay2.weightKg!!, 0.0)
            assertEquals(5, syncedDay2.sets)
            assertEquals(10, syncedDay2.reps)
            assertEquals(70.0, migrated.exercises.first().single().defaultWeightKg!!, 0.0)
            // v1 → v3 一并建好了 exercise_images 表，升级后可以直接给动作加多张图
            val imgA = File(imageDir, "mig_a.jpg").apply { writeText("a") }
            val imgB = File(imageDir, "mig_b.jpg").apply { writeText("b") }
            val imageExercise = migrated.addExercise("新动作", imageFiles = listOf(imgA.name, imgB.name))
            assertEquals(
                listOf(imgA.name, imgB.name),
                migrated.exercises.first().first { it.id == imageExercise }.imageFiles,
            )
        } finally {
            migrated.close()
        }
    }

    @Test
    fun upgradeFromVersion2_migratesLegacyImage() = runBlocking {
        // 手工造一个 v2 结构的 fitness.db（单张图存在 exercises.image_file，没有 exercise_images 表）
        val legacyCover = File(imageDir, "legacy_cover.jpg").apply { writeText("legacy") }
        val legacyDb = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        legacyDb.execSQL(
            "CREATE TABLE exercises (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, " +
                "name_key TEXT NOT NULL UNIQUE, note TEXT, image_file TEXT, default_weight_kg REAL, " +
                "default_sets INTEGER, default_reps INTEGER, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)"
        )
        legacyDb.execSQL(
            "CREATE TABLE plans (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, " +
                "cycle_days INTEGER NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)"
        )
        legacyDb.execSQL(
            "CREATE TABLE plan_exercises (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "plan_id INTEGER NOT NULL REFERENCES plans(id) ON DELETE CASCADE, day_index INTEGER NOT NULL, " +
                "exercise_id INTEGER NOT NULL REFERENCES exercises(id) ON DELETE CASCADE, weight_kg REAL, " +
                "sets INTEGER, reps INTEGER, position INTEGER NOT NULL, created_at INTEGER NOT NULL, " +
                "follow_default INTEGER NOT NULL DEFAULT 1, UNIQUE(plan_id, day_index, exercise_id))"
        )
        legacyDb.execSQL(
            "INSERT INTO exercises (id, name, name_key, image_file, default_weight_kg, default_sets, default_reps, created_at, updated_at) " +
                "VALUES (1, '卧推', '卧推', '${legacyCover.name}', 60.0, 4, 8, 1000, 1000)"
        )
        legacyDb.execSQL(
            "INSERT INTO exercises (id, name, name_key, image_file, created_at, updated_at) " +
                "VALUES (2, '深蹲', '深蹲', NULL, 1000, 1000)"
        )
        legacyDb.version = 2
        legacyDb.close()

        repo.close()
        val migrated = FitnessRepository(context, clock = clock, dbName = dbName, imageDir = imageDir)
        try {
            // 旧版的一张图自动变成该动作的第 1 张图片；没有图的动作仍为空
            val bench = migrated.exercises.first().first { it.id == 1L }
            assertEquals(listOf(legacyCover.name), bench.imageFiles)
            assertTrue(legacyCover.exists())
            assertTrue(migrated.exercises.first().first { it.id == 2L }.imageFiles.isEmpty())

            // 升级后可以继续追加到 3 张，也可以删掉旧图（磁盘文件同步清掉）
            val extraA = File(imageDir, "legacy_a.jpg").apply { writeText("a") }
            val extraB = File(imageDir, "legacy_b.jpg").apply { writeText("b") }
            migrated.setExerciseImages(1L, listOf(legacyCover.name, extraA.name, extraB.name))
            assertEquals(
                listOf(legacyCover.name, extraA.name, extraB.name),
                migrated.exercises.first().first { it.id == 1L }.imageFiles,
            )
            migrated.setExerciseImages(1L, listOf(extraA.name))
            assertEquals(listOf(extraA.name), migrated.exercises.first().first { it.id == 1L }.imageFiles)
            assertFalse(legacyCover.exists())
            assertFalse(extraB.exists())
            assertTrue(extraA.exists())
        } finally {
            migrated.close()
        }
    }

    @Test
    fun removePlanExercise_keepsExerciseAndOtherEntries() = runBlocking {
        val a = repo.addExercise("卧推", defaultWeightKg = 60.0, defaultSets = 4, defaultReps = 8)
        val plan = repo.addPlan("计划")
        val d1 = repo.addExerciseToDay(plan, 1, a)
        val d2 = repo.addExerciseToDay(plan, 2, a)

        repo.removePlanExercise(d1)

        assertTrue(repo.setsFor(plan, 1).first().isEmpty())
        assertEquals(listOf(d2), repo.setsFor(plan, 2).first().map { it.id })
        val exercise = repo.exercises.first().single()
        assertEquals(a, exercise.id)
        assertEquals(60.0, exercise.defaultWeightKg!!, 0.0)
        assertEquals(4, exercise.defaultSets)
        assertEquals(8, exercise.defaultReps)
        assertEquals(1, repo.planEntryCounts.first()[plan])

        // 移除后同一天可以重新添加该动作，默认值照常带入
        val again = repo.addExerciseToDay(plan, 1, a)
        val reAdded = repo.setsFor(plan, 1).first().single()
        assertEquals(again, reAdded.id)
        assertEquals(60.0, reAdded.weightKg!!, 0.0)
        assertEquals(4, reAdded.sets)
        assertEquals(8, reAdded.reps)

        // 移除不存在的条目静默忽略
        repo.removePlanExercise(9999)
        assertEquals(1, repo.setsFor(plan, 1).first().size)
    }

    // ---------- 持久化 ----------

    @Test
    fun reopeningRepository_keepsAllData() = runBlocking {
        val exercise = repo.addExercise(
            name = "卧推",
            note = "胸",
            imageFiles = listOf("keep.jpg", "keep2.jpg"),
            defaultWeightKg = 60.0,
            defaultSets = 4,
            defaultReps = 8,
        )
        val plan = repo.addPlan("三分化", 3)
        val entry = repo.addExerciseToDay(plan, 1, exercise)
        repo.updatePlanExercise(entry, weightKg = 65.0, sets = 5, reps = 10, applyToDefault = true)

        val exerciseBefore = repo.exercises.first().single()
        val planBefore = repo.plans.first().single()
        val entryBefore = repo.setsFor(plan, 1).first().single()
        repo.close()

        val reopened = FitnessRepository(context, clock = clock, dbName = dbName, imageDir = imageDir)
        try {
            assertEquals(listOf(exerciseBefore), reopened.exercises.first())
            assertEquals(listOf(planBefore), reopened.plans.first())
            assertEquals(listOf(entryBefore), reopened.setsFor(plan, 1).first())
            assertEquals(mapOf(plan to 1), reopened.planEntryCounts.first())
            // 重开后的默认值（已被开关写回）也在
            assertEquals(65.0, reopened.exercises.first().single().defaultWeightKg!!, 0.0)
            assertEquals(5, reopened.exercises.first().single().defaultSets)
            assertEquals(10, reopened.exercises.first().single().defaultReps)
            // 重开后同名拒绝仍然生效，级联仍然生效
            assertEquals("已存在同名动作", expectIllegalArgument { reopened.addExercise("卧推") })
            reopened.deleteExercise(exercise)
            assertTrue(reopened.setsFor(plan, 1).first().isEmpty())
        } finally {
            reopened.close()
        }
    }

    // ---------- 辅助 ----------

    private suspend fun expectIllegalArgument(block: suspend () -> Any?): String {
        try {
            block()
        } catch (e: IllegalArgumentException) {
            return e.message.orEmpty()
        }
        throw AssertionError("预期抛出 IllegalArgumentException，但没有抛出")
    }

    /** 可手动推进的时钟，用来精确控制 createdAt / updatedAt */
    private class MutableClock(private var current: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = this
        override fun instant(): Instant = current
        fun advanceMillis(millis: Long) {
            current = current.plusMillis(millis)
        }
    }
}