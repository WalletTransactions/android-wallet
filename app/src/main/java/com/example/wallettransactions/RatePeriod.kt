package com.example.wallettransactions

import java.util.Calendar
import java.util.Date

/**
 * Периоды по умолчанию на экране истории курса (openspec rates-clear-and-similar-filter).
 * Чистая логика без экрана и базы — экран только подставляет сюда дату последнего курса и «сегодня».
 */
object RatePeriod {

    /** Начало и конец периода (границы — полночь своих суток). */
    class Range(val from: Date, val to: Date)

    /**
     * Период при открытии истории курса.
     *
     * - курсов нет — «год назад — сегодня»;
     * - последний курс не старше года — «последний минус год — последний»;
     * - последний курс старше года — «последний — сегодня».
     *
     * Тот же период подставляется в диалог «Загрузка котировок»: по умолчанию грузится то, что
     * видно на экране.
     *
     * Ровно год назад ещё считается свежим: сравнение по календарным дням, без времени.
     *
     * @param lastRateDate дата последнего живого курса не позже сегодня; null — курсов нет
     */
    @JvmStatic
    fun defaultFor(lastRateDate: Date?, today: Date): Range {
        val todayDay = startOfDay(today)
        val yearAgo = shift(todayDay, Calendar.YEAR, -1)
        if (lastRateDate == null) return Range(yearAgo, todayDay)

        val last = startOfDay(lastRateDate)
        if (last.before(yearAgo)) return Range(last, todayDay)
        return Range(shift(last, Calendar.YEAR, -1), last)
    }

    private fun startOfDay(date: Date): Date {
        val cal = Calendar.getInstance()
        cal.time = date
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.time
    }

    private fun shift(date: Date, field: Int, amount: Int): Date {
        val cal = Calendar.getInstance()
        cal.time = date
        cal.add(field, amount)
        return cal.time
    }
}
