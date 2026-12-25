package com.pocketcms.domain.cms

import com.pocketcms.domain.model.Project
import com.pocketcms.domain.model.RepoError
import com.pocketcms.domain.repository.FileRepository

/** The form shown when adding one record to the list [field]. */
fun itemFields(field: CmsField): List<CmsField> =
    if (field.type == "block") listOf(field.copy(list = false, required = true)) else field.fields

fun itemData(field: CmsField, values: Map<String, Any?>): Any {
    val data = entryData(itemFields(field), values)
    return if (field.type == "block") data.getValue(field.name)!! else data
}

/** Top-level and nested object values as dotted keys, for filename templates. */
fun flatten(values: Map<String, Any?>, prefix: String = ""): Map<String, String> = values.entries.flatMap { (key, value) ->
    when (value) {
        is String -> listOf(prefix + key to value)
        is Map<*, *> -> flatten(value.entries.associate { it.key.toString() to it.value }, "$prefix$key.").toList()
        else -> emptyList()
    }
}.toMap()

val CmsField.referenceKey get() = "$collection|$valueTemplate"

/**
 * Stored values offered by reference fields. Only {path} and {name} templates can be listed without
 * reading every entry; other templates are typed by hand.
 */
suspend fun referenceOptions(
    config: CmsConfig,
    fields: List<CmsField>,
    project: Project,
    files: FileRepository,
): Map<String, List<String>> {
    fun all(list: List<CmsField>): List<CmsField> = list.flatMap { listOf(it) + all(it.fields) + all(it.blocks) }
    return all(fields).filter { it.collection != null }.distinctBy { it.referenceKey }.mapNotNull { field ->
        val target = config.content.firstOrNull { it.name == field.collection && it.isCollection } ?: return@mapNotNull null
        if (field.valueTemplate != "{path}" && field.valueTemplate != "{name}") return@mapNotNull null
        try {
            val entries = files.list(project, target.path).filter { !it.isDirectory && it.name !in target.exclude }
            field.referenceKey to entries.map { if (field.valueTemplate == "{name}") it.name else it.path }
        } catch (e: RepoError) {
            null
        }
    }.toMap()
}
