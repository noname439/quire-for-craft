package com.xs.quire.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

val QuireJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

/**
 * One Craft block. [fields] holds every field the server sent except "content", untouched,
 * so a block is never rewritten with less data than it came with.
 */
class Node(
    var id: String,
    var fields: JsonObject,
    val children: MutableList<Node> = mutableListOf(),
) {
    fun str(key: String): String? = (fields[key] as? JsonPrimitive)?.contentOrNull

    val type: String get() = str("type") ?: "text"
    val textStyle: String? get() = str("textStyle")
    val listStyle: String? get() = str("listStyle")?.takeIf { it != "none" }
    val indent: Int get() = (fields["indentationLevel"] as? JsonPrimitive)?.intOrNull ?: 0
    val markdown: String get() = str("markdown") ?: ""
    /** The block's link. For an image, taken from its markdown (![..](url)) if the url field is missing. */
    val url: String? get() = str("url")?.takeIf { it.isNotBlank() }
        ?: if (type == "image") IMAGE_MD.find(markdown)?.groupValues?.get(1)?.takeIf { it.isNotBlank() } else null
    val decorations: List<String>
        get() = (fields["decorations"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
    val isCallout get() = "callout" in decorations
    val isQuote get() = "quote" in decorations
    val taskDone: Boolean
        get() = ((fields["taskInfo"] as? JsonObject)?.get("state") as? JsonPrimitive)?.contentOrNull
            ?.let { it == "done" || it == "completed" } ?: false
    val color: String? get() = str("color")
    val colorDark: String? get() = str("colorDark")

    val isPage get() = type == "page"
    val isCard get() = isPage && textStyle == "card"
    /** Blocks whose text the editor can change. Everything else is shown read-only. */
    val isEditableText get() = type == "text" || type == "page"
    val isTemp get() = id.startsWith(TEMP_PREFIX)

    fun set(key: String, value: JsonElement?) {
        val m = fields.toMutableMap()
        if (value == null) m.remove(key) else m[key] = value
        fields = JsonObject(m)
    }

    fun setStr(key: String, value: String?) = set(key, value?.let { JsonPrimitive(it) })

    fun toJson(): JsonObject {
        val m = fields.toMutableMap()
        m["id"] = JsonPrimitive(id)
        if (children.isNotEmpty() || isPage) m["content"] = JsonArray(children.map { it.toJson() })
        return JsonObject(m)
    }

    fun deepCopy(): Node = fromJson(toJson())

    fun walk(f: (node: Node, parent: Node?) -> Unit) {
        fun go(n: Node, p: Node?) {
            f(n, p); n.children.forEach { go(it, n) }
        }
        go(this, null)
    }

    fun find(id: String): Node? {
        if (this.id == id) return this
        for (c in children) c.find(id)?.let { return it }
        return null
    }

    /** Returns parent of the block with [id] (null if it is this root or absent). */
    fun parentOf(id: String): Node? {
        for (c in children) {
            if (c.id == id) return this
            c.parentOf(id)?.let { return it }
        }
        return null
    }

    companion object {
        const val TEMP_PREFIX = "tmp-"
        private val IMAGE_MD = Regex("!\\[[^\\]]*]\\(([^)\\s]+)\\)")

        fun fromJson(o: JsonObject): Node {
            val id = (o["id"] as? JsonPrimitive)?.contentOrNull ?: newTempId()
            val kids = (o["content"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(::fromJson) }?.toMutableList()
                ?: mutableListOf()
            val f = o.toMutableMap().apply { remove("content") }
            return Node(id, JsonObject(f), kids)
        }

        fun parse(text: String): Node = fromJson(QuireJson.parseToJsonElement(text).jsonObject)

        fun newTempId() = TEMP_PREFIX + java.util.UUID.randomUUID().toString()
    }
}

/** Splits a block's Craft markdown into syntax around the text and the text the user edits. */
data class Parsed(val prefix: String, val body: String, val suffix: String)

object CraftMd {
    private val taskRe = Regex("^- \\[[ xX]\\] ")
    private val numRe = Regex("^\\d+\\. ")

    fun parse(n: Node): Parsed {
        val m = n.markdown
        if (!n.isEditableText) return Parsed("", m, "")
        var i = 0
        var end = m.length
        var suffix = ""

        fun takeSpaces() {
            if (n.indent > 0) {
                var k = 0
                while (i < end && m[i] == ' ' && k < n.indent * 2) { i++; k++ }
            }
        }
        takeSpaces()
        if (n.isCallout && m.startsWith("<callout>", i)) {
            i += "<callout>".length
            if (m.endsWith("</callout>") && end - "</callout>".length >= i) {
                end -= "</callout>".length; suffix = "</callout>" + suffix
            }
            takeSpaces()
        }
        if (n.isQuote && m.startsWith("> ", i)) i += 2
        when (n.listStyle) {
            "task" -> taskRe.find(m.substring(i, end))?.let { i += it.value.length }
            "bullet" -> if (m.startsWith("- ", i)) i += 2
            "numbered" -> numRe.find(m.substring(i, end))?.let { i += it.value.length }
        }
        headingLevel(n.textStyle)?.let { lvl ->
            val h = "#".repeat(lvl) + " "
            if (m.startsWith(h, i)) i += h.length
        }
        if (n.textStyle == "caption" && m.startsWith("<caption>", i) &&
            m.substring(0, end).endsWith("</caption>") && end - "</caption>".length >= i + "<caption>".length
        ) {
            i += "<caption>".length
            end -= "</caption>".length
            suffix = "</caption>" + suffix
        }
        if (i > end) return Parsed("", m, "")
        return Parsed(m.substring(0, i), m.substring(i, end), suffix)
    }

    fun headingLevel(style: String?): Int? = when (style) {
        "h1" -> 1; "h2" -> 2; "h3" -> 3; "h4" -> 4; else -> null
    }

    /** Builds Craft markdown for [n]'s current style fields around [body]. */
    fun build(n: Node, body: String): String {
        if (n.isPage && n.textStyle != "card" && n.listStyle == null && n.indent == 0 && !n.isCallout && !n.isQuote) return body
        val sb = StringBuilder()
        sb.append(" ".repeat(n.indent * 2))
        if (n.isCallout) sb.append("<callout>")
        if (n.isQuote) sb.append("> ")
        when (n.listStyle) {
            "task" -> sb.append(if (n.taskDone) "- [x] " else "- [ ] ")
            "bullet" -> sb.append("- ")
            "numbered" -> sb.append(Regex("(\\d+)\\. ").find(parse(n).prefix)?.value ?: "1. ")
        }
        headingLevel(n.textStyle)?.let { sb.append("#".repeat(it)).append(' ') }
        if (n.textStyle == "caption") sb.append("<caption>").append(body).append("</caption>") else sb.append(body)
        if (n.isCallout) sb.append("</callout>")
        return sb.toString()
    }

    private val tagRe = Regex("<[^>]+>")
    private val linkRe = Regex("!?\\[([^\\]]*)]\\([^)]*\\)")
    private val markRe = Regex("(\\*\\*|__|~~|==|`|\\$)")

    /** Plain text for search and previews. */
    fun plain(md: String): String =
        md.replace(linkRe, "$1").replace(tagRe, "").replace(markRe, "")
            .replace(Regex("^\\s*(#{1,6} |> |- \\[[ xX]] |- |\\d+\\. )", RegexOption.MULTILINE), "")
            .trim()

    fun plainBlock(n: Node): String = when (n.type) {
        "code" -> n.str("rawCode") ?: n.markdown
        "table" -> (n.fields["rows"] as? JsonArray)?.joinToString(" ") { row ->
            (row as? JsonArray)?.joinToString(" ") { cell ->
                (cell as? JsonObject)?.get("value")?.jsonPrimitive?.contentOrNull ?: ""
            } ?: ""
        } ?: ""
        "richUrl" -> listOfNotNull(n.str("title"), n.str("description"), n.url).joinToString(" ")
        "file" -> n.str("fileName") ?: ""
        "image" -> ""
        else -> plain(parse(n).body)
    }
}
