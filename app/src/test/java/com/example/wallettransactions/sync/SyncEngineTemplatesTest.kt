package com.example.wallettransactions.sync

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.AppSettings
import com.example.wallettransactions.Data.WalletDbHelper
import com.example.wallettransactions.DataItems.CurrencyConversion.CurrencyPairList
import com.example.wallettransactions.Singleton
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDateTime

/**
 * openspec sync-operation-templates, разделы 4–6: шаблоны и шаги в push (ключи wallet-api, без
 * `is_active`/`last_date`), применение загрузки (новый шаблон выключен, локальное состояние не
 * трогается, правка расписания сдвигает `last_date`, удаление, отложенные шаги, одинаковые номера),
 * чистка отправленных удалений и однократная повторная отправка.
 */
@RunWith(RobolectricTestRunner::class)
class SyncEngineTemplatesTest {

    companion object {
        private const val ICON = "0b9d6f3e-1111-4222-8333-444455556666"
        private const val CARD = "a1000000-0000-4000-8000-000000000001"
        private const val RENT = "a1000000-0000-4000-8000-000000000002"
        private const val TPL = "e1000000-0000-4000-8000-000000000001"
        private const val STEP1 = "f1000000-0000-4000-8000-000000000001"
        private const val STEP2 = "f1000000-0000-4000-8000-000000000002"
        private const val LEDGER = "3c000000-0000-4000-8000-000000000004"

        private val ALL_TABLES = arrayOf(
            "operation", "operation_link", "account_asset", "account_debt", "counterparty",
            "counterparty_contact", "account_operating", "account",
            "currency_conversion", "currency_pair_rate", "currency_pair", "currency", "icon",
            "operation_template_step", "operation_template", WalletDbHelper.SYNC_RELOAD_SEEN_TABLE,
        )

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

        private fun templateRow(
            uuid: String = TPL, name: String = "Аренда", frequency: Int? = 2, start: String? = "2026-01-05T10:00:00",
            end: String? = null, interval: Int = 1, weekDays: Int = 0, total: String? = "500.00", deleted: Boolean = false
        ): JSONObject = JSONObject()
            .put("uuid", uuid).put("ledger_id", LEDGER).put("name", name).put("comment", "")
            .put("total_amount", total ?: JSONObject.NULL)
            .put("frequency", frequency ?: JSONObject.NULL).put("interval", interval).put("week_days", weekDays)
            .put("start_date", start ?: JSONObject.NULL).put("end_date", end ?: JSONObject.NULL)
            .put("deleted_at", if (deleted) "2026-12-02T10:00:00Z" else JSONObject.NULL).put("updated_by", JSONObject.NULL)

        private fun stepRow(
            uuid: String, num: Int, template: String = TPL, from: String = CARD, to: String = RENT,
            mode: Int = 2, commissionOf: Int? = null, deleted: Boolean = false
        ): JSONObject = JSONObject()
            .put("uuid", uuid).put("ledger_id", LEDGER).put("template_uuid", template).put("num", num)
            .put("acc_fr_uuid", from).put("acc_to_uuid", to).put("amount_mode", mode)
            .put("amount_value", JSONObject.NULL).put("comment", "")
            .put("commission_of_num", commissionOf ?: JSONObject.NULL)
            .put("deleted_at", if (deleted) "2026-12-02T10:00:00Z" else JSONObject.NULL).put("updated_by", JSONObject.NULL)

        private fun page(vararg tables: Pair<String, JSONArray>): JSONObject {
            val o = JSONObject()
            for ((t, rows) in tables) o.put(t, rows)
            return o
        }
    }

    private lateinit var context: Context
    private lateinit var db: SQLiteDatabase
    private var cardId = 0L
    private var rentId = 0L

    @Before
    fun setUp() {
        resetSingleton()
        context = ApplicationProvider.getApplicationContext()
        File(context.noBackupFilesDir, PullDeferredRows.FILE_NAME).delete()
        db = Singleton.instance.getWritableDatabase(context)
        for (table in ALL_TABLES) db.execSQL("DELETE FROM $table")
        val icon = ContentValues()
        icon.put("name", "unknown"); icon.put("image", byteArrayOf(0)); icon.put("icon_type", 1)
        icon.put("uuid", ICON); icon.put("dirty", 0)
        val iconId = db.insertOrThrow("icon", null, icon)
        cardId = account(CARD, "Карта", iconId)
        rentId = account(RENT, "Аренда-статья", iconId)
        AppSettings.setUuidFormatResyncDone(context)
        AppSettings.setDeferredRowsResyncDone(context)
        AppSettings.setPairSymbolResyncDone(context)
        AppSettings.setLedgerRereadPending(context, false)
        AppSettings.setTemplatesRedirtyPending(context, false)
    }

