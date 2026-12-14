package app.qayyid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.S
import app.qayyid.data.CashItem
import app.qayyid.data.CashbookAggregator
import app.qayyid.data.CashbookFilter
import app.qayyid.data.CashSummary
import app.qayyid.data.SessionRates
import app.qayyid.domain.FxEstimate

/**
 * Which currency the person asked to see everything in, for this session only.
 *
 * Nothing here is persisted: no pref, no row, no column. A new process starts in the normal per-currency view, and a converted amount
 * never reaches the ledger - this object only decides how numbers are drawn.
 */
object OneCurrencyView {
    var base: String? get() = SessionRates.base; set(v) { SessionRates.base = v }

    /**
     * The rates the person typed in this session, and nothing else: the book's fx_rate table is neither read nor written by this view.
     * Open the sheet and the fields are empty; close the app and they are gone.
     */
    var rates: Map<String, Long> get() = SessionRates.rates; set(v) { SessionRates.rates = v }

    /** The day each of those rates was typed, so an estimate can name it. */
    var rateDates: Map<String, String> get() = SessionRates.rateDates; set(v) { SessionRates.rateDates = v }

    fun putRate(code: String, scaled: Long) = SessionRates.putRate(code, scaled)

    fun removeRate(code: String) = SessionRates.removeRate(code)

    fun clear() = SessionRates.clear()

    /**
     * Cancelling the sheet keeps what he already typed, because the mode stays on and the amounts on screen depend on those rates.
     * It only wipes them when nothing was confirmed: then there is no view to keep them for.
     */
    fun cancel() = SessionRates.cancel()
}

/** One amount in [base], or null when no rate was typed for that currency: never a guess, and never zero in its place. */
fun inBase(amountMinor: Long, currency: String, base: String): Long? =
    if (currency == base) amountMinor
    else OneCurrencyView.rates[currency]?.let {
        runCatching {
            FxEstimate.convert(amountMinor, it, app.qayyid.domain.Currencies.exponent(currency), app.qayyid.domain.Currencies.exponent(base))
        }.getOrNull()
    }

/**
 * A total in one currency, with the two different reasons it can be short of one.
 *
 * [missing] holds the currencies with no rate typed: they were never converted. [unrepresentable] holds the ones whose conversion
 * could not be added without leaving a Long: those rows are named and left out rather than wrapped into a negative total. The two are
 * kept apart because they are different facts with different words - "no rate" is the person's to fix, "too large" is not - and an
 * overflow reported as a missing rate would send him looking for a rate that would change nothing.
 */
data class BaseTotal(val sumMinor: Long, val missing: List<String>, val unrepresentable: List<String>) {
    /** True when every row went into the sum: only then is this a figure that stands for the whole. */
    val complete: Boolean get() = missing.isEmpty() && unrepresentable.isEmpty()
}

/**
 * The total in [base] of per-currency amounts. Rows that cannot be counted are left out and named in [BaseTotal.missing] or
 * [BaseTotal.unrepresentable], never counted as zero, so the number shown is the sum of what was actually converted.
 *
 * The addition is checked. Two converted rows can each fit a Long and still not fit together; before this, that sum wrapped around and
 * a large positive estimate could be drawn as a negative one (Fateh's review, 12 Dec 2026).
 */
fun totalInBase(amounts: List<Pair<String, Long>>, base: String): BaseTotal {
    var sum = 0L
    val missing = LinkedHashSet<String>()
    val unrepresentable = LinkedHashSet<String>()
    for ((code, value) in amounts) {
        if (value == 0L) continue
        val one = inBase(value, code, base)
        if (one == null) { missing += code; continue }
        sum = try {
            Math.addExact(sum, one)
        } catch (_: ArithmeticException) {
            unrepresentable += code
            continue
        }
    }
    return BaseTotal(sum, missing.toList(), unrepresentable.toList())
}

/**
 * A cashbook card's three figures when the one-currency view is on: each currency's own totals converted once, then added.
 *
 * This is the owner's decision (Hameed, 14 Dec 2026, «تمام مع الاجمالي»): the total is the converted total. The rows above the card
 * keep their own per-row conversion for drawing, so the card and the rows can disagree. The gap is NOT one minor unit per currency:
 * converting each row and then adding rounds every row, converting the sum rounds once, and the conversion rounds half up
 * (FxEstimate.convert), so the gap reaches about half a minor unit for each row in the currency. Seven one-cent rows at a rate of
 * 0.333333 each convert to 0 and add to 0, while their seven-cent sum converts to 2 - a gap of two. Both figures are honest; the card
 * is the one that matches the totals drawn elsewhere, and the rows are the amounts the person entered, each converted as itself.
 */
