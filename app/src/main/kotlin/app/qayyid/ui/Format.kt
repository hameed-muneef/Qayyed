package app.qayyid.ui

import app.qayyid.data.DisplayRates
import app.qayyid.domain.Side

private const val LRI = "\u2066"
private const val PDI = "\u2069"

/**
 * Omit trailing zeros for whole amounts; show the currency's own number of decimals when a non-zero fraction exists
 * (2 for a riyal, 3 for a Kuwaiti dinar, none at all for a yen). Latin digits (OD-19), isolated for RTL. The currency is
 * required: the same integer is a different amount in a 3-decimal currency, so there is no default to fall back on.
 */
fun formatMinor(minor: Long, currency: String): String =
    LRI + app.qayyid.domain.amountText(minor, app.qayyid.domain.Currencies.exponent(currency)) + PDI

/** Amount with currency code and optional sign as one left-to-right unit, e.g. "-5.00 YER". */
fun formatMoney(minor: Long, currency: String, signed: Boolean = false): String {
    // The digits come off the formatted figure rather than from negating: -Long.MIN_VALUE is still negative, so negating it
    // printed a double minus. The formatted text always carries the right digits, whatever the value.
    val plain = formatMinor(minor, currency).filter { it != '\u2066' && it != '\u2069' }.removePrefix("-")
    val sign = if (!signed) (if (minor < 0) "-" else "") else if (minor < 0) "-" else "+"
    return LRI + sign + plain + " " + app.qayyid.S.currencyShort(currency) + PDI
}

/** Amount with its sign inside the same left-to-right unit as the number and code, e.g. "+5.00 YER" (the sign must not float to the far side in a right-to-left line). */
fun formatMoneySigned(minor: Long, currency: String, sign: String): String {
    val plain = formatMinor(minor, currency).filter { it != '\u2066' && it != '\u2069' }.removePrefix("-")
    return LRI + sign + plain + " " + app.qayyid.S.currencyShort(currency) + PDI
}

/**
 * The amount with its display-currency equivalent beside it, e.g. "5,000 ر.ي ≈ 1,000 دولار".
 *
 * Display only, and UI only. The rule is one conversion and nothing else: equivalent = convert(amountMinor, rate[currency]),
 * never a conversion of a conversion, and a total is always converted from the exact stored sum rather than by adding up
 * per-row equivalents. A currency with no rate returns the plain amount: no equivalent at all, never a guessed one.
 *
 * [formatMoney] itself is unchanged on purpose. Statements, exports, PDFs, shares and backups keep using it, so the
 * equivalent cannot reach a document by accident: the wrapper only exists in the UI layer.
 */
fun formatMoneyEquivalent(minor: Long, currency: String, signed: Boolean = false): String =
    withEquivalent(formatMoney(minor, currency, signed), minor, currency, null)

/**
 * The same equivalent, for a value shown with an explicit sign ("+", "−").
 *
 * The equivalent carries the same sign as the amount it sits beside: "-5.00 YER ≈ -1.00 USD", never a bare "1.00 USD"
 * next to a debit, which reads as money coming in and disagrees with the feed rows where the sign is already there.
 */
fun formatMoneySignedEquivalent(minor: Long, currency: String, sign: String): String =
    withEquivalent(formatMoneySigned(minor, currency, sign), minor, currency, sign)

/**
 * The one place an equivalent is produced: convert the exact stored minor units once, round once, format the result.
 * Both wrappers call this, so a credit and a debit of the same size can never disagree by a unit.
 */
private fun withEquivalent(plain: String, minor: Long, currency: String, sign: String?): String {
    val eq = DisplayRates.equivalentMinor(minor, currency) ?: return plain
    val shown = if (sign == null) formatMoney(eq, DisplayRates.base) else formatMoneySigned(eq, DisplayRates.base, sign)
    return plain + " ≈ " + shown
}

/**
 * A cashbook net in words: "فائض 5,000 ر.ي", "عجز 5,000 ر.ي", and at zero the figure alone. The sign the app used to print
 * said the same thing in a character the owner asked us to remove, so the word says it instead.
 */
