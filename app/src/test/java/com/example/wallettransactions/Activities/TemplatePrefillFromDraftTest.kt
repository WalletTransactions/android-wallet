package com.example.wallettransactions.Activities

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.DataItems.Accounts.AccountItem
import com.example.wallettransactions.DataItems.Accounts.AccountOperatingItem
import com.example.wallettransactions.DataItems.CurrencyConversion.Currency
import com.example.wallettransactions.DataItems.Operations.OperationDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Date

/**
 * openspec operation-long-press-menu, design D4: «Добавить в шаблон» из ленты собирает те же
 * extras формы «Новый шаблон», что и «Сохранить как шаблон» окна операции.
 */
@RunWith(RobolectricTestRunner::class)
class TemplatePrefillFromDraftTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val rub = Currency(1, "RUB", "RUB", null, "₽", 2)

    private fun wallet(id: Int, name: String) = AccountOperatingItem(id, name, "", null, false, rub,
        AccountItem.SystemKind.NONE, AccountItem.Kind.WALLET)

    private fun category(id: Int, name: String) =
        AccountItem(id, name, "", null, false, AccountItem.SystemKind.NONE, AccountItem.Kind.CATEGORY)

    private fun draft(kind: OperationDraft.Kind, from: AccountItem, to: AccountItem, amount: Double,
                      commission: OperationDraft.Commission? = null, comment: String = "") =
        OperationDraft(kind, from, to, amount, null, comment, Date(), commission)

    @Test
    fun transferWithCommission_totalIsAmountPlusCommission_commissionIsFixed() {
        val card = wallet(10, "Карта")
        val cash = wallet(11, "Наличные")
        val fee = category(20, "Комиссии")
        val intent = OperationTemplateActivity.buildPrefillIntent(ctx,
            draft(OperationDraft.Kind.transfer, card, cash, 1500.0, OperationDraft.Commission(fee, 50.0, false)))

        assertEquals("transfer", intent.getStringExtra(OperationTemplateActivity.cPrefillKind))
        assertEquals(10, intent.getIntExtra(OperationTemplateActivity.cPrefillFrom, 0))
        assertEquals(11, intent.getIntExtra(OperationTemplateActivity.cPrefillTo, 0))
        assertEquals("1550.00", intent.getStringExtra(OperationTemplateActivity.cPrefillTotal))
        assertEquals(20, intent.getIntExtra(OperationTemplateActivity.cPrefillCommissionAccount, 0))
        assertEquals("50.00", intent.getStringExtra(OperationTemplateActivity.cPrefillCommissionAmount))
    }

    @Test
    fun expense_hasKindCommentAndTotalWithoutCommission() {
        val intent = OperationTemplateActivity.buildPrefillIntent(ctx,
            draft(OperationDraft.Kind.expense, wallet(10, "Карта"), category(21, "Продукты"), 500.0,
                comment = "Хлеб"))

        assertEquals("expense", intent.getStringExtra(OperationTemplateActivity.cPrefillKind))
        assertEquals("Хлеб", intent.getStringExtra(OperationTemplateActivity.cPrefillComment))
        assertEquals("500.00", intent.getStringExtra(OperationTemplateActivity.cPrefillTotal))
        assertNull(intent.getStringExtra(OperationTemplateActivity.cPrefillCommissionAmount))
    }

    @Test
    fun income_precisionComesFromTheWalletOnTheReceivingSide() {
        val intent = OperationTemplateActivity.buildPrefillIntent(ctx,
            draft(OperationDraft.Kind.income, category(22, "Зарплата"), wallet(10, "Карта"), 90000.0))

        assertEquals("income", intent.getStringExtra(OperationTemplateActivity.cPrefillKind))
        assertEquals("90000.00", intent.getStringExtra(OperationTemplateActivity.cPrefillTotal))
    }

    @Test
    fun zeroAmount_meansNoTotal() {
        val intent = OperationTemplateActivity.buildPrefillIntent(ctx,
            draft(OperationDraft.Kind.expense, wallet(10, "Карта"), category(21, "Продукты"), 0.0))

        assertNull(intent.getStringExtra(OperationTemplateActivity.cPrefillTotal))
    }
}
