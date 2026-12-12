package app.qayyid

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.qayyid.data.CashKind
import app.qayyid.data.SessionRates
import app.qayyid.database.QayyidDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A write that lands while the activity is being recreated, on the two screens that save through MainActivity's io().
 *
 * The scenario is the one the app was changed for: the row commits inside the IO hop, the activity is recreated, the
 * coroutine's own scope dies with the composition, and the success callback never runs. The screen then has no receipt
 * and no result, and the only thing that stops it saving the same amount a second time is the marker the write left in
 * prefs (Prefs.markSaveLanded). These tests put the recreation inside that window and assert what the app is supposed to
 * do: one row, the marker consumed by the restored form, a confirmation instead of a duplicate draft, and no new failure
 * line.
 *
 * How the window is held open, and why this is not an injected lambda (Fateh's checklist A2/A5):
 *
 * - The save is the screen's own: the click runs MainActivity's `io(...)` on the screen's `rememberCoroutineScope()`.
 *   Nothing here replaces the save, the repository, the dispatcher or the clock.
 * - The pause is the book's own write connection. `Store.snapshot()` and every write run `db.runInTransaction`, which
 *   takes Room's single primary connection. A transaction started from this test's own thread holds that connection, so
 *   the app's next transaction waits. It is a real wait on the real code path, not a seam in it: nothing in the app
 *   knows this test exists.
 * - Ledger save: two holds. The first holds the connection while the click is delivered, so the app's write is the first
 *   thing queued behind it. Releasing it lets the write commit and its marker be written; the second hold is already
 *   queued ahead of the book read MainActivity does after every write (io() reads s.snapshot() on the IO hop, before the
 *   callback), so the write has landed and the callback cannot run for as long as the test keeps holding. That is the
 *   exact window between the commit and the callback.
 * - Cashbook save: two holds, on the same connection but at a different point. The first thing that save asks the book for
 *   is the currencies a new movement may use (CashbookStore.addEntry -> acceptedCurrencies -> Store.snapshot()), so the first
 *   hold catches that read. Releasing it lets the read finish and the movement and its marker be written to the file; the
 *   second hold is already queued ahead of the audit the save writes after the marker, so the callback stays blocked behind
 *   the book with the marker set.
 * - In both cases the test waits until the app's own save is queued on the book's connection before it does anything else,
 *   so the pause is a real one: the app is inside its write, not about to start it.
 * - The recreation is `ActivityScenario.recreate()`, so the activity is really destroyed and rebuilt and the
 *   composition's scope is really cancelled. A composition dispose would not cancel the coroutine, and the callback would
 *   simply run.
 * - Nothing is asserted through the screen's own snapshot: the row, the balance and the audit are read through the DAO,
 *   and the cashbook movement is read from its file on disk.
 * - The app's own write trace (WriteTrace, debug builds only) is read to prove the callback never ran: the trace shows
 *   "work starts" and "resumed after the IO hop" for this save and no "then() runs" / "after() runs" line after it. A
 *   recreate that landed after the callback would show that line, which is the false green A5 warns about; the marker
 *   check below catches it too, because the callback forgets the marker.
 *
 * What this cannot prove, and does not claim: a real process death at the same point. The marker is the only durable
 * state and its flush is asynchronous, and no in-process test can kill the process between the commit and the callback.
 * It also says nothing about write paths that do not use the marker.
 */
@RunWith(AndroidJUnit4::class)
class RecreateDuringWriteTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private var sc: ActivityScenario<MainActivity>? = null
    private val step = "recreate-during-write"

    @After fun tearDown() {
        runCatching { sc?.close() }
        sc = null
    }

    // ---------- the two cases ----------

    @Test fun ledgerSaveSurvivesRecreateAndIsNotSavedTwice() {
        sc = freshApp()
        openTheDebtFormAndType("250")

        val app = app()
        val ledger = app.db().ledgerDao()
        assertEquals("the book must be empty before the save, or 'one row' proves nothing", 0, ledger.entryCount())
        val failuresBefore = app.prefs.writeFailures.size
        val seqBefore = lastTraceSeq()

        val hold = BookHold(app.db())
        var released = false
        try {
            hold.start()
            press("save")
            // The app's save is now queued for the book's connection, so releasing the first hold lets that write through and
            // nothing else: the second hold is taken before io() can read the book back.
            assertTrue("the save never queued on the book's connection: " + diagnostics() + " " + traceAfter(seqBefore), waitForQueuedWrite(20_000))
            assertTrue("the save never reached the book: " + hold.failure, hold.releaseFirstAndTakeAgain())

            val marker = waitForMarker()
            assertTrue("no save_landed marker appeared, so no write committed: " + diagnostics(), marker != null)
            val key: String = marker!!
            // A1: the marker is written inside the IO hop, before then(); the row is committed by the time it exists, and
            // the screen's own result has not arrived because the snapshot it reads next is still held.
            assertTrue("the marker was already gone at the moment of the recreate, so the callback had run", app.prefs.saveLanded(key))

            sc!!.recreate()
            hold.release()
            released = true

            // Which screen the restore must land on is decided in one place, so a ruling that the stack is not supposed to
            // restore changes this call and nothing else. The money assertions below hold either way: exactly one entry, the
            // balance moved once, one audit row, no new failure line.
            expectRestoredAfterTheWrite(app, key, seqBefore)

            // A3/E1: the row, the balance and the audit, read through the DAO and never through the screen's snapshot.
            val entries = ledger.allEntries()
            assertEquals("exactly one entry must exist, never <= 1", 1, entries.size)
            val e = entries[0]
            assertEquals("the row is not the debt the form asked for", "DEBT", e.type)
            assertEquals("the stored amount is not the 250.00 the form typed (currency " + e.currency + ", minor " + e.amountMinor + ")", 25_000L, e.amountMinor)
            assertEquals("the balance did not move exactly once", e.amountMinor, ledger.balance(e.partyId, e.side, e.currency))
            val created = app.store().auditLog(200).filter { it.action == "entry.create" }
            assertEquals("exactly one entry.create audit row", 1, created.size)
            assertEquals("the audit row is not the entry that was saved", e.id, created[0].subject)
            assertEquals("a new writeFailures line appeared: " + app.prefs.writeFailures, failuresBefore, app.prefs.writeFailures.size)

            // A5: the screen's callback never ran. The trace is the app's own; if it is off, this test cannot say this.
            val after = traceAfter(seqBefore)
            assertTrue("the write trace is off, so the callback's absence cannot be proven here: " + after, after.isNotEmpty())
            assertTrue("the save's work never started: " + after, after.any { it.contains("io[] work starts") })
            assertTrue(
                "the save's result reached the screen before the recreate landed, so nothing was proven: " + after,
                after.none { it.contains("io[] state written and then() runs") },
            )
        } finally {
            if (!released) runCatching { hold.release() }
        }
    }

    @Test fun cashbookSaveSurvivesRecreateAndIsNotSavedTwice() {
        sc = freshApp()
        // The cashbook add form: MORE tab, the cashbook tile, then an expense (an income would ask about a second opening
        // balance, which is a different question).
        // The title says the screen is open; the add button sits below the day-closing card, which fills the first viewport, so the
        // case moves the list to it and then clicks it.
        click("tab_4"); click("menu_cashbook"); waitCashbookOpen()
        revealTo("cashbook_add_expense")
        click("cashbook_add_expense"); waitTag("cash_amount_input")
        // The category is part of the draft: pick it explicitly instead of trusting the form's default, so a refusal for "no
        // category" cannot be mistaken for a save that never reached the app.
        press("cat_إيجار")
        rule.clearTag("cash_amount_input", step)
        rule.typeTag("cash_amount_input", "175", step)
        settle()

        val app = app()
        val failuresBefore = app.prefs.writeFailures.size
        val seqBefore = lastTraceSeq()
        // Before anything is pressed: the field holds what was typed, and the button is the expense save button and is enabled.
        // A save that never started is otherwise indistinguishable from a save that was refused on screen.
        assertEquals("the amount field does not hold what was typed", "175", fieldText("cash_amount_input"))
        rule.expectEnabled("save_cash_entry", step)

        val hold = BookHold(app.db())
        var released = false
        try {
            hold.start()
            press("save_cash_entry")
            // Did the save's own funnel start? If the press was refused on screen, the form's own line says which refusal it was.
            val started = waitForTrace(seqBefore, "cashRun[addCashEntry] work starts", 10_000)
            assertTrue(
                "the save never started in the cashbook: " + refusalShown() + "; trace " + traceAfter(seqBefore) + "; " + diagnostics(),
                started,
            )
            assertTrue("the save never queued on the book's connection: " + diagnostics() + " " + traceAfter(seqBefore), waitForQueuedWrite(20_000))
            assertTrue("the cashbook save never reached the book: " + hold.failure, hold.releaseFirstAndTakeAgain())
            val marker = waitForMarker()
            assertTrue("no save_landed marker appeared, so no movement was written: " + diagnostics() + "; trace " + traceAfter(seqBefore), marker != null)
            val key: String = marker!!
            // A1b: the marker is true while the screen is still saving and its text is still there, because the audit the
            // save writes next is the transaction the hold is sitting on.
            assertTrue("the marker was already gone at the moment of the recreate, so the callback had run", app.prefs.saveLanded(key))

            sc!!.recreate()
            hold.release()
            released = true

            // A4: the restored form calls onBack() instead of showing a receipt, so the cashbook screen is what is left.
            // The cashbook's own title, not the balance card: the card is the last item of the screen's lazy list and the screen opens
            // on its closing card, so after a recreate the app is on the cashbook while cash_card_balance is not composed at all.
            // Run 48967144558 failed here with the cashbook plainly on screen and "it is on null".
            val reached = run {
                val end = System.currentTimeMillis() + 90_000
                var there = false
                while (!there && System.currentTimeMillis() < end) {
                    there = hasText(S.cashbookTitle)
                    if (!there) Thread.sleep(50)
                }
                there
            }
            val state = listOf("cash_card_balance", "cash_amount_input", "add_first", "start", "tab_0").firstOrNull { has(it) }
                ?: if (reached) "the cashbook title" else null
            assertTrue(
                "the restored app is not back on the cashbook; it is on " + state + "; dbOpenFailed=" + hasText(S.errDbOpen) +
                    "; screen=" + screenText() + "; " + diagnostics() + "; trace " + traceAfter(seqBefore),
                reached,
            )
            assertFalse("the restored form did not consume the marker: it can save the same movement again", app.prefs.saveLanded(key))

            // E2: the movements are counted from the cashbook file on disk (snapshot() loads that file), and the audit is
            // only the secondary signal.
            val cash = app.cashbook.snapshot()
            assertEquals("exactly one movement must exist, never <= 1", 1, cash.entries.size)
            val m = cash.entries[0]
            assertEquals("the stored movement is not the 175.00 the form typed (currency " + m.currency + ", minor " + m.amountMinor + ")", 17_500L, m.amountMinor)
            assertEquals("the movement is not the expense the form asked for", CashKind.EXPENSE, m.kind)
            // E2: the audit is the secondary signal. It is written after the marker and inside the same IO hop, so a recreate
            // can cancel it before it commits; its absence does not say the movement was not written. When it is there, it
            // must name the movement that was saved.
            val audited = app.store().auditLog(200).filter { it.action == "cashbook.add" }
            assertTrue("more than one cashbook.add audit row for one movement: " + audited.size, audited.size <= 1)
            if (audited.size == 1) assertEquals("the audit row does not name the movement that was saved", m.id, audited[0].subject)
            assertEquals("a new writeFailures line appeared: " + app.prefs.writeFailures, failuresBefore, app.prefs.writeFailures.size)

            val after = traceAfter(seqBefore)
            assertTrue("the write trace is off, so the callback's absence cannot be proven here: " + after, after.isNotEmpty())
            assertTrue("the save's work never started: " + after, after.any { it.contains("cashRun[addCashEntry] work starts") })
            assertTrue(
                "the save's result reached the screen before the recreate landed, so nothing was proven: " + after,
                after.none { it.contains("cashRun[addCashEntry] state written and after() runs") },
            )
        } finally {
            if (!released) runCatching { hold.release() }
        }
    }

    // ---------- what the restore must show ----------

    /**
     * What the restored app must show after a save that landed while the screen was being recreated.
     *
     * Today's answer, from the app's own words: the add-entry form comes back and stands the plain confirmation up, and the
     * marker is consumed. MainActivity.kt:419-420 says the saved stack exists "so a phone that kills the app in the background
     * brings the merchant back where he was instead of the home screen".
     *
     * If the stack restore is ruled out of scope, this is the one place that changes: the app would be on home with the money
     * on it, and this helper would assert that the money is visible there and that the marker is consumed or the confirmation
     * shown once, because a marker left set is a landed write the app has forgotten. The money assertions in the case do not
     * move either way, and neither does the count == 1 rule.
     */
    private fun expectRestoredAfterTheWrite(app: QayyidApp, key: String, seqBefore: Long) {
        val reached = waitForTagQuietly("saved_title", 90_000)
        val state = listOf("saved_title", "amount_text", "profile_balance", "add_first", "start", "tab_0").firstOrNull { has(it) }
        assertTrue(
            "the restored app is not on the confirmation; it is on " + state + "; dbOpenFailed=" + hasText(S.errDbOpen) +
                "; amount=" + runCatching { fieldText("amount_text") }.getOrElse { "-" } +
                "; screen=" + screenText() + "; " + diagnostics() + "; trace " + traceAfter(seqBefore),
            reached,
        )
        assertFalse("the restored screen still carries the amount field, so the draft came back as a form", has("amount_text"))
        assertFalse("the restored form did not consume the marker: it can save the same amount again", app.prefs.saveLanded(key))
    }

    // ---------- the hold on the book's write connection ----------

    /**
     * Holds the book's one write connection, twice.
     *
     * [start] takes it and keeps it. [releaseFirstAndTakeAgain] lets the app's queued write through and takes it again:
     * the second request is queued behind the app's write and ahead of whatever the screen does after it, so the write
     * commits and the screen's next transaction waits here for as long as the test needs. Nothing in the app is aware of
     * this: it is the same connection every write in the process waits for.
     */
    private class BookHold(private val db: QayyidDatabase) {
        private val firstHeld = CountDownLatch(1)
        private val releaseFirst = CountDownLatch(1)
        private val secondHeld = CountDownLatch(1)
        private val releaseSecond = CountDownLatch(1)

        @Volatile var failure: Throwable? = null

        private val thread = Thread({
            try {
                db.runInTransaction(java.lang.Runnable { firstHeld.countDown(); releaseFirst.await(60, TimeUnit.SECONDS) })
                db.runInTransaction(java.lang.Runnable { secondHeld.countDown(); releaseSecond.await(180, TimeUnit.SECONDS) })
            } catch (t: Throwable) {
                failure = t
            } finally {
                firstHeld.countDown()
                secondHeld.countDown()
            }
        }, "qayyid-book-hold")

        fun start() {
            thread.start()
            if (!firstHeld.await(30, TimeUnit.SECONDS)) throw AssertionError("the book's write connection was not taken: " + failure)
        }

        /** True when the app's write got through and the connection is held again. */
        fun releaseFirstAndTakeAgain(): Boolean {
            releaseFirst.countDown()
            return secondHeld.await(30, TimeUnit.SECONDS)
        }

        /** Lets everything through: the connection [start] took, and the second hold if [releaseFirstAndTakeAgain] took one. */
        fun release() {
            releaseFirst.countDown()
            releaseSecond.countDown()
            thread.join(30_000)
        }
    }

    // ---------- reaching the two forms ----------

    /** A clean install, through onboarding, on the empty Home. The book and the cashbook are deleted, not just cleared. */
    private fun freshApp(): ActivityScenario<MainActivity> {
        SessionRates.clear()
        val application = app()
        application.closeForSwap()
        application.prefs.sp.edit().clear()
            .putBoolean("secure_screen", false)
            .putBoolean("backup_prompt_seen", true)
            .commit()
        val path = ctx.getDatabasePath(QayyidApp.DB_NAME)
        var tries = 0
        while (tries < 5) {
            ctx.deleteDatabase(QayyidApp.DB_NAME)
            listOf("", "-wal", "-shm", "-journal").forEach { suffix -> File(path.path + suffix).delete() }
            if (!path.exists()) break
            android.os.SystemClock.sleep(300)
            tries++
        }
        if (path.exists()) throw AssertionError("the book file survived " + tries + " deletes, so this case would run on the previous book")
        listOf("cashbook.enc", "cashbook.enc.bak", "cashbook.enc.tmp", "cashbook.enc.corrupt")
            .forEach { File(ctx.noBackupFilesDir, it).delete() }
        File(ctx.filesDir, "qayyid_cashbook.json").delete()

        // The notification permission is a system dialog: granted here, before the app is launched, so a leg that asks for it can
        // never end up with a dialog over the screen this test is reading (ScreensTest grants it the same way).
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            runCatching {
                InstrumentationRegistry.getInstrumentation().uiAutomation
                    .grantRuntimePermission(ctx.packageName, "android.permission.POST_NOTIFICATIONS")
            }
        }

        val scenario = ActivityScenario.launch(MainActivity::class.java)
        val reached = runCatching { rule.waitUntil(30_000) { has("start") || has("add_first") } }.isSuccess
        if (!reached) throw AssertionError("the app reached neither the welcome nor the empty home after the book was deleted")
        if (has("start")) {
            click("start")
            waitTag("mode_choice_business")
            click("mode_choice_business")
            waitTag("shop_name")
            type("shop_name", "بقالة الاختبار")
            click("continue")
        }
        waitTag("add_first", 60_000)
        settle()
        return scenario
    }

    /** One customer, then the debt form for that customer, with [amount] typed and nothing submitted yet. */
    private fun openTheDebtFormAndType(amount: String) {
        click("add_first")
        waitTag("party_name")
        type("party_name", "عميل الاختبار")
        type("party_phone", "771234567")
        click("save")
        waitTag("profile_balance")
        rule.tapText("تسجيل حركة", step)
        settle()
        waitTag("profile_debt")
        click("profile_debt")
        waitTag("amount_text")
        rule.clearTag("amount_text", step)
        rule.typeTag("amount_text", amount, step)
        settle()
    }

    // ---------- the marker and the app's own write trace ----------

    /**
     * The marker the write leaves in prefs, found by its own key rather than read from the screen: the key is a UUID the
     * composable makes, so the test reads it back from the file the app wrote. Null when no write committed in [ms].
     */
    private fun waitForMarker(ms: Long = 30_000): String? {
        val deadline = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < deadline) {
            val key = app().prefs.sp.all.keys.firstOrNull { it.startsWith("save_landed_") }
            if (key != null) return key.removePrefix("save_landed_")
            Thread.sleep(1)
        }
        return null
    }

    private fun logcat(): List<String> = runCatching {
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        android.os.ParcelFileDescriptor.AutoCloseInputStream(ua.executeShellCommand("logcat -d -s QAYYID_IO:W"))
            .use { String(it.readBytes(), Charsets.UTF_8) }
            .lines()
            .filter { it.contains("QAYYID_IO") }
    }.getOrDefault(emptyList())

    private fun seqOf(line: String): Long? = Regex("#(\\d+) ").find(line)?.groupValues?.get(1)?.toLongOrNull()

    /** The highest trace sequence number written so far: everything after it belongs to this case. */
    private fun lastTraceSeq(): Long = logcat().mapNotNull { seqOf(it) }.maxOrNull() ?: 0L

    /** The trace lines written after [seq], so a case can say what its own save did. */
    private fun traceAfter(seq: Long): List<String> = logcat().filter { (seqOf(it) ?: 0L) > seq }

    /**
     * Waits until a thread that is not this test's own hold is queued for the book's connection: the app's save has reached
     * the book and is waiting behind [BookHold]. This reads the process's own thread stacks, so it adds nothing to the app and
     * asserts nothing it does not already do.
     */
    private fun waitForQueuedWrite(ms: Long): Boolean {
        val deadline = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < deadline) {
            val queued = Thread.getAllStackTraces().entries.any { (t, stack) ->
                t.name != "qayyid-book-hold" && t.name != "main" && stack.any { it.className.contains("SQLiteConnectionPool") }
            }
            if (queued) return true
            Thread.sleep(50)
        }
        return false
    }

    private fun diagnostics(): String = runCatching {
        val p = app().prefs
        "markers=" + p.sp.all.keys.filter { it.startsWith("save_landed_") } +
            " writeFailures=" + p.writeFailures +
            " cashEntries=" + app().cashbook.snapshot().entries.size +
            " traceLines=" + logcat().size
    }.getOrElse { "diagnostics failed: " + it }

    // ---------- harness ----------

    private fun app() = ctx as QayyidApp

    private fun settle() {
        rule.waitForIdle()
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    /**
     * Whether the tag is on screen right now. Between the destroy and the new composition of a recreation there are no compose
     * roots at all, and Compose's fetch throws "No compose hierarchies found in the app" instead of returning an empty list.
     * "Not there yet" is the honest reading of that moment, so it is false here rather than a failure.
     */
    private fun has(tag: String): Boolean = runCatching {
        rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }.getOrElse { e ->
        if (e is IllegalStateException && (e.message ?: "").contains("No compose hierarchies")) false else throw e
    }

    /**
     * The cashbook is open: its own title in the top bar, composed at every scroll position.
     *
     * A tag inside the list is not a readiness marker here: at scroll 0 the cashbook composes its scope bar and the day-closing
     * card only, and the closing card fills the first viewport, so cashbook_add_expense is not in the tree at all (run 48954332777,
     * whose semantics dump lists nothing below the closing card).
     */
    private fun waitCashbookOpen(ms: Long = 30_000) {
        val deadline = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < deadline) {
            // The More menu's tile carries the same words, so its tag menu_cashbook has to be gone as well (Screens.kt:332, :354).
            val there = runCatching {
                rule.onAllNodes(androidx.compose.ui.test.hasText(app.qayyid.S.cashbookTitle)).fetchSemanticsNodes().isNotEmpty() &&
                    rule.onAllNodesWithTag("menu_cashbook").fetchSemanticsNodes().isEmpty()
            }.getOrDefault(false)
            if (there) { settle(); return }
            Thread.sleep(50)
        }
        throw AssertionError("the cashbook title never appeared in " + ms + " ms; " + diagnostics())
    }

    /**
     * Moves the cashbook list to [tag] precisely, then waits for it.
     *
     * Not a fling: on this list one swipe travels about 1550 px while the add buttons sit at about 1000, so a fling lands past them
     * every time (run 48962666013, where performScrollToNode put the same list at 1000 with both buttons in the tree).
     */
    private fun revealTo(tag: String) {
        runCatching { rule.preciseScrollTo(tag, step) }
        waitTag(tag)
    }

    private fun waitTag(tag: String, ms: Long = 30_000) {
        val deadline = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < deadline) {
            if (has(tag)) {
                settle()
                return
            }
            Thread.sleep(50)
        }
        throw AssertionError("tag " + tag + " never appeared in " + ms + " ms; " + diagnostics())
    }

    /** A navigation tap: counted, scrolled into its own viewport, then delivered as a touch. */
    private fun click(tag: String) {
        waitTag(tag)
        settle()
        runCatching { rule.scrollToTag(tag, step) }
        settle()
        rule.tapTag(tag, step)
        settle()
    }

    /**
     * Presses a button through its own OnClick action, after the count is read here.
     *
     * The two save buttons sit at the bottom of a form with the keyboard up, and a touch at the node's centre can land on the
     * keyboard instead of the button: a swallowed tap looks exactly like a save that was never asked for. The action is the
     * button's own, so the write still starts where a finger would start it, and a disabled button fails here with its own line
     * instead of swallowing the tap.
     */
    private fun press(tag: String) {
        val node = rule.oneNodeWithTag(tag, step)
        val onClick = node.config.getOrNull(SemanticsActions.OnClick)
            ?: throw AssertionError("tag " + tag + " publishes no OnClick, so nothing was pressed; step: " + step)
        rule.runOnIdle { onClick.action?.invoke() }
        settle()
    }

    private fun type(tag: String, text: String) {
        waitTag(tag)
        rule.typeTag(tag, text, step)
        settle()
    }

    /** What a text field holds right now, read from the node itself. */
    private fun fieldText(tag: String): String =
        rule.oneNodeWithTag(tag, step).config[SemanticsProperties.EditableText].text

    /**
     * What is on screen, read through accessibility instead of the compose rule: it still answers when the rule has no root at
     * all, which is the one case where a compose-only failure message says nothing.
     */
    private fun screenText(): String = runCatching {
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        val out = mutableListOf<String>()
        fun walk(n: android.view.accessibility.AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 12 || out.size > 40) return
            n.text?.toString()?.takeIf { it.isNotBlank() }?.let { out += it }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(ua.rootInActiveWindow, 0)
        out.joinToString(" | ")
    }.getOrElse { "unreadable: " + it }

    private fun hasText(text: String): Boolean = runCatching {
        rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }.getOrDefault(false)

    /** Which of the cashbook form's own refusals is on screen, so a save that never started says why in the app's words. */
    private fun refusalShown(): String = "catGone=" + hasText(S.cashCatGone) + " amount=" + hasText(S.errAmount) +
        " tooBig=" + hasText(S.errTooBig) + " openingDialog=" + has("cash_opening_yes")

    /** Waits for [tag] and answers whether it came, without throwing: the caller decides what a miss means. */
    private fun waitForTagQuietly(tag: String, ms: Long): Boolean {
        val deadline = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < deadline) {
            if (has(tag)) { settle(); return true }
            Thread.sleep(50)
        }
        return false
    }

    /** Waits until the app's own trace holds [needle] after [seq]: the save's funnel has started. */
    private fun waitForTrace(seq: Long, needle: String, ms: Long): Boolean {
        val deadline = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < deadline) {
            if (traceAfter(seq).any { it.contains(needle) }) return true
            Thread.sleep(100)
        }
        return false
    }
}
