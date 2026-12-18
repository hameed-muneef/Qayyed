package app.qayyid.data

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import app.qayyid.P
import app.qayyid.S
import app.qayyid.export.StatementCsv
import app.qayyid.export.Unsigned
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Exports Cashbook reports (manual cash entries + auto-synced customer/supplier payments)
 * in PDF, Excel (.xlsx), CSV, and Plain Text (.txt), supporting either one currency or all currencies combined.
 */
object CashbookExport {
    private const val W = 595
    private const val H = 842
    private const val M = 36
    private const val CW = W - 2 * M
    private const val FOOTER = "تم إنشاء هذا التقرير آلياً بواسطة تطبيق قيّد (Qayyid)"

    /**
     * The period line a custom-period file carries.
     *
     * «فترة مخصصة» alone does not say which days it covers, so two files built for two different ranges were identical on
     * the cover and in the header. The dates go into the label itself because the label is the one line every format
     * prints: plain text, the cover, the xlsx summary rows and the PDF. Fateh's release-candidate review, 14 Dec 2026.
     *
     * A range with only one end says only that end; with neither end there is nothing to say and the label is the plain
     * preset word.
     */
    fun customPeriodLabel(base: String, fromIso: String?, toIso: String?): String {
        val from = fromIso?.takeIf { it.isNotBlank() }
        val to = toIso?.takeIf { it.isNotBlank() }
        return when {
            from != null && to != null -> "$base · ${S.periodFrom} ${StatementCsv.dateText(from)} ${S.periodTo} ${StatementCsv.dateText(to)}"
            from != null -> "$base · ${S.periodFrom} ${StatementCsv.dateText(from)}"
            to != null -> "$base · ${S.periodTo} ${StatementCsv.dateText(to)}"
            else -> base
        }
    }

    /**
     * The figure with its currency, and never a sign: direction is carried by the row's word (مدخول / مصروف) or by
     * [netWords] on a total. A negative cannot print a minus here even if one is passed by mistake.
     */
    private fun fmtAmount(minor: Long, cur: String): String {
        // The app's one amount rule, in its readable shape: the currency's own decimals, no sign, grouped thousands.
        val num = app.qayyid.domain.amountText(kotlin.math.abs(minor), app.qayyid.domain.Currencies.exponent(cur))
        return "$num ${S.currencyShort(cur)}"
    }

    /** "فائض 5,000 ر.ي" / "عجز 5,000 ر.ي", and at zero the figure alone. */
    private fun netWords(minor: Long, cur: String): String = when {
        minor > 0L -> S.cashSurplus + " " + fmtAmount(minor, cur)
        minor < 0L -> S.cashDeficit + " " + fmtAmount(minor, cur)
        else -> fmtAmount(0L, cur)
    }

    /**
     * The machine shape of an amount in the cashbook files: no thousands separator, no decimal part when the fraction is
     * zero, exactly two digits when it is not. One rule for the whole app, so this asks [app.qayyid.domain.amountText]
     * instead of counting digits of its own; the strings it returns are the ones this function always returned
     * (12000, 12000.50, 0, -12000.50), and CashbookExportAmountShapeTest pins them and proves the two agree.
     */
    internal fun plainDecimal(minor: Long, currency: String): String =
        app.qayyid.domain.amountText(minor, app.qayyid.domain.Currencies.exponent(currency), grouped = false)

    /** The book's own base currency; a book with none is refused rather than given a code that may not be its own. */
    internal fun reportBase(ledger: Snapshot): String {
        val base = ledger.displayBase
        check(base.isNotEmpty()) { "this book has no currency to report in" }
        return base
    }

