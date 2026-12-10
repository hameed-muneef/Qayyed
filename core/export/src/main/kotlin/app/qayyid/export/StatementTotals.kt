package app.qayyid.export

import app.qayyid.domain.Side

/**
 * The bottom block of a statement: what the customer owes, and what the shop is holding for him.
 *
 * The net balance alone cannot carry both. A wallet deposit is already a payment inside the net, so a customer who
 * holds money with the shop has a negative net; printing that net beside his wallet would state the same money twice.
 * So when the wallet balance is not zero the block is two lines: what he owes (the net plus the wallet, which is exactly
 * the debt still open) and the wallet. With a zero wallet there is one line, the net.
 *
 * No line carries a sign. A line's [minor] is always the figure without its sign, and its label says what it is
 * ([Unsigned.summaryLabel]): what is still owed, or the credit the party holds. The wallet line is named as a wallet.
 *
 * Every exporter asks this object for those lines, so the four files cannot drift from each other.
 */
object StatementTotals {
    class Line(val label: String, val minor: Long, val word: String? = null)

    /**
     * What the cancellation rows of one statement take back out of the debts total: a cancelled debt's figure, which the
     * debt column still carries on its own row. [effects] are the cancellation rows' effects only; a cancelled debt's
     * effect is negative, so it is the magnitude of those.
     */
    fun cancelledDebts(effects: List<Long>): Long = effects.filter { it < 0L }.sumOf { -it }

    /**
     * What they put back into the payments total: a cancelled payment's figure. The two are separate totals because a
     * single unsigned figure could not say which way it moves the balance: a cancelled debt takes a debt back out
     * (subtracted), a cancelled payment takes a payment back out (added).
     */
    fun cancelledPayments(effects: List<Long>): Long = effects.filter { it > 0L }.sumOf { it }

    fun bottom(netMinor: Long, walletMinor: Long, side: Side = Side.RECEIVABLE, suffix: String = "",
               /** The vocabulary of the book the statement belongs to. The business book is the default. */
               words: StatementWords = Unsigned): List<Line> =
        if (walletMinor <= 0L) listOf(Line(words.summaryLabel(side, netMinor) + suffix, Unsigned.magnitude(netMinor)))
        else listOf(
            Line(words.summaryLabel(side, netMinor + walletMinor) + suffix, netMinor + walletMinor),
            Line(StatementCsv.WALLET_LABEL, walletMinor),
        )
}
