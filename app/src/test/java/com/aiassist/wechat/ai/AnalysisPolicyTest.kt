package com.aiassist.wechat.ai

import org.junit.Assert.*
import org.junit.Test

class AnalysisPolicyTest {
    @Test fun refreshAndReselectingSameImageRememberRecentReplies() {
        val session = ScreenshotSession()
        val images = session.add("first", false, "a")
        session.rememberReplies("a", images, listOf("第一种", "第二种", "第三种"))
        repeat(3) {
            assertEquals(images, session.snapshot("a"))
            assertEquals(images, session.add("first", false, "a"))
            assertEquals(3, session.previousReplies("a").size)
        }
        assertEquals(images, session.add("first", true, "a"))
        assertEquals(3, session.previousReplies("a").size)
    }

    @Test fun replyHistoryIsBoundedAndCopied() {
        val session = ScreenshotSession()
        val images = session.add("first", false, "a")
        val replies = mutableListOf("old1", "old2", "old3")
        session.rememberReplies("a", images, replies)
        replies.clear()
        assertEquals(3, session.previousReplies("a").size)
        repeat(3) { session.rememberReplies("a", images, listOf("batch${it}a", "batch${it}b", "batch${it}c")) }
        assertEquals(9, session.previousReplies("a").size)
        assertFalse(session.previousReplies("a").contains("old1"))
    }

    @Test fun newContextAndProfileClearReplyHistory() {
        val session = ScreenshotSession()
        var images = session.add("first", false, "a")
        session.rememberReplies("a", images, listOf("old"))
        images = session.add("second", true, "a")
        assertTrue(session.previousReplies("a").isEmpty())
        session.rememberReplies("a", images, listOf("second"))
        session.add("new", false, "a")
        assertTrue(session.previousReplies("a").isEmpty())
        session.rememberReplies("a", listOf("new"), listOf("private"))
        assertTrue(session.previousReplies("b").isEmpty())
        assertTrue(session.snapshot("a").isEmpty())
    }

    @Test fun failedOrStaleResponsesDoNotChangeReplyHistory() {
        val session = ScreenshotSession()
        val images = session.add("first", false, "a")
        session.rememberReplies("a", images, listOf("old"))
        session.rememberReplies("a", images, emptyList())
        session.rememberReplies("b", images, listOf("other profile"))
        session.rememberReplies("a", listOf("stale image"), listOf("stale"))
        assertEquals(listOf("old"), session.previousReplies("a"))
        session.clear()
        session.rememberReplies("a", images, listOf("late response"))
        assertTrue(session.previousReplies("a").isEmpty())
    }

    @Test fun regenerationPreservesAllScreenshotsInOrder() {
        val session = ScreenshotSession()
        session.add("first", false, "a")
        session.add("second", true, "a")
        repeat(3) { assertEquals(listOf("first", "second"), session.snapshot("a")) }
    }

    @Test fun duplicateImageDoesNotConsumeAnotherSlot() {
        val session = ScreenshotSession(1)
        session.add("first", false, "a")
        assertEquals(listOf("first"), session.add("first", true, "a"))
    }

    @Test fun imageLimitDoesNotDiscardEarlierContext() {
        val session = ScreenshotSession(2)
        session.add("first", false, "a")
        session.add("second", true, "a")
        assertThrows(IllegalArgumentException::class.java) { session.add("third", true, "a") }
        assertEquals(listOf("first", "second"), session.snapshot("a"))
    }

    @Test fun newRoundReplacesPreviousImages() {
        val session = ScreenshotSession()
        session.add("first", false, "a")
        assertEquals(listOf("new"), session.add("new", false, "a"))
    }

    @Test fun switchingProfileDoesNotExposePreviousImages() {
        val session = ScreenshotSession()
        session.add("private", false, "a")
        assertTrue(session.snapshot("b").isEmpty())
        assertTrue(session.snapshot("a").isEmpty())
    }

    @Test fun appendingForDifferentProfileStartsFresh() {
        val session = ScreenshotSession()
        session.add("private", false, "a")
        assertEquals(listOf("new"), session.add("new", true, "b"))
    }

    @Test fun snapshotCannotMutateSession() {
        val session = ScreenshotSession()
        val snapshot = session.add("first", false, "a")
        session.add("second", true, "a")
        assertEquals(listOf("first"), snapshot)
    }

    @Test fun rejectsEmptyOrOversizedImages() {
        val session = ScreenshotSession()
        assertThrows(IllegalArgumentException::class.java) { session.add("", false, "a") }
        assertThrows(IllegalArgumentException::class.java) { session.add("x".repeat(3_000_001), false, "a") }
    }

    @Test fun permanentFailuresAreNotRetried() {
        listOf(400, 401, 403, 404, 413).forEach { assertFalse(AnalysisPolicy.shouldRetry(it)) }
        listOf(429, 500, 502, 503, 504).forEach { assertTrue(AnalysisPolicy.shouldRetry(it)) }
    }

    @Test fun closedEndpointHasActionableExplanation() {
        assertTrue(AnalysisPolicy.errorMessage(400, "InvalidEndpoint.ClosedEndpoint").contains("接入点已停止"))
        assertTrue(AnalysisPolicy.errorMessage(400, "InvalidEndpoint.ClosedEndpoint").contains("HTTP 400"))
    }

    @Test fun preservesNormalSentenceContainingColon() {
        assertEquals("明天见：记得带伞", AnalysisPolicy.stripReplyPrefix("明天见：记得带伞"))
        assertEquals("好呀，明天见", AnalysisPolicy.stripReplyPrefix("1. 自然承接：好呀，明天见"))
    }

    @Test fun samplingBoundsHugeAndPanoramicImages() {
        listOf(12000 to 12000, 100000 to 500, 1080 to 30000).forEach { (w, h) ->
            val sample = AnalysisPolicy.sampleSize(w, h)
            assertTrue(w.toLong() * h / sample / sample <= 6_000_000)
            assertTrue(maxOf(w, h) / sample <= 4800)
        }
        assertEquals(1, AnalysisPolicy.sampleSize(1080, 2400))
    }

    @Test fun invalidImageDimensionsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { AnalysisPolicy.sampleSize(-1, 100) }
    }
}
