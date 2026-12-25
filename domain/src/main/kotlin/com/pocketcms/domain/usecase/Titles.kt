package com.pocketcms.domain.usecase

/** A readable title and optional date from a file name such as "2026-12-25-my-first_post.md". */
fun prettyName(fileName: String): Pair<String, String?> {
    val base = fileName.substringAfterLast('/').let { if (it.startsWith(".")) it else it.substringBeforeLast('.') }
    val match = Regex("(\\d{4}-\\d{2}-\\d{2})[-_](.+)").matchEntire(base)
    val date = match?.groupValues?.get(1)
    val words = (match?.groupValues?.get(2) ?: base).replace('-', ' ').replace('_', ' ').trim()
    return words.ifEmpty { base }.replaceFirstChar { it.uppercase() } to date
}