    @After
    fun tearDown() {
        resetSingleton()
    }

    private fun account(uuid: String, name: String, iconId: Long): Long {
        val cv = ContentValues()
        cv.put("name", name); cv.put("comment", ""); cv.put("icon_id", iconId)
        cv.put("uuid", uuid); cv.put("dirty", 0)
        return db.insertOrThrow("account", null, cv)
    }

    private fun apply(ledger: JSONObject, deferred: PullDeferredRows = PullDeferredRows.inMemory()): Set<String> =
        SyncEngine.applyPage(db, ledger, JSONObject(), null, SyncLog(), deferred)

    private fun number(sql: String): Long = db.rawQuery(sql, null).use { c ->
        assertTrue(sql, c.moveToFirst()); c.getLong(0)
    }

    private fun string(sql: String): String? = db.rawQuery(sql, null).use { c ->
        assertTrue(sql, c.moveToFirst()); if (c.isNull(0)) null else c.getString(0)
    }

    /** Локальный шаблон уже принят сервером: dirty = 0, включён, последний повтор записан. */
    private fun syncedLocalTemplate(active: Int = 1, last: String? = "2026-10-05 10:00") {
        apply(page("operation_template" to JSONArray().put(templateRow()),
                "operation_template_step" to JSONArray().put(stepRow(STEP1, 1))))
        db.execSQL("UPDATE operation_template SET is_active = $active, last_date = ${if (last == null) "NULL" else "'$last'"}")
        db.execSQL("UPDATE operation_template SET dirty = 0")
        db.execSQL("UPDATE operation_template_step SET dirty = 0")
    }

    // ── Отправка ────────────────────────────────────────────────────────────

    @Test
    fun push_templateAndSteps_afterOperationLink_withoutLocalColumns() {
        syncedLocalTemplate()
        db.execSQL("UPDATE operation_template SET dirty = 1, total_amount = '1234.5'")
        db.execSQL("UPDATE operation_template_step SET dirty = 1, comment = 'шаг'")

        val byTable = SyncEngine.collectDirtyByTable(db, ArrayList())

        val order = ArrayList(byTable.keys)
        assertTrue(order.indexOf("operation_template") >= 0)
        assertTrue(order.indexOf("operation_template_step") > order.indexOf("operation_template"))
        val t = byTable["operation_template"]!!.getJSONObject(0)
        assertEquals(TPL, t.getString("uuid"))
        assertEquals("1234.5", t.getString("total_amount"))
        assertEquals(2, t.getInt("frequency"))
        assertEquals("2026-01-05 10:00", t.getString("start_date"))
        assertTrue(t.isNull("end_date"))
        assertFalse(t.has("is_active"))
        assertFalse(t.has("last_date"))
        assertFalse(t.getBoolean("deleted"))
        val s = byTable["operation_template_step"]!!.getJSONObject(0)
        assertEquals(TPL, s.getString("template_uuid"))
        assertEquals(CARD, s.getString("acc_fr_uuid"))
        assertEquals(RENT, s.getString("acc_to_uuid"))
        assertEquals(2, s.getInt("amount_mode"))
        assertTrue(s.isNull("amount_value"))
        assertTrue(s.isNull("commission_of_num"))
        assertEquals("шаг", s.getString("comment"))
    }

    @Test
    fun push_templateWithoutSchedule_sendsNullKeys() {
        syncedLocalTemplate()
        db.execSQL("UPDATE operation_template SET dirty = 1, frequency = NULL, start_date = NULL, end_date = NULL, last_date = NULL, total_amount = NULL")

        val t = SyncEngine.collectDirtyByTable(db, ArrayList())["operation_template"]!!.getJSONObject(0)

        assertTrue(t.has("frequency") && t.isNull("frequency"))
        assertTrue(t.has("start_date") && t.isNull("start_date"))
        assertTrue(t.has("total_amount") && t.isNull("total_amount"))
    }

