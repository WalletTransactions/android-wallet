package com.example.wallettransactions.Data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** openspec rates-clear-and-similar-filter, задача 2.1: мягкая очистка курсов пары за период. */
@RunWith(RobolectricTestRunner::class)
class ClearRatesDbTest {

    private lateinit var helper: WalletDbHelper
    private lateinit var db: SQLiteDatabase
    private var pairA = 0
    private var pairB = 0

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase("wallet.db")
        helper = WalletDbHelper(context)
        db = helper.writableDatabase
        // Чистый лист: курсы стартового набора гасим, берём две живые пары.
        db.execSQL("UPDATE currency_pair_rate SET deleted_at = 1")
        val c = db.rawQuery("SELECT _id, symbol FROM currency_pair WHERE deleted_at IS NULL ORDER BY _id LIMIT 2", null)
        val symbols = ArrayList<String>()
        try {
            c.moveToNext(); pairA = c.getInt(0); symbols.add(c.getString(1))
            c.moveToNext(); pairB = c.getInt(0); symbols.add(c.getString(1))
        } finally {
            c.close()
        }
        for (d in listOf("2026-10-30", "2026-11-01", "2026-11-15", "2026-11-30", "2026-12-01"))
            WalletDbCRUD.InsertOrReplaceRate(db, symbols[0], d, 90.0)
        WalletDbCRUD.InsertOrReplaceRate(db, symbols[1], "2026-11-15", 1.1)
    }

    @After
    fun tearDown() {
        helper.close()
    }

    private fun live(pair: Int): Int =
        WalletDbLoader.CountRatesInRange(db, pair, "0000-01-01", "9999-12-31")

    @Test
    fun countIsInclusiveOnBothEnds() {
        assertEquals(3, WalletDbLoader.CountRatesInRange(db, pairA, "2026-11-01", "2026-11-30"))
    }

    @Test
    fun clearDeletesOnlyThePairAndPeriod() {
        val deleted = WalletDbCRUD.DeleteRatesInRange(db, pairA, "2026-11-01", "2026-11-30")

        assertEquals(3, deleted)
        // Вне периода у той же пары и у другой пары — на месте.
        assertEquals(2, live(pairA))
        assertEquals(1, live(pairB))
    }

    @Test
    fun clearMarksRowsForSync() {
        WalletDbCRUD.DeleteRatesInRange(db, pairA, "2026-11-01", "2026-11-30")

        val c = db.rawQuery("SELECT dirty, deleted_at FROM currency_pair_rate " +
                "WHERE currency_pair_id = ? AND date = '2026-11-15'", arrayOf(pairA.toString()))
        try {
            c.moveToFirst()
            assertEquals(1, c.getInt(0))
            assertEquals(false, c.isNull(1))
        } finally {
            c.close()
        }
    }

    @Test
    fun secondClearDeletesNothing() {
        WalletDbCRUD.DeleteRatesInRange(db, pairA, "2026-11-01", "2026-11-30")
        assertEquals(0, WalletDbCRUD.DeleteRatesInRange(db, pairA, "2026-11-01", "2026-11-30"))
    }

    @Test
    fun clearedDayCanBeLoadedAgain() {
        WalletDbCRUD.DeleteRatesInRange(db, pairA, "2026-11-01", "2026-11-30")
        val symbol = db.rawQuery("SELECT symbol FROM currency_pair WHERE _id = ?", arrayOf(pairA.toString())).use {
            it.moveToFirst(); it.getString(0)
        }
        WalletDbCRUD.InsertOrReplaceRate(db, symbol, "2026-11-15", 91.5)

        assertEquals(1, WalletDbLoader.CountRatesInRange(db, pairA, "2026-11-01", "2026-11-30"))
    }
}
