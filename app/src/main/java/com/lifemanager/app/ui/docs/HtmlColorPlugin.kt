package com.lifemanager.app.ui.docs

import android.graphics.Color as AndroidColor
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.MarkwonVisitor
import org.commonmark.node.HtmlInline
import org.commonmark.node.Node
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Markwon 插件：让 Markdown 里的内联 HTML 文字颜色真正显示出来（不需要新增任何依赖）。
 *
 * Markdown 语法本身没有颜色；带颜色的 .md（常见于公众号 / 笔记软件导出的文件）通常写成：
 * - `<font color="red">文字</font>`、`<font color='#FF0000'>`、`<font color=#f00>`
 * - `<span style="color: #e03131; font-size: 16px">文字</span>`、`rgb(230, 49, 49)`、`rgba(...)`
 *
 * Markwon 核心默认会丢掉这些标签、只保留文字，所以之前看不到颜色。
 * 本插件在遇到开标签时记下当前位置与颜色，遇到对应闭标签时给中间的文字加 ForegroundColorSpan：
 * 颜色值全部来自文档内容本身，页面 UI 配色仍由 MaterialTheme.colorScheme 决定。
 * 只处理段落内的内联 HTML；解析不了的标签 / 颜色保持 Markwon 默认行为（忽略标签、文字照常显示）。
 */
class HtmlColorPlugin : AbstractMarkwonPlugin() {

    private data class OpenColor(val tag: String, val color: Int, val start: Int)

    private val stack = ArrayDeque<OpenColor>()

    override fun beforeRender(node: Node) {
        stack.clear()
    }

    override fun configureVisitor(builder: MarkwonVisitor.Builder) {
        builder.on(HtmlInline::class.java) { visitor, html ->
            handleTag(visitor, html.literal.orEmpty())
        }
    }

    private fun handleTag(visitor: MarkwonVisitor, literal: String) {
        val text = literal.trim()
        if (text.isEmpty()) return

        // 闭标签：把最近一个匹配的开标签所记录的颜色，落到 [start, end) 这段文字上
        val close = CLOSE_TAG.matchEntire(text)
        if (close != null) {
            val tag = close.groupValues[1].lowercase(Locale.ROOT)
            val index = stack.indexOfLast { it.tag == tag }
            if (index >= 0) {
                val open = stack.removeAt(index)
                val end = visitor.length()
                if (end > open.start) {
                    visitor.builder().setSpan(
                        ForegroundColorSpan(open.color),
                        open.start,
                        end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                    )
                }
            }
            return
        }

        val opened = openTagColor(text) ?: return
        stack.addLast(OpenColor(opened.first, opened.second, visitor.length()))
    }

    /** 解析开标签，返回（标签名, 颜色值）；不是带颜色的 font / span 标签时返回 null */
    private fun openTagColor(text: String): Pair<String, Int>? {
        FONT_OPEN.matchEntire(text)?.let { match ->
            val raw = match.groupValues[1]
                .ifEmpty { match.groupValues[2] }
                .ifEmpty { match.groupValues[3] }
            val color = parseCssColor(raw) ?: return null
            return "font" to color
        }
        SPAN_OPEN.matchEntire(text)?.let { match ->
            val style = ATTRIBUTE_STYLE.find(match.groupValues[1])
                ?.let { m -> m.groupValues[1].ifEmpty { m.groupValues[2] } }
                ?: return null
            val raw = STYLE_COLOR.find(style)?.groupValues?.get(1) ?: return null
            val color = parseCssColor(raw) ?: return null
            return "span" to color
        }
        return null
    }

