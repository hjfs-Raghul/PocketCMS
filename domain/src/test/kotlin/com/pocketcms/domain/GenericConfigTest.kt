package com.pocketcms.domain

import com.pocketcms.domain.cms.EditAction
import com.pocketcms.domain.cms.editActions
import com.pocketcms.domain.cms.entryData
import com.pocketcms.domain.cms.initialValues
import com.pocketcms.domain.cms.newEntrySource
import com.pocketcms.domain.cms.parsePagesConfig
import com.pocketcms.domain.content.ContentEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GenericConfigTest {
    private val config = parsePagesConfig(
        """
components:
  seo: { type: object, fields: [ { name: title } ] }
content:
  - name: tools
    type: group
    items:
      - name: page
        type: file
        path: data/page.yml
        fields:
          - { name: seo, component: seo }
          - { name: state, type: select, options: { values: [ { value: d, label: Draft } ], multiple: true } }
          - { name: author, type: reference, options: { collection: people } }
          - name: sections
            type: block
            list: true
            blockKey: type
            blocks:
              - name: hero
                fields: [ { name: heading }, { name: links, type: object, list: true, fields: [ { name: url } ] } ]
""",
    )
    private val page = config.content.single()

    @Test fun readsGroupsComponentsSelectsReferencesAndBlocks() {
        val (seo, state, author, sections) = page.fields
        assertEquals("object", seo.type)
        assertTrue(state.list)
        assertEquals("Draft", state.optionLabels["d"])
        assertEquals("people", author.collection)
        assertEquals("type", sections.blockKey)
        assertEquals("links", sections.blocks.single().fields[1].name)
    }

    @Test fun buildsNestedEntriesAndAddsAtAnyDepth() {
        val values = initialValues(page.fields) + mapOf(
            "seo" to mapOf("title" to "T"),
            "sections" to listOf(mapOf("type" to "hero", "heading" to "H", "links" to listOf(mapOf("url" to "a")))),
        )
        val source = newEntrySource("data/page.yml", entryData(page.fields, values))
        val add = editActions(page, ContentEngine.tree("page.yml", source)).filterIsInstance<EditAction.AddItem>()
        assertEquals(listOf(listOf("sections"), listOf("sections", 0, "links")), add.map { it.path })
        val more = ContentEngine.appendRecord("page.yml", source, add[1].path, mapOf("url" to "b"))
        assertNotNull(more)
        assertNotNull(ContentEngine.removeRecord("page.yml", more!!, add[1].path, 0))
    }

    private fun roundTrip(path: String, source: String, list: List<Any>) {
        val added = ContentEngine.appendRecord(path, source, list, mapOf("id" to "new", "tags" to listOf("t")))
        assertNotNull("append to $source", added)
        val count = added!!.split("id").size - 1
        for (index in 0 until count) {
            assertNotNull("remove $index from $added", ContentEngine.removeRecord(path, added, list, index))
        }
    }

    @Test fun recordsCanBeAddedAndRemovedInEveryLayout() {
        roundTrip("a.json", "{\n  \"l\": [\n    { \"id\": 1 }\n  ],\n  \"z\": 1\n}\n", listOf("l"))
        roundTrip("a.json", "{\"l\": []}", listOf("l"))
        roundTrip("a.yml", "l:\n  - id: 1\n    n: 2\n  - id: 3\nz: 1\n", listOf("l"))
        roundTrip("a.yml", "l:\n- id: 1\n# note\nz: 1\n", listOf("l"))
        roundTrip("a.yml", "l: []\nz: 1\n", listOf("l"))
        roundTrip("a.yml", "l: ''\nz: 1\n", listOf("l"))
        roundTrip("a.yml", "l: [ {id: 1} ]\n", listOf("l"))
        roundTrip("a.md", "---\nl:\n  - id: 1\n---\nBody\n", listOf("l"))
        roundTrip("a.yml", "- id: 1\n", emptyList())
    }

    @Test fun missingKeysCanBeAdded() {
        assertEquals("a: 1\nb: ''\n", ContentEngine.addKey("a.yml", "a: 1\n", emptyList(), "b", ""))
        assertEquals("---\na: 1\nb: []\n---\nx", ContentEngine.addKey("a.md", "---\na: 1\n---\nx", emptyList(), "b", emptyList<Any>()))
        assertEquals("---\nb: ''\n---\n", ContentEngine.addKey("a.md", "---\n---\n", emptyList(), "b", ""))
        assertEquals("{\n  \"a\": 1,\n  \"b\": false\n}\n", ContentEngine.addKey("a.json", "{\n  \"a\": 1\n}\n", emptyList(), "b", false))
        assertNotNull(ContentEngine.addKey("a.yml", "l:\n  - id: 1\n", listOf("l", 0), "n", "v"))
    }
}