    /**
     * The currencies a report covers. A book with none falls back to its own base currency, never a fixed code that may not be
     * this ledger's; a book that has no base either has nothing to report in, and that is refused rather than guessed.
     */
    internal fun targetCurrencies(ledger: Snapshot, cash: CashbookSnapshot, currencyOrAll: String): List<String> {
        val all = CashbookAggregator.currencies(ledger, cash).ifEmpty { listOf(reportBase(ledger)) }
        if (currencyOrAll != "ALL") return listOf(currencyOrAll)
        // Only currencies that actually hold a manual or ledger row. A report used to carry a section for every currency the
        // cashbook offers, so an "ALL" export could be several empty sections - pages of headings with no money under them.
        // A cancelled row is still a record: it is shown, struck through, in the report, so its currency belongs here.
        // If no currency holds anything at all, the report names the book's currencies rather than coming out with no section.
        val unified = CashbookAggregator.unifiedItems(ledger, cash)
        val withRows = all.filter { c -> unified.any { it.currency == c } }
        val curs = withRows.ifEmpty { all }
        return if (curs.size > 1) curs else listOf(curs.first())
    }

    private fun baseName(currencyOrAll: String, today: String): String {
        val suffix = if (currencyOrAll == "ALL") "ALL" else currencyOrAll
        return "تقرير-الصندوق-$suffix-$today"
    }

    /**
     * Where a cashbook row came from. The business book names the party a customer or a supplier; the personal book has neither,
     * so its automatic rows say only that they were made automatically. Naming the wrong noun in a personal report is worse than
     * naming none, and the owner's own pair for that book is his to choose before it appears here. [ledger] decides, because the
     * book a report belongs to is the ledger's, never the mode the screen happens to be in.
     */
    internal fun sourceLabel(ledger: Snapshot, s: CashSource): String = when (s) {
        CashSource.MANUAL -> "يدوي"
        CashSource.AUTO_CUSTOMER -> if (ledger.business == null) "تلقائي" else "تلقائي · " + S.kindCustomer
        CashSource.AUTO_SUPPLIER -> if (ledger.business == null) "تلقائي" else "تلقائي · " + S.kindSupplier
    }

    private fun xmlClean(t: String): String = buildString {
        var i = 0
        while (i < t.length) {
            val c = t[i]
            when {
                Character.isHighSurrogate(c) -> if (i + 1 < t.length && Character.isLowSurrogate(t[i + 1])) { append(c).append(t[i + 1]); i++ }
                Character.isLowSurrogate(c) -> {}
                c.code < 0x20 && c != '\t' && c != '\n' && c != '\r' -> {}
                c == '\uFFFE' || c == '\uFFFF' -> {}
                else -> append(c)
            }
            i++
        }
    }

    /** CSV injection guard for user text (category, note, party name): a cell Excel could read as a formula gets a leading apostrophe. Numbers are not passed through here. */
    private fun guardText(t: String): String = if (t.isNotEmpty() && t[0] in "=+-@\t\r") "'" + t else t

    private fun csvCell(v: String): String =
        if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v

