package com.example.wallettransactions.DataItems.Operations

import com.example.wallettransactions.DataItems.Accounts.AccountItem
import java.util.Date

/**
 * Операция, разобранная на поля окна «Операция» (openspec operation-long-press-menu, design D2).
 *
 * Лента хранит [OperationItem] — главную проводку с подвешенными [OperationItem.LinkedLeg]
 * (вторая нога разновалютного перевода) и [OperationItem.LinkedCommission] (комиссия). Окно
 * операции, «Дублировать» и «Добавить в шаблон» читают одно и то же — этот разбор, поэтому
 * не могут разойтись между собой. Класс чистый: без Android-ресурсов и базы.
 */
class OperationDraft(
    val kind: Kind,
    /** «Откуда» окна: у расхода и перевода — кошелёк списания, у дохода — категория. */
    val from: AccountItem,
    /**
     * «Куда» окна. У разновалютного перевода — настоящий кошелёк-получатель со второй ноги, а
     * не категория-мост главной проводки.
     */
    val to: AccountItem,
    /** Сумма главной проводки — в валюте «Откуда». */
    val amount: Double,
    /** Сумма получателя в его валюте; только у разновалютного перевода. */
    val amountTo: Double?,
    val comment: String,
    val date: Date,
    val commission: Commission?
) {
    /** Вид операции; имена совпадают с `TransactionActivity.cKind` и `DataFilter.OperationKind`. */
    enum class Kind(val extra: String) {
        expense("expense"),
        income("income"),
        transfer("transfer")
    }

    /** Комиссия за перевод — отдельная проводка на выбранную категорию. */
    class Commission(
        /** Категория, на которую записана комиссия. */
        val account: AccountItem,
        val amount: Double,
        /** Комиссия списана с кошелька-получателя, а не с источника. */
        val fromDest: Boolean
    )

    /** Разновалютный перевод: есть вторая нога и сумма получателя. */
    val isCrossCurrency: Boolean get() = amountTo != null

    /**
     * Общая сумма для шаблона: сумма операции плюс комиссия (комиссия в шаблоне — шаг «фикс»).
     * Нулевая или пустая сумма — `null`: шаблон без общей суммы.
     */
    fun templateTotal(): Double? = templateTotal(amount, commission?.amount ?: 0.0)

    companion object {

        /**
         * Общая сумма шаблона из суммы операции и комиссии: их сумма; не положительная сумма
         * операции — `null` (у шаблона общей суммы нет). Общий расчёт кнопки окна «Сохранить как
         * шаблон» и пункта меню ленты «Добавить в шаблон».
         */
        @JvmStatic
        fun templateTotal(amount: Double, commission: Double): Double? {
            if (amount <= 0) return null
            return amount + maxOf(0.0, commission)
        }

        /** Тип операции по счетам: у кошелька `isOperatingAccount` == true. */
        @JvmStatic
        fun deriveKind(from: AccountItem?, to: AccountItem?): Kind {
            val fromWallet = from != null && from.isOperatingAccount
            val toWallet = to != null && to.isOperatingAccount
            if (fromWallet && toWallet) return Kind.transfer
            if (!fromWallet && toWallet) return Kind.income
            return Kind.expense
        }

        /**
         * Разбирает [item] со связанными проводками. Есть вторая нога — «Перевод» с её кошельком
         * в «Куда» (главная проводка идёт на категорию-мост и сама на перевод не похожа);
         * иначе вид выводится по счетам. Комиссия списана с получателя, если её проводка
         * идёт с кошелька «Куда».
         */
        @JvmStatic
        fun fromItem(item: OperationItem): OperationDraft {
            val leg = item.LinkedLeg
            val to = leg?.AccTo ?: item.AccTo
            val kind = if (leg != null) Kind.transfer else deriveKind(item.AccFrom, item.AccTo)
            val commission = item.LinkedCommission?.let {
                Commission(it.AccTo, it.Amount, it.AccFrom.id == to.id)
            }
            return OperationDraft(kind, item.AccFrom, to, item.Amount, leg?.Amount,
                item.Comment ?: "", item.Date, commission)
        }
    }
}
