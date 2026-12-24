package com.example.wallettransactions.ai

import android.database.sqlite.SQLiteDatabase

/**
 * Перевод из выписки на телефоне (openspec statement-transfers): второй кошелёк
 * строки и разбор записанной операции — что отправить серверу как правило.
 */
object StatementTransfers {

    /** Второй кошелёк по серверному uuid; категория вместо кошелька — как будто его нет. */
    @JvmStatic
    fun wallet(db: SQLiteDatabase, uuid: String?): StatementRowState.Category =
        StatementRowState.account(db, uuid, true)

    /** У обоих кошельков одна валюта; нет кошелька или валюты — false. */
    @JvmStatic
    fun sameCurrency(db: SQLiteDatabase, a: Long, b: Long): Boolean {
        val c = db.rawQuery(
            "SELECT 1 FROM account_operating x JOIN account_operating y ON y.currency_id = x.currency_id" +
                " WHERE x._id = ? AND y._id = ?",
            arrayOf(a.toString(), b.toString())
        )
        c.use { return it.moveToFirst() }
    }

    /** Второй кошелёк (локальный `_id`) и направление записанного перевода. */
    class Saved internal constructor(
        @JvmField val counterId: Long,
        @JvmField val flow: String
    )

    /**
     * Что записали в окне: перевод с кошелька выписки или на него. У разновалютного
     * главная проводка идёт на мост, второй кошелёк — у связанной (`LEG`).
     *
     * @return null — это не перевод или кошелёк выписки в нём не участвует
     */
    @JvmStatic
    fun saved(db: SQLiteDatabase, operationId: Long, importWalletId: Long): Saved? {
        val c = db.rawQuery(
            "SELECT o.acc_fr_id, coalesce(l.acc_to_id, o.acc_to_id) AS dst FROM operation o" +
                " LEFT JOIN operation_link k ON k.type = 0 AND k.main_id = o._id" +
                " LEFT JOIN operation l ON l._id = k.link_id AND l.deleted_at IS NULL" +
                " JOIN account f ON f._id = o.acc_fr_id AND f.kind = 1" +
                " JOIN account t ON t._id = coalesce(l.acc_to_id, o.acc_to_id) AND t.kind = 1" +
                " WHERE o._id = ?",
            arrayOf(operationId.toString())
        )
        c.use {
            if (!it.moveToFirst()) return null
            val from = it.getLong(0)
            val to = it.getLong(1)
            if (from == to) return null
            if (from == importWalletId) return Saved(to, StatementImport.FLOW_OUT)
            if (to == importWalletId) return Saved(from, StatementImport.FLOW_IN)
            return null
        }
    }
}