    companion object {
        fun create(): HtmlColorPlugin = HtmlColorPlugin()

        private val CLOSE_TAG = Regex("""^<\s*/\s*(font|span)\s*>$""", RegexOption.IGNORE_CASE)

        private val FONT_OPEN = Regex(
            """^<\s*font\b[^>]*\bcolor\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))[^>]*>$""",
            RegexOption.IGNORE_CASE,
        )

        private val SPAN_OPEN = Regex("""^<\s*span\b([^>]*)>$""", RegexOption.IGNORE_CASE)

        private val ATTRIBUTE_STYLE = Regex(
            """\bstyle\s*=\s*(?:"([^"]*)"|'([^']*)')""",
            RegexOption.IGNORE_CASE,
        )

        /** 只匹配独立的 color 属性（前面的边界是开头或分号），不会误伤 background-color 之类 */
        private val STYLE_COLOR = Regex("""(?:^|;)\s*color\s*:\s*([^;]+)""", RegexOption.IGNORE_CASE)

        /**
         * 解析文档里写的 CSS 颜色值：支持 #RGB / #RGBA / #RRGGBB / #RRGGBBAA、
         * rgb()/rgba()、以及系统 Color.parseColor 认识的英文颜色名（red、blue、gray…）。
         * 解析失败返回 null。
         */
        internal fun parseCssColor(raw: String): Int? {
            val value = raw.trim()
                .trim('"', '\'')
                .substringBefore('!') // 去掉 !important
                .trim()
                .lowercase(Locale.ROOT)
            if (value.isEmpty()) return null
            if (value.startsWith("#")) return parseHexColor(value.substring(1))
            if (value.startsWith("rgb")) return parseRgbFunction(value)
            return runCatching { AndroidColor.parseColor(value) }.getOrNull()
        }

        /** CSS 十六进制颜色（RRGGBBAA 顺序），与 Android 的 AARRGGBB 不同，这里统一转成 ARGB */
        private fun parseHexColor(hex: String): Int? {
            if (hex.isEmpty() || hex.any { it !in '0'..'9' && it !in 'a'..'f' }) return null
            fun dup(ch: Char) = "$ch$ch"
            val r: String
            val g: String
            val b: String
            val a: String
            when (hex.length) {
                3 -> {
                    r = dup(hex[0]); g = dup(hex[1]); b = dup(hex[2]); a = "ff"
                }
                4 -> {
                    r = dup(hex[0]); g = dup(hex[1]); b = dup(hex[2]); a = dup(hex[3])
                }
                6 -> {
                    r = hex.substring(0, 2); g = hex.substring(2, 4); b = hex.substring(4, 6); a = "ff"
                }
                8 -> {
                    r = hex.substring(0, 2); g = hex.substring(2, 4); b = hex.substring(4, 6); a = hex.substring(6, 8)
                }
                else -> return null
            }
            return AndroidColor.argb(a.toInt(16), r.toInt(16), g.toInt(16), b.toInt(16))
        }

        private fun parseRgbFunction(value: String): Int? {
            if (!value.startsWith("rgb(") && !value.startsWith("rgba(")) return null
            val open = value.indexOf('(')
            val close = value.lastIndexOf(')')
            if (open < 0 || close <= open) return null
            val parts = value.substring(open + 1, close).split(',').map { it.trim() }
            if (parts.size != 3 && parts.size != 4) return null
            val r = parseChannel(parts[0]) ?: return null
            val g = parseChannel(parts[1]) ?: return null
            val b = parseChannel(parts[2]) ?: return null
            val a = if (parts.size == 4) parseAlpha(parts[3]) ?: return null else 255
            return AndroidColor.argb(a, r, g, b)
        }

        private fun parseChannel(raw: String): Int? {
            val text = raw.trim()
            val isPercent = text.endsWith("%")
            val number = text.removeSuffix("%").toFloatOrNull() ?: return null
            val channel = if (isPercent) number / 100f * 255f else number
            return channel.coerceIn(0f, 255f).roundToInt()
        }

        private fun parseAlpha(raw: String): Int? {
            val text = raw.trim()
            val isPercent = text.endsWith("%")
            val number = text.removeSuffix("%").toFloatOrNull() ?: return null
            val alpha = when {
                isPercent -> number / 100f * 255f
                number <= 1f -> number * 255f
                else -> number
            }
            return alpha.coerceIn(0f, 255f).roundToInt()
        }
    }
}