fun netText(minor: Long, currency: String, surplus: String = app.qayyid.S.cashSurplus, deficit: String = app.qayyid.S.cashDeficit): String {
    val plain = formatMoney(app.qayyid.export.Unsigned.magnitude(minor), currency)
    return when {
        minor > 0L -> surplus + " " + plain
        minor < 0L -> deficit + " " + plain
        else -> plain
    }
}

/**
 * The share of the open invoices owed to the shop, as a whole percentage: 500 due and nothing payable reads 100, nothing due
 * and 200 payable reads 0, 300 against 200 reads 60. Both inputs are open-invoice totals, which are never negative, so no side
 * is flattened into a claim about the other and nothing has to be offset. Nothing on either side keeps the neutral 50 the bar
 * has always drawn when there is nothing to split.
 */
fun splitPercentOwedToMe(receivableOpenMinor: Long, payableOpenMinor: Long): Int {
    val total = receivableOpenMinor + payableOpenMinor
    return if (total > 0L) ((receivableOpenMinor.toFloat() / total) * 100f).toInt() else 50
}

/** The same for one day of the cashbook: "فائض اليوم 5,000 ر.ي" / "عجز اليوم 5,000 ر.ي". */
fun dayNetText(minor: Long, currency: String): String =
    netText(minor, currency, app.qayyid.S.cashDaySurplus, app.qayyid.S.cashDayDeficit)

/**
 * The word a balance carries where it sits on a row of a list: "دين عنده" when the amount is still owed, "رصيد" when it
 * stands in the party's favour, and nothing at all at zero. The long words («باقي الدين عنده», «رصيدك عند المورد») belong to
 * the statement's summary line and to the balance card's header, not to a list row.
 */
fun balanceWords(side: Side, minor: Long, personal: Boolean = false): String =
    app.qayyid.data.StatementExport.words(personal).rowWord(side, minor) ?: ""

/**
 * A row built from the word that is there and the figure, with the word left out when there is none.
 *
 * A zero balance carries no word, and the row must not keep the space where that word would have been: " 0 ر.ي" reads as though
 * something were missing, and the same zero drawn elsewhere is "0 ر.ي". Built from the parts that exist, a missing word cannot
 * leave a space behind.
 */
fun rowWithWord(word: String, figure: String): String = if (word.isEmpty()) figure else word + " " + figure

/**
 * A margin as a whole percentage of income, or null when there is no income for it to be a share of. The cashbook used to
 * fall back to -100 there, so a month with expenses and no income read «عجز 100%»: a share of an income that does not exist.
 * Null means the screen shows a dash instead of a figure nobody can work out.
 */
fun marginPctOf(incomeMinor: Long, netMinor: Long): Int? =
    if (incomeMinor > 0L) ((netMinor * 100L) / incomeMinor).toInt() else null

/**
 * The word a per-currency net row carries instead of a minus sign: the card's own two short words («لك», «عليك»), the same
 * two its split bar already uses. A minus under a header that already says «الصافي عليك» states the debt twice, and a bare
 * positive figure beside it reads as though it were owed the same way; the word says which way each currency stands and the
 * figure stays a magnitude. Empty at zero, where the row stands neither way.
 */
fun netRowWord(minor: Long): String = when {
    minor > 0L -> app.qayyid.S.splitOwedToMe
    minor < 0L -> app.qayyid.S.splitIOwe
    else -> ""
}

/** A per-currency net row's caption: the currency's short name and the direction word, never a sign. */
fun netRowCaption(minor: Long, currencyShort: String): String =
    currencyShort + netRowWord(minor).let { if (it.isEmpty()) "" else " \u00B7 " + it }

/**
 * The balance row the new-transaction picker shows for a person: the currency he stands in most, by magnitude, not whichever
 * currency happens to come first. A man who owes 900 dollars and 1,000 riyals used to be listed with the riyal figure because
 * that is the order the rows arrived in, so the picker could show the smaller of his two balances as if it were the balance.
 */
fun largestBalanceRow(rows: List<Pair<String, Long>>): Pair<String, Long>? =
    rows.filter { it.second != 0L }.maxByOrNull { kotlin.math.abs(it.second) }

