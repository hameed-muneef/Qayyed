package app.qayyid.data

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import app.qayyid.S
import app.qayyid.domain.Budgets
import app.qayyid.export.StatementCsv
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Exports a single Budget statement in PDF, Excel (.xlsx), CSV, and Plain Text (.txt).
 *
 * Uses two dedicated columns — «المتبقي» (remaining, calm teal) and «التجاوز» (overrun, calm red) —
 * so overruns are immediately legible and never hidden behind a negative sign. The footer «الإجمالي» row
 * carries exact non-netted vertical column totals ([BudgetStatementModel.totalRemainingLinesMinor] and
 * [BudgetStatementModel.totalOverLinesMinor]) so every column adds up vertically.
 */
object BudgetStatementExport {
    private const val W = 595
    private const val H = 842
    private const val M = 36
    private const val CW = W - 2 * M
    private const val FOOTER = "تم إنشاء هذا التقرير آلياً بواسطة تطبيق قيّد (Qayyid)"

    data class LineRow(
        val category: String,
        val responsible: String,
        val budgetedMinor: Long,
        val spentMinor: Long,
        val remainingMinor: Long,
        val overMinor: Long,
        val usagePercent: Int,
        val over: Boolean,
    )

    data class DetailRow(
        val dateIso: String,
        val category: String,
        val note: String,
        val amountMinor: Long,
    )

    data class Model(
        val budgetName: String,
        val currency: String,
        val period: Budgets.Period,
        val today: String,
        val bookName: String,
        val rows: List<LineRow>,
        val details: List<DetailRow>,
        val budgetedMinor: Long,
        val spentMinor: Long,
        val netRemainingMinor: Long,
        val totalRemainingLinesMinor: Long,
        val totalOverLinesMinor: Long,
        val usagePercent: Int,
        val over: Boolean,
        /** What came into the cashbook inside this budget's period, in its currency, up to today: the card's own figure. */
        val incomeMinor: Long,
    )

    fun build(
        progress: Budgets.Progress,
        items: List<CashItem>,
        today: String,
        bookName: String = S.appName,
    ): Model {
        val b = progress.budget
        // One row per category, because the sheet refuses two lines on one and a stored budget that holds them anyway (a
        // restored backup, or a budget written before the sheet refused them) has no honest per-line spend to show: the
        // progress hands each line the whole category's spend, so two lines of 10,000 on one category with 5,000 spent
        // read 5,000 each and a total of 10,000. The budgeted amounts add up, the spend is counted once, and the
        // responsible person is the one the lines name when they agree.
        val rows = progress.lines
            .groupBy { it.line.category }
            .map { (category, lines) ->
                val budgeted = lines.sumOf { it.budgetedMinor }
                val spent = lines.first().spentMinor
                val net = budgeted - spent
                val pct = if (budgeted > 0L) ((spent * 100L) / budgeted).toInt() else if (spent > 0L) 100 else 0
                LineRow(
                    category = category,
                    responsible = lines.map { it.line.responsible.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" · "),
                    budgetedMinor = budgeted,
                    spentMinor = spent,
                    remainingMinor = if (net > 0L) net else 0L,
                    overMinor = if (net < 0L) -net else 0L,
                    usagePercent = pct,
                    over = net < 0L,
                )
            }
        // A cash row is listed once, however many lines name its category. A row belongs to exactly one category (CashItem
        // carries one), so deduping the categories is enough and nothing is dropped from a category it belongs to.
        val details = b.lines
            .map { it.category }
            .distinct()
            .flatMap { category -> itemsInCategory(items, b.currency, b.period, category) }
            .sortedBy { it.dateIso }
            .map { it ->
                DetailRow(
                    dateIso = it.dateIso,
                    category = it.category,
                    note = listOfNotNull(it.partyName, it.note).joinToString(" · ").ifBlank { "—" },
                    amountMinor = it.amountMinor,
                )
            }
        // Every figure below comes from the rows this document prints, so the header, the columns and the footer add up
        // to each other and to what the merchant made - the reason the progress totals are not used here any more.
        val budgeted = rows.sumOf { it.budgetedMinor }
        val spent = rows.sumOf { it.spentMinor }
        val net = budgeted - spent
        val usagePct = if (budgeted > 0L) ((spent * 100L) / budgeted).toInt() else if (spent > 0L) 100 else 0
        return Model(
            budgetName = b.name,
            currency = b.currency,
            period = b.period,
            today = today,
            bookName = bookName.ifBlank { S.appName },
            rows = rows,
            details = details,
            budgetedMinor = budgeted,
            spentMinor = spent,
            netRemainingMinor = net,
            totalRemainingLinesMinor = rows.sumOf { it.remainingMinor },
            totalOverLinesMinor = rows.sumOf { it.overMinor },
            usagePercent = usagePct,
            over = net < 0L,
            // One figure, from the card's own function and the card's own rule (incomeInPeriod stops at today,
            // BudgetSpending.kt:41). The card drew the period's income and none of the files did, so the same budget read
            // differently on the screen and on the paper (main's sweep, 22 Dec 2026). The export
            // receives the same items, the same period and the same currency as the card, so there is no second read here. Only
            // the income is printed: no remainder and no warning, because fmtAmount and plainDecimal take abs and a signed
            // remainder through them would print the wrong sign (Fateh's inventory, 22 Dec 2026).
            incomeMinor = incomeInPeriod(items, b.currency, b.period, today),
        )
    }

