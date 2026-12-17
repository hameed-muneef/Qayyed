package app.qayyid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.S
import app.qayyid.data.CashItem
import app.qayyid.data.CashKind
import app.qayyid.data.itemsInCategory
import app.qayyid.data.spentInCategory
import app.qayyid.domain.Budgets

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
    onAdd: (name: String, currency: String, period: Budgets.Period, lines: List<Budgets.Line>, done: (Boolean) -> Unit) -> Unit,
    /** Replace a saved budget in place. Same fields, same save path; the id is what makes it an edit rather than a second budget. */
    onEdit: (id: String, name: String, currency: String, period: Budgets.Period, lines: List<Budgets.Line>, done: (Boolean) -> Unit) -> Unit,
    onDelete: (id: String) -> Unit,
    onBack: () -> Unit,
) {
    var adding by remember { mutableStateOf(false) }
    // The budget being changed, if any. Editing reuses the same dialog prefilled, so there is one place a budget is written.
    var editing by remember { mutableStateOf<Budgets.Budget?>(null) }
    // What the screen says after a save. It is set only when the save came back true, so a failed save never claims success; a failure
    // keeps the dialog open and puts the reason in it instead.
    var savedLine by remember { mutableStateOf<String?>(null) }
    var saveFailed by remember { mutableStateOf(false) }
    // The entries behind one line: the figure a merchant trusts is the one he can open. Null when nothing is open.
    var drill by remember { mutableStateOf<Pair<Budgets.Budget, Budgets.Line>?>(null) }
    // A budget can be removed. It holds no entries of its own - it is a lens over the cashbook - so deleting one never touches money.
    var doomed by remember { mutableStateOf<Budgets.Budget?>(null) }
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
    // A restore whose backup carried no budgets cleared the old file, and the backup itself worked: the screen says what happened in one
    // line rather than leaving him to find an empty list and wonder whether the restore failed (17 Dec 2026). Said once.
    val qapp = androidx.compose.ui.platform.LocalContext.current.applicationContext as app.qayyid.QayyidApp
    val restoreCleared = remember { runCatching { qapp.prefs.sp.getBoolean("budgets_cleared_by_restore", false) }.getOrDefault(false) }
    androidx.compose.runtime.LaunchedEffect(restoreCleared) {
        if (restoreCleared) runCatching { qapp.prefs.sp.edit().putBoolean("budgets_cleared_by_restore", false).apply() }
    }
    Column(Modifier.fillMaxSize().testTag("budgets_screen")) {
        TopBar(S.budgetsTitle, onBack)
        if (restoreCleared) Text(
            S.budgetsRestoreCleared,
            color = LocalTokens.current.textSecondary,
            fontSize = 13.sp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag("budgets_restore_note"),
        )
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
        if (budgets.isEmpty()) {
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
                items(linesByPerson(progresses), key = { "who_" + it.name + "_" + it.currency }) { group ->
                    PersonCard(group)
                }
            } else {
                items(budgets, key = { it.id }) { b ->
                    val p = remember(b, today, items) { Budgets.progress(b, today) { cat -> spentInCategory(items, b.currency, b.period, cat) } }
                    BudgetCard(p, items = items, onOpenLine = { line -> drill = b to line }, onEdit = { editing = b }, onDelete = { doomed = b })
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(20.dp, 4.dp, 20.dp, 16.dp)) {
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
    drill?.let { (b, line) ->
        val rows = itemsInCategory(items, b.currency, b.period, line.category)
        QayyidDialog(
            onDismiss = { drill = null },
            title = line.category,
            content = {
                Column(Modifier.fillMaxWidth().testTag("budget_drill"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (rows.isEmpty()) Text(S.budgetDrillEmpty, fontSize = 13.sp)
                    for (r in rows) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(app.qayyid.export.StatementCsv.dateText(r.dateIso), color = LocalTokens.current.textSecondary, fontSize = 12.sp)
                            Text(r.note ?: line.category, modifier = Modifier.weight(1f), fontSize = 13.sp)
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
            existing = null,
            hasSpending = false,
            saveFailed = saveFailed,
            onDismiss = { adding = false; saveFailed = false },
            onSave = { name, currency, period, lines, done ->
                saveFailed = false
                onAdd(name, currency, period, lines) { ok ->
                    done(ok)
                    if (ok) { adding = false; savedLine = S.budgetSaved } else saveFailed = true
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
            existing = b,
            hasSpending = spentForLock > 0,
            saveFailed = saveFailed,
            onDismiss = { editing = null; saveFailed = false },
            onSave = { name, currency, period, lines, done ->
                saveFailed = false
                onEdit(b.id, name, currency, period, lines) { ok ->
                    done(ok)
                    if (ok) { editing = null; savedLine = S.budgetSaved } else saveFailed = true
                }
            },
        )
    }
}

/** One person across every budget: what his lines add up to, and each line with the budget it belongs to. */
@Composable
private fun PersonCard(group: PersonLines) {
    val t = LocalTokens.current
    Card {
        Column(Modifier.fillMaxWidth().testTag("budget_person_" + (if (group.name.isEmpty()) "none" else group.name) + "_" + group.currency), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (group.name.isEmpty()) S.budgetNoResponsible else group.name, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    // The card is one person in one currency, and says which: a name with lines in two currencies is two cards.
                    Text(S.currencyName(group.currency), color = t.textSecondary, fontSize = 11.5.sp, modifier = Modifier.testTag("budget_person_currency_" + (if (group.name.isEmpty()) "none" else group.name) + "_" + group.currency))
                }
                Text(S.budgetRemaining + " " + formatMoney(group.remainingMinor, group.currency), color = if (group.remainingMinor >= 0) t.teal else t.rust, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            for ((b, line) in group.rows) {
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
                }
            }
        }
    }
}

/** One budget as he reads it: the money first, then the clock, then the lines that make up the money. */
@Composable
private fun BudgetCard(p: Budgets.Progress, items: List<CashItem>, onOpenLine: (Budgets.Line) -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val t = LocalTokens.current
    val b = p.budget
    Card {
        Column(Modifier.fillMaxWidth().testTag("budget_card_" + b.id), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(b.name, color = t.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(app.qayyid.export.StatementCsv.dateText(b.period.start) + " — " + app.qayyid.export.StatementCsv.dateText(b.period.end), color = t.textSecondary, fontSize = 11.5.sp)
                }
                // The full Arabic name, the same one the dialog's chips show: the card used to print the raw ISO code, so one screen
                // said «YER» under a dialog that said «ريال يمني» (audit, 17 Dec 2026).
                Text(app.qayyid.S.currencyName(b.currency), color = t.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = onEdit, modifier = Modifier.testTag("budget_edit_" + b.id)) { Text(S.budgetEdit, fontSize = 12.sp) }
                TextButton(onClick = onDelete, modifier = Modifier.testTag("budget_delete_" + b.id)) { Text(S.budgetDelete, fontSize = 12.sp) }
            }
            // Spent of budgeted, then what is left - or how much past it he is, as a minus rather than a hidden sign.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(formatMoney(p.spentMinor, b.currency) + " / " + formatMoney(p.budgetedMinor, b.currency), color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("budget_spent_" + b.id))
                Text(
                    if (p.remainingMinor >= 0) S.budgetRemaining + " " + formatMoney(p.remainingMinor, b.currency)
                    else S.budgetOver + " " + formatMoney(-p.remainingMinor, b.currency),
                    color = if (p.remainingMinor >= 0) t.teal else t.rust,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("budget_remaining_" + b.id),
                )
            }
            BudgetBar(spentPermille = p.spentPermille, elapsedPermille = p.elapsedPermille)
            // Whether there was anything to count at all: an expense row in this budget's own currency inside its own period. A currency the
            // cashbook has no rows in made the card say «0 / X» and «لم يُنفق شيء بعد», which is a claim about his spending that the app
            // cannot support (audit round 2, 17 Dec 2026). It says what is true instead.
            val counted = items.any { it.kind == CashKind.EXPENSE && !it.cancelled && it.currency == b.currency && b.period.contains(it.dateIso) }
            // The clock, said in words as well as drawn: 80% spent in week one is a different message from 80% on the 28th.
            Text(
                if (!counted) S.budgetNoRowsInCurrency
                else S.budgetElapsed(p.elapsedPermille) + " · " + when (p.state) {
                    Budgets.State.OVER -> S.budgetStateOver
                    Budgets.State.AHEAD -> S.budgetStateAhead
                    Budgets.State.ON_PACE -> S.budgetStateOnPace
                    Budgets.State.NOT_STARTED -> S.budgetStateNotStarted
                },
                color = if (counted && p.state == Budgets.State.OVER) t.rust else t.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.testTag("budget_state_" + b.id),
            )
            for (line in p.lines) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 2.dp).clickable { onOpenLine(line.line) },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                    val level = app.qayyid.domain.BudgetWarnings.levelOf(line.spentMinor, line.budgetedMinor)
                    if (level != app.qayyid.domain.BudgetWarnings.Level.NONE) Text(
                        if (level == app.qayyid.domain.BudgetWarnings.Level.PASSED) S.budgetTagOver else S.budgetTagEighty,
                        color = t.rust,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.testTag("budget_warn_" + b.id + "_" + line.line.category),
                    )
                }
            }
        }
    }
}

/** The two bars in one track: how much of the period has passed, and how much of the budget is spent. */
@Composable
private fun BudgetBar(spentPermille: Int, elapsedPermille: Int) {
    val t = LocalTokens.current
    Box(Modifier.fillMaxWidth().height(10.dp).background(t.border, RoundedCornerShape(6.dp))) {
        // The elapsed share is the faint band; the spent share is the solid one on top. Spent past elapsed is what "ahead" means.
        Box(Modifier.fillMaxWidth(elapsedPermille.coerceIn(0, 1000) / 1000f).height(10.dp).background(t.lavTint, RoundedCornerShape(6.dp)))
        Box(Modifier.fillMaxWidth(spentPermille.coerceIn(0, 1000) / 1000f).height(10.dp).background(if (spentPermille > 1000) t.rust else t.teal, RoundedCornerShape(6.dp)))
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
    /** The budget being changed, or null when this is a new one. One dialog for both, so a save is written in one place. */
    existing: Budgets.Budget?,
    /** True once spending has been counted against the saved budget: its currency is then shown and locked, with the reason under it. */
    hasSpending: Boolean,
    /** Set by the caller when the last save came back false: the dialog stays open and says so. */
    saveFailed: Boolean,
    onDismiss: () -> Unit,
    onSave: (name: String, currency: String, period: Budgets.Period, lines: List<Budgets.Line>, done: (Boolean) -> Unit) -> Unit,
) {
    var name by remember(existing) { mutableStateOf(existing?.name ?: "") }
    var currency by remember(existing) { mutableStateOf(existing?.currency ?: currencies.firstOrNull().orEmpty()) }
    var start by remember(existing) { mutableStateOf(existing?.period?.start ?: Budgets.monthOf(today).start) }
    var end by remember(existing) { mutableStateOf(existing?.period?.end ?: Budgets.monthOf(today).end) }
    var category by remember { mutableStateOf(categories.firstOrNull().orEmpty()) }
    var amount by remember { mutableStateOf("") }
    var who by remember { mutableStateOf("") }
    var lines by remember(existing) { mutableStateOf(existing?.lines ?: emptyList()) }
    var bad by remember { mutableStateOf(false) }
    // The sign he asked for after adding a line: it says the line went into the list, and it clears as soon as he types again.
    var lineAdded by remember { mutableStateOf(false) }
    // Whether that last add replaced a line already in the list (the one-line-per-category rule) or appended a new one: the two are
    // different things to him, so the confirmation says which happened.
    var lineReplaced by remember { mutableStateOf(false) }
    // Which saved line the fields below are editing, or null when the next add is a new line.
    var editingLine by remember { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }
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
    val currencyLocked = hasSpending || lines.isNotEmpty() || amount.isNotBlank()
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
        lines.isEmpty() && !stagedComplete -> S.budgetNeedLine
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
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(start, { start = it }, label = { Text(S.budgetFrom) }, singleLine = true, modifier = Modifier.weight(1f).testTag("budget_from"))
                    OutlinedTextField(end, { end = it }, label = { Text(S.budgetTo) }, singleLine = true, modifier = Modifier.weight(1f).testTag("budget_to"))
                }
                if (period == null) Text(S.budgetPeriodBad, color = LocalTokens.current.rust, fontSize = 12.sp)
                Text(S.budgetLines, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
                            amount = app.qayyid.domain.amountText(l.budgetedMinor, currency, grouped = false)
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
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(category, { category = it }, label = { Text(S.budgetCategory) }, singleLine = true, modifier = Modifier.weight(1f).testTag("budget_line_category"))
                    OutlinedTextField(amount, { amount = it }, label = { Text(S.budgetAmount) }, singleLine = true, modifier = Modifier.weight(1f).testTag("budget_line_amount"))
                }
                OutlinedTextField(who, { who = it }, label = { Text(S.budgetResponsible) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("budget_line_who"))
                TextButton(
                    onClick = {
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
                            amount = ""; who = ""
                            lineAdded = true
                            lineReplaced = replacing
                        } else bad = true
                    },
                    modifier = Modifier.testTag("budget_line_add"),
                ) { Text(if (editingLine != null) S.budgetEditLine else S.budgetAddLine) }
                // A replaced line says so: «تمت إضافة البند» on an edit is a small lie about what just happened to his money.
                if (lineAdded && !bad) Text(
                    if (lineReplaced) S.budgetLineEdited else S.budgetLineAdded,
                    color = LocalTokens.current.teal, fontSize = 12.sp, modifier = Modifier.testTag("budget_line_saved"),
                )
                if (bad) Text(S.errAmount, color = LocalTokens.current.rust, fontSize = 12.sp)
                if (stagedDuplicate) Text(
                    S.budgetLineDuplicate,
                    color = LocalTokens.current.rust, fontSize = 12.sp,
                    modifier = Modifier.testTag("budget_line_duplicate"),
                )
                if (saveFailed) Text(S.budgetSaveFailed, color = LocalTokens.current.rust, fontSize = 12.sp, modifier = Modifier.testTag("budget_save_failed"))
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
                            onSave(name.trim(), currency, period, committed) { ok -> saving = false; if (!ok) bad = false }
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
