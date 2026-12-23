package com.example.wallettransactions.Activities

import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.example.wallettransactions.R
import com.example.wallettransactions.sync.AiApiClient
import com.example.wallettransactions.sync.DocsApiClient
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.TimeUnit

/** Экран «Вопрос по приложению»: ответ по мере генерации (openspec docs-answer-stream). */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "ru")
class DocsAssistantScreenTest {

    private val server = MockWebServer()
    private lateinit var controller: ActivityController<DocsAssistantActivity>
    private val activity get() = controller.get()
    private val http = OkHttpClient()

    @Before
    fun setUp() {
        server.start()
        DocsAssistantActivity.refreshSession = { AiApiClient.SessionState.OK }
        DocsAssistantActivity.createClient = { DocsApiClient(http, server.url("/").toString(), "tok") }
        controller = Robolectric.buildActivity(DocsAssistantActivity::class.java).setup()
    }

    @After
    fun tearDown() {
        DocsAssistantActivity.refreshSession = { AiApiClient.refreshSession(it) }
        DocsAssistantActivity.createClient = { DocsApiClient.create(it) }
        server.shutdown()
    }

    private fun text(id: Int) = activity.findViewById<TextView>(id).text.toString()
    private fun shown(id: Int) = activity.findViewById<View>(id).visibility == View.VISIBLE
    private val ask get() = activity.findViewById<Button>(R.id.btnAsk)

    private fun waitFor(what: String, condition: () -> Boolean) {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
        while (System.nanoTime() < until) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(120))
            if (condition()) return
            Thread.sleep(20)
        }
        throw AssertionError("не дождались: $what")
    }

    private fun askQuestion() {
        activity.findViewById<EditText>(R.id.editQuestion).setText("Как работает синхронизация?")
        ask.performClick()
    }

    /** Кусок, пауза в секунду (граница 64 байт), затем [tail]. */
    private fun deltaThen(tail: String) = MockResponse()
        .setHeader("Content-Type", "text/event-stream")
        .setBody("event: delta\ndata: {\"text\":\"Раз в\"}\n\n".let { it + ":".repeat(63 - it.toByteArray().size) + "\n" } + tail)
        .throttleBody(64, 1, TimeUnit.SECONDS)

    @Test
    fun textGrowsThenSourcesAppear() {
        server.enqueue(deltaThen("event: done\ndata: {\"answer\":\"Раз в час.\",\"sources\":[{\"heading\":\"Запуск\"}]}\n\n"))
        askQuestion()
        assertEquals("Ищу ответ…", text(R.id.tvAnswer))
        waitFor("первый кусок") { text(R.id.tvAnswer) == "Раз в" }
        assertTrue("источников ещё нет", !shown(R.id.tvSources))
        assertTrue("кнопка недоступна", !ask.isEnabled)
        waitFor("итог") { shown(R.id.tvSources) }
        assertEquals("Раз в час.", text(R.id.tvAnswer))
        assertEquals("Источники: Запуск", text(R.id.tvSources))
        assertTrue(ask.isEnabled)
    }

    @Test
    fun wholeJsonAnswer() {
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody("{\"answer\":\"Готово.\",\"sources\":[]}"))
        askQuestion()
        waitFor("ответ") { text(R.id.tvAnswer) == "Готово." }
        assertTrue(!shown(R.id.tvError))
    }

    private fun assertFailed(message: String) {
        waitFor("первый кусок") { text(R.id.tvAnswer) == "Раз в" }
        waitFor("ошибка") { shown(R.id.tvError) }
        assertEquals(message, text(R.id.tvError))
        assertTrue("незаконченный ответ убран", !shown(R.id.answerBox))
        assertEquals("Как работает синхронизация?", text(R.id.editQuestion))
        assertTrue(ask.isEnabled)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun brokenStreamShowsNetworkError() {
        server.enqueue(deltaThen(": ping\n\n"))
        askQuestion()
        assertFailed("Нет сети. Попробуйте позже.")
    }

    @Test
    fun errorEventShowsUnavailable() {
        server.enqueue(deltaThen("event: error\ndata: {\"error\":\"llm_unavailable\"}\n\n"))
        askQuestion()
        assertFailed("Сервис ответов недоступен")
    }

    @Test
    fun closingScreenDropsConnection() {
        server.enqueue(deltaThen(": ping\n".repeat(400)))
        askQuestion()
        waitFor("первый кусок") { text(R.id.tvAnswer) == "Раз в" }
        assertEquals(1, http.connectionPool.connectionCount())
        controller.pause().stop().destroy()
        waitFor("соединение закрыто") { http.connectionPool.connectionCount() == 0 }
    }

    /** Язык, выбранный в приложении, до Android 13 знает только Activity, а не applicationContext. */
    @Test
    @Config(sdk = [28])
    fun errorUsesLanguageChosenInApp() {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("en"))
        try {
            controller = Robolectric.buildActivity(DocsAssistantActivity::class.java).setup()
            server.enqueue(MockResponse().setResponseCode(503).setBody("{}"))
            askQuestion()
            waitFor("ошибка") { shown(R.id.tvError) }
            assertEquals("Answer service unavailable", text(R.id.tvError))
        } finally {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
        }
    }
}
