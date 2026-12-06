package com.example.wallettransactions.Activities

import android.app.Activity
import android.content.Context
import android.view.View
import android.widget.Toast
import com.example.wallettransactions.AppSettings
import com.example.wallettransactions.R

/**
 * Режим «Только просмотр» для читателя общего кошелька (openspec reader-read-only-mode).
 *
 * Роль приходит с загрузкой (`ledger.role`, [AppSettings.isReader]). Запись закрывают
 * в трёх местах: кнопки и пункты скрыты ([hide]), обработчик нажатия отказывает с сообщением
 * ([blocked]), а экран записи, до которого всё же дошли, закрывается сам ([finishIfReader]).
 * Слой данных не фильтруем намеренно: молчаливый отказ скрыл бы пропущенный экран,
 * а не починил его. Сервер в любом случае не примет запись читателя (`reader_cannot_write`).
 */
object ReadOnlyMode {

    @JvmStatic
    fun isActive(ctx: Context): Boolean = AppSettings.isReader(ctx)

    /** Короткое уведомление «Только просмотр — вы читатель этого кошелька». */
    @JvmStatic
    fun notifyBlocked(ctx: Context) {
        Toast.makeText(ctx, R.string.read_only_mode_message, Toast.LENGTH_SHORT).show()
    }

    /**
     * Для обработчиков нажатия: `true` — читатель, уведомление показано, действие не выполнять.
     */
    @JvmStatic
    fun blocked(ctx: Context): Boolean {
        if (!isActive(ctx)) return false
        notifyBlocked(ctx)
        return true
    }

    /** Экран записи: читателю он не открывается — закрывается с тем же уведомлением. */
    @JvmStatic
    fun finishIfReader(activity: Activity): Boolean {
        if (!blocked(activity)) return false
        activity.finish()
        return true
    }

    /**
     * Показывает кнопки записи участнику и скрывает читателю. Зовётся из `onResume`, чтобы роль,
     * пришедшая с загрузкой при открытом экране, подхватывалась сразу.
     */
    @JvmStatic
    fun applyVisibility(ctx: Context, vararg writeViews: View?) {
        val hidden = isActive(ctx)
        for (v in writeViews) v?.visibility = if (hidden) View.GONE else View.VISIBLE
    }
}
