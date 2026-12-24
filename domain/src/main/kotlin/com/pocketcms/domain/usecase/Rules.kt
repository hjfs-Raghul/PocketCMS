package com.pocketcms.domain.usecase

/** A GitHub App client ID is public configuration. This only catches paste mistakes. */
fun isPlausibleClientId(value: String): Boolean =
    Regex("(Iv[0-9]+[.A-Za-z0-9]{8,40})").matches(value)

/** Falls back to the first project if the remembered one no longer exists. */
fun resolveSelection(selectedId: String?, ids: List<String>): String? =
    selectedId?.takeIf { it in ids } ?: ids.firstOrNull()

fun relativeTime(then: Long?, now: Long): String {
    if (then == null) return "Never"
    val minutes = ((now - then) / 60_000).coerceAtLeast(0)
    return when {
        minutes < 1 -> "Just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 1_440 -> "${minutes / 60} h ago"
        else -> "${minutes / 1_440} d ago"
    }
}
