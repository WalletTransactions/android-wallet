package com.example.wallettransactions.Data

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Миграция v95 (openspec rates-clear-and-similar-filter, задача 2.0): `currency_pair_rate`
 * теряет PRIMARY KEY `(пара, дата)`, живой курс на дату держит частичный уникальный индекс —
 * удалённая строка дату больше не занимает.
 */
@RunWith(RobolectricTestRunner::class)
class RateKeyMigrationTest {

    private lateinit var helper: WalletDbHelper
    private lateinit var db: SQLiteDatabase
    private var pair = 0
    private var symbol = ""

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("wallet.db")
        helper = WalletDbHelper(context)
        db = helper.writableDatabase
        db.rawQuery("SELECT _id, symbol FROM currency_pair WHERE deleted_at IS NULL LIMIT 1", null).use {
            it.moveToFirst(); pair = it.getInt(0); symbol = it.getString(1)
        }
        db.execSQL("DELETE FROM currency_pair_rate")
        downgradeRateTableToV94()
    }

    @After
    fun tearDown() {
        helper.close()
    }

    /** Схема v94: таблица курсов с PRIMARY KEY (пара, дата), без индекса живых. */
    private fun downgradeRateTableToV94() {
        db.execSQL("DROP INDEX IF EXISTS uq_currency_pair_rate_live")
        db.execSQL("ALTER TABLE currency_pair_rate RENAME TO currency_pair_rate_tmp")
        db.execSQL("CREATE TABLE currency_pair_rate (currency_pair_id integer, date DATETIME, " +
                "rate DECIMAL(12,5), uuid TEXT, dirty INTEGER NOT NULL DEFAULT 0, deleted_at INTEGER, " +
                "updated_by_device TEXT, CONSTRAINT pk_currency_pair_rate PRIMARY KEY (currency_pair_id, date), " +
                "FOREIGN KEY (currency_pair_id) REFERENCES currency_pair (_id))")
        db.execSQL("DROP TABLE currency_pair_rate_tmp")
    }

    private fun addRate(date: String, rate: Double, uuid: String, dirty: Int = 0, deletedAt: Long? = null) {
        db.execSQL("INSERT INTO currency_pair_rate (currency_pair_id, date, rate, uuid, dirty, deleted_at) " +
                "VALUES (?, ?, ?, ?, ?, ?)", arrayOf(pair, date, rate, uuid, dirty, deletedAt))
    }

    private fun upgrade() = helper.onUpgrade(db, 94, 95)

    private fun count(where: String): Int =
        db.rawQuery("SELECT COUNT(*) FROM currency_pair_rate WHERE $where", null).use { it.moveToFirst(); it.getInt(0) }

    @Test
    fun oldKeyBlocksSecondRowOnSameDate() {
        addRate("2026-11-15", 90.0, "u1", deletedAt = 5)
        try {
            addRate("2026-11-15", 91.0, "u2")
            fail("старая схема должна отвергать вторую строку на дату")
        } catch (expected: SQLiteConstraintException) {
        }
    }

    @Test
    fun dataSurvivesRebuild() {
        addRate("2026-11-14", 89.0, "u0", dirty = 0)
        addRate("2026-11-15", 90.0, "u1", dirty = 1, deletedAt = 5)

        upgrade()

        assertEquals(2, count("1=1"))
        db.rawQuery("SELECT rate, uuid, dirty, deleted_at FROM currency_pair_rate WHERE date = '2026-11-15'", null).use {
            assertTrue(it.moveToFirst())
            assertEquals(90.0, it.getDouble(0), 0.0001)
            assertEquals("u1", it.getString(1))
            assertEquals(1, it.getInt(2))
            assertEquals(5L, it.getLong(3))
        }
    }

    @Test
    fun liveRowCanSitNextToDeletedOneOnSameDate() {
        addRate("2026-11-15", 90.0, "u1", deletedAt = 5)
        upgrade()

        // Ровно сценарий «очистили период и загрузили его заново».
        WalletDbCRUD.InsertOrReplaceRate(db, symbol, "2026-11-15", 91.5)

        assertEquals(1, count("date = '2026-11-15' AND deleted_at IS NULL"))
        assertEquals(1, count("date = '2026-11-15' AND deleted_at IS NOT NULL"))
    }

    @Test
    fun twoLiveRowsOnSameDateAreRejected() {
        upgrade()
        addRate("2026-11-15", 90.0, "u1")
        try {
            addRate("2026-11-15", 91.0, "u2")
            fail("два живых курса на дату недопустимы")
        } catch (expected: SQLiteConstraintException) {
        }
    }

    @Test
    fun triggersAndViewsSurvive() {
        addRate("2026-11-15", 90.0, "u1")
        upgrade()

        // dirty-триггер: правка без упоминания dirty форсит dirty=1.
        db.execSQL("UPDATE currency_pair_rate SET rate = 92.0 WHERE date = '2026-11-15'")
        assertEquals(1, count("date = '2026-11-15' AND dirty = 1"))

        // Вьюха курсов читается без ошибки, а таблица-«хвост» удалена.
        db.rawQuery("SELECT COUNT(*) FROM v_currency_conversion_rate", null).use { it.moveToFirst() }
        assertEquals(0, db.rawQuery(
                "SELECT COUNT(*) FROM sqlite_master WHERE name = 'currency_pair_rate_pre_v95'", null)
                .use { it.moveToFirst(); it.getInt(0) })
    }
}
