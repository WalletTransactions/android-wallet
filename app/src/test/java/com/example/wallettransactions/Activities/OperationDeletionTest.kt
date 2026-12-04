package com.example.wallettransactions.Activities

import android.app.AlertDialog
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.Data.WalletDbCRUD
import com.example.wallettransactions.DataItems.CurrencyConversion.CurrencyPairList
import com.example.wallettransactions.DataItems.Operations.OperationItem
import com.example.wallettransactions.Singleton
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * openspec operation-long-press-menu, design D5: удаление, общее для окна правки и меню ленты.
 * Запись — мягкая (`deleted_at`), связки `operation_link` остаются.
 */
@RunWith(RobolectricTestRunner::class)
class OperationDeletionTest {

    private lateinit var context: Context
    private lateinit var db: SQLiteDatabase
    private var walletA = 0
    private var walletB = 0
    private var bridge = 0
    private var fee = 0

    @Before
    fun setUp() {
        resetSingleton()
        context = ApplicationProvider.getApplicationContext()
        db = Singleton.instance.getWritableDatabase(context)
        db.execSQL("UPDATE icon SET image = x'00'")
        val c = db.rawQuery(
            "SELECT (SELECT _id FROM icon LIMIT 1), (SELECT _id FROM currency WHERE iso_code = 'EUR')", null)
        val icon: Int
        val eur: Int
        try {
            c.moveToFirst()
            icon = c.getInt(0)
            eur = c.getInt(1)
        } finally {
            c.close()
        }
        WalletDbCRUD.InsertOperatingAccount(db, "Карта", "", icon, eur)
        WalletDbCRUD.InsertOperatingAccount(db, "Наличные", "", icon, eur)
        walletA = accountId("Карта")
        walletB = accountId("Наличные")
        WalletDbCRUD.InsertAccount(db, "Мост", "", icon, false)
        WalletDbCRUD.InsertAccount(db, "Комиссии", "", icon, false)
        bridge = accountId("Мост")
        fee = accountId("Комиссии")
    }

    @After
    fun tearDown() {
        resetSingleton()
    }

    private fun accountId(name: String): Int {
        val c = db.rawQuery("SELECT _id FROM account WHERE name = ?", arrayOf(name))
        try {
            c.moveToFirst()
            return c.getInt(0)
        } finally {
            c.close()
        }
    }

    private fun op(from: Int, to: Int, amount: Double): Int =
        WalletDbCRUD.InsertOperation(db, "2026-03-03 14:30:00", from, to, amount, "").toInt()

    private fun isDeleted(id: Int): Boolean {
        val c = db.rawQuery("SELECT deleted_at FROM operation WHERE _id = ?", arrayOf(id.toString()))
        try {
            return c.moveToFirst() && !c.isNull(0)
        } finally {
            c.close()
        }
    }

    private fun linkCount(): Int {
        val c = db.rawQuery("SELECT count(*) FROM operation_link", null)
        try {
            c.moveToFirst()
            return c.getInt(0)
        } finally {
            c.close()
        }
    }

    @Test
    fun parts_all_skipsMissingParts() {
        assertEquals(listOf(5), OperationDeletion.Parts(5, -1, -1).all().toList())
        assertEquals(listOf(5, 6, 7), OperationDeletion.Parts(5, 6, 7).all().toList())
        assertTrue(OperationDeletion.Parts(5, -1, 7).hasCommission)
        assertFalse(OperationDeletion.Parts(5, 6, -1).hasCommission)
    }

    @Test
    fun deleteSingleOperation_marksItDeleted() {
        val id = op(walletA, fee, 500.0)

        OperationDeletion.delete(db, OperationDeletion.Parts(id, -1, -1).all())

        assertTrue(isDeleted(id))
    }

    @Test
    fun deleteWhole_marksMainLegAndCommissionAndKeepsLinks() {
        val main = op(walletA, bridge, 100.0)
        val leg = op(bridge, walletB, 9512.0)
        val commission = op(walletA, fee, 1.0)
        WalletDbCRUD.LinkOperations(db, main.toLong(), leg.toLong(), OperationItem.LinkType.LEG)
        WalletDbCRUD.LinkOperations(db, main.toLong(), commission.toLong(), OperationItem.LinkType.COMMISSION)

        OperationDeletion.delete(db, OperationDeletion.Parts(main, leg, commission).all())

        assertTrue(isDeleted(main))
        assertTrue(isDeleted(leg))
        assertTrue(isDeleted(commission))
        assertEquals("связки переживают мягкое удаление", 2, linkCount())
    }

    @Test
    fun deleteCommissionOnly_leavesTheTransfer() {
        val main = op(walletA, walletB, 1500.0)
        val commission = op(walletA, fee, 50.0)
        WalletDbCRUD.LinkOperations(db, main.toLong(), commission.toLong(), OperationItem.LinkType.COMMISSION)

        OperationDeletion.delete(db, intArrayOf(commission))

        assertFalse(isDeleted(main))
        assertTrue(isDeleted(commission))
    }

    @Test
    fun confirmDialog_forSingleOperation_doesNotDeleteBeforeConfirmation() {
        val id = op(walletA, fee, 500.0)
        var deleted = false

        OperationDeletion.confirmAndDelete(androidx.appcompat.view.ContextThemeWrapper(context,
            androidx.appcompat.R.style.Theme_AppCompat), OperationDeletion.Parts(id, -1, -1)) { deleted = true }

        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
        assertTrue(dialog.isShowing)
        assertFalse("пока не подтвердили — ничего не удалено", isDeleted(id))
        assertFalse(deleted)

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        assertTrue(isDeleted(id))
        assertTrue(deleted)
    }

    @Test
    fun confirmDialog_cancel_keepsTheOperation() {
        val id = op(walletA, fee, 500.0)

        OperationDeletion.confirmAndDelete(androidx.appcompat.view.ContextThemeWrapper(context,
            androidx.appcompat.R.style.Theme_AppCompat), OperationDeletion.Parts(id, -1, -1)) {
            throw AssertionError("отмена не должна удалять")
        }
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        assertFalse(isDeleted(id))
    }

    @Test
    fun confirmDialog_withCommission_offersCommissionOrWhole() {
        val main = op(walletA, walletB, 1500.0)
        val commission = op(walletA, fee, 50.0)
        WalletDbCRUD.LinkOperations(db, main.toLong(), commission.toLong(), OperationItem.LinkType.COMMISSION)
        var result: OperationDeletion.Result? = null

        OperationDeletion.confirmAndDelete(androidx.appcompat.view.ContextThemeWrapper(context,
            androidx.appcompat.R.style.Theme_AppCompat), OperationDeletion.Parts(main, -1, commission)) { result = it }
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
        assertEquals("два варианта: комиссия и вся операция", 2, dialog.listView.count)

        dialog.listView.performItemClick(null, 0, 0)

        assertEquals(OperationDeletion.Result.COMMISSION_ONLY, result)
        assertFalse(isDeleted(main))
        assertTrue(isDeleted(commission))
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