    /** XML 1.0 forbids C0 controls (except tab, LF, CR), lone surrogates and U+FFFE/U+FFFF: one in a note would make the whole .xlsx unreadable, so they are dropped. */
    private fun xmlEsc(v: String): String = xmlClean(v)
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    fun plainText(
        ledger: Snapshot,
        cash: CashbookSnapshot,
        currencyOrAll: String,
        periodLabel: String,
        fromIso: String?,
        toIso: String?,
        today: String,
        filter: CashbookFilter = CashbookFilter(),
    ): String {
        val allItems = CashbookAggregator.unifiedItems(ledger, cash)
        val curs = targetCurrencies(ledger, cash, currencyOrAll)
        val isAll = curs.size > 1
        val shop = ledger.business?.name ?: S.appName
        val sb = StringBuilder()
        sb.appendLine("${if (isAll) S.cashCombinedReportTitle else S.cashReportTitle} — $shop")
        sb.appendLine("الفترة: $periodLabel")
        sb.appendLine("العملة: ${if (isAll) curs.joinToString(" · ") { S.currencyName(it) } else S.currencyName(curs.first())}")
        sb.appendLine("التاريخ: $today")
        sb.appendLine("────────────────────────")
        curs.forEachIndexed { idx, cur ->
            if (idx > 0) sb.appendLine("────────────────────────")
            val sum = CashbookAggregator.summarize(allItems, cur, fromIso, toIso, filter)
            if (isAll) sb.appendLine("【 ${S.currencyName(cur)} 】")
            sb.appendLine("${S.cashTotalIncome}: ${fmtAmount(sum.incomeMinor, cur)}")
            sb.appendLine("${S.cashTotalExpense}: ${fmtAmount(sum.expenseMinor, cur)}")
            sb.appendLine("${S.cashNetTitle}: ${netWords(sum.netMinor, cur)}")
            if (sum.items.isEmpty()) {
                sb.appendLine(S.cashEmptyPeriod)
            } else {
                sb.appendLine("الحركات (${sum.items.size}):")
                for (it in sum.items) {
                    val kindWord = if (it.kind == CashKind.INCOME) S.cashIncomeWord else S.cashExpenseWord
                    // A cancelled payment is listed (never counted in the totals above) and says so, same wording as the statements.
                    val title = (if (it.partyName != null) "${it.category} (${it.partyName})" else it.category) + if (it.cancelled) " - ${S.cancelled}" else ""
                    val note = it.note?.let { n -> " — $n" } ?: ""
                    sb.appendLine("${StatementCsv.dateText(it.dateIso)} | $title | $kindWord ${fmtAmount(it.amountMinor, cur)}$note")
                }
            }
        }
        sb.appendLine("────────────────────────")
        sb.append(if (ledger.business == null) P.cashAutoBadge else S.cashAutoSyncBadge)
        return sb.toString()
    }

    fun coverText(
        ledger: Snapshot,
        cash: CashbookSnapshot,
        currencyOrAll: String,
        periodLabel: String,
        fromIso: String?,
        toIso: String?,
        fmtLabel: String,
        filter: CashbookFilter = CashbookFilter(),
    ): String {
        val allItems = CashbookAggregator.unifiedItems(ledger, cash)
        val curs = targetCurrencies(ledger, cash, currencyOrAll)
        val shop = ledger.business?.name ?: S.appName
        val summaries = curs.joinToString(" | ") { cur ->
            val sum = CashbookAggregator.summarize(allItems, cur, fromIso, toIso, filter)
            "${S.currencyShort(cur)}: صافي ${netWords(sum.netMinor, cur)}"
        }
        return "${S.cashReportTitle} — $shop\nالفترة: $periodLabel\nالصيغة: $fmtLabel\n$summaries"
    }

    fun txt(
        ledger: Snapshot,
        cash: CashbookSnapshot,
        currencyOrAll: String,
        periodLabel: String,
        fromIso: String?,
        toIso: String?,
        today: String,
        filter: CashbookFilter = CashbookFilter(),
    ): StatementFile {
        val text = plainText(ledger, cash, currencyOrAll, periodLabel, fromIso, toIso, today, filter)
        return StatementFile("${baseName(currencyOrAll, today)}.txt", text.toByteArray(Charsets.UTF_8))
    }

