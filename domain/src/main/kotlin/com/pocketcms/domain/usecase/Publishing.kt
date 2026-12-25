package com.pocketcms.domain.usecase

import java.security.MessageDigest

enum class LineKind { SAME, ADDED, REMOVED, SKIPPED }

data class DiffLine(val kind: LineKind, val text: String)

private const val MAX_CELLS = 4_000_000L

/** Line diff that keeps [context] unchanged lines around each change. */
fun diffLines(old: String, new: String, context: Int = 3): List<DiffLine> {
    val a = if (old.isEmpty()) emptyList() else old.removeSuffix("\n").split("\n")
    val b = if (new.isEmpty()) emptyList() else new.removeSuffix("\n").split("\n")
    var head = 0
    while (head < a.size && head < b.size && a[head] == b[head]) head++
    var tail = 0
    while (tail < a.size - head && tail < b.size - head && a[a.size - 1 - tail] == b[b.size - 1 - tail]) tail++
    val x = a.subList(head, a.size - tail)
    val y = b.subList(head, b.size - tail)

    val all = mutableListOf<DiffLine>()
    a.subList(0, head).forEach { all += DiffLine(LineKind.SAME, it) }
    if (x.size.toLong() * y.size > MAX_CELLS) {
        x.forEach { all += DiffLine(LineKind.REMOVED, it) }
        y.forEach { all += DiffLine(LineKind.ADDED, it) }
    } else {
        // Longest common subsequence, filled from the end so it can be walked forwards.
        val length = Array(x.size + 1) { IntArray(y.size + 1) }
        for (i in x.indices.reversed()) for (j in y.indices.reversed()) {
            length[i][j] = if (x[i] == y[j]) length[i + 1][j + 1] + 1 else maxOf(length[i + 1][j], length[i][j + 1])
        }
        var i = 0
        var j = 0
        while (i < x.size || j < y.size) {
            if (i < x.size && j < y.size && x[i] == y[j]) {
                all += DiffLine(LineKind.SAME, x[i]); i++; j++
            } else if (i < x.size && (j == y.size || length[i + 1][j] >= length[i][j + 1])) {
                all += DiffLine(LineKind.REMOVED, x[i]); i++
            } else {
                all += DiffLine(LineKind.ADDED, y[j]); j++
            }
        }
    }
    a.subList(a.size - tail, a.size).forEach { all += DiffLine(LineKind.SAME, it) }

    val keep = BooleanArray(all.size)
    all.forEachIndexed { i, line ->
        if (line.kind != LineKind.SAME) {
            for (k in maxOf(0, i - context)..minOf(all.lastIndex, i + context)) keep[k] = true
        }
    }
    val result = mutableListOf<DiffLine>()
    all.forEachIndexed { i, line ->
        if (keep[i]) result += line
        else if (i == 0 || keep[i - 1]) result += DiffLine(LineKind.SKIPPED, "…")
    }
    return if (all.all { it.kind == LineKind.SAME }) emptyList() else result
}

/** The id Git gives a file with this content; lets a retry recognise an already published change. */
fun blobSha(content: String): String = blobSha(content.toByteArray())

/** Returns why a repository path can't be used, or null when it is fine. */
fun pathProblem(path: String): String? {
    val parts = path.split('/')
    return when {
        path.isBlank() -> "Enter a file name."
        parts.any { it.isEmpty() } -> "Remove the extra slash."
        parts.any { it == "." || it == ".." } -> "\".\" and \"..\" are not allowed."
        parts.any { it.equals(".git", ignoreCase = true) } -> "The .git folder can't be changed."
        path.any { it < ' ' || it == '\\' } -> "The name contains a character that isn't allowed."
        parts.any { it != it.trim() } -> "Remove the spaces around the name."
        else -> null
    }
}

fun defaultCommitMessage(paths: List<String>): String =
    if (paths.size == 1) "Update ${paths[0]}" else "Update ${paths.size} files"

fun blobSha(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-1")
    digest.update("blob ${bytes.size}\u0000".toByteArray())
    return digest.digest(bytes).joinToString("") { "%02x".format(it) }
}
