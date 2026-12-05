package com.example.wallettransactions.Data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.Activities.BalanceAdjustDialog
import com.example.wallettransactions.AppSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private typealias AdjRes = WalletDbCRUD.AdjustmentResult

/** openspec balance-adjustment: направление и сумма проводки, нуль, округление, дата, видимость пункта меню. */
@RunWith(RobolectricTestRunner::class)
class BalanceAdjustmentDbTest {

    private lateinit var helper: WalletDbHelper
    private lateinit var db: SQLiteDatabase
    private var iconId: Long = 0
    private var rub = 0
    private var cash = 0
    private var other = 0
    private var salary = 0

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("wallet.db")
        AppSettings.setLedgerRereadPending(context, false)
        helper = WalletDbHelper(context)
        db = helper.writableDatabase
        db.execSQL("DELETE FROM operation_link")
        db.execSQL("DELETE FROM operation")
        db.execSQL("DELETE FROM operation_template")
        db.execSQL("DELETE FROM account_asset")
        db.execSQL("DELETE FROM account_operating")
        db.execSQL("DELETE FROM account")
        db.execSQL("DELETE FROM currency_conversion")
        db.execSQL("DELETE FROM currency_pair_rate")
        db.execSQL("DELETE FROM currency_pair")
        db.execSQL("DELETE FROM currency")
        db.execSQL("DELETE FROM icon")
        iconId = insert("icon", "name", "test_icon", "image", byteArrayOf(0), "icon_type", 1)
        rub = insert("currency", "name", "Ruble", "iso_code", "RUB", "icon_id", iconId, "symbol", "R").toInt()
        cash = WalletDbCRUD.InsertOperatingAccount(db, "Cash", "", iconId.toInt(), rub).toInt()
        other = category("Other")
        salary = category("Salary")
    }

    @After
    fun tearDown() {
        helper.close()
    }

    @Test
    fun up_incomeCategoryToWallet() {
        op("2026-11-01 10:00", salary, cash, 100.0)
        assertEquals(AdjRes.written, adjust(130.5, "2026-11-02"))
        assertEquals(30.5, doubleQuery("SELECT amount FROM operation WHERE acc_fr_id=$salary AND acc_to_id=$cash ORDER BY _id DESC LIMIT 1"), 0.0)
        assertEquals(130.5, WalletDbLoader.LoadAccountBalance(db, cash), 0.0)
    }

    @Test
    fun down_walletToExpenseCategory_andNegativeBalanceAllowed() {
        op("2026-11-01 10:00", salary, cash, 100.0)
        assertEquals(AdjRes.written, adjust(-20.0, "2026-11-02"))
        assertEquals(120.0, doubleQuery("SELECT amount FROM operation WHERE acc_fr_id=$cash AND acc_to_id=$other"), 0.0)
        assertEquals(-20.0, WalletDbLoader.LoadAccountBalance(db, cash), 0.0)
    }

    @Test
    fun equal_writesNothing() {
        op("2026-11-01 10:00", salary, cash, 100.0)
        assertEquals(AdjRes.unchanged, adjust(100.0, "2026-11-02"))
        assertEquals(1, intQuery("SELECT count(*) FROM operation"))
    }

    @Test
    fun backdated_deltaFromBalanceOnThatDay_endOfDay() {
        op("2026-11-01 10:00", salary, cash, 100.0)
        op("2026-11-05 10:00", salary, cash, 50.0)
        assertEquals(AdjRes.written, adjust(90.0, "2026-11-02"))
        assertEquals(10.0, doubleQuery("SELECT amount FROM operation WHERE acc_fr_id=$cash AND acc_to_id=$other"), 0.0)
        assertEquals(1, intQuery("SELECT count(*) FROM operation WHERE date='2026-11-02 23:59'"))
    }

    @Test
    fun noCategory_failed() {
        assertEquals(AdjRes.failed, WalletDbCRUD.WriteBalanceAdjustment(db, cash, 0, "2026-11-02", 5.0, 2, ""))
    }

    @Test
    fun delta_roundedToPrecision() {
        assertEquals(0.0, WalletDbCRUD.BalanceDelta(10.0, 10.004, 2), 0.0)
        assertEquals(0.01, WalletDbCRUD.BalanceDelta(10.0, 10.005, 2), 0.0)
    }

    @Test
    fun menuOffered_onlyForLiveOrdinaryWallet() {
        assertTrue(BalanceAdjustDialog.Menu.isOffered(true, false, false, false))
        assertFalse(BalanceAdjustDialog.Menu.isOffered(false, false, false, false))
        assertFalse(BalanceAdjustDialog.Menu.isOffered(true, true, false, false))
        assertFalse(BalanceAdjustDialog.Menu.isOffered(true, false, true, false))
        assertFalse(BalanceAdjustDialog.Menu.isOffered(true, false, false, true))
    }

    @Test
    fun kindForDelta() {
        assertEquals(1, BalanceAdjustDialog.kindForDelta(5.0))
        assertEquals(0, BalanceAdjustDialog.kindForDelta(-5.0))
        assertEquals(-1, BalanceAdjustDialog.kindForDelta(0.0))
    }

    private fun adjust(newBalance: Double, day: String): AdjRes {
        val category = if (newBalance > WalletDbLoader.LoadAccountBalanceAt(db, cash, "$day 23:59")) salary else other
        return WalletDbCRUD.WriteBalanceAdjustment(db, cash, category, day, newBalance, 2, "c")
    }

    private fun category(name: String): Int {
        return insert(
            "account", "name", name, "comment", "", "icon_id", iconId,
            "system_kind", 0, "kind", 0, "uuid", java.util.UUID.randomUUID().toString()
        ).toInt()
    }

    private fun op(date: String, from: Int, to: Int, amount: Double): Long {
        return WalletDbCRUD.InsertOperation(db, date, from, to, amount, "")
    }

    private fun intQuery(sql: String): Int {
        val c = db.rawQuery(sql, null)
        try {
            assertTrue(sql, c.moveToFirst())
            return c.getInt(0)
        } finally {
            c.close()
        }
    }

    private fun doubleQuery(sql: String): Double {
        val c = db.rawQuery(sql, null)
        try {
            assertTrue(sql, c.moveToFirst())
            return c.getDouble(0)
        } finally {
            c.close()
        }
    }

    private fun insert(table: String, vararg kv: Any): Long {
        val cv = ContentValues()
        var i = 0
        while (i < kv.size) {
            val key = kv[i] as String
            val value = kv[i + 1]
            when (value) {
                is Int -> cv.put(key, value)
                is Long -> cv.put(key, value)
                is Double -> cv.put(key, value)
                is ByteArray -> cv.put(key, value)
                else -> cv.put(key, value as String)
            }
            i += 2
        }
        return db.insertOrThrow(table, null, cv)
    }

    companion object {
        private const val COMMENT = "Wallet archived"
    }
}