    private fun fmtAmount(minor: Long, cur: String): String {
        val num = app.qayyid.domain.amountText(kotlin.math.abs(minor), app.qayyid.domain.Currencies.exponent(cur))
        return "$num ${S.currencyShort(cur)}"
    }

    private fun plainDecimal(minor: Long, cur: String): String =
        app.qayyid.domain.amountText(kotlin.math.abs(minor), app.qayyid.domain.Currencies.exponent(cur), grouped = false)

    private fun safeBaseName(budgetName: String, cur: String, today: String): String {
        val clean = budgetName.trim().replace(Regex("[^\\p{L}\\p{N}_-]+"), "_").trim('_').ifEmpty { "budget" }
        return "كشف-ميزانية-$clean-$cur-$today"
    }

    private fun guardText(t: String): String = if (t.isNotEmpty() && t[0] in "=+-@\t\r") "'" + t else t

    private fun csvCell(v: String): String =
        if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v

    private fun xmlClean(t: String): String = buildString {
        var i = 0
        while (i < t.length) {
            val c = t[i]
            when {
                Character.isHighSurrogate(c) -> if (i + 1 < t.length && Character.isLowSurrogate(t[i + 1])) {
                    append(c).append(t[i + 1]); i++
                }
                Character.isLowSurrogate(c) -> {}
                c.code < 0x20 && c != '\t' && c != '\n' && c != '\r' -> {}
                c == '\uFFFE' || c == '\uFFFF' -> {}
                else -> append(c)
            }
            i++
        }
    }

    private fun xmlEsc(v: String): String = xmlClean(v)
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun periodRangeText(p: Budgets.Period): String =
        "${StatementCsv.dateText(p.start)} — ${StatementCsv.dateText(p.end)}"

    fun coverText(
        progress: Budgets.Progress,
        items: List<CashItem>,
        today: String,
        fmtLabel: String,
        bookName: String = S.appName,
    ): String {
        val m = build(progress, items, today, bookName)
        val statusLine = if (m.over) {
            "${S.budgetColOver}: ${fmtAmount(-m.netRemainingMinor, m.currency)}"
        } else {
            "${S.budgetColRemaining}: ${fmtAmount(m.netRemainingMinor, m.currency)}"
        }
        return "${S.budgetStatementTitle}: ${m.budgetName} — ${m.bookName}\n" +
            "الفترة: ${periodRangeText(m.period)}\n" +
            "${S.budgetIncomeOfPeriod}: ${fmtAmount(m.incomeMinor, m.currency)}\n" +
            "العملة: ${S.currencyName(m.currency)} | الصيغة: $fmtLabel\n" +
            "${S.budgetColBudgeted}: ${fmtAmount(m.budgetedMinor, m.currency)} | ${S.budgetColSpent}: ${fmtAmount(m.spentMinor, m.currency)} | $statusLine"
    }

