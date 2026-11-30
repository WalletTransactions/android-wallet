package com.example.wallettransactions.Activities

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.DataItems.CurrencyConversion.CurrencyPairList
import com.example.wallettransactions.R
import com.example.wallettransactions.Singleton
import com.example.wallettransactions.sync.SyncLog
import com.example.wallettransactions.sync.SyncRunner
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/**
 * openspec tablet-layout, задачи 1.4–1.5, спека large-screen-layout: «Боковая рельса вместо
 * нижней панели» и «Широкий экран определяется по наименьшей стороне».
 *
 * Профили экрана задаются квалификаторами. N8000 — как его описывает сам планшет
 * (`adb shell am get-config`): sw800dp, в альбоме w1280dp h728dp, в портрете w800dp h1208dp.
 * Нижняя граница порога — sw500dp-land, Pixel 8 Pro в альбоме — sw411dp-land.
 */
@RunWith(RobolectricTestRunner::class)
class NavRailLayoutTest {

    private lateinit var context: Context
    private var originalPass: Any? = null

    /** Вкладка → id её пункта нижней панели и пункта рельсы. */
    private val tabs = listOf(
        Triple(MainActivity::class.java, R.id.navOps, R.id.railOps),
        Triple(AccountActivity::class.java, R.id.navWallets, R.id.railWallets),
        Triple(ReportActivity::class.java, R.id.navReport, R.id.railReport),
        Triple(MoreActivity::class.java, R.id.navMore, R.id.railMore)
    )
    private val railItems = intArrayOf(R.id.railOps, R.id.railWallets, R.id.railReport, R.id.railMore)

    @Before
    fun setUp() {
        resetSingleton()
        context = ApplicationProvider.getApplicationContext()
        val db = Singleton.instance.getWritableDatabase(context)
        db.execSQL("UPDATE icon SET image = x'00'") // картинки сида не влезают в CursorWindow Robolectric
        originalPass = swapSyncPass(noNetworkPass())
    }

    @After
    fun tearDown() {
        swapSyncPass(originalPass)
        resetSingleton()
    }

    @Test
    @Config(qualifiers = "sw500dp-w800dp-h500dp-land-mdpi")
    fun tabletLandscape_railOnEveryTab_oneItemHighlighted_noBottomNav() {
        for ((cls, _, activeRail) in tabs) {
            val c = open(cls)
            val a = c.get()
            val name = cls.simpleName

            assertTrue("$name: рельса включена ресурсами", BottomNav.isRailShown(a))
            val rail = a.findViewById<View>(R.id.navRail)
            assertEquals("$name: рельса видна", View.VISIBLE, rail.visibility)
            assertEquals("$name: ширина рельсы 88dp", 88, rail.width)
            assertEquals("$name: «+» над пунктами", View.VISIBLE, a.findViewById<View>(R.id.railAdd).visibility)

            val bottom = a.findViewById<View>(R.id.bottomNav)
            assertEquals("$name: нижней панели нет", 0, bottom.height)
            assertTrue("$name: нижняя панель не в доступности", bottom.visibility != View.VISIBLE)

            val lit = railItems.filter { labelColor(a, it) == primary(a) }
            assertEquals("$name: подсвечен ровно один пункт рельсы", listOf(activeRail), lit)
            c.stop().destroy()
        }
    }

    @Test
    @Config(qualifiers = "sw500dp-w800dp-h500dp-land-mdpi")
    fun tabletLandscape_railItemsInTabOrder_topToBottom() {
        val c = open(MoreActivity::class.java)
        val a = c.get()
        val tops = (listOf(R.id.railAdd) + railItems.toList()).map { a.findViewById<View>(it).top }
        assertEquals("«+», Операции, Кошельки, Отчёты, Ещё — сверху вниз", tops.sorted(), tops)
        assertEquals(tops.size, tops.toSet().size)
        c.stop().destroy()
    }

    @Test
    @Config(qualifiers = "sw800dp-w1280dp-h728dp-land-mdpi")
    fun n8000Landscape_railShown() {
        tabletLandscape_railOnEveryTab_oneItemHighlighted_noBottomNav()
    }

    @Test
    @Config(qualifiers = "sw800dp-w800dp-h1208dp-port-mdpi")
    fun n8000Portrait_noRail_bottomNavShown() {
        assertPhoneLayout()
    }

    @Test
    @Config(qualifiers = "sw411dp-w915dp-h411dp-land-xxhdpi")
    fun phoneLandscape_noRail_bottomNavShown() {
        assertPhoneLayout()
    }

    @Test
    @Config(qualifiers = "sw500dp-w500dp-h800dp-port-mdpi")
    fun tabletPortrait_noRail_bottomNavShown() {
        assertPhoneLayout()
    }

    private fun assertPhoneLayout() {
        for ((cls, activeNav, _) in tabs) {
            val c = open(cls)
            val a = c.get()
            val name = cls.simpleName

            assertFalse("$name: рельса выключена", BottomNav.isRailShown(a))
            val rail = a.findViewById<View>(R.id.navRail)
            assertEquals("$name: рельсы нет", View.GONE, rail.visibility)
            assertEquals("$name: рельса шириной 0", 0, rail.width)

            val bottom = a.findViewById<View>(R.id.bottomNav)
            assertEquals("$name: нижняя панель видна", View.VISIBLE, bottom.visibility)
            val expectedPx = a.resources.getDimensionPixelSize(R.dimen.bottom_nav_height)
            assertEquals("$name: высота нижней панели 76dp", (76 * a.resources.displayMetrics.density).toInt(), expectedPx)
            assertEquals("$name: высота нижней панели прежняя", expectedPx, bottom.height)

            val navItems = tabs.map { it.second }
            val lit = navItems.filter { labelColor(a, it) == primary(a) }
            assertEquals("$name: подсвечен свой пункт нижней панели", listOf(activeNav), lit)
            c.stop().destroy()
        }
    }

