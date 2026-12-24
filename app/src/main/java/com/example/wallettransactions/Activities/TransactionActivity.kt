package com.example.wallettransactions.Activities

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import com.example.wallettransactions.DataItems.Operations.OperationDraft
import com.example.wallettransactions.DateUtils
import com.example.wallettransactions.R

/**
 * Экран операции (activity_transaction.xml, прототип 2a — блок isAdd).
 *
 * В базе операция хранится двойной записью: списание `From` и зачисление
 * `To`. На экране вместо двух безымянных счетов — чип типа операции и две
 * строки, где верхняя (slotTop) — «другая сторона», нижняя (slotBottom) — кошелёк:
 *
 *  * Расход  — slotTop = To (статья расхода), slotBottom = From (кошелёк)
 *  * Доход   — slotTop = From (статья дохода), slotBottom = To (кошелёк)
 *  * Перевод — slotTop = From (откуда), slotBottom = To (куда)
 *
 * Всё сопоставление собрано в [topIsFrom], чтобы не размазывать его по коду.
 *
 * Сама форма живёт в [TransactionForm] — её же держит правая панель «Операций» на планшете в
 * альбоме. Этот экран — хозяин для всех остальных вызывающих (ИИ, долги, импорт выписки,
 * шаблоны, «+» с других вкладок) и для телефона: поднимает форму, отдаёт ей результаты
 * экранов и состояние при повороте, а её `finish`/`setResult` превращает в свои.
 */
class TransactionActivity : AppCompatActivity(), TransactionFormHost {

    companion object {
        const val cTranId = "TransactionActivity.TranId"
        const val cDate = "TransactionActivity.Date"
        const val cComment = "TransactionActivity.Comment"
        const val cAmount = "TransactionActivity.Amount"
        const val cFrom = "TransactionActivity.AccountFromId"
        const val cTo = "TransactionActivity.AccountToId"

        const val cIsEdit = "TransactionActivity.isEdit"

        /**
         * Тип новой операции: имя `DataFilter.OperationKind` (expense/income/transfer).
         * Нужен, когда по одним счетам тип не вывести — например, перевод, у которого
         * заполнено только «Откуда». При правке игнорируется: тип задают сами счета.
         */
        const val cKind = "TransactionActivity.Kind"
        /**
         * Результат «Сохранить»: `_id` главной проводки (расход, перевод, правка).
         * У удаления его нет — по нему экран «ИИ» отличает запись от удаления и
         * строит «Записано: …» по сохранённой операции, а не по черновику.
         */
        const val cSavedOperationId = "TransactionActivity.SavedOperationId"
        /** Текст строки «Подсказка ИИ: …» над полями; пусто — строки нет. */
        const val cHint = "TransactionActivity.Hint"
        /** int[] `_id` кошельков и категорий, которые пикер ставит первыми (кандидаты resolver). */
        const val cPriorityWalletIds = "TransactionActivity.PriorityWalletIds"
        const val cPriorityCategoryIds = "TransactionActivity.PriorityCategoryIds"
        /**
         * uuid, с которым сохранять новую операцию (строка импорта выписки — её `row_id`;
         * openspec add-ai-statement-import, operation-identity). Живая операция с ним уже
         * есть — окно открывается на её правку; удалённая — «Сохранить» восстанавливает ту
         * же строку. У перевода uuid получает главная проводка (списание с источника).
         */
        const val cOpUuid = "TransactionActivity.OpUuid"

        /**
         * Дубль операции из ленты (openspec operation-long-press-menu, спека operation-entry
         * «Дубль операции»): сумма получателя разновалютного перевода — как введённая вручную,
         * курс её не переписывает. Только для новой операции; без них окно ведёт себя как прежде.
         */
        const val cAmountTo = "TransactionActivity.AmountTo"
        /**
         * `_id` кошелька, в валюте которого дана [cAmount] (строка выписки — кошелёк выписки;
         * openspec statement-transfers). Перевод стал разновалютным, а этот кошелёк — получатель:
         * сумма переходит в поле получателя, списание вводит пользователь.
         */
        const val cAmountWallet = "TransactionActivity.AmountWalletId"
        /** Комиссия дубля: `_id` категории, сумма и сторона списания (true — с получателя). */
        const val cCommissionAccount = "TransactionActivity.CommissionAccountId"
        const val cCommissionAmount = "TransactionActivity.CommissionAmount"
        const val cCommissionFromDest = "TransactionActivity.CommissionFromDest"

        /**
         * Окно «Новая операция», заполненное целиком из [draft] — вид, счета, сумма, комментарий,
         * дата и время исходной операции, сумма получателя и комиссия. Идентификатор и uuid у
         * дубля новые: [cOpUuid] не передаётся, окно — не правка.
         */
        @JvmStatic
        fun buildDuplicateIntent(ctx: android.content.Context, draft: OperationDraft): Intent {
            val intent = Intent(ctx, TransactionActivity::class.java)
            intent.putExtra(cDate, DateUtils.DateToStr(draft.date))
            intent.putExtra(cComment, draft.comment)
            intent.putExtra(cAmount, draft.amount)
            intent.putExtra(cFrom, draft.from.id)
            intent.putExtra(cTo, draft.to.id)
            intent.putExtra(cIsEdit, false)
            intent.putExtra(cKind, draft.kind.extra)
            draft.amountTo?.let { intent.putExtra(cAmountTo, it) }
            draft.commission?.let {
                intent.putExtra(cCommissionAccount, it.account.id)
                intent.putExtra(cCommissionAmount, it.amount)
                intent.putExtra(cCommissionFromDest, it.fromDest)
            }
            return intent
        }

        /**
         * Снимок состояния формы ([TransactionForm.saveSnapshot]) — для переезда из правой панели
         * «Операций» на отдельный экран при повороте в портрет: введённое не теряется.
         */
        const val cRestoreState = "TransactionActivity.RestoreState"

        private const val STATE_FORM = "TransactionActivity.form"
    }