    fun plainText(
        progress: Budgets.Progress,
        items: List<CashItem>,
        today: String,
        bookName: String = S.appName,
        includeDetails: Boolean = false,
    ): String {
        val m = build(progress, items, today, bookName)
        val sb = StringBuilder()
        sb.appendLine("${S.budgetStatementTitle}: ${m.budgetName} — ${m.bookName}")
        sb.appendLine("الفترة: ${periodRangeText(m.period)}")
        sb.appendLine("العملة: ${S.currencyName(m.currency)}")
        sb.appendLine("تاريخ التقرير: ${StatementCsv.dateText(m.today)}")
        sb.appendLine("────────────────────────")
        sb.appendLine("${S.budgetColBudgeted}: ${fmtAmount(m.budgetedMinor, m.currency)}")
        // The figure the card draws beside the plan, so the paper and the screen say the same thing (main's sweep, 22 Dec 2026).
        sb.appendLine("${S.budgetIncomeOfPeriod}: ${fmtAmount(m.incomeMinor, m.currency)}")
        sb.appendLine("${S.budgetColSpent}: ${fmtAmount(m.spentMinor, m.currency)} (${m.usagePercent}%)")

        if (m.over) {
            sb.appendLine("${S.budgetColOver}: ${fmtAmount(-m.netRemainingMinor, m.currency)}")
        } else {
            sb.appendLine("${S.budgetColRemaining}: ${fmtAmount(m.netRemainingMinor, m.currency)}")
        }
        sb.appendLine("────────────────────────")
        sb.appendLine("${S.budgetLines} (${m.rows.size}):")
        for (r in m.rows) {
            val whoPart = if (r.responsible.isNotEmpty()) " (${r.responsible})" else ""
            val remStr = if (r.remainingMinor > 0L) fmtAmount(r.remainingMinor, m.currency) else "—"
            val overStr = if (r.overMinor > 0L) fmtAmount(r.overMinor, m.currency) else "—"
            sb.appendLine(
                "${r.category}$whoPart | ${S.budgetColBudgeted}: ${fmtAmount(r.budgetedMinor, m.currency)} | " +
                    "${S.budgetColSpent}: ${fmtAmount(r.spentMinor, m.currency)} | " +
                    "${S.budgetColRemaining}: $remStr | ${S.budgetColOver}: $overStr (${r.usagePercent}%)",
            )
        }
        sb.appendLine("────────────────────────")
        val totRemStr = if (m.totalRemainingLinesMinor > 0L) fmtAmount(m.totalRemainingLinesMinor, m.currency) else "—"
        val totOverStr = if (m.totalOverLinesMinor > 0L) fmtAmount(m.totalOverLinesMinor, m.currency) else "—"
        sb.appendLine(
            "${S.budgetSummaryTotalLines} | ${S.budgetColBudgeted}: ${fmtAmount(m.budgetedMinor, m.currency)} | " +
                "${S.budgetColSpent}: ${fmtAmount(m.spentMinor, m.currency)} | " +
                "${S.budgetColRemainingLines}: $totRemStr | ${S.budgetColOverLines}: $totOverStr",
        )
        if (includeDetails) {
            sb.appendLine("────────────────────────")
            sb.appendLine("${S.budgetDetailsTitle} (${m.details.size}):")
            if (m.details.isEmpty()) {
                sb.appendLine(S.budgetDrillEmpty)
            } else {
                for (d in m.details) {
                    val notePart = if (d.note != "—") " — ${d.note}" else ""
                    sb.appendLine("${StatementCsv.dateText(d.dateIso)} | ${d.category} | ${fmtAmount(d.amountMinor, m.currency)}$notePart")
                }
            }
        }
        sb.appendLine("────────────────────────")
        sb.append(FOOTER)
        return sb.toString()
    }

