package com.lifemanager.app.docs

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.lifemanager.app.data.docs.DocsRepository
import com.lifemanager.app.data.docs.normalizeDocName
import com.lifemanager.app.data.docs.sanitizeImportedDocName
import com.lifemanager.app.data.docs.validateDocName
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
 * 文档仓库（docs.db + filesDir/docs 下的 .md 文件）测试：
 * 导入保存 / 新建 / 读取 / 保存修改重新排序 / 重命名 / 删除 /
 * 文件名与正文搜索（不区分大小写）/ 重名自动加后缀 / 重开仓库数据仍在。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DocsRepositoryTest {

    private lateinit var context: Context
    private lateinit var dbName: String
    private lateinit var docsDir: File
    private lateinit var clock: MutableClock
    private lateinit var repo: DocsRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbName = "docs-test-${UUID.randomUUID()}.db"
        docsDir = File(context.filesDir, "docs-test-${UUID.randomUUID()}")
        clock = MutableClock(Instant.parse("2026-12-25T02:00:00Z"))
        repo = DocsRepository(context, clock = clock, dbName = dbName, docsDir = docsDir)
    }

    @After
    fun tearDown() {
        repo.close()
        context.deleteDatabase(dbName)
        docsDir.deleteRecursively()
    }

    // ---------- 导入 ----------

    @Test
    fun importDoc_savesUtf8ContentAndAppendsMd() = runBlocking {
        val meta = repo.importDoc("读书笔记", "\uFEFF# 标题\n\n正文第一段")

        assertEquals("读书笔记.md", meta.fileName)
        assertEquals("读书笔记.md", meta.id)
        assertEquals("读书笔记", meta.title)
        assertEquals(clock.millis(), meta.createdAt)
        assertEquals(clock.millis(), meta.updatedAt)

        // 正文真的落在 docs 目录下的 .md 文件里，且 BOM 被去掉
        val file = File(docsDir, "读书笔记.md")
        assertTrue(file.isFile)
        assertEquals("# 标题\n\n正文第一段", file.readText(Charsets.UTF_8))

        assertEquals("# 标题\n\n正文第一段", repo.read(meta.id))
        assertEquals(listOf(meta), repo.docs.first())
    }

    @Test
    fun importDoc_duplicateNames_getNumericSuffixWithoutOverwriting() = runBlocking {
        val first = repo.importDoc("笔记.md", "第一篇")
        val second = repo.importDoc("笔记.md", "第二篇")
        val third = repo.importDoc("笔记", "第三篇")

        assertEquals("笔记.md", first.fileName)
        assertEquals("笔记-1.md", second.fileName)
        assertEquals("笔记-2.md", third.fileName)

        assertEquals("第一篇", repo.read(first.id))
        assertEquals("第二篇", repo.read(second.id))
        assertEquals("第三篇", repo.read(third.id))
        assertEquals(3, repo.docs.first().size)
    }

    @Test
    fun importDoc_duplicateIsCaseInsensitive() = runBlocking {
        val first = repo.importDoc("Note.md", "a")
        val second = repo.importDoc("NOTE.MD", "b")

        assertEquals("Note.md", first.fileName)
        assertEquals("NOTE-1.md", second.fileName)
        assertEquals("a", repo.read(first.id))
        assertEquals("b", repo.read(second.id))
    }

    @Test
    fun importDoc_missingOrIllegalName_fallsBackOrSanitizes() = runBlocking {
        assertEquals("未命名.md", sanitizeImportedDocName(null))
        assertEquals("未命名.md", sanitizeImportedDocName("   "))
        assertEquals("a_b_c.md", sanitizeImportedDocName("a/b:c"))

        val unnamed = repo.importDoc("", "内容")
        val unnamedAgain = repo.importDoc("   ", "另一份")
        assertEquals("未命名.md", unnamed.fileName)
        assertEquals("未命名-1.md", unnamedAgain.fileName)

        val messy = repo.importDoc("../逃逸\\文件", "x")
        assertEquals("_逃逸_文件.md", messy.fileName)
        // 文件仍然落在 docs 目录内部，没有写到目录外
        assertEquals(docsDir.canonicalPath, File(docsDir, messy.fileName).parentFile?.canonicalPath)
    }

    // ---------- 新建 ----------

    @Test
    fun create_createsEmptyDoc_andRejectsInvalidOrDuplicateNames() = runBlocking {
        val meta = repo.create("草稿")
        assertEquals("草稿.md", meta.fileName)
        assertEquals("草稿", meta.title)
        assertEquals("", repo.read(meta.id))
        assertEquals("", File(docsDir, "草稿.md").readText(Charsets.UTF_8))

        // 空名 / 路径字符 / 以点开头 都拒绝
        assertEquals("文件名不能为空", expectIllegalArgument { repo.create("   ") })
        assertEquals("文件名不能为空", expectIllegalArgument { repo.create(".md") })
        assertTrue(expectIllegalArgument { repo.create("a/b") }.contains("/"))
        assertTrue(expectIllegalArgument { repo.create("a\\b") }.contains("\\"))
        assertTrue(expectIllegalArgument { repo.create("a:b") }.contains(":"))
        assertTrue(expectIllegalArgument { repo.create(".hidden") }.contains("点"))

        // 重名（含大小写不同、带不带 .md）都拒绝
        assertEquals("已存在同名文档", expectIllegalArgument { repo.create("草稿") })
        assertEquals("已存在同名文档", expectIllegalArgument { repo.create("草稿.md") })
        assertEquals("已存在同名文档", expectIllegalArgument { repo.create("草稿.MD") })

        assertEquals(1, repo.docs.first().size)
    }

    @Test
    fun nameRules_normalizeAndValidate() {
        assertEquals("读书笔记.md", normalizeDocName("  读书笔记  "))
        assertEquals("读书笔记.md", normalizeDocName("读书笔记.md"))
        assertEquals("读书笔记.md", normalizeDocName("读书笔记.MD"))
        assertNull(validateDocName("读书笔记"))
        assertNull(validateDocName("notes 2026.md"))
        assertEquals("文件名不能为空", validateDocName(""))
        assertEquals("文件名不能为空", validateDocName(" .md "))
        assertEquals("文件名不能以点开头", validateDocName(".secret"))
        assertTrue(validateDocName("a/b") != null)
        assertTrue(validateDocName("a|b") != null)
        assertTrue(validateDocName("长".repeat(81)) != null)
    }

    // ---------- 读取 / 保存 ----------

    @Test
    fun read_returnsNullForMissingOrIllegalId() = runBlocking {
        assertNull(repo.read("不存在.md"))
        assertNull(repo.read("../outside.md"))
        assertNull(repo.read("sub/child.md"))

        val meta = repo.importDoc("存在.md", "hello")
        assertEquals("hello", repo.read(meta.id))
    }

    @Test
    fun save_writesBackContent_updatesUpdatedAt_andReordersByRecent() = runBlocking {
        val a = repo.create("A")
        clock.advanceMillis(1_000)
        val b = repo.create("B")

        // B 更新，排在最前
        assertEquals(listOf("B.md", "A.md"), repo.docs.first().map { it.fileName })

        clock.advanceMillis(1_000)
        repo.save(a.id, "# A 的新内容\n\n- 条目一\n- 条目二")

        assertEquals("# A 的新内容\n\n- 条目一\n- 条目二", repo.read(a.id))
        assertEquals("# A 的新内容\n\n- 条目一\n- 条目二", File(docsDir, "A.md").readText(Charsets.UTF_8))

        val docs = repo.docs.first()
        assertEquals(listOf("A.md", "B.md"), docs.map { it.fileName })
        assertEquals(clock.millis(), docs.first { it.id == a.id }.updatedAt)
        assertEquals(b.updatedAt, docs.first { it.id == b.id }.updatedAt)
        assertEquals(b.createdAt, docs.first { it.id == b.id }.createdAt)
    }

    @Test
    fun save_missingDoc_isRejected() = runBlocking {
        val message = expectIllegalArgument { repo.save("没有这篇.md", "x") }
        assertEquals("文档不存在", message)
    }

    // ---------- 重命名 ----------

    @Test
    fun rename_renamesFile_keepsContentAndValidation() = runBlocking {
        val doc = repo.create("旧名字")
        repo.save(doc.id, "正文内容")
        clock.advanceMillis(5_000)
        val before = repo.docs.first().single()

        val renamed = repo.rename(doc.id, "新名字")
        assertEquals("新名字.md", renamed.fileName)
        assertEquals("新名字", renamed.title)
        assertEquals(before.createdAt, renamed.createdAt)
        assertEquals(before.updatedAt, renamed.updatedAt)

        // 文件真的改名了：旧文件不存在、新文件有原内容
        assertFalse(File(docsDir, "旧名字.md").exists())
        assertEquals("正文内容", File(docsDir, "新名字.md").readText(Charsets.UTF_8))
        assertNull(repo.read("旧名字.md"))
        assertEquals("正文内容", repo.read("新名字.md"))
        assertEquals(listOf("新名字.md"), repo.docs.first().map { it.fileName })

        // 重命名规则同新建：非法字符、重名（不区分大小写）都拒绝
        val other = repo.create("别的")
        assertTrue(expectIllegalArgument { repo.rename(renamed.id, "a/b") }.contains("/"))
        assertEquals("文件名不能为空", expectIllegalArgument { repo.rename(renamed.id, "  ") })
        assertEquals("已存在同名文档", expectIllegalArgument { repo.rename(renamed.id, other.title) })
        assertEquals("已存在同名文档", expectIllegalArgument { repo.rename(renamed.id, "别的.MD") })

        // 改成和自己一样的名字（带不带 .md）是合法的空操作
        val same = repo.rename(renamed.id, "新名字")
        assertEquals("新名字.md", same.fileName)
        val sameWithExt = repo.rename(renamed.id, "新名字.md")
        assertEquals("新名字.md", sameWithExt.fileName)
        assertEquals(2, repo.docs.first().size)
    }

    // ---------- 删除 ----------

    @Test
    fun delete_removesDocAndFile() = runBlocking {
        val keep = repo.create("保留")
        val remove = repo.create("删掉")
        repo.save(remove.id, "要删的正文")
        assertTrue(File(docsDir, "删掉.md").exists())

        repo.delete(remove.id)

        assertEquals(listOf(keep.id), repo.docs.first().map { it.fileName })
        assertFalse(File(docsDir, "删掉.md").exists())
        assertNull(repo.read(remove.id))
        assertEquals("", repo.read(keep.id))

        // 删除不存在的文档不抛异常、不影响其他文档
        repo.delete("本来就不存在.md")
        assertEquals(listOf(keep.id), repo.docs.first().map { it.fileName })
        assertEquals("", File(docsDir, "保留.md").readText(Charsets.UTF_8))
    }

    // ---------- 搜索 ----------

    @Test
    fun search_matchesFileNameAndContent_caseInsensitive() = runBlocking {
        val kotlin = repo.importDoc("Kotlin笔记.md", "协程 CoroutineScope 与 Flow")
        clock.advanceMillis(1_000)
        val recipe = repo.importDoc("食谱.md", "番茄炒蛋：鸡蛋两个，番茄一个")
        clock.advanceMillis(1_000)
        val travel = repo.importDoc("Travel.md", "Japan Trip 2026\nMarkdown checklist")

        // 按文件名匹配（不区分大小写）
        assertEquals(listOf(kotlin.id), repo.search("kotlin").map { it.id })
        assertEquals(listOf(travel.id), repo.search("TRAVEL").map { it.id })
        // 按正文匹配（不区分大小写）
        assertEquals(listOf(kotlin.id), repo.search("coroutinescope").map { it.id })
        assertEquals(listOf(recipe.id), repo.search("番茄").map { it.id })
        assertEquals(listOf(travel.id), repo.search("japan").map { it.id })
        // 正文命中的和在另一篇正文里命中的都能搜到（每次结果各自按最近更新时间倒序）
        assertEquals(listOf(travel.id), repo.search("trip").map { it.id })
        assertEquals(listOf(travel.id), repo.search("CHECKLIST").map { it.id })
        // 无匹配
        assertTrue(repo.search("完全不存在的关键词").isEmpty())
        // 空关键词 / 纯空白返回全部（最近更新在前）
        assertEquals(listOf(travel.id, recipe.id, kotlin.id), repo.search("").map { it.id })
        assertEquals(listOf(travel.id, recipe.id, kotlin.id), repo.search("   ").map { it.id })
    }

    @Test
    fun search_reflectsSavedEdits() = runBlocking {
        val doc = repo.create("随记")
        assertTrue(repo.search("新加的词").isEmpty())

        repo.save(doc.id, "这里新加的词——搜索应该能命中")
        assertEquals(listOf(doc.id), repo.search("新加的词").map { it.id })

        repo.save(doc.id, "改掉了")
        assertTrue(repo.search("新加的词").isEmpty())
        assertEquals(listOf(doc.id), repo.search("改掉").map { it.id })
    }

    // ---------- 持久化 ----------

    @Test
    fun reopeningRepository_keepsDocsContentAndSearch() = runBlocking {
        val imported = repo.importDoc("导入的.md", "# 一直保存\n\nreopen me")
        clock.advanceMillis(1_000)
        val created = repo.create("新建的")
        repo.save(created.id, "保存后的内容 unique-token")
        repo.close()

        val reopened = DocsRepository(context, clock = clock, dbName = dbName, docsDir = docsDir)
        try {
            val docs = reopened.docs.first()
            assertEquals(listOf(created.id, imported.id), docs.map { it.fileName })
            assertEquals("# 一直保存\n\nreopen me", reopened.read(imported.id))
            assertEquals("保存后的内容 unique-token", reopened.read(created.id))
            assertEquals(listOf(created.id), reopened.search("UNIQUE-TOKEN").map { it.id })
            // 重开后重名判断仍然生效
            assertEquals("已存在同名文档", expectIllegalArgument { reopened.create("新建的") })
        } finally {
            reopened.close()
        }
    }

    // ---------- 辅助 ----------

    private suspend fun expectIllegalArgument(block: suspend () -> Unit): String {
        try {
            block()
        } catch (e: IllegalArgumentException) {
            return e.message.orEmpty()
        }
        throw AssertionError("预期抛出 IllegalArgumentException，但没有抛出")
    }

    /** 可手动推进的时钟，用来精确控制 updatedAt / 排序 */
    private class MutableClock(private var current: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = this
        override fun instant(): Instant = current
        fun advanceMillis(millis: Long) {
            current = current.plusMillis(millis)
        }
    }
}