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
import app.qayyid.domain.Side
import app.qayyid.export.StatementCsv
import java.io.OutputStream

/**
 * Statement PDF (كشف حساب) drawn with the platform PdfDocument: no extra library, Arabic shaped by the
 * system text engine. One party, one side, one currency; the table header repeats on every page.
 * Layout from the owner's statement brief: brand header, gradient divider, summary box, navy table header
 * with zebra rows, footer with the approved sentence and "page X of Y". Digits stay Western.
 * Wording mirrors the owner-set wording D-23 used by the CSV export.
 */
object StatementPdf {
    private const val W = 595; private const val H = 842; private const val M = 36
    private const val CW = W - 2 * M
    /** date, number, description, payment, debt, running balance (right to left). */
    private val colW = intArrayOf(72, 74, 135, 80, 80, 74)
    private const val FOOTER = "تم إنشاء هذا الكشف آلياً بواسطة تطبيق قيّد (Qayyid) لإدارة الحسابات والديون"

    /** 1234567 minor -> "12,345.67": thousands separators, two decimals, Western digits. */
    internal fun money(minor: Long): String {
        val t = StatementCsv.amount(kotlin.math.abs(minor)); val dot = t.indexOf('.')
        val whole = if (dot < 0) t else t.substring(0, dot)
        val grouped = whole.reversed().chunked(3).joinToString(",").reversed()
        return (if (minor < 0) "-" else "") + grouped + (if (dot < 0) "" else t.substring(dot))
    }

