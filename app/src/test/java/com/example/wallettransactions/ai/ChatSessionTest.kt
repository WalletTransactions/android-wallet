package com.example.wallettransactions.ai

import com.example.wallettransactions.R
import com.example.wallettransactions.sync.AiApiClient
import com.example.wallettransactions.sync.SseReader
import com.example.wallettransactions.sync.SyncRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** [ChatSession] на подменных часах и сети: сценарии openspec add-ai-chat, spec ai-chat. */
class ChatSessionTest {

    private var now = 1_000L

    /** Работа вопроса копится здесь и выполняется по [work]: видно состояние до ответа. */
    private val queue = ArrayList<() -> Unit>()

    private inner class FakeNet : ChatSession.Transport {
        var synced = true
        var session = AiApiClient.SessionState.OK
        var createError: IOException? = null
        val questions = ArrayList<Pair<String, String>>()
        val keys = ArrayList<String>()
        val streams = ArrayList<(onEvent: (SseReader.Event) -> Unit) -> Unit>()
        val lastIds = ArrayList<String>()
        val results = ArrayList<() -> AiApiClient.ChatJob>()
        val waits = ArrayList<Int>()
        val cancelled = ArrayList<String>()
        var onCreate: () -> Unit = {}
        var aborted = false

        override fun syncUnsent() = synced
        override fun refreshSession() = session
        override fun create(text: String, conversationId: String, idempotencyKey: String): String {
            createError?.let { throw it }
            questions.add(text to conversationId)
            keys.add(idempotencyKey)
            onCreate()
            return "j${questions.size}"
        }

        override fun events(jobId: String, lastEventId: String, limitMs: Long, onEvent: (SseReader.Event) -> Unit) {
            lastIds.add(lastEventId)
            if (streams.isEmpty()) throw http(404)
            streams.removeAt(0)(onEvent)
        }

        override fun result(jobId: String, waitSecs: Int): AiApiClient.ChatJob {
            waits.add(waitSecs)
            if (results.isEmpty()) {
                now += waitSecs * 1000L
                return job("running")
            }
            return results.removeAt(0)()
        }

        override fun cancel(jobId: String) { cancelled.add(jobId) }
        override fun abort() { aborted = true }
        override fun pause(ms: Long) { now += ms }
    }

    private val net = FakeNet()
    private val chat = ChatSession({ net }, { now }) { queue.add(it) }

    private fun work() { while (queue.isNotEmpty()) queue.removeAt(0)() }
    private fun http(code: Int, error: String = "") = AiApiClient.HttpError("x", code, error, "")
    private fun job(status: String, text: String? = null, failure: String? = null) =
        AiApiClient.ChatJob(status, failure, text, if (text == null) null else "lmstudio")
    private fun delta(id: Int, text: String) = SseReader.Event("$id", "delta", "{\"text\":\"$text\"}")
    private fun tool(id: Int) = SseReader.Event("$id", "tool", "{\"name\":\"x\",\"outcome\":\"ok\"}")
    private fun done(id: Int) = SseReader.Event("$id", "done", "{}")
    private fun last() = chat.state().messages.last()
    private fun answered(text: String) { net.results.add { job("done", text) } }

    @Test
    fun answerGrowsAndEndsWithJobResult() {
        val seen = ArrayList<String>()
        chat.listener = { chat.state().let { if (it.waiting) seen.add((if (it.readingData) "*" else "") + it.live) } }
        net.streams.add { on -> on(delta(1, "черновик")); on(tool(2)); on(delta(3, "За октябрь")); on(delta(4, " — 2899")); on(done(5)) }
        answered("За октябрь — 2899.00 EUR.")
        assertTrue(chat.ask("сколько за няню?"))
        assertTrue(chat.state().waiting)
        work()
        assertEquals(listOf("", "", "черновик", "*", "*За октябрь", "*За октябрь — 2899"), seen)
        assertEquals("За октябрь — 2899.00 EUR.", last().text)
        assertEquals("lmstudio", last().provider)
        assertFalse(chat.state().waiting)
        assertTrue(net.keys[0].startsWith("android-chat:"))
    }

    @Test
    fun secondAskWhileWaitingIsIgnored() {
        answered("a")
        assertTrue(chat.ask("q"))
        assertFalse(chat.ask("q"))
        work()
        assertEquals(1, net.questions.size)
    }

    @Test
    fun noStreamFallsBackToWaiting() {
        net.results.add { job("running") }
        answered("a")
        chat.ask("q"); work()
        assertEquals("a", last().text)
        assertEquals(listOf(25, 25), net.waits)
    }

    @Test
    fun brokenStreamContinuesFromLastEvent() {
        net.streams.add { on -> on(delta(7, "За ")); throw IOException("reset") }
        net.streams.add { on -> on(delta(8, "октябрь")); assertEquals("За октябрь", chat.state().live); on(done(9)) }
        answered("a")
        chat.ask("q"); work()
        assertEquals(listOf("", "7"), net.lastIds)
        assertEquals("a", last().text)
    }

    @Test
    fun threeReconnectsThenWaiting() {
        repeat(9) { net.streams.add { throw IOException("reset") } }
        answered("a")
        chat.ask("q"); work()
        assertEquals("первое открытие и три повтора", 4, net.lastIds.size)
        assertEquals("a", last().text)
    }

