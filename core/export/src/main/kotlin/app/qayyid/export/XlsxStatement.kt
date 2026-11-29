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

    fun build(
        shopName: String?, partyName: String, partyRole: String, currencyName: String, createdDate: String,
        remainingLabel: String, rows: List<Row>, closingMinor: Long,
        /** Balance before the first row of a period statement; 0 for a full-history statement. */
        openingMinor: Long = 0L,
        /** Optional line naming the period (the caller supplies the approved words). Adds one row under the header block. */
        periodLine: String? = null,
    ): ByteArray {
        val sheet = StringBuilder()
        val headerRow = 6 + (if (shopName.isNullOrBlank()) 0 else 1) + (if (periodLine == null) 0 else 1)
        sheet.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sheet.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sheet.append("""<sheetPr><pageSetUpPr fitToPage="1"/></sheetPr>""")
        // The header row stays visible while scrolling (frozen pane under the header).
        sheet.append("""<sheetViews><sheetView rightToLeft="1" workbookViewId="0"><pane ySplit="$headerRow" topLeftCell="A${headerRow + 1}" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        sheet.append("""<cols><col min="1" max="1" width="14" customWidth="1"/><col min="2" max="2" width="14" customWidth="1"/><col min="3" max="3" width="30" customWidth="1"/><col min="4" max="5" width="18" customWidth="1"/></cols>""")
        sheet.append("<sheetData>")
        var r = 0
        /** The cells are built AFTER the row number moves, so every cell ref matches its row (they were one row behind, "A0" first). */
        fun row(cells: () -> String) { r++; sheet.append("""<row r="$r">""").append(cells()).append("</row>") }
        fun str(col: String, text: String, style: Int = 0) = """<c r="$col$r" s="$style" t="inlineStr"><is><t xml:space="preserve">${esc(text)}</t></is></c>"""
        fun num(col: String, minor: Long, style: Int = 3) = """<c r="$col$r" s="$style"><v>${plain(minor)}</v></c>"""
        row { str("A", "كشف حساب", 1) }
        if (!shopName.isNullOrBlank()) row { str("A", "التاجر") + str("B", shopName) }
        row { str("A", partyRole) + str("B", partyName) }
        row { str("A", "العملة") + str("B", currencyName) }
        row { str("A", "تاريخ الإنشاء") + str("B", createdDate) }
        if (periodLine != null) row { str("A", periodLine) }
        r++ // blank line
        row { str("A", "التاريخ", 2) + str("B", "المرجع", 2) + str("C", "البيان", 2) + str("D", "المبلغ", 2) + str("E", remainingLabel, 2) }
        // Opening line: the balance before the first entry of this statement (0 for a full history).
        row { str("B", StatementCsv.OPENING_LABEL) + str("C", currencyName) + num("E", openingMinor) }
        for (x in rows) row { str("A", x.date) + str("B", x.reference) + str("C", x.label) + num("D", x.amountMinor) + num("E", x.balanceMinor) }
        row { str("A", remainingLabel, 1) + num("E", closingMinor, 4) }
        sheet.append("</sheetData>")
        sheet.append("""<pageSetup orientation="portrait" paperSize="9" fitToWidth="1" fitToHeight="0"/>""")
        sheet.append("</worksheet>")

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(name: String, text: String) { z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray(Charsets.UTF_8)); z.closeEntry() }
            put("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/></Types>""")
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            put("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="${esc("كشف حساب")}" sheetId="1" r:id="rId1"/></sheets></workbook>""")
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

    private const val STYLES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><fonts count="2"><font><sz val="11"/><name val="Arial"/></font><font><b/><sz val="12"/><name val="Arial"/></font></fonts><fills count="3"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FFEEE8FB"/></patternFill></fill></fills><borders count="2"><border><left/><right/><top/><bottom/><diagonal/></border><border><left style="thin"><color rgb="FF6B17CD"/></left><right style="thin"><color rgb="FF6B17CD"/></right><top style="thin"><color rgb="FF6B17CD"/></top><bottom style="thin"><color rgb="FF6B17CD"/></bottom><diagonal/></border></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="5"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/><xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/><xf numFmtId="4" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/><xf numFmtId="4" fontId="1" fillId="0" borderId="0" xfId="0" applyNumberFormat="1" applyFont="1"/></cellXfs><cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>"""
}
