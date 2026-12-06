package com.example.wallettransactions.Activities

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import android.view.Menu
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast

import com.example.wallettransactions.Data.WalletContract
import com.example.wallettransactions.Data.WalletFillData
import com.example.wallettransactions.R
import com.example.wallettransactions.Singleton

/**
 * «Удалить данные» — скрытый экран, открывается пятью тапами по строке «Версия» в
 * «Настройках» ([SettingsActivity.onVersionTap]). Раньше кнопка была видна прямо в
 * «Ещё» и сразу чистила операции/счета за диалогом-подтверждением; теперь — отдельный
 * экран с чекбоксами, что удалить (операции и счета / иконки / валютные пары и курсы —
 * независимо друг от друга), и опцией пересеять дефолтный набор для отмеченного после
 * удаления. Сама логика — в `WalletFillData.Reset*`/`Seed*`, здесь только сбор
 * флажков и поток.
 *
 * Ниже — второй, отдельный блок «Полная очистка базы» ([onHardWipe]): в отличие от
 * чекбоксов выше (мягкое удаление — `UPDATE ... deleted_at`, см. их javadoc в
 * `WalletFillData`), это настоящий `DELETE` по всем таблицам без разбора —
 * необходим именно ради этого различия (напр. для сброса устройства перед повторным тестом
 * первой синхронизации), но, в отличие от мягкого удаления, никогда не долетит до сервера
 * как удаление: следующий pull может притащить те же данные обратно.
 */
class ResetDataActivity : AppCompatActivity() {

    companion object {
        /** Все таблицы БД — порядок неважен: [onHardWipe] откладывает проверку внешних
         *  ключей на конец транзакции (`PRAGMA defer_foreign_keys`), как и `SyncEngine`
         *  при applyRow. Публичен ради тестов (раньше был package-private). */
        @JvmField
        val ALL_TABLES: Array<String> = arrayOf(
                WalletContract.OperationEntry.TABLE_NAME,
                WalletContract.OperationLinkEntry.TABLE_NAME,
                // Шаги ссылаются на шаблон и на счета (v94, operation-templates) — до account.
                WalletContract.OperationTemplateStepEntry.TABLE_NAME,
                WalletContract.OperationTemplateEntry.TABLE_NAME,
                WalletContract.AccountOperatingEntry.TABLE_NAME,
                // account_asset ссылается на account по FK: без неё физическое удаление счетов
                // падает на COMMIT и вся очистка откатывается (баг на P20, 2026-11-10).
                WalletContract.AccountAssetEntry.TABLE_NAME,
                // account_debt — тот же FK на account (debts, v91).
                WalletContract.AccountDebtEntry.TABLE_NAME,
                WalletContract.CounterpartyEntry.TABLE_NAME,
                WalletContract.CounterpartyContactEntry.TABLE_NAME,
                WalletContract.AccountEntry.TABLE_NAME,
                WalletContract.CurrencyConversionEntry.TABLE_NAME,
                WalletContract.CurrencyPairRateEntry.TABLE_NAME,
                WalletContract.CurrencyPairEntry.TABLE_NAME,
                WalletContract.CurrencyEntry.TABLE_NAME,
                WalletContract.IconEntry.TABLE_NAME,
                // v93 (currency-conversion-routes): кэш составных курсов и его флаг. Без строки флага
                // DerivedRates.ensureFresh считает кэш устаревшим и перестроит его после пересева.
                "currency_rate_derived",
                "derived_rates_state"
        )

        /**
         * Кэши переживают удаление в БД и держат призраков — перечитываем то, что реально могло
         * измениться (см. javadoc каждого reload* в Singleton). Иконки — первыми: счета и валюты
         * при перечитывании берут картинку из списка иконок по `icon_id`, а пересев иконок
         * выдаёт им новые `_id`. Со старым списком категории набора остаются без иконок до
         * перезапуска приложения.
         */
        @JvmStatic
        fun reloadCachesAfterReset(context: Context, ops: Boolean, icons: Boolean, pairs: Boolean) {
            if (icons) Singleton.instance.reloadIconList(context)
            if (ops || icons) Singleton.instance.reloadAccounts(context)
            if (icons) Singleton.instance.reloadCurrencyList(context)
            if (pairs) Singleton.instance.reloadCurrencyPairList(context)
        }

        /**
         * Физически удаляет строки всех таблиц из [ALL_TABLES] и сбрасывает счётчики
         * `_id`. Как SyncEngine.applyRow, откладывает проверку FK на COMMIT, поэтому порядок
         * DELETE не важен — но таблица с FK, которой нет в списке, валит COMMIT. Вызывать внутри
         * транзакции.
         */
        @JvmStatic
        fun deleteAllRows(db: SQLiteDatabase) {
            db.execSQL("PRAGMA defer_foreign_keys = ON")
            for (table in ALL_TABLES) {
                db.execSQL("DELETE FROM $table")
            }
            db.execSQL("DELETE FROM sqlite_sequence")
        }
    }

    private lateinit var chkOperations: CheckBox
    private lateinit var chkIcons: CheckBox
    private lateinit var chkCurrencyPairs: CheckBox
    private lateinit var chkReseed: CheckBox
    private lateinit var btnConfirmReset: Button
    private lateinit var progressReset: ProgressBar
    private lateinit var tvResetStatus: TextView