    private lateinit var form: TransactionForm

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Читателю форма не открывается, откуда бы до неё ни дошли (reader-read-only-mode).
        if (ReadOnlyMode.finishIfReader(this)) return

        form = TransactionForm(this, this)
        val root = TransactionForm.inflate(this, form)
        setContentView(root)

        // Планшет в альбоме: форма — окно фиксированной ширины поверх ленты (тема
        // AppTheme.TransactionForm делает окно floating; ширину floating-окно само не знает).
        // Звать только после setContentView: PhoneWindow при установке декора сбрасывает
        // floating-окно в WRAP_CONTENT. На телефоне и в портрете form_window_width = 0 —
        // окно на весь экран, как раньше.
        val windowWidth = resources.getDimensionPixelSize(R.dimen.form_window_width)
        if (windowWidth > 0) {
            window.setLayout(windowWidth, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        val snapshot = savedInstanceState?.getBundle(STATE_FORM) ?: intent.getBundleExtra(cRestoreState)
        form.init(root, intent.extras, snapshot)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::form.isInitialized) outState.putBundle(STATE_FORM, form.saveSnapshot())
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (::form.isInitialized) form.onActivityResult(requestCode, resultCode, data)
    }

    // ── TransactionFormHost ───────────────────────────────────────────────────

    @Suppress("DEPRECATION")
    override fun startForResult(intent: Intent, requestCode: Int) = startActivityForResult(intent, requestCode)

    override fun onFormFinished(resultCode: Int, data: Intent?) {
        setResult(resultCode, data)
        finish()
    }

    // ── Обработчики формы: сама раскладка находит их у [TransactionForm] (она раздута с ним
    // как с контекстом); здесь они — для тестов и прежних вызовов ──

    fun btnUp(view: View) = form.btnUp(view)

    fun btnSaveAsTemplateClick(view: View) = form.btnSaveAsTemplateClick(view)

    fun btnSimilarClick(view: View) = form.btnSimilarClick(view)

    fun btnDeleteClick(view: View) = form.btnDeleteClick(view)

    fun onKindClick(view: View) = form.onKindClick(view)

    fun onSwapSlots(view: View) = form.onSwapSlots(view)

    fun onKeypadKey(view: View) = form.onKeypadKey(view)

    fun btnDatePrevClick(view: View) = form.btnDatePrevClick(view)

    fun btnDateNextClick(view: View) = form.btnDateNextClick(view)

    fun btnDateClick(view: View) = form.btnDateClick(view)

    fun btnTimeClick(view: View) = form.btnTimeClick(view)

    fun onPickTop(view: View) = form.onPickTop(view)

    fun onPickBottom(view: View) = form.onPickBottom(view)

    fun onToggleCommission(view: View) = form.onToggleCommission(view)

    fun onPickCommissionAccount(view: View) = form.onPickCommissionAccount(view)

    fun onCommissionSideChanged(view: View) = form.onCommissionSideChanged(view)

    fun SaveClick(view: View?) = form.SaveClick(view)
}
