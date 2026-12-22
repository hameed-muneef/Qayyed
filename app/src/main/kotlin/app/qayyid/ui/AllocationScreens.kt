package app.qayyid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.S
import app.qayyid.data.PaymentAllocations

/**
 * Manual payment allocation, v2 (small phones ~320x640, one hand, pad always open).
 * The distributed-against-payment total and the reason a save is refused live in a FIXED block under
 * the top bar that never scrolls; only the debt list scrolls; the pad and the action buttons are pinned
 * at the bottom within thumb reach. Saving an over-distribution is impossible: over the payment or over
 * a debt's room disables Save AND says why in the fixed block. While any of the payment is unallocated
 * (a debt left at zero included), the fixed block says plainly that payments come off the oldest debt,
 * reusing the badge info wording verbatim. Stored rows are the only truth: the screen opens with exactly
 * the payment's live rows filled in; saving replaces the whole distribution atomically. No interest, no
 * time-based charge.
 *
 * Wording arrives as parameters so each NEW string lands in exactly one wiring line once the owner
 * supplies it; this file adds NO new Arabic strings. Needed, named:
 *   title              -> S.allocTitle             "توزيع الدفعة على الديون"
 *   distributedLabel   -> S.allocDistributed       "الموزع من الدفعة"
 *   remainingLabel     -> S.allocRemaining         "الباقي غير موزع"
 *   debtOpenLabel      -> S.allocDebtOpen          "الباقي من الدين"
 *   exceedsPaymentText -> S.errAllocExceedsPayment "مجموع التوزيع أكبر من الدفعة"
 *   exceedsDebtText    -> S.errAllocExceedsDebt    "المبلغ أكبر من الباقي من الدين"
 * The remainder note reuses the EXISTING badgeInfoLines[4] ("تُخصم الدفعات من أقدم دين، والحساب لكل عملة
 * على حدة."); if the owner wants a standalone string: S.allocRemainderNote with the same wording.
 * Caller error mapping after save: EntryReversed -> existing S.errAlreadyCancelled, else S.errLine (the one place a refusal becomes words).
 * Reused existing strings: S.save, S.back (TopBar), S.fullAmount, S.allSettled, S.cancelled, badgeInfoLines[4].
 */
