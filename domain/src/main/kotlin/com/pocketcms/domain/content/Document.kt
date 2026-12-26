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
                    node.quote == Quote.BLOCK && node.end > node.start -> FieldType.LONG_TEXT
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

    /** The parsed structured part of a file, or null when there is none or it can't be read. */
    fun tree(path: String, source: String): Node? = try {
        structure(formatOf(path, source), source).second
    } catch (e: ParseError) {
        null
    }

    /**
     * Appends [item] to the list at [field]. An empty value there is turned into a list.
     * Returns null when it can't be done without risking other content.
     */
    fun appendRecord(path: String, source: String, field: List<Any>, item: Any): String? =
        restructure(path, source, field) { node, text, json ->
            val empty = (node is Node.Arr && node.items.isEmpty()) ||
                (node is Node.Scalar && (node.text.isEmpty() || node.kind == Kind.NULL))
            val added = read(if (json) toJson(item) else toYaml(listOf(item)), json)
                .let { if (json) it.plain() else (it as Node.Arr).items.single().plain() }
            val old = (node as? Node.Arr)?.items?.map { it.plain() }.orEmpty()
            val change = when {
                !empty && node !is Node.Arr -> null
                json -> {
                    val last = (node as? Node.Arr)?.items?.lastOrNull()
                    if (last != null) {
                        val indent = indentAt(text, last.start)
                        Change(last.end, last.end, ",\n$indent${toJson(item, indent)}", Unit)
                    } else {
                        val outer = indentAt(text, node.start)
                        Change(node.start, node.end, "[\n$outer  ${toJson(item, "$outer  ")}\n$outer]", Unit)
                    }
                }
                empty -> {
                    var from = node.start
                    while (from > 0 && text[from - 1] == ' ') from--
                    val indent = indentAt(text, node.start) + "  "
                    val block = toYaml(listOf(item)).trimEnd('\n').replace("\n", "\n$indent")
                    Change(from, node.end, "\n$indent$block", Unit)
                }
                (node as Node.Arr).flow -> {
                    val close = node.end - 1
                    Change(close, close, ", " + toJson(item).replace(Regex("\\n\\s*"), " "), Unit)
                }
                else -> {
                    val dash = text.lastIndexOf('-', node.items.first().start - 1)
                    val indent = " ".repeat(dash - (text.lastIndexOf('\n', dash) + 1))
                    val at = text.substring(0, node.end).trimEnd().length
                    val block = toYaml(listOf(item)).trimEnd('\n').replace("\n", "\n$indent")
                    Change(at, at, "\n$indent$block", Unit)
                }
            }
            change?.let { Change(it.start, it.end, it.replacement, old + added) }
        }

    fun removeRecord(path: String, source: String, field: List<Any>, index: Int): String? =
        restructure(path, source, field) { node, text, json ->
            val arr = node as? Node.Arr ?: return@restructure null
            if (index !in arr.items.indices) return@restructure null
            val rest = arr.items.filterIndexed { i, _ -> i != index }.map { it.plain() }
            val item = arr.items[index]
            if (json || arr.flow) {
                when {
                    arr.items.size == 1 -> Change(arr.start, arr.end, "[]", rest)
                    index > 0 -> Change(arr.items[index - 1].end, item.end, "", rest)
                    else -> Change(item.start, arr.items[1].start, "", rest)
                }
            } else {
                fun lineOf(n: Node) = text.lastIndexOf('\n', text.lastIndexOf('-', n.start - 1)) + 1
                val end = text.substring(0, arr.end).trimEnd().length
                if (arr.items.size == 1) {
                    var from = lineOf(item)
                    while (from > 0 && text[from - 1].isWhitespace()) from--
                    Change(from, end, " []", rest)
                } else if (index < arr.items.lastIndex) {
                    Change(lineOf(item), lineOf(arr.items[index + 1]), "", rest)
                } else {
                    Change(lineOf(item) - 1, end, "", rest)
                }
            }
        }

    /** Adds a key that the object at [field] doesn't have yet. */
    fun addKey(path: String, source: String, field: List<Any>, key: String, value: Any): String? {
        val format = formatOf(path, source)
        // Front matter with nothing in it has no object to add to.
        if (format == ContentFormat.MARKDOWN_FRONT_MATTER && field.isEmpty() && tree(path, source) == null) {
            val at = source.indexOf('\n') + 1
            return source.substring(0, at) + toYaml(mapOf(key to value)) + source.substring(at)
        }
        return restructure(path, source, field) { node, text, json ->
            val obj = node as? Node.Obj ?: return@restructure null
            if (obj.entries.any { it.first == key }) return@restructure null
            val parsed = read(if (json) toJson(mapOf(key to value)) else toYaml(mapOf(key to value)), json)
            val expected = obj.entries.map { it.first to it.second.plain() } +
                (parsed as Node.Obj).entries.map { it.first to it.second.plain() }
            val last = obj.entries.lastOrNull()?.second
            val braces = text.getOrNull(obj.start) == '{'
            when {
                braces && last != null -> {
                    val indent = indentAt(text, last.start)
                    val gap = if ('\n' in text.substring(obj.start, obj.end)) "\n$indent" else " "
                    Change(last.end, last.end, ",$gap${toJson(key)}: ${toJson(value, indent)}", expected)
                }
                braces -> Change(obj.start, obj.end, "{ ${toJson(key)}: ${toJson(value)} }", expected)
                else -> {
                    val indent = " ".repeat(obj.start - (text.lastIndexOf('\n', obj.start - 1) + 1))
                    val at = text.substring(0, obj.end).trimEnd().length
                    val block = toYaml(mapOf(key to value)).trimEnd('\n').replace("\n", "\n$indent")
                    Change(at, at, "\n$indent$block", expected)
                }
            }
        }
    }

    private fun read(text: String, json: Boolean): Node = if (json) parseJson(text) else parseYaml(text)!!

    private fun indentAt(text: String, offset: Int) =
        text.substring(text.lastIndexOf('\n', offset - 1) + 1).takeWhile { it == ' ' || it == '\t' }

    /** Applies a structural change and accepts it only if nothing but [field] differs afterwards. */
    private fun restructure(
        path: String,
        source: String,
        field: List<Any>,
        change: (Node, String, Boolean) -> Change?,
    ): String? {
        val format = formatOf(path, source)
        return try {
            val (offset, root) = structure(format, source)
            if (root == null) return null
            val node = find(root, field) ?: return null
            val c = change(node, structureText(format, source), format == ContentFormat.JSON) ?: return null
            val result = source.substring(0, offset + c.start) + c.replacement + source.substring(offset + c.end)
            val after = structure(formatOf(path, result), result).second ?: return null
            result.takeIf { after.plain() == replaced(root.plain(), root, field, c.expected) }
        } catch (e: ParseError) {
            null
        }
    }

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
            if (scalar.quote == Quote.BLOCK) return@edit encodeBlock(scalar, value, text)
            if (!editable(scalar, text)) return@edit null
            val json = formatOf(path, source) == ContentFormat.JSON
            val (token, expected) = encode(scalar, value, json) ?: return@edit null
            Change(scalar.start, scalar.end, token, expected)
        }

    fun addItem(path: String, source: String, field: List<Any>, value: String): String? {
        val node = tree(path, source)?.let { find(it, field) }
        // An empty value such as '' is turned into a list.
        return if (node is Node.Scalar) appendRecord(path, source, field, value)
        else editList(path, source, field) { items, make -> items + make(value) }
    }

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

    /** Rewrites a "|" or ">" block as a literal block, or quoted when a block can't hold the value simply. */
    private fun encodeBlock(old: Node.Scalar, value: String, text: String): Change? {
        if (old.end <= old.start || old.end > text.length) return null
        val span = text.substring(old.start, old.end)
        val suffix = span.substring(span.trimEnd().length)
        val lineStart = text.lastIndexOf('\n', old.start) + 1
        val indent = text.substring(lineStart, old.start).takeWhile { it == ' ' } + "  "
        val body = value.removeSuffix("\n")
        // An indentation indicator would be needed for a leading space, which simple site parsers miss.
        val simple = body.isNotEmpty() && !body.first().isWhitespace() && !body.endsWith("\n") &&
            value.none { it < ' ' && it != '\n' && it != '\t' }
        val token = if (simple) {
            val header = if (value.endsWith("\n")) "|" else "|-"
            header + "\n" + body.split('\n').joinToString("\n") { if (it.isEmpty()) "" else indent + it }
        } else quoted(value)
        return Change(old.start, old.end, token + suffix, Kind.STRING to value)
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
