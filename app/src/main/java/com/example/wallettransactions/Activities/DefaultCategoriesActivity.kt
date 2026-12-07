package com.example.wallettransactions.Activities

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

import com.example.wallettransactions.Data.DefaultCategories
import com.example.wallettransactions.DataItems.Accounts.AccountItem
import com.example.wallettransactions.DefaultCategoryRole
import com.example.wallettransactions.R
import com.example.wallettransactions.Singleton

/**
 * Экран «Категории по умолчанию» (openspec commission-default-category). Открывается из
 * «Настройки → Отображение»; раньше эти строки лежали на общем экране настроек.
 *
 * «Перевод» и «Переоценка» только показываются — приложение опознаёт их по системной
 * категории; «Комиссия» и обе «Корректировки» выбираются.
 */
class DefaultCategoriesActivity : AppCompatActivity() {

    companion object {
        /** Выбор категории по умолчанию: к коду добавляется порядковый номер [DefaultCategoryRole]. */
        private const val REQUEST_DEFAULT_CATEGORY = 100
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_default_categories)
        paintDefaultCategories()
    }

    fun btnUp(view: View) {
        finish()
    }

    /** Категорию могли заархивировать в справочнике, пока этот экран был в фоне. */
    override fun onResume() {
        super.onResume()
        paintDefaultCategories()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val role = DefaultCategoryRole.values().getOrNull(requestCode - REQUEST_DEFAULT_CATEGORY)
        if (role != null && data != null) {
            // «Не подставлять» сбрасывает выбор; иначе — выбранная категория.
            val picked = if (data.getBooleanExtra(AccountPickerActivity.cDefaultReset, false)) null
                else data.getIntExtra(AccountPickerActivity.cAccountId, 0).takeIf { it > 0 }
            DefaultCategories.select(this, role, picked)
            paintDefaultCategories()
        }
    }

    fun onPickDefaultCommission(view: View) = pickDefaultCategory(DefaultCategoryRole.COMMISSION, R.string.settings_default_cat_commission)

    fun onPickDefaultAdjustPlus(view: View) = pickDefaultCategory(DefaultCategoryRole.ADJUST_PLUS, R.string.settings_default_cat_adjust_plus)

    fun onPickDefaultAdjustMinus(view: View) = pickDefaultCategory(DefaultCategoryRole.ADJUST_MINUS, R.string.settings_default_cat_adjust_minus)

    private fun pickDefaultCategory(role: DefaultCategoryRole, title: Int) {
        val current = DefaultCategories.resolve(this, role)?.id ?: 0
        startActivityForResult(
            AccountPickerActivity.buildDefaultCategoryIntent(this, getString(title), role, current),
            REQUEST_DEFAULT_CATEGORY + role.ordinal)
    }

    /** «Перевод» и «Переоценка» только показываются: приложение опознаёт их по категории. */
    fun onLockedTransfer(view: View) = showLocked(R.string.default_category_transfer_locked)

    fun onLockedRevaluation(view: View) = showLocked(R.string.default_category_revaluation_locked)

    private fun showLocked(message: Int) {
        AlertDialog.Builder(this).setMessage(message).setPositiveButton(android.R.string.ok, null).show()
    }

    private fun paintDefaultCategories() {
        val accounts = Singleton.instance.getAccounts(this)
        paintSystemRow(R.id.rowDefaultTransfer, R.id.valueDefaultTransfer,
            accounts.getAccountBySystemKind(AccountItem.SystemKind.TRANSFER))
        paintSystemRow(R.id.rowDefaultRevaluation, R.id.valueDefaultRevaluation,
            accounts.getAccountBySystemKind(AccountItem.SystemKind.REVALUATION))
        findViewById<TextView>(R.id.valueDefaultCommission).text = defaultValue(DefaultCategoryRole.COMMISSION)
        findViewById<TextView>(R.id.valueDefaultAdjustPlus).text = defaultValue(DefaultCategoryRole.ADJUST_PLUS)
        findViewById<TextView>(R.id.valueDefaultAdjustMinus).text = defaultValue(DefaultCategoryRole.ADJUST_MINUS)
    }

    /** Системной категории на телефоне нет (её ещё не заводили) — строка скрыта, ничего не создаётся. */
    private fun paintSystemRow(rowId: Int, valueId: Int, item: AccountItem?) {
        findViewById<View>(rowId).visibility = if (item == null) View.GONE else View.VISIBLE
        if (item != null) findViewById<TextView>(valueId).text =
            getString(R.string.default_category_system_value, item.displayName)
    }

    private fun defaultValue(role: DefaultCategoryRole): String =
        DefaultCategories.resolve(this, role)?.displayName ?: getString(R.string.default_category_none)
}
