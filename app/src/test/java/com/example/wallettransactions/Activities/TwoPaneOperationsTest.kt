package com.example.wallettransactions.Activities

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ListView
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.Adapters.TransactionArrayAdapter
import com.example.wallettransactions.DataItems.Accounts.AccountItem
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.util.Date

/**
 * openspec tablet-layout, D5, спека large-screen-layout: «Двухпанельные «Операции»» и
 * «Завершение работы с формой в двухпанельном режиме».
 *
 * Профили — как у устройств: N8000 в альбоме `sw800dp-w1280dp-h728dp-land` (две панели),
 * N8000 в портрете и Pixel 8 Pro в альбоме (панели нет, форма — отдельный экран).
 */
@RunWith(RobolectricTestRunner::class)
class TwoPaneOperationsTest {

    private lateinit var context: Context
    private var originalPass: Any? = null
    private val controllers = ArrayList<ActivityController<MainActivity>>()
    private var wallet: AccountItem? = null
    private var category: AccountItem? = null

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
        for (a in Singleton.instance.getAccounts(context).allAccounts) {
            if (a.systemKind != AccountItem.SystemKind.NONE) continue
            if (a.isOperatingAccount && wallet == null) wallet = a
            if (!a.isOperatingAccount && category == null) category = a
        }
        assertNotNull(wallet)
        assertNotNull(category)
        originalPass = swapSyncPass(noNetworkPass())

        // PeriodFilterState — одиночка и переживает тесты: период и фильтр от соседних классов
        // оставили бы ленту пустой. Задаём свои: последние две недели и без фильтра.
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

    // ── панели нет ──────────────────────────────────────────────────────────

    @Test
    @Config(qualifiers = "sw800dp-w800dp-h1208dp-port-mdpi")
    fun n8000Portrait_noPane_plusOpensFormScreen() {
        assertNoPane()
    }

    @Test
    @Config(qualifiers = "sw411dp-w915dp-h411dp-land-xxhdpi")
    fun phoneLandscape_noPane_plusOpensFormScreen() {
        assertNoPane()
    }

    private fun assertNoPane() {
        val a = open()
        assertEquals("панель скрыта", View.GONE, a.findViewById<View>(R.id.formPane).visibility)
        a.btnOperationAdd(a.findViewById(R.id.listView))
        val started = shadowOf(a).nextStartedActivity
        assertNotNull("форма открылась отдельным экраном", started)
        assertEquals(TransactionActivity::class.java.name, started.component!!.className)
    }

    // ── две панели ──────────────────────────────────────────────────────────

