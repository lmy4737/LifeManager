package com.lifemanager.app.data.docs

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Clock
import java.util.Locale

/**
 * 文档（Markdown 仓库）的本地数据层：
 * - 正文：App 私有目录 filesDir/docs/<文件名>.md（UTF-8，纯本地、不联网、不申请任何存储权限）
 * - 元数据：SQLiteOpenHelper 数据库 docs.db（只存文件名与创建/更新时间）
 *
 * 对外能力：
 * - [docs]：所有文档元数据，按最近更新时间倒序，任何写操作成功后自动重新发射
 * - [read] / [save]：读正文 / 写回正文并刷新更新时间
 * - [importDoc]：导入外部 .md（只接受 .md 文件，其他格式拒绝；重名自动追加 -1 / -2 …，不覆盖已有文档）
 * - [rename] / [delete]：重命名（同步改正文文件名，自动补 .md、禁止空名 / 非法字符 / 重名）/ 物理删除
 * - [search]：按「文件名 + 正文内容」匹配，不区分大小写
 *
 * 文档 id 就是文件名（[DocMeta.id] == [DocMeta.fileName]）。所有读写都在 IO 调度器上执行，
 * 写操作串行化，成功后递增版本号通知 [docs] 的收集者刷新。
 */
class DocsRepository(
    context: Context,
    private val clock: Clock = Clock.systemDefaultZone(),
    dbName: String = DB_NAME,
    docsDir: File? = null,
    dirName: String = DOCS_DIR_NAME,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val appContext = context.applicationContext
    private val dir: File = docsDir ?: File(appContext.filesDir, dirName)
    private val helper = DocsOpenHelper(appContext, dbName)
    private val writeMutex = Mutex()

    /** 数据版本号：每次写操作成功后 +1，[docs] 以它为触发器重新查询 */
    private val versions = MutableStateFlow(0L)

    init {
        ensureDir()
    }

    /** 所有文档的元数据，按最近更新时间倒序；任何写操作成功后自动重新发射 */
    val docs: Flow<List<DocMeta>> = versions
        .map { queryAll() }
        .flowOn(ioDispatcher)

    /**
     * 导入一篇外部文档：只接受 .md 文件（文件名以 .md 结尾，不区分大小写）；
     * 其他格式（.txt、.pdf、无后缀等）一律抛出 [IllegalArgumentException]（message 为「只能导入 .md 文件」），
     * 不会写文件也不会写元数据。
     * 文件名先按 [sanitizeImportedDocName] 整理（非法字符替换为下划线），
     * 若与现有文档重名（不区分大小写）则自动追加 -1、-2……，不会覆盖已有文档。
     * 正文开头的 UTF-8 BOM 会被去掉。返回实际落盘后的元数据。
     */
    suspend fun importDoc(fileName: String, content: String): DocMeta = write { db ->
        require(isMdFileName(fileName)) { DOC_ONLY_MD_ERROR }
        val now = clock.millis()
        val wanted = sanitizeImportedDocName(fileName)
        val finalName = uniqueName(db, wanted)
        ensureDir()
        val file = File(dir, finalName)
        file.writeText(content.removePrefix("\uFEFF"), Charsets.UTF_8)
        try {
            insertMeta(db, finalName, now, now)
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        DocMeta(fileName = finalName, createdAt = now, updatedAt = now)
    }

    /** 读取文档正文；文档不存在（或文件名非法）时返回 null */
    suspend fun read(id: String): String? = withContext(ioDispatcher) {
        readContentFile(id)
    }

    /**
     * 把编辑后的正文写回文档并刷新 updatedAt（排序会把它顶到最前）。
     * 文档不存在或文件名非法时抛出 [IllegalArgumentException]。
     */
    suspend fun save(id: String, content: String) {
        write { db ->
            val file = fileFor(id) ?: throw IllegalArgumentException("非法文件名")
            require(metaExists(db, id)) { "文档不存在" }
            ensureDir()
            file.writeText(content, Charsets.UTF_8)
            val values = ContentValues().apply {
                put(DocsOpenHelper.COL_UPDATED_AT, clock.millis())
            }
            db.update(
                DocsOpenHelper.TABLE_DOCS,
                values,
                "${DocsOpenHelper.COL_FILE_NAME} = ?",
                arrayOf(id),
            )
            Unit
        }
    }

    /**
     * 重命名文档：自动补 .md；空名、非法路径字符、与其他文档重名（不区分大小写）都会抛出
     * [IllegalArgumentException]，message 可直接展示给用户。
     * 正文文件会同步改名；重命名不改变 updatedAt（内容没变，列表顺序保持稳定）。
     * 新旧名字完全相同时直接返回原元数据。
     */
    suspend fun rename(id: String, newName: String): DocMeta = write { db ->
        validateDocName(newName)?.let { throw IllegalArgumentException(it) }
        val oldMeta = metaOf(db, id) ?: throw IllegalArgumentException("文档不存在")
        val target = normalizeDocName(newName)
        if (target == id) return@write oldMeta
        require(!nameTaken(db, target, ignoreId = id)) { "已存在同名文档" }
        ensureDir()
        val oldFile = File(dir, id)
        val newFile = File(dir, target)
        val hadOldFile = oldFile.isFile
        if (hadOldFile) {
            if (!oldFile.renameTo(newFile)) throw IllegalStateException("重命名失败，请重试")
        } else {
            // 正文文件意外缺失时补一个空文件，保证元数据与文件始终一一对应
            newFile.writeText("", Charsets.UTF_8)
        }
        val values = ContentValues().apply {
            put(DocsOpenHelper.COL_FILE_NAME, target)
            put(DocsOpenHelper.COL_NAME_KEY, nameKey(target))
        }
        val updated = db.update(
            DocsOpenHelper.TABLE_DOCS,
            values,
            "${DocsOpenHelper.COL_FILE_NAME} = ?",
            arrayOf(id),
        )
        if (updated == 0) {
            // 元数据更新失败：把文件改回原名，保持状态一致
            if (hadOldFile && newFile.exists()) newFile.renameTo(oldFile)
            throw IllegalStateException("重命名失败，请重试")
        }
        oldMeta.copy(fileName = target)
    }

    /** 物理删除文档：正文文件与元数据一起删掉；不存在时静默忽略 */
    suspend fun delete(id: String) {
        write { db ->
            fileFor(id)?.let { file -> if (file.isFile) file.delete() }
            db.delete(DocsOpenHelper.TABLE_DOCS, "${DocsOpenHelper.COL_FILE_NAME} = ?", arrayOf(id))
            Unit
        }
    }

    /**
     * 按关键词搜索文档：文件名或正文内容包含关键词即命中，不区分大小写；结果按最近更新时间倒序。
     * 关键词为空（或只有空白）时返回全部文档。文档数量只有几十篇，直接线性扫描文件即可。
     */
    suspend fun search(query: String): List<DocMeta> = withContext(ioDispatcher) {
        val all = queryAll()
        val needle = query.trim().lowercase(Locale.ROOT)
        if (needle.isEmpty()) return@withContext all
        all.filter { meta ->
            meta.fileName.lowercase(Locale.ROOT).contains(needle) ||
                (readContentFile(meta.fileName)?.lowercase(Locale.ROOT)?.contains(needle) == true)
        }
    }

    /** 关闭数据库连接（测试里模拟重开数据库时用；App 运行期间不需要调用） */
    fun close() {
        helper.close()
    }

    /** 导出全部文档（备份用）：元数据 + 正文，按最近更新时间倒序 */
    suspend fun exportAll(): List<DocSnapshot> = withContext(ioDispatcher) {
        queryAll().map { meta ->
            DocSnapshot(
                fileName = meta.fileName,
                content = readContentFile(meta.fileName) ?: "",
                createdAt = meta.createdAt,
                updatedAt = meta.updatedAt,
            )
        }
    }

    /**
     * 用备份里的文档整库覆盖本机（先清空本机文档文件与元数据，再按备份写回）。
     * 写之前先校验所有文件名，非法/重复直接抛异常且不改本机数据。
     */
    suspend fun replaceAll(docs: List<DocSnapshot>) = write { db ->
        docs.forEach { doc ->
            require(isMdFileName(doc.fileName)) { "非法文档文件名" }
            validateDocName(doc.fileName)?.let { throw IllegalArgumentException(it) }
        }
        require(docs.map { nameKey(it.fileName) }.distinct().size == docs.size) { "文档文件名重复" }

        ensureDir()
        dir.listFiles()?.forEach { if (it.isFile) it.delete() }
        db.delete(DocsOpenHelper.TABLE_DOCS, null, null)
        docs.forEach { doc ->
            val file = fileFor(doc.fileName) ?: throw IllegalArgumentException("非法文档文件名")
            file.writeText(doc.content, Charsets.UTF_8)
            insertMeta(db, doc.fileName, doc.createdAt, doc.updatedAt)
        }
    }

    /** 串行化写操作：在 IO 线程执行，成功后递增版本号触发所有查询流刷新 */
    private suspend fun <T> write(block: (SQLiteDatabase) -> T): T = writeMutex.withLock {
        withContext(ioDispatcher) {
            val result = block(helper.writableDatabase)
            versions.value = versions.value + 1
            result
        }
    }

    private fun queryAll(): List<DocMeta> {
        val db = helper.readableDatabase
        val sql = "SELECT ${DocsOpenHelper.COL_FILE_NAME}, ${DocsOpenHelper.COL_CREATED_AT}, " +
            "${DocsOpenHelper.COL_UPDATED_AT} FROM ${DocsOpenHelper.TABLE_DOCS} " +
            "ORDER BY ${DocsOpenHelper.COL_UPDATED_AT} DESC, ${DocsOpenHelper.COL_CREATED_AT} DESC, " +
            "${DocsOpenHelper.COL_ROW_ID} DESC"
        val cursor = db.rawQuery(sql, null)
        cursor.use { c ->
            val nameIdx = c.getColumnIndexOrThrow(DocsOpenHelper.COL_FILE_NAME)
            val createdIdx = c.getColumnIndexOrThrow(DocsOpenHelper.COL_CREATED_AT)
            val updatedIdx = c.getColumnIndexOrThrow(DocsOpenHelper.COL_UPDATED_AT)
            val result = ArrayList<DocMeta>(c.count)
            while (c.moveToNext()) {
                result += DocMeta(
                    fileName = c.getString(nameIdx),
                    createdAt = c.getLong(createdIdx),
                    updatedAt = c.getLong(updatedIdx),
                )
            }
            return result
        }
    }

    private fun metaOf(db: SQLiteDatabase, fileName: String): DocMeta? {
        val cursor = db.rawQuery(
            "SELECT ${DocsOpenHelper.COL_FILE_NAME}, ${DocsOpenHelper.COL_CREATED_AT}, " +
                "${DocsOpenHelper.COL_UPDATED_AT} FROM ${DocsOpenHelper.TABLE_DOCS} " +
                "WHERE ${DocsOpenHelper.COL_FILE_NAME} = ? LIMIT 1",
            arrayOf(fileName),
        )
        cursor.use { c ->
            if (!c.moveToFirst()) return null
            return DocMeta(
                fileName = c.getString(0),
                createdAt = c.getLong(1),
                updatedAt = c.getLong(2),
            )
        }
    }

    private fun metaExists(db: SQLiteDatabase, fileName: String): Boolean = metaOf(db, fileName) != null

    /**
     * 目标文件名是否已被占用：同时检查磁盘文件与元数据（都不区分大小写，靠 name_key 归一）。
     * [ignoreId] 用于重命名时排除文档自己。
     */
    private fun nameTaken(db: SQLiteDatabase, candidate: String, ignoreId: String?): Boolean {
        if (candidate != ignoreId && File(dir, candidate).exists()) return true
        val cursor = db.rawQuery(
            "SELECT 1 FROM ${DocsOpenHelper.TABLE_DOCS} " +
                "WHERE ${DocsOpenHelper.COL_NAME_KEY} = ? AND ${DocsOpenHelper.COL_FILE_NAME} != ? LIMIT 1",
            arrayOf(nameKey(candidate), ignoreId ?: ""),
        )
        cursor.use { return it.moveToFirst() }
    }

    /** 重名时自动追加 -1、-2……，返回第一个没被占用的文件名 */
    private fun uniqueName(db: SQLiteDatabase, wanted: String): String {
        if (!nameTaken(db, wanted, ignoreId = null)) return wanted
        val stem = wanted.removeSuffix(DOC_EXT)
        var index = 1
        while (true) {
            val candidate = "$stem-$index$DOC_EXT"
            if (!nameTaken(db, candidate, ignoreId = null)) return candidate
            index++
        }
    }

    private fun insertMeta(db: SQLiteDatabase, fileName: String, createdAt: Long, updatedAt: Long) {
        val values = ContentValues().apply {
            put(DocsOpenHelper.COL_FILE_NAME, fileName)
            put(DocsOpenHelper.COL_NAME_KEY, nameKey(fileName))
            put(DocsOpenHelper.COL_CREATED_AT, createdAt)
            put(DocsOpenHelper.COL_UPDATED_AT, updatedAt)
        }
        db.insertOrThrow(DocsOpenHelper.TABLE_DOCS, null, values)
    }

    private fun readContentFile(fileName: String): String? {
        val file = fileFor(fileName) ?: return null
        if (!file.isFile) return null
        return runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
    }

    /** 把文件名解析到 docs 目录内的文件；带路径分隔符或越界时返回 null，防止写到目录外 */
    private fun fileFor(fileName: String): File? {
        if (fileName.isBlank() || fileName.any { it == '/' || it == '\\' }) return null
        if (fileName == "." || fileName == "..") return null
        val file = File(dir, fileName)
        val parent = file.parentFile ?: return null
        val dirPath = runCatching { dir.canonicalPath }.getOrNull() ?: dir.absolutePath
        val parentPath = runCatching { parent.canonicalPath }.getOrNull() ?: return null
        return if (parentPath == dirPath) file else null
    }

    private fun ensureDir() {
        if (!dir.exists()) dir.mkdirs()
    }

    private fun nameKey(fileName: String): String = fileName.lowercase(Locale.ROOT)

    companion object {
        /** 元数据库文件名（存在 App 私有目录 databases/docs.db） */
        const val DB_NAME = "docs.db"

        /** 正文档目录名（App 私有目录 filesDir/docs） */
        const val DOCS_DIR_NAME = "docs"

        @Volatile
        private var sharedInstance: DocsRepository? = null

        /** 进程内共享实例：页面反复进出时复用同一个数据库连接 */
        fun shared(context: Context): DocsRepository {
            return sharedInstance ?: synchronized(this) {
                sharedInstance ?: DocsRepository(context.applicationContext).also {
                    sharedInstance = it
                }
            }
        }
    }
}