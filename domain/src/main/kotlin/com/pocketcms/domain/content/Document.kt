package com.pocketcms.domain.content

import com.pocketcms.domain.model.ContentFormat

enum class FieldType { GROUP, TEXT, LONG_TEXT, BOOLEAN, NUMBER, DATE, IMAGE, LIST, LOCKED }

/** [path] holds map keys (String) and list positions (Int). */
data class Field(
    val path: List<Any>,
    val label: String,
    val type: FieldType,
    val value: String = "",
    val items: List<String> = emptyList(),
    /** True when items can be added, removed and reordered without losing anything. */
    val listEditable: Boolean = false,
)

data class ParsedDocument(
    val format: ContentFormat,
    val fields: List<Field>,
    /** null when the format has no free-text body. */
    val body: String?,
    /** Why Visual mode is unavailable; null when it is available. */
    val visualBlocked: String?,
    val error: String?,
)

/**
 * Source text is the single source of truth. Every visual edit is a small replacement inside it, so
 * comments, ordering and unknown fields stay as they were. Text must use "\n" line endings.
 */
object ContentEngine {
    private val dateOnly = Regex("\\d{4}-\\d{2}-\\d{2}")
    private val image = Regex("(?i).+\\.(jpe?g|png|webp|gif|svg)")
    private val frontMatter = Regex("\\A---[ \\t]*\\n((?s:.*?\\n)??)(---|\\.\\.\\.)[ \\t]*(\\n|\\z)")

    fun formatOf(path: String, source: String): ContentFormat = when (path.substringAfterLast('.').lowercase()) {
        "md", "mdx" ->
            if (frontMatter.containsMatchIn(source)) ContentFormat.MARKDOWN_FRONT_MATTER else ContentFormat.MARKDOWN
        "json" -> ContentFormat.JSON
        "yaml", "yml" -> ContentFormat.YAML
        "toml" -> ContentFormat.TOML
        else -> ContentFormat.PLAIN_TEXT
    }

    /** The structured part of the file: its offset in [source] and its parsed root. */
    private fun structure(format: ContentFormat, source: String): Pair<Int, Node?> = when (format) {
        ContentFormat.JSON -> 0 to parseJson(source)
        ContentFormat.YAML -> 0 to parseYaml(source)
        ContentFormat.MARKDOWN_FRONT_MATTER -> {
            val group = frontMatter.find(source)!!.groups[1]!!
            group.range.first to parseYaml(group.value)
        }
        else -> 0 to null
    }

    fun parse(path: String, source: String): ParsedDocument {
        val format = formatOf(path, source)
        if (format == ContentFormat.TOML) {
            return ParsedDocument(format, emptyList(), null, "TOML can only be edited in Source mode.", null)
        }
        if (format == ContentFormat.MARKDOWN && source.startsWith("+++")) {
            return ParsedDocument(format, emptyList(), null, "TOML front matter can only be edited in Source mode.", null)
        }
        val body = when (format) {
            ContentFormat.MARKDOWN, ContentFormat.PLAIN_TEXT -> source
            ContentFormat.MARKDOWN_FRONT_MATTER -> source.substring(frontMatter.find(source)!!.range.last + 1)
            else -> null
        }
        return try {
            val root = structure(format, source).second
            val fields = mutableListOf<Field>()
            val text = structureText(format, source)
            if (root != null) describe(root, emptyList(), text, fields)
            ParsedDocument(format, fields, body, null, null)
        } catch (e: ParseError) {
            ParsedDocument(format, emptyList(), body, "${e.message} Edit it in Source mode.", e.message)
        }
    }

    private fun structureText(format: ContentFormat, source: String) =
        if (format == ContentFormat.MARKDOWN_FRONT_MATTER) frontMatter.find(source)!!.groups[1]!!.value else source

    private fun describe(node: Node, path: List<Any>, text: String, out: MutableList<Field>) {
        val label = when (val last = path.lastOrNull()) {
            null -> "Value"
            is Int -> "Item ${last + 1}"
            else -> last.toString()
        }
        when (node) {
            is Node.Obj -> {
                if (path.isNotEmpty()) out += Field(path, label, FieldType.GROUP)
                node.entries.forEach { (key, child) -> describe(child, path + key, text, out) }
            }
            is Node.Arr -> if (node.items.all { it is Node.Scalar && editable(it, text) }) {
                out += Field(
                    path, label, FieldType.LIST,
                    items = node.items.map { (it as Node.Scalar).text },
                    listEditable = listParts(node, text) != null,
                )
            } else {
                out += Field(path, label, FieldType.GROUP)
                node.items.forEachIndexed { i, child -> describe(child, path + i, text, out) }
            }
            is Node.Scalar -> {
                val type = when {
                    !editable(node, text) -> FieldType.LOCKED
                    node.kind == Kind.BOOLEAN -> FieldType.BOOLEAN
                    node.kind == Kind.NUMBER -> FieldType.NUMBER
                    dateOnly.matches(node.text) -> FieldType.DATE
                    image.matches(node.text) -> FieldType.IMAGE
                    node.text.length > 80 || '\n' in node.text -> FieldType.LONG_TEXT
                    else -> FieldType.TEXT
                }
                out += Field(path, label, type, node.text)
            }
        }
    }

