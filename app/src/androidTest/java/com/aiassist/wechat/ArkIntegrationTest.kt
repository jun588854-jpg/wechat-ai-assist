package com.aiassist.wechat

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aiassist.wechat.ai.AIReplyEngine
import com.aiassist.wechat.ai.ReplyPreferences
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ArkIntegrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val engine = AIReplyEngine
    private val original = engine.client
    private val fake = ArkConfig("fixture-secret", "demo-vision")
    private val requests = mutableListOf<JSONObject>()
    private val answers = ArrayDeque<Pair<Int, String>>()
    private var initialized = false
    private val transcript = """{"status":"清晰","messages":[{"side":"左","speaker":"用户","text":"今天好累"}],"draft":"","notice":"","bottomChecked":true,"bottomEvidence":[{"side":"左","speaker":"对方","text":"今天好累","imageIndex":1}]}"""
    private val reply = """{"lastSpeaker":"对方","latestMessage":"今天好累","analysis":"对方在说累","replies":{"自然接话":"辛苦啦","轻松幽默":"电量见底啦","主动推进":"想吐槽的话我在","感受表达":"听起来今天挺不容易的"}}"""

    @Before fun setup() {
        check(context.packageName == "com.aiassist.wechat.community" && !ArkSettings.hasSaved(context))
        initialized = true
        engine.appContext = context
        engine.client = original.newBuilder().addInterceptor { chain ->
            val request = chain.request()
            check(request.url.toString() == "https://ark.cn-beijing.volces.com/api/v3/chat/completions")
            check(request.header("Authorization") == "Bearer " + fake.key)
            val buffer = Buffer()
            request.body!!.writeTo(buffer)
            val text = buffer.readUtf8()
            check(!text.contains(fake.key))
            val json = JSONObject(text)
            check(json.getString("model") == fake.model)
            requests += json
            val (status, payload) = answers.removeFirst()
            val body = if (status == 200) {
                """{"choices":[{"finish_reason":"stop","message":{"content":${JSONObject.quote(payload)}}}]}"""
            } else payload
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status).message("mock")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
    }

    @After fun cleanup() {
        if (!initialized) return
        engine.client = original
        engine.clearImageContext()
        ReplyPreferences.setFeelingExpressionEnabled(context, false)
        ArkSettings.clear(context)
    }

    @Test fun missingOrClearedCredentialsBlockEveryEntry() = runBlocking {
        repeat(2) {
            assertEquals(ArkSettings.MISSING, engine.generateRepliesFromImage("AA==").second)
            assertEquals(ArkSettings.MISSING, engine.regenerateReplies().second)
            assertEquals(ArkSettings.MISSING, engine.generateTopicStarters().second)
            assertTrue(requests.isEmpty())
            ArkSettings.save(context, fake)
            ArkSettings.clear(context)
            assertNull(ArkSettings.read(context))
        }
    }

    @Test fun keyStoreRoundTripAndReplacement() {
        ArkSettings.save(context, fake)
        val stored = File(context.noBackupFilesDir, "ark.enc").readBytes().decodeToString()
        assertFalse(stored.contains(fake.key) || stored.contains(fake.model))
        assertEquals(fake.key, ArkSettings.read(context)?.key)
        ArkSettings.save(context, ArkConfig("new-fixture", "ep-replacement"))
        assertEquals("ep-replacement", ArkSettings.read(context)?.model)
        assertEquals("new-fixture", ArkSettings.read(context)?.key)
        assertFalse(fake.toString().contains(fake.key))
        assertTrue(runCatching { ArkConfig(fake.key, "https://example.invalid") }.isFailure)
        assertTrue(runCatching { ArkConfig("invalid\nheader", fake.model) }.isFailure)
    }

    @Test fun testRequestIsTextOnlyAndDoesNotSave() = runBlocking {
        answers.add(200 to "OK")
        assertNull(engine.testConnection(fake))
        assertFalse(ArkSettings.hasSaved(context))
        assertFalse(requests.single().toString().contains("image_url"))
        assertFalse(engine.client.followRedirects)
        assertFalse(engine.client.followSslRedirects)
    }

    @Test fun errorsNeverEchoCredentials() = runBlocking {
        answers.add(401 to """{"error":{"message":"${fake.key}"}}""")
        val error = engine.testConnection(fake)!!
        assertTrue(error.contains("401"))
        assertFalse(error.contains(fake.key))
    }

    @Test fun readThenReplyAndRegenerateWithOptionalDirection() = runBlocking {
        ArkSettings.save(context, fake)
        assertFalse(ReplyPreferences.isFeelingExpressionEnabled(context))
        answers.add(200 to transcript)
        answers.add(200 to reply)
        val first = engine.generateRepliesFromImage("AA==")
        assertNull(first.second)
        assertEquals(3, first.first!!.replies.size)
        assertTrue(requests.first().toString().contains("image_url"))
        assertFalse(requests.last().toString().contains("image_url"))
        assertFalse(requests.last().toString().contains("感受表达"))
        ReplyPreferences.setFeelingExpressionEnabled(context, true)
        answers.add(200 to transcript)
        answers.add(200 to reply)
        assertEquals("感受表达", engine.regenerateReplies().first!!.replyLabels.last())
        assertTrue(requests.last().toString().contains("感受表达"))
        assertTrue(requests.last().toString().contains("辛苦啦"))
    }

    @Test fun bottomMismatchStopsBeforeReply() = runBlocking {
        ArkSettings.save(context, fake)
        answers.add(200 to transcript.replaceFirst("今天好累", "另一句"))
        assertNull(engine.generateRepliesFromImage("AA==").first)
        assertEquals(1, requests.size)
    }

    @Test fun senderMismatchRejectsSuggestion() = runBlocking {
        ArkSettings.save(context, fake)
        answers.add(200 to transcript)
        answers.add(200 to reply.replace("对方", "用户"))
        assertNull(engine.generateRepliesFromImage("AA==").first)
        assertEquals(2, requests.size)
    }
}
