package com.example.wallettransactions.Activities

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.AppSettings
import com.example.wallettransactions.Data.WalletDbCRUD
import com.example.wallettransactions.DataItems.CurrencyConversion.CurrencyPairList
import com.example.wallettransactions.PeriodFilterState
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
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.util.Calendar
import java.util.GregorianCalendar

/**
 * openspec reports-table-totals, спека reports: итог справа от подписей «Расходы» и «Доходы».
 *
 * Итог таблицы — её же `total`: сужается общим фильтром вместе со строками, в отличие от
 * плиток «Доход»/«Расход» карточки периода, которые считаются без фильтра. «~?» — когда
 * эквивалент хоть одной строки не посчитан. Настройка «Скрывать суммы итогов» итоги таблиц
 * не прячет.
 *
 * Данные — ноябрь 2026 в RUB: расходы «Карта»→«Продукты» 300 и «Карта»→«Транспорт» 200,
 * «Наличные»→«Продукты» 200 (всего 700, с «Карты» 500), доход «Зарплата»→«Карта» 400.
 * Суммы меньше тысячи — чтобы не зависеть от разделителя разрядов.
 */
@RunWith(RobolectricTestRunner::class)
class ReportTableTotalsTest {

    private lateinit var context: Context
    private lateinit var db: SQLiteDatabase
    private var originalPass: Any? = null

    private var icon = 0L
    private var card = 0
    private var cash = 0
    private var usdWallet = 0
    private var food = 0
    private var transport = 0
    private var salary = 0

    @Before
    fun setUp() {
        resetSingleton()
        context = ApplicationProvider.getApplicationContext()
        AppSettings.setFilterAccounts(context, "")
        AppSettings.setFilterOperationKind(context, "all")
        AppSettings.setFilterSearchText(context, "")
        AppSettings.setFilterAmountRange(context, null, null)
        AppSettings.setFilterEqRange(context, null, null)
        AppSettings.setHideSummaryAmounts(context, false)

        db = Singleton.instance.getWritableDatabase(context)
        for (table in arrayOf(
            "operation", "operation_link", "account_operating",
            "account", "currency_conversion", "currency_pair_rate", "currency_pair",
            "currency", "icon", "operation_template_step", "operation_template"
        )) {
            db.execSQL("DELETE FROM $table")
        }
        db.execSQL("DELETE FROM sqlite_sequence")

        icon = insert("icon", "name", "unknown", "image", byteArrayOf(0), "icon_type", 1)
        val rub = insert("currency", "name", "Рубль", "iso_code", "RUB", "icon_id", icon, "symbol", "₽")
        val usd = insert("currency", "name", "Доллар", "iso_code", "USD", "icon_id", icon, "symbol", "$")
        card = WalletDbCRUD.InsertOperatingAccount(db, "Карта", "", icon.toInt(), rub.toInt()).toInt()
        cash = WalletDbCRUD.InsertOperatingAccount(db, "Наличные", "", icon.toInt(), rub.toInt()).toInt()
        usdWallet = WalletDbCRUD.InsertOperatingAccount(db, "Доллары", "", icon.toInt(), usd.toInt()).toInt()
        food = category("Продукты")
        transport = category("Транспорт")
        salary = category("Зарплата")
        Singleton.instance.reloadAccounts(context)

        val state = PeriodFilterState.get(context)
        state.setPeriod(context, GregorianCalendar(2026, Calendar.NOVEMBER, 1).time,
            GregorianCalendar(2026, Calendar.NOVEMBER, 30).time)
        state.setCurrencyEq(context, Singleton.instance.getCurrencyList(context).getCurrencyByISO("RUB"))
        state.setAccountIds(context, emptyList())

        originalPass = swapSyncPass(noNetworkPass())
    }

    @After
    fun tearDown() {
        swapSyncPass(originalPass)
        resetSingleton()
    }

    // ── итог = сумма строк ─────────────────────────────────────────────────

    @Test
    fun totals_equalSumOfRows_withSignAndNoMarks() {
        seedExpenses()
        seedIncome()
        val a = openReport()

        val expenses = totalText(a, R.id.captionExpansesTotal)
        val incomes = totalText(a, R.id.captionIncomesTotal)

        assertTrue("расходы 300+200+200: «$expenses»", expenses.contains("700"))
        assertTrue("расход со знаком минус: «$expenses»", expenses.startsWith("-") || expenses.startsWith("−"))
        assertTrue("доход 400: «$incomes»", incomes.contains("400"))
        assertFalse("доход без минуса: «$incomes»", incomes.startsWith("-") || incomes.startsWith("−"))
        assertFalse("без пометок: «$expenses»", expenses.contains("≈") || expenses.contains("~"))
        assertEquals("итоги видны", View.VISIBLE, a.findViewById<View>(R.id.captionExpansesTotal).visibility)
    }

    // ── фильтр сужает итог, но не карточку ─────────────────────────────────

