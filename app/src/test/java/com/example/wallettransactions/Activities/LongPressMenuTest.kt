package com.example.wallettransactions.Activities

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.View
import android.widget.ListView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.Adapters.TransactionArrayAdapter
import com.example.wallettransactions.Data.WalletDbCRUD
import com.example.wallettransactions.DataItems.Accounts.AccountItem
import com.example.wallettransactions.DataItems.Accounts.AccountOperatingItem
import com.example.wallettransactions.DataItems.CurrencyConversion.CurrencyPairList
import com.example.wallettransactions.DateUtils
import com.example.wallettransactions.PeriodFilterState
import com.example.wallettransactions.R
import com.example.wallettransactions.Singleton
import com.example.wallettransactions.sync.SyncLog
import com.example.wallettransactions.sync.SyncRunner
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog
import java.lang.reflect.Proxy
import java.util.Date

/**
 * openspec operation-long-press-menu, спека operations-feed: долгое нажатие на строку ленты
 * открывает меню операции, пункты запускают окно правки, дубль, форму шаблона и удаление.
 */
@RunWith(RobolectricTestRunner::class)
class LongPressMenuTest {

    private lateinit var context: Context
    private var originalPass: Any? = null
    private val controllers = ArrayList<ActivityController<MainActivity>>()
    private lateinit var wallet: AccountItem
    private lateinit var category: AccountItem

    @Before
    fun setUp() {
        resetSingleton()
        context = ApplicationProvider.getApplicationContext()
        val db = Singleton.instance.getWritableDatabase(context)
        db.execSQL("UPDATE icon SET image = x'00'")
        val c = db.rawQuery(
            "SELECT (SELECT _id FROM icon LIMIT 1), (SELECT _id FROM currency WHERE iso_code = 'EUR')", null)
        try {
            c.moveToFirst()
            WalletDbCRUD.InsertOperatingAccount(db, "Наличные", "", c.getInt(0), c.getInt(1))
        } finally {
            c.close()
        }
        Singleton.instance.reloadAccounts(context)
        wallet = Singleton.instance.getAccounts(context).allAccounts
            .first { it.systemKind == AccountItem.SystemKind.NONE && it.isOperatingAccount }
        category = Singleton.instance.getAccounts(context).allAccounts
            .first { it.systemKind == AccountItem.SystemKind.NONE && !it.isOperatingAccount }
        originalPass = swapSyncPass(noNetworkPass())

        val period = PeriodFilterState.get(context)
        period.clearFilter(context)
        val now = Date()
        period.setPeriod(context, Date(now.time - 14L * 24 * 3600 * 1000), Date(now.time + 24L * 3600 * 1000))
    }

    @After
    fun tearDown() {
        for (c in controllers) runCatching { c.pause().stop().destroy() }
        swapSyncPass(originalPass)
        resetSingleton()
    }

    @Test
    fun longPress_showsTheFourActions_andDoesNotChangeTheRow() {
        insertOperation(500.0, "Хлеб")
        val a = open()

        val labels = longPress(a)

        assertEquals(listOf(a.getString(R.string.operation_menu_edit), a.getString(R.string.operation_menu_duplicate),
            a.getString(R.string.operation_menu_add_template), a.getString(R.string.action_delete)), labels)
        assertEquals("лента не тронута", 1, adapter(a).count)
        assertEquals("ничего не запущено", null, shadowOf(a).nextStartedActivity)
    }

    @Test
    fun edit_opensTheEditWindowOfThatOperation() {
        val id = insertOperation(500.0, "Хлеб")
        val a = open()
        longPress(a)

        pick(0)

        val started = shadowOf(a).nextStartedActivity
        assertNotNull(started)
        assertEquals(TransactionActivity::class.java.name, started.component!!.className)
        assertTrue(started.getBooleanExtra(TransactionActivity.cIsEdit, false))
        assertEquals(id, started.getIntExtra(TransactionActivity.cTranId, -1))
    }

