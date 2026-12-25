package com.pocketcms.domain.cms

import com.pocketcms.domain.content.Node
import com.pocketcms.domain.content.toJson
import com.pocketcms.domain.content.toYaml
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
    /** Display text per option value, when it differs. */
    val optionLabels: Map<String, String> = emptyMap(),
    /** Shapes a "block" field can take; each is a field whose name identifies it. */
    val blocks: List<CmsField> = emptyList(),
    val blockKey: String = "_block",
    /** Referenced collection, and the template for the stored value. */
    val collection: String? = null,
    val valueTemplate: String = "{path}",
    val dateFormat: String = "",
    val readonly: Boolean = false,
) {
    val isRecord get() = type == "object" || type == "block"
}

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
    val canCreate: Boolean = true,
    val exclude: List<String> = emptyList(),
    val subfolders: Boolean = true,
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
        val options = merged["options"] as? Map<*, *>
        val values = (options?.get("values") as? List<*> ?: merged["values"] as? List<*>).orEmpty()
        val labels = values.filterIsInstance<Map<*, *>>().associate {
            text(it["value"] ?: it["name"]) to text(it["label"] ?: it["value"] ?: it["name"])
        }
        val type = text(merged["type"]).ifEmpty { if (children.isEmpty()) "string" else "object" }
        val list = merged["list"].let { it == true || it is Map<*, *> }
        return CmsField(
            name = name,
            label = text(merged["label"]).ifEmpty { name },
            type = type,
            required = merged["required"] == true,
            list = list || options?.get("multiple") == true,
            options = values.map { if (it is Map<*, *>) text(it["value"] ?: it["name"]) else text(it) },
            default = merged["default"].let { if (it is String || it is Number || it is Boolean) it.toString() else "" },
            fields = children,
            optionLabels = labels,
            blocks = maps(merged["blocks"]).mapNotNull { field(it, depth + 1) },
            blockKey = text(merged["blockKey"]).ifEmpty { "_block" },
            collection = options?.get("collection")?.toString(),
            valueTemplate = options?.get("value")?.toString() ?: "{path}",
            dateFormat = options?.get("format")?.toString().orEmpty(),
            readonly = merged["readonly"] == true,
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
                canCreate = item["operations"] != false && (item["operations"] as? Map<*, *>)?.get("create") != false,
                exclude = (item["exclude"] as? List<*>).orEmpty().map { it.toString() },
                subfolders = item["subfolders"] != false,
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
    if (format == "toml-frontmatter" || format == "json-frontmatter") {
        throw ConfigError("New entries in $format aren't supported yet.")
    }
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

private fun records(value: Any?) = (value as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()

@Suppress("UNCHECKED_CAST")
private fun record(value: Any?) = (value as? Map<String, Any?>).orEmpty()

/** Turns form values (a tree shaped like the fields) into ordered data. */
fun entryData(fields: List<CmsField>, values: Map<String, Any?>): Map<String, Any?> {
    val out = LinkedHashMap<String, Any?>()
    fun missing(field: CmsField): Nothing = throw ConfigError("\"${field.label}\" is required.")
    fun block(field: CmsField, value: Map<*, *>): Map<String, Any?>? {
        val shape = field.blocks.firstOrNull { it.name == value[field.blockKey] } ?: return null
        return mapOf<String, Any?>(field.blockKey to shape.name) + entryData(shape.fields, record(value))
    }
    for (field in fields) {
        val raw = values[field.name]
        val text = raw?.toString().orEmpty()
        when {
            field.type == "block" -> {
                val value: Any? = if (field.list) records(raw).mapNotNull { block(field, it) }
                else block(field, record(raw))
                if (field.required && (value == null || value == emptyList<Any>())) missing(field)
                if (value != null) out[field.name] = value
            }
            field.type == "object" && field.list -> {
                val items = records(raw).map { entryData(field.fields, record(it)) }
                if (field.required && items.isEmpty()) missing(field)
                out[field.name] = items
            }
            field.type == "object" -> out[field.name] = entryData(field.fields, record(raw))
            field.list -> {
                val items = (raw as? List<*>)?.map { it.toString() } ?: text.lines()
                val kept = items.filter { it.isNotBlank() }.map { typed(field, it.trim()) }
                if (field.required && kept.isEmpty()) missing(field)
                out[field.name] = kept
            }
            text.isBlank() && field.type != "boolean" -> {
                if (field.required) missing(field)
                // Kept as an empty value so it can be filled in later.
                out[field.name] = ""
            }
            else -> out[field.name] = typed(field, text)
        }
    }
    return out
}

/** Starting form values: configured defaults, today for dates and a fresh id for uuid fields. */
fun initialValues(fields: List<CmsField>, now: java.util.Date = java.util.Date()): Map<String, Any?> =
    fields.associate { field ->
        field.name to when {
            field.isRecord && field.list -> emptyList<Any>()
            field.type == "object" -> initialValues(field.fields, now)
            field.type == "block" -> emptyMap<String, Any?>()
            field.default.isNotEmpty() -> field.default
            field.type == "uuid" -> java.util.UUID.randomUUID().toString()
            field.type == "date" -> formatDate(field.dateFormat, now)
            else -> ""
        }
    }

private fun formatDate(pattern: String, now: java.util.Date): String = try {
    java.text.SimpleDateFormat(pattern.ifEmpty { "yyyy-MM-dd" }, java.util.Locale.US).format(now)
} catch (e: IllegalArgumentException) {
    java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(now)
}

/** An empty value for a key that is being added to an existing file. */
fun emptyValue(field: CmsField): Any = when {
    field.list -> emptyList<Any>()
    field.type == "object" -> field.fields.associate { it.name to emptyValue(it) }
    field.type == "boolean" -> false
    else -> ""
}

sealed interface EditAction {
    val path: List<Any>
    val field: CmsField?

    /** Add a record to the list at [path], shaped by [fields] (or [field]'s blocks). */
    data class AddItem(override val path: List<Any>, override val field: CmsField?, val fields: List<CmsField>) : EditAction

    /** Add the configured key that the object at [path] doesn't have. */
    data class AddField(override val path: List<Any>, override val field: CmsField) : EditAction
}

/** What the configuration allows adding to a file, at any depth. */
/** [bodyBelow]: the file keeps "body" under its front matter, so it is never a missing key. */
fun editActions(content: CmsContent, root: Node?, bodyBelow: Boolean = false): List<EditAction> {
    val out = mutableListOf<EditAction>()
    fun visit(fields: List<CmsField>, node: Node, path: List<Any>) {
        val entries = (node as? Node.Obj)?.entries?.toMap() ?: return
        for (field in fields) {
            val child = entries[field.name]
            val childPath = path + field.name
            if (child == null) {
                if (bodyBelow && path.isEmpty() && field.name == "body") continue
                out += EditAction.AddField(path, field)
                continue
            }
            if (field.isRecord && field.list) out += EditAction.AddItem(childPath, field, field.fields)
            val shapes = if (child is Node.Arr) child.items.mapIndexed { i, it -> it to childPath + i }
            else listOf(child to childPath)
            if (field.isRecord) shapes.forEach { (item, itemPath) ->
                val inner = if (field.type != "block") field.fields else {
                    val name = ((item as? Node.Obj)?.entries?.toMap()?.get(field.blockKey) as? Node.Scalar)?.text
                    field.blocks.firstOrNull { it.name == name }?.fields.orEmpty()
                }
                visit(inner, item, itemPath)
            }
        }
    }
    if (content.list && root is Node.Arr) {
        out += EditAction.AddItem(emptyList(), null, content.fields)
        root.items.forEachIndexed { i, item -> visit(content.fields, item, listOf(i)) }
    } else if (root != null) visit(content.fields, root, emptyList())
    return out
}

/** Full text of a new file. For Markdown the "body" field goes below the front matter. */
fun newEntrySource(path: String, data: Map<String, Any?>): String = when (path.substringAfterLast('.').lowercase()) {
    "json" -> toJson(data) + "\n"
    "yml", "yaml" -> toYaml(data)
    "md", "mdx" -> {
        val front = data.filterKeys { it != "body" }
        val body = data["body"]?.toString().orEmpty()
        (if (front.isEmpty()) "---\n---\n" else "---\n${toYaml(front)}---\n") + if (body.isEmpty()) "" else "\n$body\n"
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
            val item = "  " + toJson(data, "  ")
            val head = trimmed.removeSuffix("]").trimEnd()
            if (head.isEmpty() || head == "[") "[\n$item\n]\n" else "$head,\n$item\n]\n"
        }
        "yml", "yaml" -> {
            val first = source.lineSequence().firstOrNull { it.isNotBlank() && !it.startsWith("#") && it != "---" }
            when {
                trimmed.isEmpty() || trimmed == "[]" -> toYaml(listOf(data))
                first?.startsWith("-") == true -> source.trimEnd() + "\n" + toYaml(listOf(data))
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

/** Schema of the file at [path], or null when the configuration doesn't cover it. */
fun contentFor(config: CmsConfig, path: String): CmsContent? =
    config.content.firstOrNull { !it.isCollection && it.path == path }
        ?: config.content.filter { it.isCollection && (it.path.isEmpty() || path.startsWith(it.path + "/")) }
            .maxByOrNull { it.path.length }

/** The configured field behind a value path; list positions are ignored. */
fun fieldFor(content: CmsContent, path: List<Any>): CmsField? {
    var fields = content.fields
    var found: CmsField? = null
    for (name in path.filterIsInstance<String>()) {
        found = fields.firstOrNull { it.name == name } ?: return null
        fields = found.fields
    }
    return found
}
