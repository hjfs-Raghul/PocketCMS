package com.pocketcms.domain

import com.pocketcms.domain.content.ContentEngine
import com.pocketcms.domain.content.FieldType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageListTest {
    private fun add(source: String): String {
        val field = ContentEngine.parse("a.md", source).fields.first { it.path == listOf<Any>("screenshots") }
        assertEquals(FieldType.LIST, field.type)
        assertTrue(field.listEditable)
        val one = ContentEngine.addItem("a.md", source, field.path, "/assets/uploads/a.png")!!
        return ContentEngine.addItem("a.md", one, field.path, "/assets/uploads/b.png")!!
    }

    private fun check(source: String, expected: Int) {
        val field = ContentEngine.parse("a.md", add(source)).fields.first { it.path == listOf<Any>("screenshots") }
        assertEquals(expected, field.items.size)
        assertEquals("/assets/uploads/b.png", field.items.last())
    }

    @Test fun addsToEmptyList() = check("---\ntitle: A\nscreenshots: []\n---\nBody\n", 2)

    @Test fun addsToBlockList() = check("---\nscreenshots:\n  - /x.png\ntitle: A\n---\n", 3)

    @Test fun turnsEmptyValueIntoList() {
        for (empty in listOf("''", "\"\"", "")) {
            val source = "---\nscreenshots: $empty\ntech:\n  - Kotlin\n---\nBody\n"
            val one = ContentEngine.addItem("a.md", source, listOf("screenshots"), "/a.png")!!
            val two = ContentEngine.addItem("a.md", one, listOf("screenshots"), "/b.png")!!
            val fields = ContentEngine.parse("a.md", two).fields
            assertEquals(listOf("/a.png", "/b.png"), fields.first { it.path == listOf<Any>("screenshots") }.items)
            assertEquals(listOf("Kotlin"), fields.first { it.path == listOf<Any>("tech") }.items)
        }
    }

    @Test fun refusesToReplaceText() =
        org.junit.Assert.assertNull(ContentEngine.addItem("a.md", "---\nt: hello\n---\n", listOf("t"), "x"))
}
