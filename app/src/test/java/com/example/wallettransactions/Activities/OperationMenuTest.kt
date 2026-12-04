package com.example.wallettransactions.Activities

import com.example.wallettransactions.DataItems.Accounts.AccountItem
import com.example.wallettransactions.DataItems.Accounts.AccountOperatingItem
import com.example.wallettransactions.DataItems.CurrencyConversion.Currency
import com.example.wallettransactions.DataItems.Operations.OperationItem
import com.example.wallettransactions.Data.DebtLabels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

/**
 * openspec operation-long-press-menu, спека operations-feed «Меню операции по долгому
 * нажатию»: какие пункты предлагает строка. Чистая логика, без Android-окружения.
 */
class OperationMenuTest {

    companion object {
        private var nextId = 1
        private val rub = Currency(900, "RUB", "RUB", null, "₽", 2)

        private fun wallet(name: String): AccountOperatingItem =
            AccountOperatingItem(nextId++, name, "", null, false, rub, AccountItem.SystemKind.NONE, AccountItem.Kind.WALLET)

        private fun debtWallet(name: String): AccountOperatingItem {
            val w = wallet(name)
            w.setDebt(AccountOperatingItem.DebtInfo(null, "", null))
            return w
        }

        private fun category(name: String, systemKind: AccountItem.SystemKind = AccountItem.SystemKind.NONE): AccountItem =
            AccountItem(nextId++, name, "", null, false, systemKind, AccountItem.Kind.CATEGORY)

        private fun op(from: AccountItem, to: AccountItem): OperationItem =
            OperationItem(nextId++, Date(), from, to, 100.0, null, "")
    }

    private val all = listOf(
        OperationMenu.Action.EDIT, OperationMenu.Action.DUPLICATE,
        OperationMenu.Action.ADD_TO_TEMPLATE, OperationMenu.Action.DELETE)
    private val editAndDelete = listOf(OperationMenu.Action.EDIT, OperationMenu.Action.DELETE)

    @Test
    fun expense_offersAllFourActions() {
        assertEquals(all, OperationMenu.actionsFor(op(wallet("Карта"), category("Продукты"))))
    }

    @Test
    fun income_andTransferBetweenWallets_offerAllFourActions() {
        assertEquals(all, OperationMenu.actionsFor(op(category("Зарплата"), wallet("Карта"))))
        assertEquals(all, OperationMenu.actionsFor(op(wallet("Карта"), wallet("Наличные"))))
    }

    @Test
    fun revaluation_isAnOrdinaryOperation() {
        val asset = wallet("Квартира")
        val item = op(category("Переоценка", AccountItem.SystemKind.REVALUATION), asset)
        assertTrue(item.isRevaluation)
        assertEquals(all, OperationMenu.actionsFor(item))
    }

    @Test
    fun loanToDebtWallet_offersOnlyEditAndDelete() {
        assertEquals(editAndDelete, OperationMenu.actionsFor(op(wallet("Карта"), debtWallet("Вася · RUB"))))
        assertEquals(editAndDelete, OperationMenu.actionsFor(op(debtWallet("Петя · RUB"), wallet("Карта"))))
    }

    @Test
    fun rowWithDebtLabel_offersOnlyEditAndDelete() {
        val item = op(wallet("Карта"), wallet("Наличные"))
        item.DebtLabel = DebtLabels.Label.GAVE
        assertEquals(editAndDelete, OperationMenu.actionsFor(item))
    }

    @Test
    fun crossCurrencyTransferToDebtWallet_isDebtByTheSecondLeg() {
        val bridge = category("Transfer", AccountItem.SystemKind.TRANSFER)
        val main = op(wallet("Карта"), bridge)
        main.LinkedLeg = op(bridge, debtWallet("Вася · USD"))
        assertTrue(OperationMenu.isDebt(main))
        assertEquals(editAndDelete, OperationMenu.actionsFor(main))
    }

    @Test
    fun ordinaryTransfer_isNotDebt() {
        assertFalse(OperationMenu.isDebt(op(wallet("Карта"), wallet("Наличные"))))
    }
}
