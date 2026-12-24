package com.pocketcms.domain.content

import java.io.StringReader
import org.yaml.snakeyaml.DumperOptions
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.error.YAMLException
import org.yaml.snakeyaml.nodes.MappingNode
import org.yaml.snakeyaml.nodes.ScalarNode
import org.yaml.snakeyaml.nodes.SequenceNode
import org.yaml.snakeyaml.nodes.Tag
import org.yaml.snakeyaml.nodes.Node as YamlNode

enum class Kind { STRING, BOOLEAN, NUMBER, DATE, NULL }

enum class Quote { PLAIN, SINGLE, DOUBLE, BLOCK }

/** Parsed value with its position, so edits can replace only the characters that change. */
sealed class Node {
    abstract val start: Int
    abstract val end: Int

    data class Scalar(
        override val start: Int,
        override val end: Int,
        val text: String,
        val kind: Kind,
        val quote: Quote,
    ) : Node()

    data class Obj(override val start: Int, override val end: Int, val entries: List<Pair<String, Node>>) : Node()

    data class Arr(override val start: Int, override val end: Int, val items: List<Node>, val flow: Boolean) : Node()
}

class ParseError(message: String) : Exception(message)

/** Position-free form, used to prove an edit changed only what it meant to. */
internal fun Node.plain(): Any = when (this) {
    is Node.Scalar -> kind to text
    is Node.Obj -> entries.map { it.first to it.second.plain() }
    is Node.Arr -> items.map { it.plain() }
}

internal fun parseYaml(text: String): Node? {
    val root: YamlNode = try {
        Yaml(LoaderOptions()).compose(StringReader(text)) ?: return null
    } catch (e: YAMLException) {
        throw ParseError(e.message?.lineSequence()?.take(3)?.joinToString(" ") ?: "Invalid YAML")
    }
    val seen = java.util.IdentityHashMap<YamlNode, Boolean>()
    // SnakeYAML counts code points; Kotlin strings count UTF-16 units.
    fun at(index: Int) = text.offsetByCodePoints(0, index)

    fun convert(node: YamlNode): Node {
        if (node.anchor != null || seen.put(node, true) != null) {
            throw ParseError("This file uses YAML anchors or aliases.")
        }
        val start = at(node.startMark.index)
        val end = at(node.endMark.index)
        return when (node) {
            is ScalarNode -> Node.Scalar(
                start, end, node.value,
                when (node.tag) {
                    Tag.BOOL -> Kind.BOOLEAN
                    Tag.INT, Tag.FLOAT -> Kind.NUMBER
                    Tag.NULL -> Kind.NULL
                    Tag.TIMESTAMP -> Kind.DATE
                    else -> Kind.STRING
                },
                when (node.scalarStyle) {
                    DumperOptions.ScalarStyle.SINGLE_QUOTED -> Quote.SINGLE
                    DumperOptions.ScalarStyle.DOUBLE_QUOTED -> Quote.DOUBLE
                    DumperOptions.ScalarStyle.LITERAL, DumperOptions.ScalarStyle.FOLDED -> Quote.BLOCK
                    else -> Quote.PLAIN
                },
            )
            is MappingNode -> {
                val entries = node.value.map { tuple ->
                    val key = tuple.keyNode as? ScalarNode ?: throw ParseError("This file uses complex YAML keys.")
                    key.value to convert(tuple.valueNode)
                }
                if (entries.map { it.first }.distinct().size != entries.size) throw ParseError("Duplicate keys.")
                Node.Obj(start, end, entries)
            }
            is SequenceNode -> Node.Arr(
                start, end, node.value.map(::convert), node.flowStyle == DumperOptions.FlowStyle.FLOW,
            )
            else -> throw ParseError("Unsupported YAML structure.")
        }
    }
    return convert(root)
}

internal fun parseJson(text: String): Node = JsonReader(text).document()

private class JsonReader(private val s: String) {
    private var i = 0
    private var depth = 0
    private val number = Regex("-?(0|[1-9]\\d*)(\\.\\d+)?([eE][+-]?\\d+)?")

