package app.qayyid.export

import app.qayyid.domain.FxEstimate
import app.qayyid.domain.Side

/**
 * The one-currency statement: two tables in one document, and the rates at the end.
 *
 * Table one ([Labels.realTitle]) is the book as it stands: one line per currency, in that currency, and no line that adds
 * two currencies together. A total across currencies needs a rate, so it belongs to the estimate, never here.
 *
 * Table two ([Labels.estimateTitle]) is the same rows in the display currency, and it is an estimate by construction.
 * Every figure in it is converted row by row, and the running balance and the totals below it are sums of the converted
 * cells printed beside them, so a reader who adds the column up reaches the figure the document states. Converting the
 * total instead would put a number on the page that the rows above it do not add up to.
 *
 * A currency with no rate typed is never converted and never counted as zero: it keeps its real line in table one, it is
 * named in the estimate's own place ([Labels.noRate]), and it is left out of the converted total rather than added to it
 * as a zero. Nothing here reads a stored rate: [rates] is what the person typed for this session, and nothing is written
 * back anywhere.
 *
 * Every format reads the same [table], so the page, the sheet and the file cannot disagree about a row, a total, or which
 * currency was left out.
 */
object StatementConverted {

    /**
     * One currency's slice of the statement, as the book holds it. [closingMinor] is that currency's own closing figure
     * (its opening plus the effects of [rows]); the converted table recomputes its own running balance from the converted
     * rows and never converts a closing figure.
     */
    class Section(
        val currencyCode: String,
        val currencyName: String,
        val openingMinor: Long,
        val rows: List<XlsxStatement.Row>,
        val closingMinor: Long,
        /** The customer's wallet balance in this currency at the end of the statement. Zero when he holds nothing. */
        val walletMinor: Long = 0L,
        /** ISO date the opening line carries, when the statement covers a period. Null: no opening line is printed. */
        val openingDate: String? = null,
    )

    /**
     * The four strings this document needs that the app did not already have. They are passed in so this module keeps no
     * copy of the owner's wording: the app holds each one in one place, and a change there reaches every format.
     */
    class Labels(
        val realTitle: String,
        val estimateTitle: String,
        val ratesOn: String,
        val noRate: String,
        /**
         * The words that say the total below table two is not the whole account, because a currency was left out for want of a
         * rate. The app's own sentence, passed in like the other four, so this module keeps no copy of the owner's wording.
         */
        val partial: String,
    )

    /**
     * A line of table one: one currency's own figure, in its own currency, and the label that says what the figure is
     * ("what is still owed", or the wallet the customer holds). No line of this table adds two currencies together.
     */
    class RealLine(val currencyCode: String, val currencyName: String, val label: String, val minor: Long)

    /** A currency the person typed no rate for: it is named in the document and never converted. */
    class Unconverted(val currencyCode: String, val currencyName: String)

    /** A rate the document used, so a reader can reproduce every figure in table two from table one. */
    class RateUsed(val currencyCode: String, val currencyName: String, val scaled: Long)

    /**
     * The document, computed once. [rows] are the converted rows in date order, each carrying its own converted running
     * balance; [closingMinor] is the balance after the last of them, so it is the sum of the printed cells by
     * construction. [bottom] is the closing block of table two, from [StatementTotals], the same object the per-currency
     * statement prints.
     */
    class Doc(
        val base: String,
        val baseName: String,
        val side: Side,
        val real: List<RealLine>,
        val rows: List<XlsxStatement.Row>,
        val openingMinor: Long,
        val openingDate: String?,
        val closingMinor: Long,
        val walletMinor: Long,
        val bottom: List<StatementTotals.Line>,
        val ratesUsed: List<RateUsed>,
        val rateDate: String,
        val unconverted: List<Unconverted>,
        val debtLabel: String,
        val paymentLabel: String,
        val labels: Labels,
    ) {
        /** The line that closes the document: the rates the figures were computed from, and the day they were typed. */
        fun ratesLine(): String = labels.ratesOn + " " + rateDate

        /** "1 دولار أمريكي = 530 ريال يمني": the shape of [app.qayyid.S.rateLabel] with its blank filled in. */
        fun rateLine(r: RateUsed): String = "1 " + r.currencyName + " = " + rateText(r.scaled) + " " + baseName

        /** The currency the estimate could not convert, named, so the reader is never left to notice it by its absence. */
        fun noRateLine(u: Unconverted): String = labels.noRate + " " + u.currencyName
    }

