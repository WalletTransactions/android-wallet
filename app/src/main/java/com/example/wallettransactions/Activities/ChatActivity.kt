package com.example.wallettransactions.Activities

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.wallettransactions.AppLanguage
import com.example.wallettransactions.R
import com.example.wallettransactions.ai.ChatSession
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Экран «Спросить»: вопросы о кошельке своими словами (openspec add-ai-chat).
 * Диалог и ожидание — в [ChatSession]; экран только показывает его состояние.
 * Отсюда же открываются разбор траты и импорт выписки.
 */
class ChatActivity : AppCompatActivity() {

    private lateinit var session: ChatSession
    private lateinit var feed: RecyclerView
    private lateinit var tvHint: TextView
    private lateinit var editQuestion: EditText
    private lateinit var btnMic: View
    private lateinit var btnAsk: Button
    private lateinit var tvError: TextView

    private val adapter = FeedAdapter()
    private val main = Handler(Looper.getMainLooper())
    private val scheduled = AtomicBoolean(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_chat)
        session = ChatSession.get(this)
        feed = findViewById(R.id.feed)
        tvHint = findViewById(R.id.tvHint)
        editQuestion = findViewById(R.id.editQuestion)
        btnMic = findViewById(R.id.btnMic)
        btnAsk = findViewById(R.id.btnAsk)
        tvError = findViewById(R.id.tvError)

        feed.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        feed.itemAnimator = null // иначе растущий ответ мигает на каждом куске
        feed.adapter = adapter
        btnMic.visibility = if (speechIntent().resolveActivity(packageManager) != null) View.VISIBLE else View.GONE

