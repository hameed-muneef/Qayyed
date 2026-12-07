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
    /**
     * The order of rows inside a statement: the date, then the moment the entry was made, then the reference the reader
     * sees (D-000016). The random id is not a key: it means nothing to anyone and it made two books show one day in two
     * orders, so the running balance differed row by row.
     *
     * The reference is read as a number where it can be ([app.qayyid.domain.References]), so a reference without the
     * app's six-digit padding still orders the way a reader counts. This is the same comparator the money path uses
     * (app.qayyid.database.entryOrder), not a second copy of it, so a statement and the spread it shows cannot disagree
     * about which same-day debt a payment covered.
     */
    val rowOrder: Comparator<app.qayyid.database.LedgerEntryEntity> = app.qayyid.database.entryOrder

    /** The snapshot's stored rows as a read-only domain ledger. Nothing is re-recorded. */
    fun ledgerOf(snap: Snapshot): Ledger = Ledger.ofStoredEntries(
        snap.currencies.toSet(),
        snap.entries.sortedWith(rowOrder).map {
            Entry(
                id = it.id, type = EntryType.valueOf(it.type),
                account = AccountKey(it.partyId, Side.valueOf(it.side), it.currency),
                amount = Minor(it.amountMinor), effect = it.effectMinor, entryDate = it.entryDate,
                reversesId = it.reversesEntryId, correctionOfId = it.correctionOfId,
            )
        },
    )

    /**
     * The customer's wallet balance at the end of a statement, by the same rule the profile shows. Nothing for a
     * supplier: a wallet is a customer's prepaid money. A period statement asks for the balance on its last day, so a
     * deposit made afterwards stays out of it.
     */
    fun walletAt(snap: Snapshot, partyId: String, side: Side, currency: String, period: StatementPeriod.Period?): Long =
        if (side != Side.RECEIVABLE) 0L else snap.wallet(partyId, currency, period?.to).total

    /**
     * The entries a statement may call cancelled: those whose cancellation is dated on or before the period's last day.
     * A cancellation made later is not in that statement, so the entry it cancels still reads as it did on that day.
     */
    fun reversedAsOf(all: List<app.qayyid.database.LedgerEntryEntity>, period: StatementPeriod.Period?): Set<String> =
        all.filter { it.reversesEntryId != null && (period == null || it.entryDate <= period.to) }.mapNotNull { it.reversesEntryId }.toSet()

    /**
     * Characters [named] adds to a file name for a period: "-" then the two dates joined by "_", so 22 for a pair of
     * ISO dates. Passed to [StatementCsv.fileName] as its reserve, so the period is counted inside the 80-character
     * cap instead of being appended past it.
     */
    fun periodReserve(period: StatementPeriod.Period?): Int =
        if (period == null) 0 else 1 + period.from.length + 1 + period.to.length

    /** "كشف-علي-ريال-2026-11-29.csv" + a period gives "...-2026-11-29-2026-01-01_2026-02-01.csv": dates only, no words. */
    fun named(file: String, period: StatementPeriod.Period?): String {
        if (period == null) return file
        val dot = file.lastIndexOf('.')
        return file.substring(0, dot) + "-" + period.from + "_" + period.to + file.substring(dot)
    }

    /** The row label: the type's words, or for a cancellation row "إلغاء قيد: <type> <date>" naming what it cancels. */
    fun rowLabel(e: app.qayyid.database.LedgerEntryEntity, byId: Map<String, app.qayyid.database.LedgerEntryEntity>,
                 w: StatementCsv.Wording, reversed: Set<String>): String =
        when (e.type) {
            "DEBT" -> w.debt
            "PAYMENT" -> w.payment
            else -> byId[e.reversesEntryId].let { t -> app.qayyid.export.Unsigned.reversalLabel(t?.type?.let { EntryType.valueOf(it) }, t?.entryDate?.let(StatementCsv::dateText)) }
        } + if (e.type != "REVERSAL" && e.id in reversed) " - ملغى" else ""

    /**
     * The readable shape of an amount: "30,000 ر.ي", the figure without any sign, Latin digits, grouped thousands, the
     * currency's short form after it, and a whole amount without ".00".
     *
     * The machine shape, and the rule for which output gets which of the two, is written once at
     * `StatementCsv.amount`; this is the readable half of it and does not restate the rule.
     */
    fun plain(minor: Long, curShort: String): String {
        val a = app.qayyid.export.Unsigned.magnitude(minor)
        val whole = (a / 100L).toString().reversed().chunked(3).joinToString(",").reversed()
        val rem = (a % 100L).toInt()
        return (if (rem == 0) whole else "$whole.${rem.toString().padStart(2, '0')}") + " " + curShort
    }

    /** A balance by word and amount, never by sign: "مستحق 30,000 ر.ي" for a customer, "عليك 30,000 ر.ي" for a supplier. */
    fun balanceText(side: Side, minor: Long, curShort: String): String =
        app.qayyid.export.Unsigned.rowWord(side, minor)?.let { "$it ${plain(minor, curShort)}" } ?: plain(0L, curShort)

    /** A movement by column word: "دين 120,000 ر.ي" or "دفعة 70,000 ر.ي". */
    fun moveText(effectMinor: Long, curShort: String, cancel: Boolean = false): String =
        (if (cancel) app.qayyid.export.Unsigned.CANCEL_COLUMN
         else if (effectMinor >= 0L) app.qayyid.export.Unsigned.DEBT_COLUMN else app.qayyid.export.Unsigned.PAYMENT_COLUMN) + " " + plain(effectMinor, curShort)

    private fun lineText(line: app.qayyid.export.StatementTotals.Line, curShort: String) =
        line.label + ": " + (line.word?.let { "$it " } ?: "") + plain(line.minor, curShort)

    /**
     * The party's word on a statement. The business book names the person a customer or a supplier; the personal book names
     * the debt instead, so a statement sent to family reads like the rest of that book. Business output does not change.
     */
    fun partyWord(side: Side, personal: Boolean): String = when {
        !personal && side == Side.RECEIVABLE -> "العميل"
        !personal -> "المورد"
        side == Side.RECEIVABLE -> app.qayyid.P.partyDebtor
        else -> app.qayyid.P.partyCreditor
    }

    fun csv(snap: Snapshot, partyId: String, side: Side, currency: String, today: String, period: StatementPeriod.Period? = null): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val ledger = ledgerOf(snap)
        val account = AccountKey(partyId, side, currency)
        if (account !in ledger.accounts()) return null
        return StatementFile(named(StatementCsv.fileName(party.name, currency, today, reserve = periodReserve(period)), period),
            StatementCsv.exportAccount(ledger, account, period?.from, period?.to,
                walletMinor = walletAt(snap, partyId, side, currency, period), notes = notesOf(snap.entries)))
    }

    /** The merchant's note of each entry that has one, by entry id, trimmed. A blank note is no note. */
    fun notesOf(rows: List<app.qayyid.database.LedgerEntryEntity>): Map<String, String> =
        rows.mapNotNull { e -> e.description?.trim()?.takeIf { it.isNotEmpty() }?.let { e.id to it } }.toMap()

    /** Excel (Pro): the same rows as the PDF, as real numbers. */
    /** Balance before [from] for one account, by the same rule the ledger and the CSV use. */
    fun openingBefore(snap: Snapshot, partyId: String, side: Side, currency: String, period: StatementPeriod.Period): Long =
        ledgerOf(snap).statement(AccountKey(partyId, side, currency), period.from, period.to).first

    /** The words of the period line: only the approved "من" and "إلى". */
    fun periodLine(period: StatementPeriod.Period) = S.periodFrom + " " + StatementCsv.dateText(period.from) + " " + S.periodTo + " " + StatementCsv.dateText(period.to)

    fun xlsx(snap: Snapshot, partyId: String, side: Side, currency: String, today: String, period: StatementPeriod.Period? = null, personal: Boolean = false): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val all = snap.entries.filter { it.partyId == partyId && it.side == side.name && it.currency == currency }.sortedWith(rowOrder)
        if (all.isEmpty()) return null
        val rows = if (period == null) all else all.filter { StatementPeriod.contains(period, it.entryDate) }
        val opening = if (period == null) 0L else openingBefore(snap, partyId, side, currency, period)
        val w = StatementCsv.wording(side)
        val reversed = reversedAsOf(all, period) // whole account, not just the period
        val byIdAll = all.associateBy { it.id }
        var running = opening
        val xr = rows.map { e ->
            running += e.effectMinor
            val label = rowLabel(e, byIdAll, w, reversed)
            app.qayyid.export.XlsxStatement.Row(e.entryDate, e.reference, label, e.effectMinor, running,
                    cancel = e.type == "REVERSAL", note = e.description?.trim().orEmpty())
        }
        val bytes = app.qayyid.export.XlsxStatement.build(
            snap.business?.name, party.name, partyWord(side, personal), S.currencyName(currency), today, app.qayyid.export.Unsigned.BALANCE_COLUMN, xr, running,
            openingMinor = opening, periodLine = period?.let { periodLine(it) },
            partyPhone = party.phone, debtLabel = w.debt, paymentLabel = w.payment, logoPng = StatementBranding.logoPng,
            walletMinor = walletAt(snap, partyId, side, currency, period), side = side,
        )
        return StatementFile(named(StatementCsv.fileName(party.name, currency, today, reserve = periodReserve(period) + 1).removeSuffix(".csv") + ".xlsx", period), bytes)
    }

    fun txt(snap: Snapshot, partyId: String, side: Side, currency: String, today: String, period: StatementPeriod.Period? = null, personal: Boolean = false): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val all = snap.entries.filter { it.partyId == partyId && it.side == side.name && it.currency == currency }.sortedWith(rowOrder)
        if (all.isEmpty()) return null
        val rows = if (period == null) all else all.filter { StatementPeriod.contains(period, it.entryDate) }
        val opening = if (period == null) 0L else openingBefore(snap, partyId, side, currency, period)
        val w = StatementCsv.wording(side)
        val reversed = reversedAsOf(all, period)
        val byIdAll = all.associateBy { it.id }
        val curName = S.currencyName(currency)
        val curShort = S.currencyShort(currency)
        val sb = StringBuilder()
        sb.appendLine("كشف حساب — ${snap.business?.name ?: S.appName}")
        sb.appendLine("${partyWord(side, personal)}: ${party.name}${party.phone?.let { " ($it)" } ?: ""}")
        sb.appendLine("العملة: $curName")
        sb.appendLine("الفترة: ${period?.let { periodLine(it) } ?: "كامل السجل"}")
        sb.appendLine("التاريخ: " + StatementCsv.dateText(today))
        sb.appendLine("────────────────────────")
        if (period != null) {
            sb.appendLine("رصيد سابق: ${balanceText(side, opening, curShort)}")
        }
        var running = opening
        if (rows.isEmpty()) {
            sb.appendLine(S.periodEmptyLog)
        } else {
            for (e in rows) {
                running += e.effectMinor
                val label = rowLabel(e, byIdAll, w, reversed)
                val notePart = e.description?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
                sb.appendLine("${StatementCsv.dateText(e.entryDate)} | $label | ${moveText(e.effectMinor, curShort, e.type == "REVERSAL")} | الرصيد: ${balanceText(side, running, curShort)}$notePart")
            }
        }
        sb.appendLine("────────────────────────")
        // Same two-line rule as the PDF, the Excel file and the CSV: one line when the customer holds nothing with the
        // shop, two when he does, and never a minus sign on either.
        for (line in app.qayyid.export.StatementTotals.bottom(running, walletAt(snap, partyId, side, currency, period), side))
            sb.appendLine(lineText(line, curShort))
        return StatementFile(
            named(StatementCsv.fileName(party.name, currency, today, reserve = periodReserve(period)).removeSuffix(".csv") + ".txt", period),
            sb.toString().toByteArray(Charsets.UTF_8),
        )
    }

    private fun csvCell(v: String): String =
        if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v

    fun csvCombined(snap: Snapshot, partyId: String, side: Side, currencies: List<String>, today: String, period: StatementPeriod.Period? = null): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val w = StatementCsv.wording(side)
        val lines = ArrayList<String>()
        lines += listOf("العملة", "التاريخ", "المرجع", "البيان", app.qayyid.export.Unsigned.DEBT_COLUMN, app.qayyid.export.Unsigned.PAYMENT_COLUMN, app.qayyid.export.Unsigned.BALANCE_COLUMN, app.qayyid.export.Unsigned.BALANCE_WORD_COLUMN, app.qayyid.export.Unsigned.CANCEL_COLUMN, "ملاحظة").joinToString(",") { csvCell(it) }
        var any = false
        for (cur in currencies) {
            val all = snap.entries.filter { it.partyId == partyId && it.side == side.name && it.currency == cur }
                .sortedWith(rowOrder)
            if (all.isEmpty()) continue
            any = true
            val rows = if (period == null) all else all.filter { StatementPeriod.contains(period, it.entryDate) }
            val opening = if (period == null) 0L else openingBefore(snap, partyId, side, cur, period)
            val reversed = reversedAsOf(all, period)
        val byIdAll = all.associateBy { it.id }
            var running = opening
            if (period != null) {
                lines += listOf(cur, StatementCsv.dateText(period.from), "", StatementCsv.OPENING_LABEL, "", "", StatementCsv.amount(app.qayyid.export.Unsigned.magnitude(running)), app.qayyid.export.Unsigned.rowWord(side, running).orEmpty(), "", "").joinToString(",") { csvCell(it) }
            }
            for (e in rows) {
                running += e.effectMinor
                val label = rowLabel(e, byIdAll, w, reversed)
                lines += listOf(cur, StatementCsv.dateText(e.entryDate), e.reference, label, if (e.type != "REVERSAL" && e.effectMinor >= 0L) StatementCsv.amount(e.effectMinor) else "", if (e.type != "REVERSAL" && e.effectMinor < 0L) StatementCsv.amount(app.qayyid.export.Unsigned.magnitude(e.effectMinor)) else "", StatementCsv.amount(app.qayyid.export.Unsigned.magnitude(running)), app.qayyid.export.Unsigned.rowWord(side, running).orEmpty(), if (e.type == "REVERSAL") StatementCsv.amount(app.qayyid.export.Unsigned.magnitude(e.effectMinor)) else "", StatementCsv.guarded(e.description.orEmpty())).joinToString(",") { csvCell(it) }
            }
            // The same decision the single-currency file makes: owed, and the wallet on its own line when there is one.
            for (line in app.qayyid.export.StatementTotals.bottom(running, walletAt(snap, partyId, side, cur, period), side, " (${S.currencyName(cur)})"))
                lines += listOf(cur, "", "", line.label, "", "", StatementCsv.amount(line.minor), line.word.orEmpty(), "", "").joinToString(",") { csvCell(it) }
        }
        if (!any) return null
        val text = "\uFEFF" + lines.joinToString("\r\n")
        return StatementFile(
            named(StatementCsv.fileName(party.name, "ALL", today, reserve = periodReserve(period)), period),
            text.toByteArray(Charsets.UTF_8),
        )
    }

    fun xlsxCombined(snap: Snapshot, partyId: String, side: Side, currencies: List<String>, today: String, period: StatementPeriod.Period? = null, personal: Boolean = false): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val w = StatementCsv.wording(side)
        val sections = currencies.mapNotNull { cur ->
            val all = snap.entries.filter { it.partyId == partyId && it.side == side.name && it.currency == cur }
                .sortedWith(rowOrder)
            if (all.isEmpty()) return@mapNotNull null
            val rows = if (period == null) all else all.filter { StatementPeriod.contains(period, it.entryDate) }
            val opening = if (period == null) 0L else openingBefore(snap, partyId, side, cur, period)
            val reversed = reversedAsOf(all, period)
        val byIdAll = all.associateBy { it.id }
            var running = opening
            val xr = rows.map { e ->
                running += e.effectMinor
                val label = rowLabel(e, byIdAll, w, reversed)
                app.qayyid.export.XlsxStatement.Row(e.entryDate, e.reference, label, e.effectMinor, running,
                    cancel = e.type == "REVERSAL", note = e.description?.trim().orEmpty())
            }
            app.qayyid.export.XlsxStatement.CurrencySection(cur, S.currencyName(cur), opening, xr, running,
                walletMinor = walletAt(snap, partyId, side, cur, period))
        }
        if (sections.isEmpty()) return null
        val bytes = app.qayyid.export.XlsxStatement.buildCombined(
            shopName = snap.business?.name,
            partyName = party.name,
            partyRole = partyWord(side, personal),
            createdDate = today,
            remainingLabel = app.qayyid.export.Unsigned.BALANCE_COLUMN,
            sections = sections,
            periodLine = period?.let { periodLine(it) },
            partyPhone = party.phone,
            debtLabel = w.debt,
            paymentLabel = w.payment, side = side,
            logoPng = StatementBranding.logoPng,
        )
        return StatementFile(
            named(StatementCsv.fileName(party.name, "ALL", today, reserve = periodReserve(period) + 1).removeSuffix(".csv") + ".xlsx", period),
            bytes,
        )
    }

    fun txtCombined(snap: Snapshot, partyId: String, side: Side, currencies: List<String>, today: String, period: StatementPeriod.Period? = null, personal: Boolean = false): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val w = StatementCsv.wording(side)
        val active = currencies.filter { cur -> snap.entries.any { it.partyId == partyId && it.side == side.name && it.currency == cur } }
        if (active.isEmpty()) return null
        val sb = StringBuilder()
        sb.appendLine("${S.statementCombinedTitle} — ${snap.business?.name ?: S.appName}")
        sb.appendLine("${partyWord(side, personal)}: ${party.name}${party.phone?.let { " ($it)" } ?: ""}")
        sb.appendLine("العملات: ${active.joinToString(" · ") { S.currencyName(it) }}")
        sb.appendLine("الفترة: ${period?.let { periodLine(it) } ?: "كامل السجل"}")
        sb.appendLine("التاريخ: " + StatementCsv.dateText(today))
        sb.appendLine("────────────────────────")
        val closings = ArrayList<Pair<String, Long>>()
        active.forEachIndexed { idx, cur ->
            if (idx > 0) sb.appendLine("────────────────────────")
            val all = snap.entries.filter { it.partyId == partyId && it.side == side.name && it.currency == cur }
                .sortedWith(rowOrder)
            val rows = if (period == null) all else all.filter { StatementPeriod.contains(period, it.entryDate) }
            val opening = if (period == null) 0L else openingBefore(snap, partyId, side, cur, period)
            val reversed = reversedAsOf(all, period)
        val byIdAll = all.associateBy { it.id }
            sb.appendLine("【 ${S.currencyName(cur)} 】")
            if (period != null) sb.appendLine("رصيد سابق: ${balanceText(side, opening, S.currencyShort(cur))}")
            var running = opening
            if (rows.isEmpty()) {
                sb.appendLine(S.periodEmptyLog)
            } else {
                for (e in rows) {
                    running += e.effectMinor
                    val label = rowLabel(e, byIdAll, w, reversed)
                    val notePart = e.description?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
                    sb.appendLine("${StatementCsv.dateText(e.entryDate)} | $label | ${moveText(e.effectMinor, S.currencyShort(cur), e.type == "REVERSAL")} | الرصيد: ${balanceText(side, running, S.currencyShort(cur))}$notePart")
                }
            }
            for (line in app.qayyid.export.StatementTotals.bottom(running, walletAt(snap, partyId, side, cur, period), side, " (${S.currencyName(cur)})"))
                sb.appendLine(lineText(line, S.currencyShort(cur)))
            closings += cur to running
        }
        sb.appendLine("────────────────────────")
        sb.appendLine("ملخص ${app.qayyid.export.Unsigned.BALANCE_COLUMN}:")
        for ((cur, v) in closings) {
            // One place decides the bottom block, so the summary says the same thing the section above it says.
            for (line in app.qayyid.export.StatementTotals.bottom(v, walletAt(snap, partyId, side, cur, period), side, " (${S.currencyName(cur)})"))
                sb.appendLine("• " + lineText(line, S.currencyShort(cur)))
        }
        return StatementFile(
            named(StatementCsv.fileName(party.name, "ALL", today, reserve = periodReserve(period)).removeSuffix(".csv") + ".txt", period),
            sb.toString().toByteArray(Charsets.UTF_8),
        )
    }
}
