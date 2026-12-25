package com.lifemanager.app.log

import com.lifemanager.app.data.log.LOG_MAX_STROKES
import com.lifemanager.app.data.log.isStrokesInputValid
import com.lifemanager.app.data.log.parseStrokes
import com.lifemanager.app.data.log.sanitizeStrokesInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 下数输入校验（纯逻辑，不需要 Robolectric）：
 * 「0」合法；前导零归一化；空、负数、小数、字母、全角数字、超过 5 位一律不合法；
 * 输入框实时过滤只保留半角数字 0-9、最多 5 位。
 */
class LogInputTest {

    @Test
    fun parseStrokes_acceptsNonNegativeIntegers() {
        assertEquals(0, parseStrokes("0"))
        assertEquals(7, parseStrokes("7"))
        assertEquals(12, parseStrokes("12"))
        assertEquals(7, parseStrokes("007")) // 前导零归一化
        assertEquals(0, parseStrokes("000"))
        assertEquals(1024, parseStrokes("01024"))
        assertEquals(LOG_MAX_STROKES, parseStrokes("99999"))
        assertTrue(isStrokesInputValid("0"))
        assertTrue(isStrokesInputValid("99999"))
    }

    @Test
    fun parseStrokes_rejectsInvalidInput() {
        assertNull(parseStrokes(""))
        assertNull(parseStrokes("-1"))
        assertNull(parseStrokes("-0"))
        assertNull(parseStrokes("1.5"))
        assertNull(parseStrokes("3.0"))
        assertNull(parseStrokes("abc"))
        assertNull(parseStrokes("12a"))
        assertNull(parseStrokes("a12"))
        assertNull(parseStrokes(" 12"))
        assertNull(parseStrokes("12 "))
        assertNull(parseStrokes("1,234"))
        assertNull(parseStrokes("+3"))
        assertNull(parseStrokes("１2")) // 全角数字不接受
        assertNull(parseStrokes("１２"))
        assertNull(parseStrokes("100000")) // 6 位，超过 5 位
        assertNull(parseStrokes("99999999999999999999")) // 超长 / 超 Int 范围

        assertFalse(isStrokesInputValid(""))
        assertFalse(isStrokesInputValid("-1"))
        assertFalse(isStrokesInputValid("1.5"))
        assertFalse(isStrokesInputValid("abc"))
        assertFalse(isStrokesInputValid("100000"))
    }

    @Test
    fun sanitize_filtersNonDigits_truncatesToFiveDigits_normalizesLeadingZeros() {
        assertEquals("12", sanitizeStrokesInput("12"))
        assertEquals("", sanitizeStrokesInput(""))
        assertEquals("", sanitizeStrokesInput("abc"))
        assertEquals("12", sanitizeStrokesInput("a1b2c"))
        assertEquals("12", sanitizeStrokesInput("-1.2-"))
        assertEquals("123", sanitizeStrokesInput("1 2 3"))
        assertEquals("", sanitizeStrokesInput("１２")) // 全角被过滤掉，不留下任何字符
        assertEquals("12345", sanitizeStrokesInput("123456")) // 截到前 5 位
        assertEquals("99999", sanitizeStrokesInput("999999999"))
        assertEquals("0", sanitizeStrokesInput("0"))
        assertEquals("0", sanitizeStrokesInput("000"))
        assertEquals("12", sanitizeStrokesInput("0012"))
        assertEquals("0", sanitizeStrokesInput("0a0"))
    }

    @Test
    fun sanitize_outputIsAlwaysValidOrEmpty() {
        val samples = listOf("", "0", "007", "12a3", "-5", "1.5", "123456", " 8 ", "abc", "99999")
        samples.forEach { raw ->
            val sanitized = sanitizeStrokesInput(raw)
            if (sanitized.isEmpty()) {
                assertNull(parseStrokes(sanitized))
            } else {
                assertNotNull(parseStrokes(sanitized))
                assertTrue(sanitized.all { it in '0'..'9' })
                assertTrue(sanitized.length <= 5)
            }
        }
    }
}