/**
 * The money the shop holds for a party, on its own line beside the amount. [minor] is the magnitude held, always positive
 * where this is drawn. It is never folded into the amount owed and never shown as a minus, so the two figures can be read
 * and checked apart.
 *
 * The word is the row word for that money as a balance: a magnitude held stands the receivable side the other way, so the
 * business book says «رصيد» (a balance the shop holds) and the personal book says «له دين» (what that party is owed). It
 * read «دين عنده» in the business book until 10 Dec, because the positive magnitude went through the row word for a debt,
 * which states the opposite of the truth for money the shop is holding. The owner approved the fix.
 */
fun heldCreditText(minor: Long, currency: String, personal: Boolean = false): String =
    rowWithWord(balanceWords(Side.RECEIVABLE, -minor, personal), formatMinor(minor, currency))

/**
 * The word the saved screen puts in front of a receipt's amount. A debt names its direction; a payment made to a supplier
 * says so in the business book («دفعة للمورد»), and the personal book's party is nobody's supplier, so it says «دفعة».
 */
fun receiptTxWord(type: String, customers: Boolean, personal: Boolean): String = when {
    // A debt names the direction, in the book's own words: the personal book's party is neither a customer nor a supplier,
    // so it says «عليه دين» / «له دين» there instead of the business book's «دين عنده» / «دين له عندي».
    type == "DEBT" && personal -> if (customers) app.qayyid.P.partyDebtor else app.qayyid.P.partyCreditor
    type == "DEBT" -> app.qayyid.S.debtWord(customers)
    customers || personal -> app.qayyid.export.Unsigned.PAYMENT_WORD
    else -> app.qayyid.export.Unsigned.SUPPLIER_PAYMENT_ROW
}

/**
 * The reminder sentence for one account, built once so the sheet that shows it and the link that carries it cannot
 * disagree by a single character: whatever the merchant reads is exactly what WhatsApp is given, isolate and all.
 */
fun reminderMessageText(name: String, amountMinor: Long, currency: String): String =
    reminderMessageTextFor(name, listOf(currency to amountMinor))

/**
 * The same sentence for one or more currencies ("500 ر.ي و 10 دولار"), used by the collection list and the profile so the
 * two can never say different things. Each figure is the customer's open debt in that currency.
 */
fun reminderMessageTextFor(name: String, amounts: List<Pair<String, Long>>): String {
    val joined = amounts.joinToString(" و ") { (cur, minor) ->
        formatMinor(minor, cur).filter { c -> c != '\u2066' && c != '\u2069' } + " " + app.qayyid.S.currencyShort(cur)
    }
    return app.qayyid.S.customerReminderText(isolateName(name), joined, "")
}

/** Digits typed on the pad shown with thousands separators, keeping what the user typed after the dot. */
fun groupTyped(text: String): String {
    if (text.isEmpty()) return "0"
    val whole = text.substringBefore('.')
    val g = whole.reversed().chunked(3).joinToString(",").reversed()
    return if (text.contains('.')) g + "." + text.substringAfter('.') else g
}

fun isolate(text: String) = LRI + text + PDI

/**
 * A name as it sits inside an Arabic sentence. A Latin name is wrapped so the words after it keep their place; an Arabic
 * name is left exactly as the merchant typed it. There is no fallback to any other name: if the customer has none, the
 * sentence is built without one, never with the app's or the shop's.
 */
fun isolateName(name: String): String =
    if (name.any { it in 'A'..'Z' || it in 'a'..'z' }) isolate(name) else name

/**
 * A moment as the app shows it everywhere: the date, then the time the way [Clock12] writes it, e.g. "2026-12-03 3:05 م".
 * The phone's own 12/24-hour setting is not consulted: the app decides, so the same moment reads the same on every phone.
 */
/**
 * A date as a person reads it: day/month/year, the same shape every document prints, and empty when there is no date.
 * The value itself stays ISO everywhere; this is only what the screen shows. A field that a person types into, or one
 * whose text is parsed back, must not go through here.
 */
fun shownDate(iso: String): String = if (iso.isEmpty()) "" else app.qayyid.export.StatementCsv.dateText(iso)

