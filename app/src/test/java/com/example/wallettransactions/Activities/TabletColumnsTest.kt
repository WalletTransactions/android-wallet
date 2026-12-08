package com.example.wallettransactions.Activities

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.DataItems.CurrencyConversion.CurrencyPairList
import com.example.wallettransactions.R
import com.example.wallettransactions.Singleton
import com.example.wallettransactions.sync.SyncLog
import com.example.wallettransactions.sync.SyncRunner
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/**
 * openspec tablet-layout, этап 3 (D4), спека large-screen-layout: «Отчёты» в две колонки и
 * «Кошельки» сеткой.
 *
 * Профили экрана — как у реальных устройств: N8000 в альбоме `sw800dp-w1280dp-h728dp-land`
 * (`adb shell am get-config`), Pixel 8 Pro в альбоме `sw411dp-w915dp-h411dp-land`.
 */
@RunWith(RobolectricTestRunner::class)
class TabletColumnsTest {

    private lateinit var context: Context
    private var originalPass: Any? = null

    @Before
    fun setUp() {
        resetSingleton()
        context = ApplicationProvider.getApplicationContext()
        val db = Singleton.instance.getWritableDatabase(context)
        db.execSQL("UPDATE icon SET image = x'00'") // картинки сида не влезают в CursorWindow Robolectric
        originalPass = swapSyncPass(noNetworkPass())
    }

    @After
    fun tearDown() {
        swapSyncPass(originalPass)
        resetSingleton()
    }

    // ── «Кошельки»: упаковка в строки сетки (задача 3.3) ─────────────────────────

    /** Кошелёк или заголовок секции: для проверки порядка достаточно названия. */
    private data class Item(val name: String, val header: Boolean = false)

    private fun pack(rows: List<Item>, columns: Int) = WalletGrid.pack(rows, columns) { it.header }

    @Test
    fun grid_threeWallets_twoColumns_leftToRightByOrder() {
        // Порядок «по убыванию остатка» задаёт сам список — сетка его не меняет.
        val rows = listOf(Item("fat"), Item("mid"), Item("thin"))
        val lines = pack(rows, 2)
        assertEquals(listOf(listOf(Item("fat"), Item("mid")), listOf(Item("thin"))), lines)
        assertEquals("слева направо, затем вниз", rows, lines.flatten())
    }

    @Test
    fun grid_sectionHeader_takesWholeRow_andBreaksIncompleteRow() {
        val rows = listOf(
            Item("Ликвидные", header = true), Item("a"), Item("b"), Item("c"),
            Item("Капитал", header = true), Item("d"),
            Item("Долги", header = true), Item("e"), Item("f")
        )
        val lines = pack(rows, 2)
        assertEquals(
            listOf(
                listOf(Item("Ликвидные", true)),
                listOf(Item("a"), Item("b")),
                listOf(Item("c")),                // неполная строка обрывается заголовком
                listOf(Item("Капитал", true)),
                listOf(Item("d")),
                listOf(Item("Долги", true)),
                listOf(Item("e"), Item("f"))
            ),
            lines
        )
        for (line in lines) {
            if (line.any { it.header }) assertEquals("заголовок — один на всю строку", 1, line.size)
        }
    }

    @Test
    fun grid_oneWallet_staysOneCell_notStretched() {
        assertEquals(listOf(listOf(Item("only"))), pack(listOf(Item("only")), 2))
    }

    @Test
    fun grid_oneColumn_isPlainList() {
        // Телефон: строки списка те же, что до сетки — по одному кошельку и заголовки.
        val rows = listOf(Item("S", header = true), Item("a"), Item("b"), Item("c"))
        assertEquals(rows.map { listOf(it) }, pack(rows, 1))
        assertEquals(rows.map { listOf(it) }, pack(rows, 0)) // некорректное число — как одна колонка
    }

    @Test
    fun grid_empty() {
        assertEquals(emptyList<List<Item>>(), pack(emptyList(), 2))
    }

    @Test
    @Config(qualifiers = "sw800dp-w1280dp-h728dp-land-mdpi")
    fun walletColumns_n8000Landscape_two() {
        assertEquals(2, context.resources.getInteger(R.integer.wallet_columns))
    }

    @Test
    @Config(qualifiers = "sw800dp-w800dp-h1208dp-port-mdpi")
    fun walletColumns_n8000Portrait_one() {
        assertEquals(1, context.resources.getInteger(R.integer.wallet_columns))
    }

    @Test
    @Config(qualifiers = "sw411dp-w915dp-h411dp-land-xxhdpi")
    fun walletColumns_phoneLandscape_one() {
        assertEquals(1, context.resources.getInteger(R.integer.wallet_columns))
    }

    // ── «Отчёты»: две колонки (задача 3.2) ──────────────────────────────────────

