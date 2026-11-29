package app.qayyid.data

import app.qayyid.domain.AccountKey
import app.qayyid.domain.Entry
import app.qayyid.domain.EntryType
import app.qayyid.domain.Ledger
import app.qayyid.domain.Minor
import app.qayyid.domain.Side
import app.qayyid.domain.StatementPeriod
import app.qayyid.S
import app.qayyid.export.StatementCsv

/** Statement file for one party, one side, one currency, read from the stored rows (adapter from the Room snapshot). */
class StatementFile(val fileName: String, val bytes: ByteArray)

object StatementExport {
    /** The snapshot's stored rows as a read-only domain ledger. Nothing is re-recorded. */
    fun ledgerOf(snap: Snapshot): Ledger = Ledger.ofStoredEntries(
        snap.currencies.toSet(),
        snap.entries.sortedWith(compareBy({ it.entryDate }, { it.id })).map {
            Entry(
                id = it.id, type = EntryType.valueOf(it.type),
                account = AccountKey(it.partyId, Side.valueOf(it.side), it.currency),
                amount = Minor(it.amountMinor), effect = it.effectMinor, entryDate = it.entryDate,
                reversesId = it.reversesEntryId, correctionOfId = it.correctionOfId,
            )
        },
    )

    /** "كشف-علي-ريال-2026-11-29.csv" + a period gives "...-2026-11-29-2026-01-01_2026-02-01.csv": dates only, no words. */
    fun named(file: String, period: StatementPeriod.Period?): String {
        if (period == null) return file
        val dot = file.lastIndexOf('.')
        return file.substring(0, dot) + "-" + period.from + "_" + period.to + file.substring(dot)
    }

    fun csv(snap: Snapshot, partyId: String, side: Side, currency: String, today: String, period: StatementPeriod.Period? = null): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val ledger = ledgerOf(snap)
        val account = AccountKey(partyId, side, currency)
        if (account !in ledger.accounts()) return null
        return StatementFile(named(StatementCsv.fileName(party.name, currency, today), period), StatementCsv.exportAccount(ledger, account, period?.from, period?.to))
    }

    /** Excel (Pro): the same rows as the PDF, as real numbers. */
    /** Balance before [from] for one account, by the same rule the ledger and the CSV use. */
    fun openingBefore(snap: Snapshot, partyId: String, side: Side, currency: String, period: StatementPeriod.Period): Long =
        ledgerOf(snap).statement(AccountKey(partyId, side, currency), period.from, period.to).first

    /** The words of the period line: only the approved "من" and "إلى". */
    fun periodLine(period: StatementPeriod.Period) = S.periodFrom + " \u2066" + period.from + "\u2069 " + S.periodTo + " \u2066" + period.to + "\u2069"

    fun xlsx(snap: Snapshot, partyId: String, side: Side, currency: String, today: String, period: StatementPeriod.Period? = null): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val all = snap.entries.filter { it.partyId == partyId && it.side == side.name && it.currency == currency }.sortedWith(compareBy({ it.entryDate }, { it.id }))
        if (all.isEmpty()) return null
        val rows = if (period == null) all else all.filter { StatementPeriod.contains(period, it.entryDate) }
        val opening = if (period == null) 0L else openingBefore(snap, partyId, side, currency, period)
        val w = StatementCsv.wording(side)
        val reversed = all.mapNotNull { it.reversesEntryId }.toSet() // whole account, not just the period
        var running = opening
        val xr = rows.map { e ->
            running += e.effectMinor
            val label = when (e.type) { "DEBT" -> w.debt; "PAYMENT" -> w.payment; else -> "تصحيح" } + if (e.type != "REVERSAL" && e.id in reversed) " - ملغى" else ""
            app.qayyid.export.XlsxStatement.Row(e.entryDate, e.reference, label, e.effectMinor, running)
        }
        val bytes = app.qayyid.export.XlsxStatement.build(
            snap.business?.name, party.name, if (side == Side.RECEIVABLE) "العميل" else "المورد", S.currencyName(currency), today, w.remaining, xr, running,
            openingMinor = opening, periodLine = period?.let { periodLine(it) },
            partyPhone = party.phone, debtLabel = w.debt, paymentLabel = w.payment, logoPng = StatementBranding.logoPng,
        )
        return StatementFile(named(StatementCsv.fileName(party.name, currency, today).removeSuffix(".csv") + ".xlsx", period), bytes)
    }
}
