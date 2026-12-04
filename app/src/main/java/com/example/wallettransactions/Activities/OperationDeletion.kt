package com.example.wallettransactions.Activities

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.appcompat.app.AlertDialog
import com.example.wallettransactions.Data.DebtAutoArchive
import com.example.wallettransactions.Data.WalletDbCRUD
import com.example.wallettransactions.DataItems.Operations.OperationItem
import com.example.wallettransactions.PeriodFilterState
import com.example.wallettransactions.R
import com.example.wallettransactions.Singleton

/**
 * Удаление операции с подтверждением — общее для окна правки ([TransactionForm]) и меню ленты
 * (openspec operation-long-press-menu, design D5; спека operation-entry, «Удаление операции»).
 *
 * Операция состоит из главной проводки и, возможно, второй ноги разновалютного перевода и
 * комиссии. Произвольный выбор «какие из них удалить» не имеет смысла: главная проводка и нога —
 * два конца одного перевода. Осмысленных вариантов два: снять только комиссию или удалить
 * операцию целиком.
 */
object OperationDeletion {

    /** `_id` проводок одной операции; ≤ 0 — такой части нет. */
    class Parts(val tranId: Int, val legId: Int, val commissionId: Int) {

        /** Проводки операции целиком: главная, нога, комиссия — те, что есть. */
        fun all(): IntArray = intArrayOf(tranId, legId, commissionId).filter { it > 0 }.toIntArray()

        val hasCommission: Boolean get() = commissionId > 0
        val hasLeg: Boolean get() = legId > 0

        companion object {
            /** Проводки операции ленты вместе с подвешенными ногой и комиссией. */
            @JvmStatic
            fun of(item: OperationItem): Parts =
                Parts(item.IdTran, item.LinkedLeg?.IdTran ?: -1, item.LinkedCommission?.IdTran ?: -1)
        }
    }

    /** Что именно удалено: вся операция или только её комиссия. */
    enum class Result { WHOLE, COMMISSION_ONLY }

    /**
     * Спрашивает подтверждение и удаляет. Операция из одной проводки или перевод без комиссии —
     * «Удалить операцию?»; у операции с комиссией — выбор «Удалить комиссию» / «Удалить всю
     * операцию». [onDeleted] вызывается после записи; отказ ничего не делает.
     */
    @JvmStatic
    fun confirmAndDelete(context: Context, parts: Parts, onDeleted: (Result) -> Unit) {
        if (!parts.hasCommission) {
            AlertDialog.Builder(context)
                .setTitle(R.string.action_delete)
                .setMessage(R.string.operation_delete_question)
                .setPositiveButton(R.string.action_delete) { _, _ ->
                    delete(context, parts.all())
                    onDeleted(Result.WHOLE)
                }
                .setNegativeButton(R.string.action_cancel, null)
                .show()
            return
        }

        val items = arrayOf(
            context.getString(R.string.operation_delete_commission),
            context.getString(R.string.operation_delete_whole)
        )
        AlertDialog.Builder(context)
            .setTitle(R.string.operation_delete_title)
            .setItems(items) { _, which ->
                if (which == 0) {
                    delete(context, intArrayOf(parts.commissionId))
                    onDeleted(Result.COMMISSION_ONLY)
                } else {
                    delete(context, parts.all())
                    onDeleted(Result.WHOLE)
                }
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    /**
     * Мягко удаляет проводки [ids] одной транзакцией ([WalletDbCRUD.DeleteOperation]). Строки
     * `operation_link` не трогаем: они переживают soft-delete, удаление доедет до сервера и
     * других устройств следующим синком. Помечает, что цифры вкладок изменились.
     */
    @JvmStatic
    fun delete(context: Context, ids: IntArray) {
        delete(Singleton.instance.getWritableDatabase(context), ids)
        // Удаление меняет цифры на всех вкладках, а не только на той, что запустила форму.
        PeriodFilterState.get(context).markDataChanged()
    }

    /** Запись без UI: пригодна для юнит-тестов. */
    @JvmStatic
    fun delete(db: SQLiteDatabase, ids: IntArray) {
        db.beginTransaction()
        try {
            val debtsBefore = DebtAutoArchive.begin(db)
            for (id in ids) WalletDbCRUD.DeleteOperation(db, id)
            debtsBefore.finish(db) // удаление могло обнулить заём (спека debts «Авто-архив»)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
