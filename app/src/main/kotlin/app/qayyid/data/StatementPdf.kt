package app.qayyid.data

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import app.qayyid.S
import app.qayyid.domain.Side
import app.qayyid.export.StatementCsv
import java.io.OutputStream

/**
 * Statement PDF (كشف حساب) drawn with the platform PdfDocument: no extra library, Arabic shaped by the
 * system text engine. One party, one side, one currency; the table header repeats on every page.
 * Digits stay Western (the Arabic-Indic question is still open with the owner).
 * Wording mirrors the owner-set wording D-23 used by the CSV export.
 */
object StatementPdf {
    private const val W = 595; private const val H = 842; private const val M = 40
    private val colW = intArrayOf(80, 75, 160, 95, 105) // date, number, description, amount, balance (right to left)

    fun file(snap: Snapshot, partyId: String, side: Side, currency: String, today: String, period: app.qayyid.domain.StatementPeriod.Period? = null): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val all = snap.entries.filter { it.partyId == partyId && it.side == side.name && it.currency == currency }.sortedWith(compareBy({ it.entryDate }, { it.id }))
        if (all.isEmpty()) return null
        val rows = if (period == null) all else all.filter { app.qayyid.domain.StatementPeriod.contains(period, it.entryDate) }
        val opening = if (period == null) 0L else StatementExport.openingBefore(snap, partyId, side, currency, period)
        val out = java.io.ByteArrayOutputStream()
        write(out, rows, party.name, side, currency, today, period, opening, all.mapNotNull { it.reversesEntryId }.toSet())
        return StatementFile(StatementExport.named(StatementCsv.fileName(party.name, currency, today).removeSuffix(".csv") + ".pdf", period), out.toByteArray())
    }

    fun write(out: OutputStream, rows: List<app.qayyid.database.LedgerEntryEntity>, partyName: String, side: Side, currency: String, today: String, period: app.qayyid.domain.StatementPeriod.Period? = null, openingMinor: Long = 0L,
              reversedIds: Set<String>? = null) {
        val cust = side == Side.RECEIVABLE
        val wd = StatementCsv.wording(side)
        val debtW = wd.debt; val payW = wd.payment; val remW = wd.remaining
        val tone = if (cust) Color.rgb(0x1F, 0x6E, 0x52) else Color.rgb(0x9E, 0x4A, 0x33)
        val tint = Color.rgb(0xEE, 0xE8, 0xFB) // header band in the logo violet tint (palette from the official logo)
        val doc = PdfDocument()
        var pageNo = 0
        var page: PdfDocument.Page? = null
        var c: Canvas? = null
        var y = 0f
        val ink = Color.rgb(0x14, 0x19, 0x3A); val grey = Color.rgb(0x57, 0x5E, 0x80)
        fun tp(size: Float, color: Int, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color; typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        /** Draws RTL text right-aligned inside [right-width, right]; returns its height. */
        fun layoutOf(s: String, width: Int, p: TextPaint, ltrNumber: Boolean) = StaticLayout.Builder.obtain(s, 0, s.length, p, width).setAlignment(Layout.Alignment.ALIGN_OPPOSITE)
            .setTextDirection(if (ltrNumber) TextDirectionHeuristics.LTR else TextDirectionHeuristics.RTL).setMaxLines(3).setEllipsize(android.text.TextUtils.TruncateAt.END).build()
        fun text(s: String, right: Float, width: Int, p: TextPaint, ltrNumber: Boolean = false): Float {
            val layout = layoutOf(s, width, p, ltrNumber)
            c!!.save(); c!!.translate(right - width, y); layout.draw(c); c!!.restore()
            return layout.height.toFloat()
        }
        fun header(first: Boolean) {
            y = M.toFloat()
            if (first) {
                val t = tp(24f, ink, true); val lay = StaticLayout.Builder.obtain(S.statementWord, 0, S.statementWord.length, t, W - 2 * M).setAlignment(Layout.Alignment.ALIGN_CENTER).build()
                c!!.save(); c!!.translate(M.toFloat(), y); lay.draw(c); c!!.restore(); y += lay.height + 12
                val half = (W - 2 * M) / 2
                val nameH = text(partyName, (W - M).toFloat(), half, tp(17f, ink, true))
                text("العملة: " + S.currencyName(currency), (W - M - half).toFloat() - 0f, half, tp(11f, grey))
                y += nameH + 2
                text(if (cust) "عميل" else "مورد", (W - M).toFloat(), half, tp(11f, grey))
                text("تاريخ الإنشاء: \u2066$today\u2069", (W - M - half).toFloat(), half, tp(11f, grey))
                y += 22
                if (period != null) { text(S.periodFrom + " \u2066" + period.from + "\u2069 " + S.periodTo + " \u2066" + period.to + "\u2069", (W - M).toFloat(), W - 2 * M, tp(11f, grey)); y += 20 }
                val pl = Paint().apply { color = Color.rgb(0xE2, 0xE6, 0xEA); strokeWidth = 1f }
                c!!.drawLine(M.toFloat(), y, (W - M).toFloat(), y, pl); y += 12
            }
            val hp = Paint().apply { color = tint }
            c!!.drawRect(M.toFloat(), y, (W - M).toFloat(), y + 22, hp)
            var x = (W - M).toFloat()
            val names = arrayOf("التاريخ", "الرقم", "البيان", "المبلغ", remW)
            for (i in names.indices) { y += 0f; val yy = y; y = yy + 4; text(names[i], x - 6, colW[i] - 12, tp(10.5f, ink, true)); y = yy; x -= colW[i] }
            y += 24
        }
        fun newPage() {
            page?.let { doc.finishPage(it) }
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create())
            c = page!!.canvas
            header(pageNo == 1)
        }
        newPage()
        /** Starts a new page when a block of height [h] would run past the bottom margin (the block is measured, not guessed). A block taller than an empty page is drawn anyway, never looped on. */
        fun ensure(h: Float) { if (y + h > H - M && y > M + 24f) newPage() }
        fun rowHeight(cells: Array<String>, ps: (Int) -> TextPaint, ltr: (Int) -> Boolean): Float =
            cells.indices.maxOf { layoutOf(cells[it], colW[it] - 12, ps(it), ltr(it)).height }.toFloat() + 11f
        var running = openingMinor
        if (period != null) { // period statement: the balance before the first day leads
            val cells = arrayOf(period.from, "", StatementCsv.OPENING_LABEL, "", StatementCsv.amount(running))
            ensure(rowHeight(cells, { tp(10.5f, ink) }, { it != 2 }))
            var x = (W - M).toFloat(); var h = 0f
            for (i in cells.indices) { h = maxOf(h, text(cells[i], x - 6, colW[i] - 12, tp(10.5f, if (i == 4) tone else ink), ltrNumber = i != 2)); x -= colW[i] }
            y += h + 6; c!!.drawLine(M.toFloat(), y, (W - M).toFloat(), y, Paint().apply { color = Color.rgb(0xE2, 0xE6, 0xEA); strokeWidth = 0.7f }); y += 5
        }
        // A debt reversed after the period end must still show as cancelled: use the reversals of the whole account when given.
        val reversed = reversedIds ?: rows.mapNotNull { it.reversesEntryId }.toSet()
        val line = Paint().apply { color = Color.rgb(0xE2, 0xE6, 0xEA); strokeWidth = 0.7f }
        for (e in rows) {
            running += e.effectMinor
            val label = when (e.type) { "DEBT" -> debtW; "PAYMENT" -> payW; else -> "تصحيح" } + if (e.type != "REVERSAL" && e.id in reversed) " - ملغى" else ""
            val amt = (if (e.effectMinor >= 0) "+" else "") + StatementCsv.amount(e.effectMinor)
            val cells = arrayOf(e.entryDate, e.reference, label, amt, StatementCsv.amount(running))
            ensure(rowHeight(cells, { tp(10.5f, ink) }, { it != 2 }))
            var x = (W - M).toFloat(); var h = 0f
            for (i in cells.indices) {
                val p = tp(10.5f, if (i == 4) tone else if (i == 3 && e.effectMinor >= 0) tone else ink)
                h = maxOf(h, text(cells[i], x - 6, colW[i] - 12, p, ltrNumber = i != 2)); x -= colW[i]
            }
            y += h + 6
            c!!.drawLine(M.toFloat(), y, (W - M).toFloat(), y, line); y += 5
        }
        val total = remW + ": " + StatementCsv.amount(running) + " " + S.currencyName(currency)
        ensure(8f + layoutOf(total, W - 2 * M, tp(14f, tone, true), false).height)
        y += 8
        text(total, (W - M).toFloat(), W - 2 * M, tp(14f, tone, true))
        page?.let { doc.finishPage(it) }
        doc.writeTo(out)
        doc.close()
    }
}
