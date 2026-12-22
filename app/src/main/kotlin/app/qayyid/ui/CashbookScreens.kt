@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.qayyid.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.P
import app.qayyid.S
import app.qayyid.data.CashCategoryBreakdown
import app.qayyid.data.CashItem
import app.qayyid.data.CashKind
import app.qayyid.data.CashSource
import app.qayyid.data.CashbookAggregator
import app.qayyid.data.CashbookExport
import app.qayyid.data.CashbookFilter
import app.qayyid.data.CashbookFiltering
import app.qayyid.data.CashItemStatus
import app.qayyid.data.AdvancedTransactionSearch
import app.qayyid.data.CashbookPeriodSummaryRules
import app.qayyid.data.CashbookSnapshot
import app.qayyid.data.CashbookSummaryPeriod
import app.qayyid.data.CashbookWeek
import app.qayyid.data.LocalClock
import app.qayyid.data.ShareStatement
import app.qayyid.data.Snapshot
import app.qayyid.data.StatementFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Dedicated calm financial design tokens for Cashbox & Expenses.
 * Preserves existing Light/Dark theme switching while eliminating neon saturation.
 */
private data class CashTokens(
    val bg: Color,
    val bgEnd: Color,
    val surface: Color,
    val surface2: Color,
    val recessed: Color,
    val border: Color,
    val text: Color,
    val text2: Color,
    val text3: Color,
    val accent: Color,
    val accentFill: Color,
    val accentOn: Color,
    val accentTint: Color,
    val accentBorder: Color,
    val inc: Color,
    val incTint: Color,
    val incBorder: Color,
    val incBar: Color,
    val exp: Color,
    val expTint: Color,
    val expBorder: Color,
    val expBar: Color,
)

@Composable
private fun rememberCashTokens(): CashTokens {
    val dark = LocalTokens.current.isDark
    return remember(dark) {
        if (dark) {
            CashTokens(
                bg = Color(0xFF15201B),
                bgEnd = Color(0xFF101914),
                surface = Color(0xFF1F3029),
                surface2 = Color(0xFF273D34),
                recessed = Color(0xFF17251F),
                border = Color(0x29B0C2E2),
                text = Color(0xFFEAF0FA),
                text2 = Color(0xFFA7B6D0),
                text3 = Color(0xFF8B9BB8),
                accent = Color(0xFF7BC4BC),
                accentFill = Color(0xFF26706B),
                accentOn = Color(0xFFF8FAFC),
                accentTint = Color(0x247BC4BC),
                accentBorder = Color(0x4D7BC4BC),
                inc = Color(0xFF63C2A3),
                incTint = Color(0x1F63C2A3),
                incBorder = Color(0x4063C2A3),
                incBar = Color(0xFF4EA085),
                exp = Color(0xFFDC8E8A),
                expTint = Color(0x1FDC8E8A),
                expBorder = Color(0x40DC8E8A),
                expBar = Color(0xFFB87471),
            )
        } else {
            CashTokens(
                bg = Color(0xFFF4F6F5),
                bgEnd = Color(0xFFEAF0EE),
                surface = Color(0xFFFFFFFF),
                surface2 = Color(0xFFF6FAF8),
                recessed = Color(0xFFE7EFEA),
                border = Color(0x1F16223E),
                text = Color(0xFF142028),
                text2 = Color(0xFF4B5C68),
                text3 = Color(0xFF60717D),
                accent = Color(0xFF2A7B76),
                accentFill = Color(0xFF2A7B76),
                accentOn = Color(0xFFF8FAFC),
                accentTint = Color(0xFFE4F3EE),
                accentBorder = Color(0x3D2A7B76),
                inc = Color(0xFF1E6E5C),
                incTint = Color(0xFFE4F3EE),
                incBorder = Color(0x381E6E5C),
                incBar = Color(0xFF2A7B76),
                exp = Color(0xFFA84642),
                expTint = Color(0xFFFAECEB),
                expBorder = Color(0x38A84642),
                expBar = Color(0xFFB85450),
            )
        }
    }
}

/**
 * Normalizes Arabic/Eastern digits and enforces up to 15 integer digits plus as many decimal places as [currency] has: two
 * for a riyal, three for a Kuwaiti dinar, none at all for a yen. A typed amount is kept as typed (the ledger cap needs 12
 * whole digits); the cap itself is enforced when the entry is saved, with the "amount too large" message. Shared across
 * Add Income/Expense, Add Debt/Payment, the wallet deposit and the cashbook entry, so one field cannot accept a digit the
 * others refuse.
 */
internal fun sanitizeAmountInput(raw: String, currency: String): String {
    val decimals = app.qayyid.domain.Currencies.exponent(currency)
    val sb = StringBuilder()
    var hasDot = false
    var intLen = 0
    var fracLen = 0
    // The digit mapping is shared with the exchange-rate field (app.qayyid.domain.Digits), so the two cannot drift apart.
    for (mapped in app.qayyid.domain.Digits.toAscii(raw)) {
        when {
            mapped in '0'..'9' -> {
                if (hasDot) {
                    if (fracLen < decimals) {
                        sb.append(mapped)
                        fracLen++
                    }
                } else {
                    if (sb.length == 1 && sb[0] == '0') {
                        sb.setCharAt(0, mapped)
                        intLen = 1
                    } else if (intLen < 15) {
                        sb.append(mapped)
                        intLen++
                    }
                }
            }
            // A currency with no decimals has no fraction to type: the point is refused rather than starting a "0." that
            // could never be saved.
            mapped == '.' && !hasDot && decimals > 0 -> {
                hasDot = true
                if (sb.isEmpty()) {
                    sb.append("0.")
                    intLen = 1
                } else {
                    sb.append('.')
                }
            }
        }
    }
    return sb.toString()
}

/**
 * [clean] with a comma every three digits of the whole part: the same separator [formatMinor] prints, so the field a person
 * types into and the figure it becomes read the same way. The fraction and the dot are left exactly where they are.
 */
internal fun groupAmountInput(clean: String): String {
    val dot = clean.indexOf('.')
    val whole = if (dot < 0) clean else clean.substring(0, dot)
    val frac = if (dot < 0) "" else clean.substring(dot)
    val sb = StringBuilder(whole.length + whole.length / 3)
    for (i in whole.indices) {
        if (i > 0 && (whole.length - i) % 3 == 0) sb.append(',')
        sb.append(whole[i])
    }
    return sb.toString() + frac
}

/** The grouped text, and where the caret goes so it stays among the same digits once the separators are in. */
internal data class GroupedAmount(val text: String, val cursor: Int)

/**
 * What an amount field shows while a person types: [sanitizeAmountInput]'s digits, grouped, with the caret moved to the
 * same place among the digits it was in before the commas were added. The separator is presentation only; the parser
 * strips it, so the value that reaches the book is the ungrouped figure.
 */
internal fun groupedAmountInput(raw: String, currency: String, cursor: Int): GroupedAmount {
    val clean = sanitizeAmountInput(raw, currency)
    val grouped = groupAmountInput(clean)
    // Counted by sanitising the text before the caret rather than by counting characters in the raw input: the sanitiser
    // inserts a leading zero for a typed point, and counting raw characters put the caret between that zero and the point,
    // so the next digit landed in front of it and an intended 0.50 became 5.00.
    val before = sanitizeAmountInput(raw.take(cursor.coerceIn(0, raw.length)), currency).length
    var seen = 0
    var i = 0
    while (i < grouped.length && seen < before) {
        if (grouped[i].isDigit() || grouped[i] == '.') seen++
        i++
    }
    return GroupedAmount(grouped, i)
}

/** Why an amount field would not take a change. The cause is kept so the field can say which one it was. */
internal enum class AmountRefusal { NONE, FRACTION, NO_DECIMALS, SEPARATOR, NOT_MONEY }

/**
 * One rule for every amount field, whatever route the text arrived by: the question is not how the change happened but whether
 * the field can read the result as money in this currency without dropping anything.
 *
 * Every paste rule here used to infer "this was a paste" from net text growth (raw.length > previous.length + 1), which is a guess
 * about what the keyboard did rather than a fact about it: a same-length replacement slipped past it, and an IME that delivers a
 * paste as separate keystrokes took the typing path instead (Fateh's closeout, 22 Dec 2026). Asking about the result makes the
 * route irrelevant, and a selection replaced with «12,5» is then just one more way of producing text that cannot be read.
 *
 * A deletion is always allowed, because it can leave a comma that no longer groups ("1,23") and that has to stay editable.
 */
internal fun amountRefusal(previous: String, raw: String, currency: String): AmountRefusal {
    // A deletion only - what is left is still a subsequence of what was there - is always allowed, because it can leave a
    // comma that no longer groups ("1,23") and that has to stay editable. Length is not the test: a replacement that removes
    // more than it adds ("1,234" -> "12,5") is shorter and is still a change that has to be read.
    if (raw == previous || raw.isEmpty() || isDeletionOnly(previous, raw)) return AmountRefusal.NONE
    val n = app.qayyid.domain.Digits.toAscii(raw).replace('\u066C', ',')
    // Anything the sanitiser would have to delete - a letter, a space, a second point, a stray mark - is refused instead, so the
    // field never removes something he typed under his eyes.
    if (!n.all { it.isDigit() || it == ',' || it == '.' }) return AmountRefusal.NOT_MONEY
    if (n.count { it == '.' } > 1) return AmountRefusal.NOT_MONEY
    val exponent = app.qayyid.domain.Currencies.exponent(currency)
    val dot = n.indexOf('.')
    if (dot >= 0) {
        if (exponent == 0) return AmountRefusal.NO_DECIMALS
        val frac = n.substring(dot + 1)
        if (frac.contains(',')) return AmountRefusal.SEPARATOR
        if (frac.count { it.isDigit() } > exponent) return AmountRefusal.FRACTION
    }
    val whole = n.substringBefore('.')
    if (whole.contains(',') && !validThousands(whole)) return AmountRefusal.SEPARATOR
    return AmountRefusal.NONE
}

/** True when [raw] is [previous] with characters removed and nothing else: a deletion, which every amount field allows. */
internal fun isDeletionOnly(previous: String, raw: String): Boolean {
    var i = 0
    for (c in previous) {
        if (i < raw.length && raw[i] == c) i++
    }
    return i == raw.length
}

/** True when the field must keep what it had. The reason is [amountRefusal]. */
internal fun refusesAmountChange(previous: String, raw: String, currency: String): Boolean =
    amountRefusal(previous, raw, currency) != AmountRefusal.NONE

/**
 * What the field says when it refuses, in the words of the cause. One sentence for a long fraction, a typed comma, a letter and a
 * dot in a zero-decimal currency told a merchant nothing about what to do (Fateh's sweep, 22 Dec 2026).
 */
internal fun amountRefusalText(reason: AmountRefusal, currency: String): String = when (reason) {
    AmountRefusal.FRACTION -> S.amountFractionLimit(app.qayyid.domain.Currencies.exponent(currency))
    AmountRefusal.NO_DECIMALS -> S.amountNoDecimals
    AmountRefusal.SEPARATOR -> S.amountSeparator
    else -> S.amountNotMoney
}

/**
 * True when the figure typed is above the ledger's documented cap, so the field can refuse it there instead of letting
 * a figure no ledger row may hold be saved into a budget (S3a/S3b, 21 Dec 2026). A figure the parser cannot read is not
 * this function's business: it returns false and the field's own refusal rule has already dealt with it.
 */
internal fun amountAboveLedgerLimit(raw: String, currency: String): Boolean {
    val minor = parseAmount(raw, currency) ?: return false
    return minor > app.qayyid.domain.Ledger.MAX_UNITS
}

/**
 * The grouped figure, drawn without touching the value: the field keeps exactly what the keyboard typed, so the
 * keyboard's composing text is never rewritten under it - which is how a real keyboard ends up dropping digits after
 * the app has inserted a separator it never typed (Hameed, 21 Dec 2026). The separators are a display only, and the
 * offsets map by counting the characters the grouping keeps, so the caret stays among the same digits.
 */
internal class GroupedAmountTransformation(private val currency: String) : androidx.compose.ui.text.input.VisualTransformation {
    override fun filter(text: androidx.compose.ui.text.AnnotatedString): androidx.compose.ui.text.input.TransformedText {
        val shown = groupAmountInput(sanitizeAmountInput(text.text, currency))
        return androidx.compose.ui.text.input.TransformedText(
            androidx.compose.ui.text.AnnotatedString(shown),
            amountOffsetMapping(text.text, shown),
        )
    }
}

private fun moneyChar(c: Char) = c.isDigit() || c == '.'

/** The offsets between what he typed and the grouped figure drawn over it: both count the same money characters. */
internal fun amountOffsetMapping(original: String, shown: String): androidx.compose.ui.text.input.OffsetMapping =
    object : androidx.compose.ui.text.input.OffsetMapping {
        override fun originalToTransformed(offset: Int): Int {
            val keep = original.take(offset.coerceIn(0, original.length)).count { moneyChar(it) }
            var seen = 0
            var i = 0
            while (i < shown.length && seen < keep) {
                if (moneyChar(shown[i])) seen++
                i++
            }
            return i
        }

        override fun transformedToOriginal(offset: Int): Int {
            val keep = shown.take(offset.coerceIn(0, shown.length)).count { moneyChar(it) }
            var seen = 0
            var i = 0
            while (i < original.length && seen < keep) {
                if (moneyChar(original[i])) seen++
                i++
            }
            return i
        }
    }

/**
 * Where the caret goes when a form is restored: the offset it was saved with, clamped to the text that came back, or the
 * end of the amount when nothing was saved. A restored field with the caret at zero prepends the next digit instead of
 * appending it, which silently changes the amount.
 */
internal fun restoredCaretOffset(saved: Int, textLength: Int): Int =
    if (saved < 0) textLength else saved.coerceIn(0, textLength)

/**
 * The list's bounds for a preset. The five presets the cashbook screen's own row offers come from the SAME rule the summary card
 * reads ([CashbookPeriodSummaryRules.bounds]), so the two surfaces cannot drift apart about which rows a period holds. The two
 * presets that are not on that row - the Home card's rolling 7 days and the export sheet's custom range - keep their own bounds.
 */
private fun cashPeriodBounds(preset: String): Pair<String?, String?> {
    val today = LocalClock.today()
    if (preset in setOf("today", "this_week", "this_month", "this_year", "all")) {
        val b = CashbookPeriodSummaryRules.bounds(summaryPeriodOf(preset), today)
        return b.fromIso to b.toIso
    }
    return when (preset) {
        "today" -> today.toString() to today.toString()
        // A rolling window, not a calendar week: it stays 7 days back from today and does not read CashbookWeek.START.
        "7d" -> today.minusDays(6).toString() to today.toString()
        // The calendar week starts on CashbookWeek.START (Saturday, the owner's decision of 13 Dec 2026), from one constant.
        "this_week" -> CashbookWeek.startOf(today).toString() to today.toString()
        "this_month" -> today.withDayOfMonth(1).toString() to today.toString()
        "this_year" -> today.withDayOfYear(1).toString() to today.toString()
        "custom" -> null to today.toString()
        // "All" ends today too, so an entry or payment dated in the future is not counted in the box until its day comes.
        else -> null to today.toString()
    }
}

