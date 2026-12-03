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

    fun bottom(netMinor: Long, walletMinor: Long, side: Side = Side.RECEIVABLE, suffix: String = ""): List<Line> =
        if (walletMinor <= 0L) listOf(Line(Unsigned.summaryLabel(side, netMinor) + suffix, Unsigned.magnitude(netMinor)))
        else listOf(
            Line(Unsigned.summaryLabel(side, netMinor + walletMinor) + suffix, netMinor + walletMinor),
            Line(StatementCsv.WALLET_LABEL, walletMinor),
        )
}
