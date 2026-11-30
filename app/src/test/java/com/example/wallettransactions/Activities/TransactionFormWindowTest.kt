package com.example.wallettransactions.Activities

import android.content.Context
import android.content.Intent
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.DataItems.Accounts.AccountItem
import com.example.wallettransactions.DataItems.CurrencyConversion.CurrencyPairList
import com.example.wallettransactions.DateUtils
import com.example.wallettransactions.R
import com.example.wallettransactions.Singleton
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.util.Date

/**
 * openspec tablet-layout, D5 (запасной вариант), спека large-screen-layout «Завершение работы
 * с формой…»: на планшете в альбоме форма операции — окно ширины 640dp по центру поверх ленты,
 * на телефоне и в портрете — на весь экран, как раньше.
 */
@RunWith(RobolectricTestRunner::class)
class TransactionFormWindowTest {

    private lateinit var context: Context
    private var controller: ActivityController<TransactionActivity>? = null

    @Before
    fun setUp() {
        resetSingleton()
        context = ApplicationProvider.getApplicationContext()
        val db = Singleton.instance.getWritableDatabase(context)
        db.execSQL("UPDATE icon SET image = x'00'")
        val c = db.rawQuery(
            "SELECT (SELECT _id FROM icon LIMIT 1), (SELECT _id FROM currency WHERE iso_code = 'EUR')", null
        )
        try {
            c.moveToFirst()
            com.example.wallettransactions.Data.WalletDbCRUD.InsertOperatingAccount(
                db, "Наличные", "", c.getInt(0), c.getInt(1)
            )
        } finally {
            c.close()
        }
        Singleton.instance.reloadAccounts(context)
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        resetSingleton()
    }

    @Test
    @Config(qualifiers = "sw800dp-w1280dp-h728dp-land-mdpi")
    fun n8000Landscape_formIsFixedWidthFloatingWindow() {
        val a = open()
        assertTrue("окно floating — лента видна за ним", isFloating(a))
        assertEquals("ширина 640dp", 640, a.window.attributes.width)
        assertEquals("на всю высоту", ViewGroup.LayoutParams.MATCH_PARENT, a.window.attributes.height)
    }

    @Test
    @Config(qualifiers = "sw800dp-w800dp-h1208dp-port-mdpi")
    fun n8000Portrait_formIsFullScreen() {
        assertFullScreen()
    }

    @Test
    @Config(qualifiers = "sw411dp-w915dp-h411dp-land-xxhdpi")
    fun phoneLandscape_formIsFullScreen() {
        assertFullScreen()
    }

    private fun assertFullScreen() {
        val a = open()
        assertFalse("не floating", isFloating(a))
        assertEquals("ширина окна не задана", ViewGroup.LayoutParams.MATCH_PARENT, a.window.attributes.width)
        assertEquals("form_window_width = 0", 0, a.resources.getDimensionPixelSize(R.dimen.form_window_width))
    }

    private fun isFloating(a: TransactionActivity): Boolean {
        val attrs = a.theme.obtainStyledAttributes(intArrayOf(android.R.attr.windowIsFloating))
        try {
            return attrs.getBoolean(0, false)
        } finally {
            attrs.recycle()
        }
    }

    private fun open(): TransactionActivity {
        var wallet: AccountItem? = null
        var category: AccountItem? = null
        for (a in Singleton.instance.getAccounts(context).allAccounts) {
            if (a.systemKind != AccountItem.SystemKind.NONE) continue
            if (a.isOperatingAccount && wallet == null) wallet = a
            if (!a.isOperatingAccount && category == null) category = a
        }
        assertNotNull(wallet)
        assertNotNull(category)
        val intent = Intent(context, TransactionActivity::class.java)
            .putExtra(TransactionActivity.cDate, DateUtils.DateToStr(Date()))
            .putExtra(TransactionActivity.cAmount, 150.0)
            .putExtra(TransactionActivity.cComment, "кофе")
            .putExtra(TransactionActivity.cFrom, wallet!!.id)
            .putExtra(TransactionActivity.cTo, category!!.id)
            .putExtra(TransactionActivity.cIsEdit, false)
            .putExtra(TransactionActivity.cKind, "expense")
        controller = Robolectric.buildActivity(TransactionActivity::class.java, intent).create().start().resume()
        return controller!!.get()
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