data class CashTotalsInBase(
    val incomeMinor: Long,
    val expenseMinor: Long,
    val netMinor: Long,
    val missing: List<String>,
    val unrepresentable: List<String>,
) {
    /** True when every currency went into the three figures: only then does the card stand for the whole. */
    val complete: Boolean get() = missing.isEmpty() && unrepresentable.isEmpty()
}

/**
 * The card's three figures in [base] from one [CashSummary] per currency, each converted once and then added.
 *
 * A currency with no rate, or one whose conversion cannot be added without leaving a Long, is left out of the figures and named in
 * [CashTotalsInBase.missing] or [CashTotalsInBase.unrepresentable] - never counted as zero, and never reported as the other reason.
 */
/**
 * The export sheet's preview: one summary per currency the file will carry, from the STORED rows and the file's own period.
 *
 * The file is built from the ledger and the cash rows, and every format keeps each row's own currency and amount; nothing in it is converted.
 * So the preview has to read those same rows. It read the converted rows before, which in the one-currency view made the transaction count and
 * the income/expense/net figures describe a different set of rows from the file - and made the «الكل» chips show a currency as contributing
 * nothing while the file carried every one of its rows.
 *
 * This is deliberately not the card above it: the card totals in the display currency (see [cashTotalsInBase]), the preview describes the file.
 */
fun exportPreviewSections(
    rows: List<CashItem>,
    currencies: List<String>,
    fromIso: String?,
    toIso: String?,
    filter: CashbookFilter,
): List<Pair<String, CashSummary>> =
    currencies.map { curCode -> curCode to CashbookAggregator.summarize(rows, curCode, fromIso, toIso, filter) }

fun cashTotalsInBase(perCurrency: List<Pair<String, CashSummary>>, base: String): CashTotalsInBase {
    val income = totalInBase(perCurrency.map { it.first to it.second.incomeMinor }, base)
    val expense = totalInBase(perCurrency.map { it.first to it.second.expenseMinor }, base)
    return CashTotalsInBase(
        incomeMinor = income.sumMinor,
        expenseMinor = expense.sumMinor,
        netMinor = income.sumMinor - expense.sumMinor,
        missing = (income.missing + expense.missing).distinct(),
        unrepresentable = (income.unrepresentable + expense.unrepresentable).distinct(),
    )
}

/**
 * The line a card or a list shows under its total when the one-currency view could not convert a currency: the same wording, in
 * the same order, that a party row already uses. Null when every currency was converted, so nothing is drawn at all.
 */
fun missingNote(missing: List<String>?): String? =
    if (missing.isNullOrEmpty()) null else S.noRateFor(missing.joinToString("، ") { S.currencyShort(it) })

/** The same kind of line for a row whose conversion cannot be represented at all: named, and said to be left out of the total. */
fun tooLargeNote(codes: List<String>?): String? =
    if (codes.isNullOrEmpty()) null else S.errTooBig + ": " + codes.joinToString("، ") { S.currencyShort(it) }

/**
 * The lines a converted figure carries under it, in one string: first that it is an estimate in the currency being shown, then,
 * when a currency could not be converted, which one and why. Null when the one-currency view is off, so nothing is drawn: a figure
 * in its own currency is not an estimate.
 */
/**
 * Notes as one block, and nothing at all when none of them exists.
 *
 * [estimateNotes] and [tooLargeNote] both answer null when there is nothing to say, and Kotlin's `String?.plus` turns a null into
 * the four letters "null". The net card joined them with `+` and drew the literal «nullnull» under a person's two balances
 * (Hameed, 13 Dec 2026: a 5,000 debt on him, 2,000 for him, 200 USD for him). A missing note is not a note: it is nothing.
 */
fun notesText(vararg notes: String?): String? =
    notes.mapNotNull { it?.takeIf { n -> n.isNotBlank() } }.joinToString("\n").ifBlank { null }

fun estimateNotes(base: String?, missing: List<String>?): String? {
    if (base == null) return null
    // One line, not two: the note is drawn in a fixed two-line space, and a third line is clipped (runs 49011222794). The day the rate
    // was typed belongs beside the currency it converts into, which is also where a reader looks for it.
    val lines = mutableListOf<String>()
    // Which day's rate made the estimate, in the app's own words for it. A converted figure with no date reads as a fact; the person
    // who typed the rate is the only one who can judge how old it is. The dates are those of the rates this view holds, other than the
    // base currency, which is counted at rate 1 and has no date.
    val dated = OneCurrencyView.rateDates.filter { it.key != base }.values.toSortedSet()
    val head = S.estimateIn(S.currencyName(base)) + if (dated.isEmpty()) "" else
        " · " + S.rateSetOn + ": " + dated.joinToString("، ") { app.qayyid.export.StatementCsv.dateText(it) }
    lines += head
    missingNote(missing)?.let { lines += it }
    return lines.joinToString("\n")
}

