package app.qayyid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.QayyidApp
import app.qayyid.P
import app.qayyid.S
import app.qayyid.data.LocalClock
import app.qayyid.data.SessionRates
import app.qayyid.data.Snapshot
import app.qayyid.domain.FxEstimate
import app.qayyid.domain.Side

fun countryCurrency(snap: Snapshot): String =
    S.countries.firstOrNull { it.first == snap.business?.country }?.third ?: snap.currencies.firstOrNull() ?: ""

/** The display currency: the book's choice, else the country currency. It lives in the book now, so it restores with it. */
fun baseCurrency(snap: Snapshot): String = snap.displayBase

/**
 * The order every currency list in the app reads in: the display currency first, then SAR, then USD, then EUR, then the
 * rest by ISO code. One function for the Home cards, the entry chips, the currencies screen and its add list, so the four
 * cannot drift apart. The owner set this order on 11 Dec 2026.
 *
 * The display currency leads because it is the book's own state: it is the currency the figures are read in. A currency
 * the shop has not enabled is never put in front, because only [active] is ordered here. The tiebreak among the rest is
 * the ISO code rather than the order the shop enabled them, so two phones holding the same currencies list them the same.
 */
fun currencyOrder(codes: List<String>, usage: Map<String, Long> = emptyMap()): List<String> =
    app.qayyid.domain.CurrencyOrder.of(codes, usage)

/**
 * The palette entry for row [i]. The colour lists are three long and the rows are however many currencies the book holds,
 * so indexing them directly threw an IndexOutOfBoundsException on the fourth currency. Cycling cannot run out.
 */
internal fun <T> paletteAt(list: List<T>, i: Int): T = list[i % list.size]

