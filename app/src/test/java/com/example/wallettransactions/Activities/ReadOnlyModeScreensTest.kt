package com.example.wallettransactions.Activities

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.example.wallettransactions.AppSettings
import com.example.wallettransactions.R
import com.example.wallettransactions.Singleton
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowToast

/**
 * openspec reader-read-only-mode, группа 3: читателю экраны записи не открываются,
 * «Ещё» показывает строку режима, «+» скрыт; участнику всё как раньше.
 */
@RunWith(RobolectricTestRunner::class)
class ReadOnlyModeScreensTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        resetSingleton()
        context = ApplicationProvider.getApplicationContext()
        Singleton.instance.getWritableDatabase(context)
        AppSettings.setSyncLedgerRole(context, null)
    }

    @After
    fun tearDown() {
        AppSettings.setSyncLedgerRole(context, null)
        resetSingleton()
    }

    private fun resetSingleton() {
        for (f in arrayOf("dbHelper", "readableDatabase", "writeableDatabase", "iconList", "accounts", "currencyList")) {
            val field = Singleton::class.java.getDeclaredField(f)
            field.isAccessible = true
            field.set(Singleton.instance, null)
        }
    }

    private fun <T : Activity> create(cls: Class<T>): Activity =
        Robolectric.buildActivity(cls, Intent(context, cls)).create().get()

    private fun reader() = AppSettings.setSyncLedgerRole(context, "reader")

    @Test
    fun writeScreens_closeForReader_withMessage() {
        reader()
        val screens = listOf(
            AddWalletActivity::class.java, AddCategoryActivity::class.java, TransactionActivity::class.java,
            CurrencyFormActivity::class.java, OperationTemplateActivity::class.java,
            OperationTemplateRunActivity::class.java, ImportActivity::class.java, ResetDataActivity::class.java,
            AccountItemActivity::class.java, CounterpartyCardActivity::class.java,
        )
        for (cls in screens) {
            ShadowToast.reset()
            val a = create(cls)
            assertTrue(cls.simpleName + " закрывается", a.isFinishing)
            assertEquals(
                cls.simpleName, context.getString(R.string.read_only_mode_message), ShadowToast.getTextOfLatestToast()
            )
        }
    }

    @Test
    fun writeScreens_openForMember() {
        AppSettings.setSyncLedgerRole(context, "member")
        assertFalse(create(AddWalletActivity::class.java).isFinishing)
        assertFalse(create(AddCategoryActivity::class.java).isFinishing)
    }

    /** Нижняя панель на любом табе: «+» читателю скрыт, участнику виден. */
    private fun navActivity(): Activity {
        val a = Robolectric.buildActivity(Activity::class.java).create().get()
        a.setTheme(R.style.AppTheme)
        a.setContentView(R.layout.view_bottom_nav)
        return a
    }

    @Test
    fun bottomNav_reader_hidesPlus() {
        reader()
        val a = navActivity()
        BottomNav.setActiveTab(a, R.id.navOps)
        assertEquals(View.GONE, a.findViewById<View>(R.id.btnAddTran).visibility)
    }

    @Test
    fun bottomNav_member_showsPlus_afterReaderHidIt() {
        reader()
        val a = navActivity()
        BottomNav.setActiveTab(a, R.id.navOps)
        AppSettings.setSyncLedgerRole(context, "member")
        BottomNav.setActiveTab(a, R.id.navOps)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.btnAddTran).visibility)
    }

    @Test
    fun helper_blocked_onlyForReader() {
        assertFalse(ReadOnlyMode.blocked(context))
        reader()
        assertTrue(ReadOnlyMode.blocked(context))
    }
}
