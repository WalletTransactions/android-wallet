package com.example.wallettransactions.Activities

import com.example.wallettransactions.DataItems.Accounts.AccountItem
import com.example.wallettransactions.DefaultCategoryRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** openspec commission-default-category, balance-adjustment: подстановка категории разницы по знаку Δ. */
class BalanceAdjustDefaultsTest {

    private val salary = category(1, "Salary", AccountItem.CategoryKind.INCOME)
    private val other = category(2, "Other", AccountItem.CategoryKind.EXPENSE)
    private val bonus = category(3, "Bonus", AccountItem.CategoryKind.INCOME)

    private val both = mapOf(
        DefaultCategoryRole.ADJUST_PLUS to salary,
        DefaultCategoryRole.ADJUST_MINUS to other)

    private fun next(current: AccountItem?, fromDefault: Boolean, delta: Double?,
                     defaults: Map<DefaultCategoryRole, AccountItem> = both) =
        BalanceAdjustDialog.nextCategory(current, fromDefault, delta) { defaults[it] }

    @Test
    fun roleForDelta_bySign() {
        assertEquals(DefaultCategoryRole.ADJUST_PLUS, BalanceAdjustDialog.roleForDelta(5.0))
        assertEquals(DefaultCategoryRole.ADJUST_MINUS, BalanceAdjustDialog.roleForDelta(-5.0))
        assertNull(BalanceAdjustDialog.roleForDelta(0.0))
        assertNull(BalanceAdjustDialog.roleForDelta(null))
    }

    @Test
    fun emptyField_plusFillsFromSetting() {
        val (cat, fromDefault) = next(null, false, 30.0)
        assertSame(salary, cat)
        assertTrue(fromDefault)
    }

    @Test
    fun emptyField_minusFillsFromSetting() {
        assertSame(other, next(null, false, -20.0).first)
    }

    @Test
    fun noSetting_staysEmpty() {
        val (cat, fromDefault) = next(null, false, 30.0, emptyMap())
        assertNull(cat)
        assertFalse(fromDefault)
    }

    @Test
    fun zeroDeltaOrEmptyValue_fillsNothing() {
        assertNull(next(null, false, 0.0).first)
        assertNull(next(null, false, null).first)
    }

    @Test
    fun signFlip_defaultSwitchesToTheNewSign() {
        val (cat, fromDefault) = next(salary, true, -10.0)
        assertSame(other, cat)
        assertTrue(fromDefault)
    }

    @Test
    fun signFlip_noSettingForNewSign_clears() {
        val (cat, fromDefault) = next(salary, true, -10.0, mapOf(DefaultCategoryRole.ADJUST_PLUS to salary))
        assertNull(cat)
        assertFalse(fromDefault)
    }

    @Test
    fun defaultCleared_whenDeltaBecomesZero() {
        assertNull(next(salary, true, 0.0).first)
    }

    @Test
    fun manualChoice_staysWhileItFitsTheSign() {
        val (cat, fromDefault) = next(bonus, false, 40.0)
        assertSame(bonus, cat)
        assertFalse(fromDefault)
    }

    @Test
    fun manualChoice_clearedOnSignFlip_andNotReplacedBySetting() {
        val (cat, fromDefault) = next(bonus, false, -40.0)
        assertNull(cat)
        assertFalse(fromDefault)
    }

    @Test
    fun manualChoice_afterClear_nextRecalcFillsFromSetting() {
        // Шаг 1: знак сменился, ручной выбор очищен. Шаг 2: поле пусто — подставляется настройка.
        val cleared = next(bonus, false, -40.0)
        assertNull(cleared.first)
        assertSame(other, next(cleared.first, cleared.second, -41.0).first)
    }

    private fun category(id: Int, name: String, kind: AccountItem.CategoryKind): AccountItem {
        val item = AccountItem(id, name, null, null, false, AccountItem.SystemKind.NONE, AccountItem.Kind.CATEGORY)
        item.setCategoryKind(kind)
        return item
    }
}
