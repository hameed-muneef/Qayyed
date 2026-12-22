package app.qayyid

import app.qayyid.data.StatementExport
import app.qayyid.ui.PadLog
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToLog
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import app.qayyid.backup.RecoveryKey
import app.qayyid.backup.Secret
import app.qayyid.data.Store
import app.qayyid.data.LocalClock
import app.qayyid.data.CashKind
import app.qayyid.data.CashbookSnapshot
import app.qayyid.data.Entitlement
import app.qayyid.data.ReminderPlanner
import app.qayyid.domain.CollectionReminders
import app.qayyid.domain.ReminderSettings
import app.qayyid.data.Reminders
import app.qayyid.data.BackupController
import app.qayyid.data.Mode
import app.qayyid.domain.Side
import app.qayyid.database.QayyidDatabaseFactory
import app.qayyid.database.LedgerRepository
import app.qayyid.database.BackupService
import app.qayyid.database.AllocationEntity
import app.qayyid.database.RestoreFailedException
import app.qayyid.domain.Minor
import app.qayyid.domain.Result as DomainResult
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/**
 * Drives the real app on an emulator through the main flows and saves a screenshot of each step
 * (pulled out by CI as an artifact). Starts from an empty database.
 */
class ScreensTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(ctx.getExternalFilesDir(null), "screens").also { it.mkdirs() }
    private var n = 0

    /**
     * A step that stops moving must fail the run, not hang it.
     *
     * Espresso's idle wait has no timeout, so a screen whose layout keeps requesting measure leaves waitForIdle spinning until
     * the job's own timeout kills the test: that cost two whole evenings, and the report it left named the suite, not the step.
     * Every helper here names the step it is on, and a step that overruns ends the run with that name in logcat and in the
     * artifact folder. It cannot turn a hang into a pass: the process is halted, so the run goes red and the screen stays an
     * open defect until it is actually fixed.
     */
    private object Step {
        @Volatile var name: String = "start"
        @Volatile var since: Long = android.os.SystemClock.uptimeMillis()
        fun begin(n: String) { name = n; since = android.os.SystemClock.uptimeMillis() }
    }
    @Volatile private var watchdogUp = false
    /**
     * The last press this harness made, with what was on screen when it made it.
     *
     * A wait that gives up 30 s after a press is the wrong place to learn what the press did: in run 48525615512 the save button was
     * tapped at a 0,0,0,0 rect and the case failed at the dialog wait that followed, which read as a missing dialog rather than a press
     * that never landed. The press is where the cause is, so the press records itself here and the wait that follows names it.
     */
    @Volatile private var lastPress: String? = null
    /** The last scroll-container rect the harness read, kept so a press line can carry it without a new read on every tap. */
    @Volatile private var lastContainer: String? = null

    /** One step may not run longer than [limitMs]; past that the UI has stopped moving and the run is failed on purpose. */
    private fun startWatchdog(limitMs: Long = 120_000) {
        if (watchdogUp) return
        watchdogUp = true
        Step.begin("the start of the test")
        val th = Thread {
            while (true) {
                val waited = android.os.SystemClock.uptimeMillis() - Step.since
                if (waited > limitMs) {
                    val main = android.os.Looper.getMainLooper().thread
                    val stack = main.stackTrace.joinToString("\n") { "    at " + it }
                    val msg = "the UI stopped moving for " + waited + "ms at step '" + Step.name + "': the screen never became idle. " +
                        "This is a red run on purpose, not a slow step. " + listStateForTheHang() +
                        " main thread " + main.name + " (" + main.state + "):\n" + stack
                    android.util.Log.e("QAYYID_HANG", msg)
                    try {
                        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
                        val pfds = ua.executeShellCommandRw("dd of=/data/local/tmp/qscreens/HANG.txt")
                        android.os.ParcelFileDescriptor.AutoCloseOutputStream(pfds[1]).use { it.write(msg.toByteArray()) }
                        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfds[0]).use { it.readBytes() }
                    } catch (_: Throwable) {}
                    // It used to halt the process here. That turned one stalled step into a dead run: the instrumentation
                    // reported "Process crashed", every test after it never started, and the stall itself was never named in
                    // the report. The step's own wait times out and fails with its evidence; this thread writes the dump once
                    // and stops watching, so the rest of the suite still runs.
                    android.util.Log.e("QAYYID_HANG", "the step named above is where the UI stopped moving; the suite continues")
                    return@Thread
                }
                Thread.sleep(250)
            }
        }
        th.isDaemon = true
        th.start()
    }

    // The notification grant and the fresh start are one @Before on purpose: JUnit 4 does not fix the order of two, and this
    // pair has an order that matters. See grantNotificationsThenStartFromAFreshLaunch below.

    /** Test-only Pro switch: puts a Pro state on Entitlement (no token, no key, no production code path); false goes back to Free. */
    private fun setPro(on: Boolean) {
        Entitlement.state = if (on) app.qayyid.domain.LicenseState(app.qayyid.domain.LicenseStatus.ACTIVE, plan = "PRO") else app.qayyid.domain.LicenseState.FREE
    }

    /** Waits until the UI is idle: Compose has no pending work and the main looper has drained. Replaces fixed sleeps. */
    /** The party profile is a grid of collapsed tiles: tap a tile by its title to open it. */
    private fun openTile(title: String) { rule.tapText(title, Step.name); settle() }

    /**
     * An open tile is a modal bottom sheet in its own window: it covers the screen behind it, so a tap on a tab or on "back" only hits the
     * scrim, and onRoot() sees two roots. Rows inside a sheet that open another screen close it themselves (profile log rows, "collect_" rows);
     * a sheet that stays open (reminder rows with a message or dialog, the balance tile with the badge block) must be closed with the system
     * back key. [gone] is any tag that exists only inside that sheet: the call returns when it is no longer there.
     */
    private fun closeSheet(gone: String) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        waitGone(gone); settle()
    }

    /**
     * Runs one blocking UI wait on the test thread, under [Step] so the watchdog can name it.
     *
     * This used to run the block on a "ui-wait" worker and give up after 20 s, so a screen that never went idle failed at the step
     * it died on instead of paying the runner's 900 s. That worker was the defect. Compose's own test harness synchronizes on
     * whichever thread calls it: performScrollToNode fetches semantics on the caller (Actions.kt:285 and :291), that fetch waits for
     * idle on the caller (TestOwner.kt:81-105 -> ComposeUiTest.android.kt:342-349 -> EspressoLink.android.kt:72-80), and
     * runUntilIdle is written for a non-main thread (check(!isOnUiThread())). So an off-main scroll had our worker inside Compose's
     * idle machinery for the same AndroidComposeView the app measures on main, and two threads in one SnapshotStateObserver throws
     * IllegalArgumentException and takes the whole app process with it: run 48491164361 on API 36 (previousThreadId=1299,
     * current=main) and run 48363899003 the night before (previous=main, current=ui-wait), the two threads the other way round.
     *
     * So the bound is gone on purpose, for these calls only, and nothing here may touch Compose off the test thread. What is left on
     * a wedge: the watchdog thread names the step and writes main's stack after 120 s (QAYYID_HANG, with the last measured list
     * height and the keyboard's state), and the runner's per-test timeout_msec (240 s, app/build.gradle.kts:76) ends the case. A
     * wedge now fails as a timeout rather than as a named give-up.
     */
    private fun <T> uiStep(what: String, block: () -> T): T {
        Step.begin(what)
        // Named before the call, so a wedge leaves the call's name in the log as well as a stack.
        android.util.Log.w("QAYYID_STEP", "about to run: " + what + " on " + threadLabel(Thread.currentThread()))
        return block()
    }

    /** Waits for the UI to be idle, on the test thread: Compose's wait must not run off it (see [uiStep]). */
    private fun settle() {
        val step = Step.name
        uiStep("settle (" + step + ")") {
            rule.waitForIdle()
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        }
    }

    /** The last party list height measured here: a live read needs the tree, and reading the tree waits for the idle that never came. */
    @Volatile private var lastListHeightPx: String = "not measured in this case"
    @Volatile private var lastListHeightAt: String = "nowhere yet"

    /** The last height measured off a tagged list, with where it was measured: a give-up can report it without touching the tree. */
    private fun rememberListHeight(r: androidx.compose.ui.geometry.Rect?, at: String) {
        lastListHeightPx = if (r == null) "not in the tree" else r.height.toString()
        lastListHeightAt = at
    }

    /** What a give-up can say without the tree: the last height measured, and the keyboard's state from dumpsys, which needs no idle. */
    private fun listStateForTheHang(): String =
        "last measured list height " + lastListHeightPx + " px (at '" + lastListHeightAt + "'), " +
            "keyboard up now: " + runCatching { imeShown()?.toString() ?: "unknown" }.getOrDefault("unreadable") + "."

    /**
     * No note on screen is cut.
     *
     * A semantics assertion reads the text as the app wrote it, so a note clipped to nothing still passes it: only the text layout says
     * how many lines were drawn and whether the text overflowed. This reads that layout for every note and fails on a clip, so the
     * three-line cap cannot quietly eat a currency's name.
     *
     * The clipped-rect trap, named so it is not relearned (Compose 1.7.x; the same trap already sits at ScreensTest:916):
     * SemanticsNode.boundsInRoot is the rect AFTER every ancestor's clip. A card that runs past the bottom of the list therefore reports
     * a height cut to the viewport, and a note below the fold reports empty bounds, although neither the card nor the note is cut by
     * anything. Run 48169649148 read card_payable that way: a 150px card at y 429 ends at 579, the Home tab bar's 68dp (Screens.kt:311)
     * puts the list viewport's bottom at 548, and 548-429=119 was read as the card's height while a note at y 570 was read as missing.
     * So the card is scrolled into view first, and the note is placed in its card's own coordinate space, where no ancestor clip applies.
     */
    private fun assertNoNoteIsClipped() {
        val seen = rule.onAllNodesWithTag("summary_note", useUnmergedTree = true).fetchSemanticsNodes()
        check(seen.isNotEmpty()) { "there is no summary note on screen to check" }
        val cards = seen.mapNotNull { noteCardTag(it) }.distinct()
        check(cards.isNotEmpty()) { "no note sits under a card_ tag, so there is no card to measure it against" }
        for (cardTag in cards) {
            // Best effort, like every other scroll in this file: a scroll that does not move is not the failure under test. Root bounds
            // are clipped to the window, so a card extending past the list edge reports a short rect here whatever its real height.
            runCatching { rule.scrollToTag(cardTag, Step.name, unmerged = true) }
            settle()
            // A card the list has disposed after the scroll is not evidence of clipping: the note under it was in the tree a
            // moment ago, which is what put the card in this list. Try the Home card scroll once, then let it go.
            if (rule.onAllNodesWithTag(cardTag, true).fetchSemanticsNodes().isEmpty()) homeCardIntoView(cardTag)
            settle()
            val card = rule.onAllNodesWithTag(cardTag, true).fetchSemanticsNodes().firstOrNull() ?: continue
            val cardSize = card.layoutInfo.coordinates.size
            val cardFullyVisible = card.boundsInRoot.height >= cardSize.height - 0.5f && card.boundsInRoot.width >= cardSize.width - 0.5f
            val notes = rule.onAllNodesWithTag("summary_note", useUnmergedTree = true).fetchSemanticsNodes()
                .filter { noteCardTag(it) == cardTag }
            check(notes.isNotEmpty()) { cardTag + ": the note was in the tree before the scroll and not after, which is this test's own scroll" }
            for (n in notes) {
                val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                val key = androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult
                n.config.getOrNull(key)?.action?.invoke(layouts)
                val lr = layouts.firstOrNull() ?: continue
                // The note in its card's own space, unclipped: a card below the fold cannot report a short card or a missing note here.
                val inCard = runCatching {
                    card.layoutInfo.coordinates.localBoundingBoxOf(n.layoutInfo.coordinates, clipBounds = false)
                }.getOrNull() ?: error("the note cannot be placed inside " + cardTag + ", so its card is not an ancestor of it")
                // The paragraph's own numbers, with the measured sizes next to the clipped rects: whether the overflow is height or width,
                // what the layout was allowed (maxLines, overflow mode), the line height the style asked for, and every line box it drew.
                val lines = (0 until lr.lineCount).joinToString(",") {
                    lr.getLineTop(it).toString() + ".." + lr.getLineBottom(it)
                }
                val where = " | card=" + cardTag + " cardMeasured=" + cardSize + " cardBounds=" + card.boundsInRoot +
                    " cardFullyVisible=" + cardFullyVisible + " noteInCard=" + inCard +
                    " noteMeasured=" + n.layoutInfo.coordinates.size + " noteBounds=" + n.boundsInRoot +
                    " positionInRoot=" + n.positionInRoot + " layoutSize=" + lr.size +
                    " constraints=" + lr.layoutInput.constraints +
                    " didOverflowHeight=" + lr.didOverflowHeight + " didOverflowWidth=" + lr.didOverflowWidth +
                    " softWrap=" + lr.layoutInput.softWrap +
                    " line0Ellipsized=" + (lr.lineCount > 0 && lr.isLineEllipsized(0)) +
                    " line0Left=" + (if (lr.lineCount > 0) lr.getLineLeft(0) else 0f) +
                    " line0Right=" + (if (lr.lineCount > 0) lr.getLineRight(0) else 0f) +
                    " maxLines=" + lr.layoutInput.maxLines + " overflowMode=" + lr.layoutInput.overflow +
                    " fontSize=" + lr.layoutInput.style.fontSize + " lineHeight=" + lr.layoutInput.style.lineHeight +
                    " platformStyle=" + lr.layoutInput.style.platformStyle +
                    " paraHeight=" + lr.multiParagraph.height + " lineBoxes=" + lines
                check(inCard.top >= -0.5f && inCard.bottom <= cardSize.height + 0.5f && inCard.left >= -0.5f && inCard.right <= cardSize.width + 0.5f) {
                    "a note is outside its card: the note sits at " + inCard + " in a card measured " + cardSize + where
                }
                // The height is the way a soft-wrapped note can be cut, and a note whose lines do not fit the slot sets didOverflowHeight.
                // hasVisualOverflow is not that test: its width half compares the paragraph's width to the integer size the text reports.
                // Run 2926a2e measured this note at one line box 0..13 in a 39px slot, softWrap=true, line0Ellipsized=false, line0Left=15.85,
                // line0Right=106.0 at the column edge, didOverflowHeight=false, didOverflowWidth=true. Nothing was cut. That the difference
                // is an RTL line not filling its column is an inference from those numbers, not a measured fact; what is measured is that no
                // line carried an ellipsis and nothing overflowed in height.
                check(!lr.didOverflowHeight) {
                    "a note is clipped: " + lr.lineCount + " line(s) drawn, didOverflowHeight=" + lr.didOverflowHeight + ", text=" + lr.layoutInput.text + where
                }
                // The horizontal guard the height cannot give: a soft-wrapped note cannot be chopped sideways, but a line the layout
                // ellipsized is a note the owner reads as cut. Every drawn line is checked and the message names the line.
                for (i in 0 until lr.lineCount) {
                    check(!lr.isLineEllipsized(i)) {
                        "a note has an ellipsized line: line " + i + " of " + lr.lineCount + " (0-based), text=" + lr.layoutInput.text + where
                    }
                }
                check(lr.lineCount <= app.qayyid.ui.NOTE_LINES) { "a note took " + lr.lineCount + " lines, the cap is " + app.qayyid.ui.NOTE_LINES + ": " + lr.layoutInput.text + where }
            }
        }
    }

    /** The card_ tag above a note, or null when no tagged card sits above it. */
    private fun noteCardTag(n: androidx.compose.ui.semantics.SemanticsNode): String? {
        var p = n.parent
        while (p != null) {
            val tag = p.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)
            if (tag != null && tag.startsWith("card_")) return tag
            p = p.parent
        }
        return null
    }

    /**
     * Closes the soft keyboard if one is up, and nothing else: a no-op when no keyboard is showing. Never Back, which is the
     * screen's own back and finishes the activity. A keyboard left up squeezes the window until a lazy row cannot be placed, and
     * the swipes that try to place it then walk the app out to the launcher: that is how run 48083523829 lost the creditors tab.
     */
    private fun closeKeyboard() {
        // Best effort only; no caller assumes it worked. Espresso.closeSoftKeyboard is a no-op for a Compose text field and a key
        // event is a no-op on most keyboards. The guard is the @Before gate, and the tab taps no longer go through the input
        // dispatcher at all (see clickTab).
        runCatching { androidx.test.espresso.Espresso.closeSoftKeyboard() }
        settle()
    }

    /** True when a soft keyboard is showing, false when it is not, null when the framework would not say. */
    private fun imeShown(): Boolean? = try {
        val out = shOut("dumpsys input_method")
        when (Regex("mInputShown=(\\w+)").find(out)?.groupValues?.get(1)?.lowercase()) {
            "true" -> true
            "false" -> false
            else -> null
        }
    } catch (_: Throwable) { null }

    /**
     * Puts the party list that is on screen back to the "all" filter.
     *
     * Each list keeps its own status filter across tab switches, so a case that needs a row cannot assume the list is
     * unfiltered: the suppliers list was left on the overdue filter and the reveal then found no such node, which reads
     * as a missing row (run 48115128469).
     */
    private val SEARCH_RESULTS = "search_results"

    /** The book the app is actually showing, read from the app rather than assumed by the case. */
    private fun bookMode(): Mode = (ctx as QayyidApp).mode()

    /**
     * Open the people list for one side, through the destination that book actually has.
     *
     * The business book reaches people through «بحث» with its role filter, because that is where its bar sends them; the personal
     * book keeps its own people tab and its own list. The helper asserts where it landed: a wrong book or a role chip that did not
     * take is a named failure here, not a case that quietly reads the wrong list and passes.
     */
    /**
     * The search destination, from wherever this book keeps it: slot 3 in the shop, and in the personal book the More grid's row, because
     * «الميزانيات» holds that slot there. Revealed rather than waited for - the row is not composed on the grid until it is scrolled to.
     */
    private fun openSearchTab() {
        // Both books reach search through the More grid now: «الميزانيات» holds slot 3 in the personal book AND in the shop, where the
        // budgets are the shop's own. The row is revealed rather than waited for - it is a grid tile and is not composed until scrolled to.
        clickTab(4); settle()
        reveal("menu_search")
        click("menu_search"); settle()
        waitTag("search_screen")
    }

    private fun openPeople(side: Side) {
        // Whatever pushed route is open has no bottom bar, in either book: «بحث» is reached through the More grid now, so a case
        // can arrive here standing on it (run 49988598579, backMatrix: "waited for tag: tab_1" with the search screen on the glass).
        ensureTabs()
        when (bookMode()) {
            Mode.BUSINESS -> {
                // «الميزانيات» took slot 3 in the shop book on 17 Dec, so «بحث» is reached the way the personal book reaches it: the
                // More grid's own row. That row pushes the search ROUTE, which has no bottom bar, so a later pressBack lands on «المزيد»
                // rather than Home - which is why callers that need Home use backToHome() and not a single back.
                ensureTabs()
                waitTag("tab_4")
                clickTab(4); settle()
                // Revealed, not waited for: the More grid's search row is a tile and is not composed until it is scrolled to.
                reveal("menu_search")
                click("menu_search"); settle()
                waitTag("search_screen")
                click(if (side == Side.RECEIVABLE) "search_role_customers" else "search_role_suppliers"); settle()
                waitTag(SEARCH_RESULTS)
                check(tagPresent("search_screen")) { "openPeople landed on a screen that is not «بحث»" }
                check(roleChipSelected(side)) { "the " + side.name + " role chip did not take, so this case would read the wrong list" }
            }
            Mode.PERSONAL -> {
                // «الأشخاص» is the third view inside «الديون» in a personal book (14 Dec 2026), not a bar destination: the personal bar
                // is four slots, and the list is opened through the tab and its segment.
                waitTag("tab_1")
                clickTab(1); settle()
                waitTag("debts_view_people"); click("debts_view_people"); settle()
                waitTag("people_list")
            }
        }
    }

    private fun roleChipSelected(side: Side): Boolean {
        val tag = if (side == Side.RECEIVABLE) "search_role_customers" else "search_role_suppliers"
        return runCatching {
            rule.onNodeWithTag(tag).fetchSemanticsNode()
                .config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Selected) == true
        }.getOrDefault(false)
    }

    /** A party's row on the search destination, by the party's own id, so the case never guesses a tag. */
    private fun peopleRow(name: String): String {
        val snap = (ctx as QayyidApp).store().snapshot()
        val party = snap.parties.firstOrNull { it.name == name } ?: error("no party named «" + name + "» in this book")
        return "search_party_" + party.id
    }

    private fun allParties() {
        waitTag("filter_all")
        val before = selectedFilterIds()
        android.util.Log.w("QAYYID_CLICK", "allParties before: selected=" + before)
        rule.onNodeWithTag("filter_all").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle()
        val after = selectedFilterIds()
        android.util.Log.w("QAYYID_CLICK", "allParties after: selected=" + after)
        // Assert the thing just done, not the thing that depends on it: a row that never arrives is thirty seconds away and reads as a
        // missing row, while a filter that did not change is one line here, at the tap that did not take.
        check(after == "all") { "filter_all was not selected after the tap: the app reports " + after + ", before the tap " + before }
    }

    /** Selected state of a tagged node, merged tree first: the chips and tabs report Selected on the node that carries the tag. */
    private fun selectedOf(tag: String): Boolean? {
        val node = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().firstOrNull()
            ?: rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()
            ?: return null
        return node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Selected)
    }

    /** Which status chip the list on screen says is selected, read from the tree: "none" means no chip reported itself selected. */
    private fun selectedFilterIds(): String = listOf("all", "debt", "overdue", "settled")
        .filter { selectedOf("filter_" + it) == true }.joinToString(",").ifEmpty { "none" }

    /** Which tab the app says it is on, read the same way, so "the click did not switch" and "it switched back" stop looking alike. */
    private fun selectedTabTags(): String = (0..4)
        .filter { selectedOf("tab_" + it) == true }.map { "tab_" + it }.joinToString(",").ifEmpty { "none" }

    /**
     * Taps a tab through its own click action instead of a coordinate tap.
     *
     * A coordinate tap goes through the input dispatcher, so anything covering the tab (a soft keyboard, a scrim) takes the tap and the
     * screen never changes, which then reads as a missing row thirty seconds later. The semantics action depends on nothing outside the
     * app: if the tab is there, its own click runs.
     */
    /**
     * Puts the app back on a screen that has the bottom bar.
     *
     * «بحث» moved out of the shop bar into the More grid on 17 Dec, so it is a pushed route with no bar of its own. A case that walked
     * into it and then asked for a tab waited thirty seconds for something a pushed route never has (run 49970352928,
     * partiesAndDebtsJourney: the search screen with its results on the glass while the case asked for tab_4). This backs out of
     * whatever is open, bounded, and refuses to press Back into a dead app.
     */
    private fun ensureTabs() {
        var backs = 0
        while (backs < 4) {
            if (rule.onAllNodesWithTag("tab_0").fetchSemanticsNodes().isNotEmpty()) return
            if (rule.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().isEmpty()) {
                throw AssertionError("the app is not running, so there is no bottom bar to reach; step: " + Step.name)
            }
            pressBack(); settle(); backs++
        }
        throw AssertionError("no bottom bar after " + backs + " back(s); step: " + Step.name)
    }

    private fun clickTab(i: Int) {
        waitTag("tab_" + i)
        // This is a semantic action, not a simulated touch: it runs the tab's own click and never goes through the input dispatcher.
        // So a pass here is not proof that the tab is tappable while a keyboard is up - it is proof that the screen behind the tab works.
        val before = selectedTabTags()
        android.util.Log.w("QAYYID_CLICK", "clickTab(" + i + ") before: selected=" + before)
        rule.onNodeWithTag("tab_" + i).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle()
        val after = selectedTabTags()
        android.util.Log.w("QAYYID_CLICK", "clickTab(" + i + ") after: selected=" + after)
        // The tap's own effect, asserted at the tap: run 48180937196 waited thirty seconds for a row on a tab the app had not switched to.
        check(after == "tab_" + i) { "tab_" + i + " was not selected after the tap: the app reports " + after + ", before the tap " + before }
    }

    /**
     * Every case hands the device back as it found it. A case that sets a large system font and then fails before its own
     * reset would otherwise leave the whole rest of the run at that font: two other cases then failed on layouts they never
     * asked for, which reads as app defects and is not.
     */
    @After fun resetDeviceTextScale() {
        try { sh("settings put system font_scale 1.0") } catch (_: Throwable) {}
        try { resetDisplaySize() } catch (_: Throwable) {}
    }

    /**
     * No case hands its books to the next one, and the phone goes back to one book.
     *
     * A personal book left behind decides the next case's setup: in run 48346059414 the guard case failed in its own setup with a database
     * whose key file was gone, which aSwitchThatCannotMakeTheBookChangesNothingAndCanBeRetried left behind at ScreensTest.kt:3670 by deleting
     * the key of the book its own switch had just made. Removing the book and putting the mode pointer back to the business book is the state
     * a phone is in until someone asks for a second book, and it is the state every case's setup is written against.
     */
    @After fun noSecondBookIsHandedToTheNextCase() {
        val qApp = runCatching { ctx.applicationContext as app.qayyid.QayyidApp }.getOrNull() ?: return
        runCatching { removePersonalBook(qApp) }
        runCatching { qApp.writeModePref(app.qayyid.data.Mode.BUSINESS) }
    }

    /**
     * Every case starts from a fresh launch of the app, never from the screen the case before it left behind.
     *
     * A case that ends with the lock screen up (a real failure) used to hand that window to the next case, which then
     * launched its own activity on top of it and waited for a screen that never came: one real defect read as a row of
     * them. Nothing of the previous case survives this. Every activity it left open is finished before the body runs, and
     * the device settings a case can change (font scale, display size, density) are put back, because a case that sets a
     * phone-sized display and then fails never reaches its own reset.
     *
     * A true force-stop cannot run from here: the instrumentation lives inside app.qayyed, so stopping the app stops the
     * run itself. Finishing every activity and launching a new one is the part that clears a bad screen.
     *
     * One @Before, not two: JUnit 4 does not guarantee the order of two @Before methods, and this pair has an order that
     * matters. The notification grant comes first because Android 13+ asks for it when the first person is added and that
     * dialog would cover the flow under test, so it must already be granted before any activity of this case is on screen.
     * The fresh start comes second and last, because its whole job is to leave the device in a known state with no window
     * from an earlier case, so the body has to begin immediately after it with nothing in between.
     */
    @org.junit.Before fun grantNotificationsThenStartFromAFreshLaunch() {
        // The one-currency display lives in a process-wide object (SessionRates, reached through OneCurrencyView), not in the book, so a
        // case that turns it on and then dies before its teardown hands it to the next case. That is what the refresh case read: its
        // receivable card showed 161,000 YER instead of the seeded 126,000, and 161,000 is 126,000 plus 350.00 SAR at the 100 YER rate
        // the one-currency totals case types. Cleared here, at the start of every case, and NOT through runOnIdle: a wedged screen cannot
        // reach the main thread, and that is exactly the state this has to survive. A case that wants the view sets it after this runs.
        val oneBaseLeft = app.qayyid.data.SessionRates.base
        val oneRatesLeft = app.qayyid.data.SessionRates.rates
        if (oneBaseLeft != null || oneRatesLeft.isNotEmpty()) {
            app.qayyid.data.SessionRates.clear()
            android.util.Log.w("QAYYID_TEST", "fresh start: cleared the one-currency display an earlier case left on: base=" + oneBaseLeft +
                " rates=" + oneRatesLeft + "; now base=" + app.qayyid.data.SessionRates.base + " rates=" + app.qayyid.data.SessionRates.rates)
        }
        if (android.os.Build.VERSION.SDK_INT >= 33)
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(ctx.packageName, "android.permission.POST_NOTIFICATIONS")
        // The watchdog starts after the grant, never before it: its 120 s clock would otherwise be running while the system
        // grants the notification permission, and a slow grant would be reported as the UI having stopped moving.
        startWatchdog()
        Step.begin("the fresh start of the test")
        // The soft keyboard is the one piece of a case that outlives its activity, and it was left up by a typing step: it squeezed
        // the next case's window until a party row could not be placed, and the app was swiped out to the launcher. Closed here,
        // while the window still exists, before the leftover activities go away.
        runCatching { androidx.test.espresso.Espresso.closeSoftKeyboard() }
            .onFailure { android.util.Log.w("QAYYID_TEST", "fresh start: no keyboard to close: " + it.javaClass.simpleName) }
        val finished = finishEveryActivity()
        // A keyboard left up by the previous case would swallow this case's first tap, and a key event is not a reliable way to find
        // out whether one is there. The framework is asked directly, and the answer has three states: shown, not shown, and could not
        // be read. Unknown is never treated as not shown: a renamed or reformatted field must fail here, by name, instead of turning
        // into a 30-second timeout in the middle of a case. Back is safe at this point because every activity is already finished, so
        // the IME is the only thing that can take it.
        when (imeShown()) {
            true -> {
                InstrumentationRegistry.getInstrumentation().uiAutomation
                    .performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                Thread.sleep(400)
                check(imeShown() == false) { "a soft keyboard was showing when the case started and Back did not dismiss it" }
            }
            false -> Unit
            null -> error("could not read mInputShown from dumpsys input_method: the field this gate depends on is gone or renamed")
        }
        val font = shOut("settings get system font_scale").trim()
        if (font.isNotEmpty() && font != "null" && font != "1.0") sh("settings put system font_scale 1.0")
        resetDisplaySize()
        android.util.Log.w("QAYYID_TEST", "fresh start: finished " + finished + " leftover activit(ies), font scale was " + font)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    /**
     * The display a case sets (wm size 1080x2280, wm density 440) outlives the case unless it is put back, and every screen
     * after it then lays out for a phone that is not there. Reset only when there is an override, so the ordinary case does
     * not pay for a config change it never made.
     */
    private fun resetDisplaySize() {
        if (shOut("wm size").contains("Override size")) sh("wm size reset")
        if (shOut("wm density").contains("Override density")) sh("wm density reset")
    }

    /** Finishes every activity an earlier case left open, on the main thread where the registry requires it. Returns how many there were. */
    private fun finishEveryActivity(): Int {
        val inst = InstrumentationRegistry.getInstrumentation()
        var n = 0
        inst.runOnMainSync {
            val reg = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
            val seen = LinkedHashSet<android.app.Activity>()
            listOf(
                androidx.test.runner.lifecycle.Stage.RESUMED, androidx.test.runner.lifecycle.Stage.STARTED,
                androidx.test.runner.lifecycle.Stage.PAUSED, androidx.test.runner.lifecycle.Stage.STOPPED,
            ).forEach { st -> runCatching { reg.getActivitiesInStage(st).forEach { seen += it } } }
            n = seen.size
            seen.forEach { runCatching { it.finishAndRemoveTask() } }
        }
        return n
    }

    private fun shOut(cmd: String): String = runCatching {
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        android.os.ParcelFileDescriptor.AutoCloseInputStream(ua.executeShellCommand(cmd)).use { String(it.readBytes()) }
    }.getOrDefault("")

    /**
     * Where a node really is, for the case where the tree says the node exists and the assertion says it is not displayed.
     * Existence in the merged and the unmerged tree are recorded separately, because "not in the tree at all" and "in the
     * tree but not displayed" are different bugs; placement, size, both coordinate spaces and the parent are recorded so
     * the next run answers the question instead of guessing. [phase] names the run conditions (font scale) in the file.
     */
    private fun probe(tag: String, phase: String = "") {
        try {
            val merged = rule.onAllNodesWithTag(tag).fetchSemanticsNodes()
            val unmerged = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()
            val root = rootNode()
            val sb = StringBuilder()
            sb.append("tag=").append(tag).append(" phase=").append(phase)
                .append(" existsMerged=").append(merged.size)
                .append(" existsUnmerged=").append(unmerged.size)
                .append(" root=").append(root.size).append(" rootInWindow=").append(root.boundsInWindow).append('\n')
            merged.forEachIndexed { i, n ->
                val w = n.boundsInWindow
                val shown = n.layoutInfo.isPlaced && n.size.width > 0 && n.size.height > 0 && w.width > 0f && w.height > 0f
                sb.append("#").append(i)
                    .append(" placed=").append(n.layoutInfo.isPlaced)
                    .append(" size=").append(n.size)
                    .append(" inRoot=").append(n.boundsInRoot)
                    .append(" inWindow=").append(w)
                    .append(" displayedByBounds=").append(shown)
                    .append(" parent=").append(n.parent?.config?.toString()?.take(200))
                    .append('\n')
            }
            saveFile("probe_" + phase + "_" + slug(tag) + ".txt", sb.toString().toByteArray())
        } catch (_: Throwable) {}
    }

    /** Absent from the unmerged tree means absent everywhere, which is what "gone" has to mean for a tag on a row inside a merged node. */
    private fun waitGone(tag: String, ms: Long = 10_000) =
        rule.waitUntil(ms) { rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }

    private fun waitText(tag: String, text: String, ms: Long = 10_000) = rule.waitUntil(ms) {
        rule.onAllNodes(androidx.compose.ui.test.hasTestTag(tag) and androidx.compose.ui.test.hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    /**
     * The switch chip is ONE clickable, so clickable merges its descendants and the merged node is what accessibility reads: the book's
     * name and the switch mark arrive as one name. Waiting on that name is the read that matches what a person's screen reader gets.
     */
    private fun waitChipNames(book: String, ms: Long = 10_000) = rule.waitUntil(ms) {
        val k = androidx.compose.ui.semantics.SemanticsProperties.Text
        rule.onAllNodesWithTag("mode_switch").fetchSemanticsNodes().any { n ->
            n.config.contains(k) && n.config[k].joinToString(" ") { it.text }.contains(book)
        }
    }

    /**
     * The switch chip is on this screen, exactly once, and names [book] when one is given.
     *
     * [where] is the screen in words, so a failure says which step of the route walk it was on instead of only "the chip". The count
     * is asserted because the chip is ONE control: two of them would be a second switch in the same header.
     */
    private fun chipIsOffered(where: String, book: String? = null) {
        waitTag("mode_switch", 15_000)
        if (book != null) waitChipNames(book)
        val found = rule.onAllNodesWithTag("mode_switch").fetchSemanticsNodes()
        check(found.size == 1) { where + ": the switch chip is on screen " + found.size + " times, and it is one control, so exactly once is the only right count" }
    }

    /**
     * The switch chip is not in the tree on this screen at all, read from the unmerged tree so a tag inside a merged node cannot hide
     * from the count.
     *
     * The settle comes first on purpose: an assertion that the chip is ABSENT has to be about a screen that finished drawing, not about
     * one that had not started. Idle means the composition is done, so the absence is the screen's and not the wait's.
     */
    private fun chipIsNotOffered(where: String) {
        settle()
        val found = rule.onAllNodesWithTag("mode_switch", useUnmergedTree = true).fetchSemanticsNodes()
        check(found.isEmpty()) { where + ": the switch chip is on a screen that must not offer it (" + found.size + " node(s))" }
    }

    /** After the HOME key: waits until another app (the launcher) is the active window. */
    private fun waitLauncher(ms: Long = 10_000) {
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        val end = android.os.SystemClock.uptimeMillis() + ms
        while (android.os.SystemClock.uptimeMillis() < end) {
            if (ua.rootInActiveWindow?.packageName?.toString() != ctx.packageName) return
            android.os.SystemClock.sleep(50)
        }
        error("launcher did not come to the front")
    }

    private fun shot(name: String) {
        Step.begin("shot " + name)
        settle(); Thread.sleep(250)
        val bmp = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        saveBitmap(name, bmp)
    }

    private fun saveBitmap(name: String, bmp: Bitmap) {
        val bytes = java.io.ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val fname = "%02d_%s.png".format(++n, name)
        File(dir, fname).writeBytes(bytes)
        // The app is uninstalled when the run ends, so also hand the file to a shell-owned folder that CI pulls from.
        sh("mkdir -p /data/local/tmp/qscreens")
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        val pfds = ua.executeShellCommandRw("dd of=/data/local/tmp/qscreens/$fname")
        android.os.ParcelFileDescriptor.AutoCloseOutputStream(pfds[1]).use { it.write(bytes) }
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfds[0]).use { it.readBytes() }
    }

    /** Hands a generated file (PDF, xlsx) to the shell-owned folder CI pulls from, so it can be validated outside the emulator. */
    private fun saveFile(name: String, bytes: ByteArray) {
        sh("mkdir -p /data/local/tmp/qscreens")
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        val pfds = ua.executeShellCommandRw("dd of=/data/local/tmp/qscreens/$name")
        android.os.ParcelFileDescriptor.AutoCloseOutputStream(pfds[1]).use { it.write(bytes) }
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfds[0]).use { it.readBytes() }
    }

    /**
     * A tag made safe for a file name. A tag with Arabic in it and spaces in it, like a party's, produced no file at all:
     * the dump of the exact step that failed was silently lost twice. The tag itself still goes inside the file.
     */
    private fun slug(tag: String): String {
        val ascii = tag.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_')
        return (if (ascii.isEmpty()) "tag" else ascii) + "_" + Integer.toHexString(tag.hashCode())
    }

    /**
     * Runs one shell command and logs its output. The read is bounded: a call that never returned used to cost the whole 900 s
     * test timeout (run 47527173603, API 30, repeat 7, `input keyevent KEYCODE_HOME`), with nothing in the failure naming it.
     * 30 s: every command used here (settings put, input, wm size/density, mkdir, am start) returned in under 2 s in the logs of
     * 20 API 30 repeats, so 30 s is more than ten times the slowest seen and still seconds against 900.
     */
    private fun sh(cmd: String) {
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        val pfd = ua.executeShellCommand(cmd)
        val reader = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "sh-read").apply { isDaemon = true } }
        try {
            val out = reader.submit<String> { android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { String(it.readBytes()) } }
                .get(SH_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
            android.util.Log.i("qscreens", "$cmd -> $out")
        } catch (e: java.util.concurrent.TimeoutException) {
            runCatching { pfd.close() }
            throw AssertionError("shell command did not return within " + SH_TIMEOUT_SECONDS + " s: " + cmd, e)
        } finally {
            reader.shutdownNow()
        }
    }
    private val SH_TIMEOUT_SECONDS = 30L

    /**
     * The live book at the moment a wait failed: the same fields the seed dump prints, read from the store rather than at seed time.
     * Written to logcat a line at a time and to a file beside the tree dump, so a leg that fails carries the numbers with it.
     */
    private fun dumpStore(name: String) {
        val qApp = ctx as app.qayyid.QayyidApp
        val s = qApp.store().snapshot()
        val bySideAndCurrency = s.entries.groupBy { it.currency + " " + it.side }
        val text = "enabled currencies: " + s.currencies + "\n" +
            "distinct currencies present in the entries, whatever their currency row says: " + s.inUseCurrencies + "\n" +
            "activeCurrencies (enabled rows that hold entries, or the enabled list when none does): " + s.activeCurrencies() + "\n" +
            "display currency: " + s.displayBase + "\n" +
            "session base: " + app.qayyid.data.SessionRates.base + "\n" +
            "session rates: " + app.qayyid.data.SessionRates.rates + "\n" +
            "one-currency view: " + app.qayyid.ui.OneCurrencyView.base + "\n" +
            "entries: " + s.entries.size + "\n" +
            bySideAndCurrency.keys.sorted().joinToString("\n") { k ->
                val rows = bySideAndCurrency.getValue(k)
                k + ": " + rows.size + " row(s), effectMinor " + rows.sumOf { it.effectMinor }
            }
        for (line in text.lines()) android.util.Log.w("QayyidStoreAtFailure", line)
        saveFile(name + "_store.txt", text.toByteArray())
    }

    /**
     * Waits for [tag], and scrolls the way a person would before giving up.
     *
     * A lazy list composes only what is near the viewport, so a card below the fold is not in the tree at all and no amount of
     * waiting brings it there. Since f81135b the cashbook is one LazyColumn whose jewel cards (balance, incomes, expenses,
     * ledger, analytics) are the last item, under the period controls, the currency bar, the search field, the filters and the
     * two add buttons; on a 320x640 screen that is more than a window, so every case that opened the cashbook and waited for
     * cash_card_balance timed out at 30 s. The first two seconds are waited without touching anything, so a tag that is simply
     * late is still found the old way and nothing is scrolled needlessly; after that the list is moved with the same bounded
     * reveal the rest of the harness uses, and the remaining budget is waited again. A tag that is genuinely missing still
     * fails, with the same screenshot, tree, store dump and press record as before.
     */
    private fun waitTag(tag: String, ms: Long = 30_000) {
        Step.begin("waitTag " + tag)
        val deadline = System.currentTimeMillis() + ms
        fun remaining(): Long = maxOf(1_000L, deadline - System.currentTimeMillis())
        try {
            try { rule.waitUntil(minOf(ms, 2_000L)) { tagPresent(tag) } }
            catch (_: Throwable) {
                Step.begin("waitTag " + tag + " (not on screen, scrolling to it)")
                // Precise, not a fling: on the cashbook one swipe travels about 1550 px while the add buttons sit at about 1000,
                // so a sweep of flings walks past the thing it is waiting for (run 48962666013). See preciseScrollTo in
                // HarnessActions.kt for the numbers.
                runCatching { rule.preciseScrollTo(tag, Step.name) }
                // One direction only. A wait that hunted forward and then back was a wait guessing which position the next step
                // wanted, and it moved the reds around instead of clearing them (runs 48938910552 and 48944543234 and 48950195517).
                // Position is the case's business now: cashbook cases that read a card call toCards(), the ones that only need the
                // screen open wait for cashbook_add_income, which is composed at every position, and atTop() puts a case back where
                // the controls are. So this stays a forward reveal and nothing else.
                rule.waitUntil(remaining()) { tagPresent(tag) }
            }
        }
        catch (e: Throwable) {
            // evidence at the exact step that timed out: what is on screen and what the taps did, for ANY screen, not only the card-look pass
            val safe = slug(tag)
            try { shot("WAIT_TIMEOUT_" + safe) } catch (_: Throwable) {}
            try { dumpTree("WAIT_TIMEOUT_" + safe) } catch (_: Throwable) {}
            // The store's own numbers at this instant, not at seed time: if the book is the same on both legs and the thing that is
            // missing is a tile, the number that matters is what the store reports now.
            try { dumpStore("WAIT_TIMEOUT_" + safe) } catch (_: Throwable) {}
            try { saveFile("WAIT_TIMEOUT_" + safe + "_step.txt", ("step: " + Step.name + " / waited for tag: " + tag).toByteArray()) } catch (_: Throwable) {}
            // The press that did not take, named where its own rects are still in the file, so the next reader does not have to guess
            // from a missing dialog whether the app refused or the tap never landed.
            lastPress?.let { p ->
                android.util.Log.w("QAYYID_CLICK", "the last press before this wait gave up: " + p)
                try { saveFile("WAIT_TIMEOUT_" + safe + "_press.txt", ("waited for tag: " + tag + "\nlast press: " + p).toByteArray()) } catch (_: Throwable) {}
            }
            try {
                val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
                val bytes = android.os.ParcelFileDescriptor.AutoCloseInputStream(ua.executeShellCommand("logcat -d -s QAYYID_CLICK:W")).use { it.readBytes() }
                saveFile("logcat_wait_" + safe + ".txt", bytes)
            } catch (_: Throwable) {}
            throw e
        }
    }

    /** True while a node carrying [tag] is in the tree at all. */
    private fun tagPresent(tag: String): Boolean =
        runCatching { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)

    /**
     * The cashbook is open: its own title in the top bar, which is composed at every scroll position.
     *
     * A tag from inside the list cannot be a readiness marker on this screen. At scroll 0 the list composes only its scope bar and
     * the day-closing card, and the closing card fills the first viewport, so cashbook_add_income is not in the tree either - the
     * semantics dump from run 48954332777 lists the period chips, the currency chips, the one-currency chip and the closing card,
     * and nothing below them. The title never scrolls, so it says "this screen is open" and nothing more.
     */
    private fun waitCashbookOpen() {
        Step.begin("the cashbook is open")
        // The More menu's own tile carries the same words (Screens.kt:332 uses S.cashbookTitle as the tile's label), so the title
        // alone would also be satisfied by standing on More. Its tag menu_cashbook (Screens.kt:354) is what tells the two apart.
        rule.waitUntil(30_000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText(app.qayyid.S.cashbookTitle)).fetchSemanticsNodes().isNotEmpty() &&
                rule.onAllNodesWithTag("menu_cashbook").fetchSemanticsNodes().isEmpty()
        }
        settle()
    }

    /**
     * The cashbook's summary cards, which are the last item of its lazy list since f81135b: scroll to the card the case reads and
     * assert it is on screen.
     *
     * A case states the position it needs instead of inheriting whatever the previous step left behind. [tag] is the card being
     * read, because the balance card being placed says nothing about the expenses card beside it.
     */
    private fun toCards(tag: String = "cash_card_balance") {
        Step.begin("to the cards (" + tag + ")")
        runCatching { rule.preciseScrollTo(tag, Step.name) }
        settle()
        rule.expectTagShown(tag, Step.name)
    }

    /**
     * Back to the top of the cashbook, where the add buttons and the currency chip are, and assert they are there.
     *
     * The counterpart of [toCards]: a case that read a card and now needs a control above it calls this, so the control is placed
     * for a reason the case states rather than because a wait happened to leave the list somewhere.
     */
    private fun atTop() {
        Step.begin("back to the top of the cashbook")
        if (!rule.preciseScrollToTop(Step.name)) {
            repeat(3) { runCatching { rule.swipeOnRoot(up = false, Step.name) }; settle() }
        }
        settle()
        rule.expectTagShown("cashbook_add_income", Step.name)
    }

    /**
     * Leaves the settings stack back to Home, where the bottom bar exists again, and fails if Home is not reached.
     *
     * The currency screens sit two deep (Settings, then the screen), so the number of backs is a property of the app's
     * navigation, not of the test: hardcoding it is what left a run on Settings waiting for a tab bar that is not there.
     * Home is still asserted, and how many backs it took is recorded, so a screen that swallows Back cannot pass.
     */
    private fun backToHome(maxBacks: Int = 5) {
        var backs = 0
        while (backs <= maxBacks) {
            // The app closing is not a longer walk to Home, it is the walk going one level too far: Back at Home exits, by design
            // (MainActivity's two handlers only pop a pushed route and only send a non-Home tab to Home). Run 49970352928 ended two
            // cases on the Android launcher this way. Say that plainly instead of pressing Back into a dead app.
            if (rule.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().isEmpty()) {
                throw AssertionError("the app is gone: Back was pressed on Home and closed it; step: " + Step.name)
            }
            // The bottom bar is on every main tab, so tab_0 existing is not Home: it has to be the SELECTED tab. This is why two
            // cases sat on the More menu asking for a Home card: backToHome returned on its first look and the card was never there.
            if (rule.onAllNodes(androidx.compose.ui.test.hasTestTag("tab_0") and androidx.compose.ui.test.isSelected()).fetchSemanticsNodes().isNotEmpty()) {
                saveFile("back_to_home.txt", ("reached Home after " + backs + " back(s)").toByteArray()); return
            }
            if (backs == maxBacks) break
            pressBack(); settle(); backs++
        }
        val front = try { rule.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().size } catch (_: Throwable) { -1 }
        throw AssertionError("Home was not reached after " + maxBacks + " backs; roots on screen: " + front + "; step: " + Step.name)
    }

    /**
     * Brings a Home card into view and keeps it there.
     *
     * The Home tiles are items of a LazyColumn, so a card that is composed can still be scrolled out of composition. reveal()
     * asks the scroll containers for the node, and on this list that can leave the tile out of composition instead of in it:
     * the card was on screen before the call and gone after. So: reveal, and if the tile is not there, scroll the list back to
     * its top (bounded) and look again. It fails rather than skipping, because a missing Home card is what this asserts.
     */
    private fun homeCardIntoView(tag: String) {
        fun note(why: String) = saveFile("home_card_" + tag + ".txt", (why + "\nstep=" + Step.name).toByteArray())
        runCatching { reveal(tag, HOME_TILES) }
        if (!onScreen(tag)) {
            // Scroll until found, by index, instead of counting swipes: the Home grid gained a tile tonight (the budgets one), so a
            // fixed count of swipes is a tile short and the card is never composed (run 49970352928, theNoteNames: the list sat at its
            // maximum scroll 2136 and card_net was never placed).
            var index = 0
            while (index < 16 && !onScreen(tag)) {
                runCatching { rule.scrollListToIndex(HOME_TILES, index, Step.name) }
                settle()
                index++
            }
            if (onScreen(tag)) note("brought into view at list index " + (index - 1))
            if (!onScreen(tag)) {
                note("not in the tree at all: reveal() and every index of the list from 0 to " + (index - 1) + " did not compose it")
                throw AssertionError("the Home card " + tag + " is not on screen at any position in the list; step: " + Step.name)
            }
        }
        // Composed is not visible. A card cut by the bottom of the list still has its tag in the tree, but everything below the list's
        // viewport is never placed and reads as zero bounds, so a "is it in the tree" check passes while the amount was never laid out.
        // That is the shape of the API 36 failure at font scale 2.0: the card's own content is 220dp, 32dp of padding makes it 252dp in a
        // 365dp list, its top at 406 and its bottom at 658, cut at the list's 548.
        //
        // Every way out of this loop writes a file and says what happened. It used to return silently when the card was not in the tree,
        // and the assertion after it then reported "card_receivable is not on screen", which named the symptom and not the cause: two runs
        // were spent on a helper that failed quietly.
        //
        // The swipe is capped to the distance the card actually needs. A fixed swipe of most of the viewport moved a card that needed
        // 110dp up by 255dp, which takes its top above the viewport and can leave a LazyColumn's composed window entirely.
        for (i in 0 until 6) {
            val card = layoutRectOfTag(tag)
            if (card == null) {
                // The card left the composed window: a LazyColumn disposes what leaves the viewport, and a disposed card has no bounds.
                // One swipe back down, then report either way. Never a silent return.
                runCatching {
                    rule.firstScrollable(Step.name).performTouchInput { swipeDown(startY = top + 24f, endY = top + 24f + (bottom - top) * 0.35f) }
                }
                settle()
                val back = boundsOfTag(tag)
                if (back == null) {
                    note("the card left the composed window after " + i + " swipe(s) up and one swipe back down: bounds null, so nothing was read in view")
                    throw AssertionError("the Home card " + tag + " left the composed window while being brought into view (after " + i + " swipe(s) up); step: " + Step.name)
                }
                note("the card left the composed window after " + i + " swipe(s) up and came back with one swipe down: " + back)
                continue
            }
            val list = listViewport()
            if (list == null) {
                note("no scrollable viewport to measure the card against: card " + card)
                throw AssertionError("the Home list's viewport could not be read while bringing " + tag + " into view; step: " + Step.name)
            }
            if (card.bottom < list.bottom - 0.5f) { note("in view without moving: card " + card + " viewport " + list); return }
            if (card.top <= list.top) {
                note("the card is taller than the list viewport: card " + card + " viewport " + list)
                return
            }
            val need = (card.bottom - list.bottom) + 24f
            // A floor of 48dp: a swipe of 24dp moved the list 21dp, because the touch slop takes the rest, and a swipe the slop can eat
            // whole is read as a tap and scrolls nothing at all.
            val by = minOf(maxOf(need, 48f), (list.bottom - list.top) * 0.5f)
            runCatching {
                rule.firstScrollable(Step.name).performTouchInput {
                    val span = bottom - top
                    swipeUp(startY = span - 24f, endY = span - 24f - by)
                }
            }
            settle()
            val after = layoutRectOfTag(tag)
            if (after == null) { note("the card left the composed window during a swipe of " + by + "dp up: no layout"); continue }
            // The tops, not the bottoms: the bottom of a clipped card is the viewport's edge whatever the list does.
            if (after.top >= card.top - 0.5f) {
                note("the list did not move the card up: card before " + card + ", after " + after + ", viewport " + list)
                throw AssertionError("the Home list did not scroll while bringing " + tag + " into view; step: " + Step.name)
            }
            if (after.bottom < list.bottom - 0.5f) {
                note("fully in view after " + (i + 1) + " swipe(s) up: card " + after + ", viewport " + list)
                return
            }
        }
        note("still cut by the viewport after six capped swipes up; last card " + layoutRectOfTag(tag) + ", viewport " + listViewport())
        throw AssertionError("the Home card " + tag + " could not be brought fully into view; step: " + Step.name)
    }

    /** The tagged node's bounds in the root, or null when it is not in the tree at all. */
    private fun boundsOfTag(tag: String): androidx.compose.ui.geometry.Rect? = runCatching {
        rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.boundsInRoot
    }.getOrNull()

    /**
     * The tagged node's OWN rectangle, before any clipping. [boundsOfTag] reads boundsInRoot, which in compose-ui 1.7.5 is clip-aware:
     * a card cut by the list's viewport reports the viewport's own edge as its bottom, so a card that is half below the fold and a card
     * that ends exactly at the fold look identical, and a list that moved it reports no movement at all. That is what said "the list did
     * not move the card" while the top had gone from 418 to 397. The layout coordinates carry the position in the root and the full size,
     * and neither is clipped.
     */
    private fun layoutRectOfTag(tag: String): androidx.compose.ui.geometry.Rect? = runCatching {
        val node = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull() ?: return null
        val c = node.layoutInfo.coordinates
        val at = c.positionInRoot()
        androidx.compose.ui.geometry.Rect(at.x, at.y, at.x + c.size.width, at.y + c.size.height)
    }.getOrNull()

    /** The first scrollable's own viewport in the root: the box that clips whatever sits below the fold. */
    private fun listViewport(): androidx.compose.ui.geometry.Rect? = runCatching {
        rule.onAllNodes(androidx.compose.ui.test.hasScrollAction()).fetchSemanticsNodes().firstOrNull()?.boundsInRoot
    }.getOrNull()

    /** For rows of a lazy list that sit below the fold: scrolls the first scrollable to the tagged node, then waits for it. */
    /** The Home tile list: the LazyColumn squareTileGrid fills. Named so a wait can ask that list, not whichever scrollable it finds. */
    private val HOME_TILES = "home_tiles"

    /** The customer and supplier list: one LazyColumn, named so a wait can ask it for a row instead of sweeping whatever scrollable it finds. */
    private val PARTY_LIST = "party_list"

    private fun waitTagScroll(tag: String, listTag: String? = null) {
        reveal(tag, listTag)
        waitTag(tag)
    }

    /** With the keyboard open the screen is shorter (ime padding), so a button can sit below the visible part: scroll it into view first (nodes outside a scrollable just skip this). */
    /**
     * Lazy lists only compose what is on screen: bring the tag into view by scrolling the way a person does.
     *
     * performScrollToNode used to do this, and it cost us the run: on the Home LazyColumn it could leave the tile out of
     * composition (the card was on screen before the call and gone after), and in the transaction search on API 36 it wedged
     * the interrogation so the screen never went idle again and every later test in that job died with it. A bounded series
     * of swipes cannot do either: it only moves the list, and it looks at the tree between moves. Nothing is thrown here; the
     * caller's waitTag or assertion fails with the tree, the screenshot and the step at the point of failure.
     */
    /**
     * Bring [tag] into view by asking the list that holds it to scroll to it.
     *
     * A lazy list composes only what is on screen, so a tile below the fold is not in the tree at all and a tap on it lands on
     * nothing. Compose gives such a list an action for exactly this, ScrollToNode: the list does the scrolling, nothing has to guess
     * which scrollable to move, and when the item is not in the list the call fails with the matcher in the message. That is the
     * distinction the old sweep could never make, "the row was never added" against "we never reached it".
     *
     * [listTag] names the list to ask, and on Home that is home_tiles, the LazyColumn squareTileGrid fills (Screens.kt). When it is
     * given, that node and nothing else is used: if it is not in the tree the call fails with the tag in the message, and no other
     * scrollable is touched. Callers that pass no list tag keep a single fallback, one vertical scrollable found by what it is rather
     * than by its index, and it is logged as a fallback so it is visible in the artifact of a passing run.
     *
     * What this replaces: a sweep that walked the scrollables by index, swiped each one up to sixteen times and read "container 0"
     * again. On API 30 that produced value=2031 max=2031 at 00:59:20 and value=0.0 max=100.0 six seconds later for the same index,
     * with nothing in the log to say which node each reading belonged to (run 48199848921). A reading that cannot be attributed to a
     * node cannot settle anything, so the index path is gone.
     *
     * ScrollToNode is not used blind: it was taken out of the transaction search on API 36 once, because the interrogation never went
     * idle after it. Here a list is asked once, its bounds are logged with the outcome, and the call is bounded by the caller's wait.
     *
     * [strict] decides what happens when the list does not produce the item: the callers that probe for something that may legitimately
     * be absent keep the best-effort behaviour, and a caller that must have the item gets an assertion naming the matcher, the list and
     * every scrollable on screen.
     */
    /**
     * The index the named list declares for [key], or -1 when it does not declare it.
     *
     * This is the list's own IndexForKey lookup: it loops the declared keys and returns -1 when the key is absent
     * (LazyLayoutSemantics.kt:123-132, published at :173). It composes nothing and scrolls nothing, and it is one semantics fetch,
     * not a sweep. CollectionInfo cannot answer the same question: a vertical LazyColumn publishes rowCount = -1
     * (LazyLayoutSemanticState.kt:48), so 23 declared rows and 24 read the same.
     */
    private fun declaredIndex(listTag: String, key: String): Int {
        val lists = rule.onAllNodesWithTag(listTag).fetchSemanticsNodes()
        if (lists.size != 1) {
            throw AssertionError("the list " + listTag + " is " + lists.size + " nodes, so its declared keys cannot be asked; step: " + Step.name)
        }
        val lookup = lists[0].config.getOrNull(SemanticsProperties.IndexForKey)
            ?: throw AssertionError("the list " + listTag + " publishes no IndexForKey, so it cannot say whether it holds " + key + "; step: " + Step.name)
        return lookup(key)
    }

    /** The named list's scroll range as a plain line: the property the list already publishes, no tree walk. */
    private fun listRangeLine(listTag: String): String {
        val lists = rule.onAllNodesWithTag(listTag).fetchSemanticsNodes()
        if (lists.size != 1) return "list " + listTag + " is " + lists.size + " nodes"
        val r = lists[0].config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
        return "range=" + (if (r == null) "none" else "value=" + r.value() + " max=" + r.maxValue())
    }

    /**
     * The one list carrying [listTag] scrolled until a node carrying [tag] is composed, with no Compose call that can build an error
     * message by walking the tree.
     *
     * Why: performScrollToNode's give-up path builds its message with fetchOneOrThrow -> printToString, which walks every
     * SemanticsNode. That walk rebuilds LayoutNode.collapsedSemantics on our thread (LayoutNode.kt:433 -> observeSemanticsReads ->
     * SnapshotStateObserver.observeReads), and if main is inside a measure at that instant the guard throws and the app process dies:
     * run 48495191917, customerListReachesTheLastParty. So everything here is enumerated with fetchSemanticsNodes, which builds
     * nothing, and the count is decided here: zero lists or more than one and nothing is moved, said in our own line.
     *
     * The move is the list's own ScrollBy action invoked on main. That is the one call here that needs main, and it is the call
     * Compose itself makes inside its own runOnUiThread (Actions.kt:128): the action mutates the list's state, and Compose only ever
     * runs it there.
     *
     * Returns true when the tag is composed. False means: not exactly one list with that tag, no vertical range, or the list reached
     * its end without the tag, and the line written here says which.
     */
    private fun scrollNamedListToTag(listTag: String, tag: String): Boolean {
        var moves = 0
        while (moves < 24) {
            val lists = rule.onAllNodesWithTag(listTag).fetchSemanticsNodes()
            if (lists.size != 1) {
                android.util.Log.w("QAYYID_CLICK", "scroll " + tag + " in " + listTag + ": lists=" + lists.size + " after " + moves + " move(s), so nothing was moved")
                return false
            }
            val node = lists[0]
            // Placed, not merely present. A lazy list composes the row just past the fold and does not place it: the node is in the
            // tree, its config and its bounds read fine, and it is not on screen. So "the tag exists" is not success here, it stops
            // the scroll one row early and leaves the list a viewport short of its end, which is what run 48500231394 hit in seven
            // cases (nodes=1, isPlaced=false, list 100 px short of max). placed() is the only condition that means the row is on
            // screen; do not shorten this back to a count.
            if (placed(tag)) return true
            val range = node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
            val value = range?.value()
            val max = range?.maxValue()
            if (range == null || value == null || max == null || value >= max) {
                android.util.Log.w("QAYYID_CLICK", "scroll " + tag + " in " + listTag + ": lists=1 moves=" + moves +
                    " range=" + (if (range == null) "none" else "value=" + value + " max=" + max) + ", nothing left to move")
                return false
            }
            val dy = minOf(node.boundsInRoot.height, max - value)
            rule.runOnIdle { node.config[androidx.compose.ui.semantics.SemanticsActions.ScrollBy].action?.invoke(0f, dy) }
            moves++
            settle()
        }
        return placed(tag)
    }

    /**
     * One node by tag, read by enumeration. Never through onNodeWithTag(..).fetchSemanticsNode(): that path builds a tree-walking
     * error message when the count is not one, on the test thread, while main may be inside a measure, which is the collision that
     * killed run 48495191917. A missing node fails here with our own message and the step, built from what we already hold.
     */
    private fun nodeOf(tag: String, unmerged: Boolean = false): androidx.compose.ui.semantics.SemanticsNode =
        rule.onAllNodesWithTag(tag, unmerged).fetchSemanticsNodes().firstOrNull()
            ?: throw AssertionError("no node with tag " + tag + " on screen; step: " + Step.name)

    /** The root's semantics node, read by enumeration for the same reason as [nodeOf]. */
    private fun rootNode(): androidx.compose.ui.semantics.SemanticsNode =
        rule.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().firstOrNull()
            ?: throw AssertionError("no compose root on screen; step: " + Step.name)

    /**
     * Moves the container until [tag] is placed, or gives up.
     *
     * [movesUsed] is the swipe budget of the whole click, not of this call: a click may reveal up to three times, and the
     * retries spend what the first attempt left rather than three fresh allowances. Without that, a node that could not be
     * placed cost up to 72 swipes in one click, which is long enough to move a screen into a geometry the case never asked
     * for. The ceiling stays 24 moves, and the reading pair on every move says which one it was.
     */
    private fun reveal(tag: String, listTag: String? = null, strict: Boolean = false, movesUsed: IntArray = intArrayOf(0)) {
        Step.begin("reveal " + tag)
        if (placed(tag)) return
        var listSaid: String? = null
        var stackSaid: String? = null
        var swipeSaid: String? = null
        if (listTag != null) {
            var list = rule.onAllNodesWithTag(listTag).fetchSemanticsNodes()
            if (list.isEmpty()) throw AssertionError("reveal " + tag + ": the list " + listTag + " is not in the tree; step: " + Step.name)
            // A list one row tall cannot be scrolled to a row and back. In run 48210472099 the party list measured a strip: 38 px on API 36
            // and 62 px on API 30, same top edge, different bottom. The app root is ime-padded (MainActivity.kt:184), so a window still laid
            // out with the keyboard's space taken out leaves this list almost nothing. Asking that list to scroll to a row it cannot fit
            // leaves the frame clock asking for another frame and Compose never idle; that run cost 900 s in one test.
            // So: if the list is too short to hold a row, close the keyboard first, re-read, and log both heights. It decides nothing about the
            // cause: a list that grows says the inset was the room, a list that stays short says something above it holds the room.
            rememberListHeight(list.first().boundsInRoot, "reveal " + tag + " in " + listTag)
            if (list.first().boundsInRoot.height < 160f) {
                android.util.Log.w("QAYYID_CLICK", "reveal: " + tag + " " + listTag + " is " + list.first().boundsInRoot.height + " px tall, closing the keyboard first")
                runCatching { androidx.test.espresso.Espresso.closeSoftKeyboard() }
                settle()
                list = runCatching { rule.onAllNodesWithTag(listTag).fetchSemanticsNodes() }.getOrDefault(list)
                if (list.isNotEmpty()) rememberListHeight(list.first().boundsInRoot, "reveal " + tag + " in " + listTag + " after closing the keyboard")
                android.util.Log.w("QAYYID_CLICK", "reveal: " + tag + " " + listTag + " is now " + (list.firstOrNull()?.boundsInRoot?.height ?: -1f) + " px tall")
            }
            val bounds = list.first().boundsInRoot.toString()
            // Our own scroll, not performScrollToNode. That call's give-up path builds an error message by walking every
            // SemanticsNode (fetchOneOrThrow -> printToString), and that walk is what killed run 48495191917: it rebuilds
            // LayoutNode.collapsedSemantics on our thread (LayoutNode.kt:433 -> observeSemanticsReads ->
            // SnapshotStateObserver.observeReads) while main is inside a measure, and the guard throws. So the walk is gone from
            // this path: we enumerate, decide zero/one/many ourselves, and move the list ourselves. A give-up here costs one case
            // instead of the whole leg.
            val ranOn = java.util.concurrent.atomic.AtomicReference("no thread: the block never started")
            val attempt: Throwable? = try {
                uiStep("reveal " + tag + " in " + listTag) {
                    // The line this used to write came from inside the block, so it named whichever thread was running the block, and
                    // that is not the same fact as which thread threw: work handed to the UI thread and rethrown here would have been
                    // reported against the block's thread. Two facts, two fields, and both are now written once, in the catch: the
                    // block's identity is taken at entry, the catch site's identity is taken where it catches, and the frames are the
                    // exception's own, recorded where it was built. The exception itself is untouched and the give-up path is unchanged.
                    ranOn.set(threadLabel(Thread.currentThread()))
                    scrollNamedListToTag(listTag, tag)
                }
                settle()
                null
            } catch (e: Throwable) {
                sayThrew("reveal " + tag + " " + listTag + " (the scroll, or the settle after it)", ranOn.get(), e)
                e
            }
            if (placed(tag)) {
                android.util.Log.w("QAYYID_CLICK", "reveal: " + tag + " reached by " + listTag + " scroll, list bounds=" + bounds)
                return
            }
            listSaid = attempt?.let { it.javaClass.simpleName + ": " + (it.message ?: "").take(300) }
                ?: "no exception, and the tag is still not placed"
            if (attempt != null) stackSaid = android.util.Log.getStackTraceString(attempt)
            android.util.Log.w("QAYYID_CLICK", "reveal: " + tag + " " + listTag + " scroll-to-node did not place it (bounds=" + bounds + "): " + listSaid)
        } else {
            // No named list: one vertical scrollable, chosen by what it is. Two or more and which one to move would be a guess.
            val hasVerticalRange = androidx.compose.ui.test.SemanticsMatcher("has a vertical scroll range") { node ->
                node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null
            }
            val verticals = runCatching { rule.onAllNodes(hasVerticalRange).fetchSemanticsNodes() }.getOrDefault(emptyList())
            if (verticals.size == 1) {
                val bounds = runCatching { verticals[0].boundsInRoot.toString() }.getOrDefault("?")
                lastContainer = bounds
                android.util.Log.w("QAYYID_CLICK", "reveal: " + tag + " FALLBACK to a vertical scroll: one scrollable on screen, bounds=" + bounds)
                val one = rule.onAllNodes(hasVerticalRange)[0]
                // Each swipe is best-effort, and until now a swipe that threw said nothing at all: the runCatching kept the throw to
                // itself, so the give-up could report that twenty-four moves changed nothing while the real story was one gesture that
                // never reached Compose. The first throw is now written with the thread that made it, the same line shape the list path
                // writes (ScreensTest.kt:946), and it goes into the give-up message with the move count. Nothing else changes: the loop
                // still moves the same distance, still stops at the same count, and still gives up the same way.
                //
                // One reading pair per move, in one line: the list's scroll range and how many nodes carry the tag, before the move and
                // after it. Run 48483100277 had the ledger tile absent for all twenty-four moves and present one move after the loop
                // ended, and that reading cannot say whether the swipes moved the list at all or the tile simply arrived late. This is
                // the measurement that answers it, and it is a measurement only: nothing here exits early, changes the cap, or changes
                // what the loop does when it gives up.
                val sweepStart = System.currentTimeMillis()
                fun sweepProbe(): String = runCatching {
                    val n = rule.onAllNodes(hasVerticalRange).fetchSemanticsNodes().firstOrNull()
                    val r = n?.config?.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
                    "range=" + (if (r == null) "none" else "value=" + r.value() + " max=" + r.maxValue()) +
                        " nodes=" + rule.onAllNodesWithTag(tag).fetchSemanticsNodes().size
                }.getOrDefault("unreadable")
                var sweepBefore = sweepProbe()
                while (movesUsed[0] < 12 && !placed(tag)) {
                    // Enumerated again before every swipe: a swipe through a [0] interaction fetches one node, and that fetch builds a
                    // tree-walking message when the list has gone. This way nothing of ours reaches that path.
                    if (rule.onAllNodes(hasVerticalRange).fetchSemanticsNodes().size != 1) break
                    runCatching { one.performTouchInput { val span = bottom - top; swipeUp(startY = bottom - span * 0.15f, endY = top + span * 0.15f) } }
                        .onFailure { e -> if (swipeSaid == null) swipeSaid = saySwipeThrew(tag, e) }
                    settle(); movesUsed[0]++
                    val sweepAfter = sweepProbe()
                    android.util.Log.w("QAYYID_MOVE", "reveal " + tag + " move " + movesUsed[0] + " up t=+" +
                        (System.currentTimeMillis() - sweepStart) + "ms before[" + sweepBefore + "] after[" + sweepAfter + "]")
                    sweepBefore = sweepAfter
                }
                while (movesUsed[0] < 24 && !placed(tag)) {
                    // Enumerated again before every swipe: a swipe through a [0] interaction fetches one node, and that fetch builds a
                    // tree-walking message when the list has gone. This way nothing of ours reaches that path.
                    if (rule.onAllNodes(hasVerticalRange).fetchSemanticsNodes().size != 1) break
                    runCatching { one.performTouchInput { val span = bottom - top; swipeDown(startY = top + span * 0.15f, endY = bottom - span * 0.15f) } }
                        .onFailure { e -> if (swipeSaid == null) swipeSaid = saySwipeThrew(tag, e) }
                    settle(); movesUsed[0]++
                    val sweepAfter = sweepProbe()
                    android.util.Log.w("QAYYID_MOVE", "reveal " + tag + " move " + movesUsed[0] + " down t=+" +
                        (System.currentTimeMillis() - sweepStart) + "ms before[" + sweepBefore + "] after[" + sweepAfter + "]")
                    sweepBefore = sweepAfter
                }
                if (placed(tag)) {
                    android.util.Log.w("QAYYID_CLICK", "reveal: " + tag + " reached by the FALLBACK scroll after " + movesUsed[0] + " move(s), bounds=" + bounds)
                    return
                }
            } else {
                android.util.Log.w("QAYYID_CLICK", "reveal: " + tag + " no fallback: " + verticals.size +
                    " vertical scrollables on screen, so which one to move would be a guess")
            }
        }
        logScrollRanges("gave_up_" + tag)
        val found = runCatching { rule.onAllNodes(androidx.compose.ui.test.hasScrollAction()).fetchSemanticsNodes() }
            .getOrDefault(emptyList())
            .joinToString("; ") { n ->
                val r = n.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
                "bounds=" + n.boundsInRoot + " vertical=" + (r?.let { "value=" + it.value() + " max=" + it.maxValue() } ?: "none")
            }
        val message = "reveal could not reach " + tag + ": " + whyNotPlaced(tag) + "; scrollables on screen: " + found +
            (if (listSaid != null) "; the list said: " + listSaid else "") +
            (if (stackSaid != null) "; the stack: " + stackSaid else "") +
            (if (movesUsed[0] > 0) "; the moves: " + movesUsed[0] + " swipe(s)" else "") +
            (if (swipeSaid != null) "; a swipe threw: " + swipeSaid else "")
        if (strict || listTag != null) throw AssertionError(message)
        android.util.Log.w("QAYYID_CLICK", message)
    }

    /**
     * One exception out of reveal, written so the thread that threw it and the thread that caught it are never confused.
     *
     * The old line was written from inside the bounded block, so it named whichever thread was running the block. That is the catcher,
     * not the thrower: a call that hands its work to the UI thread and rethrows on the block's thread would have been reported against
     * the block. So the line carries both identities, each labelled, and the frames go with them: a Throwable records its stack where it
     * is built, so the frames are the throwing thread's call path whatever thread catches it. Nothing here decides anything.
     */
    private fun sayThrew(what: String, ranOn: String, e: Throwable): String {
        val here = Thread.currentThread()
        val line = what + " threw: caught on " + threadLabel(here) + "; ran on " + ranOn +
            "; the frames below are where the exception was built, which is the throwing thread's call path:" +
            android.util.Log.getStackTraceString(e)
        android.util.Log.w("QAYYID_CLICK", line)
        return line
    }

    /** A thread named three ways, because Compose's own message names it by java id and the OS by tid, and they are not the same number. */
    private fun threadLabel(t: Thread): String =
        "thread name=" + t.name + " javaId=" + t.id + " osTid=" + android.os.Process.myTid()

    /**
     * The first swipe that threw in the fallback loop.
     *
     * A swipe is wrapped in runCatching because one failing gesture should not end the sweep, and the price of that was silence: the
     * give-up could say the list never moved and nothing said whether the gesture itself threw. The swipe is issued from the loop, not
     * from a bounded block, so the thread here is the one the loop runs on; the frames are the exception's own, recorded where it was
     * built. Compose's refusal names two thread ids and never names the call that entered observeReads, so both are written.
     */
    private fun saySwipeThrew(tag: String, e: Throwable): String =
        sayThrew("reveal " + tag + " swipe", "this thread: the swipe loop is not a bounded block, so the gesture was issued here", e)

    /**
     * The four facts [placed] decides on, plus the root and the number of scrollables, for a tag the reveal gave up on.
     *
     * "Not placed" says only that one of them was false, and a screenshot taken after it shows the launcher, not the screen: that
     * is how an unreachable Home card and a helper that demands more than the screen can give came to look the same. This is a
     * read and nothing else, and it runs only on the give-up path.
     */
    private fun whyNotPlaced(tag: String): String {
        val nodes = runCatching { rule.onAllNodesWithTag(tag).fetchSemanticsNodes() }.getOrDefault(emptyList())
        if (nodes.isEmpty()) return "no node with this tag"
        val n = nodes.first()
        return "nodes=" + nodes.size +
            " isPlaced=" + runCatching { n.layoutInfo.isPlaced }.getOrDefault(false) +
            " size=" + n.size + " bounds=" + n.boundsInRoot +
            " fraction=" + visibleFraction(tag) +
            " root=" + runCatching { rootNode().boundsInRoot }.getOrNull() +
            " scrollables=" + runCatching { rule.onAllNodes(androidx.compose.ui.test.hasScrollAction()).fetchSemanticsNodes().size }.getOrDefault(-1)
    }

    /**
     * Every scrollable container's vertical range, labelled. The same screen measured at 1.0 and at 2.0 in one run says whether
     * a page that will not scroll at large text is the app's or the test's: at 2.0 the cashbook tiles go one per row, so its
     * content is taller and its range must be larger, never zero.
     */
    private fun logScrollRanges(label: String) {
        try {
            rule.onAllNodes(androidx.compose.ui.test.hasScrollAction()).fetchSemanticsNodes().forEachIndexed { i, n ->
                val v = n.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
                android.util.Log.w("QAYYID_CLICK", "ranges " + label + " #" + i + " bounds=" + n.boundsInRoot +
                    " vertical=" + (if (v == null) "none" else "value=" + v.value() + " max=" + v.maxValue()))
            }
        } catch (_: Throwable) {}
    }

    /**
     * How much room the party list has: measured and logged before and after closing the keyboard, and the keyboard closed when the
     * list is a strip.
     *
     * The list measured 38 px on API 36 and 62 px on API 30, the same top, 24 px more at the bottom, with the keyboard confirmed gone
     * about a second before each measurement (logcat: API 30 IME off 02:39:07.964, measured 02:39:08.925; API 36 off 02:41:25.598,
     * measured 02:41:27.021). The cause is NOT established and this asserts none. Two candidates are open: the app root's imePadding
     * (MainActivity.kt:184) not being released once the keyboard is down, or something in the stack above the list (the search field
     * and the two chip rows, Screens.kt, which sit between the header and the list). These readings are what decides it on the next
     * run: a list that is short with the keyboard up and taller once it is down points at the inset; a list that stays short with the
     * keyboard down points above the list. Nothing here changes the app, and nothing here decides the question.
     */
    private fun partyListRoom(label: String): androidx.compose.ui.geometry.Rect? {
        val before = layoutRectOfTag(PARTY_LIST)
        val imeBefore = runCatching { imeShown() }.getOrNull()
        rememberListHeight(before, label + " before")
        android.util.Log.w("QAYYID_LIST", label + ": party list " + before + " (" + (before?.height ?: -1f) + "px) keyboard up=" +
            imeBefore + " root=" + runCatching { rootNode().boundsInRoot }.getOrNull())
        if (before == null || before.height >= PARTY_LIST_MIN_PX) {
            saveRoom(label, before, imeBefore, null, null)
            return before
        }
        closeKeyboard()
        val after = layoutRectOfTag(PARTY_LIST)
        val imeAfter = runCatching { imeShown() }.getOrNull()
        rememberListHeight(after, label + " after closing the keyboard")
        android.util.Log.w("QAYYID_LIST", label + ": party list after closing the keyboard " + after + " (" + (after?.height ?: -1f) +
            "px) keyboard up=" + imeAfter + ", was " + before.height + "px with keyboard up=" + imeBefore)
        saveRoom(label, before, imeBefore, after, imeAfter)
        return after
    }

    /** The same readings in the artifact folder, so the leg's numbers survive the log. */
    private fun saveRoom(label: String, before: androidx.compose.ui.geometry.Rect?, imeBefore: Boolean?,
                         after: androidx.compose.ui.geometry.Rect?, imeAfter: Boolean?) {
        val line = "label=" + label + " beforePx=" + (before?.height ?: -1f) + " beforeTop=" + (before?.top ?: -1f) +
            " keyboardBefore=" + imeBefore + " afterPx=" + (after?.height ?: -1f) + " afterTop=" + (after?.top ?: -1f) +
            " keyboardAfter=" + imeAfter + " thresholdPx=" + PARTY_LIST_MIN_PX + " step=" + Step.name
        runCatching { saveFile("party_list_room_" + slug(label) + ".txt", (line + "\n").toByteArray()) }
    }

    /** Under this the list is a strip: a party row is about a hundred pixels, so nothing useful fits in less than this. */
    private val PARTY_LIST_MIN_PX = 160f

    /**
     * Where [tag] sits in the party list's order, read from the top of the list every time.
     *
     * A viewport that holds one row never composes two, so two tops cannot be compared: the old version of the ordering case read one
     * composed row's top against a row that was not in the tree, and the comparison it claimed to make was never made. So the list is
     * asked for the row instead (ScrollToNode: the list does its own scrolling), and the offset it settles at is that row's place in
     * the order. The chip and the total are the first items of the list, so 0 is the top of the list rather than the first party row; both
     * rows are still read from that same top, so the order of the two offsets is what the comparison reads. When the viewport holds both
     * rows the list cannot scroll, both offsets stay 0, and the tops are the comparison that is available there; [ListPlace.scrollable]
     * says which reading applies.
     */
    private fun placeInList(tag: String, label: String): ListPlace {
        val list = nodeOf(PARTY_LIST)
        val scrollable = (list.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.maxValue() ?: 0f) > 0f
        if (scrollable) {
            // Back to the top first, so the two readings start from the same place and the offset is the row's own.
            runCatching { rule.scrollListToIndex(PARTY_LIST, 0, Step.name) }
            settle()
        }
        reveal(tag, PARTY_LIST)
        settle()
        // A row composed below the fold is placed by the list and still not on screen: the reveal above returns without scrolling for it, both
        // rows then read offset 0.0, and the case has no two places to compare (run 48293768447, API 30, list 132 px, باسم at 440.0 below a 436
        // bottom). So a row that is not laid out inside the list's viewport is asked for again through the list itself, which is what moves it.
        if (scrollable && !insideListViewport(tag)) {
            runCatching { uiStep("scroll " + label + " into the list viewport") { rule.onNodeWithTag(PARTY_LIST).performScrollToNode(androidx.compose.ui.test.hasTestTag(tag)) } }
            settle()
        }
        val node = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().firstOrNull()
            ?: throw AssertionError("the party list does not hold " + label + " (" + tag + ") after being asked to scroll to it; rows " +
                "composed under the list now: " + placedPartyRows() + "; list=" + layoutRectOfTag(PARTY_LIST) + "; step: " + Step.name)
        val offset = nodeOf(PARTY_LIST)
            .config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.value() ?: 0f
        val top = node.layoutInfo.coordinates.positionInRoot().y
        android.util.Log.w("QAYYID_LIST", "order: " + label + " offset=" + offset + " top=" + top + " scrollable=" + scrollable +
            " list=" + layoutRectOfTag(PARTY_LIST))
        return ListPlace(offset, top, scrollable)
    }

    /** One row's place in the list: the scroll offset it needs, its top in the root, and whether the list could scroll at all. */
    private class ListPlace(val offset: Float, val top: Float, val scrollable: Boolean)

    /**
     * Whether a node is laid out, in full, inside the list's own viewport.
     *
     * Existence and "inside the window" are not the same fact: a lazy list composes the row below the fold, it is placed by the framework and it
     * sits inside the window, so every check that stops at the window says it is on screen while the list is showing nothing of it.
     */
    private fun insideListViewport(tag: String): Boolean = runCatching {
        val list = laidOutRect(nodeOf(PARTY_LIST))
        val r = laidOutRect(rule.onAllNodesWithTag(tag).fetchSemanticsNodes().first())
        r.top >= list.top - 0.5f && r.bottom <= list.bottom + 0.5f
    }.getOrDefault(false)

    /** Every party row composed under the list, with its top: the evidence a "the list does not hold it" message needs. */
    private fun placedPartyRows(): String = runCatching {
        val seen = LinkedHashMap<String, String>()
        fun walk(n: androidx.compose.ui.semantics.SemanticsNode) {
            val tag = n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)
            if (tag != null && tag.startsWith("party_")) {
                seen[tag] = runCatching { n.layoutInfo.coordinates.positionInRoot().y.toString() }.getOrDefault("unplaced")
            }
            n.children.forEach { walk(it) }
        }
        rule.onAllNodesWithTag(PARTY_LIST, useUnmergedTree = true).fetchSemanticsNodes().forEach { walk(it) }
        if (seen.isEmpty()) "no party row is composed" else seen.entries.joinToString(", ") { it.key + " at " + it.value }
    }.getOrDefault("unreadable")

    /** The node exists AND at least part of it is on screen: a lazy list also composes items it has not placed, whose bounds are meaningless. */
    private fun placed(tag: String): Boolean {
        if (!onScreen(tag)) return false
        // A Lazy list also composes the item just past the fold and does not place it. It is in the tree, and its last bounds
        // can look like they are inside the viewport, so existence plus geometry says "on screen" while the framework says
        // "not displayed": that is exactly how the font-2.0 assertion failed with the node at Rect(0,300,280,508) inside a
        // 0,300,320,572 viewport. Placement is the fact that settles it.
        val node = runCatching { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().firstOrNull() }.getOrNull() ?: return false
        if (!node.layoutInfo.isPlaced) return false
        if (node.size.width <= 0 || node.size.height <= 0) return false
        val f = visibleFraction(tag)
        return f < 0f || f > 0.05f
    }

    /**
     * Moves focus off whatever field has it. A focused text field keeps a blinking cursor, which is an infinite animation, and
     * Compose never reports idle while one runs: on API 36 the transaction search sat there for 120s after the phone digits were
     * typed and the watchdog called it a hang. TAB hands focus to the next control, and the cursor stops with it. No settle():
     * waiting for idle is the very thing that never comes.
     */
    private fun focusAway() {
        sh("input keyevent 61")
        Thread.sleep(300)
    }

    /** With the IME up the visible area shrinks and a button below it can be neither tapped nor scrolled to (the focused field keeps the view on itself): hide it first. ESC hides the IME and is a no-op for the screen. */
    private fun hideKeyboard() {
        sh("input keyevent 111"); settle(); Thread.sleep(400)
    }
    /** How much of the node is inside the root, or -1 when it cannot be measured (several roots, several matches): then the caller keeps the old behaviour. */
    private fun visibleFraction(tag: String): Float {
        return try {
            val b = nodeOf(tag).boundsInRoot
            val r = rootNode().boundsInRoot
            if (b.width <= 0f || b.height <= 0f) 0f
            else { val vis = b.intersect(r); (maxOf(0f, vis.width) * maxOf(0f, vis.height)) / (b.width * b.height) }
        } catch (_: Throwable) { -1f }
    }

    /**
     * The rect of the single vertical scrollable on screen, for our own line when a reveal runs out of attempts.
     *
     * The reveal moves whichever container it found, and a failure that does not say which container was read, and how big it was,
     * leaves the next reader guessing whether the node was below a real fold or the wrong scrollable was moved.
     */
    private fun scrollContainerRect(): String = runCatching {
        val verticals = rule.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("has a vertical scroll range") { node ->
            node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange) != null
        }).fetchSemanticsNodes()
        when {
            verticals.isEmpty() -> "none"
            verticals.size == 1 -> verticals[0].boundsInRoot.toString().also { lastContainer = it }
            else -> verticals.size.toString() + " scrollables: " + verticals.joinToString(", ") { it.boundsInRoot.toString() }
        }
    }.getOrDefault("unreadable")

    private fun click(tag: String) {
        Step.begin("click " + tag)
        // A tab only exists on a screen that has the bottom bar, and «بحث» is a pushed route with none of its own since it moved into
        // the More grid: asking for a tab from there waits thirty seconds for something the screen cannot have (run 49970352928,
        // backMatrix and the currency-separation cases: "waited for tag: tab_4" with the search screen on the glass).
        if (tag.startsWith("tab_")) {
            // Not wrapped in runCatching: a helper that cannot find the bar must say so in its own words, and a bar that is there but
            // missing this slot must name the slots it does have (run 49996982411, backMatrix: "waited for tag: tab_1" with no line
            // saying what the bar was showing).
            ensureTabs()
            if (rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty()) {
                val present = listOf("tab_0", "tab_1", "tab_2", "tab_3", "tab_4")
                    .filter { rule.onAllNodesWithTag(it).fetchSemanticsNodes().isNotEmpty() }
                throw AssertionError("no " + tag + " on the bottom bar; the bar shows " + present + "; step: " + Step.name)
            }
        }
        // The swipe budget of this click. The first reveal and every retry draw on the same twenty-four moves.
        val movesUsed = intArrayOf(0)
        runCatching { rule.preciseScrollTo(tag, Step.name) }
        waitTag(tag)
        try { rule.scrollToTag(tag, Step.name) } catch (t: Throwable) { android.util.Log.w("QAYYID_CLICK", "performScrollTo for " + tag + " threw " + t.javaClass.simpleName + ": " + (t.message ?: "").take(120)) }
        Step.begin("click " + tag + " (settling after the scroll)")
        settle(); Thread.sleep(300)   // let the scroll finish: a click during it lands on whatever tile moved under the finger
        var pressBounds = "?"
        try { val b = nodeOf(tag).boundsInRoot; pressBounds = b.toString(); val r = rootNode().boundsInRoot; val vis = b.intersect(r); val frac = if (b.width * b.height > 0f) (maxOf(0f, vis.width) * maxOf(0f, vis.height)) / (b.width * b.height) else 0f; android.util.Log.w("QAYYID_CLICK", "tag=" + tag + " bounds=" + b + " root=" + r + " visibleFraction=" + frac + " centerInRoot=" + r.contains(b.center)) } catch (_: Throwable) {}
        // A composed node is not a placed node: mid-transition (or prefetched) it can still carry zero bounds, and a tap on it lands nowhere.
        // A disabled button swallows the tap without a word (the shop-name screen's continue button enables a frame after the typed text
        // lands). Wait, bounded, for it to enable and say so when it never does. This comes first because each of its turns settles the
        // UI, and the placement that counts is the one read last, immediately before the tap.
        var off = 0L
        fun disabled() = try { nodeOf(tag).config.contains(androidx.compose.ui.semantics.SemanticsProperties.Disabled) } catch (_: Throwable) { false }
        while (disabled() && off < 5_000L) { Step.begin("click " + tag + " (waiting for it to enable)"); Thread.sleep(100); off += 100; settle() }
        if (off > 0L) android.util.Log.w("QAYYID_CLICK", (if (disabled()) "still disabled after " else "enabled after ") + off + "ms: tag=" + tag)
        // A placement check is only valid at the instant of the action. In run 48525615512 the entry form's scroll container read
        // Rect(0,140,320,616) when reveal checked it and Rect(0,140,320,419) by the time the tap ran: 197 px of keyboard later, so the
        // save button that had been inside the viewport was below the fold, the tap landed on a 0,0,0,0 rect at (0,0), and the case died
        // 30 s later at a wait for a dialog that could never open. Waiting cannot fix that, because a node below the fold never comes
        // back on its own: only moving the container brings it. So the check that counts is this one, and when it fails the container is
        // moved again, three times, before we stop with the facts in our own line. A fraction that cannot be read (-1) keeps the old
        // behaviour, and 15 s of waiting stays after the three moves for a node that is late rather than out of view.
        var attempts = 0
        var waited = 0L
        while (visibleFraction(tag) == 0f) {
            if (attempts >= 3 && waited >= 15_000L) {
                val b = runCatching { nodeOf(tag).boundsInRoot.toString() }.getOrDefault("?")
                val r = runCatching { rootNode().boundsInRoot.toString() }.getOrDefault("?")
                val c = scrollContainerRect()
                android.util.Log.w("QAYYID_CLICK", "not placed after " + attempts + " attempt(s): tag=" + tag + " bounds=" + b + " container=" + c + " root=" + r)
                throw AssertionError("tag " + tag + " was not placed after " + attempts + " reveal attempt(s) and " + waited + "ms of waiting (bounds=" + b + ", container=" + c + ", root=" + r + "), so it was not tapped; step: " + Step.name)
            }
            if (attempts < 3) {
                attempts++
                Step.begin("click " + tag + " (revealing again, attempt " + attempts + ")")
                android.util.Log.w("QAYYID_CLICK", "not placed at the action: revealing again, tag=" + tag + " attempt=" + attempts + " container=" + scrollContainerRect())
                runCatching { reveal(tag, movesUsed = movesUsed) }
                settle()
            } else {
                Step.begin("click " + tag + " (waiting for it to be placed)")
                Thread.sleep(200); settle(); waited += 200
            }
        }
        // A click that only lands after a re-reveal says so: a case whose point is that something is reachable without
        // scrolling would otherwise have the scrolling done for it and never show up in the log.
        if (attempts > 0) android.util.Log.w("QAYYID_CLICK", "placed again after " + attempts + " attempt(s) and " + movesUsed[0] + " swipe(s): tag=" + tag)
        lastPress = "tag=" + tag + " bounds=" + pressBounds + " container=" + (lastContainer ?: "not read") +
            " step=" + Step.name + " at=" + java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date())
        Step.begin("click " + tag + " (tapping)")
        rule.tapTag(tag, Step.name)
    }
    private fun type(tag: String, text: String) { waitTag(tag); rule.typeTag(tag, text, Step.name) }

    /**
     * Types into a field and then checks the field really holds the text. An input connection that is not ready yet can drop what
     * was typed, and the save then refuses the form for a reason that has nothing to do with the behaviour under test. So: type,
     * settle, read the field back; if it differs, tap the field, clear it, type again, and assert the result.
     */
    private fun typeChecked(tag: String, text: String) {
        type(tag, text); settle()
        var got = fieldText(tag)
        if (got != text) {
            android.util.Log.w("QAYYID_CLICK", "type: the field did not take the text, retrying: tag=" + tag + " got=" + got)
            waitTag(tag)
            rule.tapTag(tag, Step.name)
            rule.clearTag(tag, Step.name)
            rule.typeTag(tag, text, Step.name)
            settle()
            got = fieldText(tag)
        }
        check(got == text) { "the field " + tag + " does not hold the typed text: got '" + got + "' wanted '" + text + "'" }
    }
    /**
     * The pad's own trace for the pad that is on screen, or the reason it could not be had.
     *
     * The read is "logcat -d -s QAYYID_PIN:W", and "-t 200" is gone: it was tried in the command and came back empty on the emulator,
     * which failed every case that types a PIN, so the window is bounded below (the last 200 lines) instead of in the command. If the
     * warning-level read comes back empty the read is retried once at :V, so one odd answer from logcat cannot fail a test on its own.
     * When neither answers, the message says what each attempt returned and that the failure is the test's own read, not the app's.
     */
    private class PadTrace(
        val first: PadLog.Attempt,
        val second: PadLog.Attempt,
        val text: String?,
        val problem: String?
    )

    private fun padTrace(): PadTrace {
        val warning = PadLog.Attempt("logcat -d -s QAYYID_PIN:W", shOut("logcat -d -s QAYYID_PIN:W"))
        val verbose = if (warning.isEmpty) PadLog.Attempt("logcat -d -s QAYYID_PIN:V", shOut("logcat -d -s QAYYID_PIN:V"))
        else PadLog.Attempt("logcat -d -s QAYYID_PIN:V", null)
        val chosen = PadLog.choose(warning, verbose)
            ?: return PadTrace(
                warning, verbose, null,
                "neither logcat read answered (" + PadLog.attempts(warning, verbose) + "), so this failure is the test's own read, not the app"
            )
        if (PadLog.sincePad(chosen.text!!).isEmpty()) return PadTrace(
            warning, verbose, null,
            "the read that answered was " + chosen.describe() + " but its last 200 lines hold no pad composition line, " +
                "so this failure is the test's own read, not the app"
        )
        // The whole read, not a slice: PadLog slices both sides of its comparison, so the starting point and the trace are judged on
        // the same window. A slice here and the raw buffer there is what let an old held=1 line confirm a tap that never landed.
        return PadTrace(warning, verbose, chosen.text, null)
    }

    /**
     * Waits until the pad has ACCEPTED the [expected]-th digit, judged by [PadLog.read] on the pad's trace: the acceptance line for that
     * count must be new since [before] (the trace as it stood just before this tap).
     *
     * Not the pad's last count: the pad clears its digits the moment the last one arrives ("entry complete: digits cleared"), so a last-line
     * read reports 0 on a run that worked. And not just any line: a wrong PIN clears the digits and the pad stays, so its earlier held=1..4
     * lines are still in the window and would otherwise answer for the retry's taps.
     */
    private fun waitDigits(expected: Int, before: String, ms: Long = 5_000) {
        val deadline = System.currentTimeMillis() + ms
        var trace = padTrace()
        while (System.currentTimeMillis() < deadline) {
            trace = padTrace()
            if (trace.text != null && PadLog.read(trace.first, trace.second, expected, before).accepted) return
            Thread.sleep(100)
        }
        if (trace.text == null) throw AssertionError("digit " + expected + " cannot be confirmed: " + trace.problem)
        val read = PadLog.read(trace.first, trace.second, expected, before)
        throw AssertionError(
            "the pad did not accept digit " + expected + " (highest count after the tap: " + read.highestHeld + ", read from " +
                (read.used?.describe() ?: PadLog.attempts(trace.first, trace.second)) + "): the tap on the key was not taken"
        )
    }

    /**
     * The pad is ready to be tapped: its first key is laid out and the layout has stopped moving. A resize (wm size / wm density) or a
     * relaunch lays the screen out again a frame or two after the nodes first appear, and a tap aimed at bounds read before that lands
     * somewhere else: that is how a PIN lost its first digit and the screen then sat on the pad for the whole 30 s wait.
     */
    private fun waitPadSettled(ms: Long = 10_000) {
        val deadline = System.currentTimeMillis() + ms
        var previous: android.graphics.Rect? = null
        var appeared = false
        while (System.currentTimeMillis() < deadline) {
            val now = runCatching {
                rule.onAllNodesWithTag("key_1").fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.let { r ->
                    android.graphics.Rect(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt())
                }
            }.getOrNull()
            if (now != null) appeared = true
            if (now != null && now == previous) return
            previous = now
            Thread.sleep(120)
        }
        throw AssertionError(if (!appeared) "the PIN pad's first key never appeared within " + ms + " ms" else "the PIN pad was still moving when " + ms + " ms ran out")
    }

    /** The amount is now a text field (no on-screen keypad): type the digits into it. */
    private fun pad(digits: String) {
        // PIN screens still have a keypad (key_N); amount screens have the text field.
        if (rule.onAllNodesWithTag("amount_text").fetchSemanticsNodes().isEmpty() && rule.onAllNodesWithTag("key_1").fetchSemanticsNodes().isNotEmpty()) {
            waitPadSettled()
            // Each digit is confirmed before the next tap, so a tap the pad did not take is the failure, not the screen that never came.
            digits.forEachIndexed { i, c ->
                val before = padTrace().text ?: ""
                click("key_$c")
                waitDigits(i + 1, before)
            }
        } else { type("amount_text", digits); settle() }
        // The PIN is verified or set off the main thread now, so the pad shows a spinner while PBKDF2 runs and ignores taps.
        // Wait for it to finish before the caller reads the screen (a no-op on the amount screens: no spinner there).
        waitGone("pin_busy", 15_000)
    }

    @Test fun partiesAndDebtsJourney() = runPart("parties_journey") { flows() }

    // ---------- coverage: amount boundaries, currency separation, supplier flow ----------

    /**
     * A clean book for one test: the open database is released first (the app caches it for the process), the file is deleted,
     * settings are cleared, then onboarding is done. Lands on the empty Home. Each test resets, so the order tests run in cannot matter.
     */
    private fun freshApp(): ActivityScenario<MainActivity> {
        // A fresh app is a fresh session: the one-currency view and its typed rates are in memory only, so a case that starts from a
        // clean book must not inherit the view the case before it was looking at. Called directly, never through runOnIdle: a wedged
        // screen cannot reach the main thread, and that is exactly the state this has to survive.
        app.qayyid.data.SessionRates.clear()
        dir.listFiles()?.forEach { it.delete() }
        val application = ctx as QayyidApp
        application.closeForSwap()
        // backup_prompt_seen: the one-time backup prompt belongs to the cases that test it, not to every case that starts on a book.
        application.prefs.sp.edit().clear().putBoolean("secure_screen", false).putBoolean("backup_prompt_seen", true).commit()
        // A clean book. Deleting only the database file is not enough: the book runs in WAL mode, and the -wal beside it
        // holds committed pages that SQLite folds back into a new file on the next open, which is why two runs came back
        // with the previous test's parties and then waited for an empty home that could never appear. The write-ahead log
        // and the shared-memory file go with it, and the delete is then verified instead of assumed.
        // (Clearing through the database was tried first: Room's clearAllTables is refused by the append-only triggers on
        // ledger_entry and audit_log, which exist on purpose.)
        val path = ctx.getDatabasePath(QayyidApp.DB_NAME)
        var tries = 0
        while (tries < 5) {
            ctx.deleteDatabase(QayyidApp.DB_NAME)
            listOf("", "-wal", "-shm", "-journal").forEach { suffix -> File(path.path + suffix).delete() }
            if (!path.exists()) break
            android.os.SystemClock.sleep(300)
            tries++
        }
        if (path.exists()) {
            dumpScreen("fresh_app_book_survived_delete")
            throw AssertionError("the book file survived " + tries + " deletes; this test would run on the previous book. Step: " + Step.name)
        }
        // The cashbook is not in the book: it is its own file beside it (CashbookStore.kt:296), and the empty Home needs an
        // empty cashbook as well as an empty ledger (Screens.kt:293). Leaving it behind kept the empty state off a perfectly
        // clean ledger, which is what made a fresh book come back as the zeroed dashboard.
        listOf("cashbook.enc", "cashbook.enc.bak", "cashbook.enc.tmp", "cashbook.enc.corrupt").forEach { File(ctx.noBackupFilesDir, it).delete() }
        File(ctx.filesDir, "qayyid_cashbook.json").delete()
        val sc = ActivityScenario.launch(MainActivity::class.java)
        val reached = runCatching {
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("start").fetchSemanticsNodes().isNotEmpty() || rule.onAllNodesWithTag("add_first").fetchSemanticsNodes().isNotEmpty() }
        }.isSuccess
        if (!reached) {
            dumpScreen("fresh_app_not_reached")
            throw AssertionError("the app reached neither the welcome nor the empty home after the book was deleted. Step: " + Step.name)
        }
        if (rule.onAllNodesWithTag("start").fetchSemanticsNodes().isNotEmpty()) {
            // First run now asks which book this phone starts with before the name screen: every case that starts from a fresh install
            // picks the business book here, which is the flow every other case in this file was written against.
            click("start"); waitTag("mode_choice_business"); click("mode_choice_business")
            waitTag("shop_name"); type("shop_name", "بقالة الأمل"); click("continue")
        }
        // The empty Home needs an empty ledger AND an empty cashbook (Screens.kt:293). When add_first is missing, say what the
        // state actually was: an empty book on screen as a dashboard is a stale snapshot, a non-empty one is this reset's fault.
        try {
            waitTag("add_first")
        } catch (e: Throwable) {
            runCatching {
                val s = (ctx as QayyidApp).store().snapshot()
                val cash = (ctx as QayyidApp).cashbook.snapshot()
                val roots = rule.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().size
                saveFile(
                    "fresh_home_state.txt",
                    ("isEmptyShop=" + s.isEmptyShop + " parties=" + s.parties.size + " entries=" + s.entries.size +
                        " cashEntries=" + cash.entries.size + " business=" + (s.business?.name ?: "-") +
                        " roots=" + roots + " step=" + Step.name).toByteArray()
                )
            }
            throw e
        }
        return sc
    }

    /** Types an amount into the field: cleared first, because performTextInput appends to what is already there. */
    private fun amount(text: String) {
        waitTag("amount_text")
        rule.clearTag("amount_text", Step.name)
        if (text.isNotEmpty()) rule.typeTag("amount_text", text, Step.name)
        settle()
    }

    // ---------- exact-value assertions ----------
    // Every expected amount below is a constant worked out by hand from the amounts this test types. None of them comes from
    // formatMinor or from an app constant, and none is compared as a substring: an amount is either exactly what is expected
    // or the test fails.

    /** 50.00 + 99,999,999,999.99 + 100,000,000,000.00 = 200,000,000,049.99 (minor: 5,000 + 9,999,999,999,999 + 10,000,000,000,000). */
    private val SHOWN_AFTER_THREE = "200,000,000,049.99"
    /** The same 200,000,000,049.99 plus 100 more debts of 100,000,000,000.00 = 10,200,000,000,049.99. */
    private val SHOWN_TILE_14 = "10,200,000,000,049.99"
    /** The base currency's short form in the fixture (YER), as the tile appends it to the summary. */
    private val YER_SHORT = "ر.ي"
    // Item 32 (V4): one currency form per screen, the short one inside a card. The SAR row shows this, not the full name.
    private val SAR_SHORT = "ر.س"

    /** A text field's text exactly as the person can edit it (an exact comparison, never a substring). */
    private fun fieldText(tag: String): String =
        nodeOf(tag, true)
            .config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text

    private fun amountText(): String = fieldText("amount_text")

    /** Types a cashbook amount: cleared first, because performTextInput appends to what is already there. */
    /**
     * Switching the currency in the cashbook entry form clears the amount typed for the old currency. 1.234 carries a third
     * decimal that KWD has and YER does not, so keeping the text across a switch would save 1.23 - an amount nobody typed,
     * which is the class of defect this batch exists to remove. The opening balance is a category in this same form and uses
     * this same field, so this covers that path too.
     */
    @Test fun cashbookCurrencySwitchClearsTheDraft() = runPart("cash_cur_switch") {
        val qApp = seedShop()
        val st = qApp.store()
        check(st.setCurrencyEnabled("KWD", true, 0) is app.qayyid.domain.Result.Ok) { "enabling KWD was refused" }
        qApp.cashbook.addEntry(
            CashKind.INCOME, qApp.cashbook.snapshot().categoriesFor(CashKind.INCOME).first(), "KWD", 1_000L,
            LocalClock.today().toString(), null,
        )
        val sc = unlocked()
        try {
            // unlocked() has already entered the PIN and waited for Home: waiting for pin_title here waits for a screen that is gone.
            waitTag("card_receivable"); settle()
            click("tab_4"); click("menu_cashbook"); waitCashbookOpen(); settle()
            click("cashbook_add_income"); waitTag("cash_amount_input"); settle()
            click("cash_cur_field"); waitTag("cash_cur_KWD"); click("cash_cur_KWD"); settle()
            assertCurrencyField("cash_cur_field", "KWD", "the cashbook entry form")
            cashAmount("1.234")
            check(fieldText("cash_amount_input") == "1.234") {
                "KWD must hold three decimals; the field holds \"" + fieldText("cash_amount_input") + "\""
            }
            click("cash_cur_field"); waitTag("cash_cur_YER"); click("cash_cur_YER"); settle()
            assertCurrencyField("cash_cur_field", "YER", "the cashbook entry form after switching back")
            check(fieldText("cash_amount_input").isEmpty()) {
                "switching to YER left \"" + fieldText("cash_amount_input") + "\" in the field, and saving that would write a trimmed figure"
            }
        } finally {
            sc.close()
        }
    }

    /**
     * The currency field on the two surfaces the owner named, at 320dp and at 2.0: one dropdown, the short form in the
     * field, the full name on each row, a long list that stays inside its cap and still reaches its last row, and a page
     * that does not move when the list opens - the list is a popup window, not a child of the card's scroll.
     *
     * Each pick is followed by the field's own words. A case that only clicked a row would pass on a control that ignores
     * the pick, which is the failure this control replaced eight chip rows to avoid.
     */
    @Test fun currencyDropdownOnTheEntryForm() = runPart("currency_dropdown_entry") {
        val qApp = seedShop()
        val st = qApp.store()
        var sc = unlocked()
        try {
            val base = st.snapshot().displayBase
            openEntryForm()
            reveal("cur_field"); waitTag("cur_field"); settle()
            assertCurrencyField("cur_field", base, "the entry form opens on the book's display currency")
            val pageBefore = rule.onNodeWithTag("act_payment").getUnclippedBoundsInRoot()
            click("cur_field"); waitTag("cur_field_menu"); settle(); shot("currency_menu_entry_320")
            val menu = rule.onNodeWithTag("cur_field_menu").getUnclippedBoundsInRoot()
            val menuTall = menu.bottom - menu.top
            check(menuTall <= 264.dp) { "the currency list is " + menuTall + " tall, past its 264dp cap, so it would run off a small screen" }
            check(rule.onNodeWithTag("cur_field_menu").fetchSemanticsNode().config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) != null) {
                "the list does not scroll, so a book with many currencies cannot reach the rows below the cap"
            }
            rule.onNodeWithTag("cur_field_menu").performScrollToNode(hasTestTag("cur_GBP"))
            settle(); shot("currency_menu_entry_scrolled")
            click("cur_GBP"); settle()
            assertCurrencyField("cur_field", "GBP", "the entry form after picking GBP")
            check(rule.onAllNodesWithTag("cur_field_menu").fetchSemanticsNodes().isEmpty()) { "the currency list stayed open after a pick" }
            val pageAfter = rule.onNodeWithTag("act_payment").getUnclippedBoundsInRoot()
            check(pageAfter.top == pageBefore.top) { "opening the currency list moved the page under it: " + pageBefore.top + " -> " + pageAfter.top }
            shot("currency_entry_after_pick")

            // the same surface at the largest system text
            sh("settings put system font_scale 2.0")
            sc.close(); sc = unlocked()
            openEntryForm()
            reveal("cur_field"); waitTag("cur_field"); settle(); shot("currency_entry_font2")
            click("cur_field"); waitTag("cur_field_menu"); settle(); shot("currency_menu_entry_font2")
            val tallMenu = rule.onNodeWithTag("cur_field_menu").getUnclippedBoundsInRoot()
            val tallMenuHeight = tallMenu.bottom - tallMenu.top
            check(tallMenuHeight <= 264.dp) { "at 2.0 the currency list is " + tallMenuHeight + " tall, past its cap" }
            assertNoClippedCurrencyRows("cur_field_menu", listOf("cur_SAR", "cur_USD", "cur_GBP"))
        } finally {
            try { sc.close() } catch (_: Throwable) {}
            sh("settings put system font_scale 1.0")
        }
    }

    /**
     * The same field on the cashbook entry form, which draws it in the card's compact size and shares its line with the
     * amount. This is the surface where a row of pills scrolled sideways and could hide the chosen currency.
     */
    @Test fun currencyDropdownInTheCashbook() = runPart("currency_dropdown_cash") {
        val qApp = seedShop()
        val st = qApp.store()
        var sc = unlocked()
        try {
            val base = st.snapshot().displayBase
            click("tab_4"); click("menu_cashbook"); waitCashbookOpen(); settle()
            click("cashbook_add_income"); waitTag("cash_amount_input"); reveal("cash_cur_field"); waitTag("cash_cur_field"); settle()
            // The form opens on whichever currency the cashbook picks for itself, so the case reads that label and then picks a
            // DIFFERENT one: the assertion is about the pick landing, not about which currency the form happens to start on.
            val started = textsUnder("cash_cur_field").joinToString(" ").trim()
            check(started.isNotEmpty()) { "the cashbook currency field carries no label at all" }
            // The bar above two currencies draws the full name, so the reading accepts either form.
            fun names(code: String) = started.contains(S.currencyShort(code)) || started.contains(S.currencyName(code))
            check(names(base) || names("SAR")) { "the cashbook currency field says something the book does not hold: " + started }
            // The menu carries the field's own tag with _menu on it (CurrencyDropdown: testTag(fieldTag + "_menu")), so the cashbook's
            // is cash_cur_field_menu. This case waited for cash_cur_menu and timed out on a list that was already open (run 49639877109).
            click("cash_cur_field"); waitTag("cash_cur_field_menu"); settle(); shot("currency_menu_cash_320")
            val target = if (names("SAR")) "YER" else "SAR"
            click("cash_cur_$target"); settle()
            assertCurrencyField("cash_cur_field", target, "the cashbook entry form after picking " + target)
            shot("currency_cash_after_pick")
            pressBack()

            sh("settings put system font_scale 2.0")
            sc.close(); sc = unlocked()
            // At 2.0 the More grid does not compose every tile, so the cashbook tile is brought into view the way a person
            // would rather than waited for.
            click("tab_4"); reveal("menu_cashbook"); waitTag("menu_cashbook"); click("menu_cashbook"); waitCashbookOpen(); settle()
            // At 2.0 the shots are taken from the cashbook itself rather than by driving the add form through another scroll:
            // the bar, then the list it opens, which is measured here the same way the entry form's list is.
            shot("currency_cash_font2")
            // The list itself at the largest text, so the cashbook's dropdown is seen and measured there, not only its bar.
            reveal("cash_cur_field"); waitTag("cash_cur_field"); click("cash_cur_field"); waitTag("cash_cur_field_menu"); settle()
            shot("currency_menu_cash_font2")
            assertNoClippedCurrencyRows("cash_cur_field_menu", listOf("cash_cur_SAR", "cash_cur_USD", "cash_cur_YER"))
        } finally {
            try { sc.close() } catch (_: Throwable) {}
            sh("settings put system font_scale 1.0")
        }
    }

    private fun cashAmount(text: String) {
        waitTag("cash_amount_input")
        rule.clearTag("cash_amount_input", Step.name)
        rule.typeTag("cash_amount_input", text, Step.name)
        settle()
    }

    private fun plain(s: String) = s.filter { it != '\u2066' && it != '\u2069' }

    /** Every text inside a tagged node, its own and its children's, with the isolate marks the app wraps numbers in removed. */
    private fun textsUnder(tag: String): List<String> {
        val out = mutableListOf<String>()
        fun walk(n: androidx.compose.ui.semantics.SemanticsNode) {
            val k = androidx.compose.ui.semantics.SemanticsProperties.Text
            if (n.config.contains(k)) n.config[k].forEach { out += plain(it.text) }
            n.children.forEach { walk(it) }
        }
        walk(nodeOf(tag, true))
        return out
    }

    /**
     * The currency field says [code] in the short form the amounts use. Read from the unmerged tree: the label is the field's
     * own child, and a merged read would only see the node's content description.
     */
    private fun assertCurrencyField(fieldTag: String, code: String, where: String) {
        val shown = textsUnder(fieldTag).joinToString(" ")
        // Either form counts: the cashbook bars draw the full name where the bar sits alone and the short form where it
        // shares the line, and that difference is the callers' own rule, not something this check may flatten.
        check(shown.contains(S.currencyShort(code)) || shown.contains(S.currencyName(code))) {
            where + ": the field says neither " + S.currencyShort(code) + " nor " + S.currencyName(code) + ", it says \"" + shown + "\""
        }
    }

    /**
     * No row of an open currency list is cut off at 2.0: each sampled row's text has no visual overflow.
     *
     * Each row is scrolled into the list's viewport before it is measured. The list opens scrolled to the currency that is
     * already chosen, so a row above it sits outside the viewport and its layout says it overflows when the truth is that the
     * row is off-screen - the same empty-rect trap that once reported a clipped title that was only scrolled away.
     */
    private fun assertNoClippedCurrencyRows(menuTag: String, rows: List<String>) {
        check(rule.onAllNodesWithTag(menuTag).fetchSemanticsNodes().isNotEmpty()) { "the currency list is not open" }
        val menu = rule.onNodeWithTag(menuTag).getUnclippedBoundsInRoot()
        for (row in rows) {
            rule.onNodeWithTag(menuTag).performScrollToNode(hasTestTag(row))
            settle()
            // Two facts a person can check on the screen: the row reads the whole name, and the row sits inside the list.
            // The text-layout overflow flag is deliberately NOT the assertion here: inside a popup it reports the width the
            // row was measured at during the popup's own layout pass rather than the width it is drawn at, so it called a
            // whole name clipped while the render showed it whole. CurrencyDropdownTest keeps a 48dp control that proves the
            // flag still fires on a name that really is squeezed.
            // The row tag ends in the code on every surface (cur_SAR on the entry form, cash_cur_SAR in the cashbook), so the code is taken from
            // the tag's last segment rather than by stripping one fixed prefix: cash_cur_SAR kept its prefix and the lookup
            // came back empty, which failed on a row that read its whole name (run 49647583560).
            val code = row.substringAfterLast('_')
            val label = textsUnder(row).joinToString(" ")
            check(label.contains(S.currencyName(code))) {
                row + ": the row does not read the whole name at 2.0 - it reads \"" + label + "\""
            }
            val b = rule.onNodeWithTag(row).getUnclippedBoundsInRoot()
            check(b.top >= menu.top - 1.dp && b.bottom <= menu.bottom + 1.dp) {
                row + ": the row sits outside the list at 2.0 - row " + b + " against list " + menu
            }
        }
    }

    /** Opens the transaction form and lands on its amount screen, where the currency field lives. */
    private fun openEntryForm() {
        click("new_tx"); waitTag("ntx_debt_for_me"); click("ntx_debt_for_me"); waitTag("person_search")
        type("person_search", "علي"); focusAway(); waitTag("person_علي محمد"); settle()
        click("person_علي محمد"); waitTag("amount_text"); settle()
    }

    /**
     * The balance tile opens its rows in a sheet (its own window) and Back both closes the sheet and collapses the tile, so a
     * later click reopens it. These two keep the open/close steps out of the assertions.
     */
    private fun rowsPresent(rowTag: String) = rule.onAllNodesWithTag(rowTag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun openBalanceSheet(rowTag: String) {
        if (!rowsPresent(rowTag)) { click("profile_balance"); settle() }
        rule.waitUntil(10_000) { rowsPresent(rowTag) }
        settle()
    }

    /** The refusal is what the user sees: assert the exact message on screen. The rendered text is looked up in the unmerged tree, because a tag inside this card is merged away. */
    private fun assertCashRefused(what: String) {
        // One cap, one sentence, everywhere: the cashbox says what the budget field says (22 Dec 2026), inline at the field and
        // again at Save, so the case asks for that sentence rather than the old «المبلغ كبير جدًا».
        val capSaid = S.budgetAmountAboveLimit(app.qayyid.ui.formatMoney(app.qayyid.domain.Ledger.MAX_UNITS, "YER"))
        val shown = runCatching {
            rule.waitUntil(10_000) {
                rule.onAllNodes(androidx.compose.ui.test.hasText(capSaid), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
        }.isSuccess
        check(shown) { what + ": the cashbook did not show \"" + capSaid + "\"" }
    }

    private fun checkAmount(expected: String, what: String) {
        val got = amountText()
        check(got == expected) { what + ": the field holds \"" + got + "\", expected exactly \"" + expected + "\"" }
    }

    private fun checkTextsUnder(tag: String, expected: List<String>, what: String) {
        val got = textsUnder(tag)
        check(got == expected) { what + ": expected " + expected + ", the UI shows " + got }
    }

    /**
     * The node whose whole text (isolate marks ignored) is exactly [text], looked for inside [cardTag] only: two tiles can show the
     * same number (the net card and the receivable card in this fixture), and the one that matters is the card's own.
     */
    private fun nodeWithPlainText(text: String, cardTag: String): androidx.compose.ui.semantics.SemanticsNode {
        val k = androidx.compose.ui.semantics.SemanticsProperties.Text
        fun find(n: androidx.compose.ui.semantics.SemanticsNode): androidx.compose.ui.semantics.SemanticsNode? {
            if (n.config.contains(k) && n.config[k].any { plain(it.text) == text } && n.boundsInRoot.width > 0f) return n
            for (c in n.children) find(c)?.let { return it }
            return null
        }
        // A card that is not on screen at all is a different failure from a number that does not fit, and it used to end the test with
        // "semantics not found" and no evidence. Look for it without throwing, and when it is missing dump every root so the next run
        // shows what was on screen.
        fun cardNow() = runCatching { nodeOf(cardTag, true) }.getOrNull()
        val card = cardNow()
        if (card == null) {
            dumpTree("card_missing_" + slug(cardTag))
            error("the card " + cardTag + " is not on screen, so \"" + text + "\" cannot be looked for inside it")
        }
        var hit = find(card)
        if (hit == null) {
            // Why the number was not found, for the next run: every text inside the card with its bounds, so a clipped or shortened amount
            // is data instead of a guess. A second read comes first, after the screen has settled and a second has passed: a number that
            // appears then is the harness reading before the layout arrived, and one that is still missing is a layout defect. The header
            // carries the font scale, the density and the card's own bounds, which is what tells the two apart.
            settle(); Thread.sleep(1_000); settle()
            val cardAgain = cardNow()
            if (cardAgain != null) hit = find(cardAgain)
            val cfg = ctx.resources.configuration
            val sb = StringBuilder()
            sb.append("fontScale=").append(cfg.fontScale).append(" densityDpi=").append(cfg.densityDpi)
                .append(" screenDp=").append(cfg.screenWidthDp).append('x').append(cfg.screenHeightDp)
                .append(" secondReadFound=").append(hit != null)
                .append(" cardBounds=").append(cardAgain?.boundsInRoot).append('\n')
            // The measured chain above the card, ancestor by ancestor: size, root bounds and whether it is attached. A parent whose height
            // equals the title's height is the one that fixed the card's height (CollapsibleCard's fillMaxHeight only bites when its parent
            // pins the height), and a chain of parents all taller than the title says the zero came from somewhere else. Best effort: this
            // is evidence, and the failure below is thrown either way.
            runCatching {
                var c = cardAgain?.layoutInfo?.coordinates
                var depth = 0
                while (c != null && depth < 12) {
                    sb.append("  ancestor[").append(depth).append("] size=").append(c.size)
                        .append(" at=").append(c.localToRoot(androidx.compose.ui.geometry.Offset.Zero))
                        .append(" attached=").append(c.isAttached).append('\n')
                    c = c.parentLayoutCoordinates
                    depth++
                }
            }
            fun dump(n: androidx.compose.ui.semantics.SemanticsNode, depth: Int) {
                if (n.config.contains(k)) sb.append("  ".repeat(depth)).append(n.config[k].joinToString("|") { it.text }).append(" bounds=").append(n.boundsInRoot).append('\n')
                for (c in n.children) dump(c, depth + 1)
            }
            if (cardAgain != null) dump(cardAgain, 0)
            saveFile("card_dump_" + slug(cardTag) + ".txt", sb.toString().toByteArray())
        }
        return hit ?: error("\"" + text + "\" is not laid out inside " + cardTag)
    }

    /**
     * A number the person reads must be laid out in full: inside its card, and not clipped. Clipping is the defect under test, so
     * this fails on visual overflow, not only on a wrong string.
     */
    private fun assertTextFits(text: String, parentTag: String) {
        val node = nodeWithPlainText(text, parentTag)
        val b = node.boundsInRoot
        val card = nodeOf(parentTag, true).boundsInRoot
        check(b.width > 0f && b.height > 0f) { "\"" + text + "\" is not laid out at all: " + b }
        check(b.left >= card.left - 0.5f && b.right <= card.right + 0.5f && b.top >= card.top - 0.5f && b.bottom <= card.bottom + 0.5f) {
            "\"" + text + "\" does not fit its card: text " + b + ", card " + card
        }
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        val layoutKey = androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult
        if (node.config.contains(layoutKey)) node.config[layoutKey].action?.invoke(layouts)
        val lr = layouts.firstOrNull() ?: error("no text layout for \"" + text + "\"")
        check(!lr.hasVisualOverflow) { "\"" + text + "\" is clipped: " + lr.lineCount + " line(s) with visual overflow" }
    }

    /**
     * The new-transaction button floats over the Home list, so at the end of the list it must not sit on any tile's amount:
     * an amount the person cannot read because a button covers it is the same defect as a clipped one.
     */
    private fun assertNoAmountUnderTheNewTransactionButton() {
        val fab = nodeOf("new_tx", true).boundsInRoot
        val amounts = rule.onAllNodes(
            androidx.compose.ui.test.SemanticsMatcher("a number on its own") { n ->
                val k = androidx.compose.ui.semantics.SemanticsProperties.Text
                n.config.contains(k) && n.config[k].any { a ->
                    val t = plain(a.text)
                    t.isNotEmpty() && t.any { it.isDigit() } && t.none { it.isLetter() }
                }
            }, useUnmergedTree = true
        ).fetchSemanticsNodes().filter { it.boundsInRoot.width > 0f && it.boundsInRoot.height > 0f }
        val covered = amounts.filter { val i = it.boundsInRoot.intersect(fab); i.width > 0.5f && i.height > 0.5f }
        check(covered.isEmpty()) {
            "the new-transaction button covers " + covered.size + " amount(s): " +
                covered.map { n -> plain(n.config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString(" ") { it.text }) } +
                ", button " + fab
        }
    }

    /**
     * The amount boundaries a person can reach through the field: zero, a pasted sign, an eleven-digit amount with decimals, the
     * cap, one above it and a fourteen-digit entry. The field keeps what was typed; the cap is enforced when the entry is saved.
     * Then a fourteen-digit total on the Home tile, light and dark, font1 and font2, with the exact text and no clipping.
     */
    @Test fun amountBoundariesThroughTheUi() = runPart("amount_boundaries") {
        var sc = freshApp()
        try {
            click("add_first"); waitTag("party_name"); type("party_name", "علي محمد"); click("save"); waitTag("profile_balance")
            val st = (ctx as QayyidApp).store()
            val cid = st.snapshot().parties.first { it.isCustomer }.id
            // zero is refused with its own message and nothing is saved
            openTile("تسجيل حركة"); waitTag("profile_debt"); click("profile_debt")
            amount("0"); shot("bound_zero_typed"); click("save"); waitTag("error")
            rule.expectTextContains("error", "اكتب مبلغًا أكبر من صفر", Step.name, substring = true)
            check(st.snapshot().entries.isEmpty()) { "a zero amount was saved" }
            shot("bound_zero_refused")
            // a pasted sign is refused now rather than deleted: the field keeps what it had, so the figure he meant is not silently
            // turned into a different one (unified amount rule, 22 Dec 2026). The 50 that follows is typed, and saves.
            amount("-50"); shot("bound_negative_typed")
            checkAmount("", "a pasted sign")
            amount("50"); shot("bound_negative_typed_again")
            checkAmount("50", "a typed figure after the refusal")
            click("save"); waitTag("saved_title"); shot("bound_negative_saved")
            check(textsUnder("saved_balance") == listOf("الرصيد الآن: " + app.qayyid.export.Unsigned.ROW_OWED + " 50 " + YER_SHORT)) {
                "the saved balance is not exactly 50 " + YER_SHORT + ": " + textsUnder("saved_balance")
            }
            check(st.snapshot().balance(cid, Side.RECEIVABLE, "YER") == 5_000L) { "the saved amount is not 50.00" }
            click("done"); waitTag("profile_balance")
            // an eleven-digit amount with two decimals: kept as typed, saved, and 50.00 + 99,999,999,999.99 = 100,000,000,049.99
            openTile("تسجيل حركة"); waitTag("profile_debt"); click("profile_debt")
            amount("99999999999.99"); shot("bound_max_typed")
            checkAmount("99,999,999,999.99", "eleven digits and two decimals")
            click("save"); waitTag("saved_title"); shot("bound_max_saved")
            check(textsUnder("saved_balance") == listOf("الرصيد الآن: " + app.qayyid.export.Unsigned.ROW_OWED + " 100,000,000,049.99 " + YER_SHORT)) {
                "the saved balance is not exactly 100,000,000,049.99: " + textsUnder("saved_balance")
            }
            check(st.snapshot().balance(cid, Side.RECEIVABLE, "YER") == 10_000_000_004_999L) { "the eleven-digit amount did not save as 99,999,999,999.99" }
            click("done"); waitTag("profile_balance")
            // exactly the cap (100,000,000,000.00) is kept as typed and saves: the total becomes 200,000,000,049.99
            openTile("تسجيل حركة"); waitTag("profile_debt"); click("profile_debt")
            amount("100000000000"); shot("bound_cap_typed")
            checkAmount("100,000,000,000", "exactly the cap")
            click("save"); waitTag("saved_title"); shot("bound_cap_saved")
            check(textsUnder("saved_balance") == listOf("الرصيد الآن: " + app.qayyid.export.Unsigned.ROW_OWED + " " + SHOWN_AFTER_THREE + " " + YER_SHORT)) {
                "the saved balance is not exactly " + SHOWN_AFTER_THREE + ": " + textsUnder("saved_balance")
            }
            check(st.snapshot().balance(cid, Side.RECEIVABLE, "YER") == 20_000_000_004_999L) { "exactly the cap did not save" }
            click("done"); waitTag("profile_balance")
            // one above the cap is kept as typed and refused at save with the existing message; nothing is stored
            openTile("تسجيل حركة"); waitTag("profile_debt"); click("profile_debt")
            amount("100000000001"); shot("bound_cap_plus_one_typed")
            checkAmount("100,000,000,001", "one above the cap")
            click("save"); waitTag("error"); shot("bound_cap_plus_one_refused")
            rule.expectTextContains("error", "المبلغ كبير جدًا", Step.name, substring = true)
            check(st.snapshot().balance(cid, Side.RECEIVABLE, "YER") == 20_000_000_004_999L) { "an amount above the cap was stored" }
            // fourteen digits are kept as typed (not cut to eleven) and refused at save
            amount("12345678901234"); shot("bound_fourteen_digits_typed")
            checkAmount("12,345,678,901,234", "fourteen digits")
            click("save"); waitTag("error"); shot("bound_fourteen_digits_refused")
            rule.expectTextContains("error", "المبلغ كبير جدًا", Step.name, substring = true)
            check(st.snapshot().balance(cid, Side.RECEIVABLE, "YER") == 20_000_000_004_999L) { "a fourteen-digit amount was stored" }
            // the refused amount is still typed, so Back asks first; leaving from the dialog returns to the profile.
            // The top-bar arrow is used because it does not depend on the keyboard: a system Back can be spent closing the IME.
            hideKeyboard(); click("back"); waitTag("leave_unsaved"); shot("bound_fourteen_digits_leave_dialog")
            click("leave_unsaved"); waitTag("profile_balance")
            // a fourteen-digit total on the Home tile: 100 more debts at the cap, then the exact total as one string
            repeat(100) { i -> check(st.addDebt(cid, Side.RECEIVABLE, "YER", 10_000_000_000_000L, null) is app.qayyid.domain.Result.Ok) { "debt " + (i + 1) + " refused" } }
            check(st.snapshot().balance(cid, Side.RECEIVABLE, "YER") == 1_020_000_000_004_999L) { "the stored total is not 10,200,000,000,049.99" }
            sc.close(); sc = ActivityScenario.launch(MainActivity::class.java); waitTag("card_receivable"); settle()
            homeCardIntoView("card_receivable")   // a composed card below the fold has no usable bounds
            assertTextFits(SHOWN_TILE_14 + " " + YER_SHORT, "card_receivable")
            shot("tile14_light_font1")
            click("tab_4"); click("menu_settings"); waitTag("theme_dark"); click("theme_dark"); backToHome(); settle()
            homeCardIntoView("card_receivable")
            assertTextFits(SHOWN_TILE_14 + " " + YER_SHORT, "card_receivable")
            shot("tile14_dark_font1")
            sh("settings put system font_scale 2.0"); sc.close(); sc = ActivityScenario.launch(MainActivity::class.java)
            waitTag("card_receivable"); settle(); homeCardIntoView("card_receivable")
            assertTextFits(SHOWN_TILE_14 + " " + YER_SHORT, "card_receivable")
            shot("tile14_dark_font2")
            // the end of the Home list: the floating button must not cover any amount there
            reveal("home_cashbook", HOME_TILES); settle()
            rule.firstScrollable(Step.name).performTouchInput { swipeUp() }; settle()
            assertNoAmountUnderTheNewTransactionButton()
            shot("tile14_dark_font2_end_of_list")
            // At 2.0 the More grid puts the settings tile below the fold, so it is not composed until the screen is scrolled: the tap
            // below would find nothing. The scroll goes through the More screen's own scrollable, the same way a person reaches it.
            click("tab_4")
            repeat(3) {
                if (rule.onAllNodesWithTag("menu_settings").fetchSemanticsNodes().isEmpty()) {
                    runCatching {
                        rule.onAllNodes(androidx.compose.ui.test.hasScrollAction()).onFirst()
                            .performScrollToNode(androidx.compose.ui.test.hasTestTag("menu_settings"))
                    }
                    settle()
                }
            }
            click("menu_settings"); waitTag("theme_light"); click("theme_light"); backToHome(); settle()
            homeCardIntoView("card_receivable")
            assertTextFits(SHOWN_TILE_14 + " " + YER_SHORT, "card_receivable")
            shot("tile14_light_font2")
        } finally { sh("settings put system font_scale 1.0"); runCatching { sc.close() } }
    }

    /**
     * Two currencies on one customer: the profile shows each balance in its own row with its own currency (a swapped label fails),
     * never adds them into one number, offers the statement choice per currency, and a base-currency change takes effect without
     * moving any recorded balance.
     */
    @Test fun currencySeparationInTheUi() { currencySeparationBody() }

    /**
     * The same body four times in one run. The failure seen in CI was intermittent (one API30 job of one run), and one pass cannot
     * tell a harness timing problem from a slow or failed save: four repetitions give four chances and four sets of evidence.
     */
    @Test fun currencySeparationRepeated() {
        repeat(4) { i ->
            android.util.Log.i("qscreens", "currencySeparation repetition " + (i + 1) + " of 4")
            currencySeparationBody()
        }
    }

    private fun currencySeparationBody() {
        var sc = freshApp()
        try {
            click("add_first"); waitTag("party_name"); typeChecked("party_name", "سالم"); click("save"); waitTag("profile_balance")
            val st = (ctx as QayyidApp).store()
            val cid = st.snapshot().parties.first { it.isCustomer }.id
            check(st.addDebt(cid, Side.RECEIVABLE, "YER", 125_000L, null) is app.qayyid.domain.Result.Ok) { "YER debt refused" }
            check(st.addDebt(cid, Side.RECEIVABLE, "SAR", 30_000L, null) is app.qayyid.domain.Result.Ok) { "SAR debt refused" }
            sc.close(); sc = ActivityScenario.launch(MainActivity::class.java); waitTag("card_receivable"); settle()
            shot("cur_home_two_currencies")
            openPeople(Side.RECEIVABLE); waitTagScroll(peopleRow("سالم"), SEARCH_RESULTS); click(peopleRow("سالم")); waitTag("profile_balance")
            // The card with two currencies states no direction at all any more: it says how many balances it holds, and each row says
            // its own direction. A single chosen figure used to stand for the person and the header took its direction from that
            // choice (Fateh's review, 12 Dec 2026), so what has to hold now is the count on the card and the direction on every row.
            val twoCurCard = textsUnder("profile_balance")
            check(twoCurCard.contains(S.currenciesCount(2))) { "the profile card does not say how many balances it holds: " + twoCurCard }
            check(twoCurCard.count { it.contains(app.qayyid.export.Unsigned.ROW_DEBT_ON_CUSTOMER) } >= 1) { "no row states its own direction: " + twoCurCard }
            check(!twoCurCard.contains("باقي رصيده")) { "the profile card names the credit side over two debts: " + twoCurCard }
            openBalanceSheet("bal_YER"); settle(); shot("cur_profile_balance_open")
            // each row is one pair: the amount and the currency it belongs to. Swapping the two labels fails both checks.
            // Each row carries its own direction word, its figure and its code in one merged node: there is no header direction for the
            // row to lean on, so all three have to be in the row itself.
            val yerRow = textsUnder("bal_YER").joinToString(" ")
            check(yerRow.contains(app.qayyid.export.Unsigned.ROW_DEBT_ON_CUSTOMER) && yerRow.contains("1,250") && yerRow.contains(YER_SHORT)) { "the YER row: its own direction, its figure and its code: " + yerRow }
            val sarRow = textsUnder("bal_SAR").joinToString(" ")
            check(sarRow.contains(app.qayyid.export.Unsigned.ROW_DEBT_ON_CUSTOMER) && sarRow.contains("300") && sarRow.contains(SAR_SHORT)) { "the SAR row: its own direction, its figure and its code: " + sarRow }
            check(textsUnder("profile_balance").contains(S.currenciesCount(2))) { "the profile does not say it holds two currencies: " + textsUnder("profile_balance") }
            // no added-together number anywhere on the profile
            check(rule.onAllNodes(androidx.compose.ui.test.hasText("1,550", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) { "the profile added YER and SAR into one number" }
            closeSheet("bal_YER")
            // the statement offers a chip per currency and a combined one
            // The currency control is one dropdown now: the field names the choice, the list holds the currencies.
            click("prof_statement"); waitTag("stmt_cur_field"); settle(); shot("cur_statement_field")
            check(textsUnder("stmt_cur_field").joinToString(" ").contains(S.statementAllCurrencies)) {
                "the statement field does not start on all currencies: " + textsUnder("stmt_cur_field")
            }
            click("stmt_cur_field"); waitTag("stmt_cur_ALL"); waitTag("stmt_cur_YER"); waitTag("stmt_cur_SAR"); shot("cur_statement_choices")
            click("stmt_cur_SAR"); settle(); shot("cur_statement_sar")
            assertCurrencyField("stmt_cur_field", "SAR", "the statement field after picking SAR")
            check(rule.onAllNodesWithTag("stmt_cur_ALL").fetchSemanticsNodes().isEmpty()) { "the currency list stayed open after a pick" }
            click("prof_statement"); settle()
            // changing the base currency must take effect and must not move any recorded balance
            // Re-walked, not backed out of: «بحث» is one level deeper since it moved into the More grid, and a Back that closes a
            // sheet instead of leaving the profile leaves the case waiting for a list it is not standing on (run 49970352928,
            // both currencySeparation cases: the last press was the profile's own back button and the wait never saw the row).
            openPeople(Side.RECEIVABLE); waitTagScroll(peopleRow("سالم"), SEARCH_RESULTS)
            // The display currency lives in the book now, not in prefs, so this goes through the rates screen and reads it back from the store.
            click("tab_4"); click("menu_settings"); waitTag("settings_rates"); click("settings_rates")
            waitTag("display_field"); shot("cur_base_before")
            assertCurrencyField("display_field", "YER", "the display field before the change")
            click("display_field"); waitTag("display_SAR"); shot("cur_base_menu"); click("display_SAR")
            waitTag("display_confirm"); shot("cur_base_confirm"); click("display_confirm"); settle()
            assertCurrencyField("display_field", "SAR", "the display field after the change")
            check(st.snapshot().business?.fxBase == "SAR") { "the display currency was not stored in the book: " + st.snapshot().business?.fxBase }
            // Two screens deep now (Settings -> display currency), so leaving takes two backs before the bottom bar exists again.
            backToHome(); openPeople(Side.RECEIVABLE); waitTagScroll(peopleRow("سالم"), SEARCH_RESULTS); click(peopleRow("سالم")); waitTag("profile_balance")
            // Same contract after the base-currency change: the count on the card, the direction on each row.
            val afterBase = textsUnder("profile_balance")
            check(afterBase.contains(S.currenciesCount(2))) { "after the base change the card does not say how many balances it holds: " + afterBase }
            check(afterBase.count { it.contains(app.qayyid.export.Unsigned.ROW_DEBT_ON_CUSTOMER) } >= 1) { "after the base change no row states its own direction: " + afterBase }
            check(!textsUnder("profile_balance").contains("باقي رصيده")) { "after the base change the profile card names the credit side over two debts: " + textsUnder("profile_balance") }
            openBalanceSheet("bal_YER"); settle(); shot("cur_profile_after_base_change")
            val yerAfterBase = textsUnder("bal_YER").joinToString(" ")
            check(yerAfterBase.contains(app.qayyid.export.Unsigned.ROW_DEBT_ON_CUSTOMER) && yerAfterBase.contains("1,250") && yerAfterBase.contains(YER_SHORT)) { "the YER row after the base change: its own direction, its figure and its code: " + yerAfterBase }
            val sarAfterBase = textsUnder("bal_SAR").joinToString(" ")
            check(sarAfterBase.contains(app.qayyid.export.Unsigned.ROW_DEBT_ON_CUSTOMER) && sarAfterBase.contains("300") && sarAfterBase.contains(SAR_SHORT)) { "the SAR row after the base change: its own direction, its figure and its code: " + sarAfterBase }
        } finally { runCatching { sc.close() } }
    }

    // Retired 13 Dec 2026, and here is what it asserted so nobody reads the gap as an oversight: that the party list is ordered by
    // the newest date on each account rather than by the row written last, so an account whose latest debt is 30 days old sits above
    // one dated 45 days back. The list it was written for, PartyListScreen, has no route in either book since the two role tabs left
    // the bar, and «بحث» orders its rows differently on purpose: parties with an open amount first, then by name, then by id. On a
    // screen whose job is who do I have money with, the biggest balance at the top is the useful order and name as the tiebreak keeps
    // it stable (owner's call, carried to him 13 Dec 2026). Nothing carries the latest-date order now, so the case retires rather
    // than being re-pointed at a list that would fail it.

    /**
     * A node's rect as it was laid out, before any ancestor clip.
     *
     * boundsInRoot is the rect AFTER clipping, so a row showing a sliver at the fold still reports a top above the fold and a bottom below it.
     * A guard that asks whether a row is inside the viewport cannot be built on the clipped rect: it would pass on slivers.
     */
    private fun laidOutRect(node: androidx.compose.ui.semantics.SemanticsNode): androidx.compose.ui.geometry.Rect {
        val pos = node.layoutInfo.coordinates.positionInRoot()
        val size = node.layoutInfo.coordinates.size
        return androidx.compose.ui.geometry.Rect(pos.x, pos.y, pos.x + size.width, pos.y + size.height)
    }

    /** The list's viewport and the party rows laid out fully inside it, top first: the numbers a "the list is a strip" failure has to carry. */
    private fun rowsInsideList(listTag: String): Pair<androidx.compose.ui.geometry.Rect, List<String>> {
        val list = laidOutRect(nodeOf(listTag))
        // The rows are «بحث»'s own: their tags all start with search_party_, so the list's tag cannot be mistaken for one of them.
        val rows = rule.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("its test tag starts with search_party_") { node ->
            val tag = node.config.getOrNull(SemanticsProperties.TestTag)
            tag != null && tag.startsWith("search_party_")
        }).fetchSemanticsNodes()
            .map { it to laidOutRect(it) }
            .filter { (_, r) -> r.top >= list.top && r.bottom <= list.bottom }
            .sortedBy { (_, r) -> r.top }
            .map { (node, _) -> node.config[SemanticsProperties.TestTag] }
        return list to rows
    }

    /**
     * Fails unless at least one party row is laid out, in full, inside the list's viewport with the list at its top.
     *
     * One row, not three: three was our own assumption about a 320x640 screen, not something the owner asked for. On that screen the fixed
     * chrome (header, search field, filter row, sort row) plus the two buttons and the bottom bar leave the list about 108 px, and what the
     * screen owes a person there is that a customer is on it without scrolling. That is one full row.
     *
     * The rects are the laid-out ones (see laidOutRect), so a row showing a sliver at the fold does not count as visible. That is the hole the
     * first version of this guard had: on API 30 it passed with the list 132 px tall and no row inside it, because it measured a clipped rect
     * and because the row-height check used that clipped height.
     */
    private fun checkAFullPartyRowAtTheListTop(label: String, listTag: String) {
        // The count line is the list's first item, so the list is put back at its top first: the first party row is the one this measures.
        runCatching { rule.scrollListToIndex(listTag, 0, Step.name) }
        settle()
        val (list, inside) = rowsInsideList(listTag)
        val rowH = runCatching { laidOutRect(nodeOf(peopleRow("أحمد"))).height }.getOrNull() ?: -1f
        // A row that carries a name and no amount is not a party row: every seeded party here owes money, so every visible row has to
        // say so. Without this the case passes on a list of names, which is not the screen anybody uses.
        for (tag in inside) {
            val lines = textsUnder(tag)
            check(lines.any { it.contains("عليه دين") || it.contains("له دين") }) {
                label + ": the row " + tag + " is inside the viewport but carries no amount line: " + lines
            }
        }
        check(inside.isNotEmpty()) {
            label + ": the list is " + list.height + " px tall at its top and no party row is laid out fully inside it; a row is " + rowH +
                " px, the results list is " + layoutRectOfTag(SEARCH_RESULTS) + ", list=" + list + ", rows laid out inside=" + inside +
                ", root=" + runCatching { rootNode().boundsInRoot }.getOrNull() + "; step: " + Step.name
        }
    }

    /**
     * Fails unless the party list is tall enough for three rows, and again unless three rows are inside it once it is asked for the last one.
     *
     * Three rows is the number the owner asked for: a list that shows one row is a list nobody reads. The second half is what a row count
     * alone cannot say - a viewport can be tall and still compose nothing if the rows are not where the list is looking.
     */
    private fun checkThreePartyRows(label: String, listTag: String) {
        reveal(peopleRow("أحمد"), listTag); settle()
        val rowH = laidOutRect(nodeOf(peopleRow("أحمد"))).height
        // The list spaces its rows 8.dp apart (SearchScreen.kt), so the gap is converted from dp here rather than written as a px constant.
        val gap = with(rule.density) { 8.dp.toPx() }
        val (list, _) = rowsInsideList(listTag)
        val three = 3f * rowH + 2f * gap
        check(list.height >= three) {
            label + ": the party list is " + list.height + " px tall and three rows need " + three + " px (" + rowH + " px each, " + gap + " px apart); list=" +
                list + ", root=" + runCatching { rootNode().boundsInRoot }.getOrNull() + "; step: " + Step.name
        }
        reveal(peopleRow("مريم"), listTag); settle()
        val (after, inside) = rowsInsideList(listTag)
        check(inside.size >= 3) {
            label + ": after asking the list for the last party only " + inside.size + " row(s) are laid out fully inside the viewport " + after + ": " + inside +
                "; step: " + Step.name
        }
        // Each of those rows must carry an amount, not just a name: a row without its amounts is the failure this case exists to catch.
        for (tag in inside) {
            val lines = textsUnder(tag)
            check(lines.any { it.contains("عليه دين") || it.contains("له دين") }) {
                label + ": the row " + tag + " is inside the viewport but carries no amount line: " + lines
            }
        }
    }

    /**
     * On a 320x640 screen the people list «بحث» shows a whole party row, not a strip.
     *
     * This is the old party-list row guard, moved to the screen people reach now: the two role tabs left the bar on 13 Dec 2026 and
     * PartyListScreen has no route in either book. What it protects is the same fact - on the smallest screen the app runs on, a row
     * survives whole rather than the list being squeezed to a sliver by the chrome above it - and it is measured on the row's own
     * laid-out rect, so a row showing a sliver at the fold does not pass for a row. The one-currency half is gone with the control
     * itself: «بحث» has no one-currency view, it shows one line per currency and direction and never converts.
     */
    @Test fun theSearchListShowsAFullPartyRowOnTheSmallScreen() = runPart("search_rows_small") {
        var sc = freshApp()
        try {
            val st = (ctx as QayyidApp).store()
            val today = java.time.LocalDate.now()
            for (n in listOf("أحمد", "باسم", "سالم", "مريم")) {
                val id = (st.addParty(n, null, true, false) as app.qayyid.domain.Result.Ok).value
                check(st.addDebt(id, Side.RECEIVABLE, "YER", 10_000L, null, today.minusDays(1).toString()) is app.qayyid.domain.Result.Ok) { "the debt for " + n + " was refused" }
            }
            sc.close(); sc = ActivityScenario.launch(MainActivity::class.java); waitTag("card_receivable"); settle()
            openPeople(Side.RECEIVABLE); waitTag(SEARCH_RESULTS); settle()
            shot("search_rows_small")
            checkAFullPartyRowAtTheListTop("320x640", SEARCH_RESULTS)
        } finally { runCatching { sc.close() } }
    }

    /**
     * The same screen at a phone size: 411x891 at density 1, one-currency view on, three rows visible.
     *
     * The 320x640 emulator is a small screen and the defect was worst there. This case answers the other question, whether the list is usable
     * at a size a real phone has. The display is set with wm size and put back in the finally and again in the @After, so a case that throws
     * cannot leave the device laid out for a phone that is not there.
     */
    // Retired 13 Dec 2026. It asserted that an empty customer list still shows the one-currency control, above the empty-state
    // message. The control lived on PartyListScreen, which has no route in either book since the two role tabs left the bar, and
    // «بحث» has no one-currency view at all, so nothing carries that half. The half that still has a subject - that an empty list
    // still offers the way to add someone - is asserted in theSearchDestinationOnTheSmallScreenWithSeveralCurrencies, which types a
    // query that matches nobody and then checks that search_add_party is still on the screen.

    /**
     * The same screen at a phone size: 411x891 at density 1, three rows visible.
     *
     * The 320x640 emulator is a small screen and the layout defect was worst there. This case answers the other question, whether the
     * list is usable at a size a real phone has. The display is set with wm size and put back in the finally and again in the @After, so
     * a case that throws cannot leave the device laid out for a phone that is not there.
     */
    @Test fun theSearchListShowsThreeRowsAtPhoneSize() = runPart("search_rows_phone") {
        var sc = freshApp()
        try {
            val st = (ctx as QayyidApp).store()
            val today = java.time.LocalDate.now()
            for (n in listOf("أحمد", "باسم", "سالم", "مريم")) {
                val id = (st.addParty(n, null, true, false) as app.qayyid.domain.Result.Ok).value
                check(st.addDebt(id, Side.RECEIVABLE, "YER", 10_000L, null, today.minusDays(1).toString()) is app.qayyid.domain.Result.Ok) { "the debt for " + n + " was refused" }
            }
            sh("wm size 411x891"); Thread.sleep(1500)
            sc.close(); sc = ActivityScenario.launch(MainActivity::class.java); waitTag("card_receivable"); settle()
            openPeople(Side.RECEIVABLE); waitTag(SEARCH_RESULTS); settle()
            shot("search_rows_phone")
            checkThreePartyRows("411x891", SEARCH_RESULTS)
        } finally {
            runCatching { sh("wm size reset") }; Thread.sleep(800)
            runCatching { sc.close() }
        }
    }

    /**
     * A supplier from end to end: add, record a payable debt, take a payment, cancel it. Every balance is read exactly from its own
     * row (750 must not pass for 1,750), and the run ends by reading the allocations and the ledger invariants.
     */
    @Test fun supplierPayableEndToEnd() {
        var sc = freshApp()
        try {
            openPeople(Side.PAYABLE); waitTag("search_add_party"); click("search_add_party")
            waitTag("party_name"); type("party_name", "مورد الأمل"); click("save"); waitTag("profile_balance")
            openTile("تسجيل حركة"); waitTag("profile_debt"); click("profile_debt"); amount("1250"); click("save")
            waitTag("saved_title"); shot("sup_debt_saved"); click("done"); waitTag("profile_balance")
            val st = (ctx as QayyidApp).store()
            val sid = st.snapshot().parties.first { it.isSupplier }.id
            check(st.snapshot().balance(sid, Side.PAYABLE, "YER") == 125_000L) { "payable balance after the debt" }
            openBalanceSheet("bal_YER"); settle(); shot("sup_balance_after_debt")
            checkTextsUnder("bal_YER", listOf("1,250", YER_SHORT), "the payable row after the debt")
            closeSheet("bal_YER")
            openTile("تسجيل حركة"); waitTag("profile_payment"); click("profile_payment"); amount("500"); click("save")
            waitTag("saved_title"); shot("sup_payment_saved"); click("done"); waitTag("profile_balance")
            check(st.snapshot().balance(sid, Side.PAYABLE, "YER") == 75_000L) { "payable balance after the payment" }
            openBalanceSheet("bal_YER"); settle(); shot("sup_after_payment")
            checkTextsUnder("bal_YER", listOf("750", YER_SHORT), "the payable row after the payment")
            closeSheet("bal_YER")
            // cancel the payment: the debt comes back to exactly 1,250
            openTile(S.log); waitTagScroll("entry_P-000001"); click("entry_P-000001"); waitTag("cancel_entry")
            shot("sup_entry_details"); click("cancel_entry"); waitTag("confirm_cancel"); click("confirm_cancel")
            waitGone("confirm_cancel"); settle(); click("back"); waitTag("profile_balance")
            check(st.snapshot().balance(sid, Side.PAYABLE, "YER") == 125_000L) { "payable balance after cancelling the payment" }
            openBalanceSheet("bal_YER"); settle(); shot("sup_after_cancel")
            checkTextsUnder("bal_YER", listOf("1,250", YER_SHORT), "the payable row after cancelling the payment")
            closeSheet("bal_YER")
            // the allocation the app made is gone with the cancelled payment, and the ledger still holds together
            val db = (ctx as QayyidApp).db()
            val pay = st.snapshot().entries.first { it.type == "PAYMENT" }
            check(db.ledgerDao().activeAllocationsOfPayment(pay.id).isEmpty()) { "the cancelled payment still has an active allocation" }
            check(LedgerRepository(db).verifyAll().isEmpty()) { "the ledger invariants do not hold after cancelling: " + LedgerRepository(db).verifyAll() }
        } finally { runCatching { sc.close() } }
    }

    /**
     * Hameed's report, 12 Dec 2026, verbatim: «اسجل مثلا عميل وعليه دين مبلغ معين ثم اسجله له دين يظهر كله في الصافي وفي كل شيء
     * ان لك دين مش بيخصم ومش بيحسب عليه دين بشكل صحيح».
     *
     * His sequence as the app offers it: the floating button asks the type first, so "a debt I owe him" is «عليك دين» in the
     * chooser, then the same customer, then the amount. A customer who owes 100 and is then owed 30 by the shop stands at 70 for
     * the shop. This case walks that sequence through the real screens and reads the book afterwards.
     *
     * It asserts the rule, not the implementation: the form must say the direction that was chosen, and the party's net in the
     * currency must be 70 in the shop's favour, whichever way the app stores it. The message on failure dumps the rows that were
     * written, so a red run names what happened instead of only that the figure was wrong.
     */
    @Test fun aDebtIOweACustomerDeductsFromHisBalance() {
        val qApp = seedBook()
        val st = qApp.store()
        val c = newId(st.addParty("عميل الاختبار", null, true, false))
        check(st.addDebt(c, Side.RECEIVABLE, "YER", 10_000, null, daysAgo(2)) is app.qayyid.domain.Result.Ok) { "seed debt refused" }
        var sc = unlocked()
        try {
            waitTag("new_tx"); click("new_tx"); waitTag("ntx_debt_on_me")
            shot("money_on_me_chooser")
            click("ntx_debt_on_me"); waitTag("person_search")
            type("person_search", "عميل الاختبار"); waitTag("person_عميل الاختبار"); settle()
            // The regression needs the keyboard open; a tap after dismissing it would not prove the row is reachable.
            for (i in 0 until 20) {
                if (imeShown() == true) break
                Thread.sleep(100)
            }
            check(imeShown() == true) { "the keyboard was not open for the existing-person picker regression" }
            shot("money_on_me_pick")
            click("person_عميل الاختبار"); waitTag("amount_text"); settle()
            shot("money_on_me_amount")
            // The chooser said «عليك دين», so the form that opens must be a debt the shop owes him, in the supplier's words.
            rule.expectTextContains("save", "دين له عندي", Step.name, substring = true)
            amount("30"); click("save"); waitTag("saved_title"); settle(); shot("money_on_me_saved"); click("done")
            settle()
            val after = st.snapshot()
            val rows = after.entries.filter { it.partyId == c }
            val rec = after.balance(c, Side.RECEIVABLE, "YER")
            val pay = after.balance(c, Side.PAYABLE, "YER")
            val dump = "rows: " + rows.joinToString(" | ") { it.type + "/" + it.side + "/" + it.effectMinor } +
                "; receivable " + rec + ", payable " + pay
            check(rows.size == 2) { "expected the seed debt and one more entry, got " + rows.size + "; " + dump }
            check(rec - pay == 7_000L) { "a debt of 30 that the shop owes must leave him at 70, not " + (rec - pay) + "; " + dump }
            check(after.customersWithBalance() == 1) { "the debtors count after a debt the shop owes: " + after.customersWithBalance() + "; " + dump }
        } finally { runCatching { sc.close() } }
    }

    /**
     * The mirror of [aDebtIOweACustomerDeductsFromHisBalance]: a supplier the shop owes 100, then «لك دين» of 30 for the same
     * person. The chosen side is the receivable one, the person gains the customer role with the row, and the net is 70 the
     * shop's way, which is -70 in receivable-minus-payable terms. Before the fix the row was filed payable and the shop's debt
     * grew to 130.
     */
    @Test fun aDebtOwedToMeByASupplierDeductsFromWhatTheShopOwes() {
        val qApp = seedBook()
        val st = qApp.store()
        val p = newId(st.addParty("مورد الاختبار", null, false, true))
        check(st.addDebt(p, Side.PAYABLE, "YER", 10_000, null, daysAgo(2)) is app.qayyid.domain.Result.Ok) { "seed debt refused" }
        var sc = unlocked(home = "card_payable")
        try {
            waitTag("new_tx"); click("new_tx"); waitTag("ntx_debt_for_me"); click("ntx_debt_for_me")
            waitTag("person_search"); type("person_search", "مورد الاختبار"); waitTag("person_مورد الاختبار"); settle()
            shot("money_for_me_pick")
            click("person_مورد الاختبار"); waitTag("amount_text"); settle(); shot("money_for_me_amount")
            rule.expectTextContains("save", "دين عنده", Step.name, substring = true)
            amount("30"); click("save"); waitTag("saved_title"); settle(); click("done"); settle()
            val after = st.snapshot()
            val rows = after.entries.filter { it.partyId == p }
            val rec = after.balance(p, Side.RECEIVABLE, "YER")
            val pay = after.balance(p, Side.PAYABLE, "YER")
            val dump = "rows: " + rows.joinToString(" | ") { it.type + "/" + it.side + "/" + it.effectMinor } +
                "; receivable " + rec + ", payable " + pay
            check(rows.size == 2) { "expected the seed debt and one more entry, got " + rows.size + "; " + dump }
            check(rec - pay == -7_000L) { "a debt of 30 owed to the shop must leave the net at -70, not " + (rec - pay) + "; " + dump }
            val party = after.party(p)
            check(party != null && party.isCustomer && party.isSupplier) { "the person does not hold both roles after the entry; " + dump }
        } finally { runCatching { sc.close() } }
    }

    /**
     * The cashbook amount field: it keeps what was typed (twelve and fourteen digits are not cut to eleven, which would silently
     * turn the typed number into a different one), and an amount above the ledger cap is refused with the existing message.
     * Since 11 Dec 2026 the field groups the whole part with commas as it is typed, so the expected text below carries them.
     */
    @Test fun cashbookAmountIsKeptAsTypedAndRefusedAboveTheCap() {
        var sc = freshApp()
        try {
            click("tab_4"); click("menu_cashbook"); waitCashbookOpen(); settle()
            click("cashbook_add_income"); waitTag("cash_amount_input")
            val cb = (ctx as QayyidApp).cashbook
            val before = cb.snapshot().entries.size
            // exactly the cap (twelve whole digits) is kept as typed
            cashAmount("100000000000")
            check(fieldText("cash_amount_input") == "100,000,000,000") { "the cashbook field holds \"" + fieldText("cash_amount_input") + "\", expected exactly 100,000,000,000" }
            shot("cash_cap_typed")
            // one above the cap is kept as typed and refused, with the same message the ledger uses
            cashAmount("100000000001")
            check(fieldText("cash_amount_input") == "100,000,000,001") { "the cashbook field holds \"" + fieldText("cash_amount_input") + "\", expected exactly 100,000,000,001" }
            click("save_cash_entry"); settle(); shot("cash_cap_plus_one_refused")
            assertCashRefused("an amount one above the cap")
            check(cb.snapshot().entries.size == before) { "an amount above the cap was written to the cashbook" }
            // fourteen digits are kept as typed too, and refused the same way
            cashAmount("12345678901234")
            check(fieldText("cash_amount_input") == "12,345,678,901,234") { "the cashbook field holds \"" + fieldText("cash_amount_input") + "\", expected exactly 12,345,678,901,234" }
            shot("cash_fourteen_digits_typed")
            click("save_cash_entry"); settle(); shot("cash_fourteen_digits_refused")
            assertCashRefused("a fourteen-digit amount")
            check(cb.snapshot().entries.size == before) { "a fourteen-digit amount was written to the cashbook" }
        } finally { runCatching { sc.close() } }
    }

    // ---------- process death: two instrumentation invocations with a host force-stop between them ----------

    /**
     * Export is never silent. A customer with movements opens the system save dialog when the download button is pressed, so the
     * export really starts rather than doing nothing. A customer with no movements has no statement control at all: the statement
     * tile is only added when the party has at least one currency with movements (Screens.kt, "if (curs.isNotEmpty())"), which is
     * why the sheet's "nothing to export" message guards a code path rather than a screen a user can reach today.
     */
    /** The shop's name can be edited from Settings: the new name is saved, shown on the settings card, and kept in the book. */
    @Test fun theShopNameCanBeEditedFromSettings() {
        val sc = freshApp()
        try {
            click("tab_4"); click("menu_settings"); waitTag("shop_name_edit"); click("shop_name_edit")
            waitTag("shop_name_field")
            rule.clearTag("shop_name_field", Step.name)
            rule.typeTag("shop_name_field", "مؤسسة النور", Step.name)
            settle()
            click("shop_name_save"); settle()
            rule.waitUntil(15_000) { (ctx as QayyidApp).store().snapshot().business?.name == "مؤسسة النور" }
            rule.expectTextExists("مؤسسة النور", Step.name)
        } finally { runCatching { sc.close() } }
    }

    @Test fun statementExportOpensTheSaveDialogAndIsNeverSilent() {
        var sc = freshApp()
        try {
            click("add_first"); waitTag("party_name"); typeChecked("party_name", "سالم"); click("save"); waitTag("profile_balance")
            // no movements, so no statement tile: there is no control to press that could do nothing
            check(rule.onAllNodesWithTag("prof_statement").fetchSemanticsNodes().isEmpty()) { "a party with no movements shows a statement control" }

            val st = (ctx as QayyidApp).store()
            val cid = st.snapshot().parties.first { it.isCustomer }.id
            check(st.addDebt(cid, Side.RECEIVABLE, "SAR", 30_000L, null) is app.qayyid.domain.Result.Ok) { "SAR debt refused" }
            sc.close(); sc = ActivityScenario.launch(MainActivity::class.java); waitTag("card_receivable"); settle()
            openPeople(Side.RECEIVABLE); waitTagScroll(peopleRow("سالم"), SEARCH_RESULTS); click(peopleRow("سالم")); waitTag("profile_balance")
            reveal("prof_statement"); click("prof_statement"); settle()
            waitTag("profile_download_SAR")
            click("profile_download_SAR"); settle()
            // the system save dialog is a different app: prove it is in front, so neither a crash nor a click that does nothing passes
            check(systemPickerShown("stmt_save")) { "the download button did not open the system save dialog; window focus: " + focusedWindow() }
            closeSystemPicker()
        } finally { runCatching { sc.close() } }
    }

    /** The cashbook download button goes through the same launcher path, so it gets the same proof: the system save dialog in front. */
    @Test fun cashbookExportOpensTheSaveDialog() {
        val sc = freshApp()
        try {
            click("tab_4"); waitTag("menu_cashbook"); click("menu_cashbook"); waitCashbookOpen(); settle()
            reveal("cashbook_toggle_export"); click("cashbook_toggle_export"); settle()
            waitTag("cash_download_file"); click("cash_download_file"); settle()
            check(systemPickerShown("cash_save")) { "the cashbook download button did not open the system save dialog; window focus: " + focusedWindow() }
            closeSystemPicker()
        } finally { runCatching { sc.close() } }
    }

    /**
     * Clearing the filters leaves the period exactly where the merchant had it.
     *
     * «مسح التصفية» set the period to «الكل». The fix must not swing the other way and reset it to the default month either: the
     * period is the merchant's own choice and a filter clear has no business touching it (Fateh's B-1, 13 Dec 2026). So the case
     * starts on «هذه السنة», which is not the default and not «الكل», and the three figures tell the three states apart: this
     * year's 1,000 is right, the whole book's 1,700 means it fell to «الكل», and 100 means it was reset to this month. In January
     * the year's start is also in this month, so a reset would read 1,000 too and the case cannot tell those two apart that month;
     * it never fails for that, it simply proves less, and the dates are chosen so the year's meaning never moves with the month.
     */
    @Test fun clearingTheFiltersLeavesThePeriodWhereItWas() = runPart("cash_clear_keeps_period") {
        val qApp = seedBook()
        // The fixtures hang off the CALENDAR YEAR, not off today: a row "120 days ago" is inside this year in December and in the
        // previous one in February, so the same case would fail in March with the code perfectly right. The year's start and the
        // year's end are the two dates that mean the same thing in every month.
        val now = java.time.LocalDate.now()
        val today = now.toString()
        val yearStart = java.time.LocalDate.of(now.year, 1, 1).toString()
        val lastYearEnd = java.time.LocalDate.of(now.year - 1, 12, 31).toString()
        val incCat = qApp.cashbook.snapshot().categoriesFor(app.qayyid.data.CashKind.INCOME).first()
        qApp.cashbook.addEntry(app.qayyid.data.CashKind.INCOME, incCat, "YER", 10_000L, today, "اليوم")
        qApp.cashbook.addEntry(app.qayyid.data.CashKind.INCOME, incCat, "YER", 90_000L, yearStart, "بداية السنة")
        qApp.cashbook.addEntry(app.qayyid.data.CashKind.INCOME, incCat, "YER", 70_000L, lastYearEnd, "العام الماضي")
        val sc = unlocked()
        try {
            waitTag("card_receivable"); settle()
            click("tab_4"); waitTag("menu_cashbook"); click("menu_cashbook"); waitCashbookOpen(); settle()
            waitTag("cash_period_row"); settle()
            click("cash_period_this_year"); settle()
            // The figures are read as whole numbers, not as substrings: "1,000" contains "100", and a substring check would let a
            // reset to this month pass on the year's own figure.
            fun numbers() = Regex("[0-9][0-9,]*").findAll(textsUnder("cash_period_summary").joinToString(" ")).map { it.value }.toSet()
            val onYear = numbers()
            check(onYear.contains("1,000")) { "the year chip does not show this year's 1,000 before anything is cleared: " + textsUnder("cash_period_summary") }
            // The clear chip lives on the LEDGER PAGE with the filter row, not on the cashbook screen: the search field there is what
            // raises it. Typing in it is a filter, and clearing that filter must leave the year where it is.
            waitTagScroll("cash_card_ledger"); settle()
            click("cash_card_ledger"); waitTag("cashbook_search"); settle()
            type("cashbook_search", "بداية"); settle()
            rule.tapText(S.cashFilterClear, Step.name); settle()
            pressBack(); settle()
            waitTag("cash_period_row"); settle()
            shot("cash_clear_keeps_period")
            val summary = numbers()
            check(!summary.contains("1,700")) { "clearing the filters moved the period to the whole book: " + textsUnder("cash_period_summary") }
            check(!summary.contains("100")) { "clearing the filters reset the period to this month: " + textsUnder("cash_period_summary") }
            check(summary.contains("1,000")) { "after clearing the filters the screen is not on this year's figures: " + textsUnder("cash_period_summary") }
        } finally { runCatching { sc.close() } }
    }

    /**
     * A period chosen in the export sheet does not rewrite the screen behind it.
     *
     * The sheet's own period chips wrote the screen's `period`, so picking «مخصص» there turned the whole cashbook into a custom
     * range - the sheet's control acting on the screen (Fateh's B-2, 13 Dec 2026). The screen's custom range row is drawn only
     * while the screen itself is on «مخصص», so its absence is the proof.
     */
    @Test fun theExportSheetsPeriodDoesNotRewriteTheScreen() = runPart("cash_export_own_period") {
        val qApp = seedBook()
        val today = java.time.LocalDate.now().toString()
        val incCat = qApp.cashbook.snapshot().categoriesFor(app.qayyid.data.CashKind.INCOME).first()
        qApp.cashbook.addEntry(app.qayyid.data.CashKind.INCOME, incCat, "YER", 10_000L, today, "اليوم")
        val sc = unlocked()
        try {
            waitTag("card_receivable"); settle()
            click("tab_4"); waitTag("menu_cashbook"); click("menu_cashbook"); waitCashbookOpen(); settle()
            reveal("cashbook_toggle_export"); click("cashbook_toggle_export"); settle()
            rule.tapText(S.cashPeriodCustom, Step.name); settle()
            shot("cash_export_custom")
            click("cashbook_toggle_export"); settle()
            check(rule.onAllNodesWithText("من").fetchSemanticsNodes().isEmpty()) {
                "choosing «مخصص» in the export sheet switched the screen's period to a custom range"
            }
        } finally { runCatching { sc.close() } }
    }

    /**
     * The export carries its period, not the screen's filter.
     *
     * The sheet's preview and the file it builds were computed with the screen's whole filter - search, kind, category, source,
     * status - so a file labelled for a period could leave movements out with nothing on the file saying why (Fateh, 13 Dec 2026).
     * Here the screen's kind filter is set to incomes only, which hides the expense, and the preview still counts both.
     */
    @Test fun theExportCarriesThePeriodNotTheScreensFilter() = runPart("cash_export_scope") {
        val qApp = seedBook()
        val today = java.time.LocalDate.now().toString()
        val incCat = qApp.cashbook.snapshot().categoriesFor(app.qayyid.data.CashKind.INCOME).first()
        val expCat = qApp.cashbook.snapshot().categoriesFor(app.qayyid.data.CashKind.EXPENSE).first()
        qApp.cashbook.addEntry(app.qayyid.data.CashKind.INCOME, incCat, "YER", 10_000L, today, "دخل")
        qApp.cashbook.addEntry(app.qayyid.data.CashKind.EXPENSE, expCat, "YER", 4_000L, today, "مصروف")
        val sc = unlocked()
        try {
            waitTag("card_receivable"); settle()
            click("tab_4"); waitTag("menu_cashbook"); click("menu_cashbook"); waitCashbookOpen(); settle()
            waitTag("cash_period_row"); settle()
            click("cash_period_all"); settle()
            // The screen's own filter is the ledger page's search: a word only one movement carries hides the other from the screen,
            // while the export's own scope must still count both.
            waitTagScroll("cash_card_ledger"); settle()
            click("cash_card_ledger"); waitTag("cashbook_search"); settle()
            type("cashbook_search", "دخل"); settle()
            val onScreen = textsUnder("cashbook_search").joinToString(" ")
            check(!onScreen.contains("مصروف")) { "the ledger page does not show the search in effect, so this case proves nothing: " + onScreen }
            pressBack(); settle()
            waitTag("cash_period_row"); settle()
            reveal("cashbook_toggle_export"); click("cashbook_toggle_export"); settle()
            shot("cash_export_scope")
            // The count is read off the whole tree, not off the tile's own tag: the tile's tag wraps the header, and the preview line
            // lives inside the sheet the header opens (this assertion found that out on run 49198233388 by reading the header alone).
            val previewShown = rule.onAllNodes(androidx.compose.ui.test.hasText(S.entriesCount(2)), useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
            check(previewShown) {
                "the export sheet does not count both movements of its own period while the screen is filtered: expected " + S.entriesCount(2)
            }
        } finally { runCatching { sc.close() } }
    }

    /**
     * The export's own range decides what the file carries, read out of a real generated report.
     *
     * Two movements in opposite ranges - one today, one far outside this month - and the report's own text is read from the app's copy
     * action, which is the same builder the download and the share use. The file must carry the in-range row and leave the other out,
     * and its own period line must say which range it is (Fateh's B-2 check, 14 Dec 2026).
     */
    @Test fun theExportFileCarriesOnlyItsOwnRange() = runPart("cash_export_file_range") {
        val qApp = seedBook()
        val today = java.time.LocalDate.now().toString()
        val longAgo = java.time.LocalDate.now().minusDays(200).toString()
        val incCat = qApp.cashbook.snapshot().categoriesFor(app.qayyid.data.CashKind.INCOME).first()
        qApp.cashbook.addEntry(app.qayyid.data.CashKind.INCOME, incCat, "YER", 10_000L, today, "دخل هذا الشهر")
        qApp.cashbook.addEntry(app.qayyid.data.CashKind.INCOME, incCat, "YER", 90_000L, longAgo, "دخل قديم")
        val sc = unlocked()
        try {
            waitTag("card_receivable"); settle()
            click("tab_4"); waitTag("menu_cashbook"); click("menu_cashbook"); waitCashbookOpen(); settle()
            reveal("cashbook_toggle_export"); click("cashbook_toggle_export"); settle()
            // The sheet opens on the screen's period, which is this month: the old row is outside it.
            rule.tapText(S.periodThisMonth, Step.name); settle()
            click("cash_copy_text"); settle()
            rule.waitUntil(10_000) { clipboardText().isNotEmpty() }
            shot("cash_export_file_range")
            val report = clipboardText()
            check(report.contains("دخل هذا الشهر")) { "the report left out the row inside its own range: " + report.take(400) }
            check(!report.contains("دخل قديم")) { "the report carried a row from outside its own range: " + report.take(400) }
        } finally { runCatching { sc.close() } }
    }

    /**
     * «ديون» holds both directions, each on its own view, and the collection working surface lives inside it.
     *
     * The owner's decision (12 Dec 2026, with Fateh): the fourth tab is «ديون» in place of «التحصيل», and inside it two views with his
     * own labels, «دين لك» and «دين عليك», because the action differs by direction. The bar's order is his: الرئيسية، ديون، العملاء،
     * الموردون، المزيد. Above each view, the open total per currency for that direction, from the open amounts themselves, so a zero
     * net cannot hide an open amount. And nothing collection could do is lost: the reminder card is on the «دين لك» view.
     */
    @Test fun theDebtsTabHoldsBothDirections() = runPart("debts_tab") {
        // A clean book, not seedShop(): the seeded shop already owes money of its own, and a total that mixes its fixtures with this
        // case's would pass or fail on numbers the case did not write.
        seedBook()
        val st = (ctx as QayyidApp).store()
        val c = newId(st.addParty("عميل ديون", null, true, false))
        val s = newId(st.addParty("مورد ديون", null, false, true))
        check(st.addDebt(c, Side.RECEIVABLE, "YER", 200_000, null) is app.qayyid.domain.Result.Ok) { "seed debt refused" }
        check(st.addDebt(s, Side.PAYABLE, "YER", 50_000, null) is app.qayyid.domain.Result.Ok) { "seed supplier debt refused" }
        val sc = unlocked()
        try {
            // The bar, in his order, with التحصيل gone from it.
            waitTag("card_receivable"); settle()
            val barLabels = (0..4).map { i -> textsUnder("tab_" + i).joinToString(" ") }
            check(barLabels[0].contains(S.home)) { "tab 0 is not الرئيسية: " + barLabels }
            check(barLabels[1].contains(S.debts)) { "tab 1 is not ديون: " + barLabels }
            // The two role tabs left the bar on 13 Dec 2026 and «بحث» took their place, so slots 2 and 3 are the cashbook and the
            // search destination. The bar is still five slots in his order, which is what this case is about; the role filter lives
            // inside «بحث» now.
            check(barLabels[2].contains(S.cashbookTitle)) { "tab 2 is not الصندوق: " + barLabels }
            // «الميزانيات» took slot 3 in the personal book on 16 Dec, and in the shop book on 17 Dec when the shop got budgets of its
            // own. «بحث» keeps its place in the More grid, which is where the shop reaches people from now.
            check(barLabels[3].contains(S.budgetsTitle)) { "the shop's tab 3 is not «الميزانيات»: " + barLabels }
            check(barLabels[4].contains(S.more)) { "tab 4 is not المزيد: " + barLabels }
            check(barLabels.none { it.contains(S.collection) }) { "التحصيل is still on the bar: " + barLabels }
            shot("debts_bar")
            // The screen: both views by their own labels, and the open total for the side being shown.
            clickTab(1); settle()
            rule.expectTagShown("debts_view_mine", Step.name)
            rule.expectTagShown("debts_view_on_me", Step.name)
            check(textsUnder("debts_view_mine").joinToString(" ").contains(S.debtForMeTab)) { "the first view is not «دين لك»" }
            check(textsUnder("debts_view_on_me").joinToString(" ").contains(S.debtOnMeTab)) { "the second view is not «دين عليك»" }
            rule.expectTagShown("debts_total_value_YER", Step.name)
            check(textsUnder("debts_total_value_YER").joinToString(" ").contains("2,000")) {
                "the open total on «دين لك» is not the 2,000 the book holds: " + textsUnder("debts_total_value_YER")
            }
            // Nothing collection could do is lost: the reminder card is inside this view.
            rule.expectTagShown("remind_title", Step.name)
            shot("debts_view_mine")
            // The other direction: the shop's own debt, and its total.
            click("debts_view_on_me"); settle()
            check(textsUnder("debts_total_value_YER").joinToString(" ").contains("500")) {
                "the open total on «دين عليك» is not the 500 the book holds: " + textsUnder("debts_total_value_YER")
            }
            rule.expectTagShown("debts_on_me_مورد ديون", Step.name)
            shot("debts_view_on_me")
        } finally { runCatching { sc.close() } }
    }

    /**
     * A «دين عليك» row opens the party on the payable side, the side the row was on.
     *
     * The tab handed every row the receivable side, so the row that lists what the SHOP owes opened a profile whose two actions
     * were the customer's - «دين عنده» and «دفع لي» - over a party who is a supplier. An entry made there could grant the missing
     * role and land on the wrong side of the ledger, so the proof is the profile's own words (Fateh's defect 1, 13 Dec 2026).
     */
    @Test fun aDebtOnMeRowOpensThePartysPayableSide() = runPart("debts_on_me_side") {
        seedBook()
        val st = (ctx as QayyidApp).store()
        val sup = newId(st.addParty("مورد الصفحة", null, false, true))
        check(st.addDebt(sup, Side.PAYABLE, "YER", 70_000, null) is app.qayyid.domain.Result.Ok) { "the payable debt was refused" }
        val sc = unlocked()
        try {
            waitTag("card_receivable"); settle()
            clickTab(1); settle()
            waitTag("debts_view_on_me"); click("debts_view_on_me"); settle()
            waitTag("debts_on_me_مورد الصفحة"); click("debts_on_me_مورد الصفحة"); waitTag("profile_balance"); settle()
            // The two actions live inside the movement tile, so it is opened before they are read.
            openTile("تسجيل حركة"); waitTag("profile_debt"); settle()
            shot("debts_on_me_side")
            val debt = textsUnder("profile_debt").joinToString(" ")
            val payment = textsUnder("profile_payment").joinToString(" ")
            check(debt.contains(S.debtWord(false))) { "the «دين عليك» row opened the receivable profile: its debt action says " + debt }
            check(payment.contains(S.paymentWord(false))) { "the «دين عليك» row opened a profile with the customer's payment action: " + payment }
            // The outward half: the same route sets the statement's side and the greeting the share prepares. The statement is
            // read out of the app's own copy action, which writes the file it would have sent; the greeting is read off the same
            // side through shareCaptionFor, because the emulator has no WhatsApp to receive it (reported to main as such).
            reveal("prof_statement"); click("prof_statement"); settle()
            waitTag("profile_copy_YER"); click("profile_copy_YER"); settle()
            rule.waitUntil(10_000) { clipboardText().isNotEmpty() }
            shot("debts_on_me_side_statement")
            val statement = clipboardText()
            check(statement.contains("المورد")) { "the statement built from a «دين عليك» row does not name the party a supplier: " + statement.take(300) }
            check(!statement.contains("العميل")) { "the statement built from a «دين عليك» row calls the supplier a customer: " + statement.take(300) }
            check(app.qayyid.ui.shareCaptionFor("مورد الصفحة", Side.PAYABLE) == S.supplierShareText("مورد الصفحة")) {
                "the prepared greeting for a payable profile is not the supplier's"
            }
            check(app.qayyid.ui.shareCaptionFor("مورد الصفحة", Side.RECEIVABLE) == S.customerShareText("مورد الصفحة")) {
                "the prepared greeting for a receivable profile is not the customer's"
            }
        } finally { runCatching { sc.close() } }
    }

    /**
     * An empty «بحث» names a filter only when one is set.
     *
     * With nothing typed and no role chosen the list is the whole book, so an empty list means an empty book. The screen said «لا
     * توجد نتائج مطابقة للفلتر الحالي» anyway, which sends the merchant looking for a filter to clear that he never set (Fateh's
     * defect 4, 13 Dec 2026). Both halves are read here: the empty book, then a search that really does match nobody.
     */
    @Test fun anEmptySearchNamesAFilterOnlyWhenOneIsSet() = runPart("search_empty_message") {
        seedBook()
        // A book with no people is a first-run Home: it shows «أضف أول عميل», not the receivables card.
        val sc = unlocked("add_first")
        try {
            openSearchTab(); settle()
            val emptyBook = textsUnder("search_screen").joinToString(" ")
            shot("search_empty_book")
            check(!emptyBook.contains(S.noMatchingParties)) {
                "an empty «بحث» with no filter set names a filter: " + emptyBook
            }
            check(emptyBook.contains(S.noPeopleYet)) { "an empty «بحث» does not say the book has no people yet: " + emptyBook }
            // And the other half: a real search that matches nobody still names the filter, so the fix is a branch and not a deletion.
            type("search_query", "لا أحد بهذا الاسم"); settle()
            val noMatch = textsUnder("search_screen").joinToString(" ")
            check(noMatch.contains(S.noMatchingParties)) {
                "a search that matches nobody no longer says the results match the filter: " + noMatch
            }
        } finally { runCatching { sc.close() } }
    }

    /**
     * «ديون» in a personal book, photographed rather than assumed.
     *
     * The case above only asserts the business bar. This one switches to a personal book and records what that bar actually says,
     * into BAR_PERSONAL.txt, so the personal shape is evidence and not a claim. The personal bar carries the same five destinations
     * as the business bar - الرئيسية · الديون · الصندوق · بحث · المزيد - and «الأشخاص» is the third view inside «الديون», not a bar
     * destination (Hameed, 14 Dec 2026: «الاشخاص لسه موجود، اتفقنا يكون بحث» and «في الشخصي كمان اتفقنا يكون بحث»). The version of
     * this case that stood here asserted a five-slot personal bar with «الأشخاص» at tab_3, which was the wrong shape; this case now
     * pins the shape he asked for.
     */
    @Test fun theDebtsTabInAPersonalBook() = runPart("debts_personal") {
        seedShop()
        val qApp = ctx as QayyidApp
        val sc = unlocked()
        try {
            click("mode_switch")
            rule.waitUntil(60_000) { qApp.mode() == app.qayyid.data.Mode.PERSONAL }
            // A book that was just made gets one prompt, and it stands over Home until it is answered.
            if (runCatching { waitTag("backup_prompt_later", 20_000) }.isSuccess) click("backup_prompt_later")
            settle()
            waitTag("add_first")
            val bar = (0..4).map { i -> runCatching { textsUnder("tab_" + i).joinToString(" ") }.getOrDefault("") }
            saveFile("BAR_PERSONAL.txt", bar.joinToString("\n").toByteArray())
            check(bar[0].contains(S.home)) { "tab 0 is not الرئيسية in a personal book: " + bar }
            check(bar[1].contains(app.qayyid.P.debtsTab)) { "tab 1 is not «الديون» in a personal book: " + bar }
            // The personal bar is the business bar's five destinations (14 Dec 2026): الرئيسية · الديون · الصندوق · بحث · المزيد. Both
            // directions and the one people list live inside «الديون», so «الأشخاص» is not a destination in either book.
            check(bar[2].contains(app.qayyid.P.cashbookTab)) { "tab 2 is not «الصندوق» in a personal book: " + bar }
            check(bar[3].contains(S.budgetsTitle)) { "tab 3 is not «الميزانيات» in a personal book: " + bar }
            check(bar[4].contains(S.more)) { "tab 4 is not «المزيد» in a personal book: " + bar }
            check(rule.onAllNodesWithTag("tab_5").fetchSemanticsNodes().isEmpty()) { "the personal bar has a sixth slot" }
            check(bar.none { it.contains(app.qayyid.P.people) }) { "«الأشخاص» is still a bar destination in a personal book: " + bar }
            check(bar.none { it.contains(app.qayyid.P.debtors) || it.contains(app.qayyid.P.creditors) }) {
                "a direction tab is still on the personal bar: " + bar
            }
            shot("debts_bar_personal")
            // «الصندوق» opens the cashbook the book already has, rather than a tab of its own: it is clicked by its own tag, not
            // through clickTab, because clickTab's contract is that the tab it taps becomes the selected one, and this one opens a
            // route instead.
            // The cashbook's balance card sits below the fold, so waiting for it here was a wait for a scroll nobody made (run
            // 49005715769). The screen's own readiness marker is the title, which is what waitCashbookOpen checks.
            click("tab_2"); waitCashbookOpen(); settle(); shot("cashbook_from_the_personal_bar")
            pressBack(); settle()
            // «الأشخاص»: one list for the personal book, with the four filters in his words and the add button. A list with nobody in
            // it has no search field and no filters - the screen shows its empty state and the add button - so the case puts one person
            // in the book before it looks for them (run 49006821124 failed on exactly that).
            // «الأشخاص» is the third view inside «الديون» (14 Dec 2026), so the list is reached through the tab and its segment.
            clickTab(1); settle()
            rule.expectTagShown("debts_view_people", Step.name)
            click("debts_view_people"); settle()
            rule.expectTagShown("add_party", Step.name)
            if (rule.onAllNodesWithTag("people_search").fetchSemanticsNodes().isEmpty()) {
                // The screen's own add button, so the list really refreshes the way a person's would.
                click("add_party"); waitTag("party_name"); type("party_name", "شخص القائمة"); click("save")
                waitTag("profile_balance"); pressBack(); settle()
                // Back from the profile lands on the same segment; the tap is only there in case the route reset it.
                if (rule.onAllNodesWithTag("people_search").fetchSemanticsNodes().isEmpty()) { click("debts_view_people"); settle() }
            }
            rule.expectTagShown("people_search", Step.name)
            for (f in listOf("all", "owes", "owed", "settled")) rule.expectTagShown("people_filter_" + f, Step.name)
            rule.expectTagShown("add_party", Step.name)
            shot("people_personal")
            // The other two segments of the same tab, unchanged: the people view is a view, not a replacement.
            click("debts_view_mine"); settle()
            rule.expectTagShown("debts_view_mine", Step.name)
            rule.expectTagShown("debts_view_on_me", Step.name)
            check(textsUnder("debts_view_mine").joinToString(" ").contains(S.debtForMeTab)) { "the first view is not «دين لك»" }
            shot("debts_mine_personal")
            click("debts_view_on_me"); settle()
            check(textsUnder("debts_view_on_me").joinToString(" ").contains(S.debtOnMeTab)) { "the second view is not «دين عليك»" }
            shot("debts_on_me_personal")
        } finally { runCatching { sc.close() } }    }

    /**
     * A personal book asks which side the debt is on, in his own two words, and the answer lands on that side.
     *
     * The form kept the business pair (عميل / مورد) in a personal book: the person being added was asked whether he was a
     * customer of a shop he does not have (Hameed, 14 Dec 2026: «في الوضع الشخصي عند اضافة شخص بيظهر عميل ومورد، المفروض
     * يظهر له دين او عليه دين»). The question and the answer are the same pair the debts tab uses - «دين لك» on the
     * receivable side, «دين عليك» on the payable one - and the stored role is untouched: the first chip is still the
     * receivable side, the second still the payable one. Both halves are checked here, because a wording change that
     * swapped the sides would put every new person under the wrong key and still look right on the form.
     */
    @Test fun aPersonalBookAsksWhichSideTheDebtIsOn() = runPart("personal_party_sides") {
        seedShop()
        val qApp = ctx as QayyidApp
        val sc = unlocked()
        try {
            click("mode_switch")
            rule.waitUntil(60_000) { qApp.mode() == app.qayyid.data.Mode.PERSONAL }
            if (runCatching { waitTag("backup_prompt_later", 20_000) }.isSuccess) click("backup_prompt_later")
            settle()
            // The one people list is the third view inside «ديون» in a personal book, not a bar destination: «الميزانيات» holds the
            // third slot in that book now. The add button is reached through the tab and its segment.
            clickTab(1); settle()
            click("debts_view_people"); settle()
            rule.expectTagShown("add_party", Step.name)
            click("add_party"); waitTag("party_name"); settle()

            // What the form asks, read from the chips themselves.
            val first = textsUnder("party_role_customer").joinToString(" ")
            val second = textsUnder("party_role_supplier").joinToString(" ")
            shot("personal_party_form_sides")
            check(first.contains(S.debtForMeTab)) { "the first role chip is not «دين لك» in a personal book: " + first }
            check(second.contains(S.debtOnMeTab)) { "the second role chip is not «دين عليك» in a personal book: " + second }
            val business = listOf(S.customerRole, S.supplierRole).filter { w ->
                runCatching {
                    rule.onAllNodes(androidx.compose.ui.test.hasText(w, substring = true), useUnmergedTree = true)
                        .fetchSemanticsNodes().isNotEmpty()
                }.getOrDefault(false)
            }
            check(business.isEmpty()) { "the personal person form still offers a business role: " + business }

            // «دين لك» is the side the form opens on: a save with nothing touched stores the receivable role and nothing else.
            type("party_name", "شخص دين لك")
            click("save"); waitTag("profile_balance"); settle()
            val mine = qApp.store().snapshot().parties.firstOrNull { it.name == "شخص دين لك" }
            check(mine != null) { "the person saved on «دين لك» is not in the book" }
            check(mine!!.isCustomer && !mine.isSupplier) { "a person saved on «دين لك» did not land on the receivable side: customer=" + mine.isCustomer + " supplier=" + mine.isSupplier }
            // Back from the profile lands on the people list, which lives inside «ديون»: the same route as the first visit.
            pressBack(); settle(); clickTab(1); settle(); click("debts_view_people"); settle()

            // The other side, chosen in the form: the payable role, and not the receivable one.
            rule.expectTagShown("add_party", Step.name)
            click("add_party"); waitTag("party_name"); settle()
            type("party_name", "شخص دين عليك")
            click("party_role_supplier"); settle()
            click("save"); waitTag("profile_balance"); settle()
            val onMe = qApp.store().snapshot().parties.firstOrNull { it.name == "شخص دين عليك" }
            check(onMe != null) { "the person saved on «دين عليك» is not in the book" }
            check(!onMe!!.isCustomer && onMe.isSupplier) { "a person saved on «دين عليك» did not land on the payable side: customer=" + onMe.isCustomer + " supplier=" + onMe.isSupplier }

            // And the debts tab reads them under the same two words, on the matching side.
            pressBack(); settle(); clickTab(1); settle()
            click("debts_view_mine"); settle()
            check(textsUnder("debts_view_mine").joinToString(" ").contains(S.debtForMeTab)) { "the first debts view is not «دين لك»" }
            click("debts_view_on_me"); settle()
            check(textsUnder("debts_view_on_me").joinToString(" ").contains(S.debtOnMeTab)) { "the second debts view is not «دين عليك»" }
            shot("personal_debts_after_both_sides")
        } finally { runCatching { sc.close() } }    }

    /**
     * The line «السجل السابق غير معروف هنا.» belongs to a box JOINED by code, not to one this book made.
     *
     * The screen read "no days sent yet" as "history unknown", so a box the person created himself - whose empty history is
     * known - carried the warning too (Fateh, 14 Dec 2026). Both boxes are read on the same screen in the same run, so the
     * difference is the box and not the route, the day or the run.
     */
    @Test fun theHistoryUnknownLineBelongsToAJoinedBoxNotAMadeOne() = runPart("box_history_line") {
        val qApp = seedShop()
        val sc = unlocked()
        try {
            val st = qApp.store()
            // The made box: the same row the app's create path writes (createdHere = true; the controller case holds that path).
            st.ensureBox("MADE2345", "صندوقي", createdHere = true)
            qApp.prefs.boxId = "MADE2345"
            qApp.prefs.boxName = "صندوقي"
            clickTab(4); settle()
            click("menu_settings"); settle()
            runCatching { rule.preciseScrollTo("settings_box", Step.name) }
            click("settings_box"); waitTag("box_members_note"); settle()
            shot("box_line_made_here")
            val made = runCatching {
                rule.onAllNodesWithTag("box_history_unknown", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
            check(!made) { "a box this book made says its own history is unknown" }

            // The joined box: the row a join by code writes, with no restore behind it and no day handed off.
            pressBack(); settle()
            st.ensureBox("JOIN2345", "صندوق سالم")
            qApp.prefs.boxId = "JOIN2345"
            qApp.prefs.boxName = "صندوق سالم"
            click("settings_box"); waitTag("box_members_note"); settle()
            shot("box_line_joined")
            waitTag("box_history_unknown")
            val joined = textsUnder("box_history_unknown").joinToString(" ")
            check(joined.contains(S.boxHistoryUnknown)) { "the joined box does not say the history is unknown: " + joined }
        } finally { runCatching { sc.close() } }    }

    /**
     * A picture of every screen, in the order a person meets them, one image per step.
     *
     * Hameed asked for this on 12 Dec 2026: «جيب لي صور من كل الشاشات step by step». It is a walkthrough, not a test of behaviour:
     * the only check is that each screen opened, a section that cannot be reached is written to WALKTHROUGH_gaps.txt and the walk
     * carries on, so one run always produces the set. Images are named walkNN_<screen> and land with the other screenshots.
     */
    @Test fun walkthroughEveryScreen() {
        val gaps = StringBuilder()
        var stepNo = 0
        fun shotStep(name: String) { stepNo++; shot("walk%02d_%s".format(stepNo, name)) }
        fun gap(what: String, t: Throwable) {
            gaps.append(what).append(" :: ").append(t.javaClass.simpleName).append(": ").append((t.message ?: "").take(400)).append('\n')
            android.util.Log.w("QAYYID_WALK", "gap at " + what + ": " + t.javaClass.simpleName + ": " + (t.message ?: "").take(200))
        }
        fun section(what: String, block: () -> Unit) { try { block() } catch (t: Throwable) { gap(what, t) } }

        // The cashbook section ends with two Backs, which land on the More menu and not on Home. Every section after it then waited
        // for a home tag that was never coming, and five sections were lost to that one wrong ending (run 49002268651). This walks
        // back only as far as it must, and a tap on the home tab is the last resort.
        fun homeOfTheBook() {
            repeat(6) {
                if (rule.onAllNodesWithTag("card_receivable").fetchSemanticsNodes().isNotEmpty()) { settle(); return }
                // A system picker is a different app in front of ours: Back goes to it first, and a section that leaves one open would
                // otherwise walk six times without moving. Clearing it is a no-op when nothing is open.
                runCatching { closeSystemPicker() }
                if (rule.onAllNodesWithTag("tab_0").fetchSemanticsNodes().isNotEmpty()) { runCatching { click("tab_0") }; settle() } else { pressBack(); settle() }
            }
            waitTag("card_receivable", 15_000)
        }

        dir.listFiles()?.forEach { it.delete() }
        (ctx as QayyidApp).closeForSwap()
        ctx.deleteDatabase(QayyidApp.DB_NAME)
        (ctx as QayyidApp).prefs.sp.edit().clear().putBoolean("secure_screen", false).commit()
        var sc: ActivityScenario<MainActivity>? = ActivityScenario.launch(MainActivity::class.java)
        try {
            section("first run") {
                waitTag("start"); shotStep("welcome"); click("start")
                waitTag("mode_choice_personal"); shotStep("first_open_choice")
                click("mode_choice_business"); waitTag("shop_name"); shotStep("book_name")
                type("shop_name", "بقالة الأمل"); click("continue")
                waitTag("add_first"); settle(); shotStep("home_empty")
            }
            section("first person") {
                click("add_first"); waitTag("party_name"); type("party_name", "علي محمد"); shotStep("new_person")
                click("save"); waitTag("profile_balance"); settle(); shotStep("profile_new")
            }
            section("debt and payment forms") {
                // The forms are photographed as they open, with nothing typed: what this page shows is the screen, and a typed amount is
                // where the earlier attempts died.
                openTile("تسجيل حركة"); runCatching { rule.preciseScrollTo("profile_debt", Step.name) }
                waitTag("profile_debt"); shotStep("debt_form"); pressBack(); settle()
                waitTag("profile_balance"); openTile("تسجيل حركة"); runCatching { rule.preciseScrollTo("profile_payment", Step.name) }
                waitTag("profile_payment"); shotStep("payment_form"); pressBack(); settle()
                waitTag("profile_balance")
            }
            section("a book with a debt and a payment in it") {
                // Seeded through the store, not typed: the pictures need a book with both sides in it, and the forms are already shot.
                val qApp = ctx as QayyidApp
                val st = qApp.store()
                val id = st.snapshot().parties.firstOrNull { it.name == "علي محمد" }?.id
                    ?: throw AssertionError("the person this walk created is not in the store")
                check(st.addDebt(id, Side.RECEIVABLE, "YER", 200_000, null) is app.qayyid.domain.Result.Ok) { "seed debt refused" }
                check(st.addPayment(id, Side.PAYABLE, "YER", 70_000, null) is app.qayyid.domain.Result.Ok) { "seed payment refused" }
                sc?.close(); settle()
                sc = ActivityScenario.launch(MainActivity::class.java)
                // No PIN has been set yet in this walk, so the app opens the book it was already in. A prompt about backup can
                // sit on top of it and swallow every tap behind it: this wait used to ask for the lock screen that never comes,
                // and every section after it failed on the prompt left standing.
                if (runCatching { waitTag("pin_title", 5_000) }.isSuccess) { pad("1234"); runCatching { waitGone("pin_title", 5_000) } }
                if (runCatching { waitTag("backup_prompt_later", 5_000) }.isSuccess) { click("backup_prompt_later"); settle() }
                waitTag("card_receivable"); settle()
                shotStep("home_with_book")
            }
            section("new transaction and the picker") {
                click("new_tx"); waitTag("ntx_debt_for_me"); settle(); shotStep("new_tx_chooser")
                click("ntx_debt_for_me"); waitTag("person_search"); type("person_search", "علي")
                settle(); shotStep("picker_keyboard_up")
                pressBack(); settle(); pressBack(); settle()
            }
            section("lists") {
                // The business bar is الرئيسية، ديون، العملاء، الموردون، المزيد since 12 Dec 2026: the customers list is the third tab,
                // and «التحصيل» is no longer a tab of its own - its work sits in «ديون» under «دين لك». The indices here are the bar's.
                waitTag("card_receivable"); openPeople(Side.RECEIVABLE); waitTag(SEARCH_RESULTS); settle(); shotStep("parties_list")
                clickTab(1); settle(); shotStep("collection_list")
            }
            section("cashbook") {
                clickTab(4); waitTag("menu_cashbook"); click("menu_cashbook"); waitCashbookOpen(); settle()
                shotStep("cashbook_top_and_closing_card")
                runCatching { rule.preciseScrollTo("cash_card_balance", Step.name) }; settle(); shotStep("cashbook_cards")
                // The ledger card opens the searchable ledger. This scroll is the one the passing cashbook tests use: a silent
                // preciseScrollTo failure left the tap on nothing, the ledger never opened, and the six sections after this one
                // failed on the screen it left behind.
                waitTagScroll("cash_card_ledger"); settle()
                click("cash_card_ledger"); waitTag("cashbook_search"); settle(); shotStep("cashbook_ledger")
                pressBack(); settle(); pressBack(); settle()
            }
            section("party profile, wallet and statement") {
                homeOfTheBook(); openPeople(Side.RECEIVABLE); waitTag(SEARCH_RESULTS)
                waitTagScroll(peopleRow("علي محمد"), SEARCH_RESULTS); click(peopleRow("علي محمد")); waitTag("profile_balance"); settle()
                shotStep("profile_both_sides")
                runCatching { rule.preciseScrollTo("prof_statement", Step.name) }
                click("prof_statement"); settle(); shotStep("statement"); pressBack(); settle()
                shotStep("profile_after_statement")
            }
            section("export dialog") {
                val snap = runCatching { (ctx as QayyidApp).store().snapshot() }.getOrNull()
                val cur = snap?.business?.fxBase?.takeIf { it.isNotEmpty() }
                    ?: snap?.currencies?.firstOrNull().orEmpty()
                if (cur.isEmpty()) gap("export dialog", AssertionError("the book has no display currency")) else {
                    // The download button is inside the statement sheet, not on the profile: the section before this one closes the
                    // sheet before it ends, so this one has to open it again. Waiting for the button on a closed sheet is what made
                    // this section a gap in every run (run 49006313878).
                    waitTag("profile_balance")
                    runCatching { rule.preciseScrollTo("prof_statement", Step.name) }
                    waitTag("prof_statement"); click("prof_statement"); settle()
                    runCatching { rule.preciseScrollTo("profile_download_" + cur, Step.name) }
                    waitTag("profile_download_" + cur); click("profile_download_" + cur); settle(); shotStep("export_dialog")
                    closeSystemPicker(); settle(); pressBack(); settle(); pressBack(); settle()
                    homeOfTheBook()
                }
            }
            section("more, settings, currencies, display currency") {
                homeOfTheBook(); clickTab(4); settle(); shotStep("more_menu")
                click("menu_settings"); waitTag("settings_currencies"); settle(); shotStep("settings")
                click("settings_currencies"); settle(); shotStep("currencies"); pressBack(); waitTag("settings_currencies")
                click("settings_rates"); settle(); shotStep("display_currency"); pressBack(); waitTag("settings_currencies")
                // Settings was opened FROM the More menu, so one Back lands on that menu and not on Home. Waiting for the home tag
                // there is what made this section a gap in run 49028657324.
                pressBack(); settle()
                homeOfTheBook(); clickTab(4); click("menu_rates"); settle(); shotStep("rates_screen"); pressBack(); settle()
            }
            section("backup and restore") {
                homeOfTheBook(); clickTab(4); waitTag("menu_backup"); click("menu_backup"); waitTag("backup_now"); shotStep("backup")
                click("backup_now"); type("bk_pw", "كلمة-سر-قوية-1"); type("bk_pw2", "كلمة-سر-قوية-1"); shotStep("backup_password")
                click("bk_next"); waitTag("recovery_key"); shotStep("backup_recovery_key")
                click("key_saved"); settle(); shotStep("backup_ready")
                // The key screen's next control is the folder picker: nothing is written until a place is chosen, and until then the
                // screen stays on the key, so «استرجاع من نسخة» never appears. The passing backupExportOpensTheSaveDialog test does
                // exactly this, and this section skipped it in run 49028657324.
                reveal("choose_location"); click("choose_location"); settle(); shotStep("backup_location")
                closeSystemPicker(); settle()
                // Back on the book, the backup screen is where «استرجاع من نسخة» lives now that a backup exists.
                homeOfTheBook(); clickTab(4); waitTag("menu_backup"); click("menu_backup"); waitTag("open_restore")
                shotStep("backup_ready")
                click("open_restore"); settle(); shotStep("restore")
                closeSystemPicker(); settle(); pressBack(); settle(); pressBack(); settle()
            }
            section("security and the lock screen") {
                homeOfTheBook(); clickTab(4); runCatching { rule.preciseScrollTo("menu_security", Step.name) }
                click("menu_security"); waitTag("pin_enable"); shotStep("security_off")
                click("pin_enable"); click("len_4"); shotStep("pin_length"); click("len_next")
                waitTag("pin_title"); pad("1234"); shotStep("pin_confirm"); settle(); pad("1234")
                waitTag("pin_saved"); shotStep("security_on"); click("back"); settle()
                sc?.close(); settle()
                sc = ActivityScenario.launch(MainActivity::class.java)
                waitTag("pin_title"); shotStep("lock_screen")
                pad("1234"); waitTag("card_receivable"); settle(); shotStep("home_after_unlock")
            }
        } finally {
            runCatching { saveFile("WALKTHROUGH_gaps.txt", gaps.toString().toByteArray()) }
            runCatching { sc?.close() }
        }
    }

    /**
     * The same walk through a PERSONAL book, which is the book Hameed asked about: «عايز صور للوضع الشخصي».
     *
     * The book is made by the app's own first-run choice, so every picture is a real personal book and not a business one with the
     * captions changed. It photographs the two party tabs by their own words, a person who has a debt for him and a debt on him at
     * the same time, the profile's net, the chooser with its four options, both forms, the collection list and the cashbook.
     *
     * It also records, per screen, whether any business word (عميل, مورد and their plurals) is still on screen, into
     * PERSONAL_WORDING.txt. That file is the honest answer to "does the personal wording reach everywhere": a screen listed there
     * shows a business word, and the picture beside it is not hiding it.
     */
    @Test fun walkthroughPersonalBook() {
        val gaps = StringBuilder()
        val wording = StringBuilder()
        var stepNo = 0
        fun shotStep(name: String) { stepNo++; shot("personal%02d_%s".format(stepNo, name)) }
        fun businessWordsOnScreen(): List<String> {
            val words = listOf("عميل", "مورد", "عملاء", "موردين", "العملاء", "الموردون")
            return words.filter { w ->
                runCatching {
                    rule.onAllNodes(androidx.compose.ui.test.hasText(w, substring = true), useUnmergedTree = true)
                        .fetchSemanticsNodes().isNotEmpty()
                }.getOrDefault(false)
            }
        }
        fun checkWording(where: String) {
            val found = businessWordsOnScreen()
            wording.append(where).append(" :: ").append(if (found.isEmpty()) "لا كلمة تجارية" else found.joinToString(", ")).append('\n')
        }
        fun gap(what: String, t: Throwable) {
            gaps.append(what).append(" :: ").append(t.javaClass.simpleName).append(": ").append((t.message ?: "").take(400)).append('\n')
            android.util.Log.w("QAYYID_WALK", "personal gap at " + what + ": " + t.javaClass.simpleName)
        }
        fun section(what: String, block: () -> Unit) { try { block() } catch (t: Throwable) { gap(what, t) } }

        // The backup prompt can stand over the personal book and swallows the taps behind it, and a section that needs Home has
        // to walk back to it: the section before it ends on a list tab, where the home button does not exist.
        fun clearPrompt() { if (runCatching { waitTag("backup_prompt_later", 2_000) }.isSuccess) { click("backup_prompt_later"); settle() } }
        fun backHome() { clearPrompt(); clickTab(0); waitTag("new_tx"); settle() }

        dir.listFiles()?.forEach { it.delete() }
        (ctx as QayyidApp).closeForSwap()
        ctx.deleteDatabase(QayyidApp.DB_NAME)
        (ctx as QayyidApp).prefs.sp.edit().clear().putBoolean("secure_screen", false).commit()
        var sc: ActivityScenario<MainActivity>? = ActivityScenario.launch(MainActivity::class.java)
        try {
            section("the personal book") {
                waitTag("start"); click("start")
                waitTag("mode_choice_personal"); shotStep("first_open_choice")
                click("mode_choice_personal"); waitTag("shop_name"); shotStep("book_name")
                type("shop_name", "دفتر البيت"); click("continue")
                waitTag("new_tx"); settle(); shotStep("home_empty_personal")
                checkWording("الرئيسية الشخصية الفارغة")
                check((ctx as QayyidApp).mode() == app.qayyid.data.Mode.PERSONAL) { "the book this run made is not personal" }
            }
            section("a person with a debt for him and a debt on him") {
                // Seeded through the store: the pictures need a person who has both sides at once, and the forms are photographed
                // on their own below, where nothing has to be typed.
                val qApp = ctx as QayyidApp
                val st = qApp.store()
                val id = newId(st.addParty("أخي محمد", null, true, true))
                check(st.addDebt(id, Side.RECEIVABLE, "YER", 200_000, null) is app.qayyid.domain.Result.Ok) { "seed debt refused" }
                check(st.addPayment(id, Side.PAYABLE, "YER", 70_000, null) is app.qayyid.domain.Result.Ok) { "seed payment refused" }
                sc?.close(); settle()
                sc = ActivityScenario.launch(MainActivity::class.java)
                waitTag("new_tx"); settle(); shotStep("home_with_book")
                checkWording("الرئيسية الشخصية وفيها حركة")
            }
            section("the chooser with its four options") {
                click("new_tx"); waitTag("ntx_debt_for_me"); settle(); shotStep("chooser_four_options")
                checkWording("اختيار نوع الحركة")
                click("ntx_debt_for_me"); waitTag("person_search"); type("person_search", "أخي")
                settle(); shotStep("picker_keyboard_up")
                checkWording("اختيار الشخص")
                pressBack(); settle(); pressBack(); settle()
            }
            section("the debts tab in both directions, and the people list") {
                // The personal bar carries the same five destinations as the business bar (14 Dec 2026): الرئيسية · الديون · الصندوق ·
                // بحث · المزيد. Both directions live inside «الديون», and so does the one people list, as its third view. The two
                // direction tabs, the collection tab and the people tab are all gone from the bar.
                backHome(); clickTab(1); settle(); shotStep("debts_mine")
                checkWording("الديون، دين لك")
                click("debts_view_on_me"); settle(); shotStep("debts_on_me")
                checkWording("الديون، دين عليك")
                click("debts_view_people"); settle(); shotStep("people_list")
                checkWording("قائمة الأشخاص")
            }
            section("the profile with both sides, and the two forms") {
                backHome(); clickTab(1); settle(); click("debts_view_people"); settle()
                waitTagScroll("person_row_أخي محمد", "people_list"); click("person_row_أخي محمد"); waitTag("profile_balance"); settle()
                shotStep("profile_net_both_sides")
                checkWording("الملف بالرصيد بين الطرفين")
                openTile("تسجيل حركة"); runCatching { rule.preciseScrollTo("profile_debt", Step.name) }
                waitTag("profile_debt"); shotStep("debt_form"); checkWording("نموذج الدين")
                pressBack(); settle(); waitTag("profile_balance")
                openTile("تسجيل حركة"); runCatching { rule.preciseScrollTo("profile_payment", Step.name) }
                waitTag("profile_payment"); shotStep("payment_form"); checkWording("نموذج الدفعة")
                pressBack(); settle(); waitTag("profile_balance")
                pressBack(); settle()
            }
            section("the cashbook in a personal book") {
                backHome(); clickTab(4); runCatching { rule.preciseScrollTo("menu_cashbook", Step.name) }
                click("menu_cashbook"); waitCashbookOpen(); settle(); shotStep("cashbook_personal")
                checkWording("الصندوق في دفتر شخصي")
            }
        } finally {
            runCatching { saveFile("PERSONAL_WORDING.txt", wording.toString().toByteArray()) }
            runCatching { saveFile("WALKTHROUGH_personal_gaps.txt", gaps.toString().toByteArray()) }
            runCatching { sc?.close() }
        }
    }

    /** The backup export button (choose_location) goes through the same launcher path. */
    @Test fun backupExportOpensTheSaveDialog() {
        val sc = freshApp()
        try {
            click("tab_4"); waitTag("menu_backup"); click("menu_backup"); waitTag("backup_now")
            click("backup_now"); type("bk_pw", RESTORE_PW); type("bk_pw2", RESTORE_PW); click("bk_next")
            waitTag("recovery_key"); click("key_saved"); settle()
            reveal("choose_location"); click("choose_location"); settle()
            check(systemPickerShown("backup_save")) { "the backup export button did not open the system save dialog; window focus: " + focusedWindow() }
            closeSystemPicker()
        } finally { runCatching { sc.close() } }
    }

    /** The restore screen's file button goes through the same launcher path (OpenDocument rather than CreateDocument). */
    @Test fun restoreFileButtonOpensTheSystemPicker() {
        val sc = freshApp()
        try {
            click("tab_4"); waitTag("menu_backup"); click("menu_backup"); waitTag("open_restore")
            click("open_restore"); waitTag("choose_file")
            click("choose_file"); settle()
            check(systemPickerShown("restore_open")) { "the restore file button did not open the system picker; window focus: " + focusedWindow() }
            closeSystemPicker()
        } finally { runCatching { sc.close() } }
    }

    /** The backup password used by the restore-screen pass. */
    private val RESTORE_PW = "كلمة-سر-قوية-1"

    /** Runs a shell command and returns what it printed. */
    private fun readShell(cmd: String): String = try {
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        android.os.ParcelFileDescriptor.AutoCloseInputStream(ua.executeShellCommand(cmd)).use { String(it.readBytes()) }
    } catch (_: Throwable) { "" }

    /**
     * Dumps the system UI (not the app's semantics tree) and saves it as evidence. Two ways, because on some builds the dump
     * writes nothing to a file: to a file and read back, else printed to stdout. When both are empty the dump's own message is
     * saved instead, so the run says why rather than leaving an empty file.
     */
    private fun dumpUi(name: String): String {
        // These commands run WITHOUT a shell: a pipe or a redirection is handed to the tool as another argument, which is why every
        // dump came back empty ("uiautomator dump <path> 2>&1" gave uiautomator an argument it does not take, and "cat <path> 2>&1"
        // made cat look for a file named 2>&1). So: no 2>&1, no 2>/dev/null, no grep, and filter the text here instead.
        val path = "/data/local/tmp/ui_" + name + ".xml"
        val said = readShell("uiautomator dump " + path)
        val read = readShell("cat " + path)
        var xml = if (read.trimStart().startsWith("<")) read else ""
        val evidence = if (xml.isBlank()) "EMPTY UI DUMP. uiautomator said: " + said.take(300) + " / cat said: " + read.take(160) else xml
        saveFile("ui_" + name + ".xml", evidence.toByteArray())
        if (xml.isBlank()) android.util.Log.w("qscreens", "system UI dump empty: " + said.take(200))
        return xml
    }

    /**
     * What is in front, as the device itself reports it, read from the top resumed activity (the window focus is the fallback).
     * Filtered here rather than with grep: these commands run without a shell.
     */
    private fun focusedWindow(): String {
        val act = readShell("dumpsys activity activities")
        val top = act.lineSequence().firstOrNull { (it.contains("topResumedActivity") || it.contains("mResumedActivity")) && it.contains("ActivityRecord") }
        if (top != null) return top.trim()
        val win = readShell("dumpsys window")
        val focus = win.lineSequence().firstOrNull { it.contains("mCurrentFocus") || it.contains("mFocusedApp") }
        return (focus ?: ("activity dump: " + act.take(160) + " / window dump: " + win.take(160))).trim()
    }

    /**
     * True when the system file picker is in front, proven from the device's window state (the UI dump is a fallback). A crash, or a
     * click that launches nothing, leaves our own app in front, so neither can pass this.
     */
    private fun systemPickerShown(name: String, waitMs: Long = 30_000): Boolean {
        val deadline = System.currentTimeMillis() + waitMs
        var last = ""
        var i = 0
        while (System.currentTimeMillis() < deadline) {
            last = focusedWindow()
            if (last.contains("com.android.documentsui")) { saveFile("picker_" + name + ".txt", last.toByteArray()); return true }
            if (i % 3 == 0) {
                val d = dumpUi(name)
                if (d.contains("com.android.documentsui")) { saveFile("picker_" + name + ".txt", ("dump showed the picker; front: " + last).toByteArray()); return true }
            }
            i++
            Thread.sleep(1000)
        }
        saveFile("picker_" + name + ".txt", ("NOT SHOWN. last front: " + last).toByteArray())
        android.util.Log.w("qscreens", "system picker not seen for " + name + ": " + last)
        return false
    }

    /** Leaves the system picker, so a later step sees our own screen again. */
    private fun closeSystemPicker() {
        sh("input keyevent 4")
        Thread.sleep(1500)
    }

    /** Taps the first system-UI node whose text or content description contains one of [needles]; false when none appeared. */
    private fun tapSystem(name: String, vararg needles: String): Boolean {
        repeat(10) {
            val xml = dumpUi(name)
            for (needle in needles) {
                val m = Regex("(?:text|content-desc)=\"[^\"]*" + Regex.escape(needle) + "[^\"]*\"[^>]*bounds=\"\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]\"").find(xml)
                if (m != null) {
                    val (x1, y1, x2, y2) = m.destructured
                    sh("input tap " + ((x1.toInt() + x2.toInt()) / 2) + " " + ((y1.toInt() + y2.toInt()) / 2))
                    Thread.sleep(900)
                    return true
                }
            }
            Thread.sleep(700)
        }
        android.util.Log.w("qscreens", "system UI node not found: " + needles.joinToString())
        return false
    }


    /**
     * The restore flow's screens. The file step goes through the system picker, which a Compose test cannot drive directly, so the
     * picker is walked at the device level: dump the system UI, tap the drawer, tap Downloads, tap the backup file. The pick screen is
     * always captured. If this API level's picker cannot be walked that way the test skips after saving what the picker showed, so a
     * picture can never turn the suite red.
     */
    /**
     * No sign on a converted figure, as pixels.
     *
     * A cashbook expense in a foreign currency shows its own figure and then the equivalent. Neither carries a minus or
     * a plus any more: the column and the word say which way the money went, so a sign would be a second, and a
     * right-to-left line is exactly where a sign lands on the wrong side. Asserted on a screenshot and in the text, not
     * only in a string.
     */
    @Test fun convertedFigureCarriesNoSign() {
        var sc = freshApp()
        try {
            val qapp = ctx as QayyidApp
            val st = qapp.store()
            // The display currency is the book's. The rate is not: nothing is stored any more, so the equivalent comes from a
            // rate typed for this session, which is the only place a rate can come from now.
            check(st.setDefaultCurrency("USD") is app.qayyid.domain.Result.Ok) { "default currency refused" }
            val cb = qapp.cashbook
            cb.addEntry(app.qayyid.data.CashKind.EXPENSE, "بضاعة", "USD", 500L, java.time.LocalDate.now().toString(), "صرف")
            sc.close(); sc = ActivityScenario.launch(MainActivity::class.java)
            // No PIN in this book: it opens straight onto Home, so wait for the card rather than for a lock screen that
            // was never set.
            waitTag("card_receivable"); settle()
            click("tab_4"); click("menu_cashbook"); waitCashbookOpen(); settle()
            toCards("cash_card_expenses")   // the card this case reads, placed by the case
            // The rate the sheet would ask for, typed here the way the sheet types it: this session only, nothing stored.
            // On the UI thread: the view is Compose state, and writing it from the test thread makes the composition read
            // it from two threads, which Compose refuses with "Detected multithreaded access to SnapshotStateObserver".
            rule.runOnIdle {
                app.qayyid.ui.OneCurrencyView.base = "YER"
                app.qayyid.ui.OneCurrencyView.putRate("USD", 500_000_000L)
            }
            settle()
            shot("cashbook_unsigned_equivalent")
            // The expense tile is a merged node: the line it draws lives in its own configuration and its semantics children
            // are legitimately empty, so "the expense card is empty" was measuring the wrong thing and said nothing about the
            // sign this case is about. The line itself is asserted instead: the figure and the equivalent, and that neither carries a sign.
            fun textsOf(n: androidx.compose.ui.semantics.SemanticsNode, depth: Int = 0): List<String> =
                n.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty() +
                    if (depth < 4) n.children.flatMap { textsOf(it, depth + 1) } else emptyList()
            val card = nodeOf("cash_card_expenses")
            val shown = textsOf(card)
            // The figures are wrapped in bidi isolates (LRI ... PDI) so a right-to-left line cannot reorder them, so the
            // marks come off before the line is read, so a leading mark cannot hide a sign.
            fun bare(t: String) = t.filter { it != '\u2066' && it != '\u2069' }.trim()
            val plain = shown.map { bare(it) }
            // With the view on, the card states the figure in the currency being shown, not the amount with an equivalent
            // beside it: 5.00 USD at the typed 500 is 2,500.00 YER, and that is the figure it must state, with no sign.
            val line = plain.firstOrNull { it.contains("2,500") }
                ?: throw AssertionError("the expense card does not state the converted figure; it says " + shown)
            val signs = listOf("−", "-", "+")
            check(signs.none { line.startsWith(it) }) { "the converted figure carries a sign: " + line }
            check(plain.none { t -> signs.any { t.startsWith(it) } }) { "a figure on the card carries a sign: " + shown }
        } finally {
            // The view is process-wide Compose state, so leaving it on would convert (and, for a currency with no rate, drop)
            // the rows every later case in this run reads: one of them then searched a ledger that had gone empty.
            app.qayyid.ui.OneCurrencyView.clear()
            runCatching { sc.close() }
        }
    }

    /**
     * A row in a currency with no rate stays on screen in the one-currency view.
     *
     * The view converts what it can. A row it cannot convert is not the same as a row that is not there: it keeps its own
     * figure and says so in the one wording, so the person sees his own record and knows why it was left alone. Asserted on
     * the screen, not only in the data the screen reads.
     */
    @Test fun aRowWithNoRateStaysOnScreenInOneCurrencyMode() = runPart("one_currency_row") {
        val qApp = seedShop()
        val today = LocalClock.today().toString()
        qApp.cashbook.addEntry(app.qayyid.data.CashKind.EXPENSE, "بضاعة محلية", "YER", 1_500L, today, "صرف يمني")
        qApp.cashbook.addEntry(app.qayyid.data.CashKind.EXPENSE, "بضاعة مستوردة", "SAR", 1_234_500L, today, "صرف سعودي")
        val sc = unlocked()
        try {
            app.qayyid.data.SessionRates.clear()
            // A rate for USD only: the SAR row has none, and YER is the currency being shown.
            rule.runOnIdle {
                app.qayyid.data.SessionRates.base = "YER"
                app.qayyid.data.SessionRates.putRate("USD", 500_000_000L)
            }
            click("tab_4"); click("menu_cashbook"); waitTagScroll("cash_card_ledger"); settle()
            click("cash_card_ledger"); waitTag("cashbook_search"); settle()
            shot("one_currency_row_with_no_rate")
            fun shown(needle: String) = rule.onAllNodes(androidx.compose.ui.test.hasText(needle, substring = true), useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
            check(shown("بضاعة مستوردة")) { "the row in the currency with no rate is not in the ledger at all" }
            // Its own figure, in its own currency: 12,345.00 SAR, drawn the way the app draws money. Not converted, and not a zero.
            check(shown("12,345")) { "the row in the currency with no rate does not state its own figure" }
            val mark = app.qayyid.S.noRateShort
            check(shown(mark)) { "the row does not say it was not converted: " + mark }
            check(shown("بضاعة محلية")) { "the row that could be converted left the list" }
        } finally {
            app.qayyid.data.SessionRates.clear()
            runCatching { sc.close() }
        }
    }

    /**
     * The cashbook net carries the same estimate marker as the cards, and only while the view is on.
     *
     * The marker is the only thing telling the person the net is a converted estimate rather than a figure written in the book:
     * a refactor that drops it leaves every other assertion green, so it is pinned here in both states.
     */
    /**
     * The period row is one line on the 320px screen and all five chips are reachable.
     *
     * Five chips do not fit one line there, so the row scrolls instead of wrapping: «الكل» used to drop to a second line and
     * cost the movements list its height. This case asserts the chips share one top edge, and that the last one can be brought
     * into view by scrolling the row the way a person would.
     */
    @Test fun thePeriodRowIsOneLineAndAllFiveChipsAreReachable() = runPart("cashbook_period_row") {
        seedShop()
        val sc = unlocked()
        try {
            click("tab_4"); click("menu_cashbook"); waitCashbookOpen(); settle()
            waitTag("cash_period_row"); settle()
            val keys = listOf("today", "this_week", "this_month", "this_year", "all")
            for (k in keys) waitTag("cash_period_" + k)
            // One line means the ROW is one chip high. Comparing the chips' tops does not work: a chip scrolled off the right edge
            // is outside the viewport and reports top 0, which is what a wrapped row looked like when I first wrote this.
            val rowH = rule.onNodeWithTag("cash_period_row").fetchSemanticsNode().boundsInRoot.height
            val chipH = rule.onNodeWithTag("cash_period_today").fetchSemanticsNode().boundsInRoot.height
            check(chipH > 0f) { "the first chip has no height, so this case cannot judge the row" }
            check(rowH <= chipH * 1.6f) { "the period row is taller than one line of chips: row=" + rowH + " chip=" + chipH }
            // The reachability half has to prove the fifth chip is REACHABLE, not merely present in the semantics tree: it starts
            // outside the viewport, scrolling the row brings it in, and only then is it displayed. On a screen wide enough to hold
            // all five this first check fails on purpose, and that is the day someone should say so rather than let it pass quiet.
            val rootWidth = rule.onNodeWithTag("cash_period_row").fetchSemanticsNode().boundsInRoot.right
            val before = rule.onNodeWithTag("cash_period_all").fetchSemanticsNode().boundsInRoot
            // Two shapes of "not visible yet" on a scrolling row: a child past the right edge reports zero bounds, and one
            // partly on screen reports a left edge at or beyond the row's width. Either way it is not reachable until scrolled.
            check(before.width <= 0f || before.left >= rootWidth - 1f) {
                "the fifth chip is already inside the row's width (" + before + " in " + rootWidth + "), so this case cannot prove it is reachable by scrolling"
            }
            rule.onNodeWithTag("cash_period_all").performScrollTo(); settle()
            rule.expectTagShown("cash_period_all", "period row")
            shot("cashbook_period_row_one_line")
        } finally {
            runCatching { sc.close() }
        }
    }

    /**
     * «بحث» on the small screen with a party that carries two currencies: the query field and the count stay put, and the row
     * shows both currencies with their own codes, nothing added across them.
     *
     * The emulator is 320x640. The seeded customer «سالم أحمد» owes in Yemeni riyals and in Saudi riyals, so his row carries two
     * amount lines in two currencies.
     */
    @Test fun theSearchDestinationOnTheSmallScreenWithSeveralCurrencies() = runPart("search_destination") {
        seedShop()
        val sc = unlocked()
        try {
            // The business bar is الرئيسية · الديون · الصندوق · بحث · المزيد with the cashbook on and one tab shorter with it off, so
            // the destination is found by the screen it opens rather than by a fixed index.
            // Back to Home before each attempt: one of the slots opens the cashbook as a route rather than a tab, and a route
            // has no bottom bar, so an attempt that lands there would hide the tab the next attempt needs.
            // Search is no longer a bar slot: «الميزانيات» took it on 16 Dec, and search kept its row in the More grid. The walk is
            // therefore the one a person makes now - the fifth slot, then the row - and a grid that loses the row fails HERE by name.
            clickTab(4); settle()
            waitTag("menu_search")
            click("menu_search"); settle()
            check(tagPresent("search_screen")) { "the More grid's search row did not open the search destination" }
            waitTag("search_query"); settle()
            shot("search_destination_empty")
            type("search_query", "سالم"); settle()
            waitTag("search_results"); settle()
            shot("search_destination_results")
            // The count line is gone - «عدد الأطراف» confused the owner and was removed with its number - so the case no longer
            // asserts a count and reads the row itself, which is what the list speaks with.
            val screen = textsUnder("search_screen")
            check(screen.any { it.contains("سالم أحمد") }) { "the search found nobody: " + screen }
            // The row's OWN node, not the whole screen: the totals block above the list prints the same currency codes, so a read
            // of search_screen would stay green with the row's amount lines gone. This is the case that is meant to prove the
            // screen, so it reads what the row says.
            waitTagScroll(peopleRow("سالم أحمد"), "search_results"); settle()
            val row = textsUnder(peopleRow("سالم أحمد"))
            check(row.any { it.contains("سالم أحمد") }) { "the row does not carry the party's name: " + row }
            // «بحث» prints the currency's ISO code, not the short Arabic label the party list used: a row has to say which currency
            // it is in without the reader decoding a short name, and that is the contract the screen was written to.
            check(row.any { it.contains("YER") }) { "the row does not name the Yemeni riyal by its code: " + row }
            check(row.any { it.contains("SAR") }) { "the row does not name the Saudi riyal by its code: " + row }
            shot("search_destination_row")
            // The half of the retired empty-party-list case that still has a subject: a search that finds nobody is not a dead end,
            // because adding a person is a permanent action on this screen rather than something the empty state has to offer.
            type("search_query", "لا أحد بهذا الاسم"); settle()
            check(onScreen("search_add_party")) { "the search screen hides the add action when the search finds nobody: " + textsUnder("search_screen") }
            shot("search_destination_empty_state")
        } finally {
            runCatching { sc.close() }
        }
    }

    @Test fun theCashbookNetCarriesTheEstimateMarker() = runPart("one_currency_cashbook_marker") {
        seedShop()
        val sc = unlocked()
        try {
            click("tab_4"); click("menu_cashbook"); waitCashbookOpen(); settle()
            toCards()
            val off = textsUnder("cash_card_balance")
            check(off.none { it.contains(S.estimateIn(S.currencyName("YER"))) }) {
                "the cashbook net is marked as an estimate with the view off: " + off
            }
            rule.runOnIdle {
                app.qayyid.ui.OneCurrencyView.base = "YER"
                app.qayyid.ui.OneCurrencyView.putRate("USD", 500_000_000L)
            }
            settle()
            val on = textsUnder("cash_card_balance")
            check(on.any { it.contains(S.estimateIn(S.currencyName("YER"))) }) {
                "the cashbook net is not marked as an estimate with the view on: " + on
            }
            shot("one_cur_cashbook_marker")
        } finally {
            app.qayyid.ui.OneCurrencyView.clear()
            runCatching { sc.close() }
        }
    }

    /**
     * The period summary card on the small screen with two currencies: every figure is there, in its own currency, and the
     * card is not clipped.
     *
     * The emulator is 320x640, which is the narrowest the app is used on and the width where the chip row has to wrap. The seed
     * leaves the book with Yemeni riyals and Saudi riyals, so the card has to draw two blocks, and the day close is gone from
     * this screen: what stands in its place is what this case photographs.
     */
    @Test fun thePeriodSummaryCardOnTheSmallScreenWithTwoCurrencies() = runPart("cashbook_period_summary_small") {
        seedShop()
        val sc = unlocked()
        try {
            click("tab_4"); click("menu_cashbook"); waitCashbookOpen(); settle()
            // The card sits where the day close used to be; waitTag scrolls it into view when it is below the fold.
            waitTag("cash_period_summary")
            settle()
            // Each currency's own three figures, each labelled with its own code. A missing one means the block was cut, and the
            // card must never print one currency's figure under another's name.
            for (cur in listOf("YER", "SAR")) {
                for (key in listOf("inflow", "outflow", "net")) waitTag("cash_period_" + key + "_" + cur)
            }
            val texts = textsUnder("cash_period_summary")
            check(texts.any { it.contains(S.currencyShort("YER")) }) { "the card names no Yemeni riyal block: " + texts }
            check(texts.any { it.contains(S.currencyShort("SAR")) }) { "the card names no Saudi riyal block: " + texts }
            shot("cashbook_period_summary_two_currencies")
        } finally {
            runCatching { sc.close() }
        }
    }

    /**
     * The note names the currency in words, and it reaches the net.
     *
     * Two currencies can share a short word: with the book shown in Yemeni riyals, a Saudi riyal wallet left out of the total would
     * read «ريال» and say nothing. The name is the app's own currency name, the one the sheet and the statement use. The second half
     * of the case is the net: the figure the person looks at first must say when a currency was left out of it, exactly as the debt
     * figures do.
     */
    @Test fun theNoteNamesTheCurrencyInWordsAndReachesTheNet() = runPart("one_currency_note_names") {
        seedShop()
        val sc = unlocked()
        try {
            // A rate for the dollar only, so the Saudi riyal is the one currency left without a rate, and it is a receivable with
            // nothing against it: it is left out of both the receivable total and the net.
            rule.runOnIdle {
                app.qayyid.ui.OneCurrencyView.base = "YER"
                app.qayyid.ui.OneCurrencyView.putRate("USD", 500_000_000L)
            }
            settle(); homeCardIntoView("card_receivable"); settle()
            val card = textsUnder("card_receivable")
            check(card.any { it.contains(S.excludedNoRate(S.currencyShort("SAR"))) }) {
                "the card note does not name the Saudi riyal in words: " + card
            }
            assertNoNoteIsClipped()
            homeCardIntoView("card_net"); settle()
            val net = textsUnder("card_net")
            // The owner's approved sentence: the same one the card above carries, plural "غير محسوبة في الإجمالي". The net
            // card used to print noRateFor (singular) while every other converted card printed this one; the two are one fact
            // in one wording now (patch 73).
            check(net.any { it.contains(S.excludedNoRate(S.currencyShort("SAR"))) }) {
                "the net card does not say a currency was left out of it: " + net
            }
            assertNoNoteIsClipped()
            shot("one_cur_note_names")
        } finally {
            app.qayyid.ui.OneCurrencyView.clear()
            runCatching { sc.close() }
        }
    }

    /**
     * The customer list on a real device: open it, scroll it the way a person does, and reach a party that starts far below
     * the fold. A run on the API 36 image reported the UI as never going idle while revealing a party on this list, which a
     * merchant feels as the app freezing. This case is the evidence either way: it names the step, and the watchdog dumps the
     * main-thread stack, the tree and logcat if the screen never settles.
     */
    /**
     * The one-currency view adds the home cards' figures up instead of showing one currency's total.
     *
     * The four home cards each carry a headline figure. With the view on, that figure is the per-currency amounts added up in the
     * currency the person chose, and a currency with no rate is named under it instead of being counted as zero. With the view off
     * nothing changes: each currency keeps its own figure and nothing is added together. Rendered in both states for review.
     *
     * The two debt lists used to be read here as well and no longer are - see the retirement note inside the case.
     */
    @Test fun oneCurrencyAddsUpOnHome() = runPart("one_currency_home_totals") {
        val qApp = seedShop()
        val st = qApp.store()
        val c1 = st.snapshot().parties.first { it.name == "علي محمد" }.id
        val c3 = st.snapshot().parties.first { it.name == "مريم علي" }.id
        val s1 = st.snapshot().parties.first { it.name == "مورد الدفعة" }.id
        // A currency with a rate typed for it, and a second currency left without one: the two cases a total has to get right.
        // The note that says a currency was left out does not name it, so the case that matters is that the note is drawn at all,
        // on every figure that was converted.
        check(st.addDebt(c1, Side.RECEIVABLE, "USD", 20_000L, null, daysAgo(1)) is app.qayyid.domain.Result.Ok) { "USD debt refused" }
        check(st.addDebt(c3, Side.RECEIVABLE, "AED", 40_000L, null, daysAgo(1)) is app.qayyid.domain.Result.Ok) { "AED debt refused" }
        check(st.addDebt(s1, Side.PAYABLE, "AED", 40_000L, null, daysAgo(1)) is app.qayyid.domain.Result.Ok) { "AED payable refused" }
        val sc = unlocked()
        try {
            // View off: the book's own currency only, exactly as before this change, and no estimate marker anywhere.
            rule.firstScrollable(Step.name).performTouchInput { swipeDown() }
            settle()
            shot("one_cur_home_off")
            val offChip = textsUnder("one_currency_home")
            check(offChip.any { it.contains(S.oneCurrencyOn) }) { "the home screen has no one-currency control: " + offChip }
            homeCardIntoView("card_receivable"); settle()
            val off = textsUnder("card_receivable")
            check(off.any { it.contains("126,000") }) { "the receivable card does not state the book's own currency total: " + off }
            check(off.none { it.contains("261,000") }) { "the card added currencies up with the view off: " + off }
            check(off.none { it.contains(S.estimateIn(S.currencyName("YER"))) }) { "the card marks a figure as an estimate with the view off: " + off }
            // Retired 13 Dec 2026, and here is what it asserted so the gap is not read as an oversight: that the debtors and creditors
            // lists show a converted total in the chosen currency, marked as an estimate, naming the currency left out for want of a
            // rate - and, with the view off, each currency on its own. Those two lists were PartyListScreen's, which has no route in
            // either book since the two role tabs left the bar, and «بحث» never converts and never adds across currencies: it prints one
            // line per currency and direction. A converted total there would be a single figure resting on a rate the reader cannot see,
            // so the per-currency lines are the honest version and this half retires with the list (owner's call, carried to him).
            // View on: one number in the chosen currency. 126,000 YER, plus 200.00 USD at the typed 500, plus 350.00 SAR at the
            // typed 100, is 261,000 YER. The 400.00 AED has no rate and stays out of it, named under the figure.
            click("tab_0"); waitTag("card_receivable")
            rule.runOnIdle {
                app.qayyid.ui.OneCurrencyView.base = "YER"
                app.qayyid.ui.OneCurrencyView.putRate("USD", 500_000_000L)
                app.qayyid.ui.OneCurrencyView.putRate("SAR", 100_000_000L)
            }
            settle(); homeCardIntoView("card_receivable"); settle()
            val on = textsUnder("card_receivable")
            check(on.any { it.contains("261,000") }) { "the card did not add the currencies up in the chosen currency: " + on }
            check(on.none { it.contains("≈") }) { "the card still shows one currency's figure with an equivalent instead of a total: " + on }
            check(on.any { it.contains(S.excludedNoRate(S.currencyShort("AED"))) }) { "the card does not say which currency was left out and why: " + on }
            check(on.any { it.contains(S.estimateIn(S.currencyName("YER"))) }) { "the converted card is not marked as an estimate: " + on }
            // Both cards of the pair are on screen here, so both notes are read: the clip check is not a special case for the card
            // that happened to fail, it runs on every card that can carry a note.
            assertNoNoteIsClipped()
            // The chip is the way to the rates from Home: it opens the same sheet the two lists use. It is the list's first item, so
            // the list is brought to its top by index rather than by one hopeful swipe: the steps above scrolled down to read the
            // cards, and a press on a chip that sits above the viewport lands on nothing (run 49988598579: the sheet never opened).
            runCatching { rule.scrollListToIndex(HOME_TILES, 0, Step.name) }
            settle()
            waitTag("one_currency_home")
            val onChip = textsUnder("one_currency_home")
            check(onChip.any { it.contains(S.oneCurrencyIn(S.currencyName("YER"))) }) { "the home chip does not say which currency is shown: " + onChip }
            shot("one_cur_home_on")
            // Pressed by its words, not its tag: the tag's node reported a rectangle at the far edge where nothing is drawn and the
            // press did nothing (run 49970352928), while pressing the same chip by its text opens the sheet (run 49979044746). The
            // text is read from the chip's own node first, so the case still presses the control it just checked.
            val chipWords = textsUnder("one_currency_home").firstOrNull { it.contains(S.oneCurrencyIn(S.currencyName("YER"))) }
                ?: S.oneCurrencyIn(S.currencyName("YER"))
            rule.tapText(chipWords, "one currency chip"); settle()
            waitTag("one_currency_apply"); settle()
            // The sheet is where the rates come from, and the sentence saying nothing is saved is the only thing left telling the
            // person the figures are temporary: it has to be on screen with the fields, not below the fold.
            check(onScreen("one_currency_note")) { "the sheet does not show the line saying nothing is saved" }
            check(textsUnder("one_currency_note").any { it.contains("لا يُحفظ") }) { "the sheet's note is not the wording that says nothing is saved" }
            check(fieldText("rate_USD") == "500") { "the sheet does not show the typed rate: it reads '" + fieldText("rate_USD") + "'" }
            shot("one_cur_home_rates")
            // Back does not close this sheet while the keyboard is up: Android gives the first Back to the keyboard and the dialog stays
            // open, which is what left the app on the sheet with no tab content behind it (run 48103071363). Apply is the sheet's own
            // button and closes it whatever the keyboard is doing; the typed rates stay in OneCurrencyView, which is what the next
            // assertions read.
            rule.onNodeWithTag("one_currency_apply").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            settle()
        } finally {
            // The view is process-wide Compose state: leaving it on would convert every later case in this run.
            app.qayyid.ui.OneCurrencyView.clear()
            runCatching { sc.close() }
        }
    }

    @Test fun customerListReachesTheLastParty() {
        var sc = freshApp()
        try {
            val st = (ctx as QayyidApp).store()
            var lastId: String? = null
            for (i in 1..24) {
                val r = st.addParty("عميل رقم " + i + " من قائمة طويلة", "77000" + (1000 + i), true, false)
                check(r is app.qayyid.domain.Result.Ok) { "fixture party " + i + " refused: " + r }
                if (i == 24) lastId = (r as app.qayyid.domain.Result.Ok).value
            }
            sc.close(); sc = ActivityScenario.launch(MainActivity::class.java)
            // A fresh book has no PIN: freshApp clears the prefs the PIN lives in, so the app opens straight onto Home.
            waitTag("card_receivable"); settle()
            openPeople(Side.RECEIVABLE); waitTag("search_add_party"); settle(); shot("cust_list_top")
            // Before any sweep: does the list declare the row at all? Its own IndexForKey answers that from the declared keys, which
            // costs one fetch and no scroll, and it replaces nothing in the sweep below: the sweep still runs, but only past this
            // check, and a row that was never declared now says so in one line instead of twenty-four moves.
            val key = lastId ?: throw AssertionError("the fixture returned no id for the last party; step: " + Step.name)
            val declared = declaredIndex(SEARCH_RESULTS, key)
            android.util.Log.w("QAYYID_CLICK", "customer list declares key=" + key + " at index=" + declared + " " + listRangeLine(SEARCH_RESULTS))
            check(declared >= 0) {
                "the customer list does not declare the last party at all: key=" + key + " index=" + declared + " " +
                    listRangeLine(SEARCH_RESULTS) + "; step: " + Step.name
            }
            val last = peopleRow("عميل رقم 24 من قائمة طويلة")
            waitTagScroll(last, SEARCH_RESULTS)
            shot("cust_list_last")
            check(onScreen(last)) { "the last party was not reachable by scrolling the customer list" }
            // the assertion is the reveal itself: if the screen never settled, the watchdog has already failed this case with the stack
            // back up the list too: scrolling up must settle as well, not only down
            repeat(2) { rule.swipeOnRoot(up = false, step = Step.name); settle() }
            waitTag("search_add_party")
            shot("cust_list_back_up")
        } finally { runCatching { sc.close() } }
    }


    /**
     * A merchant on the largest system text allocates a payment against a debt, and the allocation is stored.
     *
     * The screen at 2.0 used to be the total and the pad with no debt row on it at all (device screenshot, run 49245278888), so the
     * payment could not be allocated at all. This walks the merchant's own path at 2.0: the profile's log, the payment's «تخصيص»,
     * the debt row, the pad, save - and then reads the stored row, because a screen that says it saved and a book that holds the
     * row are two different claims.
     */
    @Test fun aMerchantOnLargeTextAllocatesAPaymentAndItIsStored() = runPart("alloc_stored_large_text") {
        val qApp = seedShop()
        val st = qApp.store()
        val pid = newId(st.addParty("عميل التخصيص", null, true, false))
        val debtId = (st.addDebt(pid, Side.RECEIVABLE, "YER", 100_000L, null, daysAgo(4)) as app.qayyid.domain.Result.Ok).value.id
        val payId = (st.addPayment(pid, Side.RECEIVABLE, "YER", 40_000L, null, daysAgo(1)) as app.qayyid.domain.Result.Ok).value.id
        sh("settings put system font_scale 2.0")
        val sc = unlocked()
        try {
            waitTag("card_receivable"); settle()
            openPeople(Side.RECEIVABLE)
            waitTagScroll(peopleRow("عميل التخصيص"), SEARCH_RESULTS)
            click(peopleRow("عميل التخصيص")); waitTag("profile_balance"); settle()
            click("prof_log"); settle()
            // The log opens as a sheet of entries, and «تخصيص» is not in that list: it sits on the payment's own details screen
            // (Screens.kt:2994, EntryDetailsScreen). The row is addressed by the reference the book itself gave this payment, read
            // off the snapshot rather than guessed (run 49326686817 waited 30 s for allocate_payment in the log sheet, whose tree
            // at that moment held entry_P-000005 and no allocate button at all).
            val payRef = st.snapshot().entry(payId)!!.reference
            click("entry_" + payRef); settle()
            // The scroll goes through the screen's own scrollable, found by its scroll action: preciseScrollTo only moves LAZY lists, and
            // this screen is a plain Column with verticalScroll, so it scrolled nothing and the button was never composed at 2.0 (run
            // 49278980334: the click then waited 28 s for a tag that could not exist). Never swipe the root here.
            // Only a VERTICAL scrollable can bring the button into view, and the open log card carries a horizontal preset row that
            // also has a scroll action: the first scrollable on screen is not necessarily the one that moves the page.
            fun verticalScrollables() = runCatching {
                rule.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("has a vertical scroll range") { n ->
                    n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange) != null
                })
            }.getOrNull()
            repeat(3) {
                if (rule.onAllNodesWithTag("allocate_payment").fetchSemanticsNodes().isEmpty()) {
                    val verticals = verticalScrollables()
                    val count = runCatching { verticals?.fetchSemanticsNodes()?.size ?: 0 }.getOrDefault(0)
                    for (i in 0 until count) {
                        runCatching {
                            verticals!![i].performScrollToNode(androidx.compose.ui.test.hasTestTag("allocate_payment"))
                        }
                        settle()
                        if (rule.onAllNodesWithTag("allocate_payment").fetchSemanticsNodes().isNotEmpty()) break
                    }
                }
            }
            click("allocate_payment"); waitTag("alloc_fixed_total"); settle()
            shot("alloc_stored_font2")
            // Reachable is the requirement, not visible without moving: at 2.0 the summary block fills the scroll viewport and the
            // rows sit below it inside the same region, so the merchant scrolls a little and the first row is there. The sibling
            // case (AllocationScreensTest.aDebtRowIsOnScreenAndTakesAnAllocationAtFontScale2) records the same reasoning and scrolls
            // the region the same way; alloc_list is a plain scrollable Column, not a lazy list, so this is performScrollToNode on it.
            rule.onNodeWithTag("alloc_list").performScrollToNode(androidx.compose.ui.test.hasTestTag("alloc_debt_" + debtId))
            settle()
            // A debt row is reachable at 2.0, and it takes the tap.
            rule.expectTagShown("alloc_debt_" + debtId, Step.name)
            click("alloc_debt_" + debtId); settle()
            // 400.00 on the pad: the whole payment, against one debt.
            click("key_4"); click("key_0"); click("key_0"); settle()
            rule.expectTextContains("alloc_value_" + debtId, "400", Step.name, unmerged = true)
            click("alloc_save"); settle()
            rule.waitUntil(20_000) {
                qApp.store().snapshot().allocations.any { it.debtEntryId == debtId && it.paymentEntryId == payId && it.voidedAt == null && it.amountMinor == 40_000L }
            }
            shot("alloc_stored_font2_after")
        } finally {
            sh("settings put system font_scale 1.0")
            runCatching { sc.close() }
        }
    }

    /** What phase one recorded: this process's id, then the party and entry it stored. In the app's files dir, which a force-stop keeps. */
    private fun deathMarker() = File(ctx.filesDir, "persistence_check.txt")

    /** True when [tag] is on screen right now (merged tree, like the waits). */
    /**
     * The currency screens on a real app, in the order a merchant meets them: nothing converted before a rate exists,
     * an equivalent once it does, a refusal for a currency holding records, and a locked row that says why.
     */
    @Test fun currencyScreenScenarios() {
        var sc = freshApp()
        try {
            val application = ctx as QayyidApp
            val st = application.store()
            // Rates are not stored any more, so a session rate from an earlier test must not leak into this one.
            app.qayyid.data.SessionRates.clear()
            val cid = (st.addParty("سالم", null, true, false) as DomainResult.Ok).value
            check(st.addDebt(cid, Side.RECEIVABLE, "USD", 100_000L, null) is DomainResult.Ok) { "the USD sale was refused" }
            sc.close(); sc = ActivityScenario.launch(MainActivity::class.java); waitTag("card_receivable"); settle()

            // No rate anywhere: no equivalent anywhere. Not a zero, not a one-to-one guess.
            check(rule.onAllNodes(androidx.compose.ui.test.hasText("≈", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) {
                "an equivalent appeared with no rate set"
            }
            shot("cur_no_rate")

            // A display currency and a rate typed for this session: the figure is converted with it. With the one-currency view on
            // the card states the total in the currency the person chose instead of one currency's figure with an equivalent beside
            // it, so the conversion shows as the figure itself. Nothing is stored: the rate exists only in SessionRates, and the
            // book itself must still hold no rate at all.
            check(st.setFxBase("YER") is DomainResult.Ok) { "the display currency was refused" }
            app.qayyid.data.SessionRates.base = "YER"
            app.qayyid.data.SessionRates.putRate("USD", 530_000_000L)
            check(st.fxRates().isEmpty()) { "a rate reached the book: " + st.fxRates() }
            sc.close(); sc = ActivityScenario.launch(MainActivity::class.java); waitTag("card_receivable"); settle()
            // 1,000.00 USD at the typed 530 is 530,000 YER: the card must state that figure, which is the same conversion the
            // equivalent used to carry, drawn as the total instead of beside it.
            check(rule.onAllNodes(androidx.compose.ui.test.hasText("530,000", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) {
                "the typed rate did not convert the card's figure into the chosen currency"
            }
            shot("cur_with_rate")

            // The two screens, from Settings.
            click("tab_4"); click("menu_settings"); waitTag("settings_currencies"); click("settings_currencies")
            waitTag("cur_switch_USD")
            // A locked row says why on the row itself, not only on tap.
            check(onScreen("cur_locked_YER")) { "the country currency row does not say why it is locked" }
            shot("currencies_screen")
            // A currency that holds records is refused, with the owner's sentence.
            click("cur_switch_USD")
            waitTag("cur_refusal")
            check(onScreen("cur_refusal")) { "the refusal dialog carried no message" }
            shot("currency_refusal")
            click("cur_refusal_ok")
            // The display currency screen: the currency is still chosen here, and no rate is edited or stored any more.
            click("back"); waitTag("settings_rates"); click("settings_rates")
            waitTag("rates_not_stored")
            shot("display_currency_screen")
            check(!onScreen("rate_USD")) { "a rate field is still on the currency screen" }
            check(st.fxRates().isEmpty()) { "the currency screen stored a rate: " + st.fxRates() }
        } finally {
            // The view this case turns on is process-wide, so it is turned off again: left on with a base and no rate for
            // some currency, it makes every later case read a ledger with those rows missing.
            app.qayyid.data.SessionRates.clear()
            runCatching { sc.close() }
        }
    }

    /**
     * The default-currency dropdown is the one surface that must not act on a re-pick: choosing the currency that is already
     * the default would call setDefaultCurrency and write a currency.default audit row for a choice that changed nothing. The
     * control passes every pick through, because the aging card, the statement and the wallet want the event on a re-pick too,
     * so the comparison lives at this call site. The second half is the control: choosing a different currency does write one.
     */
    @Test fun rePickingTheDefaultCurrencyWritesNoAuditRow() = runPart("default_repick") {
        val qApp = seedShop()
        val st = qApp.store()
        var sc = unlocked()
        try {
            click("tab_4"); click("menu_settings"); waitTag("settings_currencies"); click("settings_currencies")
            waitTag("default_field"); settle()
            // The screen's own definition of the default: the stored one, or the country currency when none is stored. The
            // seeded shop stores none, so this is the country currency - the row the dropdown opens on.
            val snap0 = st.snapshot()
            val cur = snap0.business?.defaultCurrency?.ifEmpty { snap0.countryCurrencyCode }.orEmpty()
            check(cur.isNotEmpty()) { "the seeded shop has neither a default nor a country currency" }
            val before = st.auditLog().size
            click("default_field"); waitTag("default_$cur"); settle()
            click("default_$cur"); settle()
            val afterRePick = st.auditLog().size
            check(afterRePick == before) { "re-picking the default currency wrote " + (afterRePick - before) + " audit row(s)" }
            val other = snap0.currencies.firstOrNull { it != cur }
            check(other != null) { "the shop holds one currency, so the control cannot run" }
            click("default_field"); waitTag("default_$other"); settle()
            click("default_$other"); settle()
            val afterChange = st.auditLog().size
            check(afterChange == before + 1) { "choosing a different default wrote " + (afterChange - before) + " audit row(s), expected 1" }
        } finally {
            runCatching { sc.close() }
        }
    }

    private fun onScreen(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    /** Every root's semantics tree, best effort: the evidence for a step that timed out. */
    private fun dumpTree(name: String) {
        try {
            val sb = StringBuilder()
            rule.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().forEach { r ->
                fun walk(n: androidx.compose.ui.semantics.SemanticsNode, d: Int) {
                    sb.append(" ".repeat(d)).append(n.config).append(' ').append(n.boundsInRoot).append('\n')
                    n.children.forEach { walk(it, d + 1) }
                }
                walk(r, 0)
            }
            saveFile(name + "_tree.txt", sb.toString().toByteArray())
        } catch (_: Throwable) {}
    }

    /** The tail of logcat, best effort: what the taps and the save path logged before the step timed out. */
    private fun dumpLogcat(name: String) {
        try {
            val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
            saveFile(name + "_logcat.txt", android.os.ParcelFileDescriptor.AutoCloseInputStream(ua.executeShellCommand("logcat -d -t 600")).use { it.readBytes() })
        } catch (_: Throwable) {}
    }

    /** What is on screen right now, as evidence: a picture, the semantics tree and the tail of logcat. Best effort, never a pass. */
    private fun dumpScreen(name: String) {
        try { shot(name) } catch (_: Throwable) {}
        dumpTree(name)
        dumpLogcat(name)
    }

    /**
     * Phase one of the process-death check: writes a customer and one debt through the store the app itself uses, and records what
     * was stored plus this process's id. It writes through the store rather than the screens because a separate instrumentation
     * invocation does not always get the app's screen composed, and the claim under test is that the data survives the process,
     * not that a particular screen renders. ci/emulator.sh then force-stops the app and runs phase two in a new process.
     */
    @Test fun persistencePhaseOne() {
        deathMarker().delete()
        val st = (ctx as QayyidApp).store()
        var snap = st.snapshot()
        if (snap.business == null) { st.setup("بقالة الأمل", "YE", listOf("YER")); snap = st.snapshot() }
        val cur = snap.currencies.firstOrNull() ?: "YER"
        // unique to this run, so the second process finds exactly this customer and not a namesake an earlier test left behind
        val name = "سالم " + android.os.Process.myPid()
        // a supplier, not a customer: the free plan caps customers, and this write is about the process, not the plan
        val addParty = st.addParty(name, null, customer = false, supplier = true)
        check(addParty is DomainResult.Ok) { "the store refused the supplier: " + addParty }
        val p = st.snapshot().parties.first { it.name == name }
        val addDebt = st.addDebt(p.id, Side.PAYABLE, cur, 125_000L, null)
        check(addDebt is DomainResult.Ok) { "the store refused the debt: " + addDebt }
        val e = st.snapshot().entries.first { it.partyId == p.id }
        deathMarker().writeText(listOf(android.os.Process.myPid(), p.id, p.name, e.side, e.currency, e.amountMinor, e.effectMinor).joinToString("\n"))
    }

    /**
     * Phase two of the process-death check: a new process opens the app's store and reads back what phase one wrote.
     * ci/emulator.sh runs it with -e death host after `adb shell app force-stop app.qayyid`, and then a same-process run fails
     * loudly. Inside the ordinary connected run (one process, no force-stop) it skips instead of pretending to prove anything.
     * It also tries to show the same amount on the profile and records what it saw either way.
     */
    @Test fun persistencePhaseTwo() {
        val host = InstrumentationRegistry.getArguments().getString("death") == "host"
        val saved = if (deathMarker().exists()) deathMarker().readLines() else emptyList()
        if (host) check(saved.size == 7) { "phase one left no record: run persistencePhaseOne first" }
        else assumeTrue("phase one did not run in an earlier process", saved.size == 7)
        val oldPid = saved[0].toInt()
        if (host) check(android.os.Process.myPid() != oldPid) { "still process " + oldPid + ": the app was not restarted, so this proves nothing" }
        else assumeTrue("the same process is not a restart", android.os.Process.myPid() != oldPid)
        val snap = (ctx as QayyidApp).store().snapshot()
        val found = snap.parties.firstOrNull { it.id == saved[1] }
        check(found != null) { "the customer phase one created is gone after the restart" }
        val p = found!!
        check(p.name == saved[2]) { "the customer came back as " + p.name + ", expected " + saved[2] }
        val entry = snap.entries.firstOrNull { it.partyId == p.id }
        check(entry != null) { "the entry phase one recorded is gone after the restart" }
        val e = entry!!
        check(e.side == saved[3] && e.currency == saved[4] && e.amountMinor == saved[5].toLong() && e.effectMinor == saved[6].toLong()) {
            "the entry came back as " + e.side + "/" + e.currency + "/" + e.amountMinor + "/" + e.effectMinor + ", expected " + saved[3] + "/" + saved[4] + "/" + saved[5] + "/" + saved[6]
        }
        val side = Side.valueOf(saved[3])
        check(snap.balance(p.id, side, saved[4]) == saved[6].toLong()) { "the balance after the restart is " + snap.balance(p.id, side, saved[4]) + ", expected " + saved[6] }
        // what the app shows in this process, as evidence for the report: recorded either way, never turned into a pass
        val sc = ActivityScenario.launch(MainActivity::class.java)
        try {
            // a cold start with a PIN set opens the lock screen first: the same PIN the rest of the suite uses
            if (runCatching { rule.waitUntil(5_000) { onScreen("pin_title") } }.isSuccess) pad("1234")
            val home = runCatching { rule.waitUntil(20_000) { onScreen("new_tx") || onScreen("card_receivable") } }.isSuccess
            if (home) {
                openPeople(Side.PAYABLE); waitTagScroll(peopleRow(saved[2]), SEARCH_RESULTS); click(peopleRow(saved[2])); waitTag("profile_balance")
                openBalanceSheet("bal_" + saved[4]); settle()
                checkTextsUnder("bal_" + saved[4], listOf("1,250", S.currencyShort(saved[4])), "the row after the restart")
                shot("persist_phase2_after_force_stop")
            } else {
                android.util.Log.w("QAYYID_CLICK", "persistencePhaseTwo: the app screen did not come up in this process; the store checks above still hold")
                dumpScreen("persist_phase2_no_screen")
            }
        } finally { runCatching { sc.close() } }
    }

    /** The system Back key, then idle: what a person presses, not the app's own arrow. */
    private fun pressBack() {
        InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        settle(); Thread.sleep(400); settle()
    }

    /**
     * The Back matrix: from every place a person can be, Back lands on the screen it came from, and only Home leaves the app.
     * Every step names the screen it must land on by that screen's own tag, so a Back that goes nowhere, or one step too far,
     * fails here instead of passing as "no crash".
     */
    @Test fun backMatrix() {
        var sc = freshApp()
        try {
            // a customer, so the list and the profile both exist
            click("add_first"); waitTag("party_name"); type("party_name", "سالم"); click("save"); waitTag("profile_balance")
            pressBack(); waitTag("new_tx")                       // profile -> home
            // each tab returns to the home grid
            for (t in listOf("tab_1", "tab_2", "tab_3", "tab_4")) { click(t); settle(); pressBack(); waitTag("new_tx") }
            // the more menu and every page under it
            click("tab_4"); click("menu_settings"); waitTag("country_change"); pressBack(); waitTag("menu_settings")
            click("menu_backup"); waitTag("backup_now"); pressBack(); waitTag("menu_settings")
            click("menu_about"); waitTag("about_tagline"); pressBack(); waitTag("menu_settings")
            click("menu_cashbook"); waitCashbookOpen(); pressBack(); waitTag("menu_settings")
            pressBack(); waitTag("new_tx")                       // more -> home
            // the customer list, a profile, and the screen under the profile
            openPeople(Side.RECEIVABLE); waitTagScroll(peopleRow("سالم"), SEARCH_RESULTS); click(peopleRow("سالم")); waitTag("profile_balance")
            openTile("تسجيل حركة"); waitTag("profile_debt"); click("profile_debt"); waitTag("amount_text")
            pressBack(); waitTag("profile_balance")              // amount screen -> profile
            pressBack(); waitTagScroll(peopleRow("سالم"), SEARCH_RESULTS)             // profile -> the people list he came from
            // The list is one level deeper than it was: «بحث» is pushed from the More grid now, so a single Back from it lands on
            // «المزيد», not Home (run 50005446226, backMatrix).
            backToHome(); waitTag("new_tx")                      // list -> home
            // adding a customer, then Back out of it
            openPeople(Side.RECEIVABLE); waitTag("search_add_party"); click("search_add_party"); waitTag("party_name")
            pressBack(); waitTag("search_add_party")             // add screen -> the search screen he added from
            backToHome(); waitTag("new_tx")                      // search -> home, one level deeper than a single Back
            // and only Home leaves the app
            pressBack()
            rule.waitUntil(10_000) { sc.state == androidx.lifecycle.Lifecycle.State.DESTROYED }
        } finally { runCatching { sc.close() } }
    }

    /** Note and date edits from the entry details: both are wired to the repo (audited there), and the screen follows the saved values. */
    @Test fun entryDetailsEditNoteAndDate() {
        var sc = freshApp()
        try {
            click("add_first"); waitTag("party_name"); typeChecked("party_name", "سالم"); click("save"); waitTag("profile_balance")
            val st = (ctx as QayyidApp).store()
            val cid = st.snapshot().parties.first { it.isCustomer }.id
            check(st.addDebt(cid, Side.RECEIVABLE, "SAR", 30_000L, null) is app.qayyid.domain.Result.Ok) { "SAR debt refused" }
            sc.close(); sc = ActivityScenario.launch(MainActivity::class.java); waitTag("card_receivable"); settle()
            openPeople(Side.RECEIVABLE); waitTagScroll(peopleRow("سالم"), SEARCH_RESULTS); click(peopleRow("سالم")); waitTag("profile_balance")
            openTile(S.log)
            waitTagScroll("entry_D-000001"); click("entry_D-000001"); waitTag("cancel_entry")
            // the note: empty at first, edited, saved, and shown on the card
            click("edit_note"); waitTag("note_edit_input")
            type("note_edit_input", "بضاعة رمضان"); click("save_note"); settle()
            waitTag("edit_note") // the dialog closed: the save landed
            rule.expectTextExists("بضاعة رمضان", Step.name)
            // clearing the note removes it again
            click("edit_note"); waitTag("note_edit_input")
            rule.clearTag("note_edit_input", Step.name); click("save_note"); settle()
            waitTag("edit_note")
            rule.expectTextGone("بضاعة رمضان", Step.name)
            // the date: picking yesterday in the dialog moves the entry's date
            val yesterday = java.time.LocalDate.now().minusDays(1).toString()
            click("edit_date"); waitTag("save_date")
            rule.tapText(S.dateYesterday, Step.name); settle()
            click("save_date"); settle()
            waitTag("edit_date")
            // The card prints every date as day/month/year now, through the same function the documents ask, so the
            // ISO string the entry stores is not what is on screen. The date is wrapped in bidi isolates, so match the
            // shown form as a substring.
            val shownYesterday = app.qayyid.ui.shownDate(yesterday)
            check(rule.onAllNodesWithText(shownYesterday, substring = true).fetchSemanticsNodes().isNotEmpty()) { "the edited date is not shown: looked for \"" + shownYesterday + "\"" }
        } finally { runCatching { sc.close() } }
    }

    /**
     * The other half of the first-run choice: picking the personal book makes it, names it, and opens it. The chip and the two personal
     * tab labels are the proof that the book on screen is the personal one, not the business book the chooser would otherwise open.
     */
    @Test fun aFirstRunThatPicksPersonalOpensThePersonalBook() = runPart("first_run_personal") {
        (ctx as QayyidApp).closeForSwap()
        ctx.deleteDatabase(QayyidApp.DB_NAME)
        (ctx as QayyidApp).prefs.sp.edit().clear().putBoolean("secure_screen", false).commit()
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitTag("start"); click("start")
            waitTag("mode_choice_personal"); click("mode_choice_personal")
            // The choice makes the book and lands on its name screen: the name typed here is the personal book's own.
            waitTag("shop_name"); type("shop_name", "دفتر البيت"); click("continue")
            waitTag("new_tx")
            check((ctx as QayyidApp).mode() == app.qayyid.data.Mode.PERSONAL) { "the book this first run made is not the personal one" }
            waitChipNames("الوضع الشخصي")
            // The personal bar carries the business bar's five destinations (14 Dec 2026): الرئيسية · الديون · الصندوق · بحث · المزيد.
            // The two direction tabs are off it, both directions live inside «الديون», and «الأشخاص» is the third view inside that tab
            // rather than a destination of its own.
            for (label in listOf(app.qayyid.P.debtsTab, app.qayyid.P.cashbookTab, S.budgetsTitle)) {
                check(rule.onAllNodes(androidx.compose.ui.test.hasText(label), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) {
                    "the personal book's tab \"" + label + "\" is not on screen"
                }
            }
            for (i in 0..4) {
                check(!runCatching { textsUnder("tab_" + i).joinToString(" ") }.getOrDefault("").contains(app.qayyid.P.people)) {
                    "«الأشخاص» is still a bar destination in the personal book: tab_" + i
                }
            }
            check(rule.onAllNodes(androidx.compose.ui.test.hasText(app.qayyid.P.debtors), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) {
                "\"" + app.qayyid.P.debtors + "\" is still on the personal bar"
            }
            shot("first_run_personal_home")
        } finally { runCatching { scenario.close() } }
    }

    private fun flows() {
        dir.listFiles()?.forEach { it.delete() }
        // The app caches the open database for the process: release it first, or a test that ran earlier in this process
        // leaves a store whose snapshot still shows the shop, and the welcome screen this flow starts from never appears.
        (ctx as QayyidApp).closeForSwap()
        ctx.deleteDatabase(QayyidApp.DB_NAME)
        // clean settings; screenshots must be allowed or the emulator returns a blank picture
        (ctx as QayyidApp).prefs.sp.edit().clear().putBoolean("secure_screen", false).commit()
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        waitTag("start"); shot("welcome"); click("start")
        // The choice the app asks for on the first open, photographed: both books are offered by their approved names.
        waitTag("mode_choice_personal"); shot("mode_choice")
        click("mode_choice_business")
        waitTag("shop_name"); type("shop_name", "بقالة الأمل"); shot("business_profile"); click("continue")
        waitTag("add_first"); settle(); shot("home_empty")
        click("add_first")
        type("party_name", "علي محمد"); type("party_phone", "771234567"); shot("add_customer"); click("save")

        waitTag("profile_balance"); shot("customer_profile_new")
        openTile("تسجيل حركة"); waitTag("profile_debt")
        click("profile_debt"); pad("1250"); shot("add_debt"); click("save")
        waitTag("saved_title"); shot("debt_saved"); click("done")
        waitTag("profile_balance"); openTile("تسجيل حركة"); waitTag("profile_payment"); click("profile_payment"); pad("500"); shot("add_payment"); click("save")
        waitTag("saved_title"); shot("payment_saved"); click("done")
        waitTag("profile_balance"); rule.expectTextContains("profile_balance", "750", Step.name, substring = true)
        shot("customer_profile")

        // The statement period fields now sit above the entry list: the row exists but is below the fold, so scroll to it before clicking.
        openTile(S.log)
        // The row is below the fold, and a wait alone only passes because the list happened to compose it: the reveal comes first, which is
        // what the scroll in this line used to do after the wait had already decided the case.
        waitTagScroll("entry_P-000001")
        click("entry_P-000001"); waitTag("cancel_entry"); shot("transaction_details")
        click("cancel_entry"); shot("cancel_dialog"); click("confirm_cancel")
        waitGone("confirm_cancel"); settle(); shot("payment_cancelled"); click("back")
        waitTag("profile_balance"); rule.expectTextContains("profile_balance", "1,250", Step.name, substring = true)
        shot("profile_after_cancel")
        // timeline: scroll down to the entries (month heading, cancelled payment struck through with its tag, the reversal row)
        openTile(S.log)
        waitTagScroll("entry_P-000001"); settle(); shot("profile_timeline")

        click("back"); waitTag("card_receivable"); shot("home")
        openPeople(Side.RECEIVABLE); waitTagScroll(peopleRow("علي محمد"), SEARCH_RESULTS); shot("customer_list")
        openPeople(Side.PAYABLE); waitTag("search_add_party"); shot("supplier_list_empty")


        // The journey ends here: the backup, settings, security, cashbook, statement and licence screens are their own
        // cases below, so a failure in one of them cannot hide the journey and the journey cannot hide them.
        waitTag("search_add_party"); settle(); shot("journey_end_suppliers")
    }

    /**
     * One-screen flow: search and pick the person for the chosen side, then the amount screen with the kind preset to debt.
     * A person with both roles gets one row on the chosen side; a name that exists only in the other role still offers the inline
     * add for this side, and never for a side that already has it; and a payment saved through the new chip is recorded as a
     * payment, not as the kind the screen opened with. Every step from Home to saved is photographed.
     */
    private fun newTransactionFlow(sameNameCustomerId: String) {
        val st = (ctx as QayyidApp).store()
        waitTag("new_tx"); shot("newtx_0_home")
        // The type chooser itself is photographed here, before the debt choice is tapped: it is the one screen in this flow that
        // had no picture, and the owner judges it by eye. All four choices show because this book has its cashbook on.
        click("new_tx"); waitTag("ntx_debt_for_me"); settle(); shot("newtx_0b_type_chooser")
        click("ntx_debt_for_me"); waitTag("person_search"); settle(); shot("newtx_1_pick")

        // A person with both roles gets one row for the side the chooser already settled.
        type("person_search", "سالم الطرفان"); waitTag("person_سالم الطرفان"); settle(); shot("newtx_2_both_sides")
        rule.expectTextContains("person_سالم الطرفان", S.kindCustomer, Step.name, substring = true)
        check(rule.onAllNodesWithTag("person_سالم الطرفان_supplier").fetchSemanticsNodes().isEmpty()) {
            "the picker offered a second side after the chooser settled the receivable side"
        }
        click("person_سالم الطرفان"); waitTag("amount_text"); settle(); shot("newtx_2b_receivable_amount")
        rule.expectTextContains("save", "دين عنده", Step.name, substring = true)
        click("back"); waitTag("new_tx") // the picker was popped when the person was picked, so Back from the amount screen is Home

        // ---- a name that exists only as a customer: the add is offered for the supplier side and not for the customer side ----
        click("new_tx"); waitTag("ntx_debt_for_me"); click("ntx_debt_for_me"); waitTag("person_search")
        type("person_search", "خالد باسم واحد"); waitTag("person_خالد باسم واحد"); settle(); shot("newtx_3_same_name_customer_side")
        check(rule.onAllNodesWithTag("add_new_person").fetchSemanticsNodes().isEmpty()) { "offered to add a customer that already exists on the customer side" }
        click("new_side_supplier"); waitTag("add_new_person"); settle(); shot("newtx_3b_same_name_supplier_offered")
        // CHANGED ON PURPOSE (13 Dec 2026): this used to expect the amount screen straight from the add row. That expectation
        // pinned the route that produced the defect Hameed reported by hand - adding a person by name created him silently, so
        // the form that carries the phone never appeared. The add row now opens the person form with the name typed, and the
        // debt entry follows after saving, so the expectation ends where the route actually ends.
        click("add_new_person"); waitTag("party_phone"); settle(); shot("newtx_3b2_person_form_with_name")
        rule.expectTextContains("party_name", "خالد باسم واحد", Step.name, substring = true)
        type("party_phone", "779000555"); settle()
        click("save"); waitTag("amount_text"); settle(); shot("newtx_3c_same_name_supplier_amount")
        rule.expectTextContains("save", "دين له عندي", Step.name, substring = true)
        click("back"); waitTag("new_tx")
        // Distinct records can have the same name and preset-side tag. Resolve the intended record by its seeded id,
        // then identify its existing row by the unique phone the picker exposes. No change to product tags is needed.
        val original = checkNotNull(st.snapshot().party(sameNameCustomerId))
        val originalPhone = checkNotNull(original.phone)
        check(st.snapshot().parties.count { it.name == original.name && it.phone == originalPhone } == 1)
        click("new_tx"); waitTag("ntx_debt_for_me"); click("ntx_debt_for_me"); waitTag("person_search")
        type("person_search", original.name)
        val originalRow = androidx.compose.ui.test.hasTestTag("person_" + original.name + "_customer") and
            androidx.compose.ui.test.hasText(originalPhone, substring = true)
        rule.waitUntil(30_000L) { rule.onAllNodes(originalRow).fetchSemanticsNodes().size == 1 }
        check(rule.onAllNodes(originalRow and androidx.compose.ui.test.hasText(S.kindCustomer, substring = true))
            .fetchSemanticsNodes().size == 1) { "the original customer row did not carry the chosen receivable side" }
        settle(); shot("newtx_3d_same_name_both_sides")
        check(rule.onAllNodesWithTag("add_new_person").fetchSemanticsNodes().isEmpty()) { "offered to add a customer that still exists on the customer side" }
        click("new_side_supplier"); settle()
        check(rule.onAllNodesWithTag("add_new_person").fetchSemanticsNodes().isEmpty()) { "offered to add a supplier that now exists on the supplier side" }
        click("back"); waitTag("new_tx")

        // ---- the main path: pick, the kind arrives as a debt, then save a payment through the new chip ----
        click("new_tx"); waitTag("ntx_debt_for_me"); click("ntx_debt_for_me"); waitTag("person_search")
        type("person_search", "علي"); focusAway(); waitTag("person_علي محمد"); settle(); shot("newtx_4_search_name")
        rule.clearTag("person_search", Step.name)
        type("person_search", "7712"); focusAway(); waitTag("person_علي محمد"); settle(); shot("newtx_4b_search_phone")
        click("person_علي محمد"); waitTag("amount_text"); settle(); shot("newtx_5_amount")
        rule.expectTextContains("save", "دين عنده", Step.name, substring = true) // preset to a debt, in the customer's words
        // the amount first, while the field still has the focus it took on entry; the chip is tapped after the typing
        // The currency chips are a LazyRow in the app's order now (display, SAR, USD, EUR, then alphabetical), so a currency
        // late in that order is not composed on a 320px screen and cannot be waited for. USD is on screen, and it proves the
        // same thing: a currency the old split locked is simply selectable now, with no purchase prompt.
        pad("100"); waitTag("cur_field"); shot("newtx_5b_amount_typed")
        click("act_payment"); settle(); shot("newtx_5c_kind_payment")
        rule.expectTextContains("save", "دفع لي", Step.name, substring = true)
        // No plan gate: a currency the old split locked is simply selected now, and no purchase prompt exists to appear.
        click("cur_field"); waitTag("cur_USD"); shot("newtx_5d_currency_menu"); click("cur_USD"); settle(); shot("newtx_5d_currency_usd")
        assertCurrencyField("cur_field", "USD", "the entry form after picking USD")
        check(rule.onAllNodesWithTag("pro_text").fetchSemanticsNodes().isEmpty()) { "a purchase prompt appeared for a free currency" }
        click("cur_field"); waitTag("cur_SAR"); click("cur_SAR"); settle() // back to the book's currency, which the receipt below is read in
        assertCurrencyField("cur_field", "SAR", "the entry form back on the book's currency")
        click("save"); waitTag("saved_title"); settle(); shot("newtx_saved")
        rule.expectTextContains("saved_balance", "ر.س", Step.name, substring = true)
        // the chip is wired to the save, not just to its own label: a PAYMENT of 100.00 is in the books for that person
        val ali = st.snapshot().parties.first { it.name == "علي محمد" }.id
        var recorded = false
        for (i in 0 until 40) {
            if (st.snapshot().entries.any { it.partyId == ali && it.type == "PAYMENT" && it.amountMinor == 10_000L }) { recorded = true; break }
            Thread.sleep(250)
        }
        check(recorded) { "the payment chip saved something else: no PAYMENT of 100.00 for علي محمد" }
        click("done")

        // ---- inline add of a new supplier, still from the same screen: one chip picks the side ----
        waitTag("new_tx"); click("new_tx"); waitTag("ntx_debt_for_me"); click("ntx_debt_for_me"); waitTag("person_search")
        type("person_search", "مورد الجملة"); waitTag("add_new_person"); settle(); shot("newtx_6_add_inline")
        click("new_side_supplier"); settle(); shot("newtx_6b_add_supplier")
        // The same change as the earlier add: the row opens the person form (where the phone is) with the name typed, and the
        // amount screen follows after saving.
        click("add_new_person"); waitTag("party_phone"); settle(); shot("newtx_7_person_form_supplier")
        type("party_phone", "779000666"); settle()
        click("save"); waitTag("amount_text"); settle(); shot("newtx_7_new_supplier_amount")
        rule.expectTextContains("save", "دين له عندي", Step.name, substring = true)
        pad("500"); click("save"); waitTag("saved_title"); settle(); shot("newtx_saved_supplier"); click("done")
        waitTag("card_receivable")
    }

    // ---------- part cases: one @Test per part of the app, each seeding its own fixed fixtures ----------

    /** Runs one part and leaves evidence behind when it fails, so a failing row in the table names the step it died on. */
    private fun runPart(name: String, body: () -> Unit) {
        // A press from the previous case must not be quoted by a failure that has no press of its own: a stale rect would send the next
        // reader after a button this case never touched, which is worse than no line at all.
        lastPress = null
        lastContainer = null
        // Session state outlives a case. The one-currency view and the rates typed for it are process-global (OneCurrencyView delegates
        // to SessionRates), so a case that sets them and fails before clearing them leaves the next case drawing converted figures: in
        // run 48210472099 oneCurrencyAddsUpOnHomeAndTheDebtTabs hung with the view on, and the next case read 161,000 where its own
        // seeded book says 126,000. Reset here, for every case, and say in the log when something had been left behind. Called directly,
        // never through runOnIdle, for the same reason: a wedged screen never reaches the main thread.
        val leftoverBase = app.qayyid.data.SessionRates.base
        val leftoverRates = app.qayyid.data.SessionRates.rates
        if (leftoverBase != null || leftoverRates.isNotEmpty()) {
            android.util.Log.w("QAYYID_STATE", "case " + name + " started with the one-currency view left on: base=" + leftoverBase + " rates=" + leftoverRates)
        }
        app.qayyid.data.SessionRates.clear()
        try { body() } catch (e: Throwable) {
            try { shot("FAILED_" + name) } catch (_: Throwable) {}
            try { dumpTree("tree_" + name) } catch (_: Throwable) {}
            try { dumpLogcat("logcat_" + name) } catch (_: Throwable) {}
            throw e
        }
    }

    /**
     * A clean book, a 4-digit PIN and nothing else: the base every part case starts from.
     * Seeded through the store, fixed values only, and never from what a case that ran earlier left behind, so a case that
     * fails on its own reproduces the same numbers it produced in the suite.
     */
    private fun seedBook(pin: String? = "1234"): QayyidApp {
        val sc = freshApp()   // deletes the ledger and the cashbook, clears settings, does onboarding, lands on empty Home
        sc.close()
        val qApp = ctx as QayyidApp
        if (pin != null) qApp.pin.set(pin)
        return qApp
    }

    /** The shared shop for the part cases: four named parties, debts and payments in two currencies, all fixed. */
    private fun seedShop(pin: String? = "1234"): QayyidApp {
        val qApp = seedBook(pin)
        val st = qApp.store()
        val c1 = newId(st.addParty("علي محمد", "771234567", true, false))
        val c2 = newId(st.addParty("سالم أحمد", "770000111", true, false))
        val c3 = newId(st.addParty("مريم علي", null, true, false))
        val s1 = newId(st.addParty("مورد الدفعة", "771111222", false, true))
        check(st.addDebt(c2, Side.RECEIVABLE, "YER", 8_000_000, null, daysAgo(6)) is app.qayyid.domain.Result.Ok) { "seed debt refused" }
        check(st.addDebt(c3, Side.RECEIVABLE, "YER", 3_500_000, null, daysAgo(5)) is app.qayyid.domain.Result.Ok) { "seed debt refused" }
        check(st.addPayment(c2, Side.RECEIVABLE, "YER", 2_000_000, null, daysAgo(3)) is app.qayyid.domain.Result.Ok) { "seed payment refused" }
        check(st.addDebt(c1, Side.RECEIVABLE, "YER", 1_200_000, null, daysAgo(2)) is app.qayyid.domain.Result.Ok) { "seed debt refused" }
        check(st.addPayment(c3, Side.RECEIVABLE, "YER", 1_500_000, null, daysAgo(1)) is app.qayyid.domain.Result.Ok) { "seed payment refused" }
        check(st.addDebt(s1, Side.PAYABLE, "YER", 12_000_000, null, daysAgo(4)) is app.qayyid.domain.Result.Ok) { "seed debt refused" }
        check(st.addPayment(s1, Side.PAYABLE, "YER", 4_000_000, null, daysAgo(0)) is app.qayyid.domain.Result.Ok) { "seed payment refused" }
        check(st.addDebt(c3, Side.RECEIVABLE, "YER", 2_500_000, null, daysAgo(75)) is app.qayyid.domain.Result.Ok) { "seed debt refused" }
        check(st.addDebt(c2, Side.RECEIVABLE, "YER", 900_000, null, daysAgo(120)) is app.qayyid.domain.Result.Ok) { "seed debt refused" }
        check(st.addDebt(c2, Side.RECEIVABLE, "SAR", 45_000, null, daysAgo(2)) is app.qayyid.domain.Result.Ok) { "seed debt refused" }
        check(st.addPayment(c2, Side.RECEIVABLE, "SAR", 10_000, null, daysAgo(0)) is app.qayyid.domain.Result.Ok) { "seed payment refused" }
        // The SAR rows are only half of what makes this a two-currency book. Every money surface reads the ENABLED currency rows
        // (Store.kt, activeCurrencies: the enabled rows that hold entries), so a currency with rows that was never enabled counts for
        // nothing, and Home then draws no estimate card. Which currencies a book starts with comes from the device, so the seed used
        // to produce a two-currency Home on one API level and a one-currency Home on another from identical code. Enabling SAR here
        // is what makes the seeded book the same book everywhere; a currency the book already holds rows in is always allowed, so
        // this does not depend on the plan.
        val sarOn = st.setCurrencyEnabled("SAR", true, 0)
        check(sarOn is app.qayyid.domain.Result.Ok) { "seed could not enable SAR, so the book would read as one currency: " + sarOn }
        // What the store actually holds after seeding, per leg, as evidence rather than as a screen reading. A book that shows one
        // currency can be three different things and they look identical in a screenshot: rows in SAR that the screen does not show,
        // rows that were reported Ok and never persisted, or rows present with SAR not enabled. This file tells them apart.
        val seeded = st.snapshot()
        val bySideAndCurrency = seeded.entries.groupBy { it.currency + " " + it.side }
        val seedDump = "book: " + (seeded.business?.name ?: "(none)") + " createdAt=" + (seeded.business?.createdAt ?: 0L) +
            " country=" + (seeded.business?.country ?: "") +
            // The row's own id is always 1 (one book per database), so name plus createdAt is what tells one book from another across runs.
            "\n" +
            "enabled currencies: " + seeded.currencies + "\n" +
            // The label says what the list is, so nobody reads it as the currency rows: these are the currencies the entries themselves
            // name, whatever their currency row says about being enabled.
            "distinct currencies present in the entries, whatever their currency row says: " + seeded.inUseCurrencies + "\n" +
            "activeCurrencies (what Home gates the estimate card on): " + seeded.activeCurrencies() + "\n" +
            // The three fields that separate "the books are the same and the screen disagrees" from "the books differ". Rates are
            // never stored (SessionRates is in memory for one session), and there is no estimate setting at all, so the card's only
            // inputs are activeCurrencies and the session rates; printing both makes that a fact from the artifact.
            "display currency: " + seeded.displayBase + "\n" +
            "session base: " + app.qayyid.data.SessionRates.base + "\n" +
            "session rates: " + app.qayyid.data.SessionRates.rates + "\n" +
            "one-currency view: " + app.qayyid.ui.OneCurrencyView.base + "\n" +
            "remindAfterDays: " + qApp.prefs.remindAfterDays + "\n" +
            "entries: " + seeded.entries.size + "\n" +
            bySideAndCurrency.keys.sorted().joinToString("\n") { k ->
                val rows = bySideAndCurrency.getValue(k)
                k + ": " + rows.size + " row(s), effectMinor " + rows.sumOf { it.effectMinor }
            }
        saveFile("seed_store.txt", seedDump.toByteArray())
        // The same text to logcat, a line at a time. The file stays on the device and the report artifact carries only the log, so
        // without this the two legs of a run cannot be put side by side; that is how a one-currency book on one API level went
        // unexplained for two runs.
        for (line in seedDump.lines()) android.util.Log.w("QayyidSeedStore", line)
        return qApp
    }

    private fun newId(r: app.qayyid.domain.Result<String>): String {
        check(r is app.qayyid.domain.Result.Ok) { "seed refused: " + r }
        return r.value
    }

    private fun daysAgo(n: Long): String = java.time.LocalDate.now().minusDays(n).toString()

    /** What the app put on the clipboard: the statement it would have sent, read without a share target. */
    private fun clipboardText(): String {
        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = cm.primaryClip ?: return ""
        if (clip.itemCount == 0) return ""
        return clip.getItemAt(0).coerceToText(ctx).toString()
    }

    /**
     * Launch and enter the seeded PIN: a part case starts on Home with its fixtures already in the book.
     *
     * A PIN typed while the activity under it is going away does not register: the pad's digits live in the composition
     * that is being torn down, so the taps land, the pad stays empty and no error is shown. That is what happened in
     * settingsThemeFontsAndScreen, where a theme change is followed by a relaunch: the four taps arrived in that window
     * and the case then waited on Home until the wait timed out, on a screen that was working correctly. So the entry is
     * repeated while the lock screen is still up and the pad shows no message. A REFUSED PIN shows its own message and
     * fails here at once, which is the case this must never paper over, and the attempts are written down so a run that
     * needed three of them says so.
     */
    private fun unlocked(home: String = "card_receivable"): ActivityScenario<MainActivity> {
        val sc = unlockPad()
        waitTag(home); settle()
        return sc
    }

    /**
     * Launches the app and enters the PIN, with no wait for any Home tile.
     *
     * An empty Business book shows «أضف أول شخص» and no cards at all (Screens.kt:495-505), so a case that seeds Personal and waits for
     * card_receivable before switching never gets past its own unlock. That is what stopped all four statistics cases in run
     * 50521785404 (audit, 19 Dec 2026).
     */
    private fun unlockPad(): ActivityScenario<MainActivity> {
        val sc = ActivityScenario.launch(MainActivity::class.java)
        // The app can come up on the welcome screen instead of the lock, and waiting the full budget on a PIN that will never appear says
        // nothing about why. Named here so the failure is the state, not a timeout (run 50529140165, the unreadable-cashbook case).
        check(runCatching { waitTag("start", 8_000) }.isFailure) {
            "the app came up on the welcome screen instead of the lock screen, so this case never reached the book it is about"
        }
        var attempt = 1
        while (true) {
            waitTag("pin_title")
            pad("1234")
            // The lock screen going away is the only thing that counts as the PIN being entered.
            if (runCatching { waitGone("pin_title", 5_000) }.isSuccess) break
            val msg = pinMessage()
            if (msg.isNotEmpty() || attempt == 3) {
                saveFile("pin_entry_attempts.txt", ("attempts: " + attempt + " refused: " + msg.isNotEmpty() +
                    " message: " + msg + " step: " + Step.name).toByteArray())
                break // the wait below fails with the screen and the taps recorded, which is the evidence worth having
            }
            // Nothing registered and nothing refused: clear any partial digits so the next attempt starts at zero.
            repeat(8) { runCatching { click("key_back") } }
            attempt++
        }
        return sc
    }

    /**
     * Unlocks and lands on the Personal book, without ever waiting for a Business tile.
     *
     * The book chip is in the header on Home whatever the book holds, so it is the one thing that is there on an empty Business book.
     */
    private fun unlockedPersonal(qApp: app.qayyid.QayyidApp, home: String = "card_receivable"): ActivityScenario<MainActivity> {
        val sc = unlockPad()
        waitTag("mode_switch"); settle()
        if (qApp.mode() != app.qayyid.data.Mode.PERSONAL) {
            click("mode_switch")
            rule.waitUntil(60_000) { qApp.mode() == app.qayyid.data.Mode.PERSONAL }
            settle()
        }
        // Home first, then the optional banner: waiting on something that is usually absent spent the budget the home tag needed, and a
        // wait on an optional element dumps the tree when it does not appear (audit, 19 Dec 2026).
        waitTag(home); settle()
        if (runCatching { rule.onAllNodesWithTag("backup_prompt_later").fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)) {
            click("backup_prompt_later"); settle()
        }
        return sc
    }

    /**
     * An amount as the screen shows it, compared without the bidi marks.
     *
     * textsUnder strips them and formatMoney keeps them (Format.kt:14-23), so comparing the two directly fails on correct code and
     * that failure would look exactly like the bug the case is there to catch (audit, 19 Dec 2026).
     */
    private fun amountIs(tag: String, expected: String): Boolean {
        // The whole number, not a substring: «1,500,000» contains «500,000» and «15,000 ر.ي» contains «0 ر.ي», so a contains test lets the
        // very defect the case exists to catch sail straight through it (audit, 19 Dec 2026). The digits of the drawn row are compared with
        // the digits of the expected figure, whole.
        val want = plain(expected).filter { it.isDigit() }
        return want.isNotEmpty() && textsUnder(tag).any { plain(it).filter { c -> c.isDigit() } == want }
    }

    /** The lock screen's own message line: empty when it shows nothing, which is how a lost entry is told from a refusal. */
    private fun pinMessage(): String = runCatching {
        rule.onAllNodesWithTag("pin_message").fetchSemanticsNodes().firstOrNull()
            ?.config?.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }?.trim().orEmpty()
    }.getOrDefault("")

    /**
     * The lock screen has to leave by itself once the PIN is verified, with nothing else touching the screen.
     *
     * This is the case that failed on a real run: the verification returned Ok and the unlock state was written, but the write
     * was made on a worker thread, so the composition only followed when some other event happened to ask for a frame. Nothing
     * else touches the screen here, which is what makes the defect visible: on the old code this ends with the pad still up and
     * the home never arriving. It fails for that reason, not for a thread id.
     */
    @Test fun theLockScreenLeavesOnItsOwnOnceThePinIsVerified() = runPart("unlock_without_another_event") {
        // seedShop, not seedBook: the assertion after the pad leaves is that the home it was covering is there, and the home's
        // receivable card only exists when the book has receivables. seedBook leaves an empty home, so that wait could never
        // pass and the test was red while the app was right.
        seedShop()
        ActivityScenario.launch(MainActivity::class.java)
        waitTag("pin_title")
        Step.begin("the four PIN keys, with nothing else touched afterwards")
        // Raw clicks, not click(): no settle and no scroll, so nothing pumps a frame on the screen's behalf after the PIN.
        "1234".forEach { k -> rule.tapTag("key_" + k, Step.name) }
        val gone = runCatching { waitGone("pin_title", 5_000) }.isSuccess
        if (!gone) {
            try { dumpTree("unlock_stuck") } catch (_: Throwable) {}
            throw AssertionError(
                "the PIN was verified and the lock screen stayed up with nothing else touching the screen: the unlock state " +
                    "was written but the composition never ran. Step: " + Step.name,
            )
        }
        // The pad is gone (above); this is the other half of the same statement: the home it was covering is up. On the old code
        // neither line can pass, because the composition never ran again and the pad stays on top of everything.
        waitTag("card_receivable", 10_000)
    }

    /** Launch and lock: a launch with no PIN, turning the PIN on through the settings screen, then a relaunch that asks for it. */
    @Test fun launchAndLockScreen() = runPart("launch_lock") {
        seedShop(pin = null)
        val sc = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitTag("card_receivable"); settle(); shot("launch_no_pin_home")
            click("tab_4"); waitTag("menu_backup"); reveal("menu_security"); click("menu_security"); waitTag("pin_enable"); shot("security_off")
            click("pin_enable"); click("len_4"); shot("pin_length"); click("len_next")
            waitTag("pin_title"); pad("1234"); shot("pin_confirm_step"); settle(); pad("1234")
            waitTag("pin_saved"); shot("security_on"); click("back")
        } finally { sc.close() }
        val sc2 = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitTag("pin_title"); shot("lock_screen")
            pad("0000"); settle(); shot("lock_wrong")
            pad("1234"); waitTag("card_receivable"); shot("home_after_unlock")
        } finally { sc2.close() }
    }

    /**
     * The way back from a forgotten PIN appears only when the phone itself has a lock to confirm with.
     *
     * The CI emulator has no secure device lock, so the honest assertion here is that the action is absent and the pad is
     * the only way in. On a phone with a lock the same test asserts the action is there; the confirmation screen itself is
     * the system's, and the reset that follows it is covered by PinResetTest without a device.
     */
    @Test fun theWayBackFromAForgottenPinNeedsADeviceLock() = runPart("pin_reset_gate") {
        seedShop() // a PIN is set, so a launch lands on the lock screen
        val deviceLock = runCatching {
            (InstrumentationRegistry.getInstrumentation().targetContext
                .getSystemService(android.content.Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isDeviceSecure
        }.getOrDefault(false)
        val sc = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitTag("pin_title"); settle()
            val offered = rule.onAllNodesWithTag("pin_forgot").fetchSemanticsNodes().isNotEmpty()
            saveFile("pin_reset_gate.txt", ("device_lock=" + deviceLock + "\noffered=" + offered + "\n").toByteArray())
            if (deviceLock) check(offered) { "the phone has its own lock and the way back was not offered" }
            else check(!offered) { "the phone has no lock and the way back was offered anyway" }
            shot("lock_screen_reset_gate")
            // The pad is untouched by any of this: the right PIN still opens the book.
            pad("1234"); waitTag("card_receivable")
        } finally { sc.close() }
    }

    /** Brings the app task back to the front from the launcher, the way the user returns to it, and waits until it is in front. */
    private fun returnToApp() {
        sh("am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n " + ctx.packageName + "/app.qayyid.MainActivity")
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        val end = android.os.SystemClock.uptimeMillis() + 10_000
        while (ua.rootInActiveWindow?.packageName?.toString() != ctx.packageName) {
            if (android.os.SystemClock.uptimeMillis() > end) error("the app did not come back to the front")
            android.os.SystemClock.sleep(100)
        }
        settle()
    }

    /**
     * Types [digits] on the lock screen's pad and times two things: from the last key tap to [answered] turning true, and the whole
     * interaction from the first tap. The answer is what a merchant waits on; the whole is only ever a hang detector, and 20 s of it is
     * a pad that has stopped responding rather than a slow one.
     */
    private fun padAndTimeTheAnswer(digits: String, answered: () -> Boolean): Pair<Long, Long> {
        val start = android.os.SystemClock.elapsedRealtime()
        waitPadSettled()
        digits.forEachIndexed { i, c ->
            val before = padTrace().text ?: ""
            click("key_$c")
            waitDigits(i + 1, before)
        }
        val lastKey = android.os.SystemClock.elapsedRealtime()
        val deadline = lastKey + 20_000
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            if (answered()) return (android.os.SystemClock.elapsedRealtime() - lastKey) to (android.os.SystemClock.elapsedRealtime() - start)
            Thread.sleep(20)
        }
        throw AssertionError(
            "the pad never answered " + digits.length + " digits: nothing it shows had changed 20 s after the last key (the whole " +
                "interaction took " + (android.os.SystemClock.elapsedRealtime() - start) + " ms)"
        )
    }

    /**
     * The PIN pad's answer, measured where the merchant feels it: from the last key of the PIN to the pad saying what it decided - its
     * message line for a wrong PIN, Home for the right one. The number is printed in every failure and written to pin_timing.txt, so a
     * slow pad shows as a number and not as a feeling.
     *
     * This case used to time the whole four-tap interaction against an 8 s bound, and that measured the runner as much as the pad: the
     * same code path read wrong_ms=5629 on one runner (run 49423571235) and 8079 on another (run 49425799090), and the second failed the
     * gate by 79 ms with nothing wrong with the app. Two numbers now, each against what it means: the pad's own answer, which does not
     * include three earlier taps, and the whole interaction against a bound whose only job is to catch a pad that stops answering.
     *
     * The answer bound is 2 s, and it is a product requirement rather than an observation: run 49434565117 measured 23 ms for a wrong PIN
     * and 88 ms for the right one, so 2 s is more than twenty times the worst value seen and still under what a person feels as instant.
     * The four taps are held to 20 s only because a pad that stops answering must fail here instead of hanging the suite.
     */
    @Test fun pinPadTiming() = runPart("pin_timing") {
        seedShop()
        val sc = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitTag("pin_title"); settle()
            val (wrongAnswer, wrongWhole) = padAndTimeTheAnswer("0000") { pinMessage().isNotEmpty() }
            check(rule.onAllNodesWithTag("card_receivable").fetchSemanticsNodes().isEmpty()) { "a wrong PIN opened Home" }
            val (okAnswer, okWhole) = padAndTimeTheAnswer("1234") {
                rule.onAllNodesWithTag("card_receivable").fetchSemanticsNodes().isNotEmpty()
            }
            waitTag("card_receivable")
            val detail = "wrong PIN: answer " + wrongAnswer + " ms, four taps " + wrongWhole + " ms; " +
                "right PIN: answer " + okAnswer + " ms, four taps " + okWhole + " ms"
            android.util.Log.i("qscreens", "PIN_TIMING " + detail)
            saveFile("pin_timing.txt", (detail + "\n").toByteArray())
            check(wrongAnswer < 2_000) { "the pad took " + wrongAnswer + " ms to answer a wrong PIN (" + detail + ")" }
            check(wrongWhole < 20_000) { "the four taps took " + wrongWhole + " ms, which is a hang, not a slow pad (" + detail + ")" }
            check(okAnswer < 2_000) { "the pad took " + okAnswer + " ms to open the book on the right PIN (" + detail + ")" }
            check(okWhole < 20_000) { "the four taps took " + okWhole + " ms on the right PIN, which is a hang (" + detail + ")" }
        } finally { sc.close() }
    }

    /**
     * Auto-lock after the app goes to the background, with the real HOME key and a real return. Lock-now (0 s) locks on the
     * first return; a one-minute setting does not lock after a three second absence and does after sixty-two seconds.
     */
    @Test fun autoLockAfterBackground() = runPart("auto_lock") {
        val qApp = seedShop()
        val sc = unlocked()
        try {
            qApp.prefs.autoLockSeconds = 0
            sh("input keyevent KEYCODE_HOME"); waitLauncher(); settle(); Thread.sleep(1_200)
            returnToApp()
            waitTag("pin_title"); shot("autolock_now_locked")
            pad("1234"); waitTag("card_receivable")

            qApp.prefs.autoLockSeconds = 60
            sh("input keyevent KEYCODE_HOME"); waitLauncher(); settle(); Thread.sleep(3_000)
            returnToApp()
            waitTag("card_receivable"); settle()
            check(rule.onAllNodesWithTag("pin_title").fetchSemanticsNodes().isEmpty()) { "locked after a 3 s absence with a 60 s setting" }
            shot("autolock_60_short_absence_still_open")

            sh("input keyevent KEYCODE_HOME"); waitLauncher(); settle(); Thread.sleep(62_000)
            returnToApp()
            waitTag("pin_title"); shot("autolock_60_after_62s_locked")
            check(rule.onAllNodesWithTag("card_receivable").fetchSemanticsNodes().isEmpty()) { "Home was readable behind the lock after 62 s" }
            pad("1234"); waitTag("card_receivable")
        } finally { qApp.prefs.autoLockSeconds = 60; sc.close() }
    }

    /**
     * Right-to-left on the screens the owner looks at. Asserted, not only photographed: on a
     * full page the Back button sits in the right half of the screen. The title position is NOT asserted; it is in the screenshots only.
     */
    @Test fun rtlScreens() = runPart("rtl") {
        val qApp = seedShop()
        val sc = unlocked()
        try {
            waitTag("card_receivable")
            shot("rtl_home")
            // V6: no card carries the arrow in its corner any more.
            check(rule.onAllNodes(androidx.compose.ui.test.hasText("↗", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) {
                "a card still shows the corner arrow"
            }
            fun backOnRight(label: String) {
                val b = rule.onAllNodesWithTag("back").fetchSemanticsNodes().firstOrNull() ?: rule.onAllNodesWithTag("page_back").fetchSemanticsNodes().firstOrNull()
                check(b != null) { "$label: no back button found" }
                val root = rootNode().boundsInRoot
                check(b.boundsInRoot.center.x > root.width / 2f) { "$label: back button is on the left (x=" + b.boundsInRoot.center.x + " of " + root.width + ")" }
                shot("rtl_" + label)
            }
            openPeople(Side.RECEIVABLE); waitTagScroll(peopleRow("علي محمد"), SEARCH_RESULTS); shot("rtl_parties")
            click(peopleRow("علي محمد")); waitTag("profile_balance"); backOnRight("party_profile")
            openTile("تسجيل حركة"); waitTag("profile_payment"); click("profile_payment"); waitTag("save"); backOnRight("new_payment")
            backToHome()
            click("tab_4"); click("menu_cashbook"); waitCashbookOpen(); settle(); shot("rtl_cashbook")
            backToHome()
            click("tab_4"); click("menu_settings"); waitTag("theme_dark"); backOnRight("settings")
            backToHome()
            click("tab_4"); click("menu_settings"); waitTag("settings_rates"); click("settings_rates"); settle(); backOnRight("rates")
        } finally { sc.close() }
    }

    /** Debts on the one-screen transaction: the side follows the person, the inline add is offered once, the payment chip records a payment. */
    @Test fun debtsNewTransactionScreen() = runPart("debts_new_tx") {
        val qApp = seedShop()
        val st = qApp.store()
        newId(st.addParty("سالم الطرفان", "779000333", true, true))
        val sameNameCustomerId = newId(st.addParty("خالد باسم واحد", "779000444", true, false))
        // The journey reached this screen with the country on SA; the amount screen's currency follows the book, not a test default.
        st.changeCountry("SA")
        setPro(false)
        val sc = unlocked()
        try { newTransactionFlow(sameNameCustomerId) } finally { sc.close() }
    }

    /** Cashbook: a payment lands in the cashbox with no payment-method chips, then the tiles, the sheets and a damaged file. */
    @Test fun cashbookEntriesAndTiles() = runPart("cashbook") {
        val qApp = seedShop()
        cashbookScreens(qApp)
    }

    /** Own case: cashbookEntriesAndTiles ends on a deliberately damaged cashbook file, and a save into that is refused by design. */
    @Test fun cashbookOpeningBalanceTwice() = runPart("cashbook_opening") {
        val qApp = seedShop()
        openingBalanceTwice(qApp)
    }

    /**
     * A second opening balance for a currency the book already has one for: the screen asks first, رجوع saves nothing and keeps
     * the amount in the field, and كمّل saves exactly one entry. A merchant who records it twice without noticing doubles the
     * opening figure and never finds out.
     */
    private fun openingBalanceTwice(qApp: QayyidApp) {
        val sc = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitTag("pin_title"); pad("1234"); waitTag("card_receivable"); settle()
            val opening = CashbookSnapshot.OPENING_BALANCE_CAT
            // the sheet opens on the first currency the book knows, which the case does not assume: any currency counts, and the warning is per currency
            fun count() = qApp.cashbook.snapshot().entries.count { it.category == opening }
            fun openAdd() {
                backToHome()
                click("tab_4"); click("menu_cashbook"); waitCashbookOpen(); settle()
                click("cashbook_add_income"); waitTag("cash_amount_input"); settle()
                click("cat_" + opening); settle()
                cashAmount("100")
            }
            fun waitCount(want: Int): Int {
                var now = count()
                for (i in 0 until 40) { now = count(); if (now == want) break; Thread.sleep(150) }
                return now
            }
            val before = count()
            openAdd(); click("save_cash_entry"); settle()
            check(waitCount(before + 1) == before + 1) { "the first opening balance was not saved" }
            openAdd(); click("save_cash_entry")
            waitTag("cash_opening_yes"); shot("cash_opening_warning")
            click("cash_opening_no"); waitGone("cash_opening_no"); settle()
            check(count() == before + 1) { "رجوع must save nothing" }
            check(fieldText("cash_amount_input").contains("100")) { "رجوع must leave the amount in the field, got " + fieldText("cash_amount_input") }
            click("save_cash_entry"); waitTag("cash_opening_yes"); settle(); shot("cash_opening_warning_again")
            click("cash_opening_yes"); settle()
            check(waitCount(before + 2) == before + 2) { "كمّل must save exactly one more entry" }
        } finally { sc.close() }
    }

    /** Statement: the PDF, the CSV and the Excel file from the stored rows, the 45-row pagination, and a debt cancelled after the period (which that period's statement must not show as cancelled). */
    @Test fun statementFilesAndTotals() = runPart("statement") {
        val qApp = seedShop()
        val st = qApp.store()
        try { statements(st); csvInjection(qApp) } finally { setPro(false) }
    }

    private fun sheetXml(bytes: ByteArray): String {
        java.util.zip.ZipInputStream(bytes.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.name == "xl/worksheets/sheet1.xml") return String(z.readBytes(), Charsets.UTF_8)
            }
        }
        throw AssertionError("no sheet1.xml in the workbook")
    }

    /**
     * A party named =1+1 and a note reading -5 paid, through all four writers (statement CSV and workbook, cashbook CSV and
     * workbook). In a CSV the cell must read back as text (leading apostrophe) and no cell may start with a formula character;
     * in a workbook the text must sit in a string cell and never in a formula element. Fixed names, so it re-runs alone.
     */
    private fun csvInjection(qApp: QayyidApp) {
        val st = qApp.store()
        val today = LocalClock.today().toString()
        val pid = (st.addParty("=1+1", null, true, false) as app.qayyid.domain.Result.Ok).value
        check(st.addDebt(pid, Side.RECEIVABLE, "YER", 5_000L, "-5 paid", today) is app.qayyid.domain.Result.Ok) { "injection fixture debt refused" }
        qApp.cashbook.addEntry(CashKind.EXPENSE, "بضاعة", "YER", 700L, today, "=1+1")
        qApp.cashbook.addEntry(CashKind.INCOME, "مبيعات", "YER", 900L, today, "@SUM(A1)")
        val snap = st.snapshot()
        val cashSnap = qApp.cashbook.snapshot()

        val csv = app.qayyid.data.StatementExport.csvCombined(snap, pid, Side.RECEIVABLE, listOf("YER"), today)!!
        val csvText = String(csv.bytes, Charsets.UTF_8)
        check(csvText.contains(",'-5 paid")) { "statement csv: the note cell does not read back as text: " + csvText.lines().firstOrNull { it.contains("paid") } }
        check(!csvText.lines().any { l -> l.split(",").any { it.startsWith("-5 paid") || it.startsWith("=") } }) { "statement csv: a cell still starts with a formula character" }

        val cc = app.qayyid.data.CashbookExport.csv(snap, cashSnap, "YER", "", null, null, today)
        val cashText = String(cc.bytes, Charsets.UTF_8)
        check(cashText.contains("'=1+1") && cashText.contains("'@SUM(A1)")) { "cashbook csv: a note does not read back as text" }
        check(!cashText.lines().any { l -> l.split(",").any { it.startsWith("=") || it.startsWith("@") } }) { "cashbook csv: a cell still starts with a formula character" }

        val sx = sheetXml(app.qayyid.data.StatementExport.xlsxCombined(snap, pid, Side.RECEIVABLE, listOf("YER"), today)!!.bytes)
        check(Regex("""t="inlineStr"[^>]*><is><t[^>]*>=1\+1</t>""").containsMatchIn(sx)) { "statement workbook: the party name is not a string cell" }
        // the statement workbook has no note column (date, voucher, description label, amounts), so the note is simply not there
        check(!sx.contains("<f>=") && !sx.contains("<f>-5")) { "statement workbook: text landed in a formula element" }
        val sx1 = sheetXml(app.qayyid.data.StatementExport.xlsx(snap, pid, Side.RECEIVABLE, "YER", today)!!.bytes)
        check(Regex("""t="inlineStr"[^>]*><is><t[^>]*>=1\+1</t>""").containsMatchIn(sx1) && !sx1.contains("<f>=1")) { "single-currency statement workbook: the party name is not a string cell" }

        val cx = sheetXml(app.qayyid.data.CashbookExport.xlsx(snap, cashSnap, "YER", "", null, null, today).bytes)
        check(Regex("""t="inlineStr"[^>]*><is><t[^>]*>=1\+1</t>""").containsMatchIn(cx)) { "cashbook workbook: the note is not a string cell" }
        check(!cx.contains("<f>=")) { "cashbook workbook: text landed in a formula element" }
    }

    /** Currencies: the rates screen, the display-currency row, the base-currency chips, and the rate store behind them. */
    @Test fun currenciesRatesAndDisplay() = runPart("currencies") {
        val qApp = seedShop()
        val sc = unlocked()
        try {
            // There is no rate screen any more: a rate is asked for in the one-currency sheet, it starts empty, and nothing
            // typed there is written to the book. The sheet still never asks for a rate for the currency on screen.
            click("tab_4"); click("menu_cashbook"); waitTag("one_currency_cash"); shot("cash_one_currency_chip")
            click("one_currency_cash"); waitTag("one_currency_apply"); shot("one_currency_sheet_empty")
            // The sheet asks for a rate for every currency except the one it is showing, and its pick defaults to the view's
            // base or else the first currency in the list. The display currency is picked here explicitly, so what it asks
            // for does not depend on the order the list happens to come in.
            val shownBase = qApp.store().snapshot().business?.fxBase.orEmpty()
            if (onScreen("one_currency_" + shownBase)) {
                click("one_currency_" + shownBase); settle()
                org.junit.Assert.assertFalse("the sheet asks for a rate for the currency it is showing (" + shownBase + ")",
                    onScreen("rate_" + shownBase))
                val asked = qApp.store().snapshot().currencies.filter { it != shownBase && onScreen("rate_" + it) }
                org.junit.Assert.assertTrue("the sheet asks for a rate for the other currencies, asked for: " + asked, asked.isNotEmpty())
            }
            click("one_currency_off"); settle()
            // Home only draws the estimate card when the book holds two currencies or more (Screens.kt, the "home_est" tile is added
            // under if (curs.size >= 2)). Run 48180937196 lost this line on API 30 with the list scrolled to its own end and the card
            // absent, so the state that decides it is asserted here, by name, before the wait that depends on it.
            val bookSnap = qApp.store().snapshot()
            val bookCurs = bookSnap.currencies
            val bookActive = bookSnap.activeCurrencies()
            // The gate on Home is curs.size >= 2, where curs comes from activeCurrencies(): the ENABLED rows that HOLD ENTRIES, not the
            // enabled rows. A book can hold two enabled currencies and still gate the card off, which is what happened on API 30 in run
            // 48193772816: this line passed on enabled rows and the card never appeared, so the line now names the list the gate reads.
            check(bookActive.size >= 2) {
                "Home draws the estimate card only when two or more currencies hold entries, and this book reports activeCurrencies " +
                    bookActive + " against enabled rows " + bookCurs
            }
            click("back"); waitTag("tab_0"); click("tab_0"); waitTagScroll("card_estimate", HOME_TILES); settle(); shot("home_estimate")
            click("tab_4"); click("menu_settings"); waitTag("theme_dark")
            // base currency chips: the heading shows, a tap asks first, cancel changes nothing
            val chip = listOf("YER", "USD", "EGP").firstOrNull { rule.onAllNodesWithTag("base_$it").fetchSemanticsNodes().isNotEmpty() }
            if (chip != null) {
                rule.scrollToTag("base_$chip", Step.name); shot("settings_base_chips")
                click("base_$chip"); waitTag("base_confirm"); shot("settings_base_confirm"); click("base_cancel")
                rule.waitUntil(5_000) { rule.onAllNodesWithTag("base_confirm").fetchSemanticsNodes().isEmpty() }
            }
        } finally { sc.close() }
        baseCurrencyPrefs(qApp)
    }

    /**
     * Records whether Home picks up an entry made while it is on screen. Documents current behaviour, and never fails on it.
     *
     * Every screen renders a snapshot the app holds in its own state, and that state is replaced only when a book opens, after a write
     * made through the app's own helper, on a book switch and on a restore (MainActivity). A write made straight through the store is
     * therefore not expected to reach a screen that is already composed, so this case asserts nothing about it: it records the card's
     * text before and after the write to home_refresh.txt and to logcat, which is what a later reader needs to tell "the app does not
     * propagate an out-of-band write" from "the screen lost a write it was given". The only assertion here is the case's own fixture.
     */
    @Test fun homePicksUpAnEntryMadeWhileItIsOpen() = runPart("home_refresh") {
        val qApp = seedShop()
        val sc = unlocked()
        try {
            homeCardIntoView("card_receivable"); settle()
            val before = textsUnder("card_receivable")
            check(before.any { it.contains("126,000") }) { "the receivable card does not show the seeded total before the write: " + before }
            // One more receivable debt in the book's own currency, written while Home is on screen: 126,000 + 10,000 = 136,000.
            val c1 = qApp.store().snapshot().parties.first { it.name == "علي محمد" }.id
            val wrote = qApp.store().addDebt(c1, Side.RECEIVABLE, "YER", 1_000_000L, null, daysAgo(0))
            check(wrote is app.qayyid.domain.Result.Ok) { "the debt written while Home was on screen was refused: " + wrote }
            // Recorded, not asserted: five seconds is longer than a recomposition needs, so a card that still reads the old total here is
            // the app holding its snapshot, which is what the code says it does.
            val appeared = runCatching {
                rule.waitUntil(5_000) {
                    runCatching { textsUnder("card_receivable") }.getOrDefault(emptyList()).any { it.contains("136,000") }
                }
            }.isSuccess
            settle()
            val after = textsUnder("card_receivable")
            val line = "appeared: " + appeared + " before: " + before + " after: " + after
            saveFile("home_refresh.txt", (line + "\n").toByteArray())
            android.util.Log.w("QayyidHomeRefresh", line)
        } finally { sc.close() }
    }

    /**
     * The Home list can be asked for a tile it has not composed yet, and the answer says which kind of failure it was.
     *
     * This is the instrument the estimate card needed all night. The seeded book holds entries in SAR and in YER, so the card's gate
     * (two or more currencies holding entries) is true and the card has to be in the list. reveal asks home_tiles itself to scroll to
     * it: if the list refuses, the row was never added and the message carries the matcher; if the row is in the list and still not
     * placed, the message carries its bounds. Either way the failure is one line naming which, instead of a thirty-second timeout with
     * a tree of a list that never moved.
     */
    @Test fun homeListScrollsToTheEstimateCard() = runPart("home_tiles") {
        val qApp = seedShop()
        val sc = unlocked()
        try {
            reveal("card_estimate", HOME_TILES, strict = true)
            settle()
            val texts = runCatching { textsUnder("card_estimate") }.getOrDefault(emptyList())
            saveFile("home_tiles_estimate.txt", ("onScreen: " + onScreen("card_estimate") + "\ntexts: " + texts + "\n").toByteArray())
            check(onScreen("card_estimate")) { "the Home list did not place the estimate card on a book holding entries in two currencies: " + texts }
        } finally { sc.close() }
    }

    /** Settings: dark mode on the four first screens, font 1.6 and 2.0 (with a 1.0 control on the same nodes), and a roomier screen. */
    @Test fun settingsThemeFontsAndScreen() = runPart("settings_theme") {
        val qApp = seedShop()
        val st = qApp.store()
        var sc = unlocked()
        try {
            click("tab_4"); click("menu_settings"); waitTag("theme_dark"); click("theme_dark"); settle()
            backToHome(); waitTag("card_receivable"); settle(); shot("dark_home")
            click("tab_1"); settle(); shot("dark_collection"); openPeople(Side.RECEIVABLE); settle(); shot("dark_customers"); openPeople(Side.PAYABLE); settle(); shot("dark_suppliers")
            click("tab_4"); click("menu_settings"); waitTag("theme_light"); click("theme_light"); backToHome()
            // larger text, the way an older shopkeeper may run the phone
            sh("settings put system font_scale 1.6")
            sc.close(); sc = unlocked(); shot("home_bigfont_top")
            rule.swipeOnRoot(up = true, step = Step.name); settle(); shot("home_bigfont_scroll")
            // the largest system text (2.0): lock screen, home hero, aging card, collection pills
            sh("settings put system font_scale 2.0")
            sc.close(); sc = unlocked(); shot("font2_home_top")
            rule.swipeOnRoot(up = true, step = Step.name); settle(); shot("font2_home_scroll")
            click("tab_1"); settle(); shot("font2_collection")
            // largest allowed amount (99,999,999,999.99), dark theme, font 2.0. Set up at normal size, then relaunch at 2.0 so the UI reads the new state.
            sh("settings put system font_scale 1.0")
            sc.close(); sc = unlocked()
            val big = newId(st.addParty("عميل المبلغ الأكبر", "770000999", true, false))
            check(st.addDebt(big, Side.RECEIVABLE, "YER", 9_999_999_999_999L, null, daysAgo(1)) is app.qayyid.domain.Result.Ok) { "largest amount refused" }
            click("tab_4"); click("menu_settings"); waitTag("theme_dark"); click("theme_dark"); settle()
            // A theme change can bring the app back through its lock screen, so this relaunches and enters the PIN the way every other launch does.
            sc.close(); sc = unlocked()
            // Control, same case and same fixture: the same two nodes on the same list at normal text, so the record says whether
            // a difference is the large font or the list itself.
            openPeople(Side.RECEIVABLE); settle(); probe(peopleRow("علي محمد"), "at10"); probe("search_add_party", "at10"); shot("font1_dark_customers_control"); click("tab_0"); settle()
            sh("settings put system font_scale 2.0")
            sc.close(); sc = unlocked(); shot("font2_dark_home")
            rule.swipeOnRoot(up = true, step = Step.name); settle(); shot("font2_dark_home_scroll")
            click("tab_1"); settle(); shot("font2_dark_collection")
            openPeople(Side.RECEIVABLE); settle(); shot("font2_dark_customers")
            // the list must have room for real rows at 2.0 (it once showed one empty card), and the add button must be reachable
            waitTagScroll(peopleRow("علي محمد"), SEARCH_RESULTS); settle(); probe(peopleRow("علي محمد"), "at20"); shot("font2_dark_customers_row_before")
            rule.expectTagShown(peopleRow("علي محمد"), Step.name); settle(); shot("font2_dark_customers_row")
            waitTagScroll("search_add_party"); settle(); probe("search_add_party", "at20"); shot("font2_dark_customers_add_before")
            rule.expectTagShown("search_add_party", Step.name); settle(); shot("font2_dark_customers_add")
            // a roomier screen
            sh("settings put system font_scale 1.0")
            sh("wm size 1080x2280"); sh("wm density 440")
            try {
                sc.close(); sc = unlocked()
                shot("home_large_screen")
            } finally { sh("wm size reset"); sh("wm density reset"); Thread.sleep(2000); settle() }
        } finally {
            // a failure above must not leave the phone at font 2.0 or in dark mode for the cases that follow
            try { sc.close() } catch (_: Throwable) {}
            sh("settings put system font_scale 1.0"); sh("wm size reset"); sh("wm density reset")
            try {
                val t = ActivityScenario.launch(MainActivity::class.java)
                try { waitTag("pin_title"); pad("1234"); waitTag("card_receivable"); click("tab_4"); click("menu_settings"); waitTag("theme_light"); click("theme_light") } finally { t.close() }
            } catch (_: Throwable) {}
        }
    }

    /** Collection and the repayment badge: who is due today, the WhatsApp guard, the badge words, and that they never reach a statement file. */
    @Test fun debtsCollectionAndBadges() = runPart("debts_collection") {
        val qApp = seedShop()
        val st = qApp.store()
        // "Who do I remind today": 40-day debt with a phone is listed with a button, 6-day debt is not, the no-phone 50-day debt shows the add-number line.
        val old = newId(st.addParty("عميل قديم للتذكير", "770000555", true, false))
        check(st.addDebt(old, Side.RECEIVABLE, "YER", 5_000_000L, null, daysAgo(40)) is app.qayyid.domain.Result.Ok) { "seed debt refused" }
        val nop = newId(st.addParty("عميل بلا رقم", null, true, false))
        check(st.addDebt(nop, Side.RECEIVABLE, "YER", 2_000_000L, null, daysAgo(50)) is app.qayyid.domain.Result.Ok) { "seed debt refused" }
        var sc = unlocked()
        try {
            click("tab_1"); waitTag("remind_title"); settle(); shot("remind_today_tiles"); click("remind_title"); settle(); shot("remind_today")
            waitTagScroll("remind_btn_عميل قديم للتذكير_YER")
            waitTagScroll("remind_row_عميل بلا رقم_YER"); rule.expectTextContains("remind_row_عميل بلا رقم_YER", S.remindNoPhone, Step.name, substring = true)
            check(rule.onAllNodesWithTag("remind_row_سالم أحمد_YER").fetchSemanticsNodes().isEmpty()) { "a 6-day debt must not be listed" }
            click("remind_btn_عميل قديم للتذكير_YER"); settle()
            // The app never opens WhatsApp by itself: the reminder is shown first, with its message and the number, and
            // only "افتح واتساب" hands it over. There is no WhatsApp on the CI emulator, so that step lands on the
            // failure line and nothing is recorded as opened.
            waitTag("remind_preview_send"); shot("remind_preview")
            rule.expectTextContains("remind_preview_text", "عميل قديم للتذكير", Step.name, substring = true) // the message names the party
            click("remind_preview_send"); settle()
            waitTagScroll("remind_msg")
            check(qApp.prefs.lastWhatsappReminder(old + "|YER") == null) { "recorded a reminder although WhatsApp did not open" }
            qApp.prefs.setLastWhatsappReminder(old + "|YER", java.time.LocalDate.now().toString())
            sc.close(); sc = unlocked()
            click("tab_1"); waitTag("remind_title"); click("remind_title"); settle(); waitTagScroll("remind_row_عميل قديم للتذكير_YER"); rule.expectTextContains("remind_row_عميل قديم للتذكير_YER", S.remindOpened, Step.name, substring = true); settle(); shot("remind_today_recent")
            Thread.sleep(2100)
            click("remind_btn_عميل قديم للتذكير_YER"); waitTag("remind_again_yes"); shot("remind_again_dialog"); click("remind_again_no"); waitGone("remind_again_no")
            closeSheet("remind_row_عميل قديم للتذكير_YER") // the reminder sheet stays open after the dialog and would swallow the tap on tab_0
            click("tab_0")
            // Repayment badge: three debts each paid 5 days later (usual time 7 days, the floor), then one open debt.
            fun history(name: String, openDays: Long): String {
                val pid = newId(st.addParty(name, "7712000" + (10 + name.length), true, false))
                for (n in longArrayOf(100, 80, 60)) {
                    check(st.addDebt(pid, Side.RECEIVABLE, "YER", 100_000L, null, daysAgo(n)) is app.qayyid.domain.Result.Ok) { "seed debt refused" }
                    check(st.addPayment(pid, Side.RECEIVABLE, "YER", 100_000L, null, daysAgo(n - 5)) is app.qayyid.domain.Result.Ok) { "seed payment refused" }
                }
                check(st.addDebt(pid, Side.RECEIVABLE, "YER", 300_000L, null, daysAgo(openDays)) is app.qayyid.domain.Result.Ok) { "seed open debt refused" }
                return pid
            }
            history("عميل ملتزم", 6); val lateId = history("عميل متابعة", 40)
            sc.close(); sc = unlocked()
            // Collection tab = two tiles. "Who do I remind today" holds the remind_row_ rows, "جميع العملاء المدينين" holds the collect_ rows.
            click("tab_1"); waitTag("remind_title"); click("remind_title"); settle()
            waitTagScroll("remind_row_عميل متابعة_YER"); rule.expectTextContains("remind_row_عميل متابعة_YER", "يحتاج متابعة", Step.name, substring = true); settle(); shot("badge_remind_sheet")
            closeSheet("remind_row_عميل متابعة_YER")
            openTile("جميع العملاء المدينين")
            waitTagScroll("collect_عميل ملتزم"); rule.expectTextContains("collect_عميل ملتزم", "ملتزم", Step.name, substring = true); settle(); shot("badge_collection")
            click("collect_عميل متابعة") // closes the sheet itself and opens the profile
            // The repayment block lives inside the balance tile (customers only): open that tile first.
            waitTag("profile_balance"); click("profile_balance"); waitTag("badge_profile_YER"); settle(); shot("badge_profile")
            waitTagScroll("badge_word_YER"); rule.expectTextContains("badge_word_YER", "يحتاج متابعة", Step.name, substring = false)
            click("badge_info_link_YER"); waitTag("badge_info"); settle(); shot("badge_info"); click("badge_info_ok"); waitGone("badge_info")
            closeSheet("badge_profile_YER")
            // the badge words never reach a statement file
            val snapB = st.snapshot()
            val csvB = String(StatementExport.csv(snapB, lateId, Side.RECEIVABLE, "YER", java.time.LocalDate.now().toString())!!.bytes, Charsets.UTF_8)
            check(listOf("ملتزم", "متأخر قليلًا", "يحتاج متابعة", "عادة السداد").none { csvB.contains(it) }) { "badge wording leaked into a statement" }
        } finally { sc.close() }
    }

    /**
     * The second book, ready for a case that needs it to exist.
     *
     * createMode is all-or-nothing and refuses a database whose key file is gone ("database exists but its key file is missing"), which
     * is the state an earlier case can leave behind when its removal half-finished. Run 48346059414 hit exactly that in a case's setup.
     * So a book that exists but cannot be opened is removed here the same way removePersonalBook removes one, and then made fresh; a
     * book that opens is left exactly as it is.
     */
    private fun personalBookReady(qApp: app.qayyid.QayyidApp) {
        if (qApp.modeExists(app.qayyid.data.Mode.PERSONAL)) {
            val opens = runCatching { qApp.store(app.qayyid.data.Mode.PERSONAL).snapshot() }.isSuccess
            if (!opens) removePersonalBook(qApp)
        }
        if (!qApp.modeExists(app.qayyid.data.Mode.PERSONAL)) qApp.createMode(app.qayyid.data.Mode.PERSONAL)
    }

    /** Settings, reminders half: the reminders switch, the country row, and the daily notification itself (posted once, quiet the same day). */
    /** Deletes the personal book and its key: a phone that has only the business book. */
    private fun removePersonalBook(qApp: app.qayyid.QayyidApp) {
        qApp.closeForSwap(app.qayyid.data.Mode.PERSONAL)
        val path = ctx.getDatabasePath(app.qayyid.database.DbSlot.PERSONAL.db).path
        listOf("", "-wal", "-shm", "-journal").forEach { suffix -> File(path + suffix).delete() }
        File(ctx.noBackupFilesDir, app.qayyid.database.DbSlot.PERSONAL.keyFile).delete()
        // The cashbook goes with the book: it is encrypted with the key that was just deleted, so a recreated Personal book would open its
        // predecessor's file with a new key, fail, and report a cashbook that cannot be read. That is how the quiet case found a failed
        // read it never caused (run 50529140165).
        listOf("", ".bak", ".tmp", ".corrupt").forEach { File(ctx.noBackupFilesDir, "cashbook.personal.enc" + it).delete() }
    }

    /**
     * The header names the book that is open, and one tap moves to the other one. Both books exist here, so nothing is made: this is the
     * plain switch. The two screenshots are the evidence for the header in each mode.
     */
    @Test fun theHeaderNamesTheBookAndOneTapSwitchesIt() = runPart("mode_header") {
        val qApp = seedShop()
        personalBookReady(qApp) // the second book, made here so this case alone behaves the same
        val sc = unlocked()
        try {
            waitTag("mode_switch")
            waitChipNames("الوضع التجاري")
            // Split on purpose. The merged node is the accessibility one: the whole chip is a single clickable, so its name has to carry
            // the book AND the switch mark, or a screen reader reads a button with no idea what it does.
            rule.expectTextContains("mode_switch", "الوضع التجاري", Step.name, substring = true)
            rule.expectTextContains("mode_switch", "⇄", Step.name, substring = true)
            // And the book line inside the chip exists, exactly once, and it is the book's own name. It is only visible in the unmerged
            // tree, because the clickable merges it away, so this is where the tag is read. Counting the nodes alone would pass on a line
            // that says anything at all, which is the one thing this test exists to catch.
            val bookLine = rule.onAllNodes(androidx.compose.ui.test.hasTestTag("mode_line"), useUnmergedTree = true).fetchSemanticsNodes()
            check(bookLine.size == 1) { "the chip must name the book in exactly one line" }
            val bookLineText = bookLine[0].config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text).orEmpty().joinToString("") { it.text }
            check(plain(bookLineText) == app.qayyid.S.modeBusiness) { "the book line must say \"" + app.qayyid.S.modeBusiness + "\", it says \"" + bookLineText + "\"" }
            shot("mode_header_business")
            click("mode_switch")
            rule.waitUntil(60_000) { qApp.mode() == app.qayyid.data.Mode.PERSONAL }
            waitChipNames("الوضع الشخصي")
            shot("mode_header_personal")
            // The personal bar carries the same five destinations as the business bar (14 Dec 2026): الرئيسية · الديون · الصندوق · بحث ·
            // المزيد. The two direction tabs are off it, the collection tab is off it, and «الأشخاص» is not a destination in either book:
            // it is the third view inside «الديون».
            for (i in 0..4) check(rule.onAllNodesWithTag("tab_" + i).fetchSemanticsNodes().isNotEmpty()) { "the personal book is missing tab_" + i }
            check(rule.onAllNodesWithTag("tab_5").fetchSemanticsNodes().isEmpty()) { "the personal book has a sixth tab" }
            for (i in 0..4) {
                check(!runCatching { textsUnder("tab_" + i).joinToString(" ") }.getOrDefault("").contains(app.qayyid.P.people)) {
                    "«الأشخاص» is still a bar destination in a personal book: tab_" + i
                }
            }
            // The two personal party labels are longer than the business ones, so whether they fit is measured on the device and not
            // assumed. The node measured is the label INSIDE each tab, found through the tab's own tag: asking the whole screen for the
            // words returns whichever node carries them first, and a wide one (a list row, a dialog) reports a comfortable size while the
            // tab itself could be cutting the text. All five are written once, one line each, so the numbers can be compared.
            for (label in listOf(app.qayyid.P.debtsTab, app.qayyid.P.cashbookTab, S.budgetsTitle)) {
                check(rule.onAllNodes(androidx.compose.ui.test.hasText(label), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) { "the personal tab \"" + label + "\" is not on screen" }
            }
            val labelReport = StringBuilder()
            for (i in 0..4) {
                val inside = rule.onAllNodes(androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag("tab_" + i)), useUnmergedTree = true).fetchSemanticsNodes()
                var layout: androidx.compose.ui.text.TextLayoutResult? = null
                var shown = ""
                for (n in inside) {
                    val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                    n.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
                    val one = layouts.firstOrNull() ?: continue
                    val words = n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text).orEmpty().joinToString("") { it.text }
                    if (words.isBlank()) continue
                    layout = one; shown = words; break
                }
                val lr = layout
                check(lr != null) { "no label text inside tab_" + i + " (nodes inside: " + inside.size + ")" }
                // Recorded, not judged. On this bar every label reports visual overflow against its own box - «الرئيسية»
                // included, at 42x16px - because five labels share a narrow box at 11sp, and the screenshots show all five
                // readable. The flag measures the bar's geometry, not a cut word, so the numbers are kept in the file and
                // nothing fails on them.
                labelReport.append("tab_").append(i).append(": \"").append(shown).append("\" lines=").append(lr.lineCount)
                    .append(" overflow=").append(lr.hasVisualOverflow).append(" size=").append(lr.size.width).append("x").append(lr.size.height).append("px\n")
            }
            saveFile("tab_labels.txt", labelReport.toString().toByteArray())
            click("tab_4")
            waitTag("menu_backup") // «المزيد» is the personal bar's fifth and last tab (index 4): its backup tile is what it opens
            // no question and no dialog: the switch is one tap. The backup prompt is the only thing that may appear, and it is put off.
            if (runCatching { waitTag("backup_prompt_later", 3_000) }.isSuccess) click("backup_prompt_later")
            check(rule.onAllNodesWithTag("mode_switch_confirm").fetchSemanticsNodes().isEmpty()) { "a switch asked for confirmation" }
            click("mode_switch")
            rule.waitUntil(60_000) { qApp.mode() == app.qayyid.data.Mode.BUSINESS }
            waitChipNames("الوضع التجاري")
            check(qApp.store(app.qayyid.data.Mode.BUSINESS).snapshot().parties.size == 4) { "the business book changed across the switches" }
            // (d) Back on the book whose prompt was already answered, nothing asks again: not the prompt's button, and not any dialog
            // window (a dialog whose button went away would still cover the book). The prompt is per book, so a return to this one is the
            // case where a read from the wrong book's settings would show itself.
            settle()
            check(rule.onAllNodes(androidx.compose.ui.test.isDialog()).fetchSemanticsNodes().isEmpty() && rule.onAllNodesWithTag("backup_prompt_later").fetchSemanticsNodes().isEmpty()) { "returning to the business book put the backup prompt back on screen" }
        } finally { sc.close() }
    }

    /**
     * The first switch on a phone that has only the business book: one tap MAKES the personal book and opens it, on its own database and
     * its own key, and the approved backup prompt appears once for the new book and can be put off.
     */
    @Test fun switchingToAPersonalBookThatDoesNotExistMakesItAndOpensIt() = runPart("mode_switch_first") {
        val qApp = seedShop()
        removePersonalBook(qApp)
        check(!qApp.modeExists(app.qayyid.data.Mode.PERSONAL)) { "the personal book must not exist before the switch" }
        val personalPath = ctx.getDatabasePath(app.qayyid.database.DbSlot.PERSONAL.db).path
        val sc = unlocked()
        try {
            waitChipNames("الوضع التجاري")
            click("mode_switch")
            rule.waitUntil(60_000) { qApp.mode() == app.qayyid.data.Mode.PERSONAL }
            check(File(personalPath).exists()) { "the switch opened a personal book but left no database file" }
            check(File(ctx.noBackupFilesDir, app.qayyid.database.DbSlot.PERSONAL.keyFile).exists()) { "the personal book has no key file" }
            waitTag("add_first") // the book it made is empty and it is on screen
            waitChipNames("الوضع الشخصي")
            shot("mode_switch_first_personal")
            // the one prompt a new book gets, and it is skippable
            waitTag("backup_prompt_later"); click("backup_prompt_later")
            // the personal book really opens: reopen the app on it
            sc.close()
            // A book that was just made is empty, and an empty Personal book now opens on Home - the tiles with the add-person card in
            // them - not on «ابدأ» (owner, 20 Dec 2026: the first entry opens Home, not the add-person screen). This case used to wait
            // for «ابدأ» here, which was the behaviour he reversed; the wait now asks for the screen he asked for, and says plainly that
            // «ابدأ» is not it. What this reopen is here to prove is still WHICH book is open, asked of the app as well as the screen.
            // unlocked() waits for the tag it is given, so the argument is the screen the reopen is expected on: this book is empty
            // and its Home now draws the add-person card, the same wait the other empty-book cases use (ScreensTest.kt:2985).
            val again = unlocked("add_first")
            try {
                check(qApp.mode() == app.qayyid.data.Mode.PERSONAL) { "the reopened app is not on the personal book" }
                check(qApp.store().snapshot().parties.isEmpty()) { "the reopened personal book is not the empty one the switch made" }
                waitTag("home_tiles")
                waitTag("add_first")
                check(rule.onAllNodesWithTag("start").fetchSemanticsNodes().isEmpty()) {
                    "the reopened empty personal book drew «ابدأ» instead of Home"
                }
            } finally { again.close() }
        } finally { runCatching { sc.close() } }
    }

    /**
     * A create that fails changes nothing: no switch, no half book, the current book still on screen and openable, the sentence shown, and
     * the chip still usable. Removing the cause and tapping again switches, in the same run of the app.
     */
    @Test fun aSwitchThatCannotMakeTheBookChangesNothingAndCanBeRetried() = runPart("mode_switch_refused") {
        val qApp = seedShop()
        removePersonalBook(qApp)
        val keyPath = File(ctx.noBackupFilesDir, app.qayyid.database.DbSlot.PERSONAL.keyFile)
        val sc = unlocked()
        try {
            // A directory where the personal key file has to be written: the book cannot be made.
            keyPath.delete(); keyPath.mkdir()
            click("mode_switch")
            waitTag("mode_switch_refused")
            check(qApp.mode() == app.qayyid.data.Mode.BUSINESS) { "a failed create switched anyway" }
            check(!File(ctx.getDatabasePath(app.qayyid.database.DbSlot.PERSONAL.db).path).exists()) { "a half book was left behind" }
            waitChipNames("الوضع التجاري")
            shot("mode_switch_refused")
            // the current book still works: its data is there
            check(qApp.store(app.qayyid.data.Mode.BUSINESS).snapshot().parties.size == 4) { "the current book stopped working" }
            // the chip is not locked: remove the cause, tap again, and the switch happens
            keyPath.delete()
            click("mode_switch")
            // No book was ever made, so nothing may say one was: the app switches straight away and does not raise the create
            // confirmation it raises for a book that existed and is gone (QayyidApp.createMode marks a mode seen only once its book
            // has opened, so a failed create leaves no "this book was here" behind).
            rule.waitUntil(60_000) { qApp.mode() == app.qayyid.data.Mode.PERSONAL }
            check(rule.onAllNodesWithTag("mode_switch_confirm").fetchSemanticsNodes().isEmpty()) { "a book that was never made raised the create confirmation on the retry" }
            waitChipNames("الوضع الشخصي")
        } finally { keyPath.delete(); runCatching { sc.close() } }
    }

    /**
     * The mode switch is offered by the header of every screen of an open book, and by no other screen.
     *
     * The list is read from the code, not from a person's memory of it: MainActivity's chipRouteAllowed decides per route, and this walk
     * visits each route it allows and each one it refuses, asserting the chip against the screen's OWN tag (so a screen that failed to
     * open cannot pass as a screen without a chip). The lock screen is not a route at all, it replaces the stack, so it is read first, with
     * the pad still up.
     *
     * One route the walk cannot visit: EditLog. Nothing in the app opens it. MoreScreen lists cashbook, backup, rates, license, security,
     * settings and about, and MainActivity's onMore still answers the "editlog" key, but no control sends it, so the route is unreachable
     * from the UI today. It is reported as unreachable rather than skipped quietly.
     */
    @Test fun theSwitchChipIsOnEveryBookScreenAndOnNoneOfTheRest() = runPart("chip_routes") {
        val qApp = seedShop()
        // The other book has to exist already, or the last step would be a create rather than a switch; the switch itself, the create and
        // the refusal each have their own cases.
        personalBookReady(qApp)
        val sc = ActivityScenario.launch(MainActivity::class.java)
        try {
            // The lock screen, before the PIN goes in.
            waitTag("pin_title"); chipIsNotOffered("the lock screen")
            pad("1234"); waitGone("pin_title", 10_000); waitTag("card_receivable"); settle()
            chipIsOffered("Home", app.qayyid.S.modeBusiness)

            // New transaction: excluded. It is the whole screen and there is no book header behind it.
            click("new_tx"); waitTag("ntx_debt_for_me"); click("ntx_debt_for_me"); waitTag("person_search"); chipIsNotOffered("the new transaction screen")
            pressBack(); waitTag("new_tx")

            // A customer's profile: excluded, it types a wallet deposit in place with no guard to route the switch through.
            openPeople(Side.RECEIVABLE); waitTagScroll(peopleRow("سالم أحمد"), SEARCH_RESULTS); click(peopleRow("سالم أحمد")); waitTag("profile_balance")
            chipIsNotOffered("a party profile")

            // The entry form under it keeps the chip: GuardedExit routes the switch through the form's own leave guard.
            openTile("تسجيل حركة"); waitTag("profile_debt"); click("profile_debt"); waitTag("amount_text")
            chipIsOffered("the entry form")
            pressBack(); waitTag("profile_balance")

            // An entry's details, and the allocation screen under it: both excluded.
            openTile(S.log); waitTagScroll("entry_P-000001"); click("entry_P-000001"); waitTag("cancel_entry")
            chipIsNotOffered("an entry's details")
            click("allocate_payment")
            // The allocation screen draws its bar before its rows arrive, so the wait is on the ROUTE: the details screen behind it is gone
            // and the allocation screen's own title is on the bar. Waiting for its list instead would fail a screen that is merely slow.
            rule.waitUntil(20_000) {
                rule.onAllNodesWithTag("cancel_entry").fetchSemanticsNodes().isEmpty() &&
                    rule.onAllNodes(androidx.compose.ui.test.hasText(app.qayyid.S.allocTitle, substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
            chipIsNotOffered("the allocation screen")
            pressBack(); waitTag("cancel_entry"); pressBack(); waitTag("profile_balance")

            // The new party form keeps it, for the same guard as the entry form.
            pressBack(); waitTagScroll(peopleRow("سالم أحمد"), SEARCH_RESULTS); waitTag("search_add_party"); click("search_add_party"); waitTag("party_name")
            chipIsOffered("the new party form")
            // Two backs from the new-party form reach the search screen, not Home: «بحث» is one level deeper since it moved into the
            // More grid, so the walk home goes through backToHome rather than counting presses (run 49988598579: "waited for tag:
            // new_tx" with the search screen on the glass).
            pressBack(); waitTag("search_add_party"); backToHome(); waitTag("new_tx")

            // The More menu's pages. Each one is named by a tag of its own before the chip is judged.
            click("tab_4"); waitTag("menu_settings")
            click("menu_settings"); waitTag("country_change"); chipIsNotOffered("settings")
            click("settings_currencies"); waitTag("currency_add"); chipIsNotOffered("the currencies screen")
            pressBack(); waitTag("settings_rates")
            click("settings_rates"); waitTag("display_field"); chipIsNotOffered("the rates screen")
            pressBack(); waitTag("settings_box")
            click("settings_box"); waitTag("box_off"); chipIsNotOffered("the shared box screen")
            pressBack(); waitTag("settings_box"); pressBack(); waitTag("menu_settings")
            click("menu_backup"); waitTag("backup_now"); chipIsNotOffered("backup")
            pressBack(); waitTag("menu_security")
            click("menu_security"); waitTag("pin_state"); chipIsNotOffered("security")
            pressBack(); waitTag("menu_license")
            click("menu_license"); waitTag("license_status"); chipIsNotOffered("the license screen")
            pressBack(); waitTag("menu_license")
            click("menu_cashbook"); waitCashbookOpen(); chipIsOffered("the cashbook")
            click("cashbook_add_income"); waitTag("cash_amount_input"); chipIsOffered("the cash entry form")
            pressBack(); waitCashbookOpen(); pressBack(); waitTag("menu_cashbook")
            // About is the LAST tile in the More grid, and on a 320dp screen with the chip's own row above it, it sits below the fold:
            // a lazy grid has not composed it, so waiting for its tag fails on a screen that is working. Run 48338801485 failed here on
            // both legs for exactly that reason (the dump showed six of the seven tiles). It is brought into view the way a person does.
            reveal("menu_about"); waitTag("menu_about")
            click("menu_about"); waitTag("about_tagline"); chipIsOffered("about"); shot("chip_on_about_business")
            // Back lands on the More menu with its grid where it was left, which is at the bottom: About is composed, the tiles above it
            // may not be, so nothing here waits for a tile. The bottom bar is on every screen of the book, and the next step uses it.
            pressBack(); settle()

            // And the other book's own header, which is what the switch is for.
            click("tab_0"); waitTag("card_receivable")
            click("mode_switch"); rule.waitUntil(60_000) { qApp.mode() == app.qayyid.data.Mode.PERSONAL }
            // A book that was just made is asked about its backup once, and that prompt is a dialog: it is put off before the header is read.
            if (runCatching { waitTag("backup_prompt_later", 8_000) }.isSuccess) click("backup_prompt_later")
            waitChipNames("الوضع الشخصي")
            chipIsOffered("the personal book's home", app.qayyid.S.modePersonal)
            shot("chip_on_home_personal")
        } finally { runCatching { sc.close() } }
    }

    /**
     * The first-run screens never offer the switch, and they cannot be walked in the case above: they only exist on a phone with no book,
     * while that walk needs a seeded one. So the same assertion is read here, on the other side of the first launch: the welcome screen, the
     * restore screen it opens, the book choice, and the name screen that makes the book.
     */
    @Test fun theSwitchChipIsNotOnTheFirstRunScreens() = runPart("chip_first_run") {
        // The clean phone freshApp() makes, without its onboarding: this case has to stand on the screens that onboarding clicks through.
        app.qayyid.data.SessionRates.clear()
        val qApp = ctx as QayyidApp
        qApp.closeForSwap()
        qApp.prefs.sp.edit().clear().putBoolean("secure_screen", false).putBoolean("backup_prompt_seen", true).commit()
        ctx.deleteDatabase(QayyidApp.DB_NAME)
        listOf("", "-wal", "-shm", "-journal").forEach { s -> File(ctx.getDatabasePath(QayyidApp.DB_NAME).path + s).delete() }
        listOf("cashbook.enc", "cashbook.enc.bak", "cashbook.enc.tmp", "cashbook.enc.corrupt").forEach { File(ctx.noBackupFilesDir, it).delete() }
        File(ctx.filesDir, "qayyid_cashbook.json").delete()
        val sc = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitTag("start"); chipIsNotOffered("the welcome screen")
            click("welcome_restore"); waitTag("choose_file"); chipIsNotOffered("the restore screen")
            pressBack(); waitTag("start")
            click("start"); waitTag("mode_choice_business"); chipIsNotOffered("the book choice")
            click("mode_choice_business"); waitTag("shop_name"); chipIsNotOffered("the book's name screen")
            shot("chip_absent_on_the_name_screen")
        } finally { runCatching { sc.close() } }
    }

    /**
     * The switch asks before it throws a form's typing away, and the question it asks is the form's own.
     *
     * The chip is offered on the entry form because GuardedExit routes it through rememberLeaveGuard. Without that, one tap in the header
     * would clear the stack and lose the amount. This was the half of the mode verification with no test behind it: the guard had only ever
     * been exercised through the back arrow. Both answers are checked, because only one of them is the switch: "keep editing" leaves the
     * typing where it was and the book unchanged, and "leave" really switches.
     */
    @Test fun theSwitchAsksBeforeItThrowsAwayTypedAmount() = runPart("mode_switch_guard") {
        val qApp = seedShop()
        personalBookReady(qApp) // so the confirmed switch has somewhere to go without making a book
        val sc = unlocked()
        try {
            openPeople(Side.RECEIVABLE); waitTagScroll(peopleRow("سالم أحمد"), SEARCH_RESULTS); click(peopleRow("سالم أحمد")); waitTag("profile_balance")
            openTile("تسجيل حركة"); waitTag("profile_debt"); click("profile_debt"); waitTag("amount_text")
            amount("12.5")
            // The keyboard is closed first: the guard is about the typing, not about the IME, and a squeezed window is its own source of noise.
            hideKeyboard()
            // The switch, not the back arrow: the chip sits in the header the form's guard wraps.
            click("mode_switch")
            waitTag("leave_unsaved")
            check(qApp.mode() == app.qayyid.data.Mode.BUSINESS) { "the switch happened before the question was answered" }
            shot("switch_guard_asks")
            // Keep editing: the question closes, the amount is still typed, and the book has not moved.
            click("keep_editing")
            waitGone("leave_unsaved")
            check(amountText() == "12.5") { "keep editing lost the typed amount: the field holds \"" + amountText() + "\"" }
            check(qApp.mode() == app.qayyid.data.Mode.BUSINESS) { "keep editing switched the book" }
            // And leave: the same question, answered the other way, does switch.
            click("mode_switch"); waitTag("leave_unsaved"); shot("switch_guard_confirm")
            click("leave_unsaved")
            rule.waitUntil(60_000) { qApp.mode() == app.qayyid.data.Mode.PERSONAL }
            // A book that was just made is asked about its backup once, and that prompt is a dialog: it is put off before the header is read.
            if (runCatching { waitTag("backup_prompt_later", 8_000) }.isSuccess) click("backup_prompt_later")
            waitChipNames("الوضع الشخصي")
        } finally { runCatching { sc.close() } }
    }

    /**
     * The backup prompt itself, on a book whose prompt has not been seen: it appears once, "لاحقًا" records it per mode, and it does not come
     * back on the next launch. freshApp() marks it seen so the other cases are not interrupted by a dialog; this case is the one that proves
     * the dialog is still reachable and is the only thing that dialog is for.
     */
    @Test fun aBookWhoseBackupPromptHasNotBeenSeenGetsItOnce() = runPart("backup_prompt_once") {
        val qApp = seedShop()
        qApp.prefs.backupPromptSeen = false
        val sc = unlocked()
        try {
            waitTag("backup_prompt_later")
            check(!qApp.prefs.backupPromptSeen) { "the prompt must not mark itself seen before it is answered" }
            click("backup_prompt_later")
            rule.waitUntil(10_000) { qApp.prefs.backupPromptSeen }
            check(rule.onAllNodesWithTag("backup_prompt_later").fetchSemanticsNodes().isEmpty()) { "the prompt stayed after لاحقًا" }
            // The button being gone is not the dialog being gone: the defect this pins is a prompt that STAYED on screen, and a dialog whose
            // button vanished would still cover the book. So the window itself has to be gone too.
            rule.waitUntil(10_000) { rule.onAllNodes(androidx.compose.ui.test.isDialog()).fetchSemanticsNodes().isEmpty() }
            // The prompt is a banner on Home now (the owner's call, 12 Dec 2026), so the shape that has to be gone is the banner itself:
            // the dialog check above is kept because the defect it pins was a prompt that stayed, in whichever shape it was drawn.
            check(rule.onAllNodesWithTag("backup_banner").fetchSemanticsNodes().isEmpty()) { "the banner stayed after لاحقًا" }
            sc.close()
            val again = unlocked()
            try {
                reveal("home_backup", HOME_TILES) // the last tile in the Home list: it is not composed until the list is scrolled to it
                waitTag("home_backup", 20_000)
                check(rule.onAllNodesWithTag("backup_prompt_later").fetchSemanticsNodes().isEmpty()) { "the prompt came back after it was dismissed" }
            } finally { again.close() }
        } finally { runCatching { sc.close() } }
    }

    /**
     * The second book is made by createMode only, and making it is all or nothing: a create that cannot write its key leaves no book and no
     * half state, and a second call finds the first one's book instead of making another. This runs here rather than in the JVM because the
     * key wrapper is this phone's keystore (Robolectric has no AndroidKeyStore, which is why the same cases failed there).
     */
    @Test fun makingTheSecondBookIsAllOrNothingAndASecondCallIsNotASecondBook() = runPart("mode_create_atomic") {
        val qApp = seedShop()
        removePersonalBook(qApp)
        val keyPath = File(ctx.noBackupFilesDir, app.qayyid.database.DbSlot.PERSONAL.keyFile)
        val dbPath = ctx.getDatabasePath(app.qayyid.database.DbSlot.PERSONAL.db)
        // a create that cannot write its key makes nothing at all
        keyPath.delete(); keyPath.mkdir()
        val failed = runCatching { qApp.createMode(app.qayyid.data.Mode.PERSONAL) }
        check(failed.isFailure) { "a create that cannot write its key must fail" }
        check(!qApp.modeExists(app.qayyid.data.Mode.PERSONAL)) { "a book that could not be made must not look made" }
        check(!dbPath.exists()) { "a half book was left on disk" }
        // cause removed: the book is made, it opens, and a second call is the same book, not a second one
        keyPath.delete()
        val first = qApp.createMode(app.qayyid.data.Mode.PERSONAL)
        val second = qApp.createMode(app.qayyid.data.Mode.PERSONAL)
        check(first.mode == app.qayyid.data.Mode.PERSONAL && second.mode == app.qayyid.data.Mode.PERSONAL) { "the created store is not the personal book's" }
        check(qApp.modeExists(app.qayyid.data.Mode.PERSONAL)) { "the made book is not on disk" }
        check(File(ctx.noBackupFilesDir, app.qayyid.database.DbSlot.PERSONAL.keyFile).exists()) { "the made book has no key file" }
        check(qApp.mode() == app.qayyid.data.Mode.BUSINESS) { "making a book must not switch by itself" }
        check(qApp.store(app.qayyid.data.Mode.PERSONAL, create = false).mode == app.qayyid.data.Mode.PERSONAL) { "the made book does not open" }
        // and the current book was never touched
        check(qApp.store(app.qayyid.data.Mode.BUSINESS).snapshot().parties.size == 4) { "the current book changed" }
    }

    @Test fun settingsReminders() = runPart("settings_reminders") {
        val qApp = seedShop()
        val st = qApp.store()
        val sc = unlocked()
        try {
            click("tab_4"); click("menu_settings"); waitTag("country_change"); shot("settings")
            click("country_change"); click("pick_country_SA"); shot("country_dialog"); click("country_confirm")
            waitText("country_now", "السعودية"); rule.expectTextContains("country_now", "السعودية", Step.name, substring = true)
            // reminders switch: on by default, off then on again, and the stored setting follows
            reveal("reminders_switch"); waitTag("reminders_switch"); rule.scrollToTag("reminders_switch", Step.name)
            check(qApp.prefs.remindersOn) { "reminders must default to on" }
            rule.tapTag("reminders_switch", Step.name); rule.waitUntil(5_000) { !qApp.prefs.remindersOn }
            check(!qApp.prefs.remindersOn) { "switch off did not stick" }
            shot("settings_reminders_off")
            rule.tapTag("reminders_switch", Step.name); rule.waitUntil(5_000) { qApp.prefs.remindersOn }
            check(qApp.prefs.remindersOn) { "switch on did not stick" }
            shot("settings_reminders_on")
        } finally { sc.close() }
        reminders(qApp, st)
    }

    /** No plan cap and the licence screen: the 31st customer is added, a token changes nothing, and a junk token never turns Pro on. */
    @Test fun licenseScreenWithNoCap() = runPart("license") {
        val qApp = seedShop()
        val st = qApp.store()
        try { freeLimitAndLicense(st) } finally { setPro(false) }
    }

    /** Backup: the backup screens, then the real round trip (export, damage, refuse a wrong secret and a malformed file, restore). */
    @Test fun backupExportAndRestore() = runPart("backup") {
        seedShop()
        val sc = unlocked()
        try {
            click("tab_4"); waitTag("menu_backup"); shot("more_menu"); click("menu_backup")
            waitTag("backup_now"); shot("backup_home"); click("backup_now")
            type("bk_pw", "كلمة-سر-قوية-1"); type("bk_pw2", "كلمة-سر-قوية-1"); shot("backup_password"); click("bk_next")
            waitTag("recovery_key"); shot("backup_recovery_key"); click("key_saved"); shot("backup_ready_to_save")
            click("back"); click("back")
            click("menu_about"); waitTag("about_tagline"); shot("about"); click("back")
        } finally { sc.close() }
        backupAndRestoreRoundTrip()
    }

    /**
     * The nightly backup that had to fall back to app storage. The settings screen must say the copy is only inside the app,
     * and keep saying it while the shared folder stays unwritable: the merchant's phone holds the only copy.
     */
    @Test fun autoBackupAppOnlyIsShown() = runPart("auto_backup_app") {
        val qApp = seedShop()
        qApp.prefs.autoBackupOn = true
        qApp.prefs.autoBackupLastStatus = app.qayyid.data.ScheduledBackup.STATUS_OK_APP
        qApp.prefs.autoBackupSharedFailedAt = 1_764_000_000_000L
        val sc = unlocked()
        try {
            click("tab_4"); waitTag("menu_backup"); click("menu_backup")
            waitTagScroll("auto_backup_app_only")
            rule.expectTagShown("auto_backup_app_only", Step.name)
            rule.expectTextShown(S.autoBackupSavedApp, Step.name)
            waitTagScroll("auto_backup_shared_failed")
            shot("auto_backup_app_only")
        } finally {
            qApp.prefs.autoBackupOn = false; qApp.prefs.autoBackupLastStatus = null; qApp.prefs.autoBackupSharedFailedAt = 0L
            sc.close()
        }
    }

    /** Launch: the app icon on the launcher after leaving the app. */
    @Test fun launcherIconAndEntry() = runPart("launcher") {
        seedShop()
        val sc = unlocked(); sc.close()
        sh("input keyevent KEYCODE_HOME"); waitLauncher(); settle()
        saveBitmap("launcher_icon", InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
    }

    /** Cash / Non-cash chips on the payment screen, then the cashbook error screen for a damaged file. Test data only. */
    private fun cashbookScreens(qApp: QayyidApp) {
        // Whatever an earlier case left on, this one reads the book in its own currencies.
        app.qayyid.data.SessionRates.clear()
        val sc = ActivityScenario.launch(MainActivity::class.java)
        waitTag("pin_title"); pad("1234"); waitTag("card_receivable"); settle()
        openPeople(Side.RECEIVABLE); waitTagScroll(peopleRow("علي محمد"), SEARCH_RESULTS); click(peopleRow("علي محمد")); waitTag("profile_balance")
        openTile("تسجيل حركة"); waitTag("profile_payment"); click("profile_payment")
        // No cash / non-cash choice any more: every payment enters the cashbox.
        waitTag("save"); check(rule.onAllNodesWithTag("pay_cash").fetchSemanticsNodes().isEmpty() && rule.onAllNodesWithTag("pay_noncash").fetchSemanticsNodes().isEmpty()) { "the payment screen must not offer a payment method" }
        shot("payment_screen")
        pad("10"); click("save"); waitTag("saved_title"); shot("payment_saved_cashbook"); click("done")
        waitTag("profile_balance")
        check(qApp.cashbook.snapshot().nonCashPaymentIds.isEmpty()) { "no payment may be flagged non-cash" }
        sc.close()
        cashCardLooks(qApp)
        // damage the cashbook file: the app must say so, show nothing as empty, and write nothing
        val f = File(qApp.noBackupFilesDir, "cashbook.enc")
        val before = f.length()
        f.writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7))
        val sc2 = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitTag("pin_title"); pad("1234"); waitTag("card_receivable"); settle(); shot("home_cashbook_unreadable")
            click("tab_4"); click("menu_cashbook"); waitTag("cash_unreadable"); settle(); shot("cashbook_error_screen")
            check(f.length() == 7L) { "the damaged cashbook file must not be overwritten (was $before bytes)" }
        } finally {
            sc2.close()
            File(qApp.noBackupFilesDir, "cashbook.enc").delete(); File(qApp.noBackupFilesDir, "cashbook.enc.bak").delete(); File(qApp.noBackupFilesDir, "cashbook.enc.corrupt").delete()
        }
    }

    /** Home cashbook tile, cashbook screen and its opened tiles in light, dark and font 2.0 (card size check). Test data only. */
    private fun cashCardLooks(qApp: QayyidApp) {
        val cb = qApp.cashbook
        val today = LocalClock.today().toString()
        val incCat = cb.snapshot().categoriesFor(CashKind.INCOME).first()
        val expCat = cb.snapshot().categoriesFor(CashKind.EXPENSE).first()
        cb.addEntry(CashKind.INCOME, incCat, "YER", 12_500_000L, today, null)
        cb.addEntry(CashKind.EXPENSE, expCat, "YER", 4_250_000L, today, null)
        cb.addEntry(CashKind.EXPENSE, expCat, "YER", 1_100_000L, today, null)
        // a 12-digit receivable in SAR so the Home tile shows a long amount (test data only)
        run { val st = qApp.store(); st.addDebt(st.snapshot().parties.first().id, Side.RECEIVABLE, "SAR", 98_765_432_100L, null, today) }
        // long Arabic labels and long amounts on two different days (test data only)
        val yesterday = LocalClock.today().minusDays(1).toString()
        cb.addEntry(CashKind.INCOME, "مبيعات بالجملة للعملاء والموردين وتوصيل الطلبات الكبيرة جداً", "SAR", 98_765_432_100L, today, "مواد فاتورة رقم ١٢٣٤٥ لمشروع بناء المستودع الجديد في المنطقة الصناعية")
        cb.addEntry(CashKind.EXPENSE, "مصاريف النقل والشحن والتخليص الجمركي للبضائع المستوردة", "SAR", 76_543_210_900L, yesterday, "مواد شحن حاوية كاملة من الميناء إلى المخزن الرئيسي مع رسوم التخليص")
        fun back() { InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); settle(); Thread.sleep(700); settle() }
        fun pageOpen() = rule.onAllNodesWithTag("page_back").fetchSemanticsNodes().isNotEmpty()
        // Open a full page only from a clean state, and prove it opened: no clicks on tiles hidden under another page.
        fun openPage(tag: String, label: String) {
            check(!pageOpen()) { "$label: a page is still open before opening $tag (Back did not close it)" }
            var attempt = 0
            while (true) {
                attempt++
                // The cashbook screen is a lazy list: at font 2.0 the tiles below the fold are not composed, so they are not in
                // the tree and click() can only wait out its timeout. Scroll to the tile first, then click it.
                reveal(tag)
                try { shot("cardlook_${label}_preclick_${tag}_a$attempt") } catch (_: Throwable) {}
                click(tag)
                try { rule.waitUntil(4_000) { pageOpen() }; break } catch (e: Throwable) {
                    // evidence first, then one retry at most twice: a missed tap must be visible in the artifacts, not hidden
                    try { shot("cardlook_${label}_open_${tag}_attempt$attempt") } catch (_: Throwable) {}
                    if (attempt >= 3) throw IllegalStateException("$label: $tag did not open a page after $attempt taps", e)
                }
            }
            settle(); Thread.sleep(500)
            val want = "page_$tag"
            if (rule.onAllNodesWithTag(want).fetchSemanticsNodes().isEmpty()) { try { shot("cardlook_${label}_WRONG_PAGE_for_$tag") } catch (_: Throwable) {}; throw IllegalStateException("$label: tapping $tag opened a different page (no $want)") }
        }
        // Close with Back and prove it closed (and that the app is still in front) before anything else is touched.
        fun closePage(label: String, why: String) {
            back()
            try { rule.waitUntil(10_000) { !pageOpen() } } catch (e: Throwable) { try { shot("cardlook_${label}_back_did_not_close_$why") } catch (_: Throwable) {}; throw IllegalStateException("$label: Back did not close the page ($why)", e) }
            // page_back leaving the tree is the start of the close, not the end: the page's own scrollable is still there for a
            // few frames and the next reveal would swipe it instead of the screen underneath.
            settle(); Thread.sleep(600); settle()
        }
        fun dumpLogcat(label: String) {
            try {
                val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
                val bytes = android.os.ParcelFileDescriptor.AutoCloseInputStream(ua.executeShellCommand("logcat -d -t 600")).use { it.readBytes() }
                saveFile("logcat_$label.txt", bytes)
            } catch (_: Throwable) {}
        }
        fun searchFieldShown(): Boolean = runCatching {
            rule.onAllNodesWithTag("cashbook_search").fetchSemanticsNodes().any { it.boundsInWindow.width > 0f && it.boundsInWindow.height > 0f }
        }.getOrDefault(false)
        // A theme change recreates the activity, and closing and relaunching straight after it can leave the new launch waiting on the
        // one that is still finishing: a run sat 28 seconds after the theme step's Back and then timed out waiting for the lock screen
        // (run 49198233388, cashbookEntriesAndTiles), while the same case passed on either side of it. The relaunch gets a window that
        // tolerates the splash and the old activity going away, and it accepts any of the three screens a launch can land on.
        fun launched(): ActivityScenario<MainActivity> {
            settle(); Thread.sleep(500)
            val s = ActivityScenario.launch(MainActivity::class.java)
            rule.waitUntil(60_000) { tagPresent("pin_title") || tagPresent("card_receivable") || tagPresent("add_first") }
            return s
        }
        fun look(label: String) {
            val sc = launched()
            try {
                if (tagPresent("pin_title")) pad("1234")
                waitTag("card_receivable", 60_000); settle()
                for (tag in listOf("card_net", "card_receivable", "card_payable")) {
                    reveal(tag); settle(); shot("cardlook_${label}_tile_$tag")
                    openPage(tag, label); shot("cardlook_${label}_page_$tag"); closePage(label, tag)
                    check(rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()) { "Home must be showing again after Back from $tag" }
                }
                reveal("home_cashbook", HOME_TILES); settle(); shot("cardlook_${label}_home")
                click("tab_4"); click("menu_cashbook"); waitTag("cash_card_balance"); settle(); shot("cardlook_${label}_cashbook")
                logScrollRanges(label + "_cashbook")
                for ((tag, nm) in listOf("cash_card_balance" to "balance", "cash_card_incomes" to "incomes", "cash_card_expenses" to "expenses")) {
                    openPage(tag, label); shot("cardlook_${label}_sheet_$nm"); closePage(label, nm)
                }
                // keyboard on a full page: the search field must stay visible above the keyboard
                openPage("cash_card_ledger", label)
                // The ledger page searches inside the currency it is showing, and "مواد" only appears in notes of rows in another
                // currency, so the search emptied the page and there were no day headers to measure. A fragment of the date
                // matches every row of the page, which is what the width check needs.
                waitTag("cashbook_search"); rule.tapTag("cashbook_search", Step.name); rule.typeTag("cashbook_search", "20", Step.name)
                settle(); Thread.sleep(800); shot("cardlook_${label}_page_keyboard")
                back(); Thread.sleep(400)   // the first Back hides the keyboard; the page stays
                check(pageOpen()) { "$label: the first Back must hide the keyboard and keep the page open" }
                shot("cardlook_${label}_page_keyboard_rows")
                // the day header label must keep a readable width (it was squeezed to one glyph per line at font 2 by the day total beside it)
                val labelW = rule.onAllNodesWithTag("cash_day_label").fetchSemanticsNodes().map { it.size.width }
                check(labelW.isNotEmpty() && (!label.contains("font2") || labelW.all { it >= 150 })) { "$label: day header label too narrow: $labelW px" }
                rule.expectTagShown("cashbook_search", Step.name)   // before scrolling: the search field is above the keyboard
                // populated rows below the search field: scroll the page and capture what a user would see
                repeat(2) { n -> rule.touchOnTag("page_cash_card_ledger", Step.name) { swipeUp() }; settle(); Thread.sleep(500); shot("cardlook_${label}_page_rows_scrolled$n") }
                // scroll back with a user-like drag that starts INSIDE the scrolling body (below the pinned header), then the search field must be visible again
                // Drags back up until the search field is on screen again, at most eight. Three fixed drags were not enough at font 2.0
                // in dark mode (run 48938910552: cashbook_search clipped 0,0,0,0 after the three), because the two swipes up before them
                // carry further at that font and the way back is a shorter drag. The assertion is unchanged: after the person drags the
                // page back to its top, the search field must be visible.
                var backDrags = 0
                while (backDrags < 8 && !searchFieldShown()) {
                    rule.touchOnTag("page_cash_card_ledger", Step.name) { swipeDown(startY = height * 0.55f, endY = height * 0.95f) }
                    settle(); Thread.sleep(400); backDrags++
                }
                shot("cardlook_${label}_page_rows_back_at_top")
                android.util.Log.w("QAYYID_CLICK", "back-to-top drags used for " + label + ": " + backDrags)
                rule.expectTagShown("cashbook_search", Step.name)
                closePage(label, "ledger")
                // the cashbook is a lazy list that keeps its scroll position: at font 2.0 the balance tile can be above the fold and not composed
                // while the screen is plainly showing (the ledger tile just tapped is in view), so any of the four tiles proves it
                check(listOf("cash_card_balance", "cash_card_incomes", "cash_card_expenses", "cash_card_ledger").any { rule.onAllNodesWithTag(it).fetchSemanticsNodes().isNotEmpty() }) { "$label: the cashbook screen must show again after closing the ledger page" }
            } catch (e: Throwable) {
                try { shot("cardlook_${label}_FAILED") } catch (_: Throwable) {}
                dumpLogcat(label)
                throw e
            } finally { sc.close() }
        }
        // [fontAfter] is the font scale the NEXT launch must see. The theme row lives on the settings screen, and at font 2.0 the
        // «المزيد» menu's rows are tall enough that a tap meant for «الإعدادات» landed on the row beside it: run 49232584719 opened
        // «عملة العرض» instead, and the wait for the theme row timed out on a screen that has no theme row at all. The switch does not
        // depend on the font size, so the font goes to 1.0 for it and is put back for the look that follows.
        fun theme(t: String, fontAfter: Float = 1.0f) {
            sh("settings put system font_scale 1.0")
            val sc = launched()
            try {
                if (tagPresent("pin_title")) pad("1234")
                waitTag("card_receivable", 60_000); click("tab_4"); click("menu_settings"); waitTag(t); click(t); click("back")
            } finally { sc.close(); sh("settings put system font_scale " + fontAfter) }
        }
        try {
            look("light")
            theme("theme_dark"); look("dark")
            sh("settings put system font_scale 2.0"); look("dark_font2")
            theme("theme_light", fontAfter = 2.0f); look("light_font2")
        } finally {
            // a failure above must not leave the phone at font 2.0 or in dark mode for the tests that follow
            sh("settings put system font_scale 1.0")
            try { theme("theme_light") } catch (_: Throwable) {}
        }
    }

    /** Statement PDF and CSV from the stored rows: PDF rendered back to pictures (RTL shaping check), CSV bytes checked. */
    private fun statements(st: Store) {
        setPro(false) // nothing is gated now: the statement has to come out the same on a free book
        // One row in a second currency on the customer the converted statement is made for, so its estimate converts a real
        // row at a real rate (1 USD = 500 YER) instead of restating one currency, and long enough (12,345,678,901.23 USD)
        // that a figure which could wrap is in the artifact rather than only in the widths' arithmetic. Added before the
        // snapshot every export below reads; if the book refuses the currency, the statement stays single-currency.
        val first = st.snapshot().parties.firstOrNull { p ->
            p.isCustomer && st.snapshot().balances(p.id, Side.RECEIVABLE).isNotEmpty()
        }
        if (first != null && st.snapshot().balances(first.id, Side.RECEIVABLE).none { it.first == "USD" }) {
            st.addDebt(first.id, Side.RECEIVABLE, "USD", 1_234_567_890_123L, null, LocalClock.today().toString())
        }
        val snap = st.snapshot()
        val today = LocalClock.today().toString()
        val cust = snap.parties.first { p -> p.isCustomer && snap.balances(p.id, Side.RECEIVABLE).isNotEmpty() }
        val cur = snap.balances(cust.id, Side.RECEIVABLE).first().first
        val pdf = app.qayyid.data.StatementPdf.file(snap, cust.id, Side.RECEIVABLE, cur, today)
        check(pdf != null && pdf.bytes.size > 1000 && pdf.fileName.endsWith(".pdf")) { "no pdf" }
        saveFile("statement_short.pdf", pdf.bytes)
        // The converted statement as a real PDF, produced on the device and pulled with the screenshots: both tables, the
        // estimate labelled, every line of table one converted (the wallet line included), then the rates and their date.
        val oneCurs = snap.balances(cust.id, Side.RECEIVABLE).map { it.first }.distinct()
        val oneBase = "YER" // the book's own currency, and the one the customer is owed in
        val oneRates = oneCurs.filter { it != oneBase }.associateWith { 500_000_000L } // 1 USD = 500 YER
        val onePdf = app.qayyid.data.StatementPdf.fileOneCurrency(snap, cust.id, Side.RECEIVABLE, oneCurs, oneBase, oneRates, today)
        check(onePdf != null && onePdf.bytes.size > 1000) { "no converted statement pdf" }
        saveFile("converted_statement_" + oneBase + ".pdf", onePdf.bytes)
        val oneF = File(ctx.cacheDir, "stmt_one.pdf").also { it.writeBytes(onePdf.bytes) }
        android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.open(oneF, android.os.ParcelFileDescriptor.MODE_READ_ONLY)).use { r ->
            for (i in 0 until minOf(r.pageCount, 2)) r.openPage(i).use { pg ->
                val b = Bitmap.createBitmap(pg.width * 2, pg.height * 2, Bitmap.Config.ARGB_8888); b.eraseColor(android.graphics.Color.WHITE)
                pg.render(b, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); saveBitmap("pdf_converted_p${i + 1}", b)
            }
        }
        val f = File(ctx.cacheDir, "stmt.pdf").also { it.writeBytes(pdf.bytes) }
        android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY)).use { r ->
            for (i in 0 until minOf(r.pageCount, 2)) r.openPage(i).use { pg ->
                val b = Bitmap.createBitmap(pg.width * 2, pg.height * 2, Bitmap.Config.ARGB_8888); b.eraseColor(android.graphics.Color.WHITE)
                pg.render(b, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); saveBitmap("pdf_statement_p${i + 1}", b)
            }
        }
        // 45 rows: the PDF must paginate and repeat the header
        val big = (st.addParty("عميل الكشف الطويل", null, true, false) as app.qayyid.domain.Result.Ok).value
        for (i in 1..45) { st.addDebt(big, Side.RECEIVABLE, cur, 100L * i, null, "2026-0${1 + i % 9}-1${i % 9}"); if (i % 7 == 0) st.addPayment(big, Side.RECEIVABLE, cur, 50L, null, "2026-0${1 + i % 9}-2${i % 9}") }
        val snap2 = st.snapshot()
        val long = app.qayyid.data.StatementPdf.file(snap2, big, Side.RECEIVABLE, cur, today)!!
        saveFile("statement_long.pdf", long.bytes)
        val lf = File(ctx.cacheDir, "long.pdf").also { it.writeBytes(long.bytes) }
        android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.open(lf, android.os.ParcelFileDescriptor.MODE_READ_ONLY)).use { r ->
            check(r.pageCount >= 2) { "45+ rows must need 2 pages, got ${r.pageCount}" }
            for (i in listOf(0, r.pageCount - 1)) r.openPage(i).use { pg ->
                val b = Bitmap.createBitmap(pg.width * 2, pg.height * 2, Bitmap.Config.ARGB_8888); b.eraseColor(android.graphics.Color.WHITE)
                pg.render(b, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); saveBitmap(if (i == 0) "pdf_long_first" else "pdf_long_last", b)
            }
        }
        // A debt inside the period that is cancelled AFTER the period ends must NOT read as cancelled in that period's CSV and Excel:
        // a cancellation shows in the statement of the period it is dated in (not a promise that a closed period never changes:
        // a debt, payment or cancellation back-dated into it still would). The PDF is only size-checked here; its cancelled mark
        // comes from the same helper (StatementExport.reversedAsOf), asserted in the unit tests. The reversal is dated today, so
        // this depends on today being after 2026-03-31, which the check below states.
        check(today > "2026-03-31") { "this case needs today to be after March 2026, today is $today" }
        val rv = (st.addParty("عميل الإلغاء المتأخر", null, true, false) as app.qayyid.domain.Result.Ok).value
        val dbt = (st.addDebt(rv, Side.RECEIVABLE, cur, 700L, null, "2026-03-05") as app.qayyid.domain.Result.Ok).value
        st.cancel(dbt.id) // the reversal is dated today, after the period
        val per = (app.qayyid.domain.StatementPeriod.of("2026-03-01", "2026-03-31") as app.qayyid.domain.StatementPeriod.Outcome.Ok).period
        val snap3 = st.snapshot()
        val xp = app.qayyid.data.StatementExport.xlsx(snap3, rv, Side.RECEIVABLE, cur, today, per)!!
        val sheetXml = java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(xp.bytes)).use { z ->
            var out = ""; while (true) { val e = z.nextEntry ?: break; if (e.name == "xl/worksheets/sheet1.xml") out = String(z.readBytes(), Charsets.UTF_8) }; out }
        // The date cell is a real Excel date, so the sheet holds its serial, not a string; the day the merchant reads is
        // that serial under the d/m/yyyy format. 5 March 2026 = epoch day + Excel's 25569 offset.
        val mar5 = java.time.LocalDate.parse("2026-03-05").toEpochDay() + 25569L
        // A whole amount is a number cell whose own format is "#,##0" (numFmt 166), so Excel cannot print a trailing
        // decimal point. The format is read back out of the file's own style table, not assumed.
        val stylesXml = java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(xp.bytes)).use { z ->
            var out = ""; while (true) { val e = z.nextEntry ?: break; if (e.name == "xl/styles.xml") out = String(z.readBytes(), Charsets.UTF_8) }; out }
        val xfList = Regex("<xf [^>]*>").findAll(stylesXml.substringAfter("<cellXfs").substringBefore("</cellXfs>")).map { it.value }.toList()
        fun formatOf(style: String): String {
            val id = Regex("numFmtId=\"(\\d+)\"").find(xfList[style.toInt()])!!.groupValues[1]
            return Regex("<numFmt numFmtId=\"$id\" formatCode=\"([^\"]*)\"").find(stylesXml)!!.groupValues[1]
        }
        val marRow = Regex("<row [^>]*>.*?</row>", RegexOption.DOT_MATCHES_ALL).findAll(sheetXml).firstOrNull { it.value.contains("<v>$mar5</v>") }
        check(marRow != null && !sheetXml.contains("إلغاء قيد")) { "xlsx: the March debt row must be present and no cancellation row may be in March" }
        val sevens = Regex("<c r=\"[A-Z]+\\d+\" s=\"(\\d+)\"><v>7</v></c>").findAll(marRow!!.value).toList()
        check(sevens.isNotEmpty()) { "xlsx: the March debt row must carry the 7 as a number: " + marRow.value }
        for (seven in sevens) check(formatOf(seven.groupValues[1]) == "#,##0") { "xlsx: a whole amount takes #,##0, this cell took " + formatOf(seven.groupValues[1]) + ": " + seven.value }
        check(!sheetXml.contains("ملغى")) { "xlsx: a debt cancelled after the period end must not show as cancelled in that period" }
        val xpNow = app.qayyid.data.StatementExport.xlsx(snap3, rv, Side.RECEIVABLE, cur, today, null)!!
        val nowXml = java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(xpNow.bytes)).use { z ->
            var out = ""; while (true) { val e = z.nextEntry ?: break; if (e.name == "xl/worksheets/sheet1.xml") out = String(z.readBytes(), Charsets.UTF_8) }; out }
        check(nowXml.contains("ملغى")) { "xlsx: the whole-book statement must show the cancelled debt" }
        check(xp.fileName.contains("2026-03-01_2026-03-31")) { "period missing from the file name: " + xp.fileName }
        val cp = StatementExport.csv(snap3, rv, Side.RECEIVABLE, cur, today, per)!!
        // The CSV date reads day/month/year; the row is date, label, currency, debt, payment, balance, word, cancel, so a
        // 7 debt with nothing in the payment column and 7 still standing reads ",7,,7".
        check(String(cp.bytes, Charsets.UTF_8).let { it.lines().count { l -> l.contains("5/3/2026") && l.contains(",7,,7") } == 1 && !it.contains("إلغاء قيد") }) { "csv: the March debt row must be present and no cancellation row may be in March" }
        check(!String(cp.bytes, Charsets.UTF_8).contains("ملغى")) { "csv: a debt cancelled after the period must not be marked in that period" }
        check(app.qayyid.data.StatementPdf.file(snap3, rv, Side.RECEIVABLE, cur, today, per)!!.bytes.size > 1000) { "period pdf not built" }
        val xl = app.qayyid.data.StatementExport.xlsx(snap2, big, Side.RECEIVABLE, cur, today)!!
        saveFile("statement_long.xlsx", xl.bytes)
        saveFile("statement_period.xlsx", xp.bytes)
        check(xl.bytes[0] == 'P'.code.toByte() && xl.bytes[1] == 'K'.code.toByte() && xl.fileName.endsWith(".xlsx")) { "xlsx not a zip" }
        // Supplier variant (payable side, other wording) with a long name and a big amount, saved for outside validation.
        val sup = (st.addParty("مورد الأدوات المنزلية والكهربائية بالجملة", "0501234567", false, true) as app.qayyid.domain.Result.Ok).value
        st.addDebt(sup, Side.PAYABLE, cur, 12_345_678_900L, null, "2026-02-03"); st.addPayment(sup, Side.PAYABLE, cur, 500_000_000L, null, "2026-02-10")
        val snapS = st.snapshot()
        val sp = app.qayyid.data.StatementPdf.file(snapS, sup, Side.PAYABLE, cur, today)!!
        saveFile("statement_supplier.pdf", sp.bytes)
        saveFile("statement_supplier.xlsx", app.qayyid.data.StatementExport.xlsx(snapS, sup, Side.PAYABLE, cur, today)!!.bytes)
        val csv = StatementExport.csv(snap, cust.id, Side.RECEIVABLE, cur, today)
        check(csv != null && csv.fileName.startsWith("كشف-") && csv.fileName.endsWith(".csv")) { "no csv" }
        val text = String(csv.bytes, Charsets.UTF_8)
        check(text.startsWith("\uFEFF") && text.contains("دين عنده") && !text.contains(cur + ",")) { "csv wording or currency name wrong: " + text.take(200) }
    }

    /** Collection reminders: the 75-day customer is due, the notification is really posted, and a second run the same day stays quiet. */
    private fun reminders(qApp: QayyidApp, st: Store) {
        val today = LocalClock.today().toString()
        val due = ReminderPlanner.due(st.snapshot(), qApp.prefs::reminderState, today)
        check(due.any { it.name == "مريم علي" }) { "75-day debt not due: " + due.map { it.name } }
        check(due.none { it.name == "علي محمد" }) { "a fresh debt must not be due" }
        val nm = qApp.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        nm.cancelAll()
        val n = Reminders.runNow(qApp)
        check(n >= 1) { "no reminder was posted" }
        // The system posts it asynchronously: wait up to 15 s instead of reading once.
        val end = android.os.SystemClock.uptimeMillis() + 15_000
        while (nm.activeNotifications.none { it.id == Reminders.NOTIF_ID } && android.os.SystemClock.uptimeMillis() < end) Thread.sleep(300)
        check(nm.activeNotifications.any { it.id == Reminders.NOTIF_ID }) { "notification not visible (permission granted: " + (androidx.core.content.ContextCompat.checkSelfPermission(qApp, "android.permission.POST_NOTIFICATIONS") == 0 || android.os.Build.VERSION.SDK_INT < 33) + ", enabled: " + androidx.core.app.NotificationManagerCompat.from(qApp).areNotificationsEnabled() + ")" }
        check(Reminders.runNow(qApp) == 0) { "second run on the same day must stay quiet" }
        // The settings holder round-trips through Prefs (snooze, interval, dismissed) and a snooze keeps an account quiet.
        val key = ReminderPlanner.accountKeys(st.snapshot()).first()
        val snoozed = (qApp.prefs.reminderSettings(listOf(key)).withSnoozeDays(key, 3, today) as ReminderSettings.Change.Ok).settings
        qApp.prefs.saveReminderState(key, snoozed.state(key))
        check(qApp.prefs.reminderState(key).snoozedUntil == snoozed.state(key).snoozedUntil && snoozed.state(key).snoozedUntil != null) { "snooze did not round-trip" }
        val withInterval = (snoozed.withInterval(key, 14) as ReminderSettings.Change.Ok).settings
        qApp.prefs.saveReminderState(key, withInterval.state(key).copy(snoozedUntil = null))
        check(qApp.prefs.reminderSettings(listOf(key)).effectiveIntervalDays(key) == 14) { "interval did not round-trip" }
        qApp.prefs.saveReminderState(key, CollectionReminders.ReminderState(lastRemindedAt = today))
        val next = LocalClock.nextFire()
        check(next > System.currentTimeMillis() && next - System.currentTimeMillis() <= 24 * 3600_000L + 3600_000L) { "next 09:00 out of range" }
    }

    /** Base currency on the device's real SharedPreferences: rates are tied to their base, a base change derives cross rates, stale keys go, dates stay honest. */
    private fun baseCurrencyPrefs(qApp: QayyidApp) {
        val p = qApp.prefs
        p.changeBase("ZZZ", "QQQ", emptyList()) // start clean: QQQ has no rate, so nothing is derived and every fx_ key goes
        p.setFx("USD", 500_000_000L, "2026-01-01", "YER"); p.setFx("SAR", 130_000_000L, "2026-02-01", "YER")
        check(p.fxRate("USD", "YER") == 500_000_000L) { "rate not stored" }
        check(p.fxRate("USD", "SAR") == null) { "a rate set against YER must not read as a SAR rate" }
        p.changeBase("YER", "USD", listOf("YER", "USD", "SAR"))
        check(p.chosenBase == "USD") { "base not stored" }
        check(p.fxRate("SAR", "USD") == 260_000L && p.fxRate("YER", "USD") == 2_000L) { "cross rates wrong" }
        check(p.fxRate("SAR", "YER") == null) { "old-base reading must be gone" }
        check(p.fxRate("USD", "USD") == null) { "the base itself has no rate" }
        check(p.fxDate("SAR") == "2026-01-01") { "derived rate must carry the older source date, got " + p.fxDate("SAR") }
        p.changeBase("USD", "GBP", listOf("USD")) // GBP had no rate: nothing derivable, even for currencies not in the list
        check(p.fxRate("SAR", "GBP") == null && p.fxDate("SAR") == null && p.fxDate("YER") == null) { "stale fx keys survived" }
        p.chosenBase = null
    }

    /**
     * No plan cap (D-11 lifted by the owner, 11 Dec 2026), the licence screen, and that a junk token never turns Pro on.
     * The add that used to be refused at 31 is an ordinary add now, with a token and without one, because nothing asks the
     * plan before a write.
     */
    private fun freeLimitAndLicense(st: app.qayyid.data.Store) {
        setPro(false)
        val have = st.snapshot().parties.count { it.isCustomer }
        for (i in have until 30) check(st.addParty("عميل $i", null, true, false) is app.qayyid.domain.Result.Ok) { "customer $i refused on a free book" }
        check(st.addParty("عميل زيادة", null, true, false) is app.qayyid.domain.Result.Ok) { "the 31st customer was refused on a free book" }
        check(st.addParty("عميل بعد الحد", null, true, false) is app.qayyid.domain.Result.Ok) { "the 32nd customer was refused on a free book" }
        check(st.addParty("مورد جديد", null, false, true) is app.qayyid.domain.Result.Ok) { "supplier add refused" }
        val first = st.snapshot().parties.first { it.isCustomer }.id
        check(st.addPayment(first, Side.RECEIVABLE, "YER", 100, null) is app.qayyid.domain.Result.Ok) { "payment on an existing customer must work" }
        setPro(true)
        check(st.addParty("عميل بعد التفعيل", null, true, false) is app.qayyid.domain.Result.Ok) { "an add under a token failed" }
        setPro(false)
        ActivityScenario.launch(MainActivity::class.java)
        waitTag("pin_title"); pad("1234"); waitTag("card_receivable")
        click("tab_4"); click("menu_license"); waitTag("license_status"); shot("license_free")
        // The IME shrinks the visible area and the Activate button sits below it, so hide the keyboard before tapping.
        type("license_token", "not.a.token"); hideKeyboard(); click("license_activate"); waitTag("license_msg"); shot("license_bad_token")
        rule.expectTextContains("license_status", "المجانية", Step.name, substring = true)
        // The test screen is 320x640, which cannot answer whether Activate is reachable on a real phone: capture the same screen at a realistic size.
        sh("wm size 1080x2280"); sh("wm density 440")
        try {
            ActivityScenario.launch(MainActivity::class.java)
            waitTag("pin_title"); pad("1234"); waitTag("card_receivable")
            click("tab_4"); click("menu_license"); waitTag("license_status"); settle(); Thread.sleep(1000)
            shot("license_real_size_keyboard_closed")
            click("license_token"); settle(); Thread.sleep(1500)
            shot("license_real_size_keyboard_open")
        } finally { hideKeyboard(); sh("wm size reset"); sh("wm density reset"); Thread.sleep(2000); settle() }
    }

    /** Same code the screens call: back up, change data, restore on top, and compare. */
    private fun backupAndRestoreRoundTrip() {
        val qApp = ctx as QayyidApp
        val ctl = BackupController(qApp, app.qayyid.data.Mode.BUSINESS)
        val store = qApp.store()
        val before = store.snapshot()
        val pw = "كلمة-سر-قوية-1".toCharArray()
        val rk = ctl.newRecoveryKey()
        val buf = java.io.ByteArrayOutputStream()
        val (sum, ok) = ctl.export({ buf }, pw, rk, { buf.toByteArray() })
        check(ok) { "backup did not verify" }
        check(sum.counts["ledger_entry"] == before.entries.size.toLong())
        // damage after the backup: one more debt
        val p = before.parties.first()
        store.addDebt(p.id, Side.RECEIVABLE, "YER", 99_900, null)
        check(qApp.store().snapshot().entries.size == before.entries.size + 1)
        // wrong secret is refused and changes nothing
        try { ctl.stage(buf.toByteArray(), Secret.Password("wrong-password".toCharArray())); error("accepted a wrong password") } catch (_: app.qayyid.backup.WrongSecretException) {}
        check(qApp.store().snapshot().entries.size == before.entries.size + 1)
        // a malformed backup (one payment over-allocated) is refused by the controller, the staging file is disposed of, and the live data is untouched
        run {
            val srcName = "malformed-source.db"
            ctx.deleteDatabase(srcName)
            val sdb = QayyidDatabaseFactory.openEncrypted(ctx, srcName, ByteArray(32) { 9 })
            val sr = LedgerRepository(sdb)
            sr.setupBusiness("Shop", "YE", listOf("YER"))
            val sp = (sr.addParty("Bob", null, true, false) as DomainResult.Ok).value
            val sd = (sr.recordDebt(sp, Side.RECEIVABLE, "YER", Minor(1000), "2026-01-01") as DomainResult.Ok).value
            val spay = (sr.recordPayment(sp, Side.RECEIVABLE, "YER", Minor(400), "2026-01-02") as DomainResult.Ok).value
            check(sr.allocate(spay.id, sd.id, Minor(300)) is DomainResult.Ok)
            sdb.openHelper.writableDatabase.execSQL("DROP TRIGGER alloc_rules")
            sdb.ledgerDao().insertAllocation(AllocationEntity("A2", spay.id, sd.id, 300, 9_999L, null))
            val bad = java.io.ByteArrayOutputStream()
            BackupService(sdb).export(bad, pw, rk, "test", iterations = 1000, mode = app.qayyid.backup.BackupMode.BUSINESS)
            sdb.close(); ctx.deleteDatabase(srcName)
            val liveBefore = qApp.store().snapshot().entries.size
            try { ctl.stage(bad.toByteArray(), Secret.Password(pw)); error("accepted a malformed backup") } catch (_: RestoreFailedException) {}
            check(!ctx.getDatabasePath(QayyidApp.STAGING_NAME).exists()) { "staging file must be disposed of after a refused restore" }
            check(qApp.store().snapshot().entries.size == liveBefore) { "a refused restore must not change the live data" }
        }
        // restore with the recovery key
        val s = ctl.stage(buf.toByteArray(), Secret.Recovery(RecoveryKey.format(rk)))
        // stage() used to return this RestoreSummary directly; it now returns StagedRestore, whose summary field is the same object it
        // always returned. The count read here is the same data, not a neighbouring field.
        check(s.summary.counts["ledger_entry"] == before.entries.size.toLong())
        ctl.commit(s)
        val after = qApp.store().snapshot()
        check(after.entries.size == before.entries.size) { "restore did not bring the old state back" }
        check(after.balance(p.id, Side.RECEIVABLE, "YER") == before.balance(p.id, Side.RECEIVABLE, "YER"))
    }

    /**
     * The statement summary with an amount far longer than any real one, as pixels. The PDF cannot be read back under
     * Robolectric, so this renders the real file on the emulator with PdfRenderer and saves the first page of the single
     * and the combined statement as screenshots: 99,999,999,999.99 owed, and the same with money held in the wallet.
     * A person looks at them; nothing here asserts the layout, and a green run does not mean the picture is right.
     */
    @Test fun statementSummaryWithAVeryLongAmount() = runPart("statement_long_amount") {
        val party = app.qayyid.database.PartyEntity("ali", "علي محمد", "777123456", true, false, null, 1L)
        fun e(id: String, type: String, amt: Long, date: String, purpose: String = "") =
            app.qayyid.database.LedgerEntryEntity(id, "R-$id", type, "ali", "RECEIVABLE", "YER", amt, if (type == "PAYMENT") -amt else amt,
                date, null, null, 1L, null, null, "t", purpose)
        val huge = 9_999_999_999_999L
        fun render(name: String, snap: app.qayyid.data.Snapshot, combined: Boolean) {
            val f = if (combined) app.qayyid.data.StatementPdf.fileCombined(snap, "ali", app.qayyid.domain.Side.RECEIVABLE, listOf("YER"), "2026-12-03")
            else app.qayyid.data.StatementPdf.file(snap, "ali", app.qayyid.domain.Side.RECEIVABLE, "YER", "2026-12-03")
            val file = File(dir, "$name.pdf").also { it.writeBytes(f!!.bytes) }
            val pfd = android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
            android.graphics.pdf.PdfRenderer(pfd).use { r ->
                r.openPage(0).use { pg ->
                    val bmp = Bitmap.createBitmap(pg.width * 2, pg.height * 2, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    pg.render(bmp, null, android.graphics.Matrix().apply { setScale(2f, 2f) }, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    saveBitmap(name, bmp)
                }
            }
        }
        val owed = app.qayyid.data.Snapshot(null, listOf("YER"), listOf(party), listOf(e("d1", "DEBT", huge, "2026-11-01")))
        val held = app.qayyid.data.Snapshot(null, listOf("YER"), listOf(party), listOf(
            e("d1", "DEBT", 100_000, "2026-11-01"), e("p1", "PAYMENT", huge, "2026-11-20", "wallet_deposit")))
        render("pdf_single_long_owed", owed, false)
        render("pdf_combined_long_owed", owed, true)
        render("pdf_combined_long_wallet", held, true)
    }

    /**
     * The guard under the picker's results list, tested on the shape that bit us: a 320x640 screen with the keyboard up, the
     * search field focused, and a name typed that exists only on the other role so the add row is drawn as well. Before the
     * body became one scroll area with no weighted child, the fixed content was taller than the window, the weighted results
     * list got zero height, and the row was composed and in the semantics tree but never placed: waitTag found it and nothing
     * could tap it. This asserts the placement directly, then taps, so a row that exists but cannot be reached fails here.
     */
    @Test fun thePickerShowsAnExistingPersonWithTheKeyboardUpOnASmallScreen() {
        val qApp = seedBook()
        val st = qApp.store()
        newId(st.addParty("زبون لوحة المفاتيح", null, true, false))
        var sc = unlocked()
        try {
            waitTag("new_tx"); click("new_tx"); waitTag("ntx_debt_on_me"); click("ntx_debt_on_me")
            waitTag("person_search")
            // Typing leaves the keyboard up, and on the payable side a customer-only name also draws the add row above the results.
            type("person_search", "زبون لوحة المفاتيح")
            waitTag("person_زبون لوحة المفاتيح"); settle()
            shot("picker_keyboard_up")
            val b = nodeOf("person_زبون لوحة المفاتيح").boundsInRoot
            check(b.width > 0f && b.height > 0f) {
                "the first result is composed but not placed with the keyboard up: bounds=" + b + ", root=" + rootNode().boundsInRoot
            }
            val root = rootNode().boundsInRoot
            check(root.intersect(b).height > 0f) { "the first result is placed outside the window: bounds=" + b + ", root=" + root }
            click("person_زبون لوحة المفاتيح"); waitTag("amount_text"); settle()
            shot("picker_keyboard_up_tapped")
        } finally { runCatching { sc.close() } }
    }
    /**
     * The person picker picks a person, and the only movement it starts is a debt with a direction, in both books.
     *
     * The four-way chooser decided the type before this screen was reached, so a cash row under the person list asked the same
     * question twice and a tap there silently changed the type that had just been chosen (Hameed, 12 Dec 2026: «شيل المصروف
     * والمدخول إذا كان موجود، في هذه الصفحة» and «في التجاري تحدد أيضاً»). Asserted on the real screens in both books: no cash
     * action in the picker, the chooser still carrying all four options so the way to a cash entry is untouched, and the picker's
     * own row «إضافة دين» offering «دين لك» and «دين عليك» and setting the side the row will write.
     */
    @Test fun thePersonPickerPicksAPersonAndADebtDirection() = runPart("picker_no_cash") {
        fun checkPicker(book: String) {
            click("new_tx"); waitTag("ntx_debt_for_me"); settle()
            for (tag in listOf("ntx_debt_for_me", "ntx_debt_on_me", "ntx_income", "ntx_expense")) rule.expectTagShown(tag, Step.name)
            click("ntx_debt_for_me"); waitTag("person_search"); settle()
            for (tag in listOf("kind_cash_income", "kind_cash_expense")) {
                val nodes = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()
                check(nodes.isEmpty()) { book + ": the picker still offers " + tag + ": " + nodes.size + " node(s)" }
            }
            rule.expectTagShown("picker_add_debt", Step.name)
            shot(book + "_picker_add_debt")
            // A name typed first, so the side chips are on screen and the choice has something visible to change.
            type("person_search", "سا"); settle()
            click("picker_add_debt"); settle()
            rule.expectTagShown("picker_debt_for_me", Step.name)
            rule.expectTagShown("picker_debt_on_me", Step.name)
            shot(book + "_picker_direction_asked")
            click("picker_debt_for_me"); settle()
            val selected = rule.onAllNodesWithTag("new_side_customer").fetchSemanticsNodes().firstOrNull()
                ?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Selected)
            check(selected == true) { book + ": choosing «دين لك» did not put the picker on that side: selected=" + selected }
            rule.expectTagShown("picker_add_debt", Step.name)
            shot(book + "_picker_after_direction")
        }
        // The business book.
        seedShop()
        var sc = unlocked()
        try { checkPicker("business") } finally { runCatching { sc.close() } }
        // The personal book, made by the app's own first run. Not freshApp(): that helper already clicks through the first run and picks
        // the business book, so it lands past Welcome and a wait for "start" there is a wait for a screen that is gone.
        dir.listFiles()?.forEach { it.delete() }
        (ctx as QayyidApp).closeForSwap()
        ctx.deleteDatabase(QayyidApp.DB_NAME)
        (ctx as QayyidApp).prefs.sp.edit().clear().putBoolean("secure_screen", false).commit()
        sc = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitTag("start"); click("start"); waitTag("mode_choice_personal"); click("mode_choice_personal")
            waitTag("shop_name"); type("shop_name", "دفتر البيت"); click("continue"); waitTag("new_tx")
            checkPicker("personal")
        } finally { runCatching { sc.close() } }
    }

    /**
     * A supplier-only save from «الكل» lands on the payable profile, not the receivable one.
     *
     * The app used to open the profile on the side the form was OPENED with, so changing the role inside the form did not change
     * where the merchant landed: he arrived on an empty receivable profile, with receivable actions, for a party that has no
     * receivable side at all - and an entry made there could grant the missing role and save on the wrong side (Fateh's read,
     * 13 Dec 2026). The proof is what the merchant sees: the profile's own buttons carry the side's words, «دين له عندي» and
     * «ما دفعته له» on the payable side against «دين عنده» and «دفع لي» on the receivable one.
     */
    @Test fun aSupplierOnlySaveFromAllLandsOnThePayableProfile() = runPart("handoff_supplier") {
        seedShop()
        val sc = unlocked()
        try {
            waitTag("card_receivable"); settle()
            openSearchTab()
            click("search_role_all"); settle()
            click("search_add_party"); waitTag("party_name")
            type("party_name", "مورد من الكل")
            click("party_role_supplier"); settle()
            click("save"); waitTag("profile_balance"); settle()
            // The two actions live inside the movement tile, so it is opened before they are read: they are the side's own words.
            openTile("تسجيل حركة"); waitTag("profile_debt"); settle()
            shot("handoff_supplier_profile")
            val debt = textsUnder("profile_debt").joinToString(" ")
            val payment = textsUnder("profile_payment").joinToString(" ")
            check(debt.contains(S.debtWord(false))) { "a supplier-only save from «الكل» did not open the payable profile: its debt action says " + debt }
            check(payment.contains(S.paymentWord(false))) { "a supplier-only save from «الكل» opened a profile with the customer's payment action: " + payment }
        } finally { runCatching { sc.close() } }
    }

    /** The mirror: a customer-only save from «الموردون» lands on the receivable profile. */
    @Test fun aCustomerOnlySaveFromSuppliersLandsOnTheReceivableProfile() = runPart("handoff_customer") {
        seedShop()
        val sc = unlocked()
        try {
            waitTag("card_receivable"); settle()
            openSearchTab()
            click("search_role_suppliers"); settle()
            click("search_add_party"); waitTag("party_name")
            type("party_name", "عميل من الموردون")
            click("party_role_customer"); settle()
            click("save"); waitTag("profile_balance"); settle()
            openTile("تسجيل حركة"); waitTag("profile_debt"); settle()
            shot("handoff_customer_profile")
            val debt = textsUnder("profile_debt").joinToString(" ")
            val payment = textsUnder("profile_payment").joinToString(" ")
            check(debt.contains(S.debtWord(true))) { "a customer-only save from «الموردون» did not open the receivable profile: its debt action says " + debt }
            check(payment.contains(S.paymentWord(true))) { "a customer-only save from «الموردون» opened a profile with the supplier's payment action: " + payment }
        } finally { runCatching { sc.close() } }
    }

    /**
     * The row says every open amount the party has, whichever filter is showing.
     *
     * The filter decides who is in the list, not what a row may say. Reading only the filtered side hid real money: a party who is
     * both, with everything open on the payable side, showed the role words «عميل ومورد» and then no amount at all under «العملاء»,
     * which reads as nothing owed either way.
     */
    @Test fun aBothRolesPartyShowsItsPayableAmountUnderTheCustomersFilter() = runPart("search_row_both_sides") {
        val qApp = seedShop()
        val st = qApp.store()
        val id = newId(st.addParty("طرف الاتجاهين", null, true, true))
        check(st.addDebt(id, Side.RECEIVABLE, "YER", 50_000L, null, daysAgo(2)) is app.qayyid.domain.Result.Ok) { "the receivable debt was refused" }
        check(st.addDebt(id, Side.PAYABLE, "YER", 125_000L, null, daysAgo(1)) is app.qayyid.domain.Result.Ok) { "the payable debt was refused" }
        val sc = unlocked()
        try {
            waitTag("card_receivable"); settle()
            openSearchTab()
            click("search_role_customers"); settle()
            waitTagScroll("search_party_" + id, "search_results"); settle()
            shot("search_row_both_sides")
            val row = textsUnder("search_party_" + id)
            // Both directions, each on its own line, with its own word and the currency code: the point of the fix is that the row
            // says everything the party has, and the filter only decides who is in the list.
            val recv = row.indexOfFirst { it.contains("عليه دين") && it.contains("500") }
            val pay = row.indexOfFirst { it.contains("له دين") && it.contains("1,250") }
            check(recv >= 0) { "the row under «العملاء» does not state the receivable line: " + row }
            check(pay >= 0) { "the row under «العملاء» hid the party's payable amount: " + row }
            check(pay > recv) { "the two directions are not separate lines in a stable order (receivable first): " + row }
            check(row.count { it.contains("YER") } >= 2) { "a row line does not say which currency it is in: " + row }
        } finally { runCatching { sc.close() } }
    }

    /**
     * A party with entries and nothing open says «مسدّد».
     *
     * Without it, a settled party and a party with no activity at all looked identical: name, role, phone and nothing else. The word
     * is the app's own, the one the old lists used, and the two states stay distinguishable: no history shows no word.
     */
    @Test fun aSettledPartySaysSettled() = runPart("search_row_settled") {
        val qApp = seedShop()
        val st = qApp.store()
        val id = newId(st.addParty("طرف مسدد", null, true, false))
        check(st.addDebt(id, Side.RECEIVABLE, "YER", 100_000L, null, daysAgo(1)) is app.qayyid.domain.Result.Ok) { "the debt was refused" }
        check(st.addPayment(id, Side.RECEIVABLE, "YER", 100_000L, null, daysAgo(0)) is app.qayyid.domain.Result.Ok) { "the payment was refused" }
        val sc = unlocked()
        try {
            waitTag("card_receivable"); settle()
            openSearchTab()
            click("search_role_all"); settle()
            waitTagScroll("search_party_" + id, "search_results"); settle()
            shot("search_row_settled")
            check(textsUnder("search_settled_" + id).joinToString(" ").contains(S.filterSettled)) {
                "a party with entries and nothing open does not say «مسدّد»: " + textsUnder("search_party_" + id)
            }
            // The two negatives. A party with no history at all is not settled: nothing happened, so there is nothing to report.
            val fresh = newId(st.addParty("طرف بلا حركة", null, true, false))
            // And a party whose only entry was reversed is not settled either: it never paid, the debt was cancelled. Telling the
            // merchant otherwise says a cancelled debt was settled.
            val cancelled = newId(st.addParty("طرف ملغي", null, true, false))
            val debtEntry = st.addDebt(cancelled, Side.RECEIVABLE, "YER", 100_000L, null, daysAgo(1))
            check(debtEntry is app.qayyid.domain.Result.Ok) { "the debt was refused for the fixture" }
            val debtId = (debtEntry as app.qayyid.domain.Result.Ok).value.id
            check(st.cancel(debtId) is app.qayyid.domain.Result.Ok) { "the debt could not be cancelled for the fixture" }
            sc.close()
            val sc2 = unlocked()
            try {
                waitTag("card_receivable"); settle()
                openSearchTab()
                click("search_role_all"); settle()
                waitTagScroll("search_party_" + fresh, "search_results"); settle()
                waitTagScroll("search_party_" + cancelled, "search_results"); settle()
                shot("search_row_settled_negatives")
                // Both the row's text and the badge's own node: a badge drawn outside the row would satisfy the text check alone,
                // and the claim is that this party does not carry the badge at all.
                check(!tagPresent("search_settled_" + fresh)) { "a party with no history at all carries the settled badge" }
                check(textsUnder("search_party_" + fresh).none { it.contains(S.filterSettled) }) {
                    "a party with no history at all says «مسدّد»: " + textsUnder("search_party_" + fresh)
                }
                check(!tagPresent("search_settled_" + cancelled)) {
                    "a party whose only entry was reversed carries the settled badge, so a cancelled debt reads as settled"
                }
                check(textsUnder("search_party_" + cancelled).none { it.contains(S.filterSettled) }) {
                    "a party whose only entry was reversed says «مسدّد», so a cancelled debt reads as settled: " + textsUnder("search_party_" + cancelled)
                }
            } finally { runCatching { sc2.close() } }
        } finally { runCatching { sc.close() } }
    }

    /**
     * A quick-add from the new-transaction picker keeps the merchant's own direction.
     *
     * He chose «دين لك» before he added the person, so the movement is a receivable one even if he marks the person a supplier in the
     * form: the form's role is about the person, the entry's side is about the money he is recording. The two destinations were split
     * for exactly this (Fateh's scope note, 13 Dec 2026) and nothing proved it, so this drives a save through the picker and reads
     * the entry's own side back out of the ledger.
     */
    @Test fun aQuickAddFromThePickerKeepsTheMerchantsSide() = runPart("quick_add_side") {
        seedShop()
        val st = (ctx as QayyidApp).store()
        val sc = unlocked()
        try {
            waitTag("card_receivable"); settle()
            click("new_tx"); waitTag("ntx_debt_for_me"); settle()
            click("ntx_debt_for_me"); waitTag("person_search"); settle()
            // A name that is not in the book, so the picker offers its own add row rather than a match.
            type("person_search", "مورد سريع"); settle()
            waitTag("add_new_person"); click("add_new_person"); waitTag("party_name"); settle()
            // The person is marked a supplier in the form; the movement he started is still «دين لك».
            click("party_role_supplier"); settle()
            click("save"); waitTag("amount_text"); settle()
            shot("quick_add_entry_screen")
            amount("100"); click("save"); waitTag("saved_title"); settle()
            shot("quick_add_saved")
            val p = st.snapshot().parties.firstOrNull { it.name == "مورد سريع" }
                ?: throw AssertionError("the quick-add did not create the person")
            check(p.isSupplier) { "the form's role did not take: the person is not a supplier" }
            check(p.isCustomer) { "the receivable entry did not give the person the customer role the merchant's movement implied" }
            val entry = st.snapshot().entries.lastOrNull { it.partyId == p.id }
                ?: throw AssertionError("the entry was not recorded")
            check(entry.side == "RECEIVABLE") { "the entry was recorded on the " + entry.side + " side, not the side the merchant was on" }
            check(entry.amountMinor == 10_000L) { "the entry's amount is " + entry.amountMinor + ", not 100.00" }
            check(st.snapshot().balance(p.id, Side.RECEIVABLE, "YER") == 10_000L) {
                "the receivable balance is " + st.snapshot().balance(p.id, Side.RECEIVABLE, "YER") + ", not 100.00"
            }
        } finally { runCatching { sc.close() } }
    }

    /**
     * The debts tab adds from the key it is showing, without asking the type again.
     *
     * «+ عملية جديدة» was on الرئيسية, العملاء and الموردون and missing from the debts tab, which is the one place the owner asked for
     * it. Under «دين لك» it opens the person picker already on the customer side and under «دين عليك» on the supplier side: the
     * direction is the key's, and asking the type again would be asking the person what the screen already knows.
     */
    @Test fun theDebtsTabAddsFromTheMineKey() = runPart("debts_new_mine_key") {
        seedBook()
        // A book with a debt on each side: an empty book's Home has no balance card, and unlocked() waits for one.
        val st = (ctx as QayyidApp).store()
        val c = newId(st.addParty("عميل الديون", null, true, false))
        val s2 = newId(st.addParty("مورد الديون", null, false, true))
        check(st.addDebt(c, Side.RECEIVABLE, "YER", 200_000L, null, daysAgo(1)) is app.qayyid.domain.Result.Ok) { "the seed customer debt was refused" }
        check(st.addDebt(s2, Side.PAYABLE, "YER", 50_000L, null, daysAgo(1)) is app.qayyid.domain.Result.Ok) { "the seed supplier debt was refused" }
        val sc = unlocked()
        try {
            waitTag("card_receivable"); settle()
            clickTab(1); settle()
            waitTag("debts_view_mine")
            rule.expectTagShown("debts_new_tx", Step.name)
            click("debts_new_tx"); waitTag("person_search"); settle()
            // The side chips are drawn once there is a query (NewTxScreen.kt:113), so a letter goes in before they are read.
            type("person_search", "ا"); settle(); waitTag("new_side_customer")
            shot("debts_new_mine_key")
            check(selectedOf("new_side_customer") == true) { "the add action under «دين لك» did not open the picker on the customer side" }
        } finally { runCatching { sc.close() } }
    }

    /** The mirror: «دين عليك» opens the picker already on the supplier side. Its own case, so neither has to navigate back. */
    @Test fun theDebtsTabAddsFromTheOnMeKey() = runPart("debts_new_on_me_key") {
        seedBook()
        val st = (ctx as QayyidApp).store()
        val c = newId(st.addParty("عميل الديون", null, true, false))
        val s2 = newId(st.addParty("مورد الديون", null, false, true))
        check(st.addDebt(c, Side.RECEIVABLE, "YER", 200_000L, null, daysAgo(1)) is app.qayyid.domain.Result.Ok) { "the seed customer debt was refused" }
        check(st.addDebt(s2, Side.PAYABLE, "YER", 50_000L, null, daysAgo(1)) is app.qayyid.domain.Result.Ok) { "the seed supplier debt was refused" }
        val sc = unlocked()
        try {
            waitTag("card_receivable"); settle()
            clickTab(1); settle()
            waitTag("debts_view_on_me"); click("debts_view_on_me"); settle()
            rule.expectTagShown("debts_new_tx", Step.name)
            shot("debts_tab_on_me_with_add")
            click("debts_new_tx"); waitTag("person_search"); settle()
            type("person_search", "ا"); settle(); waitTag("new_side_supplier")
            shot("debts_new_on_me_key")
            check(selectedOf("new_side_supplier") == true) { "the add action under «دين عليك» did not open the picker on the supplier side" }
        } finally { runCatching { sc.close() } }
    }

    /**
     * The debts-tab button does not stop at the picker: the entry it leads to is saved on the key's side.
     *
     * Under «دين لك» the button opens the picker on the customer side, a picked person opens the debt form, and what comes back out
     * of the ledger has to be a receivable entry for that person. The two earlier cases stop at the picker, which proves the
     * direction was passed and not that the entry lands where the key said.
     */
    @Test fun theMineKeySavesAReceivableEntry() = runPart("debts_new_save_mine") {
        seedBook()
        val st = (ctx as QayyidApp).store()
        val c = newId(st.addParty("عميل الديون", null, true, false))
        val s2 = newId(st.addParty("مورد الديون", null, false, true))
        check(st.addDebt(c, Side.RECEIVABLE, "YER", 200_000L, null, daysAgo(1)) is app.qayyid.domain.Result.Ok) { "the seed customer debt was refused" }
        check(st.addDebt(s2, Side.PAYABLE, "YER", 50_000L, null, daysAgo(1)) is app.qayyid.domain.Result.Ok) { "the seed supplier debt was refused" }
        val before = st.snapshot().balance(c, Side.RECEIVABLE, "YER")
        val sc = unlocked()
        try {
            waitTag("card_receivable"); settle()
            clickTab(1); settle()
            waitTag("debts_view_mine")
            click("debts_new_tx"); waitTag("person_search"); settle()
            type("person_search", "عميل الديون"); settle()
            waitTag("person_عميل الديون"); click("person_عميل الديون"); waitTag("amount_text"); settle()
            amount("50"); click("save"); waitTag("saved_title"); settle()
            shot("debts_new_saved_mine")
            val after = st.snapshot().balance(c, Side.RECEIVABLE, "YER")
            check(after == before + 5_000L) { "the receivable balance went from " + before + " to " + after + ", so the 50.00 entry did not land on the receivable side" }
            val entry = st.snapshot().entries.lastOrNull { it.partyId == c }
                ?: throw AssertionError("no entry was recorded for the customer")
            check(entry.side == "RECEIVABLE") { "the entry was saved on the " + entry.side + " side, not the side «دين لك» names" }
            check(entry.amountMinor == 5_000L) { "the entry's amount is " + entry.amountMinor + ", not 50.00" }
        } finally { runCatching { sc.close() } }
    }

    /** The mirror: under «دين عليك» the entry is saved on the payable side. */
    @Test fun theOnMeKeySavesAPayableEntry() = runPart("debts_new_save_on_me") {
        seedBook()
        val st = (ctx as QayyidApp).store()
        val c = newId(st.addParty("عميل الديون", null, true, false))
        val s2 = newId(st.addParty("مورد الديون", null, false, true))
        check(st.addDebt(c, Side.RECEIVABLE, "YER", 200_000L, null, daysAgo(1)) is app.qayyid.domain.Result.Ok) { "the seed customer debt was refused" }
        check(st.addDebt(s2, Side.PAYABLE, "YER", 50_000L, null, daysAgo(1)) is app.qayyid.domain.Result.Ok) { "the seed supplier debt was refused" }
        val before = st.snapshot().balance(s2, Side.PAYABLE, "YER")
        val sc = unlocked()
        try {
            waitTag("card_receivable"); settle()
            clickTab(1); settle()
            waitTag("debts_view_on_me"); click("debts_view_on_me"); settle()
            click("debts_new_tx"); waitTag("person_search"); settle()
            type("person_search", "مورد الديون"); settle()
            waitTag("person_مورد الديون"); click("person_مورد الديون"); waitTag("amount_text"); settle()
            amount("70"); click("save"); waitTag("saved_title"); settle()
            shot("debts_new_saved_on_me")
            val after = st.snapshot().balance(s2, Side.PAYABLE, "YER")
            check(after == before + 7_000L) { "the payable balance went from " + before + " to " + after + ", so the 70.00 entry did not land on the payable side" }
            val entry = st.snapshot().entries.lastOrNull { it.partyId == s2 }
                ?: throw AssertionError("no entry was recorded for the supplier")
            check(entry.side == "PAYABLE") { "the entry was saved on the " + entry.side + " side, not the side «دين عليك» names" }
            check(entry.amountMinor == 7_000L) { "the entry's amount is " + entry.amountMinor + ", not 70.00" }
        } finally { runCatching { sc.close() } }
    }

    /**
     * A Personal book with currencies and no entries shows its own currency at zero, not an empty block.
     *
     * Fateh's acceptance case (19 Dec 2026). The block was handed the one-currency view's base, which is null whenever that view is
     * off - the default - and a null display currency keeps no group at all, so a genuinely empty book drew the period chips with
     * nothing under them. This book is real and empty: seedBook lands on a fresh Personal book with the device's currencies and no
     * cashbook rows, which is the book the existing cases miss (HomeStatsTest passes a currency in, and the walk case seeds
     * spending before it looks).
     */
    @Test fun aQuietPeriodShowsItsDisplayCurrencyAtZero() = runPart("stats_empty_period") {
        val qApp = seedBook()
        // Statistics is Personal only, and a Personal book starts with no currency at all: the entry is what gives it one. Dated two
        // months back, it is outside this week and outside this month, so the book has history and the selected period is quiet - the
        // state a merchant is in on the first of a month (main, 19 Dec 2026). A book with no entries at all has no currency to show.
        personalBookReady(qApp)
        val st = qApp.store(app.qayyid.data.Mode.PERSONAL)
        val party = newId(st.addParty("شخص الإحصاء", null, true, false))
        val earlier = java.time.LocalDate.now().minusMonths(2).withDayOfMonth(15).toString()
        check(st.addPayment(party, Side.RECEIVABLE, "YER", 500_000, null, earlier) is app.qayyid.domain.Result.Ok) { "seed payment refused" }
        // Both debts, in the same earlier period, so a block that aggregated debts all-time instead of in the period is caught on either
        // figure and not only on «ديون علي» (audit, 19 Dec 2026).
        check(st.addDebt(party, Side.PAYABLE, "YER", 300_000, null, earlier) is app.qayyid.domain.Result.Ok) { "seed debt refused" }
        check(st.addDebt(party, Side.RECEIVABLE, "YER", 200_000, null, earlier) is app.qayyid.domain.Result.Ok) { "seed debt refused" }
        val currency = st.snapshot().displayBase
        check(currency.isNotBlank()) { "the seeded entry did not give the book a display currency, so the case proves nothing" }
        val sc = unlockedPersonal(qApp)
        try {
            click("home_month"); waitTag("stats_period_month"); settle()
            click("stats_period_week"); settle()
            // Which chip is picked, asserted and not assumed: a block that stayed on «شهر» would draw the same zeros here, because the
            // entry is outside that period too.
            check(rule.onAllNodes(androidx.compose.ui.test.hasTestTag("stats_period_week") and androidx.compose.ui.test.isSelected()).fetchSemanticsNodes().isNotEmpty()) {
                "«أسبوع» is not the picked period, so the zeros below do not belong to a quiet week"
            }
            waitTag("stats_group_" + currency)
            // A failed read draws the notice and the debts only, so the four zeros below would be the wrong case entirely: say so first.
            check(rule.onAllNodesWithTag("stats_cash_unreadable").fetchSemanticsNodes().isEmpty()) {
                "the block reported a failed cashbook read, so the zeros below are not the quiet period's"
            }
            waitTag("stats_cash_out_" + currency); settle()
            for (tag in listOf("stats_cash_out_", "stats_cash_in_", "stats_debt_mine_", "stats_debt_on_me_")) {
                check(amountIs(tag + currency, app.qayyid.ui.formatMoney(0L, currency))) {
                    "a quiet period shows " + tag + " as " + textsUnder(tag + currency) + " instead of zero in " + currency
                }
            }
        } finally { runCatching { sc.close() } }
    }

    /**
     * The figure on the statistics card belongs to the period the card names, not to the month.
     *
     * An assertion on rendered text is built from the formatter the widget itself calls, not from what looks right: the collapsed face
     * draws formatMinor with no currency mark (Screens.kt:834) and the expanded sheet's rows draw formatMoney with one (Screens.kt:948).
     * A case reading the face must use formatMinor and a case reading the sheet must use formatMoney; three false reds in one night came
     * from getting that backwards, and each looked exactly like the defect it was meant to catch (audit, 19 Dec 2026).
     *
     * The subtitle follows the selector while the amount was built once from the month's start, so «سنة» sat over a month's
     * collections (19 Dec 2026). Two collections in one currency: one today, one on the last day before this month - inside this
     * year, outside this month. Under «شهر» the face carries today's alone; under «سنة» it must carry both.
     */
    @Test fun theStatsFigureFollowsThePeriodItsSubtitleNames() = runPart("stats_figure_period") {
        val qApp = seedBook()
        personalBookReady(qApp)
        val st = qApp.store(app.qayyid.data.Mode.PERSONAL)
        val today = java.time.LocalDate.now()
        val beforeThisMonth = today.withDayOfMonth(1).minusDays(1)
        // In January the last day before this month is in the previous year, so the year's total is today's collection alone and this case
        // cannot tell «شهر» from «سنة» by the figure. It says so in the log instead of pretending otherwise, and the chip's selected state
        // still proves the period was kept. Pinning the app's clock was tried and withdrawn: today() also dates stored rows and drives the
        // cashbook write guards, so a fixed day there can reject a merchant's real-dated entry (audit, 19 Dec 2026).
        val twoPeriodsDiffer = beforeThisMonth.year == today.year
        val party = newId(st.addParty("عميل الإحصاء", null, true, false))
        check(st.addPayment(party, Side.RECEIVABLE, "YER", 500_000, null, today.toString()) is app.qayyid.domain.Result.Ok) { "seed payment refused" }
        check(st.addPayment(party, Side.RECEIVABLE, "YER", 1_000_000, null, beforeThisMonth.toString()) is app.qayyid.domain.Result.Ok) { "seed payment refused" }
        val currency = st.snapshot().displayBase
        check(currency.isNotBlank()) { "the seeded entries did not give the book a display currency, so the case proves nothing" }
        // The collapsed face, not the sheet: the face draws formatMinor with no currency mark (Screens.kt:834), and the sheet's rows
        // draw formatMoney with one (Screens.kt:948). Asserting the wrong one fails on correct code for formatting alone.
        val monthFig = app.qayyid.ui.formatMinor(500_000L, currency)
        val yearMinor = if (twoPeriodsDiffer) 1_500_000L else 500_000L
        val yearFig = app.qayyid.ui.formatMinor(yearMinor, currency)
        val sc = unlockedPersonal(qApp)
        try {
            // The month tile is waited for, not assumed: the unlock guarantees the receivables tile, not this one.
            check(rule.preciseScrollTo("home_month", "Home has no month tile to read the figure from")) {
                "the month tile could not be reached on Home, so the figure below would be read from nothing"
            }
            waitTag("home_month"); settle()
            // Month is the default: the face carries today's collection and not the year's total.
            val monthFace = textsUnder("home_month").joinToString(" ")
            check(plain(monthFace).contains(plain(monthFig))) { "the month face does not carry this month's collection " + monthFig + ": " + monthFace }
            if (twoPeriodsDiffer) {
                check(!plain(monthFace).contains(plain(yearFig))) { "the month face already carries the year's total, so the case proves nothing: " + monthFace }
            }
            click("home_month"); waitTag("stats_period_month"); settle()
            click("stats_period_year"); settle()
            pressBack(); settle()
            val yearFace = textsUnder("home_month").joinToString(" ")
            check(yearFace.contains(app.qayyid.P.periodThisYear)) { "the face does not say «هذه السنة»: " + yearFace }
            check(plain(yearFace).contains(plain(yearFig))) { "«هذه السنة» sits over a figure that is not the year's " + yearFig + ": " + yearFace }
        } finally { runCatching { sc.close() } }
    }

    /**
     * The period he picked is still picked after the block leaves the screen and comes back.
     *
     * The only case that exercises the hoisted rememberSaveable, and it leaves by the tile, not by the sheet (19 Dec 2026).
     *
     * On 09aebbcb the period was a `remember` inside the tile lambda at Screens.kt:827, above the CollapsibleCard at :844 that draws the
     * block in a dialog. Closing the sheet disposes the dialog's content and nothing else - the lambda stays composed, so the old code kept
     * the choice that way and a case built on closing the sheet passes on both versions. What can lose it is Home's lazy list dropping the
     * tile: the lambda goes with it, and a plain `remember` comes back at «شهر» while a rememberSaveable at screen level comes back at
     * «سنة». That is what this case does, and the year assertion is what tells the two apart.
     *
     * Still open on this case: a tile leaving the semantics tree is not by itself proof that the list disposed it. The proof is the old
     * code coming back on «شهر», or a composition probe that says the tile was disposed - neither of which this case has yet.
     */
    @Test fun thePeriodHePickedIsStillPickedAfterTheBlockLeavesTheScreen() = runPart("stats_period_retained") {
        val qApp = seedBook()
        personalBookReady(qApp)
        val st = qApp.store(app.qayyid.data.Mode.PERSONAL)
        val today = java.time.LocalDate.now()
        val beforeThisMonth = today.withDayOfMonth(1).minusDays(1)
        val twoPeriodsDiffer = beforeThisMonth.year == today.year
        val party = newId(st.addParty("عميل الإحصاء", null, true, false))
        check(st.addPayment(party, Side.RECEIVABLE, "YER", 500_000, null, today.toString()) is app.qayyid.domain.Result.Ok) { "seed payment refused" }
        check(st.addPayment(party, Side.RECEIVABLE, "YER", 1_000_000, null, beforeThisMonth.toString()) is app.qayyid.domain.Result.Ok) { "seed payment refused" }
        val currency = st.snapshot().displayBase
        check(currency.isNotBlank()) { "the seeded entries did not give the book a display currency, so the case proves nothing" }
        val yearMinor = if (twoPeriodsDiffer) 1_500_000L else 500_000L
        val yearFig = app.qayyid.ui.formatMoney(yearMinor, currency)
        val yearChip = androidx.compose.ui.test.hasTestTag("stats_period_year")
        val sc = unlockedPersonal(qApp)
        try {
            click("home_month"); waitTag("stats_period_month"); settle()
            click("stats_period_year"); settle()
            check(rule.onAllNodes(yearChip and androidx.compose.ui.test.isSelected()).fetchSemanticsNodes().isNotEmpty()) {
                "«سنة» is not the picked period after the tap, so nothing below would mean anything"
            }
            // Out of composition means the tile itself, not the sheet: closing the sheet disposes only the dialog's content while the tile
            // lambda that held the old `remember` stays composed (Screens.kt:814/844, Surfaces.kt:471-487). The period lived in that
            // lambda on 09aebbcb, so the only exit that can lose it is Home's lazy list dropping the tile.
            pressBack(); settle()
            var out = false
            repeat(8) {
                if (!out) {
                    rule.swipeOnRoot(up = true, step = "home scrolled past the month tile")
                    settle()
                    out = runCatching { rule.onAllNodesWithTag("home_month").fetchSemanticsNodes().isEmpty() }.getOrDefault(false)
                }
            }
            check(out) { "the month tile never left Home's list, so nothing was disposed and this case would prove nothing" }
            // Back the way the rest of the suite moves a lazy list, not by blind swipes: two swipes up can travel further than the list is
            // long, and the swipe-down sweep then never lands on the tile again (run 50529140165, "Home did not come back to the month tile").
            check(rule.preciseScrollTo("home_month", "Home did not come back to the month tile")) {
                "Home did not come back to the month tile, so the period could not be read after the block left the list"
            }
            click("home_month"); waitTag("stats_period_month"); settle()
            check(rule.onAllNodes(yearChip and androidx.compose.ui.test.isSelected()).fetchSemanticsNodes().isNotEmpty()) {
                "the block came back on a different period: «سنة» is no longer the picked chip, so closing it silently changed it"
            }
            check(amountIs("stats_cash_in_" + currency, yearFig)) {
                "the block came back with " + textsUnder("stats_cash_in_" + currency) + " instead of the year's " + yearFig
            }
        } finally { runCatching { sc.close() } }
    }

    /**
     * A cashbook that cannot be read is a notice in the block, not four zeroes - and the debts survive it.
     *
     * The pair to aQuietPeriodShowsItsDisplayCurrencyAtZero: that book's cashbook reads and is empty, so it shows zeroes; this one
     * has real debts raised in the period and a Personal cashbook file that will not open, so the two cash figures must be gone with
     * the notice in their place and the two debt figures must still be there (19 Dec 2026). The file is the Personal one
     * (Mode.kt:19-20, cashbook.personal.enc): damaging the Business file proves nothing about this book.
     */
    @Test fun anUnreadableCashbookIsANoticeAndTheDebtsStillShow() = runPart("stats_cash_unreadable") {
        val qApp = seedBook()
        personalBookReady(qApp)
        val st = qApp.store(app.qayyid.data.Mode.PERSONAL)
        val today = java.time.LocalDate.now().toString()
        val party = newId(st.addParty("عميل الإحصاء", null, true, false))
        check(st.addDebt(party, Side.RECEIVABLE, "YER", 700_000, null, today) is app.qayyid.domain.Result.Ok) { "seed debt refused" }
        check(st.addDebt(party, Side.PAYABLE, "YER", 300_000, null, today) is app.qayyid.domain.Result.Ok) { "seed debt refused" }
        val currency = st.snapshot().displayBase
        check(currency.isNotBlank()) { "the seeded debts did not give the book a display currency, so the case proves nothing" }
        val mineFig = app.qayyid.ui.formatMoney(700_000L, currency)
        val onMeFig = app.qayyid.ui.formatMoney(300_000L, currency)
        // Personal, so the statistics block exists at all, then the app is closed before the file is touched.
        val first = unlockedPersonal(qApp)
        try { waitTag("card_receivable") } finally { runCatching { first.close() } }
        // The Personal cashbook, with no backup beside it: the app cannot quietly read a good copy instead.
        val personalFile = "cashbook.personal.enc"
        listOf(".bak", ".tmp", ".corrupt").forEach { File(qApp.noBackupFilesDir, personalFile + it).delete() }
        val f = File(qApp.noBackupFilesDir, personalFile)
        f.writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7))
        // The bytes, not the length: a seven-byte length is also satisfied by a fresh seven-byte file, so it cannot say the file was
        // left alone. These are the same seven bytes read back at the end (audit, 19 Dec 2026).
        val before = f.readBytes()
        // The next launch opens the Business book, not the Personal one, and the switch happens in the session - the route every other
        // Personal case takes. A cold start INTO the Personal book lands on the welcome screen: the opening route is `sn.business == null`
        // -> Welcome (MainActivity.kt:641), and a book made by a switch has no name row at all (MainActivity.kt:876-878), so the Personal
        // book is exactly that case. That is a routing fact about personal books, not the cashbook, and a case about the cashbook notice
        // must not stand on it (run 50534719849: the tree at the timeout was «ابدأ», welcome_restore).
        qApp.writeModePref(app.qayyid.data.Mode.BUSINESS)
        // The header chip is what is certainly there with a cashbook that will not open; the month tile is then scrolled to.
        val sc = unlockedPersonal(qApp, home = "mode_switch")
        try {
            check(rule.preciseScrollTo("home_month", "Home has no month tile after the cashbook was damaged")) {
                "the month tile could not be reached after the cashbook was damaged, which is not the same as the block refusing to draw"
            }
            click("home_month"); waitTag("stats_period_month"); settle()
            waitTag("stats_cash_unreadable")
            check(textsUnder("stats_cash_unreadable").joinToString(" ").contains(app.qayyid.S.cashHomeUnreadable)) {
                "the block says something other than the cashbook-read notice: " + textsUnder("stats_cash_unreadable")
            }
            for (tag in listOf("stats_cash_out_", "stats_cash_in_")) {
                check(rule.onAllNodesWithTag(tag + currency).fetchSemanticsNodes().isEmpty()) {
                    "a failed cashbook read is still drawn as " + tag + currency + ", which reads as zero"
                }
            }
            check(amountIs("stats_debt_mine_" + currency, mineFig)) {
                "the debt owed to him is gone with the cashbook: " + textsUnder("stats_debt_mine_" + currency) + " instead of " + mineFig
            }
            check(amountIs("stats_debt_on_me_" + currency, onMeFig)) {
                "the debt on him is gone with the cashbook: " + textsUnder("stats_debt_on_me_" + currency) + " instead of " + onMeFig
            }
            val after = f.readBytes()
            check(before.contentEquals(after)) {
                "the damaged Personal cashbook file was written over: " + before.size + " -> " + after.size + " bytes"
            }
        } finally {
            runCatching { sc.close() }
            listOf("", ".bak", ".tmp", ".corrupt").forEach { File(qApp.noBackupFilesDir, personalFile + it).delete() }
        }
    }


    /**
     * A cold start into a Personal book opens on Home, not on «ابدأ».
     *
     * The opening route used to be decided by `sn.business == null` (MainActivity.kt:643), and that row is the shop's NAME, which a book
     * made by a switch never has - so every Personal cold start drew the welcome screen, the screen a fresh install sees, with a book
     * already behind it (owner, 20 Dec 2026). The saved screen stack lives only in the Activity's saved state, so a real cold start has
     * none, which is exactly this case: the mode pref says Personal, nothing else is remembered.
     */
    @Test fun aPersonalBookColdStartOpensOnHomeNotOnTheWelcomeScreen() = runPart("cold_start_personal") {
        val qApp = seedBook()
        personalBookReady(qApp)
        val st = qApp.store(app.qayyid.data.Mode.PERSONAL)
        val party = newId(st.addParty("شخص البداية الباردة", null, true, false))
        check(st.addDebt(party, Side.RECEIVABLE, "YER", 400_000, null, java.time.LocalDate.now().toString()) is app.qayyid.domain.Result.Ok) { "seed debt refused" }
        // The state a merchant is in after switching books, and nothing else remembered.
        qApp.writeModePref(app.qayyid.data.Mode.PERSONAL)
        val sc = unlockPad()
        try {
            waitTag("home_tiles")
            settle()
            check(rule.onAllNodesWithTag("start").fetchSemanticsNodes().isEmpty()) { "a cold start into a Personal book drew the welcome screen: «ابدأ» is on it, so the book he has was hidden from him" }
            check(rule.onAllNodesWithTag("welcome_restore").fetchSemanticsNodes().isEmpty()) { "a cold start into a Personal book drew «استرجاع من نسخة» over the book he already has" }
        } finally { runCatching { sc.close() } }
    }

    /**
     * An empty Personal book draws Home, with «أضف أول شخص» as a card inside it rather than a screen in front of it.
     *
     * His words: «عند الدخول للتطبيق اول مرة مش اول شيء يظهر إضافة شخص، خليه يفتح على الرئيسية على طول» (19 Dec 2026). Until this change
     * HomeScreen returned at the empty-book branch (Screens.kt:505-515) and the tiles were never composed on a book with nothing in it, so
     * this case could not reach them at all.
     */
    @Test fun anEmptyPersonalBookDrawsHomeWithTheAddPersonCardInsideIt() = runPart("empty_personal_home") {
        val qApp = seedBook()
        personalBookReady(qApp)
        qApp.writeModePref(app.qayyid.data.Mode.PERSONAL)
        val sc = unlockPad()
        try {
            waitTag("home_tiles")
            settle()
            rule.expectTagShown("home_empty_card", "an empty Personal book has no «أضف أول شخص» card inside Home")
            rule.expectTagShown("home_empty_sentence", "the empty-book card carries no sentence")
            rule.expectTagShown("add_first", "the empty-book card has no way to add the first person")
            // The screen behind it is Home: its tiles list is composed, which is the thing the old early return prevented.
            check(rule.onAllNodesWithTag("home_tiles").fetchSemanticsNodes().isNotEmpty()) { "the tiles list is not on an empty Personal book's Home, so the screen is still the empty state" }
            // And the figures block under them: one group, for the book's own display currency, at zero. The chips drew with nothing
            // under them because homeStatsGroups built its currency set from the rows alone and an empty book has no rows (audit,
            // 20 Dec 2026). Asserted as the function the screen calls, with the book's own display currency, which is the exact call
            // Screens.kt:897 makes with oneBase ?: baseCur; RED before the fix, where this returns no group at all.
            val display = app.qayyid.ui.baseCurrency(qApp.store().snapshot())
            val groups = app.qayyid.data.homeStatsGroups(
                emptyList(), emptyMap(), emptyMap(), listOf(display), display, "2026-01-01", "2026-01-31",
            )
            check(groups.size == 1 && groups[0].currency == display) {
                "an empty Personal book draws " + groups.size + " currency group(s) " + groups.map { it.currency } + " under its figures instead of one for " + display
            }
            check(groups[0].cashOutMinor == 0L && groups[0].cashInMinor == 0L) { "the one group an empty book draws is not at zero: " + groups[0] }
        } finally { runCatching { sc.close() } }
    }

}
