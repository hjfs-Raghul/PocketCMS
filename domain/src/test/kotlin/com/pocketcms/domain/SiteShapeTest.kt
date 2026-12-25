package com.pocketcms.domain

import com.pocketcms.domain.cms.newEntrySource
import com.pocketcms.domain.content.ContentEngine
import com.pocketcms.domain.content.FieldType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteShapeTest {
    private val note = "---\ntitle: A\ncss: |-\n  .a {\n    x: 1;\n  }\njourney: >-\n  one\n  two\norder: 2\n---\nBody\n"

    @Test fun blockTextIsEditableAndNeighboursSurvive() {
        val fields = ContentEngine.parse("n.md", note).fields
        assertEquals(FieldType.LONG_TEXT, fields.first { it.path == listOf("css") }.type)
        val css = ContentEngine.setValue("n.md", note, listOf("css"), ".b {\n  y: 2;\n}")!!
        assertEquals(note.replace(".a {\n    x: 1;\n  }", ".b {\n    y: 2;\n  }"), css)
        val journey = ContentEngine.setValue("n.md", note, listOf("journey"), "three")!!
        assertTrue(journey.contains("journey: |-\n  three\norder: 2"))
        val indented = ContentEngine.setValue("n.md", note, listOf("css"), "  lead")!!
        assertTrue(indented.contains("css: \"  lead\"\njourney"))
    }

    @Test fun indentedCodeInNewEntriesAvoidsIndentIndicators() {
        val text = newEntrySource("a.md", mapOf("html" to "  <p>\n  </p>"))
        assertFalse(text.contains("|2"))
        assertTrue(text.contains("html: \"  <p>\\n  </p>\""))
    }

}