    /** A rate as the person reads it: "530", "0.0001". The same shape the rate field shows after it is typed. */
    fun rateText(scaled: Long): String {
        val whole = scaled / FxEstimate.SCALE
        val frac = (scaled % FxEstimate.SCALE).toString().padStart(6, '0').trimEnd('0')
        return if (frac.isEmpty()) whole.toString() else "$whole.$frac"
    }

    /**
     * Converts one amount, or null when the product does not fit: the currency then degrades to the same state a missing
     * rate produces (named, not converted, not counted), never to a made-up number.
     */
    private fun convert(amountMinor: Long, rateScaled: Long, from: String, to: String): Long? =
        try {
            FxEstimate.convert(amountMinor, rateScaled, app.qayyid.domain.Currencies.exponent(from), app.qayyid.domain.Currencies.exponent(to))
        } catch (_: ArithmeticException) { null }

    /**
     * The document for [sections], converted into [base] with [rates] (currency code to a rate scaled by 10^6, the same
     * form [FxEstimate] uses). [base] itself counts at rate 1.
     *
     * Rows from different currencies are merged in date order, and each row's converted balance is the running sum of the
     * converted rows before it, so the printed balance column and the printed totals are the same arithmetic a reader
     * does with the printed cells.
     */
    fun document(
        sections: List<Section>,
        base: String,
        rates: Map<String, Long>,
        rateDate: String,
        labels: Labels,
        side: Side,
        debtLabel: String,
        paymentLabel: String,
        /** The vocabulary of the book: the business words unless the caller's book has its own. */
        words: StatementWords = Unsigned,
    ): Doc {
        val real = ArrayList<RealLine>()
        val unconverted = ArrayList<Unconverted>()
        val used = ArrayList<RateUsed>()
        // The rows of every currency that could be converted, in the order the sections were given: the stable sort
        // below keeps two rows of one day in that order, which is the book's own order.
        val merged = ArrayList<XlsxStatement.Row>()
        var opening = 0L
        var wallet = 0L
        var baseName = base
        for (s in sections) {
            // Table one always states the real figures, whether or not this currency could be converted.
            for (line in StatementTotals.bottom(s.closingMinor, s.walletMinor, side, words = words))
                real += RealLine(s.currencyCode, s.currencyName, line.label, line.minor)
            if (s.currencyCode == base) baseName = s.currencyName
            val rate = if (s.currencyCode == base) FxEstimate.SCALE else rates[s.currencyCode.trim().uppercase()]
            if (rate == null || rate <= 0L) { unconverted += Unconverted(s.currencyCode, s.currencyName); continue }
            val open = convert(s.openingMinor, rate, s.currencyCode, base)
            val converted = ArrayList<Long>(s.rows.size)
            var fits = open != null
            for (row in s.rows) {
                val one = convert(row.amountMinor, rate, s.currencyCode, base)
                if (one == null) { fits = false; break }
                converted += one
            }
            if (!fits || open == null) { unconverted += Unconverted(s.currencyCode, s.currencyName); continue }
            val held = convert(s.walletMinor, rate, s.currencyCode, base)
            if (held == null) { unconverted += Unconverted(s.currencyCode, s.currencyName); continue }
            // The display currency is not a rate: it counts at 1, and printing "1 YER = 1 YER" in the rates block would
            // say nothing. Every other currency the estimate used is listed there.
            if (s.currencyCode != base) used += RateUsed(s.currencyCode, s.currencyName, rate)
            opening = Math.addExact(opening, open)
            wallet = Math.addExact(wallet, held)
            s.rows.forEachIndexed { i, row ->
                merged += XlsxStatement.Row(row.date, row.reference, row.label, converted[i], 0L, row.cancel, row.note)
            }
        }
        // A stable sort by date: rows of one day keep the order the sections gave them, which is the book's own order.
        val ordered = merged.sortedWith(compareBy { it.date })
        var running = opening
        val rows = ArrayList<XlsxStatement.Row>(ordered.size)
        for (row in ordered) {
            running = Math.addExact(running, row.amountMinor)
            rows += XlsxStatement.Row(row.date, row.reference, row.label, row.amountMinor, running, row.cancel, row.note)
        }
        var openingDate: String? = null
        for (s in sections) if (openingDate == null) openingDate = s.openingDate
        return Doc(
            base = base,
            baseName = baseName,
            side = side,
            real = real,
            rows = rows,
            openingMinor = opening,
            openingDate = openingDate,
            closingMinor = running,
            walletMinor = wallet,
            // The closing block of table two. With every currency converted it is the same block every other statement
            // prints. With one left out for want of a rate it is a single line that states no direction: the figure is a sum
            // of what could be converted, and a word like «باقي الدين عنده» on it would claim a direction for an account
            // whose remainder is not in the sum at all. The line says so in the app's own words instead.
            bottom = if (unconverted.isEmpty()) StatementTotals.bottom(running, wallet, side, words = words)
            else listOf(StatementTotals.Line(labels.partial, Unsigned.magnitude(running))),
            ratesUsed = used,
            rateDate = StatementCsv.dateText(rateDate),
            unconverted = unconverted,
            debtLabel = debtLabel,
            paymentLabel = paymentLabel,
            labels = labels,
        )
    }

