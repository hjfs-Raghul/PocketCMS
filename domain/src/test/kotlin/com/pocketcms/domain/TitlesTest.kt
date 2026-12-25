package com.pocketcms.domain

import com.pocketcms.domain.usecase.prettyName
import org.junit.Assert.assertEquals
import org.junit.Test

class TitlesTest {
    @Test fun turnsFileNamesIntoTitles() {
        assertEquals("My first post" to "2026-12-25", prettyName("content/2026-12-25-my-first_post.md"))
        assertEquals("Kappu suppu" to null, prettyName("kappu-suppu.md"))
        assertEquals(".pages.yml" to null, prettyName(".pages.yml"))
    }
}
