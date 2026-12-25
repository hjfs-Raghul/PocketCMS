package com.pocketcms.domain

import com.pocketcms.domain.usecase.LineKind
import com.pocketcms.domain.usecase.blobSha
import com.pocketcms.domain.usecase.diffLines
import com.pocketcms.domain.usecase.pathProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PublishingTest {
    @Test fun diffShowsChangeWithContext() {
        val old = (1..10).joinToString("\n") { "l$it" }
        val diff = diffLines(old, old.replace("l5", "five"), context = 1)
        assertEquals(
            listOf("SKIPPED …", "SAME l4", "REMOVED l5", "ADDED five", "SAME l6", "SKIPPED …"),
            diff.map { "${it.kind} ${it.text}" },
        )
    }

    @Test fun diffHandlesNewRemovedAndIdentical() {
        assertEquals(listOf(LineKind.ADDED), diffLines("", "a\n").map { it.kind })
        assertEquals(listOf(LineKind.REMOVED), diffLines("a\n", "").map { it.kind })
        assertEquals(emptyList<Any>(), diffLines("a\nb\n", "a\nb\n"))
    }

    @Test fun blobShaMatchesGit() {
        assertEquals("ce013625030ba8dba906f756967f9e9ca394464a", blobSha("hello\n"))
        assertEquals("e69de29bb2d1d6434b8b29ae775ad8c2e48c5391", blobSha(""))
    }

    @Test fun rejectsUnsafePaths() {
        assertNull(pathProblem("content/posts/new.md"))
        for (bad in listOf("", "/a", "a/", "a//b", "../a", "a/./b", ".git/config", "a\\b", " a")) {
            assertNotNull(bad, pathProblem(bad))
        }
    }
}
