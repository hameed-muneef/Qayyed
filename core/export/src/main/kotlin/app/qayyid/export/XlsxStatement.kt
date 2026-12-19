package app.qayyid.export

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import app.qayyid.domain.Side

/**
 * A formatted Excel statement (.xlsx) written by hand: a zip of a few XML files, no library.
 * Right-to-left sheet, Arabic labels, amounts as real numbers (two decimals, summable), text as inline strings
 * (never evaluated as formulas). One party, one currency per file, like the CSV.
 * Layout and labels follow the reference sample (كشف حساب, التاجر/العميل/المورد, العملة, تاريخ الإنشاء, المرجع).
 */
object XlsxStatement {
    private fun word(side: Side, minor: Long, words: StatementWords = Unsigned) = words.rowWord(side, minor) ?: ""

    /** The header of the column that holds the merchant's note (the same word the combined CSV uses). */
    const val NOTE_COLUMN = "ملاحظة"

    /**
     * [cancel] marks a cancellation row: its figure goes in the "إلغاء" column, never in the payment or debt column, and
     * the two cancellation totals (see [StatementTotals.cancelledDebts]) take it back out of the column it undoes.
     */
    class Row(val date: String, val reference: String, val label: String, val amountMinor: Long, val balanceMinor: Long,
              val cancel: Boolean = false,
              /** The merchant's own words for the entry. It has a column of its own (I) and wraps inside its cell. Blank: the cell is empty. */
              val note: String = "")

    /** The amount as its cell will read, grouped ("12,000", "12,000.50"), to size the columns so nothing shows as ###. */
    private fun shown(minor: Long, currency: String): String {
        val t = StatementCsv.amount(kotlin.math.abs(minor), currency); val dot = t.indexOf('.')
        // A whole amount comes back with no decimal point at all, so there is nothing after it to keep.
        val whole = (if (dot < 0) t else t.substring(0, dot)).reversed().chunked(3).joinToString(",").reversed()
        return (if (minor < 0) "-" else "") + whole + (if (dot < 0) "" else t.substring(dot))
    }

    /**
     * Columns, right to left on the RTL sheet: date | voucher | description | payment | debt | running balance |
     * balance word | إلغاء | ملاحظة (the merchant's note, wrapped inside its own cell; the first eight keep their places). A payment goes in the payment column as a positive number and a debt in the debt column; a
     * cancellation goes in the إلغاء column and in neither of them. The totals are real formulas, so each equals the
     * column beside it, and two more lines take the cancellations back out (see [StatementTotals.cancelledDebts]).
     */
    /**
     * A row's figure in the debts column, or null when the row writes nothing there. A cancellation is in neither column:
     * its figure has the إلغاء column, and it is in neither total. The cell writer and the cached value beside each SUM
     * both ask these two functions, so the number in the cell and the number the formula would produce cannot disagree.
     */
    private fun debtsCellMinor(x: Row): Long? = if (!x.cancel && x.amountMinor >= 0) x.amountMinor else null
    private fun paymentsCellMinor(x: Row): Long? = if (!x.cancel && x.amountMinor < 0) -x.amountMinor else null