    fun file(snap: Snapshot, partyId: String, side: Side, currency: String, today: String, period: app.qayyid.domain.StatementPeriod.Period? = null): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val all = snap.entries.filter { it.partyId == partyId && it.side == side.name && it.currency == currency }.sortedWith(compareBy({ it.entryDate }, { it.id }))
        if (all.isEmpty()) return null
        val rows = if (period == null) all else all.filter { app.qayyid.domain.StatementPeriod.contains(period, it.entryDate) }
        val opening = if (period == null) 0L else StatementExport.openingBefore(snap, partyId, side, currency, period)
        val out = java.io.ByteArrayOutputStream()
        write(out, rows, party.name, side, currency, today, period, opening, all.mapNotNull { it.reversesEntryId }.toSet(), snap.business?.name, party.phone)
        return StatementFile(StatementExport.named(StatementCsv.fileName(party.name, currency, today).removeSuffix(".csv") + ".pdf", period), out.toByteArray())
    }

    fun write(out: OutputStream, rows: List<app.qayyid.database.LedgerEntryEntity>, partyName: String, side: Side, currency: String, today: String, period: app.qayyid.domain.StatementPeriod.Period? = null, openingMinor: Long = 0L,
              reversedIds: Set<String>? = null, shopName: String? = null, partyPhone: String? = null) {
        // Two passes: the first counts the pages so every footer can say "page N of X".
        val count = java.io.ByteArrayOutputStream()
        val pages = render(count, rows, partyName, side, currency, today, period, openingMinor, reversedIds, shopName, partyPhone, 0)
        render(out, rows, partyName, side, currency, today, period, openingMinor, reversedIds, shopName, partyPhone, pages)
    }

    private fun render(out: OutputStream, rows: List<app.qayyid.database.LedgerEntryEntity>, partyName: String, side: Side, currency: String, today: String, period: app.qayyid.domain.StatementPeriod.Period?,
                       openingMinor: Long, reversedIds: Set<String>?, shopName: String?, partyPhone: String?, totalPages: Int): Int {
        val cust = side == Side.RECEIVABLE
        val wd = StatementCsv.wording(side)
        val debtW = wd.debt; val payW = wd.payment; val remW = wd.remaining
        // Emerald for money owed to the shop; rust for money the shop owes (the pastel red of the brief is darkened to pass AA).
        val tone = if (cust) Color.rgb(0x04, 0x78, 0x57) else Color.rgb(0x9E, 0x4A, 0x33)
        val ink = Color.rgb(0x0F, 0x17, 0x2A); val grey = Color.rgb(0x55, 0x5E, 0x70)
        val navy = Color.rgb(0x0F, 0x17, 0x2A); val hair = Color.rgb(0xE5, 0xE7, 0xEB)
        val doc = PdfDocument()
        var pageNo = 0
        var page: PdfDocument.Page? = null
        var c: Canvas? = null
        var y = 0f
        val bottom = H - M - 34f
        fun tp(size: Float, color: Int, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color
            typeface = if (bold) (StatementBranding.bold ?: Typeface.DEFAULT_BOLD) else (StatementBranding.regular ?: Typeface.DEFAULT)
        }
        fun layoutOf(s: String, width: Int, p: TextPaint, ltr: Boolean, right: Boolean = true): StaticLayout {
            val al = if (right == ltr) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
            return StaticLayout.Builder.obtain(s, 0, s.length, p, width).setAlignment(al)
                .setTextDirection(if (ltr) TextDirectionHeuristics.LTR else TextDirectionHeuristics.RTL).setMaxLines(3).setEllipsize(android.text.TextUtils.TruncateAt.END).build()
        }
        /** Draws a text block in the box [x0, x0 + width]; [right] hugs the right edge. Returns its height. */
        fun block(s: String, x0: Float, width: Int, p: TextPaint, ltr: Boolean = false, right: Boolean = true, atY: Float = y): Float {
            val lay = layoutOf(s, width, p, ltr, right)
            c!!.save(); c!!.translate(x0, atY); lay.draw(c); c!!.restore()
            return lay.height.toFloat()
        }
        val fill = Paint().apply { style = Paint.Style.FILL; isAntiAlias = true }
        fun rect(x: Float, y0: Float, w: Float, h: Float, color: Int, r: Float = 0f) {
            fill.color = color
            if (r > 0) c!!.drawRoundRect(RectF(x, y0, x + w, y0 + h), r, r, fill) else c!!.drawRect(x, y0, x + w, y0 + h, fill)
        }
        fun hline(y0: Float, color: Int) { c!!.drawLine(M.toFloat(), y0, (W - M).toFloat(), y0, Paint().apply { this.color = color; strokeWidth = 0.7f }) }
        fun colX(i: Int): Float { var x = (W - M).toFloat(); for (k in 0..i) x -= colW[k]; return x } // left edge of column i
        fun cellsHeight(cells: Array<String>, bold: Boolean, size: Float): Float =
            cells.indices.maxOf { layoutOf(cells[it], colW[it] - 12, tp(size, ink, bold), ltr = it != 2).height }.toFloat() + 12f
        fun tableHeader() {
            val names = arrayOf("التاريخ", "الرقم", "البيان", payW, debtW, remW)
            val h = cellsHeight(names, true, 9.5f)
            rect(M.toFloat(), y, CW.toFloat(), h, navy)
            val hp = tp(9.5f, Color.WHITE, true)
            for (i in names.indices) block(names[i], colX(i) + 6, colW[i] - 12, hp, atY = y + 6)
            y += h
        }
        fun footer() {
            val fy = (H - M).toFloat() - 14
            hline(fy - 8, hair)
            val iconSz = 12f
            StatementBranding.logo?.let { c!!.drawBitmap(it, null, RectF(W - M - iconSz, fy - 1, W - M.toFloat(), fy - 1 + iconSz * it.height / it.width), null) }
            val fp = tp(8.5f, grey)
            block(FOOTER, M + 90f, CW - 90 - iconSz.toInt() - 6, fp, atY = fy)
            val pg = "صفحة \u2066$pageNo\u2069 من \u2066${if (totalPages > 0) totalPages else pageNo}\u2069"
            block(pg, M.toFloat(), 84, fp, right = false, atY = fy)
        }
        fun header() {
            y = M.toFloat()
            val logo = StatementBranding.logo
            val ls = 34f
            if (logo != null) c!!.drawBitmap(logo, null, RectF(W - M - ls, y, W - M.toFloat(), y + ls * logo.height / logo.width), null)
            val tr = W - M - (if (logo != null) ls + 8 else 0f)
            val nameH = block(S.appName, tr - 170, 170, tp(20f, ink, true))
            block(S.statementWord, tr - 170, 170, tp(11f, grey), atY = y + nameH + 1)
            var ly = y + 2
            if (!shopName.isNullOrBlank()) ly += block(shopName, M.toFloat(), 200, tp(12f, ink, true), right = false, atY = ly) + 2
            block("تاريخ الإنشاء: \u2066$today\u2069", M.toFloat(), 200, tp(10f, grey), right = false, atY = ly)
            y += 48f
            val gp = Paint().apply { shader = LinearGradient(M.toFloat(), 0f, (W - M).toFloat(), 0f, Color.rgb(0x6B, 0x17, 0xCD), Color.rgb(0x14, 0xB8, 0xA6), Shader.TileMode.CLAMP); strokeWidth = 2f; alpha = 170 }
            c!!.drawLine(M.toFloat(), y, (W - M).toFloat(), y, gp)
            y += 14f
        }
        val reversed = reversedIds ?: rows.mapNotNull { it.reversesEntryId }.toSet()
        val closing = openingMinor + rows.sumOf { it.effectMinor }
        fun summary() {
            val h = if (period != null) 88f else 72f
            rect(M.toFloat(), y, CW.toFloat(), h, Color.rgb(0xE2, 0xE8, 0xF0), 12f)
            rect(M + 0.8f, y + 0.8f, CW - 1.6f, h - 1.6f, Color.rgb(0xF8, 0xFA, 0xFC), 11.5f)
            val rx = W - M - 14f - 270
            var ry = y + 10
            ry += block(partyName, rx, 270, tp(15f, ink, true), atY = ry) + 2
            if (!partyPhone.isNullOrBlank()) ry += block(partyPhone, rx, 270, tp(10.5f, grey), ltr = true, atY = ry) + 1
            ry += block((if (cust) "عميل" else "مورد") + " · العملة: " + S.currencyName(currency), rx, 270, tp(10.5f, grey), atY = ry) + 1
            if (period != null) block(S.periodFrom + " \u2066" + period.from + "\u2069 " + S.periodTo + " \u2066" + period.to + "\u2069", rx, 270, tp(10f, grey), atY = ry)
            val bx = M + 14f
            block(remW, bx, 200, tp(10f, grey), right = false, atY = y + 12)
            val amtH = block(money(closing), bx, 200, tp(22f, tone, true), ltr = true, right = false, atY = y + 27)
            block(S.currencyName(currency), bx, 200, tp(10f, grey), right = false, atY = y + 27 + amtH)
            y += h + 14f
        }
        fun newPage() {
            page?.let { footer(); doc.finishPage(it) }
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create())
            c = page!!.canvas
            if (pageNo == 1) { header(); summary() } else y = M.toFloat()
            tableHeader()
        }
        newPage()
        var zebra = 0
        /** One table row; a new page starts when the measured row would pass the bottom margin (a row taller than a page is drawn anyway). */
        fun tableRow(cells: Array<String>, amountCol: Int) {
            val h = cellsHeight(cells, false, 10f)
            if (y + h > bottom && y > M + 40f) newPage()
            rect(M.toFloat(), y, CW.toFloat(), h, if (zebra % 2 == 0) Color.WHITE else Color.rgb(0xF9, 0xFA, 0xFB))
            for (i in cells.indices) {
                if (cells[i].isEmpty()) continue
                val col = if (i == 5) tone else ink
                block(cells[i], colX(i) + 6, colW[i] - 12, tp(10f, col, i == 5 || i == amountCol), ltr = i != 2, atY = y + 6)
            }
            hline(y + h, hair)
            y += h; zebra++
        }
        var running = openingMinor
        if (period != null) tableRow(arrayOf(period.from, "", StatementCsv.OPENING_LABEL, "", "", money(running)), -1)
        for (e in rows) {
            running += e.effectMinor
            val label = when (e.type) { "DEBT" -> debtW; "PAYMENT" -> payW; else -> "تصحيح" } + if (e.type != "REVERSAL" && e.id in reversed) " - ملغى" else ""
            // A negative effect (payment) goes in the payment column; zero or positive in the debt column.
            val pay = if (e.effectMinor < 0) money(-e.effectMinor) else ""
            val debt = if (e.effectMinor >= 0) money(e.effectMinor) else ""
            tableRow(arrayOf(e.entryDate, e.reference, label, pay, debt, money(running)), if (e.effectMinor < 0) 3 else 4)
        }
        page?.let { footer(); doc.finishPage(it) }
        doc.writeTo(out)
        doc.close()
        return pageNo
    }
}
