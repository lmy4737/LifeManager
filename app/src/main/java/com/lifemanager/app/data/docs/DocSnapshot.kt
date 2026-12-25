package com.lifemanager.app.data.docs

/** 备份用的一篇文档快照：文件名 + 正文 + 创建/更新时间 */
data class DocSnapshot(
    val fileName: String,
    val content: String,
    val createdAt: Long,
    val updatedAt: Long,
)