    // ── колонка содержимого (задачи 2.1–2.2, «Ограничение ширины содержимого») ──

    /** Вкладки с колонкой ограниченной ширины; «Отчёты» — этап 3 (две колонки). */
    private val columnTabs = listOf(MainActivity::class.java, AccountActivity::class.java, MoreActivity::class.java)

    @Test
    @Config(qualifiers = "sw800dp-w1280dp-h728dp-land-mdpi")
    fun n8000Landscape_contentColumn640_centeredInRightPart() {
        // «Кошельки» в альбоме — сетка из двух колонок, колонка шире: 960dp (этап 3, wallets_max_width).
        assertColumn(expectedWidthDp = 640, walletsWidthDp = 960, feedBesidePane = true)
    }

    @Test
    @Config(qualifiers = "sw800dp-w800dp-h1208dp-port-mdpi")
    fun n8000Portrait_contentColumn640() {
        assertColumn(expectedWidthDp = 640)
    }

    @Test
    @Config(qualifiers = "sw411dp-w915dp-h411dp-land-xxhdpi")
    fun phoneLandscape_contentFullWidth() {
        assertColumn(expectedWidthDp = null)
    }

    private fun assertColumn(expectedWidthDp: Int?, walletsWidthDp: Int? = expectedWidthDp, feedBesidePane: Boolean = false) {
        for (cls in columnTabs) {
            val c = open(cls)
            val a = c.get()
            val name = cls.simpleName
            val column = a.findViewById<ViewGroup>(R.id.contentColumn)
            val content = column.getChildAt(0)
            val expectedWidthDp = if (cls == AccountActivity::class.java) walletsWidthDp else expectedWidthDp
            if (cls == MainActivity::class.java && feedBesidePane) {
                // «Операции» в альбоме: рядом правая панель, лента занимает ~40% — уже колонки 640dp,
                // поэтому содержимое заполняет свою колонку целиком (этап 4, двухпанельный режим).
                assertEquals("$name: лента заполняет свою колонку", column.width, content.width)
                assertTrue("$name: лента не шире 640dp", content.width <= 640 * a.resources.displayMetrics.density)
            } else if (expectedWidthDp == null) {
                assertEquals("$name: на телефоне без ограничения", column.width, content.width)
            } else {
                val px = (expectedWidthDp * a.resources.displayMetrics.density).toInt()
                assertEquals("$name: колонка ${expectedWidthDp}dp", px, content.width)
                val left = content.left
                val right = column.width - content.right
                assertTrue("$name: по центру ($left / $right)", Math.abs(left - right) <= 1)
            }
            c.stop().destroy()
        }
    }

    // ── помощники ───────────────────────────────────────────────────────────

    /**
     * Вкладка до onStart (подсветку ставит onCreate → initTabScreen) и один проход
     * раскладки на весь экран профиля. onResume не зовём: «Ещё» там читает
     * зашифрованное хранилище токенов, которого в Robolectric нет.
     */
    private fun <T : Activity> open(cls: Class<T>): ActivityController<T> {
        val c = Robolectric.buildActivity(cls, Intent(context, cls)).create().start().postCreate(null)
        idle()
        val root = c.get().findViewById<View>(android.R.id.content)
        val dm = c.get().resources.displayMetrics
        root.measure(
            View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, dm.widthPixels, dm.heightPixels)
        return c
    }

    private fun labelColor(a: Activity, itemId: Int): Int =
        (a.findViewById<ViewGroup>(itemId).getChildAt(1) as TextView).currentTextColor

    private fun primary(a: Activity): Int = ContextCompat.getColor(a, R.color.colorPrimary)

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Синк в фоне — без сети и без чужого потока в базе теста. */
    private fun noNetworkPass(): Any {
        val passType = Class.forName("com.example.wallettransactions.sync.SyncRunner\$Pass")
        return Proxy.newProxyInstance(passType.classLoader, arrayOf(passType)) { _, method, _ ->
            if (method.name == "run") SyncRunner.Outcome(SyncRunner.Status.NO_SESSION, SyncLog(), null)
            else null
        }
    }

    private fun swapSyncPass(pass: Any?): Any? {
        val f = SyncRunner::class.java.getDeclaredField("pass")
        f.isAccessible = true
        val old = f.get(null)
        f.set(null, pass)
        return old
    }

    private fun resetSingleton() {
        for (f in arrayOf("dbHelper", "readableDatabase", "writeableDatabase", "iconList", "accounts", "currencyList")) {
            val field = Singleton::class.java.getDeclaredField(f)
            field.isAccessible = true
            field.set(Singleton.instance, null)
        }
        val pairs = Singleton::class.java.getDeclaredField("currencyPairList")
        pairs.isAccessible = true
        pairs.set(Singleton.instance, CurrencyPairList())
    }
}
