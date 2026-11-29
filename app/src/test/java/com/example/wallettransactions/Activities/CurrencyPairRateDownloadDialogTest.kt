package com.example.wallettransactions.Activities

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.view.View
import android.widget.EditText
import android.widget.RadioButton
import android.widget.RadioGroup
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.Activities.Fragments.ChooseDatePeriodFragment
import com.example.wallettransactions.Data.WalletDbCRUD
import com.example.wallettransactions.DataItems.CurrencyConversion.CurrencyPairList
import com.example.wallettransactions.R
import com.example.wallettransactions.Singleton
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * openspec rates-year-default: период по умолчанию истории курса — год до последнего курса;
 * диалог «Загрузка котировок» берёт период, показанный на экране, а объёмы идут «Каждый месяц»
 * (по умолчанию), «Каждый понедельник», «Каждый день».
 */
@RunWith(RobolectricTestRunner::class)
class CurrencyPairRateDownloadDialogTest {

    private lateinit var context: Context
    private lateinit var db: SQLiteDatabase
    private var controller: ActivityController<CurrencyPairRateListActivity>? = null
    private lateinit var symbol: String

    private val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val shown = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())

    private fun daysAgo(n: Int): Date {
        val c = Calendar.getInstance()
        c.add(Calendar.DAY_OF_YEAR, -n)
        return c.time
    }

    private fun yearBefore(d: Date): Date {
        val c = Calendar.getInstance()
        c.time = d
        c.add(Calendar.YEAR, -1)
        return c.time
    }

    @Before
    fun setUp() {
        resetSingleton()
        context = ApplicationProvider.getApplicationContext()
        db = Singleton.instance.getWritableDatabase(context)
        db.execSQL("UPDATE icon SET image = x'00'") // картинки сида не влезают в CursorWindow Robolectric
        // Чистый лист: курсы набора гасим, берём первую живую пару и кладём ей один курс 10 дней назад.
        db.execSQL("UPDATE currency_pair_rate SET deleted_at = 1")
        val c = db.rawQuery("SELECT symbol FROM currency_pair WHERE deleted_at IS NULL ORDER BY _id LIMIT 1", null)
        try {
            c.moveToFirst()
            symbol = c.getString(0)
        } finally {
            c.close()
        }
        WalletDbCRUD.InsertOrReplaceRate(db, symbol, iso.format(daysAgo(10)), 90.0)
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        resetSingleton()
    }

    @Test
    fun historyDefault_isYearBeforeLastRate() {
        val a = open()
        val fragment = a.supportFragmentManager.findFragmentById(R.id.fragmentDatePeriod) as ChooseDatePeriodFragment

        assertEquals(iso.format(daysAgo(10)), iso.format(fragment.getDateTo()))
        assertEquals(iso.format(yearBefore(daysAgo(10))), iso.format(fragment.getDateFrom()))
    }

    @Test
    fun downloadDialog_takesScreenPeriod_whichIsAYear() {
        val a = open()
        val dlg = openDownloadDialog(a)

        assertEquals(shown.format(yearBefore(daysAgo(10))), dlg.findViewById<EditText>(R.id.inputFrom).text.toString())
        assertEquals(shown.format(daysAgo(10)), dlg.findViewById<EditText>(R.id.inputTo).text.toString())
    }

    @Test
    fun downloadDialog_followsChangedScreenPeriod() {
        val a = open()
        val fragment = a.supportFragmentManager.findFragmentById(R.id.fragmentDatePeriod) as ChooseDatePeriodFragment
        fragment.setDateFrom(iso.parse("2024-01-01")!!)
        fragment.setDateTo(iso.parse("2024-12-31")!!)

        val dlg = openDownloadDialog(a)

        assertEquals("01.01.2024", dlg.findViewById<EditText>(R.id.inputFrom).text.toString())
        assertEquals("31.12.2024", dlg.findViewById<EditText>(R.id.inputTo).text.toString())
    }

    @Test
    fun downloadDialog_orderMonthMondayDay_monthByDefault() {
        val dlg = openDownloadDialog(open())

        val group = dlg.findViewById<RadioGroup>(R.id.radioGroupFreq)
        val ids = (0 until group.childCount).map { group.getChildAt(it).id }
        assertEquals(listOf(R.id.radioMonth, R.id.radioMonday, R.id.radioDay), ids)
        assertEquals(R.id.radioMonth, group.checkedRadioButtonId)
        assertEquals(true, dlg.findViewById<RadioButton>(R.id.radioMonth).isChecked)
    }

    // ── помощники ───────────────────────────────────────────────────────────

    private fun open(): CurrencyPairRateListActivity {
        val intent = Intent(context, CurrencyPairRateListActivity::class.java)
            .putExtra(CurrencyPairRateListActivity.ARG_ITEM_SYMBOL, symbol)
        val c = Robolectric.buildActivity(CurrencyPairRateListActivity::class.java, intent).setup()
        controller = c
        return c.get()
    }

    private fun openDownloadDialog(a: CurrencyPairRateListActivity): AlertDialog {
        a.btnDownloadRates(View(context))
        return ShadowDialog.getLatestDialog() as AlertDialog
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