    @Test
    fun networkLostWhileWaitingThenBack() {
        net.results.add { throw IOException("no network") }
        net.results.add { throw http(502) }
        answered("a")
        chat.ask("q"); work()
        assertEquals("a", last().text)
        assertEquals(1, net.questions.size)
    }

    @Test
    fun failures() {
        val cases = mapOf(
            "tools_unavailable" to R.string.chat_no_data, "auth_expired" to R.string.chat_no_data,
            "provider_refused" to R.string.chat_refused, "timeout" to R.string.chat_failed
        )
        for ((failure, res) in cases) {
            net.results.add { job("failed", failure = failure) }
            chat.ask("q"); work()
            assertEquals(failure, res, last().textRes)
            assertFalse(chat.state().waiting)
            assertNull("вопрос дошёл до сервера — в поле не возвращается", chat.takeReturnedQuestion())
        }
    }

    @Test
    fun notAcceptedQuestionReturnsToField() {
        val cases = listOf(
            http(503, "provider_unavailable") to R.string.chat_provider_unavailable,
            http(503, "unavailable") to R.string.chat_off, http(429, "busy") to R.string.chat_busy,
            http(401) to R.string.more_ai_sign_in, http(400) to R.string.chat_failed,
            IOException("no network") to R.string.chat_no_network
        )
        for ((error, res) in cases) {
            chat.reset(); work()
            net.createError = error
            chat.ask("мой вопрос"); work()
            assertEquals(listOf(res), chat.state().messages.map { it.textRes })
            assertEquals("мой вопрос", chat.takeReturnedQuestion())
            assertNull(chat.takeReturnedQuestion())
        }
        assertTrue(net.questions.isEmpty())
    }

    @Test
    fun lostSessionAsksToSignIn() {
        net.session = AiApiClient.SessionState.NEEDS_RELINK
        chat.ask("q"); work()
        assertEquals(R.string.more_ai_sign_in, last().textRes)
        assertEquals("q", chat.takeReturnedQuestion())
    }

    @Test
    fun waitLimitCancelsJob() {
        val started = now
        chat.ask("q"); work()
        assertEquals(R.string.chat_timeout, last().textRes)
        assertEquals(listOf("j1"), net.cancelled)
        assertEquals(ChatSession.WAIT_LIMIT_MS, now - started)
    }

    /** Приложение было свёрнуто дольше предела: готовый ответ всё равно показываем. */
    @Test
    fun readyAnswerAfterLimitIsShown() {
        net.results.add { now += 600_000; throw IOException("frozen") }
        answered("a")
        chat.ask("q"); work()
        assertEquals("a", last().text)
    }

    @Test
    fun followUpKeepsConversationUntilStale() {
        repeat(3) { answered("a") }
        chat.ask("q1"); work()
        now += ChatSession.STALE_MS
        chat.ask("q2"); work()
        assertEquals(net.questions[0].second, net.questions[1].second)
        now += ChatSession.STALE_MS + 1
        chat.ask("q3"); work()
        assertNotEquals(net.questions[1].second, net.questions[2].second)
        assertEquals(1, chat.state().messages.count { it.textRes == R.string.chat_stale })
    }

    @Test
    fun resetDropsLateAnswerAndCancelsJob() {
        net.streams.add { on -> on(delta(1, "a")); chat.reset(); on(delta(2, "b")); on(done(3)) }
        answered("чужой ответ")
        chat.ask("q"); work()
        assertTrue(chat.state().messages.isEmpty())
        assertFalse(chat.state().waiting)
        assertTrue(net.aborted)
        assertEquals(listOf("j1"), net.cancelled)
    }

    @Test
    fun resetWhileCreatingCancelsCreatedJob() {
        net.onCreate = { chat.reset() }
        chat.ask("q"); work()
        assertEquals(listOf("j1"), net.cancelled)
        assertTrue(chat.state().messages.isEmpty())
    }

    @Test
    fun unsentOperationsAreMentioned() {
        net.synced = false
        answered("a")
        chat.ask("q"); work()
        assertEquals(listOf(0, R.string.chat_unsynced, 0), chat.state().messages.map { it.textRes })
        assertEquals(1, net.questions.size)
    }

    @Test
    fun feedKeepsLastMessages() {
        repeat(40) { answered("a$it"); chat.ask("q$it"); work() }
        assertEquals(ChatSession.MAX_MESSAGES, chat.state().messages.size)
        assertEquals("a39", last().text)
    }

    @Test
    fun syncOnlyWhenThereIsSomethingToSend() {
        var syncs = 0
        val ok = { syncs++; SyncRunner.Status.OK }
        assertTrue(ChatSession.syncUnsent(true, { 5 }, ok))
        assertTrue(ChatSession.syncUnsent(false, { 0 }, ok))
        assertEquals(0, syncs)
        assertTrue(ChatSession.syncUnsent(false, { 5 }, ok))
        assertEquals(1, syncs)
        assertFalse(ChatSession.syncUnsent(false, { 5 }) { SyncRunner.Status.NETWORK_ERROR })
    }

    @Test
    fun forgetClearsSharedDialog() {
        ChatSession.replaceForTest(chat)
        try {
            answered("ответ прежнего пользователя")
            chat.ask("q")
            ChatSession.forget()
            work()
            assertTrue(chat.state().messages.isEmpty())
        } finally {
            ChatSession.replaceForTest(null)
        }
    }
}
