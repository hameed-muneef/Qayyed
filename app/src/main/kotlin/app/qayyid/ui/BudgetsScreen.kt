package app.qayyid.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.S
import app.qayyid.data.BudgetStatementExport
import app.qayyid.data.CashItem
import app.qayyid.data.CashKind
import app.qayyid.data.ShareStatement
import app.qayyid.data.StatementFile
import app.qayyid.data.StatementSave
import app.qayyid.data.incomeInPeriod
import app.qayyid.data.itemsInCategory
import app.qayyid.data.spentInCategory
import app.qayyid.domain.Budgets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The lines grouped by the person responsible for them, across every budget.
 *
 * The responsible name has to be worth typing, and it only is if it answers a question he actually asks: "what is أمينة's share of
 * this month". A line with no name is not a person, so those lines are kept apart under [WITHOUT_NAME] rather than being hidden or
 * attributed to somebody.
 *
 * Pure: it takes the progress already computed for each budget, so the figures in this view and on the cards are the same ones.
 */
internal class PersonLines(val name: String, val currency: String, val rows: List<Pair<Budgets.Budget, Budgets.LineProgress>>) {
    val budgetedMinor: Long get() = rows.sumOf { it.second.budgetedMinor }
    val spentMinor: Long get() = rows.sumOf { it.second.spentMinor }
    val remainingMinor: Long get() = budgetedMinor - spentMinor
    companion object { const val WITHOUT_NAME = "" }
}

internal fun linesByPerson(progresses: List<Budgets.Progress>): List<PersonLines> {
    // A person is a person and a currency. A figure that added a YER line to a USD line was not money in either, and printing it in the
    // first line's currency was a number the app had no right to write (audit round 2, 17 Dec 2026). So one card per person per currency,
    // and a person with lines in two currencies appears twice, each figure true.
    val map = LinkedHashMap<Pair<String, String>, MutableList<Pair<Budgets.Budget, Budgets.LineProgress>>>()
    for (p in progresses) for (line in p.lines) {
        val who = line.line.responsible.trim()
        map.getOrPut(who to p.budget.currency) { mutableListOf() }.add(p.budget to line)
    }
    // Named people first, alphabetically, then their currencies; the unnamed ones last, because they are a gap to fill rather than a
    // person to ask.
    return map.entries
        .sortedWith(compareBy({ it.key.first.isEmpty() }, { it.key.first }, { it.key.second }))
        .map { (key, rows) -> PersonLines(key.first, key.second, rows) }
}

/**
 * «الميزانيات»: what he means to spend this period, against what the cashbook says he actually spent.
 *
 * The screen reads two things and invents nothing: the budgets themselves, and the cashbook's own expense rows for the same
 * currency and period. That is why a line has to name a category - the "spent" figure has to come from somewhere the ledger
 * already records, and a budget that counted its own separate spending would be a second book.
 *
 * What this slice is: budgets with their lines, the responsible person on each line, and spent against budget for the current
 * period. What it is not, and does not pretend to be: editing an existing budget, alerts when a line is passed, and charts.
 */