    fun csv(
        ledger: Snapshot,
        cash: CashbookSnapshot,
        currencyOrAll: String,
        periodLabel: String,
        fromIso: String?,
        toIso: String?,
        today: String,
        filter: CashbookFilter = CashbookFilter(),
    ): StatementFile {
        val allItems = CashbookAggregator.unifiedItems(ledger, cash)
        val curs = targetCurrencies(ledger, cash, currencyOrAll)
        val lines = ArrayList<String>()
        lines += listOf("العملة", "التاريخ", "النوع", "التصنيف", "المصدر", "الاسم / ملاحظة",
            S.cashIncomeWord, S.cashExpenseWord, S.cashNetTitle, S.cashNetState).joinToString(",") { csvCell(it) }
        for (cur in curs) {
            val sum = CashbookAggregator.summarize(allItems, cur, fromIso, toIso, filter)
            for (it in sum.items) {
                val isInc = it.kind == CashKind.INCOME
                val detail = listOfNotNull(it.partyName, it.note).joinToString(" - ")
                // Both figures are positive and one of the two cells is empty: the column says which way the money went.
                lines += listOf(
                    cur,
                    StatementCsv.dateText(it.dateIso),
                    if (isInc) S.cashIncomeWord else S.cashExpenseWord,
                    guardText(it.category + if (it.cancelled) " - ${S.cancelled}" else ""),
                    sourceLabel(ledger, it.source),
                    guardText(detail),
                    if (isInc) plainDecimal(it.amountMinor, cur) else "",
                    if (isInc) "" else plainDecimal(it.amountMinor, cur),
                    "",
                    "",
                ).joinToString(",") { csvCell(it) }
            }
            lines += listOf(cur, "", "ملخص", S.cashTotalIncome, periodLabel, "", plainDecimal(sum.incomeMinor, cur), "", "", "").joinToString(",") { csvCell(it) }
            lines += listOf(cur, "", "ملخص", S.cashTotalExpense, periodLabel, "", "", plainDecimal(sum.expenseMinor, cur), "", "").joinToString(",") { csvCell(it) }
            // The net has its own column, as a figure without a sign, and its word sits beside it. It is never placed in
            // the income or the expense column, so summing either column cannot count it twice.
            lines += listOf(cur, "", "ملخص", S.cashNetTitle, periodLabel, "", "", "",
                plainDecimal(Unsigned.magnitude(sum.netMinor), cur),
                if (sum.netMinor > 0L) S.cashSurplus else if (sum.netMinor < 0L) S.cashDeficit else "").joinToString(",") { csvCell(it) }
        }
        val bytes = ("\uFEFF" + lines.joinToString("\r\n")).toByteArray(Charsets.UTF_8)
        return StatementFile("${baseName(currencyOrAll, today)}.csv", bytes)
    }

