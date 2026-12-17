package app.qayyid

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.qayyid.data.BudgetStore
import app.qayyid.data.CashKind
import app.qayyid.data.LocalClock
import app.qayyid.data.Mode
import app.qayyid.database.AndroidKeyWrapper
import app.qayyid.domain.Budgets
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What a budget must follow when something else in the app changes: the other book, a restore, and the notification that carries it.
 *
 * These are the propagation cases for the budgets area. Two of them are RED against main as it stands on 17 Dec 2026 and they are meant to be:
 * they assert the behaviour the fix pass is specified to produce, so they are the acceptance for it rather than a description of today.
 * Each one says at the top which defect it pins, so a red run reads as "not fixed yet" rather than "the case is wrong".
 */
@RunWith(AndroidJUnit4::class)
class BudgetPropagationTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val today: String get() = LocalClock.today().toString()
    private val period: Budgets.Period get() = Budgets.monthOf(today)
    /** Whether this run made the shop book, so cleanup can take it away again and leave the device as it found it. */
    private var madeBusiness = false
    /** The personal book, when this case had to make it: removed again so the device is left as it was found. */
    private var madePersonal = false

    @After fun cleanUp() {
        val qApp = ctx as QayyidApp
        runCatching { (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancelAll() }
        runCatching { BudgetStore(qApp, Mode.PERSONAL, AndroidKeyWrapper("qayyid_budget_wrap")).save(emptyList()) }
        runCatching { BudgetStore(qApp, Mode.BUSINESS, AndroidKeyWrapper("qayyid_budget_wrap")).save(emptyList()) }
        if (madePersonal) {
            runCatching { qApp.closeForSwap(Mode.PERSONAL) }
            runCatching { ctx.deleteDatabase(Mode.PERSONAL.slot.db) }
            madePersonal = false
        }
        if (madeBusiness) {
            // A book this case made is a book this case removes: the next case on this device expects the books it seeds itself.
            runCatching { qApp.closeForSwap(Mode.BUSINESS) }
            runCatching { ctx.deleteDatabase(QayyidApp.DB_NAME) }
            madeBusiness = false
        }
    }

    private fun budget(id: String, currency: String, category: String, budgetedMinor: Long) =
        Budgets.Budget(id, "ميزانية " + id, currency, period, listOf(Budgets.Line(category, budgetedMinor, "")))

    private fun storeFor(mode: Mode) = BudgetStore(ctx, mode, AndroidKeyWrapper("qayyid_budget_wrap"))

    /**
     * Pins D2: the shop book's budget warning and the shop book's collection reminder shared notification id 4101, so whichever posted second
     * replaced the other and the merchant lost one of them.
     *
     * The assertion is written against the behaviour, not the ids: a budget at eighty percent in each book must leave TWO notifications on the
     * phone. Hardcoding 4100/4101 would pass again the day someone renumbers them and re-introduces the clash.
     */
    @Test fun aBudgetWarningInEachBookLeavesTwoNotifications() {
        // The permission alone was not enough on the API 36 image: the app's notifications came up off, and the case could not
        // say anything. The app op is the switch that image actually reads, so both are set here rather than the assertion
        // being loosened - a case that skips itself when the phone is not ready proves nothing.
        runCatching { shell("pm grant app.qayyed android.permission.POST_NOTIFICATIONS") }
        runCatching { shell("appops set app.qayyed POST_NOTIFICATION allow") }
        val qApp = ctx as QayyidApp
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancelAll()
        assertTrue("notifications are off for the app, so this case cannot say anything about two of them", nm.areNotificationsEnabled())

        // Both books must exist for the warning to run for both, and a phone that has never opened one of them has no
        // database for it at all: the case makes what it needs and takes it away again in the cleanup.
        if (!qApp.modeExists(Mode.BUSINESS)) { qApp.createMode(Mode.BUSINESS); madeBusiness = true }
        if (!qApp.modeExists(Mode.PERSONAL)) { qApp.createMode(Mode.PERSONAL); madePersonal = true }
        for (mode in listOf(Mode.PERSONAL, Mode.BUSINESS)) {
            // A book nobody has used yet has no active currency, and the warning only needs one to write a row in: the
            // app's own default is what a fresh book uses.
            val currency = qApp.store(mode, create = false).snapshot().activeCurrencies().firstOrNull() ?: "YER"
            val category = qApp.cashbookOf(mode).snapshot().categoriesFor(CashKind.EXPENSE).first()
            // 8,500 of 10,000 is eighty-five percent: one warning at eighty, in each book, on the same day.
            qApp.cashbookOf(mode).addEntry(CashKind.EXPENSE, category, currency, 8_500L, today, "بقالة")
            assertTrue("the " + mode.key + " budget could not be saved", storeFor(mode).save(listOf(budget("b-" + mode.key, currency, category, 10_000L))))
        }

        val named = app.qayyid.data.BudgetAlerts.run(qApp)
        assertEquals("the warning did not name a line in each book", 2, named)

        val active = nm.activeNotifications
        val ids = active.map { it.id }
        assertEquals("two books warned and the phone is holding " + ids.size + " notification(s) " + ids + ", so one replaced the other", 2, ids.size)
        assertTrue("the two books' warnings share an id (" + ids + "), so the second replaces the first", ids.distinct().size == 2)
        // And each one says which book it is about: the shop's must not read as the personal one.
        val texts = active.map { it.notification.extras.getCharSequence("android.title")?.toString().orEmpty() }
        assertTrue("the two warnings carry the same title, so a merchant cannot tell which book is speaking: " + texts, texts.distinct().size == 2)
    }

    /**
     * Pins D1, the first half: a restore brings the budgets back with the book they were made in.
     *
     * RED on main today. BudgetStore has no backupRecord/applyBackupRecord and the restore never touches the budget file, so after this case's
     * restore the budgets are the ones that were in the book BEFORE the restore - the old book's - while the ledger is the backup's.
     */
    @Test fun aRestoreBringsBackTheBudgetsThatBelongToTheRestoredBook() {
        val qApp = ctx as QayyidApp
        val mode = qApp.mode()
        val store = qApp.store()
        val currency = store.snapshot().activeCurrencies().firstOrNull() ?: "YER"
        val category = qApp.cashbookOf(mode).snapshot().categoriesFor(CashKind.EXPENSE).first()
        qApp.cashbookOf(mode).addEntry(CashKind.EXPENSE, category, currency, 4_000L, today, "بقالة")
        val saved = listOf(budget("restored", currency, category, 10_000L))
        assertTrue("the budget could not be saved", storeFor(mode).save(saved))

        // The backup is taken now, with the budget in it.
        val ctl = app.qayyid.data.BackupController(qApp, mode)
        val pw = "كلمة-سر-قوية-1".toCharArray()
        val rk = ctl.newRecoveryKey()
        val buf = java.io.ByteArrayOutputStream()
        val (_, ok) = ctl.export({ buf }, pw, rk, { buf.toByteArray() })
        assertTrue("the backup did not verify", ok)

        // After the backup: the budget is deleted and the book moves on. A restore must put the budget back.
        assertTrue(storeFor(mode).save(emptyList()))
        qApp.cashbookOf(mode).addEntry(CashKind.EXPENSE, category, currency, 500L, today, "بقالة")

        val staged = ctl.stage(buf.toByteArray(), app.qayyid.backup.Secret.Recovery(app.qayyid.backup.RecoveryKey.format(rk)))
        assertTrue("the restore was refused", ctl.commit(staged))
        val after = storeFor(mode).load()
        assertEquals("the restored book came back without its budget: a budget must not outlive the book it was made in, and must not be lost when the book is restored", saved.map { it.id }, after.map { it.id })
        assertEquals("the restored budget's line does not match what was backed up", saved.first().lines, after.first().lines)
    }

    /**
     * Pins D1, the second half: a backup that carries no budgets clears the ones in the book rather than leaving them measuring restored rows.
     *
     * RED on main today, and it is the worse half of the defect: the old budget would stay and describe a book it never saw.
     */
    @Test fun aRestoreFromABackupWithNoBudgetsClearsTheOldOnes() {
        val qApp = ctx as QayyidApp
        val mode = qApp.mode()
        val store = qApp.store()
        val currency = store.snapshot().activeCurrencies().firstOrNull() ?: "YER"
        val category = qApp.cashbookOf(mode).snapshot().categoriesFor(CashKind.EXPENSE).first()
        qApp.cashbookOf(mode).addEntry(CashKind.EXPENSE, category, currency, 4_000L, today, "بقالة")

        // The backup is taken with NO budgets in the book: this is every backup made before the fix, and a book that simply has none.
        assertTrue(storeFor(mode).save(emptyList()))
        val ctl = app.qayyid.data.BackupController(qApp, mode)
        val pw = "كلمة-سر-قوية-1".toCharArray()
        val rk = ctl.newRecoveryKey()
        val buf = java.io.ByteArrayOutputStream()
        val (_, ok) = ctl.export({ buf }, pw, rk, { buf.toByteArray() })
        assertTrue("the backup did not verify", ok)

        // A budget is made after the backup, then the backup is restored over it.
        assertTrue(storeFor(mode).save(listOf(budget("made-after", currency, category, 10_000L))))
        val staged = ctl.stage(buf.toByteArray(), app.qayyid.backup.Secret.Recovery(app.qayyid.backup.RecoveryKey.format(rk)))
        assertTrue("the restore was refused", ctl.commit(staged))

        val after = storeFor(mode).load()
        assertEquals("a restore from a backup with no budgets left the old budgets in place, still measuring the restored rows: " + after.map { it.id }, 0, after.size)
    }

    private fun shell(cmd: String) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd).close()
    }
}