    private lateinit var chkHardReseed: CheckBox
    private lateinit var btnHardWipe: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Читателю экран записи не открывается (reader-read-only-mode).
        if (ReadOnlyMode.finishIfReader(this)) return
        setContentView(R.layout.activity_reset_data)

        findViewById<TextView>(R.id.screenTitle).setText(R.string.reset_title)

        chkOperations    = findViewById(R.id.chkOperations)
        chkIcons         = findViewById(R.id.chkIcons)
        chkCurrencyPairs = findViewById(R.id.chkCurrencyPairs)
        chkReseed        = findViewById(R.id.chkReseed)
        btnConfirmReset  = findViewById(R.id.btnConfirmReset)
        progressReset    = findViewById(R.id.progressReset)
        tvResetStatus    = findViewById(R.id.tvResetStatus)

        chkHardReseed = findViewById(R.id.chkHardReseed)
        btnHardWipe   = findViewById(R.id.btnHardWipe)
    }

    fun btnUp(view: View) {
        finish()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        return true
    }

    fun onConfirmReset(view: View) {
        val opsChecked = chkOperations.isChecked
        val iconsChecked = chkIcons.isChecked
        val pairsChecked = chkCurrencyPairs.isChecked
        if (!opsChecked && !iconsChecked && !pairsChecked) {
            Toast.makeText(this, R.string.reset_nothing_checked, Toast.LENGTH_SHORT).show()
            return
        }

        val reseed = chkReseed.isChecked
        AlertDialog.Builder(this)
                .setTitle(R.string.reset_question)
                .setMessage(if (reseed) R.string.reset_irreversible_reseed else R.string.reset_irreversible)
                .setPositiveButton(R.string.action_delete) { _, _ -> runReset(opsChecked, iconsChecked, pairsChecked, reseed) }
                .setNegativeButton(R.string.action_cancel, null)
                .show()
    }

    private fun runReset(ops: Boolean, icons: Boolean, pairs: Boolean, reseed: Boolean) {
        setBusy(true, getString(R.string.reset_busy))

        Thread {
            try {
                val db = Singleton.instance.getWritableDatabase(this)
                db.beginTransaction()
                try {
                    if (ops) WalletFillData.ResetOperationsAndAccounts(db, this, reseed)
                    if (icons) WalletFillData.ResetIcons(db, this, reseed)
                    if (pairs) WalletFillData.ResetCurrencyPairsAndRates(db, this, reseed)
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }

                reloadCachesAfterReset(this, ops, icons, pairs)

                runOnUiThread {
                    setBusy(false, getString(R.string.reset_done))
                    Toast.makeText(this, R.string.reset_finished, Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                val error = getString(R.string.error_with_reason, e.message)
                runOnUiThread {
                    setBusy(false, error)
                    Toast.makeText(this, error, Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun setBusy(busy: Boolean, statusText: String) {
        progressReset.visibility = if (busy) View.VISIBLE else View.GONE
        btnConfirmReset.isEnabled = !busy
        btnHardWipe.isEnabled = !busy
        tvResetStatus.text = statusText
    }

    /** Второе, более резкое подтверждение — это необратимо и не проходит через
     *  `deleted_at`, см. класс-javadoc. */
    fun onHardWipe(view: View) {
        val reseed = chkHardReseed.isChecked
        AlertDialog.Builder(this)
                .setTitle(R.string.reset_hard_question)
                .setMessage(R.string.reset_hard_message)
                .setPositiveButton(R.string.reset_hard_confirm) { _, _ -> runHardWipe(reseed) }
                .setNegativeButton(R.string.action_cancel, null)
                .show()
    }

    private fun runHardWipe(reseed: Boolean) {
        setBusy(true, getString(R.string.reset_hard_busy))

        Thread {
            try {
                val db = Singleton.instance.getWritableDatabase(this)
                db.beginTransaction()
                try {
                    deleteAllRows(db)
                    if (reseed) WalletFillData.InsertFirstDictionary(db, this)
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }

                // Singleton — процесс-wide кэш (icon/account/currency/currency_pair
                // списки), FLAG_ACTIVITY_CLEAR_TASK ниже чистит только стек активностей,
                // не сам процесс. Без явного reload* кэш держит старые _id (сид выше
                // сбросил sqlite_sequence и завёл все строки заново с _id=1) — тот же
                // баг, что уже описан в WalletFillData.ResetIcons/RepairOrphanedIconLinks,
                // только на всю базу разом: следующий INSERT со ссылкой на кэшированный
                // icon_id/currency_id бьётся об FK на несуществующую строку.
                Singleton.instance.reloadIconList(this)
                Singleton.instance.reloadAccounts(this)
                Singleton.instance.reloadCurrencyList(this)
                Singleton.instance.reloadCurrencyPairList(this)

                runOnUiThread {
                    Toast.makeText(this, R.string.reset_hard_done, Toast.LENGTH_SHORT).show()
                    // Дальше по стеку (счета, операции, кэши Singleton) могло остаться что
                    // угодно, ссылающееся на теперь несуществующие строки — не перечитываем
                    // кэши на месте, а перезапускаем на чистый MainActivity, как при первом
                    // запуске.
                    val intent = Intent(this, MainActivity::class.java)
                    intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                    startActivity(intent)
                }
            } catch (e: Exception) {
                val error = getString(R.string.error_with_reason, e.message)
                runOnUiThread {
                    setBusy(false, error)
                    Toast.makeText(this, error, Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }
}