@Composable
fun BudgetsScreen(
    budgets: List<Budgets.Budget>,
    today: String,
    categories: List<String>,
    currencies: List<String>,
    /** The personal cashbook's rows: the one source of "spent", and what a line opens to when he taps it. */
    items: List<CashItem>,
    onAdd: (name: String, currency: String, period: Budgets.Period, lines: List<Budgets.Line>, done: (Int) -> Unit) -> Unit,
    /** Replace a saved budget in place. Same fields, same save path; the id is what makes it an edit rather than a second budget. */
    onEdit: (id: String, name: String, currency: String, period: Budgets.Period, lines: List<Budgets.Line>, done: (Int) -> Unit) -> Unit,
    onDelete: (id: String) -> Unit,
    /**
     * True when the budgets file is there and could not be read. It is not an empty book: the screen says so and offers no way to write,
     * because a save would replace the file it could not read (audit, 19 Dec 2026).
     */
    unreadable: Boolean = false,
    onBack: () -> Unit,
    bookName: String = S.appName,
) {
    var adding by remember { mutableStateOf(false) }
    // The budget being changed, if any. Editing reuses the same dialog prefilled, so there is one place a budget is written.
    var editing by remember { mutableStateOf<Budgets.Budget?>(null) }
    // What the screen says after a save. It is set only when the save came back true, so a failed save never claims success; a failure
    // keeps the dialog open and puts the reason in it instead.
    var savedLine by remember { mutableStateOf<String?>(null) }
    // The saved budget whose «إضافة بند» step is open, if any: lines are added there one at a time, and the list under the fields shows
    // each one as it lands (owner, 19 Dec 2026).
    var addLineTo by remember { mutableStateOf<Budgets.Budget?>(null) }
    // The step's own outcome, in the same three-way shape the editor uses: a file that cannot be read and a write that did not happen
    // are different sentences, and the step writes through the same onEdit the editor does (merged from main, 20 Dec 2026).
    var addLineOutcome by remember { mutableStateOf(app.qayyid.data.BUDGET_SAVED) }
    var saveOutcome by remember { mutableStateOf(app.qayyid.data.BUDGET_SAVED) }
    // The entries behind one line: the figure a merchant trusts is the one he can open. Null when nothing is open.
    var drill by remember { mutableStateOf<BudgetDrill?>(null) }
    // A budget can be removed. It holds no entries of its own - it is a lens over the cashbook - so deleting one never touches money.
    var doomed by remember { mutableStateOf<Budgets.Budget?>(null) }
    // The budget whose statement export sheet is open, if any.
    var exporting by remember { mutableStateOf<Budgets.Progress?>(null) }
    // «البنود» by budget, or «المسؤولون» by the person each line belongs to.
    var byPerson by remember { mutableStateOf(false) }
    // The budget warning arrives as a notification, so the permission it needs is asked for here, at the moment the reason is obvious to
    // him: his first budget exists and he can see what it is for. Asked once, guarded by its own pref flag, so a refusal is not asked
    // again on every visit; only the ask is ours, the prompt itself is the system's and carries the app name and nothing of ours.
    val mctx = androidx.compose.ui.platform.LocalContext.current
    val notifAsk = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
    // Asked on the next visit, never on the visit where the save happens: a system dialog thrown over the screen in the same frame the
    // first budget appears is what took the screen down in the instrumented case. So this is read once, at entry, and a screen that
    // opened empty never asks in that same composition.
    val hadBudgetsAtEntry = remember { budgets.isNotEmpty() }
    androidx.compose.runtime.LaunchedEffect(hadBudgetsAtEntry) {
        val q = mctx.applicationContext as app.qayyid.QayyidApp
        if (hadBudgetsAtEntry && android.os.Build.VERSION.SDK_INT >= 33 && !q.prefs.sp.getBoolean("budget_notif_asked", false) &&
            androidx.core.content.ContextCompat.checkSelfPermission(mctx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            q.prefs.sp.edit().putBoolean("budget_notif_asked", true).apply()
            notifAsk.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    // Every line's figures once, whichever view is showing: the by-person view needs them all at once, and computing them inside the
    // list's scope would be a composable call where only a list scope exists.
    val progresses = remember(budgets, today, items) {
        budgets.map { b -> Budgets.progress(b, today) { cat -> spentInCategory(items, b.currency, b.period, cat) } }
    }
    // The line about a restore that carried no budgets is shown on the restore result itself (BackupScreens), where he is
    // looking when it happens: a note that waited for this screen told a merchant who never opened it nothing at all.
    Column(Modifier.fillMaxSize().testTag("budgets_screen")) {
        TopBar(S.budgetsTitle, onBack)
        savedLine?.let { msg ->
            Text(
                msg,
                color = LocalTokens.current.teal,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag("budget_saved_banner"),
            )
            androidx.compose.runtime.LaunchedEffect(msg) {
                kotlinx.coroutines.delay(4000)
                savedLine = null
            }
        }
        if (unreadable) {
            // The file is there and could not be read. Said plainly, and nothing here writes: the empty state below belongs to a book that
            // genuinely has no budgets, and drawing it here would offer «ميزانية جديدة» over a file that already holds his budgets.
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    S.budgetsUnreadable,
                    color = LocalTokens.current.rust,
                    fontSize = 14.sp,
                    modifier = Modifier.testTag("budgets_unreadable"),
                )
            }
        } else if (budgets.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(S.budgetsEmpty, fontSize = 14.sp, modifier = Modifier.testTag("budgets_empty"))
            }
        }
        if (budgets.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = !byPerson, onClick = { byPerson = false }, label = { Text(S.budgetViewLines, fontSize = 12.sp) }, modifier = Modifier.testTag("budget_view_lines"))
                FilterChip(selected = byPerson, onClick = { byPerson = true }, label = { Text(S.budgetViewPeople, fontSize = 12.sp) }, modifier = Modifier.testTag("budget_view_people"))
            }
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f).testTag("budgets_list"),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (byPerson) {
                val groups = linesByPerson(progresses)
                // A view with nothing in it says so: a blank screen under the two chips reads as broken (his words, 19 Dec 2026). Two
                // sentences because the two states are different - no budgets at all, or budgets nobody is linked to.
                if (groups.isEmpty()) item(key = "people_empty") {
                    Text(
                        if (budgets.isEmpty()) S.budgetNoneYet else S.budgetNoLinkedBudgets,
                        color = LocalTokens.current.textSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("budget_people_empty"),
                    )
                }
                items(groups, key = { "who_" + it.name + "_" + it.currency }) { group ->
                    PersonCard(group, onEdit = { editing = it })
                }
            } else {
                items(budgets, key = { it.id }) { b ->
                    val p = remember(b, today, items) { Budgets.progress(b, today) { cat -> spentInCategory(items, b.currency, b.period, cat) } }
                    BudgetCard(
                        p = p,
                        today = today,
                        items = items,
                        onOpenLine = { line -> drill = BudgetDrill(b, listOf(line.category), line.category) },
                        onOpenBudget = { drill = BudgetDrill(b, Budgets.mergedLines(b).map { it.category }, b.name) },
                        onExport = { exporting = p },
                        onEdit = { editing = b },
                        onAddLine = { addLineTo = b },
                        onDelete = { doomed = b },
                    )
                }
            }
        }
        // No New Budget while the file could not be read: that button is the write that would replace it.
        if (!unreadable) Box(Modifier.fillMaxWidth().padding(20.dp, 4.dp, 20.dp, 16.dp)) {
            BigButton(S.budgetNew, "budget_new", Modifier.fillMaxWidth()) { adding = true }
        }
    }
    doomed?.let { b ->
        QayyidDialog(
            onDismiss = { doomed = null },
            title = S.budgetDelete,
            content = { Text(S.budgetDeleteWarn(b.name), fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = { doomed = null; onDelete(b.id) }, modifier = Modifier.testTag("budget_delete_confirm")) { Text(S.budgetDelete) }
            },
            dismissButton = { TextButton(onClick = { doomed = null }, modifier = Modifier.testTag("budget_delete_cancel")) { Text(S.back) } },
        )
    }
    drill?.let { d ->
        val b = d.budget
        // Every entry that counts toward this budget, not just one line's: the same set BudgetSpending sums - the budget's own currency,
        // inside its own period, in each of its categories, with the aggregator's automatic collection and settlement rows included.
        val rows = d.categories.flatMap { c -> itemsInCategory(items, b.currency, b.period, c) }.distinctBy { it.id }.sortedBy { it.dateIso }
        QayyidDialog(
            onDismiss = { drill = null },
            title = d.title,
            content = {
                // A budget can have more entries behind it than a dialog can draw: thirty qualifying rows in one month is an ordinary
                // shop's month, and QayyidDialog passes its content straight into AlertDialog's text slot (Surfaces.kt:593-604), which
                // does not scroll for you. Without this the last rows and the total line were not drawn at all rather than scrolled
                // away (owner's audit, 20 Dec 2026). The same modifier the budget editor, the export sheet and the add-lines step
                // already carry.
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("budget_drill"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (rows.isEmpty()) Text(S.budgetDrillEmpty, fontSize = 13.sp)
                    for (r in rows) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(app.qayyid.export.StatementCsv.dateText(r.dateIso), color = LocalTokens.current.textSecondary, fontSize = 12.sp)
                            Text(r.note ?: r.category, modifier = Modifier.weight(1f), fontSize = 13.sp)
                            Text(formatMoney(r.amountMinor, b.currency), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Text(S.budgetDrillTotal + " " + formatMoney(rows.sumOf { it.amountMinor }, b.currency), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            },
            confirmButton = { TextButton(onClick = { drill = null }, modifier = Modifier.testTag("budget_drill_close")) { Text(S.back) } },
            dismissButton = {},
        )
    }
    if (adding) {
        BudgetDialog(
            today = today,
            categories = categories,
            currencies = currencies,
            items = items,
            existing = null,
            hasSpending = false,
            saveOutcome = saveOutcome,
            onDismiss = { adding = false; saveOutcome = app.qayyid.data.BUDGET_SAVED },
            onSave = { name, currency, period, lines, done ->
                saveOutcome = app.qayyid.data.BUDGET_SAVED
                onAdd(name, currency, period, lines) { outcome ->
                    done(outcome)
                    if (outcome == app.qayyid.data.BUDGET_SAVED) { adding = false; savedLine = S.budgetSaved } else saveOutcome = outcome
                }
            },
        )
    }
    editing?.let { b ->
        // The lock is the card's own figure, not a second rule: the currency is locked exactly when the spent figure the card draws is above
        // zero. That figure is every line's spending in the budget's own currency inside its period, so a row in another currency or
        // outside the period cannot lock it. If the card says 0, the currency is still his to change.
        val spentForLock = remember(b, today, items) {
            Budgets.progress(b, today) { cat -> spentInCategory(items, b.currency, b.period, cat) }.spentMinor
        }
        BudgetDialog(
            today = today,
            categories = categories,
            currencies = currencies,
            items = items,
            existing = b,
            hasSpending = spentForLock > 0,
            saveOutcome = saveOutcome,
            onDismiss = { editing = null; saveOutcome = app.qayyid.data.BUDGET_SAVED },
            onSave = { name, currency, period, lines, done ->
                saveOutcome = app.qayyid.data.BUDGET_SAVED
                onEdit(b.id, name, currency, period, lines) { outcome ->
                    done(outcome)
                    if (outcome == app.qayyid.data.BUDGET_SAVED) { editing = null; savedLine = S.budgetSaved } else saveOutcome = outcome
                }
            },
        )
    }
    addLineTo?.let { b0 ->
        // The step he asked for: the saved budget's own lines, added one at a time and visible under the fields as they land (owner,
        // 19 Dec 2026). The budget is read back from the list, so a line that has just been saved is the one drawn here.
        val current = budgets.firstOrNull { it.id == b0.id } ?: b0
        BudgetAddLinesDialog(
            budget = current,
            categories = categories,
            saveOutcome = addLineOutcome,
            onAddLine = { line, done ->
                addLineOutcome = app.qayyid.data.BUDGET_SAVED
                onEdit(current.id, current.name, current.currency, current.period, current.lines + line) { outcome ->
                    done(outcome)
                    if (outcome == app.qayyid.data.BUDGET_SAVED) savedLine = S.budgetLineAdded else addLineOutcome = outcome
                }
            },
            onDismiss = { addLineTo = null; addLineOutcome = app.qayyid.data.BUDGET_SAVED },
        )
    }
    exporting?.let { p ->
        BudgetExportDialog(
            progress = p,
            items = items,
            today = today,
            bookName = bookName,
            onDismiss = { exporting = null },
        )
    }
}

/**
 * One person across every budget: what his lines add up to, and each line with the budget it belongs to.
 *
 * [onEdit] opens the same editor the budget card opens. Without it this view was a dead end - a person's lines, each naming its budget,
 * and no way to change any of them, which is the other half of "I cannot add a line once the budget is saved" (19 Dec 2026). The
 * control sits on the line it belongs to, because a person can have lines in several budgets and a single edit button at the top would
 * have to guess which one he meant.
 */
@Composable
private fun PersonCard(group: PersonLines, onEdit: (Budgets.Budget) -> Unit) {
    val t = LocalTokens.current
    Card {
        Column(Modifier.fillMaxWidth().testTag("budget_person_" + (if (group.name.isEmpty()) "none" else group.name) + "_" + group.currency), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (group.name.isEmpty()) S.budgetNoResponsible else group.name, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    // The card is one person in one currency, and says which: a name with lines in two currencies is two cards.
                    Text(S.currencyName(group.currency), color = t.textSecondary, fontSize = 11.5.sp, modifier = Modifier.testTag("budget_person_currency_" + (if (group.name.isEmpty()) "none" else group.name) + "_" + group.currency))
                }
                Text(
                    if (group.remainingMinor >= 0L) S.budgetRemaining + " " + formatMoney(group.remainingMinor, group.currency)
                    else S.budgetOver + " " + formatMoney(-group.remainingMinor, group.currency),
                    color = if (group.remainingMinor >= 0L) t.teal else t.rust,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            // A person can hold two lines of one budget (two categories he is responsible for), and the edit control belongs to the
            // budget, not to the line: drawn per line it produced two nodes with one tag and the harness refused it (run 50464602621).
            val budgetsSeen = HashSet<String>()
            for ((b, line) in group.rows) {
                // True on the first row of each budget and false on the rest, so the control is drawn once per budget.
                val firstRowOfBudget = budgetsSeen.add(b.id)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(line.line.category, color = t.text, fontSize = 13.5.sp)
                        Text(b.name, color = t.textSecondary, fontSize = 11.5.sp)
                    }
                    Text(
                        formatMoney(line.spentMinor, b.currency) + " / " + formatMoney(line.budgetedMinor, b.currency),
                        color = if (line.over) t.rust else t.text,
                        fontSize = 12.5.sp,
                        fontWeight = if (line.over) FontWeight.Bold else FontWeight.Normal,
                    )
                    if (firstRowOfBudget) {
                        TextButton(
                            onClick = { onEdit(b) },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            // The card's own identity goes into the tag: one budget can appear in two cards (a line under a person and a
                            // line under nobody), and a tag shared by two cards is a control the harness cannot tell apart - 2 nodes on
                            // run 50469225130. The card tag at the top of this composable uses the same person-and-currency key.
                            modifier = Modifier.testTag(
                                "budget_person_edit_" + (if (group.name.isEmpty()) "none" else group.name) + "_" + group.currency + "_" + b.id
                            ),
                        ) { Text(S.budgetEdit, fontSize = 11.5.sp, maxLines = 1) }
                    }
                }
            }
        }
    }
}

/** One open drill-down: the budget, the categories whose entries count toward it, and the title the sheet carries. */
private data class BudgetDrill(val budget: Budgets.Budget, val categories: List<String>, val title: String)

