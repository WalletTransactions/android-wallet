package com.example.wallettransactions.Activities

/**
 * Сетка кошельков на широком экране (openspec tablet-layout, D4).
 *
 * Список «Кошельков» — обычный `ListView`: у `GridView` нет строки на весь ряд для заголовка
 * секции, а `RecyclerView` потребовал бы переписать прокрутку вместе с `AppBarLayout`.
 * Поэтому колонки получаются упаковкой: одна строка `ListView` несёт до `columns` кошельков,
 * заголовок секции — всегда отдельная строка на всю ширину. На телефоне `columns = 1`, и строки
 * списка те же, что и раньше.
 */
internal object WalletGrid {

    /**
     * Раскладывает [rows] по строкам списка. Порядок сохраняется: кошельки идут по строкам
     * слева направо, затем вниз; каждый заголовок секции обрывает неполную строку и занимает
     * свою целиком. Неполная последняя строка секции остаётся неполной (ячейки добавляет вид).
     */
    fun <T> pack(rows: List<T>, columns: Int, isHeader: (T) -> Boolean): List<List<T>> {
        val width = maxOf(1, columns)
        val lines = ArrayList<List<T>>()
        var current = ArrayList<T>()
        for (row in rows) {
            if (isHeader(row)) {
                if (current.isNotEmpty()) {
                    lines.add(current)
                    current = ArrayList()
                }
                lines.add(listOf(row))
            } else {
                current.add(row)
                if (current.size == width) {
                    lines.add(current)
                    current = ArrayList()
                }
            }
        }
        if (current.isNotEmpty()) lines.add(current)
        return lines
    }
}
