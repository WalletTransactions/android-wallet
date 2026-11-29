package com.example.wallettransactions.Activities

import android.app.AlertDialog
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import com.example.wallettransactions.CalendarPicker
import com.example.wallettransactions.Data.WalletDbCRUD
import com.example.wallettransactions.Data.WalletDbHelper
import com.example.wallettransactions.Data.WalletDbLoader
import com.example.wallettransactions.DateUtils
import com.example.wallettransactions.R
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * «Очистить историю» (openspec rates-clear-and-similar-filter): диалог с периодом и
 * подтверждением «Удалить курсы <ПАРА> с … по …?». Удаление мягкое
 * ([WalletDbCRUD.DeleteRatesInRange]), как у одного курса: доезжает до сервера следующим синком.
 */
class RateClearDialog(
        private val context: Context,
        private val currencyPairId: Int,
        private val symbol: String,
        dateFrom: Date,
        dateTo: Date,
        private val onCleared: Runnable) {

    private val from: Calendar = Calendar.getInstance().apply { time = dateFrom }
    private val to: Calendar = Calendar.getInstance().apply { time = dateTo }
    private var dialog: AlertDialog? = null

    fun show() {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_clear_rates, null)
        view.findViewById<TextView>(R.id.clearPairSymbol).text = symbol

        val inputFrom = view.findViewById<EditText>(R.id.clearFrom)
        val inputTo = view.findViewById<EditText>(R.id.clearTo)
        bindDateField(inputFrom, from)
        bindDateField(inputTo, to)

        val dlg = AlertDialog.Builder(context).setView(view).create()
        dialog = dlg
        view.findViewById<View>(R.id.btnClearCancel).setOnClickListener { dlg.dismiss() }
        view.findViewById<View>(R.id.btnClearRun).setOnClickListener { onRun() }
        dlg.show()
    }

    /** Дата не набирается с клавиатуры — тап открывает календарь, как в диалоге загрузки. */
    private fun bindDateField(field: EditText, value: Calendar) {
        field.isFocusable = false
        field.setText(DISPLAY_FORMAT.format(value.time))
        field.setOnClickListener {
            CalendarPicker.show(context, value) { y, m, d ->
                value.set(y, m, d)
                field.setText(DISPLAY_FORMAT.format(value.time))
            }
        }
    }

    private fun onRun() {
        val fromStr = DateUtils.DateToDateStr(from.time)
        val toStr = DateUtils.DateToDateStr(to.time)
        // yyyy-MM-dd сравнивается как строка — так же, как в SQL курсов.
        if (fromStr > toStr) {
            Toast.makeText(context, R.string.rates_clear_check_dates, Toast.LENGTH_SHORT).show()
            return
        }

        val count = withDb { WalletDbLoader.CountRatesInRange(it, currencyPairId, fromStr, toStr) }
        if (count == 0) {
            Toast.makeText(context, R.string.rates_clear_none, Toast.LENGTH_SHORT).show()
            return
        }

        AlertDialog.Builder(context)
                .setTitle(R.string.rates_clear_title)
                .setMessage(context.getString(R.string.rates_clear_confirm, symbol,
                        DISPLAY_FORMAT.format(from.time), DISPLAY_FORMAT.format(to.time)))
                .setPositiveButton(R.string.action_delete) { _, _ -> doClear(fromStr, toStr) }
                .setNegativeButton(R.string.action_cancel, null)
                .show()
    }

    private fun doClear(fromStr: String, toStr: String) {
        try {
            val deleted = withDb { WalletDbCRUD.DeleteRatesInRange(it, currencyPairId, fromStr, toStr) }
            dialog?.dismiss()
            Toast.makeText(context, context.getString(R.string.rates_clear_done, deleted), Toast.LENGTH_SHORT).show()
            onCleared.run()
        } catch (e: Exception) {
            Toast.makeText(context, context.getString(R.string.rate_error_delete, e.message), Toast.LENGTH_SHORT).show()
        }
    }

    private fun <T> withDb(block: (android.database.sqlite.SQLiteDatabase) -> T): T {
        val db = WalletDbHelper(context).writableDatabase
        try {
            return block(db)
        } finally {
            db.close()
        }
    }

    private companion object {
        val DISPLAY_FORMAT = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())
    }
}
