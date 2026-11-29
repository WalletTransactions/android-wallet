package com.example.wallettransactions

import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date

/** Период по умолчанию истории курса: год до последнего курса (openspec rates-year-default). */
class RatePeriodTest {

    private val fmt = SimpleDateFormat("yyyy-MM-dd")

    private fun d(s: String): Date = fmt.parse(s)!!

    private fun assertRange(from: String, to: String, r: RatePeriod.Range) {
        assertEquals(from, fmt.format(r.from))
        assertEquals(to, fmt.format(r.to))
    }

    @Test
    fun noRatesMeansYearBack() {
        assertRange("2025-11-28", "2026-11-28", RatePeriod.defaultFor(null, d("2026-11-28")))
    }

    @Test
    fun lastRateAWeekAgoKeepsYearBeforeIt() {
        assertRange("2025-11-04", "2026-11-04", RatePeriod.defaultFor(d("2026-11-04"), d("2026-11-11")))
    }

    @Test
    fun singleOldRateGoesUpToToday() {
        assertRange("2000-01-01", "2026-11-28", RatePeriod.defaultFor(d("2000-01-01"), d("2026-11-28")))
    }

    @Test
    fun exactlyOneYearAgoIsStillFresh() {
        assertRange("2024-11-28", "2025-11-28", RatePeriod.defaultFor(d("2025-11-28"), d("2026-11-28")))
    }

    @Test
    fun dayBeforeOneYearIsStale() {
        assertRange("2025-11-27", "2026-11-28", RatePeriod.defaultFor(d("2025-11-27"), d("2026-11-28")))
    }
}
