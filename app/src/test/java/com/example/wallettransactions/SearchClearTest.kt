package com.example.wallettransactions

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.MotionEvent
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** openspec search-clear-button: крестик очистки в поле поиска (SearchClear). */
@RunWith(RobolectricTestRunner::class)
class SearchClearTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    /** Поле 600×100 с отступами 16: крестик (18 + запас 10) занимает правый край от x = 556. */
    private fun field(initial: String = ""): EditText {
        val e = EditText(ctx)
        e.setText(initial)
        e.setPadding(16, 0, 16, 0)
        e.layout(0, 0, 600, 100)
        SearchClear.attach(e)
        return e
    }

    private fun cross(e: EditText) = e.compoundDrawablesRelative[2]

    private fun tapUp(e: EditText, x: Float) {
        val ev = MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, x, 50f, 0)
        try {
            e.dispatchTouchEvent(ev)
        } finally {
            ev.recycle()
        }
    }

    @Test
    fun emptyField_hasNoCross() {
        assertNull(cross(field()))
    }

    @Test
    fun prefilledText_showsCrossAtOnce() {
        assertNotNull(cross(field("такси")))
    }

    @Test
    fun typingShowsCross_erasingHidesIt() {
        val e = field()
        e.setText("ка")
        assertNotNull(cross(e))
        e.setText("")
        assertNull(cross(e))
    }

    @Test
    fun tapOnCross_clearsText() {
        val e = field("такси")

        tapUp(e, 580f)

        assertEquals("", e.text.toString())
        assertNull("крестик исчезает вместе с текстом", cross(e))
    }

    @Test
    fun tapOnCross_notifiesTextListeners() {
        val e = field("такси")
        val seen = ArrayList<String>()
        e.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                seen.add(s.toString())
            }
        })

        tapUp(e, 580f)

        assertEquals("слушатель фильтрации получил пустую строку", listOf(""), seen)
    }

    @Test
    fun tapElsewhere_keepsText() {
        val e = field("такси")

        tapUp(e, 100f)

        assertEquals("такси", e.text.toString())
        assertNotNull(cross(e))
    }

    @Test
    fun tapAtCrossPlace_whenFieldEmpty_doesNothing() {
        val e = field()

        tapUp(e, 580f)

        assertEquals("", e.text.toString())
    }
}
