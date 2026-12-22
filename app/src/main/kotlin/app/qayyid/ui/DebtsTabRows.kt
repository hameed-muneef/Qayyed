package app.qayyid.ui

import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side

/**
 * The rows and the open total of «ديون», out of the screen so a case can read them without a device.
 *
 * Both are built from the live parties of the side only. Every other people list and every figure in the app leaves an archived
 * party out (Store.kt partiesOf, PeopleScreen.kt, SearchScreen.kt), and this tab did not: an archived party that still held an open
 * debt - a state a backup restore can bring back, since deleteParty refuses while a balance stands - was listed under «دين عليك»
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
     * The open total per currency over the side's live parties: the sum of the rows beneath it.
     *
     * [open] is the SAME function the rows are built from, so the figure above the list and the rows in it cannot drift apart.
     * Before this the total summed each party's net effect, and a credit on one party silently cancelled another party's open
     * debt: rows of 5,000 read 4,000 above, and a currency whose net came to zero lost its line while its rows stayed on screen
     * (the owner's decision, 14 Dec 2026).
     */
    fun totals(
        parties: List<PartyEntity>,
        side: Side,
        currencies: List<String>,
        open: (partyId: String, side: Side, currency: String) -> List<Pair<String, Long>>,
    ): List<Pair<String, Long>> {
        val live = liveParties(parties, side)
        return currencies.mapNotNull { c ->
            var total = 0L
            for (p in live) total += open(p.id, side, c).sumOf { it.second }
            if (total != 0L) c to total else null
        }
    }

    /**
     * The credit each currency holds on this side: what a party has paid beyond what they owed, summed per currency and reported
     * as a positive figure.
     *
     * It is stated beside the open total rather than folded into it. The big number has to keep equalling the rows, and a credit is
     * real money owed the other way, so it gets its own smaller line and only when one exists.
     */
    /**
     * How many archived parties still hold money on either side. Archiving is refused while money is owed, so this can only be a state a
     * later reversal or a restore brought back - and an archived party is on no list, so without this the balance is invisible and there is
     * nothing to tap (deep check, 22 Dec 2026). The count is over BOTH sides: the merchant is told once, wherever he is standing.
     */
    fun archivedWithMoney(
        parties: List<PartyEntity>,
        currencies: List<String>,
        balance: (partyId: String, side: Side, currency: String) -> Long,
    ): Int = Side.values().sumOf { side ->
        parties.count { p ->
            p.archivedAt != null && (if (side == Side.RECEIVABLE) p.isCustomer else p.isSupplier) &&
                currencies.any { c -> balance(p.id, side, c) != 0L }
        }
    }

    fun credits(
        parties: List<PartyEntity>,
        side: Side,
        currencies: List<String>,
        balance: (partyId: String, side: Side, currency: String) -> Long,
    ): List<Pair<String, Long>> {
        val live = liveParties(parties, side)
        return currencies.mapNotNull { c ->
            var credit = 0L
            for (p in live) { val b = balance(p.id, side, c); if (b < 0L) credit += -b }
            if (credit != 0L) c to credit else null
        }
    }
}
