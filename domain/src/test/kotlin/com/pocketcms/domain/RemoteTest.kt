package com.pocketcms.domain

import com.pocketcms.domain.model.RepoEntry
import com.pocketcms.domain.usecase.PollStep
import com.pocketcms.domain.usecase.decodeText
import com.pocketcms.domain.usecase.encodePath
import com.pocketcms.domain.usecase.parentPath
import com.pocketcms.domain.usecase.pollStep
import com.pocketcms.domain.usecase.sortEntries
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteTest {
    @Test fun devicePolling() {
        assertEquals(PollStep.Wait(5), pollStep("authorization_pending", 5))
        assertEquals(PollStep.Wait(10), pollStep("slow_down", 5))
        assertTrue(pollStep("access_denied", 5) is PollStep.Stop)
    }

    @Test fun encodesEachSegment() {
        assertEquals("my%20posts/a%23b%3F.md", encodePath("my posts/a#b?.md"))
        assertEquals("", parentPath("README.md"))
        assertEquals("a/b", parentPath("a/b/c.md"))
    }

    @Test fun foldersComeFirst() {
        val sorted = sortEntries(listOf(RepoEntry("b.md", false, 1), RepoEntry("z", true, 0), RepoEntry("A.md", false, 1)))
        assertEquals(listOf("z", "A.md", "b.md"), sorted.map { it.name })
    }

    @Test fun decodesTextAndRejectsBinary() {
        val wrapped = Base64.getMimeEncoder().encodeToString("héllo\n".repeat(30).toByteArray())
        assertEquals("héllo\n".repeat(30), decodeText(wrapped))
        assertNull(decodeText(Base64.getEncoder().encodeToString(byteArrayOf(1, 0, 2))))
        assertNull(decodeText(Base64.getEncoder().encodeToString(byteArrayOf(0xC3.toByte(), 0x28))))
    }
}