private fun cashPeriodLabel(preset: String): String = when (preset) {
    "today" -> S.dateToday
    "7d" -> "آخر 7 أيام"
    "this_week" -> S.cashPeriodWeek
    "this_month" -> S.periodThisMonth
    "this_year" -> S.cashPeriodSummaryYear
    "custom" -> S.cashPeriodCustom
    else -> S.periodAll
}

private fun cashDateGroupLabel(dateIso: String): String {
    val today = LocalClock.today()
    return when (dateIso) {
        today.toString() -> S.dateToday
        today.minusDays(1).toString() -> S.dateYesterday
        // Any other day reads like every other date in the app: day, month, year. ISO never reaches the screen.
        else -> isolate(app.qayyid.export.StatementCsv.dateText(dateIso))
    }
}

@Composable
private fun CashCard(
    c: CashTokens,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(12.dp),
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.surface,
        border = BorderStroke(1.dp, c.border),
        modifier = modifier.fillMaxWidth(),
    ) {
        Box(Modifier.padding(padding)) { content() }
    }
}

/**
 * The one period row (decision of 13 Dec 2026): اليوم · الأسبوع · الشهر · السنة · الكل, and the summary card follows this same
 * choice. «فترة مخصصة» is not one of them - a custom range belongs to the export sheet.
 *
 * It SCROLLS rather than wraps: five chips do not fit one line on a 320px screen, and wrapping dropped «الكل» onto a second
 * line and cost the movements list that height. The words are unchanged; only the layout moves. A chip off the right edge is
 * still composed and still reachable by scrolling the row.
 */
@Composable
private fun PeriodRow(c: CashTokens, period: String, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    // The row keeps its scroll, and now says so: with the chips wider than the screen and nothing at the edge, a merchant on a small
    // phone with a large font saw four chips and had no reason to think a fifth existed (deep check, 22 Dec 2026).
    val scroll = rememberScrollState()
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(scroll).testTag("cash_period_row"),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(
                "today" to S.dateToday, "this_week" to S.cashPeriodWeek,
                "this_month" to S.periodThisMonth, "this_year" to S.cashPeriodSummaryYear,
                "all" to S.periodAll,
            ).forEach { (key, label) ->
                CashFilterChip(c, label, period == key, tag = "cash_period_" + key) { onPick(key) }
            }
        }
        if (scroll.canScrollForward) Text(
            S.cashPeriodMoreRight,
            color = c.text2, fontSize = 10.5.sp, modifier = Modifier.padding(start = 2.dp).testTag("cash_period_more"),
        )
    }
}

@Composable
private fun CashFilterChip(c: CashTokens, label: String, selected: Boolean, tag: String? = null, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) c.accentTint else c.surface,
        border = BorderStroke(1.dp, if (selected) c.accent else c.border),
        modifier = if (tag == null) Modifier.clickable(onClick = onClick) else Modifier.testTag(tag).clickable(onClick = onClick),
    ) {
        Text(
            label,
            color = if (selected) c.accent else c.text2,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
        )
    }
}

