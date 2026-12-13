package com.example.wallettransactions.Activities

import android.content.Context
import android.content.Intent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

import com.example.wallettransactions.R

/**
 * «Настройки → Отображение → Категории по умолчанию»: общий экран настроек даёт одну строку
 * «Отображение», та ведёт на экран с порядком и панелями справочника, а он — на отдельный
 * экран с категориями по умолчанию. Перенесённых строк на общем экране больше нет.
 */
@RunWith(RobolectricTestRunner::class)
class SettingsDisplayScreensTest {

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun settingsScreen_hasDisplayRowAndNoMovedRows() {
        val c = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        val a = c.get()

        assertNull(a.findViewById<View>(R.id.rowDefaultTransfer))
        assertNull(a.findViewById<View>(R.id.rowDefaultCommission))
        assertNull(a.findViewById<View>(R.id.walletSortValue))
                assertNull(a.findViewById<View>(R.id.switchAccountAllTime))

        a.onOpenDisplay(a.findViewById(android.R.id.content))
        val next: Intent = shadowOf(a).nextStartedActivity
        assertEquals(DisplaySettingsActivity::class.java.name, next.component?.className)
        c.pause().stop().destroy()
    }

    @Test
    fun displayScreen_hasSortsPanelsAndLinkToDefaultCategories() {
        val c = Robolectric.buildActivity(DisplaySettingsActivity::class.java).setup()
        val a = c.get()

        assertNotNull(a.findViewById<View>(R.id.walletSortValue))
        assertNotNull(a.findViewById<View>(R.id.categorySortValue))
        assertNull("панель фильтров запоминается сама", a.findViewById<View>(a.resources.getIdentifier("switchCatalogPanelWallets", "id", a.packageName)))
        assertNotNull(a.findViewById<View>(R.id.switchAccountAllTime))
        assertNull("категории по умолчанию — на своём экране", a.findViewById<View>(R.id.rowDefaultCommission))

        a.onOpenDefaultCategories(a.findViewById(android.R.id.content))
        val next: Intent = shadowOf(a).nextStartedActivity
        assertEquals(DefaultCategoriesActivity::class.java.name, next.component?.className)
        c.pause().stop().destroy()
    }

    @Test
    fun defaultCategoriesScreen_showsAllFiveRoles() {
        val c = Robolectric.buildActivity(DefaultCategoriesActivity::class.java).setup()
        val a = c.get()

        assertNotNull(a.findViewById<View>(R.id.rowDefaultTransfer))
        assertNotNull(a.findViewById<View>(R.id.rowDefaultCommission))
        assertNotNull(a.findViewById<View>(R.id.rowDefaultRevaluation))
        assertNotNull(a.findViewById<View>(R.id.rowDefaultAdjustPlus))
        assertNotNull(a.findViewById<View>(R.id.rowDefaultAdjustMinus))
        c.pause().stop().destroy()
    }
}