    fun txt(
        progress: Budgets.Progress,
        items: List<CashItem>,
        today: String,
        bookName: String = S.appName,
        includeDetails: Boolean = false,
    ): StatementFile {
        val text = plainText(progress, items, today, bookName, includeDetails)
        return StatementFile("${safeBaseName(progress.budget.name, progress.budget.currency, today)}.txt", text.toByteArray(Charsets.UTF_8))
    }

    fun csv(
        progress: Budgets.Progress,
        items: List<CashItem>,
        today: String,
        bookName: String = S.appName,
        includeDetails: Boolean = false,
    ): StatementFile {
        val m = build(progress, items, today, bookName)
        val lines = ArrayList<String>()
        lines += listOf(
            S.budgetStatementTitle,
            guardText(m.budgetName),
            "الفترة",
            periodRangeText(m.period),
            "العملة",
            S.currencyName(m.currency),
        ).joinToString(",") { csvCell(it) }
        lines += listOf(S.budgetIncomeOfPeriod, plainDecimal(m.incomeMinor, m.currency)).joinToString(",") { csvCell(it) }
        lines += listOf(
            "التاريخ",
            StatementCsv.dateText(m.today),
        ).joinToString(",") { csvCell(it) }
        lines += ""
        lines += listOf(
            S.budgetColCategory,
            S.budgetColResponsible,
            S.budgetColBudgeted,
            S.budgetColSpent,
            S.budgetColRemaining,
            S.budgetColOver,
            S.budgetColUsage,
        ).joinToString(",") { csvCell(it) }
        for (r in m.rows) {
            lines += listOf(
                guardText(r.category),
                guardText(r.responsible),
                plainDecimal(r.budgetedMinor, m.currency),
                plainDecimal(r.spentMinor, m.currency),
                plainDecimal(r.remainingMinor, m.currency),
                plainDecimal(r.overMinor, m.currency),
                "${r.usagePercent}%",
            ).joinToString(",") { csvCell(it) }
        }
        lines += listOf(
            S.budgetSummaryTotalLines,
            "",
            plainDecimal(m.budgetedMinor, m.currency),
            plainDecimal(m.spentMinor, m.currency),
            plainDecimal(m.totalRemainingLinesMinor, m.currency),
            plainDecimal(m.totalOverLinesMinor, m.currency),
            "${m.usagePercent}%",
        ).joinToString(",") { csvCell(it) }

        if (includeDetails && m.details.isNotEmpty()) {
            lines += ""
            lines += listOf(S.budgetDetailsTitle).joinToString(",") { csvCell(it) }
            lines += listOf("التاريخ", S.budgetColCategory, "البيان", S.budgetAmount).joinToString(",") { csvCell(it) }
            for (d in m.details) {
                lines += listOf(
                    StatementCsv.dateText(d.dateIso),
                    guardText(d.category),
                    guardText(d.note),
                    plainDecimal(d.amountMinor, m.currency),
                ).joinToString(",") { csvCell(it) }
            }
        }
        val bytes = ("\uFEFF" + lines.joinToString("\r\n")).toByteArray(Charsets.UTF_8)
        return StatementFile("${safeBaseName(m.budgetName, m.currency, today)}.csv", bytes)
    }

