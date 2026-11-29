package com.example.wallettransactions

import android.annotation.SuppressLint
import android.text.Editable
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat

/**
 * Крестик в конце поля поиска (openspec search-clear-button, спека list-screen-layout «Очистка
 * поля поиска»): пока в поле есть текст, справа виден маленький крестик, нажатие на него одним
 * тапом стирает текст — список перестаёт фильтроваться по вхождению.
 * <p>
 * Крестик — конечный значок самого поля (`compoundDrawablesRelative`), а не отдельная кнопка:
 * разметка экранов не меняется, а крестик живёт внутри отступа поля, не сдвигая текст и соседей
 * вроде кнопки «Фильтры». Стирание идёт обычным `setText("")`, поэтому все слушатели текста
 * экрана (фильтрация списков) срабатывают как при ручном стирании.
 */
object SearchClear {

    /** Размер значка и запас вокруг него для попадания пальцем, dp. */
    private const val ICON_DP = 18
    private const val SLOP_DP = 10

    /**
     * Вешает крестик на поле поиска. Вызывать один раз после `findViewById`; уже набранный текст
     * учитывается сразу.
     */
    @JvmStatic
    @SuppressLint("ClickableViewAccessibility")
    fun attach(edit: EditText) {
        val ctx = edit.context
        val density = ctx.resources.displayMetrics.density
        val size = (ICON_DP * density).toInt()
        val slop = (SLOP_DP * density).toInt()

        val icon = ContextCompat.getDrawable(ctx, R.drawable.ic_clear)!!.let { DrawableCompat.wrap(it).mutate() }
        DrawableCompat.setTint(icon, ContextCompat.getColor(ctx, R.color.colorTextSecondary))
        icon.setBounds(0, 0, size, size)
        if (edit.compoundDrawablePadding == 0) edit.compoundDrawablePadding = (6 * density).toInt()

        fun refresh() {
            val d = edit.compoundDrawablesRelative
            val end = if (edit.text.isNullOrEmpty()) null else icon
            if (d[2] !== end) edit.setCompoundDrawablesRelative(d[0], d[1], end, d[3])
        }

        edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = refresh()
        })

        edit.setOnTouchListener { v, event ->
            if (event.action != MotionEvent.ACTION_UP || edit.compoundDrawablesRelative[2] == null) return@setOnTouchListener false
            val rtl = v.layoutDirection == View.LAYOUT_DIRECTION_RTL
            val hit = if (rtl) event.x <= v.paddingLeft + size + slop
            else event.x >= v.width - v.paddingRight - size - slop
            if (hit) edit.setText("")
            hit
        }
        refresh()
    }
}
