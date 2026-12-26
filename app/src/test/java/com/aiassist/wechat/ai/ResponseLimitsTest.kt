package com.aiassist.wechat.ai

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class ResponseLimitsTest {
    @Test fun readsUtf8AndExactByteLimit() {
        val bytes = "周末见".toByteArray(Charsets.UTF_8)
        assertEquals("周末见", ResponseLimits.read(ByteArrayInputStream(bytes), bytes.size))
    }
    @Test fun rejectsOversizedResponseWithoutReadingEverything() {
        val input = ByteArrayInputStream(ByteArray(200))
        assertThrows(ResponseTooLargeException::class.java) { ResponseLimits.read(input, 10) }
        assertEquals(189, input.available())
    }
    @Test fun emptyResponseIsStillEmpty() {
        assertEquals("", ResponseLimits.read(ByteArrayInputStream(byteArrayOf())))
    }
    @Test fun truncatedResponseHasActionableExplanation() {
        assertTrue(ResponseLimits.completionError("length", false)!!.contains("被截断"))
    }
    @Test fun refusalDoesNotShowProviderRawText() {
        assertTrue(ResponseLimits.completionError("stop", true)!!.contains("安全检查"))
        assertTrue(ResponseLimits.completionError("content_filter", false)!!.contains("安全检查"))
    }
    @Test fun nonTextCompletionIsNotAccepted() {
        assertNotNull(ResponseLimits.completionError("tool_calls", false))
        assertNotNull(ResponseLimits.completionError("unknown", false))
    }
    @Test fun completeAndLegacyMissingReasonAreAccepted() {
        assertNull(ResponseLimits.completionError("stop", false))
        assertNull(ResponseLimits.completionError("", false))
    }
}