fun dateTimeText(ms: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String {
    val at = java.time.Instant.ofEpochMilli(ms).atZone(zone)
    // The date reads like every other date in the app; the time of day stays beside it, because these lines say when
    // something last happened.
    return app.qayyid.export.StatementCsv.dateText(at.toLocalDate().toString()) + " " + Clock12.format(at.toLocalTime())
}

/**
 * True when [whole] is digits with thousands separators that group correctly: the first group holds one to three digits and
 * every later group exactly three. A figure with no separator at all is valid.
 */
internal fun validThousands(whole: String): Boolean {
    if (whole.isEmpty() || whole.first() == ',' || whole.last() == ',') return false
    val groups = whole.split(',')
    if (groups.size < 2) return groups.all { g -> g.all { c -> c.isDigit() } }
    if (groups[0].isEmpty() || groups[0].length > 3 || !groups[0].all { c -> c.isDigit() }) return false
    return groups.drop(1).all { g -> g.length == 3 && g.all { c -> c.isDigit() } }
}

/**
 * Digits typed on the pad ("12.5") to minor units of [currency], or null when empty or not a number.
 *
 * The number of decimals the field may carry is the currency's own: 2 for a riyal, 3 for a Kuwaiti dinar, none for a yen.
 * A third decimal typed in a two-decimal currency is refused here rather than truncated, so a typed fils can never be
 * saved as a hundredth.
 */
fun parseAmount(text: String, currency: String): Long? =
    parseAmountForExponent(text, app.qayyid.domain.Currencies.exponent(currency))

/**
 * The same rule for a caller that holds the exponent rather than the currency. It is also the seam that lets the overflow
 * guard at the end be held by a case: no currency has an exponent of four today, and the guard is there so that the day one
 * does, a figure that would wrap negative is refused instead of saved (Fateh's inventory, 21 Dec 2026).
 */
internal fun parseAmountForExponent(text: String, exponent: Int): Long? {
    // An Arabic keyboard types U+066B (٫) for the decimal mark, not ".", and U+066C (٬) between thousands. Without this the whole text
    // reached toLongOrNull as one part and "١٢٫٥٠" was refused as unreadable. Both thousands marks are dropped here: the amount field
    // groups with the ASCII comma as it is typed (groupedAmountInput), so a figure the field shows has to read back as itself, and a
    // value pasted from anywhere else carries the same mark.
    val normalised = app.qayyid.domain.Digits.toAscii(text).replace("\u066C", ",")
    // A separator is only ever thousands grouping, and only in the whole part: one to three digits, then groups of exactly
    // three. Anything else is a malformed figure, refused rather than normalised into a different amount, because a pasted
    // "12,5" reading as 125 is the app inventing a number the merchant never typed. The Arabic thousands mark is held to the
    // same rule: it is the same thing in a different script.
    if (normalised.contains(',')) {
        if (normalised.substringAfter('.', "").contains(',')) return null
        if (!validThousands(normalised.substringBefore('.'))) return null
    }
    val ungrouped = normalised.replace(",", "")
    if (ungrouped.isEmpty() || ungrouped == ".") return null
    val parts = ungrouped.split('.')
    if (parts.size > 2) return null
    val whole = parts[0].ifEmpty { "0" }
    if (whole.length > 15) return null
    val typed = parts.getOrElse(1) { "" }
    // More decimals than the currency has is a refusal, not a silent cut: the caller shows "not a valid amount".
    if (typed.length > exponent) return null
    val frac = typed.padEnd(exponent, '0')
    // toLongOrNull, not toLong: a caller that has not sanitised its field can hand this "1 000" or a letter, and a throw there reaches the
    // UI thread from a button handler. The length cap above is not enough on its own: a space or a letter passes it. Arabic-Indic
    // digits are not in that set: toLongOrNull reads any Unicode decimal digit, so they were never a throw. The comma is gone by now,
    // stripped above with the Arabic thousands mark.
    val w = whole.toLongOrNull() ?: return null
    val f = if (exponent == 0) 0L else (frac.toLongOrNull() ?: return null)
    val scale = app.qayyid.domain.Currencies.scale(exponent)
    // A whole part that would overflow the Long once scaled is refused rather than wrapped: an exponent-4 currency
    // (Currencies.MAX_EXPONENT allows one) would otherwise turn a large figure negative without a word.
    // The guard has to hold for the sum, not only for the product: at w == Long.MAX_VALUE / scale a nonzero fraction still
    // wraps the addition, and a guard with a hole in it is worse than none because the next person trusts it.
    if (w > (Long.MAX_VALUE - f) / scale) return null
    return w * scale + f
}