    /**
     * One printed line of table two. A figure sits in the column it belongs to and nowhere else: a debt in [debtMinor], a
     * payment in [paymentMinor], a cancellation in [cancelMinor], and the running balance in [balanceMinor]. No figure
     * carries a sign; the column or the word says which way it moves, as in every other statement this app writes.
     *
     * The rows marked [total] are the sums below the table and the closing block. Each sum is computed from the cells
     * above it, so the total and the column it sits under are the same number.
     */
    class TableRow(
        /** The date as the page and the file print it (d/m/yyyy). */
        val date: String,
        /**
         * The same day in the stored shape (ISO), so the sheet writes a real date cell a reader can sort and filter on
         * rather than a string. Empty on a total line.
         */
        val isoDate: String,
        val reference: String,
        val label: String,
        val debtMinor: Long? = null,
        val paymentMinor: Long? = null,
        val balanceMinor: Long? = null,
        val word: String? = null,
        val cancelMinor: Long? = null,
        val note: String = "",
        val total: Boolean = false,
    )

    /**
     * Table two as printed lines: the opening line when the statement covers a period, the converted rows, then the debts
     * total, the payments total, the two cancellation totals (each only when the statement has one of that kind) and the
     * closing block. Opening + debts - payments - إلغاء دين + إلغاء دفعة is the balance on the last row and the figure the
     * closing block states, so the column adds up.
     */
    fun table(doc: Doc, words: StatementWords = Unsigned): List<TableRow> {
        val out = ArrayList<TableRow>()
        if (doc.openingDate != null)
            out += TableRow(StatementCsv.dateText(doc.openingDate), doc.openingDate, "", StatementCsv.OPENING_LABEL,
                balanceMinor = doc.openingMinor, word = words.rowWord(doc.side, doc.openingMinor))
        for (r in doc.rows) {
            out += TableRow(
                date = StatementCsv.dateText(r.date),
                isoDate = r.date,
                reference = r.reference,
                label = r.label,
                debtMinor = if (!r.cancel && r.amountMinor >= 0L) r.amountMinor else null,
                paymentMinor = if (!r.cancel && r.amountMinor < 0L) Unsigned.magnitude(r.amountMinor) else null,
                balanceMinor = r.balanceMinor,
                word = words.rowWord(doc.side, r.balanceMinor),
                cancelMinor = if (r.cancel) Unsigned.magnitude(r.amountMinor) else null,
                note = r.note,
            )
        }
        val debts = out.sumOf { it.debtMinor ?: 0L }
        val payments = out.sumOf { it.paymentMinor ?: 0L }
        val cancelDebts = StatementTotals.cancelledDebts(doc.rows.filter { it.cancel }.map { it.amountMinor })
        val cancelPays = StatementTotals.cancelledPayments(doc.rows.filter { it.cancel }.map { it.amountMinor })
        out += TableRow("", "", "", "إجمالي " + doc.debtLabel, debtMinor = debts, total = true)
        out += TableRow("", "", "", "إجمالي " + doc.paymentLabel, paymentMinor = payments, total = true)
        if (cancelDebts > 0L) out += TableRow("", "", "", Unsigned.CANCEL_DEBT_TOTAL, cancelMinor = cancelDebts, total = true)
        if (cancelPays > 0L) out += TableRow("", "", "", Unsigned.CANCEL_PAYMENT_TOTAL, cancelMinor = cancelPays, total = true)
        for (line in doc.bottom) out += TableRow("", "", "", line.label, balanceMinor = line.minor, word = line.word, total = true)
        return out
    }

