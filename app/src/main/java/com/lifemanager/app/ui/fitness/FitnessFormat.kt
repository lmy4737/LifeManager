package com.lifemanager.app.ui.fitness

import java.math.BigDecimal

/**
 * 健身模块的纯格式化 / 解析工具（不依赖 Compose，便于单元测试）。
 */

/** 表示「没有选中任何 id」的哨兵值 */
internal const val NO_ID = 0L

/** 数值摘要的顺序：重量 × 次数 × 组数（例：20 kg × 8 次 × 4 组；缺的字段显示 —；全空显示「未填写」） */
internal fun formatEntrySummary(weightKg: Double?, reps: Int?, sets: Int?): String {
    if (weightKg == null && reps == null && sets == null) return "未填写"
    val weightPart = weightKg?.let { "${formatWeightKg(it)} kg" } ?: "—"
    val repsPart = reps?.let { "$it 次" } ?: "—"
    val setsPart = sets?.let { "$it 组" } ?: "—"
    return "$weightPart × $repsPart × $setsPart"
}

/** 重量显示：去掉多余的 0（60.0 → 60，62.50 → 62.5） */
internal fun formatWeightKg(weightKg: Double): String =
    BigDecimal.valueOf(weightKg).stripTrailingZeros().toPlainString()

/** 解析重量输入：空白或非法（非数字、负数、非有限值）返回 null；合法返回 kg 数值 */
internal fun parseWeightKg(raw: String): Double? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    return text.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
}

/** 解析正整数输入（次数 / 组数）：空白或非法（非整数、≤ 0）返回 null */
internal fun parsePositiveInt(raw: String): Int? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    return text.toIntOrNull()?.takeIf { it > 0 }
}

/** 重量输入框是否合法：允许留空，非空时必须是合法重量 */
internal fun isWeightInputValid(raw: String): Boolean = raw.isBlank() || parseWeightKg(raw) != null

/** 次数 / 组数输入框是否合法：允许留空，非空时必须是正整数 */
internal fun isPositiveIntInputValid(raw: String): Boolean = raw.isBlank() || parsePositiveInt(raw) != null