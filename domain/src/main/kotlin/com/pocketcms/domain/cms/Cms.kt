package com.pocketcms.domain.cms

import org.yaml.snakeyaml.DumperOptions
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import org.yaml.snakeyaml.error.YAMLException

data class CmsField(
    val name: String,
    val label: String,
    val type: String,
    val required: Boolean = false,
    val list: Boolean = false,
    val options: List<String> = emptyList(),
    val default: String = "",
    val fields: List<CmsField> = emptyList(),
)

data class CmsContent(
    val name: String,
    val label: String,
    val isCollection: Boolean,
    /** Folder for a collection, file for a single file. */
    val path: String,
    val filename: String?,
    val format: String?,
    val list: Boolean,
    val primary: String?,
    val fields: List<CmsField>,
)

data class CmsMedia(val name: String, val input: String, val output: String)

data class CmsConfig(val content: List<CmsContent>, val media: List<CmsMedia>)

class ConfigError(message: String) : Exception(message)

/** Reads the parts of .pages.yml the app uses. The file is untrusted input: only plain data is loaded. */
fun parsePagesConfig(source: String): CmsConfig {
    val root = try {
        Yaml(SafeConstructor(LoaderOptions())).load<Any?>(source)
    } catch (e: YAMLException) {
        throw ConfigError(".pages.yml is not valid YAML.")
    } as? Map<*, *> ?: throw ConfigError(".pages.yml is empty or not a mapping.")
    val components = root["components"] as? Map<*, *> ?: emptyMap<Any, Any>()

    fun text(value: Any?) = value?.toString().orEmpty()
    fun maps(value: Any?) = (value as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()

    fun field(raw: Map<*, *>, depth: Int): CmsField? {
        if (depth > 6) return null
        val base = components[raw["component"]] as? Map<*, *> ?: emptyMap<Any, Any>()
        val merged = base + raw
        val name = text(merged["name"]).ifEmpty { return null }
        if (merged["hidden"] == true) return null
        val children = maps(merged["fields"]).mapNotNull { field(it, depth + 1) }
        val values = (merged["options"] as? Map<*, *>)?.get("values") as? List<*>
        return CmsField(
            name = name,
            label = text(merged["label"]).ifEmpty { name },
            type = text(merged["type"]).ifEmpty { if (children.isEmpty()) "string" else "object" },
            required = merged["required"] == true,
            list = merged["list"].let { it == true || it is Map<*, *> },
            options = values.orEmpty().map { if (it is Map<*, *>) text(it["value"] ?: it["name"]) else text(it) },
            default = merged["default"].let { if (it is String || it is Number || it is Boolean) it.toString() else "" },
            fields = children,
        )
    }

    fun entries(list: Any?, depth: Int): List<CmsContent> = maps(list).flatMap { item ->
        if (item["type"] == "group") return@flatMap if (depth > 4) emptyList() else entries(item["items"], depth + 1)
        val name = text(item["name"])
        val path = text(item["path"]).trim('/')
        if (name.isEmpty() || (path.isEmpty() && item["type"] != "collection")) return@flatMap emptyList()
        val view = item["view"] as? Map<*, *>
        val filename = item["filename"].let { if (it is Map<*, *>) it["template"] else it }
        listOf(
            CmsContent(
                name = name,
                label = text(item["label"]).ifEmpty { name },
                isCollection = item["type"] == "collection",
                path = path,
                filename = filename?.toString(),
                format = item["format"]?.toString(),
                list = item["list"].let { it == true || it is Map<*, *> },
                primary = view?.get("primary")?.toString(),
                fields = maps(item["fields"]).mapNotNull { field(it, 0) },
            ),
        )
    }

    fun library(raw: Any?, index: Int): CmsMedia? = when (raw) {
        is String -> raw.trim('/').let { CmsMedia("media", it, "/$it") }
        is Map<*, *> -> {
            val input = text(raw["input"]).trim('/')
            if (input.isEmpty()) null
            else CmsMedia(
                text(raw["name"]).ifEmpty { "media${index + 1}" },
                input,
                raw["output"]?.toString()?.trimEnd('/') ?: "/$input",
            )
        }
        else -> null
    }
    val media = when (val m = root["media"]) {
        is List<*> -> m.mapIndexedNotNull { i, it -> library(it, i) }
        else -> listOfNotNull(library(m, 0))
    }
    return CmsConfig(entries(root["content"], 0), media)
}

/** The path a page should use for a file stored at [repoPath]; differs from the repository path. */
fun publicPath(repoPath: String, media: List<CmsMedia>): String {
    val library = media.firstOrNull { repoPath.startsWith(it.input + "/") } ?: return "/$repoPath"
    return library.output + repoPath.removePrefix(library.input)
}

fun slugify(value: String): String =
    value.lowercase().replace(Regex("[^\\p{L}\\p{M}\\p{N}]+"), "-").trim('-')

private val token = Regex("\\{\\{?\\s*([A-Za-z0-9_.-]+)\\s*\\}?\\}")

/** Builds the repository path for a new entry; throws [ConfigError] if a needed value is empty. */
fun entryPath(content: CmsContent, values: Map<String, String>, date: String, time: String): String {
    val format = content.format.orEmpty()
    val extension = when (format) {
        "json", "toml" -> format
        "yaml" -> "yml"
        else -> "md"
    }
    val template = content.filename ?: "{year}-{month}-{day}-{primary}.$extension"
    val primary = listOfNotNull(content.primary, "title", "name", "label").firstOrNull { !values[it].isNullOrBlank() }
        ?: content.fields.firstOrNull { it.type in listOf("string", "text", "date", "number") }?.name
    val (year, month, day) = date.split("-")
    val (hour, minute, second) = time.split(":")
    val name = token.replace(template) { match ->
        val key = match.groupValues[1].removePrefix("fields.")
        val value = when (key) {
            "year" -> year
            "month" -> month
            "day" -> day
            "hour" -> hour
            "minute" -> minute
            "second" -> second
            "primary", "slug" -> slugify(values[key] ?: values[primary].orEmpty())
            else -> slugify(values[key].orEmpty())
        }
        value.ifEmpty { throw ConfigError("Fill in \"${if (key == "primary") primary ?: key else key}\" first.") }
    }.trimStart('/')
    return if (content.path.isEmpty()) name else "${content.path}/$name"
}

private fun typed(field: CmsField, raw: String): Any? = when (field.type) {
    "boolean" -> raw == "true"
    "number" -> raw.toLongOrNull() ?: raw.toDoubleOrNull()
        ?: throw ConfigError("\"${field.label}\" needs a number.")
    else -> raw
}

/** Turns form values (keys are dotted field names) into ordered data. */
fun entryData(fields: List<CmsField>, values: Map<String, String>, prefix: String = ""): Map<String, Any?> {
    val out = LinkedHashMap<String, Any?>()
    for (field in fields) {
        val key = prefix + field.name
        val raw = values[key].orEmpty()
        when {
            field.type == "object" && !field.list -> out[field.name] = entryData(field.fields, values, "$key.")
            field.type == "object" || field.type == "block" -> if (field.list) out[field.name] = emptyList<Any>()
            field.list -> out[field.name] = raw.lines().filter { it.isNotBlank() }.map { typed(field, it.trim()) }
            raw.isBlank() && field.type != "boolean" -> {
                if (field.required) throw ConfigError("\"${field.label}\" is required.")
            }
            else -> out[field.name] = typed(field, raw)
        }
    }
    return out
}

private fun yaml(data: Any): String {
    val options = DumperOptions().apply {
        defaultFlowStyle = DumperOptions.FlowStyle.BLOCK
        isAllowUnicode = true
        width = 4000
    }
    return Yaml(options).dump(data)
}

private fun json(value: Any?, indent: String): String {
    val inner = "$indent  "
    return when (value) {
        null -> "null"
        is Boolean, is Number -> value.toString()
        is Map<*, *> -> if (value.isEmpty()) "{}" else value.entries.joinToString(",\n", "{\n", "\n$indent}") {
            "$inner${json(it.key.toString(), inner)}: ${json(it.value, inner)}"
        }
        is List<*> -> if (value.isEmpty()) "[]" else
            value.joinToString(",\n", "[\n", "\n$indent]") { inner + json(it, inner) }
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

/** Full text of a new file. For Markdown the "body" field goes below the front matter. */
fun newEntrySource(path: String, data: Map<String, Any?>): String = when (path.substringAfterLast('.').lowercase()) {
    "json" -> json(data, "") + "\n"
    "yml", "yaml" -> yaml(data)
    "md", "mdx" -> {
        val front = data.filterKeys { it != "body" }
        val body = data["body"]?.toString().orEmpty()
        (if (front.isEmpty()) "---\n---\n" else "---\n${yaml(front)}---\n") + if (body.isEmpty()) "" else "\n$body\n"
    }
    else -> data["body"]?.toString() ?: throw ConfigError("New entries in this file format aren't supported.")
}

/** Appends one record to a file whose whole content is a JSON array or a YAML block list. */
fun appendEntry(path: String, source: String, data: Map<String, Any?>): String {
    val trimmed = source.trim()
    return when (path.substringAfterLast('.').lowercase()) {
        "json" -> {
            if (trimmed.isNotEmpty() && !(trimmed.startsWith("[") && trimmed.endsWith("]"))) {
                throw ConfigError("This file isn't a list.")
            }
            val item = "  " + json(data, "  ")
            val head = trimmed.removeSuffix("]").trimEnd()
            if (head.isEmpty() || head == "[") "[\n$item\n]\n" else "$head,\n$item\n]\n"
        }
        "yml", "yaml" -> {
            val first = source.lineSequence().firstOrNull { it.isNotBlank() && !it.startsWith("#") && it != "---" }
            when {
                trimmed.isEmpty() || trimmed == "[]" -> yaml(listOf(data))
                first?.startsWith("-") == true -> source.trimEnd() + "\n" + yaml(listOf(data))
                else -> throw ConfigError("This file isn't a block list. Add the entry in Source mode.")
            }
        }
        else -> throw ConfigError("Entries can be added to JSON and YAML lists only.")
    }
}

val STARTER_CONFIG = """media:
  input: images
  output: /images
content:
  - name: posts
    label: Posts
    type: collection
    path: content/posts
    fields:
      - name: title
        label: Title
        type: string
        required: true
      - name: date
        label: Date
        type: date
      - name: body
        label: Body
        type: rich-text
"""
