package com.example.wallettransactions.Activities

import android.app.AlertDialog
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes

import com.example.wallettransactions.AdapterUtils
import com.example.wallettransactions.CalendarPicker
import com.example.wallettransactions.Data.DefaultCategories
import com.example.wallettransactions.Data.WalletDbCRUD
import com.example.wallettransactions.Data.WalletDbLoader
import com.example.wallettransactions.DataItems.Accounts.AccountItem
import com.example.wallettransactions.DataItems.Accounts.AccountOperatingItem
import com.example.wallettransactions.DataItems.Accounts.CategoryKindFilter
import com.example.wallettransactions.DateUtils
import com.example.wallettransactions.DefaultCategoryRole
import com.example.wallettransactions.PeriodFilterState
import com.example.wallettransactions.R
import com.example.wallettransactions.Singleton
import com.example.wallettransactions.sync.SyncRunner

import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Лист «Корректировка остатка» кошелька (openspec balance-adjustment; по образцу
 * [RevaluationDialog]). Пользователь вводит фактический остаток, приложение пишет разницу
 * обычной операцией через выбранную категорию: плюс — доход, минус — расход
 * ([WalletDbCRUD.WriteBalanceAdjustment]). Категорию выбирает [AccountPickerActivity]; его
 * результат хозяин листа передаёт в [setCategory] из своего `onActivityResult`.
 */
