package app.qayyid.data

import app.qayyid.domain.Side
import app.qayyid.export.StatementWords

/**
 * The personal book's words for a figure that stands either way, in the shape the exporters ask for.
 *
 * The personal book's party is neither a customer nor a supplier, so its statement cannot use the business vocabulary
 * («دين عنده», «دين للمورد», «باقي عليّ للمورد»). The owner's pair, already approved and already on the
 * party line of that book, says the direction instead: «عليه دين» where the party owes him, «له دين» where he owes the
 * party. The direction is read off the figure, not off the side: on the payable side a positive balance is what he owes
 * («له دين») and a negative one is a surplus the party holds («عليه دين»), and the receivable side is the mirror of that.
 *
 * A row at zero stands neither way and carries no word, exactly as in the business book. The closing label of a settled
 * personal balance is the owner's own word, «الحساب مصفى» (10 Dec), so a personal statement and the personal card say the
 * account is clear instead of falling back to a neutral business label. The business book's zero is untouched: a customer
 * settled to zero keeps the debt header over a bare 0.
 */
object PersonalWords : StatementWords {
    /** A movement row says only what it is: «دين» or «دفعة», the neutral column words, never the business book's verbs. */
    override fun debtLabel(side: Side): String = app.qayyid.export.Unsigned.DEBT_COLUMN

    override fun paymentLabel(side: Side): String = app.qayyid.export.Unsigned.PAYMENT_COLUMN

    /** The owner's word (10 Dec): the personal book's party holds a balance, not a customer's wallet. */
    override val walletLabel: String = app.qayyid.P.walletBalance

    override fun rowWord(side: Side, minor: Long): String? = directionWord(side, minor)

    override fun balanceWord(side: Side, minor: Long): String? = directionWord(side, minor)

    override fun summaryLabel(side: Side, minor: Long): String =
        directionWord(side, minor) ?: app.qayyid.P.settledAccount

    private fun directionWord(side: Side, minor: Long): String? = when {
        minor == 0L -> null
        (side == Side.RECEIVABLE) == (minor > 0L) -> app.qayyid.P.partyDebtor
        else -> app.qayyid.P.partyCreditor
    }
}
