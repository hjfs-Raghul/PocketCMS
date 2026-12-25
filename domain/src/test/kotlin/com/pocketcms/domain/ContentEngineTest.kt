package com.pocketcms.domain

import com.pocketcms.domain.content.ContentEngine
import com.pocketcms.domain.content.FieldType
import com.pocketcms.domain.content.formatJson
import com.pocketcms.domain.model.ContentFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ContentEngineTest {
    private val post = """---
# keep this comment 😀
title: Hello   # trailing
draft: true
weight: 3
date: 2026-01-05
custom_unknown: { a: 1 }
tags:
  - one   # first
  - two
---
Body text
"""

    private fun set(source: String, value: String, vararg path: Any, file: String = "a.md") =
        ContentEngine.setValue(file, source, path.toList(), value)

    @Test fun detectsFieldTypes() {
        val doc = ContentEngine.parse("a.md", post)
        assertEquals(ContentFormat.MARKDOWN_FRONT_MATTER, doc.format)
        assertEquals("Body text\n", doc.body)
        val types = doc.fields.associate { it.label to it.type }
        assertEquals(FieldType.BOOLEAN, types["draft"])
        assertEquals(FieldType.NUMBER, types["weight"])
        assertEquals(FieldType.DATE, types["date"])
        assertEquals(FieldType.LIST, types["tags"])
        assertEquals(FieldType.GROUP, types["custom_unknown"])
    }

    @Test fun editChangesOnlyThatValue() {
        assertEquals(post.replace("title: Hello ", "title: Bye "), set(post, "Bye", "title"))
        assertEquals(post.replace("draft: true", "draft: false"), set(post, "false", "draft"))
        assertEquals(post.replace("2026-01-05", "2026-02-01"), set(post, "2026-02-01", "date"))
        assertEquals(post.replace("a: 1", "a: 2"), set(post, "2", "custom_unknown", "a"))
        assertEquals(post.replace("- two", "- 2nd"), set(post, "2nd", "tags", 1))
    }

    @Test fun quotesValuesThatWouldChangeMeaning() {
        for (value in listOf("true", "a: b", "# no", "", " padded ", "line\nbreak", "[x]", "12", "- x", "\"q\"", "é 😀")) {
            val result = set(post, value, "title")
            assertNotNull(value, result)
            assertEquals(value, ContentEngine.parse("a.md", result!!).fields.first { it.label == "title" }.value)
        }
        assertNull(set(post, "abc", "weight"))
    }

    @Test fun listOperationsKeepComments() {
        val tags = listOf<Any>("tags")
        assertEquals(
            post.replace("  - one   # first\n  - two", "  - two\n  - one   # first"),
            ContentEngine.moveItem("a.md", post, tags, 1, 0),
        )
        assertEquals(post.replace("  - two\n", "  - two\n  - three\n"), ContentEngine.addItem("a.md", post, tags, "three"))
        assertEquals(post.replace("  - two\n", ""), ContentEngine.removeItem("a.md", post, tags, 1))
    }

    @Test fun commentBetweenItemsLocksTheList() {
        val yaml = "t:\n  - a\n  # about b\n  - b\n"
        assertEquals(false, ContentEngine.parse("x.yml", yaml).fields.single().listEditable)
        assertNull(ContentEngine.moveItem("x.yml", yaml, listOf("t"), 0, 1))
    }

    @Test fun jsonEditsPreserveLayout() {
        val json = "{\n  \"name\": \"a\",\n  \"n\": 1,\n  \"list\": [\n    \"x\",\n    \"y\"\n  ],\n  \"o\": {\"k\": null}\n}\n"
        assertEquals(json.replace("\"a\"", "\"b \\\"q\\\"\""), set(json, "b \"q\"", "name", file = "a.json"))
        assertEquals(json.replace("\"y\"", "\"y\",\n    \"z\""), ContentEngine.addItem("a.json", json, listOf("list"), "z"))
        assertEquals("{\"l\": []}", ContentEngine.removeItem("a.json", "{\"l\": [1]}", listOf("l"), 0))
        assertEquals("{\"l\": [\"v\"]}", ContentEngine.addItem("a.json", "{\"l\": []}", listOf("l"), "v"))
    }

    @Test fun invalidOrRiskyFilesBlockVisualMode() {
        assertNotNull(ContentEngine.parse("a.json", "{\"a\": 1,}").error)
        assertNotNull(ContentEngine.parse("a.json", "{\"a\": 1, \"a\": 2}").visualBlocked)
        assertNotNull(ContentEngine.parse("a.yml", "a: &x 1\nb: *x\n").visualBlocked)
        assertNotNull(ContentEngine.parse("a.yml", "a: 1\n---\nb: 2\n").visualBlocked)
        assertNotNull(ContentEngine.parse("a.toml", "a = 1").visualBlocked)
    }

    @Test fun blockScalarsAreLongTextAndEmptyValuesAreLocked() {
        val doc = ContentEngine.parse("a.yml", "a: |\n  text\nb:\nc: 1\n")
        assertEquals(listOf(FieldType.LONG_TEXT, FieldType.LOCKED, FieldType.NUMBER), doc.fields.map { it.type })
    }

    @Test fun bodyEditKeepsFrontMatter() {
        assertEquals(post.replace("Body text\n", "New"), ContentEngine.setBody("a.md", post, "New"))
        assertEquals("---\na: 1\n---\nx", ContentEngine.setBody("a.md", "---\na: 1\n---", "x"))
        assertEquals("", ContentEngine.parse("a.md", "---\n---\n").body)
    }

    @Test fun formatsJsonWithoutChangingTokens() {
        assertEquals("{\n  \"a\": [\n    1.50,\n    {}\n  ]\n}\n", formatJson("{\"a\":[1.50,{ }]}"))
    }
}
