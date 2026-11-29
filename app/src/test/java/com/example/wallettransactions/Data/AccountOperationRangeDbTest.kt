package com.example.wallettransactions.Data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.AppSettings
import com.example.wallettransactions.DateUtils
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * openspec rates-clear-and-similar-filter, задачи 3.1–3.2: настройка «Все операции по счёту»
 * и период от первой до последней операции счёта.
 */
@RunWith(RobolectricTestRunner::class)
class AccountOperationRangeDbTest {

    private lateinit var context: Context
    private lateinit var helper: WalletDbHelper
    private lateinit var db: SQLiteDatabase
    private var iconId = 0L
    private var card = 0
    private var cash = 0
    private var food = 0
    private var hobby = 0

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("wallet.db")
        AppSettings.setLedgerRereadPending(context, false)
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        helper = WalletDbHelper(context)
        db = helper.writableDatabase
        for (t in arrayOf("operation_link", "operation", "operation_template", "account_asset",
                "account_operating", "account", "currency_conversion", "currency_pair_rate",
                "currency_pair", "currency", "icon")) {
            db.execSQL("DELETE FROM $t")
        }
        iconId = db.insertOrThrow("icon", null, ContentValues().apply {
            put("name", "test_icon"); put("image", byteArrayOf(0)); put("icon_type", 1)
        })
        db.insertOrThrow("icon", null, ContentValues().apply {
            put("name", "unknown"); put("image", byteArrayOf(0)); put("icon_type", 1)
        })
        val rub = db.insertOrThrow("currency", null, ContentValues().apply {
            put("name", "Рубль"); put("iso_code", "RUB"); put("icon_id", iconId); put("symbol", "₽")
        }).toInt()
        card = WalletDbCRUD.InsertOperatingAccount(db, "Карта", "", iconId.toInt(), rub).toInt()
        cash = WalletDbCRUD.InsertOperatingAccount(db, "Наличные", "", iconId.toInt(), rub).toInt()
        food = category("Продукты")
        hobby = category("Хобби")
    }

    @After
    fun tearDown() {
        helper.close()
    }

    private fun category(name: String): Int = db.insertOrThrow("account", null, ContentValues().apply {
        put("name", name); put("comment", ""); put("icon_id", iconId); put("system_kind", 0)
        put("kind", 0); put("uuid", java.util.UUID.randomUUID().toString())
    }).toInt()

    @Test
    fun settingIsOffByDefaultAndPersists() {
        assertFalse(AppSettings.isAccountFilterAllTime(context))
        AppSettings.setAccountFilterAllTime(context, true)
        assertTrue(AppSettings.isAccountFilterAllTime(context))
        AppSettings.setAccountFilterAllTime(context, false)
        assertFalse(AppSettings.isAccountFilterAllTime(context))
    }

    @Test
    fun rangeCoversFirstAndLastOperationOnEitherSide() {
        WalletDbCRUD.InsertOperation(db, "2026-03-15 09:00", card, food, 100.0, "")
        WalletDbCRUD.InsertOperation(db, "2026-05-01 10:00", cash, card, 50.0, "") // карта — «куда»
        WalletDbCRUD.InsertOperation(db, "2026-11-20 18:30", card, food, 70.0, "")
        WalletDbCRUD.InsertOperation(db, "2020-01-01 00:00", cash, food, 10.0, "") // чужая операция

        val range = WalletDbLoader.LoadAccountOperationRange(db, card)

        assertNotNull(range)
        assertEquals(DateUtils.StrToDate("2026-03-15 09:00"), range!!.first)
        assertEquals(DateUtils.StrToDate("2026-11-20 18:30"), range.second)
    }

    @Test
    fun categoryRangeUsesItsOwnOperations() {
        WalletDbCRUD.InsertOperation(db, "2026-03-15 09:00", card, food, 100.0, "")
        WalletDbCRUD.InsertOperation(db, "2026-05-01 10:00", card, hobby, 50.0, "")

        val range = WalletDbLoader.LoadAccountOperationRange(db, hobby)

        assertEquals(DateUtils.StrToDate("2026-05-01 10:00"), range!!.first)
        assertEquals(DateUtils.StrToDate("2026-05-01 10:00"), range.second)
    }

    @Test
    fun accountWithoutOperationsHasNoRange() {
        WalletDbCRUD.InsertOperation(db, "2026-03-15 09:00", card, food, 100.0, "")
        assertNull(WalletDbLoader.LoadAccountOperationRange(db, hobby))
    }

    @Test
    fun deletedOperationsAreIgnored() {
        WalletDbCRUD.InsertOperation(db, "2020-01-01 00:00", card, food, 100.0, "")
        WalletDbCRUD.InsertOperation(db, "2026-05-01 10:00", card, food, 50.0, "")
        db.execSQL("UPDATE operation SET deleted_at = 1 WHERE date = '2020-01-01 00:00'")

        val range = WalletDbLoader.LoadAccountOperationRange(db, card)

        assertEquals(DateUtils.StrToDate("2026-05-01 10:00"), range!!.first)
    }
}
