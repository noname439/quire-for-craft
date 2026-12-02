package com.xs.quire.ui.doc

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import com.xs.quire.ui.theme.QColors
import com.xs.quire.ui.theme.highlightColor

/**
 * Renders Craft's inline markdown (bold, italic, strikethrough, code, links, highlights).
 * In [raw] mode the markers stay in the text, dimmed, so the output has exactly the same
 * characters as the input; that is what the editor shows while typing.
 */
class InlineRenderer(
    private val q: QColors,
    private val onLink: ((String) -> Unit)? = null,
) {
    private val linkRe = Regex("^\\[([^\\]\\n]*)]\\(([^)\\s]*)\\)")
    private val hlRe = Regex("^<highlight color=\"([^\"]*)\"(?: colorDark=\"[^\"]*\")?>([\\s\\S]*?)</highlight>")
    private val tagRe = Regex("^</?[a-zA-Z][^>\\n]*>")

    private val marker = SpanStyle(color = q.tertiary)

    fun render(md: String, raw: Boolean): AnnotatedString = buildAnnotatedString { emit(this, md, raw) }

    private fun emit(b: AnnotatedString.Builder, s: String, raw: Boolean) {
        var i = 0
        val plain = StringBuilder()
        fun flush() { if (plain.isNotEmpty()) { b.append(plain.toString()); plain.clear() } }
        fun mark(text: String) { if (raw) { flush(); b.pushStyle(marker); b.append(text); b.pop() } }
        fun wrapped(open: String, close: String, style: SpanStyle, nested: Boolean = true): Boolean {
            if (!s.startsWith(open, i)) return false
            val end = s.indexOf(close, i + open.length)
            if (end <= i + open.length) return false
            val inner = s.substring(i + open.length, end)
            if (inner.startsWith(" ") || inner.contains('\n')) return false
            flush()
            mark(open)
            b.pushStyle(style)
            if (nested) emit(b, inner, raw) else b.append(inner)
            b.pop()
            mark(close)
            i = end + close.length
            return true
        }
        while (i < s.length) {
            val ch = s[i]
            when {
                ch == '\\' && i + 1 < s.length -> {
                    if (raw) { mark("\\") }
                    plain.append(s[i + 1]); i += 2; continue
                }
                ch == '*' && wrapped("**", "**", SpanStyle(fontWeight = FontWeight.Bold)) -> continue
                ch == '_' && s.startsWith("__", i) && wrapped("__", "__", SpanStyle(fontWeight = FontWeight.Bold)) -> continue
                ch == '~' && wrapped("~~", "~~", SpanStyle(textDecoration = TextDecoration.LineThrough)) -> continue
                ch == '=' && wrapped("==", "==", SpanStyle(background = highlightColor("yellow", q.dark))) -> continue
                ch == '`' && wrapped("`", "`", SpanStyle(fontFamily = FontFamily.Monospace, background = q.code), nested = false) -> continue
                ch == '*' && wrapped("*", "*", SpanStyle(fontStyle = FontStyle.Italic)) -> continue
                ch == '_' && (i == 0 || !s[i - 1].isLetterOrDigit()) && wrapped("_", "_", SpanStyle(fontStyle = FontStyle.Italic)) -> continue
                ch == '[' -> {
                    val m = linkRe.find(s.substring(i))
                    if (m != null) {
                        flush()
                        val text = m.groupValues[1]; val url = m.groupValues[2]
                        val linkStyle = SpanStyle(color = q.accent, textDecoration = TextDecoration.Underline)
                        if (raw) {
                            mark("["); b.pushStyle(linkStyle); emit(b, text, true); b.pop(); mark("](" + url + ")")
                        } else {
                            val ann = if (url.startsWith("http") || url.startsWith("mailto:")) LinkAnnotation.Url(url, TextLinkStyles(linkStyle))
                            else LinkAnnotation.Clickable(url, TextLinkStyles(linkStyle)) { onLink?.invoke(url) }
                            b.pushLink(ann); emit(b, text.ifEmpty { url }, false); b.pop()
                        }
                        i += m.value.length; continue
                    }
                    plain.append(ch); i++
                }
                ch == '<' -> {
                    val rest = s.substring(i)
                    val h = hlRe.find(rest)
                    if (h != null) {
                        flush()
                        val open = rest.substring(0, rest.indexOf('>') + 1)
                        mark(open)
                        b.pushStyle(SpanStyle(background = highlightColor(h.groupValues[1], q.dark)))
                        emit(b, h.groupValues[2], raw)
                        b.pop()
                        mark("</highlight>")
                        i += h.value.length; continue
                    }
                    val t = tagRe.find(rest)
                    if (t != null) { mark(t.value); i += t.value.length; continue }
                    plain.append(ch); i++
                }
                else -> { plain.append(ch); i++ }
            }
        }
        flush()
    }
}

/** Editor view: markdown markers stay visible but faded. Falls back to plain text if anything is off. */
class MarkdownVisualTransformation(private val r: InlineRenderer) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val styled = runCatching { r.render(text.text, raw = true) }.getOrNull()
        val out = if (styled != null && styled.text == text.text) styled else text
        return TransformedText(out, OffsetMapping.Identity)
    }
}

/** Highlights every occurrence of [term] (case-insensitive), for search. */
fun AnnotatedString.withTerm(term: String?, color: Color): AnnotatedString {
    val t = term?.trim()?.lowercase()
    if (t.isNullOrEmpty()) return this
    val lower = text.lowercase()
    var i = lower.indexOf(t)
    if (i < 0) return this
    val b = AnnotatedString.Builder(this)
    while (i >= 0) {
        b.addStyle(SpanStyle(background = color), i, i + t.length)
        i = lower.indexOf(t, i + t.length)
    }
    return b.toAnnotatedString()
}

/** Zero-width marker kept at the start of the field being edited, to notice backspace at the start. */
const val ZWSP = "​"

fun Color.or(fallback: Color) = if (this == Color.Unspecified) fallback else this
