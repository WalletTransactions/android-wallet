package com.example.wallettransactions.Activities

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.Data.WalletDbCRUD
import com.example.wallettransactions.DataItems.Accounts.AccountOperatingItem
import com.example.wallettransactions.DataItems.CurrencyConversion.CurrencyPairList
import com.example.wallettransactions.R
import com.example.wallettransactions.Singleton
import com.example.wallettransactions.sync.SyncLog
import com.example.wallettransactions.sync.SyncRunner
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import java.lang.reflect.Proxy

/**
 * openspec keypad-input-revaluation, спеки asset-revaluation «Ввод новой оценки» и
 * numeric-input: оценку в диалоге «Переоценка» набирает наша клавиатура-калькулятор,
 * «Сохранить» — её клавиша.
 */
@RunWith(RobolectricTestRunner::class)
class RevaluationKeypadTest {

    private lateinit var context: Context
    private lateinit var db: SQLiteDatabase
    private var flat = 0
    private var originalPass: Any? = null
    private var controller: org.robolectric.android.controller.ActivityController<AccountItemActivity>? = null

    @Before
    fun setUp() {
        resetSingleton()
        context = ApplicationProvider.getApplicationContext()
        db = Singleton.instance.getWritableDatabase(context)
        db.execSQL("UPDATE icon SET image = x'00'")
        val rub = intQuery("SELECT _id FROM currency WHERE iso_code = 'RUB' AND deleted_at IS NULL")
        val icon = intQuery("SELECT _id FROM icon WHERE name = 'unknown'")
        flat = WalletDbCRUD.InsertOperatingAccount(db, "Квартира для теста", "", icon, rub).toInt()
        val card = WalletDbCRUD.InsertOperatingAccount(db, "Карта для теста", "", icon, rub).toInt()
        WalletDbCRUD.SetAccountAsset(db, flat, 1, true)
        WalletDbCRUD.InsertOperation(db, "2026-01-10 10:00", card, flat, 10_000_000.0, "")
        Singleton.instance.reloadAccounts(context)
        originalPass = swapSyncPass(noNetworkPass())
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        swapSyncPass(originalPass)
        resetSingleton()
    }

    private fun showDialog(): android.app.Dialog {
        controller = Robolectric.buildActivity(AccountItemActivity::class.java,
            Intent(context, AccountItemActivity::class.java).putExtra(AccountItemActivity.ARG_ACCOUNT_ID, flat)).setup()
        idle()
        RevaluationDialog(controller!!.get(),
            Singleton.instance.getAccounts(context).getAccountById(flat) as AccountOperatingItem, null).show()
        return ShadowDialog.getLatestDialog()
    }

    private fun key(dialog: android.app.Dialog, tag: String) {
        val root = dialog.window!!.decorView
        val keys = ArrayList<View>()
        collect(root, keys)
        keys.first { it.tag == tag }.performClick()
    }

    private fun collect(v: View, out: MutableList<View>) {
        if (v.tag != null) out.add(v)
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i), out)
    }

    private fun type(dialog: android.app.Dialog, text: String) {
        for (c in text) key(dialog, c.toString())
    }

    private fun revaluationCount(): Int =
        intQuery("SELECT count(*) FROM operation WHERE deleted_at IS NULL AND comment LIKE 'Оценка:%'")

    @Test
    fun valueField_isDrivenByTheCalculator_noSystemKeyboard() {
        val dialog = showDialog()
        val value = dialog.findViewById<EditText>(R.id.inputValue)

        assertFalse("системная клавиатура не поднимается", value.showSoftInputOnFocus)
        assertFalse(value.isFocusable)

        type(dialog, "12")
        key(dialog, "000")
        assertEquals("12000", value.text.toString())
    }

    @Test
    fun deltaLine_followsTheExpression() {
        val dialog = showDialog()
        type(dialog, "10000000+2000000")

        val line = dialog.findViewById<TextView>(R.id.textCurrentDelta).text.toString()
        assertTrue(line, line.contains("Разница: +2"))
    }

    @Test
    fun saveKey_writesTheRevaluationFromAnExpression() {
        val dialog = showDialog()
        type(dialog, "10000000+2000000")

        dialog.findViewById<View>(R.id.buttonSave).performClick()
        idle()

        assertEquals("переоценка записана", 1, revaluationCount())
        assertFalse("диалог закрыт", dialog.isShowing)
    }

    @Test
    fun saveKey_withEmptyField_writesNothingAndKeepsTheDialog() {
        val dialog = showDialog()

        dialog.findViewById<View>(R.id.buttonSave).performClick()
        idle()

        assertEquals(0, revaluationCount())
        assertTrue(dialog.isShowing)
        assertEquals(context.getString(R.string.revaluation_enter_value),
            dialog.findViewById<EditText>(R.id.inputValue).error.toString())
    }

    @Test
    fun saveKey_withNegativeExpression_writesNothing() {
        val dialog = showDialog()
        type(dialog, "5-10")

        dialog.findViewById<View>(R.id.buttonSave).performClick()
        idle()

        assertEquals(0, revaluationCount())
        assertTrue(dialog.isShowing)
        assertEquals(context.getString(R.string.revaluation_negative),
            dialog.findViewById<EditText>(R.id.inputValue).error.toString())
    }

    @Test
    fun back_closesTheDialogWithoutWriting() {
        val dialog = showDialog()
        type(dialog, "12000000")

        dialog.onBackPressed()
        idle()

        assertFalse(dialog.isShowing)
        assertEquals(0, revaluationCount())
    }

    @Test
    fun keypadHostContext_routesKeyAndSaveClicks() {
        var pressed: String? = null
        var saved = false
        val host = KeypadHostContext(context, { pressed = it.tag.toString() }, { saved = true })
        val view = LayoutInflater.from(context).cloneInContext(host).inflate(R.layout.view_keypad, null)

        val keys = ArrayList<View>()
        collect(view, keys)
        keys.first { it.tag == "7" }.performClick()
        assertEquals("7", pressed)
        assertFalse(saved)

        view.findViewById<View>(R.id.buttonSave).performClick()
        assertTrue(saved)
    }

    // ── помощники ───────────────────────────────────────────────────────────

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun intQuery(sql: String): Int {
        val cur = db.rawQuery(sql, null)
        try {
            assertTrue(sql, cur.moveToFirst())
            return cur.getInt(0)
        } finally {
            cur.close()
        }
    }

    private fun noNetworkPass(): Any {
        val passType = Class.forName("com.example.wallettransactions.sync.SyncRunner\$Pass")
        return Proxy.newProxyInstance(passType.classLoader, arrayOf(passType)) { _, method, _ ->
            if (method.name == "run") SyncRunner.Outcome(SyncRunner.Status.NO_SESSION, SyncLog(), null)
            else null
        }
    }

    private fun swapSyncPass(pass: Any?): Any? {
        val f = SyncRunner::class.java.getDeclaredField("pass")
        f.isAccessible = true
        val old = f.get(null)
        f.set(null, pass)
        return old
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
}
