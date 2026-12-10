package app.qayyid.data

import app.qayyid.domain.Side
import app.qayyid.export.StatementWords
import app.qayyid.export.Unsigned

/**
 * The personal book's words for a figure that stands either way, in the shape the exporters ask for.
 *
 * The personal book's party is neither a customer nor a supplier, so its statement cannot use the business vocabulary
 * («دين عنده», «دين للمورد», «باقي عليّ للمورد»). The owner's pair, already approved and already on the
 * party line of that book, says the direction instead: «عليه دين» where the party owes him, «له دين» where he owes the
 * party. The direction is read off the figure, not off the side: on the payable side a positive balance is what he owes
 * («له دين») and a negative one is a surplus the party holds («عليه دين»), and the receivable side is the mirror of that.
 *
 * A zero stands neither way and carries no word, exactly as in the business book. The closing label of a zero balance is
 * an OPEN decision, not a settled one: the owner gave a pair for the two directions and nothing for a zero, so a settled
 * personal statement shows the neutral business label («باقي الدين عنده» / «باقي الرصيد») until he says otherwise. No third
 * word is invented here, and nothing may present this as decided.
 */
object PersonalWords : StatementWords {
    override fun rowWord(side: Side, minor: Long): String? = directionWord(side, minor)

    override fun balanceWord(side: Side, minor: Long): String? = directionWord(side, minor)

    override fun summaryLabel(side: Side, minor: Long): String =
        directionWord(side, minor) ?: Unsigned.summaryLabel(side, 0L)

    private fun directionWord(side: Side, minor: Long): String? = when {
        minor == 0L -> null
        (side == Side.RECEIVABLE) == (minor > 0L) -> app.qayyid.P.partyDebtor
        else -> app.qayyid.P.partyCreditor
    }
}
