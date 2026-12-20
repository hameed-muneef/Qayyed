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
    /**
     * Whether this run made the shop book, so cleanup can take it away again. The cleanup restores the books this case
     * created, the two budget files and the notifications - not everything: a book that already existed keeps the currency
     * seedCurrency switched on and the cashbook entries these cases wrote, because the app refuses to switch off a currency
     * that holds records and a cancelled entry still counts as one. Said here rather than claimed as a clean device.
     */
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
     * The currency these cases write in: the book's own when it has one, and the app's default switched on through the store
     * when it does not. A fresh book offers no currency at all, and the cashbook refuses one the book does not offer - so the
     * fixture goes through the same door the app uses and the code is read back from the book, never assumed.
     */
    private fun seedCurrency(qApp: QayyidApp, mode: Mode): String {
        val store = qApp.store(mode, create = false)
        store.snapshot().activeCurrencies().firstOrNull()?.let { return it }
        val code = "YER"
        store.setCurrencyEnabled(code, true, cashbookRecords = 0)
        val after = qApp.store(mode, create = false).snapshot().activeCurrencies()
        assertTrue("the book still offers no currency after switching " + code + " on: " + after, after.contains(code))
        return code
    }

    /**
     * Pins D2: the shop book's budget warning and the shop book's collection reminder shared notification id 4101, so whichever posted second
     * replaced the other and the merchant lost one of them.
     *
     * The assertion is written against the behaviour, not the ids: a budget at eighty percent in each book must leave TWO notifications on the
     * phone. Hardcoding 4100/4101 would pass again the day someone renumbers them and re-introduces the clash.
     */
    @Test fun aBudgetWarningInEachBookLeavesTwoNotifications() {
        // 'pm grant' through the shell is redirected on this image (the platform's own log says UiAutomation.grantRuntimePermission
        // is the robust path, and the app's notifications stayed off under it). The grant goes through UiAutomation here, and the
        // app op as well, rather than the assertion being loosened: a case that skips itself when the phone is not ready proves nothing.
        runCatching { InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission("app.qayyed", "android.permission.POST_NOTIFICATIONS") }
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
            // A book nobody has used yet offers no currency at all, and the cashbook refuses a code the book does not
            // offer. It is switched on through the store the way the app does it, then read back.
            val currency = seedCurrency(qApp, mode)
            val category = qApp.cashbookOf(mode).snapshot().categoriesFor(CashKind.EXPENSE).first()
            // 8,500 of 10,000 is eighty-five percent: one warning at eighty, in each book, on the same day.
            qApp.cashbookOf(mode).addEntry(CashKind.EXPENSE, category, currency, 8_500L, today, "بقالة")
            assertTrue("the " + mode.key + " budget could not be saved", storeFor(mode).save(listOf(budget("b-" + mode.key, currency, category, 10_000L))))
        }

        val named = app.qayyid.data.BudgetAlerts.run(qApp)
        assertEquals("the warning did not name a line in each book", 2, named)

        // The post is asynchronous. BudgetAlerts.run returns once both warnings are handed to NotificationManager, and the service
        // registers them a moment later, so a single read here saw one notification on the phone while "named == 2" sat on the line
        // above it: this case failed that way on identical code twice (runs 50587855160 on feature/home-first-run and 50601884791 on
        // main 92f7cce1) and passed on the two runs between them. The wait is bounded at ten seconds and changes nothing the case
        // asserts: still two notifications, two distinct ids, two distinct titles. If the second never lands, this fails as before.
        val deadline = System.currentTimeMillis() + 10_000L
        while (nm.activeNotifications.size < 2 && System.currentTimeMillis() < deadline) Thread.sleep(200L)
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
        val currency = seedCurrency(qApp, mode)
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
        val currency = seedCurrency(qApp, mode)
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

    /**
     * A restore whose backup carries a budgets record this build cannot read is refused, and the budgets file is left exactly as it was.
     *
     * This is the point of the whole guard: refuse rather than replace. The reader half is proved on the JVM (BudgetStoreRestoreRecordTest
     * drives the real fromMap with five shapes that used to coerce), and the two cases above cover a good record and an absent one - but
     * nothing instrumented had restored a backup with a BAD record and checked the file. A refusal that had already written the file would
     * look identical on the screen: the merchant sees the same sentence either way, and his budgets are gone.
     *
     * The record is built through BackupService itself, not by editing a good file: a backup whose budgets record is unusable is exactly
     * what an older build or a damaged file can hand this one, and the only way to produce it is to write it.
     */
    @Test fun aRestoreWithABudgetsRecordThisBuildCannotReadLeavesTheFileExactlyAsItWas() {
        val qApp = ctx as QayyidApp
        // Its own book, made here, on the book it names. It used to take qApp.mode(), which was the shop book only because an
        // earlier case in the same job had created it: under sharding the suite is split across three devices and this case
        // landed on a runner with no business database at all (run 50627451879, "mode business has no database"). A case that
        // depends on another case having run is a case that can only be run in one order on one device.
        if (!qApp.modeExists(Mode.BUSINESS)) { qApp.createMode(Mode.BUSINESS); madeBusiness = true }
        val mode = Mode.BUSINESS
        val currency = seedCurrency(qApp, mode)
        val category = qApp.cashbookOf(mode).snapshot().categoriesFor(CashKind.EXPENSE).first()
        qApp.cashbookOf(mode).addEntry(CashKind.EXPENSE, category, currency, 4_000L, today, "بقالة")
        val saved = listOf(budget("kept", currency, category, 10_000L))
        assertTrue("the budget could not be saved", storeFor(mode).save(saved))
        val file = java.io.File(qApp.noBackupFilesDir, mode.budgetStem + ".enc")
        assertTrue("this case needs a budgets file to protect and there is none", file.isFile)
        val before = file.readBytes()

        // A record with a line that names no amount: fromMap refuses it rather than reading the amount as zero.
        val bad = mapOf(
            "version" to 1,
            "budgets" to listOf(
                mapOf(
                    "id" to "bad", "name" to "ميزانية", "currency" to currency,
                    "start" to period.start, "end" to period.end,
                    "lines" to listOf(mapOf("category" to category)),
                ),
            ),
        )
        val ctl = app.qayyid.data.BackupController(qApp, mode)
        val pw = "كلمة-سر-قوية-1".toCharArray()
        val rk = ctl.newRecoveryKey()
        val buf = java.io.ByteArrayOutputStream()
        app.qayyid.database.BackupService(qApp.db(mode), clock = { qApp.store(mode).now() }).export(
            buf, pw, rk, "case",
            extras = listOf(app.qayyid.database.ExtraRecord(app.qayyid.database.BackupService.BUDGETS, bad)),
            mode = mode.backup,
        )

        // The restore must refuse at the point it reads the record, and say why.
        var refused: Throwable? = null
        try {
            ctl.stage(buf.toByteArray(), app.qayyid.backup.Secret.Recovery(app.qayyid.backup.RecoveryKey.format(rk)))
        } catch (e: Throwable) {
            refused = e
        }
        assertTrue(
            "a backup carrying a budgets record this build cannot read was not refused: stage returned without an exception",
            refused is app.qayyid.database.RestoreFailedException,
        )
        assertTrue(
            "the refusal does not say the budgets record was the reason: " + (refused?.message ?: refused?.javaClass?.name),
            (refused?.message ?: "").contains("budgets"),
        )
        // The file, byte for byte: a refusal that replaced it first is the loss the guard exists to stop.
        val after = file.readBytes()
        assertTrue(
            "the budgets file changed under a restore that was refused: " + before.size + " -> " + after.size + " bytes",
            before.contentEquals(after),
        )
        assertEquals(
            "the refused restore changed the budgets the screen will draw: " + storeFor(mode).load().map { it.id },
            saved.map { it.id }, storeFor(mode).load().map { it.id },
        )
    }


    /**
     * Pins the way out of a budgets file that cannot be read: the restore replaces it, deliberately and in words.
     *
     * The guard added on 20 Dec refuses every write over a file it cannot decode, and that was right - it caught two real
     * silent replacements. But the notice for that state (S.budgetsUnreadable, Strings.kt:634) told the merchant to restore a
     * backup, and the restore went through the same guard with the same default, so the one route the app named for him was
     * shut (audit, 20 Dec 2026). The restore is the caller the store's comment anticipates: the file it replaces is unreadable
     * and the replacement is his own backup, and the confirm step says so before he taps.
     *
     * Both halves are asserted here: an ordinary save still refuses, and the restore writes.
     */
    @Test fun aRestoreIsTheWayOutOfABudgetsFileThatCannotBeRead() {
        val qApp = ctx as QayyidApp
        if (!qApp.modeExists(Mode.BUSINESS)) { qApp.createMode(Mode.BUSINESS); madeBusiness = true }
        val mode = Mode.BUSINESS
        val currency = seedCurrency(qApp, mode)
        val category = qApp.cashbookOf(mode).snapshot().categoriesFor(CashKind.EXPENSE).first()
        qApp.cashbookOf(mode).addEntry(CashKind.EXPENSE, category, currency, 4_000L, today, "بقالة")
        assertTrue("the budget could not be saved", storeFor(mode).save(listOf(budget("kept", currency, category, 10_000L))))
        val file = java.io.File(qApp.noBackupFilesDir, mode.budgetStem + ".enc")
        assertTrue("this case needs a budgets file to protect and there is none", file.isFile)
        val unreadableBytes = ByteArray(64) { (it * 7 + 3).toByte() }
        file.writeBytes(unreadableBytes)
        assertTrue(
            "the case needs an unreadable budgets file and this one still decodes",
            !app.qayyid.data.BudgetBook.of(qApp, mode).readable(),
        )
        // The confirm step keys on exactly this, and the merchant is told before he taps.
        val ctl = app.qayyid.data.BackupController(qApp, mode)
        assertTrue("the confirmation would not say the current budgets file cannot be read", ctl.currentBudgetsUnreadable())
        // The negative that must not regress: an ordinary write still refuses that file, and changes nothing.
        assertTrue(
            "an ordinary save wrote over a budgets file it could not read",
            !storeFor(mode).save(listOf(budget("plain", currency, category, 10_000L))),
        )
        assertTrue("the refused save changed the unreadable file", unreadableBytes.contentEquals(file.readBytes()))
        // A valid backup, carrying a budgets record this build reads without complaint.
        val good = mapOf(
            "version" to 1,
            "budgets" to listOf(
                mapOf(
                    "id" to "from-backup", "name" to "ميزانية", "currency" to currency,
                    "start" to period.start, "end" to period.end,
                    "lines" to listOf(mapOf("category" to category, "budgeted_minor" to 10_000L)),
                ),
            ),
        )
        val pw = "كلمة-سر-قوية-1".toCharArray()
        val rk = ctl.newRecoveryKey()
        val buf = java.io.ByteArrayOutputStream()
        app.qayyid.database.BackupService(qApp.db(mode), clock = { qApp.store(mode).now() }).export(
            buf, pw, rk, "case",
            extras = listOf(app.qayyid.database.ExtraRecord(app.qayyid.database.BackupService.BUDGETS, good)),
            mode = mode.backup,
        )
        val staged = ctl.stage(buf.toByteArray(), app.qayyid.backup.Secret.Recovery(app.qayyid.backup.RecoveryKey.format(rk)))
        assertTrue("the restore was refused", ctl.commit(staged))
        assertTrue(
            "the restore recorded a refusal on a file it meant to replace, so the result would tell him it was not written",
            !ctl.lastBudgetsRefusedUnreadable,
        )
        val after = storeFor(mode).loadOrNull()
        assertTrue("the budgets file still cannot be read after the restore, so the way out is still shut", after != null)
        assertEquals(
            "the restore did not write the backup's budgets",
            listOf("from-backup"), after!!.map { it.id },
        )
        // Left clean: no unreadable file for the next case on this device.
        check(file.delete() || !file.exists()) { "this case could not remove the budgets file it left" }
    }

    private fun shell(cmd: String) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd).close()
    }
}
