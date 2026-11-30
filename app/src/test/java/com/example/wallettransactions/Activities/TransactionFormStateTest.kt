package com.example.wallettransactions.Activities

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.DataItems.Accounts.AccountItem
import com.example.wallettransactions.DataItems.CurrencyConversion.CurrencyPairList
import com.example.wallettransactions.DateUtils
import com.example.wallettransactions.R
import com.example.wallettransactions.Singleton
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import java.util.Date

/**
 * openspec tablet-layout, D5: форма вынесена в [TransactionForm]. Проверяем, что
 * `android:onClick` раскладки по-прежнему доходит до формы (раскладку раздувают с контроллером
 * как с контекстом) и что состояние формы переживает пересоздание хозяина — это основа
 * «при повороте с открытой формой введённые значения сохраняются».
 */
@RunWith(RobolectricTestRunner::class)
class TransactionFormStateTest {

    private lateinit var context: Context
    private val controllers = ArrayList<ActivityController<TransactionActivity>>()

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
        for (c in controllers) c.pause().stop().destroy()
        resetSingleton()
    }

    @Test
    fun layoutOnClick_reachesTheForm_kindChip() {
        val a = open(intent(0.0))
        val slotTop = a.findViewById<TextView>(R.id.editSlotTop)
        assertEquals("расход по умолчанию", a.getString(R.string.operation_slot_expense_category), slotTop.hint.toString())

        a.findViewById<View>(R.id.kindIncome).performClick()

        assertEquals("клик по чипу дошёл до формы", a.getString(R.string.operation_slot_income_category), slotTop.hint.toString())
    }

    @Test
    fun layoutOnClick_reachesTheForm_keypad() {
        val a = open(intent(0.0))
        val amount = a.findViewById<EditText>(R.id.editAmount)
        assertEquals("", amount.text.toString())

        val key = findByTag(a.findViewById(android.R.id.content), "7")
        assertNotNull("клавиша «7» есть в раскладке", key)
        key!!.performClick()

        assertEquals("клик по клавише дошёл до формы", "7", amount.text.toString())
    }

    @Test
    fun snapshot_survivesRecreation_amountCommentKind() {
        val first = open(intent(150.0))
        first.findViewById<EditText>(R.id.editAmount).setText("42.5")
        first.findViewById<EditText>(R.id.editComment).setText("набрано до поворота")
        first.findViewById<View>(R.id.kindIncome).performClick()

        val saved = Bundle()
        controllers.last().saveInstanceState(saved)

        val second = reopen(saved)
        assertEquals("сумма", "42.5", second.findViewById<EditText>(R.id.editAmount).text.toString())
        assertEquals("комментарий", "набрано до поворота", second.findViewById<EditText>(R.id.editComment).text.toString())
        assertEquals(
            "вид операции", second.getString(R.string.operation_slot_income_category),
            second.findViewById<TextView>(R.id.editSlotTop).hint.toString()
        )
    }

    @Test
    fun snapshot_viaRestoreExtra_opensWithSameValues() {
        // Переезд из правой панели на отдельный экран: снимок идёт в extras, не в savedInstanceState.
        val first = open(intent(150.0))
        first.findViewById<EditText>(R.id.editAmount).setText("99")
        val formBundle = Bundle()
        controllers.last().saveInstanceState(formBundle)
        val snapshot = formBundle.getBundle("TransactionActivity.form")
        assertNotNull(snapshot)

        val second = open(intent(0.0).putExtra(TransactionActivity.cRestoreState, snapshot))
        assertEquals("сумма из снимка, а не из аргументов", "99", second.findViewById<EditText>(R.id.editAmount).text.toString())
    }

    @Test
    fun editMode_snapshot_keepsEditedAmount_andSaveStaysEnabled() {
        // Правка: оригиналы берутся из аргументов, набранное — поверх; «Сохранить» горит, пока отличается.
        val db = Singleton.instance.getWritableDatabase(context)
        val base = intent(150.0)
        val from = base.getIntExtra(TransactionActivity.cFrom, 0)
        val to = base.getIntExtra(TransactionActivity.cTo, 0)
        val id = com.example.wallettransactions.Data.WalletDbCRUD.InsertOperation(
            db, base.getStringExtra(TransactionActivity.cDate)!!, from, to, 150.0, "кофе"
        ).toInt()
        val edit = base.putExtra(TransactionActivity.cIsEdit, true).putExtra(TransactionActivity.cTranId, id)

        val first = open(edit)
        val save = first.findViewById<View>(R.id.buttonSave)
        assertTrue("без правок «Сохранить» погашена", !save.isEnabled)
        first.findViewById<EditText>(R.id.editAmount).setText("151")
        assertTrue("после правки горит", save.isEnabled)

        val saved = Bundle()
        controllers.last().saveInstanceState(saved)
        val second = reopen(saved)
        assertEquals("151", second.findViewById<EditText>(R.id.editAmount).text.toString())
        assertTrue("после пересоздания «Сохранить» всё ещё горит", second.findViewById<View>(R.id.buttonSave).isEnabled)
    }

    // ── помощники ───────────────────────────────────────────────────────────

    private fun findByTag(root: View, tag: String): View? {
        if (tag == root.tag) return root
        if (root is android.view.ViewGroup) {
            for (i in 0 until root.childCount) findByTag(root.getChildAt(i), tag)?.let { return it }
        }
        return null
    }

    private fun intent(amount: Double): Intent {
        var wallet: AccountItem? = null
        var category: AccountItem? = null
        for (a in Singleton.instance.getAccounts(context).allAccounts) {
            if (a.systemKind != AccountItem.SystemKind.NONE) continue
            if (a.isOperatingAccount && wallet == null) wallet = a
            if (!a.isOperatingAccount && category == null) category = a
        }
        assertNotNull(wallet)
        assertNotNull(category)
        return Intent(context, TransactionActivity::class.java)
            .putExtra(TransactionActivity.cDate, DateUtils.DateToStr(Date()))
            .putExtra(TransactionActivity.cAmount, amount)
            .putExtra(TransactionActivity.cComment, "кофе")
            .putExtra(TransactionActivity.cFrom, wallet!!.id)
            .putExtra(TransactionActivity.cTo, category!!.id)
            .putExtra(TransactionActivity.cIsEdit, false)
            .putExtra(TransactionActivity.cKind, "expense")
    }

    private fun open(intent: Intent): TransactionActivity {
        val c = Robolectric.buildActivity(TransactionActivity::class.java, intent).create().start().resume()
        controllers.add(c)
        return c.get()
    }

    private fun reopen(saved: Bundle): TransactionActivity {
        val last = controllers.removeAt(controllers.size - 1)
        val intent = last.get().intent
        last.pause().stop().destroy()
        val c = Robolectric.buildActivity(TransactionActivity::class.java, intent).create(saved).start().resume()
        controllers.add(c)
        return c.get()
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
