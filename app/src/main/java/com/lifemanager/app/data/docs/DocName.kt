package com.lifemanager.app.data.docs

/** 文档统一使用的后缀 */
const val DOC_EXT = ".md"

/** 导入时拿不到文件名用的兜底名称 */
const val DOC_FALLBACK_NAME = "未命名.md"

/** 导入非 .md 文件时统一给用户的提示 */
const val DOC_ONLY_MD_ERROR = "只能导入 .md 文件"

/** 文件名主体（不含 .md）最大长度 */
const val DOC_MAX_BASE_LENGTH = 80

/** 文件名里不允许出现的字符（路径分隔符 + Windows/安卓文件系统保留字符） */
private val DOC_FORBIDDEN_CHARS = charArrayOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')

/** 去掉首尾空白、可选 .md 后缀和尾部多余的点，得到文件名主体 */
private fun docBaseName(raw: String): String {
    val trimmed = raw.trim()
    val withoutExt = if (trimmed.endsWith(DOC_EXT, ignoreCase = true)) {
        trimmed.dropLast(DOC_EXT.length)
    } else {
        trimmed
    }
    return withoutExt.trim().trimEnd('.')
}

/**
 * 把用户输入规范成最终文件名：去掉首尾空白与多余的点，并自动补上 .md 后缀。
 * 例："读书笔记" → "读书笔记.md"；"读书笔记.md" → "读书笔记.md"。
 */
fun normalizeDocName(raw: String): String = docBaseName(raw) + DOC_EXT

/**
 * 校验用户输入的文件名（重命名用）。
 * 返回 null 表示格式合法；否则返回可直接展示给用户的中文错误提示。
 * 重名检查需要现有文档列表，由调用方（页面或仓库）另行判断。
 */
fun validateDocName(raw: String): String? {
    if (raw.isBlank()) return "文件名不能为空"
    val base = docBaseName(raw)
    if (base.isEmpty()) return "文件名不能为空"
    if (base.startsWith(".")) return "文件名不能以点开头"
    if (base.any { it in DOC_FORBIDDEN_CHARS || it.isISOControl() }) {
        return "文件名不能包含 / \\ : * ? \" < > | 等符号"
    }
    if (base.length > DOC_MAX_BASE_LENGTH) return "文件名太长（最多 $DOC_MAX_BASE_LENGTH 个字符）"
    return null
}

/**
 * 判断一个文件名是不是 Markdown 文档：必须以 .md 结尾（不区分大小写），
 * 去掉 .md 后主体不能为空、不能以点开头。
 * 例："笔记.md" / "NOTE.MD" → true；"笔记.txt" / "笔记" / ".md" → false。
 */
fun isMdFileName(raw: String?): Boolean {
    val trimmed = raw?.trim().orEmpty()
    if (!trimmed.endsWith(DOC_EXT, ignoreCase = true)) return false
    val base = docBaseName(trimmed)
    return base.isNotEmpty() && !base.startsWith(".")
}

/**
 * 导入时整理系统给出的 .md 文件显示名（调用前应先用 [isMdFileName] 确认是 .md 文件）：
 * 取不到或为空 → 「未命名.md」；非法路径字符替换为下划线；没有 .md 后缀时自动补上。
 * 最终重名由仓库自动追加 -1 / -2 处理。
 */
fun sanitizeImportedDocName(raw: String?): String {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return DOC_FALLBACK_NAME
    val withoutExt = if (trimmed.endsWith(DOC_EXT, ignoreCase = true)) {
        trimmed.dropLast(DOC_EXT.length)
    } else {
        trimmed
    }
    val cleaned = buildString {
        for (ch in withoutExt) {
            append(if (ch in DOC_FORBIDDEN_CHARS || ch.isISOControl()) '_' else ch)
        }
    }.trim().trim('.')
    val base = cleaned.ifEmpty { "未命名" }.take(DOC_MAX_BASE_LENGTH)
    return base + DOC_EXT
}