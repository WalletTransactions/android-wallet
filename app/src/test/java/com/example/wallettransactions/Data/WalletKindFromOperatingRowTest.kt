package com.example.wallettransactions.Data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.AppSettings
import com.example.wallettransactions.DataItems.Accounts.AccountItem
import com.example.wallettransactions.DataItems.Accounts.AccountList
import com.example.wallettransactions.DataItems.Accounts.AccountOperatingItem
import com.example.wallettransactions.DataItems.CurrencyConversion.CurrencyList
import com.example.wallettransactions.DataItems.IconList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Строка в `account_operating` — кошелёк, что бы ни лежало в `account.kind`.
 *
 * Найдено на QA-планшете: «Cash» пришёл с сервера с kind = 0 при живой строке в
 * account_operating. Вкладка «Кошельки» (читает по account_operating) его показывала, а список
 * кошельков при вводе операции и справочник — нет: `isOperatingAccount` читает `kind`, и
 * «Cash» оказывался среди статей расхода.
 */
@RunWith(RobolectricTestRunner::class)
class WalletKindFromOperatingRowTest {

    private lateinit var context: Context
    private lateinit var helper: WalletDbHelper
    private lateinit var db: SQLiteDatabase
    private var iconId = 0L
    private var eur = 0L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("wallet.db")
        AppSettings.setLedgerRereadPending(context, false)
        helper = WalletDbHelper(context)
        db = helper.writableDatabase
        for (t in listOf(
            "operation_link", "operation", "operation_template", "account_asset",
            "account_operating", "account", "currency_conversion", "currency_pair_rate",
            "currency_pair", "currency", "icon"
        )) db.execSQL("DELETE FROM $t")
        iconId = insert("icon", "name" to "test_icon", "image" to byteArrayOf(0), "icon_type" to 1)
        insert("icon", "name" to "unknown", "image" to byteArrayOf(0), "icon_type" to 1)
        eur = insert("currency", "name" to "Евро", "iso_code" to "EUR", "icon_id" to iconId, "symbol" to "€")
    }

    @After
    fun tearDown() {
        helper.close()
    }

    @Test
    fun operatingRow_withKindCategory_isLoadedAsWallet() {
        val id = insertAccount("Cash", kind = AccountItem.Kind.CATEGORY.value)
        insert("account_operating", "_id" to id, "currency_id" to eur)

        val account = load().getAccountById(id.toInt())!!

        assertTrue("кошелёк по строке account_operating", account is AccountOperatingItem)
        assertTrue("isOperatingAccount, несмотря на kind = 0", account.isOperatingAccount)
        assertEquals(AccountItem.Kind.WALLET, account.kind)
    }

    @Test
    fun operatingRow_withKindWallet_stillWallet() {
        val id = insertAccount("Card", kind = AccountItem.Kind.WALLET.value)
        insert("account_operating", "_id" to id, "currency_id" to eur)

        assertTrue(load().getAccountById(id.toInt())!!.isOperatingAccount)
    }

    @Test
    fun plainCategory_staysCategory() {
        val id = insertAccount("Продукты", kind = AccountItem.Kind.CATEGORY.value)

        val account = load().getAccountById(id.toInt())!!

        assertFalse(account.isOperatingAccount)
        assertEquals(AccountItem.Kind.CATEGORY, account.kind)
    }

    @Test
    fun walletReloadInPlace_healsKindOfAlreadyLoadedAccount() {
        // Повторная загрузка (пересчёт кэша справочников) обновляет уже созданный объект.
        val id = insertAccount("Cash", kind = AccountItem.Kind.CATEGORY.value)
        insert("account_operating", "_id" to id, "currency_id" to eur)
        val accounts = load()
        WalletDbLoader.LoadAccounts(db, accounts, currencies(), icons(), null)

        assertTrue(accounts.getAccountById(id.toInt())!!.isOperatingAccount)
    }

    private fun insertAccount(name: String, kind: Int): Long =
        insert(
            "account", "name" to name, "comment" to "", "icon_id" to iconId,
            "kind" to kind, "category_kind" to 2
        )

    private fun icons(): IconList {
        val icons = IconList()
        WalletDbLoader.LoadIcons(db, icons)
        return icons
    }

    private fun currencies(): CurrencyList {
        val list = CurrencyList()
        WalletDbLoader.LoadCurrencyList(db, list, icons())
        return list
    }

    private fun load(): AccountList {
        val accounts = AccountList()
        WalletDbLoader.LoadAccounts(db, accounts, currencies(), icons(), null)
        return accounts
    }

    private fun insert(table: String, vararg kv: Pair<String, Any>): Long {
        val cv = ContentValues()
        for ((key, value) in kv) {
            when (value) {
                is Int -> cv.put(key, value)
                is Long -> cv.put(key, value)
                is ByteArray -> cv.put(key, value)
                else -> cv.put(key, value as String)
            }
        }
        return db.insertOrThrow(table, null, cv)
    }
}
