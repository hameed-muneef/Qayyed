package app.qayyid

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.qayyid.data.CashKind
import app.qayyid.data.LocalClock
import app.qayyid.domain.Currencies
import app.qayyid.ui.formatMoney
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Two things the batch claims but no frame yet shows, photographed at font scale 2.0 on the 320dp phone.
 *
 * The cashbook's analysis card and its export preview were never reached by the existing capture case: both shots sit behind a
 * `hasSafe` guard on tags that live below the fold of a lazy list, so the case passes while producing neither picture. This case
 * scrolls to each of them and photographs what is actually on the glass, with a nine-digit figure in the book so a cut tail is
 * visible if there is one.
 *
 * The budget dialog's two dates and its amount were photographed before, but the picture showed a clipped row and nothing said
 * whether the field could be read or used. This case scrolls to the row, types an amount, reads the typed figure back off the
 * field, and photographs the sheet again with the keyboard up. A picture of a value is not the value; the assertion is on what the
 * field reports after typing.
 *
 * Neither case edits a test that already exists, and neither asserts a verdict on the layout: the frames are the evidence, and a
 * person reads them.
 */
class CashbookReachAt2Test {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private var sc: ActivityScenario<MainActivity>? = null
    private var n = 0

    /** The period the dialog defaults to is the current month, so the seeded rows have to be dated inside it: today is. */
    private val today: String get() = LocalClock.today().toString()

    // What the fixture spends, in minor units, before any budget exists. Two rows in the first category and one in the second,
    // so a line's drill-down has two entries behind it and the sum it shows is a sum of two rows rather than a copy of one.
    private val spendA1 = 40_000L
    private val spendA2 = 5_000L
    private val spendB = 10_000L
    // The rows the spend-sheet case seeds on top of the fixture: one that counts toward its budget and two that do not.
    private val insideAmount = 1_000L
    private val otherCategoryAmount = 2_000L
    private val otherMonthAmount = 3_000L
    private val budgetA = 30_000L
    private val budgetB = 20_000L
    private val who = "حامد"
    private val budgetName = "ميزانية البيت"

    // ---------- plumbing ----------

    private fun sh(cmd: String) {
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        android.os.ParcelFileDescriptor.AutoCloseInputStream(ua.executeShellCommand(cmd)).use { it.readBytes() }
    }

