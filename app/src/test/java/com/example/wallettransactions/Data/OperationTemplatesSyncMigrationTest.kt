package com.example.wallettransactions.Data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.AppSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Шаг v96 (openspec sync-operation-templates, design D1): колонки синка и триггеры у шаблонов,
 * у шага `UNIQUE(template_id, num)` заменён обычным индексом, все существующие строки
 * неотправлены, поднят однократный перечит.
 */
@RunWith(RobolectricTestRunner::class)
class OperationTemplatesSyncMigrationTest {

    private lateinit var context: Context
    private lateinit var helper: WalletDbHelper
    private lateinit var db: SQLiteDatabase
    private var from = 0
    private var to = 0

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("wallet.db")
        helper = WalletDbHelper(context)
        db = helper.writableDatabase
        for (t in arrayOf("operation_template_step", "operation_template")) db.execSQL("DROP TABLE IF EXISTS $t")
        // Схема v95 — как её создавал шаг v94: без колонок синка, с UNIQUE у шага.
        db.execSQL("CREATE TABLE operation_template (_id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "uuid TEXT NOT NULL, name TEXT NOT NULL, comment TEXT NOT NULL DEFAULT '', " +
                "total_amount DECIMAL(15,2), frequency INTEGER, interval INTEGER NOT NULL DEFAULT 1, " +
                "week_days INTEGER NOT NULL DEFAULT 0, start_date TEXT, end_date TEXT, " +
                "is_active INTEGER NOT NULL DEFAULT 1, last_date TEXT, " +
                "CHECK ((frequency IS NULL AND start_date IS NULL AND end_date IS NULL AND last_date IS NULL) OR " +
                "(frequency IS NOT NULL AND start_date IS NOT NULL)))")
        db.execSQL("CREATE TABLE operation_template_step (_id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "uuid TEXT NOT NULL, template_id INTEGER NOT NULL REFERENCES operation_template (_id) ON DELETE CASCADE, " +
                "num INTEGER NOT NULL CHECK (num >= 1), " +
                "acc_fr_id INTEGER NOT NULL REFERENCES account (_id) ON DELETE CASCADE, " +
                "acc_to_id INTEGER NOT NULL REFERENCES account (_id) ON DELETE CASCADE, " +
                "amount_mode INTEGER NOT NULL CHECK (amount_mode IN (0, 1, 2)), amount_value DECIMAL(15,4), " +
                "comment TEXT NOT NULL DEFAULT '', commission_of_num INTEGER, UNIQUE (template_id, num))")
        db.execSQL("CREATE UNIQUE INDEX operation_template_uuid ON operation_template (uuid)")
        db.execSQL("CREATE UNIQUE INDEX operation_template_step_uuid ON operation_template_step (uuid)")

        val icon = db.insertOrThrow("icon", null, ContentValues().apply {
            put("name", "mig_icon"); put("image", byteArrayOf(0)); put("icon_type", 1)
        })
        from = account("Мигр-откуда", icon)
        to = account("Мигр-куда", icon)
        AppSettings.setLedgerRereadPending(context, false)
        AppSettings.setTemplatesRedirtyPending(context, false)
    }

    @After
    fun tearDown() {
        helper.close()
    }

    private fun account(name: String, icon: Long): Int =
        db.insertOrThrow("account", null, ContentValues().apply {
            put("name", name); put("comment", ""); put("icon_id", icon)
        }).toInt()

    private fun template(name: String, uuid: String): Long =
        db.insertOrThrow("operation_template", null, ContentValues().apply {
            put("uuid", uuid); put("name", name); put("is_active", 1)
        })

    private fun step(templateId: Long, num: Int, uuid: String) {
        db.insertOrThrow("operation_template_step", null, ContentValues().apply {
            put("uuid", uuid); put("template_id", templateId); put("num", num)
            put("acc_fr_id", from); put("acc_to_id", to); put("amount_mode", 2)
        })
    }

    private fun upgrade() = helper.onUpgrade(db, 95, 96)

    private fun number(sql: String): Long = db.rawQuery(sql, null).use { c -> c.moveToFirst(); c.getLong(0) }

    @Test
    fun existingTemplatesAndSteps_survive_andAreMarkedUnsent() {
        val t = template("Аренда", "t-1")
        step(t, 1, "s-1")
        step(t, 2, "s-2")

        upgrade()

        assertEquals(1L, number("SELECT count(*) FROM operation_template WHERE dirty = 1 AND deleted_at IS NULL"))
        assertEquals(2L, number("SELECT count(*) FROM operation_template_step WHERE dirty = 1 AND deleted_at IS NULL"))
        assertEquals(1L, number("SELECT is_active FROM operation_template"))
        val loaded = OperationTemplatesDb.loadAll(db)
        assertEquals(1, loaded.size)
        assertEquals(listOf("s-1", "s-2"), loaded[0].steps.map { it.uuid })
        // _id шагов сохранён: на них опираются другие части приложения.
        assertEquals(listOf(1L, 2L), listOf(number("SELECT _id FROM operation_template_step WHERE uuid='s-1'"),
                number("SELECT _id FROM operation_template_step WHERE uuid='s-2'")))
    }

    @Test
    fun secondStepWithSameNum_isInsertable() {
        val t = template("Дубли", "t-2")
        step(t, 3, "s-a")
        upgrade()

        step(t, 3, "s-b")

        assertEquals(2L, number("SELECT count(*) FROM operation_template_step WHERE num = 3"))
    }

    @Test
    fun dirtyTriggers_markEditedRowsOnly() {
        val t = template("Триггер", "t-3")
        step(t, 1, "s-t")
        upgrade()
        db.execSQL("UPDATE operation_template SET dirty = 0")
        db.execSQL("UPDATE operation_template_step SET dirty = 0")

        db.execSQL("UPDATE operation_template SET name = 'Новое'")
        assertEquals(1L, number("SELECT dirty FROM operation_template"))
        assertEquals(0L, number("SELECT dirty FROM operation_template_step"))

        db.execSQL("UPDATE operation_template_step SET comment = 'x'")
        assertEquals(1L, number("SELECT dirty FROM operation_template_step"))
    }

    @Test
    fun cascadeAndAccountTrigger_stillWork() {
        val t = template("Каскад", "t-4")
        step(t, 1, "s-c")
        upgrade()

        db.execSQL("DELETE FROM account WHERE _id = $from")

        assertEquals("шаблон уходит вместе со счётом", 0L, number("SELECT count(*) FROM operation_template"))
        assertEquals(0L, number("SELECT count(*) FROM operation_template_step"))
    }

    @Test
    fun upgrade_raisesRereadAndRedirtyFlags() {
        upgrade()
        assertTrue(AppSettings.isLedgerRereadPending(context))
        assertTrue(AppSettings.isTemplatesRedirtyPending(context))
    }

    @Test
    fun upgrade_isIdempotent_onFreshSchema() {
        val fresh = ApplicationProvider.getApplicationContext<Context>()
        helper.close()
        fresh.deleteDatabase("wallet.db")
        helper = WalletDbHelper(fresh)
        db = helper.writableDatabase
        upgrade()
        upgrade()
        assertFalse(OperationTemplatesDb.loadAll(db).isNotEmpty())
        assertEquals(1L, number("SELECT count(*) FROM pragma_table_info('operation_template_step') WHERE name = 'dirty'"))
    }
}
