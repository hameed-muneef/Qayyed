package app.qayyid.ui

import app.qayyid.domain.Side

/**
 * What the collapsed balance card shows for a party's per-currency balances (already sorted by currency code).
 *
 * Nothing is owed only when every currency is at zero. Deciding it from the first currency alone muted the card, and
 * showed a zero, over a real balance in a later currency (AED net zero sorting ahead of SAR 300).
 * The collapsed figure is the currency whose amount is the largest by magnitude: the card has room for one figure, and
 * the one that matters is the biggest, whichever way it stands. The HEADER above it states the direction in words, and the
 * figure itself carries none, so a credit named ahead of a smaller debt cannot be read as money owed: the header is where
 * the reader is told which way the card stands. Equal magnitudes keep the earlier currency in the
 * list (maxByOrNull returns the first maximum), so the shop's currency order is the tie-break and the choice is
 * deterministic. When every currency is zero the figure is the first currency.
 */
internal data class BalanceCardState(val nothingOwed: Boolean, val primary: Pair<String, Long>?)

internal fun balanceCardState(bal: List<Pair<String, Long>>): BalanceCardState =
    BalanceCardState(
        nothingOwed = bal.all { it.second == 0L },
        primary = bal.filter { it.second != 0L }
            .maxByOrNull { app.qayyid.export.Unsigned.magnitude(it.second) }
            ?: bal.firstOrNull(),
    )

/**
 * The text of one row drawn under the balance card's header.
 *
 * The header carries the direction now, so a row that agrees with it is the figure alone. A row that stands the other way
 * keeps its word: with two currencies a customer can owe one and hold a credit in the other, and a bare credit under a debt
 * header would read as money owed. Supplier rows always keep their word, because a supplier's header does not carry the
 * direction at all. [headerOwed] is the direction the header states.
 */
internal fun rowUnderHeaderText(customers: Boolean, headerOwed: Boolean, side: Side, minor: Long): String {
    val figure = formatMinor(app.qayyid.export.Unsigned.magnitude(minor))
    // A zero stands neither way, so it carries no word under either header: it is bare on both. It was not, and one state had two
    // renderings - "0.00" under a debt header and " 0.00" under a credit one, the second being the space the missing word left
    // behind. Zero is bare wherever it appears, and the row is built from the parts that exist, so a word that is not there cannot
    // leave a space. A supplier's zero is the same shape and gets the same treatment; no supplier WORD changes.
    val bare = minor == 0L || (customers && ((minor >= 0L) == headerOwed))
    val word = if (bare) null else app.qayyid.export.Unsigned.rowWord(side, minor)
    return listOfNotNull(word, figure).joinToString(" ")
}
