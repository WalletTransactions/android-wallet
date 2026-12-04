package com.example.wallettransactions.DataItems.Operations

import com.example.wallettransactions.DataItems.Accounts.AccountItem
import com.example.wallettransactions.DataItems.Accounts.AccountOperatingItem
import com.example.wallettransactions.DataItems.CurrencyConversion.Currency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

/**
 * openspec operation-long-press-menu, design D2: разбор операции ленты в поля окна. Чистая
 * логика — главную проводку, вторую ногу и комиссию собираем руками, как их собрал бы
 * `WalletDbLoader.AttachLinksTo`.
 */
class OperationDraftTest {

    companion object {
        private const val EPS = 0.0001
        private var nextId = 1

        private fun currency(iso: String): Currency = Currency(nextId++, iso, iso, null, iso, 2)

        private fun wallet(name: String, currency: Currency): AccountOperatingItem =
            AccountOperatingItem(nextId++, name, "", null, false, currency,
                AccountItem.SystemKind.NONE, AccountItem.Kind.WALLET)

        private fun category(name: String, systemKind: AccountItem.SystemKind = AccountItem.SystemKind.NONE): AccountItem =
            AccountItem(nextId++, name, "", null, false, systemKind, AccountItem.Kind.CATEGORY)

        private fun op(from: AccountItem, to: AccountItem, amount: Double, comment: String? = "",
                       date: Date = Date()): OperationItem =
            OperationItem(nextId++, date, from, to, amount, null, comment)
    }

    private val rub = currency("RUB")
    private val eur = currency("EUR")

    @Test
    fun expense_isTakenFromAccounts() {
        val card = wallet("Карта", rub)
        val food = category("Продукты")
        val when1 = Date(1_700_000_000_000L)
        val d = OperationDraft.fromItem(op(card, food, 500.0, "Хлеб", when1))

        assertEquals(OperationDraft.Kind.expense, d.kind)
        assertSame(card, d.from)
        assertSame(food, d.to)
        assertEquals(500.0, d.amount, EPS)
        assertEquals("Хлеб", d.comment)
        assertEquals(when1, d.date)
        assertNull(d.amountTo)
        assertNull(d.commission)
        assertFalse(d.isCrossCurrency)
    }

    @Test
    fun income_isTakenFromAccounts() {
        val card = wallet("Карта", rub)
        val salary = category("Зарплата")
        val d = OperationDraft.fromItem(op(salary, card, 90000.0))

        assertEquals(OperationDraft.Kind.income, d.kind)
        assertSame(salary, d.from)
        assertSame(card, d.to)
    }

    @Test
    fun sameCurrencyTransfer_withoutCommission() {
        val d = OperationDraft.fromItem(op(wallet("Карта", rub), wallet("Наличные", rub), 1500.0, null))

        assertEquals(OperationDraft.Kind.transfer, d.kind)
        assertEquals("пустой комментарий вместо null", "", d.comment)
        assertNull(d.amountTo)
        assertNull(d.commission)
    }

    @Test
    fun crossCurrencyTransfer_takesRecipientAndSecondAmountFromLeg() {
        val from = wallet("Revolut EUR", eur)
        val to = wallet("Тинькофф", rub)
        val bridge = category("Transfer", AccountItem.SystemKind.TRANSFER)
        val main = op(from, bridge, 100.0)
        main.LinkedLeg = op(bridge, to, 9512.35)

        val d = OperationDraft.fromItem(main)

        assertEquals("главная проводка идёт на мост, но это перевод", OperationDraft.Kind.transfer, d.kind)
        assertSame(from, d.from)
        assertSame("«Куда» — кошелёк второй ноги, не мост", to, d.to)
        assertEquals(100.0, d.amount, EPS)
        assertEquals(9512.35, d.amountTo!!, EPS)
        assertTrue(d.isCrossCurrency)
    }

    @Test
    fun commissionFromSource_isNotFromDest() {
        val card = wallet("Карта", rub)
        val cash = wallet("Наличные", rub)
        val fee = category("Комиссии")
        val main = op(card, cash, 1500.0)
        main.LinkedCommission = op(card, fee, 50.0)

        val c = OperationDraft.fromItem(main).commission
        assertNotNull(c)
        assertSame(fee, c!!.account)
        assertEquals(50.0, c.amount, EPS)
        assertFalse("комиссия списана с источника", c.fromDest)
    }

    @Test
    fun commissionFromDestination_isFromDest() {
        val card = wallet("Карта", rub)
        val cash = wallet("Наличные", rub)
        val fee = category("Комиссии")
        val main = op(card, cash, 1500.0)
        main.LinkedCommission = op(cash, fee, 50.0)

        assertTrue(OperationDraft.fromItem(main).commission!!.fromDest)
    }

    @Test
    fun crossCurrencyWithCommission_sideIsComparedWithRealRecipient() {
        val from = wallet("Revolut EUR", eur)
        val to = wallet("Тинькофф", rub)
        val bridge = category("Transfer", AccountItem.SystemKind.TRANSFER)
        val fee = category("Комиссии")
        val main = op(from, bridge, 100.0)
        main.LinkedLeg = op(bridge, to, 9512.35)
        main.LinkedCommission = op(to, fee, 30.0)

        val d = OperationDraft.fromItem(main)

        assertTrue("комиссия с кошелька-получателя, а не с моста", d.commission!!.fromDest)
        assertEquals(9512.35, d.amountTo!!, EPS)
    }

    @Test
    fun templateTotal_isAmountPlusCommission() {
        val card = wallet("Карта", rub)
        val cash = wallet("Наличные", rub)
        val main = op(card, cash, 1500.0)
        main.LinkedCommission = op(card, category("Комиссии"), 50.0)

        assertEquals(1550.0, OperationDraft.fromItem(main).templateTotal()!!, EPS)
    }

    @Test
    fun templateTotal_withoutCommission_isAmount() {
        assertEquals(500.0,
            OperationDraft.fromItem(op(wallet("Карта", rub), category("Продукты"), 500.0)).templateTotal()!!, EPS)
    }

    @Test
    fun templateTotal_zeroAmount_isNull() {
        assertNull(OperationDraft.fromItem(op(wallet("Карта", rub), category("Продукты"), 0.0)).templateTotal())
    }
}
