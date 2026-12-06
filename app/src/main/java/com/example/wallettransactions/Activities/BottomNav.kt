package com.example.wallettransactions.Activities

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.wallettransactions.R

/**
 * Подсветка активного таба нижней панели (view_bottom_nav.xml) и боковой рельсы
 * (view_nav_rail.xml, планшет в альбоме — openspec tablet-layout).
 *
 * Панель — один и тот же layout на всех четырёх корневых экранах, и в XML
 * подсвечены «Операции». Каждый экран после setContentView зовёт
 * setActiveTab со своим id (R.id.navOps …), иначе на «Кошельках», «Отчёте» и «Ещё»
 * горит чужой пункт. Пункт рельсы с тем же смыслом подсвечивается заодно.
 *
 * Какая навигация видна, решают ресурсы (@dimen/nav_rail_width и
 * @dimen/bottom_nav_height), а не код: здесь только убираем из доступности ту,
 * что сжата до нуля, — рельсу на телефоне (GONE) и нижнюю панель на планшете
 * (INVISIBLE: она остаётся якорем layout_above для содержимого).
 */
object BottomNav {

    /** Пары «пункт нижней панели — пункт рельсы» в порядке вкладок. */
    private val TABS = arrayOf(
        intArrayOf(R.id.navOps, R.id.railOps),
        intArrayOf(R.id.navWallets, R.id.railWallets),
        intArrayOf(R.id.navReport, R.id.railReport),
        intArrayOf(R.id.navMore, R.id.railMore)
    )

    @JvmStatic
    fun setActiveTab(activity: Activity, activeTabId: Int) {
        for (pair in TABS) {
            val color = ContextCompat.getColor(
                activity,
                if (pair[0] == activeTabId) R.color.colorPrimary else R.color.colorTextHint
            )
            for (id in pair) {
                val tab = activity.findViewById<ViewGroup>(id) ?: continue
                (tab.getChildAt(0) as ImageView).setColorFilter(color)
                (tab.getChildAt(1) as TextView).setTextColor(color)
            }
        }

        // Читатель не добавляет операции: «+» нижней панели и рельсы скрыт (reader-read-only-mode).
        ReadOnlyMode.applyVisibility(
            activity, activity.findViewById(R.id.btnAddTran), activity.findViewById(R.id.railAdd)
        )

        val railShown = isRailShown(activity)
        activity.findViewById<View>(R.id.navRail)?.visibility =
            if (railShown) View.VISIBLE else View.GONE
        activity.findViewById<View>(R.id.bottomNav)?.visibility =
            if (railShown) View.INVISIBLE else View.VISIBLE
    }

    /** Рельса включена ресурсами (values-sw480dp-land), а не проверкой размеров в коде. */
    @JvmStatic
    fun isRailShown(activity: Activity): Boolean =
        activity.resources.getDimensionPixelSize(R.dimen.nav_rail_width) > 0
}