/** Home card: estimated totals in the base currency. Display only. Currencies without a rate are left out and named. */
@Composable
fun EstimateCard(
    snap: Snapshot,
    curs: List<String>,
    rec: List<Pair<String, Long>>,
    pay: List<Pair<String, Long>>,
    expanded: Boolean? = null,
    onToggle: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val t = LocalTokens.current
    // Rates are never stored: the only ones that can reach this card are the ones typed in this session. With the
    // one-currency view off there is nothing to convert with, so each currency shows its own total and none is added up
    // across currencies - the card never invents a single number out of a rate nobody entered.
    val sessionBase = SessionRates.base
    val base = sessionBase ?: baseCurrency(snap)
    val rates = SessionRates.rates
    val r = FxEstimate.total(base, rec, rates)
    val p = FxEstimate.total(base, pay, rates)
    val missing = if (sessionBase != null) (r.missing + p.missing).distinct() else emptyList()
    // Too large to represent is a different fact from no rate typed, and it gets its own line: telling the merchant a currency is
    // "without a rate" when the rate exists and the amount does not fit sends him to type a rate that changes nothing.
    val tooLarge = if (sessionBase != null) (r.unrepresentable + p.unrepresentable).distinct() else emptyList()
    // The same order every other currency list uses: the display currency, then SAR, USD, EUR, then the rest by code.
    val perCurrency = app.qayyid.domain.CurrencyOrder.of((rec.map { it.first } + pay.map { it.first }).distinct())
        .map { c -> c to (rec.filter { it.first == c }.sumOf { it.second } - pay.filter { it.first == c }.sumOf { it.second }) }
    val rowBgs = if (t.isDark) {
        listOf(
            Color(0xFF34D399).copy(alpha = 0.09f),
            Color(0xFFF48A7A).copy(alpha = 0.11f),
            Color(0xFFA78BFA).copy(alpha = 0.12f)
        )
    } else {
        listOf(Color(0xFFEFFAF5), Color(0xFFFEF2F2), Color(0xFFF4F0FE))
    }
    val rowBorders = if (t.isDark) {
        listOf(
            Color(0xFF34D399).copy(alpha = 0.22f),
            Color(0xFFF48A7A).copy(alpha = 0.24f),
            Color(0xFFA78BFA).copy(alpha = 0.26f)
        )
    } else {
        listOf(
            Color(0xFF1F8A68).copy(alpha = 0.22f),
            Color(0xFFC1382A).copy(alpha = 0.22f),
            Color(0xFF6B17CD).copy(alpha = 0.20f)
        )
    }
    val dotColors = if (t.isDark) {
        listOf(Color(0xFF4FD1BF), Color(0xFFF48A7A), Color(0xFFB692FF))
    } else {
        listOf(Color(0xFF1F8A68), Color(0xFFC93A2B), Color(0xFF6B17CD))
    }
    val valColors = if (t.isDark) {
        listOf(Color(0xFF6EE7B7), Color(0xFFFCA5A5), Color(0xFFD8C7FF))
    } else {
        listOf(Color(0xFF136B50), Color(0xFFB5382A), Color(0xFF4914A3))
    }
    var localExpanded by remember { mutableStateOf(false) }
    val isExpanded = expanded ?: localExpanded
    val toggleFn = onToggle ?: { localExpanded = !localExpanded }
    val netEst = if (sessionBase != null) r.totalMinor - p.totalMinor else 0L
    val amethystGrad = if (t.isDark) {
        listOf(Color(0xFF2F2654), Color(0xFF3D316B), Color(0xFF2D2C5A))
    } else {
        listOf(Color(0xFF3E296E), Color(0xFF53388A), Color(0xFF3B3578))
    }
    CollapsibleCard(
        title = S.estTotal,
        subtitle = if (sessionBase != null) S.currencyName(base) else S.estPerCurrency,
        glyph = "⇄",
        glyphBg = Color(0x29FFFFFF),
        glyphColor = Color.White,
        sheetGlyphBg = t.lavTint,
        sheetGlyphColor = t.lav,
        // The figure is a magnitude with the card's own short word beside it, never a minus sign: the net card on Home says
        // the same thing the same way, and two screens showing the same balance in two shapes is how a merchant misreads one.
        summaryText = if (sessionBase != null) rowWithWord(netRowWord(netEst), formatMinor(app.qayyid.export.Unsigned.magnitude(netEst), base)) + " " + S.currencyShort(base)
        else perCurrency.joinToString(" · ") { rowWithWord(netRowWord(it.second), formatMinor(app.qayyid.export.Unsigned.magnitude(it.second), it.first)) + " " + S.currencyShort(it.first) },
        summaryColor = if (netEst < 0L) Color(0xFFF3B3AD) else Color(0xFFD4C4FF),
        // The converted figure leaves out every currency with no typed rate, and that warning used to live only inside the
        // open card: the collapsed number was a net that quietly excluded money. The same sentence, on the collapsed card.
        summaryNote = notesText(
            if (missing.isNotEmpty()) S.estMissing + " " + missing.joinToString("، ") { S.currencyName(it) } + " · " + S.estSetRate else null,
            tooLargeNote(tooLarge),
        ),
        heroGradient = amethystGrad,
        borderColor = Color(0x42D4C4FF),
        expanded = isExpanded,
        onToggle = toggleFn,
        topAligned = true,
modifier = modifier.testTag("card_estimate"),
    ) {
        Text(if (sessionBase != null) S.estNote else S.estPerCurrencyNote, color = t.textSecondary, fontSize = 11.sp)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            // Off: one row per currency, each in its own money. On: the three totals converted into the session's currency.
            // The two debt totals are what they say they are and carry no direction; the net row and every per-currency row
            // are a balance that can stand either way, so those carry the card's word instead of a minus sign.
            // Every figure on this card is in one currency: the session's base when the one-currency view is on, and its
            // own currency on each row when it is off. The row carries that code so the decimals follow it.
            val rows: List<Triple<String, Long, String>> = if (sessionBase != null) listOf(
                Triple(if (isPersonalBook()) P.receivableTitle else S.totalCustomerDebt, r.totalMinor, base),
                Triple(if (isPersonalBook()) P.payableTitle else S.totalSupplierDebt, p.totalMinor, base),
                Triple(S.netLabel, netEst, base)
            ) else perCurrency.map { (c, v) -> Triple(S.currencyName(c), v, c) }
            rows.forEachIndexed { i, (l, v, cur) ->
                Row(
                    Modifier.fillMaxWidth()
                        .background(paletteAt(rowBgs, i), RoundedCornerShape(13.dp))
                        .border(1.dp, paletteAt(rowBorders, i), RoundedCornerShape(13.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Box(Modifier.size(8.dp).background(paletteAt(dotColors, i), CircleShape))
                        Text(l, color = t.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(8.dp))
                    // The three converted totals are figures, not balances, so only the net row and the per-currency rows
                    // carry the card's own word instead of a minus sign.
                    val directed = sessionBase == null || i == 2
                    val figure = if (directed) rowWithWord(netRowWord(v), formatMinor(app.qayyid.export.Unsigned.magnitude(v), cur)) else formatMinor(v, cur)
                    FitAmountText(figure, paletteAt(valColors, i), 14f, FontWeight.Bold, modifier = Modifier.testTag("est_$i"))
                }
            }
        }
        if (missing.isNotEmpty() || tooLarge.isNotEmpty()) {
            val warnBg = if (t.isDark) Color(0xFFF2C66D).copy(alpha = 0.10f) else Color(0xFFFFF9EB)
            val warnBorder = if (t.isDark) Color(0xFFF2C66D).copy(alpha = 0.24f) else Color(0xFFD4951F).copy(alpha = 0.24f)
            val warnText = if (t.isDark) Color(0xFFFCD34D) else Color(0xFF9A690D)
            val warnModifier = Modifier.fillMaxWidth()
                .background(warnBg, RoundedCornerShape(11.dp))
                .border(1.dp, warnBorder, RoundedCornerShape(11.dp))
                .padding(horizontal = 11.dp, vertical = 8.dp)
            if (missing.isNotEmpty()) Text(
                S.estMissing + " " + missing.joinToString("، ") { S.currencyName(it) } + " · " + S.estSetRate,
                color = warnText,
                fontSize = 11.sp,
                modifier = warnModifier.testTag("est_missing")
            )
            // The other reason a currency is not in the figure: the rate exists and the amount does not fit. Named with the same
            // "too large" wording the one-currency view uses, so the same money reads the same way on both screens.
            if (tooLarge.isNotEmpty()) Text(
                tooLargeNote(tooLarge)!!,
                color = warnText,
                fontSize = 11.sp,
                modifier = warnModifier.testTag("est_too_large")
            )
        }
    }
}

@Composable
/**
 * The display currency, and nothing else. Rates are not stored or edited here any more: they change, so they are typed in the
 * one-currency view and kept for that session. The two writers this screen used to call (setFxRate, removeFxRate) now have no
 * caller in the app; they stay in the repository because the table stays, and a restore still strips it.
 */
fun RatesScreen(
    snap: Snapshot,
    onPickDisplay: (String) -> Unit,
    onBack: () -> Unit,
) {
    val t = LocalTokens.current
    val base = baseCurrency(snap)
    // What can be picked: the currencies this book actually holds, plus the display currency so the field can always show what is set.
    // Nothing else - not the catalog, and not USD either: USD is a single fixed code, not the catalog, and a fresh book holds exactly one
    // currency row, so offering it here let him confirm a currency the book does not have, after which Store.displayBase fell back to the
    // book's own and the choice was silently discarded (Fateh's review and audit round 2, 17 Dec 2026). The order is CurrencyOrder's.
    val allCurs = (currencyOrder(snap.currencies, snap.currencyUsage) + snap.displayBase).filter { it.isNotEmpty() }.distinct()
    val curs = allCurs.filter { it != base }
    var pendingBase by remember(base, allCurs) { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.displayCurrencyTitle, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // The line under the picker, and the one under the rows, are the owner's words: display only, nothing changes.
            HeroCard {
                Text(S.displayCurrencyNote, color = heroMuted(), fontSize = 13.sp)
            }
            // The display currency: the currency the book counts in. It is not a rate, so it is still chosen here; changing
            // it no longer rewrites anything, because there are no stored rates to rewrite.
            GroupCard {
                Text(S.displayCurrencyTitle, color = t.text, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                // The same dropdown as every other currency field, over a list this screen decides: the book's own currencies in the
                // shared order, plus the display currency itself. It used to describe and build a wider list (entries first, then the
                // other enabled ones, then USD) - the description and the code are the same list again.
                CurrencyDropdown(
                    codes = allCurs,
                    selected = base,
                    onSelect = { if (it != base) pendingBase = it },
                    fieldTag = "display_field",
                    itemTag = { "display_$it" },
                    fillWidth = true,
                )
            }
            pendingBase?.let { c ->
                QayyidDialog(
                    onDismiss = { pendingBase = null }, title = S.displayCurrencyTitle, content = { Text(S.displayCurrencyNote) },
                    confirmButton = {
                        androidx.compose.material3.TextButton(onClick = { onPickDisplay(c); pendingBase = null }, modifier = Modifier.testTag("display_confirm")) {
                            Text(S.baseChangeConfirm, color = t.navy)
                        }
                    },
                    dismissButton = {
                        androidx.compose.material3.TextButton(onClick = { pendingBase = null }, modifier = Modifier.testTag("display_cancel")) {
                            Text(S.baseChangeCancel, color = t.textSecondary)
                        }
                    },
                )
            }
            // Rates are no longer stored or edited here: they change, so they are typed in the one-currency view and kept
            // for that session only. This screen manages the currencies themselves (enabled list, decimals) and nothing else.
            GroupCard {
                Text(S.ratesNotStored, color = t.text, fontSize = 14.sp, modifier = Modifier.testTag("rates_not_stored"))
            }
        }
    }
}

@Composable
internal fun RateRow(
    cur: String,
    base: String,
    saved: Long?,
    onSetRate: (String, Long, String) -> Unit,
    onRemoveRate: (String) -> Unit,
) {
    val t = LocalTokens.current
    var text by remember(cur, base) { mutableStateOf(saved?.let { fmt(it) } ?: "") }
    var err by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().softCard(t).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(S.rateLabel(cur, base), color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        OutlinedTextField(text, { text = it; err = null }, singleLine = true, isError = err != null, shape = RoundedCornerShape(14.dp),
            // A decimal keyboard: a rate has a decimal point, so the pad offers one. A comma can still be pasted in, which is what the
            // refusal above is for.
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
            supportingText = { err?.let { Text(it) } }, modifier = Modifier.fillMaxWidth().testTag("rate_$cur"))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                // A rate is a display estimate, so removing one is not a destructive act on the books: it just stops the equivalent showing.
                if (saved != null) SoftButton(S.clearDate, "rate_clear_$cur") { onRemoveRate(cur) }
                SoftButton(S.rateSave, "rate_save_$cur") {
                    // Three outcomes, three messages: over the ceiling is not the same as unreadable, and neither is silent.
                    // The comma is REFUSED, not translated: "500,000" used to become "500.000" and save as rate 500, which then made every
                    // equivalent in the app wrong by 1000x with a stored rate that looked valid. A grouping separator in a rate is a typo,
                    // and refusing it is the only reading that cannot be silently wrong. The Arabic decimal separator is a decimal point.
                    when (val p = FxEstimate.parseRateChecked(text.replace('٫', '.'))) {
                        is FxEstimate.Parsed.Ok -> {
                            onSetRate(cur, p.scaled, LocalClock.today().toString())
                            err = null
                        }
                        FxEstimate.Parsed.TooHigh -> err = S.rateTooHigh
                        FxEstimate.Parsed.Invalid -> err = S.rateInvalid
                    }
                }
            }
        }
    }
}

/** Scaled 10^6 integer back to text without floating point: 500_000_000 -> "500", 3_750_000 -> "3.75". */
private fun fmt(scaled: Long): String {
    val whole = scaled / FxEstimate.SCALE
    val frac = (scaled % FxEstimate.SCALE).toString().padStart(6, '0').trimEnd('0')
    return if (frac.isEmpty()) "$whole" else "$whole.$frac"
}