    /** The CSV: both tables, then the currencies that could not be converted, then the rates and their date. */
    fun csv(doc: Doc, words: StatementWords = Unsigned): ByteArray {
        val text = StringBuilder()
        fun line(s: String) { text.append(s).append("\r\n") }
        line(row(doc.labels.realTitle))
        line(row("العملة", "البيان", Unsigned.BALANCE_COLUMN))
        for (r in doc.real) line(row(r.currencyName, r.label, StatementCsv.amount(r.minor, r.currencyCode)))
        line("")
        line(row(doc.labels.estimateTitle))
        line(row("العملة", doc.baseName))
        line(row("التاريخ", "الرقم", "البيان", doc.paymentLabel, doc.debtLabel, Unsigned.BALANCE_COLUMN, Unsigned.BALANCE_WORD_COLUMN, Unsigned.CANCEL_COLUMN, XlsxStatement.NOTE_COLUMN))
        for (t in table(doc, words))
            line(row(t.date, t.reference, t.label,
                // The converted table is entirely in the base currency.
                t.paymentMinor?.let { StatementCsv.amount(it, doc.base) }.orEmpty(),
                t.debtMinor?.let { StatementCsv.amount(it, doc.base) }.orEmpty(),
                t.balanceMinor?.let { StatementCsv.amount(it, doc.base) }.orEmpty(),
                t.word.orEmpty(),
                t.cancelMinor?.let { StatementCsv.amount(it, doc.base) }.orEmpty(),
                t.note))
        for (u in doc.unconverted) line(row(doc.noRateLine(u)))
        line(row(doc.ratesLine()))
        for (r in doc.ratesUsed) line(row(doc.rateLine(r)))
        return byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toString().toByteArray(Charsets.UTF_8)
    }

    /** A printed row of the page: the cells the renderer draws, and the note it draws under the label. */
    class PdfRow(val cells: Array<String>, val note: String = "", val total: Boolean = false)