    fun document(): Node {
        val node = value()
        space()
        if (i != s.length) fail("Unexpected content after the JSON value")
        return node
    }

    private fun fail(message: String): Nothing =
        throw ParseError("$message (line ${s.take(i).count { it == '\n' } + 1}).")

    private fun space() { while (i < s.length && s[i] in " \t\r\n") i++ }

    private fun expect(c: Char) {
        space()
        if (i >= s.length || s[i] != c) fail("Expected '$c'")
        i++
    }

    private fun closes(c: Char): Boolean {
        space()
        if (i < s.length && s[i] == c) { i++; return true }
        return false
    }

    private fun value(): Node {
        space()
        val start = i
        if (i >= s.length) fail("Unexpected end of file")
        if (++depth > 100) fail("JSON is nested too deeply")
        val node = when (s[i]) {
            '{' -> {
                i++
                val entries = mutableListOf<Pair<String, Node>>()
                if (!closes('}')) while (true) {
                    space()
                    val key = string()
                    expect(':')
                    entries += key to value()
                    if (closes('}')) break
                    expect(',')
                }
                if (entries.map { it.first }.distinct().size != entries.size) fail("Duplicate keys")
                Node.Obj(start, i, entries)
            }
            '[' -> {
                i++
                val items = mutableListOf<Node>()
                if (!closes(']')) while (true) {
                    items += value()
                    if (closes(']')) break
                    expect(',')
                }
                Node.Arr(start, i, items, true)
            }
            '"' -> {
                val text = string()
                Node.Scalar(start, i, text, Kind.STRING, Quote.DOUBLE)
            }
            else -> {
                while (i < s.length && s[i] !in ",]} \t\r\n") i++
                val token = s.substring(start, i)
                val kind = when {
                    token == "true" || token == "false" -> Kind.BOOLEAN
                    token == "null" -> Kind.NULL
                    number.matches(token) -> Kind.NUMBER
                    else -> fail("Invalid value")
                }
                Node.Scalar(start, i, token, kind, Quote.PLAIN)
            }
        }
        depth--
        return node
    }

    private fun string(): String {
        if (i >= s.length || s[i] != '"') fail("Expected a quoted string")
        i++
        val out = StringBuilder()
        while (i < s.length) {
            val c = s[i++]
            when {
                c == '"' -> return out.toString()
                c < ' ' -> fail("Line break or control character inside a string")
                c != '\\' -> out.append(c)
                else -> {
                    if (i >= s.length) fail("Unfinished escape")
                    when (val e = s[i++]) {
                        '"', '\\', '/' -> out.append(e)
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            val code = s.substring(i, minOf(i + 4, s.length)).toIntOrNull(16)
                            if (code == null || i + 4 > s.length) fail("Invalid \\u escape")
                            out.append(code.toChar())
                            i += 4
                        }
                        else -> fail("Invalid escape")
                    }
                }
            }
        }
        fail("Unterminated string")
    }
}

/** Re-indents JSON by moving whitespace only; every token is copied exactly. */
fun formatJson(text: String): String {
    parseJson(text)
    val out = StringBuilder()
    var indent = 0
    var inString = false
    var escaped = false
    fun newline() { out.append('\n').append("  ".repeat(indent)) }
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (inString) {
            out.append(c)
            if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') inString = false
        } else when (c) {
            '"' -> { inString = true; out.append(c) }
            '{', '[' -> {
                var j = i + 1
                while (text[j] in " \t\r\n") j++
                if (text[j] == '}' || text[j] == ']') { out.append(c).append(text[j]); i = j }
                else { out.append(c); indent++; newline() }
            }
            '}', ']' -> { indent--; newline(); out.append(c) }
            ',' -> { out.append(c); newline() }
            ':' -> out.append(": ")
            ' ', '\t', '\r', '\n' -> Unit
            else -> out.append(c)
        }
        i++
    }
    return out.append('\n').toString()
}