/** One budget as he reads it: clean 2-row header (full-width name + period + remaining days + currency badge, then actions), the line saying its spend comes from the cashbox, daily allowance, progress bar, per-line mini bars, and the unbudgeted spending indicator. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BudgetCard(
    p: Budgets.Progress,
    today: String,
    items: List<CashItem>,
    onOpenLine: (Budgets.Line) -> Unit,
    onOpenBudget: () -> Unit,
    onExport: () -> Unit,
    onEdit: () -> Unit,
    /** «إضافة بند» on the card itself: the separate step in which lines are added one at a time (owner, 19 Dec 2026). */
    onAddLine: () -> Unit,
    onDelete: () -> Unit,
) {
    val t = LocalTokens.current
    val b = p.budget
    val daysLeft = remember(today, b.period) {
        if (today in b.period.start..b.period.end) {
            runCatching {
                (java.time.temporal.ChronoUnit.DAYS.between(
                    java.time.LocalDate.parse(today),
                    java.time.LocalDate.parse(b.period.end),
                ) + 1L).toInt().coerceAtLeast(1)
            }.getOrDefault(0)
        } else 0
    }
    val unbudgetedMinor = remember(b, items) {
        val cats = b.lines.map { it.category }.toSet()
        items.filter {
            it.kind == CashKind.EXPENSE && !it.cancelled && it.currency == b.currency &&
                b.period.contains(it.dateIso) && it.category !in cats
        }.sumOf { it.amountMinor }
    }
    // What the plan is measured against, from the same rows the spending side reads: the income recorded in this budget's own currency
    // inside its own period. No conversion, and nothing from another book - the list handed to this screen is the book he is standing in.
    val incomeMinor = remember(b, items) { incomeInPeriod(items, b.currency, b.period, today) }
    Card {
        Column(Modifier.fillMaxWidth().testTag("budget_card_" + b.id), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            // Row 1: Full-width budget title + date range (+ remaining days when active) + subtle currency badge
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        b.name,
                        color = t.text,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        app.qayyid.export.StatementCsv.dateText(b.period.start) + " — " + app.qayyid.export.StatementCsv.dateText(b.period.end) +
                            (if (daysLeft > 0) " · " + S.budgetDaysLeft(daysLeft) else ""),
                        color = t.textSecondary,
                        fontSize = 11.5.sp,
                    )
                }
                // Full Arabic currency name, matching the dialog's currency picker.
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = t.bg,
                    border = BorderStroke(1.dp, t.border),
                ) {
                    Text(
                        app.qayyid.S.currencyName(b.currency),
                        color = t.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            // Row 2: Organized action bar (Quick + مصروف, Export statement, Edit, Delete) — FlowRow wraps cleanly on narrow / large-font screens
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = t.bg,
                    border = BorderStroke(1.dp, t.border),
                    modifier = Modifier.testTag("budget_export_" + b.id).clickable(onClick = onExport),
                ) {
                    Text(
                        "↗ " + S.budgetExport,
                        color = t.text,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
                // «إضافة بند» where he looks for it. He said the way through «تعديل الميزانية» is not what he wants (19 Dec 2026), so this
                // is its own action in the same row, in the accent colour the quick-expense control uses rather than the plain one the
                // editor control wears: it opens the step where lines are added one at a time.
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = t.tealTint,
                    border = BorderStroke(1.dp, t.teal.copy(alpha = 0.35f)),
                    modifier = Modifier.testTag("budget_add_line_action_" + b.id).clickable(onClick = onAddLine),
                ) {
                    Text(
                        S.budgetAddLine,
                        color = t.teal,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
                TextButton(
                    onClick = onEdit,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("budget_edit_" + b.id),
                ) { Text(S.budgetEdit, fontSize = 12.sp, maxLines = 1) }
                TextButton(
                    onClick = onDelete,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("budget_delete_" + b.id),
                ) { Text(S.budgetDelete, color = t.rust, fontSize = 12.sp, maxLines = 1) }
            }
            // Whether there was anything to count at all, asked with the same predicate the drill opens with: a row in this budget's
            // own currency, inside its own period, in one of its own categories. It used to ask for any category, so a budget whose
            // lines are all groceries and whose only spend this month was fuel said «لم يُنفق شيء بعد» was not the case while its sheet
            // opened empty - the card implying rows the drill did not have (audit, 20 Dec 2026). A currency the cashbook has no rows in
            // made the card say «0 / X» and «لم يُنفق شيء بعد», which is a claim about his spending the app cannot support
            // (audit round 2, 17 Dec 2026).
            val counted = b.lines.any { line -> itemsInCategory(items, b.currency, b.period, line.category).isNotEmpty() }
            // A budget saved by name alone has no figures to draw: «0 / 0» and a bar at zero would say a line exists and nothing was spent
            // against it, which is a claim about a line that is not there. Until the first line lands, the card is its name, its period, its
            // currency and its actions (owner, 19 Dec 2026).
            if (b.lines.isNotEmpty()) {
            // Spent of budgeted, then what is left - or how much past it he is, as a clear label rather than a hidden sign.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                // The figure he trusts is the one he can open: the spend half opens every cashbox entry that counts toward this budget
                // (owner, 19 Dec 2026: «طيب اجعل الربط بينهم منطقي»). One tap, and the rows behind the number are on the glass.
                Text(
                    formatMoney(p.spentMinor, b.currency) + " / " + formatMoney(p.budgetedMinor, b.currency),
                    color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("budget_spent_" + b.id).clickable(onClick = onOpenBudget),
                )
                Text(
                    if (p.remainingMinor >= 0) S.budgetRemaining + " " + formatMoney(p.remainingMinor, b.currency)
                    else S.budgetOver + " " + formatMoney(-p.remainingMinor, b.currency),
                    color = if (p.remainingMinor >= 0) t.teal else t.rust,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("budget_remaining_" + b.id),
                )
            }
            // The lines come before the summary: they are the payload he reads and acts on, and on a 320dp screen a card that put
            // the income figures, the bar and the elapsed sentence above them pushed every line row out of the window (runs
            // 50918597486 and 50925702126, main's decision 22 Dec 2026). The figures and the bar stay on the card, below the lines.
            for (line in p.lines) {
                val linePermille = if (line.budgetedMinor <= 0L) {
                    if (line.spentMinor > 0L) 1000 else 0
                } else {
                    ((line.spentMinor * 1000L) / line.budgetedMinor).toInt()
                }
                val level = app.qayyid.domain.BudgetWarnings.levelOf(line.spentMinor, line.budgetedMinor)
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        Modifier.weight(1f).clickable { onOpenLine(line.line) },
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(line.line.category, color = t.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                // Who is responsible for this line. A name he typed, not necessarily a customer in the book.
                                if (line.line.responsible.isNotBlank()) Text(line.line.responsible, color = t.textSecondary, fontSize = 11.5.sp, modifier = Modifier.testTag("budget_who_" + b.id + "_" + line.line.category))
                            }
                            Text(
                                formatMoney(line.spentMinor, b.currency) + " / " + formatMoney(line.budgetedMinor, b.currency),
                                color = if (line.over) t.rust else t.text,
                                fontSize = 13.sp,
                                fontWeight = if (line.over) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.testTag("budget_line_" + b.id + "_" + line.line.category),
                            )
                            // A line whose category has no rows behind it. The category is free text and the match is exact, so a typo and a
                            // category he simply has not spent in look the same - and the card used to imply the whole amount was still to spend
                            // (audit round 2, 17 Dec 2026). It says there is nothing behind the line instead.
                            if (counted && itemsInCategory(items, b.currency, b.period, line.line.category).isEmpty()) Text(
                                S.budgetLineNoRows,
                                color = t.textSecondary,
                                fontSize = 11.sp,
                                modifier = Modifier.testTag("budget_norows_" + b.id + "_" + line.line.category),
                            )
                            // The warning on the card itself, at the same two thresholds the notification uses, from the same function: a card
                            // that said "fine" while a notification said "passed" would be worse than either alone.
                            if (level != app.qayyid.domain.BudgetWarnings.Level.NONE) Text(
                                if (level == app.qayyid.domain.BudgetWarnings.Level.PASSED) S.budgetTagOver else S.budgetTagEighty,
                                color = if (level == app.qayyid.domain.BudgetWarnings.Level.PASSED) t.rust else t.amber,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.testTag("budget_warn_" + b.id + "_" + line.line.category),
                            )
                        }
                        BudgetBar(spentPermille = linePermille, elapsedPermille = p.elapsedPermille, barHeight = 5.dp)
                    }
                }
            }
            // Where the figure comes from, in one line: a budget holds no money of its own, so the spend is the cashbox's.
            Text(S.budgetSpendFromCashbook, color = t.textSecondary, fontSize = 11.5.sp, modifier = Modifier.testTag("budget_spend_source_" + b.id))
            // The three figures the plan is judged by, on the card itself: the period's income, the total planned, and what is left of the
            // income once everything planned is set aside. The last one is income - planned and not Progress.remainingMinor, which is
            // planned - spent: they answer different questions and a card that showed one under the other's label would be a wrong number
            // (21 Dec 2026).
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // The cell keeps the signed figure: income 10,000 with 12,000 planned has to reconcile as -2,000, or the three
                // numbers on the card stop adding up and it reads as a bug even when the line under them is right (main's read,
                // 22 Dec 2026). The gap is not said twice: the line below says it in words, without repeating the figure.
                // A period that has ended is read as of its last day: a cancellation dated after that day is not in these figures, and
                // the same month read on the cashbox (which applies present cancellation status) can differ. The label says which reading
                // this is instead of changing either calculation to match the other (main, 22 Dec 2026).
                if (p.ended) Text(S.budgetAsOfPeriodEnd, color = t.textSecondary, fontSize = 10.sp, modifier = Modifier.testTag("budget_as_of_end_" + b.id))
                for (fig in listOf(
                    Triple(S.budgetIncomeOfPeriod, incomeMinor, "budget_income_"),
                    Triple(S.budgetPlanned, p.budgetedMinor, "budget_planned_"),
                    Triple(S.budgetIncomeLeft, incomeMinor - p.budgetedMinor, "budget_income_left_"),
                )) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        // Neither the label nor the figure is cut: at font scale 2.0 on a 320dp card each cell is about 79dp, and a
                        // one-line financial figure with no room loses digits or loses the currency without saying so (Moneef's
                        // measurement, 22 Dec 2026). Both wrap, and the value takes the second line when it needs one.
                        Text(fig.first, color = t.textSecondary, fontSize = 10.5.sp, softWrap = true)
                        Text(
                            formatMoney(fig.second, b.currency),
                            color = if (fig.third == "budget_income_left_" && fig.second < 0L) t.rust else t.text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            softWrap = true,
                            modifier = Modifier.testTag(fig.third + b.id),
                        )
                    }
                }
            }
            // A plan above the income is said plainly and changes nothing: the save path, the lines and the money are exactly what they
            // were. Income is recorded late in this app - a collection carries the date he types - so refusing the plan would refuse one
            // that is right (main's decision, 21 Dec 2026; the domain keeps reporting facts, Budgets.kt:21-22).
            // A period with no income recorded yet is not a period whose plan exceeds its income: on the first day of any week or
            // month incomeMinor is 0 and every budget would warn, which is the noise this feature's own note argues against. No
            // income, no warning; the three figures still show (audit, 22 Dec 2026).
            // A period that has ended says nothing about its plan and its income: the same noise as a notification about a closed
            // month, on the same screen (audit, 22 Dec 2026).
            if (showsOverIncomeWarning(incomeMinor, p.budgetedMinor, p.ended)) Text(
                S.budgetOverIncomeWords,
                color = t.rust,
                fontSize = 11.5.sp,
                modifier = Modifier.testTag("budget_over_income_" + b.id),
            )
            // Daily safe allowance when the period is active and budget still has money remaining
            if (daysLeft > 0 && p.remainingMinor > 0L) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = t.bg,
                    border = BorderStroke(1.dp, t.border),
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(S.budgetDailyAllowance, color = t.textSecondary, fontSize = 11.5.sp)
                        Text(
                            formatMoney(p.remainingMinor / daysLeft.toLong(), b.currency),
                            color = t.teal,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            BudgetBar(spentPermille = p.spentPermille, elapsedPermille = p.elapsedPermille)
            // The clock, said in words as well as drawn: 80% spent in week one is a different message from 80% on the 28th.
            Text(
                budgetStateSentence(p.ended, counted, p.state, p.elapsedPermille),
                color = if (counted && p.state == Budgets.State.OVER) t.rust else t.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.testTag("budget_state_" + b.id),
            )
            }
            if (unbudgetedMinor > 0L) {
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = t.amberTint,
                    border = BorderStroke(1.dp, t.amber.copy(alpha = 0.28f)),
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(S.budgetUnbudgeted, color = t.amber, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(formatMoney(unbudgetedMinor, b.currency), color = t.amber, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

/** The two bars in one track: how much of the period has passed (with a vertical pace marker), and how much of the budget is spent (calm teal <80%, calm amber 80-100%, calm rust >100%). */
@Composable
private fun BudgetBar(spentPermille: Int, elapsedPermille: Int, barHeight: Dp = 10.dp) {
    val t = LocalTokens.current
    val fillColor = when {
        spentPermille > 1000 -> t.rust
        spentPermille >= 800 -> t.amber
        else -> t.teal
    }
    val elapsedFrac = elapsedPermille.coerceIn(0, 1000) / 1000f
    val markerColor = t.textSecondary.copy(alpha = 0.55f)
    Box(
        Modifier
            .fillMaxWidth()
            .height(barHeight)
            .background(t.border, RoundedCornerShape(6.dp))
            .drawWithContent {
                drawContent()
                if (elapsedPermille in 1..999) {
                    val x = if (layoutDirection == LayoutDirection.Rtl) size.width * (1f - elapsedFrac) else size.width * elapsedFrac
                    drawLine(
                        color = markerColor,
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = 2.dp.toPx(),
                    )
                }
            },
    ) {
        // The elapsed share is the faint band; the spent share is the solid one on top. Spent past elapsed is what "ahead" means.
        Box(Modifier.fillMaxWidth(elapsedFrac).height(barHeight).background(t.lavTint, RoundedCornerShape(6.dp)))
        Box(Modifier.fillMaxWidth(spentPermille.coerceIn(0, 1000) / 1000f).height(barHeight).background(fillColor, RoundedCornerShape(6.dp)))
    }
}

/**
 * The smallest thing that makes a budget: a name, one currency, a period, and its lines.
 *
 * The period starts as this month and can be typed as any span, because the period is a property of the budget rather than "the
 * month" - a school term is the same object with different dates. The lines are added one at a time in the dialog; editing a saved
 * budget is the next piece and is not in this slice.
 */
@Composable
private fun BudgetDialog(
    today: String,
    categories: List<String>,
    currencies: List<String>,
    /** The book's cashbook rows, the same list the card measures against: the income side of the plan is read from it, here and on the card. */
    items: List<CashItem>,
    /** The budget being changed, or null when this is a new one. One dialog for both, so a save is written in one place. */
    existing: Budgets.Budget?,
    /** True once spending has been counted against the saved budget: its currency is then shown and locked, with the reason under it. */
    hasSpending: Boolean,
    /** What the last save answered: saved, unreadable, or a write that failed. The dialog stays open and says which. */
    saveOutcome: Int,
    onDismiss: () -> Unit,
    onSave: (name: String, currency: String, period: Budgets.Period, lines: List<Budgets.Line>, done: (Int) -> Unit) -> Unit,
) {
    // The outcome this dialog is showing: the caller's answer, and then whatever the save it just made answers.
    var shownOutcome by remember(saveOutcome) { mutableStateOf(saveOutcome) }
    var name by remember(existing) { mutableStateOf(existing?.name ?: "") }
    var currency by remember(existing) { mutableStateOf(existing?.currency ?: currencies.firstOrNull().orEmpty()) }
    var start by remember(existing) { mutableStateOf(existing?.period?.start ?: Budgets.monthOf(today).start) }
    var end by remember(existing) { mutableStateOf(existing?.period?.end ?: Budgets.monthOf(today).end) }
    var category by remember { mutableStateOf(categories.firstOrNull().orEmpty()) }
    var amount by remember { mutableStateOf("") }
    // Where the caret sits in the amount field once the thousands separators are in. Kept beside the text because grouping moves the
    // characters under the caret, and a field that only stores the string jumps it to the end on every keystroke.
    var amountSel by remember { mutableStateOf(TextRange(0)) }
    // A keystroke that would have changed the number, and a figure above the ledger's cap, are refused here and said under the
    // field: the field keeps exactly what he typed, and nothing is deleted or rounded under his eyes (Hameed, 21 Dec 2026).
    var amountRefused by remember { mutableStateOf(false) }
    // Which cause refused the last keystroke, so the line under the field names it instead of one sentence for four faults.
    var refusalText by remember { mutableStateOf("") }
    var amountTooLarge by remember { mutableStateOf(false) }
    var who by remember { mutableStateOf("") }
    var lines by remember(existing) { mutableStateOf(existing?.lines ?: emptyList()) }
    var bad by remember { mutableStateOf(false) }
    // The sign he asked for after adding a line: it says the line went into the list, and it clears as soon as he types again.
    var lineAdded by remember { mutableStateOf(false) }
    // What was just added, in its own words: «تمت إضافة البند» says a line happened, not which one, and he said the add was
    // invisible (Hameed, 22 Dec 2026). This holds the category and the figure so the confirmation can name them.
    var lastAdded by remember { mutableStateOf("") }
    // The amount field takes the focus back after an add, so the next line is a keypad away rather than a scroll away.
    val amountFocus = remember { FocusRequester() }
    // The amount is the field he came to fill and at font scale 2.0 it sits below the fold. Asking for focus when the sheet opens scrolls
    // it into view and brings the keyboard up, so it is visible without hunting, on every font scale (deep check, 22 Dec 2026).
    androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { amountFocus.requestFocus() } }
    // Whether that last add replaced a line already in the list (the one-line-per-category rule) or appended a new one: the two are
    // different things to him, so the confirmation says which happened.
    var lineReplaced by remember { mutableStateOf(false) }
    // Which saved line the fields below are editing, or null when the next add is a new line.
    var editingLine by remember { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }
    // The sheet scrolls; this is the same state the content column uses, so the shortcut beside «البنود» can bring the add row into view
    // without him hunting for it at a large font. The merchant who cannot find the control is the one who is actually harmed (19 Dec 2026).
    val sheetScroll = rememberScrollState()
    // Leaving with unsaved changes asks first, the way the entry form next door already does (audit round 2, 17 Dec 2026).
    var confirmDiscard by remember { mutableStateOf(false) }
    val period = runCatching { Budgets.Period(start, end) }.getOrNull()
    // The staged line is what the add row holds right now. It counts as a line: save commits it, so a sheet that looks complete never sits
    // under a dead button (owner, 17 Dec 2026).
    val stagedAmount = parseAmount(amount, currency)?.takeIf { it > 0 }
    val stagedComplete = stagedAmount != null && category.isNotBlank()
    // A staged line whose category another line already has, while a different line is loaded for edit: replacing the loaded slot with it
    // would leave two lines on one category and count that category's rows twice (audit round 2, 17 Dec 2026). Refused, never merged.
    val stagedDuplicate = stagedComplete && lines.indices.any { i ->
        val target = editingLine ?: lines.indexOfFirst { it.category == category.trim() }.takeIf { it >= 0 }
        i != target && lines[i].category == category.trim()
    }
    // The currency is locked by a line as well as by spending: a line's amount is stored in the budget's own minor units, so switching the
    // currency after a line exists rescales it by the ratio of the two currencies' decimals (audit round 2, 17 Dec 2026, and the owner's
    // decision was to lock it rather than rescale it or warn about it).
    // A staged amount locks it too: parseAmount reads the amount against the selected currency, so 1,000 typed under YER and then switched
    // to KWD is stored as 1.000 KWD (audit round 2, 17 Dec 2026).
    // The named function main already tests (BudgetCurrencyLockTest), not the same expression inlined: inlining it here made the branch
    // compile only because its base predated that test, and the merge would have broken the app module's test source set (audit, 19 Dec 2026).
    val currencyLocked = budgetCurrencyLocked(hasSpending, lines.size, amount)
    // The save button's own condition, said in words, in the order the dialog asks for it. One place decides both, so the line under the
    // button and the button cannot disagree, and no gate is silent.
    // A half-typed row is only a gate when it holds money. A category with no amount is not a line anywhere in this dialog - «إضافة بند»
    // refuses it too - so a stray character left in that field must not stop a complete budget from saving (audit round 2, 17 Dec 2026).
    val stagedPending = amount.isNotBlank()
    val saveReason = when {
        name.isBlank() -> S.budgetNeedName
        period == null -> S.budgetNeedPeriod
        stagedDuplicate -> S.budgetLineDuplicate
        stagedPending && category.isBlank() -> S.budgetNeedLineCategory
        stagedPending && stagedAmount == null -> S.budgetNeedLineAmount
        else -> ""
    }
    // The lines a save writes: the list as it stands, plus the staged line when the fields hold a complete one. Save and «إضافة بند» share
    // this, so the same fields cannot produce two different budgets depending on which one he pressed.
    fun withStagedLine(base: List<Budgets.Line>): List<Budgets.Line> {
        val a = stagedAmount ?: return base
        if (category.isBlank()) return base
        val cat = category.trim()
        val at = editingLine ?: base.indexOfFirst { it.category == cat }.takeIf { it >= 0 }
        val replacing = at != null && at in base.indices
        val updated = Budgets.Line(cat, a, who.trim(), if (replacing) base[at!!].partyId else null)
        return if (replacing) base.toMutableList().also { it[at!!] = updated } else base + updated
    }
    val savedLines = existing?.lines ?: emptyList()
    // The same gate save uses: a category with no amount could not have been saved, so it must not raise the discard question either.
    val dirty = name != (existing?.name ?: "") || lines != savedLines || stagedPending ||
        start != (existing?.period?.start ?: Budgets.monthOf(today).start) || end != (existing?.period?.end ?: Budgets.monthOf(today).end)
    val askDismiss: () -> Unit = { if (dirty) confirmDiscard = true else onDismiss() }
    QayyidDialog(
        onDismiss = askDismiss,
        title = if (existing == null) S.budgetNew else S.budgetEdit,
        content = {
            // The sheet scrolls: the fields, the saved lines, the add row and its confirmation do not all fit a 320x640 window
            // once there is a line in the list (run 49960107430: the second add was tapped at coordinates below the window and the
            // app never saw it, and the confirmation's clipped bounds were empty). Scrolling keeps every control reachable.
            // The keyboard sits over the sheet's lower half, and at 2.0 the amount field landed under it: the field held the typed
            // figure and the glass showed none of it (run 51138008260, frame 02_budget_2_0_amount_typed_keyboard_open). imePadding
            // gives the scrolling column the height that is left, so the field can be scrolled into what the keyboard leaves.
            Column(Modifier.fillMaxWidth().imePadding().verticalScroll(sheetScroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it; bad = false }, label = { Text(S.budgetName) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("budget_name"))
                if (currencyLocked) {
                    // Three reasons, said apart, because one sentence for all of them told him to delete lines a new budget does not have:
                    // spending counted against the budget, a line already on it, or a typed amount that would be re-read in the new currency.
                    Text(
                        when {
                            hasSpending -> S.budgetCurrencyLocked
                            lines.isNotEmpty() -> S.budgetCurrencyLockedLines
                            else -> S.budgetCurrencyLockedAmount
                        },
                        color = LocalTokens.current.textSecondary, fontSize = 12.sp,
                        modifier = Modifier.testTag("budget_currency_locked"),
                    )
                } else if (currencies.size > 1) {
                    // One field that opens a vertical list, not a strip of chips (owner's call, 17 Dec 2026): the seventy-one chips scrolling
                    // sideways were the objection, and this is the control the app already uses for a currency on the entry form, the
                    // statement and the cashbook bar. The list is Currencies.offeredFor, so he meets one order everywhere.
                    // The rows keep the per-currency tags the chips had (budget_cur_<CODE>), so a case that picked a currency only has to
                    // open the field first.
                    CurrencyDropdown(
                        codes = currencies,
                        selected = currency,
                        onSelect = { currency = it },
                        fieldTag = "budget_cur_field",
                        itemTag = { "budget_cur_" + it },
                        fillWidth = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                // Two dates side by side fit one line at normal text. At 2.0 a date is wider than half the sheet, and a single-line
                // field shows the tail of the string, so «2026-12-31» was painted «026-12-31» (run 51138008260, frame
                // 01_budget_2_0_dates_and_amount_scrolled). Above scale 1.4 each date takes its own full-width row; nothing shrinks.
                val datesBigFont = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f
                if (datesBigFont) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(start, { start = it }, label = { Text(S.budgetFrom) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("budget_from"))
                        OutlinedTextField(end, { end = it }, label = { Text(S.budgetTo) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("budget_to"))
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(start, { start = it }, label = { Text(S.budgetFrom) }, singleLine = true, modifier = Modifier.weight(1f).testTag("budget_from"))
                        OutlinedTextField(end, { end = it }, label = { Text(S.budgetTo) }, singleLine = true, modifier = Modifier.weight(1f).testTag("budget_to"))
                    }
                }
                if (period == null) Text(S.budgetPeriodBad, color = LocalTokens.current.rust, fontSize = 12.sp)
                // «البنود» as a heading and nothing beside it: the shortcut that used to sit here carried the same «إضافة بند» label as the
                // real control below while all it did was scroll, so on a sheet that already fitted it did nothing at all, and in edit mode
                // it said Add next to a control that said Edit. Two controls with one label on one surface is a lie about which one acts
                // (owner's audit, 19 Dec 2026). The card's own «إضافة بند» step is where a line is added now.
                // The category takes the whole width, above the amount, in the same column the name field uses. It used to take one
                // third of a row against the amount's two, which left about 43dp inside the field at 320dp while the floating label
                // needs about 90dp at font scale 2.0 in Tajawal: a clip whatever the scroll position (Moneef's measurement, 22 Dec
                // 2026). The label is not shortened - the field is given the room.
                OutlinedTextField(category, { category = it }, label = { Text(S.budgetCategory) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("budget_line_category"))
                // The value is exactly what the keyboard typed and the grouping is a display only (GroupedAmountTransformation), so the
                // field never rewrites the text under the keyboard's composing region. What cannot be read as money in this currency is
                // refused and said, never silently deleted (Hameed, 21 Dec 2026).
                OutlinedTextField(
                    value = TextFieldValue(amount, amountSel),
                    onValueChange = { v ->
                        // The same rule the cashbox, the entry form and the wallet use, and it says which cause refused him.
                        val reason = amountRefusal(amount, v.text, currency)
                        when {
                            reason != AmountRefusal.NONE -> { amountRefused = true; refusalText = amountRefusalText(reason, currency) }
                            amountAboveLedgerLimit(v.text, currency) -> amountTooLarge = true
                            else -> {
                                amount = v.text
                                amountSel = v.selection
                                amountRefused = false
                                amountTooLarge = false
                            }
                        }
                    },
                    visualTransformation = GroupedAmountTransformation(currency),
                    label = { Text(S.budgetAmount + " · " + S.currencyShort(currency)) },
                    singleLine = true,
                    // Full width under the category. One row more than the 2:1 split cost, and nothing else was removed to pay for
                    // it: the sheet scrolls, the add button below is full width, and the 2.0 case scrolls to this field to prove it is
                    // still reachable (main's question, 22 Dec 2026).
                    modifier = Modifier.fillMaxWidth().testTag("budget_line_amount").focusRequester(amountFocus),
                )
                if (amountRefused) Text(
                    refusalText, color = LocalTokens.current.rust, fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().testTag("budget_line_amount_refused"),
                )
                if (amountTooLarge) Text(
                    S.budgetAmountAboveLimit(formatMoney(app.qayyid.domain.Ledger.MAX_UNITS, currency)),
                    color = LocalTokens.current.rust, fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().testTag("budget_line_amount_limit"),
                )
                OutlinedTextField(who, { who = it }, label = { Text(S.budgetResponsible) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("budget_line_who"))
                BigButton(if (editingLine != null) S.budgetEditLine else S.budgetAddLine, "budget_line_add", Modifier.fillMaxWidth()) {
                        val a = parseAmount(amount, currency)
                        // The line under the fields already says why a duplicate category cannot go in, so the press does nothing but
                        // clear the amount error.
                        if (stagedDuplicate) {
                            bad = false
                        } else if (a != null && a > 0 && category.isNotBlank()) {
                            val cat = category.trim()
                            // One line per category inside a budget: a category already in the list is edited, never appended, so the
                            // card's per-line tags (budget_line_<id>_<category>) stay unambiguous and two lines cannot describe the same
                            // spending twice.
                            val at = editingLine ?: lines.indexOfFirst { it.category == cat }.takeIf { it >= 0 }
                            val replacing = at != null && at in lines.indices
                            // The party link survives the edit: rebuilding the line from three arguments dropped it (audit, 17 Dec
                            // 2026). Nothing sets it today, which is exactly why it would have gone missing silently the first time
                            // something did.
                            val updated = Budgets.Line(cat, a, who.trim(), if (replacing) lines[at!!].partyId else null)
                            lines = if (replacing) lines.toMutableList().also { it[at!!] = updated } else lines + updated
                            editingLine = null
                            amount = ""; who = ""; amountSel = TextRange(0)
                            amountRefused = false; amountTooLarge = false
                            lineAdded = true
                            lineReplaced = replacing
                            // The confirmation names what was added, and the amount field takes the focus back for the next one.
                            lastAdded = if (replacing) S.budgetLineEdited else S.budgetLineAddedNamed(cat, formatMoney(a, currency))
                            runCatching { amountFocus.requestFocus() }
                        } else bad = true
                }
                // A replaced line says so: «تمت إضافة البند» on an edit is a small lie about what just happened to his money.
                if (lineAdded && !bad) Text(
                    lastAdded,
                    color = LocalTokens.current.teal, fontSize = 12.sp, modifier = Modifier.testTag("budget_line_saved"),
                )
                // A blank category is its own sentence: the amount message on a field he did not touch sends him to the wrong one
                // (Fateh's inventory, 21 Dec 2026).
                if (bad) Text(
                    if (category.isBlank()) S.budgetNeedLineCategory else S.errAmount,
                    color = LocalTokens.current.rust, fontSize = 12.sp,
                )
                if (stagedDuplicate) Text(
                    S.budgetLineDuplicate,
                    color = LocalTokens.current.rust, fontSize = 12.sp,
                    modifier = Modifier.testTag("budget_line_duplicate"),
                )
                // Two failures, two sentences: a file that cannot be read will not be fixed by trying again, and a write that failed may be.
                if (shownOutcome == app.qayyid.data.BUDGET_UNREADABLE) Text(
                    S.budgetsUnreadableSave, color = LocalTokens.current.rust, fontSize = 12.sp, modifier = Modifier.testTag("budget_save_failed"),
                ) else if (shownOutcome == app.qayyid.data.BUDGET_WRITE_FAILED) Text(
                    S.budgetSaveFailed, color = LocalTokens.current.rust, fontSize = 12.sp, modifier = Modifier.testTag("budget_save_failed"),
                )
                // The rows he has already saved come last, under the fields he is typing in: at font scale 2.0 the amount field sat below
                // the fold behind them and he could not find it (run 50516473093, BudgetsWalkTest.kt:1412). Fields first is the same
                // order the add-line step was given, so one screen does not teach two habits (audit, 19 Dec 2026).
                // The list is the confirmation: every added line is in it at once, with the total beside the heading, so adding
                // is something he watches happen rather than hopes happened (Hameed, 22 Dec 2026).
                Text(
                    S.budgetLines + " · " + formatMoney(lines.sumOf { it.budgetedMinor }, currency),
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("budget_lines_total"),
                )
                lines.forEachIndexed { index, l ->
                    // Every saved line can be changed or taken out here, not only added: he asked to edit a line and its amount after
                    // saving, and a list that only grows is half a feature. Editing loads the line into the fields below; adding while a
                    // line is loaded replaces that line instead of appending a second one.
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            l.category + " · " + formatMoney(l.budgetedMinor, currency) + (if (l.responsible.isNotBlank()) " · " + l.responsible else ""),
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = {
                            category = l.category
                            // Grouped like a typed amount: a saved line arriving as 60000 while the field groups what he types is the same figure
                            // written two ways on one screen (audit, 19 Dec 2026).
                            amount = app.qayyid.domain.amountText(l.budgetedMinor, currency)
                            amountSel = TextRange(amount.length)
                            who = l.responsible
                            editingLine = index
                            lineAdded = false
                            lineReplaced = false
                        }, modifier = Modifier.testTag("budget_line_edit_" + l.category)) { Text(S.budgetEditLine, fontSize = 12.sp) }
                        TextButton(onClick = {
                            // The index the fields below are editing has to follow the list. Removing a line above the loaded one
                            // shifts every line after it down, and a stale index then wrote the loaded line over a different
                            // category's amount with only a confirmation to show for it (audit, 17 Dec 2026). Removing the line being
                            // edited clears the edit instead.
                            lines = lines.filterIndexed { i, _ -> i != index }
                            editingLine = when {
                                editingLine == null -> null
                                editingLine == index -> { amount = ""; who = ""; lineAdded = false; lineReplaced = false; null }
                                editingLine!! > index -> editingLine!! - 1
                                else -> editingLine
                            }
                        }, modifier = Modifier.testTag("budget_line_remove_" + l.category)) { Text(S.budgetRemoveLine, fontSize = 12.sp) }
                    }
                }

                // This block is inside the scrolling column, not beside it. Beside it, it was the text slot's second child and was measured
                // with whatever height the scrolling column left, which at font scale 2.0 on a 320dp window was none: it drew its three
                // figures over the currency note and the date row instead of under them (run 50972118214's 2.0 frames). In the flow it
                // scrolls with everything else, and the case that separates sibling bounds holds it there.
                // The plan against the period's income, while he is planning it: the staged line counts because save commits it, so a sheet
                // that looks complete is measured as it will be saved. A warning under it, never a gate - the button above stays live.
                if (period != null) {
                    val dt = LocalTokens.current
                    val plannedMinor = withStagedLine(lines).sumOf { it.budgetedMinor }
                    val incomeMinor = incomeInPeriod(items, currency, period, today)
                    Column(Modifier.fillMaxWidth().padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                S.budgetIncomeOfPeriod + " " + formatMoney(incomeMinor, currency),
                                color = dt.textSecondary, fontSize = 12.sp,
                                modifier = Modifier.testTag("budget_dialog_income"),
                            )
                            Text(
                                S.budgetPlanned + " " + formatMoney(plannedMinor, currency),
                                color = dt.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.testTag("budget_dialog_planned"),
                            )
                        }
                        Text(
                            S.budgetIncomeLeft + " " + formatMoney(incomeMinor - plannedMinor, currency),
                            color = if (plannedMinor > incomeMinor) dt.rust else dt.teal,
                            fontSize = 12.sp,
                            modifier = Modifier.testTag("budget_dialog_income_left"),
                        )
                        // The card's own rule, not a second one: income above zero, a plan above it, and a period that is still
                        // running (BudgetsScreen.kt:1621). The dialog fired on any plan above any income, including income of zero,
                        // so a merchant planning next month was warned about an income nobody had recorded yet, on the screen where
                        // he was typing it, and could be warned about a month that was already over (main's read, 22 Dec 2026).
                        // "Ended" here is the same test the card's Progress uses (Budgets.kt:142): the period's last day is behind
                        // today. A draft for next month is therefore not ended, and it is not warned about either, because its
                        // income is zero and the carve-out is exactly for that.
                        if (showsOverIncomeWarning(incomeMinor, plannedMinor, period.end < today)) Text(
                            S.budgetOverIncomeWords,
                            color = dt.rust, fontSize = 12.sp,
                            modifier = Modifier.testTag("budget_dialog_over_income"),
                        )
                    }
                }
            }
        },
        confirmButton = {
            // The button and, under it, the one thing that is missing while it is not live. Nothing is drawn once it is live, so the line
            // never argues with a button that works.
            Column(horizontalAlignment = Alignment.End) {
                TextButton(
                    enabled = saveReason.isEmpty() && !saving,
                    onClick = {
                        if (period != null && !saving) {
                            // The dialog stays until the save comes back: it closes on true, and on false it stays with the reason in it.
                            saving = true
                            // A complete line still sitting in the fields is committed, not dropped: pressing save on a sheet that looks
                            // complete must produce that line (owner, 17 Dec 2026). A staged edit is committed the same way.
                            val committed = withStagedLine(lines)
                            lines = committed
                            onSave(name.trim(), currency, period, committed) { outcome -> saving = false; shownOutcome = outcome; if (outcome != app.qayyid.data.BUDGET_SAVED) bad = false }
                        }
                    },
                    modifier = Modifier.testTag("budget_save"),
                ) { Text(S.save) }
                if (saveReason.isNotEmpty()) Text(
                    saveReason,
                    color = LocalTokens.current.rust, fontSize = 12.sp,
                    modifier = Modifier.testTag("budget_save_reason").padding(end = 8.dp),
                )
            }
        },
        dismissButton = { TextButton(onClick = askDismiss, modifier = Modifier.testTag("budget_cancel")) { Text(S.back) } },
    )
    // The discard question, over the sheet: the entry form next door already asks before it throws a typed line away.
    if (confirmDiscard) QayyidDialog(
        onDismiss = { confirmDiscard = false },
        title = S.budgetDiscardAsk,
        content = {},
        confirmButton = {
            TextButton(onClick = { confirmDiscard = false; onDismiss() }, modifier = Modifier.testTag("budget_discard_confirm")) { Text(S.budgetDiscard) }
        },
        dismissButton = {
            TextButton(onClick = { confirmDiscard = false }, modifier = Modifier.testTag("budget_discard_cancel")) { Text(S.budgetKeepEditing) }
        },
    )
}

/** Export sheet for a single budget statement (PDF, Excel, CSV, or Plain Text) with split Remaining & Overrun columns. */
@Composable
private fun BudgetExportDialog(
    progress: Budgets.Progress,
    items: List<CashItem>,
    today: String,
    bookName: String,
    onDismiss: () -> Unit,
) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val b = progress.budget

    var fmt by remember { mutableStateOf("pdf") }
    var includeDetails by remember { mutableStateOf(true) }
    var statusMsg by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var pendingSave by remember { mutableStateOf<StatementFile?>(null) }
    var lastSaveUri by remember { mutableStateOf<android.net.Uri?>(null) }

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val f = pendingSave ?: return@rememberLauncherForActivityResult
        pendingSave = null
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val retry = uri == lastSaveUri
            val outcome = attempt {
                withContext(Dispatchers.IO) {
                    val name = StatementSave.pickerDisplayName(ctx, uri)
                    StatementSave.save(
                        f.bytes,
                        retrySameFile = retry,
                        reportedSize = { ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }?.takeIf { n -> n >= 0 } },
                        open = { mode -> ctx.contentResolver.openOutputStream(uri, mode) },
                    ) to name
                }
            }
            onMain("budgetStatementSave") {
                outcome.onSuccess { (r, name) ->
                    lastSaveUri = uri
                    StatementSave.record(ctx, r)
                    statusMsg = r.saved to StatementSave.sentenceOf(r, name)
                }.onFailure { statusMsg = false to S.statementFailed }
            }
        }
    }

    fun fmtLabel(id: String): String = when (id) {
        "xlsx" -> "Excel"
        "csv" -> "CSV"
        "txt" -> "نص"
        else -> "PDF"
    }

    fun buildFile(id: String): StatementFile = when (id) {
        "xlsx" -> BudgetStatementExport.xlsx(progress, items, today, bookName, includeDetails)
        "csv" -> BudgetStatementExport.csv(progress, items, today, bookName, includeDetails)
        "txt" -> BudgetStatementExport.txt(progress, items, today, bookName, includeDetails)
        else -> BudgetStatementExport.pdf(progress, items, today, bookName, includeDetails)
    }

    @Composable
    fun FormatOption(id: String, badge: String, badgeBg: Color, badgeFg: Color, title: String, sub: String, mod: Modifier) {
        val selected = fmt == id
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (selected) t.tealTint else t.surface,
            border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) t.teal else t.border),
            modifier = mod.testTag("budget_export_fmt_$id").clickable { fmt = id; statusMsg = null },
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = RoundedCornerShape(6.dp), color = badgeBg) {
                        Text(badge, color = badgeFg, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                    Surface(
                        shape = CircleShape,
                        color = if (selected) t.teal else Color.Transparent,
                        border = BorderStroke(1.5.dp, if (selected) t.teal else t.border),
                        modifier = Modifier.size(18.dp),
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            if (selected) Text("✓", color = t.onTeal, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
                Text(title, color = t.text, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(sub, color = t.textSecondary, fontSize = 10.5.sp, maxLines = 1)
            }
        }
    }

    val model = remember(progress, items, today, bookName) {
        BudgetStatementExport.build(progress, items, today, bookName)
    }

    QayyidDialog(
        onDismiss = onDismiss,
        title = S.budgetExportTitle,
        content = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("budget_export_dialog"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Summary preview box
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = t.bg,
                    border = BorderStroke(1.dp, t.border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth().padding(11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(b.name, color = t.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            app.qayyid.export.StatementCsv.dateText(b.period.start) + " — " + app.qayyid.export.StatementCsv.dateText(b.period.end) +
                                " · " + S.currencyName(b.currency) + " · " + model.rows.size + " " + S.budgetColCategory + " · " + model.details.size + " حركة",
                            color = t.textSecondary,
                            fontSize = 11.sp,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(S.budgetColBudgeted, color = t.textSecondary, fontSize = 10.sp)
                                Text(formatMoney(model.budgetedMinor, b.currency), color = t.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(S.budgetColRemainingLines, color = t.textSecondary, fontSize = 10.sp)
                                Text(
                                    if (model.totalRemainingLinesMinor > 0L) formatMoney(model.totalRemainingLinesMinor, b.currency) else "—",
                                    color = if (model.totalRemainingLinesMinor > 0L) t.teal else t.textSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(S.budgetColOverLines, color = t.textSecondary, fontSize = 10.sp)
                                Text(
                                    if (model.totalOverLinesMinor > 0L) formatMoney(model.totalOverLinesMinor, b.currency) else "—",
                                    color = if (model.totalOverLinesMinor > 0L) t.rust else t.textSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                // Details toggle
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (includeDetails) t.tealTint else t.surface,
                    border = BorderStroke(1.dp, if (includeDetails) t.teal else t.border),
                    modifier = Modifier.fillMaxWidth().testTag("budget_export_details").clickable { includeDetails = !includeDetails; statusMsg = null },
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                S.budgetIncludeDetails + " (" + model.details.size + ")",
                                color = if (includeDetails) t.teal else t.text,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                S.budgetDetailsSubtitle,
                                color = t.textSecondary,
                                fontSize = 10.5.sp,
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (includeDetails) t.teal else t.bg,
                            border = BorderStroke(1.dp, if (includeDetails) t.teal else t.border),
                        ) {
                            Text(
                                if (includeDetails) S.budgetIncludeDetailsOn else S.budgetIncludeDetailsOff,
                                color = if (includeDetails) t.onTeal else t.textSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                // 2x2 format cards
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FormatOption("pdf", "PDF", t.rustTint, t.rust, "ملف PDF", "للطباعة والمشاركة", Modifier.weight(1f))
                    FormatOption("xlsx", "XLSX", t.tealTint, t.teal, "ملف Excel", "جدول منسّق", Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FormatOption("csv", "CSV", t.blueTint, t.blue, "جدول CSV", "بيانات جدولية", Modifier.weight(1f))
                    FormatOption("txt", "TXT", t.lavTint, t.lav, "ملف نصي", "نص مباشر", Modifier.weight(1f))
                }

                // Primary action: WhatsApp
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = Color(0xFF1E6E5C),
                    modifier = Modifier.fillMaxWidth().testTag("budget_export_wa").clickable {
                        scope.launch {
                            val selectedFmt = fmt
                            val outcome = attempt {
                                val file = withContext(Dispatchers.IO) { buildFile(selectedFmt) }
                                val caption = BudgetStatementExport.coverText(progress, items, today, fmtLabel(selectedFmt), bookName)
                                withContext(Dispatchers.IO) { ShareStatement.whatsappSend(ctx, file, caption) }
                            }
                            onMain("budgetStatementWa") {
                                outcome.onSuccess { send ->
                                    attempt { ShareStatement.startSend(ctx, send) }
                                        .onSuccess { statusMsg = null }
                                        .onFailure { e -> statusMsg = false to (if (e is android.content.ActivityNotFoundException) S.noWhatsappShare else S.whatsappShareFailed) }
                                }.onFailure { statusMsg = false to S.whatsappShareFailed }
                            }
                        }
                    },
                ) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 11.dp, horizontal = 12.dp), contentAlignment = Alignment.Center) {
                        Text(S.sendBudgetReportWhatsapp(fmtLabel(fmt)), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }

                // Secondary actions: Download, Share, Copy
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = t.surface,
                        border = BorderStroke(1.dp, t.border),
                        modifier = Modifier.weight(1f).testTag("budget_export_download").clickable {
                            scope.launch {
                                val selectedFmt = fmt
                                val outcome = attempt { withContext(Dispatchers.IO) { buildFile(selectedFmt) } }
                                onMain("budgetStatementDownload") {
                                    outcome.onSuccess { file ->
                                        attempt { pendingSave = file; saveLauncher.launch(file.fileName) }
                                            .onFailure { statusMsg = false to S.statementFailed }
                                    }.onFailure { statusMsg = false to S.statementFailed }
                                }
                            }
                        },
                    ) {
                        Box(Modifier.padding(vertical = 9.dp, horizontal = 6.dp), contentAlignment = Alignment.Center) {
                            Text("↓ " + S.downloadSelectedFormat(fmtLabel(fmt)), color = t.text, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = t.surface,
                        border = BorderStroke(1.dp, t.border),
                        modifier = Modifier.weight(1f).testTag("budget_export_share").clickable {
                            scope.launch {
                                val selectedFmt = fmt
                                val outcome = attempt {
                                    val file = withContext(Dispatchers.IO) { buildFile(selectedFmt) }
                                    val caption = BudgetStatementExport.coverText(progress, items, today, fmtLabel(selectedFmt), bookName)
                                    withContext(Dispatchers.IO) { ShareStatement.intent(ctx, file, S.budgetExportTitle, caption) }
                                }
                                onMain("budgetStatementShare") {
                                    outcome.onSuccess { chooser ->
                                        attempt { ctx.startActivity(chooser) }
                                            .onSuccess { statusMsg = null }
                                            .onFailure { statusMsg = false to S.statementFailed }
                                    }.onFailure { statusMsg = false to S.statementFailed }
                                }
                            }
                        },
                    ) {
                        Box(Modifier.padding(vertical = 9.dp, horizontal = 6.dp), contentAlignment = Alignment.Center) {
                            Text("↗ " + S.budgetShareOther, color = t.text, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = t.surface,
                    border = BorderStroke(1.dp, t.border),
                    modifier = Modifier.fillMaxWidth().testTag("budget_export_copy").clickable {
                        val txt = BudgetStatementExport.plainText(progress, items, today, bookName, includeDetails)
                        clipboard.setText(AnnotatedString(txt))
                        statusMsg = true to S.budgetExportCopied
                    },
                ) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 9.dp, horizontal = 10.dp), contentAlignment = Alignment.Center) {
                        Text("⧉ " + S.copyStatementText, color = t.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                statusMsg?.let { (ok, msg) ->
                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = if (ok) t.tealTint else t.rustTint,
                        border = BorderStroke(1.dp, if (ok) t.teal.copy(alpha = 0.35f) else t.rust.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "${if (ok) "✓" else "!"}  $msg",
                            color = if (ok) t.teal else t.rust,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, modifier = Modifier.testTag("budget_export_close")) { Text(S.back) } },
        dismissButton = {},
    )
}


/**
 * «إضافة بند» for a saved budget: the separate step he asked for (owner, 19 Dec 2026).
 *
 * One line at a time - category, amount, person - and the budget's lines are listed above the fields, so a line he adds is visible where
 * he is typing and the step does not have to be closed and reopened for the next one. Each add is written through the same onEdit the
 * editor uses, so there is one place a budget is written and no second save path.
 *
 * No new wording: the title and the button are his own «إضافة بند», the confirmation is «تمت إضافة البند», and the close is «رجوع».
 */
@Composable
private fun BudgetAddLinesDialog(
    budget: Budgets.Budget,
    categories: List<String>,
    saveOutcome: Int,
    onAddLine: (Budgets.Line, done: (Int) -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    val t = LocalTokens.current
    var category by remember { mutableStateOf(categories.firstOrNull().orEmpty()) }
    var amount by remember { mutableStateOf("") }
    var amountSel by remember { mutableStateOf(TextRange(0)) }
    // The same two refusals as the editor: what would change the number, and what is above the ledger's cap (21 Dec 2026).
    var amountRefused by remember { mutableStateOf(false) }
    // Which cause refused the last keystroke, so the line under the field names it instead of one sentence for four faults.
    var refusalText by remember { mutableStateOf("") }
    var amountTooLarge by remember { mutableStateOf(false) }
    var who by remember { mutableStateOf("") }
    var bad by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    // The write is in flight: the action is dead until it answers. Without this, two taps before the first write returns both build from
    // the same list and the first line is lost - the editor locks its button the same way (audit, 19 Dec 2026).
    var saving by remember { mutableStateOf(false) }
    // A category already in this budget is refused here, with the editor's own sentence: spend is merged by category anyway, and two rows
    // for one category give him a line the editor can only ever reach the first of (audit, 19 Dec 2026).
    var duplicate by remember { mutableStateOf(false) }
    // Closing with a line typed but not saved asks first, like the editor does; the saved lines are already on disk.
    var confirmClose by remember { mutableStateOf(false) }
    val parsed = parseAmount(amount, budget.currency)?.takeIf { it > 0 }
    // A typed line is an amount or a person in the fields; a category alone is not a line anywhere in this app, so it does not warn.
    val typedInTheFields = amount.isNotBlank() || who.isNotBlank()
    val askClose: () -> Unit = { if (typedInTheFields) confirmClose = true else onDismiss() }
    QayyidDialog(
        onDismiss = askClose,
        title = S.budgetAddLine,
        content = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // The fields come first and the saved rows under them: at large text the row he is typing in has to be the first thing on
                // the sheet, not the third (audit, 19 Dec 2026).
                // The same shape as the editor: the category full width above the amount, because the same third of a row clipped the
                // same label at 2.0 (Moneef's measurement, 22 Dec 2026).
                OutlinedTextField(category, { category = it }, label = { Text(S.budgetCategory) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("budget_add_line_category"))
                OutlinedTextField(
                    value = TextFieldValue(amount, amountSel),
                    onValueChange = { v ->
                        // The same rule the cashbox, the entry form and the wallet use, and it says which cause refused him.
                        val reason = amountRefusal(amount, v.text, budget.currency)
                        when {
                            reason != AmountRefusal.NONE -> { amountRefused = true; refusalText = amountRefusalText(reason, budget.currency) }
                            amountAboveLedgerLimit(v.text, budget.currency) -> amountTooLarge = true
                            else -> {
                                amount = v.text
                                amountSel = v.selection
                                amountRefused = false
                                amountTooLarge = false
                            }
                        }
                    },
                    visualTransformation = GroupedAmountTransformation(budget.currency),
                    label = { Text(S.budgetAmount) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("budget_add_line_amount"),
                )
                if (amountRefused) Text(
                    refusalText, color = t.rust, fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().testTag("budget_add_line_amount_refused"),
                )
                if (amountTooLarge) Text(
                    S.budgetAmountAboveLimit(formatMoney(app.qayyid.domain.Ledger.MAX_UNITS, budget.currency)),
                    color = t.rust, fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().testTag("budget_add_line_amount_limit"),
                )
                OutlinedTextField(who, { who = it }, label = { Text(S.budgetResponsible) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("budget_add_line_who"))
                if (bad) Text(
                    if (saveOutcome == app.qayyid.data.BUDGET_UNREADABLE) S.budgetsUnreadableSave
                    else if (saveOutcome == app.qayyid.data.BUDGET_WRITE_FAILED) S.budgetSaveFailed
                    else if (category.isBlank()) S.budgetNeedLineCategory
                    else S.errAmount,
                    color = t.rust, fontSize = 12.sp,
                    modifier = Modifier.testTag("budget_add_line_bad"))
                if (duplicate) Text(S.budgetLineDuplicate, color = t.rust, fontSize = 12.sp,
                    modifier = Modifier.testTag("budget_add_line_duplicate"))
                if (saved && !bad) Text(S.budgetLineAdded, color = t.teal, fontSize = 12.sp,
                    modifier = Modifier.testTag("budget_add_line_saved"))
                // The lines already in this budget, in the order they were added: the first line stays where it is when the second lands.
                budget.lines.forEachIndexed { i, l ->
                    Text(
                        l.category + " · " + formatMoney(l.budgetedMinor, budget.currency) + (if (l.responsible.isNotBlank()) " · " + l.responsible else ""),
                        color = t.textSecondary,
                        fontSize = 12.5.sp,
                        modifier = Modifier.fillMaxWidth().testTag("budget_add_line_row_" + i),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (saving) return@TextButton
                    val a = parsed
                    if (a == null || category.isBlank()) { bad = true; saved = false; return@TextButton }
                    if (budget.lines.any { it.category == category.trim() }) { duplicate = true; saved = false; bad = false; return@TextButton }
                    duplicate = false
                    saving = true
                    onAddLine(Budgets.Line(category.trim(), a, who.trim(), null)) { outcome ->
                        saving = false
                        if (outcome == app.qayyid.data.BUDGET_SAVED) {
                            // Every field clears, the category too: a leftover category would let the next amount land on a category he did
                            // not choose in this entry (audit, 19 Dec 2026). The step stays open for the next line.
                            category = ""; amount = ""; amountSel = TextRange(0); who = ""; bad = false; saved = true
                            amountRefused = false; amountTooLarge = false
                        } else {
                            bad = true; saved = false
                        }
                    }
                },
                enabled = !saving,
                modifier = Modifier.testTag("budget_add_line_save"),
            ) { Text(S.budgetAddLine) }
        },
        dismissButton = {
            TextButton(onClick = askClose, modifier = Modifier.testTag("budget_add_line_close")) { Text(S.back) }
        },
    )
    if (confirmClose) QayyidDialog(
        onDismiss = { confirmClose = false },
        title = S.budgetDiscardAsk,
        content = {},
        confirmButton = {
            TextButton(onClick = { confirmClose = false; onDismiss() }, modifier = Modifier.testTag("budget_add_line_discard_confirm")) { Text(S.budgetDiscard) }
        },
        dismissButton = {
            TextButton(onClick = { confirmClose = false }, modifier = Modifier.testTag("budget_add_line_discard_cancel")) { Text(S.budgetKeepEditing) }
        },
    )
}


/**
 * Whether the dialog's currency is locked: spending has been counted against the saved budget, a line exists (its amount is
 * stored in the budget's own minor units, so switching the currency would rescale it), or an amount is typed in the draft
 * (parseAmount reads it against the selected currency). Clearing the draft amount releases the lock again when nothing
 * else holds it, which is the behaviour a case now holds: the merchant can change his mind before he saves.
 */
/**
 * Whether the card says the plan is above the period's income. Three conditions, and each of them is a sentence he would otherwise
 * read about a figure he cannot act on: no income recorded yet is not a plan above its income, a plan at or under the income is not
 * above it, and a period that has ended is a record rather than a plan (audit and main, 22 Dec 2026).
 */
/**
 * The card's one state sentence, in the order the facts matter.
 *
 * An ended period says so before it says anything about the money: with no rows in it, the card used to answer «لا توجد حركات
 * بهذه العملة في هذه الفترة» and never mention that the period was over (run 50939045623). The order had no case behind it - the
 * only case that touched it also edited the budget's period, and it went red four times for reasons of its own - so the rule lives
 * here now, where a JVM case can hold it in the two-minute loop.
 */
internal fun budgetStateSentence(ended: Boolean, counted: Boolean, state: Budgets.State, elapsedPermille: Int): String = when {
    ended -> S.budgetStateEnded
    !counted -> S.budgetNoRowsInCurrency
    else -> S.budgetElapsed(elapsedPermille) + " · " + when (state) {
        Budgets.State.OVER -> S.budgetStateOver
        Budgets.State.AHEAD -> S.budgetStateAhead
        Budgets.State.ON_PACE -> S.budgetStateOnPace
        Budgets.State.NOT_STARTED -> S.budgetStateNotStarted
        Budgets.State.ENDED -> S.budgetStateEnded
    }
}

fun showsOverIncomeWarning(incomeMinor: Long, budgetedMinor: Long, ended: Boolean): Boolean =
    incomeMinor > 0L && budgetedMinor > incomeMinor && !ended

fun budgetCurrencyLocked(hasSpending: Boolean, lineCount: Int, amount: String): Boolean =
    hasSpending || lineCount > 0 || amount.isNotBlank()
