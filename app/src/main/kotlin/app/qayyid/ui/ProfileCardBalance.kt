package app.qayyid.ui

import app.qayyid.domain.Side

/**
 * What the collapsed balance card shows for a party's per-currency balances (already in the book's own currency order).
 *
 * Nothing is owed only when every currency is at zero. Deciding it from the first currency alone muted the card, and showed a
 * zero, over a real balance in a later currency (AED net zero sorting ahead of SAR 300).
 *
 * It does not choose one currency to stand for the person. It used to pick the largest by raw magnitude, and that is a ranking of
 * numbers that are not comparable: 1,000 YER outranked 0.900 KWD because its minor-unit figure is larger, and the header above the
 * card then stated a direction taken from that hidden choice. Fateh's review (12 Dec 2026): two balances are not a ranking, and
 * the heading must not imply the row it shows is the person's overall balance. So the state carries every nonzero balance in the
 * order the book gave them, the card draws one row per currency with its own direction word and its code, and the only single
 * figure left is a converted one, drawn where the conversion is labelled as such.
 */
internal data class BalanceCardState(val nothingOwed: Boolean, val rows: List<Pair<String, Long>>) {
    /** The one currency that carries a balance, when there is exactly one: the only case where one native figure speaks for the card. */
    val single: Pair<String, Long>? get() = rows.singleOrNull()
    /** How many currencies carry a balance, which the card says instead of a total. */
    val count: Int get() = rows.size
}

internal fun balanceCardState(bal: List<Pair<String, Long>>): BalanceCardState =
    BalanceCardState(
        nothingOwed = bal.all { it.second == 0L },
        rows = bal.filter { it.second != 0L },
    )

/**
 * One row of a card that has no header to lean on.
 *
 * With more than one currency there is no single direction the card can state, so each row says its own, in the words the app
 * already uses for that book and that side. Zero stands neither way and stays bare.
 */
internal fun ownDirectionRow(customers: Boolean, side: Side, minor: Long, currency: String, personal: Boolean = false): String {
    val figure = formatMinor(app.qayyid.export.Unsigned.magnitude(minor), currency)
    if (minor == 0L) return figure
    val word = when {
        personal -> app.qayyid.data.StatementExport.words(true).rowWord(side, minor)
        minor < 0L -> app.qayyid.export.Unsigned.ROW_EXCESS
        customers -> app.qayyid.export.Unsigned.ROW_DEBT_ON_CUSTOMER
        else -> app.qayyid.export.Unsigned.SUPPLIER_OWES_US
    }
    return listOfNotNull(word, figure).joinToString(" ")
}

internal fun balanceCardHeader(customers: Boolean, netMinor: Long, personal: Boolean): String {
    if (!personal) return app.qayyid.S.remainingWord(customers, netMinor)
    if (netMinor == 0L) return app.qayyid.P.settledAccount
    val side = if (customers) Side.RECEIVABLE else Side.PAYABLE
    return app.qayyid.data.StatementExport.words(true).balanceWord(side, netMinor) ?: app.qayyid.P.settledAccount
}

/**
 * The text of one row drawn under the balance card's header.
 *
 * The header carries the direction, so a row that agrees with it is the figure alone, and a row that stands the other way
 * says which way it stands: with two currencies a party can owe one and hold a credit in the other, and a bare credit under a
 * debt header would read as money owed. Both sides work the same way now. [headerOwed] is the direction the header states.
 * [personal] picks the book's words: the business book's phrases name a customer or a supplier, the personal book's pair
 * names the direction only.
 */
internal fun rowUnderHeaderText(customers: Boolean, headerOwed: Boolean, side: Side, minor: Long, currency: String, personal: Boolean = false): String {
    val figure = formatMinor(app.qayyid.export.Unsigned.magnitude(minor), currency)
    // A zero stands neither way, so it carries no word under either header: it is bare on both. It was not, and one state had two
    // renderings - "0.00" under a debt header and " 0.00" under a credit one, the second being the space the missing word left
    // behind. Zero is bare wherever it appears, and the row is built from the parts that exist, so a word that is not there cannot
    // leave a space. A supplier's zero is the same shape and gets the same treatment.
    // The owner's rule (10 Dec): a row always carries the header's direction, and a row that stands the other way says so in
    // one of his own two phrases rather than in a sign. That holds for both sides now, so a supplier's card is the customer's
    // card: bare figures under a header that states the direction, and never «عليك» or «لك».
    val agrees = minor != 0L && ((minor >= 0L) == headerOwed)
    val word = when {
        minor == 0L || agrees -> null
        // The personal book's party is neither a customer nor a supplier, so its disagreeing row names the direction in its
        // own pair («عليه دين» / «له دين») instead of in a phrase about a supplier or a customer.
        personal -> app.qayyid.data.StatementExport.words(true).rowWord(side, minor)
        minor < 0L -> app.qayyid.export.Unsigned.ROW_EXCESS
        customers -> app.qayyid.export.Unsigned.ROW_DEBT_ON_CUSTOMER
        else -> app.qayyid.export.Unsigned.SUPPLIER_OWES_US
    }
    return listOfNotNull(word, figure).joinToString(" ")
}
