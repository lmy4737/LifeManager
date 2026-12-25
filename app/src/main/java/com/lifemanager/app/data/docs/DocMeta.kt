package com.lifemanager.app.data.docs

/**
 * 一篇本地 Markdown 文档的元数据。
 * [fileName] 同时是文档的唯一标识：App 私有目录 docs/<fileName> 就是它的正文文件。
 */
data class DocMeta(
    val fileName: String,
    val createdAt: Long,
    val updatedAt: Long,
) {
    /** 对外使用的文档 id（就是文件名） */
    val id: String get() = fileName

    /** 列表里显示的标题：去掉 .md 后缀的文件名 */
    val title: String get() = fileName.removeSuffix(DOC_EXT)
}