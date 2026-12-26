package com.lifemanager.app.data.backup

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import com.lifemanager.app.data.background.BackgroundRepository
import com.lifemanager.app.data.background.BackgroundSpec
import com.lifemanager.app.data.docs.DocSnapshot
import com.lifemanager.app.data.docs.DocsRepository
import com.lifemanager.app.data.docs.isMdFileName
import com.lifemanager.app.data.docs.validateDocName
import com.lifemanager.app.data.fitness.Exercise
import com.lifemanager.app.data.fitness.FitnessRepository
import com.lifemanager.app.data.fitness.FitnessSnapshot
import com.lifemanager.app.data.fitness.Plan
import com.lifemanager.app.data.fitness.PlanExercise
import com.lifemanager.app.data.fitness.exerciseNameKey
import com.lifemanager.app.data.log.EndReason
import com.lifemanager.app.data.log.LogRecord
import com.lifemanager.app.data.log.LogRepository
import com.lifemanager.app.data.log.LogSession
import com.lifemanager.app.data.log.LogSnapshot
import com.lifemanager.app.data.log.LogStage
import com.lifemanager.app.data.log.StimulusLevel
import com.lifemanager.app.data.log.validateLogRecord
import com.lifemanager.app.data.settings.SettingsRepository
import com.lifemanager.app.data.today.TodayRepository
import com.lifemanager.app.data.today.TodoTask
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 全局备份导出 / 导入（schemaVersion = 4）：
 * 一个 JSON 文件包含全部本地数据——设置、自定义背景（归一化后的背景图 base64，可为 null）、今日待办、
 * 文档仓库（正文 + 元数据）、健身（动作、图片字节 base64、计划、各天安排）、
 * 私密记录（每次的时长/刺激强度/是否射精 + 各阶段下数）。
 *
 * 导入语义 = 整机覆盖：先完整解析并校验备份文件（任何一处不合法都直接失败、不改动本机任何数据），
 * 校验通过后把设置、背景与各模块数据都替换成备份里的内容，换机后数据与导出时一模一样。
 * 兼容旧版备份：
 * - v1（只有 settings，没有 modules）：只恢复设置，不碰本机模块数据与自定义背景；
 * - v2（今日待办 + 文档 + 健身，没有 log）：恢复这三块与设置，不碰本机私密记录与自定义背景；
 * - v3（四模块，没有 background）：恢复四模块与设置，不碰本机自定义背景；
 * - v4：四模块 + 设置 + 自定义背景（备份里 background 为 null 时导入后本机恢复默认背景）。
 */