    @Test
    @Config(qualifiers = "sw800dp-w1280dp-h728dp-land-mdpi")
    fun report_n8000Landscape_bothSections_sideBySide() {
        val a = openReport()
        showSections(a, expenses = true, incomes = true)
        relayout(a)

        val expenses = a.findViewById<View>(R.id.cardExpanses)
        val incomes = a.findViewById<View>(R.id.cardIncomes)
        val columns = a.findViewById<View>(R.id.reportColumns)

        val expensesLeft = absLeft(expenses, columns)
        val incomesLeft = absLeft(incomes, columns)
        assertTrue("«Расходы» слева, «Доходы» справа ($expensesLeft < $incomesLeft)", expensesLeft < incomesLeft)
        assertEquals("в одном ряду", absTop(expenses, columns), absTop(incomes, columns))
        assertEquals("колонки равной ширины (поля 18+9 и 9+18)", expenses.width, incomes.width)
    }

    @Test
    @Config(qualifiers = "sw800dp-w1280dp-h728dp-land-mdpi")
    fun report_n8000Landscape_onlyExpenses_halfWidth_noEmptyIncomesColumnVisible() {
        val a = openReport()
        showSections(a, expenses = true, incomes = false)
        relayout(a)

        val columns = a.findViewById<View>(R.id.reportColumns)
        val expenses = a.findViewById<View>(R.id.cardExpanses)
        val incomes = a.findViewById<View>(R.id.cardIncomes)

        assertEquals("«Доходы» скрыты целиком", View.GONE, incomes.visibility)
        assertEquals("заголовок «Доходы» с итогом скрыт", View.GONE, a.findViewById<View>(R.id.rowIncomesHeader).visibility)
        // Колонка «Расходы» — ровно половина ряда: карточка шире не становится.
        val cardPlusMargins = expenses.width + (18 + 9)
        assertEquals("половина ширины ряда", columns.width / 2, cardPlusMargins)
        assertTrue("слева", absLeft(expenses, columns) < columns.width / 2)
    }

    @Test
    @Config(qualifiers = "sw800dp-w800dp-h1208dp-port-mdpi")
    fun report_n8000Portrait_stacked() {
        assertStacked()
    }

    @Test
    @Config(qualifiers = "sw411dp-w915dp-h411dp-land-xxhdpi")
    fun report_phoneLandscape_stacked() {
        assertStacked()
    }

    private fun assertStacked() {
        val a = openReport()
        showSections(a, expenses = true, incomes = true)
        relayout(a)
        val expenses = a.findViewById<View>(R.id.cardExpanses)
        val incomes = a.findViewById<View>(R.id.cardIncomes)
        assertTrue("друг под другом", absTop(incomes, a.findViewById(R.id.reportBody)) >
                absTop(expenses, a.findViewById(R.id.reportBody)))
        assertEquals("одинаковая ширина, одна колонка", expenses.width, incomes.width)
        assertEquals("одна колонка", absLeft(expenses, a.findViewById(R.id.reportBody)),
            absLeft(incomes, a.findViewById(R.id.reportBody)))
    }

    // ── помощники ───────────────────────────────────────────────────────────

    private fun openReport(): Activity {
        val c: ActivityController<ReportActivity> =
            Robolectric.buildActivity(ReportActivity::class.java, Intent(context, ReportActivity::class.java))
                .create().start().postCreate(null)
        idle()
        return c.get()
    }

    /** Сидовая база пуста — обе таблицы скрыты; показываем нужные, как при данных за период. */
    private fun showSections(a: Activity, expenses: Boolean, incomes: Boolean) {
        val vis = { on: Boolean -> if (on) View.VISIBLE else View.GONE }
        a.findViewById<View>(R.id.rowExpansesHeader).visibility = vis(expenses)
        a.findViewById<View>(R.id.cardExpanses).visibility = vis(expenses)
        a.findViewById<View>(R.id.rowIncomesHeader).visibility = vis(incomes)
        a.findViewById<View>(R.id.cardIncomes).visibility = vis(incomes)
    }

    private fun relayout(a: Activity) {
        val root = a.findViewById<View>(android.R.id.content)
        val dm = a.resources.displayMetrics
        root.measure(
            View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, dm.widthPixels, dm.heightPixels)
    }

    /** Левый край вида в координатах предка [ancestor]. */
    private fun absLeft(v: View, ancestor: View): Int {
        var x = 0
        var cur: View = v
        while (cur !== ancestor) {
            x += cur.left
            cur = cur.parent as View
        }
        return x
    }

    private fun absTop(v: View, ancestor: View): Int {
        var y = 0
        var cur: View = v
        while (cur !== ancestor) {
            y += cur.top
            cur = cur.parent as View
        }
        return y
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Синк в фоне — без сети и без чужого потока в базе теста. */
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