    private fun saveFile(name: String, bytes: ByteArray) {
        sh("mkdir -p /data/local/tmp/qscreens")
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        val pfds = ua.executeShellCommandRw("dd of=/data/local/tmp/qscreens/$name")
        android.os.ParcelFileDescriptor.AutoCloseOutputStream(pfds[1]).use { it.write(bytes) }
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfds[0]).use { it.readBytes() }
    }

    private fun settle() { rule.waitForIdle(); InstrumentationRegistry.getInstrumentation().waitForIdleSync() }

    /** The glass, not the composable: the whole screen as the person sees it, saved where ci/emulator.sh pulls from. */
    private fun shot(name: String) {
        settle(); Thread.sleep(400)
        val bmp: Bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val bytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        saveFile("%02d_%s.png".format(++n, name), bytes)
        println("SHOT " + name + " " + bmp.width + "x" + bmp.height)
    }

    private fun has(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    /** The same question in the unmerged tree, where a clickable Row's children keep their own tags. */
    private fun hasUnmerged(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /**
     * The same question, asked safely. Between the app being closed and the new process drawing its first frame there is a window
     * with no compose root at all, and Compose's own fetch throws "No compose hierarchies found in the app" instead of answering
     * false. That is the harness asking during the window, not the screen being absent (run 49757975649, at the restart step), so
     * every wait asks this way and a real absence still fails at the assertion it was waiting for.
     */
    private fun hasSafe(tag: String) = runCatching { has(tag) }.getOrDefault(false)

    private fun waitTag(tag: String, ms: Long = 30_000) {
        try { rule.waitUntil(minOf(ms, 2_000L)) { hasSafe(tag) } }
        catch (_: Throwable) { runCatching { rule.preciseScrollTo(tag, "budgets") }; settle(); rule.waitUntil(ms) { hasSafe(tag) } }
    }

    private fun click(tag: String) {
        waitTag(tag)
        runCatching { rule.scrollToTag(tag, "budgets") }
        settle(); Thread.sleep(300)
        rule.tapTag(tag, "budgets"); settle()
    }

    /** Leaves the budget sheet: it asks before it throws unsaved fields away, so the question is answered here, not by every case. */
    private fun cancelBudgetSheet() {
        click("budget_cancel")
        if (hasSafe("budget_discard_confirm")) { click("budget_discard_confirm"); settle() }
    }

    private fun type(tag: String, text: String) { waitTag(tag); rule.typeTag(tag, text, "budgets"); settle() }

    private fun clearAndType(tag: String, text: String) { waitTag(tag); rule.clearTag(tag, "budgets"); rule.typeTag(tag, text, "budgets"); settle() }

    /** Every test tag in the subtree, unmerged: the budget's own id is minted by the app, so the tags are how it is found. */
    /** The system Back key, then idle: what a person presses, not the app's own arrow. */
    private fun pressBack() {
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
            .performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        settle(); Thread.sleep(400); settle()
    }

    private fun tagsUnder(tag: String): List<String> {
        val out = mutableListOf<String>()
        fun walk(node: SemanticsNode) {
            node.config.getOrNull(SemanticsProperties.TestTag)?.let { out += it }
            node.children.forEach { walk(it) }
        }
        walk(rule.oneNodeWithTag(tag, "budgets", unmerged = true))
        return out
    }

    private fun textsUnder(tag: String): List<String> {
        val out = mutableListOf<String>()
        fun walk(node: SemanticsNode) {
            node.config.getOrNull(SemanticsProperties.Text)?.forEach { out += plain(it.text) }
            node.children.forEach { walk(it) }
        }
        walk(rule.oneNodeWithTag(tag, "budgets", unmerged = true))
        return out
    }

    /** Taps a node whose tag lives only in the unmerged tree, at its own centre: the touch still goes to the row under it. */
    private fun tapUnmerged(tag: String) {
        val nodes = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()
        if (nodes.isEmpty()) throw AssertionError("no unmerged node with tag " + tag + ", so nothing was tapped")
        // A five-line card is taller than the screen, so a line row can sit below the fold: the tap is a touch at the node's centre,
        // and a centre outside the window lands nowhere (run 49962925508: both drill-down cases waited 30 s for a dialog that the app
        // never saw asked for). A finger would scroll to the line first, so the harness does too.
        runCatching { rule.scrollToTag(tag, "budgets", unmerged = true) }
        settle()
        rule.onAllNodesWithTag(tag, useUnmergedTree = true).onFirst().performTouchInput { click() }
        settle()
    }

    private fun plain(s: String) = s.filter { it != '\u2066' && it != '\u2069' }

    private fun waitText(text: String, ms: Long = 30_000) =
        rule.waitUntil(ms) { runCatching { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false) }

    // ---------- device shape ----------

    /**
     * 320dp wide, and the font scale asked for.
     *
     * The screen is set explicitly rather than inherited from whatever AVD the job boots: 640x1280 at density 320 is 320x640dp,
     * which is the narrow phone this has to survive, and a run on a wider device would be a picture of a different phone.
     */
    /**
     * What the budget file looks like on disk, written beside the pictures.
     *
     * The screen said there was no budget after the app was reopened (run 49753996877), and the card had been on screen before
     * that, so the question the author needs answered first is whether the file was ever written and whether it is still there:
     * a file that exists and loads as nothing points at the keystore round-trip, a file that is not there points at the write.
     */
    private fun budgetFileEvidence(whenIt: String) {
        val files = ctx.noBackupFilesDir.listFiles()?.filter { it.name.startsWith("budgets") }.orEmpty()
        val line = whenIt + ": " + (if (files.isEmpty()) "no budgets file under noBackupFilesDir" else
            files.joinToString("; ") { it.name + " " + it.length() + " bytes" })
        println("BUDGETFILE " + line)
        saveFile("06_budget_file_" + whenIt + ".txt", line.toByteArray())
    }

    /** What the device actually is, written where the screenshots are pulled from, so a picture's width is a fact and not a guess. */
    private fun deviceShape(what: String) {
        val cfg = ctx.resources.configuration
        val line = what + ": screenWidthDp=" + cfg.screenWidthDp + " screenHeightDp=" + cfg.screenHeightDp +
            " densityDpi=" + cfg.densityDpi + " fontScale=" + cfg.fontScale
        println("DEVICE " + line)
        saveFile("00_device_" + what + ".txt", line.toByteArray())
    }

    private fun setScreen(fontScale: Float) {
        sh("wm size 640x1280")
        sh("wm density 320")
        sh("settings put system font_scale " + fontScale)
        Thread.sleep(1_500)
    }

    @After fun restoreDevice() {
        runCatching { sh("settings put system font_scale 1.0") }
        runCatching { sh("wm size reset") }
        runCatching { sh("wm density reset") }
        runCatching { sc?.close() }
        // The budgets file lives beside the database and the cashbook, and nothing was clearing it with them: a case that leaves a
        // budget behind hands the next test a different app from the one it expected, because a leftover budget makes every later
        // launch take the startup path that opens the personal store (MainActivity.kt:613 -> BudgetAlerts.run). The app is left as
        // it was found.
        runCatching {
            ctx.noBackupFilesDir.listFiles()?.filter { it.name.startsWith("budgets") }?.forEach { it.delete() }
        }
    }

    // ---------- the book ----------

    /**
     * A clean personal book, made the way a person makes it: welcome, «ابدأ», the personal choice, a name, «التالي».
     *
     * Everything the app keeps outside the database goes too - the cashbook file, the budget file, the prefs - because a budget or
     * a cashbook left behind by an earlier case would make this one's figures somebody else's.
     */
    private fun freshPersonalBook() {
        app.qayyid.data.SessionRates.clear()
        val application = ctx as QayyidApp
        application.closeForSwap()
        application.prefs.sp.edit().clear().putBoolean("secure_screen", false).putBoolean("backup_prompt_seen", true).commit()
        ctx.deleteDatabase(QayyidApp.DB_NAME)
        val path = ctx.getDatabasePath(QayyidApp.DB_NAME)
        listOf("", "-wal", "-shm", "-journal").forEach { File(path.path + it).delete() }
        path.parentFile?.listFiles()?.forEach { it.delete() }
        ctx.noBackupFilesDir.listFiles()?.forEach { it.delete() }
        File(ctx.filesDir, "qayyid_cashbook.json").delete()
        sc?.close()
        sc = ActivityScenario.launch(MainActivity::class.java)
        rule.waitUntil(20_000) {
            hasSafe("start") || hasSafe("add_first")
        }
        if (has("start")) {
            click("start")
            waitTag("mode_choice_personal")
            click("mode_choice_personal")
            waitTag("shop_name")
            type("shop_name", "بيت حامد")
            click("continue")
        }
        waitTag("add_first")
        settle()
        // The notification permission is granted from OUTSIDE the case, and this case never dismisses a dialog. That is the rule for
        // every case here, not a shortcut: a case that clicks through a permission prompt hides the very thing the prompt was there
        // to show, and what the prompt itself does belongs to a case about the prompt. Granting it says plainly that the prompt is out
        // of scope for this case.
        //
        // It has to be granted before the walk: once a budget exists, the app asks when the budget screen opens, and a reopened app
        // restores that route, so the ask lands at app open. Run 49762460417 is the evidence - the reopened activity RESUMED at
        // 09:24:24.408, was PAUSED at 09:24:25.665 by the system dialog, and stayed paused for the rest of the test while every click
        // went nowhere. Nothing in that log was a crash or an exception from the app.
        runCatching { sh("pm grant app.qayyed android.permission.POST_NOTIFICATIONS") }
    }

    /**
     * The spending the screen is allowed to count, put where the screen reads it: the personal cashbook, in a category, in the
     * book's own currency, dated today so it falls inside the period the dialog defaults to.
     *
     * Written through the cashbook's own store rather than by typing four entries into its form: this case is about the budget
     * screen, and the cashbook form has its own cases. What it must not do is invent a figure - the drill-down reads these rows.
     */
    private fun seedSpending(): Triple<String, String, String> {
        val qApp = ctx as QayyidApp
        val currency = qApp.store().snapshot().activeCurrencies().first()
        val categories = qApp.cashbook.snapshot().categoriesFor(CashKind.EXPENSE)
        check(categories.size >= 2) { "the personal cashbook offers " + categories.size + " expense categories, and this case needs two" }
        val catA = categories[0]
        val catB = categories[1]
        qApp.cashbook.addEntry(CashKind.EXPENSE, catA, currency, spendA1, today, "سوق الأسبوع")
        qApp.cashbook.addEntry(CashKind.EXPENSE, catA, currency, spendA2, today, "خضار")
        qApp.cashbook.addEntry(CashKind.EXPENSE, catB, currency, spendB, today, "بنزين")
        val snap = qApp.cashbook.snapshot()
        check(snap.entries.count { it.kind == CashKind.EXPENSE && it.dateIso == today } == 3) {
            "the cashbook holds " + snap.entries.size + " rows after three were added; the fixture did not land"
        }
        return Triple(currency, catA, catB)
    }

    /**
     * A clean shop book, made the way a person makes it: welcome, «ابدأ», the shop choice, a name, «التالي».
     *
     * The same resets as the personal one, for the same reason: nothing an earlier case left behind may decide what this one sees.
     */
    private fun freshShopBook() {
        app.qayyid.data.SessionRates.clear()
        val application = ctx as QayyidApp
        application.closeForSwap()
        application.prefs.sp.edit().clear().putBoolean("secure_screen", false).putBoolean("backup_prompt_seen", true).commit()
        ctx.deleteDatabase(QayyidApp.DB_NAME)
        val path = ctx.getDatabasePath(QayyidApp.DB_NAME)
        listOf("", "-wal", "-shm", "-journal").forEach { File(path.path + it).delete() }
        path.parentFile?.listFiles()?.forEach { it.delete() }
        ctx.noBackupFilesDir.listFiles()?.forEach { it.delete() }
        File(ctx.filesDir, "qayyid_cashbook.json").delete()
        sc?.close()
        sc = ActivityScenario.launch(MainActivity::class.java)
        rule.waitUntil(20_000) { hasSafe("start") || hasSafe("add_first") }
        if (has("start")) {
            click("start")
            waitTag("mode_choice_business")
            click("mode_choice_business")
            waitTag("shop_name")
            type("shop_name", "دكان حامد")
            click("continue")
        }
        waitTag("add_first")
        settle()
        runCatching { sh("pm grant app.qayyed android.permission.POST_NOTIFICATIONS") }
    }

    private fun relaunch() {
        sc?.close()
        sc = ActivityScenario.launch(MainActivity::class.java)
        rule.waitUntil(20_000) { hasSafe("add_first") || hasSafe("tab_4") }
        settle()
    }

    // ---------- the walk ----------

    /** Personal book -> More -> the budgets row -> the screen. Nothing here knows the route's name. */
    private fun walkToBudgets() {
        click("tab_4")
        // The first tile, which is composed wherever the grid is scrolled: menu_search is the third and is not composed at all
        // at font scale 2.0 on a 320dp screen, so it is the wrong thing to ask whether the More screen opened (run 49744689533).
        rule.expectTagShown("menu_cashbook", "the More screen did not open from the fourth tab")
        rule.expectTagShown("menu_budgets", "a personal book's More screen has no budgets row (menu_budgets); the feature has no door")
        click("menu_budgets")
        waitTag("budgets_screen")
        settle()
    }

    /**
     * Reopen the app and stand on the budget screen, whether it comes back there by itself or has to be walked to.
     *
     * The app restores the route it was on, so a reopened app may already be showing the budget screen and have no tab bar to
     * press at all - run 49760291786 waited thirty seconds for the screen it was already standing on. Which of the two happened is
     * not what this case is about: what matters is that the screen and the card are there in a new process.
     */
    private fun relaunchAndReachTheScreen() {
        relaunch()
        runCatching { rule.waitUntil(15_000) { hasSafe("budgets_screen") || hasSafe("tab_4") } }
        if (!hasSafe("budgets_screen")) walkToBudgets()
        waitTag("budgets_screen")
    }

    /**
     * One budget, made in the dialog: a name, then two lines through «إضافة بند», then «حفظ».
     *
     * Returns the id the app minted, read back from the card's own tags - the screen is the only place that id exists.
     */
    private fun createBudget(currency: String, catA: String, catB: String): String {
        click("budget_new")
        waitTag("budget_name")
        type("budget_name", budgetName)
        // The category field arrives pre-filled with the first category, so it is cleared before the fixture's own is typed.
        clearAndType("budget_line_category", catA)
        clearAndType("budget_line_amount", major(budgetA, currency))
        clearAndType("budget_line_who", who)
        click("budget_line_add")
        settle()
        clearAndType("budget_line_category", catB)
        clearAndType("budget_line_amount", major(budgetB, currency))
        clearAndType("budget_line_who", "")
        click("budget_line_add")
        settle()
        rule.expectTagShown("budget_save", "the add dialog's save button is not on screen after two lines were added")
        click("budget_save")
        // The list updates when the save returns, not when the button is tapped: wait for the card itself.
        rule.waitUntil(20_000) { runCatching { tagsUnder("budgets_list").any { it.startsWith("budget_card_") } }.getOrDefault(false) }
        settle()
        val card = tagsUnder("budgets_list").first { it.startsWith("budget_card_") }
        budgetFileEvidence("after_save")
        return card.removePrefix("budget_card_")
    }

    /** The amount as a person types it, for a target in minor units: 30000 minor in a 2-decimal currency is typed «300». */
    private fun major(minor: Long, currency: String): String {
        val exp = Currencies.exponent(currency)
        var unit = 1L
        repeat(exp) { unit *= 10 }
        check(minor % unit == 0L) { minor.toString() + " minor is not a whole number of " + currency + " units" }
        return (minor / unit).toString()
    }

    /** What the card says, read as a person reads it. */
    private fun assertTheCard(id: String, currency: String, catA: String, catB: String) {
        val spentOfBudgeted = formatMoney(spendA1 + spendA2 + spendB, currency) + " / " + formatMoney(budgetA + budgetB, currency)
        val over = S.budgetOver + " " + formatMoney(spendA1 + spendA2 + spendB - (budgetA + budgetB), currency)
        rule.expectTextIs("budget_spent_" + id, spentOfBudgeted, "the card's spent-of-budgeted figure")
        rule.expectTextIs("budget_remaining_" + id, over, "the card's remaining line, which says how far over it is rather than showing a minus")
        rule.expectTextContains("budget_state_" + id, S.budgetStateOver, "the card's state sentence, which must say the budget was passed")
        // A line is a clickable Row, and a clickable merges its children: its own tags live only in the unmerged tree.
        rule.expectTextIs(
            "budget_line_" + id + "_" + catA,
            formatMoney(spendA1 + spendA2, currency) + " / " + formatMoney(budgetA, currency),
            "the first line's own figure",
            unmerged = true,
        )
        rule.expectTextIs(
            "budget_line_" + id + "_" + catB,
            formatMoney(spendB, currency) + " / " + formatMoney(budgetB, currency),
            "the second line's own figure",
            unmerged = true,
        )
        rule.expectTextIs("budget_who_" + id + "_" + catA, who, "the responsible person on the first line", unmerged = true)
        // The marker beside a line is decided by the same function the notification decides with, so the card and the phone cannot
        // disagree: line A is 450 of 300 and must say «تجاوز» beside it, line B is 100 of 200 - half - and must carry no marker at all.
        rule.expectTextIs("budget_warn_" + id + "_" + catA, S.budgetTagOver, "the passed marker beside the first line", unmerged = true)
        rule.expectTagGone("budget_warn_" + id + "_" + catB, "the second line is at half its budget and must carry no marker", unmerged = true)
    }

    /** A line opens to the entries behind its own figure, and the total it shows is that figure. */
    private fun assertTheLineOpens(id: String, currency: String, catA: String) {
        tapUnmerged("budget_line_" + id + "_" + catA)
        waitTag("budget_drill")
        settle()
        val shown = textsUnder("budget_drill")
        for (note in listOf("سوق الأسبوع", "خضار")) {
            check(shown.any { it.contains(note) }) { "the line's entries do not include \"" + note + "\"; the dialog shows " + shown }
        }
        check(shown.any { it == plain(S.budgetDrillTotal + " " + formatMoney(spendA1 + spendA2, currency)) }) {
            "the line's total is not " + S.budgetDrillTotal + " " + formatMoney(spendA1 + spendA2, currency) + "; the dialog shows " + shown
        }
    }

    /**
     * The screen's own title must not grow into the brand pill beside it.
     *
     * At font scale 2.0 the title «الميزانيات» wrapped onto a second line and that line ran behind the pill, so the word reads as
     * broken in half behind a logo (picture 01_budgets_font2_list, run 49746833770). A title that overlaps another element is a
     * layout defect whatever the model says, so this compares the two rectangles rather than the text.
     */
    private fun assertTheHeaderFits() {
        val title = rule.onAllNodes(hasText(S.budgetsTitle)).fetchSemanticsNodes().firstOrNull()
            ?: throw AssertionError("the budget screen has no «" + S.budgetsTitle + "» title on screen")
        val book = runCatching { (ctx as QayyidApp).store().snapshot().business?.name }.getOrNull()
        val initial = (book ?: "بيت حامد").trim().take(1)
        val pill = rule.onAllNodes(hasText(initial)).fetchSemanticsNodes().firstOrNull()
        if (pill == null) {
            println("HEADER no brand pill found for initial '" + initial + "'; the overlap check is skipped")
            return
        }
        val a = title.boundsInRoot
        val b = pill.boundsInRoot
        val overlap = a.intersect(b)
        if (overlap.width > 0f && overlap.height > 0f) {
            throw AssertionError("the title «" + S.budgetsTitle + "» runs into the brand pill: title " + a + ", pill " + b + ", overlap " + overlap)
        }
    }


    // ---------- the bar slot and the Home tile (owner's call, 16 Dec evening) ----------

    private fun systemBack() {
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        settle()
    }

    // ---------- the cases ----------

    /**
     * One budget through the dialog, with any number of lines, in a named currency.
     *
     * The currency is chosen only when the case asks for it: the dialog's currency is one field that opens a vertical list (owner's call,
     * 17 Dec 2026), so a pick is two taps, and a case that is not about choosing should not spend them.
     */
    private fun createBudgetIn(
        currency: String,
        lines: List<Triple<String, Long, String>>,
        selectCurrency: Boolean = true,
        /** The currency the dialog is expected to open on, when the case's pick only means something if it differs from [currency]. */
        openedOn: String? = null,
    ): String {
        click("budget_new")
        waitTag("budget_name")
        type("budget_name", budgetName)
        // Only when the dialog did not already open on this currency: opening the field and pressing a row is two taps, and they are for
        // the case that is about choosing, not for every case that happens to have a currency.
        if (selectCurrency) {
            rule.expectTagExists("budget_cur_field", "a new budget's dialog has no currency field, so the currency cannot be chosen")
            // The premise, asserted rather than assumed: a pick is only a pick if the dialog did not already open on that currency.
            if (openedOn != null) {
                check(textsUnder("budget_cur_field").any { it.contains(app.qayyid.S.currencyName(openedOn)) }) {
                    "the dialog did not open on " + openedOn + ", so choosing " + currency + " from it may be a no-op: the field shows " + textsUnder("budget_cur_field")
                }
                check(openedOn != currency) { "this case means to pick " + currency + " but the dialog already opens on it, so the pick proves nothing" }
            }
            click("budget_cur_field")
            waitTag("budget_cur_field_menu")
            check(has("budget_cur_" + currency)) {
                "this case means to choose " + currency + " in the dialog and the field does not offer it, so the budget would be created in whatever the dialog opened on"
            }
            click("budget_cur_" + currency); settle()
        }
        for (line in lines) {
            clearAndType("budget_line_category", line.first)
            clearAndType("budget_line_amount", major(line.second, currency))
            clearAndType("budget_line_who", line.third)
            click("budget_line_add")
            settle()
        }
        // Exists, not necessarily on screen: the sheet scrolls now, and a five-line budget puts the save button below the fold. The click
        // below scrolls to it, so what this needs to know is that the button is there at all.
        rule.expectTagExists("budget_save", "the add dialog has no save button after " + lines.size + " line(s) were added")
        click("budget_save")
        rule.waitUntil(20_000) { runCatching { tagsUnder("budgets_list").any { it.startsWith("budget_card_") } }.getOrDefault(false) }
        settle()
        val card = tagsUnder("budgets_list").first { it.startsWith("budget_card_") }
        budgetFileEvidence("after_save")
        return card.removePrefix("budget_card_")
    }

    // The four names the edit and save work is built with, taken from the push agent's contract. They live here and nowhere else so a
    // rename is one line and not a hunt through two cases.
    private val editTagPrefix = "budget_edit_"
    private val savedBannerTag = "budget_saved_banner"
    private val savedBannerText = "تم حفظ الميزانية"
    private val lineSavedTag = "budget_line_saved"
    // The confirmation names what was added, so the case asks for the category rather than the old generic sentence (22 Dec 2026).
    private fun lineSavedText(category: String) = "أُضيف البند: " + category
    private val saveFailedTag = "budget_save_failed"
    private val saveFailedText = "لم تُحفظ الميزانية"
    private val currencyLockedTag = "budget_currency_locked"
    private val currencyLockedText = "العملة لا تتغير بعد أن يُحسب للميزانية إنفاق"

    /**
     * A finger's scroll, not a precise one: swipe until the tag is in the tree.
     *
     * The cashbook screen has more than one scrollable container (the period chips are their own row), so preciseScrollTo
     * refuses to choose one and nothing moves, which is how the first attempt at this case failed on the analytics card
     * (run 51126210806). A person swipes; this does too, and then checks the tag is really there.
     */
    private fun scrollUntilShown(tag: String, tries: Int = 12) {
        repeat(tries) {
            if (hasSafe(tag)) return
            rule.swipeOnRoot(up = true, "scrolling to " + tag)
            settle()
        }
        check(hasSafe(tag)) { "tag " + tag + " never came into the tree after " + tries + " swipes" }
    }

    @Test fun theCashbookAnalysisAndExportAtDoubleTheFontSizeArePhotographed() {
        deviceShape("double-font-cashbook")
        freshPersonalBook()
        val (currency, _, _) = seedSpending()
        val incomeCat = (ctx as QayyidApp).cashbook.snapshot().categoriesFor(CashKind.INCOME).first()
        (ctx as QayyidApp).cashbook.addEntry(CashKind.INCOME, incomeCat, currency, 99_999_999_99L, today, "دفعة كبيرة")
        relaunch()
        setScreen(fontScale = 2.0f)
        relaunch()
        click("tab_4")
        rule.expectTagShown("menu_cashbook", "the More screen did not open")
        click("menu_cashbook")
        waitTag("cash_period_row")
        settle()
        // The analysis card, reached the way a finger reaches it: the list is scrolled to it before the tap, not assumed on screen.
        scrollUntilShown("cash_card_analytics")
        settle()
        shot("cashbook_2_0_analytics_in_place")
        click("cash_card_analytics")
        settle()
        shot("cashbook_2_0_analysis")
        // The frame alone says a label collapsed, not which composable owns it: the tree names the node and its bounds, so the
        // next fix is made against evidence instead of a guess.
        runCatching {
            val tree = rule.onRoot(useUnmergedTree = true).printToString(maxDepth = 40)
            saveFile("ANALYTICS_TREE.txt", tree.toByteArray())
            // Straight to stdout as well: the artifact pull collects the pictures, and a file beside them is not guaranteed to
            // travel. The log always does.
            println("ANALYTICS_TREE_BEGIN")
            println(tree)
            println("ANALYTICS_TREE_END")
        }.onFailure { println("ANALYTICS_TREE_FAILED " + it) }
        pressBack()
        settle()
        scrollUntilShown("cashbook_toggle_export")
        settle()
        shot("cashbook_2_0_export_in_place")
        click("cashbook_toggle_export")
        settle()
        shot("cashbook_2_0_export_preview")
    }

    @Test fun theBudgetAmountAtDoubleTheFontSizeIsReadableAndEditable() {
        deviceShape("double-font")
        freshPersonalBook()
        val (_, catA, _) = seedSpending()
        relaunch()
        walkToBudgets()
        setScreen(fontScale = 2.0f)
        relaunchAndReachTheScreen()
        settle()
        var guard = 0
        while (hasSafe("budget_name") && guard < 3) {
            runCatching { androidx.test.espresso.Espresso.pressBack() }
            Thread.sleep(600)
            settle()
            guard++
        }
        click("budget_new")
        waitTag("budget_name")
        type("budget_name", budgetName)
        clearAndType("budget_line_category", catA)
        settle()
        // The dates are read where they are, at the top of the sheet: since each one takes its own row they no longer share the
        // glass with the amount, and asking for them after scrolling to the amount asks for a field that is above the fold.
        rule.expectTagShown("budget_from", "the from date is not on the glass at 2.0")
        rule.expectTagShown("budget_to", "the to date is not on the glass at 2.0")
        settle()
        shot("budget_2_0_dates")
        rule.scrollToTag("budget_line_amount", "the amount field is not in the dialog's scrolling column")
        settle()
        shot("budget_2_0_amount_scrolled")
        // Typed, then read back off the field: readable and editable, not merely painted.
        clearAndType("budget_line_amount", "100000")
        settle()
        shot("budget_2_0_amount_typed_keyboard_open")
        rule.expectTextContains("budget_line_amount", "100,000", "the amount typed at 2.0 is not what the field reports")
        // And the sheet takes it: the line is added, which is the part a picture cannot show.
        click("budget_line_add")
        settle()
        shot("budget_2_0_line_added")
    }
}