    /**
     * The cells a total row's label may cover: its own cell and the empty cells on either side of it, stopping at the
     * first cell that holds something. A total row carries exactly one figure, so this can never swallow the number:
     * a merge that took the figure's cell would move the total out from under its column header. The label reads from
     * the right edge of the span it gets, so a merged label stays one line instead of breaking inside a text column.
     */
    fun labelSpan(cells: Array<String>, labelCol: Int): IntRange {
        var lo = labelCol
        var hi = labelCol
        while (lo - 1 >= 0 && cells[lo - 1].isEmpty()) lo--
        while (hi + 1 < cells.size && cells[hi + 1].isEmpty()) hi++
        return lo..hi
    }

    /**
     * The page's content, as the exact strings the renderer hands to its table: the two tables, the currencies that could
     * not be converted, and the rates block at the end. A PdfDocument cannot be read back, so this is what a test can pin:
     * the text the page prints, not the pixels it paints.
     */
    class PdfCells(
        val realTitle: String,
        val realHeader: Array<String>,
        val realRows: List<PdfRow>,
        val estimateTitle: String,
        val baseLine: String,
        val convertedHeader: Array<String>,
        val convertedRows: List<PdfRow>,
        val unconverted: List<String>,
        val ratesLine: String,
        val rateLines: List<String>,
    )

    /**
     * [money] is the page's own formatter, passed in so the page keeps its grouped figures; it takes the currency as well
     * as the amount, because the two tables print at different decimal places. The sheet and the file carry the plain
     * machine shape, and both are the same numbers.
     */
    fun pdfCells(doc: Doc, words: StatementWords = Unsigned, money: (Long, String) -> String = StatementCsv::amount): PdfCells {
        // Table one prints each currency at its own decimals; table two is entirely in the base currency.
        val realRows = doc.real.map { PdfRow(arrayOf(it.currencyName, it.label, money(it.minor, it.currencyCode)), total = true) }
        val converted = table(doc, words).map { t ->
            PdfRow(
                cells = arrayOf(
                    t.date, t.reference, t.label,
                    t.paymentMinor?.let { money(it, doc.base) }.orEmpty(),
                    t.debtMinor?.let { money(it, doc.base) }.orEmpty(),
                    t.balanceMinor?.let { money(it, doc.base) }.orEmpty(),
                    t.word.orEmpty(),
                    t.cancelMinor?.let { money(it, doc.base) }.orEmpty(),
                ),
                note = t.note,
                total = t.total,
            )
        }
        return PdfCells(
            realTitle = doc.labels.realTitle,
            realHeader = arrayOf("العملة", "البيان", Unsigned.BALANCE_COLUMN),
            realRows = realRows,
            estimateTitle = doc.labels.estimateTitle,
            baseLine = "العملة: " + doc.baseName,
            convertedHeader = arrayOf("التاريخ", "الرقم", "البيان", doc.paymentLabel, doc.debtLabel, Unsigned.BALANCE_COLUMN, Unsigned.BALANCE_WORD_COLUMN, Unsigned.CANCEL_COLUMN),
            convertedRows = converted,
            unconverted = doc.unconverted.map { doc.noRateLine(it) },
            ratesLine = doc.ratesLine(),
            rateLines = doc.ratesUsed.map { doc.rateLine(it) },
        )
    }

    /** A text cell a spreadsheet reads back as text: quoted when it holds a comma, a quote or a line break. */
    private fun cell(t: String): String =
        if (t.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + t.replace("\"", "\"\"") + "\"" else t

    /**
     * A number cell stays a number. The injection guard prefixes an apostrophe to a cell starting with a minus, which is
     * right for text and wrong for a figure: a party in credit exported a balance of "'-1000.00", text that a spreadsheet
     * will not add up. Only a plain number skips the guard, and a plain number cannot be a formula.
     */
    private val number = Regex("-?\\d+(\\.\\d+)?")

    /** One cell of the file: a figure as it is, anything else through the injection guard. */
    internal fun guardedOrNumber(t: String): String = if (number.matches(t)) t else StatementCsv.guarded(t)

    private fun row(vararg fields: String): String =
        fields.joinToString(",") { cell(guardedOrNumber(it)) }
}