@Composable
fun PaymentAllocationScreen(
    view: PaymentAllocations.View,
    partyName: String,
    busy: Boolean,
    errorText: String?,
    title: String,
    distributedLabel: String,
    remainingLabel: String,
    debtOpenLabel: String,
    exceedsPaymentText: String,
    exceedsDebtText: String,
    onSave: (Map<String, Long>) -> Unit,
    onBack: () -> Unit,
) {
    val t = LocalTokens.current
    // The largest system text: the block below is taller than the scroll viewport, so the lines that must stay readable while the
    // merchant types are laid out differently rather than shrunk (run 49336364058: the title wrapped and ellipsised, the fraction
    // broke over two lines, and the remaining figure was cut by the pad's top edge).
    val bigFont = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f
    // What the keypad refused last, in the words of the cause: the pad used to stop at twelve digits and say nothing.
    var padMsg by remember { mutableStateOf<String?>(null) }
    // What the person has typed per debt, seeded from the stored rows ("0" debts stay blank).
    val typed = remember(view.payment.id) {
        mutableStateMapOf<String, String>().apply {
            for (l in view.lines) if (l.fromThisPayment > 0) put(l.debtId, minorToTyped(l.fromThisPayment, view.payment.currency))
        }
    }
    var selected by remember(view.payment.id) { mutableStateOf(view.lines.firstOrNull { it.fromThisPayment > 0 }?.debtId ?: view.lines.firstOrNull()?.debtId) }

    fun parsed(id: String): Long? = typed[id]?.takeIf { it.isNotEmpty() }?.let { parseAmount(it, view.payment.currency) }
    val parsedAll = view.lines.associate { it.debtId to parsed(it.debtId) }
    // A non-blank text that does not parse is invalid; blank simply means zero.
    val anyInvalid = view.lines.any { val s = typed[it.debtId]; !s.isNullOrEmpty() && parseAmount(s, view.payment.currency) == null }
    val distributed = parsedAll.values.fold(0L) { acc, v -> acc + (v ?: 0L) }
    val remaining = view.payment.amountMinor - distributed
    fun room(line: PaymentAllocations.DebtLine) = line.openMinor + line.fromThisPayment
    // What is still owed on the debt once what is typed for it is taken off. [room] is the debt's whole open amount (its own open
    // figure plus this payment's stored share), so the row that says «الباقي من الدين» said the whole debt and never went down as
    // the merchant typed: a 100 debt with 30 allocated read 100 (Fateh, 13 Dec 2026).
    fun leftOf(line: PaymentAllocations.DebtLine) = room(line) - (parsedAll[line.debtId] ?: 0L)
    val overDebt = view.lines.any { (parsedAll[it.debtId] ?: 0L) > room(it) }
    val editable = !busy && !view.reversed
    val valid = editable && !anyInvalid && remaining >= 0 && !overDebt
    // Why a save is refused, payment first: one plain line in the fixed block.
    val reason = when {
        anyInvalid -> errorText
        remaining < 0 -> exceedsPaymentText
        overDebt -> exceedsDebtText
        else -> null
    }

    // One fraction, never two numbers: one string, and at the largest text it may wrap after the slash rather than lose a digit.
    // The fraction, and the form it is drawn in. The only difference is a zero-width space after the slash: at twice the type the fraction
    // is wider than a 320dp screen, and without a break opportunity the paragraph was drawn on one line and clipped (runs 49369560279 and
    // 49406908826). The space is DISPLAY ONLY - it is never parsed, stored, exported or asserted on, and every consumer of the drawn form is
    // a Text; anything that ever needs the characters themselves takes distributedFraction, not distributedText.
    val distributedFraction = "${formatMinor(distributed, view.payment.currency)} / ${formatMinor(view.payment.amountMinor, view.payment.currency)}"
    // The break opportunity sits inside an ordinary space on EACH side of the slash. With one only after it, the bidi reordering of an RTL
    // paragraph moved the single space to the far side and the pair read «1,500/ 0» at the largest text (the 2.0 picture, run 49430045294).
    val distributedText = distributedFraction.replace(" / ", " \u200B/ \u200B")

    Column(Modifier.fillMaxSize().background(t.bg).testTag("alloc_root")) {
        // The one bar that asks for the wide title: «توزيع الدفعة على الديون» at twice the type does not fit beside the pill and the
        // settings shortcut (run 49336364058: it wrapped and ellipsised to «توزيع الدفعة…»).
        TopBar(title = title, onBack = onBack, subtitle = partyName, trailing = null, hideChromeAtLargeText = true)

        // The summary block and the debt rows scroll TOGETHER, and the pad and the buttons stay pinned at the bottom.
        //
        // It used to be the other way round: the block was fixed and the rows took the leftover height. At the largest system text the
        // block took all of it, the rows got none, and the screen a merchant on large text saw was the total and the pad with no debt on
        // it at all - a payment that cannot be allocated (device screenshot, run 49245278888). The block gives way now, the rows keep a
        // minimum height so at least one is always reachable, and no text is shrunk: the size is the merchant's choice.
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).testTag("alloc_list")) {
        // The order number and the date scroll with the content, above the block and the rows: they are context about the entry, not
        // something the merchant reads while typing an amount, and at twice the type they were the line the viewport cut in half
        // (run 49388308560, the 2.0 picture) while spending height the rows needed.
        Text(
            "${view.payment.reference} · ${view.payment.entryDate}",
            color = t.textSecondary, fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("alloc_entry_line"),
        )
        // Which comes first in the region depends on the text size, and the reason is what the merchant can act on: at the largest
        // text the note is two lines and, drawn above the rows, it pushed them out of the viewport entirely (run 49397162491, the 2.0
        // picture). The rows are what he acts on and the note is reference he can scroll to, so at that size the rows come first and
        // the note after them. Below it the summary carries the figures and stays where it was, above the rows.
        val summaryBlock: @Composable () -> Unit = {
        Column(
            Modifier.fillMaxWidth().background(t.surface)
                .padding(horizontal = 16.dp, vertical = if (bigFont) 4.dp else 8.dp)
                .testTag("alloc_fixed_total"),
        ) {
            // At the largest text size the fraction is drawn in the pinned summary above the pad, with the remaining figure, and the
            // label moves above it because the two cannot share a 320dp row at twice the type. Inside the scroll block it hung past
            // the viewport's bottom edge and the pinned line was painted over its lower half, so at 2.0 a merchant read a label with
            // no number under it - the one figure that row exists to show (run 49357259410, the 2.0 picture).
            if (!bigFont) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(distributedLabel, color = t.textSecondary, fontSize = 13.sp)
                    Text(
                        distributedText,
                        color = if (remaining < 0) t.rust else t.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold,
                        maxLines = 1, softWrap = false,
                        modifier = Modifier.testTag("alloc_distributed_value"),
                    )
                }
                // At the largest text size this line is drawn in the pinned area above the pad instead: here it fell past the viewport's
                // bottom edge and the pad cut «400 ر.ي» in half, which is the one figure the merchant is deciding against.
                RemainingLine(remaining, remainingLabel, view.payment.currency)
            }
            if (reason != null) {
                Text(reason, color = t.rust, fontSize = 13.sp, modifier = Modifier.testTag("alloc_reason"))
            } else if (remaining > 0 && !view.reversed) {
                // The rest goes to the oldest debts: existing badge wording, verbatim (see header).
                Text(S.badgeInfoLines[4], color = t.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("alloc_remainder_note"))
            }
            if (view.reversed) {
                Text(S.cancelled, color = t.rust, fontSize = 13.sp, modifier = Modifier.testTag("alloc_reversed_note"))
            }
        }
        }

        val rowsBlock: @Composable () -> Unit = {
        // The rows are a plain column inside the one scroll region, not a lazy list: a lazy list here sits in a page whose height the
        // keyboard shrinks (the shared container applies imePadding), and with items in it that is the shape that left Compose with a
        // pending measure nothing cleared on the new-transaction screen. A payment has few debts, so nothing needs the recycling.
        // The minimum height is what guarantees at least one row is on screen even when the block above it is at its largest.
        Column(
            // At the largest text the pinned summary above needs its own room, and a 96.dp floor here squeezed it: the fraction's line was
            // clamped to 41px against the 48 its 20.sp text needs at 2.0, which is the clip the case caught (run 49379082380). The rows give
            // way at that size and stay reachable by scrolling; the figures the merchant is deciding against are the ones that must not be cut.
            Modifier.fillMaxWidth().heightIn(min = if (bigFont) 0.dp else 96.dp).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (view.lines.isEmpty()) {
                EmptyState(S.allSettled, null, "alloc_empty") {}
            }
            view.lines.forEach { line ->
                val isSel = selected == line.debtId
                val value = parsedAll[line.debtId]
                val over = (value ?: 0L) > room(line)
                Column(
                    Modifier.fillMaxWidth()
                        .background(t.surface, RoundedCornerShape(22.dp))
                        .border(if (isSel) 2.dp else 1.dp, if (isSel) t.amber else t.border, RoundedCornerShape(22.dp))
                        .clickable(enabled = editable) { selected = line.debtId }
                        .padding(16.dp)
                        .testTag("alloc_debt_${line.debtId}"),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("${line.date} · ${line.reference}", color = t.textSecondary, fontSize = 13.sp)
                        Text(
                            groupTyped(typed[line.debtId] ?: ""),
                            color = if (over) t.rust else t.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.testTag("alloc_value_${line.debtId}"),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(debtOpenLabel, color = t.textSecondary, fontSize = 13.sp)
                        Text(formatMoneyEquivalent(leftOf(line), view.payment.currency), color = if (over) t.rust else t.textSecondary, fontSize = 13.sp)
                    }
                }
            }
        }

        }

        if (bigFont) { rowsBlock(); summaryBlock() } else { summaryBlock(); rowsBlock() }
        }

        if (bigFont) {
            // Both payment-level figures, pinned: the fraction the merchant is dividing and what is left of it. Neither can be cut by
            // the viewport or covered by the line below it, because neither is inside the scroll region.
            // A few dp less padding around the block at the largest text: this is the height the debt rows get back. With the app's own
            // Arabic copy the block had grown enough that on a 320dp phone at 2.0 the first row showed 9px of the list's 81 (run 49430045294),
            // and the merchant had no debt on screen to allocate against without scrolling.
            Column(Modifier.fillMaxWidth().background(t.surface).padding(horizontal = 16.dp, vertical = 2.dp)) {
                // No «الموزع من الدفعة» line at the largest text: it was the tallest thing in this block that is not a number, and the pair
                // reads without it - one figure distributed, one remaining, and the second one is already labelled «الباقي غير موزع».
                // At ordinary text the label is where it was.
                Text(
                    distributedText,
                    color = if (remaining < 0) t.rust else t.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold,
                    maxLines = 2, softWrap = true,
                    modifier = Modifier.testTag("alloc_distributed_value"),
                )
                RemainingLine(remaining, remainingLabel, view.payment.currency)
            }
        }
        errorText?.let { Text(it, color = t.rust, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp).testTag("alloc_error")) }

        // What the pad refused, in the words of the cause, right beside it.
        padMsg?.let { Text(it, color = t.rust, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp).testTag("alloc_pad_refused")) }

        // Pad and actions pinned at the bottom, thumb reach, always visible while typing.
        if (view.lines.isNotEmpty()) {
            NumberPad(compact = bigFont) { k ->
                val id = selected ?: return@NumberPad
                if (!editable) return@NumberPad
                val cur = typed[id] ?: ""
                // The pad stops a digit past the currency's own decimals, the way the amount fields do. It used to accept it, and a
                // third decimal in a two-decimal currency made parseAmount return null, which greyed out Save with an empty reason
                // line: the merchant could not tell whether the app had refused his figure or broken.
                val exp = app.qayyid.domain.Currencies.exponent(view.payment.currency)
                val decimalsTyped = cur.substringAfter('.', "").length
                // Nothing here stops silently any more: a digit past the currency's decimals and a figure above the ledger's cap
                // each say which one they are, in the same words the amount fields use. The old pad stopped at twelve digits, which
                // is not the ledger's ceiling, and said nothing at all (Fateh's amount sweep, 22 Dec 2026).
                val refused: String? = when {
                    cur.contains('.') && decimalsTyped >= exp && k != "⌫" && k != "." -> S.amountFractionLimit(exp)
                    k != "⌫" && k != "." && amountAboveLedgerLimit(cur + k, view.payment.currency) ->
                        S.budgetAmountAboveLimit(formatMoney(app.qayyid.domain.Ledger.MAX_UNITS, view.payment.currency))
                    else -> null
                }
                if (refused != null) padMsg = refused
                else {
                    padMsg = null
                    typed[id] = when (k) {
                        "⌫" -> cur.dropLast(1)
                        "." -> if (exp == 0 || cur.contains('.')) cur else if (cur.isEmpty()) "0." else cur + "."
                        else -> cur + k
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SoftButton(S.fullAmount, "alloc_full", Modifier.weight(1f), enabled = editable && selected != null) {
                    val id = selected ?: return@SoftButton
                    val line = view.lines.firstOrNull { it.debtId == id } ?: return@SoftButton
                    val others = parsedAll.filterKeys { it != id }.values.fold(0L) { acc, v -> acc + (v ?: 0L) }
                    val fill = minOf(room(line), (view.payment.amountMinor - others).coerceAtLeast(0L))
                    typed[id] = minorToTyped(fill, view.payment.currency)
                }
                BigButton(S.save, "alloc_save", Modifier.weight(1f), enabled = valid) {
                    onSave(parsedAll.mapNotNull { (id, v) -> if ((v ?: 0L) > 0) id to v!! else null }.toMap())
                }
            }
        }
    }
}

/** Minor units to pad text at the currency's own decimals: 12345 -> "123.45", 12000 -> "120" (KWD: 12345 -> "12.345"). */
private fun minorToTyped(minor: Long, currency: String): String {
    val exponent = app.qayyid.domain.Currencies.exponent(currency)
    val scale = app.qayyid.domain.Currencies.scale(exponent)
    val whole = minor / scale; val rem = minor % scale
    return if (rem == 0L) whole.toString() else "$whole.${rem.toString().padStart(exponent, '0')}"
}

/**
 * The «remaining» line, in the two places the screen needs it: inside the scroll block at normal text sizes, and pinned above the pad at
 * the largest size, where the block is taller than the viewport and this figure - the one the merchant allocates against - was cut by the
 * pad's top edge (run 49336364058, the 2.0 screenshot). One tag, drawn once: the two calls are exclusive.
 */
@Composable
private fun RemainingLine(remaining: Long, label: String, currency: String, modifier: Modifier = Modifier) {
    val t = LocalTokens.current
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = t.textSecondary, fontSize = 13.sp)
        Text(
            formatMoneyEquivalent(remaining, currency),
            color = if (remaining < 0) t.rust else t.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.testTag("alloc_remaining_value"),
        )
    }
}
