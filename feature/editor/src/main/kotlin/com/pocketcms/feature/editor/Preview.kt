package com.pocketcms.feature.editor

import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import com.pocketcms.domain.content.FieldType
import com.pocketcms.domain.content.ParsedDocument
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer

private fun escape(value: String) =
    value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

private fun markdownToHtml(markdown: String): String {
    val extensions = listOf(TablesExtension.create())
    val parser = Parser.builder().extensions(extensions).build()
    // Repository content is untrusted: raw HTML is shown as text and unsafe links are dropped.
    val renderer = HtmlRenderer.builder().extensions(extensions).escapeHtml(true).sanitizeUrls(true).build()
    return renderer.render(parser.parse(markdown))
}

private fun page(document: ParsedDocument, background: Int, foreground: Int): String {
    fun hex(color: Int) = "#%06x".format(color and 0xFFFFFF)
    val rows = document.fields.filter { it.type != FieldType.GROUP }.joinToString("") {
        val value = if (it.type == FieldType.LIST) it.items.joinToString(", ") else it.value
        "<tr><th>${escape(it.label)}</th><td>${escape(value)}</td></tr>"
    }
    val warning = document.error?.let { "<p><strong>${escape(it)}</strong></p>" }.orEmpty()
    return """<!doctype html><html><head><meta charset="utf-8">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src https:; style-src 'unsafe-inline'">
<meta name="viewport" content="width=device-width, initial-scale=1">
<style>body{background:${hex(background)};color:${hex(foreground)};font-family:sans-serif;padding:8px}
img{max-width:100%}table{border-collapse:collapse;margin-bottom:12px}th,td{border:1px solid #888;padding:4px 8px;text-align:left}
pre{overflow-x:auto}a{color:inherit}</style></head><body>$warning<table>$rows</table>
${markdownToHtml(document.body.orEmpty())}</body></html>"""
}

/** JavaScript stays off and links don't navigate. Images load only over https. */
@Composable
internal fun PreviewPane(document: ParsedDocument, website: String) {
    val background = MaterialTheme.colorScheme.background.toArgb()
    val foreground = MaterialTheme.colorScheme.onSurface.toArgb()
    val html = remember(document, background) { page(document, background, foreground) }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                }
            }
        },
        // The site address as base lets already published images with site paths appear.
        update = { it.loadDataWithBaseURL(website.ifEmpty { null }, html, "text/html", "utf-8", null) },
        onRelease = { it.destroy() },
    )
}
