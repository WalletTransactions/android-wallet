package com.example.wallettransactions.Activities

import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.widget.EditText

/**
 * Поля сумм, которые набирает клавиатура-калькулятор (`view_keypad.xml`): форма шаблона
 * ([OperationTemplateActivity]) и запуск шаблона ([OperationTemplateRunActivity]).
 * Системная клавиатура для них не поднимается, тап по полю переключает на него ввод.
 *
 * @param precisionOf знаков после точки у поля — по валюте его счёта (или «%»)
 * @param beforeSelect вызывается перед переключением — хозяин убирает системную клавиатуру
 *        у текстовых полей, если они есть
 */
class KeypadTargets(
    private val precisionOf: (EditText) -> Int,
    private val beforeSelect: () -> Unit = {}
) {
    private val fields = ArrayList<EditText>()

    var target: EditText? = null
        private set

    /** Отдаёт [field] калькулятору; [clickArea] — что считать тапом по полю (по умолчанию само поле). */
    fun bind(field: EditText, clickArea: View = field) {
        fields.add(field)
        field.showSoftInputOnFocus = false
        field.isFocusable = false
        field.isClickable = true
        field.isCursorVisible = false
        field.setOnClickListener { select(field) }
        if (clickArea !== field) clickArea.setOnClickListener { select(field) }
    }

    /**
     * Тап по полю играет роль «=»: в прежнем поле остаётся результат, а не выражение.
     * Активное поле в полную силу, остальные приглушены — видно, куда уйдёт цифра.
     */
    fun select(field: EditText) {
        target?.let { AmountExpression.commit(it, precisionOf(it)) }
        beforeSelect()
        target = field
        for (f in fields) f.alpha = if (f === field) 1f else 0.4f
    }

    /** Нажатие клавиши `view_keypad.xml` (tag — клавиша). */
    fun onKey(view: View) {
        val tag = view.tag ?: return
        val field = target ?: return
        AmountExpression.applyKey(field.text, tag.toString(), precisionOf(field))
    }

    /** Долгое нажатие «⌫»: очистить активное поле целиком. */
    fun clearTarget() {
        target?.text?.clear()
    }

    /** Заменить выражения во всех полях их значениями — перед чтением сумм. */
    fun commitAll() {
        for (f in fields) AmountExpression.commit(f, precisionOf(f))
    }
}

/**
 * Контекст, с которым раздувают раскладку с калькулятором вне окна-хозяина (диалог «Переоценка»,
 * openspec keypad-input-revaluation): клавиши `view_keypad.xml` заданы как
 * `android:onClick="onKeypadKey"` и `"SaveClick"`, а View ищет эти методы у контекста раскладки.
 * Класс публичный — View вызывает метод рефлексией, и для закрытого класса вызов не пройдёт.
 * Использование: `LayoutInflater.from(ctx).cloneInContext(KeypadHostContext(ctx, …))`.
 */
class KeypadHostContext(
    base: Context,
    private val onKey: (View) -> Unit,
    private val onSave: (View) -> Unit
) : ContextWrapper(base) {

    fun onKeypadKey(view: View) = onKey(view)

    fun SaveClick(view: View) = onSave(view)
}