    /** Block scalars and empty values have no span that can be replaced safely. */
    private fun editable(node: Node.Scalar, text: String) =
        node.quote != Quote.BLOCK && node.end > node.start && node.end <= text.length

    fun setBody(path: String, source: String, body: String): String {
        val old = parse(path, source).body ?: return source
        val head = source.substring(0, source.length - old.length)
        // A file ending right at the closing fence needs a line break before any body.
        val gap = if (body.isNotEmpty() && head.isNotEmpty() && !head.endsWith("\n")) "\n" else ""
        return head + gap + body
    }

    /** Returns the new source, or null when the change can't be made without risking other content. */
    fun setValue(path: String, source: String, field: List<Any>, value: String): String? =
        edit(path, source, field) { node, text ->
            val scalar = node as? Node.Scalar ?: return@edit null
            if (!editable(scalar, text)) return@edit null
            val json = formatOf(path, source) == ContentFormat.JSON
            val (token, expected) = encode(scalar, value, json) ?: return@edit null
            Change(scalar.start, scalar.end, token, expected)
        }

    fun addItem(path: String, source: String, field: List<Any>, value: String): String? =
        editList(path, source, field) { items, make -> items + make(value) }

    fun removeItem(path: String, source: String, field: List<Any>, index: Int): String? =
        editList(path, source, field) { items, _ -> items.filterIndexed { i, _ -> i != index } }

    fun moveItem(path: String, source: String, field: List<Any>, from: Int, to: Int): String? =
        editList(path, source, field) { items, _ ->
            if (from !in items.indices || to !in items.indices) items
            else items.toMutableList().apply { add(to, removeAt(from)) }
        }

    private class Change(val start: Int, val end: Int, val replacement: String, val expected: Any)

    private fun edit(path: String, source: String, field: List<Any>, change: (Node, String) -> Change?): String? {
        val format = formatOf(path, source)
        return try {
            val (offset, root) = structure(format, source)
            if (root == null) return null
            val text = structureText(format, source)
            val node = find(root, field) ?: return null
            val c = change(node, text) ?: return null
            val result = source.substring(0, offset + c.start) + c.replacement + source.substring(offset + c.end)
            val after = structure(formatOf(path, result), result).second ?: return null
            result.takeIf { after.plain() == replaced(root.plain(), root, field, c.expected) }
        } catch (e: ParseError) {
            null
        }
    }

    private fun find(node: Node, path: List<Any>): Node? {
        if (path.isEmpty()) return node
        val child = when (node) {
            is Node.Obj -> node.entries.firstOrNull { it.first == path[0] }?.second
            is Node.Arr -> node.items.getOrNull(path[0] as? Int ?: -1)
            is Node.Scalar -> null
        } ?: return null
        return find(child, path.drop(1))
    }

    @Suppress("UNCHECKED_CAST")
    private fun replaced(plain: Any, node: Node, path: List<Any>, value: Any): Any {
        if (path.isEmpty()) return value
        return when (node) {
            is Node.Obj -> (plain as List<Pair<String, Any>>).mapIndexed { i, entry ->
                if (entry.first != path[0]) entry
                else entry.first to replaced(entry.second, node.entries[i].second, path.drop(1), value)
            }
            is Node.Arr -> (plain as List<Any>).mapIndexed { i, item ->
                if (i != path[0]) item else replaced(item, node.items[i], path.drop(1), value)
            }
            is Node.Scalar -> value
        }
    }

    private fun quoted(value: String): String = buildString {
        append('"')
        value.forEach { c ->
            when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c == '\n' -> append("\\n")
                c == '\r' -> append("\\r")
                c == '\t' -> append("\\t")
                c < ' ' -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
        }
        append('"')
    }

