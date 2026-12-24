package com.example.wallettransactions.Activities

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.Data.WalletDbCRUD
import com.example.wallettransactions.DataItems.Accounts.AccountItem
import com.example.wallettransactions.DataItems.CurrencyConversion.CurrencyPairList
import com.example.wallettransactions.R
import com.example.wallettransactions.Singleton
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

/**
 * openspec statement-transfers, «Поступление в другой валюте»: сумма из выписки остаётся у
 * кошелька выписки, когда второй кошелёк выбирают уже в окне операции.
 */
@RunWith(RobolectricTestRunner::class)
class TransactionAmountWalletTest {

    private lateinit var context: Context
    private var controller: ActivityController<TransactionActivity>? = null
    private lateinit var card: AccountItem
    private lateinit var cash: AccountItem
    private lateinit var usd: AccountItem

    @Before
    fun setUp() {
        resetSingleton()
        context = ApplicationProvider.getApplicationContext()
        val db = Singleton.instance.getWritableDatabase(context)
        db.execSQL("UPDATE icon SET image = x'00'")
        fun id(sql: String): Int = db.rawQuery(sql, null).use { it.moveToFirst(); it.getInt(0) }
        val icon = id("SELECT _id FROM icon LIMIT 1")
        val eur = id("SELECT _id FROM currency WHERE iso_code = 'EUR'")
        WalletDbCRUD.InsertOperatingAccount(db, "Тест-карта", "", icon, eur)
        WalletDbCRUD.InsertOperatingAccount(db, "Тест-наличные", "", icon, eur)
        WalletDbCRUD.InsertOperatingAccount(db, "Тест-доллары", "", icon, id("SELECT _id FROM currency WHERE iso_code = 'USD'"))
        Singleton.instance.reloadAccounts(context)
        card = account("Тест-карта")
        cash = account("Тест-наличные")
        usd = account("Тест-доллары")
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        resetSingleton()
    }

    private fun resetSingleton() {
        for (f in arrayOf("dbHelper", "readableDatabase", "writeableDatabase", "iconList", "accounts", "currencyList")) {
            val field = Singleton::class.java.getDeclaredField(f)
            field.isAccessible = true
            field.set(Singleton.instance, null)
        }
        val pairs = Singleton::class.java.getDeclaredField("currencyPairList")
        pairs.isAccessible = true
        pairs.set(Singleton.instance, CurrencyPairList())
    }

    private fun account(name: String): AccountItem =
        Singleton.instance.getAccounts(context).allAccounts.first { it.name == name }

    private fun open(from: Int, to: Int): TransactionActivity {
        val c = Robolectric.buildActivity(TransactionActivity::class.java, Intent(context, TransactionActivity::class.java)
            .putExtra(TransactionActivity.cIsEdit, false)
            .putExtra(TransactionActivity.cKind, "transfer")
            .putExtra(TransactionActivity.cDate, "2026-12-06 12:00")
            .putExtra(TransactionActivity.cAmount, 201.19)
            .putExtra(TransactionActivity.cAmountWallet, card.id)
            .putExtra(TransactionActivity.cFrom, from)
            .putExtra(TransactionActivity.cTo, to)).create().start().resume()
        controller = c
        return c.get()
    }

    private fun pickFrom(a: TransactionActivity, item: AccountItem) {
        a.onPickTop(a.findViewById(R.id.editSlotTop))
        val request = shadowOf(a).nextStartedActivity
        shadowOf(a).receiveResult(request, Activity.RESULT_OK, Intent().putExtra(AccountPickerActivity.cAccountId, item.id))
    }

    private fun amounts(a: TransactionActivity) =
        a.findViewById<EditText>(R.id.editAmount).text.toString() to a.findViewById<EditText>(R.id.editAmountTo).text.toString()

    @Test
    fun incoming_foreignWalletPicked_amountMovesToTarget_andBack() {
        val a = open(0, card.id)
        assertEquals("201.19" to "", amounts(a))

        pickFrom(a, usd)
        assertEquals("" to "201.19", amounts(a))
        assertFalse("без суммы списания не сохранить", a.findViewById<View>(R.id.buttonSave).isEnabled)

        pickFrom(a, cash)
        assertEquals("201.19" to "", amounts(a))
    }

    @Test
    fun incoming_foreignWalletKnown_amountIsOnTargetAtOnce() {
        assertEquals("" to "201.19", amounts(open(usd.id, card.id)))
    }

    @Test
    fun outgoing_amountStaysOnSource_swapKeepsItWithWallet() {
        val a = open(card.id, usd.id)
        assertEquals("201.19", amounts(a).first)
        a.onSwapSlots(a.findViewById(R.id.btnSwapSlots))
        assertEquals("201.19", amounts(a).second)
    }
}
