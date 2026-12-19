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
    /**
     * date, number, description, payment, debt, running balance, balance word, cancellation (right to left).
     * The merchant's note is not a column: it is a line under the description inside the same row (see tableRow).
     *
     * The last column holds a cancellation's figure, as the إلغاء column does in the sheet and the CSV, so a cancellation
     * row is in neither the payment nor the debt column and its amount still shows on the page. The width came out of the
     * money columns, which wrap a very long figure onto a second line rather than lose it.
     */
    private val colW = intArrayOf(58, 44, 86, 68, 68, 78, 66, 55) // sums to CW (523)
    /**
     * The height of the summary box: the right side's lines, or the left side's figure and the word line under it
     * (placed at 27 + the figure's height, so the box has to reach that line's bottom plus a margin), and never under 72.
     */
    internal fun summaryBoxHeight(rightSideH: Float, figureH: Float, wordLineH: Float): Float =
        maxOf(72f, rightSideH, 27f + figureH + wordLineH + 10f)

    /** The word that opens a note line, so it is never read as part of the label above it. */
    private const val NOTE_PREFIX = "ملاحظة: "

    /**
     * A note: right-to-left, wrapped to [width] with no line cap. The cells use layoutOf, which stops at three lines and
     * cuts with an ellipsis; a merchant's note is words the reader has to see whole, so the row grows instead.
     */
    private fun noteLayoutOf(s: String, width: Int, p: TextPaint): StaticLayout =
        StaticLayout.Builder.obtain(s, 0, s.length, p, width).setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.RTL).build()

    private const val FOOTER = "تم إنشاء هذا الكشف آلياً بواسطة تطبيق قيّد (Qayyid) لإدارة الحسابات والديون"

    /**
     * 1234567 minor -> "12,345.67", 1200000 -> "12,000": the app's one amount rule ([app.qayyid.domain.amountText]),
     * never a sign. A statement that reaches the customer's hands carries direction in a column or in a word (see
     * [app.qayyid.export.Unsigned]), so the sign is dropped on purpose: this cannot print a minus even if a negative
     * slips in.
     */
    internal fun money(minor: Long, currency: String): String = app.qayyid.domain.amountText(kotlin.math.abs(minor), app.qayyid.domain.Currencies.exponent(currency))

    /**
     * A row's figure in the debts column, or null when the row writes nothing there: a cancellation is in neither column,
     * it has the إلغاء column and its own total line. The row and the column total below it ask the same function, so the
     * total can never count a row the column does not show.
     */
    private fun debtsCellMinor(type: String, effectMinor: Long): Long? = if (type == "REVERSAL") null else effectMinor.takeIf { it >= 0 }
    private fun paymentsCellMinor(type: String, effectMinor: Long): Long? = if (type == "REVERSAL") null else (-effectMinor).takeIf { effectMinor < 0 }

    /**
     * A cancellation row's label: the word for the entry it cancels and that entry's date, from the same function the CSV
     * and the text file ask, so all three read "إلغاء قيد: دين 1/1/2026". The figure is not here: it has the إلغاء column.
     * A target that is not in the book (an old row whose entry was deleted) leaves the label at "إلغاء قيد" rather than
     * inventing a date.
     */
    /**
     * The cells of a cancellation total line: the label in the description column and the figure in the إلغاء column,
     * where a cancellation row's figure sits. No label carries a figure, and every number is in the column it belongs to,
     * as in the sheet and the CSV.
     */
    internal fun cancelTotalCells(label: String, minor: Long, currency: String): Array<String> =
        arrayOf("", "", label, "", "", "", "", money(minor, currency))

    internal fun cancelRowLabel(target: app.qayyid.database.LedgerEntryEntity?): String {
        val type = target?.type?.let { t -> app.qayyid.domain.EntryType.values().firstOrNull { it.name == t } }
        val date = target?.entryDate?.takeIf { it.isNotBlank() }?.let { StatementCsv.dateText(it) }
        return app.qayyid.export.Unsigned.reversalLabel(type, date)
    }

    /**
     * A cancellation row's figure in the إلغاء column, or null when the row writes nothing there. Only a cancellation has a
     * figure in that column, and it is the amount the row undoes without its sign. The cell asks this function, so what the
     * page prints is what a test can pin. Nothing here looks at the entry the cancellation undoes: the figure is the row's
     * own, and it does not change with whether its target is still on the book.
     */
    internal fun cancelCellMinor(type: String, effectMinor: Long): Long? =
        if (type == "REVERSAL") app.qayyid.export.Unsigned.magnitude(effectMinor) else null

    /** The word for a balance beside its amount; empty at zero, so a zero balance shows no word. */
    private fun word(side: Side, minor: Long, words: app.qayyid.export.StatementWords): String = words.rowWord(side, minor) ?: ""

    /**
     * The word line under the closing figure, and the label beside it, built here so a test reads exactly what the page
     * prints. The plain-text export is covered by the book guard; the PDF was not, so a page that asked the business
     * vocabulary while the file belonged to the personal book would have reached the phone uncaught.
     */
    internal fun closingWordLine(side: Side, closing: Long, currencyName: String, words: app.qayyid.export.StatementWords): String =
        listOfNotNull(words.balanceWord(side, closing), currencyName).joinToString(" · ")

    internal fun closingLabelLine(side: Side, closing: Long, words: app.qayyid.export.StatementWords): String =
        words.summaryLabel(side, closing)

    fun file(snap: Snapshot, partyId: String, side: Side, currency: String, today: String, period: app.qayyid.domain.StatementPeriod.Period? = null, personal: Boolean = false): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val all = snap.entries.filter { it.partyId == partyId && it.side == side.name && it.currency == currency }.sortedWith(StatementExport.rowOrder)
        if (all.isEmpty()) return null
        val rows = if (period == null) all else all.filter { app.qayyid.domain.StatementPeriod.contains(period, it.entryDate) }
        val opening = if (period == null) 0L else StatementExport.openingBefore(snap, partyId, side, currency, period)
        val out = java.io.ByteArrayOutputStream()
        write(out, rows, party.name, side, currency, today, period, opening, StatementExport.reversedAsOf(all, period), snap.business?.name, party.phone,
            walletMinor = StatementExport.walletAt(snap, partyId, side, currency, period), byId = all.associateBy { it.id }, personal = personal)
        return StatementFile(StatementExport.named(StatementCsv.fileName(party.name, currency, today, reserve = StatementExport.periodReserve(period)).removeSuffix(".csv") + ".pdf", period), out.toByteArray())
    }

    fun write(out: OutputStream, rows: List<app.qayyid.database.LedgerEntryEntity>, partyName: String, side: Side, currency: String, today: String, period: app.qayyid.domain.StatementPeriod.Period? = null, openingMinor: Long = 0L,
              reversedIds: Set<String>? = null, shopName: String? = null, partyPhone: String? = null,
              /** The customer's wallet balance at the end of the statement. Zero keeps the block exactly as it was. */
              walletMinor: Long = 0L,
              /** Every entry of the book by id: a cancellation row names the date of the entry it cancels. */
              byId: Map<String, app.qayyid.database.LedgerEntryEntity> = emptyMap(),
              /** The personal book names the debt on the party line, not a customer or a supplier. */
              personal: Boolean = false) {
        // Two passes: the first counts the pages so every footer can say "page N of X".
        val count = java.io.ByteArrayOutputStream()
        val pages = render(count, rows, partyName, side, currency, today, period, openingMinor, reversedIds, shopName, partyPhone, 0, walletMinor, byId, personal)
        render(out, rows, partyName, side, currency, today, period, openingMinor, reversedIds, shopName, partyPhone, pages, walletMinor, byId, personal)
    }

    private fun render(out: OutputStream, rows: List<app.qayyid.database.LedgerEntryEntity>, partyName: String, side: Side, currency: String, today: String, period: app.qayyid.domain.StatementPeriod.Period?,
                       openingMinor: Long, reversedIds: Set<String>?, shopName: String?, partyPhone: String?, totalPages: Int,
                       walletMinor: Long = 0L,
                       /** Every entry of the book by id, so a cancellation row can name the date of the entry it cancels even when that entry is before the period. */
                       byId: Map<String, app.qayyid.database.LedgerEntryEntity> = emptyMap(),
                       /** The personal book names the debt on the party line, not a customer or a supplier. */
                       personal: Boolean = false): Int {
        // One vocabulary for this document: the business words, or the personal book's own pair. Every word this page
        // prints beside a figure comes from here, so a personal statement cannot print «المورد» on one line and its own
        // pair on the next.
        val words = StatementExport.words(personal)
        val cust = side == Side.RECEIVABLE
        val wd = StatementExport.wordingFor(side, personal)
        val debtW = wd.debt; val payW = wd.payment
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
        val paints = HashMap<Triple<Float, Int, Boolean>, TextPaint>() // one paint per look, not one per cell
        fun tp(size: Float, color: Int, bold: Boolean = false) = paints.getOrPut(Triple(size, color, bold)) {
            TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size; this.color = color
                typeface = if (bold) (StatementBranding.bold ?: Typeface.DEFAULT_BOLD) else (StatementBranding.regular ?: Typeface.DEFAULT)
            }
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
            val names = arrayOf("التاريخ", "الرقم", "البيان", app.qayyid.export.Unsigned.PAYMENT_COLUMN, app.qayyid.export.Unsigned.DEBT_COLUMN, app.qayyid.export.Unsigned.ROW_BALANCE_COLUMN, app.qayyid.export.Unsigned.BALANCE_WORD_COLUMN, app.qayyid.export.Unsigned.CANCEL_COLUMN)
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
            val pg = "صفحة $pageNo من ${if (totalPages > 0) totalPages else pageNo}"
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
            block("تاريخ الإنشاء: " + StatementCsv.dateText(today), M.toFloat(), 200, tp(10f, grey), right = false, atY = ly)
            y += 48f
            val gp = Paint().apply { shader = LinearGradient(M.toFloat(), 0f, (W - M).toFloat(), 0f, Color.rgb(0x1C, 0x2D, 0x3A), Color.rgb(0x2A, 0x7B, 0x76), Shader.TileMode.CLAMP); strokeWidth = 2f; alpha = 190 }
            c!!.drawLine(M.toFloat(), y, (W - M).toFloat(), y, gp)
            y += 14f
        }
        val reversed = reversedIds ?: rows.mapNotNull { it.reversesEntryId }.toSet()
        val closing = openingMinor + rows.sumOf { it.effectMinor }
        fun summary() {
            val rx = W - M - 14f - 270
            // Right side lines are measured first so a long name wraps and the box grows to fit.
            val lines = ArrayList<Triple<String, TextPaint, Boolean>>()
            lines += Triple(partyName, tp(15f, ink, true), false)
            if (!partyPhone.isNullOrBlank()) lines += Triple(partyPhone, tp(10.5f, grey), true)
            // The closing figure is known here, so the party's word on this page follows the money, not the side.
            lines += Triple(StatementExport.partyWord(side, closing, personal) + " · العملة: " + S.currencyName(currency), tp(10.5f, grey), false)
            if (period != null) lines += Triple(S.periodFrom + " " + StatementCsv.dateText(period.from) + " " + S.periodTo + " " + StatementCsv.dateText(period.to), tp(10f, grey), false)
            val lays = lines.map { layoutOf(it.first, 270, it.second, it.third) }
            // The left side is measured too: the figure and the word line under it are placed from the figure's height, so
            // a box sized from the right side alone let the word line fall below the border.
            val wordLine = closingWordLine(side, closing, S.currencyName(currency), words)
            val amtText = money(closing, currency)
            val amtPaint = fitted(tp(22f, tone, true), amtText, 200)
            val amtH = layoutOf(amtText, 200, amtPaint, true, false).height.toFloat()
            val wordH = layoutOf(wordLine, 200, tp(10f, grey), false, false).height.toFloat()
            val h = summaryBoxHeight(20f + lays.sumOf { it.height + 2 }, amtH, wordH)
            rect(M.toFloat(), y, CW.toFloat(), h, Color.rgb(0xE2, 0xE8, 0xF0), 12f)
            rect(M + 0.8f, y + 0.8f, CW - 1.6f, h - 1.6f, Color.rgb(0xF8, 0xFA, 0xFC), 11.5f)
            var ry = y + 10
            for (lay in lays) { c!!.save(); c!!.translate(rx, ry); lay.draw(c); c!!.restore(); ry += lay.height + 2 }
            val bx = M + 14f
            block(closingLabelLine(side, closing, words), bx, 200, tp(10f, grey), right = false, atY = y + 12)
            block(amtText, bx, 200, amtPaint, ltr = true, right = false, atY = y + 27)
            // The direction is a word on its own line, never a sign in front of the figure.
            block(wordLine, bx, 200, tp(10f, grey), right = false, atY = y + 27 + amtH)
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
        fun tableRow(cells: Array<String>, amountCol: Int, total: Boolean = false, note: String = "") {
            val lays = cells.indices.map { i -> layoutOf(cells[i], colW[i] - 12, tp(10f, if (i == 5) tone else ink, total || i == 5 || i == amountCol), ltr = i != 2) } // measured once, drawn from the same layouts
            val figH = lays.maxOf { it.height }.toFloat()
            // The merchant's note sits under the label, inside the same row, across the width of the label and every
            // column to its left (colX(7) is the left edge of the last column). The figures keep their own columns and
            // their own top line; only the row gets taller, so nothing moves sideways. See noteLayoutOf for the wrapping.
            val noteLay = if (note.isEmpty()) null else noteLayoutOf(NOTE_PREFIX + note, (colX(2) + colW[2] - colX(7)).toInt() - 12, tp(9f, grey))
            val h = figH + (noteLay?.let { it.height + 4f } ?: 0f) + 12f
            if (y + h > bottom && y > M + 40f) newPage()
            rect(M.toFloat(), y, CW.toFloat(), h, if (total) Color.rgb(0xEE, 0xF2, 0xF7) else if (zebra % 2 == 0) Color.WHITE else Color.rgb(0xF9, 0xFA, 0xFB))
            for (i in cells.indices) if (cells[i].isNotEmpty()) { c!!.save(); c!!.translate(colX(i) + 6, y + 6); lays[i].draw(c); c!!.restore() }
            noteLay?.let { c!!.save(); c!!.translate(colX(7) + 6, y + 6 + figH + 4f); it.draw(c); c!!.restore() }
            hline(y + h, hair)
            y += h; zebra++
        }
        var running = openingMinor
        if (period != null) tableRow(arrayOf(StatementCsv.dateText(period.from), "", StatementCsv.OPENING_LABEL, "", "", money(running, currency), word(side, running, words), ""), -1)
        for (e in rows) {
            running += e.effectMinor
            val label = when (e.type) { "DEBT" -> debtW; "PAYMENT" -> payW; else -> cancelRowLabel(e.reversesEntryId?.let { byId[it] }) } + if (e.type != "REVERSAL" && e.id in reversed) " - ملغى" else ""
            // A negative effect (payment) goes in the payment column; zero or positive in the debt column.
            // A cancellation is neither a payment nor a debt: its figure sits in the إلغاء column, and its label names the
            // entry it cancels and that entry's date, the same words the CSV and the text file print.
            val cancel = e.type == "REVERSAL"
            val pay = paymentsCellMinor(e.type, e.effectMinor)?.let { money(it, currency) } ?: ""
            val debt = debtsCellMinor(e.type, e.effectMinor)?.let { money(it, currency) } ?: ""
            tableRow(arrayOf(StatementCsv.dateText(e.entryDate), e.reference, label, pay, debt, money(running, currency), word(side, running, words), cancelCellMinor(e.type, e.effectMinor)?.let { money(it, currency) } ?: ""), if (cancel) -1 else if (e.effectMinor < 0) 3 else 4, note = e.description?.trim().orEmpty())
        }
        // Totals, same labels as the Excel file: total debts, total payments, then the balance. Every row is in its own
        // column's total, including an entry a cancellation undoes: that entry still stands on its own line, and the
        // cancellation line below takes it back out, so nothing is counted twice and the reader can add the column up.
        // The totals sum exactly what the column shows, from the same two functions that write the cells.
        val debts = rows.sumOf { debtsCellMinor(it.type, it.effectMinor) ?: 0L }; val pays = rows.sumOf { paymentsCellMinor(it.type, it.effectMinor) ?: 0L }
        tableRow(arrayOf("", "", "إجمالي $debtW", "", money(debts, currency), "", "", ""), 4, true)
        tableRow(arrayOf("", "", "إجمالي $payW", money(pays, currency), "", "", "", ""), 3, true)
        // The two cancellation totals, each only when the statement has one: a cancelled debt comes off the debts
        // total, a cancelled payment off the payments total, and the figure sits in the إلغاء column exactly as a
        // cancellation row's does. Opening + debts - payments - إلغاء دين + إلغاء دفعة reaches the balance below.
        val cancelEffects = rows.filter { it.type == "REVERSAL" }.map { it.effectMinor }
        val offDebts = app.qayyid.export.StatementTotals.cancelledDebts(cancelEffects)
        val offPays = app.qayyid.export.StatementTotals.cancelledPayments(cancelEffects)
        if (offDebts > 0L) tableRow(cancelTotalCells(app.qayyid.export.Unsigned.CANCEL_DEBT_TOTAL, offDebts, currency), 7, true)
        if (offPays > 0L) tableRow(cancelTotalCells(app.qayyid.export.Unsigned.CANCEL_PAYMENT_TOTAL, offPays, currency), 7, true)
        // One line when the customer holds no money with the shop, two when he does, from the same object the other
        // three exporters ask. money() formats both lines, so the two numbers always look alike.
        for (line in app.qayyid.export.StatementTotals.bottom(closing, walletMinor, side, words = words))
            tableRow(arrayOf("", "", line.label, "", "", money(line.minor, currency), line.word ?: "", ""), -1, true)
        page?.let { footer(); doc.finishPage(it) }
        if (totalPages > 0) doc.writeTo(out) // the counting pass only needs the page count: skip encoding a whole discarded PDF
        doc.close()
        return pageNo
    }

    /**
     * The paint, made smaller if the text would not fit [width] on one line. These summary blocks sit at fixed heights,
     * so text that wraps would run into the line below it; a long amount shrinks instead, down to 7pt, and the box
     * it sits in never has to grow.
     */
    private fun fitted(p: TextPaint, text: String, width: Int): TextPaint {
        if (p.measureText(text) <= width) return p
        val q = TextPaint(p)
        var size = p.textSize
        while (size > 7f && q.measureText(text) > width) { size -= 0.5f; q.textSize = size }
        return q
    }

    private class CombinedSection(
        val currency: String,
        val openingMinor: Long,
        val rows: List<app.qayyid.database.LedgerEntryEntity>,
        val reversedIds: Set<String>,
        val closingMinor: Long,
        /** The customer's wallet balance at the end of this currency's section. Zero draws exactly what this file drew before. */
        val walletMinor: Long = 0L,
    )

    fun fileCombined(
        snap: Snapshot,
        partyId: String,
        side: Side,
        currencies: List<String>,
        today: String,
        period: app.qayyid.domain.StatementPeriod.Period? = null,
        personal: Boolean = false,
    ): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val sections = currencies.mapNotNull { cur ->
            val all = snap.entries.filter { it.partyId == partyId && it.side == side.name && it.currency == cur }
                .sortedWith(StatementExport.rowOrder)
            if (all.isEmpty()) return@mapNotNull null
            val rows = if (period == null) all else all.filter { app.qayyid.domain.StatementPeriod.contains(period, it.entryDate) }
            val opening = if (period == null) 0L else StatementExport.openingBefore(snap, partyId, side, cur, period)
            val closing = opening + rows.sumOf { it.effectMinor }
            CombinedSection(cur, opening, rows, StatementExport.reversedAsOf(all, period), closing,
                walletMinor = StatementExport.walletAt(snap, partyId, side, cur, period))
        }
        if (sections.isEmpty()) return null
        val out = java.io.ByteArrayOutputStream()
        val count = java.io.ByteArrayOutputStream()
        val byId = snap.entries.filter { it.partyId == partyId && it.side == side.name }.associateBy { it.id }
        val pages = renderCombined(count, sections, party.name, side, today, period, snap.business?.name, party.phone, 0, byId, personal)
        renderCombined(out, sections, party.name, side, today, period, snap.business?.name, party.phone, pages, byId, personal)
        return StatementFile(
            StatementExport.named(StatementCsv.fileName(party.name, "ALL", today, reserve = StatementExport.periodReserve(period)).removeSuffix(".csv") + ".pdf", period),
            out.toByteArray(),
        )
    }

    private fun renderCombined(
        out: OutputStream,
        sections: List<CombinedSection>,
        partyName: String,
        side: Side,
        today: String,
        period: app.qayyid.domain.StatementPeriod.Period?,
        shopName: String?,
        partyPhone: String?,
        totalPages: Int,
        /** Every entry of the book by id: a cancellation row names the date of the entry it cancels. */
        byId: Map<String, app.qayyid.database.LedgerEntryEntity> = emptyMap(),
        /** The personal book names the debt on the party line, not a customer or a supplier. */
        personal: Boolean = false,
    ): Int {
        // One vocabulary for this document, as in the single-currency page: no line here can print the business words
        // beside a personal book's own pair.
        val words = StatementExport.words(personal)
        val cust = side == Side.RECEIVABLE
        val wd = StatementExport.wordingFor(side, personal)
        val debtW = wd.debt; val payW = wd.payment
        val tone = if (cust) Color.rgb(0x04, 0x78, 0x57) else Color.rgb(0x9E, 0x4A, 0x33)
        val ink = Color.rgb(0x0F, 0x17, 0x2A); val grey = Color.rgb(0x55, 0x5E, 0x70)
        val navy = Color.rgb(0x0F, 0x17, 0x2A); val hair = Color.rgb(0xE5, 0xE7, 0xEB)
        val doc = PdfDocument()
        var pageNo = 0
        var page: PdfDocument.Page? = null
        var c: Canvas? = null
        var y = 0f
        val bottom = H - M - 34f
        val paints = HashMap<Triple<Float, Int, Boolean>, TextPaint>()
        fun tp(size: Float, color: Int, bold: Boolean = false) = paints.getOrPut(Triple(size, color, bold)) {
            TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size; this.color = color
                typeface = if (bold) (StatementBranding.bold ?: Typeface.DEFAULT_BOLD) else (StatementBranding.regular ?: Typeface.DEFAULT)
            }
        }
        fun layoutOf(s: String, width: Int, p: TextPaint, ltr: Boolean, right: Boolean = true): StaticLayout {
            val al = if (right == ltr) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
            return StaticLayout.Builder.obtain(s, 0, s.length, p, width).setAlignment(al)
                .setTextDirection(if (ltr) TextDirectionHeuristics.LTR else TextDirectionHeuristics.RTL).setMaxLines(3).setEllipsize(android.text.TextUtils.TruncateAt.END).build()
        }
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
        fun colX(i: Int): Float { var x = (W - M).toFloat(); for (k in 0..i) x -= colW[k]; return x }
        fun cellsHeight(cells: Array<String>, bold: Boolean, size: Float): Float =
            cells.indices.maxOf { layoutOf(cells[it], colW[it] - 12, tp(size, ink, bold), ltr = it != 2).height }.toFloat() + 12f
        fun tableHeader() {
            val names = arrayOf("التاريخ", "الرقم", "البيان", app.qayyid.export.Unsigned.PAYMENT_COLUMN, app.qayyid.export.Unsigned.DEBT_COLUMN, app.qayyid.export.Unsigned.ROW_BALANCE_COLUMN, app.qayyid.export.Unsigned.BALANCE_WORD_COLUMN, app.qayyid.export.Unsigned.CANCEL_COLUMN)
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
            val pg = "صفحة $pageNo من ${if (totalPages > 0) totalPages else pageNo}"
            block(pg, M.toFloat(), 84, fp, right = false, atY = fy)
        }
        fun header() {
            y = M.toFloat()
            val logo = StatementBranding.logo
            val ls = 34f
            if (logo != null) c!!.drawBitmap(logo, null, RectF(W - M - ls, y, W - M.toFloat(), y + ls * logo.height / logo.width), null)
            val tr = W - M - (if (logo != null) ls + 8 else 0f)
            val nameH = block(S.appName, tr - 180, 180, tp(20f, ink, true))
            block(S.statementCombinedTitle, tr - 180, 180, tp(11f, grey), atY = y + nameH + 1)
            var ly = y + 2
            if (!shopName.isNullOrBlank()) ly += block(shopName, M.toFloat(), 200, tp(12f, ink, true), right = false, atY = ly) + 2
            block("تاريخ الإنشاء: " + StatementCsv.dateText(today), M.toFloat(), 200, tp(10f, grey), right = false, atY = ly)
            y += 48f
            val gp = Paint().apply { shader = LinearGradient(M.toFloat(), 0f, (W - M).toFloat(), 0f, Color.rgb(0x1C, 0x2D, 0x3A), Color.rgb(0x2A, 0x7B, 0x76), Shader.TileMode.CLAMP); strokeWidth = 2f; alpha = 190 }
            c!!.drawLine(M.toFloat(), y, (W - M).toFloat(), y, gp)
            y += 14f
        }
        fun summary() {
            val rx = W - M - 14f - 250
            val lines = ArrayList<Triple<String, TextPaint, Boolean>>()
            lines += Triple(partyName, tp(15f, ink, true), false)
            if (!partyPhone.isNullOrBlank()) lines += Triple(partyPhone, tp(10.5f, grey), true)
            // Several currencies, several directions: there is no single figure for the word to follow, so the side's own word stays.
            lines += Triple(StatementExport.partyWord(side, 0L, personal) + " · " + S.allCurrenciesWord, tp(10.5f, grey), false)
            if (period != null) lines += Triple(S.periodFrom + " " + StatementCsv.dateText(period.from) + " " + S.periodTo + " " + StatementCsv.dateText(period.to), tp(10f, grey), false)
            val lays = lines.map { layoutOf(it.first, 250, it.second, it.third) }
            val rightH = 20f + lays.sumOf { it.height + 2 }
            // Long literals: with plain 36/22 the selector is ambiguous between sumOf(Int) and sumOf(Long).
            val leftH = 28f + sections.sumOf { if (it.walletMinor > 0L) 36L else 22L }.toFloat()
            val h = maxOf(76f, rightH, leftH)
            rect(M.toFloat(), y, CW.toFloat(), h, Color.rgb(0xE2, 0xE8, 0xF0), 12f)
            rect(M + 0.8f, y + 0.8f, CW - 1.6f, h - 1.6f, Color.rgb(0xF8, 0xFA, 0xFC), 11.5f)
            var ry = y + 10
            for (lay in lays) { c!!.save(); c!!.translate(rx, ry); lay.draw(c); c!!.restore(); ry += lay.height + 2 }
            val bx = M + 14f
            block(app.qayyid.export.Unsigned.REMAINING, bx, 220, tp(10f, grey), right = false, atY = y + 10)
            var by = y + 26f
            for (sec in sections) {
                if (sec.walletMinor <= 0L) {
                    val one = listOfNotNull(words.balanceWord(side, sec.closingMinor), money(sec.closingMinor, sec.currency) + " " + S.currencyShort(sec.currency)).joinToString(" ")
                    block(one, bx, 220, fitted(tp(13f, tone, true), one, 220), ltr = true, right = false, atY = by)
                    by += 20f
                } else {
                    // Owed and the wallet, from the same object the other three files ask, so the combined summary
                    // cannot disagree with the single-currency statement about the same customer on the same day.
                    val lines = app.qayyid.export.StatementTotals.bottom(sec.closingMinor, sec.walletMinor, side, words = words)
                    for ((i, line) in lines.withIndex()) {
                        val text = line.label + " " + (line.word?.let { "$it " } ?: "") + money(line.minor, sec.currency) + " " + S.currencyShort(sec.currency)
                        block(text, bx, 220, fitted(tp(if (i == 0) 13f else 10f, if (i == 0) tone else grey, i == 0), text, 220),
                            ltr = true, right = false, atY = by)
                        by += if (i == 0) 20f else 16f
                    }
                }
            }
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
        fun sectionBanner(sec: CombinedSection) {
            val h = 26f
            if (y + h + 30f > bottom && y > M + 40f) newPage()
            rect(M.toFloat(), y, CW.toFloat(), h, Color.rgb(0xE8, 0xEE, 0xFB))
            block("العملة: ${S.currencyName(sec.currency)}", M + 180f, CW - 190, tp(10.5f, navy, true), atY = y + 5)
            block(listOfNotNull(words.balanceWord(side, sec.closingMinor + sec.walletMinor), money(sec.closingMinor + sec.walletMinor, sec.currency) + " " + S.currencyShort(sec.currency)).joinToString(" "), M + 8f, 165, tp(10.5f, tone, true), right = false, atY = y + 5)
            hline(y + h, Color.rgb(0xCB, 0xD5, 0xEB))
            y += h; zebra = 0
        }
        fun tableRow(cells: Array<String>, amountCol: Int, total: Boolean = false, note: String = "") {
            val lays = cells.indices.map { i -> layoutOf(cells[i], colW[i] - 12, tp(10f, if (i == 5) tone else ink, total || i == 5 || i == amountCol), ltr = i != 2) } // measured once, drawn from the same layouts
            val figH = lays.maxOf { it.height }.toFloat()
            // The merchant's note sits under the label, inside the same row, across the width of the label and every
            // column to its left (colX(7) is the left edge of the last column). The figures keep their own columns and
            // their own top line; only the row gets taller, so nothing moves sideways. See noteLayoutOf for the wrapping.
            val noteLay = if (note.isEmpty()) null else noteLayoutOf(NOTE_PREFIX + note, (colX(2) + colW[2] - colX(7)).toInt() - 12, tp(9f, grey))
            val h = figH + (noteLay?.let { it.height + 4f } ?: 0f) + 12f
            if (y + h > bottom && y > M + 40f) newPage()
            rect(M.toFloat(), y, CW.toFloat(), h, if (total) Color.rgb(0xEE, 0xF2, 0xF7) else if (zebra % 2 == 0) Color.WHITE else Color.rgb(0xF9, 0xFA, 0xFB))
            for (i in cells.indices) if (cells[i].isNotEmpty()) { c!!.save(); c!!.translate(colX(i) + 6, y + 6); lays[i].draw(c); c!!.restore() }
            noteLay?.let { c!!.save(); c!!.translate(colX(7) + 6, y + 6 + figH + 4f); it.draw(c); c!!.restore() }
            hline(y + h, hair)
            y += h; zebra++
        }
        for (sec in sections) {
            sectionBanner(sec)
            var running = sec.openingMinor
            if (period != null) tableRow(arrayOf(StatementCsv.dateText(period.from), "", StatementCsv.OPENING_LABEL, "", "", money(running, sec.currency), word(side, running, words), ""), -1)
            for (e in sec.rows) {
                running += e.effectMinor
                val label = when (e.type) { "DEBT" -> debtW; "PAYMENT" -> payW; else -> cancelRowLabel(e.reversesEntryId?.let { byId[it] }) } + if (e.type != "REVERSAL" && e.id in sec.reversedIds) " - ملغى" else ""
                val cancel = e.type == "REVERSAL"
                val pay = paymentsCellMinor(e.type, e.effectMinor)?.let { money(it, sec.currency) } ?: ""
                val debt = debtsCellMinor(e.type, e.effectMinor)?.let { money(it, sec.currency) } ?: ""
                tableRow(arrayOf(StatementCsv.dateText(e.entryDate), e.reference, label, pay, debt, money(running, sec.currency), word(side, running, words), cancelCellMinor(e.type, e.effectMinor)?.let { money(it, sec.currency) } ?: ""), if (cancel) -1 else if (e.effectMinor < 0) 3 else 4, note = e.description?.trim().orEmpty())
            }
            val debts = sec.rows.sumOf { debtsCellMinor(it.type, it.effectMinor) ?: 0L }
            val pays = sec.rows.sumOf { paymentsCellMinor(it.type, it.effectMinor) ?: 0L }
            tableRow(arrayOf("", "", "إجمالي $debtW", "", money(debts, sec.currency), "", "", ""), 4, true)
            tableRow(arrayOf("", "", "إجمالي $payW", money(pays, sec.currency), "", "", "", ""), 3, true)
            val cancelEffects = sec.rows.filter { it.type == "REVERSAL" }.map { it.effectMinor }
            val offDebts = app.qayyid.export.StatementTotals.cancelledDebts(cancelEffects)
            val offPays = app.qayyid.export.StatementTotals.cancelledPayments(cancelEffects)
            if (offDebts > 0L) tableRow(cancelTotalCells(app.qayyid.export.Unsigned.CANCEL_DEBT_TOTAL, offDebts, sec.currency), 7, true)
            if (offPays > 0L) tableRow(cancelTotalCells(app.qayyid.export.Unsigned.CANCEL_PAYMENT_TOTAL, offPays, sec.currency), 7, true)
            if (sec.walletMinor <= 0L) {
                tableRow(arrayOf("", "", "${closingLabelLine(side, sec.closingMinor, words)} (${S.currencyName(sec.currency)})", "", "", money(sec.closingMinor, sec.currency), word(side, sec.closingMinor, words), ""), -1, true)
            } else {
                for (line in app.qayyid.export.StatementTotals.bottom(sec.closingMinor, sec.walletMinor, side, " (${S.currencyName(sec.currency)})", words = words))
                    tableRow(arrayOf("", "", line.label, "", "", money(line.minor, sec.currency), line.word ?: "", ""), -1, true)
            }
        }
        page?.let { footer(); doc.finishPage(it) }
        if (totalPages > 0) doc.writeTo(out)
        doc.close()
        return pageNo
    }
    /** The three columns of table one: the currency, its own figure, and the word that says what the figure is. */
    private val realWidths = intArrayOf(200, 160, 163) // sums to CW (523)

    /**
     * The one-currency statement as a page: the real currencies first, then the same rows in the display currency, then the
     * currencies that had no rate and the rates that were used.
     *
     * Every cell this draws comes from [app.qayyid.export.StatementConverted.pdfCells], the same printed rows the sheet and
     * the CSV carry, so the page cannot disagree with them about a row, a total, or which currency was left out. The
     * figures keep the page's own grouped shape ([money]).
     */
    fun fileOneCurrency(
        snap: Snapshot, partyId: String, side: Side, currencies: List<String>, base: String,
        rates: Map<String, Long>, today: String,
        period: app.qayyid.domain.StatementPeriod.Period? = null, personal: Boolean = false,
    ): StatementFile? {
        val party = snap.party(partyId) ?: return null
        val doc = StatementExport.convertedDocument(snap, partyId, side, currencies, base, rates, today, period, personal) ?: return null
        val content = app.qayyid.export.StatementConverted.pdfCells(doc, StatementExport.words(personal), ::money)
        val out = java.io.ByteArrayOutputStream()
        val count = java.io.ByteArrayOutputStream()
        val pages = renderOneCurrency(count, content, snap.business?.name, party.name, party.phone, side, today, period, personal, 0)
        renderOneCurrency(out, content, snap.business?.name, party.name, party.phone, side, today, period, personal, pages)
        return StatementFile(
            StatementExport.named(StatementCsv.fileName(party.name, base, today, reserve = StatementExport.periodReserve(period)).removeSuffix(".csv") + ".pdf", period),
            out.toByteArray(),
        )
    }

    private fun renderOneCurrency(
        out: OutputStream,
        content: app.qayyid.export.StatementConverted.PdfCells,
        shopName: String?,
        partyName: String,
        partyPhone: String?,
        side: Side,
        today: String,
        period: app.qayyid.domain.StatementPeriod.Period?,
        personal: Boolean,
        totalPages: Int,
    ): Int {
        val ink = Color.rgb(0x0F, 0x17, 0x2A); val grey = Color.rgb(0x55, 0x5E, 0x70)
        val navy = Color.rgb(0x0F, 0x17, 0x2A); val hair = Color.rgb(0xE5, 0xE7, 0xEB)
        val tone = if (side == Side.RECEIVABLE) Color.rgb(0x04, 0x78, 0x57) else Color.rgb(0x9E, 0x4A, 0x33)
        val doc = PdfDocument()
        var pageNo = 0
        var page: PdfDocument.Page? = null
        var c: Canvas? = null
        var y = 0f
        val bottom = H - M - 34f
        // The table being drawn: its widths, its header row and which of its columns hold numbers. A page break inside a
        // table repeats that table's header, so a column never appears on a page without the word that names it.
        var widths = realWidths
        var headerCells = content.realHeader
        var numeric = { i: Int -> i == 2 }
        // The description column of the table being drawn, when its total rows may spread their label over the empty
        // cells beside it; -1 when they may not. Table one's label already has the room it needs.
        var labelCol = -1
        var figSize = 10f // the one size every figure in the current table is drawn at, see figureSize
        var zebra = 0
        val paints = HashMap<Triple<Float, Int, Boolean>, TextPaint>()
        fun tp(size: Float, color: Int, bold: Boolean = false) = paints.getOrPut(Triple(size, color, bold)) {
            TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size; this.color = color
                typeface = if (bold) (StatementBranding.bold ?: Typeface.DEFAULT_BOLD) else (StatementBranding.regular ?: Typeface.DEFAULT)
            }
        }
        fun layoutOf(s: String, width: Int, p: TextPaint, ltr: Boolean, right: Boolean = true): StaticLayout {
            val al = if (right == ltr) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
            return StaticLayout.Builder.obtain(s, 0, s.length, p, width).setAlignment(al)
                .setTextDirection(if (ltr) TextDirectionHeuristics.LTR else TextDirectionHeuristics.RTL).setMaxLines(3).setEllipsize(android.text.TextUtils.TruncateAt.END).build()
        }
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
        fun colX(i: Int): Float { var x = (W - M).toFloat(); for (k in 0..i) x -= widths[k]; return x }
        fun cellsHeight(cells: Array<String>, bold: Boolean, size: Float): Float =
            cells.indices.maxOf { layoutOf(cells[it], widths[it] - 12, tp(size, ink, bold), ltr = false).height }.toFloat() + 12f
        fun tableHeader() {
            val h = cellsHeight(headerCells, true, 9.5f)
            rect(M.toFloat(), y, CW.toFloat(), h, navy)
            val hp = tp(9.5f, Color.WHITE, true)
            for (i in headerCells.indices) block(headerCells[i], colX(i) + 6, widths[i] - 12, hp, atY = y + 6)
            y += h
        }
        fun footer() {
            val fy = (H - M).toFloat() - 14
            hline(fy - 8, hair)
            val iconSz = 12f
            StatementBranding.logo?.let { c!!.drawBitmap(it, null, RectF(W - M - iconSz, fy - 1, W - M.toFloat(), fy - 1 + iconSz * it.height / it.width), null) }
            val fp = tp(8.5f, grey)
            block(FOOTER, M + 90f, CW - 90 - iconSz.toInt() - 6, fp, atY = fy)
            val pg = "صفحة $pageNo من ${if (totalPages > 0) totalPages else pageNo}"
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
            block("تاريخ الإنشاء: " + StatementCsv.dateText(today), M.toFloat(), 200, tp(10f, grey), right = false, atY = ly)
            y += 48f
            val gp = Paint().apply { shader = LinearGradient(M.toFloat(), 0f, (W - M).toFloat(), 0f, Color.rgb(0x1C, 0x2D, 0x3A), Color.rgb(0x2A, 0x7B, 0x76), Shader.TileMode.CLAMP); strokeWidth = 2f; alpha = 190 }
            c!!.drawLine(M.toFloat(), y, (W - M).toFloat(), y, gp)
            y += 14f
            // The party, the currency the estimate is in, and the period: the three things that say what this document is.
            var ty = y + 2f
            ty += block(partyName, M.toFloat(), CW - 40, tp(14f, ink, true), right = false, atY = ty) + 1f
            if (!partyPhone.isNullOrBlank()) ty += block(partyPhone, M.toFloat(), CW - 40, tp(10.5f, grey), ltr = true, right = false, atY = ty)
            ty += block(StatementExport.partyWord(side, 0L, personal) + " · " + content.baseLine, M.toFloat(), CW - 40, tp(10.5f, grey), right = false, atY = ty)
            if (period != null) ty += block(S.periodFrom + " " + StatementCsv.dateText(period.from) + " " + S.periodTo + " " + StatementCsv.dateText(period.to), M.toFloat(), CW - 40, tp(10f, grey), right = false, atY = ty)
            y = ty + 10f
        }
        fun newPage(withTableHeader: Boolean = true) {
            page?.let { footer(); doc.finishPage(it) }
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create())
            c = page!!.canvas
            if (pageNo == 1) header() else y = M.toFloat()
            if (withTableHeader) tableHeader()
        }
        /** One printed line, from the cells [app.qayyid.export.StatementConverted] hands the page. */
        /**
         * One size for every figure in a table, chosen from the widest figure it has to hold. A reader compares figures
         * down a column and across a row; three sizes in one table reads as three different weights of importance, and a
         * cell that shrinks to fit itself makes its neighbour look bolder for no reason. 6.5f is the floor where digits
         * stay legible on a printed page; below that the column is wrong, not the number.
         */
        fun figureSize(rows: List<app.qayyid.export.StatementConverted.PdfRow>, w: IntArray, floor: Float = 6.5f): Float {
            var size = 10f
            for (r in rows) for (i in w.indices) {
                if (!numeric(i) || r.cells[i].isEmpty()) continue
                while (size > floor && tp(size, tone).measureText(r.cells[i]) > w[i] - 12) size -= 0.25f
            }
            return maxOf(size, floor)
        }
        /**
         * Column widths for a table of figures: each numeric column asks for the widest figure it has to hold at the drawn
         * size, and the text columns fund that out of the room they can spare above their floor. When the figures ask for
         * more than the text columns can give, the extra is scaled down across the numeric columns instead of being handed
         * to one of them, so [figureSize] has the widest column it can get and every figure still fits on one line.
         */
        fun sizeColumnsToContent(rows: List<app.qayyid.export.StatementConverted.PdfRow>, cols: IntArray, textFloor: Int = 56): IntArray {
            val numericCols = cols.indices.filter { numeric(it) }
            val want = cols.copyOf()
            for (i in numericCols) {
                val widest = rows.maxOfOrNull { r -> if (r.cells[i].isEmpty()) 0 else tp(10f, tone).measureText(r.cells[i]).toInt() } ?: 0
                want[i] = maxOf(cols[i], minOf(widest + 12, 160))
            }
            val ask = numericCols.sumOf { want[it] - cols[it] }
            if (ask <= 0) return cols.copyOf()
            val give = cols.indices.filter { it !in numericCols }.sumOf { maxOf(0, cols[it] - textFloor) }
            val share = if (ask <= give) 1.0 else give.toDouble() / ask
            val w = cols.copyOf()
            for (i in numericCols) w[i] = cols[i] + ((want[i] - cols[i]) * share).toInt()
            var owed = w.sum() - cols.sum()
            for (i in cols.indices.filter { it !in numericCols }.sortedByDescending { cols[it] }) {
                if (owed <= 0) break
                val take = minOf(owed, maxOf(0, w[i] - textFloor))
                w[i] -= take; owed -= take
            }
            return w
        }
        fun tableRow(r: app.qayyid.export.StatementConverted.PdfRow) {
            // A total row carries one label and one figure. The label takes the empty cells beside it and stops at the
            // cell that holds the figure, so the total never moves out from under its column header and the label stays
            // on one line instead of breaking inside a narrow text column (see StatementConverted.labelSpan).
            val span = if (r.total && labelCol >= 0) app.qayyid.export.StatementConverted.labelSpan(r.cells, labelCol) else null
            fun cellWidth(i: Int) = (if (span != null && i == labelCol) span.sumOf { widths[it] } else widths[i]) - 12
            fun cellX(i: Int) = (if (span != null && i == labelCol) colX(span.last) else colX(i)) + 6
            val lays = r.cells.indices.map { i ->
                val p = if (numeric(i)) tp(figSize, tone) else tp(10f, ink)
                layoutOf(r.cells[i], cellWidth(i), p, ltr = numeric(i))
            }
            val figH = lays.maxOf { it.height }.toFloat()
            val noteLay = if (r.note.isEmpty()) null else noteLayoutOf(NOTE_PREFIX + r.note, (colX(2) + widths[2] - colX(widths.size - 1)).toInt() - 12, tp(9f, grey))
            val h = figH + (noteLay?.let { it.height + 4f } ?: 0f) + 12f
            if (y + h > bottom && y > M + 40f) newPage()
            rect(M.toFloat(), y, CW.toFloat(), h, if (r.total) Color.rgb(0xEE, 0xF2, 0xF7) else if (zebra % 2 == 0) Color.WHITE else Color.rgb(0xF9, 0xFA, 0xFB))
            for (i in r.cells.indices) if (r.cells[i].isNotEmpty()) { c!!.save(); c!!.translate(cellX(i), y + 6); lays[i].draw(c); c!!.restore() }
            noteLay?.let { c!!.save(); c!!.translate(colX(widths.size - 1) + 6, y + 6 + figH + 4f); it.draw(c); c!!.restore() }
            hline(y + h, hair)
            y += h; zebra++
        }

        newPage(withTableHeader = false)
        // Table one: the real currencies, each in its own currency, and no line that adds two of them together.
        block(content.realTitle, M.toFloat(), CW, tp(12f, ink, true), right = false)
        y += 18f
        tableHeader()
        for (r in content.realRows) tableRow(r)

        // Table two: the same rows in one currency, an estimate, with the rates at the end of the document.
        y += 14f
        headerCells = content.convertedHeader
        numeric = { i: Int -> i == 1 || (i >= 3 && i <= 5) || i == 7 }
        labelCol = 2
        widths = sizeColumnsToContent(content.convertedRows, colW)
        figSize = figureSize(content.convertedRows, widths)
        zebra = 0
        block(content.estimateTitle, M.toFloat(), CW, tp(12f, ink, true), right = false)
        y += 16f
        y += block(content.baseLine, M.toFloat(), CW, tp(10f, grey), right = false) + 4f
        tableHeader()
        for (r in content.convertedRows) tableRow(r)

        // The end of the document: what could not be converted, named, then the rates and the day they were typed.
        y += 14f
        for (line in content.unconverted) {
            if (y + 16f > bottom) newPage(withTableHeader = false)
            y += block(line, M.toFloat(), CW, tp(10f, tone, true), right = false) + 4f
        }
        if (y + 18f > bottom) newPage(withTableHeader = false)
        y += block(content.ratesLine, M.toFloat(), CW, tp(10.5f, ink, true), right = false) + 4f
        for (line in content.rateLines) {
            if (y + 14f > bottom) newPage(withTableHeader = false)
            // An RTL paragraph on purpose, and measured, not assumed: with base YER the words land right-to-left as
            // «1 دولار أمريكي = 500 ريال يمني», the order the sentence is read in. Drawing this line left-to-right
            // detaches the leading figure and prints «دولار أمريكي = 500 ريال يمني 1».
            y += block(line, M.toFloat(), CW, tp(10f, grey), right = false) + 2f
        }
        page?.let { footer(); doc.finishPage(it) }
        if (totalPages > 0) doc.writeTo(out)
        doc.close()
        return pageNo
    }

}