    /** Text to write and the value it must parse back to. */
    private fun encode(old: Node.Scalar, value: String, json: Boolean): Pair<String, Any>? = when (old.kind) {
        Kind.BOOLEAN -> {
            val on = value.toBooleanStrictOrNull()
            if (on == null) null else {
                val word = when (old.text.lowercase()) {
                    "yes", "no" -> if (on) "yes" else "no"
                    "on", "off" -> if (on) "on" else "off"
                    else -> on.toString()
                }
                word to (Kind.BOOLEAN to word)
            }
        }
        Kind.NUMBER ->
            if (Regex("-?(0|[1-9]\\d*)(\\.\\d+)?([eE][+-]?\\d+)?").matches(value)) value to (Kind.NUMBER to value)
            else null
        else -> {
            val plainKind = if (old.kind == Kind.DATE && dateOnly.matches(value)) Kind.DATE else Kind.STRING
            when {
                json -> quoted(value) to (Kind.STRING to value)
                old.quote == Quote.SINGLE && value.none { it < ' ' } ->
                    "'${value.replace("'", "''")}'" to (Kind.STRING to value)
                old.quote == Quote.PLAIN && staysPlain(value, plainKind) -> value to (plainKind to value)
                else -> quoted(value) to (Kind.STRING to value)
            }
        }
    }

    private fun staysPlain(value: String, kind: Kind): Boolean {
        if (value.isEmpty() || value != value.trim() || value.any { it < ' ' || it in "[]{},#" }) return false
        return try {
            val parsed = (parseYaml("k: $value") as? Node.Obj)?.entries?.single()?.second as? Node.Scalar
            parsed != null && parsed.text == value && parsed.kind == kind && parsed.quote == Quote.PLAIN
        } catch (e: ParseError) {
            false
        }
    }

    /** A list split into item slices plus the surrounding layout, or null if rearranging could lose text. */
    private class ListParts(
        val start: Int,
        val end: Int,
        val items: List<String>,
        val join: (List<String>) -> String?,
        val make: (String) -> String,
    )

    private fun listParts(node: Node.Arr, text: String): ListParts? {
        val items = node.items.map { it as? Node.Scalar ?: return null }
        if (items.any { !editable(it, text) }) return null
        if (node.flow) {
            val open = node.start + 1
            val close = node.end - 1
            fun blank(s: String) = s.all { it.isWhitespace() || it == ',' }
            if (items.isEmpty()) {
                if (!blank(text.substring(open, close))) return null
                return ListParts(open, close, emptyList(), { it.joinToString(", ") }, { it })
            }
            val gaps = items.zipWithNext { a, b -> text.substring(a.end, b.start) }
            val prefix = text.substring(open, items.first().start)
            val suffix = text.substring(items.last().end, close)
            if (!blank(prefix) || !blank(suffix) || !gaps.all(::blank)) return null
            val separator = gaps.firstOrNull() ?: if ('\n' in prefix) ",$prefix" else ", "
            return ListParts(
                open, close, items.map { text.substring(it.start, it.end) },
                { if (it.isEmpty()) "" else prefix + it.joinToString(separator) + suffix }, { it },
            )
        }
        if (items.isEmpty()) return null
        val first = text.lastIndexOf('\n', items.first().start) + 1
        val last = text.indexOf('\n', items.last().end).let { if (it < 0) text.length else it }
        val lines = text.substring(first, last).split('\n')
        if (lines.size != items.size) return null
        var lineStart = first
        lines.forEachIndexed { i, line ->
            val dash = line.trimStart()
            if (!dash.startsWith("- ") || items[i].start !in lineStart..(lineStart + line.length)) return null
            lineStart += line.length + 1
        }
        val marker = lines.first().substringBefore('-') + "- "
        // Removing the only item would turn the list into an empty value, so that is left to Source mode.
        return ListParts(first, last, lines, { if (it.isEmpty()) null else it.joinToString("\n") }, { marker + it })
    }

    private fun editList(
        path: String,
        source: String,
        field: List<Any>,
        change: (List<String>, (String) -> String) -> List<String>,
    ): String? {
        val json = formatOf(path, source) == ContentFormat.JSON
        return edit(path, source, field) { node, text ->
            val arr = node as? Node.Arr ?: return@edit null
            val parts = listParts(arr, text) ?: return@edit null
            val values = arr.items.map { it.plain() }.toMutableList()
            var added: Any? = null
            val template = arr.items.firstOrNull() as? Node.Scalar
            var failed = false
            // Track parsed values alongside source slices so the result can be verified.
            val tagged = parts.items.mapIndexed { i, s -> "$i\u0000$s" }
            val result = change(tagged) { value ->
                val like = template?.takeIf { it.kind == Kind.STRING }
                    ?: Node.Scalar(0, 0, "", Kind.STRING, if (json) Quote.DOUBLE else Quote.PLAIN)
                val encoded = encode(like, value, json)
                if (encoded == null) failed = true
                added = encoded?.second
                "-1\u0000" + parts.make(encoded?.first.orEmpty())
            }
            if (failed) return@edit null
            val joined = parts.join(result.map { it.substringAfter('\u0000') }) ?: return@edit null
            val expected = result.map {
                val index = it.substringBefore('\u0000').toInt()
                if (index < 0) added!! else values[index]
            }
            Change(parts.start, parts.end, joined, expected)
        }
    }
}
