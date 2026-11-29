package app.qayyid.data

import app.qayyid.domain.AccountKey
import app.qayyid.domain.Entry
import app.qayyid.domain.EntryType
import app.qayyid.domain.Ledger
import app.qayyid.domain.Minor
import app.qayyid.domain.Side
import app.qayyid.S
import app.qayyid.export.StatementCsv

/** Statement file for one party, one side, one currency, read from the stored rows (adapter from the Room snapshot). */
class StatementFile(val fileName: String, val bytes: ByteArray)

object StatementExport {
    /** The snapshot's stored rows as a read-only domain ledger. Nothing is re-recorded. */
    fun ledgerOf(snap: Snapshot): Ledger = Ledger.ofStoredEntries(
        snap.currencies.toSet(),
        snap.entries.sortedBy { it.entryDate }.map {
            Entry(
                id = it.id, type = EntryType.valueOf(it.type),
                account = AccountKey(it.partyId, Side.valueOf(it.side), it.currency),
                amount = Minor(it.amountMinor), effect = it.effectMinor, entryDate = it.entryDate,
                reversesId = it.reversesEntryId, correctionOfId = it.correctionOfId,
            )
        },
    )

    fun csv(snap: Snapshot, partyId: String, side: Side, currency: String, today: String): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val ledger = ledgerOf(snap)
        val account = AccountKey(partyId, side, currency)
        if (account !in ledger.accounts()) return null
        return StatementFile(StatementCsv.fileName(party.name, currency, today), StatementCsv.exportAccount(ledger, account))
    }

    /** Excel (Pro): the same rows as the PDF, as real numbers. */
    fun xlsx(snap: Snapshot, partyId: String, side: Side, currency: String, today: String): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val rows = snap.entries.filter { it.partyId == partyId && it.side == side.name && it.currency == currency }.sortedBy { it.entryDate }
        if (rows.isEmpty()) return null
        val w = StatementCsv.wording(side)
        val reversed = rows.mapNotNull { it.reversesEntryId }.toSet()
        var running = 0L
        val xr = rows.map { e ->
            running += e.effectMinor
            val label = when (e.type) { "DEBT" -> w.debt; "PAYMENT" -> w.payment; else -> "تصحيح" } + if (e.type != "REVERSAL" && e.id in reversed) " - ملغى" else ""
            app.qayyid.export.XlsxStatement.Row(e.entryDate, e.reference, label, e.effectMinor, running)
        }
        val bytes = app.qayyid.export.XlsxStatement.build(
            snap.business?.name, party.name, if (side == Side.RECEIVABLE) "العميل" else "المورد", S.currencyName(currency), today, w.remaining, xr, running,
        )
        return StatementFile(StatementCsv.fileName(party.name, currency, today).removeSuffix(".csv") + ".xlsx", bytes)
    }
}
