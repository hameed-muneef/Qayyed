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
        return StatementFile(named(StatementCsv.fileName(party.name, currency, today), period),
            StatementCsv.exportAccount(ledger, account, period?.from, period?.to,
                walletMinor = walletAt(snap, partyId, side, currency, period)))
    }

    /** Excel (Pro): the same rows as the PDF, as real numbers. */
    /** Balance before [from] for one account, by the same rule the ledger and the CSV use. */
    fun openingBefore(snap: Snapshot, partyId: String, side: Side, currency: String, period: StatementPeriod.Period): Long =
        ledgerOf(snap).statement(AccountKey(partyId, side, currency), period.from, period.to).first

    /** The words of the period line: only the approved "من" and "إلى". */
    fun periodLine(period: StatementPeriod.Period) = S.periodFrom + " " + period.from + " " + S.periodTo + " " + period.to

    fun xlsx(snap: Snapshot, partyId: String, side: Side, currency: String, today: String, period: StatementPeriod.Period? = null): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val all = snap.entries.filter { it.partyId == partyId && it.side == side.name && it.currency == currency }.sortedWith(compareBy({ it.entryDate }, { it.id }))
        if (all.isEmpty()) return null
        val rows = if (period == null) all else all.filter { StatementPeriod.contains(period, it.entryDate) }
        val opening = if (period == null) 0L else openingBefore(snap, partyId, side, currency, period)
        val w = StatementCsv.wording(side)
        val reversed = reversedAsOf(all, period) // whole account, not just the period
        var running = opening
        val xr = rows.map { e ->
            running += e.effectMinor
            val label = when (e.type) { "DEBT" -> w.debt; "PAYMENT" -> w.payment; else -> "إلغاء قيد" } + if (e.type != "REVERSAL" && e.id in reversed) " - ملغى" else ""
            app.qayyid.export.XlsxStatement.Row(e.entryDate, e.reference, label, e.effectMinor, running)
        }
        val bytes = app.qayyid.export.XlsxStatement.build(
            snap.business?.name, party.name, if (side == Side.RECEIVABLE) "العميل" else "المورد", S.currencyName(currency), today, w.remaining, xr, running,
            openingMinor = opening, periodLine = period?.let { periodLine(it) },
            partyPhone = party.phone, debtLabel = w.debt, paymentLabel = w.payment, logoPng = StatementBranding.logoPng,
            walletMinor = walletAt(snap, partyId, side, currency, period),
        )
        return StatementFile(named(StatementCsv.fileName(party.name, currency, today).removeSuffix(".csv") + ".xlsx", period), bytes)
    }

    fun txt(snap: Snapshot, partyId: String, side: Side, currency: String, today: String, period: StatementPeriod.Period? = null): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val all = snap.entries.filter { it.partyId == partyId && it.side == side.name && it.currency == currency }.sortedWith(compareBy({ it.entryDate }, { it.id }))
        if (all.isEmpty()) return null
        val rows = if (period == null) all else all.filter { StatementPeriod.contains(period, it.entryDate) }
        val opening = if (period == null) 0L else openingBefore(snap, partyId, side, currency, period)
        val w = StatementCsv.wording(side)
        val reversed = reversedAsOf(all, period)
        val curName = S.currencyName(currency)
        val curShort = S.currencyShort(currency)
        fun fmt(minor: Long, signed: Boolean = false): String {
            val neg = minor < 0L
            val a = kotlin.math.abs(minor)
            val whole = (a / 100L).toString().reversed().chunked(3).joinToString(",").reversed()
            val rem = (a % 100L).toInt()
            val num = if (rem == 0) whole else "$whole.${rem.toString().padStart(2, '0')}"
            val sign = when {
                neg -> "-"
                signed -> "+"
                else -> ""
            }
            return "$sign$num $curShort"
        }
        val sb = StringBuilder()
        sb.appendLine("كشف حساب — ${snap.business?.name ?: S.appName}")
        sb.appendLine("${if (side == Side.RECEIVABLE) "العميل" else "المورد"}: ${party.name}${party.phone?.let { " ($it)" } ?: ""}")
        sb.appendLine("العملة: $curName")
        sb.appendLine("الفترة: ${period?.let { periodLine(it) } ?: "كامل السجل"}")
        sb.appendLine("التاريخ: $today")
        sb.appendLine("────────────────────────")
        if (period != null) {
            sb.appendLine("رصيد سابق: ${fmt(opening)}")
        }
        var running = opening
        if (rows.isEmpty()) {
            sb.appendLine(S.periodEmptyLog)
        } else {
            for (e in rows) {
                running += e.effectMinor
                val label = when (e.type) { "DEBT" -> w.debt; "PAYMENT" -> w.payment; else -> "إلغاء قيد" } + if (e.type != "REVERSAL" && e.id in reversed) " - ملغى" else ""
                val notePart = e.description?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
                sb.appendLine("${e.entryDate} | $label | ${fmt(e.effectMinor, true)} | الرصيد: ${fmt(running)}$notePart")
            }
        }
        sb.appendLine("────────────────────────")
        // Same two-line rule as the PDF, the Excel file and the CSV: one line when the customer holds nothing with the
        // shop, two when he does, and never a minus sign on either.
        for (line in app.qayyid.export.StatementTotals.bottom(w.remaining, running, walletAt(snap, partyId, side, currency, period)))
            sb.appendLine("${line.label}: ${fmt(line.minor)}")
        return StatementFile(
            named(StatementCsv.fileName(party.name, currency, today).removeSuffix(".csv") + ".txt", period),
            sb.toString().toByteArray(Charsets.UTF_8),
        )
    }

    private fun csvCell(v: String): String =
        if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v

    fun csvCombined(snap: Snapshot, partyId: String, side: Side, currencies: List<String>, today: String, period: StatementPeriod.Period? = null): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val w = StatementCsv.wording(side)
        val lines = ArrayList<String>()
        lines += listOf("العملة", "التاريخ", "المرجع", "البيان", "المبلغ", "الرصيد", "ملاحظة").joinToString(",") { csvCell(it) }
        var any = false
        for (cur in currencies) {
            val all = snap.entries.filter { it.partyId == partyId && it.side == side.name && it.currency == cur }
                .sortedWith(compareBy({ it.entryDate }, { it.id }))
            if (all.isEmpty()) continue
            any = true
            val rows = if (period == null) all else all.filter { StatementPeriod.contains(period, it.entryDate) }
            val opening = if (period == null) 0L else openingBefore(snap, partyId, side, cur, period)
            val reversed = reversedAsOf(all, period)
            var running = opening
            if (period != null) {
                lines += listOf(cur, "", "", StatementCsv.OPENING_LABEL, "", StatementCsv.amount(running), "").joinToString(",") { csvCell(it) }
            }
            for (e in rows) {
                running += e.effectMinor
                val label = when (e.type) { "DEBT" -> w.debt; "PAYMENT" -> w.payment; else -> "إلغاء قيد" } + if (e.type != "REVERSAL" && e.id in reversed) " - ملغى" else ""
                lines += listOf(cur, e.entryDate, e.reference, label, StatementCsv.amount(e.effectMinor), StatementCsv.amount(running), StatementCsv.guarded(e.description.orEmpty())).joinToString(",") { csvCell(it) }
            }
            // The same decision the single-currency file makes: owed, and the wallet on its own line when there is one.
            for (line in app.qayyid.export.StatementTotals.bottom("${w.remaining} (${S.currencyName(cur)})", running,
                    walletAt(snap, partyId, side, cur, period)))
                lines += listOf(cur, "", "", line.label, "", StatementCsv.amount(line.minor), "").joinToString(",") { csvCell(it) }
        }
        if (!any) return null
        val text = "\uFEFF" + lines.joinToString("\r\n")
        return StatementFile(
            named(StatementCsv.fileName(party.name, "ALL", today), period),
            text.toByteArray(Charsets.UTF_8),
        )
    }

    fun xlsxCombined(snap: Snapshot, partyId: String, side: Side, currencies: List<String>, today: String, period: StatementPeriod.Period? = null): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val w = StatementCsv.wording(side)
        val sections = currencies.mapNotNull { cur ->
            val all = snap.entries.filter { it.partyId == partyId && it.side == side.name && it.currency == cur }
                .sortedWith(compareBy({ it.entryDate }, { it.id }))
            if (all.isEmpty()) return@mapNotNull null
            val rows = if (period == null) all else all.filter { StatementPeriod.contains(period, it.entryDate) }
            val opening = if (period == null) 0L else openingBefore(snap, partyId, side, cur, period)
            val reversed = reversedAsOf(all, period)
            var running = opening
            val xr = rows.map { e ->
                running += e.effectMinor
                val label = when (e.type) { "DEBT" -> w.debt; "PAYMENT" -> w.payment; else -> "إلغاء قيد" } + if (e.type != "REVERSAL" && e.id in reversed) " - ملغى" else ""
                app.qayyid.export.XlsxStatement.Row(e.entryDate, e.reference, label, e.effectMinor, running)
            }
            app.qayyid.export.XlsxStatement.CurrencySection(cur, S.currencyName(cur), opening, xr, running,
                walletMinor = walletAt(snap, partyId, side, cur, period))
        }
        if (sections.isEmpty()) return null
        val bytes = app.qayyid.export.XlsxStatement.buildCombined(
            shopName = snap.business?.name,
            partyName = party.name,
            partyRole = if (side == Side.RECEIVABLE) "العميل" else "المورد",
            createdDate = today,
            remainingLabel = w.remaining,
            sections = sections,
            periodLine = period?.let { periodLine(it) },
            partyPhone = party.phone,
            debtLabel = w.debt,
            paymentLabel = w.payment,
        )
        return StatementFile(
            named(StatementCsv.fileName(party.name, "ALL", today).removeSuffix(".csv") + ".xlsx", period),
            bytes,
        )
    }

    fun txtCombined(snap: Snapshot, partyId: String, side: Side, currencies: List<String>, today: String, period: StatementPeriod.Period? = null): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val w = StatementCsv.wording(side)
        fun fmt(minor: Long, cur: String, signed: Boolean = false): String {
            val neg = minor < 0L
            val a = kotlin.math.abs(minor)
            val whole = (a / 100L).toString().reversed().chunked(3).joinToString(",").reversed()
            val rem = (a % 100L).toInt()
            val num = if (rem == 0) whole else "$whole.${rem.toString().padStart(2, '0')}"
            val sign = when { neg -> "-"; signed -> "+"; else -> "" }
            return "$sign$num ${S.currencyShort(cur)}"
        }
        val active = currencies.filter { cur -> snap.entries.any { it.partyId == partyId && it.side == side.name && it.currency == cur } }
        if (active.isEmpty()) return null
        val sb = StringBuilder()
        sb.appendLine("${S.statementCombinedTitle} — ${snap.business?.name ?: S.appName}")
        sb.appendLine("${if (side == Side.RECEIVABLE) "العميل" else "المورد"}: ${party.name}${party.phone?.let { " ($it)" } ?: ""}")
        sb.appendLine("العملات: ${active.joinToString(" · ") { S.currencyName(it) }}")
        sb.appendLine("الفترة: ${period?.let { periodLine(it) } ?: "كامل السجل"}")
        sb.appendLine("التاريخ: $today")
        sb.appendLine("────────────────────────")
        val closings = ArrayList<Pair<String, Long>>()
        active.forEachIndexed { idx, cur ->
            if (idx > 0) sb.appendLine("────────────────────────")
            val all = snap.entries.filter { it.partyId == partyId && it.side == side.name && it.currency == cur }
                .sortedWith(compareBy({ it.entryDate }, { it.id }))
            val rows = if (period == null) all else all.filter { StatementPeriod.contains(period, it.entryDate) }
            val opening = if (period == null) 0L else openingBefore(snap, partyId, side, cur, period)
            val reversed = reversedAsOf(all, period)
            sb.appendLine("【 ${S.currencyName(cur)} 】")
            if (period != null) sb.appendLine("رصيد سابق: ${fmt(opening, cur)}")
            var running = opening
            if (rows.isEmpty()) {
                sb.appendLine(S.periodEmptyLog)
            } else {
                for (e in rows) {
                    running += e.effectMinor
                    val label = when (e.type) { "DEBT" -> w.debt; "PAYMENT" -> w.payment; else -> "إلغاء قيد" } + if (e.type != "REVERSAL" && e.id in reversed) " - ملغى" else ""
                    val notePart = e.description?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
                    sb.appendLine("${e.entryDate} | $label | ${fmt(e.effectMinor, cur, true)} | الرصيد: ${fmt(running, cur)}$notePart")
                }
            }
            for (line in app.qayyid.export.StatementTotals.bottom("${w.remaining} (${S.currencyName(cur)})", running,
                    walletAt(snap, partyId, side, cur, period)))
                sb.appendLine("${line.label}: ${fmt(line.minor, cur)}")
            closings += cur to running
        }
        sb.appendLine("────────────────────────")
        sb.appendLine("ملخص ${w.remaining}:")
        for ((cur, v) in closings) {
            // One place decides the bottom block, so the summary says the same thing the section above it says.
            for (line in app.qayyid.export.StatementTotals.bottom("${w.remaining} (${S.currencyName(cur)})", v,
                    walletAt(snap, partyId, side, cur, period)))
                sb.appendLine("• ${line.label}: ${fmt(line.minor, cur)}")
        }
        return StatementFile(
            named(StatementCsv.fileName(party.name, "ALL", today).removeSuffix(".csv") + ".txt", period),
            sb.toString().toByteArray(Charsets.UTF_8),
        )
    }
}