    fun xlsx(
        ledger: Snapshot,
        cash: CashbookSnapshot,
        currencyOrAll: String,
        periodLabel: String,
        fromIso: String?,
        toIso: String?,
        today: String,
        filter: CashbookFilter = CashbookFilter(),
    ): StatementFile {
        val allItems = CashbookAggregator.unifiedItems(ledger, cash)
        val curs = targetCurrencies(ledger, cash, currencyOrAll)
        val shop = ledger.business?.name ?: S.appName
        val rowsXml = StringBuilder()
        var rowNum = 1

        fun colRef(idx: Int): String = ('A' + idx).toString() + rowNum
        fun addRow(cells: List<Pair<String, Boolean>>, style: Int = 0) {
            rowsXml.append("""<row r="$rowNum">""")
            cells.forEachIndexed { idx, (value, isNum) ->
                val ref = colRef(idx)
                val sAttr = if (style > 0) """ s="$style"""" else ""
                if (isNum) {
                    rowsXml.append("""<c r="$ref"$sAttr><v>$value</v></c>""")
                } else {
                    rowsXml.append("""<c r="$ref" t="inlineStr"$sAttr><is><t>${xmlEsc(value)}</t></is></c>""")
                }
            }
            rowsXml.append("</row>")
            rowNum++
        }

        addRow(listOf("${S.cashReportTitle} — $shop" to false), style = 1)
        addRow(listOf("الفترة: $periodLabel" to false, "التاريخ: $today" to false))
        addRow(listOf("" to false))
        addRow(
            listOf(
                "العملة" to false,
                "التاريخ" to false,
                "النوع" to false,
                "التصنيف" to false,
                "المصدر" to false,
                "البيان" to false,
                S.cashIncomeWord to false,
                S.cashExpenseWord to false,
                S.cashNetTitle to false,
                S.cashNetState to false,
            ),
            style = 1,
        )
        for (cur in curs) {
            val sum = CashbookAggregator.summarize(allItems, cur, fromIso, toIso, filter)
            for (it in sum.items) {
                val isInc = it.kind == CashKind.INCOME
                val detail = listOfNotNull(it.partyName, it.note).joinToString(" - ")
                addRow(
                    listOf(
                        S.currencyName(cur) to false,
                        StatementCsv.dateText(it.dateIso) to false,
                        (if (isInc) S.cashIncomeWord else S.cashExpenseWord) to false,
                        (it.category + if (it.cancelled) " - ${S.cancelled}" else "") to false,
                        sourceLabel(ledger, it.source) to false,
                        detail to false,
                        (if (isInc) plainDecimal(it.amountMinor, cur) else "") to true,
                        (if (isInc) "" else plainDecimal(it.amountMinor, cur)) to true,
                        "" to true,
                        "" to false,
                    ),
                )
            }
            addRow(listOf(S.currencyName(cur) to false, "" to false, "ملخص" to false, S.cashTotalIncome to false, "" to false, "" to false, plainDecimal(sum.incomeMinor, cur) to true, "" to true, "" to true, "" to false), style = 1)
            addRow(listOf(S.currencyName(cur) to false, "" to false, "ملخص" to false, S.cashTotalExpense to false, "" to false, "" to false, "" to true, plainDecimal(sum.expenseMinor, cur) to true, "" to true, "" to false), style = 1)
            addRow(listOf(S.currencyName(cur) to false, "" to false, "ملخص" to false, S.cashNetTitle to false, "" to false, "" to false,
                "" to true,
                "" to true,
                plainDecimal(Unsigned.magnitude(sum.netMinor), cur) to true,
                (if (sum.netMinor > 0L) S.cashSurplus else if (sum.netMinor < 0L) S.cashDeficit else "") to false), style = 1)
            addRow(listOf("" to false))
        }

        val sheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<sheetViews><sheetView rightToLeft="1" workbookViewId="0"/></sheetViews>
<cols><col min="1" max="1" width="16" customWidth="1"/><col min="2" max="2" width="13" customWidth="1"/><col min="3" max="3" width="11" customWidth="1"/><col min="4" max="4" width="18" customWidth="1"/><col min="5" max="5" width="16" customWidth="1"/><col min="6" max="6" width="26" customWidth="1"/><col min="7" max="10" width="13" customWidth="1"/></cols>
<sheetData>$rowsXml</sheetData>
</worksheet>"""

        val stylesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<fonts count="2"><font><sz val="11"/><name val="Arial"/></font><font><b/><sz val="11"/><name val="Arial"/></font></fonts>
<fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills>
<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="2"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/></cellXfs>
</styleSheet>"""

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
</Types>"""

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

        val wbXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheets><sheet name="الصندوق" sheetId="1" r:id="rId1"/></sheets>
</workbook>"""

        val wbRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { z ->
            fun put(name: String, xml: String) {
                z.putNextEntry(ZipEntry(name))
                z.write(xml.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
            put("[Content_Types].xml", contentTypes)
            put("_rels/.rels", rootRels)
            put("xl/workbook.xml", wbXml)
            put("xl/_rels/workbook.xml.rels", wbRels)
            put("xl/styles.xml", stylesXml)
            put("xl/worksheets/sheet1.xml", sheetXml)
        }
        return StatementFile("${baseName(currencyOrAll, today)}.xlsx", baos.toByteArray())
    }

    fun pdf(
        ledger: Snapshot,
        cash: CashbookSnapshot,
        currencyOrAll: String,
        periodLabel: String,
        fromIso: String?,
        toIso: String?,
        today: String,
        filter: CashbookFilter = CashbookFilter(),
    ): StatementFile {
        val allItems = CashbookAggregator.unifiedItems(ledger, cash)
        val curs = targetCurrencies(ledger, cash, currencyOrAll)
        val shop = ledger.business?.name ?: S.appName
        val out = ByteArrayOutputStream()
        val doc = PdfDocument()
        val ink = Color.rgb(0x14, 0x20, 0x28)
        val grey = Color.rgb(0x55, 0x64, 0x70)
        val navy = Color.rgb(0x1C, 0x2D, 0x3A)
        val teal = Color.rgb(0x2A, 0x7B, 0x76)
        val rust = Color.rgb(0xB8, 0x54, 0x50)
        val hair = Color.rgb(0xE2, 0xE8, 0xEC)
        val zebra = Color.rgb(0xF7, 0xFA, 0xF9)
        val bottom = H - M - 32f
        val fill = Paint().apply { style = Paint.Style.FILL; isAntiAlias = true }
        val stroke = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 0.8f; color = hair }

        fun tp(size: Float, color: Int, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = if (bold) (StatementBranding.bold ?: Typeface.DEFAULT_BOLD) else (StatementBranding.regular ?: Typeface.DEFAULT)
        }

        var pageNo = 0
        var page: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var y = 0f

        fun drawText(s: String, x: Float, w: Int, p: TextPaint, ltr: Boolean = false, right: Boolean = true, atY: Float = y): Float {
            val align = if (right == ltr) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
            val lay = StaticLayout.Builder.obtain(s, 0, s.length, p, w.coerceAtLeast(1))
                .setAlignment(align)
                .setTextDirection(if (ltr) TextDirectionHeuristics.LTR else TextDirectionHeuristics.RTL)
                .setMaxLines(2)
                .setEllipsize(android.text.TextUtils.TruncateAt.END)
                .build()
            canvas!!.save()
            canvas!!.translate(x, atY)
            lay.draw(canvas!!)
            canvas!!.restore()
            return lay.height.toFloat()
        }

        fun finishPage() {
            val c = canvas ?: return
            val fy = (H - M - 14).toFloat()
            c.drawLine(M.toFloat(), fy - 8f, (W - M).toFloat(), fy - 8f, stroke)
            val iconSz = 12f
            StatementBranding.logo?.let { c.drawBitmap(it, null, RectF(W - M - iconSz, fy - 1f, W - M.toFloat(), fy - 1f + iconSz * it.height / it.width), null) }
            drawText(FOOTER, M + 80f, CW - 80 - iconSz.toInt() - 6, tp(8.5f, grey), atY = fy)
            drawText("صفحة $pageNo", M.toFloat(), 76, tp(8.5f, grey), right = false, atY = fy)
            doc.finishPage(page!!)
            page = null
            canvas = null
        }

        fun startPage() {
            finishPage()
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create())
            canvas = page!!.canvas
            y = M.toFloat()
            if (pageNo == 1) {
                fill.color = navy
                canvas!!.drawRoundRect(RectF(M.toFloat(), y, (W - M).toFloat(), y + 66f), 10f, 10f, fill)
                val logo = StatementBranding.logo
                val ls = 32f
                if (logo != null) {
                    canvas!!.drawBitmap(logo, null, RectF(W - M - 14f - ls, y + 17f, W - M - 14f, y + 17f + ls * logo.height / logo.width), null)
                }
                val titleW = CW - 28 - (if (logo != null) ls.toInt() + 10 else 0)
                drawText(if (curs.size > 1) S.cashCombinedReportTitle else S.cashReportTitle, M + 14f, titleW, tp(15f, Color.WHITE, true), atY = y + 12f)
                drawText("$shop · الفترة: $periodLabel · $today", M + 14f, titleW, tp(9.5f, Color.rgb(0xCB, 0xD5, 0xE1)), atY = y + 38f)
                y += 78f
            }
        }

        val colW = intArrayOf(72, 118, 128, 95, 110) // date, category, detail, source, amount = 523
        fun colX(i: Int): Float {
            var x = (W - M).toFloat()
            for (k in 0..i) x -= colW[k]
            return x
        }

        fun drawTableHeader() {
            if (y + 28f > bottom) startPage()
            fill.color = navy
            canvas!!.drawRect(M.toFloat(), y, (W - M).toFloat(), y + 24f, fill)
            val hp = tp(9.5f, Color.WHITE, true)
            val headers = arrayOf("التاريخ", "التصنيف", "البيان", "المصدر", "المبلغ")
            headers.forEachIndexed { i, h ->
                drawText(h, colX(i) + 5f, colW[i] - 10, hp, atY = y + 6f)
            }
            y += 26f
        }

        startPage()
        for (cur in curs) {
            val sum = CashbookAggregator.summarize(allItems, cur, fromIso, toIso, filter)
            if (y + 84f > bottom) startPage()

            // Summary strip for currency
            fill.color = Color.rgb(0xF1, 0xF5, 0xF9)
            canvas!!.drawRoundRect(RectF(M.toFloat(), y, (W - M).toFloat(), y + 50f), 8f, 8f, fill)
            drawText("ملخص الصندوق — ${S.currencyName(cur)}", M + 10f, CW - 20, tp(11f, navy, true), atY = y + 6f)
            val third = (CW - 24) / 3
            drawText("${S.cashTotalIncome}: ${fmtAmount(sum.incomeMinor, cur)}", (W - M - 12 - third).toFloat(), third, tp(9.5f, teal, true), atY = y + 27f)
            drawText("${S.cashTotalExpense}: ${fmtAmount(sum.expenseMinor, cur)}", (W - M - 12 - 2 * third).toFloat(), third, tp(9.5f, rust, true), atY = y + 27f)
            drawText("${S.cashNetTitle}: ${netWords(sum.netMinor, cur)}", (M + 12).toFloat(), third, tp(9.5f, if (sum.netMinor >= 0) teal else rust, true), atY = y + 27f)
            y += 58f

            drawTableHeader()
            if (sum.items.isEmpty()) {
                drawText(S.cashEmptyPeriod, M + 8f, CW - 16, tp(10f, grey), atY = y + 6f)
                y += 28f
            } else {
                sum.items.forEachIndexed { idx, it ->
                    if (y + 26f > bottom) {
                        startPage()
                        drawTableHeader()
                    }
                    if (idx % 2 == 1) {
                        fill.color = zebra
                        canvas!!.drawRect(M.toFloat(), y, (W - M).toFloat(), y + 23f, fill)
                    }
                    val isInc = it.kind == CashKind.INCOME
                    val detail = listOfNotNull(it.partyName, it.note).joinToString(" · ").ifBlank { "—" }
                    val kindWord = if (isInc) S.cashIncomeWord else S.cashExpenseWord
                    drawText(StatementCsv.dateText(it.dateIso), colX(0) + 5f, colW[0] - 10, tp(8.8f, grey), ltr = true, atY = y + 5f)
                    drawText(it.category, colX(1) + 5f, colW[1] - 10, tp(9f, ink, true), atY = y + 5f)
                    drawText(detail, colX(2) + 5f, colW[2] - 10, tp(8.8f, grey), atY = y + 5f)
                    drawText(sourceLabel(ledger, it.source), colX(3) + 5f, colW[3] - 10, tp(8.5f, grey), atY = y + 5f)
                    // Word on the right of the column, figure on the left: two draws, so the word can never be glued to
                    // the number and the number never carries a sign.
                    drawText(kindWord, colX(4) + 5f, 40, tp(8.5f, grey), atY = y + 6f)
                    drawText(fmtAmount(it.amountMinor, cur), colX(4) + 5f, colW[4] - 52, tp(9f, if (isInc) teal else rust, true), ltr = true, atY = y + 5f)
                    canvas!!.drawLine(M.toFloat(), y + 23f, (W - M).toFloat(), y + 23f, stroke)
                    y += 24f
                }
            }
            y += 14f
        }
        finishPage()
        doc.writeTo(out)
        doc.close()
        return StatementFile("${baseName(currencyOrAll, today)}.pdf", out.toByteArray())
    }
}