    fun build(
        shopName: String?, partyName: String, partyRole: String, currencyName: String, currencyCode: String, createdDate: String,
        remainingLabel: String, rows: List<Row>, closingMinor: Long,
        /** Balance before the first row of a period statement; 0 for a full-history statement. */
        openingMinor: Long = 0L,
        /** Optional line naming the period (the caller supplies the approved words). Adds one row under the header block. */
        periodLine: String? = null,
        partyPhone: String? = null,
        debtLabel: String = "دين",
        paymentLabel: String = "دفع",
        /** Small PNG shown top right, beside the title. Null: no picture. */
        logoPng: ByteArray? = null,
        /** The customer's wallet balance at the end of the statement. Zero keeps the block exactly as it was. */
        walletMinor: Long = 0L,
        /** Which side of the book this statement is: it picks the balance words (customer or supplier). */
        side: Side = Side.RECEIVABLE,
        /** The vocabulary of the book: the business words unless the caller's book has its own. */
        words: StatementWords = Unsigned,
    ): ByteArray {
        val sheet = StringBuilder()
        // Period statements carry the balance before the period in the top block (above the header, outside the filter,
        // so sorting the table can never move it); full-history statements have none.
        val hasOpening = periodLine != null
        val openingRow = if (hasOpening) 7 else 0 // top block: title, shop, date, party, currency, [period], [opening]
        val headerRow = 7 + (if (periodLine == null) 0 else 1) + (if (hasOpening) 1 else 0)
        val firstData = headerRow + 1
        val lastData = headerRow + rows.size // an empty statement gets an empty range
        val totalRow = lastData + 1 // total of debts; payments one row below; net below that
        var wide = 17
        for (x in rows) wide = maxOf(wide, shown(x.amountMinor, currencyCode).length + 4, shown(x.balanceMinor, currencyCode).length + 4)
        wide = maxOf(wide, shown(closingMinor, currencyCode).length + 4, shown(openingMinor, currencyCode).length + 4)
        val sumW = maxOf(wide, shown(rows.sumOf { maxOf(it.amountMinor, 0L) }, currencyCode).length + 4, shown(rows.sumOf { maxOf(-it.amountMinor, 0L) }, currencyCode).length + 4)
        sheet.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sheet.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        sheet.append("""<sheetPr><pageSetUpPr fitToPage="1"/></sheetPr>""")
        // Right-to-left sheet; the header row stays visible while scrolling (frozen pane under the header).
        sheet.append("""<sheetViews><sheetView rightToLeft="1" showGridLines="0" workbookViewId="0"><pane ySplit="$headerRow" topLeftCell="A${headerRow + 1}" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        sheet.append("""<cols><col min="1" max="1" width="17" customWidth="1"/><col min="2" max="2" width="15" customWidth="1"/><col min="3" max="3" width="32" customWidth="1"/><col min="4" max="6" width="$sumW" customWidth="1"/><col min="7" max="7" width="22" customWidth="1"/><col min="8" max="8" width="13" customWidth="1"/><col min="9" max="9" width="34" customWidth="1"/></cols>""")
        sheet.append("<sheetData>")
        var r = 0
        /** The cells are built AFTER the row number moves, so every cell ref matches its row. */
        fun row(ht: Int? = null, cells: () -> String) { r++; sheet.append("""<row r="$r"${if (ht != null) """ ht="$ht" customHeight="1"""" else ""}>""").append(cells()).append("</row>") }
        fun str(col: String, text: String, style: Int = 0) = """<c r="$col$r" s="$style" t="inlineStr"><is><t xml:space="preserve">${esc(text)}</t></is></c>"""
        // The sheet's own currency: a cell's value and its number format both follow that currency's decimal places.
        val moneyCur = currencyCode
        fun num(col: String, minor: Long, style: Int = 3) = """<c r="$col$r" s="${numStyle(style, minor, moneyCur)}"><v>${plain(minor, moneyCur)}</v></c>"""
        fun formula(col: String, f: String, v: Long, style: Int) = """<c r="$col$r" s="${numStyle(style, v, moneyCur)}"><f>$f</f><v>${plain(v, moneyCur)}</v></c>"""
        /** The two cancellation totals, each only when the statement has one: the figure sits in the إلغاء column. */
        fun cancelTotalRows(effects: List<Long>) {
            val offDebts = StatementTotals.cancelledDebts(effects)
            val offPays = StatementTotals.cancelledPayments(effects)
            if (offDebts > 0L) row(24) { str("A", "", 9) + str("B", "", 9) + str("C", Unsigned.CANCEL_DEBT_TOTAL, 9) + str("D", "", 9) + str("E", "", 9) + str("F", "", 9) + num("H", offDebts, 4) }
            if (offPays > 0L) row(24) { str("A", "", 9) + str("B", "", 9) + str("C", Unsigned.CANCEL_PAYMENT_TOTAL, 9) + str("D", "", 9) + str("E", "", 9) + str("F", "", 9) + num("H", offPays, 4) }
        }
        // Top block: the picture sits in column A over rows 1-3; title, shop and date are bold beside it.
        row(26) { str("B", "كشف حساب", 1) }
        row(22) { str("B", shopName ?: "", 5) }
        row(22) { str("A", "تاريخ الإنشاء", 5) + dateCell("B", r, createdDate, 13) } // label and date in separate cells: a lone date reads left-to-right without any bidi control characters
        row { str("A", partyRole, 5) + str("B", partyName, 5) + (if (!partyPhone.isNullOrBlank()) str("E", partyPhone, 10) else "") }
        row { str("A", "العملة", 5) + str("B", currencyName, 0) }
        if (periodLine != null) row { str("A", periodLine) }
        if (hasOpening) row { str("A", StatementCsv.OPENING_LABEL, 5) + num("B", Unsigned.magnitude(openingMinor), 3) + str("C", word(side, openingMinor, words), 5) }
        r++ // blank line
        row(24) { str("A", "التاريخ", 2) + str("B", "الرقم", 2) + str("C", "البيان", 2) + str("D", Unsigned.PAYMENT_COLUMN, 2) + str("E", Unsigned.DEBT_COLUMN, 2) + str("F", remainingLabel, 2) + str("G", Unsigned.BALANCE_WORD_COLUMN, 2) + str("H", Unsigned.CANCEL_COLUMN, 2) + str("I", NOTE_COLUMN, 2) }
        check(r == headerRow) { "header row $r, expected $headerRow" }
        rows.forEachIndexed { i, x ->
            val z = i % 2 == 1 // zebra
            val tx = if (z) 6 else 8; val nm = if (z) 7 else 3
            row {
                dateCell("A", r, x.date, if (z) 11 else 12) + str("B", x.reference, tx) + str("C", x.label, tx) +
                    (paymentsCellMinor(x)?.let { num("D", it, nm) } ?: str("D", "", tx)) +
                    (debtsCellMinor(x)?.let { num("E", it, nm) } ?: str("E", "", tx)) + num("F", Unsigned.magnitude(x.balanceMinor), nm) + str("G", word(side, x.balanceMinor, words), tx) +
                    (if (x.cancel) num("H", Unsigned.magnitude(x.amountMinor), nm) else str("H", "", tx)) +
                    str("I", x.note, if (z) 15 else 14)
            }
        }
        // The cached value beside each formula is the sum of exactly what the cells hold, from the same two functions
        // that write them, so a cancellation cannot be counted in a column it does not appear in.
        val debts = rows.sumOf { debtsCellMinor(it) ?: 0L }; val pays = rows.sumOf { paymentsCellMinor(it) ?: 0L }
        // Total rows: real formulas, so each total is exactly the column the reader can add up by hand. A cancellation
        // row's figure is in the إلغاء column, never in these two, so no movement is ever counted twice.
        val sumFrom = if (rows.isEmpty()) headerRow else firstData // an empty statement sums the (text) header cell: 0, never a reversed range
        row(24) { str("A", "", 9) + str("B", "", 9) + str("C", "إجمالي $debtLabel", 9) + str("D", "", 9) + formula("E", "SUM(E$sumFrom:E$lastData)", debts, 4) + str("F", "", 9) }
        row(24) { str("A", "", 9) + str("B", "", 9) + str("C", "إجمالي $paymentLabel", 9) + formula("D", "SUM(D$sumFrom:D$lastData)", pays, 4) + str("E", "", 9) + str("F", "", 9) }
        // A cancellation takes its movement back out of the book: a cancelled debt comes off the debts total, a
        // cancelled payment off the payments total. Printed only when the statement has one, in the same place and the
        // same shape as the two totals above, so opening + debts - payments - إلغاء دين + إلغاء دفعة = the closing figure.
        cancelTotalRows(rows.filter { it.cancel }.map { it.amountMinor })
        // The bottom block comes from StatementTotals, the same object the PDF, the CSV and the text file ask: one line
        // (the net) when the customer holds no money with the shop, two when he does. A wallet line sits below the
        // remaining line. That figure is a plain number written from the same StatementTotals line the PDF, the CSV and the
        // text file print, NOT a formula: it does not move if a reader edits a row above it, whereas the two totals above it
        // are SUM formulas and do. A file opened to be edited can therefore disagree with itself; it is written to be read.
        // The closing figure is the running balance the caller passes, and it is the one the totals above add up to.
        val net = closingMinor
        StatementTotals.bottom(net, walletMinor, side, words = words).forEachIndexed { i, line ->
            if (i == 0) row(24) {
                str("A", "", 9) + str("B", "", 9) + str("C", line.label, 9) + str("D", "", 9) + str("E", "", 9) +
                    num("F", line.minor, 4) + str("G", line.word ?: "", 9)
            } else row(24) {
                str("A", "", 9) + str("B", "", 9) + str("C", line.label, 9) + str("D", "", 9) + str("E", "", 9) + num("F", line.minor, 4) + str("G", line.word ?: "", 9)
            }
        }
        sheet.append("</sheetData>")
        sheet.append("""<autoFilter ref="A$headerRow:I$lastData"/>""")
        if (periodLine != null) sheet.append("""<mergeCells count="1"><mergeCell ref="A6:C6"/></mergeCells>""") // the period line is wider than column A
        sheet.append("""<pageSetup orientation="portrait" paperSize="9" fitToWidth="1" fitToHeight="0"/>""")
        if (logoPng != null) sheet.append("""<drawing r:id="rId1"/>""")
        sheet.append("</worksheet>")

        val sheetName = "كشف حساب"
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(name: String, text: String) { z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray(Charsets.UTF_8)); z.closeEntry() }
            val png = if (logoPng != null) """<Default Extension="png" ContentType="image/png"/>""" else ""
            val drawingType = if (logoPng != null) """<Override PartName="/xl/drawings/drawing1.xml" ContentType="application/vnd.openxmlformats-officedocument.drawing+xml"/>""" else ""
            put("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/>$png<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>$drawingType</Types>""")
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            put("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="${esc(sheetName)}" sheetId="1" r:id="rId1"/></sheets><definedNames><definedName name="_xlnm._FilterDatabase" localSheetId="0" hidden="1">'${esc(sheetName)}'!${'$'}A${'$'}$headerRow:${'$'}I${'$'}$lastData</definedName></definedNames></workbook>""")
            put("xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
            put("xl/styles.xml", STYLES)
            put("xl/worksheets/sheet1.xml", sheet.toString())
            if (logoPng != null) {
                put("xl/worksheets/_rels/sheet1.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing" Target="../drawings/drawing1.xml"/></Relationships>""")
                put("xl/drawings/_rels/drawing1.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/image1.png"/></Relationships>""")
                put("xl/drawings/drawing1.xml", LOGO_ANCHOR)
                z.putNextEntry(ZipEntry("xl/media/image1.png")); z.write(logoPng); z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /**
     * The one-currency statement as one sheet: the real-currencies table first, then the converted table, then the
     * currencies that had no rate and the rates that were used.
     *
     * Both tables come from [StatementConverted.table], the same printed rows the page and the CSV carry, and the two
     * column totals are SUM formulas over exactly the cells above them, so a reader who adds the column up in Excel
     * reaches the figure the file states. The real table has no line that adds two currencies together: a total across
     * currencies needs a rate, and a rate is what the converted table below it is for.
     */
    fun buildConverted(
        shopName: String?,
        partyName: String,
        partyRole: String,
        createdDate: String,
        doc: StatementConverted.Doc,
        periodLine: String? = null,
        partyPhone: String? = null,
        logoPng: ByteArray? = null,
        /** The vocabulary of the book: the business words unless the caller's book has its own. */
        words: StatementWords = Unsigned,
    ): ByteArray {
        val table = StatementConverted.table(doc, words)
        val hasOpening = doc.openingDate != null
        val dataRows = table.drop(if (hasOpening) 1 else 0).takeWhile { !it.total }
        val totalRows = table.dropWhile { !it.total }
        val frozenRows = 6 + (if (periodLine == null) 0 else 1)
        var wide = 17
        for (x in dataRows) wide = maxOf(wide, shown(x.debtMinor ?: 0L, doc.base).length + 4, shown(x.paymentMinor ?: 0L, doc.base).length + 4, shown(x.balanceMinor ?: 0L, doc.base).length + 4)
        for (x in doc.real) wide = maxOf(wide, shown(x.minor, x.currencyCode).length + 4)
        for (x in totalRows) wide = maxOf(wide, shown(x.balanceMinor ?: 0L, doc.base).length + 4, shown(x.debtMinor ?: 0L, doc.base).length + 4, shown(x.paymentMinor ?: 0L, doc.base).length + 4)
        val sheet = StringBuilder()
        sheet.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sheet.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        sheet.append("""<sheetPr><pageSetUpPr fitToPage="1"/></sheetPr>""")
        // The header block stays on screen while the two tables scroll under it.
        sheet.append("""<sheetViews><sheetView rightToLeft="1" showGridLines="0" workbookViewId="0"><pane ySplit="$frozenRows" topLeftCell="A${frozenRows + 1}" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        sheet.append("""<cols><col min="1" max="1" width="17" customWidth="1"/><col min="2" max="2" width="15" customWidth="1"/><col min="3" max="3" width="32" customWidth="1"/><col min="4" max="6" width="$wide" customWidth="1"/><col min="7" max="7" width="22" customWidth="1"/><col min="8" max="8" width="13" customWidth="1"/><col min="9" max="9" width="34" customWidth="1"/></cols>""")
        sheet.append("<sheetData>")
        var r = 0
        fun row(ht: Int? = null, cells: () -> String) { r++; sheet.append("""<row r="$r"${if (ht != null) """ ht="$ht" customHeight="1"""" else ""}>""").append(cells()).append("</row>") }
        fun str(col: String, text: String, style: Int = 0) = """<c r="$col$r" s="$style" t="inlineStr"><is><t xml:space="preserve">${esc(text)}</t></is></c>"""
        // The converted table is entirely in the base currency, so every cell follows the base currency's decimals.
        val moneyCur = doc.base
        fun num(col: String, minor: Long, style: Int = 3) = """<c r="$col$r" s="${numStyle(style, minor, moneyCur)}"><v>${plain(minor, moneyCur)}</v></c>"""

        row(26) { str("B", "كشف حساب", 1) }
        row(22) { str("B", shopName ?: "", 5) }
        row(22) { str("A", "تاريخ الإنشاء", 5) + dateCell("B", r, createdDate, 13) }
        row { str("A", partyRole, 5) + str("B", partyName, 5) + (if (!partyPhone.isNullOrBlank()) str("E", partyPhone, 10) else "") }
        row { str("A", "العملة", 5) + str("B", doc.baseName, 0) }
        if (periodLine != null) row { str("A", periodLine) }
        r++ // blank line
        check(r == frozenRows) { "the header block ends at row $r, the frozen pane was drawn below row $frozenRows" }

        // Table one: the real currencies, one line per currency, and no line that adds two of them together.
        row(24) { str("A", doc.labels.realTitle, 1) }
        row(24) { str("A", "العملة", 2) + str("B", "البيان", 2) + str("C", Unsigned.REMAINING, 2) }
        for (line in doc.real) row { str("A", line.currencyName, 9) + str("B", line.label, 9) + num("C", line.minor, 4) }
        r++ // blank line between the two tables

        // Table two: the same rows in the display currency, labelled as an estimate, with the rates at the end.
        row(24) { str("A", doc.labels.estimateTitle, 1) }
        row { str("A", doc.baseName, 5) }
        row(24) { str("A", "التاريخ", 2) + str("B", "الرقم", 2) + str("C", "البيان", 2) + str("D", Unsigned.PAYMENT_COLUMN, 2) + str("E", Unsigned.DEBT_COLUMN, 2) + str("F", Unsigned.ROW_BALANCE_COLUMN, 2) + str("G", Unsigned.BALANCE_WORD_COLUMN, 2) + str("H", Unsigned.CANCEL_COLUMN, 2) + str("I", NOTE_COLUMN, 2) }
        val headerRow = r
        if (hasOpening) {
            val o = table.first()
            row { dateCell("A", r, o.isoDate, 12) + str("B", "", 8) + str("C", o.label, 9) + str("D", "", 9) + str("E", "", 9) + num("F", o.balanceMinor ?: 0L, 3) + str("G", o.word ?: "", 9) + str("H", "", 9) + str("I", "", 14) }
        }
        dataRows.forEachIndexed { i, x ->
            val z = i % 2 == 1
            val tx = if (z) 6 else 8; val nm = if (z) 7 else 3
            row {
                dateCell("A", r, x.isoDate, if (z) 11 else 12) + str("B", x.reference, tx) + str("C", x.label, tx) +
                    (x.paymentMinor?.let { num("D", it, nm) } ?: str("D", "", tx)) +
                    (x.debtMinor?.let { num("E", it, nm) } ?: str("E", "", tx)) +
                    num("F", Unsigned.magnitude(x.balanceMinor ?: 0L), nm) + str("G", x.word ?: "", tx) +
                    (x.cancelMinor?.let { num("H", it, nm) } ?: str("H", "", tx)) +
                    str("I", x.note, if (z) 15 else 14)
            }
        }
        // The two column totals are plain numbers, not formulas, the way the closing figure is: a reader opens the file and
        // reads the figure itself, and nothing here is left for Excel to recalculate. Each is the sum of exactly the cells
        // above it, so the total and the column it sits under are the same arithmetic.
        val debts = dataRows.sumOf { it.debtMinor ?: 0L }
        val payments = dataRows.sumOf { it.paymentMinor ?: 0L }
        for (t in totalRows) {
            row(24) {
                str("A", "", 9) + str("B", "", 9) + str("C", t.label, 9) +
                    (t.paymentMinor?.let { num("D", payments, 4) } ?: str("D", "", 9)) +
                    (t.debtMinor?.let { num("E", debts, 4) } ?: str("E", "", 9)) +
                    (t.balanceMinor?.let { num("F", it, 4) } ?: str("F", "", 9)) +
                    str("G", t.word ?: "", 9) +
                    (t.cancelMinor?.let { num("H", it, 4) } ?: str("H", "", 9))
            }
        }

        // The end of the document: the currencies the estimate could not convert, then the rates and the day they were
        // typed, so a reader can reproduce every figure in table two from table one.
        r++ // blank line
        if (doc.unconverted.isNotEmpty()) {
            for (u in doc.unconverted) row { str("A", doc.noRateLine(u), 5) }
            r++
        }
        row(24) { str("A", doc.ratesLine(), 1) }
        for (rate in doc.ratesUsed) row { str("A", doc.rateLine(rate), 0) }

        sheet.append("</sheetData>")
        sheet.append("""<pageSetup orientation="portrait" paperSize="9" fitToWidth="1" fitToHeight="0"/>""")
        if (logoPng != null) sheet.append("""<drawing r:id="rId1"/>""")
        sheet.append("</worksheet>")

        val sheetName = "كشف حساب"
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(name: String, text: String) { z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray(Charsets.UTF_8)); z.closeEntry() }
            val png = if (logoPng != null) """<Default Extension="png" ContentType="image/png"/>""" else ""
            val drawingType = if (logoPng != null) """<Override PartName="/xl/drawings/drawing1.xml" ContentType="application/vnd.openxmlformats-officedocument.drawing+xml"/>""" else ""
            put("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/>$png<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>$drawingType</Types>""")
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            put("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="${esc(sheetName)}" sheetId="1" r:id="rId1"/></sheets></workbook>""")
            put("xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
            put("xl/styles.xml", STYLES)
            put("xl/worksheets/sheet1.xml", sheet.toString())
            if (logoPng != null) {
                put("xl/worksheets/_rels/sheet1.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing" Target="../drawings/drawing1.xml"/></Relationships>""")
                put("xl/drawings/_rels/drawing1.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/image1.png"/></Relationships>""")
                put("xl/drawings/drawing1.xml", LOGO_ANCHOR)
                z.putNextEntry(ZipEntry("xl/media/image1.png")); z.write(logoPng); z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    class CurrencySection(
        val currencyCode: String,
        val currencyName: String,
        val openingMinor: Long,
        val rows: List<Row>,
        val closingMinor: Long,
        /** The customer's wallet balance at the end of this currency's section. Zero writes the file exactly as before. */
        val walletMinor: Long = 0L,
    )

    fun buildCombined(
        shopName: String?,
        partyName: String,
        partyRole: String,
        createdDate: String,
        remainingLabel: String,
        sections: List<CurrencySection>,
        periodLine: String? = null,
        partyPhone: String? = null,
        debtLabel: String = "دين",
        paymentLabel: String = "دفع",
        side: Side = Side.RECEIVABLE,
        /** Small PNG shown top right, beside the title. Null: no picture. The single-currency file takes the same one. */
        logoPng: ByteArray? = null,
        /** The vocabulary of the book: the business words unless the caller's book has its own. */
        words: StatementWords = Unsigned,
    ): ByteArray {
        val sheet = StringBuilder()
        val hasOpening = periodLine != null
        var wide = 17
        for (sec in sections) {
            wide = maxOf(wide, shown(sec.openingMinor, sec.currencyCode).length + 4, shown(sec.closingMinor, sec.currencyCode).length + 4)
            for (x in sec.rows) wide = maxOf(wide, shown(x.amountMinor, sec.currencyCode).length + 4, shown(x.balanceMinor, sec.currencyCode).length + 4)
        }
        sheet.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sheet.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        sheet.append("""<sheetPr><pageSetUpPr fitToPage="1"/></sheetPr>""")
        // The header block of this file is its summary: it stays on screen while the currency sections scroll under it,
        // so the pane is frozen below the last summary row. The single-currency file freezes below its column header for
        // the same reason, that the row saying what the columns are never leaves the screen. Rows above the split: title,
        // shop, date, party, currencies, the period line when there is one, the blank, the summary header, and one
        // summary row per currency.
        val frozenRows = 7 + (if (periodLine == null) 0 else 1) + sections.size
        sheet.append("""<sheetViews><sheetView rightToLeft="1" showGridLines="0" workbookViewId="0"><pane ySplit="$frozenRows" topLeftCell="A${frozenRows + 1}" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        sheet.append("""<cols><col min="1" max="1" width="17" customWidth="1"/><col min="2" max="2" width="15" customWidth="1"/><col min="3" max="3" width="32" customWidth="1"/><col min="4" max="6" width="$wide" customWidth="1"/><col min="7" max="7" width="22" customWidth="1"/><col min="8" max="8" width="13" customWidth="1"/><col min="9" max="9" width="34" customWidth="1"/></cols>""")
        sheet.append("<sheetData>")
        var r = 0
        fun row(ht: Int? = null, cells: () -> String) { r++; sheet.append("""<row r="$r"${if (ht != null) """ ht="$ht" customHeight="1"""" else ""}>""").append(cells()).append("</row>") }
        fun str(col: String, text: String, style: Int = 0) = """<c r="$col$r" s="$style" t="inlineStr"><is><t xml:space="preserve">${esc(text)}</t></is></c>"""
        // A combined file carries one section per currency, and two currencies do not share decimal places: the currency a
        // figure belongs to is set as its section is written, and every cell reads it when it is built.
        var moneyCur = sections.firstOrNull()?.currencyCode.orEmpty()
        fun num(col: String, minor: Long, style: Int = 3) = """<c r="$col$r" s="${numStyle(style, minor, moneyCur)}"><v>${plain(minor, moneyCur)}</v></c>"""
        fun formula(col: String, f: String, v: Long, style: Int) = """<c r="$col$r" s="${numStyle(style, v, moneyCur)}"><f>$f</f><v>${plain(v, moneyCur)}</v></c>"""
        /** The two cancellation totals, each only when the statement has one: the figure sits in the إلغاء column. */
        fun cancelTotalRows(effects: List<Long>) {
            val offDebts = StatementTotals.cancelledDebts(effects)
            val offPays = StatementTotals.cancelledPayments(effects)
            if (offDebts > 0L) row(24) { str("A", "", 9) + str("B", "", 9) + str("C", Unsigned.CANCEL_DEBT_TOTAL, 9) + str("D", "", 9) + str("E", "", 9) + str("F", "", 9) + num("H", offDebts, 4) }
            if (offPays > 0L) row(24) { str("A", "", 9) + str("B", "", 9) + str("C", Unsigned.CANCEL_PAYMENT_TOTAL, 9) + str("D", "", 9) + str("E", "", 9) + str("F", "", 9) + num("H", offPays, 4) }
        }

        // The picture sits in column A over the first rows, as in the single-currency file, so the title and the shop
        // name start one column to its left; everything from the date row down keeps its own columns.
        row(26) { str("B", "كشف حساب كلي", 1) }
        row(22) { str("B", shopName ?: "", 5) }
        row(22) { str("A", "تاريخ الإنشاء", 5) + dateCell("B", r, createdDate, 13) }
        row { str("A", partyRole, 5) + str("B", partyName, 5) + (if (!partyPhone.isNullOrBlank()) str("E", partyPhone, 10) else "") }
        row { str("A", "العملات", 5) + str("B", sections.joinToString(" · ") { it.currencyName }, 0) }
        if (periodLine != null) row { str("A", periodLine) }

        r++ // blank line
        // The summary states what is owed, not the net: with a wallet balance the two differ by exactly that balance,
        // so the wallet gets its own column. A file with no wallet balance anywhere keeps its original three columns.
        val anyWallet = sections.any { it.walletMinor > 0L }
        row(24) {
            str("A", "ملخص $remainingLabel", 2) + str("B", "العملة", 2) + str("C", remainingLabel, 2) +
                (if (anyWallet) str("D", words.walletLabel, 2) else "") +
                str(if (anyWallet) "E" else "D", Unsigned.BALANCE_WORD_COLUMN, 2)
        }
        for (sec in sections) {
            moneyCur = sec.currencyCode
            val owedLine = StatementTotals.bottom(sec.closingMinor, sec.walletMinor, side, words = words).first(); val owed = owedLine.minor
            row {
                str("A", sec.currencyCode, 9) + str("B", sec.currencyName, 9) + num("C", owed, 4) +
                    (if (anyWallet) (if (sec.walletMinor > 0L) num("D", sec.walletMinor, 4) else str("D", "", 9)) else "") +
                    str(if (anyWallet) "E" else "D", owedLine.word ?: "", 9)
            }
        }

        check(r == frozenRows) { "the summary ends at row $r, the frozen pane was drawn below row $frozenRows" }
        for (sec in sections) {
            moneyCur = sec.currencyCode
            r++ // blank separator
            row(24) { str("A", "العملة: ${sec.currencyName}", 1) }
            val openRowNum = if (hasOpening) {
                row { str("A", StatementCsv.OPENING_LABEL, 5) + num("B", Unsigned.magnitude(sec.openingMinor), 3) + str("C", word(side, sec.openingMinor, words), 5) }
                r
            } else 0
            row(24) { str("A", "التاريخ", 2) + str("B", "الرقم", 2) + str("C", "البيان", 2) + str("D", Unsigned.PAYMENT_COLUMN, 2) + str("E", Unsigned.DEBT_COLUMN, 2) + str("F", remainingLabel, 2) + str("G", Unsigned.BALANCE_WORD_COLUMN, 2) + str("H", Unsigned.CANCEL_COLUMN, 2) + str("I", NOTE_COLUMN, 2) }
            val secHeaderRow = r
            val secFirst = r + 1
            sec.rows.forEachIndexed { i, x ->
                val z = i % 2 == 1
                val tx = if (z) 6 else 8; val nm = if (z) 7 else 3
                row {
                    dateCell("A", r, x.date, if (z) 11 else 12) + str("B", x.reference, tx) + str("C", x.label, tx) +
                        (paymentsCellMinor(x)?.let { num("D", it, nm) } ?: str("D", "", tx)) +
                        (debtsCellMinor(x)?.let { num("E", it, nm) } ?: str("E", "", tx)) + num("F", Unsigned.magnitude(x.balanceMinor), nm) + str("G", word(side, x.balanceMinor, words), tx) +
                        (if (x.cancel) num("H", Unsigned.magnitude(x.amountMinor), nm) else str("H", "", tx)) +
                    str("I", x.note, if (z) 15 else 14)
                }
            }
            val secLast = r
            val debts = sec.rows.sumOf { debtsCellMinor(it) ?: 0L }
            val pays = sec.rows.sumOf { paymentsCellMinor(it) ?: 0L }
            val sumFrom = if (sec.rows.isEmpty()) secHeaderRow else secFirst
            row(24) { str("A", "", 9) + str("B", "", 9) + str("C", "إجمالي $debtLabel", 9) + str("D", "", 9) + formula("E", "SUM(E$sumFrom:E$secLast)", debts, 4) + str("F", "", 9) }
            val debtTotRow = r
            row(24) { str("A", "", 9) + str("B", "", 9) + str("C", "إجمالي $paymentLabel", 9) + formula("D", "SUM(D$sumFrom:D$secLast)", pays, 4) + str("E", "", 9) + str("F", "", 9) }
            val payTotRow = r
            cancelTotalRows(sec.rows.filter { it.cancel }.map { it.amountMinor })
            // The bottom block is the same object the CSV, the text file and the PDF ask. With no wallet balance it is
            // the one formula row this file has always written, unchanged; with one it is two plain numbers, owed and
            // wallet, neither of them negative.
            val net = sec.closingMinor
            if (sec.walletMinor <= 0L) {
                row(24) { str("A", "", 9) + str("B", "", 9) + str("C", "$remainingLabel (${sec.currencyName})", 9) + str("D", "", 9) + str("E", "", 9) + num("F", Unsigned.magnitude(net), 4) + str("G", word(side, net, words), 9) }
            } else {
                for (line in StatementTotals.bottom(net, sec.walletMinor, side, " (${sec.currencyName})", words = words)) {
                    row(24) { str("A", "", 9) + str("B", "", 9) + str("C", line.label, 9) + str("D", "", 9) + str("E", "", 9) + num("F", line.minor, 4) + str("G", line.word ?: "", 9) }
                }
            }
        }

        sheet.append("</sheetData>")
        sheet.append("""<pageSetup orientation="portrait" paperSize="9" fitToWidth="1" fitToHeight="0"/>""")
        if (logoPng != null) sheet.append("""<drawing r:id="rId1"/>""")
        sheet.append("</worksheet>")

        val sheetName = "كشف حساب كلي"
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(name: String, text: String) { z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray(Charsets.UTF_8)); z.closeEntry() }
            val png = if (logoPng != null) """<Default Extension="png" ContentType="image/png"/>""" else ""
            val drawingType = if (logoPng != null) """<Override PartName="/xl/drawings/drawing1.xml" ContentType="application/vnd.openxmlformats-officedocument.drawing+xml"/>""" else ""
            put("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/>$png<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>$drawingType</Types>""")
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            put("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="${esc(sheetName)}" sheetId="1" r:id="rId1"/></sheets></workbook>""")
            put("xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
            put("xl/styles.xml", STYLES)
            put("xl/worksheets/sheet1.xml", sheet.toString())
            if (logoPng != null) {
                put("xl/worksheets/_rels/sheet1.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing" Target="../drawings/drawing1.xml"/></Relationships>""")
                put("xl/drawings/_rels/drawing1.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/image1.png"/></Relationships>""")
                put("xl/drawings/drawing1.xml", LOGO_ANCHOR)
                z.putNextEntry(ZipEntry("xl/media/image1.png")); z.write(logoPng); z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /** 1250 -> "12.5"-free plain decimal "12.50" (Excel reads it as a number; the cell format shows 2 decimals with grouping). */
    internal fun plain(units: Long, currency: String): String = StatementCsv.amount(units, currency)

    /**
     * The number format a figure is shown in, chosen from the value rather than from the column: a whole amount takes
     * numFmt 166 ("#,##0"), so it cannot show a trailing decimal point, and an amount with a real fraction takes numFmt
     * 164 ("#,##0.00"), the currency's two minor digits. The cell stays a number either way; only its style changes, and
     * the style it gets keeps the fill and border of the cell it replaces (3 plain, 4 total, 7 zebra).
     */
    internal fun numStyle(style: Int, minor: Long, currency: String): Int {
        val exponent = app.qayyid.domain.Currencies.exponent(currency)
        // A whole amount prints with no decimals at all, whatever the currency: "#,##0" cannot show a trailing point.
        if (!app.qayyid.domain.hasFraction(minor, exponent)) return when (style) { 3 -> 16; 4 -> 17; 7 -> 18; else -> style }
        // A real fraction prints at the currency's own number of decimals. Styles 3, 4 and 7 are already "#,##0.00"; a
        // currency with three or four places needs its own cells, or Excel would round the visible figure to two.
        return when {
            exponent <= 2 -> style
            exponent == 3 -> when (style) { 3 -> 19; 4 -> 20; 7 -> 21; else -> style }
            else -> when (style) { 3 -> 22; 4 -> 23; 7 -> 24; else -> style }
        }
    }

    /** Escapes for XML 1.0 text/attributes and drops what the spec forbids: C0 controls (except tab, LF, CR), lone surrogates, U+FFFE and U+FFFF. */
    internal fun esc(t: String): String = buildString {
        var i = 0
        while (i < t.length) {
            val c = t[i]
            when {
                c == '&' -> append("&amp;"); c == '<' -> append("&lt;"); c == '>' -> append("&gt;"); c == '"' -> append("&quot;")
                Character.isHighSurrogate(c) ->
                    if (i + 1 < t.length && Character.isLowSurrogate(t[i + 1])) { append(c).append(t[i + 1]); i++ } // a valid pair stays; a lone high surrogate is dropped
                Character.isLowSurrogate(c) -> {} // lone low surrogate
                c.code < 0x20 && c != '\t' && c != '\n' && c != '\r' -> {}
                c == '\uFFFE' || c == '\uFFFF' -> {}
                else -> append(c)
            }
            i++
        }
    }

    /** 10 bold text read left-to-right (phone, date: spaces and a leading + stay in order, no bidi control characters). 0 plain, 1 title, 2 header (white on #1E1B4B), 3 number, 4 total number, 5 bold text, 6/7 zebra text/number, 8 text with hairline, 9 total text. A whole amount takes numFmt 166 ("#,##0") and an amount with a real fraction takes numFmt 164 ("#,##0.00"), so no cell can print a trailing decimal point. */
    /**
     * A real Excel date, not a text string: the cell holds the serial number and the display format is d/m/yyyy, so
     * sorting and filters treat the column as dates and the reader still sees 9/3/2026, the same shape as every other
     * date in the app. A value that is not an ISO date falls back to text, so a label can never become a wrong date.
     */
    private fun dateCell(col: String, rowNo: Int, iso: String, style: Int): String {
        val serial = runCatching { java.time.LocalDate.parse(iso).toEpochDay() + 25569L }.getOrNull()
            ?: return """<c r="$col$rowNo" s="$style" t="inlineStr"><is><t xml:space="preserve">${esc(iso)}</t></is></c>"""
        return """<c r="$col$rowNo" s="$style"><v>$serial</v></c>"""
    }

    /**
     * The picture anchor both Excel files use: one 64 by 64 px picture (609600 EMU) pinned to A1 with a small offset,
     * moving with the cells. Column A is the right-most column of a right-to-left sheet, so the picture sits top right;
     * both sheets therefore keep the first rows of column A free for it.
     */
    private const val LOGO_ANCHOR = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><xdr:wsDr xmlns:xdr="http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><xdr:oneCellAnchor><xdr:from><xdr:col>0</xdr:col><xdr:colOff>76200</xdr:colOff><xdr:row>0</xdr:row><xdr:rowOff>38100</xdr:rowOff></xdr:from><xdr:ext cx="609600" cy="609600"/><xdr:pic><xdr:nvPicPr><xdr:cNvPr id="2" name="Qayyid" descr="Qayyid logo"/><xdr:cNvPicPr><a:picLocks noChangeAspect="1"/></xdr:cNvPicPr></xdr:nvPicPr><xdr:blipFill><a:blip xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" r:embed="rId1"/><a:stretch><a:fillRect/></a:stretch></xdr:blipFill><xdr:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="609600" cy="609600"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></xdr:spPr></xdr:pic><xdr:clientData/></xdr:oneCellAnchor></xdr:wsDr>"""

    private const val STYLES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><numFmts count="5"><numFmt numFmtId="164" formatCode="#,##0.00"/><numFmt numFmtId="165" formatCode="d/m/yyyy"/><numFmt numFmtId="166" formatCode="#,##0"/><numFmt numFmtId="167" formatCode="#,##0.000"/><numFmt numFmtId="168" formatCode="#,##0.0000"/></numFmts><fonts count="4"><font><sz val="11"/><name val="Arial"/></font><font><b/><sz val="16"/><color rgb="FF1E1B4B"/><name val="Arial"/></font><font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Arial"/></font><font><b/><sz val="11"/><name val="Arial"/></font></fonts><fills count="5"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FF1E1B4B"/><bgColor indexed="64"/></patternFill></fill><fill><patternFill patternType="solid"><fgColor rgb="FFF5F3FF"/><bgColor indexed="64"/></patternFill></fill><fill><patternFill patternType="solid"><fgColor rgb="FFF9FAFB"/><bgColor indexed="64"/></patternFill></fill></fills><borders count="2"><border><left/><right/><top/><bottom/><diagonal/></border><border><left/><right/><top/><bottom style="thin"><color rgb="FFE5E7EB"/></bottom><diagonal/></border></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="25"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0" applyAlignment="1"><alignment horizontal="right" readingOrder="2"/></xf><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment horizontal="right" readingOrder="2"/></xf><xf numFmtId="0" fontId="2" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf><xf numFmtId="164" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1"/><xf numFmtId="164" fontId="3" fillId="3" borderId="0" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyAlignment="1"><alignment vertical="center"/></xf><xf numFmtId="0" fontId="3" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment horizontal="right" readingOrder="2"/></xf><xf numFmtId="0" fontId="0" fillId="4" borderId="1" xfId="0" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" readingOrder="2"/></xf><xf numFmtId="164" fontId="0" fillId="4" borderId="1" xfId="0" applyNumberFormat="1" applyFill="1" applyBorder="1"/><xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="right" readingOrder="2"/></xf><xf numFmtId="0" fontId="3" fillId="3" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment vertical="center"/></xf><xf numFmtId="0" fontId="3" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment horizontal="right" readingOrder="1"/></xf><xf numFmtId="165" fontId="0" fillId="4" borderId="1" xfId="0" applyNumberFormat="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" readingOrder="2"/></xf><xf numFmtId="165" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" readingOrder="2"/></xf><xf numFmtId="165" fontId="3" fillId="0" borderId="0" xfId="0" applyNumberFormat="1" applyFont="1" applyAlignment="1"><alignment horizontal="right" readingOrder="1"/></xf><xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="top" wrapText="1" readingOrder="2"/></xf><xf numFmtId="0" fontId="0" fillId="4" borderId="1" xfId="0" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="top" wrapText="1" readingOrder="2"/></xf><xf numFmtId="166" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1"/><xf numFmtId="166" fontId="3" fillId="3" borderId="0" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyAlignment="1"><alignment vertical="center"/></xf><xf numFmtId="166" fontId="0" fillId="4" borderId="1" xfId="0" applyNumberFormat="1" applyFill="1" applyBorder="1"/><xf numFmtId="167" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1"/><xf numFmtId="167" fontId="3" fillId="3" borderId="0" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyAlignment="1"><alignment vertical="center"/></xf><xf numFmtId="167" fontId="0" fillId="4" borderId="1" xfId="0" applyNumberFormat="1" applyFill="1" applyBorder="1"/><xf numFmtId="168" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1"/><xf numFmtId="168" fontId="3" fillId="3" borderId="0" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyAlignment="1"><alignment vertical="center"/></xf><xf numFmtId="168" fontId="0" fillId="4" borderId="1" xfId="0" applyNumberFormat="1" applyFill="1" applyBorder="1"/></cellXfs><cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>"""
}
