package com.lifemanager.app.today

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.lifemanager.app.data.today.TodoTask
import com.lifemanager.app.data.today.TodayOpenHelper
import com.lifemanager.app.data.today.TodayRepository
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
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/**
 * 今日待办仓库（SQLiteOpenHelper / today.db）测试：
 * 新增与当天查询、完成状态与 completedAt 写入/清空、排序、删除、按日期隔离、
 * purgeBefore 物理删除更早记录且不影响今天、重开数据库数据仍在。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TodayRepositoryTest {

    private lateinit var context: Context
    private lateinit var dbName: String
    private val fixedInstant: Instant = Instant.parse("2026-12-24T02:30:00Z")
    private val clock: Clock = Clock.fixed(fixedInstant, ZoneId.systemDefault())
    private val today: LocalDate = LocalDate.now(clock)
    private lateinit var repo: TodayRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // 每个用例用独立库文件，互不干扰；关闭数据库后可验证持久化
        dbName = "today-test-${UUID.randomUUID()}.db"
        repo = TodayRepository(context, clock = clock, dbName = dbName)
    }

    @After
    fun tearDown() {
        repo.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun addTask_trimsFields_andQueriesToday() = runBlocking {
        val id = repo.addTask(title = "  买水  ", note = "  两瓶  ")

        assertTrue(repo.tasksOf(today.minusDays(1)).first().isEmpty())

        val tasks = repo.tasksOf(today).first()
        assertEquals(1, tasks.size)
        val task = tasks.single()
        assertEquals(id, task.id)
        assertEquals("买水", task.title)
        assertEquals("两瓶", task.note)
        assertEquals(today.toString(), task.date)
        assertEquals(today, task.localDate)
        assertFalse(task.done)
        assertEquals(fixedInstant.toEpochMilli(), task.createdAt)
        assertNull(task.completedAt)
    }

    @Test
    fun addTask_blankTitle_isRejected_andBlankNoteBecomesNull() = runBlocking {
        var rejected = false
        try {
            repo.addTask(title = "   ", note = "备注")
        } catch (e: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
        assertTrue(repo.tasksOf(today).first().isEmpty())

        repo.addTask(title = "读书", note = "   ")
        val task = repo.tasksOf(today).first().single()
        assertEquals("读书", task.title)
        assertNull(task.note)
    }

    @Test
    fun setDone_writesCompletedAt_andUnsetClearsIt() = runBlocking {
        val id = repo.addTask(title = "跑步", note = null)

        repo.setDone(id, true)
        val done = repo.tasksOf(today).first().single()
        assertTrue(done.done)
        assertEquals(fixedInstant.toEpochMilli(), done.completedAt)

        repo.setDone(id, false)
        val undone = repo.tasksOf(today).first().single()
        assertFalse(undone.done)
        assertNull(undone.completedAt)
    }

    @Test
    fun tasksOf_putsUnfinishedAboveDone() = runBlocking {
        val first = repo.addTask(title = "第一件", note = null)
        val second = repo.addTask(title = "第二件", note = null)
        repo.setDone(first, true)

        val tasks = repo.tasksOf(today).first()
        assertEquals(listOf("第二件", "第一件"), tasks.map(TodoTask::title))
        assertEquals(listOf(second, first), tasks.map(TodoTask::id))
    }

    @Test
    fun deleteTask_removesRowImmediately() = runBlocking {
        val keep = repo.addTask(title = "保留", note = null)
        val remove = repo.addTask(title = "删掉", note = null)

        repo.deleteTask(remove)

        val tasks = repo.tasksOf(today).first()
        assertEquals(1, tasks.size)
        assertEquals(keep, tasks.single().id)
    }

    @Test
    fun tasksOf_isIsolatedByDate() = runBlocking {
        repo.addTask(title = "昨天的事", note = null, date = today.minusDays(1))
        repo.addTask(title = "今天的事", note = null, date = today)
        repo.addTask(title = "明天的事", note = null, date = today.plusDays(1))

        assertEquals(listOf("昨天的事"), repo.tasksOf(today.minusDays(1)).first().map(TodoTask::title))
        assertEquals(listOf("今天的事"), repo.tasksOf(today).first().map(TodoTask::title))
        assertEquals(listOf("明天的事"), repo.tasksOf(today.plusDays(1)).first().map(TodoTask::title))
    }

    @Test
    fun purgeBefore_physicallyDeletesEarlierTasks_andKeepsToday() = runBlocking {
        val old = repo.addTask(title = "前天的事", note = null, date = today.minusDays(2))
        val yesterday = repo.addTask(title = "昨天的事", note = null, date = today.minusDays(1))
        val todayId = repo.addTask(title = "今天的事", note = null, date = today)
        assertTrue(old > 0 && yesterday > 0 && todayId > 0)

        val deleted = repo.purgeBefore(today)
        assertEquals(2, deleted)

        assertTrue(repo.tasksOf(today.minusDays(2)).first().isEmpty())
        assertTrue(repo.tasksOf(today.minusDays(1)).first().isEmpty())
        assertEquals(listOf("今天的事"), repo.tasksOf(today).first().map(TodoTask::title))

        // 直接查库确认是物理删除：表里只剩今天这一条
        val dbFile = context.getDatabasePath(dbName)
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT COUNT(*) FROM ${TodayOpenHelper.TABLE_TASKS}", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
        }
    }

    @Test
    fun purgeBefore_nextDayClearsTodayList() = runBlocking {
        repo.addTask(title = "今天没做完", note = null, date = today)
        repo.addTask(title = "今天做完了", note = null, date = today).also { repo.setDone(it, true) }

        val tomorrow = today.plusDays(1)
        assertEquals(2, repo.purgeBefore(tomorrow))
        assertTrue(repo.tasksOf(tomorrow).first().isEmpty())
        assertTrue(repo.tasksOf(today).first().isEmpty())
    }

    @Test
    fun reopeningDatabase_keepsData() = runBlocking {
        val id = repo.addTask(title = "背单词", note = "20 个")
        repo.setDone(id, true)
        repo.close()

        val reopened = TodayRepository(context, clock = clock, dbName = dbName)
        try {
            val tasks = reopened.tasksOf(today).first()
            assertEquals(1, tasks.size)
            val task = tasks.single()
            assertEquals(id, task.id)
            assertEquals("背单词", task.title)
            assertEquals("20 个", task.note)
            assertTrue(task.done)
            assertEquals(fixedInstant.toEpochMilli(), task.completedAt)
        } finally {
            reopened.close()
        }
    }
}