    @Test
    fun duplicate_opensANewOperationWithTheSameFieldsAndDate() {
        insertOperation(500.0, "Хлеб")
        val a = open()
        val original = adapter(a).getItem(0)!!
        longPress(a)

        pick(1)

        val started = shadowOf(a).nextStartedActivity
        assertEquals(TransactionActivity::class.java.name, started.component!!.className)
        assertFalse("новая операция, а не правка", started.getBooleanExtra(TransactionActivity.cIsEdit, true))
        assertEquals(500.0, started.getDoubleExtra(TransactionActivity.cAmount, 0.0), 0.0001)
        assertEquals("Хлеб", started.getStringExtra(TransactionActivity.cComment))
        assertEquals(DateUtils.DateToStr(original.Date), started.getStringExtra(TransactionActivity.cDate))
        assertEquals(wallet.id, started.getIntExtra(TransactionActivity.cFrom, 0))
        assertEquals(category.id, started.getIntExtra(TransactionActivity.cTo, 0))
        assertEquals("новый uuid", null, started.getStringExtra(TransactionActivity.cOpUuid))
        assertEquals("исходная осталась", 1, adapter(a).count)
    }

    @Test
    fun addToTemplate_opensTheTemplateFormPrefilledFromTheOperation() {
        insertOperation(500.0, "Хлеб")
        val a = open()
        longPress(a)

        pick(2)

        val started = shadowOf(a).nextStartedActivity
        assertEquals(OperationTemplateActivity::class.java.name, started.component!!.className)
        assertEquals("expense", started.getStringExtra(OperationTemplateActivity.cPrefillKind))
        assertEquals("Хлеб", started.getStringExtra(OperationTemplateActivity.cPrefillComment))
        assertEquals("500.00", started.getStringExtra(OperationTemplateActivity.cPrefillTotal))
        assertEquals(wallet.id, started.getIntExtra(OperationTemplateActivity.cPrefillFrom, 0))
        assertEquals("операция в ленте на месте", 1, adapter(a).count)
    }

    @Test
    fun delete_asksFirst_thenRemovesOnlyThatRow() {
        insertOperation(500.0, "Хлеб")
        val keep = insertOperation(70.0, "Чай")
        val a = open()
        assertEquals(2, adapter(a).count)
        val target = (0 until 2).first { adapter(a).getItem(it)!!.IdTran != keep }
        longPress(a, target)

        pick(3)

        val confirm = ShadowDialog.getLatestDialog() as AlertDialog
        assertEquals("сначала вопрос «Удалить операцию?»", 2, adapter(a).count)
        assertTrue(confirm.isShowing)
        confirm.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()

        assertEquals("убрана только эта строка", 1, adapter(a).count)
        assertEquals(keep, adapter(a).getItem(0)!!.IdTran)
    }

    @Test
    fun delete_cancelled_keepsTheOperation() {
        insertOperation(500.0, "Хлеб")
        val a = open()
        longPress(a)
        pick(3)

        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()

        assertEquals(1, adapter(a).count)
    }

    @Test
    fun loan_offersOnlyEditAndDelete() {
        val debt = wallet as AccountOperatingItem
        debt.setDebt(AccountOperatingItem.DebtInfo(null, "", null))
        insertOperation(500.0, "Вася")
        val a = open()

        val labels = longPress(a)

        assertEquals(listOf(a.getString(R.string.operation_menu_edit), a.getString(R.string.action_delete)), labels)
    }

    // ── помощники ───────────────────────────────────────────────────────────

    private fun adapter(a: MainActivity): TransactionArrayAdapter =
        a.findViewById<ListView>(R.id.listView).adapter as TransactionArrayAdapter

    /** Долгое нажатие на строку [position]; возвращает подписи пунктов меню. */
    private fun longPress(a: MainActivity, position: Int = 0): List<String> {
        val list = a.findViewById<ListView>(R.id.listView)
        val handled = list.onItemLongClickListener.onItemLongClick(list, adapter(a).getView(position, null, list), position, 0)
        assertTrue("долгое нажатие обработано", handled)
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        return (0 until dialog.listView.count).map { dialog.listView.adapter.getItem(it).toString() }
    }

    private fun pick(index: Int) {
        val dialog: Dialog = ShadowDialog.getLatestDialog()
        (dialog as AlertDialog).listView.performItemClick(null, index, index.toLong())
        idle()
    }

    private fun insertOperation(amount: Double, comment: String): Int {
        val db = Singleton.instance.getWritableDatabase(context)
        return WalletDbCRUD.InsertOperation(db, DateUtils.DateToStr(Date()), wallet.id, category.id, amount, comment).toInt()
    }

    private fun open(): MainActivity {
        val c = Robolectric.buildActivity(MainActivity::class.java, Intent(context, MainActivity::class.java))
            .create().start().postCreate(null)
        controllers.add(c)
        idle()
        val a = c.get()
        val root = a.findViewById<View>(android.R.id.content)
        val dm = a.resources.displayMetrics
        root.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, dm.widthPixels, dm.heightPixels)
        return a
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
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