    @Test
    fun push_deletedTemplate_goesWithItsStepsAsDeleted() {
        syncedLocalTemplate()
        db.execSQL("UPDATE operation_template SET deleted_at = 1")
        db.execSQL("UPDATE operation_template_step SET deleted_at = 1")

        val byTable = SyncEngine.collectDirtyByTable(db, ArrayList())

        assertTrue(byTable["operation_template"]!!.getJSONObject(0).getBoolean("deleted"))
        assertTrue(byTable["operation_template_step"]!!.getJSONObject(0).getBoolean("deleted"))
    }

    @Test
    fun push_confirmedPortion_clearsDirty_templateNotSentBack() {
        syncedLocalTemplate()
        db.execSQL("UPDATE operation_template SET dirty = 1")
        val api = PushOnlyApi(context)

        SyncEngine.pushDirty(db, api, SyncLog())

        assertEquals(1, api.pushed.size)
        assertEquals(0L, number("SELECT dirty FROM operation_template"))
        SyncEngine.pushDirty(db, api, SyncLog())
        assertEquals("второй раз — ничего", 1, api.pushed.size)
    }

    // ── Загрузка ────────────────────────────────────────────────────────────

    @Test
    fun pull_newTemplate_arrivesOff_withoutLastDate_andNotDirty() {
        val touched = apply(page("operation_template" to JSONArray().put(templateRow()),
                "operation_template_step" to JSONArray().put(stepRow(STEP1, 1))))

        assertTrue(touched.contains("operation_template"))
        assertEquals(0L, number("SELECT is_active FROM operation_template"))
        assertNull(string("SELECT last_date FROM operation_template"))
        assertEquals("2026-01-05 10:00", string("SELECT start_date FROM operation_template"))
        assertEquals(0L, number("SELECT dirty FROM operation_template"))
        assertEquals(0L, number("SELECT dirty FROM operation_template_step"))
        assertEquals(cardId, number("SELECT acc_fr_id FROM operation_template_step"))
        assertEquals(rentId, number("SELECT acc_to_id FROM operation_template_step"))
    }

    @Test
    fun pull_existingTemplate_keepsLocalIsActiveAndLastDate_onRename() {
        syncedLocalTemplate()

        apply(page("operation_template" to JSONArray().put(templateRow(name = "Новое имя", total = "700.00"))))

        assertEquals("Новое имя", string("SELECT name FROM operation_template"))
        assertEquals(700.0, string("SELECT total_amount FROM operation_template")!!.toDouble(), 0.001)
        assertEquals(1L, number("SELECT is_active FROM operation_template"))
        assertEquals("правка названия last_date не сдвигает", "2026-10-05 10:00", string("SELECT last_date FROM operation_template"))
    }

    @Test
    fun pull_scheduleChanged_onActiveTemplate_movesLastDateToLastOccurrenceUpToNow() {
        syncedLocalTemplate()

        // Начало перенесено на месяц назад — повторов «накопилось» бы много.
        val start = LocalDateTime.now().minusMonths(2).withSecond(0).withNano(0)
        apply(page("operation_template" to JSONArray().put(templateRow(start = start.toString().take(16) + ":00"))))

        val last = string("SELECT last_date FROM operation_template")!!
        val lastTime = LocalDateTime.parse(last.replace(' ', 'T'))
        assertTrue("last_date не позже сейчас", !lastTime.isAfter(LocalDateTime.now()))
        assertTrue("последний повтор, а не начало", lastTime.isAfter(start))
        assertEquals(1L, number("SELECT is_active FROM operation_template"))
    }

    @Test
    fun pull_scheduleChanged_onInactiveTemplate_leavesLastDate() {
        syncedLocalTemplate(active = 0, last = null)

        apply(page("operation_template" to JSONArray().put(templateRow(interval = 3))))

        assertNull(string("SELECT last_date FROM operation_template"))
        assertEquals(0L, number("SELECT is_active FROM operation_template"))
    }

    @Test
    fun pull_scheduleAppearsOnManualTemplate_staysOff() {
        apply(page("operation_template" to JSONArray().put(templateRow(frequency = null, start = null, total = null))))
        db.execSQL("UPDATE operation_template SET is_active = 1")

        apply(page("operation_template" to JSONArray().put(templateRow())))

        assertEquals(0L, number("SELECT is_active FROM operation_template"))
    }

    @Test
    fun pull_templateWithoutSchedule_storesNullSchedule() {
        apply(page("operation_template" to JSONArray().put(templateRow(frequency = null, start = null, total = null))))

        assertNull(string("SELECT frequency FROM operation_template"))
        assertNull(string("SELECT start_date FROM operation_template"))
        assertNull(string("SELECT total_amount FROM operation_template"))
    }

