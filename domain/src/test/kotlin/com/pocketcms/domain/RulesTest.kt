package com.pocketcms.domain

import com.pocketcms.domain.usecase.isPlausibleClientId
import com.pocketcms.domain.usecase.relativeTime
import com.pocketcms.domain.usecase.resolveSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    @Test fun acceptsGitHubAppClientIds() {
        assertTrue(isPlausibleClientId("Iv1.0123456789abcdef"))
        assertTrue(isPlausibleClientId("Iv23liAbCdEfGhIjKlMn"))
    }

    @Test fun rejectsTokensAndBlanks() {
        assertFalse(isPlausibleClientId(""))
        assertFalse(isPlausibleClientId("ghp_exampleNotARealToken"))
    }

    @Test fun selectionFallsBackWhenProjectRemoved() {
        assertEquals("b", resolveSelection("b", listOf("a", "b")))
        assertEquals("a", resolveSelection("gone", listOf("a")))
        assertNull(resolveSelection("gone", emptyList()))
    }

    @Test fun formatsRelativeTime() {
        assertEquals("Never", relativeTime(null, 0))
        assertEquals("Just now", relativeTime(1_000, 500))
        assertEquals("5 min ago", relativeTime(0, 300_000))
        assertEquals("2 h ago", relativeTime(0, 7_200_000))
        assertEquals("3 d ago", relativeTime(0, 259_200_000))
    }
}