    fun xlsx(
        progress: Budgets.Progress,
        items: List<CashItem>,
        today: String,
        bookName: String = S.appName,
        includeDetails: Boolean = false,
    ): StatementFile {
        val m = build(progress, items, today, bookName)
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

        addRow(listOf("${S.budgetStatementTitle}: ${m.budgetName} — ${m.bookName}" to false), style = 1)
        addRow(listOf("الفترة: ${periodRangeText(m.period)}" to false, "العملة: ${S.currencyName(m.currency)}" to false, "التاريخ: ${StatementCsv.dateText(m.today)}" to false))
        addRow(listOf(S.budgetIncomeOfPeriod to false, plainDecimal(m.incomeMinor, m.currency) to true))
        addRow(listOf("" to false))
        addRow(
            listOf(
                S.budgetColCategory to false,
                S.budgetColResponsible to false,
                S.budgetColBudgeted to false,
                S.budgetColSpent to false,
                S.budgetColRemaining to false,
                S.budgetColOver to false,
                S.budgetColUsage to false,
            ),
            style = 1,
        )
        for (r in m.rows) {
            addRow(
                listOf(
                    r.category to false,
                    r.responsible.ifEmpty { "—" } to false,
                    plainDecimal(r.budgetedMinor, m.currency) to true,
                    plainDecimal(r.spentMinor, m.currency) to true,
                    plainDecimal(r.remainingMinor, m.currency) to true,
                    plainDecimal(r.overMinor, m.currency) to true,
                    "${r.usagePercent}%" to false,
                ),
            )
        }
        addRow(
            listOf(
                S.budgetSummaryTotalLines to false,
                "" to false,
                plainDecimal(m.budgetedMinor, m.currency) to true,
                plainDecimal(m.spentMinor, m.currency) to true,
                plainDecimal(m.totalRemainingLinesMinor, m.currency) to true,
                plainDecimal(m.totalOverLinesMinor, m.currency) to true,
                "${m.usagePercent}%" to false,
            ),
            style = 1,
        )

        if (includeDetails && m.details.isNotEmpty()) {
            addRow(listOf("" to false))
            addRow(listOf(S.budgetDetailsTitle to false), style = 1)
            addRow(listOf("التاريخ" to false, S.budgetColCategory to false, "البيان" to false, S.budgetAmount to false), style = 1)
            for (d in m.details) {
                addRow(
                    listOf(
                        StatementCsv.dateText(d.dateIso) to false,
                        d.category to false,
                        d.note to false,
                        plainDecimal(d.amountMinor, m.currency) to true,
                    ),
                )
            }
        }

        val sheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<sheetViews><sheetView rightToLeft="1" workbookViewId="0"/></sheetViews>
<cols><col min="1" max="1" width="20" customWidth="1"/><col min="2" max="2" width="16" customWidth="1"/><col min="3" max="6" width="14" customWidth="1"/><col min="7" max="7" width="10" customWidth="1"/></cols>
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
<sheets><sheet name="كشف الميزانية" sheetId="1" r:id="rId1"/></sheets>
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
        return StatementFile("${safeBaseName(m.budgetName, m.currency, today)}.xlsx", baos.toByteArray())
    }

