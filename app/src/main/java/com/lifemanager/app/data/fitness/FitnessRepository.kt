package com.lifemanager.app.data.fitness

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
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
 * 健身模块的本地仓库（SQLiteOpenHelper 实现，库文件 fitness.db，纯本地、不联网、无权限）。
 *
 * 核心规则：
 * - 动作名称必填、去空格非空、全库唯一（不区分大小写）；默认数值（重量/组数/次数）均可空。
 * - 计划循环天数 1..14，默认 3 天；减少循环天数时同步裁掉被移除天里的全部条目。
 * - 把动作加到计划某天时，条目数值自动复制动作「当前的默认值」（哪个字段空，条目对应字段就空），并标记为跟随默认值。
 * - 编辑某天条目时可选择是否把这组数值同时写回动作默认值：
 *   开启 → 写回动作默认值，并同步更新该动作所有「跟随默认值」的已有条目（跨天、跨计划）；
 *   关闭 → 只改这一天并标记为「单独设置」，动作默认值和其他天都不变。
 * - 在动作编辑页直接修改默认数值，也会同步更新该动作所有「跟随默认值」的已有条目；单独设置过的条目不受影响。
 * - 同一计划同一天不允许重复添加同一个动作；不同天可以添加同一个动作。
 * - 每个动作最多 [MAX_EXERCISE_IMAGES] 张图片，按添加顺序展示；删除动作会级联删除它的图片记录并清理图片文件。
 * - 删除动作：数据库级联删除它出现在所有计划里的条目和图片记录，并删除它的全部图片文件；动作库以外的计划不受影响。
 * - 删除计划：数据库级联删除它的全部条目，动作库不受影响。
 * - 移除某天条目：只删该条目，不删动作。
 *
 * 所有读写都在 IO 调度器上执行；写操作串行化，成功后递增版本号，通知所有查询流重新发射。
 */
