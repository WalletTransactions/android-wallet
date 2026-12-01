package com.example.wallettransactions.Adapters

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.util.Calendar
import java.util.Date

/**
 * Название дня в шапке группы ленты: «Today» и «Yesterday» считаются по календарным
 * дням, а не по суткам по 24 часа. Завтрашняя операция не должна называться «Today».
 */
class DayNameTest {

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Date {
        val cal = Calendar.getInstance()
        cal.clear()
        cal.set(year, month, day, hour, minute)
        return cal.time
    }

    private val now = at(2026, Calendar.DECEMBER, 1, 10)

    @Test
    fun sameDayIsToday() {
        assertEquals("Today", TransactionArrayAdapter.dayOrWeekName(at(2026, Calendar.DECEMBER, 1, 0, 5), now))
        assertEquals("Today", TransactionArrayAdapter.dayOrWeekName(at(2026, Calendar.DECEMBER, 1, 23, 59), now))
    }

    @Test
    fun tomorrowIsNotToday() {
        assertNotEquals("Today", TransactionArrayAdapter.dayOrWeekName(at(2026, Calendar.DECEMBER, 2, 9), now))
        assertNotEquals("Today", TransactionArrayAdapter.dayOrWeekName(at(2026, Calendar.DECEMBER, 2, 0, 1), now))
    }

    @Test
    fun yesterdayLateEveningIsYesterday() {
        // Прошло всего 11 часов, но день вчерашний.
        assertEquals("Yesterday", TransactionArrayAdapter.dayOrWeekName(at(2026, Calendar.NOVEMBER, 30, 23), now))
    }

    @Test
    fun earlierThisMorningStaysToday() {
        assertEquals("Today", TransactionArrayAdapter.dayOrWeekName(at(2026, Calendar.DECEMBER, 1, 9), now))
    }
}