    fun pdf(
        progress: Budgets.Progress,
        items: List<CashItem>,
        today: String,
        bookName: String = S.appName,
        includeDetails: Boolean = false,
    ): StatementFile {
        val m = build(progress, items, today, bookName)
        val out = ByteArrayOutputStream()
        val doc = PdfDocument()

        val ink = Color.rgb(0x14, 0x20, 0x28)
        val grey = Color.rgb(0x55, 0x64, 0x70)
        val slate = Color.rgb(0x1C, 0x2D, 0x3A)
        val teal = Color.rgb(0x2A, 0x7B, 0x76)
        val rust = Color.rgb(0xB8, 0x54, 0x50)
        val hair = Color.rgb(0xE2, 0xE8, 0xEC)
        val zebra = Color.rgb(0xF7, 0xFA, 0xF9)
        val overTint = Color.rgb(0xFD, 0xF2, 0xF2)
        val summaryBg = Color.rgb(0xF2, 0xF6, 0xF5)
        val bottom = H - M - 34f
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
                val logo = StatementBranding.logo
                val ls = 34f
                if (logo != null) {
                    canvas!!.drawBitmap(logo, null, RectF(W - M - ls, y, W - M.toFloat(), y + ls * logo.height / logo.width), null)
                }
                val tr = W - M - (if (logo != null) ls + 8f else 0f)
                val nameH = drawText(S.appName, tr - 180f, 180, tp(19f, ink, true), atY = y)
                drawText(S.budgetStatementTitle, tr - 180f, 180, tp(11f, teal, true), atY = y + nameH + 1f)
                var ly = y + 2f
                ly += drawText(m.bookName, M.toFloat(), 210, tp(11.5f, ink, true), right = false, atY = ly) + 2f
                drawText("تاريخ الإنشاء: ${StatementCsv.dateText(m.today)}", M.toFloat(), 210, tp(9.5f, grey), right = false, atY = ly)
                y += 48f
                val gp = Paint().apply {
                    shader = LinearGradient(M.toFloat(), 0f, (W - M).toFloat(), 0f, slate, teal, Shader.TileMode.CLAMP)
                    strokeWidth = 2f
                    alpha = 200
                }
                canvas!!.drawLine(M.toFloat(), y, (W - M).toFloat(), y, gp)
                y += 14f
            }
        }

        // Columns (RTL right-to-left, sum = 523 = CW): Category, Responsible, Budgeted, Spent, Remaining, Overrun, Usage%
        val lineColW = intArrayOf(102, 74, 78, 78, 76, 73, 42)
        fun lineColX(i: Int): Float {
            var x = (W - M).toFloat()
            for (k in 0..i) x -= lineColW[k]
            return x
        }

        fun drawLinesHeader() {
            if (y + 28f > bottom) startPage()
            fill.color = slate
            canvas!!.drawRect(M.toFloat(), y, (W - M).toFloat(), y + 24f, fill)
            val hp = tp(9f, Color.WHITE, true)
            val headers = arrayOf(
                S.budgetColCategory,
                S.budgetColResponsible,
                S.budgetColBudgeted,
                S.budgetColSpent,
                S.budgetColRemaining,
                S.budgetColOver,
                S.budgetColUsage,
            )
            headers.forEachIndexed { i, h ->
                drawText(h, lineColX(i) + 4f, lineColW[i] - 8, hp, atY = y + 6f)
            }
            y += 25f
        }

        val detColW = intArrayOf(82, 115, 226, 100) // Date, Category, Note, Amount = 523
        fun detColX(i: Int): Float {
            var x = (W - M).toFloat()
            for (k in 0..i) x -= detColW[k]
            return x
        }

        fun drawDetailsHeader() {
            if (y + 28f > bottom) startPage()
            fill.color = slate
            canvas!!.drawRect(M.toFloat(), y, (W - M).toFloat(), y + 23f, fill)
            val hp = tp(9f, Color.WHITE, true)
            arrayOf("التاريخ", S.budgetColCategory, "البيان", S.budgetAmount).forEachIndexed { i, h ->
                drawText(h, detColX(i) + 5f, detColW[i] - 10, hp, atY = y + 6f)
            }
            y += 24f
        }

        startPage()

        // Summary header box
        fill.color = summaryBg
        canvas!!.drawRoundRect(RectF(M.toFloat(), y, (W - M).toFloat(), y + 106f), 10f, 10f, fill)
        canvas!!.drawRoundRect(RectF(M.toFloat(), y, (W - M).toFloat(), y + 106f), 10f, 10f, stroke)
        drawText(m.budgetName, M + 12f, CW - 24, tp(14f, ink, true), atY = y + 10f)
        drawText("الفترة: ${periodRangeText(m.period)} · العملة: ${S.currencyName(m.currency)}", M + 12f, CW - 24, tp(9.5f, grey), atY = y + 31f)
        // Five figures, not four. The card draws the period's income and four cells - budgeted, spent, remaining (or over) and the
        // percentage used - and this box prints the same five: the income on its own line, then those four cells. There is no separate
        // remainder line and this comment used to claim one; what the paper calls «المتاح» is the card's remaining cell, printed once
        // (main, 22 Dec 2026).
        // The income sits on its own line above the KPI cells, not inside them and not appended to the period line: that line
        // is a single drawText that wraps, and appending to it would push the wrapped text into the KPI row below (Fateh's
        // inventory, 22 Dec 2026). The box, the KPI row and the table origin all move together so nothing overlaps.
        // A closed period is read as of its last day, and the paper says so: the same month on the cashbox applies present cancellation
        // status, so the two can differ after a later cancellation, and the label is what stops that reading as an arithmetic error.
        val asOf = if (m.period.end < m.today) " · " + S.budgetAsOfPeriodEnd else ""
        drawText(
            "${S.budgetIncomeOfPeriod}: ${fmtAmount(m.incomeMinor, m.currency)}$asOf",
            M + 12f, CW - 24, tp(9.5f, ink, true), atY = y + 45f,
        )
        val qW = (CW - 24) / 4
        val kpiY = y + 62f
        val kpis = listOf(
            Triple(S.budgetColBudgeted, fmtAmount(m.budgetedMinor, m.currency), ink),
            Triple(S.budgetColSpent, fmtAmount(m.spentMinor, m.currency), ink),
            if (m.over) Triple(S.budgetColOver, fmtAmount(-m.netRemainingMinor, m.currency), rust)
            else Triple(S.budgetColRemaining, fmtAmount(m.netRemainingMinor, m.currency), teal),
            Triple(S.budgetColUsage, "${m.usagePercent}%", if (m.over) rust else teal),
        )
        kpis.forEachIndexed { idx, (lbl, valTxt, col) ->
            val x = (W - M - 12 - (idx + 1) * qW).toFloat()
            drawText(lbl, x, qW - 4, tp(8.2f, grey), atY = kpiY)
            drawText(valTxt, x, qW - 4, tp(10f, col, true), ltr = true, atY = kpiY + 13f)
        }
        y += 118f

        // Lines table
        drawLinesHeader()
        m.rows.forEachIndexed { idx, r ->
            if (y + 25f > bottom) {
                startPage()
                drawLinesHeader()
            }
            if (r.over) {
                fill.color = overTint
                canvas!!.drawRect(M.toFloat(), y, (W - M).toFloat(), y + 23f, fill)
            } else if (idx % 2 == 1) {
                fill.color = zebra
                canvas!!.drawRect(M.toFloat(), y, (W - M).toFloat(), y + 23f, fill)
            }
            drawText(r.category, lineColX(0) + 4f, lineColW[0] - 8, tp(9f, ink, true), atY = y + 5f)
            drawText(r.responsible.ifEmpty { "—" }, lineColX(1) + 4f, lineColW[1] - 8, tp(8.5f, grey), atY = y + 5f)
            drawText(fmtAmount(r.budgetedMinor, m.currency), lineColX(2) + 4f, lineColW[2] - 8, tp(8.5f, ink), ltr = true, atY = y + 5f)
            drawText(fmtAmount(r.spentMinor, m.currency), lineColX(3) + 4f, lineColW[3] - 8, tp(8.5f, if (r.over) rust else ink, r.over), ltr = true, atY = y + 5f)
            val remTxt = if (r.remainingMinor > 0L) fmtAmount(r.remainingMinor, m.currency) else "—"
            val overTxt = if (r.overMinor > 0L) fmtAmount(r.overMinor, m.currency) else "—"
            drawText(remTxt, lineColX(4) + 4f, lineColW[4] - 8, tp(8.5f, if (r.remainingMinor > 0L) teal else grey, r.remainingMinor > 0L), ltr = r.remainingMinor > 0L, atY = y + 5f)
            drawText(overTxt, lineColX(5) + 4f, lineColW[5] - 8, tp(8.5f, if (r.overMinor > 0L) rust else grey, r.overMinor > 0L), ltr = r.overMinor > 0L, atY = y + 5f)
            drawText("${r.usagePercent}%", lineColX(6) + 4f, lineColW[6] - 8, tp(8.5f, if (r.over) rust else grey, r.over), ltr = true, atY = y + 5f)
            canvas!!.drawLine(M.toFloat(), y + 23f, (W - M).toFloat(), y + 23f, stroke)
            y += 23.5f
        }

        // Totals footer row (exact vertical non-netted column sums)
        if (y + 28f > bottom) startPage()
        fill.color = summaryBg
        canvas!!.drawRect(M.toFloat(), y, (W - M).toFloat(), y + 25f, fill)
        drawText(S.budgetSummaryTotalLines, lineColX(0) + 4f, FOOT_LABEL_W, tp(FOOT_LABEL_SIZE, slate, true), atY = y + 6f)
        drawText("—", lineColX(1) + 4f, lineColW[1] - 8, tp(8.5f, grey), atY = y + 6f)
        drawText(fmtAmount(m.budgetedMinor, m.currency), lineColX(2) + 4f, lineColW[2] - 8, tp(9f, slate, true), ltr = true, atY = y + 6f)
        drawText(fmtAmount(m.spentMinor, m.currency), lineColX(3) + 4f, lineColW[3] - 8, tp(9f, slate, true), ltr = true, atY = y + 6f)
        val totRemTxt = if (m.totalRemainingLinesMinor > 0L) fmtAmount(m.totalRemainingLinesMinor, m.currency) else "—"
        val totOverTxt = if (m.totalOverLinesMinor > 0L) fmtAmount(m.totalOverLinesMinor, m.currency) else "—"
        drawText(totRemTxt, lineColX(4) + 4f, lineColW[4] - 8, tp(9f, if (m.totalRemainingLinesMinor > 0L) teal else grey, true), ltr = m.totalRemainingLinesMinor > 0L, atY = y + 6f)
        drawText(totOverTxt, lineColX(5) + 4f, lineColW[5] - 8, tp(9f, if (m.totalOverLinesMinor > 0L) rust else grey, true), ltr = m.totalOverLinesMinor > 0L, atY = y + 6f)
        drawText("${m.usagePercent}%", lineColX(6) + 4f, lineColW[6] - 8, tp(9f, if (m.over) rust else teal, true), ltr = true, atY = y + 6f)
        canvas!!.drawLine(M.toFloat(), y + 25f, (W - M).toFloat(), y + 25f, stroke)
        y += 34f

        // Optional details section
        if (includeDetails) {
            if (y + 54f > bottom) startPage()
            drawText("${S.budgetDetailsTitle} (${m.details.size})", M.toFloat(), CW, tp(11.5f, slate, true), atY = y)
            y += 18f
            drawDetailsHeader()
            if (m.details.isEmpty()) {
                drawText(S.budgetDrillEmpty, M + 8f, CW - 16, tp(9.5f, grey), atY = y + 6f)
                y += 24f
            } else {
                m.details.forEachIndexed { idx, d ->
                    if (y + 24f > bottom) {
                        startPage()
                        drawDetailsHeader()
                    }
                    if (idx % 2 == 1) {
                        fill.color = zebra
                        canvas!!.drawRect(M.toFloat(), y, (W - M).toFloat(), y + 22f, fill)
                    }
                    drawText(StatementCsv.dateText(d.dateIso), detColX(0) + 5f, detColW[0] - 10, tp(8.5f, grey), ltr = true, atY = y + 5f)
                    drawText(d.category, detColX(1) + 5f, detColW[1] - 10, tp(8.8f, ink, true), atY = y + 5f)
                    drawText(d.note, detColX(2) + 5f, detColW[2] - 10, tp(8.5f, grey), atY = y + 5f)
                    drawText(fmtAmount(d.amountMinor, m.currency), detColX(3) + 5f, detColW[3] - 10, tp(8.8f, rust, true), ltr = true, atY = y + 5f)
                    canvas!!.drawLine(M.toFloat(), y + 22f, (W - M).toFloat(), y + 22f, stroke)
                    y += 22.5f
                }
            }
        }

        finishPage()
        doc.writeTo(out)
        doc.close()
        return StatementFile("${safeBaseName(m.budgetName, m.currency, today)}.pdf", out.toByteArray())
    }
}

/**
 * The totals label's column in the statement's footer: column 0 of the lines table minus its 8pt padding, and the size it is drawn at.
 *
 * They are here, beside the drawing, so a case can measure the label with the same width and size the page uses instead of guessing at
 * them: the footer is where the figure's own name has to fit, and a name that is cut off says less than no name (19 Dec 2026).
 */
internal const val FOOT_LABEL_W = 94
internal const val FOOT_LABEL_SIZE = 9.5f
