package com.example.wallettransactions

import com.example.wallettransactions.DataItems.Accounts.AccountItem

/**
 * Роль, для которой в «Настройках» можно выбрать категорию по умолчанию (openspec
 * commission-default-category). [prefKey] — ключ в SharedPreferences, [kind] — вид категорий,
 * подходящих роли ([AccountItem.CategoryKind.EXPENSE] — «Расход» и «Оба»,
 * [AccountItem.CategoryKind.INCOME] — «Доход» и «Оба»), [allowSystemCommission] — можно ли
 * выбрать системную «Комиссия за перевод» (только для комиссии; корректировка берёт обычные
 * категории).
 */
enum class DefaultCategoryRole(
    val prefKey: String,
    val kind: AccountItem.CategoryKind,
    val allowSystemCommission: Boolean
) {
    COMMISSION("defaultCategoryCommission", AccountItem.CategoryKind.EXPENSE, true),
    ADJUST_PLUS("defaultCategoryAdjustPlus", AccountItem.CategoryKind.INCOME, false),
    ADJUST_MINUS("defaultCategoryAdjustMinus", AccountItem.CategoryKind.EXPENSE, false);
}
