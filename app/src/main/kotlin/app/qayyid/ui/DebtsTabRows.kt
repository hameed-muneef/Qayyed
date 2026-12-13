package app.qayyid.ui

import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side

/**
 * The rows and the open total of «ديون», out of the screen so a case can read them without a device.
 *
 * Both are built from the live parties of the side only. Every other people list and every figure in the app leaves an archived
 * party out (Store.kt partiesOf, PeopleScreen.kt, SearchScreen.kt), and this tab did not: an archived party that still held an open
 * debt - a state a backup restore can bring back, since deleteParty refuses while a balance stands - was listed under «دين علي»
 * and its amount sat in the total under it.
 */
object DebtsTabRows {

    /** The side's live parties: not archived, and holding the role that side is about. */
    fun liveParties(parties: List<PartyEntity>, side: Side): List<PartyEntity> =
        parties.filter { it.archivedAt == null && (if (side == Side.RECEIVABLE) it.isCustomer else it.isSupplier) }

    /** One entry per party that still owes on this side, with the open amount of every currency that is not zero. */
    fun rows(
        parties: List<PartyEntity>,
        side: Side,
        currencies: List<String>,
        open: (partyId: String, side: Side, currency: String) -> List<Pair<String, Long>>,
    ): List<Pair<PartyEntity, List<Pair<String, Long>>>> =
        liveParties(parties, side).mapNotNull { p ->
            val amounts = currencies.mapNotNull { c ->
                val v = open(p.id, side, c).sumOf { it.second }
                if (v != 0L) c to v else null
            }
            if (amounts.isEmpty()) null else p to amounts
        }

    /**
     * The open total per currency over the side's live parties.
     *
     * [effects] is the ledger's own effect per entry for a party and side, so this figure is the same sum [Snapshot.totals] makes,
     * only over the live parties instead of every party in the book.
     */
    fun totals(
        parties: List<PartyEntity>,
        side: Side,
        currencies: List<String>,
        effects: (partyId: String, side: Side) -> List<Pair<String, Long>>,
    ): List<Pair<String, Long>> {
        val live = liveParties(parties, side)
        return currencies.mapNotNull { c ->
            var total = 0L
            for (p in live) total += effects(p.id, side).filter { it.first == c }.sumOf { it.second }
            if (total != 0L) c to total else null
        }
    }
}
