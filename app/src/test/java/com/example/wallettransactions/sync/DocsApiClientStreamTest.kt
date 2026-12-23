package com.example.wallettransactions.sync

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** [DocsApiClient.ask] потоком (openspec docs-answer-stream) — по настоящему HTTP. */
@RunWith(RobolectricTestRunner::class)
class DocsApiClientStreamTest {

    private val server = MockWebServer()
    private lateinit var client: DocsApiClient
    private val deltas = ArrayList<String>()

    @Before
    fun setUp() {
        server.start()
        val http = OkHttpClient.Builder().readTimeout(5, TimeUnit.SECONDS).build()
        client = DocsApiClient(http, server.url("/").toString(), "tok")
    }

    @After
    fun tearDown() = server.shutdown()

    private fun stream(body: String) = MockResponse()
        .setHeader("Content-Type", "text/event-stream")
        .setChunkedBody(body, 16)

    private fun failure(): Exception {
        try {
            client.ask("q") { deltas.add(it) }
        } catch (e: Exception) {
            return e
        }
        fail("ожидалась ошибка")
        throw AssertionError()
    }

    @Test
    fun deltasThenDone() {
        server.enqueue(
            stream(
                "event: delta\ndata: {\"text\":\"Раз в \"}\n\n: ping\n\nevent: delta\ndata: {\"text\":\"час\"}\n\n" +
                    "event: done\ndata: {\"answer\":\"Раз в час.\",\"sources\":[{\"heading\":\"Запуск\"}]}\n\n"
            )
        )
        val a = client.ask("q") { deltas.add(it) }
        assertEquals(listOf("Раз в ", "час"), deltas)
        assertEquals("итог — из done, а не из кусков", "Раз в час.", a.answer)
        assertEquals("Запуск", a.sourcesLine())
        assertEquals("text/event-stream", server.takeRequest().getHeader("Accept"))
    }

    @Test
    fun firstDeltaArrivesBeforeTheRest() {
        val first = "event: delta\ndata: {\"text\":\"a\"}\n\n"
        val body = first.padEnd(64, ':') + "\n" + "event: done\ndata: {\"answer\":\"a\"}\n\n"
        server.enqueue(
            MockResponse().setHeader("Content-Type", "text/event-stream").setBody(body)
                .throttleBody(64, 1, TimeUnit.SECONDS)
        )
        var firstAt = 0L
        client.ask("q") { firstAt = System.nanoTime() }
        val gapMs = (System.nanoTime() - firstAt) / 1_000_000
        assertTrue("кусок пришёл за $gapMs мс до конца", gapMs > 500)
    }

    @Test
    fun jsonAnswerStillWorks() {
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody("{\"answer\":\"a\"}"))
        assertEquals("a", client.ask("q") { deltas.add(it) }.answer)
        assertTrue(deltas.isEmpty())
    }

    @Test
    fun errorEventIsUnavailable() {
        server.enqueue(
            stream("event: delta\ndata: {\"text\":\"a\"}\n\nevent: error\ndata: {\"error\":\"llm_unavailable\"}\n\n")
        )
        assertEquals(DocsApiClient.ErrorKind.UNAVAILABLE, DocsApiClient.classify(failure()))
        assertEquals(listOf("a"), deltas)
    }

    @Test
    fun endWithoutDoneIsNetworkError() {
        server.enqueue(stream("event: delta\ndata: {\"text\":\"a\"}\n\n"))
        assertEquals(DocsApiClient.ErrorKind.NETWORK, DocsApiClient.classify(failure()))
    }

    @Test
    fun droppedConnectionIsNetworkErrorAndNotRetried() {
        server.enqueue(
            stream("event: delta\ndata: {\"text\":\"a\"}\n\n" + ": p\n".repeat(400))
                .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
        )
        assertEquals(DocsApiClient.ErrorKind.NETWORK, DocsApiClient.classify(failure()))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun statusesBeforeStream() {
        for ((code, kind) in listOf(
            401 to DocsApiClient.ErrorKind.RELOGIN,
            429 to DocsApiClient.ErrorKind.UNAVAILABLE,
            503 to DocsApiClient.ErrorKind.UNAVAILABLE
        )) {
            server.enqueue(MockResponse().setResponseCode(code).setBody("{\"error\":\"x\"}"))
            assertEquals("код $code", kind, DocsApiClient.classify(failure()))
        }
    }

    @Test
    fun cancelStopsReading() {
        server.enqueue(
            stream("event: delta\ndata: {\"text\":\"a\"}\n\n" + ": p\n".repeat(400))
                .throttleBody(100, 1, TimeUnit.SECONDS)
        )
        val started = System.nanoTime()
        thread {
            Thread.sleep(300)
            client.cancel()
        }
        assertTrue(failure() is IOException)
        assertTrue((System.nanoTime() - started) / 1_000_000 < 3000)
    }

    @Test
    fun cancelBeforeAskSendsNothing() {
        client.cancel()
        assertTrue(failure() is IOException)
        assertEquals(0, server.requestCount)
    }
}
