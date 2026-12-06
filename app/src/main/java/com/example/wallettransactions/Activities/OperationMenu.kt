package com.example.wallettransactions.Activities

import android.content.Context
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import com.example.wallettransactions.DataItems.Accounts.AccountOperatingItem
import com.example.wallettransactions.DataItems.Operations.OperationItem
import com.example.wallettransactions.R

/**
 * Меню операции по долгому нажатию на строку ленты (openspec operation-long-press-menu,
 * спека operations-feed «Меню операции по долгому нажатию»).
 */
object OperationMenu {

    enum class Action(@StringRes val label: Int) {
        EDIT(R.string.operation_menu_edit),
        DUPLICATE(R.string.operation_menu_duplicate),
        ADD_TO_TEMPLATE(R.string.operation_menu_add_template),
        DELETE(R.string.action_delete)
    }

    /**
     * Операция с долговым кошельком: подпись займа (её вычисляет загрузка ленты, а точечное
     * обновление строки после правки не навешивает) или долговой кошелёк у любой стороны — у
     * разновалютного перевода и у кошелька второй ноги.
     */
    @JvmStatic
    fun isDebt(item: OperationItem): Boolean {
        if (item.DebtLabel != null) return true
        return listOf(item.AccFrom, item.AccTo, item.destinationAccount)
            .any { (it as? AccountOperatingItem)?.isDebt == true }
    }

    /** Пункты меню строки по порядку; у займа — только «Изменить» и «Удалить». */
    @JvmStatic
    fun actionsFor(item: OperationItem): List<Action> =
        if (isDebt(item)) listOf(Action.EDIT, Action.DELETE) else Action.values().toList()

    /**
     * Показывает меню; закрытие кнопкой «Назад» или тапом вне него ничего не меняет.
     * Читателю (reader-read-only-mode) все пункты — изменение, поэтому вместо меню — уведомление.
     */
    @JvmStatic
    fun show(context: Context, item: OperationItem, onPick: (Action) -> Unit) {
        if (ReadOnlyMode.blocked(context)) return
        val actions = actionsFor(item)
        AlertDialog.Builder(context)
            .setItems(actions.map { context.getString(it.label) }.toTypedArray()) { _, which ->
                onPick(actions[which])
            }
            .show()
    }
}
