package com.lifemanager.app.data.fitness

/** 健身模块的备份快照：动作、计划、各天安排、以及动作图片文件字节（文件名 → 内容） */
data class FitnessSnapshot(
    val exercises: List<Exercise>,
    val plans: List<Plan>,
    val planExercises: List<PlanExercise>,
    val images: Map<String, ByteArray>,
)