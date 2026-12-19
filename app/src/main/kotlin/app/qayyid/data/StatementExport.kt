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
                // The written time and the reference travel with the row so the CSV writer can order one day's rows the way
                // the screen does (BookOrder) instead of the order the rows were handed over.
                createdAt = it.createdAt, reference = it.reference,
                reversesId = it.reversesEntryId, correctionOfId = it.correctionOfId,
            )
        },
    )

    /**
     * The wallet balance at the end of a statement, by the same rule the profile shows, read on the side the statement
     * reports: a customer's prepaid money on the receivable side, a supplier's on the payable one. It used to answer 0 for
     * every supplier, so money a supplier had paid in - which the deposit path now writes on his own side - showed as a zero
     * in the very field that is meant to account for it. A period statement asks for the balance on its last day, so a
     * deposit made afterwards stays out of it.
     */
    fun walletAt(snap: Snapshot, partyId: String, side: Side, currency: String, period: StatementPeriod.Period?): Long =
        snap.wallet(partyId, side, currency, period?.to).total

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
    fun plain(minor: Long, currency: String): String =
        app.qayyid.domain.amountText(app.qayyid.export.Unsigned.magnitude(minor), app.qayyid.domain.Currencies.exponent(currency)) + " " + S.currencyShort(currency)

    /**
     * A balance by word and amount, never by sign: "دين عنده 30,000 ر.ي" for a customer, "دين للمورد 30,000 ر.ي" for a
     * supplier, and the personal book's own pair for its rows.
     */
    fun balanceText(side: Side, minor: Long, currency: String, personal: Boolean = false): String =
        words(personal).rowWord(side, minor)?.let { "$it ${plain(minor, currency)}" } ?: plain(0L, currency)

    /**
     * A movement as a sentence: "دين 120,000 ر.ي" or "دفعة 70,000 ر.ي".
     *
     * The word here is the ACT ([Unsigned.PAYMENT_WORD]), not the column header ([Unsigned.PAYMENT_COLUMN]): this is a line of text that
     * names what the movement was, and «ما تم دفعه 70,000» is a clause where a noun belongs (19 Dec 2026). It was the third place the
     * column rename leaked into a sentence; the comment above it already said «دفعة» while the code said otherwise.
     */
    fun moveText(effectMinor: Long, currency: String, cancel: Boolean = false): String =
        (if (cancel) app.qayyid.export.Unsigned.CANCEL_COLUMN
         else if (effectMinor >= 0L) app.qayyid.export.Unsigned.DEBT_COLUMN else app.qayyid.export.Unsigned.PAYMENT_WORD) + " " + plain(effectMinor, currency)

    private fun lineText(line: app.qayyid.export.StatementTotals.Line, currency: String) =
        line.label + ": " + (line.word?.let { "$it " } ?: "") + plain(line.minor, currency)

    /**
     * The party's word on a statement. The business book names the person a customer or a supplier; the personal book names
     * the debt instead, so a statement sent to family reads like the rest of that book. Business output does not change.
     */
    fun partyWord(side: Side, netMinor: Long, personal: Boolean): String {
        // The word follows the MONEY, not the side it is filed under. A supplier the shop has overpaid is a man who owes the
        // shop, and a page whose header called him «المورد» while its closing line said «باقي لي عنده» said two different
        // things about one account. [netMinor] is the closing figure of the currency the document is about; the multi-currency
        // and converted documents pass 0 because they have no single direction to follow, and keep the word of their side.
        val partyOwes = if (side == Side.RECEIVABLE) netMinor > 0L else netMinor < 0L
        val shopOwes = if (side == Side.RECEIVABLE) netMinor < 0L else netMinor > 0L
        return when {
            personal && partyOwes -> app.qayyid.P.partyDebtor
            personal && shopOwes -> app.qayyid.P.partyCreditor
            !personal && partyOwes -> "العميل"
            !personal && shopOwes -> "المورد"
            // A settled account stands neither way: it keeps the word of the side it is filed under.
            personal -> if (side == Side.RECEIVABLE) app.qayyid.P.partyDebtor else app.qayyid.P.partyCreditor
            else -> if (side == Side.RECEIVABLE) "العميل" else "المورد"
        }
    }

    /**
     * The vocabulary of the book a statement belongs to. The business book passes the words this module always used; the
     * personal book passes its own pair, so no exporter has to know which book it is drawing and none of them can drift.
     */
    fun words(personal: Boolean): app.qayyid.export.StatementWords =
        if (personal) PersonalWords else app.qayyid.export.Unsigned

    /**
     * The three words a statement's rows and bottom block are labelled with, in the book's own vocabulary. Every writer here
     * and the PDF page ask this, so a personal statement cannot label a row with the business book's verbs while its closing
     * line is in the personal pair.
     */
    fun wordingFor(side: Side, personal: Boolean): app.qayyid.export.StatementCsv.Wording {
        val w = words(personal)
        return app.qayyid.export.StatementCsv.Wording(w.debtLabel(side), w.paymentLabel(side), w.summaryLabel(side, 0L))
    }

    /** The word under the closing figure, in the book's own words. Null at zero. */
    fun balanceWord(side: Side, minor: Long, personal: Boolean): String? = words(personal).balanceWord(side, minor)

    /** The label of the closing line, in the book's own words. */
    fun summaryLabel(side: Side, minor: Long, personal: Boolean): String = words(personal).summaryLabel(side, minor)

    fun csv(snap: Snapshot, partyId: String, side: Side, currency: String, today: String, period: StatementPeriod.Period? = null, personal: Boolean = false): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val ledger = ledgerOf(snap)
        val account = AccountKey(partyId, side, currency)
        if (account !in ledger.accounts()) return null
        return StatementFile(named(StatementCsv.fileName(party.name, currency, today, reserve = periodReserve(period)), period),
            StatementCsv.exportAccount(ledger, account, period?.from, period?.to,
                walletMinor = walletAt(snap, partyId, side, currency, period), notes = notesOf(snap.entries),
                words = words(personal)))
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
        val w = wordingFor(side, personal)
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
            snap.business?.name, party.name, partyWord(side, running, personal), S.currencyName(currency), currency, today, app.qayyid.export.Unsigned.ROW_BALANCE_COLUMN, xr, running,
            openingMinor = opening, periodLine = period?.let { periodLine(it) },
            partyPhone = party.phone, debtLabel = w.debt, paymentLabel = w.payment, logoPng = StatementBranding.logoPng,
            walletMinor = walletAt(snap, partyId, side, currency, period), side = side, words = words(personal),
        )
        return StatementFile(named(StatementCsv.fileName(party.name, currency, today, reserve = periodReserve(period) + 1).removeSuffix(".csv") + ".xlsx", period), bytes)
    }

    fun txt(snap: Snapshot, partyId: String, side: Side, currency: String, today: String, period: StatementPeriod.Period? = null, personal: Boolean = false): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val all = snap.entries.filter { it.partyId == partyId && it.side == side.name && it.currency == currency }.sortedWith(rowOrder)
        if (all.isEmpty()) return null
        val rows = if (period == null) all else all.filter { StatementPeriod.contains(period, it.entryDate) }
        val opening = if (period == null) 0L else openingBefore(snap, partyId, side, currency, period)
        val w = wordingFor(side, personal)
        val reversed = reversedAsOf(all, period)
        val byIdAll = all.associateBy { it.id }
        val curName = S.currencyName(currency)
        // The closing figure, known before the header is written: the party's word on the page follows it.
        val net = opening + rows.sumOf { it.effectMinor }
        val sb = StringBuilder()
        sb.appendLine("كشف حساب — ${snap.business?.name ?: S.appName}")
        sb.appendLine("${partyWord(side, net, personal)}: ${party.name}${party.phone?.let { " ($it)" } ?: ""}")
        sb.appendLine("العملة: $curName")
        sb.appendLine("الفترة: ${period?.let { periodLine(it) } ?: "كامل السجل"}")
        sb.appendLine("التاريخ: " + StatementCsv.dateText(today))
        sb.appendLine("────────────────────────")
        if (period != null) {
            sb.appendLine("رصيد سابق: ${balanceText(side, opening, currency, personal)}")
        }
        var running = opening
        if (rows.isEmpty()) {
            sb.appendLine(S.periodEmptyLog)
        } else {
            for (e in rows) {
                running += e.effectMinor
                val label = rowLabel(e, byIdAll, w, reversed)
                val notePart = e.description?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
                sb.appendLine("${StatementCsv.dateText(e.entryDate)} | $label | ${moveText(e.effectMinor, currency, e.type == "REVERSAL")} | الرصيد: ${balanceText(side, running, currency, personal)}$notePart")
            }
        }
        sb.appendLine("────────────────────────")
        // Same two-line rule as the PDF, the Excel file and the CSV: one line when the customer holds nothing with the
        // shop, two when he does, and never a minus sign on either.
        for (line in app.qayyid.export.StatementTotals.bottom(running, walletAt(snap, partyId, side, currency, period), side, words = words(personal)))
            sb.appendLine(lineText(line, currency))
        return StatementFile(
            named(StatementCsv.fileName(party.name, currency, today, reserve = periodReserve(period)).removeSuffix(".csv") + ".txt", period),
            sb.toString().toByteArray(Charsets.UTF_8),
        )
    }

    private fun csvCell(v: String): String =
        if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v

    fun csvCombined(snap: Snapshot, partyId: String, side: Side, currencies: List<String>, today: String, period: StatementPeriod.Period? = null, personal: Boolean = false): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val w = wordingFor(side, personal)
        val lines = ArrayList<String>()
        lines += listOf("العملة", "التاريخ", "المرجع", "البيان", app.qayyid.export.Unsigned.DEBT_COLUMN, app.qayyid.export.Unsigned.PAYMENT_COLUMN, app.qayyid.export.Unsigned.ROW_BALANCE_COLUMN, app.qayyid.export.Unsigned.BALANCE_WORD_COLUMN, app.qayyid.export.Unsigned.CANCEL_COLUMN, "ملاحظة").joinToString(",") { csvCell(it) }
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
                lines += listOf(cur, StatementCsv.dateText(period.from), "", StatementCsv.OPENING_LABEL, "", "", StatementCsv.amount(app.qayyid.export.Unsigned.magnitude(running), cur), words(personal).rowWord(side, running).orEmpty(), "", "").joinToString(",") { csvCell(it) }
            }
            for (e in rows) {
                running += e.effectMinor
                val label = rowLabel(e, byIdAll, w, reversed)
                lines += listOf(cur, StatementCsv.dateText(e.entryDate), e.reference, label, if (e.type != "REVERSAL" && e.effectMinor >= 0L) StatementCsv.amount(e.effectMinor, cur) else "", if (e.type != "REVERSAL" && e.effectMinor < 0L) StatementCsv.amount(app.qayyid.export.Unsigned.magnitude(e.effectMinor), cur) else "", StatementCsv.amount(app.qayyid.export.Unsigned.magnitude(running), cur), words(personal).rowWord(side, running).orEmpty(), if (e.type == "REVERSAL") StatementCsv.amount(app.qayyid.export.Unsigned.magnitude(e.effectMinor), cur) else "", StatementCsv.guarded(e.description.orEmpty())).joinToString(",") { csvCell(it) }
            }
            // The same decision the single-currency file makes: owed, and the wallet on its own line when there is one.
            for (line in app.qayyid.export.StatementTotals.bottom(running, walletAt(snap, partyId, side, cur, period), side, " (${S.currencyName(cur)})", words = words(personal)))
                lines += listOf(cur, "", "", line.label, "", "", StatementCsv.amount(line.minor, cur), line.word.orEmpty(), "", "").joinToString(",") { csvCell(it) }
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
        val w = wordingFor(side, personal)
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
            partyRole = partyWord(side, 0L, personal),
            createdDate = today,
            remainingLabel = app.qayyid.export.Unsigned.REMAINING,
            sections = sections,
            periodLine = period?.let { periodLine(it) },
            partyPhone = party.phone,
            debtLabel = w.debt,
            paymentLabel = w.payment, side = side, words = words(personal),
            logoPng = StatementBranding.logoPng,
        )
        return StatementFile(
            named(StatementCsv.fileName(party.name, "ALL", today, reserve = periodReserve(period) + 1).removeSuffix(".csv") + ".xlsx", period),
            bytes,
        )
    }

    fun txtCombined(snap: Snapshot, partyId: String, side: Side, currencies: List<String>, today: String, period: StatementPeriod.Period? = null, personal: Boolean = false): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val w = wordingFor(side, personal)
        val active = currencies.filter { cur -> snap.entries.any { it.partyId == partyId && it.side == side.name && it.currency == cur } }
        if (active.isEmpty()) return null
        val sb = StringBuilder()
        sb.appendLine("${S.statementCombinedTitle} — ${snap.business?.name ?: S.appName}")
        sb.appendLine("${partyWord(side, 0L, personal)}: ${party.name}${party.phone?.let { " ($it)" } ?: ""}")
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
            if (period != null) sb.appendLine("رصيد سابق: ${balanceText(side, opening, cur, personal)}")
            var running = opening
            if (rows.isEmpty()) {
                sb.appendLine(S.periodEmptyLog)
            } else {
                for (e in rows) {
                    running += e.effectMinor
                    val label = rowLabel(e, byIdAll, w, reversed)
                    val notePart = e.description?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
                    sb.appendLine("${StatementCsv.dateText(e.entryDate)} | $label | ${moveText(e.effectMinor, cur, e.type == "REVERSAL")} | الرصيد: ${balanceText(side, running, cur, personal)}$notePart")
                }
            }
            for (line in app.qayyid.export.StatementTotals.bottom(running, walletAt(snap, partyId, side, cur, period), side, " (${S.currencyName(cur)})", words = words(personal)))
                sb.appendLine(lineText(line, cur))
            closings += cur to running
        }
        sb.appendLine("────────────────────────")
        sb.appendLine("ملخص ${app.qayyid.export.Unsigned.REMAINING}:")
        for ((cur, v) in closings) {
            // One place decides the bottom block, so the summary says the same thing the section above it says.
            for (line in app.qayyid.export.StatementTotals.bottom(v, walletAt(snap, partyId, side, cur, period), side, " (${S.currencyName(cur)})", words = words(personal)))
                sb.appendLine("• " + lineText(line, cur))
        }
        return StatementFile(
            named(StatementCsv.fileName(party.name, "ALL", today, reserve = periodReserve(period)).removeSuffix(".csv") + ".txt", period),
            sb.toString().toByteArray(Charsets.UTF_8),
        )
    }

    /**
     * The four words the one-currency document adds, each held once in [S]: a change there reaches every format.
     */
    private fun convertedLabels() = app.qayyid.export.StatementConverted.Labels(
        realTitle = S.statementRealCurrencies,
        estimateTitle = S.statementEstimateOneCurrency,
        ratesOn = S.statementRatesOn,
        noRate = S.oneCurrencyMissing,
        partial = S.noRateTail,
    )

    /**
     * One currency's slice of a statement, in that currency, as the one-currency document needs it: its own opening and
     * closing figures, its rows, and the wallet the customer holds in it. Nothing is converted here.
     */
    fun convertedSections(
        snap: Snapshot, partyId: String, side: Side, currencies: List<String>, period: StatementPeriod.Period?,
        personal: Boolean = false,
    ): List<app.qayyid.export.StatementConverted.Section> {
        val w = wordingFor(side, personal)
        return currencies.mapNotNull { cur ->
            val all = snap.entries.filter { it.partyId == partyId && it.side == side.name && it.currency == cur }.sortedWith(rowOrder)
            if (all.isEmpty()) return@mapNotNull null
            val rows = if (period == null) all else all.filter { StatementPeriod.contains(period, it.entryDate) }
            val opening = if (period == null) 0L else openingBefore(snap, partyId, side, cur, period)
            val reversed = reversedAsOf(all, period)
            val byIdAll = all.associateBy { it.id }
            var running = opening
            val xr = rows.map { e ->
                running += e.effectMinor
                app.qayyid.export.XlsxStatement.Row(e.entryDate, e.reference, rowLabel(e, byIdAll, w, reversed), e.effectMinor, running,
                    cancel = e.type == "REVERSAL", note = e.description?.trim().orEmpty())
            }
            app.qayyid.export.StatementConverted.Section(
                currencyCode = cur, currencyName = S.currencyName(cur), openingMinor = opening, rows = xr, closingMinor = running,
                walletMinor = walletAt(snap, partyId, side, cur, period), openingDate = period?.from,
            )
        }
    }

    /**
     * The one-currency document for one party and side: the real currencies, then the same rows in [base], converted with
     * the rates the person typed for this session and nothing else. Null when the party has no rows at all.
     */
    fun convertedDocument(
        snap: Snapshot, partyId: String, side: Side, currencies: List<String>, base: String,
        rates: Map<String, Long>, today: String, period: StatementPeriod.Period?, personal: Boolean = false,
    ): app.qayyid.export.StatementConverted.Doc? {
        val sections = convertedSections(snap, partyId, side, currencies, period, personal)
        if (sections.isEmpty()) return null
        val w = wordingFor(side, personal)
        return app.qayyid.export.StatementConverted.document(sections, base, rates, today, convertedLabels(), side, w.debt, w.payment, words(personal))
    }

    /** The one-currency document as CSV: both tables, then the currencies with no rate, then the rates and their date. */
    fun csvOneCurrency(
        snap: Snapshot, partyId: String, side: Side, currencies: List<String>, base: String,
        rates: Map<String, Long>, today: String, period: StatementPeriod.Period? = null, personal: Boolean = false,
    ): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val doc = convertedDocument(snap, partyId, side, currencies, base, rates, today, period, personal) ?: return null
        return StatementFile(
            named(StatementCsv.fileName(party.name, base, today, reserve = periodReserve(period)), period),
            app.qayyid.export.StatementConverted.csv(doc, words(personal)),
        )
    }

    /** The one-currency document as Excel: the same two tables, with the column totals as real SUM formulas. */
    fun xlsxOneCurrency(
        snap: Snapshot, partyId: String, side: Side, currencies: List<String>, base: String,
        rates: Map<String, Long>, today: String, period: StatementPeriod.Period? = null, personal: Boolean = false,
    ): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val doc = convertedDocument(snap, partyId, side, currencies, base, rates, today, period, personal) ?: return null
        val bytes = app.qayyid.export.XlsxStatement.buildConverted(
            shopName = snap.business?.name, partyName = party.name, partyRole = partyWord(side, 0L, personal),
            createdDate = today, doc = doc, periodLine = period?.let { periodLine(it) }, partyPhone = party.phone,
            logoPng = StatementBranding.logoPng, words = words(personal),
        )
        return StatementFile(
            named(StatementCsv.fileName(party.name, base, today, reserve = periodReserve(period) + 1).removeSuffix(".csv") + ".xlsx", period),
            bytes,
        )
    }

    /** The one-currency document as plain text: the same two tables and the same closing lines as the other formats. */
    fun txtOneCurrency(
        snap: Snapshot, partyId: String, side: Side, currencies: List<String>, base: String,
        rates: Map<String, Long>, today: String, period: StatementPeriod.Period? = null, personal: Boolean = false,
    ): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val doc = convertedDocument(snap, partyId, side, currencies, base, rates, today, period, personal) ?: return null
        val short = base
        val sb = StringBuilder()
        sb.appendLine("كشف حساب — ${snap.business?.name ?: S.appName}")
        sb.appendLine("${partyWord(side, 0L, personal)}: ${party.name}${party.phone?.let { " ($it)" } ?: ""}")
        sb.appendLine("العملة: " + doc.baseName)
        sb.appendLine("الفترة: ${period?.let { periodLine(it) } ?: "كامل السجل"}")
        sb.appendLine("التاريخ: " + StatementCsv.dateText(today))
        sb.appendLine("────────────────────────")
        sb.appendLine(doc.labels.realTitle)
        for (r in doc.real) sb.appendLine("• ${r.currencyName} | ${r.label} | " + plain(r.minor, r.currencyCode))
        sb.appendLine("────────────────────────")
        sb.appendLine(doc.labels.estimateTitle)
        for (t in app.qayyid.export.StatementConverted.table(doc, words(personal))) {
            val debt = t.debtMinor; val pay = t.paymentMinor; val cancel = t.cancelMinor; val balance = t.balanceMinor
            val move = when {
                debt != null -> doc.debtLabel + " " + plain(debt, short)
                pay != null -> doc.paymentLabel + " " + plain(pay, short)
                cancel != null -> app.qayyid.export.Unsigned.CANCEL_COLUMN + " " + plain(cancel, short)
                else -> ""
            }
            val word = t.word?.let { "$it " } ?: ""
            val bal = balance?.let { word + plain(it, short) } ?: ""
            sb.appendLine(listOf(t.date, t.label, move, bal).filter { it.isNotEmpty() }.joinToString(" | "))
        }
        for (u in doc.unconverted) sb.appendLine(doc.noRateLine(u))
        sb.appendLine("────────────────────────")
        sb.appendLine(doc.ratesLine())
        for (r in doc.ratesUsed) sb.appendLine(doc.rateLine(r))
        return StatementFile(
            named(StatementCsv.fileName(party.name, base, today, reserve = periodReserve(period)).removeSuffix(".csv") + ".txt", period),
            sb.toString().toByteArray(Charsets.UTF_8),
        )
    }

}
