package com.example.wallettransactions.Data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.AppSettings
import com.example.wallettransactions.DataItems.Accounts.AccountItem
import com.example.wallettransactions.DataItems.Accounts.AccountList
import com.example.wallettransactions.DefaultCategoryRole
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** openspec commission-default-category: хранение выбора и разрешение «что подставлять». */
@RunWith(RobolectricTestRunner::class)
class DefaultCategoriesTest {

    private lateinit var context: Context
    private lateinit var helper: WalletDbHelper
    private lateinit var db: SQLiteDatabase
    private var iconId = 0L
    private val accounts = AccountList()

    private val uuidBank = "11111111-2222-3333-4444-555555555555"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("wallet.db")
        AppSettings.setLedgerRereadPending(context, false)
        helper = WalletDbHelper(context)
        db = helper.writableDatabase
        db.execSQL("DELETE FROM operation_link")
        db.execSQL("DELETE FROM operation")
        db.execSQL("DELETE FROM operation_template")
        db.execSQL("DELETE FROM account_asset")
        db.execSQL("DELETE FROM account_operating")
        db.execSQL("DELETE FROM account")
        db.execSQL("DELETE FROM currency_conversion")
        db.execSQL("DELETE FROM currency_pair_rate")
        db.execSQL("DELETE FROM currency_pair")
        db.execSQL("DELETE FROM currency")
        db.execSQL("DELETE FROM icon")
        iconId = insertIcon()
        for (role in DefaultCategoryRole.values()) AppSettings.setDefaultCategoryUuid(context, role, null)
    }

    @After
    fun tearDown() {
        helper.close()
    }

    @Test
    fun settings_storeReadAndReset() {
        assertNull(AppSettings.getDefaultCategoryUuid(context, DefaultCategoryRole.COMMISSION))
        AppSettings.setDefaultCategoryUuid(context, DefaultCategoryRole.COMMISSION, "abc")
        assertEquals("abc", AppSettings.getDefaultCategoryUuid(context, DefaultCategoryRole.COMMISSION))
        assertNull(AppSettings.getDefaultCategoryUuid(context, DefaultCategoryRole.ADJUST_PLUS))
        AppSettings.setDefaultCategoryUuid(context, DefaultCategoryRole.COMMISSION, null)
        assertNull(AppSettings.getDefaultCategoryUuid(context, DefaultCategoryRole.COMMISSION))
    }

    @Test
    fun resolve_noChoice_isNull() {
        category("Bank", uuid = uuidBank)
        assertNull(DefaultCategories.resolve(db, accounts, DefaultCategoryRole.COMMISSION, null))
        assertNull(DefaultCategories.resolve(db, accounts, DefaultCategoryRole.COMMISSION, ""))
    }

    @Test
    fun resolve_picksSelectedCategory_whateverTheUuidSpelling() {
        val id = category("Bank", uuid = uuidBank)
        val plain = DefaultCategories.uuidOf(db, id)!!
        assertEquals("11111111222233334444555555555555", plain)
        assertEquals(id, DefaultCategories.resolve(db, accounts, DefaultCategoryRole.COMMISSION, plain)?.id)
        assertEquals(id, DefaultCategories.resolve(db, accounts, DefaultCategoryRole.COMMISSION, uuidBank)?.id)
        assertEquals(id, DefaultCategories.idOf(db, plain))
    }

    @Test
    fun resolve_deleted_isNull() {
        val id = category("Bank", uuid = uuidBank)
        db.execSQL("UPDATE account SET deleted_at='2026-12-01 00:00:00' WHERE _id=$id")
        assertNull(DefaultCategories.resolve(db, accounts, DefaultCategoryRole.COMMISSION, uuidBank))
    }

    @Test
    fun resolve_archived_isNull_andComesBackFromArchive() {
        val id = category("Bank", uuid = uuidBank, archived = true)
        assertNull(DefaultCategories.resolve(db, accounts, DefaultCategoryRole.COMMISSION, uuidBank))
        accounts.remove(id)
        category("Bank", uuid = uuidBank, id = id, archived = false)
        assertEquals(id, DefaultCategories.resolve(db, accounts, DefaultCategoryRole.COMMISSION, uuidBank)?.id)
    }

    @Test
    fun resolve_kindMustFitTheRole() {
        category("Salary", uuid = uuidBank, kind = AccountItem.CategoryKind.INCOME)
        assertNull(DefaultCategories.resolve(db, accounts, DefaultCategoryRole.COMMISSION, uuidBank))
        assertNull(DefaultCategories.resolve(db, accounts, DefaultCategoryRole.ADJUST_MINUS, uuidBank))
        assertEquals("Salary", DefaultCategories.resolve(db, accounts, DefaultCategoryRole.ADJUST_PLUS, uuidBank)?.name)
    }

    @Test
    fun resolve_kindBothFitsEveryRole() {
        category("Other", uuid = uuidBank, kind = AccountItem.CategoryKind.BOTH)
        for (role in DefaultCategoryRole.values())
            assertEquals("Other", DefaultCategories.resolve(db, accounts, role, uuidBank)?.name)
    }

    @Test
    fun resolve_wallet_isNull() {
        val id = category("Cash", uuid = uuidBank, walletKind = true)
        assertNull(DefaultCategories.resolve(db, accounts, DefaultCategoryRole.COMMISSION, uuidBank))
        assertEquals(id, DefaultCategories.idOf(db, uuidBank))
    }

    @Test
    fun resolve_systemCategories() {
        val commission = category("Transfer commission", uuid = "c0000000-0000-0000-0000-000000000001",
            system = AccountItem.SystemKind.TRANSFER_COMMISSION)
        val transfer = category("Transfer", uuid = "c0000000-0000-0000-0000-000000000002",
            system = AccountItem.SystemKind.TRANSFER)
        val revaluation = category("Переоценка", uuid = "c0000000-0000-0000-0000-000000000003",
            system = AccountItem.SystemKind.REVALUATION)

        assertEquals(commission, DefaultCategories.resolve(db, accounts, DefaultCategoryRole.COMMISSION,
            "c0000000-0000-0000-0000-000000000001")?.id)
        assertNull(DefaultCategories.resolve(db, accounts, DefaultCategoryRole.ADJUST_MINUS,
            "c0000000-0000-0000-0000-000000000001"))
        assertNull(DefaultCategories.resolve(db, accounts, DefaultCategoryRole.COMMISSION,
            "c0000000-0000-0000-0000-000000000002"))
        assertNull(DefaultCategories.resolve(db, accounts, DefaultCategoryRole.COMMISSION,
            "c0000000-0000-0000-0000-000000000003"))
        assertTrue(transfer > 0 && revaluation > 0)
    }

    @Test
    fun commissionNeedsCategory_onlyWhenEnabledPositiveAndEmpty() {
        assertTrue(DefaultCategories.commissionNeedsCategory(true, true, 30.0, false))
        assertFalse(DefaultCategories.commissionNeedsCategory(true, true, 30.0, true))
        assertFalse(DefaultCategories.commissionNeedsCategory(true, true, 0.0, false))
        assertFalse(DefaultCategories.commissionNeedsCategory(true, false, 30.0, false))
        assertFalse(DefaultCategories.commissionNeedsCategory(false, true, 30.0, false))
    }

    @Test
    fun commissionDefault_withChoiceAndWithout() {
        val id = category("Bank", uuid = uuidBank)
        assertNull(DefaultCategories.resolve(db, accounts, DefaultCategoryRole.COMMISSION,
            AppSettings.getDefaultCategoryUuid(context, DefaultCategoryRole.COMMISSION)))
        AppSettings.setDefaultCategoryUuid(context, DefaultCategoryRole.COMMISSION, DefaultCategories.uuidOf(db, id))
        assertEquals(id, DefaultCategories.resolve(db, accounts, DefaultCategoryRole.COMMISSION,
            AppSettings.getDefaultCategoryUuid(context, DefaultCategoryRole.COMMISSION))?.id)
    }

    @Test
    fun isAcceptable_ordinaryCategory() {
        category("Bank", uuid = uuidBank)
        assertTrue(DefaultCategories.isAcceptable(accounts.values.first(), DefaultCategoryRole.COMMISSION))
        assertFalse(DefaultCategories.isAcceptable(
            AccountItem(99, "W", null, null, false, AccountItem.SystemKind.NONE, AccountItem.Kind.WALLET),
            DefaultCategoryRole.COMMISSION))
    }

    private fun insertIcon(): Long {
        val cv = ContentValues()
        cv.put("name", "test_icon")
        cv.put("image", byteArrayOf(0))
        cv.put("icon_type", 1)
        return db.insertOrThrow("icon", null, cv)
    }

    /** Строка в БД и в [accounts]; возвращает `_id`. */
    private fun category(
        name: String, uuid: String, archived: Boolean = false,
        kind: AccountItem.CategoryKind = AccountItem.CategoryKind.EXPENSE,
        system: AccountItem.SystemKind = AccountItem.SystemKind.NONE,
        walletKind: Boolean = false, id: Int? = null
    ): Int {
        val rowId: Int
        if (id != null) {
            rowId = id
            db.execSQL("UPDATE account SET is_archived=? WHERE _id=?", arrayOf(if (archived) 1 else 0, id))
        } else {
            val cv = ContentValues()
            cv.put("name", name)
            cv.put("comment", "")
            cv.put("icon_id", iconId)
            cv.put("system_kind", system.value)
            cv.put("kind", if (walletKind) 1 else 0)
            cv.put("uuid", uuid)
            cv.put("is_archived", if (archived) 1 else 0)
            rowId = db.insertOrThrow("account", null, cv).toInt()
        }
        val item = AccountItem(rowId, name, null, null, archived, system,
            if (walletKind) AccountItem.Kind.WALLET else AccountItem.Kind.CATEGORY)
        item.setCategoryKind(kind)
        accounts[rowId] = item
        return rowId
    }
}
