package com.example.wallettransactions.Activities

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.view.View
import android.widget.EditText
import android.widget.RadioButton
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.Data.WalletDbCRUD
import com.example.wallettransactions.DataItems.Accounts.AccountItem
import com.example.wallettransactions.DataItems.CurrencyConversion.CurrencyPairList
import com.example.wallettransactions.DataItems.Operations.OperationDraft
import com.example.wallettransactions.DateUtils
import com.example.wallettransactions.R
import com.example.wallettransactions.Singleton
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController

/**
 * openspec operation-long-press-menu, спека operation-entry «Дубль операции»: окно «Новая
 * операция» из `TransactionActivity.buildDuplicateIntent` несёт все поля исходной операции,
 * включая дату, сумму получателя и комиссию; исходная операция остаётся как была.
 */
@RunWith(RobolectricTestRunner::class)
class TransactionDuplicateTest {

    private lateinit var context: Context
    private lateinit var db: SQLiteDatabase
    private val controllers = ArrayList<ActivityController<TransactionActivity>>()
    private val date = DateUtils.StrToDate("2026-03-03 14:30:00")

    private lateinit var cardEur: AccountItem
    private lateinit var cashEur: AccountItem
    private lateinit var cashUsd: AccountItem
    private lateinit var food: AccountItem
    private lateinit var fee: AccountItem

    @Before
    fun setUp() {
        resetSingleton()
        context = ApplicationProvider.getApplicationContext()
        db = Singleton.instance.getWritableDatabase(context)
        db.execSQL("UPDATE icon SET image = x'00'")
        val c = db.rawQuery("SELECT (SELECT _id FROM icon LIMIT 1), " +
            "(SELECT _id FROM currency WHERE iso_code = 'EUR'), " +
            "(SELECT _id FROM currency WHERE iso_code = 'USD')", null)
        val icon: Int
        val eur: Int
        val usd: Int
        try {
            c.moveToFirst()
            icon = c.getInt(0)
            eur = c.getInt(1)
            usd = c.getInt(2)
        } finally {
            c.close()
        }
        WalletDbCRUD.InsertOperatingAccount(db, "Тест-карта", "", icon, eur)
        WalletDbCRUD.InsertOperatingAccount(db, "Тест-наличные", "", icon, eur)
        WalletDbCRUD.InsertOperatingAccount(db, "Тест-доллары", "", icon, usd)
        WalletDbCRUD.InsertAccount(db, "Тест-продукты", "", icon, false)
        WalletDbCRUD.InsertAccount(db, "Тест-комиссии", "", icon, false)
        Singleton.instance.reloadAccounts(context)
        cardEur = account("Тест-карта")
        cashEur = account("Тест-наличные")
        cashUsd = account("Тест-доллары")
        food = account("Тест-продукты")
        fee = account("Тест-комиссии")
    }

    @After
    fun tearDown() {
        for (c in controllers) c.pause().stop().destroy()
        resetSingleton()
    }

    private fun account(name: String): AccountItem =
        Singleton.instance.getAccounts(context).allAccounts.first { it.name == name }

    private fun draft(kind: OperationDraft.Kind, from: AccountItem, to: AccountItem, amount: Double,
                      amountTo: Double? = null, commission: OperationDraft.Commission? = null) =
        OperationDraft(kind, from, to, amount, amountTo, "Хлеб", date, commission)

    private fun open(draft: OperationDraft): TransactionActivity {
        val c = Robolectric.buildActivity(TransactionActivity::class.java,
            TransactionActivity.buildDuplicateIntent(context, draft)).create().start().resume()
        controllers.add(c)
        return c.get()
    }

    private fun operationCount(): Int {
        val c = db.rawQuery("SELECT count(*) FROM operation WHERE deleted_at IS NULL", null)
        try {
            c.moveToFirst()
            return c.getInt(0)
        } finally {
            c.close()
        }
    }

    @Test
    fun duplicateOfExpense_carriesAllFieldsAndTheOriginalDate() {
        val a = open(draft(OperationDraft.Kind.expense, cardEur, food, 500.0))

        assertEquals("Новая операция, а не правка",
            a.getString(R.string.operation_title_new), a.findViewById<TextView>(R.id.screenTitle).text.toString())
        assertEquals("500", a.findViewById<EditText>(R.id.editAmount).text.toString())
        assertEquals("Хлеб", a.findViewById<EditText>(R.id.editComment).text.toString())
        assertEquals("время исходной операции", "14:30", a.findViewById<EditText>(R.id.editTime).text.toString())
        assertTrue("дата исходной операции, не сегодняшняя",
            a.findViewById<EditText>(R.id.editDate).text.toString().contains("2026"))
        assertEquals("кошелёк и статья те же", "Тест-карта", a.findViewById<EditText>(R.id.editSlotBottom).text.toString())
        assertEquals("Тест-продукты", a.findViewById<EditText>(R.id.editSlotTop).text.toString())
        assertEquals("кнопки удаления в новой операции нет", View.GONE, a.findViewById<View>(R.id.btnDelete).visibility)
    }

