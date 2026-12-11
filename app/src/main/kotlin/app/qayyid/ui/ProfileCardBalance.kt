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
 * The header of a party's balance card: the words that tell the reader which way the balance stands, since the rows under
 * it are bare figures.
 *
 * The business book keeps the headers it had: a customer reads «باقي الدين عنده» / «باقي رصيده», a supplier reads the two
 * card headers that are also his statement's closing words, and a customer at exactly zero keeps the debt header, which the
 * owner confirmed.
 *
 * The personal book's party is neither a customer nor a supplier, so its header is its own approved pair («عليه دين» /
 * «له دين»), read off the figure the way every other personal surface reads it. The creditor card used to say
 * «الدين باقي له عندي» whatever the balance was, so a surplus the party held was named as a debt the shop owed him. A
 * settled personal balance says the owner's word for it, «الحساب مصفى».
 */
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
