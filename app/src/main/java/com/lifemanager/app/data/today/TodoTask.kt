package com.lifemanager.app.data.today

import java.time.LocalDate

/**
 * 一条待办事项。
 * [date] 是所属的本地日期（yyyy-MM-dd），页面只展示今天；跨天后更早的记录会被物理删除。
 */
data class TodoTask(
    val id: Long,
    val title: String,
    val note: String?,
    val date: String,
    val done: Boolean,
    val createdAt: Long,
    val completedAt: Long?,
) {
    /** 所属本地日期（解析自 [date]） */
    val localDate: LocalDate get() = LocalDate.parse(date)
}