    @Test
    fun duplicateOfTransferWithCommission_carriesCommissionAccountAmountAndSide() {
        val a = open(draft(OperationDraft.Kind.transfer, cardEur, cashEur, 1500.0,
            commission = OperationDraft.Commission(fee, 50.0, true)))

        assertEquals("Тест-карта", a.findViewById<EditText>(R.id.editSlotTop).text.toString())
        assertEquals("Тест-наличные", a.findViewById<EditText>(R.id.editSlotBottom).text.toString())
        assertEquals("комиссия включена", View.VISIBLE, a.findViewById<View>(R.id.groupCommissionDetails).visibility)
        assertEquals("Тест-комиссии", a.findViewById<EditText>(R.id.editCommissionAccount).text.toString())
        assertEquals("50.00", a.findViewById<EditText>(R.id.editCommissionAmount).text.toString())
        assertTrue("списана с получателя", a.findViewById<RadioButton>(R.id.radioCommissionFromDest).isChecked)
    }

    @Test
    fun duplicateOfCrossCurrencyTransfer_keepsRecipientAmountAsEntered() {
        val a = open(draft(OperationDraft.Kind.transfer, cardEur, cashUsd, 100.0, amountTo = 9512.35))

        assertEquals("Тест-доллары", a.findViewById<EditText>(R.id.editSlotBottom).text.toString())
        assertEquals("сумма получателя исходной операции", "9512.35",
            a.findViewById<EditText>(R.id.editAmountTo).text.toString())
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.rowAmountTo).visibility)
    }

    @Test
    fun withoutDuplicateExtras_commissionStaysOff() {
        val a = open(draft(OperationDraft.Kind.transfer, cardEur, cashEur, 1500.0))

        assertEquals(View.GONE, a.findViewById<View>(R.id.groupCommissionDetails).visibility)
    }

    @Test
    fun saveDuplicate_addsANewOperationAndKeepsTheOriginal() {
        val originalId = WalletDbCRUD.InsertOperation(db, "2026-03-03 14:30:00", cardEur.id, food.id, 500.0, "Хлеб")
        assertEquals(1, operationCount())
        val a = open(draft(OperationDraft.Kind.expense, cardEur, food, 500.0))

        a.SaveClick(null)

        assertEquals("исходная и дубль", 2, operationCount())
        val c = db.rawQuery("SELECT amount, comment, date, deleted_at FROM operation WHERE _id = ?",
            arrayOf(originalId.toString()))
        try {
            assertTrue(c.moveToFirst())
            assertEquals(500.0, c.getDouble(0), 0.0001)
            assertEquals("Хлеб", c.getString(1))
            assertEquals("2026-03-03 14:30:00", c.getString(2))
            assertTrue("исходная не удалена", c.isNull(3))
        } finally {
            c.close()
        }
        val d = db.rawQuery("SELECT count(*) FROM operation WHERE date LIKE '2026-03-03 14:30%' " +
            "AND amount = 500 AND comment = 'Хлеб' AND uuid <> (SELECT uuid FROM operation WHERE _id = ?)",
            arrayOf(originalId.toString()))
        try {
            d.moveToFirst()
            assertEquals("дубль на той же дате с новым uuid", 1, d.getInt(0))
        } finally {
            d.close()
        }
    }

    /** Главная проводка — первая из записанных (база пуста до сохранения); комиссия и нога идут за ней. */
    private fun linksOfFirst(): List<Pair<Int, Int>> {
        val main = db.rawQuery("SELECT min(_id) FROM operation", null)
        val mainId: Int
        try {
            main.moveToFirst()
            mainId = main.getInt(0)
        } finally {
            main.close()
        }
        return WalletDbCRUD.GetLinkedOperations(db, mainId).map { it.key to it.value.value }
    }

    private fun amountOf(id: Int): Double {
        val c = db.rawQuery("SELECT amount FROM operation WHERE _id = ?", arrayOf(id.toString()))
        try {
            c.moveToFirst()
            return c.getDouble(0)
        } finally {
            c.close()
        }
    }

    @Test
    fun saveDuplicateOfTransferWithCommission_writesMainAndLinkedCommission() {
        val a = open(draft(OperationDraft.Kind.transfer, cardEur, cashEur, 1500.0,
            commission = OperationDraft.Commission(fee, 50.0, false)))

        a.SaveClick(null)

        val links = linksOfFirst()
        assertEquals("одна связанная проводка — комиссия", 1, links.size)
        assertEquals("тип связки — комиссия", 1, links[0].second)
        assertEquals(50.0, amountOf(links[0].first), 0.0001)
        assertEquals("главная и комиссия", 2, operationCount())
    }

    @Test
    fun saveDuplicateOfCrossCurrencyTransfer_writesLegWithTheEnteredRecipientAmount() {
        val a = open(draft(OperationDraft.Kind.transfer, cardEur, cashUsd, 100.0, amountTo = 9512.35))

        a.SaveClick(null)

        val links = linksOfFirst()
        assertEquals("вторая нога", 1, links.size)
        assertEquals("тип связки — нога", 0, links[0].second)
        assertEquals("сумма получателя та же, что у исходной", 9512.35, amountOf(links[0].first), 0.0001)
        assertEquals("главная и нога", 2, operationCount())
    }

    @Test
    fun closeDuplicateWithoutSaving_writesNothing() {
        assertEquals(0, operationCount())
        val a = open(draft(OperationDraft.Kind.expense, cardEur, food, 500.0))

        a.btnUp(a.findViewById(R.id.editAmount))

        assertEquals(0, operationCount())
        assertTrue("окно закрыто", a.isFinishing)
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
