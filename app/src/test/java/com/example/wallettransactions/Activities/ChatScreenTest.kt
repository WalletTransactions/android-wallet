package com.example.wallettransactions.Activities

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.AppSettings
import com.example.wallettransactions.R
import com.example.wallettransactions.ai.ChatSession
import com.example.wallettransactions.sync.AiApiClient
import com.example.wallettransactions.sync.SseReader
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Duration

/** Экран «Спросить» и вход в него из «Ещё» (openspec add-ai-chat). */
@RunWith(RobolectricTestRunner::class)
class ChatScreenTest {

    private val queue = ArrayList<() -> Unit>()
    private var createError: IOException? = null
    private var stream: ((SseReader.Event) -> Unit) -> Unit = {}
    private var result = AiApiClient.ChatJob("done", null, "2899.00 EUR.", "lmstudio")

    private val net = object : ChatSession.Transport {
        override fun syncUnsent() = true
        override fun refreshSession() = AiApiClient.SessionState.OK
        override fun create(text: String, conversationId: String, idempotencyKey: String): String {
            createError?.let { throw it }
            return "j"
        }
        override fun events(jobId: String, lastEventId: String, limitMs: Long, onEvent: (SseReader.Event) -> Unit) {
            stream(onEvent)
            onEvent(SseReader.Event("9", "done", "{}"))
        }
        override fun result(jobId: String, waitSecs: Int) = result
        override fun cancel(jobId: String) {}
        override fun abort() {}
        override fun pause(ms: Long) {}
    }

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var chat: ActivityController<ChatActivity>

    @Before
    fun setUp() {
        ChatSession.replaceForTest(ChatSession({ net }, { 1000L }) { queue.add(it) })
    }

    @After
    fun tearDown() {
        ChatSession.replaceForTest(null)
        AppSettings.setSyncLedgerRole(ctx, null)
        MoreActivity.hasSession = { AiApiClient.hasSession(it) }
        MoreActivity.refreshSession = { AiApiClient.refreshSession(it) }
        MoreActivity.aiStatus = { AiApiClient.create(it).status() }
    }

