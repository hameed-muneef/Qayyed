package app.qayyid

import app.qayyid.data.Mode
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import app.qayyid.backup.RecoveryKey
import app.qayyid.backup.Secret
import app.qayyid.data.BackupController
import app.qayyid.data.BoxIdentity
import app.qayyid.data.CashKind
import app.qayyid.data.SharedBoxController
import app.qayyid.data.StatementExport
import app.qayyid.domain.Result as DomainResult
import app.qayyid.domain.Side
import app.qayyid.ui.importOutcomeText
import org.junit.Rule
import org.junit.Test
import java.io.File

/**
 * One sweep over the gaps the other suites leave: it drives real screens, saves a screenshot at every step named
 * "sweepNN_step", and asserts exact figures and words. Each scenario starts from a clean book. A scenario that fails does not
 * stop the next one: its failure is written to sweep_report.txt with the screen at that moment, and the test fails at the end
 * naming every scenario that failed. Nothing here changes production code.
 *
 * Not driven here, and marked needs-a-device in the report instead of faked: the system folder picker (backup to a folder,
 * the restore screen's own words), a second phone (a real shared box import), and a real process kill.
 * Not drivable at all in this build: there is no cashbook edit path, and no screen that archives or deletes a customer.
 */
class SweepTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private var n = 0
    private var sc: ActivityScenario<MainActivity>? = null
    private val report = StringBuilder()
    private val failed = mutableListOf<String>()
    private val YER = "ر.ي"
    private val SAR = "ر.س"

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
    private fun shot(name: String) {
        settle(); Thread.sleep(250)
        val bmp: Bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val bytes = java.io.ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        saveFile("sweep_%02d_%s.png".format(++n, name), bytes)
    }
    private fun say(s: String) { report.append(s).append('\n') }
    private fun has(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    private fun waitTag(tag: String, ms: Long = 30_000) {
        try { rule.waitUntil(minOf(ms, 2_000L)) { has(tag) } }
        catch (_: Throwable) {
            // The cashbook's jewel cards are the last item of its lazy list since f81135b, so on a small screen they are not composed
            // until the list is moved and a bare wait never sees them: S05 waited 30 s for cash_card_balance in run 48938910552.
            // A precise scroll, not a fling: one fling travels about 1550 px on this list, past the thing being waited for
            // (run 48962666013).
            runCatching { rule.preciseScrollTo(tag, "sweep") }
            settle()
            rule.waitUntil(ms) { has(tag) }
        }
    }
    private fun waitGone(tag: String, ms: Long = 10_000) =
        rule.waitUntil(ms) { rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
    private fun click(tag: String) {
        waitTag(tag)
        runCatching { rule.scrollToTag(tag, "sweep") }
        settle(); Thread.sleep(300)
        rule.tapTag(tag, "sweep"); settle()
    }
    private fun type(tag: String, text: String) { waitTag(tag); rule.typeTag(tag, text, "sweep"); settle() }
    private fun amount(text: String) {
        waitTag("amount_text")
        rule.clearTag("amount_text", "sweep")
        rule.typeTag("amount_text", text, "sweep"); settle()
    }
    private fun plain(s: String) = s.filter { it != '\u2066' && it != '\u2069' }
    private fun textsUnder(tag: String): List<String> {
        val out = mutableListOf<String>()
        fun walk(nd: androidx.compose.ui.semantics.SemanticsNode) {
            val k = androidx.compose.ui.semantics.SemanticsProperties.Text
            if (nd.config.contains(k)) nd.config[k].forEach { out += plain(it.text) }
            nd.children.forEach { walk(it) }
        }
        walk(rule.oneNodeWithTag(tag, "sweep", unmerged = true))
        return out
    }
    private fun rowsPresent(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun openBalanceSheet(rowTag: String) {
        if (!rowsPresent(rowTag)) { click("profile_balance") }
        rule.waitUntil(10_000) { rowsPresent(rowTag) }; settle()
    }
    private fun closeSheet(gone: String) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        waitGone(gone); settle()
    }
    private fun expectTexts(tag: String, expected: List<String>, what: String) {
        val got = textsUnder(tag)
        check(got == expected) { what + ": expected " + expected + ", the screen shows " + got }
    }
    /**
     * Does this text say the party owes? The owed label on its own, or the label followed by the figure it belongs to.
     *
     * A substring check cannot answer that any more: the credit label is «باقي الدين عنده», which contains the owed word
     * «دين عنده» inside it, so contains() read a correct credit card as a debt (run 48306616574, S02). The label has to start
     * the text, which the credit label does not.
     */
    private fun saysOwed(text: String): Boolean {
        val t = text.trim()
        return t == app.qayyid.export.Unsigned.ROW_OWED || t.startsWith(app.qayyid.export.Unsigned.ROW_OWED + " ")
    }
    /**
     * Every number in a text as the screen shows it, where a comma groups thousands: "1,250" is 1250, and 1250 is never
     * found inside 11250. A file is read by [csvNumbers] instead: in a CSV a comma is a cell boundary, so "500,750" in two
     * neighbouring cells is two figures, not five hundred and seventy-five thousand.
     */
    private fun numbers(text: String): List<java.math.BigDecimal> =
        Regex("""\d{1,3}(?:,\d{3})+(?:\.\d+)?|\d+(?:\.\d+)?""").findAll(plain(text)).map { it.value.replace(",", "").toBigDecimal() }.toList()
    private fun numbers(texts: List<String>) = texts.flatMap { numbers(it) }
    private fun has(nums: List<java.math.BigDecimal>, v: Long) = nums.any { it.compareTo(java.math.BigDecimal(v)) == 0 }
    /** The figures of a CSV file, read cell by cell: a figure counts where a cell holds it, never inside a longer run. */
    private fun needNumbers(where: String, csv: String, vararg want: Long) {
        val got = csvNumbers(csv)
        for (w in want) check(has(got, w)) { where + " lacks the number " + w + ": " + csv.take(500) }
    }
    /** The cells of a CSV text, quotes honoured, as parsed numbers. */
    private fun csvNumbers(text: String): List<java.math.BigDecimal> {
        val out = mutableListOf<java.math.BigDecimal>(); val cell = StringBuilder(); var q = false
        fun flush() { cell.toString().trim().replace(",", "").toBigDecimalOrNull()?.let { out += it }; cell.setLength(0) }
        for (ch in text.removePrefix("\uFEFF")) when {
            ch == '"' -> q = !q
            ch == ',' && !q -> flush()
            (ch == '\n' || ch == '\r') && !q -> flush()
            else -> cell.append(ch)
        }
        flush(); return out
    }
    private fun daysAgo(d: Long) = java.time.LocalDate.now().minusDays(d).toString()
    private fun id(r: DomainResult<String>): String { check(r is DomainResult.Ok) { "refused: " + r }; return (r as DomainResult.Ok).value }

    /** A clean book: files, prefs and cashbook deleted, onboarding done, empty Home. */
    private fun fresh() {
        runCatching { sc?.close() }
        val application = ctx as QayyidApp
        application.closeForSwap()
        application.prefs.sp.edit().clear().putBoolean("secure_screen", false).commit()
        val path = ctx.getDatabasePath(QayyidApp.DB_NAME)
        var tries = 0
        while (tries < 5) {
            ctx.deleteDatabase(QayyidApp.DB_NAME)
            listOf("", "-wal", "-shm", "-journal").forEach { File(path.path + it).delete() }
            if (!path.exists()) break
            android.os.SystemClock.sleep(300); tries++
        }
        check(!path.exists()) { "the book survived the delete" }
        listOf("cashbook.enc", "cashbook.enc.bak", "cashbook.enc.tmp", "cashbook.enc.corrupt").forEach { File(ctx.noBackupFilesDir, it).delete() }
        File(ctx.filesDir, "qayyid_cashbook.json").delete()
        sc = ActivityScenario.launch(MainActivity::class.java)
        rule.waitUntil(20_000) { has("start") || has("add_first") }
        if (has("start")) { click("start"); waitTag("mode_choice_business"); click("mode_choice_business"); waitTag("shop_name"); type("shop_name", "بقالة الأمل"); click("continue") }
        waitTag("add_first")
    }

    private fun scenario(num: Int, name: String, body: () -> Unit) {
        val tag = "S%02d %s".format(num, name)
        try { body(); say("PASS  " + tag) }
        catch (e: Throwable) {
            failed += tag
            say("FAIL  " + tag + " : " + (e.message ?: e.javaClass.simpleName).take(500))
            runCatching { shot("S%02d_FAILED".format(num)) }
        }
    }

    /**
     * A list row that can sit below the fold: scroll the list to it first, then wait.
     *
     * A bare waitTag on a row only passes when the list happened to compose it, which is luck rather than the state the case built.
     */
    private fun revealRow(listTag: String, rowTag: String) {
        if (!has(rowTag)) runCatching { rule.onNodeWithTag(listTag).performScrollToNode(androidx.compose.ui.test.hasTestTag(rowTag)) }
        settle()
        waitTag(rowTag)
    }

    private fun addCustomerViaUi(name: String) {
        click("add_first"); waitTag("party_name"); type("party_name", name); click("save"); waitTag("profile_balance")
    }
    private fun record(tile: String, tag: String, value: String) {
        click_tile(tile); waitTag(tag); click(tag); amount(value); click("save")
        waitTag("saved_title"); click("done"); waitTag("profile_balance")
    }
    private fun click_tile(title: String) { rule.tapFirstText(title, "sweep"); settle() }

    /** The system Back, the way the other suites press it: the cashbook ledger closes on it and the keyboard goes first. */
    private fun back() {
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        settle(); Thread.sleep(300); settle()
    }

    @Test fun sweepScenarios() {
        scenario(1, "customer debt then part payment, word and figure") {
            fresh(); addCustomerViaUi("عميل الاختبار"); shot("s01_a_new_customer")
            record("تسجيل حركة", "profile_debt", "1250"); shot("s01_b_debt_1250_saved")
            record("تسجيل حركة", "profile_payment", "500"); shot("s01_c_payment_500_saved")
            // The direction lives in the header now that the rows under it are bare, so this case reads the header for the word
            // and the row for the figure: a debt card says "باقي الدين عنده" and its row carries 750 and the currency alone.
            val collapsedDebt = textsUnder("profile_balance")
            check(collapsedDebt.contains(app.qayyid.S.remainingWord(true, 75_000L))) { "the card header does not name the debt: " + collapsedDebt }
            check(collapsedDebt.none { saysOwed(it) }) { "the collapsed card repeats the header's word on a row: " + collapsedDebt }
            check(collapsedDebt.any { it == "750 " + YER }) { "the collapsed card is not the figure alone under the header: " + collapsedDebt }
            openBalanceSheet("bal_YER"); shot("s01_d_balance_open")
            expectTexts("bal_YER", listOf("750", YER), "owed row after debt 1,250 and payment 500: the figure alone under the header")
            check(textsUnder("bal_YER").none { saysOwed(it) }) { "the open card repeats the header's word on a row: " + textsUnder("bal_YER") }
            closeSheet("bal_YER")
            val st = (ctx as QayyidApp).store()
            val pid = st.snapshot().parties.first().id
            check(st.snapshot().balance(pid, Side.RECEIVABLE, "YER") == 75_000L) { "ledger balance is not 750.00" }
            // statement numbers for this customer, from the real export
            val f = StatementExport.csv(st.snapshot(), pid, Side.RECEIVABLE, "YER", daysAgo(0))
            check(f != null) { "no statement file" }
            val csv = String(f!!.bytes, Charsets.UTF_8); saveFile("sweep_s01_statement.csv", f.bytes)
            needNumbers("statement", csv, 1250, 500, 750)
            // The payment row cell by cell, not only "the figures are somewhere in the file": the payment belongs in the
            // payment column with the debt cell empty. Split on the delimiter alone, so a value that starts grouping
            // (1,250) would break the cell count here instead of passing as a substring somewhere in the file.
            // The CSV's second column is the entry reference, so the row is found by its date and its label in the third cell, and the
            // expected row carries the reference between them. The reference is this book's own and is read off the file, never guessed.
            val s01Pay = csv.removePrefix("\uFEFF").lines().map { it.split(",") }
                .single { it.size > 2 && it[0] == app.qayyid.export.StatementCsv.dateText(daysAgo(0)) && it[2] == app.qayyid.S.paymentWord(true) }
            check(s01Pay.size == 10) { "s01 payment row, cell count: " + s01Pay }
            check(Regex("""^P-\d+$""").matches(s01Pay[1])) { "s01: the reference cell is not this book's own label: " + s01Pay[1] }
            check(s01Pay == listOf(app.qayyid.export.StatementCsv.dateText(daysAgo(0)), s01Pay[1], app.qayyid.S.paymentWord(true), app.qayyid.S.currencyName("YER"), "", "500", "750", app.qayyid.export.Unsigned.ROW_OWED, "", "")) { "s01 payment row, cell by cell: " + s01Pay }
            // Cells 5 and 6 are the money columns: the debt cell (4) is empty on a payment row, and the reference took cell 1,
            // so the money moved one place right and an index list of 4 and 5 would test the empty debt cell instead.
            for (i in listOf(5, 6)) check(Regex("""\d+(?:\.\d+)?""").matches(s01Pay[i])) { "s01: a money cell carries no comma and no quoting: " + s01Pay[i] }
        }
        scenario(2, "overpayment: credit word and direction on open and collapsed card") {
            fresh(); addCustomerViaUi("عميل الرصيد")
            record("تسجيل حركة", "profile_debt", "1000")
            record("تسجيل حركة", "profile_payment", "1250"); shot("s02_a_overpaid")
            val collapsed = textsUnder("profile_balance")
            // Direction is the header's job now, so the header is what this case asserts: a credit card says «باقي رصيده» and
            // not the debt header, its row is the figure and the currency alone, and no row carries the owed word.
            check(collapsed.contains(app.qayyid.S.remainingWord(true, -25_000L))) { "collapsed card header does not name a credit: " + collapsed }
            check(!collapsed.contains(app.qayyid.S.remainingWord(true, 25_000L))) { "collapsed card header names a debt on a credit: " + collapsed }
            check(collapsed.any { it == "250 " + YER }) { "collapsed card row is not the figure alone: " + collapsed }
            check(!has(numbers(collapsed), 1250) && !has(numbers(collapsed), 1000)) { "collapsed card shows a figure that is not the credit: " + collapsed }
            check(collapsed.none { saysOwed(it) }) { "collapsed card says owed on a credit: " + collapsed }
            openBalanceSheet("bal_YER"); shot("s02_b_open_card")
            expectTexts("bal_YER", listOf("250", YER), "credit row on the open card: the figure alone under the header")
            closeSheet("bal_YER")
            val st = (ctx as QayyidApp).store()
            val pid = st.snapshot().parties.first().id
            check(st.snapshot().balance(pid, Side.RECEIVABLE, "YER") == -25_000L) { "ledger balance minor is " + st.snapshot().balance(pid, Side.RECEIVABLE, "YER") + ", expected -25000" }
        }
        scenario(3, "supplier credit purchase, part payment, statement") {
            // The supplier side is a role filter inside «بحث» now, and the add action sits on that screen and passes the chosen side.
            fresh(); click("tab_4"); click("menu_search"); waitTag("search_role_suppliers"); click("search_role_suppliers"); settle()
            waitTag("search_add_party"); click("search_add_party")
            waitTag("party_name"); type("party_name", "مورد الاختبار"); click("save"); waitTag("profile_balance"); shot("s03_a_new_supplier")
            record("تسجيل حركة", "profile_debt", "800"); shot("s03_b_purchase_800")
            record("تسجيل حركة", "profile_payment", "300"); shot("s03_c_payment_300")
            openBalanceSheet("bal_YER"); shot("s03_d_balance_open")
            expectTexts("bal_YER", listOf("500", YER), "payable row")
            closeSheet("bal_YER")
            val st = (ctx as QayyidApp).store()
            val pid = st.snapshot().parties.first { it.isSupplier }.id
            check(st.snapshot().balance(pid, Side.PAYABLE, "YER") == 50_000L) { "payable is not 500.00" }
            val f = StatementExport.csv(st.snapshot(), pid, Side.PAYABLE, "YER", daysAgo(0))!!
            val csv = String(f.bytes, Charsets.UTF_8); saveFile("sweep_s03_statement.csv", f.bytes)
            needNumbers("supplier statement", csv, 800, 300, 500)
            // Same cell-by-cell check on the supplier's side: the payment is in the payment column, the debt cell is empty.
            // Same shape as s01: the reference sits in the second cell, so the row is found by date and label and the expected row
            // carries the reference the file itself holds.
            val s03Pay = csv.removePrefix("\uFEFF").lines().map { it.split(",") }
                .single { it.size > 2 && it[0] == app.qayyid.export.StatementCsv.dateText(daysAgo(0)) && it[2] == app.qayyid.S.paymentWord(false) }
            check(s03Pay.size == 10) { "s03 payment row, cell count: " + s03Pay }
            check(Regex("""^P-\d+$""").matches(s03Pay[1])) { "s03: the reference cell is not this book's own label: " + s03Pay[1] }
            check(s03Pay[3] == app.qayyid.S.currencyName("YER") && s03Pay[4] == "" && s03Pay[5] == "300" && s03Pay[6] == "500") { "s03 payment row cells: " + s03Pay }
            // Same shift as s01: 5 and 6 are the money columns, 4 is the empty debt cell on a payment row.
            for (i in listOf(5, 6)) check(Regex("""\d+(?:\.\d+)?""").matches(s03Pay[i])) { "s03: a money cell carries no comma and no quoting: " + s03Pay[i] }
        }
        scenario(4, "two currencies agree on the profile card and the statement") {
            fresh()
            val st = (ctx as QayyidApp).store()
            val pid = id(st.addParty("عميل عملتين", null, true, false))
            check(st.addDebt(pid, Side.RECEIVABLE, "YER", 125_000, null, daysAgo(3)) is DomainResult.Ok)
            check(st.addDebt(pid, Side.RECEIVABLE, "SAR", 30_000, null, daysAgo(2)) is DomainResult.Ok)
            check(st.addPayment(pid, Side.RECEIVABLE, "SAR", 10_000, null, daysAgo(0)) is DomainResult.Ok)
            sc!!.close(); sc = ActivityScenario.launch(MainActivity::class.java)
            waitTag("card_receivable"); settle(); shot("s04_a_home")
            val homeCard = textsUnder("card_receivable")
            // Changed assertion: the collapsed card now carries one line per currency, so both figures are on its face. What must
            // still never happen is the two being added into one number, because nothing converts them.
            check(has(numbers(homeCard), 1250) && has(numbers(homeCard), 200)) { "collapsed home receivable card must show both currencies: " + homeCard }
            check(!has(numbers(homeCard), 1450)) { "the collapsed card must not add two currencies into one figure: " + homeCard }
            click("card_receivable"); settle(); shot("s04_a2_home_card_open")
            // The open card is a sheet in its own window: its rows live under page_card_receivable, while the tile keeps
            // card_receivable behind the sheet. Reading the tile here is what made a working card look like a missing currency.
            rule.waitUntil(10_000) { rowsPresent("page_card_receivable") }
            settle()
            val openCard = textsUnder("page_card_receivable")
            check(has(numbers(openCard), 1250) && has(numbers(openCard), 200)) { "opened home receivable card does not list 1,250 and 200: " + openCard }
            closeSheet("page_card_receivable")
            click("tab_4"); click("menu_search"); waitTag("search_role_customers"); click("search_role_customers"); settle()
            val s04Row = "search_party_" + pid
            revealRow("search_results", s04Row); click(s04Row); waitTag("profile_balance")
            // The rows below are bare, and bare is only right because the HEADER states the direction: both currencies are debts, so
            // the card has to say what remains owed on him. Without this, a card that named the credit side would still pass the two
            // bare rows, which is what "the figure alone" checks on its own can never catch.
            // Two currencies: the card says how many balances it holds and each row states its own direction (Fateh, 12 Dec 2026).
            check(textsUnder("profile_balance").contains(S.currenciesCount(2))) {
                "s04: the profile card header does not state the debt side the bare rows rely on: " + textsUnder("profile_balance")
            }
            check(!textsUnder("profile_balance").contains("باقي رصيده")) {
                "s04: the profile card names the credit side over two debts: " + textsUnder("profile_balance")
            }
            openBalanceSheet("bal_YER"); shot("s04_b_profile_open")
            // Each row carries its own direction word, its figure and its code: one merged node per row.
            val yerRow = textsUnder("bal_YER").joinToString(" ")
            check(yerRow.contains(app.qayyid.export.Unsigned.ROW_DEBT_ON_CUSTOMER) && yerRow.contains("1,250") && yerRow.contains(YER)) { "YER row: its own direction, its figure and its code: " + yerRow }
            val sarRow = textsUnder("bal_SAR").joinToString(" ")
            check(sarRow.contains(app.qayyid.export.Unsigned.ROW_DEBT_ON_CUSTOMER) && sarRow.contains("200") && sarRow.contains(SAR)) { "SAR row after a 100 payment on 300: its own direction, its figure and its code: " + sarRow }
            closeSheet("bal_YER")
            val f = StatementExport.csvCombined(st.snapshot(), pid, Side.RECEIVABLE, listOf("YER", "SAR"), daysAgo(0))!!
            val csvText = String(f.bytes, Charsets.UTF_8); saveFile("sweep_s04_combined.csv", f.bytes)
            val cells = csvNumbers(csvText)
            for (want in listOf(1250L, 300L, 100L, 200L)) check(has(cells, want)) { "combined statement lacks the cell " + want + ": " + csvText.take(500) }
        }
        scenario(5, "cashbook expense, delete through the screen, totals follow") {
            fresh()
            val cb = (ctx as QayyidApp).cashbook
                        // Both entries sit inside the current month on any day, because the screen opens on "this month": the income is on the
            // first of the month, the expense is today (on the first they share a day and the later write is listed first).
            cb.addEntry(CashKind.INCOME, "مبيعات", "YER", 200_000, java.time.LocalDate.now().withDayOfMonth(1).toString(), "sweep income")
            cb.addEntry(CashKind.EXPENSE, "نقل", "YER", 50_000, daysAgo(0), "sweep expense")
            val incomeId = cb.snapshot().entries.single { it.kind == CashKind.INCOME }.id
            val expenseId = cb.snapshot().entries.single { it.kind == CashKind.EXPENSE }.id
            // The Activity holds its cashbook snapshot from launch and only cashRun replaces it, so entries added straight to the
            // store need a fresh launch before the screen can show them.
            val stored = cb.snapshot().entries
            check(stored.size == 2 && stored.all { it.currency == "YER" }) { "entries in the store the Activity uses: " + stored.map { it.kind.name + ":" + it.currency + ":" + it.amountMinor } }
            runCatching { sc?.close() }; sc = ActivityScenario.launch(MainActivity::class.java)
            waitTag("tab_4")
            click("tab_4"); click("menu_cashbook")
            // The closing card grew three named rows, which pushed the balance card below the fold: scroll to it before waiting, the same
            // way the ledger card is reached below.
            runCatching { rule.preciseScrollTo("cash_card_balance", "sweep") }; settle()
            waitTag("cash_card_balance"); settle(); shot("s05_a_cashbook_before")
            // The period row above the cards wraps to two lines on a 320x640 screen, so the expenses card sits below the fold and
            // a LazyColumn has not composed it: reach it the way a person does, by scrolling, before reading it.
            runCatching { rule.preciseScrollTo("cash_card_expenses", "sweep") }; settle()
            waitTag("cash_card_expenses")
            val before = textsUnder("cash_card_expenses")
            check(has(numbers(before), 500)) { "expenses card does not show 500: " + before }
            check(has(numbers(textsUnder("cash_card_balance")), 1500)) { "balance card does not show 1,500: " + textsUnder("cash_card_balance") }
            // delete the manual expense through its own link and dialog
            // The ledger card sits below the fold, and a tap on a clipped node lands on whatever is under it: this tap landed in the
            // closing card's counted field, the keyboard came up and swallowed the rest of the case (run 49002268651). Scroll to the
            // card precisely first, the way the passing cashbook cases and the walkthrough do.
            runCatching { rule.preciseScrollTo("cash_card_ledger", "sweep") }; settle()
            // A coordinate tap on this card landed in the closing card's counted-cash field twice (runs 49002268651, 49025314815), so the
            // card is opened through its own click action, which cannot land anywhere else.
            waitTag("cash_card_ledger"); rule.clickActionTag("cash_card_ledger", "sweep"); settle(); shot("s05_b_ledger")
            waitTag("cash_delete_link")
            rule.tapFirstTag("cash_delete_link", "sweep"); settle(); shot("s05_c_delete_dialog")
            check(rule.onAllNodesWithText(S.cashDeleteTitle).fetchSemanticsNodes().isNotEmpty()) { "delete dialog title missing" }
            rule.tapTag("cash_delete_confirm", "sweep"); settle(); Thread.sleep(500); shot("s05_d_after_delete")
            val left = cb.snapshot().entries
            // The owner's own change (his commit f81135b): delete keeps the row and marks it cancelled, so nothing he entered
            // disappears from the ledger. This case used to assert the row was gone, which was the old behaviour, so the assertion
            // follows him: the row stays, it is marked, and only the row he deleted is marked.
            check(left.size == 2) { "entries after one delete: " + left.size + " - " + left.map { it.kind.name + ":" + it.amountMinor + ":" + it.cancelled } }
            check(left.single { it.id == expenseId }.cancelled) { "the deleted expense is not marked cancelled" }
            check(!left.single { it.id == incomeId }.cancelled) { "the income was cancelled with it: " + left.map { it.kind.name + ":" + it.cancelled } }
            // The totals must follow the cancellation: the cancelled expense counts nothing, and the balance is the income alone.
            repeat(3) { if (!has("cash_card_balance")) { back() } }
            waitTag("cash_card_balance"); settle()
            runCatching { rule.preciseScrollTo("cash_card_expenses", "sweep") }; settle()
            waitTag("cash_card_expenses")
            val afterExp = textsUnder("cash_card_expenses")
            check(!has(numbers(afterExp), 500)) { "the expenses card still counts the cancelled expense: " + afterExp }
            check(has(numbers(textsUnder("cash_card_balance")), 2000)) { "the balance card does not drop to 2,000 after the delete: " + textsUnder("cash_card_balance") }
            say("  S05 NOT DRIVABLE: editing a cashbook entry. There is no edit control and no store call for it in this build (CashbookStore has addEntry and deleteEntry only). Nothing to tag.")
        }
        scenario(6, "backup then restore brings back the ledger and the cashbook") {
            fresh()
            val qApp = ctx as QayyidApp
            val st = qApp.store(); val cb = qApp.cashbook
            val pid = id(st.addParty("عميل النسخة", null, true, false))
            check(st.addDebt(pid, Side.RECEIVABLE, "YER", 125_000, null, daysAgo(1)) is DomainResult.Ok)
            cb.addEntry(CashKind.INCOME, "مبيعات", "YER", 70_000, daysAgo(0), "backup income")
            val ctl = BackupController(qApp, app.qayyid.data.Mode.BUSINESS)
            val pw = "كلمة-سر-قوية-1".toCharArray(); val rk = ctl.newRecoveryKey()
            val buf = java.io.ByteArrayOutputStream()
            val (sum, ok) = ctl.export({ buf }, pw, rk, { buf.toByteArray() })
            check(ok) { "backup did not verify" }
            say("  S06 backup counts: " + sum.counts)
            shot("s06_a_home_before_damage")
            check(st.addDebt(pid, Side.RECEIVABLE, "YER", 99_900, null, daysAgo(0)) is DomainResult.Ok)
            cb.addEntry(CashKind.EXPENSE, "نقل", "YER", 10_000, daysAgo(0), "after backup")
            check(cb.snapshot().entries.size == 2)
            val staged = ctl.stage(buf.toByteArray(), Secret.Recovery(RecoveryKey.format(rk)))
            ctl.commit(staged)
            // No second applyPendingCashbook here: whatever commit left is what is asserted. The marker state is read as it is.
            val cash = qApp.cashbook.snapshot().entries
            val after = qApp.store().snapshot()
            check(after.balance(pid, Side.RECEIVABLE, "YER") == 125_000L) { "restored balance " + after.balance(pid, Side.RECEIVABLE, "YER") }
            check(cash.size == 1 && cash[0].amountMinor == 70_000L) { "restored cashbook: " + cash.map { it.kind.name + ":" + it.amountMinor } }
            runCatching { sc?.close() }; sc = ActivityScenario.launch(MainActivity::class.java)
            rule.waitUntil(20_000) { has("card_receivable") || has("pin_title") }; settle(); shot("s06_b_home_after_restore")
            say("  S06 NOT A KILL TEST: this runs commit in process and reads the state it leaves. A real process kill between the swap and the cashbook apply is not possible in this test; the unit tests (StagedCashbookTest, CashbookReplaceTest) cover the marker and the retry.")
            say("  S06 NEEDS-A-DEVICE (restore with the app open): restore from Backup with the cashbook holding other entries; the Home cashbook card and the Cashbook screen must show the restored book's entries and balance without closing the app. The fix (MainActivity reloads the cashbook after a restore) is not exercised by this test.")
            say("  S06 NEEDS-A-DEVICE (system folder picker). On a phone, to pass: More > Backup > pick a folder > the screen says the backup was saved; then Welcome or More > Restore > pick that file > enter the password > the restore screen lists the counts (parties, entries) and a cashbook line that says the backup's cashbook will replace this phone's; confirm > Home shows the backed-up balances and the Cashbook shows the backed-up entries, not the ones made after the backup.")
        }
        scenario(7, "shared box: export a day, import it as another phone") {
            fresh()
            class Id(override val deviceId: String, override val deviceName: String) : BoxIdentity {
                override var boxId: String? = null
                override var boxName: String = ""
            }
            val qApp = ctx as QayyidApp; val st = qApp.store()
            val pid = id(st.addParty("علي الصندوق", null, true, false))
            check(st.addDebt(pid, Side.RECEIVABLE, "YER", 125_000, null, daysAgo(0)) is DomainResult.Ok)
            val a = Id("dev-a", "هاتف أ"); val ca = SharedBoxController(ctx, st, a, Mode.BUSINESS)
            ca.createBox("صندوق الأمل")
            val text = ca.exportDay(java.time.LocalDate.now())
            check(text != null) { "the day exported nothing" }
            check(ca.changesIn(text!!) > 0) { "the exported day holds no changes" }
            // The file carries the party stamped when it was made; this rename is later, so mergeParties (SharedBox.kt:254-263,
            // "inc.updatedAt < here.updatedAt -> LOCAL_WINS") keeps the local name. The pause keeps the two stamps apart.
            Thread.sleep(20)
            check(st.editParty(pid, "علي الجديد", null) is DomainResult.Ok)
            val b = Id("dev-b", "هاتف ب"); b.boxId = a.boxId; b.boxName = a.boxName
            val outcome = SharedBoxController(ctx, st, b, Mode.BUSINESS).importText(text)
            val (sentence, bad) = importOutcomeText(true, outcome)
            check(!bad) { "import was refused with: " + sentence }
            check(st.snapshot().party(pid)?.name == "علي الجديد") { "after the import the party name is " + st.snapshot().party(pid)?.name + ", expected exactly علي الجديد (the later local rename wins over the older name in the file)" }
            runCatching { sc?.close() }; sc = ActivityScenario.launch(MainActivity::class.java)
            rule.waitUntil(20_000) { has("card_receivable") }; shot("s07_a_home_after_import")
            say("  S07 NEEDS-A-DEVICE (two phones). To pass: on phone A create a box and rename one customer today, send the day file; on phone B join the box with the code and open the file: the result says the customer changes were imported and no entries were added (the parties-only sentence), phone B shows the new name, and no balance on B changes. Then the same file again: the result says nothing new arrived.")
        }
        scenario(9, "a decimal amount typed on the real field") {
            fresh(); addCustomerViaUi("عميل الكسور")
            click_tile("تسجيل حركة"); waitTag("profile_debt"); click("profile_debt"); amount("12.5"); shot("s09_a_typed")
            click("save"); waitTag("saved_title"); shot("s09_b_saved"); click("done"); waitTag("profile_balance")
            // The row this case reads is bare, so the direction it must not state has to be stated by the header: one debt and no
            // credit, so the card names the debt side. Before this, the row check could only say which words were ABSENT.
            check(textsUnder("profile_balance").contains("باقي الدين عنده")) {
                "s09: the profile card header does not state the debt side the bare row relies on: " + textsUnder("profile_balance")
            }
            check(!textsUnder("profile_balance").contains("باقي رصيده")) {
                "s09: the profile card names the credit side over a debt: " + textsUnder("profile_balance")
            }
            val st = (ctx as QayyidApp).store()
            val pid = st.snapshot().parties.first().id
            check(st.snapshot().balance(pid, Side.RECEIVABLE, "YER") == 1_250L) { "12.5 became " + st.snapshot().balance(pid, Side.RECEIVABLE, "YER") + " minor" }
            openBalanceSheet("bal_YER"); shot("s09_c_balance")
            val row = textsUnder("bal_YER")
            check(row.size == 2 && row[1] == YER && numbers(row[0]).size == 1 && has(numbers(row[0]), 12).not() && numbers(row[0])[0].compareTo(java.math.BigDecimal("12.5")) == 0 && !row[0].contains(app.qayyid.export.Unsigned.ROW_OWED) && !row[0].contains(app.qayyid.export.Unsigned.ROW_CREDIT)) { "balance row after 12.5: " + row }; closeSheet("bal_YER")
        }
        scenario(11, "archive a customer who owes nothing, refuse one who owes (store level)") {
            fresh()
            val st = (ctx as QayyidApp).store()
            val zero = id(st.addParty("عميل صفر", null, true, false))
            val owes = id(st.addParty("عميل مدين", null, true, false))
            check(st.addDebt(owes, Side.RECEIVABLE, "YER", 125_000, null, daysAgo(0)) is DomainResult.Ok)
            check(st.deleteParty(zero, null) is DomainResult.Ok) { "a customer with no balance was refused" }
            val r = st.deleteParty(owes, null)
            check(r !is DomainResult.Ok) { "a customer who owes 1,250 was archived" }
            check(st.snapshot().balance(owes, Side.RECEIVABLE, "YER") == 125_000L) { "the debt changed after the refusal" }
            say("  S11 refusal result: " + r)
            say("  S11 NOT DRIVABLE on screen: no control in this build calls deleteParty (S.customerDelete and S.customerDeleteWarn exist as strings and are unused), so there is no archive button to tag. Adding one is a feature, not a tag. This scenario is store level only.")
            runCatching { sc?.close() }; sc = ActivityScenario.launch(MainActivity::class.java)
            rule.waitUntil(20_000) { has("card_receivable") }; shot("s11_a_home_after")
        }
        say("NEEDS-A-DEVICE S10 (covered by existing lock tests, a phone check is optional): set a PIN, press Home, wait longer than the lock delay, reopen: the PIN screen shows and the entry made before is not lost after the PIN.")
        say("NEEDS-A-DEVICE S12 (real process kill): start a new debt, type 1250 and a note, do not save, swipe the app away in recents, reopen and enter the PIN: the app opens on Home with no half-saved debt in the ledger; the unsaved entry is gone, and no balance changed.")
        saveFile("sweep_report.txt", report.toString().toByteArray())
        runCatching { sc?.close() }
        check(failed.isEmpty()) { "sweep scenarios failed: " + failed + "\n" + report }
    }
}
