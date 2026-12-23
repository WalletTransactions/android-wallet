package com.example.wallettransactions.sync

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLog
import java.io.IOException
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/** Чат в [AiApiClient] по wallet-ai/openapi.yaml (openspec add-ai-chat). */
@RunWith(RobolectricTestRunner::class)
class AiApiClientChatTest {

    private val server = MockWebServer()
    private lateinit var client: AiApiClient

    @Before
    fun setUp() {
        ShadowLog.clear()
        server.start()
        client = AiApiClient(OkHttpClient(), server.url("/").toString(), "tok")
    }

    @After
    fun tearDown() = server.shutdown()

    private fun json(code: Int, body: String) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun httpError(what: () -> Unit): AiApiClient.HttpError {
        try {
            what()
        } catch (e: AiApiClient.HttpError) {
            return e
        }
        fail("ожидался HttpError")
        throw AssertionError()
    }

    @Test
    fun statusListsFeatures() {
        server.enqueue(json(200, "{\"enabled\":true,\"features\":[\"chat\",\"statement_import\"]}"))
        val s = client.status()
        assertTrue(s.canChat() && s.canImportStatement())
        assertFalse(s.canParseExpense())
        server.enqueue(json(200, "{\"enabled\":false,\"features\":[\"chat\"]}"))
        assertFalse(client.status().canChat())
    }

    @Test
    fun createSendsQuestionAndKeepsItOutOfLog() {
        server.enqueue(json(202, "{\"job_id\":\"j1\",\"status\":\"queued\"}"))
        assertEquals("j1", client.createChatJob("тайный вопрос", "c1", LocalDateTime.of(2026, 12, 23, 9, 5, 7), "android-chat:k"))
        val body = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals("chat", body.getString("kind"))
        assertEquals("android-chat:k", body.getString("idempotency_key"))
        val input = body.getJSONObject("input")
        assertEquals("тайный вопрос", input.getString("text"))
        assertEquals("c1", input.getString("conversation_id"))
        assertEquals("{\"date\":\"2026-12-23\",\"time\":\"09:05:07\"}", input.getJSONObject("now").toString())
        assertFalse(ShadowLog.getLogs().any { it.msg.contains("тайный") })
    }

    @Test
    fun createErrorsCarryCode() {
        for ((code, error) in listOf(429 to "busy", 503 to "provider_unavailable", 503 to "unavailable")) {
            server.enqueue(json(code, "{\"error\":\"$error\"}"))
            val e = httpError { client.createChatJob("q", "c", LocalDateTime.now(), "k") }
            assertEquals(code, e.code)
            assertEquals(error, e.error)
        }
    }

    @Test
    fun eventsContinueFromLastId() {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "text/event-stream")
                .setChunkedBody(": ping\n\nid: 8\nevent: delta\ndata: {\"text\":\"a\"}\n\nid: 9\nevent: done\ndata: {}\n\n", 9)
        )
        val seen = ArrayList<String>()
        client.chatEvents("j1", "7", 5000) { seen.add(it.id + it.type) }
        assertEquals(listOf("8delta", "9done"), seen)
        val req = server.takeRequest()
        assertEquals("/api/ai/jobs/j1/events", req.path)
        assertEquals("7", req.getHeader("Last-Event-ID"))

        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream"))
        client.chatEvents("j1", "", 5000) { }
        assertNull("первый запрос — с начала", server.takeRequest().getHeader("Last-Event-ID"))
    }

    @Test
    fun eventsRefusals() {
        for (code in listOf(404, 429)) {
            server.enqueue(json(code, "{}"))
            assertEquals(code, httpError { client.chatEvents("j1", "", 5000) { } }.code)
        }
    }

    @Test
    fun eventsStopAtLimit() {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "text/event-stream").setBody(": ping\n\n".repeat(200))
                .throttleBody(8, 200, TimeUnit.MILLISECONDS)
        )
        val started = System.nanoTime()
        try {
            client.chatEvents("j1", "", 700) { }
            fail("ожидался IOException")
        } catch (expected: IOException) {
            assertTrue((System.nanoTime() - started) / 1_000_000 < 3000)
        }
    }

    @Test
    fun resultIsParsed() {
        server.enqueue(json(200, "{\"job_id\":\"j1\",\"status\":\"done\",\"result\":{\"text\":\"221 EUR\",\"provider\":\"lmstudio\"}}"))
        val done = client.getChatJob("j1", 25)
        assertEquals("221 EUR", done.text)
        assertEquals("lmstudio", done.provider)
        assertFalse(done.isPending())
        assertEquals("/api/ai/jobs/j1?wait=25", server.takeRequest().path)
        assertFalse(ShadowLog.getLogs().any { it.msg.contains("221 EUR") })

        server.enqueue(json(200, "{\"job_id\":\"j1\",\"status\":\"failed\",\"failure\":\"tools_unavailable\",\"result\":null}"))
        val failed = client.getChatJob("j1", 0)
        assertEquals("tools_unavailable", failed.failure)
        assertNull(failed.text)
    }
}
