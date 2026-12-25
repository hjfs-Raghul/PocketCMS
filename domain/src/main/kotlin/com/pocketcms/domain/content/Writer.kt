package com.pocketcms.domain.content

import org.yaml.snakeyaml.DumperOptions
import org.yaml.snakeyaml.Yaml

/** Serialises plain data (maps, lists, strings, numbers, booleans) for new files and new records. */
fun toJson(value: Any?, indent: String = ""): String {
    val inner = "$indent  "
    return when (value) {
        null -> "null"
        is Boolean, is Number -> value.toString()
        is Map<*, *> -> if (value.isEmpty()) "{}" else value.entries.joinToString(",\n", "{\n", "\n$indent}") {
            "$inner${toJson(it.key.toString(), inner)}: ${toJson(it.value, inner)}"
        }
        is List<*> -> if (value.isEmpty()) "[]" else
            value.joinToString(",\n", "[\n", "\n$indent]") { inner + toJson(it, inner) }
        else -> buildString {
            append('"')
            value.toString().forEach { c ->
                when {
                    c == '"' || c == '\\' -> append('\\').append(c)
                    c == '\n' -> append("\\n")
                    c == '\t' -> append("\\t")
                    c < ' ' -> append("\\u%04x".format(c.code))
                    else -> append(c)
                }
            }
            append('"')
        }
    }
}

private fun dump(value: Any): String {
    val options = DumperOptions().apply {
        defaultFlowStyle = DumperOptions.FlowStyle.BLOCK
        isAllowUnicode = true
        width = 100_000
    }
    return Yaml(options).dump(value)
}

private val indicator = Regex("(?m)[|>][0-9][+-]?$")

/**
 * Block YAML. Avoids block headers such as "|2-", which many simple front matter parsers can't read,
 * by writing those values quoted.
 */
fun toYaml(value: Any): String = when (value) {
    is Map<*, *> -> if (value.isEmpty()) "{}\n" else value.entries.joinToString("") { (key, child) ->
        val text = dump(mapOf(key to child))
        if (!indicator.containsMatchIn(text)) text
        else {
            val head = dump(mapOf(key to "x")).removeSuffix("x\n")
            when (child) {
                is String -> head + toJson(child) + "\n"
                else -> head + toJson(child) + "\n"
            }
        }
    }
    is List<*> -> if (value.isEmpty()) "[]\n" else value.joinToString("") { item ->
        val body = if (item is Map<*, *> || item is List<*>) toYaml(item) else dump(listOf(item)).removePrefix("- ")
        "- " + body.trimEnd('\n').replace("\n", "\n  ") + "\n"
    }
    else -> dump(value)
}
