package com.lifemanager.app.data.log

/**
 * 下数输入的纯逻辑（不依赖 Compose，便于单测）。
 *
 * 规则：
 * - 必填，只能填大于等于 0 的整数，只接受半角数字 0-9；
 * - 空、负数、小数、字母、全角数字、带空格都不合法；「0」合法；
 * - 最多 5 位；前导零归一化（「007」= 7，「000」= 0）。
 */

/**
 * 输入框实时过滤（onValueChange 用）：
 * 只保留半角数字字符 0-9（其他字符直接过滤掉），最多保留前 5 位数字，并把前导零归一化
 * （「0012」→「12」、「000」→「0」）。
 */
fun sanitizeStrokesInput(raw: String): String {
    val digits = buildString {
        for (ch in raw) {
            if (ch in '0'..'9') {
                append(ch)
                if (length == LOG_MAX_STROKES_DIGITS) break
            }
        }
    }
    if (digits.isEmpty()) return ""
    val withoutLeadingZeros = digits.trimStart('0')
    return if (withoutLeadingZeros.isEmpty()) "0" else withoutLeadingZeros
}

/**
 * 严格解析下数输入：返回 null 表示不合法（空、含非 0-9 字符、超过 5 位、超出 Int 范围）。
 * 允许前导零（按数值归一化）：「0」→ 0、「007」→ 7、「99999」→ 99999。
 */
fun parseStrokes(raw: String): Int? {
    if (raw.isEmpty() || raw.length > LOG_MAX_STROKES_DIGITS) return null
    if (raw.any { it !in '0'..'9' }) return null
    return raw.toIntOrNull()
}

/** 下数输入是否合法（可以点确认） */
fun isStrokesInputValid(raw: String): Boolean = parseStrokes(raw) != null