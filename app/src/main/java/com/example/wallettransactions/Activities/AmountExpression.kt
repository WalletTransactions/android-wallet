package com.example.wallettransactions.Activities

import android.text.Editable
import android.text.InputFilter
import android.text.Spanned
import android.widget.EditText
import java.util.Locale

/**
 * Выражения в полях суммы и клавиша калькулятора (`view_keypad.xml`) — общее для окна
 * операции ([TransactionForm]) и формы шаблона ([OperationTemplateActivity]), чтобы у
 * обоих экранов клавиатура вела себя одинаково.
 *
 * В поле суммы лежит не обязательно число: клавиатура умеет + − × ÷, и там может быть
 * выражение вида `1200+35*2`. Операторы лежат в поле ASCII: на клавишах подписи покрасивее
 * (× ÷ −), но шрифт суммы юникодных знаков может не знать.
 */
object AmountExpression {

    private const val OPERATORS = "+-*/"

    fun isOperator(key: String): Boolean = key.length == 1 && isOperator(key[0])

    fun isOperator(symbol: Char): Boolean = OPERATORS.indexOf(symbol) >= 0

    fun hasOperator(expression: String): Boolean = expression.any { isOperator(it) }

    /** Число, которое набирают прямо сейчас, — всё, что идёт после последнего оператора. */
    fun currentOperand(expression: String): String {
        for (i in expression.length - 1 downTo 0) {
            if (isOperator(expression[i])) return expression.substring(i + 1)
        }
        return expression
    }

    /**
     * Значение поля. Незаконченный хвост («1200+») отбрасываем — пользователь просто ещё
     * не дописал, а деление на ноль и мусор дают 0.
     */
    fun parse(raw: String?): Double {
        if (raw == null) return 0.0

        var expression = raw.replace(",", "").replace(" ", "")
        while (expression.isNotEmpty() && isOperator(expression[expression.length - 1])) {
            expression = expression.substring(0, expression.length - 1)
        }
        if (expression.isEmpty()) return 0.0

        val value = evaluate(expression)
        return if (value.isNaN() || value.isInfinite()) 0.0 else value
    }

    /**
     * Значение выражения из чисел и операторов [OPERATORS], приоритет обычный:
     * умножение и деление раньше сложения и вычитания. Разбор в один проход — цепочка
     * × ÷ копится в `term`, а в `total` слагаемое уходит только на + или −.
     *
     * @return NaN, если строка не выражение или делят на ноль
     */
    private fun evaluate(expression: String): Double {
        var total = 0.0
        var term = 0.0
        var addOp = '+'
        var mulOp = '\u0000'

        var i = 0
        while (i < expression.length) {
            val start = i
            while (i < expression.length && !isOperator(expression[i])) i++

            val value: Double
            try {
                value = java.lang.Double.parseDouble(expression.substring(start, i))
            } catch (e: NumberFormatException) {
                return Double.NaN
            }

            term = if (mulOp == '*') term * value
            else if (mulOp == '/') (if (value == 0.0) Double.NaN else term / value)
            else value

            if (i == expression.length) break

            val op = expression[i++]
            if (op == '*' || op == '/') {
                mulOp = op
            } else {
                total = if (addOp == '+') total + term else total - term
                addOp = op
                mulOp = '\u0000'
            }
        }

        return if (addOp == '+') total + term else total - term
    }

    fun format(value: Double, precision: Int): String =
        String.format(Locale.US, "%." + precision + "f", value)

    /** Заменяет выражение в поле его значением. Обычное число не трогает. */
    fun commit(field: EditText, precision: Int) {
        val text = field.text.toString()
        if (!hasOperator(text)) return
        field.setText(format(parse(text), precision))
    }

    /** Не больше [precision] знаков после точки — у каждого числа выражения отдельно. */
    fun applyDecimalFilter(target: EditText, precision: Int) {
        target.filters = arrayOf<InputFilter>(object : InputFilter {
            override fun filter(src: CharSequence, start: Int, end: Int,
                                dst: Spanned, dstart: Int, dend: Int): CharSequence? {
                val result = dst.subSequence(0, dstart).toString() +
                        src.subSequence(start, end) +
                        dst.subSequence(dend, dst.length)
                if (result.isEmpty() || result == ".") return null
                // «10.50+2.25» целиком под правило «не больше precision знаков» не подходит.
                for (operand in Regex("[+\\-*/]").split(result)) {
                    val dotIdx = operand.indexOf('.')
                    if (dotIdx >= 0) {
                        val decimals = operand.length - dotIdx - 1
                        if (decimals > precision) return ""
                    }
                }
                return null
            }
        })
    }

    /**
     * Нажатие клавиши калькулятора ([key] — tag из `view_keypad.xml`) в поле [text]
     * с точностью [precision] знаков после точки.
     */
    fun applyKey(text: Editable, key: String, precision: Int) {
        val len = text.length

        if ("del" == key) {
            if (len > 0) text.delete(len - 1, len)
            return
        }

        if ("clear" == key) {
            text.clear()
            return
        }

        if (isOperator(key)) {
            // Знак у суммы свой — тип операции, поэтому выражение начинается с числа.
            if (len == 0) return
            // Оператор за оператором не копится, а заменяет предыдущий: так исправляют
            // промах, не стирая набранное.
            if (isOperator(text[len - 1])) text.replace(len - 1, len, key)
            else text.append(key)
            return
        }

        // Точка и незначащий ноль относятся к числу, которое набирают прямо сейчас,
        // а не ко всей строке: в «120+3» дробная часть у каждого слагаемого своя.
        val operand = currentOperand(text.toString())

        if ("." == key) {
            // Дробная часть либо уже начата, либо не нужна вовсе.
            if (precision == 0 || operand.indexOf('.') >= 0) return
            if (operand.isEmpty()) text.append("0")
            text.append(".")
            return
        }

        if ("000" == key) {
            // Тысячи дописывают к уже набранному числу: «000» само по себе не сумма.
            // В дробную часть они не влезут — лишние знаки отсечёт фильтр точности.
            if (operand.isEmpty() || "0" == operand) return
            text.append(key)
            return
        }

        // Незначащий ноль в начале числа заменяем первой набранной цифрой.
        if ("0" == operand) {
            text.replace(len - 1, len, key)
            return
        }

        // Фильтр точности отсечёт лишние знаки после запятой сам.
        text.append(key)
    }
}