/**
 * The cashbook rows as they would read in [base]: each row converted, and every row still there. A row whose currency has no rate typed
 * yet keeps its own currency and its own figure and is named in the second value - it is never dropped, because dropping it would hide
 * money the person entered for want of a rate he has not typed. The stored rows are untouched: this returns copies for drawing only.
 */
fun rowsInBase(items: List<app.qayyid.data.CashItem>, base: String): Pair<List<app.qayyid.data.CashItem>, List<String>> {
    val missing = LinkedHashSet<String>()
    val out = ArrayList<app.qayyid.data.CashItem>(items.size)
    for (item in items) {
        val one = inBase(item.amountMinor, item.currency, base)
        if (one == null) {
            // No rate for this currency: the row stays as it is, and the caller says so on the row and in the total's note.
            missing += item.currency
            out += item
            continue
        }
        out += item.copy(currency = base, amountMinor = one)
    }
    return out to missing.toList()
}

/**
 * The control: one tap opens the sheet, and the chip says which currency the numbers are in while the view is on.
 *
 * [bare] draws the chip alone, with no full-width row and no outer padding, for a caller that places it with other
 * controls in a block of its own (the cashbook puts it with the period and currency bar).
 *
 * [compact] is for that block when it shares one line with a total and a note: smaller text and padding, so the whole line
 * stays about one text line tall and a small screen still shows a row underneath it.
 */
@Composable
fun OneCurrencyChip(currencies: List<String>, tag: String = "one_currency", bare: Boolean = false, compact: Boolean = false) {
    val t = LocalTokens.current
    var open by remember { mutableStateOf(false) }
    val base = OneCurrencyView.base
    val outer = if (bare) Modifier else Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)
    Row(outer, horizontalArrangement = Arrangement.Start) {
        Row(
            Modifier.background(if (base != null) t.lavTint else t.surface, RoundedCornerShape(10.dp))
                .border(1.dp, if (base != null) t.navy else t.border, RoundedCornerShape(10.dp))
                .clickable { open = true }.padding(horizontal = if (compact) 7.dp else 12.dp, vertical = if (compact) 2.dp else 7.dp).testTag(tag),
        ) {
            Text(
                if (base == null) S.oneCurrencyOn else S.oneCurrencyIn(S.currencyName(base)),
                color = if (base != null) t.navy else t.textSecondary, fontSize = if (compact) 10.sp else 12.sp, fontWeight = FontWeight.SemiBold,
            )
        }
    }
    if (open) OneCurrencySheet(currencies) { open = false }
}

/** Picks the currency, then asks for a rate for every currency the records hold - empty fields, nothing read from or written to fx_rate. */
@Composable
fun OneCurrencySheet(currencies: List<String>, onClose: () -> Unit) {
    val t = LocalTokens.current
    var picked by remember { mutableStateOf(OneCurrencyView.base ?: currencies.firstOrNull().orEmpty()) }
    val rates = OneCurrencyView.rates
    AlertDialog(
        onDismissRequest = { OneCurrencyView.cancel(); onClose() },
        title = { Text(S.oneCurrencyPick, color = t.text, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // The sentence that says the figures are temporary: it stays the first thing in the sheet, above the rate fields.
                Text(S.oneCurrencyNote, color = t.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("one_currency_note"))
                currencies.forEach { code ->
                    val sel = code == picked
                    Row(
                        Modifier.fillMaxWidth().background(if (sel) t.lavTint else t.surface, RoundedCornerShape(10.dp))
                            .border(1.dp, if (sel) t.navy else t.border, RoundedCornerShape(10.dp))
                            .clickable { picked = code }.padding(12.dp).testTag("one_currency_$code"),
                    ) { Text(S.currencyName(code), color = if (sel) t.navy else t.text, fontSize = 14.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) }
                }
                // Every currency the records hold is asked for, with an empty field: the book's stored rates are not used here, and
                // nothing typed is saved. A rate for the display currency itself would mean nothing, so it is shown, not asked.
                Text(S.oneCurrencyRateAsk, color = t.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                currencies.filter { it != picked }.forEach { code ->
                    RateRow(code, picked, rates[code],
                        onSetRate = { c, scaled, _ -> OneCurrencyView.putRate(c, scaled) },
                        onRemoveRate = { c -> OneCurrencyView.removeRate(c) })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { OneCurrencyView.base = picked; onClose() }, modifier = Modifier.testTag("one_currency_apply")) {
                Text(S.oneCurrencyApply, color = t.navy, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            // Off clears both the base and the typed rates: opening it again asks for everything fresh.
            TextButton(onClick = { OneCurrencyView.clear(); onClose() }, modifier = Modifier.testTag("one_currency_off")) {
                Text(S.oneCurrencyOff, color = t.textSecondary)
            }
        },
    )
}
