package com.lifemanager.app.data.fitness

import java.util.Locale

/**
 * 健身模块的数据模型（与 SQLite 表 exercises / plans / plan_exercises 一一对应）。
 */

/**
 * 动作（动作库里的一个动作）。
 * - [name] 必填、去空格非空，全库不允许同名（不区分大小写）
 * - [note] 文字备注，可空
 * - [imageFiles] 图片文件名列表（位于 App 私有目录 filesDir/fitness_images 下，按展示顺序排列，最多 3 张），可空
 * - [defaultWeightKg] / [defaultSets] / [defaultReps]：默认重量 / 默认组数 / 默认次数，均可空
 *   默认值不在动作卡片上展示，只在把动作加到计划某天时自动带入条目。
 */
data class Exercise(
    val id: Long,
    val name: String,
    val note: String?,
    val imageFiles: List<String>,
    val defaultWeightKg: Double?,
    val defaultSets: Int?,
    val defaultReps: Int?,
    val createdAt: Long,
    val updatedAt: Long,
) {
    /** 封面图（第一张图片）；没有图片时为 null。列表卡片和列表行缩略图用 */
    val coverImageFile: String? get() = imageFiles.firstOrNull()
}

/**
 * 训练计划：按 [cycleDays] 天循环（1..14 天）。
 */
data class Plan(
    val id: Long,
    val name: String,
    val cycleDays: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * 计划某一天里的一条动作安排。
 * 同一计划同一天不允许重复添加同一个动作；不同天可以重复。
 * 数值（[weightKg] / [sets] / [reps]）均可空；添加时自动取动作当前的默认值。
 *
 * [followDefault] 表示这条安排是否「跟随动作默认值」：
 * - true（默认）：新增时就是 true；之后动作默认值变化（在某天编辑并开启「同时设为该动作的默认值」，
 *   或在动作编辑页修改默认值）时，这条安排的数值会自动同步成新默认值；
 * - false：在某天编辑时关闭了「同时设为该动作的默认值」→ 只改这一天并标记为「单独设置」，
 *   之后动作默认值怎么变都不会动它；再打开开关保存会重新跟随。
 */
data class PlanExercise(
    val id: Long,
    val planId: Long,
    val dayIndex: Int,
    val exerciseId: Long,
    val weightKg: Double?,
    val sets: Int?,
    val reps: Int?,
    val position: Int,
    val createdAt: Long,
    val followDefault: Boolean = true,
)

/** 动作名称去重用的归一化键：去首尾空格 + 全小写（同名判断不区分大小写） */
fun exerciseNameKey(name: String): String = name.trim().lowercase(Locale.ROOT)