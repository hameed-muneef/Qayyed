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

enum class ExclusionCause { NO_RATE, CONVERSION_OVERFLOW, SUM_OVERFLOW }

data class CurrencyExclusion(val code: String, val cause: ExclusionCause)

private sealed interface BaseConversion {
    data class Converted(val minor: Long) : BaseConversion
    data class Excluded(val cause: ExclusionCause) : BaseConversion
}

private fun convertToBase(amountMinor: Long, currency: String, base: String): BaseConversion {
    if (currency == base) return BaseConversion.Converted(amountMinor)
    val rate = OneCurrencyView.rates[currency] ?: return BaseConversion.Excluded(ExclusionCause.NO_RATE)
    return try {
        BaseConversion.Converted(FxEstimate.convert(amountMinor, rate,
            app.qayyid.domain.Currencies.exponent(currency), app.qayyid.domain.Currencies.exponent(base)))
    } catch (_: ArithmeticException) {
        BaseConversion.Excluded(ExclusionCause.CONVERSION_OVERFLOW)
    }
}

/** One amount in [base], or null when it cannot be converted: never a guess or zero in its place. */
fun inBase(amountMinor: Long, currency: String, base: String): Long? =
    (convertToBase(amountMinor, currency, base) as? BaseConversion.Converted)?.minor

/** The displayed sum and its exclusions. The exact cause is kept in the diagnostic data. */
class BaseTotal(val sumMinor: Long, val exclusions: List<CurrencyExclusion>) {
    val missing: List<String> get() = exclusions.filter { it.cause == ExclusionCause.NO_RATE }.map { it.code }.distinct()
    val unrepresentable: List<String> get() = exclusions.filter { it.cause != ExclusionCause.NO_RATE }.map { it.code }.distinct()
    val complete: Boolean get() = exclusions.isEmpty()
    operator fun component1() = sumMinor
    operator fun component2() = missing
}

/** Convert and add in the caller's order, leaving each excluded currency and cause in the diagnostic. */
fun totalInBase(amounts: List<Pair<String, Long>>, base: String): BaseTotal {
    var sum = 0L
    val exclusions = linkedSetOf<CurrencyExclusion>()
    for ((code, value) in amounts) {
        if (value == 0L) continue
        when (val conversion = convertToBase(value, code, base)) {
            is BaseConversion.Excluded -> exclusions += CurrencyExclusion(code, conversion.cause)
            is BaseConversion.Converted -> try {
                sum = Math.addExact(sum, conversion.minor)
            } catch (_: ArithmeticException) {
                exclusions += CurrencyExclusion(code, ExclusionCause.SUM_OVERFLOW)
            }
        }
    }
    return BaseTotal(sum, exclusions.toList())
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
data class CashTotalsInBase(val income: BaseTotal, val expense: BaseTotal) {
    val incomeMinor: Long get() = income.sumMinor
    val expenseMinor: Long get() = expense.sumMinor
    val netMinor: Long get() = incomeMinor - expenseMinor
    val exclusions: List<CurrencyExclusion> get() = (income.exclusions + expense.exclusions).distinct()
    val missing: List<String> get() = (income.missing + expense.missing).distinct()
    val unrepresentable: List<String> get() = (income.unrepresentable + expense.unrepresentable).distinct()
    val complete: Boolean get() = income.complete && expense.complete
}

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
/**
 * The currencies the export sheet shows for a report, taken from the writer's own rule so the sheet and the file agree by construction.
 *
 * The writer keeps only currencies that hold a row (CashbookExport.targetCurrencies); the sheet used to map over every currency the cashbook
 * offers, so an «الكل» preview showed a section for a currency the file would not carry. Asking the writer removes the second rule rather than
 * keeping two rules in step. [candidates] is only the fallback for a writer rule that comes back empty, which it does not do today.
 */
fun exportPreviewCurrencies(
    ledger: app.qayyid.data.Snapshot,
    cash: app.qayyid.data.CashbookSnapshot,
    currencyOrAll: String,
    candidates: List<String>,
): List<String> {
    val fromTheWriter = app.qayyid.data.CashbookExport.targetCurrencies(ledger, cash, currencyOrAll)
    return fromTheWriter.ifEmpty { candidates }
}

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
    return CashTotalsInBase(income, expense)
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

/** The original row API returns the displayed rows and every unconverted currency, in encounter order. */
fun rowsInBase(items: List<CashItem>, base: String): Pair<List<CashItem>, List<String>> =
    cashRowsInBase(items, base).let { rows -> rows.items to rows.exclusions().map { it.code }.distinct() }

internal data class CashRowsInBase(
    val items: List<CashItem>,
    val rejected: List<Pair<CashItem, ExclusionCause>>,
) {
    fun exclusions(include: (CashItem) -> Boolean = { true }): List<CurrencyExclusion> = rejected.asSequence()
        .filter { include(it.first) }.map { (row, cause) -> CurrencyExclusion(row.currency, cause) }.distinct().toList()
}

/** A rejected row remains visible in its original currency and amount. The diagnostics retain why it did not convert. */
internal fun cashRowsInBase(items: List<CashItem>, base: String): CashRowsInBase {
    val rejected = mutableListOf<Pair<CashItem, ExclusionCause>>()
    val out = items.map { item ->
        when (val conversion = convertToBase(item.amountMinor, item.currency, base)) {
            is BaseConversion.Excluded -> {
                rejected += item to conversion.cause
                item
            }
            is BaseConversion.Converted -> item.copy(currency = base, amountMinor = conversion.minor)
        }
    }
    return CashRowsInBase(out, rejected)
}

internal fun exclusionNotes(
    exclusions: List<CurrencyExclusion>,
    noRate: (String) -> String,
    tooLarge: (String) -> String,
): String? = exclusions.distinctBy { it.code }.joinToString("\n") { exclusion ->
    val name = S.currencyShort(exclusion.code)
    when (exclusion.cause) {
        ExclusionCause.NO_RATE -> noRate(name)
        ExclusionCause.CONVERSION_OVERFLOW, ExclusionCause.SUM_OVERFLOW -> tooLarge(name)
    }
}.ifBlank { null }

internal fun cardExclusionNotes(exclusions: List<CurrencyExclusion>?): String? =
    exclusionNotes(exclusions.orEmpty(), S::excludedNoRate, S::excludedTooLarge)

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
