package app.qayyid.export

/**
 * The bottom block of a statement: what the customer owes, and what the shop is holding for him.
 *
 * The net balance alone cannot carry both. A wallet deposit is already a payment inside the net, so a customer who
 * holds money with the shop has a negative net; printing that net beside his wallet would state the same money twice,
 * once with a minus sign, on a document that goes to the customer's hands. So when the wallet balance is not zero the
 * block is two lines: what he owes (the net plus the wallet, which is exactly the debt still open) and the wallet.
 * Neither line can be negative. With a zero wallet there is one line, the net, and it is what it always was.
 *
 * Every exporter asks this object for those lines, so the four files cannot drift from each other.
 */
object StatementTotals {
    class Line(val label: String, val minor: Long)

    fun bottom(remainingLabel: String, netMinor: Long, walletMinor: Long): List<Line> =
        if (walletMinor <= 0L) listOf(Line(remainingLabel, netMinor))
        else listOf(Line(remainingLabel, netMinor + walletMinor), Line(StatementCsv.WALLET_LABEL, walletMinor))
}