class FitnessRepository(
    context: Context,
    private val clock: Clock = Clock.systemDefaultZone(),
    dbName: String = DB_NAME,
    imageDir: File? = null,
    dirName: String = IMAGES_DIR_NAME,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val appContext = context.applicationContext
    private val dir: File = imageDir ?: File(appContext.filesDir, dirName)
    private val helper = FitnessOpenHelper(appContext, dbName)
    private val writeMutex = Mutex()

    /** 数据版本号：每次写操作成功后 +1，所有查询流以它为触发器重新查询 */
    private val versions = MutableStateFlow(0L)

    init {
        ensureImageDir()
    }

    /** 所有动作（新建的在前）；任何写操作成功后自动重新发射 */
    val exercises: Flow<List<Exercise>> = versions
        .map { queryExercises() }
        .flowOn(ioDispatcher)

    /** 所有计划（新建的在前）；任何写操作成功后自动重新发射 */
    val plans: Flow<List<Plan>> = versions
        .map { queryPlans() }
        .flowOn(ioDispatcher)

    /** 每个计划里的动作条目总数（各天合计，用于计划卡片上的「Y 个动作」） */
    val planEntryCounts: Flow<Map<Long, Int>> = versions
        .map { queryEntryCounts() }
        .flowOn(ioDispatcher)

    /** 某计划某一天的动作条目，按 position 升序 */
    fun setsFor(planId: Long, dayIndex: Int): Flow<List<PlanExercise>> = versions
        .map { queryEntries(planId, dayIndex) }
        .flowOn(ioDispatcher)

    // ---------- 动作 ----------

    /**
     * 新增动作，返回新动作 id。
     * 名称去空格后不能为空，且不能与已有动作同名（不区分大小写）；备注空白按 null；
     * [imageFiles] 为已落盘的图片文件名列表（最多 [MAX_EXERCISE_IMAGES] 张、不重复，按展示顺序）；
     * 默认数值均可空，传了就必须合法（重量有限且 ≥ 0，组数/次数为正整数）。
     */
    suspend fun addExercise(
        name: String,
        note: String? = null,
        imageFiles: List<String> = emptyList(),
        defaultWeightKg: Double? = null,
        defaultSets: Int? = null,
        defaultReps: Int? = null,
    ): Long = write { db ->
        val cleanName = requireExerciseName(name)
        val cleanNote = normalizeNote(note)
        validateDefaults(defaultWeightKg, defaultSets, defaultReps)
        val cleanImages = requireImageFiles(imageFiles)
        val key = exerciseNameKey(cleanName)
        db.inTransaction {
            require(!exerciseNameTaken(db, key, ignoreId = null)) { DUPLICATE_EXERCISE_MESSAGE }
            val now = clock.millis()
            val values = ContentValues().apply {
                put(FitnessOpenHelper.COL_NAME, cleanName)
                put(FitnessOpenHelper.COL_NAME_KEY, key)
                if (cleanNote == null) putNull(FitnessOpenHelper.COL_NOTE) else put(FitnessOpenHelper.COL_NOTE, cleanNote)
                if (defaultWeightKg == null) {
                    putNull(FitnessOpenHelper.COL_DEFAULT_WEIGHT_KG)
                } else {
                    put(FitnessOpenHelper.COL_DEFAULT_WEIGHT_KG, defaultWeightKg)
                }
                if (defaultSets == null) {
                    putNull(FitnessOpenHelper.COL_DEFAULT_SETS)
                } else {
                    put(FitnessOpenHelper.COL_DEFAULT_SETS, defaultSets)
                }
                if (defaultReps == null) {
                    putNull(FitnessOpenHelper.COL_DEFAULT_REPS)
                } else {
                    put(FitnessOpenHelper.COL_DEFAULT_REPS, defaultReps)
                }
                put(FitnessOpenHelper.COL_CREATED_AT, now)
                put(FitnessOpenHelper.COL_UPDATED_AT, now)
            }
            val newId = db.insertOrThrow(FitnessOpenHelper.TABLE_EXERCISES, null, values)
            insertImages(db, newId, cleanImages)
            newId
        }
    }

    /**
     * 编辑动作的名称、备注与默认数值（图片不在这里改，走 [setExerciseImages]）。
     * 规则同新增：名称非空且不能与其他动作同名（不区分大小写，改回自己原名允许）。
     * 默认数值变化时，会同步更新该动作在所有计划各天里「跟随默认值」的已有条目（单独设置过的条目不动）。
     */
    suspend fun updateExercise(
        id: Long,
        name: String,
        note: String?,
        defaultWeightKg: Double?,
        defaultSets: Int?,
        defaultReps: Int?,
    ) {
        write { db ->
            val cleanName = requireExerciseName(name)
            val cleanNote = normalizeNote(note)
            validateDefaults(defaultWeightKg, defaultSets, defaultReps)
            exerciseOf(db, id) ?: throw IllegalArgumentException("动作不存在")
            val key = exerciseNameKey(cleanName)
            require(!exerciseNameTaken(db, key, ignoreId = id)) { DUPLICATE_EXERCISE_MESSAGE }
            db.inTransaction {
                val values = ContentValues().apply {
                    put(FitnessOpenHelper.COL_NAME, cleanName)
                    put(FitnessOpenHelper.COL_NAME_KEY, key)
                    if (cleanNote == null) putNull(FitnessOpenHelper.COL_NOTE) else put(FitnessOpenHelper.COL_NOTE, cleanNote)
                    if (defaultWeightKg == null) {
                        putNull(FitnessOpenHelper.COL_DEFAULT_WEIGHT_KG)
                    } else {
                        put(FitnessOpenHelper.COL_DEFAULT_WEIGHT_KG, defaultWeightKg)
                    }
                    if (defaultSets == null) {
                        putNull(FitnessOpenHelper.COL_DEFAULT_SETS)
                    } else {
                        put(FitnessOpenHelper.COL_DEFAULT_SETS, defaultSets)
                    }
                    if (defaultReps == null) {
                        putNull(FitnessOpenHelper.COL_DEFAULT_REPS)
                    } else {
                        put(FitnessOpenHelper.COL_DEFAULT_REPS, defaultReps)
                    }
                    put(FitnessOpenHelper.COL_UPDATED_AT, clock.millis())
                }
                db.update(
                    FitnessOpenHelper.TABLE_EXERCISES,
                    values,
                    "${FitnessOpenHelper.COL_ID} = ?",
                    arrayOf(id.toString()),
                )
                // 默认值变了：把跟随默认值的已有条目一起同步成新默认值（单独设置过的天不动）
                db.update(
                    FitnessOpenHelper.TABLE_PLAN_EXERCISES,
                    entryValuesOf(defaultWeightKg, defaultSets, defaultReps),
                    "${FitnessOpenHelper.COL_EXERCISE_ID} = ? AND ${FitnessOpenHelper.COL_FOLLOW_DEFAULT} = 1",
                    arrayOf(id.toString()),
                )
                Unit
            }
        }
    }

    /**
     * 替换动作的全部图片（[fileNames] 为已落盘的图片文件名列表，按展示顺序，最多 [MAX_EXERCISE_IMAGES] 张、不重复）：
     * 数据库里按新列表重写该动作的图片记录，并删掉磁盘上不再被引用的旧图片文件；
     * 列表和当前完全相同则什么都不做；动作不存在抛异常。
     */
    suspend fun setExerciseImages(id: Long, fileNames: List<String>) {
        val clean = requireImageFiles(fileNames)
        val removedFiles = write { db ->
            db.inTransaction {
                val exercise = exerciseOf(db, id) ?: throw IllegalArgumentException("动作不存在")
                val oldFiles = exercise.imageFiles
                if (oldFiles == clean) return@inTransaction emptyList<String>()
                db.delete(
                    FitnessOpenHelper.TABLE_EXERCISE_IMAGES,
                    "${FitnessOpenHelper.COL_EXERCISE_ID} = ?",
                    arrayOf(id.toString()),
                )
                insertImages(db, id, clean)
                val values = ContentValues().apply {
                    put(FitnessOpenHelper.COL_UPDATED_AT, clock.millis())
                }
                db.update(
                    FitnessOpenHelper.TABLE_EXERCISES,
                    values,
                    "${FitnessOpenHelper.COL_ID} = ?",
                    arrayOf(id.toString()),
                )
                oldFiles.filter { it !in clean }
            }
        }
        removedFiles.forEach { deleteImageFile(it) }
    }

    /**
     * 删除动作：数据库通过外键级联删掉它在所有计划各天里的条目和图片记录，同时删除它的全部图片文件。
     * 动作不存在时静默忽略。
     */
    suspend fun deleteExercise(id: Long) {
        write { db ->
            val exercise = exerciseOf(db, id) ?: return@write
            db.delete(
                FitnessOpenHelper.TABLE_EXERCISES,
                "${FitnessOpenHelper.COL_ID} = ?",
                arrayOf(id.toString()),
            )
            exercise.imageFiles.forEach { deleteImageFile(it) }
        }
    }

    // ---------- 计划 ----------

    /** 新建计划，循环天数默认 3 天（必须在 1..14）；返回新计划 id */
    suspend fun addPlan(name: String, cycleDays: Int = DEFAULT_CYCLE_DAYS): Long = write { db ->
        val cleanName = requirePlanName(name)
        requireCycleDays(cycleDays)
        val now = clock.millis()
        val values = ContentValues().apply {
            put(FitnessOpenHelper.COL_NAME, cleanName)
            put(FitnessOpenHelper.COL_CYCLE_DAYS, cycleDays)
            put(FitnessOpenHelper.COL_CREATED_AT, now)
            put(FitnessOpenHelper.COL_UPDATED_AT, now)
        }
        db.insertOrThrow(FitnessOpenHelper.TABLE_PLANS, null, values)
    }

    /**
     * 编辑计划的名称与循环天数。
     * 减少循环天数时，被裁掉的第 newCycleDays+1..old 天里的动作条目会一并删除，返回删除的条目数；
     * 保留的天里的条目不受影响。天数变大时不会删除任何东西（新多出来的天从空开始）。
     */
    suspend fun updatePlan(id: Long, name: String, cycleDays: Int): Int = write { db ->
        val cleanName = requirePlanName(name)
        requireCycleDays(cycleDays)
        planOf(db, id) ?: throw IllegalArgumentException("计划不存在")
        db.inTransaction {
            val removed = db.delete(
                FitnessOpenHelper.TABLE_PLAN_EXERCISES,
                "${FitnessOpenHelper.COL_PLAN_ID} = ? AND ${FitnessOpenHelper.COL_DAY_INDEX} > ?",
                arrayOf(id.toString(), cycleDays.toString()),
            )
            val values = ContentValues().apply {
                put(FitnessOpenHelper.COL_NAME, cleanName)
                put(FitnessOpenHelper.COL_CYCLE_DAYS, cycleDays)
                put(FitnessOpenHelper.COL_UPDATED_AT, clock.millis())
            }
            db.update(
                FitnessOpenHelper.TABLE_PLANS,
                values,
                "${FitnessOpenHelper.COL_ID} = ?",
                arrayOf(id.toString()),
            )
            removed
        }
    }

    /** 删除计划：数据库级联删掉它的全部天条目，动作库不受影响；计划不存在时静默忽略 */
    suspend fun deletePlan(id: Long) {
        write { db ->
            db.delete(
                FitnessOpenHelper.TABLE_PLANS,
                "${FitnessOpenHelper.COL_ID} = ?",
                arrayOf(id.toString()),
            )
            Unit
        }
    }

    /** 若把 [planId] 的循环天数改成 [cycleDays]，会被裁掉的天里一共有多少个动作条目（供界面提示确认） */
    suspend fun countEntriesBeyond(planId: Long, cycleDays: Int): Int = withContext(ioDispatcher) {
        val db = helper.readableDatabase
        db.rawQuery(
            "SELECT COUNT(*) FROM ${FitnessOpenHelper.TABLE_PLAN_EXERCISES} " +
                "WHERE ${FitnessOpenHelper.COL_PLAN_ID} = ? AND ${FitnessOpenHelper.COL_DAY_INDEX} > ?",
            arrayOf(planId.toString(), cycleDays.toString()),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    // ---------- 计划某天的动作条目 ----------

    /**
     * 把动作加到计划某天：条目数值自动复制动作当前的默认值（空字段保持为空），追加到该天末尾，
     * 并标记为「跟随默认值」。计划不存在、天数超出循环范围、动作不存在、该动作已在同一天，都会抛 [IllegalArgumentException]。
     */
    suspend fun addExerciseToDay(planId: Long, dayIndex: Int, exerciseId: Long): Long = write { db ->
        db.inTransaction {
            val plan = planOf(db, planId) ?: throw IllegalArgumentException("计划不存在")
            require(dayIndex in MIN_CYCLE_DAYS..plan.cycleDays) { "第 $dayIndex 天不在这个计划的循环里" }
            val exercise = exerciseOf(db, exerciseId) ?: throw IllegalArgumentException("动作不存在")
            require(!entryExists(db, planId, dayIndex, exerciseId)) { "这个动作已经在第 $dayIndex 天了" }
            val position = nextPosition(db, planId, dayIndex)
            val values = ContentValues().apply {
                put(FitnessOpenHelper.COL_PLAN_ID, planId)
                put(FitnessOpenHelper.COL_DAY_INDEX, dayIndex)
                put(FitnessOpenHelper.COL_EXERCISE_ID, exerciseId)
                if (exercise.defaultWeightKg == null) {
                    putNull(FitnessOpenHelper.COL_WEIGHT_KG)
                } else {
                    put(FitnessOpenHelper.COL_WEIGHT_KG, exercise.defaultWeightKg)
                }
                if (exercise.defaultSets == null) {
                    putNull(FitnessOpenHelper.COL_SETS)
                } else {
                    put(FitnessOpenHelper.COL_SETS, exercise.defaultSets)
                }
                if (exercise.defaultReps == null) {
                    putNull(FitnessOpenHelper.COL_REPS)
                } else {
                    put(FitnessOpenHelper.COL_REPS, exercise.defaultReps)
                }
                put(FitnessOpenHelper.COL_POSITION, position)
                put(FitnessOpenHelper.COL_CREATED_AT, clock.millis())
                put(FitnessOpenHelper.COL_FOLLOW_DEFAULT, 1)
            }
            db.insertOrThrow(FitnessOpenHelper.TABLE_PLAN_EXERCISES, null, values)
        }
    }

    /**
     * 编辑某天条目的重量 / 组数 / 次数（三个都可空）。
     * [applyToDefault] 为 true 时：把这组数值写回对应动作的默认值，并同步更新该动作在所有计划各天里
     * 「跟随默认值」的已有条目（当前条目也会重新标记为跟随）；单独设置过的条目保持原样。
     * 为 false 时：只改这一条并标记为「单独设置」，动作默认值、其他天和其他计划都不变。
     */
    suspend fun updatePlanExercise(
        id: Long,
        weightKg: Double?,
        sets: Int?,
        reps: Int?,
        applyToDefault: Boolean,
    ) {
        write { db ->
            validateDefaults(weightKg, sets, reps)
            val entry = entryOf(db, id) ?: throw IllegalArgumentException("条目不存在")
            db.inTransaction {
                val syncedValues = entryValuesOf(weightKg, sets, reps)
                if (applyToDefault) {
                    val entryValues = ContentValues(syncedValues).apply {
                        put(FitnessOpenHelper.COL_FOLLOW_DEFAULT, 1)
                    }
                    db.update(
                        FitnessOpenHelper.TABLE_PLAN_EXERCISES,
                        entryValues,
                        "${FitnessOpenHelper.COL_ID} = ?",
                        arrayOf(id.toString()),
                    )
                    val exerciseValues = ContentValues().apply {
                        if (weightKg == null) {
                            putNull(FitnessOpenHelper.COL_DEFAULT_WEIGHT_KG)
                        } else {
                            put(FitnessOpenHelper.COL_DEFAULT_WEIGHT_KG, weightKg)
                        }
                        if (sets == null) {
                            putNull(FitnessOpenHelper.COL_DEFAULT_SETS)
                        } else {
                            put(FitnessOpenHelper.COL_DEFAULT_SETS, sets)
                        }
                        if (reps == null) {
                            putNull(FitnessOpenHelper.COL_DEFAULT_REPS)
                        } else {
                            put(FitnessOpenHelper.COL_DEFAULT_REPS, reps)
                        }
                        put(FitnessOpenHelper.COL_UPDATED_AT, clock.millis())
                    }
                    db.update(
                        FitnessOpenHelper.TABLE_EXERCISES,
                        exerciseValues,
                        "${FitnessOpenHelper.COL_ID} = ?",
                        arrayOf(entry.exerciseId.toString()),
                    )
                    // 同步该动作所有跟随默认值的已有条目（含当前条目，跨天、跨计划），单独设置过的条目不动
                    db.update(
                        FitnessOpenHelper.TABLE_PLAN_EXERCISES,
                        syncedValues,
                        "${FitnessOpenHelper.COL_EXERCISE_ID} = ? AND ${FitnessOpenHelper.COL_FOLLOW_DEFAULT} = 1",
                        arrayOf(entry.exerciseId.toString()),
                    )
                } else {
                    val entryValues = ContentValues(syncedValues).apply {
                        put(FitnessOpenHelper.COL_FOLLOW_DEFAULT, 0)
                    }
                    db.update(
                        FitnessOpenHelper.TABLE_PLAN_EXERCISES,
                        entryValues,
                        "${FitnessOpenHelper.COL_ID} = ?",
                        arrayOf(id.toString()),
                    )
                }
                Unit
            }
        }
    }

    /** 移除某天的动作条目：只删这一条，不删动作，也不影响别的天 */
    suspend fun removePlanExercise(id: Long) {
        write { db ->
            db.delete(
                FitnessOpenHelper.TABLE_PLAN_EXERCISES,
                "${FitnessOpenHelper.COL_ID} = ?",
                arrayOf(id.toString()),
            )
            Unit
        }
    }

    // ---------- 图片文件 ----------

    /** 把系统选择器返回的图片复制压缩进私有图片目录，返回落盘后的唯一文件名；失败返回 null */
    suspend fun importImage(uri: Uri): String? =
        FitnessImageStore.saveFromUri(appContext.contentResolver, dir, uri)

    /** 丢弃一张还没入库的新图片文件（选择图片后又放弃保存时清理用） */
    suspend fun discardImage(fileName: String) {
        withContext(ioDispatcher) { deleteImageFile(fileName) }
    }

    /** 同步删除一张未入库的新图片文件（页面退出时清理用；文件很小，不值得再排队调度） */
    fun discardImageNow(fileName: String) {
        deleteImageFile(fileName)
    }

    /** 图片文件名对应的本地文件（带路径穿越防护）；文件名非法返回 null，不保证文件存在 */
    fun imageFile(fileName: String?): File? = imageFileFor(fileName)

    /** 导出健身模块全部数据（备份用）：动作、计划、各天安排、图片文件字节 */
    suspend fun exportSnapshot(): FitnessSnapshot = withContext(ioDispatcher) {
        val db = helper.readableDatabase
        val exercises = queryExercises()
        val plans = queryPlans()
        val entries = queryAllEntries(db)
        val images = LinkedHashMap<String, ByteArray>()
        exercises.forEach { exercise ->
            exercise.imageFiles.forEach { name ->
                val file = imageFileFor(name) ?: return@forEach
                if (file.isFile) runCatching { images[name] = file.readBytes() }
            }
        }
        FitnessSnapshot(exercises = exercises, plans = plans, planExercises = entries, images = images)
    }

    /**
     * 用备份快照整库覆盖本机健身数据（先清空表与图片目录，再按快照写回，保留原 id 与关联关系）。
     * 在同一个事务里完成；快照不合法（重名动作、越界循环天数、非法图片名等）会抛异常并回滚。
     */
    suspend fun restoreSnapshot(snapshot: FitnessSnapshot) = write { db ->
        snapshot.exercises.forEach { exercise ->
            requireExerciseName(exercise.name)
            requireImageFiles(exercise.imageFiles)
        }
        require(snapshot.exercises.map { exerciseNameKey(it.name) }.distinct().size == snapshot.exercises.size) {
            DUPLICATE_EXERCISE_MESSAGE
        }
        snapshot.plans.forEach { plan ->
            requirePlanName(plan.name)
            requireCycleDays(plan.cycleDays)
        }
        val planById = snapshot.plans.associateBy { it.id }
        val exerciseIds = snapshot.exercises.map { it.id }.toSet()
        snapshot.planExercises.forEach { entry ->
            val plan = planById[entry.planId] ?: throw IllegalArgumentException("计划不存在")
            require(entry.exerciseId in exerciseIds) { "动作不存在" }
            require(entry.dayIndex in 1..plan.cycleDays) { "天数超出计划循环范围" }
        }
        snapshot.images.keys.forEach { requireImageFileName(it) }

        db.beginTransaction()
        try {
            db.delete(FitnessOpenHelper.TABLE_PLAN_EXERCISES, null, null)
            db.delete(FitnessOpenHelper.TABLE_PLANS, null, null)
            db.delete(FitnessOpenHelper.TABLE_EXERCISE_IMAGES, null, null)
            db.delete(FitnessOpenHelper.TABLE_EXERCISES, null, null)

            ensureImageDir()
            dir.listFiles()?.forEach { if (it.isFile) it.delete() }
            snapshot.images.forEach { (name, bytes) ->
                val file = imageFileFor(name) ?: throw IllegalArgumentException("非法图片文件名")
                file.writeBytes(bytes)
            }

            snapshot.exercises.forEach { exercise ->
                val values = ContentValues().apply {
                    put(FitnessOpenHelper.COL_ID, exercise.id)
                    put(FitnessOpenHelper.COL_NAME, exercise.name.trim())
                    put(FitnessOpenHelper.COL_NAME_KEY, exerciseNameKey(exercise.name))
                    if (exercise.note == null) putNull(FitnessOpenHelper.COL_NOTE) else put(FitnessOpenHelper.COL_NOTE, exercise.note)
                    putNull(FitnessOpenHelper.COL_IMAGE_FILE)
                    if (exercise.defaultWeightKg == null) putNull(FitnessOpenHelper.COL_DEFAULT_WEIGHT_KG) else put(FitnessOpenHelper.COL_DEFAULT_WEIGHT_KG, exercise.defaultWeightKg)
                    if (exercise.defaultSets == null) putNull(FitnessOpenHelper.COL_DEFAULT_SETS) else put(FitnessOpenHelper.COL_DEFAULT_SETS, exercise.defaultSets)
                    if (exercise.defaultReps == null) putNull(FitnessOpenHelper.COL_DEFAULT_REPS) else put(FitnessOpenHelper.COL_DEFAULT_REPS, exercise.defaultReps)
                    put(FitnessOpenHelper.COL_CREATED_AT, exercise.createdAt)
                    put(FitnessOpenHelper.COL_UPDATED_AT, exercise.updatedAt)
                }
                db.insertOrThrow(FitnessOpenHelper.TABLE_EXERCISES, null, values)
                insertImages(db, exercise.id, exercise.imageFiles)
            }
            snapshot.plans.forEach { plan ->
                val values = ContentValues().apply {
                    put(FitnessOpenHelper.COL_ID, plan.id)
                    put(FitnessOpenHelper.COL_NAME, plan.name.trim())
                    put(FitnessOpenHelper.COL_CYCLE_DAYS, plan.cycleDays)
                    put(FitnessOpenHelper.COL_CREATED_AT, plan.createdAt)
                    put(FitnessOpenHelper.COL_UPDATED_AT, plan.updatedAt)
                }
                db.insertOrThrow(FitnessOpenHelper.TABLE_PLANS, null, values)
            }
            snapshot.planExercises.forEach { entry ->
                val values = ContentValues().apply {
                    put(FitnessOpenHelper.COL_ID, entry.id)
                    put(FitnessOpenHelper.COL_PLAN_ID, entry.planId)
                    put(FitnessOpenHelper.COL_DAY_INDEX, entry.dayIndex)
                    put(FitnessOpenHelper.COL_EXERCISE_ID, entry.exerciseId)
                    if (entry.weightKg == null) putNull(FitnessOpenHelper.COL_WEIGHT_KG) else put(FitnessOpenHelper.COL_WEIGHT_KG, entry.weightKg)
                    if (entry.sets == null) putNull(FitnessOpenHelper.COL_SETS) else put(FitnessOpenHelper.COL_SETS, entry.sets)
                    if (entry.reps == null) putNull(FitnessOpenHelper.COL_REPS) else put(FitnessOpenHelper.COL_REPS, entry.reps)
                    put(FitnessOpenHelper.COL_POSITION, entry.position)
                    put(FitnessOpenHelper.COL_CREATED_AT, entry.createdAt)
                    put(FitnessOpenHelper.COL_FOLLOW_DEFAULT, if (entry.followDefault) 1 else 0)
                }
                db.insertOrThrow(FitnessOpenHelper.TABLE_PLAN_EXERCISES, null, values)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** 关闭数据库连接（测试里模拟重开数据库时用；App 运行期间不需要调用） */
    fun close() {
        helper.close()
    }

    // ---------- 内部实现 ----------

    private suspend fun <T> write(block: (SQLiteDatabase) -> T): T = writeMutex.withLock {
        withContext(ioDispatcher) {
            val result = block(helper.writableDatabase)
            versions.value = versions.value + 1
            result
        }
    }

    private fun queryExercises(): List<Exercise> {
        val db = helper.readableDatabase
        val imagesById = queryAllImages(db)
        val cursor = db.rawQuery(
            "SELECT ${EXERCISE_COLUMNS} FROM ${FitnessOpenHelper.TABLE_EXERCISES} " +
                "ORDER BY ${FitnessOpenHelper.COL_CREATED_AT} DESC, ${FitnessOpenHelper.COL_ID} DESC",
            null,
        )
        cursor.use { c ->
            val result = ArrayList<Exercise>(c.count)
            while (c.moveToNext()) {
                val id = c.getLong(c.getColumnIndexOrThrow(FitnessOpenHelper.COL_ID))
                result += c.toExercise(imagesById[id].orEmpty())
            }
            return result
        }
    }

    /** 所有动作的图片：exerciseId → 按 position 升序排列的图片文件名列表 */
    private fun queryAllImages(db: SQLiteDatabase): Map<Long, List<String>> {
        val cursor = db.rawQuery(
            "SELECT ${FitnessOpenHelper.COL_EXERCISE_ID}, ${FitnessOpenHelper.COL_FILE_NAME} " +
                "FROM ${FitnessOpenHelper.TABLE_EXERCISE_IMAGES} " +
                "ORDER BY ${FitnessOpenHelper.COL_EXERCISE_ID} ASC, ${FitnessOpenHelper.COL_POSITION} ASC, ${FitnessOpenHelper.COL_ID} ASC",
            null,
        )
        cursor.use { c ->
            val result = HashMap<Long, MutableList<String>>()
            while (c.moveToNext()) {
                val exerciseId = c.getLong(0)
                val fileName = c.getString(1)
                result.getOrPut(exerciseId) { ArrayList() } += fileName
            }
            return result
        }
    }

    /** 某个动作的图片文件名列表（按 position 升序） */
    private fun queryImagesFor(db: SQLiteDatabase, exerciseId: Long): List<String> {
        val cursor = db.rawQuery(
            "SELECT ${FitnessOpenHelper.COL_FILE_NAME} FROM ${FitnessOpenHelper.TABLE_EXERCISE_IMAGES} " +
                "WHERE ${FitnessOpenHelper.COL_EXERCISE_ID} = ? " +
                "ORDER BY ${FitnessOpenHelper.COL_POSITION} ASC, ${FitnessOpenHelper.COL_ID} ASC",
            arrayOf(exerciseId.toString()),
        )
        cursor.use { c ->
            val result = ArrayList<String>(c.count)
            while (c.moveToNext()) result += c.getString(0)
            return result
        }
    }

    /** 在调用方事务内把 [fileNames] 按顺序写成该动作的图片记录（position 从 1 开始） */
    private fun insertImages(db: SQLiteDatabase, exerciseId: Long, fileNames: List<String>) {
        fileNames.forEachIndexed { index, fileName ->
            val values = ContentValues().apply {
                put(FitnessOpenHelper.COL_EXERCISE_ID, exerciseId)
                put(FitnessOpenHelper.COL_FILE_NAME, fileName)
                put(FitnessOpenHelper.COL_POSITION, index + 1)
            }
            db.insertOrThrow(FitnessOpenHelper.TABLE_EXERCISE_IMAGES, null, values)
        }
    }

    private fun queryPlans(): List<Plan> {
        val db = helper.readableDatabase
        val cursor = db.rawQuery(
            "SELECT $PLAN_COLUMNS FROM ${FitnessOpenHelper.TABLE_PLANS} " +
                "ORDER BY ${FitnessOpenHelper.COL_CREATED_AT} DESC, ${FitnessOpenHelper.COL_ID} DESC",
            null,
        )
        cursor.use { c ->
            val result = ArrayList<Plan>(c.count)
            while (c.moveToNext()) result += c.toPlan()
            return result
        }
    }

    private fun queryEntryCounts(): Map<Long, Int> {
        val db = helper.readableDatabase
        val cursor = db.rawQuery(
            "SELECT ${FitnessOpenHelper.COL_PLAN_ID}, COUNT(*) FROM ${FitnessOpenHelper.TABLE_PLAN_EXERCISES} " +
                "GROUP BY ${FitnessOpenHelper.COL_PLAN_ID}",
            null,
        )
        cursor.use { c ->
            val result = HashMap<Long, Int>(c.count)
            while (c.moveToNext()) result[c.getLong(0)] = c.getInt(1)
            return result
        }
    }

    private fun queryEntries(planId: Long, dayIndex: Int): List<PlanExercise> {
        val db = helper.readableDatabase
        val cursor = db.rawQuery(
            "SELECT $ENTRY_COLUMNS FROM ${FitnessOpenHelper.TABLE_PLAN_EXERCISES} " +
                "WHERE ${FitnessOpenHelper.COL_PLAN_ID} = ? AND ${FitnessOpenHelper.COL_DAY_INDEX} = ? " +
                "ORDER BY ${FitnessOpenHelper.COL_POSITION} ASC, ${FitnessOpenHelper.COL_ID} ASC",
            arrayOf(planId.toString(), dayIndex.toString()),
        )
        cursor.use { c ->
            val result = ArrayList<PlanExercise>(c.count)
            while (c.moveToNext()) result += c.toPlanExercise()
            return result
        }
    }

    /** 所有计划的全部天条目（备份导出用），按 id 升序 */
    private fun queryAllEntries(db: SQLiteDatabase): List<PlanExercise> {
        val cursor = db.rawQuery(
            "SELECT $ENTRY_COLUMNS FROM ${FitnessOpenHelper.TABLE_PLAN_EXERCISES} " +
                "ORDER BY ${FitnessOpenHelper.COL_ID} ASC",
            null,
        )
        cursor.use { c ->
            val result = ArrayList<PlanExercise>(c.count)
            while (c.moveToNext()) result += c.toPlanExercise()
            return result
        }
    }

    private fun exerciseOf(db: SQLiteDatabase, id: Long): Exercise? {
        val cursor = db.rawQuery(
            "SELECT $EXERCISE_COLUMNS FROM ${FitnessOpenHelper.TABLE_EXERCISES} " +
                "WHERE ${FitnessOpenHelper.COL_ID} = ? LIMIT 1",
            arrayOf(id.toString()),
        )
        cursor.use { c ->
            return if (c.moveToFirst()) c.toExercise(queryImagesFor(db, id)) else null
        }
    }

    private fun planOf(db: SQLiteDatabase, id: Long): Plan? {
        val cursor = db.rawQuery(
            "SELECT $PLAN_COLUMNS FROM ${FitnessOpenHelper.TABLE_PLANS} " +
                "WHERE ${FitnessOpenHelper.COL_ID} = ? LIMIT 1",
            arrayOf(id.toString()),
        )
        cursor.use { c -> return if (c.moveToFirst()) c.toPlan() else null }
    }

    private fun entryOf(db: SQLiteDatabase, id: Long): PlanExercise? {
        val cursor = db.rawQuery(
            "SELECT $ENTRY_COLUMNS FROM ${FitnessOpenHelper.TABLE_PLAN_EXERCISES} " +
                "WHERE ${FitnessOpenHelper.COL_ID} = ? LIMIT 1",
            arrayOf(id.toString()),
        )
        cursor.use { c -> return if (c.moveToFirst()) c.toPlanExercise() else null }
    }

    private fun exerciseNameTaken(db: SQLiteDatabase, nameKey: String, ignoreId: Long?): Boolean {
        val cursor = db.rawQuery(
            "SELECT 1 FROM ${FitnessOpenHelper.TABLE_EXERCISES} " +
                "WHERE ${FitnessOpenHelper.COL_NAME_KEY} = ? AND ${FitnessOpenHelper.COL_ID} != ? LIMIT 1",
            arrayOf(nameKey, (ignoreId ?: -1L).toString()),
        )
        cursor.use { return it.moveToFirst() }
    }

    private fun entryExists(db: SQLiteDatabase, planId: Long, dayIndex: Int, exerciseId: Long): Boolean {
        val cursor = db.rawQuery(
            "SELECT 1 FROM ${FitnessOpenHelper.TABLE_PLAN_EXERCISES} " +
                "WHERE ${FitnessOpenHelper.COL_PLAN_ID} = ? AND ${FitnessOpenHelper.COL_DAY_INDEX} = ? " +
                "AND ${FitnessOpenHelper.COL_EXERCISE_ID} = ? LIMIT 1",
            arrayOf(planId.toString(), dayIndex.toString(), exerciseId.toString()),
        )
        cursor.use { return it.moveToFirst() }
    }

    private fun nextPosition(db: SQLiteDatabase, planId: Long, dayIndex: Int): Int {
        val cursor = db.rawQuery(
            "SELECT COALESCE(MAX(${FitnessOpenHelper.COL_POSITION}), 0) + 1 " +
                "FROM ${FitnessOpenHelper.TABLE_PLAN_EXERCISES} " +
                "WHERE ${FitnessOpenHelper.COL_PLAN_ID} = ? AND ${FitnessOpenHelper.COL_DAY_INDEX} = ?",
            arrayOf(planId.toString(), dayIndex.toString()),
        )
        cursor.use { c -> return if (c.moveToFirst()) c.getInt(0) else 1 }
    }

    private fun Cursor.toExercise(imageFiles: List<String>): Exercise = Exercise(
        id = getLong(getColumnIndexOrThrow(FitnessOpenHelper.COL_ID)),
        name = getString(getColumnIndexOrThrow(FitnessOpenHelper.COL_NAME)),
        note = getColumnIndexOrThrow(FitnessOpenHelper.COL_NOTE).let { idx -> if (isNull(idx)) null else getString(idx) },
        imageFiles = imageFiles,
        defaultWeightKg = getColumnIndexOrThrow(FitnessOpenHelper.COL_DEFAULT_WEIGHT_KG).let { idx ->
            if (isNull(idx)) null else getDouble(idx)
        },
        defaultSets = getColumnIndexOrThrow(FitnessOpenHelper.COL_DEFAULT_SETS).let { idx ->
            if (isNull(idx)) null else getInt(idx)
        },
        defaultReps = getColumnIndexOrThrow(FitnessOpenHelper.COL_DEFAULT_REPS).let { idx ->
            if (isNull(idx)) null else getInt(idx)
        },
        createdAt = getLong(getColumnIndexOrThrow(FitnessOpenHelper.COL_CREATED_AT)),
        updatedAt = getLong(getColumnIndexOrThrow(FitnessOpenHelper.COL_UPDATED_AT)),
    )

    private fun Cursor.toPlan(): Plan = Plan(
        id = getLong(getColumnIndexOrThrow(FitnessOpenHelper.COL_ID)),
        name = getString(getColumnIndexOrThrow(FitnessOpenHelper.COL_NAME)),
        cycleDays = getInt(getColumnIndexOrThrow(FitnessOpenHelper.COL_CYCLE_DAYS)),
        createdAt = getLong(getColumnIndexOrThrow(FitnessOpenHelper.COL_CREATED_AT)),
        updatedAt = getLong(getColumnIndexOrThrow(FitnessOpenHelper.COL_UPDATED_AT)),
    )

    private fun Cursor.toPlanExercise(): PlanExercise = PlanExercise(
        id = getLong(getColumnIndexOrThrow(FitnessOpenHelper.COL_ID)),
        planId = getLong(getColumnIndexOrThrow(FitnessOpenHelper.COL_PLAN_ID)),
        dayIndex = getInt(getColumnIndexOrThrow(FitnessOpenHelper.COL_DAY_INDEX)),
        exerciseId = getLong(getColumnIndexOrThrow(FitnessOpenHelper.COL_EXERCISE_ID)),
        weightKg = getColumnIndexOrThrow(FitnessOpenHelper.COL_WEIGHT_KG).let { idx ->
            if (isNull(idx)) null else getDouble(idx)
        },
        sets = getColumnIndexOrThrow(FitnessOpenHelper.COL_SETS).let { idx ->
            if (isNull(idx)) null else getInt(idx)
        },
        reps = getColumnIndexOrThrow(FitnessOpenHelper.COL_REPS).let { idx ->
            if (isNull(idx)) null else getInt(idx)
        },
        position = getInt(getColumnIndexOrThrow(FitnessOpenHelper.COL_POSITION)),
        createdAt = getLong(getColumnIndexOrThrow(FitnessOpenHelper.COL_CREATED_AT)),
        followDefault = getInt(getColumnIndexOrThrow(FitnessOpenHelper.COL_FOLLOW_DEFAULT)) != 0,
    )

    /** 条目三数值列（重量 / 组数 / 次数）的 ContentValues，空值写 NULL；默认值同步与条目更新共用 */
    private fun entryValuesOf(weightKg: Double?, sets: Int?, reps: Int?): ContentValues =
        ContentValues().apply {
            if (weightKg == null) putNull(FitnessOpenHelper.COL_WEIGHT_KG) else put(FitnessOpenHelper.COL_WEIGHT_KG, weightKg)
            if (sets == null) putNull(FitnessOpenHelper.COL_SETS) else put(FitnessOpenHelper.COL_SETS, sets)
            if (reps == null) putNull(FitnessOpenHelper.COL_REPS) else put(FitnessOpenHelper.COL_REPS, reps)
        }

    private fun requireExerciseName(name: String): String {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "动作名称不能为空" }
        return clean
    }

    private fun requirePlanName(name: String): String {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "计划名称不能为空" }
        return clean
    }

    private fun requireCycleDays(cycleDays: Int) {
        require(cycleDays in MIN_CYCLE_DAYS..MAX_CYCLE_DAYS) { "循环天数需要在 1 到 14 之间" }
    }

    private fun normalizeNote(note: String?): String? = note?.trim()?.takeIf { it.isNotEmpty() }

    private fun validateDefaults(weightKg: Double?, sets: Int?, reps: Int?) {
        require(weightKg == null || (weightKg.isFinite() && weightKg >= 0.0)) { "重量不能为负数" }
        require(sets == null || sets > 0) { "组数必须大于 0" }
        require(reps == null || reps > 0) { "次数必须大于 0" }
    }

    /** 校验图片文件名列表：数量不超过上限、不重复、每个都是目录内纯文件名；返回原列表 */
    private fun requireImageFiles(fileNames: List<String>): List<String> {
        require(fileNames.size <= MAX_EXERCISE_IMAGES) { "最多添加 $MAX_EXERCISE_IMAGES 张图片" }
        require(fileNames.distinct().size == fileNames.size) { "图片不能重复" }
        fileNames.forEach { requireImageFileName(it) }
        return fileNames
    }

    /** 图片文件名只能是目录内的纯文件名：带路径分隔符、. / .. 或越界一律拒绝 */
    private fun requireImageFileName(fileName: String): String {
        require(imageFileFor(fileName) != null) { "非法图片文件名" }
        return fileName
    }

    private fun imageFileFor(fileName: String?): File? {
        if (fileName.isNullOrBlank() || fileName == "." || fileName == "..") return null
        if (fileName.any { it == '/' || it == '\\' }) return null
        val file = File(dir, fileName)
        val parent = file.parentFile ?: return null
        val dirPath = runCatching { dir.canonicalPath }.getOrNull() ?: dir.absolutePath
        val parentPath = runCatching { parent.canonicalPath }.getOrNull() ?: return null
        return if (parentPath == dirPath) file else null
    }

    private fun deleteImageFile(fileName: String?) {
        val file = imageFileFor(fileName) ?: return
        runCatching { if (file.isFile) file.delete() }
    }

    private fun ensureImageDir() {
        if (!dir.exists()) dir.mkdirs()
    }

    companion object {
        /** 库文件名（存在 App 私有目录 databases/fitness.db） */
        const val DB_NAME = "fitness.db"

        /** 图片目录名（App 私有目录 filesDir/fitness_images） */
        const val IMAGES_DIR_NAME = FitnessImageStore.DIR_NAME

        const val MIN_CYCLE_DAYS = 1
        const val MAX_CYCLE_DAYS = 14
        const val DEFAULT_CYCLE_DAYS = 3

        /** 每个动作最多能添加的图片张数 */
        const val MAX_EXERCISE_IMAGES = 3

        const val DUPLICATE_EXERCISE_MESSAGE = "已存在同名动作"

        private const val EXERCISE_COLUMNS =
            "${FitnessOpenHelper.COL_ID}, ${FitnessOpenHelper.COL_NAME}, ${FitnessOpenHelper.COL_NOTE}, " +
                "${FitnessOpenHelper.COL_DEFAULT_WEIGHT_KG}, ${FitnessOpenHelper.COL_DEFAULT_SETS}, " +
                "${FitnessOpenHelper.COL_DEFAULT_REPS}, ${FitnessOpenHelper.COL_CREATED_AT}, " +
                "${FitnessOpenHelper.COL_UPDATED_AT}"

        private const val PLAN_COLUMNS =
            "${FitnessOpenHelper.COL_ID}, ${FitnessOpenHelper.COL_NAME}, ${FitnessOpenHelper.COL_CYCLE_DAYS}, " +
                "${FitnessOpenHelper.COL_CREATED_AT}, ${FitnessOpenHelper.COL_UPDATED_AT}"

        private const val ENTRY_COLUMNS =
            "${FitnessOpenHelper.COL_ID}, ${FitnessOpenHelper.COL_PLAN_ID}, ${FitnessOpenHelper.COL_DAY_INDEX}, " +
                "${FitnessOpenHelper.COL_EXERCISE_ID}, ${FitnessOpenHelper.COL_WEIGHT_KG}, ${FitnessOpenHelper.COL_SETS}, " +
                "${FitnessOpenHelper.COL_REPS}, ${FitnessOpenHelper.COL_POSITION}, ${FitnessOpenHelper.COL_CREATED_AT}, " +
                "${FitnessOpenHelper.COL_FOLLOW_DEFAULT}"

        @Volatile
        private var sharedInstance: FitnessRepository? = null

        /** 进程内共享实例：页面反复进出时复用同一个数据库连接 */
        fun shared(context: Context): FitnessRepository {
            return sharedInstance ?: synchronized(this) {
                sharedInstance ?: FitnessRepository(context.applicationContext).also {
                    sharedInstance = it
                }
            }
        }
    }
}

/** 在一条 SQLite 事务里执行多步写操作：全部成功才提交，抛异常自动回滚 */
private inline fun <T> SQLiteDatabase.inTransaction(block: () -> T): T {
    beginTransaction()
    try {
        val result = block()
        setTransactionSuccessful()
        return result
    } finally {
        endTransaction()
    }
}