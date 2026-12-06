package com.example.wallettransactions

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** openspec hide-summary-amounts, задачи 1.1 и 1.2: настройка и условие свёрнутой карточки. */
@RunWith(RobolectricTestRunner::class)
class SummaryMaskTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun settingDefaultsToOff() {
        assertFalse(AppSettings.isHideSummaryAmounts(context))
    }

    @Test
    fun settingIsStoredAndCanBeTurnedOff() {
        AppSettings.setHideSummaryAmounts(context, true)
        assertTrue(AppSettings.isHideSummaryAmounts(context))
        val raw = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        assertTrue(raw.getBoolean("hideSummaryAmounts", false))

        AppSettings.setHideSummaryAmounts(context, false)
        assertFalse(AppSettings.isHideSummaryAmounts(context))
    }

    @Test
    fun collapsedOnlyWhenSettingOnAndNotRevealed() {
        assertTrue(SummaryMask.isCollapsed(settingOn = true, revealed = false))
        assertFalse(SummaryMask.isCollapsed(settingOn = true, revealed = true))
        assertFalse(SummaryMask.isCollapsed(settingOn = false, revealed = false))
        assertFalse(SummaryMask.isCollapsed(settingOn = false, revealed = true))
    }
}