/** Level 1: Editorial underline tabs separating Movements from Analytics. */
@Composable
private fun CashSectionTabs(
    c: CashTokens,
    selected: String,
    movementsCount: Int,
    onSelect: (String) -> Unit,
) {
    val tabs = listOf(
        Triple("list", S.cashTabMovements, "($movementsCount)"),
        Triple("analytics", S.cashTabAnalytics, null),
    )
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            tabs.forEach { (id, label, count) ->
                val isSel = id == selected
                Column(
                    Modifier.weight(1f).clickable { onSelect(id) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        Modifier.padding(vertical = 11.dp, horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            label,
                            color = if (isSel) c.text else c.text2,
                            fontSize = 14.sp,
                            fontWeight = if (isSel) FontWeight.ExtraBold else FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (count != null) {
                            Text(
                                count,
                                color = if (isSel) c.accent else c.text3,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp)
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(if (isSel) c.accent else Color.Transparent),
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
    }
}

/** Level 2: Recessed segmented control shared across period & entry-kind switchers. */
@Composable
private fun <T> CashSegmentedTrack(
    c: CashTokens,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    activeBgFor: (T) -> Color? = { null },
    activeFgFor: (T) -> Color? = { null },
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = c.recessed,
        border = BorderStroke(1.dp, c.border),
        modifier = modifier,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            options.forEach { (value, label) ->
                val isSel = value == selected
                val bg = if (isSel) (activeBgFor(value) ?: c.surface2) else Color.Transparent
                val fg = if (isSel) (activeFgFor(value) ?: c.text) else c.text2
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = bg,
                    modifier = Modifier.weight(1f).clickable { onSelect(value) },
                ) {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            color = fg,
                            fontSize = 12.sp,
                            fontWeight = if (isSel) FontWeight.ExtraBold else FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CashInlineCurrencyBar(
    currencies: List<String>,
    selected: String,
    fullLabel: Boolean = false,
    onSelect: (String) -> Unit,
) {
    // The same dropdown as the entry form and the statement, in the cashbook's own compact size. It used to be a row of
    // pills that scrolled sideways, so on a small screen the chosen currency could sit outside the visible strip.
    CurrencyDropdown(
        codes = currencies,
        selected = selected,
        onSelect = onSelect,
        fieldTag = "cash_cur_field",
        itemTag = { "cash_cur_$it" },
        // The two label variants are the callers' own rule, kept as they were: the full name where the bar sits alone
        // above two or more currencies, the short form where it shares a line with the period and a total.
        fieldLabel = if (fullLabel) ({ S.currencyName(it) }) else ({ S.currencyShort(it) }),
        compact = true,
    )
}

/** Consistent 44dp action button with restrained semantic styling. */
@Composable
private fun CashActionButton(
    label: String,
    bg: Color,
    fg: Color,
    borderColor: Color,
    modifier: Modifier = Modifier,
    testTag: String? = null,
    heightDp: Int = 38,
    onClick: () -> Unit,
) {
    // The label must survive the largest font. Two buttons in one row share a prefix («إضافة دخل» / «إضافة مصروف») and the word that
    // tells them apart is the one an ellipsis cut, so at a large font the button grows to a second line instead of truncating, and the
    // minimum height is the touch target rather than a ceiling (deep check, 22 Dec 2026).
    val bigFont = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .heightIn(min = heightDp.dp)
            .let { if (testTag != null) it.testTag(testTag) else it }
            .clickable(onClick = onClick),
    ) {
        Box(Modifier.padding(horizontal = 12.dp, vertical = if (bigFont) 6.dp else 0.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                color = fg,
                fontSize = if (bigFont) 12.sp else 13.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = if (bigFont) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

/** A. Financial Summary Hero Card (Balance focal anchor + separated Income/Expense KPIs + subtle ratio bar). */
@Composable
private fun CashSummaryHeroCard(
    c: CashTokens,
    currency: String,
    periodTitle: String,
    incomeMinor: Long,
    expenseMinor: Long,
    netMinor: Long,
    count: Int,
    compact: Boolean = false,
    allPeriod: Boolean = false,
    converted: CashTotalsInBase? = null,
) {
    val totalVol = incomeMinor + expenseMinor
    val incPct = if (totalVol > 0L) ((incomeMinor * 100L) / totalVol).toInt().coerceIn(0, 100) else 50
    val expPct = if (totalVol > 0L) (100 - incPct).coerceIn(0, 100) else 50
    val incFrac = if (totalVol > 0L) (incomeMinor.toFloat() / totalVol.toFloat()).coerceIn(0.04f, 0.96f) else 0.5f
    val expFrac = if (totalVol > 0L) (1f - incFrac).coerceIn(0.04f, 0.96f) else 0.5f
    // A margin is a share of income; with no income there is none, and the card says a dash rather than a figure.
    val marginPct = marginPctOf(incomeMinor, netMinor)

    CashCard(c, padding = PaddingValues(if (compact) 12.dp else 14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${if (allPeriod) S.cashBalanceTitle else S.cashNetTitle} · $periodTitle · ${S.currencyName(currency)}",
                    color = c.text2,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(S.entriesCount(count.toLong()), color = c.text3, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    netText(netMinor, currency),
                    color = c.text,
                    fontSize = if (compact) 22.sp else 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                cardExclusionNotes(converted?.exclusions)?.let {
                    Text(it, color = c.text2, fontSize = 11.sp, modifier = Modifier.testTag("cash_net_exclusions"))
                }
                Text(
                    when {
                        count == 0 -> S.cashEmptyPeriod
                        // Exactly nothing is neither a surplus nor a shortfall: it used to say «فائض صافي في الصندوق» over a figure
                        // of zero. It now says so in words for the month; for any other period the sentence's own «هذا الشهر» would
                        // be false, so the card stays silent rather than print a claim that does not fit the period.
                        netMinor == 0L && periodTitle == S.periodThisMonth -> S.cashNetBalanced
                        netMinor == 0L -> ""
                        netMinor > 0L && marginPct != null && !compact -> "فائض صافي · \u2066$marginPct%\u2069 من إجمالي الدخل"
                        netMinor > 0L -> "فائض صافي في الصندوق"
                        else -> "المصروفات أعلى من المدخولات"
                    },
                    color = if (count == 0) c.text3 else if (netMinor > 0L) c.inc else if (netMinor < 0L) c.exp else c.text2,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                maxItemsInEachRow = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f) 1 else 2,
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = c.recessed,
                    border = BorderStroke(1.dp, c.border),
                    modifier = Modifier.weight(1f),
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier.size(22.dp).background(c.incTint, RoundedCornerShape(7.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("↓", color = c.inc, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                                }
                                Text(
                                    S.cashIncomesPlural,
                                    color = c.text2,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (totalVol > 0L) {
                                Text(
                                    "\u2066$incPct%\u2069",
                                    color = c.text2,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                        FitAmountText(formatMoneyEquivalent(app.qayyid.export.Unsigned.magnitude(incomeMinor), currency), c.inc, 14f, FontWeight.ExtraBold, Modifier.fillMaxWidth())
                        cardExclusionNotes(converted?.income?.exclusions)?.let {
                            Text(it, color = c.text2, fontSize = 11.sp, modifier = Modifier.testTag("cash_income_exclusions"))
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = c.recessed,
                    border = BorderStroke(1.dp, c.border),
                    modifier = Modifier.weight(1f),
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier.size(22.dp).background(c.expTint, RoundedCornerShape(7.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("↑", color = c.exp, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                                }
                                Text(
                                    S.cashExpensesPlural,
                                    color = c.text2,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (totalVol > 0L) {
                                Text(
                                    "\u2066$expPct%\u2069",
                                    color = c.text2,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                        FitAmountText(formatMoneyEquivalent(app.qayyid.export.Unsigned.magnitude(expenseMinor), currency), c.exp, 14f, FontWeight.ExtraBold, Modifier.fillMaxWidth())
                        cardExclusionNotes(converted?.expense?.exclusions)?.let {
                            Text(it, color = c.text2, fontSize = 11.sp, modifier = Modifier.testTag("cash_expense_exclusions"))
                        }
                    }
                }
            }

            if (totalVol > 0L) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(99.dp)).background(c.recessed),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        if (incomeMinor > 0L) {
                            Box(Modifier.weight(incFrac).height(6.dp).clip(RoundedCornerShape(99.dp)).background(c.incBar))
                        }
                        if (expenseMinor > 0L) {
                            Box(Modifier.weight(expFrac).height(6.dp).clip(RoundedCornerShape(99.dp)).background(c.expBar))
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("دخل \u2066$incPct%\u2069 · مصروف \u2066$expPct%\u2069", color = c.text3, fontSize = 11.sp)
                        Text(if (isPersonalBook()) P.cashAutoBadge else S.cashAutoSyncBadge, color = c.text3, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            } else {
                Text(if (isPersonalBook()) P.cashAutoBadge else S.cashAutoSyncBadge, color = c.text3, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun CashBreakdownBarRow(
    c: CashTokens,
    b: CashCategoryBreakdown,
    cur: String,
    barColor: Color,
    rankIndex: Int,
) {
    val pct = (b.fraction * 100f).toInt().coerceIn(0, 100)
    val alpha = (1f - rankIndex * 0.13f).coerceAtLeast(0.45f)
    // At the largest system text the figure and the percentage together are wider than the row, and the category, which is the
    // thing being read, was the part that gave way: its weight(1f) shrank to a sliver and every letter wrapped onto its own line
    // (run 51138008260, frame 02_cashbook_2_0_analysis). So above scale 1.4 the category takes the full width on its own line and
    // the figure sits under it, instead of the two sharing one line and the category losing.
    val bigFont = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f
    @Composable
    fun CategoryLabel(mod: Modifier) {
        Text(
            if (b.isAuto) "${b.category} · تلقائي" else b.category,
            color = c.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = if (bigFont) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = mod,
        )
    }
    @Composable
    fun Figures() {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(formatMoneyEquivalent(b.amountMinor, cur), color = c.text, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            Text("·", color = c.text3, fontSize = 11.sp)
            Text("\u2066$pct%\u2069", color = c.text2, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (bigFont) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CategoryLabel(Modifier.fillMaxWidth())
                Figures()
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CategoryLabel(Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Figures()
            }
        }
        Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(99.dp)).background(c.recessed)) {
            Box(
                Modifier
                    .fillMaxWidth(b.fraction.coerceAtLeast(0.04f))
                    .height(5.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(barColor.copy(alpha = alpha)),
            )
        }
    }
}

@Composable
fun CashbookHomeCardBody(
    ledger: Snapshot,
    cash: CashbookSnapshot,
    onAddCash: (CashKind) -> Unit,
    onOpenFull: () -> Unit,
) {
    val c = rememberCashTokens()
    val allItems = remember(ledger, cash) { CashbookAggregator.unifiedItems(ledger, cash) }
    val curs = remember(ledger, cash) { CashbookAggregator.currencies(ledger, cash) }
    var period by remember { mutableStateOf("this_month") }
    var cur by remember(curs) { mutableStateOf(curs.firstOrNull() ?: "YER") }
    val activeCur = if (cur in curs) cur else curs.firstOrNull() ?: "YER"
    val (fromIso, toIso) = cashPeriodBounds(period)
    val summary = remember(allItems, activeCur, fromIso, toIso) {
        CashbookAggregator.summarize(allItems, activeCur, fromIso, toIso)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (curs.size > 2) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CashSegmentedTrack(
                    c = c,
                    options = listOf("today" to S.dateToday, "7d" to "7 أيام", "this_month" to "الشهر", "all" to S.periodAll),
                    selected = period,
                    onSelect = { period = it },
                )
                CashInlineCurrencyBar(currencies = curs, fullLabel = true, selected = activeCur, onSelect = { cur = it })
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CashSegmentedTrack(
                    c = c,
                    options = listOf("today" to S.dateToday, "7d" to "7 أيام", "this_month" to "الشهر", "all" to S.periodAll),
                    selected = period,
                    onSelect = { period = it },
                    modifier = Modifier.weight(1f),
                )
                if (curs.size > 1) {
                    CashInlineCurrencyBar(currencies = curs, selected = activeCur, onSelect = { cur = it })
                }
            }
        }

        CashSummaryHeroCard(
            c = c,
            currency = activeCur,
            periodTitle = cashPeriodLabel(period),
            incomeMinor = summary.incomeMinor,
            expenseMinor = summary.expenseMinor,
            netMinor = summary.netMinor,
            count = summary.items.size,
            compact = true,
            allPeriod = period == "all",
        )

        if (summary.expenseBreakdown.isNotEmpty()) {
            CashCard(c, padding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(S.cashTopExpenses, color = c.text, fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold)
                        Text(formatMoneyEquivalent(app.qayyid.export.Unsigned.magnitude(summary.expenseMinor), activeCur), color = c.exp, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    summary.expenseBreakdown.take(3).forEachIndexed { idx, b ->
                        CashBreakdownBarRow(c, b, activeCur, c.expBar, idx)
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CashActionButton(
                    label = "+ ${S.cashAddIncomeAction}",
                    bg = c.incTint,
                    fg = c.inc,
                    borderColor = c.incBorder,
                    modifier = Modifier.weight(1f),
                    testTag = "home_add_income",
                ) { onAddCash(CashKind.INCOME) }
                CashActionButton(
                    label = "+ ${S.cashAddExpenseAction}",
                    bg = c.expTint,
                    fg = c.exp,
                    borderColor = c.expBorder,
                    modifier = Modifier.weight(1f),
                    testTag = "home_add_expense",
                ) { onAddCash(CashKind.EXPENSE) }
            }
            CashActionButton(
                label = S.cashOpenFull,
                bg = c.surface,
                fg = c.text,
                borderColor = c.border,
                modifier = Modifier.fillMaxWidth(),
                testTag = "home_open_cashbook",
            ) { onOpenFull() }
        }
    }
}

private fun cashExclusionTextIsClipped(layout: androidx.compose.ui.text.TextLayoutResult): Boolean {
    val last = layout.lineCount - 1
    if (last < 0) return false
    // Compose reports a visual overflow even when an Arabic line's fractional bottom only rounds past its pixel box.
    // Ellipsis, lost characters, or a line extending beyond that rounding pixel are actual truncation.
    return layout.getLineEnd(last) < layout.layoutInput.text.length ||
        (0..last).any { line ->
            layout.isLineEllipsized(line) || layout.getLineBottom(line) > layout.size.height + 1f ||
                layout.getLineRight(line) - layout.getLineLeft(line) > layout.size.width + 1f
        }
}

/** Keep a large-print note within two lines. Only a note that overflows opens the complete text on tap. */
@Composable
internal fun CashLedgerExclusionNote(note: String, color: Color, size: TextUnit, modifier: Modifier = Modifier) {
    val large = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f
    var clipped by remember(note, large) { mutableStateOf(false) }
    var open by remember(note) { mutableStateOf(false) }
    Text(note, color = color, fontSize = size,
        maxLines = if (large) 2 else kotlin.Int.MAX_VALUE,
        overflow = TextOverflow.Ellipsis,
        textAlign = androidx.compose.ui.text.style.TextAlign.End,
        modifier = if (clipped) modifier.clickable { open = true } else modifier,
        onTextLayout = { clipped = cashExclusionTextIsClipped(it) })
    if (open) QayyidDialog(
        onDismiss = { open = false }, title = S.cashbookTitle,
        confirmButton = { TextButton(onClick = { open = false }) { Text(S.back) } }, dismissButton = {},
        content = { Text(note, modifier = Modifier.verticalScroll(rememberScrollState()).testTag("cash_exclusion_full")) },
    )
}

@Composable
internal fun CashDateGroupedLedger(
    items: List<CashItem>,
    currency: String,
    emptyText: String,
    /** The one-currency view's base, or null when the rows are read in their own currencies. */
    base: String? = null,
    excludedRows: Map<CashItem, ExclusionCause> = emptyMap(),
    onOpenLinkedEntry: (String) -> Unit,
    onInspect: (CashItem) -> Unit,
    onDelete: (CashItem) -> Unit,
) {
    val c = rememberCashTokens()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val measureText = androidx.compose.ui.text.rememberTextMeasurer()
    val textStyle = androidx.compose.material3.LocalTextStyle.current
    if (items.isEmpty()) {
        CashCard(c) {
            Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                Text(emptyText, color = c.text2, fontSize = 14.sp)
            }
        }
        return
    }
    val grouped = remember(items) { items.groupBy { it.dateIso }.entries.toList() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        grouped.forEach { (dateIso, dayItems) ->
            // Cancelled payments stay visible in the day but moved no money: the day total skips them.
            // In the one-currency view a day total adds only the rows that were converted: a row in a currency with no rate is not
            // money in the base currency, and the row itself says so instead of being counted as if it were.
            val dayNet = dayItems.filter { !it.cancelled && (base == null || it.currency == base) }
                .sumOf { if (it.kind == CashKind.INCOME) it.amountMinor else -it.amountMinor }
            // Use the same conversion outcomes on the day total and the original rows it excludes.
            val dayExcluded = dayItems.mapNotNull { item ->
                if (item.cancelled) null else excludedRows[item]?.let { CurrencyExclusion(item.currency, it) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                // Day header: at large font sizes the signed day total must not squeeze the label to a sliver (one glyph per line), so it goes on its own line.
                val bigHeader = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f
                val dayLabel: @Composable (Modifier) -> Unit = { m ->
                    Row(m.testTag("cash_day_label"), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(cashDateGroupLabel(dateIso), color = c.text2, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        Text("· " + S.entriesCount(dayItems.size.toLong()), color = c.text3, fontSize = 11.5.sp)
                    }
                }
                val dayTotal: @Composable () -> Unit = {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            dayNetText(dayNet, currency),
                            color = if (dayNet >= 0L) c.inc else c.exp,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.testTag("cash_day_amount"),
                        )
                    }
                }
                if (bigHeader) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        dayLabel(Modifier.fillMaxWidth())
                        dayTotal()
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        dayLabel(Modifier.weight(1f))
                        dayTotal()
                    }
                }
                exclusionNotes(dayExcluded, S::dayExcludedNoRate, S::dayExcludedTooLarge)?.let { note ->
                    CashLedgerExclusionNote(note, c.text3, 10.5.sp, Modifier
                        .align(Alignment.End).padding(horizontal = 4.dp).testTag("cash_day_exclusions"))
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = c.surface,
                    border = BorderStroke(1.dp, c.border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        dayItems.forEachIndexed { idx, item ->
                            val isInc = item.kind == CashKind.INCOME
                            val accent = if (item.cancelled) c.text2 else if (isInc) c.inc else c.exp
                            val tint = if (isInc) c.incTint else c.expTint
                            val sourceMeta = when (item.source) {
                                CashSource.AUTO_CUSTOMER -> if (isPersonalBook()) P.cashSourceDebt else S.cashSourceAutoCustomer
                                CashSource.AUTO_SUPPLIER -> if (isPersonalBook()) P.cashSourcePayment else S.cashSourceAutoSupplier
                                CashSource.MANUAL -> null
                            }
                            // A cancelled row says so first, in the existing cancelled wording, before party, source and note.
                            val exclusion = if (item.cancelled) null else excludedRows[item]?.let { CurrencyExclusion(item.currency, it) }
                            val subLine = listOfNotNull(
                                if (item.cancelled) S.cancelled else null,
                                item.partyName, sourceMeta, item.note,
                            ).joinToString(" · ")
                                .ifEmpty { if (isInc) "قيد دخل يدوي" else "قيد مصروف يدوي" }
                            val big = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f
                            val rowMod = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val linked = item.linkedEntryId
                                    if (linked != null) onOpenLinkedEntry(linked) else onInspect(item)
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                            val iconBox: @Composable () -> Unit = {
                                Box(
                                    Modifier.size(38.dp).background(tint, RoundedCornerShape(11.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(if (isInc) "↓" else "↑", color = accent, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                                }
                            }
                            val textCol: @Composable (Modifier) -> Unit = { m ->
                                Column(m, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    // An advance is not a payment of a bill, and the ledger row says so (purpose = wallet_deposit). The row is
                                    // titled for what it is; the category underneath still carries the totals it belongs to, so no figure moves
                                    // (deep check, 22 Dec 2026).
                                    val title = if (item.purpose == "wallet_deposit") S.cashAdvanceWord else item.category
                                    Text(
                                        title,
                                        color = if (item.cancelled) c.text2 else c.text,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.testTag("cash_row_title_" + item.id),
                                    )
                                    Text(
                                        subLine,
                                        color = c.text2,
                                        fontSize = 12.sp,
                                        maxLines = if (big) 2 else 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            val amountCol: @Composable (Modifier) -> Unit = { m ->
                                Column(m, horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    // Sign inside the same left-to-right unit as the number and code; one line, shrinks when long.
                                    FitAmountText(
                                        formatMoney(item.amountMinor, item.currency),
                                        accent, 14f, FontWeight.ExtraBold,
                                        modifier = Modifier.testTag("cash_row_amount_" + item.id),
                                        strike = item.cancelled,
                                    )
                                    if (item.source == CashSource.MANUAL && !item.cancelled) {
                                        Text(
                                            S.cashDeleteConfirm,
                                            color = c.text3,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.testTag("cash_delete_link").clickable { onDelete(item) }.padding(horizontal = 4.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                            }
                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                // Match the row's normal icon, padding, gaps and amount limit. If the actual amount
                                // and title do not share the remainder, use the same stacked row as large text.
                                val titleWidth = measureText.measure(if (item.purpose == "wallet_deposit") S.cashAdvanceWord else item.category,
                                    style = textStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), maxLines = 1).size.width
                                val amountWidth = measureText.measure(formatMoney(item.amountMinor, item.currency),
                                    style = textStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold,
                                        fontFeatureSettings = "tnum"), maxLines = 1).size.width
                                val deleteWidth = if (item.source == CashSource.MANUAL && !item.cancelled) {
                                    measureText.measure(S.cashDeleteConfirm, style = textStyle.copy(fontSize = 11.sp),
                                        maxLines = 1).size.width + with(density) { 8.dp.roundToPx() }
                                } else 0
                                val stack = big || with(density) {
                                    val available = maxWidth.roundToPx() - 2 * 14.dp.roundToPx() - 38.dp.roundToPx() - 2 * 12.dp.roundToPx()
                                    val amountSlot = maxOf(amountWidth, deleteWidth).coerceAtMost(150.dp.roundToPx())
                                    titleWidth + amountSlot > available
                                }
                                if (stack) {
                                    Column(rowMod.testTag("cash_row_stacked_" + item.id), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            iconBox()
                                            textCol(Modifier.weight(1f))
                                        }
                                        amountCol(Modifier.fillMaxWidth())
                                    }
                                } else {
                                    Row(rowMod, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        iconBox()
                                        textCol(Modifier.weight(1f))
                                        amountCol(Modifier.widthIn(max = 150.dp))
                                    }
                                }
                            }
                            cardExclusionNotes(exclusion?.let(::listOf))?.let { note ->
                                // A full row-width line under the same amount. Constraining it to the amount column
                                // made that column grow and pinched the transaction label at 320dp.
                                CashLedgerExclusionNote(note, c.text3, 11.sp,
                                    Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 8.dp)
                                        .testTag("cash_row_exclusion_" + item.id))
                            }
                            if (idx < dayItems.lastIndex) {
                                Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(1.dp).background(c.border))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The period summary that stands where the day close used to: today, this week, this month and this year, and for each currency
 * the inflow, outflow and net of its live rows in that period.
 *
 * Read-only by design: every figure is worked out from the rows each time the card is drawn, so there is no opening balance, no
 * closing balance, no counted cash, no snapshot and nothing to go stale. [items] is the stored feed, not the one-currency view's
 * converted rows: the card names a currency beside each figure, so every figure has to be in that currency.
 */
/**
 * The card's period, from the one row the whole screen shares. The five choices of that row are the five periods; anything else
 * (the export sheet's "custom" range) is not a period the card knows, and it shows «الكل» rather than a figure it cannot name.
 */
private fun summaryPeriodOf(preset: String): CashbookSummaryPeriod = when (preset) {
    "today" -> CashbookSummaryPeriod.TODAY
    "this_week" -> CashbookSummaryPeriod.WEEK
    "this_month" -> CashbookSummaryPeriod.MONTH
    "this_year" -> CashbookSummaryPeriod.YEAR
    else -> CashbookSummaryPeriod.ALL
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CashPeriodSummaryCard(items: List<CashItem>, currencies: List<String>, fromIso: String?, toIso: String) {
    val c = rememberCashTokens()
    // The card owns no period and carries no switcher: it is handed the same bounds the movements list is showing, so the two
    // cannot disagree (decision of 13 Dec 2026). Filters on the list - search, amount, kind, source, status, category - never
    // reach it: a total that moves when someone types in a search box is a number nobody can trust.
    // A currency with no live row in the period is left out instead of drawn as three zeros; when that is every currency, one line
    // says so. The order is the book's own currency order, the same one the bar above offers.
    // A currency with no live row in the period is left out instead of drawn as three zeros; when every row in the period is
    // cancelled that is every currency, and the card says «لا حركة في هذه الفترة» rather than printing zeros.
    val rows = remember(items, currencies, fromIso, toIso) {
        CashbookPeriodSummaryRules.totalsByCurrency(items, currencies, fromIso, toIso)
            .filter { it.inflowMinor != 0L || it.outflowMinor != 0L }
    }
    CashCard(c, padding = PaddingValues(14.dp), modifier = Modifier.testTag("cash_period_summary")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(S.cashPeriodSummaryTitle, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                Text(S.cashPeriodSummaryUntilToday, color = c.text2, fontSize = 11.sp)
            }
            if (rows.isEmpty()) {
                Text(S.cashPeriodSummaryEmpty, color = c.text2, fontSize = 12.sp, modifier = Modifier.testTag("cash_period_empty"))
            }
            rows.forEach { totals ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = c.recessed,
                    border = BorderStroke(1.dp, c.border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(S.currencyShort(totals.currency), color = c.text, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        listOf(
                            Triple(S.cashTotalIncome, totals.inflowMinor, "inflow"),
                            Triple(S.cashTotalExpense, totals.outflowMinor, "outflow"),
                            Triple(S.netLabel, totals.netMinor, "net"),
                        ).forEach { (label, value, key) ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(label, color = c.text2, fontSize = 11.5.sp)
                                Text(
                                    formatMoney(value, totals.currency),
                                    color = if (key == "net" && value < 0L) c.exp else c.text,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (key == "net") FontWeight.ExtraBold else FontWeight.SemiBold,
                                    modifier = Modifier.testTag("cash_period_" + key + "_" + totals.currency),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// The day close is gone from this screen (owner's decision, 13 Dec 2026): no card, no counted cash, no save. Its writer
// and its stored records stay, and MainActivity.kt still passes a handler for it. That file belongs to the other side, so
// the parameter stays here, unused, until they remove the lambda; nothing in this screen calls it.
@Suppress("UNUSED_PARAMETER")
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CashbookScreen(
    ledger: Snapshot,
    cash: CashbookSnapshot,
    onAddCash: (CashKind) -> Unit,
    onDeleteManual: (String) -> Unit,
    onOpenLinkedEntry: (String) -> Unit,
    onBack: () -> Unit,
) {
    val c = rememberCashTokens()
    val t = LocalTokens.current
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val rawItems = remember(ledger, cash) { CashbookAggregator.unifiedItems(ledger, cash) }
    val curs = remember(ledger, cash) { CashbookAggregator.currencies(ledger, cash) }
    // One-currency view (session only): the rows are converted for drawing and totalling, the stored rows are not touched.
    val oneBase = OneCurrencyView.base
    val oneRows = remember(rawItems, oneBase, OneCurrencyView.rates) { if (oneBase == null) null else cashRowsInBase(rawItems, oneBase) }
    val allItems = oneRows?.items ?: rawItems
    val excludedRows = remember(oneRows) { oneRows?.rejected.orEmpty().toMap() }
    val oneMissing = oneRows?.rejected.orEmpty().any { it.second == ExclusionCause.NO_RATE }
    var period by rememberSaveable { mutableStateOf("this_month") }
    // The summary card follows the five-choice row and nothing else (decision of 13 Dec 2026). The export sheet's custom range is
    // an export setting, not a period this screen is in, so it never moves the card: the card keeps the last period the row was on.
    var lastRowPeriod by rememberSaveable { mutableStateOf("this_month") }
    if (period != "custom") lastRowPeriod = period
    // The card's bounds come from that row's period, never from the export sheet's custom range.
    val cardBounds = cashPeriodBounds(lastRowPeriod)
    var kindFilter by remember { mutableStateOf<CashKind?>(null) }
    var cur by remember(curs) { mutableStateOf(curs.firstOrNull() ?: "YER") }
    var searchQuery by remember { mutableStateOf("") }
    var searchAmount by rememberSaveable { mutableStateOf("") }
    var sourceFilter by remember { mutableStateOf<CashSource?>(null) }
    var statusFilter by remember { mutableStateOf<CashItemStatus?>(null) }
    var categoryFilter by remember { mutableStateOf<String?>(null) }
    var transactionTypeFilter by remember { mutableStateOf<String?>(null) }
    var customFrom by rememberSaveable { mutableStateOf(LocalClock.today().withDayOfMonth(1).toString()) }
    var customTo by rememberSaveable { mutableStateOf(LocalClock.today().toString()) }
    androidx.activity.compose.BackHandler(enabled = searchQuery.isNotEmpty()) { searchQuery = "" }
    var confirmDelete by remember { mutableStateOf<CashItem?>(null) }
    var inspectItem by remember { mutableStateOf<CashItem?>(null) }

    // Home-style jewel card sheet states
    var openBalance by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var openIncomes by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var openExpenses by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var openLedger by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var openAnalytics by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var openExport by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    // Export sheet state
    var exportCur by remember(curs) { mutableStateOf(curs.firstOrNull() ?: "YER") }
    var exportFmt by remember { mutableStateOf("pdf") }
    var exportMsg by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    // The export sheet's own period and dates. They start from the screen's when the sheet opens, and after that they are the
    // sheet's: a period chosen there must not rewrite the screen behind it (Fateh's B-2, 13 Dec 2026).
    var exportPeriod by rememberSaveable { mutableStateOf(period) }
    var exportFrom by rememberSaveable { mutableStateOf(customFrom) }
    var exportTo by rememberSaveable { mutableStateOf(customTo) }
    var pendingSave by remember { mutableStateOf<StatementFile?>(null) }
    // The file the last save attempt targeted, so a retry on the same one can ask the provider to truncate it.
    var lastSaveUri by remember { mutableStateOf<android.net.Uri?>(null) }

    val activeCur = oneBase ?: if (cur in curs) cur else curs.firstOrNull() ?: "YER"
    // The export always names a currency the cashbook really holds; the one-currency view is a display mode, not an export target.
    val activeExportCur = if (exportCur == "ALL" && curs.size > 1) "ALL" else if (exportCur in curs) exportCur else (curs.firstOrNull() ?: "YER")
    val periodBounds = cashPeriodBounds(period)
    val fromIso = if (period == "custom") customFrom else periodBounds.first
    val toIso = if (period == "custom") customTo else periodBounds.second
    val periodLabel = cashPeriodLabel(period)
    val exactAmount = searchAmount.trim().takeIf { it.isNotEmpty() }?.let { parseAmount(it, activeCur) }
    val activeFilter = remember(
        kindFilter, categoryFilter, sourceFilter, statusFilter, transactionTypeFilter, activeCur, oneBase, fromIso, toIso,
        searchQuery, exactAmount,
    ) {
        CashbookFilter(
            kind = kindFilter,
            category = categoryFilter,
            currency = if (oneBase == null) activeCur else null,
            source = sourceFilter,
            status = statusFilter,
            fromIso = fromIso,
            toIso = toIso,
            query = searchQuery,
            amountMinor = exactAmount,
            transactionType = transactionTypeFilter,
        )
    }
    val exportBounds = cashPeriodBounds(exportPeriod)
    val exportFromIso = if (exportPeriod == "custom") exportFrom else exportBounds.first
    val exportToIso = if (exportPeriod == "custom") exportTo else exportBounds.second
    // A custom period's file says which days it covers: the cover is where two files for two ranges looked identical.
    val exportPeriodLabel = if (exportPeriod == "custom")
        CashbookExport.customPeriodLabel(cashPeriodLabel(exportPeriod), exportFromIso, exportToIso)
    else cashPeriodLabel(exportPeriod)
    // The file's own filter: its period and nothing of the screen's search, kind, category, source, status or currency filter.
    // A file labelled for a period that silently left movements out - because a search was still in the filter bar - was the
    // defect (Fateh, 13 Dec 2026). The sheet's preview reads the STORED rows with this same period, which is what the file carries; it
    // does not read the screen's lists, so the one-currency view cannot change what the preview says the file holds (see exportPreviewSections).
    val exportFilter = remember(exportFromIso, exportToIso) { CashbookFilter(fromIso = exportFromIso, toIso = exportToIso) }
    // The card's three figures. In the one-currency view each currency's own totals are converted ONCE and then added, so the card's total
    // is a conversion of the sums (Hameed, 14 Dec 2026, «تمام مع الاجمالي»). The rows above it keep their own per-row conversion for
    // drawing, so the card and the rows can disagree by rounding: see cashTotalsInBase for the size of that gap, which grows with the
    // number of rows in a currency rather than being one minor unit per currency. The lists, counts and breakdowns still read the rows.
    val sessionRates = OneCurrencyView.rates
    val converted = remember(rawItems, curs, oneBase, sessionRates, fromIso, toIso, activeFilter) {
        oneBase?.let { base ->
            val perCurrency = curs.map { c -> c to CashbookAggregator.summarize(rawItems, c, fromIso, toIso, activeFilter) }
            cashTotalsInBase(perCurrency, base)
        }
    }
    val summary = remember(allItems, activeCur, fromIso, toIso, activeFilter, converted) {
        val perRow = CashbookAggregator.summarize(allItems, activeCur, fromIso, toIso, activeFilter)
        converted?.let { totals ->
            perRow.copy(incomeMinor = totals.incomeMinor, expenseMinor = totals.expenseMinor, netMinor = totals.netMinor)
        } ?: perRow
    }
    val allCurSummaries = remember(allItems, curs, fromIso, toIso, activeFilter) {
        curs.map { curCode -> curCode to CashbookAggregator.summarize(allItems, curCode, fromIso, toIso, activeFilter) }
    }
    // In the one-currency view the lists read every currency's rows for the period, converted or not: a row with no rate keeps its own
    // figure and is marked, so nothing the person entered leaves the list. The money totals stay on the converted rows only.
    val oneLedger = remember(allItems, oneBase, fromIso, toIso) {
        // The period's bounds are nullable: "all" has no start, so each end is checked only when it exists.
        if (oneBase == null) null else allItems.filter { e ->
            (fromIso == null || e.dateIso >= fromIso) && (toIso == null || e.dateIso <= toIso)
        }
    }
    val ledgerSource = oneLedger ?: summary.items
    val filteredLedgerSource = remember(ledgerSource, activeFilter) { CashbookFiltering.apply(ledgerSource, activeFilter) }
    val incItems = remember(filteredLedgerSource) { filteredLedgerSource.filter { it.kind == CashKind.INCOME } }
    val expItems = remember(filteredLedgerSource) { filteredLedgerSource.filter { it.kind == CashKind.EXPENSE } }
    val incCount = incItems.size
    val expCount = expItems.size
    val totalVol = summary.incomeMinor + summary.expenseMinor
    val incPct = if (totalVol > 0L) ((summary.incomeMinor * 100L) / totalVol).toInt().coerceIn(0, 100) else 50
    val expPct = if (totalVol > 0L) (100 - incPct).coerceIn(0, 100) else 50
    // Same rule here: no income, no share, and a dash where the percentage would be.
    val marginPct = marginPctOf(summary.incomeMinor, summary.netMinor)
    fun marginText(): String {
        val m = marginPct ?: return "—"
        return if (summary.netMinor >= 0L) "${S.cashSurplusLabel} $m%" else "${S.cashDeficitLabel} ${kotlin.math.abs(m)}%"
    }

    val visibleItems = filteredLedgerSource
    val hasSearchCriteria = searchQuery.isNotBlank() || searchAmount.isNotBlank() || kindFilter != null ||
        sourceFilter != null || statusFilter != null || categoryFilter != null || transactionTypeFilter != null ||
        period != "this_month"
    val ledgerSearchResults = remember(ledger, activeFilter, hasSearchCriteria) {
        if (hasSearchCriteria && categoryFilter == null) AdvancedTransactionSearch.ledger(ledger, activeFilter, 100) else emptyList()
    }

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val f = pendingSave ?: return@rememberLauncherForActivityResult
        pendingSave = null
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            // The same save the statement screen uses: a provider that hands back no stream is a failure, not a save, and each failure
            // says which of the three it was instead of one sentence for all of them.
            val retry = uri == lastSaveUri
            val outcome = attempt {
                withContext(Dispatchers.IO) {
                    val name = app.qayyid.data.StatementSave.pickerDisplayName(ctx, uri)
                    app.qayyid.data.StatementSave.save(
                        f.bytes,
                        retrySameFile = retry,
                        reportedSize = { ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }?.takeIf { n -> n >= 0 } },
                        open = { mode -> ctx.contentResolver.openOutputStream(uri, mode) },
                    ) to name
                }
            }
            onMain("cashbookStatementSave") {
                outcome.onSuccess { (r, name) ->
                    lastSaveUri = uri
                    app.qayyid.data.StatementSave.record(ctx, r)
                    exportMsg = r.saved to app.qayyid.data.StatementSave.sentenceOf(r, name)
                }.onFailure { exportMsg = false to S.statementFailed }
            }
        }
    }

    // A book with no currency has nothing to report in: every export action says so instead of building a file (or throwing).
    val noCurrencyForExport = curs.isEmpty() && ledger.displayBase.isEmpty()

    fun buildReportFile(fmt: String): StatementFile {
        val today = LocalClock.today().toString()
        return when (fmt) {
            "xlsx" -> CashbookExport.xlsx(ledger, cash, activeExportCur, exportPeriodLabel, exportFromIso, exportToIso, today, exportFilter)
            "csv" -> CashbookExport.csv(ledger, cash, activeExportCur, exportPeriodLabel, exportFromIso, exportToIso, today, exportFilter)
            "txt" -> CashbookExport.txt(ledger, cash, activeExportCur, exportPeriodLabel, exportFromIso, exportToIso, today, exportFilter)
            else -> CashbookExport.pdf(ledger, cash, activeExportCur, exportPeriodLabel, exportFromIso, exportToIso, today, exportFilter)
        }
    }

    fun fmtLabel(fmt: String): String = when (fmt) {
        "xlsx" -> "Excel"
        "csv" -> "CSV"
        "txt" -> "نص"
        else -> "PDF"
    }

    confirmDelete?.let { item ->
        QayyidDialog(
            onDismiss = { confirmDelete = null },
            title = S.cashDeleteTitle,
            confirmButton = {
                TextButton(onClick = { onDeleteManual(item.id); confirmDelete = null }, modifier = Modifier.testTag("cash_delete_confirm")) {
                    Text(S.cashDeleteConfirm, color = c.exp, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text(S.baseChangeCancel) }
            },
        ) {
            Text("${item.category} · ${formatMoneyEquivalent(item.amountMinor, item.currency)}")
        }
    }

    inspectItem?.let { item ->
        val isInc = item.kind == CashKind.INCOME
        val amtColor = if (isInc) c.inc else c.exp
        QayyidDialog(
            onDismiss = { inspectItem = null },
            title = S.details,
            confirmButton = {
                if (item.source == CashSource.MANUAL && !item.cancelled) {
                    TextButton(onClick = {
                        inspectItem = null
                        confirmDelete = item
                    }) {
                        Text(S.cashDeleteConfirm, color = c.exp, fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { inspectItem = null }) { Text(S.done) }
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("النوع", color = c.text2, fontSize = 13.sp)
                    Text(if (isInc) S.cashIncomeWord else S.cashExpenseWord, color = amtColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(S.cashCategoryLabel, color = c.text2, fontSize = 13.sp)
                    Text(item.category, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(S.total, color = c.text2, fontSize = 13.sp)
                    Text((if (isInc) S.cashIncomeWord else S.cashExpenseWord) + " " + formatMoneyEquivalent(item.amountMinor, item.currency), color = amtColor, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(S.date, color = c.text2, fontSize = 13.sp)
                    Text(isolate(app.qayyid.export.StatementCsv.dateText(item.dateIso)), color = c.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("المصدر", color = c.text2, fontSize = 13.sp)
                    Text(S.cashSourceManual, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                if (!item.note.isNullOrBlank()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(S.note, color = c.text2, fontSize = 13.sp)
                        Text(item.note, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    // Home-matched curated calm slate & jewel gradients
    val royalGrad = if (t.isDark) listOf(Color(0xFF1C2F3B), Color(0xFF213C47), Color(0xFF1C3642)) else listOf(Color(0xFF18303D), Color(0xFF1E434E), Color(0xFF1B3B4B))
    val pineGrad = if (t.isDark) listOf(Color(0xFF163A3E), Color(0xFF1B4D4C), Color(0xFF1E4254)) else listOf(Color(0xFF144D46), Color(0xFF1B655C), Color(0xFF1E5266))
    val plumGrad = if (t.isDark) listOf(Color(0xFF462634), Color(0xFF552F3D), Color(0xFF3E2840)) else listOf(Color(0xFF5E2938), Color(0xFF753847), Color(0xFF5A344C))
    val sapphireGrad = if (t.isDark) listOf(Color(0xFF1C3258), Color(0xFF254170), Color(0xFF22355C)) else listOf(Color(0xFF1B396B), Color(0xFF27518E), Color(0xFF2B457D))
    val lagoonGrad = if (t.isDark) listOf(Color(0xFF143342), Color(0xFF1C4654), Color(0xFF193E48)) else listOf(Color(0xFF153E4E), Color(0xFF1F5A67), Color(0xFF1B4B53))
    val amethystGrad = if (t.isDark) listOf(Color(0xFF1E323C), Color(0xFF26404D), Color(0xFF1C3540)) else listOf(Color(0xFF243B47), Color(0xFF2F4E5E), Color(0xFF23424F))

    val cashTiles = listOf(
        // 1. Balance Overview Tile
        SquareTileItem("cash_balance", openBalance) { mod ->
            CollapsibleCard(
                title = S.cashBalanceTitle,
                subtitle = if (summary.items.isEmpty()) "$periodLabel · بدون حركات" else "$periodLabel · " + S.entriesCount(summary.items.size.toLong()),
                glyph = "▦",   // a neutral ledger mark: the owner asked for no currency sign here, and a word will not fit the badge
                glyphBg = Color(0x29FFFFFF),
                glyphColor = Color.White,
                sheetGlyphBg = c.accentTint,
                sheetGlyphColor = c.accent,
                summaryText = netText(summary.netMinor, activeCur),
                summaryNote = estimateNotes(oneBase, null),
                summaryExclusions = cardExclusionNotes(converted?.exclusions),
                summaryColor = if (summary.netMinor >= 0L) Color(0xFF6EE7B7) else Color(0xFFFCA5A5),
                heroGradient = royalGrad,
                borderColor = Color(0x4793F0CE),
                expanded = openBalance,
                onToggle = { openBalance = !openBalance },
                modifier = mod.testTag("cash_card_balance"),
                pageTag = "page_cash_card_balance",
            ) {
                CashSummaryHeroCard(
                    c = c,
                    currency = activeCur,
                    periodTitle = periodLabel,
                    incomeMinor = summary.incomeMinor,
                    expenseMinor = summary.expenseMinor,
                    netMinor = summary.netMinor,
                    count = summary.items.size,
                    allPeriod = period == "all",
                    converted = converted,
                )
                // The card's figure is the conversion of the sums, while the rows below are each converted on their own, so adding them by hand
                // can give a slightly different number. Said once, here, so the merchant is not left to discover it by arithmetic - and said
                // without implying the figure is wrong, because the converted total is the figure the owner chose («تمام مع الاجمالي»).
                if (showsConvertedTotalNote(oneBase)) {
                    Text(
                        S.cashConvertedTotalNote,
                        color = c.text2, fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp).testTag("cash_converted_total_note"),
                    )
                }
                if (curs.size > 1) {
                    CashCard(c) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("ملخص جميع العملات ($periodLabel)", color = c.text, fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold)
                            allCurSummaries.forEach { (curCode, cs) ->
                                val sel = curCode == activeCur
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (sel) c.accentTint else c.recessed,
                                    border = BorderStroke(1.dp, if (sel) c.accent else c.border),
                                    modifier = Modifier.fillMaxWidth().clickable { cur = curCode },
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column {
                                            Text(S.currencyName(curCode), color = c.text, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                                            Text(S.entriesCount(cs.items.size.toLong()), color = c.text2, fontSize = 11.5.sp)
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                netText(cs.netMinor, curCode),
                                                color = if (cs.netMinor >= 0L) c.inc else c.exp,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                            )
                                            Text(
                                                // The two columns are already named المدخولات and المصروفات: a + and a − on the
                                                // figures repeat what the words say, and a minus beside a named expense reads
                                                // as though the money went out twice.
                                                "${formatMoney(cs.incomeMinor, curCode)} / ${formatMoney(cs.expenseMinor, curCode)}",
                                                color = c.text3,
                                                fontSize = 11.sp,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CashActionButton(
                        label = "+ ${S.cashAddIncomeAction}",
                        bg = c.incTint,
                        fg = c.inc,
                        borderColor = c.incBorder,
                        modifier = Modifier.weight(1f),
                    ) { openBalance = false; onAddCash(CashKind.INCOME) }
                    CashActionButton(
                        label = "+ ${S.cashAddExpenseAction}",
                        bg = c.expTint,
                        fg = c.exp,
                        borderColor = c.expBorder,
                        modifier = Modifier.weight(1f),
                    ) { openBalance = false; onAddCash(CashKind.EXPENSE) }
                }
            }
        },
        // 2. Incomes Tile
        SquareTileItem("cash_incomes", openIncomes) { mod ->
            CollapsibleCard(
                title = S.cashIncomesPlural,
                subtitle = S.entriesCount(incCount.toLong()) + if (totalVol > 0L) " · ${isolate("$incPct%")}" else "",
                glyph = "↓",
                glyphBg = Color(0x29FFFFFF),
                glyphColor = Color.White,
                sheetGlyphBg = c.incTint,
                sheetGlyphColor = c.inc,
                summaryText = formatMoneyEquivalent(app.qayyid.export.Unsigned.magnitude(summary.incomeMinor), activeCur),
                summaryExclusions = cardExclusionNotes(converted?.income?.exclusions),
                summaryColor = Color(0xFF8CE6CE),
                heroGradient = pineGrad,
                borderColor = Color(0x428CE6CE),
                expanded = openIncomes,
                onToggle = { openIncomes = !openIncomes },
                modifier = mod.testTag("cash_card_incomes"),
                pageTag = "page_cash_card_incomes",
            ) {
                CashCard(c) {
                    // FlowRow: at large font sizes the add button drops under the text instead of squeezing it into one letter per line.
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("${S.cashTotalIncome} · $periodLabel", color = c.text2, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text(formatMoneyEquivalent(app.qayyid.export.Unsigned.magnitude(summary.incomeMinor), activeCur), color = c.inc, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                            cardExclusionNotes(converted?.income?.exclusions)?.let { Text(it, color = c.text2, fontSize = 11.sp) }
                            Text(S.entriesCount(incCount.toLong()) + if (totalVol > 0L) " · $incPct% من التدفق" else "", color = c.text3, fontSize = 11.5.sp)
                        }
                        CashActionButton(
                            label = "+ ${S.cashAddIncomeAction}",
                            bg = c.incTint,
                            fg = c.inc,
                            borderColor = c.incBorder,
                        ) { openIncomes = false; onAddCash(CashKind.INCOME) }
                    }
                }
                if (summary.incomeBreakdown.isNotEmpty()) {
                    CashCard(c) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(S.cashIncomeDistTitle, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                                Text(formatMoneyEquivalent(app.qayyid.export.Unsigned.magnitude(summary.incomeMinor), activeCur), color = c.inc, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            summary.incomeBreakdown.forEachIndexed { idx, b ->
                                CashBreakdownBarRow(c, b, activeCur, c.incBar, idx)
                            }
                        }
                    }
                }
                CashDateGroupedLedger(
                    excludedRows = excludedRows,
                    items = incItems,
                    currency = activeCur,
                    base = oneBase,
                    emptyText = "لا توجد مدخولات مسجلة في هذه الفترة",
                    onOpenLinkedEntry = { openIncomes = false; onOpenLinkedEntry(it) },
                    onInspect = { inspectItem = it },
                    onDelete = { confirmDelete = it },
                )
            }
        },
        // 3. Expenses Tile
        SquareTileItem("cash_expenses", openExpenses) { mod ->
            CollapsibleCard(
                title = S.cashExpensesPlural,
                subtitle = S.entriesCount(expCount.toLong()) + if (totalVol > 0L) " · ${isolate("$expPct%")}" else "",
                glyph = "↑",
                glyphBg = Color(0x29FFFFFF),
                glyphColor = Color.White,
                sheetGlyphBg = c.expTint,
                sheetGlyphColor = c.exp,
                summaryText = formatMoneyEquivalent(app.qayyid.export.Unsigned.magnitude(summary.expenseMinor), activeCur),
                summaryExclusions = cardExclusionNotes(converted?.expense?.exclusions),
                summaryColor = Color(0xFFF3B3AD),
                heroGradient = plumGrad,
                borderColor = Color(0x42F3B3AD),
                expanded = openExpenses,
                onToggle = { openExpenses = !openExpenses },
                modifier = mod.testTag("cash_card_expenses"),
                pageTag = "page_cash_card_expenses",
            ) {
                CashCard(c) {
                    // FlowRow: at large font sizes the add button drops under the text instead of squeezing it into one letter per line.
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("${S.cashTotalExpense} · $periodLabel", color = c.text2, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text(formatMoneyEquivalent(app.qayyid.export.Unsigned.magnitude(summary.expenseMinor), activeCur), color = c.exp, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                            cardExclusionNotes(converted?.expense?.exclusions)?.let { Text(it, color = c.text2, fontSize = 11.sp) }
                            Text(S.entriesCount(expCount.toLong()) + if (totalVol > 0L) " · $expPct% من التدفق" else "", color = c.text3, fontSize = 11.5.sp)
                        }
                        CashActionButton(
                            label = "+ ${S.cashAddExpenseAction}",
                            bg = c.expTint,
                            fg = c.exp,
                            borderColor = c.expBorder,
                        ) { openExpenses = false; onAddCash(CashKind.EXPENSE) }
                    }
                }
                if (summary.expenseBreakdown.isNotEmpty()) {
                    CashCard(c) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(S.cashExpenseDistTitle, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                                Text(formatMoneyEquivalent(app.qayyid.export.Unsigned.magnitude(summary.expenseMinor), activeCur), color = c.exp, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            summary.expenseBreakdown.forEachIndexed { idx, b ->
                                CashBreakdownBarRow(c, b, activeCur, c.expBar, idx)
                            }
                        }
                    }
                }
                CashDateGroupedLedger(
                    excludedRows = excludedRows,
                    items = expItems,
                    currency = activeCur,
                    base = oneBase,
                    emptyText = "لا توجد مصروفات مسجلة في هذه الفترة",
                    onOpenLinkedEntry = { openExpenses = false; onOpenLinkedEntry(it) },
                    onInspect = { inspectItem = it },
                    onDelete = { confirmDelete = it },
                )
            }
        },
        // 4. Full Ledger Tile
        SquareTileItem("cash_ledger", openLedger) { mod ->
            CollapsibleCard(
                title = "سجل الحركات",
                subtitle = "بحث وفلترة شاملة",
                glyph = "☰",
                glyphBg = Color(0x29FFFFFF),
                glyphColor = Color.White,
                sheetGlyphBg = t.blueTint,
                sheetGlyphColor = t.blue,
                summaryText = S.entriesCount(summary.items.size.toLong()),
                summaryColor = Color(0xFFA8CCFF),
                heroGradient = sapphireGrad,
                borderColor = Color(0x42A8CCFF),
                expanded = openLedger,
                onToggle = { openLedger = !openLedger },
                modifier = mod.testTag("cash_card_ledger"),
                pageTag = "page_cash_card_ledger",
            ) {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val typeOptions = listOf(
                        Triple<CashKind?, String, Int>(null, S.periodAll, summary.items.size),
                        Triple<CashKind?, String, Int>(CashKind.INCOME, S.cashIncomesPlural, incCount),
                        Triple<CashKind?, String, Int>(CashKind.EXPENSE, S.cashExpensesPlural, expCount),
                    )
                    typeOptions.forEach { (k, label, cnt) ->
                        val sel = kindFilter == k
                        val chipBg = when {
                            !sel -> Color.Transparent
                            k == CashKind.INCOME -> c.incTint
                            k == CashKind.EXPENSE -> c.expTint
                            else -> c.accentTint
                        }
                        val chipBorder = when {
                            !sel -> c.border
                            k == CashKind.INCOME -> c.incBorder
                            k == CashKind.EXPENSE -> c.expBorder
                            else -> c.accentBorder
                        }
                        val chipFg = when {
                            !sel -> c.text2
                            k == CashKind.INCOME -> c.inc
                            k == CashKind.EXPENSE -> c.exp
                            else -> c.accent
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = chipBg,
                            border = BorderStroke(1.dp, chipBorder),
                            modifier = Modifier.clickable { kindFilter = k },
                        ) {
                            Row(
                                Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(label, color = chipFg, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                Text("$cnt", color = chipFg.copy(alpha = 0.78f), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(S.cashSearchHint, color = c.text3, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    leadingIcon = { SearchGlyph(c.text3) },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            Text(
                                "×",
                                color = c.text2,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable { searchQuery = "" }.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    } else null,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = c.surface,
                        unfocusedContainerColor = c.recessed,
                        focusedBorderColor = c.accent,
                        unfocusedBorderColor = c.border,
                        focusedTextColor = c.text,
                        unfocusedTextColor = c.text,
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("cashbook_search"),
                )
                val categoryOptions = remember(rawItems, cash) {
                    (rawItems.map { it.category } + cash.categoriesFor(CashKind.INCOME) + cash.categoriesFor(CashKind.EXPENSE)).distinct()
                }
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val personalSources = isPersonalBook()
                    val sources = listOf(
                        null to S.cashSourceAll,
                        CashSource.MANUAL to S.cashSourceManualShort,
                        CashSource.AUTO_CUSTOMER to (if (personalSources) P.cashClosingCollections else S.cashSourceCustomerShort),
                        CashSource.AUTO_SUPPLIER to (if (personalSources) P.cashClosingSupplierPayments else S.cashSourceSupplierShort),
                    )
                    val sourceIndex = sources.indexOfFirst { it.first == sourceFilter }.coerceAtLeast(0)
                    CashFilterChip(c, "${S.cashFilterSource}: ${sources[sourceIndex].second}", sourceFilter != null) {
                        sourceFilter = sources[(sourceIndex + 1) % sources.size].first
                    }
                    val types = listOf(
                        null to S.periodAll,
                        "DEBT" to S.ledgerSearchTypeDebt,
                        "PAYMENT" to S.ledgerSearchTypePayment,
                    )
                    val typeIndex = types.indexOfFirst { it.first == transactionTypeFilter }.coerceAtLeast(0)
                    CashFilterChip(c, "${S.cashFilterType}: ${types[typeIndex].second}", transactionTypeFilter != null) {
                        transactionTypeFilter = types[(typeIndex + 1) % types.size].first
                    }
                    val statuses = listOf(
                        null to S.periodAll,
                        CashItemStatus.ACTIVE to S.cashStatusActive,
                        CashItemStatus.CANCELLED to S.cashStatusCancelled,
                    )
                    val statusIndex = statuses.indexOfFirst { it.first == statusFilter }.coerceAtLeast(0)
                    CashFilterChip(c, "${S.cashFilterStatus}: ${statuses[statusIndex].second}", statusFilter != null) {
                        statusFilter = statuses[(statusIndex + 1) % statuses.size].first
                    }
                    if (categoryOptions.isNotEmpty()) {
                        val categoryIndex = categoryOptions.indexOf(categoryFilter)
                        CashFilterChip(c, "${S.cashFilterCategory}: ${categoryFilter ?: S.periodAll}", categoryFilter != null) {
                            categoryFilter = if (categoryFilter == null) categoryOptions.first()
                            else if (categoryIndex >= categoryOptions.lastIndex) null else categoryOptions[categoryIndex + 1]
                        }
                    }
                    if (kindFilter != null || sourceFilter != null || statusFilter != null || categoryFilter != null || transactionTypeFilter != null ||
                        searchQuery.isNotBlank() || searchAmount.isNotBlank() || period != "this_month"
                    ) {
                        CashFilterChip(c, S.cashFilterClear, false) {
                            kindFilter = null
                            sourceFilter = null
                            statusFilter = null
                            categoryFilter = null
                            transactionTypeFilter = null
                            searchQuery = ""
                            searchAmount = ""
                            // The period is not touched at all. Clearing the filters clears the filters: a merchant on «هذه السنة»
                            // who clears the type filter stays on «هذه السنة» with that year's figures, and never gets «الكل» (which
                            // is what this line used to do) or a silent jump back to the default month (Fateh's B-1, 13 Dec 2026).
                            // Only the dates that belong to the month preset. A custom range the person chose is theirs: resetting it
                            // while the preset is "custom" would rewrite the range they are looking at. "custom" is not reachable from
                            // this screen today, so this is closed before anything opens it (Fateh's release-candidate review, 14 Dec 2026).
                            if (period != "custom") {
                                customFrom = LocalClock.today().withDayOfMonth(1).toString()
                                customTo = LocalClock.today().toString()
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = searchAmount,
                    onValueChange = { searchAmount = it },
                    placeholder = { Text(S.cashFilterAmount, color = c.text3, fontSize = 12.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = c.surface,
                        unfocusedContainerColor = c.recessed,
                        focusedBorderColor = c.accent,
                        unfocusedBorderColor = c.border,
                        focusedTextColor = c.text,
                        unfocusedTextColor = c.text,
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("cashbook_exact_amount"),
                )
                if (searchAmount.isNotBlank() && exactAmount == null) {
                    Text(S.cashFilterAmountInvalid, color = c.exp, fontSize = 11.sp)
                }
                CashDateGroupedLedger(
                    excludedRows = excludedRows,
                    items = visibleItems,
                    currency = activeCur,
                    base = oneBase,
                    emptyText = S.cashEmptyPeriod,
                    onOpenLinkedEntry = { openLedger = false; onOpenLinkedEntry(it) },
                    onInspect = { inspectItem = it },
                    onDelete = { confirmDelete = it },
                )
                if (hasSearchCriteria) {
                    CashCard(c, padding = PaddingValues(12.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(S.ledgerSearchResults, color = c.text, fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold)
                            if (ledgerSearchResults.isEmpty()) {
                                Text(S.noMatchingParties, color = c.text2, fontSize = 12.sp)
                            } else {
                                ledgerSearchResults.forEach { result ->
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = c.recessed,
                                        border = BorderStroke(1.dp, c.border),
                                        modifier = Modifier.fillMaxWidth().clickable { onOpenLinkedEntry(result.id) },
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    listOfNotNull(result.partyName, result.reference).joinToString(" · "),
                                                    color = c.text,
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    listOfNotNull(
                                                        if (result.cancelled) S.cashStatusCancelled else null,
                                                        when (result.type) {
                                                            "DEBT" -> S.ledgerSearchTypeDebt
                                                            "PAYMENT" -> S.ledgerSearchTypePayment
                                                            else -> result.type
                                                        },
                                                        result.dateIso,
                                                        result.note,
                                                    ).joinToString(" · "),
                                                    color = c.text2,
                                                    fontSize = 11.sp,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Text(
                                                formatMoney(result.amountMinor, result.currency),
                                                color = if (result.cancelled) c.text3 else c.text,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        // 5. Analytics & Categories Tile
        SquareTileItem("cash_analytics", openAnalytics) { mod ->
            CollapsibleCard(
                title = "التحليل والتصنيفات",
                subtitle = "توزيع المصروفات والمدخولات",
                glyph = "▤",
                glyphBg = Color(0x29FFFFFF),
                glyphColor = Color.White,
                sheetGlyphBg = t.tealTint,
                sheetGlyphColor = t.teal,
                summaryText = if (summary.items.isEmpty()) "لا بيانات" else marginText(),
                summaryColor = Color(0xFF8BE0D2),
                heroGradient = lagoonGrad,
                borderColor = Color(0x428BE0D2),
                expanded = openAnalytics,
                onToggle = { openAnalytics = !openAnalytics },
                modifier = mod.testTag("cash_card_analytics"),
                pageTag = "page_cash_card_analytics",
            ) {
                if (summary.expenseBreakdown.isEmpty() && summary.incomeBreakdown.isEmpty()) {
                    CashCard(c) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                            Text(S.cashEmptyPeriod, color = c.text2, fontSize = 14.sp)
                        }
                    }
                } else {
                    CashCard(c) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(S.cashFlowOverview, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                                Text(
                                    marginText(),
                                    color = if (summary.netMinor >= 0L) c.inc else c.exp,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    Triple("${S.cashIncomesPlural} ($incCount)", formatMoney(app.qayyid.export.Unsigned.magnitude(summary.incomeMinor), activeCur), c.inc),
                                    Triple("${S.cashExpensesPlural} ($expCount)", formatMoney(app.qayyid.export.Unsigned.magnitude(summary.expenseMinor), activeCur), c.exp),
                                    Triple(S.cashNetTitle, netText(summary.netMinor, activeCur), if (summary.netMinor >= 0L) c.inc else c.exp),
                                ).forEach { (lbl, value, col) ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = c.recessed,
                                        border = BorderStroke(1.dp, c.border),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(lbl, color = c.text2, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            // The net figure is the longest cell - «فائض»/«عجز» plus the currency - so an ellipsis cut it first and the
                                            // cell showed a number that was not the number. It shrinks to fit instead, and the exported files are
                                            // untouched: this was a screen and preview problem only (deep check, 22 Dec 2026).
                                            FitAmountText(value, col, 13f, FontWeight.ExtraBold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (summary.expenseBreakdown.isNotEmpty()) {
                        CashCard(c) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(S.cashExpenseDistTitle, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                                    Text(formatMoney(app.qayyid.export.Unsigned.magnitude(summary.expenseMinor), activeCur), color = c.exp, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                                }
                                summary.expenseBreakdown.forEachIndexed { idx, b ->
                                    CashBreakdownBarRow(c, b, activeCur, c.expBar, idx)
                                }
                            }
                        }
                    }
                    if (summary.incomeBreakdown.isNotEmpty()) {
                        CashCard(c) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(S.cashIncomeDistTitle, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                                    Text(formatMoney(app.qayyid.export.Unsigned.magnitude(summary.incomeMinor), activeCur), color = c.inc, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                                }
                                summary.incomeBreakdown.forEachIndexed { idx, b ->
                                    CashBreakdownBarRow(c, b, activeCur, c.incBar, idx)
                                }
                            }
                        }
                    }
                }
            }
        },
        // 6. Export & Share Tile
        SquareTileItem("cash_export", openExport) { mod ->
            val isAllExport = activeExportCur == "ALL" && curs.size > 1
            // The writer's own rule, not the cashbook's candidate list: a currency with no row gets no section in the sheet, because it gets
            // none in the file. The two cannot drift apart because there is only one rule now.
            val exportTargetCurs = exportPreviewCurrencies(ledger, cash, activeExportCur, curs)
            // The stored rows, not the screen's lists: the file is built from ledger and cash and carries each row's own currency and amount, so
            // the preview has to read the same rows. It read the converted rows before, and in the one-currency view that made the count and the
            // three figures disagree with the file - and made the «الكل» chips show a currency as contributing nothing while the file carried it.
            val exportSections = remember(rawItems, exportTargetCurs, exportFromIso, exportToIso, exportFilter) {
                exportPreviewSections(rawItems, exportTargetCurs, exportFromIso, exportToIso, exportFilter)
            }
            val exportTotalCount = exportSections.sumOf { it.second.items.size }
            val periodChoices = listOf(
                "today" to S.dateToday,
                "this_week" to S.cashPeriodWeek,
                "this_month" to S.periodThisMonth,
                "all" to S.periodAll,
                "custom" to S.cashPeriodCustom,
            )

            @Composable
            fun CashFormatCard(
                id: String,
                badge: String,
                badgeBg: Color,
                badgeFg: Color,
                title: String,
                sub: String,
                cardMod: Modifier,
            ) {
                val selected = exportFmt == id
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) c.accentTint else c.surface,
                    border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) c.accent else c.border),
                    modifier = cardMod.testTag("cash_fmt_$id").clickable { exportFmt = id; exportMsg = null },
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(shape = RoundedCornerShape(7.dp), color = badgeBg) {
                                Text(badge, color = badgeFg, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp))
                            }
                            Surface(
                                shape = CircleShape,
                                color = if (selected) c.accentFill else Color.Transparent,
                                border = BorderStroke(1.5.dp, if (selected) c.accentFill else c.border),
                                modifier = Modifier.size(19.dp),
                            ) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    if (selected) Text("✓", color = c.accentOn, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(sub, color = c.text2, fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
            }

            CollapsibleCard(
                title = S.cashExportTitle,
                subtitle = "واتساب، تحميل، أو نسخ",
                glyph = "↗",
                glyphBg = Color(0x29FFFFFF),
                glyphColor = Color.White,
                sheetGlyphBg = c.accentTint,
                sheetGlyphColor = c.accent,
                summaryText = "PDF · Excel",
                summaryColor = Color(0xFFA6DDD6),
                heroGradient = amethystGrad,
                borderColor = Color(0x42A6DDD6),
                expanded = openExport,
                onToggle = {
                    openExport = !openExport
                    if (openExport) {
                        exportCur = activeCur
                        exportMsg = null
                        // The sheet starts where the screen is, and from here on it is its own scope.
                        exportPeriod = period
                        exportFrom = customFrom
                        exportTo = customTo
                    }
                },
                modifier = mod.testTag("cashbook_toggle_export"),
            ) {
                Surface(
                    shape = RoundedCornerShape(13.dp),
                    color = c.recessed,
                    border = BorderStroke(1.dp, c.border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("معاينة ما سيُصدَّر", color = c.text2, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            Text(if (exportTotalCount == 0) "بدون حركات" else S.entriesCount(exportTotalCount.toLong()), color = c.accent, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        if (!isAllExport) {
                            val sec = exportSections.firstOrNull()?.second
                            if (sec != null) {
                                // Three columns of a third each hold these figures at normal text. At 2.0 they do not: the figures lost
                                // their tails («99,999,44» for a full amount) and the labels split across lines (run 51138008260, frame
                                // 04_cashbook_2_0_export_preview). Above scale 1.4 each figure takes its own row, label first.
                                val previewBigFont = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f
                                @Composable
                                fun PreviewFigure(mod: Modifier, label: String, text: String, color: androidx.compose.ui.graphics.Color) {
                                    if (previewBigFont) {
                                        Row(mod, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text(label, color = c.text3, fontSize = 10.5.sp)
                                            FitAmountText(text, color, 12.5f, FontWeight.ExtraBold)
                                        }
                                    } else {
                                        Column(mod) {
                                            Text(label, color = c.text3, fontSize = 10.5.sp)
                                            FitAmountText(text, color, 12.5f, FontWeight.ExtraBold)
                                        }
                                    }
                                }
                                if (previewBigFont) {
                                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        PreviewFigure(Modifier.fillMaxWidth(), "المدخولات", formatMoney(sec.incomeMinor, activeExportCur), c.inc)
                                        PreviewFigure(Modifier.fillMaxWidth(), "المصروفات", formatMoney(sec.expenseMinor, activeExportCur), c.exp)
                                        // The preview's net figure is the one that was cut: it fits now, and the file it previews is unchanged.
                                        PreviewFigure(Modifier.fillMaxWidth(), "الصافي", netText(sec.netMinor, activeExportCur), if (sec.netMinor >= 0) c.text else c.exp)
                                    }
                                } else {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        PreviewFigure(Modifier.weight(1f), "المدخولات", formatMoney(sec.incomeMinor, activeExportCur), c.inc)
                                        PreviewFigure(Modifier.weight(1f), "المصروفات", formatMoney(sec.expenseMinor, activeExportCur), c.exp)
                                        PreviewFigure(Modifier.weight(1f), "الصافي", netText(sec.netMinor, activeExportCur), if (sec.netMinor >= 0) c.text else c.exp)
                                    }
                                }
                            }
                        } else {
                            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                exportSections.forEach { (curCode, sec) ->
                                    Surface(shape = RoundedCornerShape(9.dp), color = c.surface, border = BorderStroke(1.dp, c.border)) {
                                        Row(Modifier.padding(horizontal = 9.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(S.currencyShort(curCode), color = c.text2, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            Text(netText(sec.netMinor, curCode), color = if (sec.netMinor >= 0) c.inc else c.exp, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, style = TextStyle(fontFeatureSettings = "tnum", textDirection = TextDirection.Rtl))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("الفترة:", color = c.text2, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        periodChoices.forEach { (pid, plbl) ->
                            val selected = exportPeriod == pid
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) c.accentTint else c.surface,
                                border = BorderStroke(1.dp, if (selected) c.accent else c.border),
                                modifier = Modifier.clickable { exportPeriod = pid; exportMsg = null },
                            ) {
                                Text(plbl, color = if (selected) c.accent else c.text2, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                            }
                        }
                    }
                }

                if (exportPeriod == "custom") {
                    // The sheet's own range. Before this it had none, so choosing «مخصص» there edited the screen's dates behind it.
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("من", color = c.text2, fontSize = 11.sp)
                            // Moving «من» past «إلى» clears «إلى», the same as the statement's own period pickers (Screens.kt): a range
                            // whose start is after its end is not a range, and it used to build and hand over an empty file.
                            QuickEntryDatePicker(
                                exportFrom,
                                { iso -> exportFrom = iso; if (exportTo.isNotBlank() && exportTo < iso) exportTo = "" },
                                maxIso = LocalClock.today().toString(),
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text("إلى", color = c.text2, fontSize = 11.sp)
                            // The ceiling is «من», not today: a day after it would reverse the range. The calendar honours maxIso, but the
                            // «اليوم»/«أمس» shortcuts beside it do not, so the callback checks the day again before taking it.
                            QuickEntryDatePicker(
                                exportTo,
                                { iso -> if (exportFrom.isBlank() || iso >= exportFrom) exportTo = iso },
                                maxIso = if (exportFrom.isNotBlank()) exportFrom else LocalClock.today().toString(),
                            )
                        }
                    }
                }

                if (curs.size > 1) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("العملة:", color = c.text2, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        // The same dropdown as everywhere else, with this sheet's own list: All first, then every currency,
                        // and All still means separate native-currency sections rather than one combined total.
                        CurrencyDropdown(
                            codes = listOf("ALL") + curs,
                            selected = activeExportCur,
                            onSelect = { exportCur = it; exportMsg = null },
                            fieldTag = "cash_exp_cur_field",
                            itemTag = { "cash_exp_cur_$it" },
                            fieldLabel = { if (it == "ALL") "الكل" else S.currencyShort(it) },
                            itemLabel = { if (it == "ALL") "الكل (تقرير كلي)" else S.currencyName(it) },
                            compact = true,
                            fillWidth = true,
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(if (isAllExport) "اختر صيغة التقرير الكلي:" else "اختر صيغة التقرير:", color = c.text2, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CashFormatCard("pdf", "PDF", t.rustTint, t.rust, "ملف PDF", "للطباعة والمشاركة", Modifier.weight(1f))
                        CashFormatCard("xlsx", "XLSX", t.tealTint, t.teal, "ملف Excel", "جدول منسّق", Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CashFormatCard("csv", "CSV", t.blueTint, t.blue, "جدول CSV", "بيانات جدولية", Modifier.weight(1f))
                        CashFormatCard("txt", "TXT", t.lavTint, t.navy, "ملف نصي", "نص مباشر", Modifier.weight(1f))
                    }
                }

                Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CashActionButton(
                        label = S.sendCashReportWhatsapp(isAllExport, fmtLabel(exportFmt)),
                        bg = Color(0xFF176B4C),
                        fg = Color(0xFFF0FDF4),
                        borderColor = Color(0xFF176B4C),
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "cash_share_wa",
                        heightDp = 48,
                    ) {
                        if (noCurrencyForExport) { exportMsg = false to S.cashNoCurrencyExport; return@CashActionButton }
                        scope.launch {
                            val fmt = exportFmt
                            // The report file and the send intent are both disk work; only starting it touches the screen.
                            // Both a build failure and a send failure said whatsappShareFailed before this change, and both
                            // still say it: the wording is the user's, not this refactor's to change.
                            val outcome = attempt {
                                val file = withContext(Dispatchers.IO) { buildReportFile(fmt) }
                                val caption = CashbookExport.coverText(ledger, cash, activeExportCur, exportPeriodLabel, exportFromIso, exportToIso, fmtLabel(fmt), exportFilter)
                                withContext(Dispatchers.IO) { ShareStatement.whatsappSend(ctx, file, caption) }
                            }
                            onMain("cashbookShare") {
                                outcome.onSuccess { send ->
                                    // attempt, not runCatching, so it matches the party statement share (Screens statementShare):
                                    // same call, same meaning, and a cancelled launch must stop rather than read as a failed send.
                                    attempt { ShareStatement.startSend(ctx, send) }
                                        .onSuccess { exportMsg = null }
                                        .onFailure { e -> exportMsg = false to (if (e is android.content.ActivityNotFoundException) S.noWhatsappShare else S.whatsappShareFailed) }
                                }.onFailure { exportMsg = false to S.whatsappShareFailed }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CashActionButton(
                            label = "↓  ${S.downloadSelectedFormat(fmtLabel(exportFmt))}",
                            bg = c.surface,
                            fg = c.text,
                            borderColor = c.border,
                            modifier = Modifier.weight(1f),
                            testTag = "cash_download_file",
                            heightDp = 44,
                        ) {
                            if (noCurrencyForExport) { exportMsg = false to S.cashNoCurrencyExport; return@CashActionButton }
                            scope.launch {
                                val fmt = exportFmt
                                val outcome = attempt { withContext(Dispatchers.IO) { buildReportFile(fmt) } }
                                onMain("cashbookDownload") {
                                    outcome.onSuccess { file ->
                                        // The launcher can throw (no document provider, no activity): that used to be caught
                                        // by the try around the whole tail and must stay a message, not a crash.
                                        attempt { pendingSave = file; saveLauncher.launch(file.fileName) }
                                            .onFailure { exportMsg = false to S.statementFailed }
                                    }.onFailure { exportMsg = false to S.statementFailed }
                                }
                            }
                        }
                        CashActionButton(
                            label = "⧉  ${S.copyStatementText}",
                            bg = c.surface,
                            fg = c.text,
                            borderColor = c.border,
                            modifier = Modifier.weight(1f),
                            testTag = "cash_copy_text",
                            heightDp = 44,
                        ) {
                            if (noCurrencyForExport) { exportMsg = false to S.cashNoCurrencyExport; return@CashActionButton }
                            val txt = CashbookExport.plainText(ledger, cash, activeExportCur, exportPeriodLabel, exportFromIso, exportToIso, LocalClock.today().toString(), exportFilter)
                            clipboard.setText(AnnotatedString(txt))
                            exportMsg = true to S.cashReportCopied
                        }
                    }
                }
                exportMsg?.let { (ok, msg) ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (ok) c.incTint else c.expTint,
                        border = BorderStroke(1.dp, if (ok) c.incBorder else c.expBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "${if (ok) "✓" else "!"}  $msg",
                            color = if (ok) c.inc else c.exp,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        },
    )

    Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(c.bg, c.bgEnd)))) {
        // At the largest system text the bar drops the app pill so the whole name fits: at 2.0 the pill took a third of a
        // 320dp bar and «الصندوق والعمليات» wrapped to two lines and still ended in an ellipsis (run 51116304622, frame
        // cashbook_2_0_actions). Nothing is shrunk; the title keeps the size the merchant chose and gets the width instead.
        TopBar(title = S.cashbookTitle, onBack = onBack, subtitle = null, trailing = null, hideChromeAtLargeText = true)
        // The one-currency control is not a strip of its own above the list: a strip here cost the list height and squeezed the
        // day headers at the largest font. It sits with the period and currency bar in the first item instead.
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 36.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Compact Scope Bar: Period + Currency, and the one-currency control on the same block
            item {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (curs.size > 2) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PeriodRow(c = c, period = period, onPick = { period = it; exportMsg = null })
                        // The opening balance is no longer counted, and a merchant who had one sees every figure lower by that amount with
                        // nothing to explain it. One line says why, where the cashbook is read; the row itself stays in the file untouched
                        // (main, 22 Dec 2026).
                        if (cash.entries.any { it.category == app.qayyid.data.CashbookSnapshot.OPENING_BALANCE_CAT })
                            Text(S.cashOpeningNoLongerCounted, color = c.text2, fontSize = 11.5.sp, modifier = Modifier.testTag("cash_opening_ignored"))
                        CashInlineCurrencyBar(currencies = curs, fullLabel = true, selected = activeCur, onSelect = { cur = it })
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PeriodRow(c = c, period = period, onPick = { period = it; exportMsg = null }, modifier = Modifier.weight(1f))
                        if (curs.size > 1) {
                            CashInlineCurrencyBar(currencies = curs, selected = activeCur, onSelect = { cur = it })
                        }
                    }
                }
                if (period == "custom") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("من", color = c.text2, fontSize = 11.sp)
                            QuickEntryDatePicker(customFrom, { customFrom = it }, maxIso = LocalClock.today().toString())
                        }
                        Column(Modifier.weight(1f)) {
                            Text("إلى", color = c.text2, fontSize = 11.sp)
                            QuickEntryDatePicker(customTo, { customTo = it }, maxIso = LocalClock.today().toString())
                        }
                    }
                }
                OneCurrencyChip(curs, "one_currency_cash", bare = true)
                if (oneMissing) Text(
                    S.noRateShort,
                    color = c.text2, fontSize = 11.sp, maxLines = 3,
                )
                }
            }

            // 1-Tap Quick Entry Actions. Above the period summary, not below it: in a lazy list an item under a card that fills the
            // window at font 2.0 is never composed, so the two actions a merchant needs most were absent from the tree exactly when
            // the text was largest (run 51100963520, shard 2: cashbook_add_income found 0 nodes at 2.0).
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CashActionButton(
                        label = "+ ${S.cashAddIncomeAction}",
                        bg = c.incTint,
                        fg = c.inc,
                        borderColor = c.incBorder,
                        modifier = Modifier.weight(1f),
                        testTag = "cashbook_add_income",
                    ) { onAddCash(CashKind.INCOME) }
                    CashActionButton(
                        label = "+ ${S.cashAddExpenseAction}",
                        bg = c.expTint,
                        fg = c.exp,
                        borderColor = c.expBorder,
                        modifier = Modifier.weight(1f),
                        testTag = "cashbook_add_expense",
                    ) { onAddCash(CashKind.EXPENSE) }
                }
            }

            if (curs.isNotEmpty()) {
                item {
                    // Every one of the five presets ends today, so the end is never null here; the list's pair is nullable only because its
                    // custom range has no start.
                    CashPeriodSummaryCard(items = rawItems, currencies = curs, fromIso = cardBounds.first, toIso = cardBounds.second ?: LocalClock.today().toString())
                }
            }

            // Home-Style 2-Column Jewel Card Grid
            squareTileGrid(cashTiles)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddCashEntryScreen(
    initialKind: CashKind,
    ledger: Snapshot,
    cash: CashbookSnapshot,
    onSave: (kind: CashKind, category: String, cur: String, amountMinor: Long, dateIso: String, note: String?, key: String, done: (Boolean) -> Unit) -> Unit,
    onAddCategory: (CashKind, String) -> Unit,
    onRenameCategory: (CashKind, String, String) -> Unit,
    onRemoveCategory: (CashKind, String) -> Unit,
    onResetCategories: (CashKind) -> Unit,
    onBack: () -> Unit,
    // A write that landed while the activity was being recreated never reached its callback: the marker in prefs says the
    // entry exists, so the restored form is closed instead of saving the same amount again.
    wasSaved: (String) -> Boolean = { false },
    forgetSave: (String) -> Unit = {},
    initialCategory: String? = null,
    initialCurrency: String? = null,
) {
    val c = rememberCashTokens()
    // The kind decides which side of the book the movement lands on, so it is part of the draft and survives a recreate.
    var kind by rememberSaveable { mutableStateOf(initialKind) }
    // The currencies the write path accepts, asked the way the store asks it (CashbookStore.addEntry -> acceptedCurrencies ->
    // CashbookAggregator.currencies): the book's own currencies, the cashbook's own entry currencies, the enabled codes and USD. It used to
    // offer the whole catalog, so a code the store refuses was a dead end with a generic retry error (Fateh's review, 17 Dec 2026).
    // The LIST is the accepted set in Currencies.offeredFor's order - the book's display currency first, then the currencies he can pick,
    // then the rest - which is the order the ledger entry form and the budget dialog use, because two orders on two forms he uses side by
    // side was his own complaint (17 Dec 2026). The INITIAL SELECTION is a separate line below: the route's initialCurrency when it is in
    // the accepted set, and CurrencyOrder's head among the accepted set otherwise - not the first row of this list, so the form still opens
    // where it always did. A code the table does not know can
    // arrive in a restored book, is accepted by the store, and offeredFor does not carry it, so it is appended rather than dropped.
    val curs = remember(ledger, cash) {
        val accepted = app.qayyid.data.CashbookAggregator.currencies(ledger, cash).filter { it.isNotEmpty() }
        val offered = app.qayyid.domain.Currencies.offeredFor(ledger.displayBase).filter { it in accepted }
        offered + accepted.filter { it !in offered }
    }
    if (curs.isEmpty()) {
        // A book with no currency has nothing to record in: say so and go back, never throw on a money screen.
        Column(Modifier.fillMaxSize().background(LocalTokens.current.bg)) {
            TopBar(S.cashNoCurrency, onBack)
        }
        return
    }
    // The currency and the date decide what the amount MEANS: a restored form that fell back to the first currency would save
    // the merchant's figure in a currency he did not choose. Both are part of the draft.
    // The initial selection is the route's initialCurrency when it is in the accepted set, and the head of CurrencyOrder's order among the
    // accepted set otherwise - not simply the first row of a list that now leads with the display currency.
    var cur by rememberSaveable(curs, initialCurrency) {
        mutableStateOf(
            initialCurrency?.takeIf { it in curs } ?: app.qayyid.domain.CurrencyOrder.of(curs).first()
        )
    }
    // The typed amount survives a recreate (font size, dark mode, system language).
    var text by rememberSaveable { mutableStateOf("") }
    // Where the caret sits in the grouped text, saved with the text so a recreation does not send it back to zero (where the
    // next digit would be prepended). -1 means "the end of the amount", which is where a field starts and where a fill leaves it.
    var amountSelOffset by rememberSaveable { mutableStateOf(-1) }
    val amountSel = androidx.compose.ui.text.TextRange(restoredCaretOffset(amountSelOffset, text.length))
    // One way in for every place that sets the amount, so the caret can never point past the end of the new text.
    fun setAmount(v: String) { text = v; amountSelOffset = -1 }
    // The note is the other half of the draft: with only the amount surviving a recreate, the form came back holding an amount
    // whose note was gone, and the merchant saved the movement without what he had written on it.
    var note by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    // A second tap must not add a second entry (and pop twice), and the guard has to survive a recreate the way the amount does.
    var saving by rememberSaveable { mutableStateOf(false) }
    // This draft's own id: it survives a recreation, and it is the key the write marks in prefs the moment it commits.
    val saveKey = rememberSaveable { java.util.UUID.randomUUID().toString() }
    // Set the moment a save is asked for and cleared by its callback: after a recreation it is the only sign that a write
    // was in flight when this form was thrown away.
    var submitInFlight by rememberSaveable { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(saveKey) {
        if (wasSaved(saveKey)) {
            // The entry is in the cashbook; this form never heard it. Close the form rather than save it again.
            setAmount("")
            note = ""
            saving = false
            forgetSave(saveKey)
            onBack()
        } else if (submitInFlight) {
            // The form came back with a submit it never saw the end of and no evidence it landed. The draft stays and the
            // merchant is told to look before saving again.
            error = S.saveUncertain
        }
        submitInFlight = false
    }
    /**
     * The typed amount, read by the same parser the ledger form uses (parseAmount): one rule for both fields, so the cashbook
     * cannot read a figure the ledger refuses. The hand parser that stood here turned an unreadable whole part into 0 and cut a
     * fraction longer than the currency allows; null means "not money", and the save below says so in the existing words.
     */
    fun typedMinor(): Long? = parseAmount(text, cur)
    androidx.compose.runtime.LaunchedEffect(saving) { if (saving) { kotlinx.coroutines.delay(2000); saving = false } } // a failed save must not leave the button dead
    val categories = cash.categoriesFor(kind)
    // The chosen category is part of the draft too: a restored amount must never be saved under a category the merchant
    // did not pick.
    var selectedCat by rememberSaveable(kind, categories, initialCategory) {
        mutableStateOf(
            initialCategory?.takeIf { it in categories } ?: (categories.firstOrNull() ?: "")
        )
    }
    // A category the book no longer has: on an empty form the first one is a fine start, but on a restored draft the
    // merchant's pick is gone and substituting another would save his amount under a category he never chose. Clear it and
    // ask him to pick again, rather than pick for him.
    if (selectedCat !in categories && categories.isNotEmpty()) {
        if (text.isBlank() && note.isBlank()) selectedCat = categories.first() else selectedCat = ""
    }
    var addingCat by remember { mutableStateOf(false) }
    var newCatName by remember { mutableStateOf("") }
    var editingCats by remember { mutableStateOf(false) }
    var renamingCat by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    var catHint by remember { mutableStateOf<String?>(null) }
    // The form's own typing: the amount and the note. Nothing else on this screen survives being thrown away, so nothing else asks.
    val cashDirty = text.isNotBlank() || note.isNotBlank()
    val leaveCash = rememberLeaveGuard(cashDirty)
    // Back first closes the category editor (rename box, add box, edit mode), then asks about the typing, then leaves the screen.
    androidx.activity.compose.BackHandler(enabled = renamingCat != null || addingCat || editingCats || cashDirty) {
        if (renamingCat != null) renamingCat = null
        else if (addingCat) { addingCat = false; newCatName = "" }
        else if (editingCats) editingCats = false
        else leaveCash(onBack)
        catHint = null
    }
    var dateIso by rememberSaveable { mutableStateOf(LocalClock.today().toString()) }
    val semanticColor = if (kind == CashKind.INCOME) c.inc else c.exp
    val amountFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    GuardedExit(guard = { proceed -> if (cashDirty) leaveCash(proceed) else proceed() }) {
            Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(c.bg, c.bgEnd)))) {
            TopBar(if (kind == CashKind.INCOME) S.cashAddIncomeAction else S.cashAddExpenseAction, { leaveCash(onBack) })
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                CashSegmentedTrack(
                    c = c,
                    options = listOf(CashKind.INCOME to S.cashAddIncomeAction, CashKind.EXPENSE to S.cashAddExpenseAction),
                    selected = kind,
                    onSelect = { k ->
                        if (kind != k) {
                            kind = k
                            error = null
                            addingCat = false
                            editingCats = false
                            renamingCat = null
                            catHint = null
                        }
                    },
                    activeBgFor = { k -> if (k == CashKind.INCOME) c.incTint else c.expTint },
                    activeFgFor = { k -> if (k == CashKind.INCOME) c.inc else c.exp },
                )

                // Unified Direct-Input Amount + Inline Currency Card (opens native decimal keyboard on tap)
                CashCard(c, modifier = Modifier.clickable { amountFocus.requestFocus() }) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (curs.size > 2) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(S.amount, color = c.text2, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                CashInlineCurrencyBar(currencies = curs, fullLabel = true, selected = cur, onSelect = { picked ->
                                    // Changing the currency clears the draft amount. The typed figure is a string whose decimals
                                    // belong to the old currency: 1.234 typed in KWD cannot be read in YER, and saving it would
                                    // trim it to 1.23 - a saved amount that differs from what he typed, which is the one thing
                                    // this batch exists to remove. Nothing is trimmed, converted or re-expressed. An empty or zero
                                    // draft is already nothing, so it is left alone rather than cleared twice.
                                    if (picked != cur) {
                                        cur = picked
                                        if (text.isNotEmpty()) setAmount("")
                                        error = null
                                    }
                                })
                            }
                        } else {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(S.amount, color = c.text2, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                if (curs.size > 1) {
                                    CashInlineCurrencyBar(currencies = curs, fullLabel = true, selected = cur, onSelect = { picked ->
                                    // Changing the currency clears the draft amount. The typed figure is a string whose decimals
                                    // belong to the old currency: 1.234 typed in KWD cannot be read in YER, and saving it would
                                    // trim it to 1.23 - a saved amount that differs from what he typed, which is the one thing
                                    // this batch exists to remove. Nothing is trimmed, converted or re-expressed. An empty or zero
                                    // draft is already nothing, so it is left alone rather than cleared twice.
                                    if (picked != cur) {
                                        cur = picked
                                        if (text.isNotEmpty()) setAmount("")
                                        error = null
                                    }
                                })
                                } else {
                                    Text(S.currencyName(cur), color = c.text2, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.weight(1f)) {
                                if (text.isEmpty()) {
                                    Text(
                                        "0",
                                        color = c.text3.copy(alpha = 0.7f),
                                        fontSize = 34.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                    )
                                }

                                BasicTextField(
                                    value = androidx.compose.ui.text.input.TextFieldValue(text, amountSel),
                                    onValueChange = { v ->
                                        // The value is exactly what the keyboard left, and the grouping is a display only: a field
                                        // that rewrites its own text inside onValueChange is how digits stop arriving after the app
                                        // inserts a separator the keyboard never typed (Hameed, 21 Dec 2026).
                                        val reason = amountRefusal(text, v.text, cur)
                                        if (reason != AmountRefusal.NONE) error = amountRefusalText(reason, cur)
                                        else {
                                            text = v.text
                                            amountSelOffset = v.selection.end
                                            // The cap speaks here, at the field, the same way it does in a budget: inline and at once,
                                            // not at Save and not as a toast.
                                            error = if (amountAboveLedgerLimit(v.text, cur))
                                                S.budgetAmountAboveLimit(formatMoney(app.qayyid.domain.Ledger.MAX_UNITS, cur)) else null
                                        }
                                    },
                                    visualTransformation = GroupedAmountTransformation(cur),
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        fontFamily = Tajawal,
                                        fontSize = 34.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = semanticColor,
                                        textDirection = TextDirection.Ltr,
                                    ),
                                    cursorBrush = SolidColor(c.accent),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Decimal,
                                        imeAction = ImeAction.Done,
                                    ),
                                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(amountFocus)
                                        .testTag("cash_amount_input"),
                                )
                            }
                            if (text.isNotEmpty()) {
                                Box(
                                    Modifier
                                        .size(30.dp)
                                        .background(c.recessed, CircleShape)
                                        .clickable {
                                            setAmount("")
                                            error = null
                                            amountFocus.requestFocus()
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("×", color = c.text2, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Text(S.currencyShort(cur), color = c.text2, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                        Text("اضغط لإدخال المبلغ مباشرة عبر لوحة الأرقام", color = c.text3, fontSize = 11.5.sp)
                        error?.let { Text(it, color = c.exp, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("cash_error")) }
                    }
                }

                // Editable & deletable category picker
                CashCard(c) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(S.cashCategoryLabel, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (editingCats) S.cashDoneCats else S.cashEditCats,
                                    color = if (editingCats) c.accent else c.text2,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .background(if (editingCats) c.accentTint else Color.Transparent, RoundedCornerShape(8.dp))
                                        .clickable {
                                            editingCats = !editingCats
                                            if (!editingCats) {
                                                renamingCat = null
                                                catHint = null
                                            } else {
                                                addingCat = false
                                            }
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                                Text(
                                    if (addingCat) S.baseChangeCancel else "+ " + S.cashNewCategory,
                                    color = c.accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.clickable {
                                        addingCat = !addingCat
                                        newCatName = ""
                                        if (addingCat) {
                                            renamingCat = null
                                            catHint = null
                                        }
                                    }.padding(4.dp),
                                )
                            }
                        }
                        if (addingCat) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = newCatName,
                                    onValueChange = { newCatName = it.take(28) },
                                    placeholder = { Text(S.cashNewCategoryHint, color = c.text3) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = c.surface,
                                        unfocusedContainerColor = c.recessed,
                                        focusedBorderColor = c.accent,
                                        unfocusedBorderColor = c.border,
                                        focusedTextColor = c.text,
                                        unfocusedTextColor = c.text,
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                                CashActionButton(
                                    label = S.cashAddCatBtn,
                                    bg = c.accentFill,
                                    fg = c.accentOn,
                                    borderColor = c.accentFill,
                                    testTag = "add_custom_cat_confirm",
                                ) {
                                    val cleaned = newCatName.trim()
                                    if (cleaned.isNotEmpty() && app.qayyid.data.ReservedCategories.isReserved(cleaned)) {
                                        catHint = S.cashReservedCatHint
                                    } else if (cleaned.isNotEmpty()) {
                                        onAddCategory(kind, cleaned)
                                        selectedCat = cleaned
                                        newCatName = ""
                                        addingCat = false
                                        catHint = null
                                    }
                                }
                            }
                        }
                        renamingCat?.let { targetCat ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = renameText,
                                    onValueChange = { renameText = it.take(28) },
                                    placeholder = { Text(S.cashRenameCatHint, color = c.text3) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = c.surface,
                                        unfocusedContainerColor = c.recessed,
                                        focusedBorderColor = c.accent,
                                        unfocusedBorderColor = c.border,
                                        focusedTextColor = c.text,
                                        unfocusedTextColor = c.text,
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                                CashActionButton(
                                    label = S.cashSaveRename,
                                    bg = c.accentFill,
                                    fg = c.accentOn,
                                    borderColor = c.accentFill,
                                    testTag = "save_rename_cat",
                                ) {
                                    val cleaned = renameText.trim()
                                    if (cleaned.isNotEmpty() && (app.qayyid.data.ReservedCategories.isReserved(cleaned) || cleaned == app.qayyid.data.CashbookSnapshot.OPENING_BALANCE_CAT)) {
                                        catHint = S.cashReservedCatHint
                                    } else if (cleaned.isNotEmpty()) {
                                        onRenameCategory(kind, targetCat, cleaned)
                                        if (selectedCat == targetCat) selectedCat = cleaned
                                        renamingCat = null
                                        renameText = ""
                                        catHint = null
                                    }
                                }
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            categories.forEach { cat ->
                                val sel = selectedCat == cat
                                val isRenaming = renamingCat == cat
                                val selBg = if (kind == CashKind.INCOME) c.incTint else c.expTint
                                val selBorder = if (kind == CashKind.INCOME) c.incBorder else c.expBorder
                                Surface(
                                    shape = RoundedCornerShape(11.dp),
                                    color = if (isRenaming) c.accentTint else if (!editingCats && sel) selBg else c.recessed,
                                    border = BorderStroke(1.dp, if (isRenaming) c.accentBorder else if (!editingCats && sel) selBorder else c.border),
                                    modifier = Modifier.testTag("cat_$cat").clickable {
                                        if (editingCats) {
                                            if (cat != app.qayyid.data.CashbookSnapshot.OPENING_BALANCE_CAT) {
                                            renamingCat = cat
                                            renameText = cat
                                            catHint = null
                                            }
                                        } else {
                                            selectedCat = cat
                                        }
                                    },
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            cat,
                                            color = if (isRenaming) c.accent else if (!editingCats && sel) semanticColor else c.text,
                                            fontSize = 12.5.sp,
                                            fontWeight = if ((!editingCats && sel) || isRenaming) FontWeight.Bold else FontWeight.Medium,
                                        )
                                        if (editingCats && cat != app.qayyid.data.CashbookSnapshot.OPENING_BALANCE_CAT) { // the opening balance category is fixed: no rename, no delete
                                            Text(
                                                "✎",
                                                color = c.accent,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .background(c.accentTint, CircleShape)
                                                    .clickable {
                                                        renamingCat = cat
                                                        renameText = cat
                                                        catHint = null
                                                    }
                                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                                            )
                                            Text(
                                                "✕",
                                                color = if (categories.size > 1) c.exp else c.text3,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .background(if (categories.size > 1) c.expTint else c.border, CircleShape)
                                                    .clickable {
                                                        if (categories.size <= 1) {
                                                            catHint = S.cashLastCatHint
                                                        } else {
                                                            onRemoveCategory(kind, cat)
                                                            if (selectedCat == cat) selectedCat = categories.firstOrNull { it != cat } ?: ""
                                                            if (renamingCat == cat) renamingCat = null
                                                            catHint = null
                                                        }
                                                    }
                                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        catHint?.let {
                            Text(it, color = c.exp, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (editingCats) {
                            Text(
                                S.cashResetCats,
                                color = c.text2,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable {
                                    onResetCategories(kind)
                                    renamingCat = null
                                    catHint = null
                                }.padding(top = 2.dp),
                            )
                        }
                    }
                }

                QuickEntryDatePicker(dateIso = dateIso, onDateChange = { dateIso = it }, maxIso = LocalClock.today().toString()) // no future dates in the cashbook

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(120) },
                    label = { Text(S.note, color = c.text2) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = c.surface,
                        unfocusedContainerColor = c.recessed,
                        focusedBorderColor = c.accent,
                        unfocusedBorderColor = c.border,
                        focusedTextColor = c.text,
                        unfocusedTextColor = c.text,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                CashActionButton(
                    label = if (kind == CashKind.INCOME) S.cashSaveIncome else S.cashSaveExpense,
                    bg = c.accentFill,
                    fg = c.accentOn,
                    borderColor = c.accentFill,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "save_cash_entry",
                    heightDp = 50,
                ) {
                    focusManager.clearFocus()
                    val minor = typedMinor()
                    if (selectedCat.isEmpty()) {
                        // The category this draft was filed under is gone from the book: he picks again, the app never picks for him.
                        error = S.cashCatGone
                    } else if (minor == null || minor <= 0L) {
                        error = S.errAmount
                    } else if (minor > app.qayyid.domain.Ledger.MAX_UNITS) {
                        // The same sentence the field shows inline, so one cap is not said two ways on one form.
                        error = S.budgetAmountAboveLimit(formatMoney(app.qayyid.domain.Ledger.MAX_UNITS, cur))
                    } else if (saving) {
                        // a save is already on its way: ignore this tap before anything is asked, so a dialog never leads to a no-op
                    } else {
                        saving = true
                        submitInFlight = true
                        // The draft is cleared only once the write reports that it landed: a failed write keeps everything the
                        // merchant typed, and a recreation inside the window cannot bring back an amount that was already saved.
                        onSave(kind, selectedCat, cur, minor, dateIso, note.trim().takeIf { it.isNotEmpty() }, saveKey) { ok ->
                            saving = false
                            submitInFlight = false
                            if (ok) { setAmount(""); note = ""; error = null; forgetSave(saveKey) }
                        }
                    }
                }
            }
            }
    }
}

/** Shown instead of the cashbook when its file cannot be read. Nothing is shown as empty and nothing is written; the owner can put back the last good copy. */
/** What the unreadable-cashbook screen shows. After a restore that was not applied the cashbook file itself is fine, so there is no copy line and no restore-from-copy action (that copy is the book before its last save). */
internal data class UnreadableView(val title: String, val body: String, val showRestoreCopy: Boolean, val showNoCopyLine: Boolean)

internal fun unreadableView(afterRestore: Boolean, hasBackupCopy: Boolean, openFailedAfterRestore: Boolean = false) = when {
    openFailedAfterRestore -> UnreadableView(S.cashUnavailableTitle, S.cashUnavailableAfterRestore, showRestoreCopy = false, showNoCopyLine = false)
    afterRestore -> UnreadableView(S.cashRestoredNotAppliedTitle, S.cashRestoredNotApplied, showRestoreCopy = false, showNoCopyLine = false)
    else -> UnreadableView(S.cashUnreadableTitle, S.cashUnreadableBody, showRestoreCopy = hasBackupCopy, showNoCopyLine = !hasBackupCopy)
}

@Composable
fun CashbookUnreadableScreen(hasBackupCopy: Boolean, afterRestore: Boolean, onRestoreCopy: () -> Unit, onBack: () -> Unit, openFailedAfterRestore: Boolean = false) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxSize().background(t.bg)) {
        val view = unreadableView(afterRestore, hasBackupCopy, openFailedAfterRestore)
        TopBar(view.title, onBack)
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(view.body, color = t.text, fontSize = 16.sp, modifier = Modifier.testTag("cash_unreadable"))
            if (view.showRestoreCopy) BigButton(S.cashRestoreCopy, "cash_restore_copy", Modifier.fillMaxWidth()) { onRestoreCopy() }
            else if (view.showNoCopyLine) Text(S.cashNoCopy, color = t.textSecondary, fontSize = 14.sp)
        }
    }
}

/**
 * Whether the card carries the converted-total line.
 *
 * Only while the one-currency view is on: a figure in its own currency is not a conversion, and a note claiming one would be a false statement
 * about the number above it - worse than no note at all.
 */
internal fun showsConvertedTotalNote(oneBase: String?): Boolean = oneBase != null