        editQuestion.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                tvError.visibility = View.GONE
                updateAskEnabled()
            }
        })
    }

    override fun onStart() {
        super.onStart()
        // Куски идут чаще, чем нужно глазу: перерисовка — не чаще раза в PAINT_MS.
        session.listener = { if (scheduled.compareAndSet(false, true)) main.postDelayed(::render, PAINT_MS) }
        render()
    }

    override fun onResume() {
        super.onResume()
        // Читателю писать нельзя; роль могла прийти с загрузкой при открытом экране.
        val reader = ReadOnlyMode.isActive(this)
        val expense = !reader && intent.getBooleanExtra(EXTRA_EXPENSE, false)
        val statement = !reader && intent.getBooleanExtra(EXTRA_STATEMENT, false)
        findViewById<View>(R.id.btnExpense).visibility = if (expense) View.VISIBLE else View.GONE
        findViewById<View>(R.id.btnStatement).visibility = if (statement) View.VISIBLE else View.GONE
    }

    override fun onStop() {
        session.listener = null
        main.removeCallbacksAndMessages(null)
        scheduled.set(false)
        super.onStop()
    }

    fun btnUp(view: View) {
        finish()
    }

    fun onNewDialog(view: View) {
        session.reset()
        render()
    }

    fun onExpense(view: View) {
        startActivity(Intent(this, AiActivity::class.java))
    }

    fun onStatement(view: View) {
        startActivity(
            Intent(this, StatementImportActivity::class.java)
                .putExtra(StatementImportActivity.EXTRA_PICK_FILE, true)
        )
    }

    fun onAsk(view: View) {
        val question = editQuestion.text.toString().trim()
        if (question.isEmpty()) return
        if (question.toByteArray().size > ChatSession.MAX_QUESTION_BYTES) {
            tvError.visibility = View.VISIBLE
            return
        }
        if (!session.ask(question)) return
        editQuestion.setText("")
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(editQuestion.windowToken, 0)
        feed.requestFocus() // иначе при возврате на экран клавиатура откроется сама
        render()
        feed.scrollToPosition(adapter.itemCount - 1)
    }

    // ── Микрофон ──────────────────────────────────────────────────────────────

    private fun speechIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, AppLanguage.effectiveLocale().toLanguageTag())
        .putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.chat_hint_input))

    fun onMic(view: View) {
        try {
            startActivityForResult(speechIntent(), REQUEST_SPEECH)
        } catch (e: ActivityNotFoundException) {
            btnMic.visibility = View.GONE
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_SPEECH || resultCode != RESULT_OK) return
        val heard = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return
        val current = editQuestion.text.toString().trim()
        editQuestion.setText(if (current.isEmpty()) heard else "$current $heard")
        editQuestion.setSelection(editQuestion.length())
    }

    // ── Показ ─────────────────────────────────────────────────────────────────

    private fun render() {
        scheduled.set(false)
        val atEnd = !feed.canScrollVertically(1)
        val state = session.state()
        val grew = adapter.show(state)
        tvHint.visibility = if (adapter.itemCount == 0) View.VISIBLE else View.GONE
        if (atEnd && grew) feed.scrollToPosition(adapter.itemCount - 1)
        val returned = session.takeReturnedQuestion()
        if (returned != null && editQuestion.text.isEmpty()) {
            editQuestion.setText(returned)
            editQuestion.setSelection(editQuestion.length())
        }
        updateAskEnabled()
    }

    private fun updateAskEnabled() {
        btnAsk.isEnabled = !session.state().waiting && editQuestion.text.toString().isNotBlank()
    }

    private class Row(val text: TextView, box: FrameLayout) : RecyclerView.ViewHolder(box)

    /** Сообщения ленты и последней строкой — ответ, который ещё идёт. */
    private inner class FeedAdapter : RecyclerView.Adapter<Row>() {
        private var state = ChatSession.State(emptyList(), false, "", false)

        /** `true` — лента изменилась. Пришёл только кусок ответа — обновляется одна последняя строка. */
        fun show(next: ChatSession.State): Boolean {
            val prev = state
            state = next
            val sameRows = prev.waiting == next.waiting && prev.messages.size == next.messages.size &&
                prev.messages.lastOrNull() === next.messages.lastOrNull()
            if (!sameRows) {
                notifyDataSetChanged()
                return true
            }
            if (!next.waiting || (prev.live == next.live && prev.readingData == next.readingData)) return false
            notifyItemChanged(itemCount - 1)
            return true
        }

        override fun getItemCount(): Int = state.messages.size + if (state.waiting) 1 else 0

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Row {
            val box = FrameLayout(parent.context)
            box.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            val text = TextView(parent.context)
            text.setTextIsSelectable(true)
            box.addView(text)
            return Row(text, box)
        }

        override fun onBindViewHolder(row: Row, position: Int) {
            if (position == state.messages.size) {
                val text = when {
                    state.live.isNotEmpty() -> state.live
                    state.readingData -> getString(R.string.chat_reading_data)
                    else -> getString(R.string.chat_thinking)
                }
                style(row.text, ChatSession.Role.AI, text)
                return
            }
            val m = state.messages[position]
            var text = if (m.textRes != 0) getString(m.textRes) else m.text
            if (m.provider.isNotEmpty()) text += "\n— " + (PROVIDERS[m.provider] ?: m.provider)
            style(row.text, m.role, text)
        }

        private fun style(view: TextView, role: ChatSession.Role, text: String) {
            val mine = role == ChatSession.Role.USER
            val note = role == ChatSession.Role.NOTE
            view.text = text
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (note) 12.5f else 15f)
            view.setTextColor(
                getColor(
                    when (role) {
                        ChatSession.Role.ERROR -> R.color.colorexpanse
                        ChatSession.Role.NOTE -> R.color.colorTextSecondary
                        else -> R.color.colorTextPrimary
                    }
                )
            )
            if (note) view.setBackgroundColor(Color.TRANSPARENT)
            else view.setBackgroundResource(if (mine) R.drawable.bg_input_field else R.drawable.bg_card)
            view.setPadding(dp(14), dp(10), dp(14), dp(10))
            view.layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                if (note) Gravity.CENTER_HORIZONTAL else if (mine) Gravity.END else Gravity.START
            ).apply {
                topMargin = dp(4)
                bottomMargin = dp(4)
                if (mine) marginStart = dp(48) else if (!note) marginEnd = dp(24)
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val EXTRA_EXPENSE = "Chat.Expense"
        private const val EXTRA_STATEMENT = "Chat.Statement"
        private const val REQUEST_SPEECH = 51
        private const val PAINT_MS = 100L
        private val PROVIDERS = mapOf("lmstudio" to "LM Studio", "claude" to "Claude")

        /** [expense], [statement] — что ещё объявил сервер: по ним видны кнопки. */
        @JvmStatic
        fun intent(ctx: Context, expense: Boolean, statement: Boolean): Intent =
            Intent(ctx, ChatActivity::class.java)
                .putExtra(EXTRA_EXPENSE, expense)
                .putExtra(EXTRA_STATEMENT, statement)
    }
}
