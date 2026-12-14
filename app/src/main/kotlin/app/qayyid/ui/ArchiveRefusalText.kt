package app.qayyid.ui

import app.qayyid.S
import app.qayyid.data.Snapshot
import app.qayyid.domain.Side

/**
 * DEAD CODE ON PURPOSE, and labelled so: nothing calls this yet.
 *
 * Archiving is unreachable from the UI in this build - no control calls Store.deleteParty (see SweepTest's own note) - so the refusal a
 * merchant would read does not exist yet either. The guard behind it is right (LedgerRepository.deleteParty refuses unless both the open side
 * and the credit side are zero, per party, per side, per currency), but the sentence the app shows for it is one generic line that does not say
 * which side is still open. This composes that detail, tested, so the day a control exists the message is not written in a hurry.
 *
 * Rules it follows: name the side that is open in the merchant's own words (what the customer still owes him, what he still owes the
 * customer), the amount and the currency; say both when both sides
 * are open rather than picking one; and name a currency the merchant has hidden from his lists rather than going quiet about it, because money
 * he cannot see is exactly the money that must not be skipped.
 *
 * Returns null when nothing is open on either side, which is the case where archiving is allowed.
 */
internal fun archiveRefusalText(snap: Snapshot, partyId: String, visibleCurrencies: List<String>): String? {
    val parts = mutableListOf<String>()
    // Every currency the book knows about, visible or not: a hidden currency with money in it still blocks, and the sentence says so.
    val currencies = (visibleCurrencies + snap.currencies).distinct().filter { it.isNotBlank() }
    for (c in currencies) {
        val owes = snap.openDebts(partyId, Side.RECEIVABLE, c).sumOf { it.second }
        val owed = snap.openDebts(partyId, Side.PAYABLE, c).sumOf { it.second }
        val hidden = if (c in visibleCurrencies) "" else " (" + S.archiveCurrencyHidden + ")"
        if (owes > 0L) parts += S.archiveOwes(formatMinor(owes, c), c) + hidden
        if (owed > 0L) parts += S.archiveOwed(formatMinor(owed, c), c) + hidden
    }
    if (parts.isEmpty()) return null
    return S.archiveRefused(parts.joinToString(S.archiveListSeparator))
}