    @Test
    @Config(qualifiers = "sw800dp-w1280dp-h728dp-land-mdpi")
    fun n8000Landscape_paneShown_hintWithoutForm() {
        val a = open()
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.formPane).visibility)
        assertEquals("подсказка видна", View.VISIBLE, a.findViewById<View>(R.id.formPaneHint).visibility)
        assertEquals("формы нет", 0, a.findViewById<ViewGroup>(R.id.formPaneContainer).childCount)
    }

    @Test
    @Config(qualifiers = "sw800dp-w1280dp-h728dp-land-mdpi")
    fun n8000Landscape_feedAbout40Percent_paneRest() {
        val a = open()
        val feed = a.findViewById<View>(R.id.contentColumn).parent as View
        val pane = a.findViewById<View>(R.id.formPane)
        val total = feed.width + pane.width
        assertTrue("лента слева от панели", feed.right <= pane.left)
        val share = feed.width.toDouble() / total
        assertTrue("лента ≈ 40% ($share)", share in 0.37..0.43)
    }

    @Test
    @Config(qualifiers = "sw800dp-w1280dp-h728dp-land-mdpi")
    fun n8000Landscape_plus_opensNewFormInPane() {
        val a = open()
        a.btnOperationAdd(a.findViewById(R.id.listView))

        val container = a.findViewById<ViewGroup>(R.id.formPaneContainer)
        assertEquals("форма в правой панели", 1, container.childCount)
        assertNotNull(container.findViewById<View>(R.id.editAmount))
        assertEquals("подсказка скрыта", View.GONE, a.findViewById<View>(R.id.formPaneHint).visibility)
        assertNull("отдельный экран не открывался", shadowOf(a).nextStartedActivity)
        assertEquals("новая операция — название «Новая»", a.getString(R.string.operation_title_new),
            container.findViewById<android.widget.TextView>(R.id.screenTitle).text.toString())
    }

    @Test
    @Config(qualifiers = "sw800dp-w1280dp-h728dp-land-mdpi")
    fun n8000Landscape_tapOnRow_opensEditInPane_rowHighlighted() {
        val id = insertOperation(25.0, "кофе")
        val a = open()
        val list = a.findViewById<ListView>(R.id.listView)
        val adapter = list.adapter as TransactionArrayAdapter
        assertEquals("в ленте одна операция", 1, adapter.count)

        list.performItemClick(adapter.getView(0, null, list), 0, 0)

        val container = a.findViewById<ViewGroup>(R.id.formPaneContainer)
        assertEquals(1, container.childCount)
        assertEquals("правка", a.getString(R.string.operation_title_edit),
            container.findViewById<android.widget.TextView>(R.id.screenTitle).text.toString())
        assertEquals("сумма операции в форме", "25", container.findViewById<EditText>(R.id.editAmount).text.toString())
        assertEquals("строка подсвечена", id, adapter.selectedTranId)
        assertEquals("лента остаётся на месте", 1, adapter.count)
    }

    @Test
    @Config(qualifiers = "sw800dp-w1280dp-h728dp-land-mdpi")
    fun n8000Landscape_cancel_clearsPaneToHint() {
        val id = insertOperation(25.0, "кофе")
        val a = open()
        val list = a.findViewById<ListView>(R.id.listView)
        val adapter = list.adapter as TransactionArrayAdapter
        list.performItemClick(adapter.getView(0, null, list), 0, 0)
        assertEquals(id, adapter.selectedTranId)

        // «Назад» в шапке формы — отмена: лента на месте, панель снова с подсказкой.
        a.findViewById<ViewGroup>(R.id.formPaneContainer).findViewById<View>(R.id.btnUp).performClick()
        assertEquals("панель очищена", 0, a.findViewById<ViewGroup>(R.id.formPaneContainer).childCount)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.formPaneHint).visibility)
        assertEquals("выделения нет", -1, adapter.selectedTranId)
        assertEquals("лента на месте", 1, adapter.count)
    }

    @Test
    @Config(qualifiers = "sw800dp-w1280dp-h728dp-land-mdpi")
    fun n8000Landscape_systemBack_closesPane_notTheFeed() {
        val a = open()
        a.btnOperationAdd(a.findViewById(R.id.listView))
        assertEquals(1, a.findViewById<ViewGroup>(R.id.formPaneContainer).childCount)

        a.onBackPressedDispatcher.onBackPressed()

        assertEquals("форма закрыта", 0, a.findViewById<ViewGroup>(R.id.formPaneContainer).childCount)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.formPaneHint).visibility)
        assertFalse("лента не закрыта", a.isFinishing)
    }

    @Test
    @Config(qualifiers = "sw800dp-w1280dp-h728dp-land-mdpi")
    fun n8000Landscape_saveEdit_refreshesFeed_clearsPane() {
        val id = insertOperation(25.0, "кофе")
        val a = open()
        val list = a.findViewById<ListView>(R.id.listView)
        val adapter = list.adapter as TransactionArrayAdapter
        list.performItemClick(adapter.getView(0, null, list), 0, 0)

        val container = a.findViewById<ViewGroup>(R.id.formPaneContainer)
        container.findViewById<EditText>(R.id.editAmount).setText("77")
        container.findViewById<View>(R.id.buttonSave).performClick()
        idle()

        assertEquals("панель очищена до подсказки", 0, container.childCount)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.formPaneHint).visibility)
        assertEquals("выделения нет", -1, adapter.selectedTranId)
        val item = adapter.getItem(0)!!
        assertEquals("лента показывает новую сумму", 77.0, item.Amount, 0.001)
        assertEquals("та же операция", id, item.IdTran)
    }

    // ── поворот с открытой формой ───────────────────────────────────────────

    @Test
    @Config(qualifiers = "sw800dp-w1280dp-h728dp-land-mdpi")
    fun rotation_landscapeToLandscape_formReturnsToPaneWithValues() {
        val first = open()
        first.btnOperationAdd(first.findViewById(R.id.listView))
        first.findViewById<ViewGroup>(R.id.formPaneContainer).findViewById<EditText>(R.id.editAmount).setText("123")

        val saved = Bundle()
        controllers.last().saveInstanceState(saved)
        val second = reopen(saved)

        val container = second.findViewById<ViewGroup>(R.id.formPaneContainer)
        assertEquals("форма снова в панели", 1, container.childCount)
        assertEquals("введённое сохранилось", "123", container.findViewById<EditText>(R.id.editAmount).text.toString())
    }

    @Test
    @Config(qualifiers = "sw800dp-w1280dp-h728dp-land-mdpi")
    fun rotation_landscapeToPortrait_formOpensAsScreenWithSameValues() {
        val first = open()
        first.btnOperationAdd(first.findViewById(R.id.listView))
        first.findViewById<ViewGroup>(R.id.formPaneContainer).findViewById<EditText>(R.id.editAmount).setText("456")

        val saved = Bundle()
        controllers.last().saveInstanceState(saved)

        RuntimeEnvironment.setQualifiers("+sw800dp-w800dp-h1208dp-port-mdpi")
        val second = reopen(saved)

        assertEquals("панели в портрете нет", View.GONE, second.findViewById<View>(R.id.formPane).visibility)
        val started = shadowOf(second).nextStartedActivity
        assertNotNull("форма открылась отдельным экраном", started)
        assertEquals(TransactionActivity::class.java.name, started.component!!.className)

        // Тот же снимок, с которым TransactionActivity поднимет форму со введёнными значениями.
        val form = Robolectric.buildActivity(TransactionActivity::class.java, started).create().start().resume()
        controllers2.add(form)
        assertEquals("значения те же", "456", form.get().findViewById<EditText>(R.id.editAmount).text.toString())
    }

    // ── помощники ───────────────────────────────────────────────────────────

    private val controllers2 = ArrayList<ActivityController<TransactionActivity>>()

    private fun insertOperation(amount: Double, comment: String): Int {
        val db = Singleton.instance.getWritableDatabase(context)
        return com.example.wallettransactions.Data.WalletDbCRUD.InsertOperation(
            db, DateUtils.DateToStr(Date()), wallet!!.id, category!!.id, amount, comment
        ).toInt()
    }

    private fun open(): MainActivity {
        val c = Robolectric.buildActivity(MainActivity::class.java, Intent(context, MainActivity::class.java))
            .create().start().postCreate(null)
        controllers.add(c)
        idle()
        layout(c.get())
        return c.get()
    }

    private fun reopen(saved: Bundle): MainActivity {
        val last = controllers.removeAt(controllers.size - 1)
        last.pause().stop().destroy()
        val c = Robolectric.buildActivity(MainActivity::class.java, Intent(context, MainActivity::class.java))
            .create(saved).start().postCreate(null)
        controllers.add(c)
        idle()
        layout(c.get())
        return c.get()
    }

    private fun layout(a: MainActivity) {
        val root = a.findViewById<View>(android.R.id.content)
        val dm = a.resources.displayMetrics
        root.measure(
            View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, dm.widthPixels, dm.heightPixels)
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