    private fun open(expense: Boolean = true, statement: Boolean = true): ChatActivity {
        chat = Robolectric.buildActivity(ChatActivity::class.java, ChatActivity.intent(ctx, expense, statement)).setup()
        return chat.get()
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150))
    private fun work() { while (queue.isNotEmpty()) queue.removeAt(0)(); settle() }
    private fun ChatActivity.shown(id: Int) = findViewById<View>(id).visibility == View.VISIBLE

    private fun ChatActivity.rows(): List<String> {
        val feed = findViewById<RecyclerView>(R.id.feed)
        feed.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(3000, View.MeasureSpec.EXACTLY))
        feed.layout(0, 0, 1000, 3000)
        return (0 until feed.childCount).map { ((feed.getChildAt(it) as ViewGroup).getChildAt(0) as TextView).text.toString() }
    }

    private fun ChatActivity.ask(q: String) {
        findViewById<EditText>(R.id.editQuestion).setText(q)
        findViewById<Button>(R.id.btnAsk).performClick()
        settle()
    }

    @Test
    fun answerGrowsInFeed() {
        val a = open()
        assertTrue(a.shown(R.id.tvHint))
        assertFalse(a.findViewById<Button>(R.id.btnAsk).isEnabled)
        a.ask("сколько за няню?")
        assertEquals(listOf("сколько за няню?", "Думаю…"), a.rows())
        assertFalse(a.shown(R.id.tvHint))
        val seen = ArrayList<String>()
        stream = { on ->
            on(SseReader.Event("1", "tool", "{}")); settle(); seen.add(a.rows().last())
            on(SseReader.Event("2", "delta", "{\"text\":\"2899\"}")); settle(); seen.add(a.rows().last())
        }
        work()
        assertEquals(listOf("Смотрю данные…", "2899"), seen)
        assertEquals("2899.00 EUR.\n— LM Studio", a.rows().last())
        assertEquals("", a.findViewById<EditText>(R.id.editQuestion).text.toString())
    }

    @Test
    fun failedSendReturnsQuestion() {
        val a = open()
        createError = IOException("no network")
        a.ask("мой вопрос")
        work()
        assertEquals(listOf("Не удалось связаться с ИИ, проверьте соединение."), a.rows())
        assertEquals("мой вопрос", a.findViewById<EditText>(R.id.editQuestion).text.toString())
        assertTrue(a.findViewById<Button>(R.id.btnAsk).isEnabled)
    }

    @Test
    fun tooLongQuestionIsNotSent() {
        val a = open()
        a.ask("я".repeat(501))
        assertTrue(a.shown(R.id.tvError))
        assertTrue(queue.isEmpty())
        a.ask("я".repeat(500))
        assertFalse(a.shown(R.id.tvError))
        assertEquals(1, queue.size)
    }

    @Test
    fun feedSurvivesLeavingScreenAndNewDialogClearsIt() {
        open().ask("q")
        chat.pause().stop().destroy()
        work()
        val again = open()
        assertEquals(listOf("q", "2899.00 EUR.\n— LM Studio"), again.rows())
        again.findViewById<View>(R.id.btnNewDialog).performClick()
        assertTrue(again.rows().isEmpty())
        assertTrue(again.shown(R.id.tvHint))
    }

    @Test
    @Config(qualifiers = "en")
    fun englishTexts() {
        val a = open()
        result = AiApiClient.ChatJob("failed", "tools_unavailable", null, null)
        a.ask("q")
        assertEquals("Thinking…", a.rows().last())
        work()
        assertEquals("Couldn't get the wallet data, try again later.", a.rows().last())
    }

    @Test
    fun otherAiFunctionsByFeaturesAndRole() {
        open().let { assertTrue(it.shown(R.id.btnExpense) && it.shown(R.id.btnStatement)) }
        open(statement = false).let {
            assertFalse(it.shown(R.id.btnStatement))
            it.findViewById<View>(R.id.btnExpense).performClick()
            assertEquals(AiActivity::class.java.name, shadowOf(it).nextStartedActivity.component!!.className)
        }
        AppSettings.setSyncLedgerRole(ctx, "reader")
        open().let { assertFalse(it.shown(R.id.btnExpense) || it.shown(R.id.btnStatement)) }
    }

    // ── «Ещё» ─────────────────────────────────────────────────────────────────

    private fun more(enabled: Boolean, vararg features: String): MoreActivity {
        MoreActivity.hasSession = { true }
        MoreActivity.refreshSession = { AiApiClient.SessionState.OK }
        MoreActivity.aiStatus = { AiApiClient.AiStatus(enabled, features.toList()) }
        val a = Robolectric.buildActivity(MoreActivity::class.java).setup().get()
        val checking = a.getString(R.string.more_ai_checking)
        for (i in 0 until 200) {
            settle()
            if (a.findViewById<TextView>(R.id.rowAiHint).text != checking) return a
            Thread.sleep(20)
        }
        throw AssertionError("статус ИИ не дождались")
    }

    private fun MoreActivity.opened(): String? {
        findViewById<View>(R.id.rowAi).performClick()
        return shadowOf(this).nextStartedActivity?.component?.className
    }

    @Test
    fun moreOpensChatOrExpense() {
        val chat = more(true, "chat", "parse_expense")
        assertEquals("Вопросы о деньгах", chat.findViewById<TextView>(R.id.rowAiHint).text)
        assertEquals(ChatActivity::class.java.name, chat.opened())
        val expense = more(true, "parse_expense")
        assertEquals("Трата своими словами", expense.findViewById<TextView>(R.id.rowAiHint).text)
        assertEquals(AiActivity::class.java.name, expense.opened())
        val off = more(false, "chat")
        assertFalse(off.findViewById<View>(R.id.rowAi).isEnabled)
        assertEquals("ИИ сейчас выключен", off.findViewById<TextView>(R.id.rowAiHint).text)
    }

    @Test
    fun readerSeesAiOnlyWithChat() {
        AppSettings.setSyncLedgerRole(ctx, "reader")
        val chat = more(true, "chat", "parse_expense")
        assertTrue(chat.shownCard())
        assertEquals(ChatActivity::class.java.name, chat.opened())
        assertFalse(more(true, "parse_expense").shownCard())
    }

    private fun MoreActivity.shownCard() = findViewById<View>(R.id.rowAiCard).visibility == View.VISIBLE
}
