package com.example.wallettransactions.sync

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.AppSettings
import com.example.wallettransactions.Data.WalletDbHelper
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
import java.util.UUID

/**
 * openspec reader-read-only-mode, группа 2: роль из ответа загрузки, проход читателя без
 * отправки, отказ `403 reader_cannot_write` не останавливает загрузку.
 */
@RunWith(RobolectricTestRunner::class)
class ReaderReadOnlySyncTest {

    private lateinit var ctx: Context
    private lateinit var helper: WalletDbHelper
    private lateinit var db: SQLiteDatabase

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        ctx.deleteDatabase("wallet.db")
        helper = WalletDbHelper(ctx)
        db = helper.writableDatabase
        // Сид чистой базы — не предмет теста: всё «уже отправлено».
        for (t in arrayOf(
            "icon", "currency", "currency_pair", "currency_pair_rate", "currency_conversion",
            "account", "account_operating", "operation", "operation_link",
        )) db.execSQL("UPDATE $t SET dirty = 0 WHERE dirty <> 0")
        AppSettings.setSyncLedgerRole(ctx, null)
        AppSettings.setSyncLedgerId(ctx, null)
    }

    @After
    fun tearDown() {
        AppSettings.setSyncLedgerRole(ctx, null)
        helper.close()
    }

    // ── Роль в ответе загрузки ───────────────────────────────────────────────

    private fun stream(role: String?): JSONObject {
        val s = JSONObject().put("next_seq", 3).put("reset", false).put("changes", JSONObject())
            .put("ledger_id", "l1")
        if (role != null) s.put("role", role)
        return s
    }

    private fun pull(role: String?): SyncApiClient.PullResult {
        val reference = JSONObject().put("next_seq", 1).put("reset", false).put("changes", JSONObject())
        return SyncApiClient.PullResult.fromJson(JSONObject().put("ledger", stream(role)).put("reference", reference))
    }

    @Test
    fun pull_roleReader_isParsed() {
        assertEquals("reader", pull("reader").ledger.role)
    }

    @Test
    fun pull_oldServerWithoutRole_isNull() {
        assertNull(pull(null).ledger.role)
        assertNull(pull(null).reference.role)
    }

    // ── Хранение роли ────────────────────────────────────────────────────────

    @Test
    fun role_unknownByDefault_isNotReader() {
        assertNull(AppSettings.getSyncLedgerRole(ctx))
        assertFalse(AppSettings.isReader(ctx))
    }

    @Test
    fun role_reader_thenMember() {
        AppSettings.setSyncLedgerRole(ctx, "reader")
        assertTrue(AppSettings.isReader(ctx))
        AppSettings.setSyncLedgerRole(ctx, "member")
        assertFalse(AppSettings.isReader(ctx))
    }

    @Test
    fun role_resetWithCursors() {
        AppSettings.setSyncLedgerRole(ctx, "reader")
        AppSettings.resetSyncCursors(ctx)
        assertNull(AppSettings.getSyncLedgerRole(ctx))
    }

    // ── Проход читателя ──────────────────────────────────────────────────────

    private open class Steps(var reader: Boolean) : SyncRunner.Steps {
        val order = ArrayList<String>()

        override fun push(log: SyncLog) {
            order.add("push")
        }

        override fun pull(log: SyncLog) {
            order.add("pull")
        }

        override fun purge() {
            order.add("purge")
        }

        override fun readOnly(): Boolean = reader

        override fun skipPush(log: SyncLog) {
            order.add("skipPush")
        }
    }

    @Test
    fun run_reader_noPush_pullRuns_ok() {
        val steps = Steps(true)
        val outcome = SyncRunner.runSteps(steps, SyncLog())
        assertEquals(listOf("skipPush", "pull", "purge"), steps.order)
        assertEquals(SyncRunner.Status.OK, outcome.status)
    }

    @Test
    fun run_member_pushesAsBefore() {
        val steps = Steps(false)
        SyncRunner.runSteps(steps, SyncLog())
        assertEquals(listOf("push", "pull", "purge"), steps.order)
    }

    @Test
    fun run_connecting_reader_noConnectNoPush() {
        val steps = object : Steps(true) {
            override fun connecting(): Boolean = true
            override fun connectionPull(log: SyncLog) {
                order.add("connectionPull")
            }

            override fun connect(): LedgerConnection.Step {
                order.add("connect")
                return LedgerConnection.Step.PUSH
            }

            override fun connectionDone() {
                order.add("done")
            }
        }
        val outcome = SyncRunner.runSteps(steps, SyncLog())
        assertEquals(listOf("connectionPull", "skipPush", "done", "purge"), steps.order)
        assertEquals(SyncRunner.Status.OK, outcome.status)
    }

    // ── 403 reader_cannot_write ──────────────────────────────────────────────

    @Test
    fun readerCannotWrite_recognized_only403WithThatError() {
        val body = JSONObject().put("error", "reader_cannot_write")
        assertTrue(SyncEngine.isReaderCannotWrite(403, body))
        assertFalse(SyncEngine.isReaderCannotWrite(403, JSONObject().put("error", "insufficient_scope")))
        assertFalse(SyncEngine.isReaderCannotWrite(400, body))
        assertFalse(SyncEngine.isReaderCannotWrite(403, JSONObject()))
    }

    private class RejectingApi(ctx: Context, private val status: Int, private val body: JSONObject) :
        SyncApiClient(ctx, "test-token") {
        var pushes = 0

        override fun push(batchId: String, changes: JSONObject): SyncApiClient.HttpResult {
            pushes++
            return SyncApiClient.HttpResult(status, body)
        }
    }

    /** Иконка с сервера, уже отправленная: счёт с ней уходит без заместителей. */
    private fun serverIcon(): Long {
        val cv = ContentValues()
        cv.put("name", "server_icon_" + UUID.randomUUID())
        cv.put("image", byteArrayOf(1))
        cv.put("icon_type", 0)
        cv.put("origin", com.example.wallettransactions.Data.WalletContract.IconEntry.ORIGIN_SERVER)
        cv.put("uuid", UUID.randomUUID().toString())
        cv.put("dirty", 0)
        return db.insertOrThrow("icon", null, cv)
    }

    private fun dirtyAccount(name: String): Long {
        val cv = ContentValues()
        cv.put("name", name)
        cv.put("comment", "")
        cv.put("icon_id", serverIcon())
        cv.put("uuid", UUID.randomUUID().toString())
        cv.put("dirty", 1)
        return db.insertOrThrow("account", null, cv)
    }

    private fun dirty(table: String, id: Long): Long =
        db.rawQuery("SELECT dirty FROM $table WHERE _id = ?", arrayOf(id.toString())).use {
            it.moveToFirst()
            it.getLong(0)
        }

    @Test
    fun push_403ReaderCannotWrite_returnsTrue_keepsRowsDirty_logsCount() {
        db.execSQL("UPDATE account SET dirty = 0")
        val id = dirtyAccount("Новый счёт читателя")
        val api = RejectingApi(ctx, 403, JSONObject().put("error", "reader_cannot_write"))
        val log = SyncLog()

        val reader = SyncEngine.pushDirty(db, api, log)

        assertTrue(reader)
        assertEquals(1, api.pushes)
        assertEquals("строка остаётся неотправленной", 1L, dirty("account", id))
        assertTrue(log.toDisplayText().contains(ctx.getString(com.example.wallettransactions.R.string.sync_reader_unsent, 1)))
        // Отказ не бросил PushRejectedException — проход не станет «ошибкой»: загрузка пойдёт дальше.
    }

    @Test(expected = SyncEngine.PushRejectedException::class)
    fun push_other403_staysRejected() {
        db.execSQL("UPDATE account SET dirty = 0")
        dirtyAccount("Счёт")
        val api = RejectingApi(ctx, 403, JSONObject().put("error", "insufficient_scope"))
        SyncEngine.pushDirty(db, api, SyncLog())
    }

    @Test
    fun skipPush_logsUnsentCount_onlyWhenAny() {
        db.execSQL("UPDATE account SET dirty = 0")
        val empty = SyncLog()
        SyncEngine.logReaderUnsent(db, empty)
        assertTrue(empty.isEmpty())

        dirtyAccount("Раз")
        dirtyAccount("Два")
        val log = SyncLog()
        SyncEngine.logReaderUnsent(db, log)
        assertTrue(log.toDisplayText().contains(ctx.getString(com.example.wallettransactions.R.string.sync_reader_unsent, 2)))
    }
}