    @Test
    fun pull_stepBeforeTemplate_isDeferred_thenApplied() {
        val deferred = PullDeferredRows.inMemory()
        apply(page("operation_template_step" to JSONArray().put(stepRow(STEP1, 1))), deferred)
        assertEquals(0L, number("SELECT count(*) FROM operation_template_step"))
        assertFalse(deferred.isEmpty())

        apply(page("operation_template" to JSONArray().put(templateRow())), deferred)

        assertEquals(1L, number("SELECT count(*) FROM operation_template_step"))
        assertTrue(deferred.isEmpty())
    }

    @Test
    fun pull_templateAndStepInOnePage_templateFirst() {
        apply(page("operation_template_step" to JSONArray().put(stepRow(STEP1, 1)),
                "operation_template" to JSONArray().put(templateRow())))
        assertEquals(1L, number("SELECT count(*) FROM operation_template WHERE deleted_at IS NULL"))
        assertEquals(1L, number("SELECT count(*) FROM operation_template_step WHERE deleted_at IS NULL"))
    }

    @Test
    fun pull_stepWithUnknownAccount_isDeferred() {
        val deferred = PullDeferredRows.inMemory()
        apply(page("operation_template" to JSONArray().put(templateRow()),
                "operation_template_step" to JSONArray().put(stepRow(STEP1, 1, to = "99999999-0000-4000-8000-000000000009"))), deferred)

        assertEquals(0L, number("SELECT count(*) FROM operation_template_step"))
        assertFalse(deferred.isEmpty())
    }

    @Test
    fun pull_templateDeleted_marksTemplateAndStepsDeleted_notDirty() {
        syncedLocalTemplate()

        apply(page("operation_template" to JSONArray().put(templateRow(deleted = true))))

        assertEquals(1L, number("SELECT deleted_at IS NOT NULL FROM operation_template"))
        assertEquals("шаги погашены вместе с шаблоном", 1L, number("SELECT deleted_at IS NOT NULL FROM operation_template_step"))
        assertEquals(0L, number("SELECT dirty FROM operation_template"))
        assertEquals(0L, number("SELECT dirty FROM operation_template_step"))
    }

    @Test
    fun pull_deletionOfUnknownTemplate_isIgnored() {
        apply(page("operation_template" to JSONArray().put(templateRow(deleted = true)),
                "operation_template_step" to JSONArray().put(stepRow(STEP1, 1, deleted = true))))
        assertEquals(0L, number("SELECT count(*) FROM operation_template"))
        assertEquals(0L, number("SELECT count(*) FROM operation_template_step"))
    }

    @Test
    fun pull_accountSoftDeleted_makesTemplateUnavailable_notDeleted() {
        syncedLocalTemplate()
        db.execSQL("UPDATE account SET deleted_at = 1 WHERE uuid = '$RENT'")

        val t = com.example.wallettransactions.Data.OperationTemplatesDb.loadAll(db)
        assertEquals(1, t.size)
        assertTrue(t[0].unavailable)
    }

    // ── Одинаковые номера шагов ─────────────────────────────────────────────

    @Test
    fun pull_twoStepsWithSameNum_areRenumbered_uuidsKept_andSentBack() {
        apply(page("operation_template" to JSONArray().put(templateRow()),
                "operation_template_step" to JSONArray()
                        .put(stepRow(STEP1, 3)).put(stepRow(STEP2, 3))))

        assertEquals(
            listOf(1L, 2L),
            listOf(number("SELECT num FROM operation_template_step WHERE uuid = '$STEP1'"),
                    number("SELECT num FROM operation_template_step WHERE uuid = '$STEP2'"))
        )
        assertEquals("исправленные строки уходят push'ем", 2L, number("SELECT count(*) FROM operation_template_step WHERE dirty = 1"))
    }

    @Test
    fun pull_renumber_recomputesCommissionReference() {
        val commission = "f1000000-0000-4000-8000-000000000003"
        apply(page("operation_template" to JSONArray().put(templateRow()),
                "operation_template_step" to JSONArray()
                        .put(stepRow(STEP1, 3)).put(stepRow(STEP2, 3))
                        .put(stepRow(commission, 5, mode = 0, commissionOf = 3))))

        assertEquals(3L, number("SELECT num FROM operation_template_step WHERE uuid = '$commission'"))
        assertEquals("ссылка на первый из одинаковых", 1L,
                number("SELECT commission_of_num FROM operation_template_step WHERE uuid = '$commission'"))
    }