class BackupManager(
    private val settings: SettingsRepository,
    private val today: TodayRepository,
    private val docs: DocsRepository,
    private val fitness: FitnessRepository,
    private val log: LogRepository,
    private val background: BackgroundRepository,
) {

    /** App 内使用：设置用独立实例，四个模块与背景复用进程内共享仓库 */
    constructor(context: Context) : this(
        SettingsRepository(context),
        TodayRepository.shared(context),
        DocsRepository.shared(context),
        FitnessRepository.shared(context),
        LogRepository.shared(context),
        BackgroundRepository.shared(context),
    )

    /** 导出完整备份 JSON（schemaVersion = 4） */
    suspend fun buildBackupJson(): String {
        val root = JSONObject()
        root.put("app", SettingsRepository.APP_TAG)
        root.put("schemaVersion", SCHEMA_VERSION)
        root.put("exportedAt", LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
        root.put("settings", settings.snapshotSettings())
        root.put("background", backgroundToJson(background.readImageBytes()))

        val modules = JSONObject()
        modules.put("today", todayToJson(today.exportAll()))
        modules.put("docs", docsToJson(docs.exportAll()))
        modules.put("fitness", fitnessToJson(fitness.exportSnapshot()))
        modules.put("log", logToJson(log.exportSnapshot()))
        root.put("modules", modules)
        return root.toString(2)
    }

    /**
     * 从备份 JSON 恢复全部数据（覆盖本机）。
     * 返回 false 表示文件不是人生管理器的合法备份（或版本不支持），此时本机数据保持原样、不做任何改动。
     */
    suspend fun restoreBackupJson(json: String): Boolean {
        val parsed = try {
            parse(json)
        } catch (e: Exception) {
            return false
        }
        return try {
            // v4 才恢复背景（备份里 background 为 null 时清掉本机自定义背景）；旧版本备份保留本机自定义背景
            if (parsed.restoreBackground) {
                if (!background.replaceFromBackup(parsed.backgroundBytes)) return false
            }
            settings.applySettings(parsed.settings)
            parsed.todayTasks?.let { today.replaceAll(it) }
            parsed.docs?.let { docs.replaceAll(it) }
            parsed.fitness?.let { fitness.restoreSnapshot(it) }
            parsed.log?.let { log.restoreSnapshot(it) }
            true
        } catch (e: Exception) {
            false
        }
    }

    // ===== 序列化 =====

    /** 背景图序列化：没有自定义背景时写 JSON null；有则写归一化 JPEG 的 base64 */
    private fun backgroundToJson(bytes: ByteArray?): Any {
        if (bytes == null || bytes.isEmpty()) return JSONObject.NULL
        return JSONObject().apply {
            put("format", "jpeg")
            put("data", Base64.encodeToString(bytes, Base64.NO_WRAP))
        }
    }

    private fun todayToJson(tasks: List<TodoTask>): JSONObject {
        val array = JSONArray()
        tasks.forEach { task ->
            array.put(JSONObject().apply {
                put("title", task.title)
                putNullable("note", task.note)
                put("date", task.date)
                put("done", task.done)
                put("createdAt", task.createdAt)
                putNullable("completedAt", task.completedAt)
            })
        }
        return JSONObject().put("tasks", array)
    }

    private fun docsToJson(docs: List<DocSnapshot>): JSONObject {
        val array = JSONArray()
        docs.forEach { doc ->
            array.put(JSONObject().apply {
                put("fileName", doc.fileName)
                put("content", doc.content)
                put("createdAt", doc.createdAt)
                put("updatedAt", doc.updatedAt)
            })
        }
        return JSONObject().put("docs", array)
    }

    private fun fitnessToJson(snapshot: FitnessSnapshot): JSONObject {
        val exercises = JSONArray()
        snapshot.exercises.forEach { e ->
            exercises.put(JSONObject().apply {
                put("id", e.id)
                put("name", e.name)
                putNullable("note", e.note)
                put("imageFiles", JSONArray(e.imageFiles))
                putNullable("defaultWeightKg", e.defaultWeightKg)
                putNullable("defaultSets", e.defaultSets)
                putNullable("defaultReps", e.defaultReps)
                put("createdAt", e.createdAt)
                put("updatedAt", e.updatedAt)
            })
        }
        val plans = JSONArray()
        snapshot.plans.forEach { p ->
            plans.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("cycleDays", p.cycleDays)
                put("createdAt", p.createdAt)
                put("updatedAt", p.updatedAt)
            })
        }
        val entries = JSONArray()
        snapshot.planExercises.forEach { pe ->
            entries.put(JSONObject().apply {
                put("id", pe.id)
                put("planId", pe.planId)
                put("dayIndex", pe.dayIndex)
                put("exerciseId", pe.exerciseId)
                putNullable("weightKg", pe.weightKg)
                putNullable("sets", pe.sets)
                putNullable("reps", pe.reps)
                put("position", pe.position)
                put("createdAt", pe.createdAt)
                put("followDefault", pe.followDefault)
            })
        }
        val images = JSONArray()
        snapshot.images.forEach { (fileName, bytes) ->
            images.put(JSONObject().apply {
                put("fileName", fileName)
                put("data", Base64.encodeToString(bytes, Base64.NO_WRAP))
            })
        }
        return JSONObject().apply {
            put("exercises", exercises)
            put("plans", plans)
            put("planExercises", entries)
            put("images", images)
        }
    }

    private fun logToJson(snapshot: LogSnapshot): JSONObject {
        val records = JSONArray()
        snapshot.records.forEach { record ->
            val session = record.session
            val stages = JSONArray()
            record.stages.forEach { stage ->
                stages.put(JSONObject().apply {
                    put("id", stage.id)
                    put("stageIndex", stage.stageIndex)
                    put("endSec", stage.endSec)
                    put("strokes", stage.strokes)
                })
            }
            records.put(JSONObject().apply {
                put("id", session.id)
                put("startedAt", session.startedAt)
                put("endedAt", session.endedAt)
                put("durationSec", session.durationSec)
                put("stimulationLevel", session.stimulationLevel.name)
                put("ejaculated", session.ejaculated)
                put("endReason", session.endReason.name)
                put("stageCount", session.stageCount)
                put("totalStrokes", session.totalStrokes)
                put("createdAt", session.createdAt)
                put("stages", stages)
            })
        }
        return JSONObject().put("records", records)
    }

    // ===== 解析与校验（只读，不改本机数据） =====

    private class ParsedBackup(
        val settings: JSONObject,
        val todayTasks: List<TodoTask>?,
        val docs: List<DocSnapshot>?,
        val fitness: FitnessSnapshot?,
        val log: LogSnapshot?,
        /** v4 备份里的背景图字节；null 表示备份里没有自定义背景 */
        val backgroundBytes: ByteArray?,
        /** 只有 v4 才替换本机背景；v1/v2/v3 保留本机自定义背景 */
        val restoreBackground: Boolean,
    )

    private fun parse(json: String): ParsedBackup {
        val root = JSONObject(json)
        require(root.optString("app") == SettingsRepository.APP_TAG) { "不是人生管理器的备份" }
        val version = root.optInt("schemaVersion", 0)
        require(version in 1..SCHEMA_VERSION) { "不支持的备份版本" }
        val settings = root.optJSONObject("settings") ?: throw IllegalArgumentException("缺少 settings")
        if (version == 1) {
            return ParsedBackup(
                settings = settings,
                todayTasks = null,
                docs = null,
                fitness = null,
                log = null,
                backgroundBytes = null,
                restoreBackground = false,
            )
        }
        val modules = root.optJSONObject("modules") ?: throw IllegalArgumentException("缺少 modules")
        val todayTasks = parseToday(modules.getJSONObject("today"))
        val docs = parseDocs(modules.getJSONObject("docs"))
        val fitness = parseFitness(modules.getJSONObject("fitness"))
        val log = if (version >= 3) parseLog(modules.getJSONObject("log")) else null
        val backgroundBytes = if (version >= 4) parseBackground(root.opt("background")) else null
        return ParsedBackup(
            settings = settings,
            todayTasks = todayTasks,
            docs = docs,
            fitness = fitness,
            log = log,
            backgroundBytes = backgroundBytes,
            restoreBackground = version >= 4,
        )
    }

    /**
     * 解析并完整校验 v4 备份里的自定义背景（不改本机）：
     * background 为 null / 缺失 → 没有自定义背景；否则必须是带 data 的对象，base64 可解码、
     * 是完整 JPEG（SOI + EOI）、尺寸不超归一化上限且 BitmapFactory 能完整解码，否则整份备份拒绝。
     */
    private fun parseBackground(raw: Any?): ByteArray? {
        if (raw == null || raw == JSONObject.NULL) return null
        val obj = raw as? JSONObject ?: throw IllegalArgumentException("背景图字段非法")
        val data = obj.getString("data")
        require(data.isNotBlank()) { "背景图数据为空" }
        val bytes = try {
            Base64.decode(data, Base64.DEFAULT)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("背景图 base64 非法")
        }
        require(BackgroundSpec.isCompleteJpeg(bytes)) { "背景图不是完整的 JPEG 或超出大小上限" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "背景图无法解码" }
        require(BackgroundSpec.isWithinNormalizedCaps(bounds.outWidth, bounds.outHeight)) { "背景图尺寸超出上限" }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        require(decoded != null) { "背景图已损坏" }
        decoded.recycle()
        return bytes
    }

    /** 解析私密记录：完整校验 id 唯一性、刺激强度 / 结束方式枚举、每条记录与阶段明细的一致性（不改本机） */
    private fun parseLog(obj: JSONObject): LogSnapshot {
        val recordsArray = obj.getJSONArray("records")
        val records = ArrayList<LogRecord>(recordsArray.length())
        val sessionIds = HashSet<Long>()
        val stageIds = HashSet<Long>()
        for (i in 0 until recordsArray.length()) {
            val item = recordsArray.getJSONObject(i)
            val id = item.getLong("id")
            require(id > 0L && sessionIds.add(id)) { "私密记录 id 非法或重复" }
            val level = enumValueOrThrow<StimulusLevel>(item.getString("stimulationLevel"))
            val endReason = enumValueOrThrow<EndReason>(item.getString("endReason"))
            val stagesArray = item.getJSONArray("stages")
            val stages = ArrayList<LogStage>(stagesArray.length())
            for (j in 0 until stagesArray.length()) {
                val stageItem = stagesArray.getJSONObject(j)
                val stageId = stageItem.getLong("id")
                require(stageId > 0L && stageIds.add(stageId)) { "私密记录阶段 id 非法或重复" }
                stages += LogStage(
                    id = stageId,
                    sessionId = id,
                    stageIndex = stageItem.getInt("stageIndex"),
                    endSec = stageItem.getInt("endSec"),
                    strokes = stageItem.getInt("strokes"),
                )
            }
            val session = LogSession(
                id = id,
                startedAt = item.getLong("startedAt"),
                endedAt = item.getLong("endedAt"),
                durationSec = item.getInt("durationSec"),
                stimulationLevel = level,
                ejaculated = item.getBoolean("ejaculated"),
                endReason = endReason,
                stageCount = item.getInt("stageCount"),
                totalStrokes = item.getInt("totalStrokes"),
                createdAt = item.getLong("createdAt"),
            )
            val record = LogRecord(session = session, stages = stages.sortedBy { it.stageIndex })
            validateLogRecord(record)
            records += record
        }
        return LogSnapshot(records = records)
    }

    private inline fun <reified T : Enum<T>> enumValueOrThrow(raw: String): T =
        try {
            enumValueOf<T>(raw)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("非法的枚举值：$raw")
        }

    private fun parseToday(obj: JSONObject): List<TodoTask> {
        val array = obj.getJSONArray("tasks")
        val result = ArrayList<TodoTask>(array.length())
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val title = item.getString("title").trim()
            require(title.isNotEmpty()) { "待办标题为空" }
            val note = nullableString(item, "note")?.trim()?.takeIf { it.isNotEmpty() }
            val dateText = item.getString("date")
            LocalDate.parse(dateText) // 校验 yyyy-MM-dd
            val done = item.getBoolean("done")
            val createdAt = item.getLong("createdAt")
            val completedAt = nullableLong(item, "completedAt")
            result += TodoTask(
                id = 0L,
                title = title,
                note = note,
                date = dateText,
                done = done,
                createdAt = createdAt,
                completedAt = completedAt,
            )
        }
        return result
    }

    private fun parseDocs(obj: JSONObject): List<DocSnapshot> {
        val array = obj.getJSONArray("docs")
        val result = ArrayList<DocSnapshot>(array.length())
        val seen = HashSet<String>()
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val fileName = item.getString("fileName")
            require(isMdFileName(fileName)) { "非法文档文件名" }
            validateDocName(fileName)?.let { throw IllegalArgumentException(it) }
            require(seen.add(fileName.lowercase(Locale.ROOT))) { "文档文件名重复" }
            result += DocSnapshot(
                fileName = fileName,
                content = item.getString("content"),
                createdAt = item.getLong("createdAt"),
                updatedAt = item.getLong("updatedAt"),
            )
        }
        return result
    }

    private fun parseFitness(obj: JSONObject): FitnessSnapshot {
        val exercisesArray = obj.getJSONArray("exercises")
        val exercises = ArrayList<Exercise>(exercisesArray.length())
        val exerciseIds = HashSet<Long>()
        val exerciseNames = HashSet<String>()
        for (i in 0 until exercisesArray.length()) {
            val item = exercisesArray.getJSONObject(i)
            val id = item.getLong("id")
            require(id > 0L && exerciseIds.add(id)) { "动作 id 非法或重复" }
            val name = item.getString("name").trim()
            require(name.isNotEmpty()) { "动作名称为空" }
            require(exerciseNames.add(exerciseNameKey(name))) { "动作重名" }
            val imageFilesArray = item.optJSONArray("imageFiles") ?: JSONArray()
            val imageFiles = ArrayList<String>(imageFilesArray.length())
            for (j in 0 until imageFilesArray.length()) {
                val fileName = imageFilesArray.getString(j)
                require(isSafeImageFileName(fileName)) { "非法图片文件名" }
                require(!imageFiles.contains(fileName)) { "图片重复" }
                imageFiles += fileName
            }
            require(imageFiles.size <= FitnessRepository.MAX_EXERCISE_IMAGES) { "图片数量超出上限" }
            val weight = nullableDouble(item, "defaultWeightKg")?.also {
                require(it.isFinite() && it >= 0.0) { "默认重量非法" }
            }
            val sets = nullableInt(item, "defaultSets")?.also { require(it > 0) { "默认组数非法" } }
            val reps = nullableInt(item, "defaultReps")?.also { require(it > 0) { "默认次数非法" } }
            exercises += Exercise(
                id = id,
                name = name,
                note = nullableString(item, "note")?.trim()?.takeIf { it.isNotEmpty() },
                imageFiles = imageFiles,
                defaultWeightKg = weight,
                defaultSets = sets,
                defaultReps = reps,
                createdAt = item.getLong("createdAt"),
                updatedAt = item.getLong("updatedAt"),
            )
        }

        val plansArray = obj.getJSONArray("plans")
        val plans = ArrayList<Plan>(plansArray.length())
        val planIds = HashSet<Long>()
        for (i in 0 until plansArray.length()) {
            val item = plansArray.getJSONObject(i)
            val id = item.getLong("id")
            require(id > 0L && planIds.add(id)) { "计划 id 非法或重复" }
            val name = item.getString("name").trim()
            require(name.isNotEmpty()) { "计划名称为空" }
            val cycleDays = item.getInt("cycleDays")
            require(cycleDays in FitnessRepository.MIN_CYCLE_DAYS..FitnessRepository.MAX_CYCLE_DAYS) { "循环天数非法" }
            plans += Plan(
                id = id,
                name = name,
                cycleDays = cycleDays,
                createdAt = item.getLong("createdAt"),
                updatedAt = item.getLong("updatedAt"),
            )
        }
        val planCycleById = plans.associate { it.id to it.cycleDays }

        val entriesArray = obj.getJSONArray("planExercises")
        val entries = ArrayList<PlanExercise>(entriesArray.length())
        val entryIds = HashSet<Long>()
        val entryKeys = HashSet<Triple<Long, Int, Long>>()
        for (i in 0 until entriesArray.length()) {
            val item = entriesArray.getJSONObject(i)
            val id = item.getLong("id")
            require(id > 0L && entryIds.add(id)) { "安排 id 非法或重复" }
            val planId = item.getLong("planId")
            val cycleDays = planCycleById[planId] ?: throw IllegalArgumentException("安排引用了不存在的计划")
            val dayIndex = item.getInt("dayIndex")
            require(dayIndex in 1..cycleDays) { "安排天数越界" }
            val exerciseId = item.getLong("exerciseId")
            require(exerciseId in exerciseIds) { "安排引用了不存在的动作" }
            require(entryKeys.add(Triple(planId, dayIndex, exerciseId))) { "同一天安排了重复动作" }
            val weight = nullableDouble(item, "weightKg")?.also {
                require(it.isFinite() && it >= 0.0) { "重量非法" }
            }
            val sets = nullableInt(item, "sets")?.also { require(it > 0) { "组数非法" } }
            val reps = nullableInt(item, "reps")?.also { require(it > 0) { "次数非法" } }
            entries += PlanExercise(
                id = id,
                planId = planId,
                dayIndex = dayIndex,
                exerciseId = exerciseId,
                weightKg = weight,
                sets = sets,
                reps = reps,
                position = item.getInt("position"),
                createdAt = item.getLong("createdAt"),
                followDefault = if (item.has("followDefault") && !item.isNull("followDefault")) {
                    item.getBoolean("followDefault")
                } else {
                    true
                },
            )
        }

        val imagesArray = obj.optJSONArray("images") ?: JSONArray()
        val images = LinkedHashMap<String, ByteArray>()
        for (i in 0 until imagesArray.length()) {
            val item = imagesArray.getJSONObject(i)
            val fileName = item.getString("fileName")
            require(isSafeImageFileName(fileName)) { "非法图片文件名" }
            val data = item.getString("data")
            images[fileName] = Base64.decode(data, Base64.DEFAULT)
        }

        return FitnessSnapshot(
            exercises = exercises,
            plans = plans,
            planExercises = entries,
            images = images,
        )
    }

    private fun isSafeImageFileName(fileName: String): Boolean {
        if (fileName.isBlank() || fileName == "." || fileName == "..") return false
        return fileName.none { it == '/' || it == '\\' }
    }

    private fun JSONObject.putNullable(key: String, value: Any?) {
        if (value == null) put(key, JSONObject.NULL) else put(key, value)
    }

    private fun nullableString(obj: JSONObject, key: String): String? =
        if (!obj.has(key) || obj.isNull(key)) null else obj.getString(key)

    private fun nullableLong(obj: JSONObject, key: String): Long? =
        if (!obj.has(key) || obj.isNull(key)) null else obj.getLong(key)

    private fun nullableDouble(obj: JSONObject, key: String): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val number = obj.get(key) as? Number ?: throw IllegalArgumentException("数字字段非法：$key")
        return number.toDouble()
    }

    private fun nullableInt(obj: JSONObject, key: String): Int? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val number = obj.get(key) as? Number ?: throw IllegalArgumentException("数字字段非法：$key")
        val value = number.toDouble()
        require(value == value.toInt().toDouble()) { "整数字段非法：$key" }
        return value.toInt()
    }

    companion object {
        const val SCHEMA_VERSION = 4
    }
}