class BalanceAdjustDialog(private val context: Context,
                          private val wallet: AccountOperatingItem,
                          private val listener: Listener) {

    interface Listener {
        /** Тап по полю категории: открыть выбор; `kind` — 1 доход, 0 расход, -1 без фильтра. */
        fun onPickCategory(currentId: Int, kind: Int)

        /** Корректировка записана (или нет нужды — диалог закрыт). */
        fun onSaved()
    }

    /** Пункты меню кошелька по долгому нажатию. */
    object Menu {
        /**
         * Пункт предлагается обычному живому кошельку: не актив (у него «Переоценить»), не
         * заём (остаток из параметров займа), не архивный.
         */
        @JvmStatic
        fun isOffered(isWallet: Boolean, isAsset: Boolean, isDebt: Boolean, isArchived: Boolean): Boolean =
            isWallet && !isAsset && !isDebt && !isArchived

        @JvmStatic
        fun isOffered(account: AccountItem): Boolean {
            val w = account as? AccountOperatingItem
            return isOffered(w != null && account.isOperatingAccount, w?.isAsset == true,
                w?.isDebt == true, account.isArchived == true)
        }

        /** Меню из одного пункта; закрытие «Назад» или тапом вне него ничего не меняет. */
        @JvmStatic
        fun show(context: Context, onAdjust: () -> Unit) {
            androidx.appcompat.app.AlertDialog.Builder(context)
                .setItems(arrayOf(context.getString(R.string.wallet_menu_adjust_balance))) { _, _ -> onAdjust() }
                .show()
        }
    }

    companion object {
        private val DISPLAY_FORMAT = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())

        private fun parse(text: String): Double? =
                if (text.isBlank()) null else AmountExpression.parse(text)

        /** Выбор категории разницы: статьи расхода/дохода по знаку Δ, без системных. */
        @JvmStatic
        fun pickCategoryIntent(ctx: Context, currentId: Int, kind: Int): android.content.Intent {
            val pick = AccountPickerActivity.buildIntent(ctx,
                ctx.getString(R.string.balance_adjust_picker_title),
                AccountPickerActivity.cSelectedTypeChargeAccounts, currentId)
            pick.putExtra(AccountPickerActivity.cHideSystem, true)
            pick.putExtra(AccountPickerActivity.cCategoryKind, kind)
            return pick
        }

        /** Роль настройки по знаку Δ: плюс, минус или `null` (Δ = 0 или остаток не введён). */
        @JvmStatic
        fun roleForDelta(delta: Double?): DefaultCategoryRole? =
            if (delta == null || delta == 0.0) null
            else if (delta > 0) DefaultCategoryRole.ADJUST_PLUS
            else DefaultCategoryRole.ADJUST_MINUS

        /**
         * Категория разницы после очередного пересчёта Δ (openspec commission-default-category).
         * Выбранная вручную остаётся, пока подходит новому виду, иначе очищается и настройкой
         * не заменяется. Пустая или подставленная настройкой — берёт категорию по умолчанию для
         * знака Δ ([defaultFor]) или очищается, если её нет, Δ = 0 или остаток не введён.
         *
         * @return пара «категория, подставлена ли настройкой»
         */
        @JvmStatic
        fun nextCategory(current: AccountItem?, fromDefault: Boolean, delta: Double?,
                         defaultFor: (DefaultCategoryRole) -> AccountItem?): Pair<AccountItem?, Boolean> {
            if (current != null && !fromDefault) {
                val kind = CategoryKindFilter.operationKindFromExtra(kindForDelta(delta ?: 0.0))
                return if (CategoryKindFilter.isVisible(current.categoryKind, kind, false)) Pair(current, false)
                else Pair(null, false)
            }
            val wanted = roleForDelta(delta)?.let(defaultFor)
            return Pair(wanted, wanted != null)
        }

        /** Вид категории по знаку Δ: >0 доход (1), <0 расход (0), 0 — без фильтра (-1). */
        @JvmStatic
        fun kindForDelta(delta: Double): Int =
            if (delta > 0) AccountItem.CategoryKind.INCOME.value
            else if (delta < 0) AccountItem.CategoryKind.EXPENSE.value
            else CategoryKindFilter.NO_FILTER
    }

    private val pickedDate: Calendar = Calendar.getInstance()
    private var dialog: AlertDialog? = null
    private lateinit var edtValue: EditText
    private lateinit var edtCategory: EditText
    private lateinit var targets: KeypadTargets
    private var category: AccountItem? = null

    /** Категория подставлена настройкой, а не выбрана пользователем. */
    private var categoryFromDefault = false

    fun show() {
        val host = KeypadHostContext(context, { targets.onKey(it) }, { save() })
        val view = LayoutInflater.from(context).cloneInContext(host).inflate(R.layout.dialog_balance_adjust, null)
        val edtDate = view.findViewById<EditText>(R.id.inputDate)
        edtValue = view.findViewById(R.id.inputValue)
        edtCategory = view.findViewById(R.id.inputCategory)
        val tvDelta = view.findViewById<TextView>(R.id.textCurrentDelta)

        targets = KeypadTargets({ precision() })
        targets.bind(edtValue)
        AmountExpression.applyDecimalFilter(edtValue, precision())
        targets.select(edtValue)
        view.findViewById<android.view.View>(R.id.keypadDel).setOnLongClickListener {
            targets.clearTarget()
            true
        }

        drawDate(edtDate)
        val refresh = Runnable {
            tvDelta.text = deltaLine(edtValue.text.toString())
            syncCategory()
        }
        edtDate.setOnClickListener {
            CalendarPicker.show(context, pickedDate) { year, month, day ->
                pickedDate.set(year, month, day)
                drawDate(edtDate)
                refresh.run()
            }
        }
        edtValue.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                edtValue.error = null
                refresh.run()
            }
        })
        edtCategory.setOnClickListener {
            listener.onPickCategory(category?.id ?: 0, kindForDelta(currentDelta() ?: 0.0))
        }
        refresh.run()

        val dlg = AlertDialog.Builder(context).setView(view).create()
        dialog = dlg
        dlg.show()
        dlg.window?.apply {
            setGravity(android.view.Gravity.BOTTOM)
            setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        }
    }

    /** Выбор из [AccountPickerActivity]. */
    fun setCategory(picked: AccountItem?) {
        if (picked == null || !::edtCategory.isInitialized) return
        category = picked
        categoryFromDefault = false
        edtCategory.setText(picked.displayName)
        edtCategory.error = null
    }

    val isShowing: Boolean
        get() = dialog?.isShowing == true

    private fun drawDate(field: EditText) {
        field.setText(DISPLAY_FORMAT.format(pickedDate.time))
    }

    private fun dayStr(): String = DateUtils.DateToDateStr(pickedDate.time)

    private fun db(): SQLiteDatabase = Singleton.instance.getWritableDatabase(context)

    private fun currentBalance(): Double =
            WalletDbLoader.LoadAccountBalanceAt(db(), wallet.id, dayStr() + " 23:59")

    private fun precision(): Int = wallet.currency?.precision ?: 2

    private fun money(value: Double): String =
            AdapterUtils.getFormat(precision()).format(value) + " " + (wallet.currency?.symbol ?: "")

    /** Δ для введённого остатка; `null` — поле пустое. */
    private fun currentDelta(): Double? {
        val value = parse(edtValue.text.toString()) ?: return null
        return WalletDbCRUD.BalanceDelta(currentBalance(), value, precision())
    }

    /**
     * Знак Δ мог смениться: ручной выбор остаётся, пока подходит новому виду, иначе поле
     * очищается; пустое поле или подставленное настройкой берёт категорию по умолчанию для
     * нового знака ([nextCategory]).
     */
    private fun syncCategory() {
        val (next, fromDefault) = nextCategory(category, categoryFromDefault, currentDelta()) {
            DefaultCategories.resolve(context, it)
        }
        categoryFromDefault = fromDefault
        if (next === category) return
        category = next
        if (next == null) edtCategory.setText("") else {
            edtCategory.setText(next.displayName)
            edtCategory.error = null
        }
    }

    /** «Сейчас: 1 000 ₽ · Разница: −50 ₽». */
    fun deltaLine(input: String): String {
        val current = currentBalance()
        val value = parse(input)
        if (value == null) return context.getString(R.string.revaluation_current, money(current))
        val delta = WalletDbCRUD.BalanceDelta(current, value, precision())
        val sign = if (delta > 0) "+" else if (delta < 0) "−" else ""
        return context.getString(R.string.revaluation_current_delta, money(current), sign + money(Math.abs(delta)))
    }

    private fun fieldError(field: EditText, @StringRes message: Int, vararg args: Any) {
        val text = context.getString(message, *args)
        field.error = text
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }

    private fun save() {
        val value = parse(edtValue.text.toString())
        if (value == null) {
            fieldError(edtValue, R.string.balance_adjust_enter_value)
            return
        }
        if (BigDecimal.valueOf(value).stripTrailingZeros().scale() > precision()) {
            fieldError(edtValue, R.string.balance_adjust_too_precise, precision())
            return
        }
        val picked = category
        if (picked == null) {
            fieldError(edtCategory, R.string.balance_adjust_category_hint)
            return
        }
        val result = WalletDbCRUD.WriteBalanceAdjustment(db(), wallet.id, picked.id, dayStr(),
                value, precision(), context.getString(R.string.balance_adjust_comment, money(value)))
        when (result) {
            WalletDbCRUD.AdjustmentResult.unchanged -> {
                Toast.makeText(context, R.string.balance_adjust_unchanged, Toast.LENGTH_SHORT).show()
                return
            }
            WalletDbCRUD.AdjustmentResult.failed -> {
                Toast.makeText(context, R.string.balance_adjust_failed, Toast.LENGTH_LONG).show()
                return
            }
            else -> {}
        }
        Singleton.instance.reloadAccounts(context)
        PeriodFilterState.get(context).markDataChanged()
        val app = context.applicationContext
        Thread { SyncRunner.runOnce(app) }.start()
        dialog?.dismiss()
        listener.onSaved()
    }
}