    @Test
    fun pull_uniqueNums_areLeftAlone() {
        apply(page("operation_template" to JSONArray().put(templateRow()),
                "operation_template_step" to JSONArray().put(stepRow(STEP1, 3)).put(stepRow(STEP2, 7))))
        assertEquals(3L, number("SELECT num FROM operation_template_step WHERE uuid = '$STEP1'"))
        assertEquals(7L, number("SELECT num FROM operation_template_step WHERE uuid = '$STEP2'"))
        assertEquals(0L, number("SELECT count(*) FROM operation_template_step WHERE dirty = 1"))
    }

    // ── Чистка, повторная отправка, перечит ─────────────────────────────────

    @Test
    fun purge_removesSentDeletions_stepsBeforeTemplates_keepsUnsent() {
        syncedLocalTemplate()
        db.execSQL("UPDATE operation_template SET deleted_at = 1")
        db.execSQL("UPDATE operation_template_step SET deleted_at = 1")
        // Правка помечает строку dirty = 1; «удаление уже у сервера» — это снова dirty = 0.
        db.execSQL("UPDATE operation_template SET dirty = 0")
        db.execSQL("UPDATE operation_template_step SET dirty = 0")

        assertEquals(2, SyncEngine.purgeTombstones(db))
        assertEquals(0L, number("SELECT count(*) FROM operation_template"))
        assertEquals(0L, number("SELECT count(*) FROM operation_template_step"))

        syncedLocalTemplate()
        db.execSQL("UPDATE operation_template SET deleted_at = 1, dirty = 1")
        db.execSQL("UPDATE operation_template_step SET deleted_at = 1, dirty = 1")
        assertEquals("неотправленное удаление остаётся", 0, SyncEngine.purgeTombstones(db))
    }

    @Test
    fun purge_keepsDeletedAccountWhileStepReferencesIt() {
        syncedLocalTemplate()
        db.execSQL("UPDATE account SET deleted_at = 1 WHERE uuid = '$RENT'")

        SyncEngine.purgeTombstones(db)

        assertEquals("счёт нужен шагу", 1L, number("SELECT count(*) FROM account WHERE uuid = '$RENT'"))
    }

    @Test
    fun redirty_onceAfterUpgrade_marksLiveRowsOnly() {
        syncedLocalTemplate()
        db.execSQL("UPDATE operation_template SET last_date = '2026-10-05 10:00', is_active = 1")
        AppSettings.setTemplatesRedirtyPending(context, true)

        SyncEngine.redirtyTemplatesIfPending(db, context, SyncLog())

        assertEquals(1L, number("SELECT dirty FROM operation_template"))
        assertEquals(1L, number("SELECT dirty FROM operation_template_step"))
        assertEquals("включённость не меняется", 1L, number("SELECT is_active FROM operation_template"))
        assertEquals("2026-10-05 10:00", string("SELECT last_date FROM operation_template"))
        assertFalse(AppSettings.isTemplatesRedirtyPending(context))

        db.execSQL("UPDATE operation_template SET dirty = 0")
        SyncEngine.redirtyTemplatesIfPending(db, context, SyncLog())
        assertEquals("второй раз — ничего", 0L, number("SELECT dirty FROM operation_template"))
    }

    @Test
    fun upgradeStep_raisesFlags() {
        val helper = WalletDbHelper(context)
        helper.onUpgrade(db, 95, 96)
        assertTrue(AppSettings.isTemplatesRedirtyPending(context))
        assertTrue(AppSettings.isLedgerRereadPending(context))
    }

    @Test
    fun discardOffline_removesUnsentTemplates() {
        syncedLocalTemplate()
        db.execSQL("UPDATE operation_template SET dirty = 1")
        db.execSQL("UPDATE operation_template_step SET dirty = 1")

        LedgerConnection.discardOffline(db)

        assertEquals(0L, number("SELECT count(*) FROM operation_template"))
        assertEquals(0L, number("SELECT count(*) FROM operation_template_step"))
    }

    /** Push ничего не проверяет, только копит запросы. */
    private class PushOnlyApi(ctx: Context) : SyncApiClient(ctx, "test-token") {
        val pushed = ArrayList<JSONObject>()
        override fun push(batchId: String, changes: JSONObject): SyncApiClient.HttpResult {
            pushed.add(JSONObject(changes.toString()))
            return SyncApiClient.HttpResult(200, JSONObject())
        }
    }
}
