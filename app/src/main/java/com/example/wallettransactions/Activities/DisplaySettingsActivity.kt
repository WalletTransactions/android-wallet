package com.example.wallettransactions.Activities

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

import com.example.wallettransactions.AppSettings
import com.example.wallettransactions.PickerSort
import com.example.wallettransactions.R

/**
 * Экран «Отображение», открывается из «Настроек». Здесь то, что влияет на показ данных:
 * порядок в экране выбора счетов (AppSettings.getPickerSort), исходное состояние панели
 * «Фильтры» справочника (openspec catalog-filters-panel), «Все операции по счёту»
 * (openspec rates-clear-and-similar-filter) и переход к «Категориям по умолчанию».
 */
class DisplaySettingsActivity : AppCompatActivity() {

    private lateinit var switchCatalogPanelWallets: FrameLayout
    private lateinit var switchCatalogPanelCategories: FrameLayout
    private lateinit var switchAccountAllTime: FrameLayout
    private lateinit var walletSortValue: TextView
    private lateinit var categorySortValue: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings_display)

        switchCatalogPanelWallets = findViewById(R.id.switchCatalogPanelWallets)
        switchCatalogPanelCategories = findViewById(R.id.switchCatalogPanelCategories)
        switchAccountAllTime = findViewById(R.id.switchAccountAllTime)
        walletSortValue = findViewById(R.id.walletSortValue)
        categorySortValue = findViewById(R.id.categorySortValue)

        applySwitchState(switchCatalogPanelWallets, AppSettings.isCatalogPanelOpen(this, true))
        applySwitchState(switchCatalogPanelCategories, AppSettings.isCatalogPanelOpen(this, false))
        applySwitchState(switchAccountAllTime, AppSettings.isAccountFilterAllTime(this))
        paintSortValues()
    }

    fun btnUp(view: View) {
        finish()
    }

    fun onOpenDefaultCategories(view: View) {
        startActivity(Intent(this, DefaultCategoriesActivity::class.java))
    }

    /** Исходное состояние панели «Фильтры» справочника: читается при его открытии
     *  (openspec catalog-filters-panel); кнопка на самом экране сюда не пишет. */
    fun onToggleCatalogPanelWallets(view: View) {
        AppSettings.setCatalogPanelOpen(this, true, toggleSwitch(switchCatalogPanelWallets))
    }

    fun onToggleCatalogPanelCategories(view: View) {
        AppSettings.setCatalogPanelOpen(this, false, toggleSwitch(switchCatalogPanelCategories))
    }

    /** «Все операции по счёту» (openspec rates-clear-and-similar-filter): читается при нажатии
     *  кнопки фильтра на экране счёта, перезапуск экранов не нужен. */
    fun onToggleAccountAllTime(view: View) {
        AppSettings.setAccountFilterAllTime(this, toggleSwitch(switchAccountAllTime))
    }

    fun onPickWalletSort(view: View) {
        pickSort(true, getString(R.string.settings_sort_wallets))
    }

    fun onPickCategorySort(view: View) {
        pickSort(false, getString(R.string.settings_sort_categories))
    }

    private fun pickSort(wallets: Boolean, title: String) {
        val modes = if (wallets) PickerSort.WALLET_MODES else PickerSort.CATEGORY_MODES
        val checked = PickerSort.indexOf(modes, AppSettings.getPickerSort(this, wallets))

        AlertDialog.Builder(this)
                .setTitle(title)
                .setSingleChoiceItems(PickerSort.titles(this, modes), checked) { d, which ->
                    AppSettings.setPickerSort(this, wallets, modes[which])
                    paintSortValues()
                    d.dismiss()
                }
                .show()
    }

    private fun paintSortValues() {
        walletSortValue.text = AppSettings.getPickerSort(this, true).getTitle(this)
        categorySortValue.text = AppSettings.getPickerSort(this, false).getTitle(this)
    }

    /** Flips the pill on/off (bg_switch_on/off) and slides the thumb (start/end), returns the new state. */
    private fun toggleSwitch(switchView: FrameLayout): Boolean {
        val isOn = switchView.background != null
                && switchView.tag != null && switchView.tag as Boolean
        applySwitchState(switchView, !isOn)
        return !isOn
    }

    private fun applySwitchState(switchView: FrameLayout, on: Boolean) {
        switchView.tag = on
        switchView.setBackgroundResource(if (on) R.drawable.bg_switch_on else R.drawable.bg_switch_off)
        val thumb = switchView.getChildAt(0) ?: return
        val lp = thumb.layoutParams as FrameLayout.LayoutParams
        lp.gravity = if (on) Gravity.END else Gravity.START
        thumb.layoutParams = lp
    }
}