    @Test
    fun filter_narrowsTableTotal_butNotCardTile() {
        seedExpenses()
        seedIncome()
        PeriodFilterState.get(context).setAccountIds(context, listOf(card))
        val a = openReport()

        val tableTotal = totalText(a, R.id.captionExpansesTotal)
        val cardTile = totalText(a, R.id.expenseSum)

        assertTrue("через «Карту» 300+200: «$tableTotal»", tableTotal.contains("500"))
        assertFalse("«Наличные» отфильтрованы: «$tableTotal»", tableTotal.contains("700"))
        assertTrue("плитка карточки без фильтра: «$cardTile»", cardTile.contains("700"))
    }

    // ── нет курса — «~?» ────────────────────────────────────────────────────

    @Test
    fun rowWithoutRate_makesTotalUnknown_notPartialSum() {
        seedExpenses()
        // Расход в USD, а курса USD→RUB на дату нет: строка «Продукты» остаётся без эквивалента.
        WalletDbCRUD.InsertOperation(db, "2026-11-12 12:00", usdWallet, food, 50.0, "")
        val a = openReport()

        val expenses = totalText(a, R.id.captionExpansesTotal)

        assertTrue("«~?», а не сумма остальных строк: «$expenses»", expenses.startsWith("~?"))
        assertFalse("частичной суммы нет: «$expenses»", expenses.contains("700"))
    }

    // ── пустая секция ───────────────────────────────────────────────────────

    @Test
    fun emptySection_hidesHeaderWithTotalAndCard() {
        seedExpenses() // доходов в периоде нет
        val a = openReport()

        assertEquals("заголовок «Доходы» с итогом скрыт", View.GONE, a.findViewById<View>(R.id.rowIncomesHeader).visibility)
        assertEquals("карточка «Доходы» скрыта", View.GONE, a.findViewById<View>(R.id.cardIncomes).visibility)
        assertEquals("«Расходы» на месте", View.VISIBLE, a.findViewById<View>(R.id.rowExpansesHeader).visibility)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.cardExpanses).visibility)
    }

    // ── «Скрывать суммы итогов» итоги таблиц не прячет ─────────────────────

    @Test
    fun hideSummaryAmounts_doesNotHideTableTotals() {
        seedExpenses()
        seedIncome()
        AppSettings.setHideSummaryAmounts(context, true)
        val a = openReport()

        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.rowExpansesHeader).visibility)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.captionExpansesTotal).visibility)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.captionIncomesTotal).visibility)
        assertTrue(totalText(a, R.id.captionExpansesTotal).contains("700"))
        assertTrue(totalText(a, R.id.captionIncomesTotal).contains("400"))
    }

    @Test
    @Config(qualifiers = "sw800dp-w1280dp-h728dp-land-mdpi")
    fun landscapeTablet_bothColumnsShowTotals_evenWithHiddenSummary() {
        seedExpenses()
        seedIncome()
        AppSettings.setHideSummaryAmounts(context, true)
        val a = openReport()

        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.captionExpansesTotal).visibility)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.captionIncomesTotal).visibility)
        assertTrue(totalText(a, R.id.captionExpansesTotal).contains("700"))
        assertTrue(totalText(a, R.id.captionIncomesTotal).contains("400"))
    }

    // ── помощники ───────────────────────────────────────────────────────────

    private fun seedExpenses() {
        WalletDbCRUD.InsertOperation(db, "2026-11-05 10:00", card, food, 300.0, "")
        WalletDbCRUD.InsertOperation(db, "2026-11-06 10:00", card, transport, 200.0, "")
        WalletDbCRUD.InsertOperation(db, "2026-11-07 10:00", cash, food, 200.0, "")
    }

    private fun seedIncome() {
        WalletDbCRUD.InsertOperation(db, "2026-11-10 10:00", salary, card, 400.0, "")
    }

    private fun totalText(a: ReportActivity, id: Int): String =
        a.findViewById<TextView>(id).text.toString()

    private fun openReport(): ReportActivity {
        val c = Robolectric.buildActivity(ReportActivity::class.java, Intent(context, ReportActivity::class.java))
            .create().start().postCreate(null)
        shadowOf(Looper.getMainLooper()).idle()
        return c.get()
    }

    private fun category(name: String): Int =
        insert(
            "account", "name", name, "comment", "", "icon_id", icon,
            "system_kind", 0, "kind", 0, "uuid", java.util.UUID.randomUUID().toString()
        ).toInt()

    private fun insert(table: String, vararg kv: Any): Long {
        val cv = ContentValues()
        var i = 0
        while (i < kv.size) {
            val key = kv[i] as String
            when (val value = kv[i + 1]) {
                is Int -> cv.put(key, value)
                is Long -> cv.put(key, value)
                is ByteArray -> cv.put(key, value)
                else -> cv.put(key, value as String)
            }
            i += 2
        }
        return db.insertOrThrow(table, null, cv)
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
        val state = PeriodFilterState::class.java.getDeclaredField("instance")
        state.isAccessible = true
        state.set(null, null)
    }
}
