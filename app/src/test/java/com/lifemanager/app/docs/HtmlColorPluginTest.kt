package com.lifemanager.app.docs

import android.content.Context
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import androidx.test.core.app.ApplicationProvider
import com.lifemanager.app.ui.docs.HtmlColorPlugin
import io.noties.markwon.Markwon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 文档内联 HTML 文字颜色渲染测试：
 * <font color>、<span style="color:..."> 会按文档写的颜色给对应文字加 ForegroundColorSpan，
 * 颜色解析覆盖 #RGB/#RGBA/#RRGGBB/#RRGGBBAA、rgb()/rgba()、英文颜色名；无法解析时只保留文字、不崩。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HtmlColorPluginTest {

    private fun render(markdown: String): Spanned {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val markwon = Markwon.builder(context)
            .usePlugin(HtmlColorPlugin.create())
            .build()
        return markwon.toMarkdown(markdown)
    }

    private fun Spanned.colorSpans(): List<ForegroundColorSpan> =
        getSpans(0, length, ForegroundColorSpan::class.java).toList()

    @Test
    fun fontTag_withHexColor_colorsWrappedTextOnly() {
        val spanned = render("""<font color="#FF0000">红色文字</font> 普通文字""")

        assertEquals("红色文字 普通文字", spanned.toString())
        val start = spanned.toString().indexOf("红色文字")
        val spans = spanned.colorSpans()
        assertEquals(1, spans.size)
        val span = spans.single()
        assertEquals(0xFFFF0000.toInt(), span.foregroundColor)
        assertEquals(start, spanned.getSpanStart(span))
        assertEquals(start + "红色文字".length, spanned.getSpanEnd(span))
    }

    @Test
    fun spanTag_withRgbStyle_ignoresBackgroundColor() {
        val spanned = render(
            """<span style="background-color: yellow; font-size: 16px; color: rgb(230, 49, 49)">重点</span>内容"""
        )

        assertEquals("重点内容", spanned.toString())
        val span = spanned.colorSpans().single()
        assertEquals(android.graphics.Color.argb(255, 230, 49, 49), span.foregroundColor)
        val start = spanned.toString().indexOf("重点")
        assertEquals(start, spanned.getSpanStart(span))
        assertEquals(start + "重点".length, spanned.getSpanEnd(span))
    }

    @Test
    fun namedAndShortHexColors_areParsed() {
        val spanned = render("""<font color="red">红</font><font color=#00f>蓝</font>""")

        assertEquals("红蓝", spanned.toString())
        val colors = spanned.colorSpans().associate { span ->
            spanned.toString().substring(spanned.getSpanStart(span), spanned.getSpanEnd(span)) to span.foregroundColor
        }
        assertEquals(0xFFFF0000.toInt(), colors["红"])
        assertEquals(0xFF0000FF.toInt(), colors["蓝"])
    }

    @Test
    fun nestedColors_applyInnerAndOuterRanges() {
        val spanned = render(
            """<font color="red">外<span style="color: #0000ff">内</span>外</font>"""
        )

        assertEquals("外内外", spanned.toString())
        val text = spanned.toString()
        val byRange = spanned.colorSpans().associate { span ->
            text.substring(spanned.getSpanStart(span), spanned.getSpanEnd(span)) to span.foregroundColor
        }
        assertEquals(0xFF0000FF.toInt(), byRange["内"])
        assertEquals(0xFFFF0000.toInt(), byRange["外内外"])
    }

    @Test
    fun invalidOrUnsupportedColor_keepsTextWithoutCrashing() {
        val spanned = render(
            """<font color="not-a-color">字</font><span style="color: bogus">文</span>"""
        )

        assertEquals("字文", spanned.toString())
        assertTrue(spanned.colorSpans().isEmpty())
    }

    @Test
    fun plainMarkdown_hasNoForegroundColorSpan() {
        val spanned = render("# 标题\n\n**粗体** 与 `代码`")

        assertTrue(spanned.toString().contains("标题"))
        assertTrue(spanned.colorSpans().isEmpty())
    }

    @Test
    fun parseCssColor_supportsCommonCssFormats() {
        assertEquals(0xFFFF0000.toInt(), HtmlColorPlugin.parseCssColor("#f00"))
        assertEquals(0xFFFF0000.toInt(), HtmlColorPlugin.parseCssColor("#FF0000"))
        // CSS #RRGGBBAA：红色 + 50% 透明 → Android ARGB 0x80FF0000
        assertEquals(0x80FF0000.toInt(), HtmlColorPlugin.parseCssColor("#FF000080"))
        assertEquals(android.graphics.Color.argb(255, 0, 128, 255), HtmlColorPlugin.parseCssColor("rgb(0, 128, 255)"))
        assertEquals(android.graphics.Color.argb(128, 0, 128, 255), HtmlColorPlugin.parseCssColor("rgba(0, 128, 255, 0.5)"))
        assertEquals(android.graphics.Color.argb(255, 255, 0, 0), HtmlColorPlugin.parseCssColor("red"))
        assertEquals(android.graphics.Color.argb(255, 255, 0, 0), HtmlColorPlugin.parseCssColor(" red !important "))
        assertNull(HtmlColorPlugin.parseCssColor("not-a-color"))
        assertNull(HtmlColorPlugin.parseCssColor(""))
    }
}