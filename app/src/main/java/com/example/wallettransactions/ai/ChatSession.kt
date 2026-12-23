package com.example.wallettransactions.ai

import android.content.Context
import android.os.SystemClock
import com.example.wallettransactions.AppSettings
import com.example.wallettransactions.R
import com.example.wallettransactions.Singleton
import com.example.wallettransactions.sync.AiApiClient
import com.example.wallettransactions.sync.SseReader
import com.example.wallettransactions.sync.SyncEngine
import com.example.wallettransactions.sync.SyncRunner
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDateTime
import java.util.UUID

/**
 * Диалог с ИИ о кошельке (openspec add-ai-chat): лента, ожидание ответа и сбои.
 *
 * Живёт в процессе, а не в экране: уход с экрана и сворачивание задание не
 * отменяют. На диск ничего не пишется — это данные кошелька.
 *
 * Поток событий только показывает ход ответа; итог всегда берётся из самого
 * задания, поэтому обрыв, сворачивание и сервер без потока — один путь [waitResult].
 */
class ChatSession internal constructor(
    private val transports: () -> Transport,
    private val clock: () -> Long,
    private val background: (() -> Unit) -> Unit
) {

    enum class Role { USER, AI, ERROR, NOTE }

    /** Строка ленты: [text] пользователя или модели либо [textRes] — текст приложения на его языке. */
    class Message internal constructor(
        @JvmField val role: Role,
        @JvmField val text: String,
        @JvmField val textRes: Int,
        @JvmField val provider: String
    )

    /** Снимок для экрана. [live] — текст, пришедший к этому моменту; [readingData] — модель смотрит данные. */
    class State internal constructor(
        @JvmField val messages: List<Message>,
        @JvmField val waiting: Boolean,
        @JvmField val live: String,
        @JvmField val readingData: Boolean
    )

    /** Сеть и синк одного вопроса; своя на каждый вопрос. */
    interface Transport {
        /** `false` — неотправленные операции так и не ушли на сервер. */
        fun syncUnsent(): Boolean
        fun refreshSession(): AiApiClient.SessionState
        fun create(text: String, conversationId: String, idempotencyKey: String): String
        fun events(jobId: String, lastEventId: String, limitMs: Long, onEvent: (SseReader.Event) -> Unit)
        fun result(jobId: String, waitSecs: Int): AiApiClient.ChatJob
        fun cancel(jobId: String)
        fun abort()
        fun pause(ms: Long)
    }

    private class Failure(val textRes: Int) : Exception()

    private val lock = Any()
    private var messages = ArrayList<Message>()
    private var conversationId = newConversationId()
    private var lastAnswerAt = -1L
    private var waiting = false
    private var live = StringBuilder()
    private var readingData = false
    private var jobId: String? = null
    private var transport: Transport? = null
    private var returned: String? = null

    /** Номер текущего вопроса: поток с другим номером ленту уже не трогает. */
    private var seq = 0

    /** Зовётся с любого потока при каждом изменении. */
    @Volatile
    var listener: (() -> Unit)? = null

    fun state(): State = synchronized(lock) { State(ArrayList(messages), waiting, live.toString(), readingData) }

    /** Неотправленный вопрос — один раз, чтобы вернуть его в поле. */
    fun takeReturnedQuestion(): String? = synchronized(lock) { returned.also { returned = null } }

    /** `false` — предыдущий вопрос ещё ждёт ответа (двойное нажатие). */
    fun ask(question: String): Boolean {
        val run: Int
        val conversation: String
        synchronized(lock) {
            if (waiting) return false
            if (lastAnswerAt >= 0 && clock() - lastAnswerAt > STALE_MS) {
                conversationId = newConversationId()
                lastAnswerAt = -1
                add(Message(Role.NOTE, "", R.string.chat_stale, ""))
            }
            add(Message(Role.USER, question, 0, ""))
            startWaiting()
            run = ++seq
            conversation = conversationId
        }
        changed()
        background { run(run, question, conversation) }
        return true
    }

    /** Новый диалог, выход из аккаунта, смена кошелька: лента пуста, идущее задание снято. */
    fun reset() {
        val job: String?
        val net: Transport?
        synchronized(lock) {
            seq++
            messages = ArrayList()
            conversationId = newConversationId()
            lastAnswerAt = -1
            returned = null
            waiting = false
            job = jobId
            net = transport
            jobId = null
            transport = null
        }
        changed()
        if (net == null) return
        background {
            net.abort()
            if (job != null) cancelQuietly(net, job)
        }
    }

    // ── Фоновый поток вопроса ─────────────────────────────────────────────────

    private fun run(run: Int, question: String, conversation: String) {
        val net = transports()
        if (!current(run) { transport = net }) return
        var job: String? = null
        try {
            if (!net.syncUnsent()) current(run) { add(Message(Role.NOTE, "", R.string.chat_unsynced, "")) }
            changed()
            if (!isCurrent(run)) return
            requireSession(net)
            val created = net.create(question, conversation, "android-chat:" + UUID.randomUUID())
            job = created
            if (!current(run) { jobId = created }) {
                cancelQuietly(net, created) // «Новый диалог» нажали, пока задание создавалось
                return
            }
            val deadline = clock() + WAIT_LIMIT_MS
            follow(run, net, created, deadline)
            val result = waitResult(run, net, created, deadline) ?: return
            finish(run, result)
        } catch (e: Failure) {
            fail(run, e.textRes, if (job == null) question else null)
        } catch (e: AiApiClient.HttpError) {
            fail(run, httpText(e), if (job == null) question else null)
        } catch (e: IOException) {
            fail(run, R.string.chat_no_network, if (job == null) question else null)
        } catch (e: JSONException) {
            fail(run, R.string.chat_failed, if (job == null) question else null)
        }
    }

    /** Ход ответа по потоку. Возврат — потока больше нет: ответ готов, обрывы исчерпаны или его не дают. */
    private fun follow(run: Int, net: Transport, job: String, deadline: Long) {
        var lastId = ""
        var emptyBreaks = 0
        while (isCurrent(run)) {
            val left = deadline - clock()
            if (left <= 0) return
            var progressed = false
            var ended = false
            try {
                net.events(job, lastId, left) { e ->
                    if (e.id.isNotEmpty()) lastId = e.id
                    progressed = true
                    if (e.type == "done" || e.type == "error") ended = true else show(run, e)
                }
            } catch (e: AiApiClient.HttpError) {
                if (e.code == 404 || e.code == 429) return
                if (e.code == 401) requireSession(net)
            } catch (e: IOException) {
                // обрыв — продолжим с последнего события
            }
            if (ended) return
            emptyBreaks = if (progressed) 1 else emptyBreaks + 1
            if (emptyBreaks > MAX_RECONNECTS) return
            if (isCurrent(run)) net.pause(RETRY_PAUSE_MS)
        }
    }

    private fun show(run: Int, e: SseReader.Event) {
        val shown = current(run) {
            if (e.type == "tool") {
                live.setLength(0) // до вызова инструмента модель писала черновик
                readingData = true
            } else if (e.type == "delta") {
                val chunk = try {
                    JSONObject(e.data).optString("text", "")
                } catch (bad: JSONException) {
                    ""
                }
                live.append(chunk)
            }
        }
        if (shown) changed()
    }

    /** Итог задания. Сеть может пропасть и вернуться: до предела ждём и повторяем. `null` — уже не нужен. */
    private fun waitResult(run: Int, net: Transport, job: String, deadline: Long): AiApiClient.ChatJob? {
        while (isCurrent(run)) {
            val left = deadline - clock()
            val last = left <= 0
            try {
                val waitSecs = if (last) 0 else minOf(AiApiClient.WAIT_SECS.toLong(), left / 1000).toInt()
                val result = net.result(job, waitSecs)
                if (!result.isPending()) return result
                if (last) {
                    cancelQuietly(net, job)
                    throw Failure(R.string.chat_timeout)
                }
                if (waitSecs == 0) net.pause(left)
            } catch (e: AiApiClient.HttpError) {
                if (e.code == 401) requireSession(net) else if (e.code < 500) throw e
                if (last) throw e
                net.pause(RETRY_PAUSE_MS)
            } catch (e: IOException) {
                if (last) throw e
                net.pause(RETRY_PAUSE_MS)
            }
        }
        return null
    }

    private fun finish(run: Int, job: AiApiClient.ChatJob) {
        val text = job.text
        if (job.status != "done" || text.isNullOrBlank()) {
            fail(run, failureText(job.failure), null)
            return
        }
        val added = current(run) {
            stopWaiting()
            lastAnswerAt = clock()
            add(Message(Role.AI, text, 0, job.provider ?: ""))
        }
        if (added) changed()
    }

    /** [question] — вопрос до сервера не дошёл: убрать из ленты и вернуть в поле. */
    private fun fail(run: Int, textRes: Int, question: String?) {
        val added = current(run) {
            stopWaiting()
            if (question != null) {
                val i = messages.indexOfLast { it.role == Role.USER }
                if (i >= 0) messages.removeAt(i)
                returned = question
            }
            add(Message(Role.ERROR, "", textRes, ""))
        }
        if (added) changed()
    }

    private fun requireSession(net: Transport) {
        when (net.refreshSession()) {
            AiApiClient.SessionState.OK -> return
            AiApiClient.SessionState.NETWORK_ERROR -> throw IOException("auth server unreachable")
            else -> throw Failure(R.string.more_ai_sign_in)
        }
    }

    private fun cancelQuietly(net: Transport, job: String) {
        try {
            net.cancel(job)
        } catch (ignored: IOException) {
            // Не отменилось — сервер сам выбросит результат по TTL.
        }
    }

    // ── Состояние ─────────────────────────────────────────────────────────────

    private fun isCurrent(run: Int): Boolean = synchronized(lock) { run == seq }

    /** Выполняет [change], только если вопрос ещё текущий. */
    private inline fun current(run: Int, change: () -> Unit): Boolean = synchronized(lock) {
        if (run != seq) return false
        change()
        true
    }

    private fun add(m: Message) {
        messages.add(m)
        while (messages.size > MAX_MESSAGES) messages.removeAt(0)
    }

    private fun startWaiting() {
        waiting = true
        live = StringBuilder()
        readingData = false
    }

    private fun stopWaiting() {
        waiting = false
        jobId = null
        transport = null
    }

    private fun changed() {
        listener?.invoke()
    }

    /** Сеть приложения: клиент пересоздаётся с каждым свежим токеном. */
    private class AppTransport(private val app: Context) : Transport {
        @Volatile
        private var client: AiApiClient? = null

        private fun client(): AiApiClient = client ?: AiApiClient.create(app).also { client = it }

        override fun syncUnsent(): Boolean = syncUnsent(
            AppSettings.isReader(app),
            { SyncEngine.countUnsent(Singleton.instance.getReadableDatabase(app)) },
            { SyncRunner.runOnceShared(app, SYNC_WAIT_MS).status }
        )

        override fun refreshSession(): AiApiClient.SessionState {
            client = null
            return AiApiClient.refreshSession(app)
        }

        override fun create(text: String, conversationId: String, idempotencyKey: String): String =
            client().createChatJob(text, conversationId, LocalDateTime.now(), idempotencyKey)

        override fun events(jobId: String, lastEventId: String, limitMs: Long, onEvent: (SseReader.Event) -> Unit) =
            client().chatEvents(jobId, lastEventId, limitMs, onEvent)

        override fun result(jobId: String, waitSecs: Int): AiApiClient.ChatJob = client().getChatJob(jobId, waitSecs)

        override fun cancel(jobId: String) = client().cancelJob(jobId)

        override fun abort() {
            client?.abortChat()
        }

        override fun pause(ms: Long) = Thread.sleep(ms)
    }

    companion object {
        /** Предел `input.text` в wallet-ai. */
        const val MAX_QUESTION_BYTES = 1000
        internal const val MAX_MESSAGES = 50
        internal const val WAIT_LIMIT_MS = 150_000L

        /** Столько wallet-ai помнит диалог (`AI_CHAT_HISTORY_TTL_SECS`). */
        internal const val STALE_MS = 30 * 60_000L
        internal const val MAX_RECONNECTS = 3
        private const val RETRY_PAUSE_MS = 2_000L

        /** Как у разбора траты. */
        private const val SYNC_WAIT_MS = 10_000L

        @Volatile
        private var shared: ChatSession? = null

        @JvmStatic
        fun get(ctx: Context): ChatSession = shared ?: synchronized(this) {
            val app = ctx.applicationContext
            shared ?: ChatSession({ AppTransport(app) }, SystemClock::elapsedRealtime) { work -> Thread(work).start() }
                .also { shared = it }
        }

        /** Другой аккаунт или кошелёк: прежний диалог не его. */
        @JvmStatic
        fun forget() {
            shared?.reset()
        }

        /** Синк — только если есть что отправлять; читателю отправлять нечего. */
        internal fun syncUnsent(reader: Boolean, unsent: () -> Int, sync: () -> SyncRunner.Status): Boolean =
            reader || unsent() == 0 || sync() == SyncRunner.Status.OK

        internal fun replaceForTest(session: ChatSession?) {
            shared = session
        }

        private fun newConversationId() = "android-" + UUID.randomUUID()

        private fun httpText(e: AiApiClient.HttpError): Int = when (e.code) {
            401 -> R.string.more_ai_sign_in
            429 -> R.string.chat_busy
            503 -> if (e.error == "provider_unavailable") R.string.chat_provider_unavailable else R.string.chat_off
            else -> R.string.chat_failed
        }

        private fun failureText(failure: String?): Int = when (failure) {
            "tools_unavailable", "auth_expired" -> R.string.chat_no_data
            "provider_refused" -> R.string.chat_refused
            else -> R.string.chat_failed
        }
    }
}
