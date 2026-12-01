package app.qayyid.export

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A formatted Excel statement (.xlsx) written by hand: a zip of a few XML files, no library.
 * Right-to-left sheet, Arabic labels, amounts as real numbers (two decimals, summable), text as inline strings
 * (never evaluated as formulas). One party, one currency per file, like the CSV.
 * Layout and labels follow the reference sample (كشف حساب, التاجر/العميل/المورد, العملة, تاريخ الإنشاء, المرجع).
 */
object XlsxStatement {
    class Row(val date: String, val reference: String, val label: String, val amountMinor: Long, val balanceMinor: Long)

    /** "#,##0.00" text of a minor-unit amount, to size the columns so nothing shows as ###. */
    private fun shown(minor: Long): String {
        val t = StatementCsv.amount(kotlin.math.abs(minor)); val dot = t.indexOf('.')
        val whole = t.substring(0, dot).reversed().chunked(3).joinToString(",").reversed()
        return (if (minor < 0) "-" else "") + whole + t.substring(dot)
    }

    /**
     * Columns, right to left on the RTL sheet: date | voucher | description | payment | debt | running balance.
     * A row whose effect is negative (a payment or a cancelled debt) goes in the payment column as a positive number.
     * The last row has real formulas: SUM of each amount column and the net (opening + debts - payments).
     */
    fun build(
        shopName: String?, partyName: String, partyRole: String, currencyName: String, createdDate: String,
        remainingLabel: String, rows: List<Row>, closingMinor: Long,
        /** Balance before the first row of a period statement; 0 for a full-history statement. */
        openingMinor: Long = 0L,
        /** Date shown on the opening-balance row (the first day of the period); null leaves the cell empty. */
        openingDate: String? = null,
        /** Optional line naming the period (the caller supplies the approved words). Adds one row under the header block. */
        periodLine: String? = null,
        partyPhone: String? = null,
        debtLabel: String = "دين",
        paymentLabel: String = "دفع",
        /** Small PNG shown top right, beside the title. Null: no picture. */
        logoPng: ByteArray? = null,
    ): ByteArray {
        val sheet = StringBuilder()
        // The balance before the period is the table's own first row, described "رصيد سابق" with its amount in the running
        // balance column, so the column reads 1,000.00 / 3,500.00 / 2,000.00 and nothing has to be looked up above the table.
        // It is not a movement of the period: it sits in neither SUM column, and the filter range starts below it so sorting
        // the table cannot move it. A full-history statement has no such row.
        val hasOpening = periodLine != null
        val headerRow = 7 + (if (periodLine == null) 0 else 1) // title, shop, date, party, currency, [period], blank
        val openingRow = if (hasOpening) headerRow + 1 else 0
        val firstData = headerRow + 1 + (if (hasOpening) 1 else 0)
        val lastData = firstData + rows.size - 1 // an empty statement gets an empty range
        val totalRow = lastData + 1 // total of debts; payments one row below; net below that
        // Filtering and sorting cover the period's own rows only; the opening row stays outside them.
        val filterFrom = if (rows.isEmpty()) headerRow else firstData
        val filterTo = if (rows.isEmpty()) (if (hasOpening) openingRow else headerRow) else lastData
        var wide = 17
        for (x in rows) wide = maxOf(wide, shown(x.amountMinor).length + 4, shown(x.balanceMinor).length + 4)
        wide = maxOf(wide, shown(closingMinor).length + 4, shown(openingMinor).length + 4)
        val sumW = maxOf(wide, shown(rows.sumOf { maxOf(it.amountMinor, 0L) }).length + 4, shown(rows.sumOf { maxOf(-it.amountMinor, 0L) }).length + 4)
        sheet.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sheet.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        sheet.append("""<sheetPr><pageSetUpPr fitToPage="1"/></sheetPr>""")
        // Right-to-left sheet; the header row stays visible while scrolling (frozen pane under the header).
        sheet.append("""<sheetViews><sheetView rightToLeft="1" showGridLines="0" workbookViewId="0"><pane ySplit="$headerRow" topLeftCell="A${headerRow + 1}" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        sheet.append("""<cols><col min="1" max="1" width="17" customWidth="1"/><col min="2" max="2" width="15" customWidth="1"/><col min="3" max="3" width="32" customWidth="1"/><col min="4" max="6" width="$sumW" customWidth="1"/></cols>""")
        sheet.append("<sheetData>")
        var r = 0
        /** The cells are built AFTER the row number moves, so every cell ref matches its row. */
        fun row(ht: Int? = null, cells: () -> String) { r++; sheet.append("""<row r="$r"${if (ht != null) """ ht="$ht" customHeight="1"""" else ""}>""").append(cells()).append("</row>") }
        fun str(col: String, text: String, style: Int = 0) = """<c r="$col$r" s="$style" t="inlineStr"><is><t xml:space="preserve">${esc(text)}</t></is></c>"""
        fun num(col: String, minor: Long, style: Int = 3) = """<c r="$col$r" s="$style"><v>${plain(minor)}</v></c>"""
        fun formula(col: String, f: String, v: Long, style: Int) = """<c r="$col$r" s="$style"><f>$f</f><v>${plain(v)}</v></c>"""
        // Top block: the picture sits in column A over rows 1-3; title, shop and date are bold beside it.
        row(26) { str("B", "كشف حساب", 1) }
        row(22) { str("B", shopName ?: "", 5) }
        row(22) { str("A", "تاريخ الإنشاء", 5) + str("B", createdDate, 10) } // label and date in separate cells: a lone date reads left-to-right without any bidi control characters
        row { str("A", partyRole, 5) + str("B", partyName, 5) + (if (!partyPhone.isNullOrBlank()) str("E", partyPhone, 10) else "") }
        row { str("A", "العملة", 5) + str("B", currencyName, 0) }
        if (periodLine != null) row { str("A", periodLine) }
        r++ // blank line
        row(24) { str("A", "التاريخ", 2) + str("B", "الرقم", 2) + str("C", "البيان", 2) + str("D", paymentLabel, 2) + str("E", debtLabel, 2) + str("F", remainingLabel, 2) }
        check(r == headerRow) { "header row $r, expected $headerRow" }
        if (hasOpening) row {
            str("A", openingDate ?: "", 8) + str("B", "", 8) + str("C", StatementCsv.OPENING_LABEL, 8) +
                str("D", "", 8) + str("E", "", 8) + num("F", openingMinor, 3)
        }
        check(!hasOpening || r == openingRow) { "opening row $r, expected $openingRow" }
        rows.forEachIndexed { i, x ->
            val z = i % 2 == 1 // zebra
            val tx = if (z) 6 else 8; val nm = if (z) 7 else 3
            row {
                str("A", x.date, tx) + str("B", x.reference, tx) + str("C", x.label, tx) +
                    (if (x.amountMinor < 0) num("D", -x.amountMinor, nm) else str("D", "", tx)) +
                    (if (x.amountMinor >= 0) num("E", x.amountMinor, nm) else str("E", "", tx)) + num("F", x.balanceMinor, nm)
            }
        }
        val debts = rows.sumOf { maxOf(it.amountMinor, 0L) }; val pays = rows.sumOf { maxOf(-it.amountMinor, 0L) }
        // Total row: real formulas. Net = opening + debts - payments, the same number as the last running balance.
        val openRef = if (hasOpening) "F$openingRow" else "0"
        val sumFrom = if (rows.isEmpty()) headerRow else firstData // an empty statement sums the (text) header cell: 0, never a reversed range
        row(24) { str("A", "", 9) + str("B", "", 9) + str("C", "إجمالي $debtLabel", 9) + str("D", "", 9) + formula("E", "SUM(E$sumFrom:E$lastData)", debts, 4) + str("F", "", 9) }
        row(24) { str("A", "", 9) + str("B", "", 9) + str("C", "إجمالي $paymentLabel", 9) + formula("D", "SUM(D$sumFrom:D$lastData)", pays, 4) + str("E", "", 9) + str("F", "", 9) }
        row(24) { str("A", "", 9) + str("B", "", 9) + str("C", remainingLabel, 9) + str("D", "", 9) + str("E", "", 9) + formula("F", "$openRef+E$totalRow-D${totalRow + 1}", openingMinor + debts - pays, 4) }
        sheet.append("</sheetData>")
        sheet.append("""<autoFilter ref="A$filterFrom:F$filterTo"/>""")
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
            put("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="${esc(sheetName)}" sheetId="1" r:id="rId1"/></sheets><definedNames><definedName name="_xlnm._FilterDatabase" localSheetId="0" hidden="1">'${esc(sheetName)}'!${'$'}A${'$'}$filterFrom:${'$'}F${'$'}$filterTo</definedName></definedNames></workbook>""")
            put("xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
            put("xl/styles.xml", STYLES)
            put("xl/worksheets/sheet1.xml", sheet.toString())
            if (logoPng != null) {
                put("xl/worksheets/_rels/sheet1.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing" Target="../drawings/drawing1.xml"/></Relationships>""")
                put("xl/drawings/_rels/drawing1.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/image1.png"/></Relationships>""")
                // 64 x 64 px picture (609600 EMU) anchored on A1 (the right-most cell of the RTL sheet), moves with cells.
                put("xl/drawings/drawing1.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><xdr:wsDr xmlns:xdr="http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><xdr:oneCellAnchor><xdr:from><xdr:col>0</xdr:col><xdr:colOff>76200</xdr:colOff><xdr:row>0</xdr:row><xdr:rowOff>38100</xdr:rowOff></xdr:from><xdr:ext cx="609600" cy="609600"/><xdr:pic><xdr:nvPicPr><xdr:cNvPr id="2" name="Qayyid" descr="Qayyid logo"/><xdr:cNvPicPr><a:picLocks noChangeAspect="1"/></xdr:cNvPicPr></xdr:nvPicPr><xdr:blipFill><a:blip xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" r:embed="rId1"/><a:stretch><a:fillRect/></a:stretch></xdr:blipFill><xdr:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="609600" cy="609600"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></xdr:spPr></xdr:pic><xdr:clientData/></xdr:oneCellAnchor></xdr:wsDr>""")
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
    )

    fun buildCombined(
        shopName: String?,
        partyName: String,
        partyRole: String,
        createdDate: String,
        remainingLabel: String,
        sections: List<CurrencySection>,
        periodLine: String? = null,
        /** Date shown on each section's opening-balance row (the first day of the period); null leaves the cell empty. */
        openingDate: String? = null,
        partyPhone: String? = null,
        debtLabel: String = "دين",
        paymentLabel: String = "دفع",
    ): ByteArray {
        val sheet = StringBuilder()
        val hasOpening = periodLine != null
        var wide = 17
        for (sec in sections) {
            wide = maxOf(wide, shown(sec.openingMinor).length + 4, shown(sec.closingMinor).length + 4)
            for (x in sec.rows) wide = maxOf(wide, shown(x.amountMinor).length + 4, shown(x.balanceMinor).length + 4)
        }
        sheet.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sheet.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        sheet.append("""<sheetPr><pageSetUpPr fitToPage="1"/></sheetPr>""")
        sheet.append("""<sheetViews><sheetView rightToLeft="1" showGridLines="0" workbookViewId="0"/></sheetViews>""")
        sheet.append("""<cols><col min="1" max="1" width="17" customWidth="1"/><col min="2" max="2" width="15" customWidth="1"/><col min="3" max="3" width="32" customWidth="1"/><col min="4" max="6" width="$wide" customWidth="1"/></cols>""")
        sheet.append("<sheetData>")
        var r = 0
        fun row(ht: Int? = null, cells: () -> String) { r++; sheet.append("""<row r="$r"${if (ht != null) """ ht="$ht" customHeight="1"""" else ""}>""").append(cells()).append("</row>") }
        fun str(col: String, text: String, style: Int = 0) = """<c r="$col$r" s="$style" t="inlineStr"><is><t xml:space="preserve">${esc(text)}</t></is></c>"""
        fun num(col: String, minor: Long, style: Int = 3) = """<c r="$col$r" s="$style"><v>${plain(minor)}</v></c>"""
        fun formula(col: String, f: String, v: Long, style: Int) = """<c r="$col$r" s="$style"><f>$f</f><v>${plain(v)}</v></c>"""

        row(26) { str("A", "كشف حساب كلي", 1) }
        row(22) { str("A", shopName ?: "", 5) }
        row(22) { str("A", "تاريخ الإنشاء", 5) + str("B", createdDate, 10) }
        row { str("A", partyRole, 5) + str("B", partyName, 5) + (if (!partyPhone.isNullOrBlank()) str("E", partyPhone, 10) else "") }
        row { str("A", "العملات", 5) + str("B", sections.joinToString(" · ") { it.currencyName }, 0) }
        if (periodLine != null) row { str("A", periodLine) }

        r++ // blank line
        row(24) { str("A", "ملخص $remainingLabel", 2) + str("B", "العملة", 2) + str("C", "الرصيد النهائي", 2) }
        for (sec in sections) {
            row { str("A", sec.currencyCode, 9) + str("B", sec.currencyName, 9) + num("C", sec.closingMinor, 4) }
        }

        for (sec in sections) {
            r++ // blank separator
            row(24) { str("A", "العملة: ${sec.currencyName}", 1) }
            row(24) { str("A", "التاريخ", 2) + str("B", "الرقم", 2) + str("C", "البيان", 2) + str("D", paymentLabel, 2) + str("E", debtLabel, 2) + str("F", remainingLabel, 2) }
            val secHeaderRow = r
            // the balance before the period is this section's first table row, the same shape as the single-currency sheet
            val secOpenRow = if (hasOpening) {
                row {
                    str("A", openingDate ?: "", 8) + str("B", "", 8) + str("C", StatementCsv.OPENING_LABEL, 8) +
                        str("D", "", 8) + str("E", "", 8) + num("F", sec.openingMinor, 3)
                }
                r
            } else 0
            val secFirst = secHeaderRow + 1 + (if (hasOpening) 1 else 0)
            sec.rows.forEachIndexed { i, x ->
                val z = i % 2 == 1
                val tx = if (z) 6 else 8; val nm = if (z) 7 else 3
                row {
                    str("A", x.date, tx) + str("B", x.reference, tx) + str("C", x.label, tx) +
                        (if (x.amountMinor < 0) num("D", -x.amountMinor, nm) else str("D", "", tx)) +
                        (if (x.amountMinor >= 0) num("E", x.amountMinor, nm) else str("E", "", tx)) + num("F", x.balanceMinor, nm)
                }
            }
            val secLast = secFirst + sec.rows.size - 1
            val debts = sec.rows.sumOf { maxOf(it.amountMinor, 0L) }
            val pays = sec.rows.sumOf { maxOf(-it.amountMinor, 0L) }
            val openRef = if (hasOpening) "F$secOpenRow" else "0"
            val sumFrom = if (sec.rows.isEmpty()) secHeaderRow else secFirst
            row(24) { str("A", "", 9) + str("B", "", 9) + str("C", "إجمالي $debtLabel", 9) + str("D", "", 9) + formula("E", "SUM(E$sumFrom:E$secLast)", debts, 4) + str("F", "", 9) }
            val debtTotRow = r
            row(24) { str("A", "", 9) + str("B", "", 9) + str("C", "إجمالي $paymentLabel", 9) + formula("D", "SUM(D$sumFrom:D$secLast)", pays, 4) + str("E", "", 9) + str("F", "", 9) }
            val payTotRow = r
            row(24) { str("A", "", 9) + str("B", "", 9) + str("C", "$remainingLabel (${sec.currencyName})", 9) + str("D", "", 9) + str("E", "", 9) + formula("F", "$openRef+E$debtTotRow-D$payTotRow", sec.openingMinor + debts - pays, 4) }
        }

        sheet.append("</sheetData>")
        sheet.append("""<pageSetup orientation="portrait" paperSize="9" fitToWidth="1" fitToHeight="0"/>""")
        sheet.append("</worksheet>")

        val sheetName = "كشف حساب كلي"
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(name: String, text: String) { z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray(Charsets.UTF_8)); z.closeEntry() }
            put("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/></Types>""")
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            put("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="${esc(sheetName)}" sheetId="1" r:id="rId1"/></sheets></workbook>""")
            put("xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
            put("xl/styles.xml", STYLES)
            put("xl/worksheets/sheet1.xml", sheet.toString())
        }
        return out.toByteArray()
    }

    /** 1250 -> "12.5"-free plain decimal "12.50" (Excel reads it as a number; the cell format shows 2 decimals with grouping). */
    internal fun plain(units: Long): String = StatementCsv.amount(units)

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

    /** 10 bold text read left-to-right (phone, date: spaces and a leading + stay in order, no bidi control characters). 0 plain, 1 title, 2 header (white on #1E1B4B), 3 number, 4 total number, 5 bold text, 6/7 zebra text/number, 8 text with hairline, 9 total text. Numbers use #,##0.00 (numFmt 164). */
    private const val STYLES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><numFmts count="1"><numFmt numFmtId="164" formatCode="#,##0.00"/></numFmts><fonts count="4"><font><sz val="11"/><name val="Arial"/></font><font><b/><sz val="16"/><color rgb="FF1E1B4B"/><name val="Arial"/></font><font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Arial"/></font><font><b/><sz val="11"/><name val="Arial"/></font></fonts><fills count="5"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FF1E1B4B"/><bgColor indexed="64"/></patternFill></fill><fill><patternFill patternType="solid"><fgColor rgb="FFF5F3FF"/><bgColor indexed="64"/></patternFill></fill><fill><patternFill patternType="solid"><fgColor rgb="FFF9FAFB"/><bgColor indexed="64"/></patternFill></fill></fills><borders count="2"><border><left/><right/><top/><bottom/><diagonal/></border><border><left/><right/><top/><bottom style="thin"><color rgb="FFE5E7EB"/></bottom><diagonal/></border></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="11"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0" applyAlignment="1"><alignment horizontal="right" readingOrder="2"/></xf><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment horizontal="right" readingOrder="2"/></xf><xf numFmtId="0" fontId="2" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf><xf numFmtId="164" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1"/><xf numFmtId="164" fontId="3" fillId="3" borderId="0" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyAlignment="1"><alignment vertical="center"/></xf><xf numFmtId="0" fontId="3" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment horizontal="right" readingOrder="2"/></xf><xf numFmtId="0" fontId="0" fillId="4" borderId="1" xfId="0" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" readingOrder="2"/></xf><xf numFmtId="164" fontId="0" fillId="4" borderId="1" xfId="0" applyNumberFormat="1" applyFill="1" applyBorder="1"/><xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="right" readingOrder="2"/></xf><xf numFmtId="0" fontId="3" fillId="3" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment vertical="center"/></xf><xf numFmtId="0" fontId="3" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment horizontal="right" readingOrder="1"/></xf></cellXfs><cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>"""
}
