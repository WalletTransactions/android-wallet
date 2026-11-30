package com.example.wallettransactions.Views

import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** openspec tablet-layout, задача 2.1: колонка не шире maxWidth по центру, 0 — без ограничения. */
@RunWith(RobolectricTestRunner::class)
class MaxWidthLayoutTest {

    private fun layout(maxWidth: Int, width: Int, mode: Int = View.MeasureSpec.EXACTLY): Pair<MaxWidthLayout, View> {
        val parent = MaxWidthLayout(ApplicationProvider.getApplicationContext())
        parent.maxWidth = maxWidth
        val child = View(parent.context)
        parent.addView(child, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 100))
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(width, mode),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)
        )
        parent.layout(0, 0, parent.measuredWidth, parent.measuredHeight)
        return parent to child
    }

    @Test
    fun wideScreen_childLimitedAndCentered() {
        val (parent, child) = layout(maxWidth = 640, width = 1200)
        assertEquals("контейнер — на всю ширину", 1200, parent.width)
        assertEquals("содержимое не шире 640", 640, child.width)
        assertEquals("по центру", 280, child.left)
        assertEquals(920, child.right)
    }

    @Test
    fun zero_meansNoLimit() {
        val (parent, child) = layout(maxWidth = 0, width = 1200)
        assertEquals(1200, parent.width)
        assertEquals(1200, child.width)
        assertEquals(0, child.left)
    }

    @Test
    fun narrowerThanLimit_fullWidth() {
        val (_, child) = layout(maxWidth = 640, width = 500)
        assertEquals(500, child.width)
        assertEquals(0, child.left)
    }

    @Test
    fun atMost_containerStillFullWidth() {
        val (parent, child) = layout(maxWidth = 640, width = 1200, mode = View.MeasureSpec.AT_MOST)
        assertEquals(1200, parent.width)
        assertEquals(640, child.width)
        assertEquals(280, child.left)
    }
}
