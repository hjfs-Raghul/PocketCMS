package com.pocketcms.domain

import com.pocketcms.domain.cms.ConfigError
import com.pocketcms.domain.cms.STARTER_CONFIG
import com.pocketcms.domain.cms.appendEntry
import com.pocketcms.domain.cms.entryData
import com.pocketcms.domain.cms.entryPath
import com.pocketcms.domain.cms.newEntrySource
import com.pocketcms.domain.cms.parsePagesConfig
import com.pocketcms.domain.cms.publicPath
import com.pocketcms.domain.content.ContentEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CmsTest {
    private val config = parsePagesConfig(STARTER_CONFIG)
    private val posts = config.content.single()

    @Test fun readsCollectionsAndMedia() {
        assertEquals("content/posts", posts.path)
        assertEquals(listOf("title", "date", "body"), posts.fields.map { it.name })
        assertEquals("/images/a.png", publicPath("images/a.png", config.media))
        assertEquals("/docs/a.pdf", publicPath("docs/a.pdf", config.media))
    }

    @Test fun createsEntryThatTheEditorCanRead() {
        val values = mapOf("title" to "Hello: World!", "date" to "2026-12-25", "body" to "Hi")
        val path = entryPath(posts, values, "2026-12-25", "10:00:00")
        assertEquals("content/posts/2026-12-25-hello-world.md", path)
        val source = newEntrySource(path, entryData(posts.fields, values))
        val doc = ContentEngine.parse(path, source)
        assertEquals("Hello: World!", doc.fields.first { it.label == "title" }.value)
        assertEquals("2026-12-25", doc.fields.first { it.label == "date" }.value)
        assertEquals("\nHi\n", doc.body)
    }

    @Test fun requiredFieldsAreEnforced() {
        assertThrows(ConfigError::class.java) { entryData(posts.fields, emptyMap()) }
        assertThrows(ConfigError::class.java) { entryPath(posts, emptyMap(), "2026-12-25", "10:00:00") }
    }

    @Test fun appendsToLists() {
        val data = mapOf<String, Any?>("n" to "b")
        assertEquals("[\n  {\"n\": \"a\"},\n  {\n    \"n\": \"b\"\n  }\n]\n", appendEntry("a.json", "[\n  {\"n\": \"a\"}\n]\n", data))
        assertEquals("[\n  {\n    \"n\": \"b\"\n  }\n]\n", appendEntry("a.json", "[]", data))
        assertEquals("# c\n- n: a\n- n: b\n", appendEntry("a.yml", "# c\n- n: a\n", data))
        assertThrows(ConfigError::class.java) { appendEntry("a.json", "{}", data) }
    }
}
