package com.pocketcms.domain.content

/** Editors work with "\n" and no byte order mark; [restore] puts the file's own style back. */
data class TextFormat(val bom: Boolean, val crlf: Boolean) {
    fun normalize(raw: String): String = raw.removePrefix("\uFEFF").replace("\r\n", "\n")

    fun restore(text: String): String {
        val body = if (crlf) text.replace("\n", "\r\n") else text
        return if (bom) "\uFEFF$body" else body
    }

    companion object {
        fun of(raw: String) = TextFormat(raw.startsWith("\uFEFF"), "\r\n" in raw)
    }
}
